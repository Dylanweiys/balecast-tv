package com.balecast.tv.data

import com.balecast.tv.server.PhonePage
import com.balecast.tv.server.SupportedLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryTitleTest {
    @Test
    fun webpageTitleWinsAndUrlFallbackOnlyWhenBlank() {
        val url = "https://m.bilibili.com/video/BV1000000001?p=1"
        assertEquals("真正的网页标题", HistoryTitle.resolve("真正的网页标题", url))
        assertEquals("Bilibili BV1000000001", HistoryTitle.resolve("  ", url))
        assertEquals("Bilibili BV1000000001", HistoryTitle.resolve(null, url))
        assertEquals("用户自定义标题", HistoryTitle.resolve("用户自定义标题", "真正的网页标题", url))
        assertEquals("真正的网页标题", HistoryTitle.resolve("  ", "真正的网页标题", url))
        assertEquals("Bilibili BV1000000001", HistoryTitle.resolve(null, "  ", url))
        assertTrue(HistoryTitle.isBetter("真正的网页标题", "m.bilibili.com", url))
        assertFalse(HistoryTitle.isBetter("m.bilibili.com", "真正的网页标题", url))
    }

    @Test
    fun phoneHistoryRowsDoNotRenderRawUrls() {
        val html = PhonePage.html(SupportedLanguage.ZH)
        assertTrue(html.contains("最近播放"))
        assertFalse(html.contains("escapeHtml(it.url)"))
        assertTrue(html.contains("data-url"))
        assertTrue(html.contains("it.title || t(\"untitled\")"))
        assertTrue(html.contains("it.episodeLabel"))
        assertTrue(html.contains("progressText"))
        assertTrue(html.contains("it.customTitle"))
        assertFalse(html.contains("清空记录"))
        assertFalse(html.contains("再次播放"))
        assertFalse(html.contains("src.quality || t(\"playable\")"))
        assertTrue(html.contains("isPlaceholderQuality"))
    }
}
