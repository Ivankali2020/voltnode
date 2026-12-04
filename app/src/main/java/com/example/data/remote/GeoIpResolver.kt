package com.example.data.remote

import com.example.domain.model.GeoRegionHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray

class GeoIpResolver(
  private val client: OkHttpClient = NetworkClient.sharedOkHttp,
) {
  private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

  suspend fun resolveCountries(ips: List<String>): Map<String, String> =
    withContext(Dispatchers.IO) {
      val uniqueIps = ips.filter { it.isNotBlank() }.distinct()
      if (uniqueIps.isEmpty()) return@withContext emptyMap()

      val resolved = HashMap<String, String>()
      uniqueIps.chunked(100).forEach { chunk ->
        val payload = JSONArray(chunk).toString()
        val request =
          Request.Builder()
            .url("https://api.country.is/")
            .post(payload.toRequestBody(jsonMediaType))
            .header("Content-Type", "application/json")
            .header("User-Agent", "VoltNode-Android/1.0")
            .build()

        runCatching {
          client.newCall(request).execute().use { response ->
            if (response.isSuccessful) {
              val body = response.body?.string().orEmpty()
              val array = JSONArray(body)
              for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val ip = obj.optString("ip").trim()
                val country = GeoRegionHelper.normalizeCountryCode(obj.optString("country"))
                if (ip.isNotBlank() && country != "XX") {
                  resolved[ip] = country
                }
              }
            }
          }
        }
      }
      resolved
    }
}
