package com.balecast.tv.net

import android.util.Log
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.Handshake
import java.io.IOException

object TlsLog {
    fun exceptionChain(error: Throwable?): String {
        if (error == null) return ""
        val parts = ArrayList<String>()
        var current: Throwable? = error
        var depth = 0
        while (current != null && depth < 8) {
            val message = current.message?.trim().orEmpty()
            parts += if (message.isBlank()) current.javaClass.name else "${current.javaClass.name}: $message"
            current = current.cause
            depth++
        }
        return parts.joinToString(" <- ")
    }

    fun handshakeSummary(handshake: Handshake?): String {
        if (handshake == null) return "handshake=none"
        return "tls=${handshake.tlsVersion} cipher=${handshake.cipherSuite}"
    }

    fun listener(): EventListener = object : EventListener() {
        override fun secureConnectEnd(call: Call, handshake: Handshake?) {
            Log.d(
                ConscryptSupport.TAG,
                "TLS success ${call.request().url} ${handshakeSummary(handshake)}"
            )
        }

        override fun callFailed(call: Call, ioe: IOException) {
            Log.e(
                ConscryptSupport.TAG,
                "HTTP/TLS failure ${call.request().url} :: ${exceptionChain(ioe)}"
            )
        }
    }
}
