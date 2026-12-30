package com.balecast.tv.extract

import android.util.Log
import com.balecast.tv.net.ConscryptSupport
import com.balecast.tv.net.HttpClients
import com.balecast.tv.net.ResolveSession
import com.balecast.tv.net.TlsLog
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.SocketTimeoutException
import java.nio.charset.Charset
import javax.net.ssl.SSLException

sealed class FetchResult {
    data class Ok(
        val finalUrl: String,
        val body: String,
        val code: Int,
        val setCookies: List<String> = emptyList(),
        val cookie: String = ""
    ) : FetchResult()
    data class HttpError(val code: Int, val message: String) : FetchResult()
    data class NetworkError(val message: String) : FetchResult()
}

interface PageLoader {
    fun fetch(url: String): FetchResult

    fun fetch(url: String, context: FetchContext): FetchResult = fetch(url)
}

class PageFetcher(
    client: OkHttpClient? = null
) : PageLoader {
    private val client: OkHttpClient by lazy { client ?: HttpClients.html() }

    override fun fetch(url: String): FetchResult = fetch(url, FetchContext())

    override fun fetch(url: String, context: FetchContext): FetchResult {
        val builder = Request.Builder()
            .url(OnclickEpisodeExtractor.fetchUrl(url))
            .get()
            .header("User-Agent", context.userAgent.ifBlank { HttpClients.CHROME_MOBILE_UA })
            .header("Accept", acceptFor())
            .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
            .header("Referer", context.referer.ifBlank { refererFor(url) })
        if (context.cookie.isNotBlank()) builder.header("Cookie", context.cookie)
        val origin = HeaderPropagator.originOf(context.referer.ifBlank { url })
        if (origin.isNotBlank()) builder.header("Origin", origin)
        com.balecast.tv.net.SiteHttpPolicies.apply(builder, url)
        val request = builder.build()
        return try {
            ResolveSession.execute(client, request).use { response ->
                val code = response.code
                Log.d(
                    ConscryptSupport.TAG,
                    "Stage1 HTTP $code ${response.request.url} ${TlsLog.handshakeSummary(response.handshake)}"
                )
                val setCookies = response.headers("Set-Cookie")
                val cookie = HeaderPropagator.mergeCookies(context.cookie, setCookies)
                val body = response.body?.byteStream()?.use { input ->
                    readLimited(input, charsetOf(response.header("Content-Type")))
                }.orEmpty()
                if (!response.isSuccessful) {
                    FetchResult.HttpError(code, "HTTP $code")
                } else {
                    FetchResult.Ok(response.request.url.toString(), body, code, setCookies, cookie)
                }
            }
        } catch (e: SocketTimeoutException) {
            Log.e(ConscryptSupport.TAG, "Stage1 timeout $url :: ${TlsLog.exceptionChain(e)}")
            FetchResult.NetworkError("网络超时：${e.message ?: "timeout"}")
        } catch (e: SSLException) {
            Log.e(ConscryptSupport.TAG, "Stage1 TLS failure $url :: ${TlsLog.exceptionChain(e)}")
            FetchResult.NetworkError("TLS/证书错误：${TlsLog.exceptionChain(e)}")
        } catch (e: IOException) {
            Log.e(ConscryptSupport.TAG, "Stage1 network failure $url :: ${TlsLog.exceptionChain(e)}")
            FetchResult.NetworkError("网络错误：${TlsLog.exceptionChain(e)}")
        } catch (e: Exception) {
            Log.e(ConscryptSupport.TAG, "Stage1 failure $url :: ${TlsLog.exceptionChain(e)}")
            FetchResult.NetworkError(TlsLog.exceptionChain(e).ifBlank { e.javaClass.simpleName })
        }
    }

    private fun readLimited(input: java.io.InputStream, charset: Charset): String {
        val out = java.io.ByteArrayOutputStream(32 * 1024)
        val buf = ByteArray(16 * 1024)
        var remaining = MAX_BYTES
        while (remaining > 0) {
            val read = input.read(buf, 0, minOf(buf.size, remaining))
            if (read <= 0) break
            out.write(buf, 0, read)
            remaining -= read
        }
        return String(out.toByteArray(), charset)
    }

    private fun charsetOf(contentType: String?): Charset {
        val raw = contentType.orEmpty()
        val marker = "charset="
        val idx = raw.indexOf(marker, ignoreCase = true)
        if (idx >= 0) {
            val name = raw.substring(idx + marker.length).substringBefore(';').trim().trim('"', '\'')
            try {
                return Charset.forName(name)
            } catch (_: Exception) {
            }
        }
        return Charsets.UTF_8
    }

    private fun acceptFor(): String {
        return "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
    }

    private fun refererFor(url: String): String {
        return try {
            val uri = java.net.URI(url)
            val scheme = uri.scheme ?: "https"
            val host = uri.host ?: return url
            "$scheme://$host/"
        } catch (_: Exception) {
            url
        }
    }

    companion object {
        private const val MAX_BYTES = 768 * 1024
    }
}
