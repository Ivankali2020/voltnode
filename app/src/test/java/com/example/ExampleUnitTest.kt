package com.example

import com.example.data.remote.V2RayConfigParser
import com.example.data.remote.XrayConfigBuilder
import com.example.domain.model.ServerNode
import com.example.domain.model.V2RayProtocol
import org.junit.Assert.*
import org.junit.Test

/**
 * Example local unit test, which will execute on the development machine (host).
 *
 * See [testing documentation](http://d.android.com/tools/testing).
 */
class ExampleUnitTest {
  @Test
  fun addition_isCorrect() {
    assertEquals(4, 2 + 2)
  }

  @Test
  fun dedupKeyAndValidationRejectInvalidAndDuplicateConfigs() {
    val uriA =
      "vless://11111111-1111-1111-1111-111111111111@SG1.Example.com:443?type=ws&security=tls&sni=cdn.example.com&path=/ws#RemarkA"
    val uriB =
      "vless://11111111-1111-1111-1111-111111111111@sg1.example.com:443?type=ws&security=tls&sni=CDN.EXAMPLE.COM&path=/ws#RemarkB"
    val parsedA = V2RayConfigParser.parseSingleUri(uriA)!!
    val parsedB = V2RayConfigParser.parseSingleUri(uriB)!!

    assertEquals(V2RayConfigParser.dedupKey(parsedA), V2RayConfigParser.dedupKey(parsedB))
    assertTrue(V2RayConfigParser.isValidParsedConfig(parsedA))

    // Reality without pbk is rejected
    assertNull(
      V2RayConfigParser.parseSingleUri(
        "vless://11111111-1111-1111-1111-111111111111@1.1.1.1:443?security=reality&sni=www.cloudflare.com#NoPbk"
      )
    )

    val realityNoPbkNode =
      ServerNode(
        id = "r1",
        rawUri =
          "vless://11111111-1111-1111-1111-111111111111@1.1.1.1:443?security=reality&sni=www.cloudflare.com#NoPbk",
        protocol = V2RayProtocol.VLESS,
        remark = "NoPbk",
        host = "1.1.1.1",
        port = 443,
        resolvedIp = "1.1.1.1",
        latencyMs = 50,
        transport = "tcp",
        tlsSecurity = "reality",
        sni = "www.cloudflare.com",
        path = "",
        userIdOrPassword = "11111111-1111-1111-1111-111111111111",
        encryptionOrMethod = "none",
        lastCheckedAt = 1000L,
      )
    assertFalse(XrayConfigBuilder.isProbeableConfig(realityNoPbkNode))
  }

  @Test
  fun parseSubscriptionDetailedFiltersDuplicatesAndInvalidConfigs() {
    val valid1 =
      "vless://11111111-1111-1111-1111-111111111111@sg1.example.com:443?type=ws&security=tls&sni=sg1.example.com#One"
    val dup =
      "vless://11111111-1111-1111-1111-111111111111@SG1.EXAMPLE.COM:443?type=ws&security=tls&sni=sg1.example.com#Dup"
    val invalid = "vless://@bad.example.com:443#Bad"
    val result = V2RayConfigParser.parseSubscriptionDetailed(listOf(valid1, dup, invalid).joinToString("\n"))
    assertEquals(1, result.configs.size)
    assertEquals(1, result.duplicateRemovedCount)
    assertEquals(1, result.invalidRemovedCount)
  }
}
