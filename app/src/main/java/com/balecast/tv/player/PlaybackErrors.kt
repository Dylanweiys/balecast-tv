package com.balecast.tv.player

import androidx.media3.common.PlaybackException
import androidx.media3.datasource.HttpDataSource
import java.net.SocketTimeoutException
import javax.net.ssl.SSLException

object PlaybackErrors {
    fun describe(error: PlaybackException): String {
        val parts = ArrayList<String>()
        parts += "播放失败：${error.errorCodeName} (${error.errorCode})"
        var cause: Throwable? = error.cause
        var depth = 0
        while (cause != null && depth < 5) {
            when (cause) {
                is HttpDataSource.InvalidResponseCodeException ->
                    parts += "HTTP ${cause.responseCode}"
                is HttpDataSource.HttpDataSourceException ->
                    parts += "数据源错误：${cause.message ?: cause.javaClass.simpleName}"
                is SSLException ->
                    parts += "TLS/证书错误：${cause.javaClass.simpleName}: ${cause.message ?: ""}"
                is SocketTimeoutException ->
                    parts += "网络超时：${cause.message ?: "timeout"}"
                else -> {
                    val message = cause.message?.trim().orEmpty()
                    parts += if (message.isBlank()) cause.javaClass.simpleName
                    else "${cause.javaClass.simpleName}: $message"
                }
            }
            cause = cause.cause
            depth++
        }
        if (!error.message.isNullOrBlank() && parts.none { it.contains(error.message!!) }) {
            parts += error.message!!
        }
        return parts.distinct().joinToString(" · ")
    }
}
