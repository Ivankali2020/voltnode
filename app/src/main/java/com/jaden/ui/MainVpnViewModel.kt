package com.jaden.ui

import android.app.Application
import android.content.Intent
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jaden.data.local.SyncLogEntity
import com.jaden.data.remote.ProbeProgress
import com.jaden.data.remote.XrayConfigBuilder
import com.jaden.data.repository.ServerRepository
import com.jaden.domain.model.ServerNode
import com.jaden.domain.model.V2RayProtocol
import com.jaden.vpn.TunnelRuntime
import com.jaden.vpn.TunnelState
import com.jaden.vpn.VoltVpnService
import com.jaden.widget.VoltWidgetProvider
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
  val fastestOverall: ServerNode? = null,
  val selectedProtocol: V2RayProtocol? = null,
  val searchQuery: String = "",
  val tunnelState: TunnelState = TunnelState.Disconnected,
  val syncState: SyncBannerState = SyncBannerState.Idle,
  val syncLogs: List<SyncLogEntity> = emptyList(),
  val autoFailoverEnabled: Boolean = true,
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

private data class BaseFilterInputs(
  val protocol: V2RayProtocol?,
  val searchQuery: String,
  val inspectedServer: ServerNode?,
)

private data class TableControlInputs(
  val sortColumn: ServerSortColumn,
  val sortAscending: Boolean,
  val viewMode: ServerViewMode,
  val isPingingHero: Boolean,
)

private data class FilterInputs(
  val protocol: V2RayProtocol?,
  val searchQuery: String,
  val inspectedServer: ServerNode?,
  val sortColumn: ServerSortColumn,
  val sortAscending: Boolean,
  val viewMode: ServerViewMode,
  val isPingingHero: Boolean,
)

private data class PreferenceSyncFlags(
  val autoFailover: Boolean,
  val tlsFragmentEnabled: Boolean,
  val antiDpiOnlyEnabled: Boolean,
)

private data class PreferenceTelemetry(
  val failoverNote: String,
  val isDarkTheme: Boolean,
  val maxPingMs: Int,
)

private data class PreferenceSnapshot(
  val autoFailover: Boolean,
  val tlsFragmentEnabled: Boolean,
  val antiDpiOnlyEnabled: Boolean,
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
    combine(selectedProtocol, searchQuery, inspectedServer) { proto, query, inspected ->
      BaseFilterInputs(proto, query, inspected)
    }

  private val tableControlGroup =
    combine(sortColumn, sortAscending, serverViewMode, isPingingHeroNode) { col, asc, mode, pinging ->
      TableControlInputs(col, asc, mode, pinging)
    }

  private val filterInputsFlow =
    combine(baseFilterGroup, tableControlGroup) { base, table ->
      FilterInputs(
        protocol = base.protocol,
        searchQuery = base.searchQuery,
        inspectedServer = base.inspectedServer,
        sortColumn = table.sortColumn,
        sortAscending = table.sortAscending,
        viewMode = table.viewMode,
        isPingingHero = table.isPingingHero,
      )
    }

  private val preferenceSyncGroup =
    combine(
      repository.preferences.autoFailoverEnabled,
      repository.preferences.tlsFragmentEnabled,
      repository.preferences.antiDpiOnlyEnabled,
    ) { autoFailover, tlsFragment, antiDpiOnly ->
      PreferenceSyncFlags(autoFailover, tlsFragment, antiDpiOnly)
    }

  private val preferenceTelemetryGroup =
    combine(
      repository.preferences.lastFailoverNote,
      repository.preferences.isDarkTheme,
      repository.preferences.maxPingMs,
    ) { failoverNote, isDark, maxPing ->
      PreferenceTelemetry(failoverNote, isDark, maxPing)
    }

  private val preferenceFlow =
    combine(preferenceSyncGroup, preferenceTelemetryGroup) { syncGroup, telGroup ->
      PreferenceSnapshot(
        autoFailover = syncGroup.autoFailover,
        tlsFragmentEnabled = syncGroup.tlsFragmentEnabled,
        antiDpiOnlyEnabled = syncGroup.antiDpiOnlyEnabled,
        failoverNote = telGroup.failoverNote,
        isDarkTheme = telGroup.isDarkTheme,
        maxPingMs = telGroup.maxPingMs,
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

        val q = filters.searchQuery.trim().lowercase()
        val filtered =
          verifiedServers
            .filter { node ->
              val matchProto = filters.protocol == null || node.protocol == filters.protocol
              val matchQuery =
                q.isEmpty() ||
                  node.remark.lowercase().contains(q) ||
                  node.host.lowercase().contains(q) ||
                  node.protocol.label.lowercase().contains(q)
              matchProto && matchQuery
            }
            .let { list ->
              val comparator: Comparator<ServerNode> =
                when (filters.sortColumn) {
                  ServerSortColumn.LATENCY -> compareBy { it.latencyMs }
                  ServerSortColumn.PROTOCOL -> compareBy<ServerNode> { it.protocol.name }.thenBy { it.latencyMs }
                  ServerSortColumn.HOST -> compareBy<ServerNode> { it.host.lowercase() }.thenBy { it.latencyMs }
                }
              if (filters.sortAscending) list.sortedWith(comparator)
              else list.sortedWith(comparator.reversed())
            }

        val inspectedJson =
          filters.inspectedServer
            ?.let { XrayConfigBuilder.buildXrayJson(it, enableTlsFragment = prefs.tlsFragmentEnabled) }
            .orEmpty()

        MainUiState(
          allServers = verifiedServers,
          filteredServers = filtered,
          fastestOverall = verifiedServers.firstOrNull(),
          selectedProtocol = filters.protocol,
          searchQuery = filters.searchQuery,
          tunnelState = tunnel,
          syncState = syncBanner,
          syncLogs = logs,
          autoFailoverEnabled = prefs.autoFailover,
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
      val existing = repository.liveServersFlow.first()
      if (existing.isNotEmpty() && existing.any { it.latencyMs >= 500 || !it.facebookVerified }) {
        recheckExistingPool()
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
        VoltWidgetProvider.refreshAll(getApplication())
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
      val replacementLabel = replacement.remark.ifBlank { replacement.host }
      repository.preferences.setLastFailoverNote(
        "Active node returned -1ms on sweep. Auto-switched to $replacementLabel (${replacement.latencyMs}ms)."
      )
      connectToServer(replacement)
    }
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
    val target = uiState.value.fastestOverall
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

  fun toggleAutoFailover(enabled: Boolean) {
    viewModelScope.launch { repository.preferences.setAutoFailoverEnabled(enabled) }
  }

  fun toggleTlsFragment(enabled: Boolean) {
    viewModelScope.launch { repository.preferences.setTlsFragmentEnabled(enabled) }
  }

  fun toggleAntiDpiOnly(enabled: Boolean) {
    viewModelScope.launch { repository.preferences.setAntiDpiOnlyEnabled(enabled) }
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
        VoltWidgetProvider.refreshAll(getApplication())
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
      VoltWidgetProvider.refreshAll(getApplication())
    }
  }

  fun pingHeroServer(server: ServerNode, onResult: (String) -> Unit) {
    if (isPingingHeroNode.value) return
    viewModelScope.launch {
      isPingingHeroNode.value = true
      val serverLabel = server.remark.ifBlank { server.host }
      try {
        val ping = repository.pingAndRefreshServer(server)
        if (ping > 0) {
          onResult("$serverLabel ping: ${ping}ms")
        } else {
          val tunnel = TunnelRuntime.state.value
          if (tunnel is TunnelState.Connected && tunnel.server.id == server.id) {
            val replacement = repository.getFastestServer()
            if (repository.preferences.isAutoFailoverOnce() && replacement != null) {
              val replacementLabel = replacement.remark.ifBlank { replacement.host }
              repository.preferences.setLastFailoverNote(
                "Ping check hit -1ms. Switched to $replacementLabel (${replacement.latencyMs}ms)."
              )
              connectToServer(replacement)
            } else {
              disconnectTunnel()
            }
          }
          onResult("$serverLabel timed out (-1ms) and was removed")
        }
      } finally {
        isPingingHeroNode.value = false
      }
    }
  }
}
