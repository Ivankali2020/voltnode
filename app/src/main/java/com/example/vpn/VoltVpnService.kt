package com.example.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.data.local.VoltDatabase
import com.example.data.remote.LatencyProbe
import com.example.data.remote.XrayConfigBuilder
import com.example.data.repository.ServerRepository
import com.example.domain.model.ServerNode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.amnezia.awg.hevtunnel.TProxyService

sealed interface TunnelState {
  data object Disconnected : TunnelState

  data class Connecting(val server: ServerNode) : TunnelState

  data class Connected(
    val server: ServerNode,
    val connectedSinceMs: Long,
    val liveLatencyMs: Int,
    val xrayConfigJson: String,
  ) : TunnelState

  data class Error(val message: String) : TunnelState
}

object TunnelRuntime {
  private val _state = MutableStateFlow<TunnelState>(TunnelState.Disconnected)
  val state: StateFlow<TunnelState> = _state.asStateFlow()

  fun update(newState: TunnelState) {
    _state.value = newState
  }
}

class VoltVpnService : VpnService() {

  private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val tunnelMutex = Mutex()
  private var tunInterface: ParcelFileDescriptor? = null
  private var watchdogJob: Job? = null
  private var hevTunnelThread: Thread? = null
  @Volatile private var isHevTunnelRunning = false
  @Volatile private var hevTunnelFailure: Throwable? = null
  private val latencyProbe = LatencyProbe(timeoutMs = 2500)

  override fun onCreate() {
    super.onCreate()
    createNotificationChannel()
    XrayCoreController.ensureInitialized(applicationContext)
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    when (intent?.action) {
      ACTION_DISCONNECT -> {
        serviceScope.launch { disconnectTunnel() }
      }
      ACTION_CONNECT -> {
        val serverId = intent.getStringExtra(EXTRA_SERVER_ID)
        serviceScope.launch {
          tunnelMutex.withLock {
            connectTunnelLocked(serverId, depth = 0, autoSelecting = serverId.isNullOrBlank())
          }
        }
      }
    }
    return START_STICKY
  }

  private suspend fun connectTunnelLocked(
    requestedServerId: String?,
    depth: Int,
    autoSelecting: Boolean,
  ) {
    val repo = ServerRepository.create(applicationContext)
    val server =
      if (!requestedServerId.isNullOrBlank()) {
        repo.getServerById(requestedServerId) ?: repo.getFastestServer()
      } else {
        repo.getFastestServer()
      }

    if (server == null) {
      stopTunnelResources()
      TunnelRuntime.update(TunnelState.Error("No live servers available. Run a sync first."))
      stopSelf()
      return
    }

    stopTunnelResources()
    TunnelRuntime.update(TunnelState.Connecting(server))
    promoteForeground(
      title = "VoltNode • Connecting",
      body = "${server.countryCode} • ${server.host}:${server.port}",
    )

    val (_, initialPing) = latencyProbe.probeSingle(server.host, server.port)
    if (initialPing <= 0) {
      if (!server.isCustom) {
        VoltDatabase.getInstance(applicationContext).serverDao().deleteServerById(server.id)
      }
      val fallback = repo.getFallbackServerExcluding(server.id)
      if (depth < 3 && fallback != null && fallback.id != server.id) {
        repo.preferences.setLastFailoverNote(
          "Selected node timed out (-1ms). Auto-routed to ${fallback.countryCode} (${fallback.latencyMs}ms)."
        )
        connectTunnelLocked(fallback.id, depth + 1, autoSelecting)
        return
      } else {
        TunnelRuntime.update(TunnelState.Error("Node ${server.host} returned -1ms and was purged."))
        repo.preferences.setVpnConnectionState(connected = false, serverId = null, sinceMs = 0L)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        return
      }
    }

    try {
      val builder =
        Builder()
          .setSession("VoltNode (${server.countryCode} ${initialPing}ms)")
          .setMtu(TUN_MTU)
          .addAddress("10.10.10.1", 30)
          .addRoute("0.0.0.0", 0)
          .addDnsServer("10.10.10.2")
      val selfDisallowed =
        runCatching {
            builder.addDisallowedApplication(packageName)
            true
          }
          .getOrDefault(false)

      XrayCoreController.ensureInitialized(applicationContext)
      XrayCoreController.registerProtectCallback { fd ->
        if (tunInterface == null) true else protect(fd) || selfDisallowed
      }

      val tlsFragment = repo.preferences.isTlsFragmentEnabledOnce()
      val xrayJson =
        XrayConfigBuilder.buildXrayJson(
          server,
          socksPort = SOCKS_PORT,
          httpPort = HTTP_PORT,
          enableTlsFragment = tlsFragment,
        )
      val xrayResult = XrayCoreController.startXray(filesDir, xrayJson)
      if (xrayResult.isFailure) {
        val reason = xrayResult.exceptionOrNull()?.message ?: "Invalid Xray configuration"
        if (depth < 3) {
          val fallback = repo.getFallbackServerExcluding(server.id)
          if (fallback != null) {
            repo.preferences.setLastFailoverNote(
              "Node ${server.countryCode} core start failed ($reason). Trying ${fallback.countryCode}."
            )
            connectTunnelLocked(fallback.id, depth + 1, autoSelecting)
            return
          }
        }
        TunnelRuntime.update(TunnelState.Error("Xray engine error: $reason"))
        repo.preferences.setVpnConnectionState(connected = false, serverId = null, sinceMs = 0L)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        return
      }

      delay(80L)
      val probeOutcome = XrayCoreController.probeThroughLocalProxy(httpPort = HTTP_PORT)
      val realDelay = probeOutcome.latencyMs
      if (realDelay <= 0) {
        if (autoSelecting && depth < 3) {
          XrayCoreController.stopXray()
          if (!server.isCustom) {
            VoltDatabase.getInstance(applicationContext).serverDao().deleteServerById(server.id)
          }
          val fallback = repo.getFallbackServerExcluding(server.id)
          if (fallback != null && fallback.id != server.id) {
            repo.preferences.setLastFailoverNote(
              "Node ${server.countryCode} failed proxy check (${probeOutcome.errorDetail ?: "timeout"}). Trying ${fallback.countryCode}."
            )
            connectTunnelLocked(fallback.id, depth + 1, autoSelecting = true)
            return
          } else {
            // Re-start current node if no fallback left so user isn't stranded
            XrayCoreController.startXray(filesDir, xrayJson)
          }
        } else {
          repo.preferences.setLastFailoverNote(
            "TCP ${initialPing}ms connected to ${server.host}, but proxy check failed (${probeOutcome.errorDetail ?: "timeout"})."
          )
        }
      } else if (!probeOutcome.facebookReachable) {
        repo.preferences.setLastFailoverNote(
          "Tunnel online (${realDelay}ms), but Facebook check failed (${probeOutcome.errorDetail ?: "blocked"})."
        )
      } else {
        repo.preferences.setLastFailoverNote("")
      }

      val tun = builder.establish()
      if (tun == null) {
        XrayCoreController.stopXray()
        TunnelRuntime.update(TunnelState.Error("VPN permission revoked or interface unavailable."))
        repo.preferences.setVpnConnectionState(connected = false, serverId = null, sinceMs = 0L)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        return
      }
      tunInterface = tun

      val yamlFile =
        XrayCoreController.writeHevTunnelYaml(
          cacheDir = cacheDir,
          socksPort = SOCKS_PORT,
          mtu = TUN_MTU,
          mapDnsAddress = "10.10.10.2",
        )
      hevTunnelFailure = null
      isHevTunnelRunning = true
      val tunFd = tun.fd
      val thread =
        Thread(
          null,
          {
            try {
              TProxyService.TProxyStartService(yamlFile.absolutePath, tunFd)
            } catch (t: Throwable) {
              hevTunnelFailure = t
            }
          },
          "VoltHevTunnelThread",
        )
      hevTunnelThread = thread
      thread.start()

      delay(150L)
      hevTunnelFailure?.let { throw it }

      val now = System.currentTimeMillis()
      val liveFbPing = if (realDelay > 0) realDelay else initialPing
      if (realDelay > 0 && probeOutcome.facebookReachable) {
        VoltDatabase.getInstance(applicationContext)
          .serverDao()
          .updateFacebookLatency(server.id, realDelay, verified = true, checkedAt = now)
      }
      repo.preferences.setVpnConnectionState(connected = true, serverId = server.id, sinceMs = now)

      TunnelRuntime.update(
        TunnelState.Connected(
          server = server.copy(latencyMs = liveFbPing, facebookVerified = probeOutcome.facebookReachable),
          connectedSinceMs = now,
          liveLatencyMs = liveFbPing,
          xrayConfigJson = xrayJson,
        )
      )

      promoteForeground(
        title = "CONNECTED • ${server.countryCode} (${liveFbPing}ms)",
        body = "${server.protocol.label} • ${server.host}:${server.port}",
      )

      startHealthWatchdog(server)
    } catch (t: Throwable) {
      stopTunnelResources()
      TunnelRuntime.update(TunnelState.Error(t.message ?: "Failed to establish VPN tunnel"))
      repo.preferences.setVpnConnectionState(connected = false, serverId = null, sinceMs = 0L)
      stopForeground(STOP_FOREGROUND_REMOVE)
      stopSelf()
    }
  }

  private fun startHealthWatchdog(activeServer: ServerNode) {
    watchdogJob?.cancel()
    watchdogJob =
      serviceScope.launch {
        val repo = ServerRepository.create(applicationContext)
        while (isActive) {
          delay(45_000L)
          val probeOutcome = XrayCoreController.probeThroughLocalProxy(httpPort = HTTP_PORT)
          val ping = probeOutcome.latencyMs
          val current = TunnelRuntime.state.value
          if (ping > 0 && current is TunnelState.Connected && current.server.id == activeServer.id) {
            VoltDatabase.getInstance(applicationContext)
              .serverDao()
              .updateFacebookLatency(
                activeServer.id,
                ping,
                verified = probeOutcome.facebookReachable,
                checkedAt = System.currentTimeMillis(),
              )
            TunnelRuntime.update(current.copy(liveLatencyMs = ping))
            promoteForeground(
              title = "CONNECTED • ${activeServer.countryCode} (${ping}ms)",
              body = "${activeServer.protocol.label} • ${activeServer.host}:${activeServer.port}",
            )
          } else if (ping <= 0) {
            // Active node dropped or lost Facebook reachability -> purge (if non-custom) and auto-failover if enabled
            if (!activeServer.isCustom) {
              VoltDatabase.getInstance(applicationContext).serverDao().deleteServerById(activeServer.id)
            }
            if (repo.preferences.isAutoFailoverOnce()) {
              val next = repo.getFastestServer()
              if (next != null) {
                repo.preferences.setLastFailoverNote(
                  "Active node dropped (-1ms). Switched to ${next.countryCode} (${next.latencyMs}ms)."
                )
                tunnelMutex.withLock {
                  connectTunnelLocked(next.id, depth = 0, autoSelecting = true)
                }
                return@launch
              }
            }
          }
        }
      }
  }

  private fun stopTunnelResources() {
    watchdogJob?.cancel()
    watchdogJob = null

    if (isHevTunnelRunning) {
      runCatching { TProxyService.TProxyStopService() }
      runCatching { hevTunnelThread?.join(500L) }
      isHevTunnelRunning = false
    }
    hevTunnelThread = null
    hevTunnelFailure = null

    runCatching { tunInterface?.close() }
    tunInterface = null

    XrayCoreController.stopXray()
    XrayCoreController.clearProtectCallback()
  }

  private suspend fun disconnectTunnel() {
    tunnelMutex.withLock {
      stopTunnelResources()
      val repo = ServerRepository.create(applicationContext)
      repo.preferences.setVpnConnectionState(connected = false, serverId = null, sinceMs = 0L)
      TunnelRuntime.update(TunnelState.Disconnected)
      stopForeground(STOP_FOREGROUND_REMOVE)
      stopSelf()
    }
  }

  override fun onRevoke() {
    serviceScope.launch { disconnectTunnel() }
    super.onRevoke()
  }

  override fun onDestroy() {
    stopTunnelResources()
    TunnelRuntime.update(TunnelState.Disconnected)
    serviceScope.cancel()
    super.onDestroy()
  }

  private fun promoteForeground(title: String, body: String) {
    val notification = buildNotification(title, body)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
      startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
    } else {
      startForeground(NOTIF_ID, notification)
    }
  }

  private fun buildNotification(title: String, body: String): Notification {
    val openIntent =
      PendingIntent.getActivity(
        this,
        0,
        Intent(this, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
      )
    val disconnectIntent =
      PendingIntent.getService(
        this,
        1,
        Intent(this, VoltVpnService::class.java).apply { action = ACTION_DISCONNECT },
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
      )

    return NotificationCompat.Builder(this, CHANNEL_ID)
      .setSmallIcon(R.drawable.ic_launcher_foreground)
      .setContentTitle(title)
      .setContentText(body)
      .setOngoing(true)
      .setOnlyAlertOnce(true)
      .setContentIntent(openIntent)
      .addAction(0, "DISCONNECT", disconnectIntent)
      .build()
  }

  private fun createNotificationChannel() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val channel =
        NotificationChannel(
            CHANNEL_ID,
            "VoltNode VPN Tunnel",
            NotificationManager.IMPORTANCE_LOW,
          )
          .apply { description = "Shows active V2Ray tunnel status and latency" }
      val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
      manager.createNotificationChannel(channel)
    }
  }

  companion object {
    const val ACTION_CONNECT = "com.example.vpn.ACTION_CONNECT"
    const val ACTION_DISCONNECT = "com.example.vpn.ACTION_DISCONNECT"
    const val EXTRA_SERVER_ID = "extra_server_id"
    private const val SOCKS_PORT = 10808
    private const val HTTP_PORT = 10809
    private const val TUN_MTU = 1500
    private const val CHANNEL_ID = "voltnode_vpn_channel"
    private const val NOTIF_ID = 4201
  }
}
