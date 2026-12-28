package com.balecast.tv.net

import android.util.Log
import okhttp3.OkHttpClient
import org.conscrypt.Conscrypt
import java.net.Socket
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.X509ExtendedTrustManager
import javax.net.ssl.X509TrustManager

/**
 * Android 9 TV images often ship an outdated CA store and an old BoringSSL stack.
 * BaleCast uses Conscrypt when available, plus a permissive trust manager, for
 * page fetches and playback only.
 */
object UnsafeTls {
    val trustAllManager: X509TrustManager = object : X509ExtendedTrustManager() {
        override fun checkClientTrusted(chain: Array<X509Certificate>?, authType: String?) = Unit
        override fun checkServerTrusted(chain: Array<X509Certificate>?, authType: String?) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()

        override fun checkClientTrusted(chain: Array<X509Certificate>?, authType: String?, socket: Socket?) = Unit
        override fun checkServerTrusted(chain: Array<X509Certificate>?, authType: String?, socket: Socket?) = Unit
        override fun checkClientTrusted(chain: Array<X509Certificate>?, authType: String?, engine: SSLEngine?) = Unit
        override fun checkServerTrusted(chain: Array<X509Certificate>?, authType: String?, engine: SSLEngine?) = Unit
    }

    val hostnameVerifier: HostnameVerifier = HostnameVerifier { _, _ -> true }

    fun sslSocketFactory(): SSLSocketFactory {
        val provider = ConscryptSupport.provider
        val context = if (provider != null) {
            try {
                SSLContext.getInstance("TLSv1.3", provider)
            } catch (_: Exception) {
                SSLContext.getInstance("TLS", provider)
            }
        } else {
            SSLContext.getInstance("TLS")
        }
        context.init(null, arrayOf(trustAllManager), SecureRandom())
        val factory = context.socketFactory
        val conscrypt = try {
            Conscrypt.isConscrypt(factory)
        } catch (_: Throwable) {
            false
        }
        Log.d(
            ConscryptSupport.TAG,
            "SSLSocketFactory ready protocol=${context.protocol} conscrypt=$conscrypt provider=${provider?.name ?: "platform"}"
        )
        return factory
    }

    fun apply(builder: OkHttpClient.Builder): OkHttpClient.Builder {
        return builder
            .sslSocketFactory(sslSocketFactory(), trustAllManager)
            .hostnameVerifier(hostnameVerifier)
    }
}
