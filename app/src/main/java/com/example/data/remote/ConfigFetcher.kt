package com.example.data.remote

import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

open class ConfigFetcher(
  private val client: OkHttpClient = NetworkClient.sharedOkHttp,
) {
  open suspend fun fetchRawUrl(url: String): String =
    withContext(Dispatchers.IO) {
      val trimmed = url.trim()
      val request =
        Request.Builder()
          .url(trimmed)
          .header("User-Agent", "VoltNode-Android/1.0")
          .get()
          .build()
      client.newCall(request).execute().use { response ->
        if (!response.isSuccessful) {
          throw IOException("HTTP ${response.code} fetching subscription URL")
        }
        val body = response.body?.string().orEmpty()
        if (body.isBlank()) {
          throw IOException("Subscription URL returned empty body")
        }
        body
      }
    }
}
