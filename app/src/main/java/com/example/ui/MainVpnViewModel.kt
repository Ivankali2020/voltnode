package com.example.ui

import android.app.Application
import android.content.Intent
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.SyncLogEntity
import com.example.data.remote.ProbeProgress
import com.example.data.remote.XrayConfigBuilder
import com.example.data.repository.ServerRepository
import com.example.domain.model.GeoRegionHelper
import com.example.domain.model.RegionBucket
import com.example.domain.model.ServerNode
import com.example.domain.model.SubscriptionFeed
import com.example.domain.model.V2RayProtocol
import com.example.vpn.TunnelRuntime
import com.example.vpn.TunnelState
import com.example.vpn.VoltVpnService
import com.example.worker.SyncScheduler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface SyncBannerState {
  data object Idle : SyncBannerState

  data class Running(val stage: String, val progress: ProbeProgress?) : SyncBannerState

  data class Completed(val liveCount: Int, val purgedCount: Int, val durationMs: Long) :
    SyncBannerState

  data class Failed(val message: String) : SyncBannerState
}

sealed interface CustomImportUiState {
  data object Idle : CustomImportUiState

  data object Importing : CustomImportUiState

  data class Success(
    val imported: List<ServerNode>,
    val rejectedDeadCount: Int,
    val slowCount: Int = 0,
  ) : CustomImportUiState

  data class Error(val message: String) : CustomImportUiState
}

enum class ServerSortColumn {
  LATENCY,
  REGION,
  PROTOCOL,
  HOST,
}

enum class ServerViewMode {
  TABLE,
  CARDS,
}

data class MainUiState(
  val allServers: List<ServerNode> = emptyList(),
  val filteredServers: List<ServerNode> = emptyList(),
  val regionBuckets: List<RegionBucket> = emptyList(),
  val fastestOverall: ServerNode? = null,
  val fastestInRegion: ServerNode? = null,
  val selectedRegionCode: String = "ALL",
  val selectedProtocol: V2RayProtocol? = null,
  val searchQuery: String = "",
  val tunnelState: TunnelState = TunnelState.Disconnected,
  val syncState: SyncBannerState = SyncBannerState.Idle,
  val syncLogs: List<SyncLogEntity> = emptyList(),
  val autoSync15mEnabled: Boolean = true,
  val autoFailoverEnabled: Boolean = true,
  val selectedFeed: SubscriptionFeed = SubscriptionFeed.VLESS_ONLY,
  val lastSyncMs: Long = 0L,
  val lastPurgedCount: Int = 0,
  val inspectedServer: ServerNode? = null,
  val inspectedXrayJson: String = "",
  val failoverNote: String = "",
  val isDarkTheme: Boolean = true,
  val serverViewMode: ServerViewMode = ServerViewMode.CARDS,
  val sortColumn: ServerSortColumn = ServerSortColumn.LATENCY,
  val sortAscending: Boolean = true,
  val customImportState: CustomImportUiState = CustomImportUiState.Idle,
  val isPingingHeroNode: Boolean = false,
  val maxPingMs: Int = 0,
  val totalFacebookVerifiedCount: Int = 0,
  val tlsFragmentEnabled: Boolean = true,
  val antiDpiOnlyEnabled: Boolean = true,
)

private data class FilterInputs(
  val regionCode: String,
  val protocol: V2RayProtocol?,
  val searchQuery: String,
  val inspectedServer: ServerNode?,
  val sortColumn: ServerSortColumn,
  val sortAscending: Boolean,
  val viewMode: ServerViewMode,
  val isPingingHero: Boolean,
)

private data class PreferenceSnapshot(
  val autoSync15m: Boolean,
  val autoFailover: Boolean,
  val feed: SubscriptionFeed,
  val tlsFragmentEnabled: Boolean,
  val antiDpiOnlyEnabled: Boolean,
  val lastSyncMs: Long,
  val lastPurged: Int,
  val failoverNote: String,
  val isDarkTheme: Boolean,
  val maxPingMs: Int,
)

private data class DataSnapshot(
  val servers: List<ServerNode>,
  val logs: List<SyncLogEntity>,
  val tunnel: TunnelState,
  val syncBanner: SyncBannerState,
  val customImport: CustomImportUiState,
)

class MainVpnViewModel(application: Application) : AndroidViewModel(application) {

  private val repository = ServerRepository.create(application)

  private val selectedRegionCode = MutableStateFlow("ALL")
  private val selectedProtocol = MutableStateFlow<V2RayProtocol?>(null)
  private val searchQuery = MutableStateFlow("")
  private val inspectedServer = MutableStateFlow<ServerNode?>(null)
  private val syncBannerState = MutableStateFlow<SyncBannerState>(SyncBannerState.Idle)
  private val customImportState = MutableStateFlow<CustomImportUiState>(CustomImportUiState.Idle)
  private val sortColumn = MutableStateFlow(ServerSortColumn.LATENCY)
  private val sortAscending = MutableStateFlow(true)
  private val serverViewMode = MutableStateFlow(ServerViewMode.CARDS)
  private val isPingingHeroNode = MutableStateFlow(false)

  private val baseFilterGroup =
    combine(selectedRegionCode, selectedProtocol, searchQuery, inspectedServer) {
      region,
      proto,
      query,
      inspected ->
      listOf(region, proto, query, inspected)
    }

  private val tableControlGroup =
    combine(sortColumn, sortAscending, serverViewMode, isPingingHeroNode) { col, asc, mode, pinging ->
      listOf(col, asc, mode, pinging)
    }

  private val filterInputsFlow =
    combine(baseFilterGroup, tableControlGroup) { base, table ->
      FilterInputs(
        regionCode = base[0] as String,
        protocol = base[1] as V2RayProtocol?,
        searchQuery = base[2] as String,
        inspectedServer = base[3] as ServerNode?,
        sortColumn = table[0] as ServerSortColumn,
        sortAscending = table[1] as Boolean,
        viewMode = table[2] as ServerViewMode,
        isPingingHero = table[3] as Boolean,
      )
    }

  private val preferenceSyncGroup =
    combine(
      repository.preferences.autoSync15mEnabled,
      repository.preferences.autoFailoverEnabled,
      repository.preferences.selectedFeed,
      repository.preferences.tlsFragmentEnabled,
      repository.preferences.antiDpiOnlyEnabled,
    ) { autoSync, autoFailover, feed, tlsFragment, antiDpiOnly ->
      listOf(autoSync, autoFailover, feed, tlsFragment, antiDpiOnly)
    }

  private val preferenceTelemetryGroup =
    combine(
      repository.preferences.lastSyncMs,
      repository.preferences.lastPurgedCount,
      repository.preferences.lastFailoverNote,
      repository.preferences.isDarkTheme,
      repository.preferences.maxPingMs,
    ) { lastSync, lastPurged, failoverNote, isDark, maxPing ->
      listOf(lastSync, lastPurged, failoverNote, isDark, maxPing)
    }

  private val preferenceFlow =
    combine(preferenceSyncGroup, preferenceTelemetryGroup) { syncGroup, telGroup ->
      PreferenceSnapshot(
        autoSync15m = syncGroup[0] as Boolean,
        autoFailover = syncGroup[1] as Boolean,
        feed = syncGroup[2] as SubscriptionFeed,
        tlsFragmentEnabled = syncGroup[3] as Boolean,
        antiDpiOnlyEnabled = syncGroup[4] as Boolean,
        lastSyncMs = telGroup[0] as Long,
        lastPurged = telGroup[1] as Int,
        failoverNote = telGroup[2] as String,
        isDarkTheme = telGroup[3] as Boolean,
        maxPingMs = telGroup[4] as Int,
      )
    }

  private val dataSnapshotFlow =
    combine(
      repository.liveServersFlow,
      repository.syncLogsFlow,
      TunnelRuntime.state,
      syncBannerState,
      customImportState,
    ) { servers, logs, tunnel, syncBanner, customImport ->
      DataSnapshot(servers, logs, tunnel, syncBanner, customImport)
    }

  val uiState: StateFlow<MainUiState> =
    combine(
        dataSnapshotFlow,
        filterInputsFlow,
        preferenceFlow,
      ) { data, filters, prefs ->
        val totalFbOkCount = data.servers.count { it.facebookVerified && it.latencyMs > 0 }
        val verifiedServers =
          data.servers.filter { node ->
            node.facebookVerified &&
              (prefs.maxPingMs <= 0 || node.latencyMs in 1 until prefs.maxPingMs)
          }
        val logs = data.logs
        val tunnel = data.tunnel
        val syncBanner = data.syncBanner

        val buckets =
          verifiedServers
            .groupBy { it.countryCode }
            .map { (code, group) ->
              RegionBucket(
                countryCode = code,
                countryName = GeoRegionHelper.countryNameFor(code),
                flagEmoji = GeoRegionHelper.flagEmojiFor(code),
                count = group.size,
                fastestMs = group.minOf { it.latencyMs },
                regionGroup = GeoRegionHelper.regionGroupFor(code),
              )
            }
            .sortedWith(compareBy<RegionBucket> { it.fastestMs }.thenByDescending { it.count })

        val q = filters.searchQuery.trim().lowercase()
        val filtered =
          verifiedServers
            .filter { node ->
              val matchRegion =
                filters.regionCode == "ALL" || node.countryCode == filters.regionCode
              val matchProto = filters.protocol == null || node.protocol == filters.protocol
              val matchQuery =
                q.isEmpty() ||
                  node.remark.lowercase().contains(q) ||
                  node.host.lowercase().contains(q) ||
                  node.countryCode.lowercase().contains(q) ||
                  node.countryName.lowercase().contains(q)
              matchRegion && matchProto && matchQuery
            }
            .let { list ->
              val comparator: Comparator<ServerNode> =
                when (filters.sortColumn) {
                  ServerSortColumn.LATENCY -> compareBy { it.latencyMs }
                  ServerSortColumn.REGION -> compareBy<ServerNode> { it.countryCode }.thenBy { it.latencyMs }
                  ServerSortColumn.PROTOCOL -> compareBy<ServerNode> { it.protocol.name }.thenBy { it.latencyMs }
                  ServerSortColumn.HOST -> compareBy<ServerNode> { it.host.lowercase() }.thenBy { it.latencyMs }
                }
              if (filters.sortAscending) list.sortedWith(comparator)
              else list.sortedWith(comparator.reversed())
            }

        val regionPool =
          if (filters.regionCode == "ALL") verifiedServers
          else verifiedServers.filter { it.countryCode == filters.regionCode }

        val inspectedJson =
          filters.inspectedServer
            ?.let { XrayConfigBuilder.buildXrayJson(it, enableTlsFragment = prefs.tlsFragmentEnabled) }
            .orEmpty()

        MainUiState(
          allServers = verifiedServers,
          filteredServers = filtered,
          regionBuckets = buckets,
          fastestOverall = verifiedServers.firstOrNull(),
          fastestInRegion = regionPool.firstOrNull(),
          selectedRegionCode = filters.regionCode,
          selectedProtocol = filters.protocol,
          searchQuery = filters.searchQuery,
          tunnelState = tunnel,
          syncState = syncBanner,
          syncLogs = logs,
          autoSync15mEnabled = prefs.autoSync15m,
          autoFailoverEnabled = prefs.autoFailover,
          selectedFeed = prefs.feed,
          lastSyncMs = prefs.lastSyncMs,
          lastPurgedCount = prefs.lastPurged,
          inspectedServer = filters.inspectedServer,
          inspectedXrayJson = inspectedJson,
          failoverNote = prefs.failoverNote,
          isDarkTheme = prefs.isDarkTheme,
          serverViewMode = filters.viewMode,
          sortColumn = filters.sortColumn,
          sortAscending = filters.sortAscending,
          customImportState = data.customImport,
          isPingingHeroNode = filters.isPingingHero,
          maxPingMs = prefs.maxPingMs,
          totalFacebookVerifiedCount = totalFbOkCount,
          tlsFragmentEnabled = prefs.tlsFragmentEnabled,
          antiDpiOnlyEnabled = prefs.antiDpiOnlyEnabled,
        )
      }
      .stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = MainUiState(),
      )

  init {
    viewModelScope.launch {
      repository.pruneExpiredAuditLogs()
      if (repository.preferences.autoSync15mEnabled.first()) {
        SyncScheduler.schedulePeriodic15mSync(getApplication())
      }
      val existing = repository.liveServersFlow.first()
      if (existing.none { it.facebookVerified }) {
        triggerFullSync()
      } else if (existing.any { it.latencyMs >= 500 }) {
        recheckExistingPool()
      }
    }
  }

  fun triggerFullSync() {
    if (syncBannerState.value is SyncBannerState.Running) return
    viewModelScope.launch {
      syncBannerState.value = SyncBannerState.Running("CONNECTING TO GITHUB", null)
      try {
        val outcome =
          repository.syncAndBenchmark(
            triggeredBy = "MANUAL",
            onStageChange = { stage ->
              val current = syncBannerState.value as? SyncBannerState.Running
              syncBannerState.value = SyncBannerState.Running(stage, current?.progress)
            },
            onProgress = { progress ->
              val current = syncBannerState.value as? SyncBannerState.Running
              syncBannerState.value =
                SyncBannerState.Running(current?.stage ?: "PROBING TCP LATENCY", progress)
            },
          )

        handlePostSyncFailoverIfNeeded(
          activeHealthy = outcome.activeServerStillHealthy,
          replacement = outcome.fastestServer,
        )

        syncBannerState.value =
          SyncBannerState.Completed(
            liveCount = outcome.liveCount,
            purgedCount = outcome.purgedCount,
            durationMs = outcome.durationMs,
          )
      } catch (t: Throwable) {
        syncBannerState.value =
          SyncBannerState.Failed(t.message ?: "Failed to fetch barry-far/V2ray-Config")
      }
    }
  }

  fun recheckExistingPool() {
    if (syncBannerState.value is SyncBannerState.Running) return
    viewModelScope.launch {
      syncBannerState.value = SyncBannerState.Running("TESTING FACEBOOK ACCESS", null)
      try {
        val outcome =
          repository.recheckLivePool(
            onStageChange = { stage ->
              val current = syncBannerState.value as? SyncBannerState.Running
              syncBannerState.value = SyncBannerState.Running(stage, current?.progress)
            },
            onProgress = { progress ->
              val current = syncBannerState.value as? SyncBannerState.Running
              syncBannerState.value =
                SyncBannerState.Running(current?.stage ?: "TESTING FACEBOOK", progress)
            },
          )
        handlePostSyncFailoverIfNeeded(
          activeHealthy = outcome.activeServerStillHealthy,
          replacement = outcome.fastestServer,
        )
        syncBannerState.value =
          SyncBannerState.Completed(
            liveCount = outcome.liveCount,
            purgedCount = outcome.purgedCount,
            durationMs = outcome.durationMs,
          )
      } catch (t: Throwable) {
        syncBannerState.value = SyncBannerState.Failed(t.message ?: "Re-probe failed")
      }
    }
  }

  private suspend fun handlePostSyncFailoverIfNeeded(
    activeHealthy: Boolean,
    replacement: ServerNode?,
  ) {
    val tunnel = TunnelRuntime.state.value
    if (
      tunnel is TunnelState.Connected &&
        !activeHealthy &&
        repository.preferences.isAutoFailoverOnce() &&
        replacement != null
    ) {
      repository.preferences.setLastFailoverNote(
        "Active node returned -1ms on sweep. Auto-switched to ${replacement.countryCode} (${replacement.latencyMs}ms)."
      )
      connectToServer(replacement)
    }
  }

  fun selectRegion(countryCode: String) {
    selectedRegionCode.value = countryCode
  }

  fun selectProtocolFilter(protocol: V2RayProtocol?) {
    selectedProtocol.value = if (selectedProtocol.value == protocol) null else protocol
  }

  fun updateSearchQuery(query: String) {
    searchQuery.value = query
  }

  fun inspectServer(server: ServerNode?) {
    inspectedServer.value = server
  }

  fun connectFastestInSelection() {
    val target = uiState.value.fastestInRegion ?: uiState.value.fastestOverall
    if (target != null) {
      connectToServer(target)
    }
  }

  fun connectToServer(server: ServerNode) {
    val context = getApplication<Application>()
    val intent =
      Intent(context, VoltVpnService::class.java).apply {
        action = VoltVpnService.ACTION_CONNECT
        putExtra(VoltVpnService.EXTRA_SERVER_ID, server.id)
      }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      context.startForegroundService(intent)
    } else {
      context.startService(intent)
    }
  }

  fun disconnectTunnel() {
    val context = getApplication<Application>()
    val intent =
      Intent(context, VoltVpnService::class.java).apply {
        action = VoltVpnService.ACTION_DISCONNECT
      }
    context.startService(intent)
  }

  fun toggleAutoSync15m(enabled: Boolean) {
    viewModelScope.launch {
      repository.preferences.setAutoSync15mEnabled(enabled)
      if (enabled) {
        SyncScheduler.schedulePeriodic15mSync(getApplication())
      } else {
        SyncScheduler.cancelPeriodicSync(getApplication())
      }
    }
  }

  fun toggleAutoFailover(enabled: Boolean) {
    viewModelScope.launch { repository.preferences.setAutoFailoverEnabled(enabled) }
  }

  fun toggleTlsFragment(enabled: Boolean) {
    viewModelScope.launch { repository.preferences.setTlsFragmentEnabled(enabled) }
  }

  fun toggleAntiDpiOnly(enabled: Boolean) {
    viewModelScope.launch { repository.preferences.setAntiDpiOnlyEnabled(enabled) }
  }

  fun selectFeed(feed: SubscriptionFeed) {
    viewModelScope.launch {
      repository.preferences.setSelectedFeed(feed)
      triggerFullSync()
    }
  }

  fun toggleDarkTheme(isDark: Boolean) {
    viewModelScope.launch { repository.preferences.setDarkTheme(isDark) }
  }

  fun setServerViewMode(mode: ServerViewMode) {
    serverViewMode.value = mode
  }

  fun setMaxPingMs(maxPingMs: Int) {
    viewModelScope.launch { repository.preferences.setMaxPingMs(maxPingMs) }
  }

  fun toggleSortColumn(column: ServerSortColumn) {
    if (sortColumn.value == column) {
      sortAscending.value = !sortAscending.value
    } else {
      sortColumn.value = column
      sortAscending.value = true
    }
  }

  fun clearFailoverNote() {
    viewModelScope.launch { repository.preferences.setLastFailoverNote("") }
  }

  fun dismissSyncBanner() {
    if (syncBannerState.value !is SyncBannerState.Running) {
      syncBannerState.value = SyncBannerState.Idle
    }
  }

  fun importCustomConfigs(rawText: String) {
    if (customImportState.value is CustomImportUiState.Importing) return
    viewModelScope.launch {
      customImportState.value = CustomImportUiState.Importing
      try {
        val outcome = repository.importCustomConfigs(rawText)
        customImportState.value =
          CustomImportUiState.Success(
            imported = outcome.importedServers,
            rejectedDeadCount = outcome.rejectedDeadCount,
            slowCount = outcome.slowCount,
          )
      } catch (t: Throwable) {
        customImportState.value =
          CustomImportUiState.Error(t.message ?: "Failed to import custom config")
      }
    }
  }

  fun resetCustomImportState() {
    if (customImportState.value !is CustomImportUiState.Importing) {
      customImportState.value = CustomImportUiState.Idle
    }
  }

  fun deleteCustomServer(serverId: String) {
    viewModelScope.launch {
      val tunnel = TunnelRuntime.state.value
      if (tunnel is TunnelState.Connected && tunnel.server.id == serverId) {
        disconnectTunnel()
      }
      repository.deleteCustomServer(serverId)
      if (inspectedServer.value?.id == serverId) {
        inspectedServer.value = null
      }
    }
  }

  fun pingHeroServer(server: ServerNode, onResult: (String) -> Unit) {
    if (isPingingHeroNode.value) return
    viewModelScope.launch {
      isPingingHeroNode.value = true
      try {
        val ping = repository.pingAndRefreshServer(server)
        if (ping > 0) {
          onResult("${server.countryCode} ping: ${ping}ms")
        } else {
          val tunnel = TunnelRuntime.state.value
          if (tunnel is TunnelState.Connected && tunnel.server.id == server.id) {
            val replacement = repository.getFastestServer()
            if (repository.preferences.isAutoFailoverOnce() && replacement != null) {
              repository.preferences.setLastFailoverNote(
                "Ping check hit -1ms. Switched to ${replacement.countryCode} (${replacement.latencyMs}ms)."
              )
              connectToServer(replacement)
            } else {
              disconnectTunnel()
            }
          }
          onResult("${server.countryCode} timed out (-1ms) and was removed")
        }
      } finally {
        isPingingHeroNode.value = false
      }
    }
  }
}
