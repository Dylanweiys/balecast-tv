package com.balecast.tv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HistoryProgressTest {
    @Test
    fun formatsEpisodeProgressAndFinishedState() {
        assertEquals(
            "第 4 集 · 24:15 / 45:00",
            HistoryProgress.subtitle("第 4 集", 24 * 60_000L + 15_000L, 45 * 60_000L, "已看完")
        )
        assertEquals(
            "12:05 / 38:20",
            HistoryProgress.subtitle("", 12 * 60_000L + 5_000L, 38 * 60_000L + 20_000L, "Finished")
        )
        assertEquals(
            "第 12 集 · 已看完",
            HistoryProgress.subtitle("第 12 集", 50 * 60_000L, 52 * 60_000L, "已看完")
        )
        assertEquals("第 2 集", HistoryProgress.subtitle("第 2 集", 1_000L, 50 * 60_000L, "已看完"))
        assertNull(HistoryProgress.subtitle("", 1_000L, 50 * 60_000L, "已看完"))
    }
}
