package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface ServerDao {

  @Query("SELECT * FROM server_nodes WHERE latencyMs > 0 ORDER BY latencyMs ASC")
  fun observeLiveServers(): Flow<List<ServerNodeEntity>>

  @Query("SELECT * FROM server_nodes WHERE latencyMs > 0 ORDER BY latencyMs ASC")
  suspend fun getLiveServersOnce(): List<ServerNodeEntity>

  @Query("SELECT * FROM server_nodes WHERE id = :id LIMIT 1")
  suspend fun getServerById(id: String): ServerNodeEntity?

  @Query("SELECT * FROM server_nodes WHERE isCustom = 1 ORDER BY latencyMs ASC")
  suspend fun getCustomServersOnce(): List<ServerNodeEntity>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertAllServers(nodes: List<ServerNodeEntity>)

  @Query("DELETE FROM server_nodes")
  suspend fun clearAllServers()

  @Query("DELETE FROM server_nodes WHERE isCustom = 0")
  suspend fun deleteFetchedServers()

  @Query("DELETE FROM server_nodes WHERE id = :id")
  suspend fun deleteServerById(id: String)

  @Query("DELETE FROM server_nodes WHERE latencyMs <= 0")
  suspend fun purgeDeadServers()

  @Query(
    "SELECT * FROM server_nodes WHERE facebookVerified = 1 AND latencyMs > 0 AND (:maxLatencyMs <= 0 OR latencyMs < :maxLatencyMs) ORDER BY latencyMs ASC LIMIT 1"
  )
  suspend fun getFastestFacebookServerOnce(maxLatencyMs: Int = 0): ServerNodeEntity?

  @Query(
    "SELECT * FROM server_nodes WHERE facebookVerified = 1 AND latencyMs > 0 AND id != :excludedId AND (:maxLatencyMs <= 0 OR latencyMs < :maxLatencyMs) ORDER BY latencyMs ASC LIMIT 1"
  )
  suspend fun getFallbackFacebookServerExcluding(
    excludedId: String,
    maxLatencyMs: Int = 0,
  ): ServerNodeEntity?

  @Query("UPDATE server_nodes SET latencyMs = :latencyMs, lastCheckedAt = :checkedAt WHERE id = :id")
  suspend fun updateLatency(id: String, latencyMs: Int, checkedAt: Long)

  @Query(
    "UPDATE server_nodes SET latencyMs = :latencyMs, facebookVerified = :verified, lastCheckedAt = :checkedAt WHERE id = :id"
  )
  suspend fun updateFacebookLatency(
    id: String,
    latencyMs: Int,
    verified: Boolean,
    checkedAt: Long,
  )

  @Transaction
  suspend fun replaceAllServers(nodes: List<ServerNodeEntity>) {
    clearAllServers()
    if (nodes.isNotEmpty()) {
      insertAllServers(nodes.filter { it.latencyMs > 0 })
    }
  }

  @Transaction
  suspend fun replaceFetchedServers(fetchedNodes: List<ServerNodeEntity>, customNodes: List<ServerNodeEntity>) {
    deleteFetchedServers()
    val merged =
      (fetchedNodes + customNodes)
        .filter { it.latencyMs > 0 }
        .associateBy { it.id }
        .values
        .toList()
    if (merged.isNotEmpty()) {
      insertAllServers(merged)
    }
  }

  @Query("SELECT * FROM sync_logs ORDER BY timestamp DESC LIMIT 25")
  fun observeSyncLogs(): Flow<List<SyncLogEntity>>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertSyncLog(log: SyncLogEntity)

  @Query("DELETE FROM sync_logs WHERE timestamp < :cutoffMs")
  suspend fun deleteSyncLogsOlderThan(cutoffMs: Long)
}
