package com.example.vpn

import android.content.Context
import com.example.data.remote.NetworkClient
import com.example.data.remote.XrayConfigBuilder
import com.example.domain.model.ServerNode
import go.Seq
import java.io.File
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ServerSocket
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import libXray.DialerController
import libXray.LibXray
import okhttp3.ConnectionPool
import okhttp3.Request
import org.json.JSONObject

data class ProxyProbeOutcome(
  val latencyMs: Int,
  val facebookReachable: Boolean,
  val errorDetail: String? = null,
)

object XrayCoreController {

  const val FACEBOOK_PROBE_URL = "https://www.facebook.com/favicon.ico"
  const val FACEBOOK_MOBILE_PROBE_URL = "https://m.facebook.com/favicon.ico"
  const val LATENCY_PROBE_URL = "https://www.gstatic.com/generate_204"
  internal val HTTPS_PROBE_TARGETS =
    listOf(
      LATENCY_PROBE_URL,
      "https://cp.cloudflare.com/generate_204",
      "https://www.google.com/generate_204",
      FACEBOOK_PROBE_URL,
      FACEBOOK_MOBILE_PROBE_URL,
    )

  private const val BATCH_PROBE_SIZE = 12
  private const val BATCH_HTTP_CONCURRENCY = 4
  private const val DESKTOP_USER_AGENT =
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

  @Volatile private var seqInitialized = false
  @Volatile private var activeDialerController: DialerController? = null
  private val coreLifecycleMutex = Mutex()

  fun ensureInitialized(context: Context) {
    if (!seqInitialized) {
      synchronized(this) {
        if (!seqInitialized) {
          runCatching { Seq.setContext(context.applicationContext) }
          if (activeDialerController == null) {
            clearProtectCallback()
          }
          seqInitialized = true
        }
      }
    }
  }

  fun registerProtectCallback(protectSocketFd: (Int) -> Boolean) {
    val controller = DialerController { fd -> protectSocketFd(fd.toInt()) }
    activeDialerController = controller
    LibXray.registerDialerController(controller)
    LibXray.registerListenerController(controller)
  }

  fun clearProtectCallback() {
    val passthrough = DialerController { _ -> true }
    activeDialerController = passthrough
    if (!seqInitialized) return
    runCatching {
      LibXray.registerDialerController(passthrough)
      LibXray.registerListenerController(passthrough)
    }
  }

  fun probeFacebookThroughXray(
    datDir: File,
    cacheDir: File,
    node: ServerNode,
    timeoutSec: Int = 4,
    enableTlsFragment: Boolean = true,
  ): Int {
    if (!XrayConfigBuilder.isProbeableConfig(node)) return -1
    if (!datDir.exists()) datDir.mkdirs()
    if (!cacheDir.exists()) cacheDir.mkdirs()

    val tunnel = TunnelRuntime.state.value
    if (tunnel is TunnelState.Connected && tunnel.server.id == node.id) {
      val res = probeThroughLocalProxy(httpPort = 10809, timeoutMs = timeoutSec * 1000)
      return if (res.facebookReachable) res.latencyMs else -1
    }

    if (tunnel is TunnelState.Connected || tunnel is TunnelState.Connecting || LibXray.getXrayState()) {
      return probeViaLibXrayHttpPing(datDir, cacheDir, node, timeoutSec, enableTlsFragment)
    }

    return runBlocking {
      val map =
        probeFacebookBatch(
          datDir = datDir,
          cacheDir = cacheDir,
          nodes = listOf(node),
          timeoutMs = timeoutSec * 1000,
          enableTlsFragment = enableTlsFragment,
        )
      map[node.id] ?: -1
    }
  }

  suspend fun probeFacebookBatch(
    datDir: File,
    cacheDir: File,
    nodes: List<ServerNode>,
    timeoutMs: Int = 4000,
    enableTlsFragment: Boolean = true,
    onNodeDone: suspend (ServerNode, Int) -> Unit = { _, _ -> },
  ): Map<String, Int> =
    withContext(Dispatchers.IO) {
      if (nodes.isEmpty()) return@withContext emptyMap()
      if (!datDir.exists()) datDir.mkdirs()
      if (!cacheDir.exists()) cacheDir.mkdirs()

      val validNodes = ArrayList<ServerNode>(nodes.size)
      val results = LinkedHashMap<String, Int>(nodes.size)
      for (node in nodes) {
        if (XrayConfigBuilder.isProbeableConfig(node)) {
          validNodes.add(node)
        } else {
          results[node.id] = -1
          onNodeDone(node, -1)
        }
      }
      if (validNodes.isEmpty()) return@withContext results

      val tunnel = TunnelRuntime.state.value
      val vpnOwnsCore =
        tunnel is TunnelState.Connected || tunnel is TunnelState.Connecting
      if (vpnOwnsCore) {
        for (node in validNodes) {
          val ms =
            if (tunnel is TunnelState.Connected && tunnel.server.id == node.id) {
              val res = probeThroughLocalProxy(httpPort = 10809, timeoutMs = timeoutMs)
              if (res.facebookReachable) res.latencyMs else -1
            } else {
              probeViaLibXrayHttpPing(
                datDir = datDir,
                cacheDir = cacheDir,
                node = node,
                timeoutSec = (timeoutMs / 1000).coerceIn(2, 8),
                enableTlsFragment = enableTlsFragment,
              )
            }
          results[node.id] = ms
          onNodeDone(node, ms)
        }
        return@withContext results
      }

      coreLifecycleMutex.withLock {
        val currentTunnel = TunnelRuntime.state.value
        if (currentTunnel is TunnelState.Connected || currentTunnel is TunnelState.Connecting) {
          validNodes.forEach {
            results[it.id] = -1
            onNodeDone(it, -1)
          }
          return@withLock
        }

        clearProtectCallback()
        validNodes.chunked(BATCH_PROBE_SIZE).forEach { chunk ->
          val chunkResults =
            probeBatchChunkRecursive(
              datDir = datDir,
              chunk = chunk,
              timeoutMs = timeoutMs,
              enableTlsFragment = enableTlsFragment,
              onNodeDone = onNodeDone,
            )
          results.putAll(chunkResults)
        }
      }

      results
    }

  private suspend fun probeBatchChunkRecursive(
    datDir: File,
    chunk: List<ServerNode>,
    timeoutMs: Int,
    enableTlsFragment: Boolean,
    onNodeDone: suspend (ServerNode, Int) -> Unit,
  ): Map<String, Int> {
    if (chunk.isEmpty()) return emptyMap()
    val ports = allocateLocalPorts(chunk.size)
    if (ports.size != chunk.size) {
      if (chunk.size == 1) {
        onNodeDone(chunk.first(), -1)
        return mapOf(chunk.first().id to -1)
      }
      val mid = chunk.size / 2
      val left =
        probeBatchChunkRecursive(datDir, chunk.subList(0, mid), timeoutMs, enableTlsFragment, onNodeDone)
      val right =
        probeBatchChunkRecursive(datDir, chunk.subList(mid, chunk.size), timeoutMs, enableTlsFragment, onNodeDone)
      return left + right
    }

    val batchJson = XrayConfigBuilder.buildBatchProbeXrayJson(chunk.zip(ports), enableTlsFragment)
    val started = startXrayInternal(datDir, batchJson)
    if (started.isFailure) {
      stopXrayInternal()
      if (chunk.size == 1) {
        val node = chunk.first()
        onNodeDone(node, -1)
        return mapOf(node.id to -1)
      }
      val mid = chunk.size / 2
      val left =
        probeBatchChunkRecursive(datDir, chunk.subList(0, mid), timeoutMs, enableTlsFragment, onNodeDone)
      val right =
        probeBatchChunkRecursive(datDir, chunk.subList(mid, chunk.size), timeoutMs, enableTlsFragment, onNodeDone)
      return left + right
    }

    val outcomeMap = LinkedHashMap<String, Int>(chunk.size)
    val probeSemaphore = Semaphore(BATCH_HTTP_CONCURRENCY)
    try {
      delay(80L)
      val pairs = coroutineScope {
        chunk
          .zip(ports)
          .map { (node, port) ->
            async(Dispatchers.IO) {
              probeSemaphore.withPermit {
                val outcome =
                  probeThroughLocalProxy(
                    httpPort = port,
                    timeoutMs = timeoutMs,
                  )
                val ms = if (outcome.facebookReachable && outcome.latencyMs > 0) outcome.latencyMs else -1
                onNodeDone(node, ms)
                node.id to ms
              }
            }
          }
          .awaitAll()
      }
      pairs.forEach { (id, ms) -> outcomeMap[id] = ms }
    } finally {
      stopXrayInternal()
    }
    return outcomeMap
  }

  private fun probeViaLibXrayHttpPing(
    datDir: File,
    cacheDir: File,
    node: ServerNode,
    timeoutSec: Int,
    enableTlsFragment: Boolean = true,
  ): Int {
    val ports = allocateLocalPorts(2)
    if (ports.size < 2) return -1
    val socksPort = ports[0]
    val httpPort = ports[1]
    val probeFile = File(cacheDir, "fb_probe_${UUID.randomUUID()}.json")
    return try {
      val xrayJson =
        XrayConfigBuilder.buildXrayJson(
          node = node,
          socksPort = socksPort,
          httpPort = httpPort,
          enableTlsFragment = enableTlsFragment,
        )
      probeFile.writeText(xrayJson, StandardCharsets.UTF_8)

      val fbReq =
        JSONObject()
          .put("datDir", datDir.absolutePath)
          .put("configPath", probeFile.absolutePath)
          .put("timeout", timeoutSec.coerceIn(2, 10))
          .put("url", FACEBOOK_PROBE_URL)
          .put("proxy", "http://127.0.0.1:$httpPort")
      val fbB64 =
        Base64.getEncoder().encodeToString(fbReq.toString().toByteArray(StandardCharsets.UTF_8))
      val fbParsed = parseResponseJson(LibXray.ping(fbB64)) ?: return -1
      if (!fbParsed.optBoolean("success", false) || fbParsed.optInt("data", -1) <= 0) {
        return -1
      }

      val delayReq =
        JSONObject()
          .put("datDir", datDir.absolutePath)
          .put("configPath", probeFile.absolutePath)
          .put("timeout", timeoutSec.coerceIn(2, 10))
          .put("url", LATENCY_PROBE_URL)
          .put("proxy", "http://127.0.0.1:$httpPort")
      val delayB64 =
        Base64.getEncoder().encodeToString(delayReq.toString().toByteArray(StandardCharsets.UTF_8))
      val delayParsed = parseResponseJson(LibXray.ping(delayB64))
      val delay = delayParsed?.takeIf { it.optBoolean("success", false) }?.optInt("data", -1) ?: -1
      if (delay > 0) delay else fbParsed.optInt("data", -1)
    } catch (_: Throwable) {
      -1
    } finally {
      runCatching { probeFile.delete() }
    }
  }

  private fun allocateLocalPorts(count: Int): List<Int> {
    if (count <= 0) return emptyList()
    val sockets = ArrayList<ServerSocket>(count)
    return try {
      val ports = ArrayList<Int>(count)
      repeat(count) {
        val sock = ServerSocket(0)
        sockets.add(sock)
        if (sock.localPort > 0) {
          ports.add(sock.localPort)
        }
      }
      if (ports.size == count && ports.distinct().size == count) ports else emptyList()
    } catch (_: Throwable) {
      emptyList()
    } finally {
      sockets.forEach { sock -> runCatching { sock.close() } }
    }
  }

  fun startXray(datDir: File, xrayConfigJson: String): Result<Unit> =
    startXrayInternal(datDir, xrayConfigJson)

  private fun startXrayInternal(datDir: File, xrayConfigJson: String): Result<Unit> {
    return runCatching {
      if (!datDir.exists()) datDir.mkdirs()
      if (LibXray.getXrayState()) {
        LibXray.stopXray()
      }
      val requestB64 = LibXray.newXrayRunFromJSONRequest(datDir.absolutePath, xrayConfigJson)
      val rawResponse = LibXray.runXrayFromJSON(requestB64)
      val parsed = parseResponseJson(rawResponse)
      if (parsed != null) {
        val success = parsed.optBoolean("success", true)
        if (!success) {
          val errorMsg = parsed.optString("error").ifBlank { "Xray core failed to start" }
          throw IllegalStateException(errorMsg)
        }
      }
      if (!LibXray.getXrayState()) {
        throw IllegalStateException("Xray core did not enter running state")
      }
    }
  }

  fun stopXray() {
    stopXrayInternal()
  }

  private fun stopXrayInternal() {
    if (!seqInitialized) return
    runCatching {
      if (LibXray.getXrayState()) {
        LibXray.stopXray()
      }
    }
  }

  fun probeThroughLocalProxy(httpPort: Int = 10809, timeoutMs: Int = 4500): ProxyProbeOutcome {
    // 1. Measure genuine proxy latency via warm HTTP/2 generate_204 RTT (matches v2rayNG real delay)
    var bestDelayMs = -1
    var lastDelayErr: String? = null
    for (delayTarget in listOf(LATENCY_PROBE_URL, "https://cp.cloudflare.com/generate_204", "https://www.google.com/generate_204")) {
      val delayRes =
        probeSingleHttpProxy(
          httpPort = httpPort,
          targetUrl = delayTarget,
          timeoutMs = timeoutMs,
          warmSamples = 2,
        )
      if (delayRes.latencyMs > 0) {
        bestDelayMs = delayRes.latencyMs
        break
      }
      if (!delayRes.errorDetail.isNullOrBlank()) {
        lastDelayErr = delayRes.errorDetail
      }
    }

    if (bestDelayMs <= 0) {
      return ProxyProbeOutcome(
        latencyMs = -1,
        facebookReachable = false,
        errorDetail = lastDelayErr ?: "Proxy timeout",
      )
    }

    // 2. Independently confirm Facebook loads through this proxy without letting Facebook's origin distance inflate proxy ping
    val fbTimeoutMs = timeoutMs.coerceAtLeast(5500)
    var fbOk = false
    var lastFbErr: String? = null
    for (fbUrl in listOf(FACEBOOK_PROBE_URL, FACEBOOK_MOBILE_PROBE_URL)) {
      val fbRes =
        probeSingleHttpProxy(
          httpPort = httpPort,
          targetUrl = fbUrl,
          timeoutMs = fbTimeoutMs,
          warmSamples = 0,
        )
      if (fbRes.latencyMs > 0) {
        fbOk = true
        break
      }
      if (!fbRes.errorDetail.isNullOrBlank()) {
        lastFbErr = fbRes.errorDetail
      }
    }

    return if (fbOk) {
      ProxyProbeOutcome(
        latencyMs = bestDelayMs,
        facebookReachable = true,
        errorDetail = null,
      )
    } else {
      ProxyProbeOutcome(
        latencyMs = bestDelayMs,
        facebookReachable = false,
        errorDetail = lastFbErr ?: "Facebook unreachable",
      )
    }
  }

  private fun probeSingleHttpProxy(
    httpPort: Int,
    targetUrl: String,
    timeoutMs: Int,
    warmSamples: Int,
  ): ProxyProbeOutcome {
    val pool = ConnectionPool(2, 15, TimeUnit.SECONDS)
    val proxy = Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", httpPort))
    val client =
      NetworkClient.sharedOkHttp
        .newBuilder()
        .proxy(proxy)
        .connectionPool(pool)
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
        .readTimeout(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
        .writeTimeout(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
        .build()

    try {
      val req1 =
        Request.Builder()
          .url(targetUrl)
          .header("User-Agent", DESKTOP_USER_AGENT)
          .get()
          .build()

      val coldStartNs = System.nanoTime()
      var coldMs = -1
      var coldErr: String? = null
      try {
        client.newCall(req1).execute().use { resp ->
          resp.body?.bytes()
          if (resp.code in 200..399) {
            coldMs = ((System.nanoTime() - coldStartNs) / 1_000_000L).toInt().coerceAtLeast(1)
          } else {
            coldErr = "HTTP ${resp.code}"
          }
        }
      } catch (t: Throwable) {
        coldErr = t.message?.take(80) ?: t::class.java.simpleName
      }

      if (coldMs <= 0) {
        return ProxyProbeOutcome(
          latencyMs = -1,
          facebookReachable = false,
          errorDetail = coldErr ?: "Failed to reach $targetUrl",
        )
      }

      var bestWarmMs = Int.MAX_VALUE
      repeat(warmSamples) {
        val warmStartNs = System.nanoTime()
        runCatching {
          val warmReq =
            Request.Builder()
              .url(targetUrl)
              .header("User-Agent", DESKTOP_USER_AGENT)
              .get()
              .build()
          client.newCall(warmReq).execute().use { resp2 ->
            resp2.body?.bytes()
            if (resp2.code in 200..399) {
              val warmMs = ((System.nanoTime() - warmStartNs) / 1_000_000L).toInt().coerceAtLeast(1)
              if (warmMs < bestWarmMs) {
                bestWarmMs = warmMs
              }
            }
          }
        }
      }

      val finalMs = if (bestWarmMs < Int.MAX_VALUE) minOf(coldMs, bestWarmMs) else coldMs
      return ProxyProbeOutcome(
        latencyMs = finalMs.coerceAtLeast(1),
        facebookReachable = targetUrl == FACEBOOK_PROBE_URL,
        errorDetail = null,
      )
    } finally {
      runCatching { pool.evictAll() }
    }
  }

  fun writeHevTunnelYaml(
    cacheDir: File,
    socksPort: Int = 10808,
    mtu: Int = 1500,
    mapDnsAddress: String = "10.10.10.2",
  ): File {
    if (!cacheDir.exists()) cacheDir.mkdirs()
    val configFile = File(cacheDir, "hev_socks5_tunnel.yml")
    val yaml =
      """
      tunnel:
        mtu: $mtu
      socks5:
        port: $socksPort
        address: '127.0.0.1'
        udp: 'udp'
      mapdns:
        address: $mapDnsAddress
        port: 53
        network: 100.64.0.0
        netmask: 255.192.0.0
        cache-size: 10000
      misc:
        task-stack-size: 81920
      """
        .trimIndent()
    configFile.writeText(yaml, StandardCharsets.UTF_8)
    return configFile
  }

  internal fun parseResponseJson(rawResponse: String?): JSONObject? {
    val text = rawResponse?.trim().orEmpty()
    if (text.isEmpty()) return null
    if (text.startsWith("{")) {
      return runCatching { JSONObject(text) }.getOrNull()
    }
    return runCatching {
        val decoded = String(Base64.getDecoder().decode(text), StandardCharsets.UTF_8).trim()
        if (decoded.startsWith("{")) JSONObject(decoded) else null
      }
      .getOrNull()
  }
}
