package com.balecast.tv.net

import com.balecast.tv.PlaybackCoordinator
import okhttp3.ConnectionSpec
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

object HttpClients {
    @Volatile
    private var htmlClient: OkHttpClient? = null

    @Volatile
    private var mediaClient: OkHttpClient? = null

    @Volatile
    private var probeClient: OkHttpClient? = null

    fun html(): OkHttpClient {
        htmlClient?.let { return it }
        synchronized(this) {
            htmlClient?.let { return it }
            val client = baseBuilder()
                .connectTimeout(12, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .writeTimeout(15, TimeUnit.SECONDS)
                .callTimeout(25, TimeUnit.SECONDS)
                .build()
            htmlClient = client
            return client
        }
    }

    fun media(): OkHttpClient {
        mediaClient?.let { return it }
        synchronized(this) {
            mediaClient?.let { return it }
            val client = baseBuilder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(20, TimeUnit.SECONDS)
                .build()
            mediaClient = client
            return client
        }
    }

    fun probe(): OkHttpClient {
        probeClient?.let { return it }
        synchronized(this) {
            probeClient?.let { return it }
            val client = baseBuilder()
                .connectTimeout(6, TimeUnit.SECONDS)
                .readTimeout(12, TimeUnit.SECONDS)
                .writeTimeout(8, TimeUnit.SECONDS)
                .callTimeout(15, TimeUnit.SECONDS)
                .build()
            probeClient = client
            return client
        }
    }

    fun shared(): OkHttpClient = media()

    private fun baseBuilder(): OkHttpClient.Builder {
        ConscryptSupport.awaitReady()
        return UnsafeTls.apply(
            OkHttpClient.Builder()
                .followRedirects(true)
                .followSslRedirects(true)
                .retryOnConnectionFailure(true)
                .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS, ConnectionSpec.CLEARTEXT))
                .cookieJar(SiteHttpPolicies.cookieJar)
                .eventListenerFactory { TlsLog.listener() }
        )
    }

    const val CHROME_MOBILE_UA: String = PlaybackCoordinator.DEFAULT_UA
}
