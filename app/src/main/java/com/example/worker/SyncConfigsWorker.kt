package com.example.worker

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.data.repository.ServerRepository
import com.example.vpn.VoltVpnService
import java.util.concurrent.TimeUnit

class SyncConfigsWorker(
  appContext: Context,
  workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {

  override suspend fun doWork(): Result {
    val repository = ServerRepository.create(applicationContext)
    return try {
      val outcome = repository.syncAndBenchmark(triggeredBy = "PERIODIC_15M")
      val isConnected = repository.preferences.isVpnConnectedOnce()
      val autoFailover = repository.preferences.isAutoFailoverOnce()

      if (isConnected && !outcome.activeServerStillHealthy && autoFailover) {
        val nextFastest = outcome.fastestServer
        if (nextFastest != null) {
          repository.preferences.setLastFailoverNote(
            "Auto-switched to ${nextFastest.countryCode} (${nextFastest.latencyMs}ms) after active node returned -1ms"
          )
          val switchIntent =
            Intent(applicationContext, VoltVpnService::class.java).apply {
              action = VoltVpnService.ACTION_CONNECT
              putExtra(VoltVpnService.EXTRA_SERVER_ID, nextFastest.id)
            }
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            applicationContext.startForegroundService(switchIntent)
          } else {
            applicationContext.startService(switchIntent)
          }
        }
      }
      Result.success()
    } catch (_: Throwable) {
      if (runAttemptCount < 2) Result.retry() else Result.failure()
    }
  }
}

object SyncScheduler {
  private const val UNIQUE_WORK_NAME = "voltnode_periodic_15m_sync"

  fun schedulePeriodic15mSync(context: Context) {
    val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
    val request =
      PeriodicWorkRequestBuilder<SyncConfigsWorker>(15, TimeUnit.MINUTES)
        .setConstraints(constraints)
        .build()

    WorkManager.getInstance(context)
      .enqueueUniquePeriodicWork(UNIQUE_WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
  }

  fun cancelPeriodicSync(context: Context) {
    WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_WORK_NAME)
  }
}
