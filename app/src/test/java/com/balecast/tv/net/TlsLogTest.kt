package com.balecast.tv.net

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import javax.net.ssl.SSLHandshakeException

class TlsLogTest {
    @Test
    fun formatsExceptionChain() {
        val root = SSLHandshakeException("Connection closed by peer")
        val wrapped = IOException("fetch failed", root)
        val text = TlsLog.exceptionChain(wrapped)
        assertTrue(text.contains("IOException: fetch failed"))
        assertTrue(text.contains("SSLHandshakeException: Connection closed by peer"))
        assertTrue(text.contains("<-"))
    }
}
