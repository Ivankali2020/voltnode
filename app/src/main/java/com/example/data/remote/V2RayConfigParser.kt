package com.example.data.remote

import com.example.domain.model.ParsedV2RayConfig
import com.example.domain.model.V2RayProtocol
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64
import org.json.JSONObject

data class SubscriptionParseResult(
  val configs: List<ParsedV2RayConfig>,
  val invalidRemovedCount: Int,
  val duplicateRemovedCount: Int,
)

object V2RayConfigParser {

  private val supportedPrefixes = listOf("vmess://", "vless://", "trojan://", "ss://")

  fun parseSubscriptionPayload(rawBody: String, maxConfigs: Int = 250): List<ParsedV2RayConfig> =
    parseSubscriptionDetailed(rawBody, maxConfigs).configs

  fun parseSubscriptionDetailed(rawBody: String, maxConfigs: Int = 250): SubscriptionParseResult {
    if (maxConfigs <= 0) return SubscriptionParseResult(emptyList(), 0, 0)
    val decodedText = decodeSubscriptionIfBase64(rawBody)
    val seenIds = HashSet<String>()
    val seenDedupKeys = HashSet<String>()
    val allParsed = ArrayList<ParsedV2RayConfig>()
    var invalidCount = 0
    var duplicateCount = 0

    decodedText.lineSequence().forEach { rawLine ->
      val line = rawLine.trim()
      if (line.isEmpty() || line.startsWith("#")) return@forEach

      val parsed = parseSingleUri(line)
      if (parsed == null || !isValidParsedConfig(parsed)) {
        invalidCount++
        return@forEach
      }

      val key = dedupKey(parsed)
      if (seenIds.add(parsed.id) && seenDedupKeys.add(key)) {
        allParsed.add(parsed)
      } else {
        duplicateCount++
      }
    }

    if (allParsed.size <= maxConfigs) {
      return SubscriptionParseResult(allParsed, invalidCount, duplicateCount)
    }

    val sampled = ArrayList<ParsedV2RayConfig>(maxConfigs)
    val step = allParsed.size.toDouble() / maxConfigs.toDouble()
    for (i in 0 until maxConfigs) {
      val idx = (i * step).toInt().coerceIn(0, allParsed.lastIndex)
      sampled.add(allParsed[idx])
    }
    return SubscriptionParseResult(sampled, invalidCount, duplicateCount)
  }

  fun isValidHost(host: String): Boolean {
    val trimmed = host.trim().trim('[', ']')
    if (trimmed.isEmpty()) return false
    return !trimmed.any { it.isWhitespace() || it == '/' || it == '?' || it == '#' || it == '@' }
  }

  fun isValidParsedConfig(cfg: ParsedV2RayConfig): Boolean {
    if (!isValidHost(cfg.host) || cfg.port !in 1..65535) return false
    val hasCredential =
      when (cfg.protocol) {
        V2RayProtocol.VLESS,
        V2RayProtocol.VMESS,
        V2RayProtocol.TROJAN -> cfg.userIdOrPassword.isNotBlank()
        V2RayProtocol.SS -> cfg.encryptionOrMethod.isNotBlank() && cfg.userIdOrPassword.isNotBlank()
      }
    if (!hasCredential) return false
    if (cfg.tlsSecurity.equals("reality", ignoreCase = true)) {
      val details = extractDetailedParams(cfg.rawUri)
      if (details.publicKey.isBlank()) return false
    }
    return true
  }

  fun dedupKey(cfg: ParsedV2RayConfig): String =
    dedupKey(
      protocol = cfg.protocol.name,
      host = cfg.host,
      port = cfg.port,
      userIdOrPassword = cfg.userIdOrPassword,
      transport = cfg.transport,
      tlsSecurity = cfg.tlsSecurity,
      sni = cfg.sni,
      path = cfg.path,
    )

  fun dedupKey(
    protocol: String,
    host: String,
    port: Int,
    userIdOrPassword: String,
    transport: String,
    tlsSecurity: String,
    sni: String,
    path: String,
  ): String =
    listOf(
      protocol.trim().uppercase(),
      host.trim().lowercase(),
      port.toString(),
      userIdOrPassword.trim(),
      transport.trim().lowercase().ifBlank { "tcp" },
      tlsSecurity.trim().lowercase().ifBlank { "none" },
      sni.trim().lowercase(),
      path.trim(),
    ).joinToString("|")

  internal fun decodeSubscriptionIfBase64(rawBody: String): String {
    val trimmed = rawBody.trim()
    if (trimmed.isEmpty()) return ""
    val hasDirectUri = supportedPrefixes.any { trimmed.contains(it, ignoreCase = true) }
    if (hasDirectUri) return trimmed

    val decoded = safeBase64Decode(trimmed.replace("\n", "").replace("\r", ""))
    return if (decoded != null && supportedPrefixes.any { decoded.contains(it, ignoreCase = true) }) {
      decoded
    } else {
      trimmed
    }
  }

  fun parseSingleUri(uriLine: String): ParsedV2RayConfig? {
    val trimmed = uriLine.trim()
    return when {
      trimmed.startsWith("vmess://", ignoreCase = true) -> parseVmess(trimmed)
      trimmed.startsWith("vless://", ignoreCase = true) -> parseVlessOrTrojan(trimmed, V2RayProtocol.VLESS)
      trimmed.startsWith("trojan://", ignoreCase = true) -> parseVlessOrTrojan(trimmed, V2RayProtocol.TROJAN)
      trimmed.startsWith("ss://", ignoreCase = true) -> parseShadowsocks(trimmed)
      else -> null
    }
  }

  private fun parseVmess(rawUri: String): ParsedV2RayConfig? {
    val payload = rawUri.substring(8).trim()
    val jsonString = safeBase64Decode(payload) ?: return null
    val json = runCatching { JSONObject(jsonString) }.getOrNull() ?: return null

    val host = json.optString("add").trim()
    val port = json.optString("port").toIntOrNull() ?: json.optInt("port", -1)
    val id = json.optString("id").trim()
    if (!isValidHost(host) || port !in 1..65535 || id.isBlank()) return null

    val remark = json.optString("ps").ifBlank { "$host:$port" }
    val net = json.optString("net", "tcp").ifBlank { "tcp" }.lowercase()
    val tls = json.optString("tls", "none").ifBlank { "none" }.lowercase()
    val sni = json.optString("sni").ifBlank { json.optString("host") }
    val path = json.optString("path", "/")
    val scy = json.optString("scy", "auto").ifBlank { "auto" }

    return ParsedV2RayConfig(
      id = deterministicId(V2RayProtocol.VMESS, host, port, id),
      rawUri = rawUri,
      protocol = V2RayProtocol.VMESS,
      remark = sanitizeRemark(remark, host, port),
      host = host,
      port = port,
      userIdOrPassword = id,
      transport = net,
      tlsSecurity = tls,
      sni = sni,
      path = path,
      encryptionOrMethod = scy,
    )
  }

  private fun parseVlessOrTrojan(rawUri: String, protocol: V2RayProtocol): ParsedV2RayConfig? {
    val schemeLen = if (protocol == V2RayProtocol.VLESS) 8 else 9
    val withoutScheme = rawUri.substring(schemeLen)
    val hashIdx = withoutScheme.indexOf('#')
    val fragment = if (hashIdx >= 0) urlDecode(withoutScheme.substring(hashIdx + 1)) else ""
    val body = if (hashIdx >= 0) withoutScheme.substring(0, hashIdx) else withoutScheme

    val queryIdx = body.indexOf('?')
    val authorityPart = if (queryIdx >= 0) body.substring(0, queryIdx) else body
    val rawQuery = if (queryIdx >= 0) body.substring(queryIdx + 1) else ""

    val atIdx = authorityPart.lastIndexOf('@')
    if (atIdx <= 0) return null
    val userInfo = urlDecode(authorityPart.substring(0, atIdx)).trim()
    if (userInfo.isBlank()) return null
    val hostPort = authorityPart.substring(atIdx + 1).trim()
    val (host, port) = splitHostPort(hostPort) ?: return null

    val params = parseQueryParams(rawQuery)
    val transport = params["type"]?.lowercase().orEmpty().ifBlank { "tcp" }
    val security = params["security"]?.lowercase().orEmpty().ifBlank { "none" }
    if (security == "reality" && params["pbk"].orEmpty().trim().isBlank()) return null
    val sni = params["sni"].orEmpty().ifBlank { params["host"].orEmpty() }
    val path =
      params["path"].orEmpty().ifBlank {
        params["serviceName"].orEmpty().ifBlank { params["servicename"].orEmpty() }
      }
    val encryption = params["encryption"].orEmpty().ifBlank {
      if (protocol == V2RayProtocol.VLESS) "none" else "tls"
    }

    return ParsedV2RayConfig(
      id = deterministicId(protocol, host, port, userInfo),
      rawUri = rawUri,
      protocol = protocol,
      remark = sanitizeRemark(fragment, host, port),
      host = host,
      port = port,
      userIdOrPassword = userInfo,
      transport = transport,
      tlsSecurity = security,
      sni = sni,
      path = path,
      encryptionOrMethod = encryption,
    )
  }

  private fun splitHostPort(hostPort: String): Pair<String, Int>? {
    if (hostPort.startsWith("[")) {
      val closeBracket = hostPort.indexOf(']')
      if (closeBracket <= 1) return null
      val host = hostPort.substring(1, closeBracket).trim()
      val rest = hostPort.substring(closeBracket + 1)
      if (!rest.startsWith(":")) return null
      val port = rest.substring(1).trim().toIntOrNull() ?: return null
      if (!isValidHost(host) || port !in 1..65535) return null
      return host to port
    }
    val lastColon = hostPort.lastIndexOf(':')
    if (lastColon <= 0) return null
    val host = hostPort.substring(0, lastColon).trim()
    val port = hostPort.substring(lastColon + 1).toIntOrNull() ?: return null
    if (!isValidHost(host) || port !in 1..65535) return null
    return host to port
  }

  internal data class DetailedUriParams(
    val alterId: Int = 0,
    val transportHost: String = "",
    val headerType: String = "",
    val flow: String = "",
    val fingerprint: String = "",
    val alpn: List<String> = emptyList(),
    val allowInsecure: Boolean = false,
    val publicKey: String = "",
    val shortId: String = "",
    val spiderX: String = "",
    val grpcMode: String = "gun",
    val authority: String = "",
    val xhttpMode: String = "",
    val seed: String = "",
  )

  internal fun extractDetailedParams(rawUri: String): DetailedUriParams {
    val trimmed = rawUri.trim()
    if (trimmed.startsWith("vmess://", ignoreCase = true)) {
      val jsonString = safeBase64Decode(trimmed.substring(8).trim()) ?: return DetailedUriParams()
      val json = runCatching { JSONObject(jsonString) }.getOrNull() ?: return DetailedUriParams()
      val aid = json.optString("aid").toIntOrNull() ?: json.optInt("aid", 0)
      val alpnRaw = json.optString("alpn").trim()
      return DetailedUriParams(
        alterId = aid.coerceAtLeast(0),
        transportHost = json.optString("host").trim(),
        headerType = json.optString("type").trim().lowercase(),
        fingerprint = json.optString("fp").trim(),
        alpn = alpnRaw.split(',').map { it.trim() }.filter { it.isNotEmpty() },
        allowInsecure = json.optBoolean("allowInsecure", false) ||
          json.optString("insecure").equals("true", ignoreCase = true) ||
          json.optString("insecure") == "1",
      )
    }

    val queryIdx = trimmed.indexOf('?')
    if (queryIdx < 0) return DetailedUriParams()
    val hashIdx = trimmed.indexOf('#', startIndex = queryIdx)
    val rawQuery =
      if (hashIdx >= 0) trimmed.substring(queryIdx + 1, hashIdx)
      else trimmed.substring(queryIdx + 1)
    val params = parseQueryParams(rawQuery)
    val alpn =
      params["alpn"]
        ?.split(',')
        ?.map { it.trim() }
        ?.filter { it.isNotEmpty() }
        .orEmpty()
    val insecureFlag =
      params["allowInsecure"]?.lowercase() in setOf("1", "true") ||
        params["insecure"]?.lowercase() in setOf("1", "true")
    return DetailedUriParams(
      transportHost = params["host"].orEmpty().trim(),
      headerType = params["headerType"]?.trim()?.lowercase().orEmpty(),
      flow = params["flow"].orEmpty().trim(),
      fingerprint = params["fp"].orEmpty().trim(),
      alpn = alpn,
      allowInsecure = insecureFlag,
      publicKey = params["pbk"].orEmpty().trim(),
      shortId = params["sid"].orEmpty().trim(),
      spiderX = params["spx"].orEmpty().trim(),
      grpcMode = params["mode"]?.trim()?.lowercase().orEmpty().ifBlank { "gun" },
      authority = params["authority"].orEmpty().trim(),
      xhttpMode = params["mode"].orEmpty().trim(),
      seed = params["seed"].orEmpty().trim(),
    )
  }

  private fun parseShadowsocks(rawUri: String): ParsedV2RayConfig? {
    val withoutScheme = rawUri.substring(5)
    val hashIdx = withoutScheme.indexOf('#')
    val remark = if (hashIdx >= 0) urlDecode(withoutScheme.substring(hashIdx + 1)) else ""
    val body = if (hashIdx >= 0) withoutScheme.substring(0, hashIdx) else withoutScheme
    val cleanBody = body.substringBefore('?')

    var method = "chacha20-ietf-poly1305"
    var password = ""
    var host = ""
    var port = -1

    if (cleanBody.contains("@")) {
      val userPart = cleanBody.substringBefore("@")
      val hostPort = cleanBody.substringAfter("@")
      val decodedUser = safeBase64Decode(userPart) ?: userPart
      method = decodedUser.substringBefore(":", method)
      password = decodedUser.substringAfter(":", "")

      val lastColon = hostPort.lastIndexOf(':')
      if (lastColon > 0) {
        host = hostPort.substring(0, lastColon).trim('[', ']')
        port = hostPort.substring(lastColon + 1).toIntOrNull() ?: -1
      }
    } else {
      val decoded = safeBase64Decode(cleanBody) ?: return null
      val atIdx = decoded.lastIndexOf('@')
      if (atIdx <= 0) return null
      val cred = decoded.substring(0, atIdx)
      val hostPort = decoded.substring(atIdx + 1)
      method = cred.substringBefore(":", method)
      password = cred.substringAfter(":", "")
      val lastColon = hostPort.lastIndexOf(':')
      if (lastColon > 0) {
        host = hostPort.substring(0, lastColon).trim('[', ']')
        port = hostPort.substring(lastColon + 1).toIntOrNull() ?: -1
      }
    }

    if (!isValidHost(host) || port !in 1..65535 || method.isBlank() || password.isBlank()) return null

    return ParsedV2RayConfig(
      id = deterministicId(V2RayProtocol.SS, host, port, password),
      rawUri = rawUri,
      protocol = V2RayProtocol.SS,
      remark = sanitizeRemark(remark, host, port),
      host = host,
      port = port,
      userIdOrPassword = password,
      transport = "tcp",
      tlsSecurity = "none",
      sni = "",
      path = "",
      encryptionOrMethod = method,
    )
  }


  private fun parseQueryParams(rawQuery: String): Map<String, String> {
    if (rawQuery.isBlank()) return emptyMap()
    return rawQuery
      .split('&')
      .mapNotNull { pair ->
        val idx = pair.indexOf('=')
        if (idx <= 0) null
        else urlDecode(pair.substring(0, idx)) to urlDecode(pair.substring(idx + 1))
      }
      .toMap()
  }

  private fun urlDecode(value: String): String =
    runCatching { URLDecoder.decode(value, StandardCharsets.UTF_8.name()) }.getOrDefault(value)

  private fun sanitizeRemark(remark: String, host: String, port: Int): String {
    val clean = remark.trim()
    return if (clean.isBlank()) "$host:$port" else clean.take(64)
  }

  private fun safeBase64Decode(input: String): String? {
    val normalized =
      input
        .trim()
        .replace('-', '+')
        .replace('_', '/')
        .let { s ->
          val rem = s.length % 4
          if (rem == 0) s else s + "=".repeat(4 - rem)
        }
    return runCatching {
        val bytes = Base64.getDecoder().decode(normalized)
        String(bytes, StandardCharsets.UTF_8)
      }
      .getOrNull()
  }

  private fun deterministicId(
    protocol: V2RayProtocol,
    host: String,
    port: Int,
    secret: String,
  ): String {
    val raw = "${protocol.name}:${host.lowercase()}:$port:${secret.take(16)}"
    val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray())
    return digest.take(12).joinToString("") { "%02x".format(it) }
  }
}
