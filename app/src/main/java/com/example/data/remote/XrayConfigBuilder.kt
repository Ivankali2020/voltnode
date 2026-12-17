package com.example.data.remote

import com.example.domain.model.ParsedV2RayConfig
import com.example.domain.model.ServerNode
import com.example.domain.model.V2RayProtocol
import org.json.JSONArray
import org.json.JSONObject

object XrayConfigBuilder {

  fun buildXrayJson(
    node: ServerNode,
    socksPort: Int = 10808,
    httpPort: Int = 10809,
    enableTlsFragment: Boolean = true,
  ): String {
    val details = V2RayConfigParser.extractDetailedParams(node.rawUri)

    val root = JSONObject()
    root.put("log", JSONObject().put("loglevel", "warning"))

    root.put(
      "dns",
      JSONObject()
        .put(
          "servers",
          JSONArray()
            .put("tcp://1.1.1.1")
            .put("tcp://8.8.8.8")
            .put("1.1.1.1"),
        )
        .put("queryStrategy", "UseIPv4"),
    )

    val inbounds =
      JSONArray()
        .put(
          JSONObject()
            .put("tag", "socks-in")
            .put("port", socksPort)
            .put("listen", "127.0.0.1")
            .put("protocol", "socks")
            .put(
              "settings",
              JSONObject()
                .put("auth", "noauth")
                .put("udp", true)
                .put("ip", "127.0.0.1")
                .put("userLevel", 8),
            )
            .put(
              "sniffing",
              JSONObject()
                .put("enabled", true)
                .put("destOverride", JSONArray().put("http").put("tls").put("quic")),
            ),
        )
        .put(
          JSONObject()
            .put("tag", "http-in")
            .put("port", httpPort)
            .put("listen", "127.0.0.1")
            .put("protocol", "http")
            .put("settings", JSONObject().put("userLevel", 8))
            .put(
              "sniffing",
              JSONObject()
                .put("enabled", true)
                .put("destOverride", JSONArray().put("http").put("tls")),
            ),
        )
    root.put("inbounds", inbounds)

    val outbound =
      buildOutbound(
        node = node,
        details = details,
        tag = "proxy",
        enableTlsFragment = enableTlsFragment,
      )

    val outbounds =
      JSONArray()
        .put(outbound)
        .apply {
          if (enableTlsFragment) {
            put(buildFragmentOutbound())
          }
        }
        .put(
          JSONObject()
            .put("tag", "direct")
            .put("protocol", "freedom")
            .put("settings", JSONObject().put("domainStrategy", "UseIPv4")),
        )
        .put(
          JSONObject()
            .put("tag", "block")
            .put("protocol", "blackhole")
            .put("settings", JSONObject().put("response", JSONObject().put("type", "http"))),
        )
        .put(JSONObject().put("tag", "dns-out").put("protocol", "dns"))
    root.put("outbounds", outbounds)

    root.put("routing", buildRouting())

    return root.toString(2)
  }

  fun antiDpiScore(cfg: ParsedV2RayConfig): Int {
    val sec = cfg.tlsSecurity.lowercase()
    val net = cfg.transport.lowercase()
    val stealthPortBonus = if (cfg.port in setOf(443, 8443, 2053, 2083, 2087, 2096)) 20 else 0
    return when {
      sec == "reality" -> 100 + stealthPortBonus
      sec == "tls" && net in setOf("ws", "grpc", "httpupgrade", "xhttp", "splithttp", "h2") ->
        70 + stealthPortBonus
      sec == "tls" -> 45 + stealthPortBonus
      cfg.protocol == V2RayProtocol.TROJAN -> 45 + stealthPortBonus
      else -> 0
    }
  }

  fun isProbeableConfig(node: ServerNode): Boolean {
    if (!V2RayConfigParser.isValidHost(node.host) || node.port !in 1..65535) return false
    val hasCredential =
      when (node.protocol) {
        V2RayProtocol.VLESS,
        V2RayProtocol.VMESS,
        V2RayProtocol.TROJAN -> node.userIdOrPassword.isNotBlank()
        V2RayProtocol.SS -> node.encryptionOrMethod.isNotBlank()
      }
    if (!hasCredential) return false
    if (node.tlsSecurity.equals("reality", ignoreCase = true)) {
      val details = V2RayConfigParser.extractDetailedParams(node.rawUri)
      if (details.publicKey.isBlank()) return false
    }
    return true
  }

  fun buildBatchProbeXrayJson(
    nodesWithPorts: List<Pair<ServerNode, Int>>,
    enableTlsFragment: Boolean = true,
  ): String {
    val root = JSONObject()
    root.put("log", JSONObject().put("loglevel", "none"))

    val inbounds = JSONArray()
    val outbounds = JSONArray()
    val rules = JSONArray()

    nodesWithPorts.forEachIndexed { index, (node, port) ->
      val inTag = "in_$index"
      val outTag = "out_$index"
      inbounds.put(
        JSONObject()
          .put("tag", inTag)
          .put("port", port)
          .put("listen", "127.0.0.1")
          .put("protocol", "http")
          .put("settings", JSONObject().put("userLevel", 8))
      )
      val details = V2RayConfigParser.extractDetailedParams(node.rawUri)
      outbounds.put(
        buildOutbound(
          node = node,
          details = details,
          tag = outTag,
          enableTlsFragment = enableTlsFragment,
        )
      )
      rules.put(
        JSONObject()
          .put("type", "field")
          .put("inboundTag", JSONArray().put(inTag))
          .put("outboundTag", outTag)
      )
    }

    if (enableTlsFragment) {
      outbounds.put(buildFragmentOutbound())
    }
    outbounds.put(
      JSONObject()
        .put("tag", "direct")
        .put("protocol", "freedom")
        .put("settings", JSONObject().put("domainStrategy", "UseIPv4"))
    )
    rules.put(
      JSONObject()
        .put("type", "field")
        .put("port", "0-65535")
        .put("outboundTag", "direct")
    )

    root.put("inbounds", inbounds)
    root.put("outbounds", outbounds)
    root.put(
      "routing",
      JSONObject()
        .put("domainStrategy", "AsIs")
        .put("rules", rules),
    )

    return root.toString(2)
  }

  private fun buildFragmentOutbound(): JSONObject =
    JSONObject()
      .put("tag", "fragment")
      .put("protocol", "freedom")
      .put(
        "settings",
        JSONObject()
          .put("domainStrategy", "UseIPv4")
          .put(
            "fragment",
            JSONObject()
              .put("packets", "tlshello")
              .put("length", "20-40")
              .put("interval", "5-15"),
          ),
      )
      .put(
        "streamSettings",
        JSONObject().put("sockopt", JSONObject().put("tcpNoDelay", true)),
      )

  private fun buildOutbound(
    node: ServerNode,
    details: V2RayConfigParser.DetailedUriParams,
    tag: String,
    enableTlsFragment: Boolean = true,
  ): JSONObject =
    when (node.protocol) {
      V2RayProtocol.VLESS -> buildVlessOutbound(node, details, tag, enableTlsFragment)
      V2RayProtocol.VMESS -> buildVmessOutbound(node, details, tag, enableTlsFragment)
      V2RayProtocol.TROJAN -> buildTrojanOutbound(node, details, tag, enableTlsFragment)
      V2RayProtocol.SS -> buildShadowsocksOutbound(node, details, tag, enableTlsFragment)
    }

  private fun buildRouting(): JSONObject {
    val rules =
      JSONArray()
        .put(
          JSONObject()
            .put("type", "field")
            .put("inboundTag", JSONArray().put("socks-in").put("http-in"))
            .put("port", "53")
            .put("network", "udp")
            .put("outboundTag", "dns-out"),
        )
        .put(
          JSONObject()
            .put("type", "field")
            .put("inboundTag", JSONArray().put("socks-in").put("http-in"))
            .put("port", "443")
            .put("network", "udp")
            .put("outboundTag", "block"),
        )
        .put(
          JSONObject()
            .put("type", "field")
            .put(
              "ip",
              JSONArray()
                .put("10.0.0.0/8")
                .put("172.16.0.0/12")
                .put("192.168.0.0/16")
                .put("127.0.0.0/8")
                .put("169.254.0.0/16"),
            )
            .put("outboundTag", "direct"),
        )
        .put(
          JSONObject()
            .put("type", "field")
            .put("port", "0-65535")
            .put("outboundTag", "proxy"),
        )
    return JSONObject()
      .put("domainStrategy", "AsIs")
      .put("rules", rules)
  }

  private fun buildVlessOutbound(
    node: ServerNode,
    details: V2RayConfigParser.DetailedUriParams,
    tag: String = "proxy",
    enableTlsFragment: Boolean = true,
  ): JSONObject {
    val user =
      JSONObject()
        .put("id", node.userIdOrPassword)
        .put("encryption", node.encryptionOrMethod.ifBlank { "none" })
        .put("level", 8)
    if (details.flow.isNotBlank()) {
      user.put("flow", details.flow)
    }
    val vnextItem =
      JSONObject()
        .put("address", node.host)
        .put("port", node.port)
        .put("users", JSONArray().put(user))
    return JSONObject()
      .put("tag", tag)
      .put("protocol", "vless")
      .put("settings", JSONObject().put("vnext", JSONArray().put(vnextItem)))
      .put("streamSettings", buildStreamSettings(node, details, enableTlsFragment))
  }

  private fun buildVmessOutbound(
    node: ServerNode,
    details: V2RayConfigParser.DetailedUriParams,
    tag: String = "proxy",
    enableTlsFragment: Boolean = true,
  ): JSONObject {
    val user =
      JSONObject()
        .put("id", node.userIdOrPassword)
        .put("alterId", details.alterId)
        .put("security", node.encryptionOrMethod.ifBlank { "auto" })
        .put("level", 8)
    val vnextItem =
      JSONObject()
        .put("address", node.host)
        .put("port", node.port)
        .put("users", JSONArray().put(user))
    return JSONObject()
      .put("tag", tag)
      .put("protocol", "vmess")
      .put("settings", JSONObject().put("vnext", JSONArray().put(vnextItem)))
      .put("streamSettings", buildStreamSettings(node, details, enableTlsFragment))
  }

  private fun buildTrojanOutbound(
    node: ServerNode,
    details: V2RayConfigParser.DetailedUriParams,
    tag: String = "proxy",
    enableTlsFragment: Boolean = true,
  ): JSONObject {
    val server =
      JSONObject()
        .put("address", node.host)
        .put("port", node.port)
        .put("password", node.userIdOrPassword)
        .put("level", 8)
    return JSONObject()
      .put("tag", tag)
      .put("protocol", "trojan")
      .put("settings", JSONObject().put("servers", JSONArray().put(server)))
      .put("streamSettings", buildStreamSettings(node, details, enableTlsFragment))
  }

  private fun buildShadowsocksOutbound(
    node: ServerNode,
    details: V2RayConfigParser.DetailedUriParams,
    tag: String = "proxy",
    enableTlsFragment: Boolean = true,
  ): JSONObject {
    val server =
      JSONObject()
        .put("address", node.host)
        .put("port", node.port)
        .put("method", node.encryptionOrMethod.ifBlank { "chacha20-ietf-poly1305" })
        .put("password", node.userIdOrPassword)
        .put("level", 8)
    val outbound =
      JSONObject()
        .put("tag", tag)
        .put("protocol", "shadowsocks")
        .put("settings", JSONObject().put("servers", JSONArray().put(server)))
    if (node.transport != "tcp" || node.tlsSecurity != "none") {
      outbound.put("streamSettings", buildStreamSettings(node, details, enableTlsFragment))
    }
    return outbound
  }

  private fun isIpLiteral(host: String): Boolean {
    val trimmed = host.trim().trim('[', ']')
    if (trimmed.isEmpty()) return false
    if (trimmed.contains(':')) return true // IPv6 literal
    val parts = trimmed.split('.')
    return parts.size == 4 && parts.all { p -> p.toIntOrNull()?.let { it in 0..255 } == true }
  }

  private fun buildStreamSettings(
    node: ServerNode,
    details: V2RayConfigParser.DetailedUriParams,
    enableTlsFragment: Boolean = true,
  ): JSONObject {
    val network = node.transport.ifBlank { "tcp" }.lowercase()
    val stream = JSONObject().put("network", network)

    val hostFallback = if (isIpLiteral(node.host)) "" else node.host
    val effectiveServerName = node.sni.ifBlank { details.transportHost }.ifBlank { hostFallback }
    val effectiveHostHeader = details.transportHost.ifBlank { node.sni }
    val fingerprint = details.fingerprint.ifBlank { "chrome" }

    val sec = node.tlsSecurity.lowercase()
    when (sec) {
      "reality" -> {
        stream.put("security", "reality")
        val reality =
          JSONObject()
            .put("show", false)
            .put("fingerprint", fingerprint)
        if (effectiveServerName.isNotBlank()) reality.put("serverName", effectiveServerName)
        if (details.publicKey.isNotBlank()) reality.put("publicKey", details.publicKey)
        if (details.shortId.isNotBlank()) reality.put("shortId", details.shortId)
        reality.put("spiderX", details.spiderX.ifBlank { "/" })
        stream.put("realitySettings", reality)
      }
      "tls" -> {
        stream.put("security", "tls")
        val tls = JSONObject().put("fingerprint", fingerprint)
        if (effectiveServerName.isNotBlank()) tls.put("serverName", effectiveServerName)
        if (details.alpn.isNotEmpty()) tls.put("alpn", JSONArray(details.alpn))
        if (details.allowInsecure) tls.put("allowInsecure", true)
        stream.put("tlsSettings", tls)
      }
    }

    if (enableTlsFragment && (sec == "tls" || sec == "reality")) {
      stream.put(
        "sockopt",
        JSONObject()
          .put("dialerProxy", "fragment")
          .put("tcpNoDelay", true),
      )
    }

    when (network) {
      "tcp", "raw" -> {
        if (details.headerType == "http") {
          val request =
            JSONObject()
              .put("version", "1.1")
              .put("method", "GET")
              .put("path", JSONArray().put(node.path.ifBlank { "/" }))
          if (effectiveHostHeader.isNotBlank()) {
            request.put(
              "headers",
              JSONObject().put("Host", JSONArray().put(effectiveHostHeader)),
            )
          }
          stream.put(
            "tcpSettings",
            JSONObject()
              .put(
                "header",
                JSONObject()
                  .put("type", "http")
                  .put("request", request),
              ),
          )
        }
      }
      "ws" -> {
        val ws = JSONObject().put("path", node.path.ifBlank { "/" })
        if (effectiveHostHeader.isNotBlank()) {
          ws.put("host", effectiveHostHeader)
        }
        stream.put("wsSettings", ws)
      }
      "httpupgrade" -> {
        val httpupgrade = JSONObject().put("path", node.path.ifBlank { "/" })
        if (effectiveHostHeader.isNotBlank()) {
          httpupgrade.put("host", effectiveHostHeader)
        }
        stream.put("httpupgradeSettings", httpupgrade)
      }
      "xhttp", "splithttp" -> {
        val xhttp = JSONObject().put("path", node.path.ifBlank { "/" })
        if (effectiveHostHeader.isNotBlank()) xhttp.put("host", effectiveHostHeader)
        if (details.xhttpMode.isNotBlank()) xhttp.put("mode", details.xhttpMode)
        val key = if (network == "splithttp") "splithttpSettings" else "xhttpSettings"
        stream.put(key, xhttp)
      }
      "grpc" -> {
        val grpc = JSONObject()
        if (node.path.isNotBlank()) grpc.put("serviceName", node.path)
        if (details.authority.isNotBlank()) grpc.put("authority", details.authority)
        if (details.grpcMode == "multi") grpc.put("multiMode", true)
        stream.put("grpcSettings", grpc)
      }
      "h2", "http" -> {
        val http = JSONObject().put("path", node.path.ifBlank { "/" })
        if (effectiveHostHeader.isNotBlank()) {
          http.put("host", JSONArray().put(effectiveHostHeader))
        }
        stream.put("httpSettings", http)
      }
      "kcp" -> {
        val kcp =
          JSONObject()
            .put("header", JSONObject().put("type", details.headerType.ifBlank { "none" }))
        if (details.seed.isNotBlank()) kcp.put("seed", details.seed)
        stream.put("kcpSettings", kcp)
      }
    }

    return stream
  }
}
