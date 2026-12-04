package com.example.data.repository

import android.content.Context
import com.example.data.local.PreferencesStore
import com.example.data.local.ServerDao
import com.example.data.local.ServerNodeEntity
import com.example.data.local.SyncLogEntity
import com.example.data.local.VoltDatabase
import com.example.data.remote.ConfigFetcher
import com.example.data.remote.GeoIpResolver
import com.example.data.remote.LatencyProbe
import com.example.data.remote.ProbeProgress
import com.example.data.remote.ProbeResult
import com.example.data.remote.V2RayConfigParser
import com.example.data.remote.XrayConfigBuilder
import com.example.domain.model.GeoRegionHelper
import com.example.domain.model.ParsedV2RayConfig
import com.example.domain.model.ServerNode
import com.example.domain.model.SubscriptionFeed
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
  private val geoIpResolver: GeoIpResolver = GeoIpResolver(),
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

    val parsedConfigs = V2RayConfigParser.parseSubscriptionPayload(effectivePayload, maxConfigs = 150)
    if (parsedConfigs.isEmpty()) {
      throw IllegalArgumentException(
        "No valid vmess://, vless://, trojan://, or ss:// config found."
      )
    }

    val tcpResults = latencyProbe.probeBatch(parsedConfigs)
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

    val resolvedIps = fbAlive.map { it.first.resolvedIp }.filter { it.isNotBlank() }.distinct()
    val ipToCountry = geoIpResolver.resolveCountries(resolvedIps)
    val now = System.currentTimeMillis()
    val maxAllowed = preferences.getMaxPingMsOnce()

    val entities =
      fbAlive.map { (tcpResult, fbMs) ->
        val cfg = tcpResult.config
        val geoCode =
          ipToCountry[tcpResult.resolvedIp]
            ?: V2RayConfigParser.extractCountryHintFromRemark(cfg.remark)
        val normCode = GeoRegionHelper.normalizeCountryCode(geoCode)
        val countryName = GeoRegionHelper.countryNameFor(normCode)

        ServerNodeEntity(
          id = cfg.id,
          rawUri = cfg.rawUri,
          protocol = cfg.protocol.name,
          remark = cfg.remark,
          host = cfg.host,
          port = cfg.port,
          resolvedIp = tcpResult.resolvedIp,
          countryCode = normCode,
          countryName = countryName,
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
        purgedCount = deadCount,
        durationMs = duration,
        triggeredBy = "CUSTOM_IMPORT",
        statusMessage =
          "Verified ${entities.size} Facebook node(s) • Rejected $deadCount failed",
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
    val existing = serverDao.getLiveServersOnce()
    if (existing.isEmpty()) {
      return SyncOutcome(0, 0, 0, activeServerStillHealthy = true, fastestServer = null, durationMs = 0)
    }

    val activeId = preferences.getActiveServerIdOnce()
    val isConnected = preferences.isVpnConnectedOnce()
    val maxGoodPing = preferences.getMaxPingMsOnce()

    onStageChange("TCP PRE-SCREEN")
    val parsedList = existing.mapNotNull { V2RayConfigParser.parseSingleUri(it.rawUri) }
    val tcpResults = latencyProbe.probeBatch(parsedList)
    val tcpAlive = tcpResults.filter { it.isAlive }.sortedBy { it.latencyMs }

    onStageChange(
      if (maxGoodPing > 0) "TESTING FACEBOOK <${maxGoodPing}MS" else "TESTING FACEBOOK ACCESS"
    )
    val fbResults = probeFacebookBatch(tcpAlive, maxGoodPingMs = maxGoodPing, onProgress = onProgress)
    val now = System.currentTimeMillis()

    val survivingMap = HashMap<String, ServerNodeEntity>()
    val existingById = existing.associateBy { it.id }

    for ((tcpRes, fbMs) in fbResults) {
      if (fbMs > 0) {
        val prev = existingById[tcpRes.config.id]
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
    val purgedCount = (existing.size - underLimit.size).coerceAtLeast(0)
    val activeNode = activeId?.let { survivingMap[it] }
    val activeHealthy =
      if (!isConnected || activeId == null) true
      else activeNode != null && (maxGoodPing <= 0 || activeNode.latencyMs < maxGoodPing)
    val duration = System.currentTimeMillis() - startMs

    preferences.recordSyncCompleted(now, purgedCount)
    serverDao.insertSyncLog(
      SyncLogEntity(
        timestamp = now,
        feedName = "FB RE-PROBE",
        fetchedCount = existing.size,
        liveCount = underLimit.size,
        purgedCount = purgedCount,
        durationMs = duration,
        triggeredBy = "PING_SWEEP",
        statusMessage =
          if (maxGoodPing > 0) "Facebook OK: ${underLimit.size} (<${maxGoodPing}ms) • Purged $purgedCount"
          else "Facebook OK: ${underLimit.size} • Purged $purgedCount",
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
    )
  }

  suspend fun syncAndBenchmark(
    triggeredBy: String = "MANUAL",
    feedOverride: SubscriptionFeed? = null,
    onStageChange: (String) -> Unit = {},
    onProgress: (ProbeProgress) -> Unit = {},
  ): SyncOutcome {
    val startMs = System.currentTimeMillis()
    val feed = feedOverride ?: preferences.getSelectedFeedOnce()
    val maxGoodPing = preferences.getMaxPingMsOnce()
    val antiDpiOnly = preferences.isAntiDpiOnlyOnce()

    val activeId = preferences.getActiveServerIdOnce()
    val isConnected = preferences.isVpnConnectedOnce()
    val activeExisting = if (isConnected && activeId != null) serverDao.getServerById(activeId) else null

    onStageChange("FETCHING ${feed.path.uppercase()}")
    val rawPayload = configFetcher.fetchRawSubscription(feed)

    onStageChange("PARSING V2RAY URIS")
    val parsedPrimary = V2RayConfigParser.parseSubscriptionPayload(rawPayload, maxConfigs = 900)
    if (parsedPrimary.isEmpty()) {
      throw IllegalStateException("No valid V2Ray configs found in ${feed.label}")
    }
    var parsedCount = parsedPrimary.size

    // Check active server health independently via Facebook through Xray
    var activeHealthy = true
    var updatedActiveEntity: ServerNodeEntity? = null
    if (activeExisting != null) {
      val (ip, activeTcp) = latencyProbe.probeSingle(activeExisting.host, activeExisting.port)
      val activeFbMs =
        if (activeTcp > 0) {
          facebookProxyProbe(
            activeExisting.toDomain().copy(resolvedIp = ip.ifBlank { activeExisting.resolvedIp })
          )
        } else {
          -1
        }
      if (activeFbMs > 0) {
        activeHealthy = maxGoodPing <= 0 || activeFbMs < maxGoodPing
        updatedActiveEntity =
          activeExisting.copy(
            resolvedIp = ip.ifBlank { activeExisting.resolvedIp },
            latencyMs = activeFbMs,
            lastCheckedAt = System.currentTimeMillis(),
            facebookVerified = true,
          )
      } else {
        activeHealthy = false
      }
    }

    val primaryPool = selectAntiDpiPool(parsedPrimary, antiDpiOnly)
    onStageChange("TCP PRE-SCREEN")
    val tcpResults = latencyProbe.probeBatch(primaryPool)
    val tcpCandidates = sortCandidatesForAntiDpi(tcpResults).take(MAX_XRAY_VERIFY_CANDIDATES)

    onStageChange(
      if (maxGoodPing > 0) "TESTING FACEBOOK <${maxGoodPing}MS" else "TESTING FACEBOOK ACCESS"
    )
    var fbVerified =
      probeFacebookBatch(tcpCandidates, maxGoodPingMs = maxGoodPing, onProgress = onProgress)
        .filter { it.second > 0 }

    if (
      fbVerified.isEmpty() &&
        (feed == SubscriptionFeed.ALL_CONFIGS || feed == SubscriptionFeed.SUB_1)
    ) {
      onStageChange("FALLBACK: SCANNING VLESS REALITY/TLS")
      val vlessRaw =
        runCatching { configFetcher.fetchRawSubscription(SubscriptionFeed.VLESS_ONLY) }.getOrNull()
      if (!vlessRaw.isNullOrBlank()) {
        val parsedVless = V2RayConfigParser.parseSubscriptionPayload(vlessRaw, maxConfigs = 600)
        if (parsedVless.isNotEmpty()) {
          parsedCount = maxOf(parsedCount, parsedVless.size)
          val vlessPool = selectAntiDpiPool(parsedVless, antiDpiOnly)
          val vlessTcp = latencyProbe.probeBatch(vlessPool)
          val vlessCandidates =
            sortCandidatesForAntiDpi(vlessTcp).take(MAX_FALLBACK_VERIFY_CANDIDATES)
          if (vlessCandidates.isNotEmpty()) {
            fbVerified =
              probeFacebookBatch(vlessCandidates, maxGoodPingMs = maxGoodPing, onProgress = onProgress)
                .filter { it.second > 0 }
          }
        }
      }
    }

    onStageChange("GEO-TAGGING IPS")
    val resolvedIps = fbVerified.map { it.first.resolvedIp }.filter { it.isNotBlank() }.distinct()
    val ipToCountry = geoIpResolver.resolveCountries(resolvedIps)

    val now = System.currentTimeMillis()
    val entityMap = LinkedHashMap<String, ServerNodeEntity>()

    for ((tcpRes, fbMs) in fbVerified) {
      val cfg = tcpRes.config
      val geoCode =
        ipToCountry[tcpRes.resolvedIp]
          ?: V2RayConfigParser.extractCountryHintFromRemark(cfg.remark)
      val normCode = GeoRegionHelper.normalizeCountryCode(geoCode)
      val countryName = GeoRegionHelper.countryNameFor(normCode)

      entityMap[cfg.id] =
        ServerNodeEntity(
          id = cfg.id,
          rawUri = cfg.rawUri,
          protocol = cfg.protocol.name,
          remark = cfg.remark,
          host = cfg.host,
          port = cfg.port,
          resolvedIp = tcpRes.resolvedIp,
          countryCode = normCode,
          countryName = countryName,
          latencyMs = fbMs,
          transport = cfg.transport,
          tlsSecurity = cfg.tlsSecurity,
          sni = cfg.sni,
          path = cfg.path,
          userIdOrPassword = cfg.userIdOrPassword,
          encryptionOrMethod = cfg.encryptionOrMethod,
          lastCheckedAt = now,
          facebookVerified = true,
        )
    }

    val customEntities = serverDao.getCustomServersOnce()
    val liveCustomEntities = ArrayList<ServerNodeEntity>()
    if (customEntities.isNotEmpty()) {
      val customParsed = customEntities.mapNotNull { V2RayConfigParser.parseSingleUri(it.rawUri) }
      val customTcpAlive = latencyProbe.probeBatch(customParsed).filter { it.isAlive }
      val customFbMap =
        probeFacebookBatch(customTcpAlive, maxGoodPingMs = maxGoodPing)
          .associate { it.first.config.id to (it.first.resolvedIp to it.second) }
      val customNow = System.currentTimeMillis()
      for (custom in customEntities) {
        val pair = customFbMap[custom.id]
        if (pair != null && pair.second > 0) {
          liveCustomEntities.add(
            custom.copy(
              resolvedIp = pair.first.ifBlank { custom.resolvedIp },
              latencyMs = pair.second,
              lastCheckedAt = customNow,
              isCustom = true,
              facebookVerified = true,
            )
          )
        }
      }
    }

    if (updatedActiveEntity != null && !entityMap.containsKey(updatedActiveEntity.id)) {
      entityMap[updatedActiveEntity.id] = updatedActiveEntity
    } else if (!activeHealthy && activeExisting != null) {
      entityMap.remove(activeExisting.id)
    }

    val finalEntities = entityMap.values.sortedBy { it.latencyMs }
    serverDao.replaceFetchedServers(fetchedNodes = finalEntities, customNodes = liveCustomEntities)

    val mergedAll = (finalEntities + liveCustomEntities).associateBy { it.id }.values
    val mergedGood =
      if (maxGoodPing > 0) mergedAll.filter { it.latencyMs < maxGoodPing } else mergedAll.toList()
    val goodCount = mergedGood.size
    val purgedCount = (parsedCount - goodCount).coerceAtLeast(0)
    val duration = System.currentTimeMillis() - startMs
    preferences.recordSyncCompleted(now, purgedCount)

    serverDao.insertSyncLog(
      SyncLogEntity(
        timestamp = now,
        feedName = feed.label,
        fetchedCount = parsedCount,
        liveCount = goodCount,
        purgedCount = purgedCount,
        durationMs = duration,
        triggeredBy = triggeredBy,
        statusMessage =
          if (maxGoodPing > 0) "Facebook OK: $goodCount (<${maxGoodPing}ms) / $parsedCount • Purged $purgedCount"
          else "Facebook OK: $goodCount / $parsedCount • Purged $purgedCount",
      )
    )
    pruneExpiredAuditLogs(now)

    val overallFastest = mergedGood.minByOrNull { it.latencyMs }?.toDomain()

    return SyncOutcome(
      fetchedCount = parsedCount,
      liveCount = goodCount,
      purgedCount = purgedCount,
      activeServerStillHealthy = activeHealthy,
      fastestServer = overallFastest,
      durationMs = duration,
    )
  }

  private fun selectAntiDpiPool(
    configs: List<ParsedV2RayConfig>,
    antiDpiOnly: Boolean,
  ): List<ParsedV2RayConfig> {
    if (!antiDpiOnly) return configs
    val encryptedPool = configs.filter { XrayConfigBuilder.antiDpiScore(it) > 0 }
    return if (encryptedPool.size >= 20) encryptedPool else configs
  }

  private fun sortCandidatesForAntiDpi(tcpResults: List<ProbeResult>): List<ProbeResult> =
    tcpResults
      .filter { it.isAlive && it.latencyMs <= MAX_TCP_PRESCREEN_MS }
      .sortedWith(
        compareByDescending<ProbeResult> { XrayConfigBuilder.antiDpiScore(it.config) >= 70 }
          .thenByDescending { XrayConfigBuilder.antiDpiScore(it.config) }
          .thenBy { it.latencyMs }
      )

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
      countryCode = "XX",
      countryName = "Unknown Region",
      regionGroup = GeoRegionHelper.regionGroupFor("XX"),
      latencyMs = tcpPing,
      transport = transport,
      tlsSecurity = tlsSecurity,
      sni = sni,
      path = path,
      userIdOrPassword = userIdOrPassword,
      encryptionOrMethod = encryptionOrMethod,
      lastCheckedAt = System.currentTimeMillis(),
      isCustom = false,
      facebookVerified = false,
    )

  companion object {
    const val AUDIT_LOG_RETENTION_MS = 24L * 60L * 60L * 1000L
    const val DEFAULT_MAX_GOOD_PING_MS = 0
    private const val MAX_TCP_PRESCREEN_MS = 500
    private const val MAX_XRAY_VERIFY_CANDIDATES = 96
    private const val MAX_FALLBACK_VERIFY_CANDIDATES = 64
    private const val MAX_CUSTOM_IMPORT_CANDIDATES = 64
    private const val XRAY_PROBE_CONCURRENCY = 4

    fun create(context: Context): ServerRepository {
      val appCtx = context.applicationContext
      XrayCoreController.ensureInitialized(appCtx)
      val db = VoltDatabase.getInstance(appCtx)
      val prefs = PreferencesStore(appCtx)
      return ServerRepository(
        serverDao = db.serverDao(),
        preferences = prefs,
        facebookProxyProbe = { node ->
          withContext(Dispatchers.IO) {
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
