package com.example.data.remote

import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient

object NetworkClient {
  val sharedOkHttp: OkHttpClient by lazy {
    OkHttpClient.Builder()
      .connectTimeout(12, TimeUnit.SECONDS)
      .readTimeout(20, TimeUnit.SECONDS)
      .build()
  }
}
