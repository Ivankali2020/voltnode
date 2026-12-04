package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.domain.model.GeoRegionHelper
import com.example.domain.model.ServerNode
import com.example.domain.model.V2RayProtocol

@Entity(tableName = "server_nodes")
data class ServerNodeEntity(
  @PrimaryKey val id: String,
  val rawUri: String,
  val protocol: String,
  val remark: String,
  val host: String,
  val port: Int,
  val resolvedIp: String,
  val countryCode: String,
  val countryName: String,
  val latencyMs: Int,
  val transport: String,
  val tlsSecurity: String,
  val sni: String,
  val path: String,
  val userIdOrPassword: String,
  val encryptionOrMethod: String,
  val lastCheckedAt: Long,
  val isCustom: Boolean = false,
  val facebookVerified: Boolean = false,
) {
  fun toDomain(): ServerNode {
    val proto =
      runCatching { V2RayProtocol.valueOf(protocol) }.getOrDefault(V2RayProtocol.VLESS)
    val normCode = GeoRegionHelper.normalizeCountryCode(countryCode)
    return ServerNode(
      id = id,
      rawUri = rawUri,
      protocol = proto,
      remark = remark,
      host = host,
      port = port,
      resolvedIp = resolvedIp,
      countryCode = normCode,
      countryName = countryName,
      regionGroup = GeoRegionHelper.regionGroupFor(normCode),
      latencyMs = latencyMs,
      transport = transport,
      tlsSecurity = tlsSecurity,
      sni = sni,
      path = path,
      userIdOrPassword = userIdOrPassword,
      encryptionOrMethod = encryptionOrMethod,
      lastCheckedAt = lastCheckedAt,
      isCustom = isCustom,
      facebookVerified = facebookVerified,
    )
  }

  companion object {
    fun fromDomain(node: ServerNode): ServerNodeEntity =
      ServerNodeEntity(
        id = node.id,
        rawUri = node.rawUri,
        protocol = node.protocol.name,
        remark = node.remark,
        host = node.host,
        port = node.port,
        resolvedIp = node.resolvedIp,
        countryCode = node.countryCode,
        countryName = node.countryName,
        latencyMs = node.latencyMs,
        transport = node.transport,
        tlsSecurity = node.tlsSecurity,
        sni = node.sni,
        path = node.path,
        userIdOrPassword = node.userIdOrPassword,
        encryptionOrMethod = node.encryptionOrMethod,
        lastCheckedAt = node.lastCheckedAt,
        isCustom = node.isCustom,
        facebookVerified = node.facebookVerified,
      )
  }
}

@Entity(tableName = "sync_logs")
data class SyncLogEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  val timestamp: Long,
  val feedName: String,
  val fetchedCount: Int,
  val liveCount: Int,
  val purgedCount: Int,
  val durationMs: Long,
  val triggeredBy: String,
  val statusMessage: String,
)
