package com.example.data.repository

import android.content.Context
import com.example.data.local.PreferencesStore
import com.example.data.local.ServerDao
import com.example.data.local.ServerNodeEntity
import com.example.data.local.SyncLogEntity
import com.example.data.local.VoltDatabase
import com.example.data.remote.ConfigFetcher
import com.example.data.remote.LatencyProbe
import com.example.data.remote.ProbeProgress
import com.example.data.remote.ProbeResult
import com.example.data.remote.V2RayConfigParser
import com.example.data.remote.XrayConfigBuilder
import com.example.domain.model.ParsedV2RayConfig
import com.example.domain.model.ServerNode
import com.example.vpn.TunnelRuntime
import com.example.vpn.TunnelState
import com.example.vpn.XrayCoreController
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

data class SyncOutcome(
  val fetchedCount: Int,
  val liveCount: Int,
  val purgedCount: Int,
  val activeServerStillHealthy: Boolean,
  val fastestServer: ServerNode?,
  val durationMs: Long,
  val retainedOldCount: Int = 0,
  val removedDuplicateCount: Int = 0,
  val removedInvalidCount: Int = 0,
)

data class CustomImportOutcome(
  val parsedCount: Int,
  val importedServers: List<ServerNode>,
  val rejectedDeadCount: Int,
  val slowCount: Int = 0,
)

class ServerRepository(
  private val serverDao: ServerDao,
  val preferences: PreferencesStore,
  private val configFetcher: ConfigFetcher = ConfigFetcher(),
  private val latencyProbe: LatencyProbe = LatencyProbe(),
  private val facebookProxyProbe: suspend (ServerNode) -> Int = { node -> node.latencyMs },
  private val facebookBatchProbe:
    (suspend (nodes: List<ServerNode>, onNodeDone: suspend (ServerNode, Int) -> Unit) -> Map<String, Int>)? =
    null,
) {

  val liveServersFlow: Flow<List<ServerNode>> =
    serverDao.observeLiveServers().map { list -> list.map { it.toDomain() } }

  val syncLogsFlow: Flow<List<SyncLogEntity>> = serverDao.observeSyncLogs()

  suspend fun getServerById(id: String): ServerNode? = serverDao.getServerById(id)?.toDomain()

  suspend fun getFastestServer(): ServerNode? {
    val maxPing = preferences.getMaxPingMsOnce()
    return serverDao.getFastestFacebookServerOnce(maxPing)?.toDomain()
  }

  suspend fun getFallbackServerExcluding(excludedId: String): ServerNode? {
    val maxPing = preferences.getMaxPingMsOnce()
    return serverDao.getFallbackFacebookServerExcluding(excludedId, maxPing)?.toDomain()
  }

  suspend fun deleteCustomServer(serverId: String) {
    serverDao.deleteServerById(serverId)
  }

  suspend fun pruneExpiredAuditLogs(nowMs: Long = System.currentTimeMillis()) {
    serverDao.deleteSyncLogsOlderThan(nowMs - AUDIT_LOG_RETENTION_MS)
  }

  suspend fun pingAndRefreshServer(server: ServerNode): Int {
    if (!XrayConfigBuilder.isProbeableConfig(server)) {
      serverDao.deleteServerById(server.id)
      return -1
    }
    val (ip, tcpPing) = latencyProbe.probeSingle(server.host, server.port)
    if (tcpPing <= 0) {
      serverDao.deleteServerById(server.id)
      return -1
    }
    val fbPing = facebookProxyProbe(server.copy(resolvedIp = ip.ifBlank { server.resolvedIp }))
    val now = System.currentTimeMillis()
    if (fbPing > 0) {
      serverDao.updateFacebookLatency(server.id, fbPing, verified = true, checkedAt = now)
      val current = TunnelRuntime.state.value
      if (current is TunnelState.Connected && current.server.id == server.id) {
        val updatedNode =
          current.server.copy(
            resolvedIp = ip.ifBlank { current.server.resolvedIp },
            latencyMs = fbPing,
            lastCheckedAt = now,
            facebookVerified = true,
          )
        TunnelRuntime.update(current.copy(server = updatedNode, liveLatencyMs = fbPing))
      }
      return fbPing
    } else {
      serverDao.deleteServerById(server.id)
      return -1
    }
  }

  suspend fun importCustomConfigs(rawPayload: String): CustomImportOutcome {
    val startMs = System.currentTimeMillis()
    val trimmedInput = rawPayload.trim()
    val effectivePayload =
      if (
        (trimmedInput.startsWith("http://", ignoreCase = true) ||
          trimmedInput.startsWith("https://", ignoreCase = true)) &&
          !trimmedInput.contains('\n')
      ) {
        configFetcher.fetchRawUrl(trimmedInput)
      } else {
        rawPayload
      }

    val parseResult = V2RayConfigParser.parseSubscriptionDetailed(effectivePayload, maxConfigs = 150)
    val parsedConfigs = parseResult.configs
    if (parsedConfigs.isEmpty()) {
      throw IllegalArgumentException(
        "No valid vmess://, vless://, trojan://, or ss:// config found."
      )
    }

    val candidatePool = selectAntiDpiPool(parsedConfigs, preferences.isAntiDpiOnlyOnce())
    val tcpResults = latencyProbe.probeBatch(candidatePool)
    val tcpAlive =
      tcpResults
        .filter { it.isAlive }
        .sortedWith(
          compareByDescending<ProbeResult> { XrayConfigBuilder.antiDpiScore(it.config) >= 70 }
            .thenByDescending { XrayConfigBuilder.antiDpiScore(it.config) }
            .thenBy { it.latencyMs }
        )
        .take(MAX_CUSTOM_IMPORT_CANDIDATES)
    if (tcpAlive.isEmpty()) {
      throw IllegalStateException("Custom endpoint timed out on TCP (-1ms) and was removed.")
    }

    val verifiedResults = probeFacebookBatch(tcpAlive, maxGoodPingMs = preferences.getMaxPingMsOnce())
    val fbAlive = verifiedResults.filter { it.second > 0 }
    val deadCount = parsedConfigs.size - fbAlive.size

    if (fbAlive.isEmpty()) {
      throw IllegalStateException(
        "TCP reached host, but Facebook failed to open through Xray. Node rejected."
      )
    }

    val now = System.currentTimeMillis()
    val maxAllowed = preferences.getMaxPingMsOnce()

    val entities =
      fbAlive.map { (tcpResult, fbMs) ->
        val cfg = tcpResult.config

        ServerNodeEntity(
          id = cfg.id,
          rawUri = cfg.rawUri,
          protocol = cfg.protocol.name,
          remark = cfg.remark,
          host = cfg.host,
          port = cfg.port,
          resolvedIp = tcpResult.resolvedIp,
          latencyMs = fbMs,
          transport = cfg.transport,
          tlsSecurity = cfg.tlsSecurity,
          sni = cfg.sni,
          path = cfg.path,
          userIdOrPassword = cfg.userIdOrPassword,
          encryptionOrMethod = cfg.encryptionOrMethod,
          lastCheckedAt = now,
          isCustom = true,
          facebookVerified = true,
        )
      }

    // Remove any pre-existing non-custom/duplicate row matching the imported dedupKey
    val importedKeys = entities.map { dedupKeyOf(it) }.toSet()
    val importedIds = entities.map { it.id }.toSet()
    val existingDuplicates =
      serverDao.getAllServersOnce().filter { existing ->
        existing.id !in importedIds && dedupKeyOf(existing) in importedKeys
      }
    existingDuplicates.forEach { dup -> serverDao.deleteServerById(dup.id) }

    serverDao.insertAllServers(entities)
    val slowCount =
      if (maxAllowed > 0) entities.count { it.latencyMs >= maxAllowed } else 0

    val duration = System.currentTimeMillis() - startMs
    serverDao.insertSyncLog(
      SyncLogEntity(
        timestamp = now,
        feedName = "QR / CLIPBOARD",
        fetchedCount = parsedConfigs.size,
        liveCount = entities.size - slowCount,
        purgedCount = deadCount + parseResult.invalidRemovedCount,
        durationMs = duration,
        triggeredBy = "CUSTOM_IMPORT",
        statusMessage =
          "Verified ${entities.size} Facebook node(s) • Rejected $deadCount failed, ${parseResult.duplicateRemovedCount} dup",
      )
    )
    pruneExpiredAuditLogs(now)

    return CustomImportOutcome(
      parsedCount = parsedConfigs.size,
      importedServers = entities.map { it.toDomain() },
      rejectedDeadCount = deadCount,
      slowCount = slowCount,
    )
  }

  suspend fun recheckLivePool(
    onProgress: (ProbeProgress) -> Unit = {},
    onStageChange: (String) -> Unit = {},
  ): SyncOutcome {
    val startMs = System.currentTimeMillis()
    val existing = serverDao.getAllServersOnce()
    if (existing.isEmpty()) {
      return SyncOutcome(0, 0, 0, activeServerStillHealthy = true, fastestServer = null, durationMs = 0)
    }

    val activeId = preferences.getActiveServerIdOnce()
    val isConnected = preferences.isVpnConnectedOnce()
    val maxGoodPing = preferences.getMaxPingMsOnce()

    val validById = LinkedHashMap<String, ServerNodeEntity>()
    val seenDedupKeys = HashSet<String>()
    val parsedToProbe = ArrayList<ParsedV2RayConfig>()
    var removedInvalid = 0
    var removedDuplicate = 0

    val prioritizedExisting =
      existing.sortedBy { if (it.latencyMs > 0) it.latencyMs else Int.MAX_VALUE }
    for (entity in prioritizedExisting) {
      val parsed = V2RayConfigParser.parseSingleUri(entity.rawUri)
      if (
        parsed == null ||
          !V2RayConfigParser.isValidParsedConfig(parsed) ||
          !XrayConfigBuilder.isProbeableConfig(entity.toDomain())
      ) {
        removedInvalid++
        continue
      }
      val key = V2RayConfigParser.dedupKey(parsed)
      if (!validById.containsKey(entity.id) && seenDedupKeys.add(key)) {
        validById[entity.id] = entity
        parsedToProbe.add(parsed)
      } else {
        removedDuplicate++
      }
    }

    onStageChange("TCP PRE-SCREEN")
    val tcpResults = latencyProbe.probeBatch(parsedToProbe)
    val tcpAlive = tcpResults.filter { it.isAlive }.sortedBy { it.latencyMs }

    onStageChange(
      if (maxGoodPing > 0) "TESTING FACEBOOK <${maxGoodPing}MS" else "TESTING FACEBOOK ACCESS"
    )
    val fbResults = probeFacebookBatch(tcpAlive, maxGoodPingMs = maxGoodPing, onProgress = onProgress)
    val now = System.currentTimeMillis()

    val survivingMap = HashMap<String, ServerNodeEntity>()
    for ((tcpRes, fbMs) in fbResults) {
      if (fbMs > 0) {
        val prev = validById[tcpRes.config.id]
        if (prev != null) {
          survivingMap[prev.id] =
            prev.copy(
              resolvedIp = tcpRes.resolvedIp.ifBlank { prev.resolvedIp },
              latencyMs = fbMs,
              lastCheckedAt = now,
              facebookVerified = true,
            )
        }
      }
    }

    val liveEntities = survivingMap.values.sortedBy { it.latencyMs }
    serverDao.replaceAllServers(liveEntities)

    val underLimit =
      if (maxGoodPing > 0) liveEntities.filter { it.latencyMs < maxGoodPing } else liveEntities
    val deadCount = (validById.size - liveEntities.size).coerceAtLeast(0)
    val purgedCount = (existing.size - underLimit.size - removedDuplicate).coerceAtLeast(0)
    val activeNode = activeId?.let { survivingMap[it] }
    val activeHealthy =
      if (!isConnected || activeId == null) true
      else activeNode != null && (maxGoodPing <= 0 || activeNode.latencyMs < maxGoodPing)
    val duration = System.currentTimeMillis() - startMs

    serverDao.insertSyncLog(
      SyncLogEntity(
        timestamp = now,
        feedName = "LOCAL POOL",
        fetchedCount = existing.size,
        liveCount = underLimit.size,
        purgedCount = purgedCount,
        durationMs = duration,
        triggeredBy = "PING_SWEEP",
        statusMessage =
          buildString {
            append("Facebook OK: ${underLimit.size}")
            if (maxGoodPing > 0) append(" (<${maxGoodPing}ms)")
            append(" • Removed $removedDuplicate dup, $removedInvalid invalid, $deadCount dead")
          },
      )
    )
    pruneExpiredAuditLogs(now)

    return SyncOutcome(
      fetchedCount = existing.size,
      liveCount = underLimit.size,
      purgedCount = purgedCount,
      activeServerStillHealthy = activeHealthy,
      fastestServer = underLimit.firstOrNull()?.toDomain(),
      durationMs = duration,
      retainedOldCount = underLimit.size,
      removedDuplicateCount = removedDuplicate,
      removedInvalidCount = removedInvalid,
    )
  }

  private fun dedupKeyOf(entity: ServerNodeEntity): String =
    V2RayConfigParser.dedupKey(
      protocol = entity.protocol,
      host = entity.host,
      port = entity.port,
      userIdOrPassword = entity.userIdOrPassword,
      transport = entity.transport,
      tlsSecurity = entity.tlsSecurity,
      sni = entity.sni,
      path = entity.path,
    )

  private fun selectAntiDpiPool(
    configs: List<ParsedV2RayConfig>,
    antiDpiOnly: Boolean,
  ): List<ParsedV2RayConfig> {
    if (!antiDpiOnly) return configs
    val encryptedPool = configs.filter { XrayConfigBuilder.antiDpiScore(it) > 0 }
    return if (encryptedPool.size >= 20) encryptedPool else configs
  }

  private suspend fun probeFacebookBatch(
    tcpResults: List<ProbeResult>,
    maxGoodPingMs: Int,
    onProgress: (ProbeProgress) -> Unit = {},
  ): List<Pair<ProbeResult, Int>> = coroutineScope {
    if (tcpResults.isEmpty()) {
      onProgress(ProbeProgress(0, 0, 0, 0))
      return@coroutineScope emptyList()
    }
    val completed = AtomicInteger(0)
    val live = AtomicInteger(0)
    val purged = AtomicInteger(0)
    val total = tcpResults.size

    if (facebookBatchProbe != null) {
      val probeNodes = tcpResults.map { it.config.toProbeNode(it.resolvedIp, it.latencyMs) }
      val resultMap =
        facebookBatchProbe.invoke(probeNodes) { _, fbLatency ->
          val isGood = fbLatency > 0 && (maxGoodPingMs <= 0 || fbLatency < maxGoodPingMs)
          val done = completed.incrementAndGet()
          val curLive = if (isGood) live.incrementAndGet() else live.get()
          val curPurged = if (!isGood) purged.incrementAndGet() else purged.get()
          if (done == 1 || done % 2 == 0 || done == total) {
            onProgress(ProbeProgress(done, total, curLive, curPurged))
          }
        }
      return@coroutineScope tcpResults.map { tcp ->
        tcp to (resultMap[tcp.config.id] ?: -1)
      }
    }

    val semaphore = Semaphore(XRAY_PROBE_CONCURRENCY)
    tcpResults
      .map { tcp ->
        async(Dispatchers.IO) {
          semaphore.withPermit {
            val probeNode = tcp.config.toProbeNode(tcp.resolvedIp, tcp.latencyMs)
            val fbLatency = facebookProxyProbe(probeNode)
            val isGood =
              fbLatency > 0 && (maxGoodPingMs <= 0 || fbLatency < maxGoodPingMs)
            val done = completed.incrementAndGet()
            val curLive = if (isGood) live.incrementAndGet() else live.get()
            val curPurged = if (!isGood) purged.incrementAndGet() else purged.get()
            if (done == 1 || done % 2 == 0 || done == total) {
              onProgress(ProbeProgress(done, total, curLive, curPurged))
            }
            tcp to fbLatency
          }
        }
      }
      .awaitAll()
  }

  private fun ParsedV2RayConfig.toProbeNode(resolvedIp: String, tcpPing: Int): ServerNode =
    ServerNode(
      id = id,
      rawUri = rawUri,
      protocol = protocol,
      remark = remark,
      host = host,
      port = port,
      resolvedIp = resolvedIp,
      latencyMs = tcpPing,
      transport = transport,
      tlsSecurity = tlsSecurity,
      sni = sni,
      path = path,
      userIdOrPassword = userIdOrPassword,
      encryptionOrMethod = encryptionOrMethod,
      lastCheckedAt = System.currentTimeMillis(),
      facebookVerified = false,
    )

  companion object {
    const val AUDIT_LOG_RETENTION_MS = 24L * 60L * 60L * 1000L
    const val DEFAULT_MAX_GOOD_PING_MS = 0
    private const val MAX_CUSTOM_IMPORT_CANDIDATES = 64
    private const val XRAY_PROBE_CONCURRENCY = 4

    fun create(context: Context): ServerRepository {
      val appCtx = context.applicationContext
      val db = VoltDatabase.getInstance(appCtx)
      val prefs = PreferencesStore(appCtx)
      return ServerRepository(
        serverDao = db.serverDao(),
        preferences = prefs,
        facebookProxyProbe = { node ->
          withContext(Dispatchers.IO) {
            XrayCoreController.ensureInitialized(appCtx)
            val enableFragment = prefs.isTlsFragmentEnabledOnce()
            val tunnel = TunnelRuntime.state.value
            if (tunnel is TunnelState.Connected && tunnel.server.id == node.id) {
              val res = XrayCoreController.probeThroughLocalProxy(httpPort = 10809)
              if (res.facebookReachable) res.latencyMs else -1
            } else {
              XrayCoreController.probeFacebookThroughXray(
                datDir = appCtx.filesDir,
                cacheDir = appCtx.cacheDir,
                node = node,
                timeoutSec = 4,
                enableTlsFragment = enableFragment,
              )
            }
          }
        },
        facebookBatchProbe = { nodes, onNodeDone ->
          withContext(Dispatchers.IO) {
            XrayCoreController.ensureInitialized(appCtx)
            val enableFragment = prefs.isTlsFragmentEnabledOnce()
            XrayCoreController.probeFacebookBatch(
              datDir = appCtx.filesDir,
              cacheDir = appCtx.cacheDir,
              nodes = nodes,
              timeoutMs = 4000,
              enableTlsFragment = enableFragment,
              onNodeDone = onNodeDone,
            )
          }
        },
      )
    }
  }
}
