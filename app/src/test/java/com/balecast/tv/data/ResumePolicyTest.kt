package com.balecast.tv.data

import com.balecast.tv.server.HistoryItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ResumePolicyTest {
    @Test
    fun ignoresProgressUnderFiveSeconds() {
        val store = MemoryResumeStore()
        store.save("https://site.example/play/1.html", 4_999L, 3_600_000L, nowMs = 1L)
        assertNull(store.get("https://site.example/play/1.html"))
        assertFalse(ResumePolicy.shouldStore(4_999L, 3_600_000L))
        assertNull(ResumePolicy.resumePosition(ResumeRecord("https://site.example/play/1.html", 3_000L, 3_600_000L, 1L)))
    }

    @Test
    fun doesNotOverwriteSavedProgressWithShortReplay() {
        val store = MemoryResumeStore()
        val url = "https://site.example/play/1.html"
        store.save(url, 754_000L, 4_199_000L, nowMs = 10L)
        store.save(url, 2_000L, 4_199_000L, nowMs = 20L)
        val record = store.get(url)
        assertEquals(754_000L, record?.positionMs)
        assertEquals(4_199_000L, record?.durationMs)
    }

    @Test
    fun restoresMidEpisodePosition() {
        val store = MemoryResumeStore()
        val url = "HTTPS://Site.Example/Play/1.html/"
        store.save(url, 754_000L, 4_199_000L, nowMs = 42L)
        val record = store.get("https://site.example/play/1.html")
        assertEquals(754_000L, ResumePolicy.resumePosition(record))
        assertEquals(42L, record?.updatedAt)
        assertTrue(ResumePolicy.shouldStore(754_000L, 4_199_000L))
    }

    @Test
    fun clearsWhenNearEndByRemainingTime() {
        val store = MemoryResumeStore()
        val url = "https://site.example/play/1.html"
        store.save(url, 120_000L, 600_000L, nowMs = 1L)
        store.save(url, 586_000L, 600_000L, nowMs = 2L)
        assertNull(store.get(url))
        assertTrue(ResumePolicy.isFinished(586_000L, 600_000L))
        assertFalse(ResumePolicy.shouldStore(586_000L, 600_000L))
    }

    @Test
    fun clearsWhenProgressAtLeastNinetySixPercent() {
        val store = MemoryResumeStore()
        val url = "https://cdn.example/a.m3u8"
        store.save(url, 100_000L, 1_000_000L, nowMs = 1L)
        store.save(url, 960_000L, 1_000_000L, nowMs = 2L)
        assertNull(store.get(url))
        assertTrue(ResumePolicy.isFinished(960_000L, 1_000_000L))
    }

    @Test
    fun keepsProgressWhenRemainingIsFifteenSecondsOrMoreAndBelowThreshold() {
        assertFalse(ResumePolicy.isFinished(85_000L, 100_000L))
        assertTrue(ResumePolicy.shouldStore(85_000L, 100_000L))
        val store = MemoryResumeStore()
        store.save("https://site.example/vod", 85_000L, 100_000L, nowMs = 3L)
        assertEquals(85_000L, store.get("https://site.example/vod")?.positionMs)
    }

    @Test
    fun normalizeStripsFragmentSlashAndCase() {
        assertEquals(
            "https://site.example/play/1.html",
            ResumePolicy.normalize(" HTTPS://Site.Example/Play/1.html/#ep1 ")
        )
    }
}

class HistoryOpsTest {
    @Test
    fun deletesOnlyTargetedHistoryItem() {
        val items = listOf(
            HistoryItem("第一集", "https://site.example/play/1.html", 1L, 12_000L, 60_000L),
            HistoryItem("第二集", "https://site.example/play/2.html", 2L),
            HistoryItem("第三集", "https://site.example/play/3.html", 3L, 30_000L, 90_000L)
        )
        val next = HistoryOps.delete(items, "HTTPS://Site.Example/Play/2.html/")
        assertEquals(2, next.size)
        assertEquals(
            setOf("https://site.example/play/1.html", "https://site.example/play/3.html"),
            next.map { it.url }.toSet()
        )
        assertEquals(12_000L, next.first { it.url == "https://site.example/play/1.html" }.positionMs)
    }

    @Test
    fun deletingHistoryAlsoClearsResumeRecord() {
        val store = MemoryResumeStore()
        store.save("https://site.example/play/1.html", 20_000L, 80_000L, nowMs = 1L)
        store.save("https://site.example/play/2.html", 30_000L, 80_000L, nowMs = 2L)
        val remaining = HistoryOps.delete(
            listOf(
                HistoryItem("第一集", "https://site.example/play/1.html", 1L),
                HistoryItem("第二集", "https://site.example/play/2.html", 2L)
            ),
            "https://site.example/play/1.html"
        )
        store.clear("https://site.example/play/1.html")
        assertEquals(1, remaining.size)
        assertNull(store.get("https://site.example/play/1.html"))
        assertEquals(30_000L, store.get("https://site.example/play/2.html")?.positionMs)
    }
}
