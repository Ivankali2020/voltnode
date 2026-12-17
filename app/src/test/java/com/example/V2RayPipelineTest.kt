package com.example

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.PreferencesStore
import com.example.data.local.ServerNodeEntity
import com.example.data.local.SyncLogEntity
import com.example.data.local.VoltDatabase
import com.example.data.remote.V2RayConfigParser
import com.example.data.remote.XrayConfigBuilder
import com.example.data.repository.ServerRepository
import com.example.domain.model.ServerNode
import com.example.domain.model.V2RayProtocol
import java.util.Base64
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class V2RayPipelineTest {

  @Test
  fun `parses plain and base64 subscription lines across protocols`() {
    val vmessJson =
      """{"v":"2","ps":"🇩🇪 Frankfurt-01","add":"de1.example.com","port":"443","id":"11111111-1111-1111-1111-111111111111","aid":"0","net":"ws","type":"none","host":"de1.example.com","path":"/ws","tls":"tls"}"""
    val vmessUri = "vmess://" + Base64.getEncoder().encodeToString(vmessJson.toByteArray())
    val vlessUri =
      "vless://22222222-2222-2222-2222-222222222222@us1.example.com:443?type=ws&security=tls&sni=us1.example.com#%F0%9F%87%BA%F0%9F%87%B8%20NewYork"
    val trojanUri = "trojan://secretpass@sg1.example.com:8443?security=tls&sni=sg1.example.com#SG-Fast"
    val ssCred = Base64.getEncoder().encodeToString("aes-256-gcm:pass123".toByteArray())
    val ssUri = "ss://$ssCred@jp1.example.com:8388#Tokyo-SS"

    val combined = listOf(vmessUri, vlessUri, trojanUri, ssUri, "# comment", "invalid://foo").joinToString("\n")
    val base64Sub = Base64.getEncoder().encodeToString(combined.toByteArray())

    val parsed = V2RayConfigParser.parseSubscriptionPayload(base64Sub)
    assertEquals(4, parsed.size)
    assertEquals(V2RayProtocol.VMESS, parsed[0].protocol)
    assertEquals("de1.example.com", parsed[0].host)
    assertEquals(443, parsed[0].port)

    assertEquals(V2RayProtocol.VLESS, parsed[1].protocol)
    assertTrue(parsed[1].remark.contains("NewYork"))

    assertEquals(V2RayProtocol.TROJAN, parsed[2].protocol)
    assertEquals(8443, parsed[2].port)

    assertEquals(V2RayProtocol.SS, parsed[3].protocol)
    assertEquals("aes-256-gcm", parsed[3].encryptionOrMethod)
  }

  @Test
  fun `builds valid xray json from server node`() {
    val node =
      ServerNode(
        id = "node1",
        rawUri = "vless://uuid@1.2.3.4:443",
        protocol = V2RayProtocol.VLESS,
        remark = "SG-Test",
        host = "1.2.3.4",
        port = 443,
        resolvedIp = "1.2.3.4",
        latencyMs = 42,
        transport = "ws",
        tlsSecurity = "tls",
        sni = "cdn.example.com",
        path = "/vless",
        userIdOrPassword = "uuid",
        encryptionOrMethod = "none",
        lastCheckedAt = 1000L,
      )

    val json = XrayConfigBuilder.buildXrayJson(node)
    assertNotNull(json)
    assertTrue(json.contains("\"protocol\": \"vless\""))
    assertTrue(json.contains("\"address\": \"1.2.3.4\""))
    assertTrue(json.contains("\"socks\""))
  }

  @Test
  fun `custom servers persist and can be deleted cleanly`() = runTest {
    val db =
      Room.inMemoryDatabaseBuilder(
          ApplicationProvider.getApplicationContext(),
          VoltDatabase::class.java,
        )
        .allowMainThreadQueries()
        .build()
    try {
      val dao = db.serverDao()
      val custom1 =
        ServerNodeEntity(
          id = "custom_1",
          rawUri = "vless://uuid@custom1.example.com:443#MyCustom1",
          protocol = "VLESS",
          remark = "MyCustom1",
          host = "custom1.example.com",
          port = 443,
          resolvedIp = "1.1.1.1",
          latencyMs = 28,
          transport = "ws",
          tlsSecurity = "tls",
          sni = "custom1.example.com",
          path = "/",
          userIdOrPassword = "uuid",
          encryptionOrMethod = "none",
          lastCheckedAt = 1000L,
          facebookVerified = true,
        )
      val custom2 = custom1.copy(id = "custom_2", host = "custom2.example.com", latencyMs = 45)

      dao.insertAllServers(listOf(custom1, custom2))
      val live = dao.observeLiveServers().first()
      assertEquals(2, live.size)
      assertEquals("custom_1", dao.getFastestFacebookServerOnce()?.id)

      dao.deleteServerById("custom_1")
      val remaining = dao.observeLiveServers().first()
      assertEquals(1, remaining.size)
      assertEquals("custom_2", remaining.first().id)
    } finally {
      db.close()
    }
  }

  @Test
  fun `builds v2rayNG parity xray json for vless reality and ws host headers`() {
    val realityUri =
      "vless://33333333-3333-3333-3333-333333333333@reality.example.com:443?type=tcp&security=reality&pbk=PubKey123&sid=a1b2&spx=%2F&fp=chrome&sni=www.cloudflare.com&flow=xtls-rprx-vision#DE Reality Node"
    val parsedReality = V2RayConfigParser.parseSingleUri(realityUri)
    assertNotNull(parsedReality)
    val realityNode =
      ServerNode(
        id = parsedReality!!.id,
        rawUri = parsedReality.rawUri,
        protocol = parsedReality.protocol,
        remark = parsedReality.remark,
        host = parsedReality.host,
        port = parsedReality.port,
        resolvedIp = "1.1.1.1",
        latencyMs = 35,
        transport = parsedReality.transport,
        tlsSecurity = parsedReality.tlsSecurity,
        sni = parsedReality.sni,
        path = parsedReality.path,
        userIdOrPassword = parsedReality.userIdOrPassword,
        encryptionOrMethod = parsedReality.encryptionOrMethod,
        lastCheckedAt = 1000L,
      )

    val realityJson = XrayConfigBuilder.buildXrayJson(realityNode)
    assertTrue(realityJson.contains("\"flow\": \"xtls-rprx-vision\""))
    assertTrue(realityJson.contains("\"publicKey\": \"PubKey123\""))
    assertTrue(realityJson.contains("\"shortId\": \"a1b2\""))
    assertTrue(realityJson.contains("\"fingerprint\": \"chrome\""))
    assertTrue(realityJson.contains("\"serverName\": \"www.cloudflare.com\""))
    assertTrue(realityJson.contains("\"dns-out\""))
    assertTrue(realityJson.contains("\"destOverride\""))

    val wsUri =
      "vless://44444444-4444-4444-4444-444444444444@198.51.100.5:443?type=ws&security=tls&sni=sni.cdn.com&host=edge.cdn.com&path=%2Ftunnel&alpn=h2,http/1.1&allowInsecure=1#WS Node"
    val parsedWs = V2RayConfigParser.parseSingleUri(wsUri)
    assertNotNull(parsedWs)
    val wsNode =
      realityNode.copy(
        id = parsedWs!!.id,
        rawUri = parsedWs.rawUri,
        host = parsedWs.host,
        transport = parsedWs.transport,
        tlsSecurity = parsedWs.tlsSecurity,
        sni = parsedWs.sni,
        path = parsedWs.path,
      )
    val wsJson = XrayConfigBuilder.buildXrayJson(wsNode)
    assertTrue(wsJson.contains("\"host\": \"edge.cdn.com\""))
    assertFalse(wsJson.contains("\"Host\": \"edge.cdn.com\""))
    assertTrue(wsJson.contains("\"ip\": \"127.0.0.1\""))
    assertTrue(wsJson.contains("\"serverName\": \"sni.cdn.com\""))
    assertTrue(wsJson.contains("\"allowInsecure\": true"))

    val cdnWsUri =
      "vless://07e4c388-d62e-441f-92f0-86542ecbc088@162.159.135.42:443?alpn=http%2F1.1&encryption=none&fp=chrome&host=cdn3.bds-node.me&path=%2Fvless-ws&security=tls&sni=cdn3.bds-node.me&type=ws#SG3%20-%20VLESS%20WS%20CDN-Junior-1D%7C%E2%8F%B310D"
    val parsedCdn = V2RayConfigParser.parseSingleUri(cdnWsUri)
    assertNotNull(parsedCdn)
    val cdnJson =
      XrayConfigBuilder.buildXrayJson(
        realityNode.copy(
          id = parsedCdn!!.id,
          rawUri = parsedCdn.rawUri,
          host = parsedCdn.host,
          port = parsedCdn.port,
          transport = parsedCdn.transport,
          tlsSecurity = parsedCdn.tlsSecurity,
          sni = parsedCdn.sni,
          path = parsedCdn.path,
          userIdOrPassword = parsedCdn.userIdOrPassword,
          encryptionOrMethod = parsedCdn.encryptionOrMethod,
        )
      )
    assertTrue(cdnJson.contains("\"address\": \"162.159.135.42\""))
    assertTrue(cdnJson.contains("\"host\": \"cdn3.bds-node.me\""))
    val jsonObj = org.json.JSONObject(cdnJson)
    assertEquals("AsIs", jsonObj.getJSONObject("routing").getString("domainStrategy"))
    val cdnWsPath =
      jsonObj
        .getJSONArray("outbounds")
        .getJSONObject(0)
        .getJSONObject("streamSettings")
        .getJSONObject("wsSettings")
        .getString("path")
    assertEquals("/vless-ws", cdnWsPath)
    assertTrue(cdnJson.contains("http\\/1.1") || cdnJson.contains("http/1.1"))
  }

  @Test
  fun `decodes libXray plain and base64 responses and writes valid hev tunnel yaml with mapdns`() {
    val plain = com.example.vpn.XrayCoreController.parseResponseJson("""{"success":true,"data":{}}""")
    assertNotNull(plain)
    assertTrue(plain!!.getBoolean("success"))

    val encoded =
      Base64.getEncoder().encodeToString("""{"success":false,"error":"port busy"}""".toByteArray())
    val decoded = com.example.vpn.XrayCoreController.parseResponseJson(encoded)
    assertNotNull(decoded)
    assertFalse(decoded!!.getBoolean("success"))
    assertEquals("port busy", decoded.getString("error"))

    val cacheDir = ApplicationProvider.getApplicationContext<android.content.Context>().cacheDir
    val yamlFile = com.example.vpn.XrayCoreController.writeHevTunnelYaml(cacheDir, socksPort = 10808, mtu = 1500)
    val yaml = yamlFile.readText()
    assertTrue(yaml.contains("port: 10808"))
    assertTrue(yaml.contains("udp: 'udp'"))
    assertTrue(yaml.contains("mtu: 1500"))
    assertFalse(yaml.contains("ipv4:"))
    assertTrue(yaml.contains("mapdns:"))
    assertTrue(yaml.contains("address: 10.10.10.2"))
    assertTrue(yaml.contains("network: 100.64.0.0"))
  }

  @Test
  fun `automatically removes audit logs older than 1 day`() = runTest {
    val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    val db =
      Room.inMemoryDatabaseBuilder(context, VoltDatabase::class.java)
        .allowMainThreadQueries()
        .build()
    try {
      val dao = db.serverDao()
      val repo = ServerRepository(serverDao = dao, preferences = PreferencesStore(context))
      val nowMs = 1_800_000_000_000L
      val expiredLog =
        SyncLogEntity(
          timestamp = nowMs - (25L * 60L * 60L * 1000L),
          feedName = "OLD",
          fetchedCount = 10,
          liveCount = 5,
          purgedCount = 5,
          durationMs = 500,
          triggeredBy = "MANUAL",
          statusMessage = "Old log",
        )
      val freshLog =
        SyncLogEntity(
          timestamp = nowMs - (2L * 60L * 60L * 1000L),
          feedName = "FRESH",
          fetchedCount = 12,
          liveCount = 9,
          purgedCount = 3,
          durationMs = 420,
          triggeredBy = "MANUAL",
          statusMessage = "Recent log",
        )
      dao.insertSyncLog(expiredLog)
      dao.insertSyncLog(freshLog)

      repo.pruneExpiredAuditLogs(nowMs)

      val remaining = dao.observeSyncLogs().first()
      assertEquals(1, remaining.size)
      assertEquals("FRESH", remaining.first().feedName)
    } finally {
      db.close()
    }
  }

  @Test
  fun `only selects facebook verified servers strictly under 150ms`() = runTest {
    val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    val db =
      Room.inMemoryDatabaseBuilder(context, VoltDatabase::class.java)
        .allowMainThreadQueries()
        .build()
    try {
      val dao = db.serverDao()
      val base =
        ServerNodeEntity(
          id = "n1",
          rawUri = "vless://uuid@1.1.1.1:443#N1",
          protocol = "VLESS",
          remark = "N1",
          host = "1.1.1.1",
          port = 443,
          resolvedIp = "1.1.1.1",
          countryCode = "SG",
          countryName = "Singapore",
          latencyMs = 45,
          transport = "ws",
          tlsSecurity = "tls",
          sni = "cdn.example.com",
          path = "/",
          userIdOrPassword = "uuid",
          encryptionOrMethod = "none",
          lastCheckedAt = 1000L,
          isCustom = false,
          facebookVerified = false,
        )

      val unverifiedFast = base.copy(id = "unverified_fast", latencyMs = 30, facebookVerified = false)
      val fbSlow = base.copy(id = "fb_slow", latencyMs = 150, facebookVerified = true)
      val fbTooSlow = base.copy(id = "fb_220", latencyMs = 220, facebookVerified = true)
      val fbGood = base.copy(id = "fb_good", latencyMs = 112, facebookVerified = true)
      val fbSecondGood = base.copy(id = "fb_second", latencyMs = 138, facebookVerified = true)

      dao.insertAllServers(listOf(unverifiedFast, fbSlow, fbTooSlow, fbGood, fbSecondGood))

      val fastest = dao.getFastestFacebookServerOnce()
      assertNotNull(fastest)
      assertEquals("fb_good", fastest!!.id)

      val fallbackWithDefaultNoLimit = dao.getFallbackFacebookServerExcluding(excludedId = "fb_good")
      assertNotNull(fallbackWithDefaultNoLimit)
      assertEquals("fb_second", fallbackWithDefaultNoLimit!!.id)

      val cappedUnder150 = dao.getFallbackFacebookServerExcluding(excludedId = "fb_good", maxLatencyMs = 150)
      assertNotNull(cappedUnder150)
      assertEquals("fb_second", cappedUnder150!!.id)

      val noSlowFallback =
        dao.getFallbackFacebookServerExcluding(excludedId = "fb_good", maxLatencyMs = 120)
      assertEquals(null, noSlowFallback)

      assertEquals(
        "https://www.facebook.com/favicon.ico",
        com.example.vpn.XrayCoreController.FACEBOOK_PROBE_URL,
      )
      assertTrue(
        com.example.vpn.XrayCoreController.HTTPS_PROBE_TARGETS.all { it.startsWith("https://") }
      )
    } finally {
      db.close()
    }
  }

  @Test
  fun `builds valid multi-inbound batch xray probe json and filters invalid nodes`() {
    val valid1 =
      ServerNode(
        id = "n1",
        rawUri = "vless://11111111-1111-1111-1111-111111111111@162.159.135.42:443?type=ws&security=tls&sni=cdn3.bds-node.me&host=cdn3.bds-node.me&path=%2Fvless-ws#N1",
        protocol = V2RayProtocol.VLESS,
        remark = "N1",
        host = "162.159.135.42",
        port = 443,
        resolvedIp = "162.159.135.42",
        latencyMs = 56,
        transport = "ws",
        tlsSecurity = "tls",
        sni = "cdn3.bds-node.me",
        path = "/vless-ws",
        userIdOrPassword = "11111111-1111-1111-1111-111111111111",
        encryptionOrMethod = "none",
        lastCheckedAt = 1000L,
      )
    val valid2 = valid1.copy(id = "n2", host = "1.1.1.1", port = 8443)
    val invalidBlankUser = valid1.copy(id = "bad", userIdOrPassword = "")

    assertTrue(XrayConfigBuilder.isProbeableConfig(valid1))
    assertFalse(XrayConfigBuilder.isProbeableConfig(invalidBlankUser))

    val batchJson = XrayConfigBuilder.buildBatchProbeXrayJson(listOf(valid1 to 40101, valid2 to 40102))
    val obj = org.json.JSONObject(batchJson)
    val inbounds = obj.getJSONArray("inbounds")
    val outbounds = obj.getJSONArray("outbounds")
    val rules = obj.getJSONObject("routing").getJSONArray("rules")

    assertEquals(2, inbounds.length())
    assertEquals("in_0", inbounds.getJSONObject(0).getString("tag"))
    assertEquals(40101, inbounds.getJSONObject(0).getInt("port"))
    assertEquals("http", inbounds.getJSONObject(0).getString("protocol"))
    assertEquals("in_1", inbounds.getJSONObject(1).getString("tag"))
    assertEquals(40102, inbounds.getJSONObject(1).getInt("port"))

    assertEquals(4, outbounds.length())
    assertEquals("out_0", outbounds.getJSONObject(0).getString("tag"))
    assertEquals("out_1", outbounds.getJSONObject(1).getString("tag"))
    assertEquals("fragment", outbounds.getJSONObject(2).getString("tag"))
    assertEquals("direct", outbounds.getJSONObject(3).getString("tag"))
    assertEquals(
      "fragment",
      outbounds.getJSONObject(0).getJSONObject("streamSettings").getJSONObject("sockopt").getString("dialerProxy"),
    )

    val noFragmentBatch =
      org.json.JSONObject(
        XrayConfigBuilder.buildBatchProbeXrayJson(
          listOf(valid1 to 40101),
          enableTlsFragment = false,
        )
      )
    assertEquals(2, noFragmentBatch.getJSONArray("outbounds").length())
    assertFalse(noFragmentBatch.toString().contains("dialerProxy"))

    val singleJson = XrayConfigBuilder.buildXrayJson(valid1, enableTlsFragment = true)
    assertTrue(singleJson.contains("\"packets\": \"tlshello\""))
    assertTrue(singleJson.contains("\"dialerProxy\": \"fragment\""))
    val singleNoFrag = XrayConfigBuilder.buildXrayJson(valid1, enableTlsFragment = false)
    assertFalse(singleNoFrag.contains("\"dialerProxy\""))

    assertEquals(3, rules.length())
    assertEquals("out_0", rules.getJSONObject(0).getString("outboundTag"))
    assertEquals("out_1", rules.getJSONObject(1).getString("outboundTag"))
    assertEquals("direct", rules.getJSONObject(2).getString("outboundTag"))

    // Anti-DPI scoring prioritizes Reality > TLS+WS:443 > Trojan > plaintext SS
    val realityCfg =
      V2RayConfigParser.parseSingleUri(
        "vless://11111111-1111-1111-1111-111111111111@1.1.1.1:443?security=reality&pbk=abc&sni=www.cloudflare.com#R"
      )!!
    val tlsWsCfg =
      V2RayConfigParser.parseSingleUri(
        "vless://11111111-1111-1111-1111-111111111111@1.1.1.1:443?type=ws&security=tls&sni=cdn.example.com#W"
      )!!
    val trojanCfg =
      V2RayConfigParser.parseSingleUri(
        "trojan://pass@1.1.1.1:8443?security=tls&sni=t.example.com#T"
      )!!
    val plainSsCfg =
      V2RayConfigParser.parseSingleUri(
        "ss://" + Base64.getEncoder().encodeToString("aes-256-gcm:pass".toByteArray()) + "@1.1.1.1:8388#SS"
      )!!
    assertTrue(XrayConfigBuilder.antiDpiScore(realityCfg) > XrayConfigBuilder.antiDpiScore(tlsWsCfg))
    assertTrue(XrayConfigBuilder.antiDpiScore(tlsWsCfg) > XrayConfigBuilder.antiDpiScore(trojanCfg))
    assertTrue(XrayConfigBuilder.antiDpiScore(trojanCfg) > XrayConfigBuilder.antiDpiScore(plainSsCfg))
    assertEquals(0, XrayConfigBuilder.antiDpiScore(plainSsCfg))

    // IP literal host with blank sni/host should omit serverName instead of sending raw IP SNI
    val ipTlsUri = "vless://11111111-1111-1111-1111-111111111111@162.159.135.42:443?security=tls&type=tcp#IPTLS"
    val parsedIpTls = V2RayConfigParser.parseSingleUri(ipTlsUri)!!
    val ipTlsJson =
      XrayConfigBuilder.buildXrayJson(
        valid1.copy(
          id = parsedIpTls.id,
          rawUri = parsedIpTls.rawUri,
          transport = parsedIpTls.transport,
          tlsSecurity = parsedIpTls.tlsSecurity,
          sni = parsedIpTls.sni,
        )
      )
    assertFalse(ipTlsJson.contains("\"serverName\": \"162.159.135.42\""))

    // Stride sampling across large feeds covers lines beyond the top slice
    val manyLines =
      (1..20).joinToString("\n") { i ->
        "vless://11111111-1111-1111-1111-111111111111@198.51.100.$i:443#Node-$i"
      }
    val sampled = V2RayConfigParser.parseSubscriptionPayload(manyLines, maxConfigs = 4)
    assertEquals(4, sampled.size)
    assertEquals("198.51.100.1", sampled.first().host)
    assertEquals("198.51.100.16", sampled.last().host)
  }

  @Test
  fun `parseSubscriptionDetailed removes duplicates and invalid configs`() {
    val valid1 =
      "vless://11111111-1111-1111-1111-111111111111@sg1.example.com:443?type=ws&security=tls&sni=sg1.example.com#SG-One"
    val dupRemark =
      "vless://11111111-1111-1111-1111-111111111111@SG1.EXAMPLE.COM:443?type=ws&security=tls&sni=sg1.example.com#SG-Duplicate"
    val invalidBlankUser = "vless://@bad1.example.com:443#BadUser"
    val invalidRealityNoPbk =
      "vless://22222222-2222-2222-2222-222222222222@bad2.example.com:443?security=reality&sni=www.cloudflare.com#MissingPbk"
    val invalidVmessBlankId =
      "vmess://" +
        Base64.getEncoder()
          .encodeToString("""{"v":"2","ps":"BadVmess","add":"bad3.example.com","port":"443","id":""}""".toByteArray())
    val valid2 =
      "trojan://pass123@de1.example.com:443?security=tls&sni=de1.example.com#DE-Valid"

    val payload =
      listOf(valid1, dupRemark, invalidBlankUser, invalidRealityNoPbk, invalidVmessBlankId, valid2)
        .joinToString("\n")
    val result = V2RayConfigParser.parseSubscriptionDetailed(payload, maxConfigs = 50)

    assertEquals(2, result.configs.size)
    assertEquals(1, result.duplicateRemovedCount)
    assertEquals(3, result.invalidRemovedCount)
    assertEquals(listOf("sg1.example.com", "de1.example.com"), result.configs.map { it.host })
  }

  @Test
  fun `recheckLivePool and custom import keep valid old configs and remove duplicate or invalid servers`() = runTest {
    val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    val db =
      Room.inMemoryDatabaseBuilder(context, VoltDatabase::class.java)
        .allowMainThreadQueries()
        .build()
    try {
      val dao = db.serverDao()
      val prefs = PreferencesStore(context)

      // 1. Old valid server (still alive) -> MUST BE KEPT
      val oldUsefulUri =
        "vless://11111111-1111-1111-1111-111111111111@old-useful.example.com:443?type=ws&security=tls&sni=old-useful.example.com#SG-OldUseful"
      val oldUsefulParsed = V2RayConfigParser.parseSingleUri(oldUsefulUri)!!
      val oldUsefulEntity =
        ServerNodeEntity(
          id = oldUsefulParsed.id,
          rawUri = oldUsefulUri,
          protocol = "VLESS",
          remark = "SG-OldUseful",
          host = oldUsefulParsed.host,
          port = 443,
          resolvedIp = "1.1.1.1",
          countryCode = "SG",
          countryName = "Singapore",
          latencyMs = 95,
          transport = "ws",
          tlsSecurity = "tls",
          sni = oldUsefulParsed.sni,
          path = "/",
          userIdOrPassword = oldUsefulParsed.userIdOrPassword,
          encryptionOrMethod = "none",
          lastCheckedAt = 1000L,
          isCustom = false,
          facebookVerified = true,
        )

      // 2. Old dead server (fails probe) -> MUST BE REMOVED
      val oldDeadUri =
        "vless://22222222-2222-2222-2222-222222222222@old-dead.example.com:443?type=ws&security=tls&sni=old-dead.example.com#OldDead"
      val oldDeadParsed = V2RayConfigParser.parseSingleUri(oldDeadUri)!!
      val oldDeadEntity =
        oldUsefulEntity.copy(
          id = oldDeadParsed.id,
          rawUri = oldDeadUri,
          remark = "OldDead",
          host = "old-dead.example.com",
          userIdOrPassword = oldDeadParsed.userIdOrPassword,
        )

      // 3. Old structurally invalid entity (corrupt URI / blank secret) -> MUST BE REMOVED
      val oldInvalidEntity =
        oldUsefulEntity.copy(
          id = "corrupt_old_id",
          rawUri = "vless://@corrupt.example.com:443#Corrupt",
          remark = "Corrupt",
          host = "corrupt.example.com",
          userIdOrPassword = "",
        )

      // 4. Old custom server -> MUST BE KEPT ONCE with isCustom = true
      val sharedCustomUri =
        "vless://33333333-3333-3333-3333-333333333333@shared-custom.example.com:443?type=ws&security=tls&sni=shared-custom.example.com#MyCustom"
      val sharedCustomParsed = V2RayConfigParser.parseSingleUri(sharedCustomUri)!!
      val sharedCustomEntity =
        oldUsefulEntity.copy(
          id = sharedCustomParsed.id,
          rawUri = sharedCustomUri,
          remark = "MyCustom",
          host = "shared-custom.example.com",
          userIdOrPassword = sharedCustomParsed.userIdOrPassword,
          isCustom = true,
        )

      // 5. Duplicate row in DB with different id but identical endpoint -> MUST BE REMOVED
      val oldDupDbEntity =
        oldUsefulEntity.copy(
          id = "dup_db_row_id",
          latencyMs = 250,
        )

      dao.insertAllServers(
        listOf(oldUsefulEntity, oldDeadEntity, oldInvalidEntity, sharedCustomEntity, oldDupDbEntity)
      )

      val newLiveUri =
        "vless://44444444-4444-4444-4444-444444444444@new-live.example.com:443?type=ws&security=tls&sni=new-live.example.com#JP-NewLive"
      val newLiveDupUri =
        "vless://44444444-4444-4444-4444-444444444444@new-live.example.com:443?type=ws&security=tls&sni=new-live.example.com#JP-NewLive-Dup"
      val sharedInImportUri =
        "vless://33333333-3333-3333-3333-333333333333@shared-custom.example.com:443?type=ws&security=tls&sni=shared-custom.example.com#ImportCopy"
      val invalidInImportUri = "vless://@broken-import.example.com:443#Broken"

      val fakeFetcher =
        object : com.example.data.remote.ConfigFetcher() {
          override suspend fun fetchRawUrl(url: String): String =
            listOf(sharedInImportUri, newLiveUri, newLiveDupUri, invalidInImportUri).joinToString("\n")
        }

      val fakeLatencyProbe =
        object : com.example.data.remote.LatencyProbe() {
          override suspend fun probeSingle(host: String, port: Int): Pair<String, Int> =
            when (host) {
              "old-dead.example.com" -> "" to -1
              else -> "1.1.1.1" to 40
            }

          override suspend fun probeBatch(
            configs: List<com.example.domain.model.ParsedV2RayConfig>,
            onProgress: (com.example.data.remote.ProbeProgress) -> Unit,
          ): List<com.example.data.remote.ProbeResult> =
            configs.map { cfg ->
              val ping = if (cfg.host == "old-dead.example.com") -1 else 40
              com.example.data.remote.ProbeResult(cfg, if (ping > 0) "1.1.1.1" else "", ping)
            }
        }

      val probedNodes = mutableListOf<String>()
      val repo =
        ServerRepository(
          serverDao = dao,
          preferences = prefs,
          configFetcher = fakeFetcher,
          latencyProbe = fakeLatencyProbe,
          facebookBatchProbe = { nodes, onNodeDone ->
            nodes.associate { n ->
              probedNodes.add(n.host)
              val fbMs =
                when (n.host) {
                  "old-useful.example.com" -> 65
                  "shared-custom.example.com" -> 55
                  "new-live.example.com" -> 45
                  else -> -1
                }
              onNodeDone(n, fbMs)
              n.id to fbMs
            }
          },
        )

      val outcome = repo.recheckLivePool()
      val afterRecheck = dao.getAllServersOnce()

      assertEquals(2, afterRecheck.size)
      assertTrue(afterRecheck.any { it.host == "old-useful.example.com" && it.latencyMs == 65 })
      assertTrue(afterRecheck.any { it.host == "shared-custom.example.com" })
      assertFalse(afterRecheck.any { it.host == "old-dead.example.com" })
      assertFalse(afterRecheck.any { it.id == "corrupt_old_id" })
      assertFalse(afterRecheck.any { it.id == "dup_db_row_id" })
      assertEquals(1, probedNodes.count { it == "shared-custom.example.com" })
      assertEquals(2, outcome.retainedOldCount)
      assertEquals(1, outcome.removedDuplicateCount)
      assertEquals(1, outcome.removedInvalidCount)

      val importOutcome = repo.importCustomConfigs("https://user-sub.example.com/list.txt")
      val afterImport = dao.getAllServersOnce()
      assertEquals(2, importOutcome.parsedCount)
      assertEquals(3, afterImport.size)
      assertTrue(afterImport.any { it.host == "old-useful.example.com" })
      assertTrue(afterImport.any { it.host == "new-live.example.com" && it.latencyMs == 45 })
      assertEquals(1, afterImport.count { it.host == "shared-custom.example.com" })
    } finally {
      db.close()
    }
  }
}

