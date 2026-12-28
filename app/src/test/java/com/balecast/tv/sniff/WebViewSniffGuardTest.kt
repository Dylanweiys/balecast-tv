package com.balecast.tv.sniff

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebViewSniffGuardTest {
    @Test
    fun treatsNullRequestHeadersAsEmptyMap() {
        val headers = WebViewSniffGuard.headersOf(null)
        assertTrue(headers.isEmpty())
        assertEquals("", WebViewSniffGuard.urlOf(null))
    }

    @Test
    fun blocksBilibiliAndOtherAppSchemes() {
        assertTrue(WebViewSniffGuard.shouldBlockNavigation("bilibili://video/BV1vfC4zfEPB"))
        assertTrue(WebViewSniffGuard.shouldBlockNavigation("intent://play#Intent;end"))
        assertTrue(WebViewSniffGuard.shouldBlockNavigation("market://details?id=tv.danmaku.bili"))
        assertTrue(WebViewSniffGuard.shouldBlockNavigation("tel:10086"))
        assertTrue(WebViewSniffGuard.shouldBlockNavigation("mailto:tv@example.com"))
        assertFalse(WebViewSniffGuard.shouldBlockNavigation("https://m.bilibili.com/video/BV1vfC4zfEPB"))
        assertFalse(WebViewSniffGuard.shouldBlockNavigation("http://example.com/play"))
        assertFalse(WebViewSniffGuard.shouldBlockNavigation("about:blank"))
    }
}
