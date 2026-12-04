package com.example.data.remote

import com.example.domain.model.SubscriptionFeed
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

class ConfigFetcher(
  private val client: OkHttpClient = NetworkClient.sharedOkHttp,
) {
  suspend fun fetchRawSubscription(feed: SubscriptionFeed): String =
    withContext(Dispatchers.IO) {
      val urls =
        if (feed == SubscriptionFeed.ALL_CONFIGS) {
          listOf(feed.rawUrl(), SubscriptionFeed.SUB_1.rawUrl())
        } else {
          listOf(feed.rawUrl(), SubscriptionFeed.ALL_CONFIGS.rawUrl())
        }

      var lastError: Throwable? = null
      for (url in urls) {
        val request =
          Request.Builder()
            .url(url)
            .header("User-Agent", "VoltNode-Android/1.0")
            .get()
            .build()
        try {
          client.newCall(request).execute().use { response ->
            if (response.isSuccessful) {
              val body = response.body?.string().orEmpty()
              if (body.isNotBlank()) return@withContext body
            } else {
              lastError = IOException("HTTP ${response.code} from $url")
            }
          }
        } catch (t: Throwable) {
          lastError = t
        }
      }
      throw lastError ?: IOException("Unable to fetch configs from barry-far/V2ray-Config")
    }

  suspend fun fetchRawUrl(url: String): String =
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
