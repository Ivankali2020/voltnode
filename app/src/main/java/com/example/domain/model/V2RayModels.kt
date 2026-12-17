package com.example.domain.model

enum class V2RayProtocol(val label: String) {
  VMESS("VMESS"),
  VLESS("VLESS"),
  TROJAN("TROJAN"),
  SS("SS"),
}

data class ParsedV2RayConfig(
  val id: String,
  val rawUri: String,
  val protocol: V2RayProtocol,
  val remark: String,
  val host: String,
  val port: Int,
  val userIdOrPassword: String,
  val transport: String,
  val tlsSecurity: String,
  val sni: String,
  val path: String,
  val encryptionOrMethod: String,
)

data class ServerNode(
  val id: String,
  val rawUri: String,
  val protocol: V2RayProtocol,
  val remark: String,
  val host: String,
  val port: Int,
  val resolvedIp: String,
  val latencyMs: Int,
  val transport: String,
  val tlsSecurity: String,
  val sni: String,
  val path: String,
  val userIdOrPassword: String,
  val encryptionOrMethod: String,
  val lastCheckedAt: Long,
  val facebookVerified: Boolean = false,
)
