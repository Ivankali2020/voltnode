package com.example.data.remote

import com.example.domain.model.ParsedV2RayConfig
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

data class ProbeResult(
  val config: ParsedV2RayConfig,
  val resolvedIp: String,
  val latencyMs: Int,
) {
  val isAlive: Boolean
    get() = latencyMs > 0
}

data class ProbeProgress(
  val completed: Int,
  val total: Int,
  val liveCount: Int,
  val purgedCount: Int,
)

open class LatencyProbe(
  private val timeoutMs: Int = 1200,
  private val maxConcurrency: Int = 32,
) {

  open suspend fun probeSingle(host: String, port: Int): Pair<String, Int> =
    withContext(Dispatchers.IO) {
      if (host.isBlank() || port !in 1..65535) return@withContext "" to -1
      kotlinx.coroutines.withTimeoutOrNull(timeoutMs + 600L) {
        try {
          val address = InetAddress.getByName(host)
          val ip = address.hostAddress.orEmpty()
          val startNs = System.nanoTime()
          Socket().use { socket ->
            socket.connect(InetSocketAddress(address, port), timeoutMs)
          }
          val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).toInt().coerceAtLeast(1)
          ip to elapsedMs
        } catch (_: Throwable) {
          "" to -1
        }
      } ?: ("" to -1)
    }

  open suspend fun probeBatch(
    configs: List<ParsedV2RayConfig>,
    onProgress: (ProbeProgress) -> Unit = {},
  ): List<ProbeResult> = coroutineScope {
    val semaphore = Semaphore(maxConcurrency)
    val completed = AtomicInteger(0)
    val live = AtomicInteger(0)
    val purged = AtomicInteger(0)
    val total = configs.size

    configs
      .map { cfg ->
        async(Dispatchers.IO) {
          semaphore.withPermit {
            val (ip, latency) = probeSingle(cfg.host, cfg.port)
            val done = completed.incrementAndGet()
            val curLive = if (latency > 0) live.incrementAndGet() else live.get()
            val curPurged = if (latency <= 0) purged.incrementAndGet() else purged.get()
            if (done == 1 || done % 3 == 0 || done == total) {
              onProgress(ProbeProgress(done, total, curLive, curPurged))
            }
            ProbeResult(config = cfg, resolvedIp = ip, latencyMs = latency)
          }
        }
      }
      .awaitAll()
  }
}
