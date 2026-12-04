package com.example.domain.model

import java.util.Locale

enum class V2RayProtocol(val label: String) {
  VMESS("VMESS"),
  VLESS("VLESS"),
  TROJAN("TROJAN"),
  SS("SS"),
}

enum class SubscriptionFeed(val label: String, val path: String, val description: String) {
  VLESS_ONLY(
    label = "VLESS Split (Default)",
    path = "Splitted-By-Protocol/vless.txt",
    description = "VLESS Reality & TLS endpoints (recommended for Anti-DPI)",
  ),
  ALL_CONFIGS(
    label = "All Configs",
    path = "All_Configs_Sub.txt",
    description = "Combined mixed V2Ray pool (VMess, VLESS, Trojan, SS)",
  ),
  SUB_1(
    label = "Sub1 Curated",
    path = "Sub1.txt",
    description = "Primary curated multi-protocol subscription slice",
  ),
  VMESS_ONLY(
    label = "VMess Split",
    path = "Splitted-By-Protocol/vmess.txt",
    description = "VMess protocol endpoints only",
  ),
  TROJAN_ONLY(
    label = "Trojan Split",
    path = "Splitted-By-Protocol/trojan.txt",
    description = "Trojan protocol endpoints only",
  );

  fun rawUrl(): String = "https://raw.githubusercontent.com/barry-far/V2ray-Config/main/$path"
}

enum class RegionGroup(val displayName: String, val shortCode: String) {
  AMERICAS("Americas", "AMER"),
  EUROPE("Europe", "EUR"),
  ASIA_PACIFIC("Asia-Pacific", "APAC"),
  MIDDLE_EAST_AFRICA("Middle East & Africa", "MEA"),
  UNKNOWN("Global / Unresolved", "INTL"),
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
  val countryCode: String,
  val countryName: String,
  val regionGroup: RegionGroup,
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
)

data class RegionBucket(
  val countryCode: String,
  val countryName: String,
  val flagEmoji: String,
  val count: Int,
  val fastestMs: Int,
  val regionGroup: RegionGroup,
)

object GeoRegionHelper {
  private val americas =
    setOf("US", "CA", "MX", "BR", "AR", "CL", "CO", "PE", "VE", "EC", "UY", "PA", "CR")
  private val europe =
    setOf(
      "DE",
      "NL",
      "GB",
      "UK",
      "FR",
      "FI",
      "SE",
      "NO",
      "DK",
      "CH",
      "AT",
      "PL",
      "IT",
      "ES",
      "PT",
      "BE",
      "CZ",
      "RO",
      "BG",
      "HU",
      "IE",
      "UA",
      "RU",
      "TR",
      "GR",
      "EE",
      "LV",
      "LT",
      "MD",
      "LU",
      "IS",
    )
  private val asiaPacific =
    setOf(
      "SG",
      "JP",
      "KR",
      "HK",
      "TW",
      "IN",
      "AU",
      "NZ",
      "ID",
      "MY",
      "TH",
      "VN",
      "PH",
      "CN",
      "BD",
      "PK",
      "KH",
      "MM",
    )
  private val mea =
    setOf("AE", "SA", "IL", "QA", "KW", "OM", "BH", "IR", "IQ", "JO", "EG", "ZA", "NG", "KE", "MA")

  fun normalizeCountryCode(code: String?): String {
    val clean = code?.trim()?.uppercase(Locale.ROOT).orEmpty()
    if (clean == "UK") return "GB"
    return if (clean.length == 2 && clean.all { it in 'A'..'Z' }) clean else "XX"
  }

  fun regionGroupFor(countryCode: String): RegionGroup =
    when (normalizeCountryCode(countryCode)) {
      in americas -> RegionGroup.AMERICAS
      in europe -> RegionGroup.EUROPE
      in asiaPacific -> RegionGroup.ASIA_PACIFIC
      in mea -> RegionGroup.MIDDLE_EAST_AFRICA
      else -> RegionGroup.UNKNOWN
    }

  fun countryNameFor(countryCode: String): String {
    val normalized = normalizeCountryCode(countryCode)
    if (normalized == "XX") return "Unknown Region"
    val display = Locale("", normalized).getDisplayCountry(Locale.ENGLISH)
    return if (display.isNullOrBlank()) normalized else display
  }

  fun flagEmojiFor(countryCode: String): String {
    val normalized = normalizeCountryCode(countryCode)
    if (normalized == "XX") return "🌐"
    val first = Character.codePointAt(normalized, 0) - 'A'.code + 0x1F1E6
    val second = Character.codePointAt(normalized, 1) - 'A'.code + 0x1F1E6
    return String(Character.toChars(first)) + String(Character.toChars(second))
  }
}
