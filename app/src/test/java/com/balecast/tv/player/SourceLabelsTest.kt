package com.balecast.tv.player

import com.balecast.tv.server.SourceItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SourceLabelsTest {
    @Test
    fun knownResolutionRendersNameAndQuality() {
        val source = SourceItem(
            name = "线路1",
            url = "https://cdn.example.com/line1/index.m3u8",
            quality = "1080p",
            playable = true,
            current = true,
            width = 1920,
            height = 1080
        )
        assertEquals("1080p", SourceLabels.resolvedQuality(source))
        assertEquals("线路 1 · 1080p", SourceLabels.formatPill("线路 1", SourceLabels.resolvedQuality(source)))
    }

    @Test
    fun unknownResolutionOmitsPlayableSuffix() {
        val source = SourceItem(
            name = "线路3",
            url = "https://cdn.example.com/line3/index.m3u8",
            quality = "可播放",
            playable = true,
            current = false,
            width = 0,
            height = 0
        )
        val quality = SourceLabels.resolvedQuality(source)
        val pill = SourceLabels.formatPill("线路 3", quality)
        assertEquals("", quality)
        assertEquals("线路 3", pill)
        assertFalse(pill.contains("可播放"))
        assertFalse(pill.contains("Playable"))
        assertFalse(SourceLabels.formatPill("线路 3", "Playable").contains("Playable"))
        assertEquals("线路 3", SourceLabels.formatPill("线路 3", "Playable"))
    }
}
