package com.balecast.tv.data

import com.balecast.tv.server.HistoryItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackTitleTest {
    private val urlP1 = "https://www.bilibili.com/video/BV1vfC4zfEPB?p=1"
    private val urlP6 = "https://www.bilibili.com/video/BV1vfC4zfEPB?p=6"
    private val webpageTitle = "【信号 第一季】全16集 4K超清未删减完整版"
    private val customTitle = "我的信号"

    @Test
    fun customTitleBeatsExtractedAndUrlFallback() {
        val decided = PlaybackTitle.decide(customTitle, false, "", "", false, null, urlP1)
        assertEquals(customTitle, decided.title)
        assertTrue(decided.customTitle)
        assertEquals(
            customTitle,
            PlaybackTitle.afterExtraction(true, customTitle, webpageTitle, webpageTitle, urlP1)
        )
    }

    @Test
    fun blankIncomingTitleUsesExtractedThenUrlFallback() {
        val blank = PlaybackTitle.decide("  ", false, "", "", false, null, urlP1)
        assertEquals("Bilibili BV1vfC4zfEPB", blank.title)
        assertFalse(blank.customTitle)
        assertEquals(
            webpageTitle,
            PlaybackTitle.afterExtraction(false, blank.title, webpageTitle, webpageTitle, urlP1)
        )
        assertEquals(
            "Bilibili BV1vfC4zfEPB",
            PlaybackTitle.afterExtraction(false, blank.title, "  ", null, urlP1)
        )
    }

    @Test
    fun episodeSwitchKeepsCustomTitleFromSessionOrHistory() {
        val session = PlaybackTitle.decide(null, true, customTitle, webpageTitle, true, null, urlP6)
        assertEquals(customTitle, session.title)
        assertTrue(session.customTitle)

        val history = HistoryItem(
            title = customTitle,
            url = urlP1,
            playedAt = 1L,
            customTitle = true
        )
        val replay = PlaybackTitle.decide(null, false, "", "", false, history, urlP6)
        assertEquals(customTitle, replay.title)
        assertTrue(replay.customTitle)
    }

    @Test
    fun laterNonBlankCustomTitleReplacesPreviousCustomTitle() {
        val history = HistoryItem(
            title = customTitle,
            url = urlP1,
            playedAt = 1L,
            customTitle = true
        )
        val updated = PlaybackTitle.decide("新的自定义标题", false, "", "", false, history, urlP1)
        assertEquals("新的自定义标题", updated.title)
        assertTrue(updated.customTitle)
    }
}
