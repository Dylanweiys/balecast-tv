package com.balecast.tv.sniff

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdFilterTest {
    @Test
    fun rejectsCommonAdAndTrackerHosts() {
        assertTrue(AdFilter.isAdOrTracker("https://googleads.g.doubleclick.net/pagead/id"))
        assertTrue(AdFilter.isAdOrTracker("https://www.googlesyndication.com/pagead/js/adsbygoogle.js"))
        assertTrue(AdFilter.isAdOrTracker("https://www.google-analytics.com/collect?v=1"))
        assertTrue(AdFilter.isAdOrTracker("https://hm.baidu.com/hm.js?abc"))
        assertTrue(AdFilter.isAdOrTracker("https://pos.baidu.com/s?edi=1"))
    }

    @Test
    fun rejectsAdPathsAndTinyClips() {
        assertTrue(AdFilter.shouldReject("https://cdn.example.com/ads/preroll.m3u8"))
        assertTrue(AdFilter.isTinyAdClip("https://cdn.example.com/static/ad.mp4"))
        assertTrue(AdFilter.shouldReject("https://cdn.example.com/ads/clip.mp4", contentLength = 40_000))
        assertFalse(AdFilter.shouldReject("https://cdn.example.com/video/clip.mp4", contentLength = 40_000))
    }

    @Test
    fun keepsRealPlaybackUrls() {
        assertFalse(AdFilter.shouldReject("https://cdn.example.com/hls/index.m3u8?token=1"))
        assertFalse(AdFilter.shouldReject("https://vod.example.com/play/abc.mp4"))
        assertFalse(AdFilter.isAdOrTracker("https://cms.example.com/vod/123.html"))
    }

    @Test
    fun detectsGenericAdApiEndpointsWithoutFlaggingVideoApis() {
        assertTrue(AdFilter.isAdApiUrl("https://play.example.com/api/video/getadsdatalist?id=9"))
        assertTrue(AdFilter.isAdApiUrl("https://play.example.com/ads/preroll.json"))
        assertTrue(AdFilter.isAdApiUrl("https://play.example.com/v1/advert/list"))
        assertTrue(AdFilter.isAdApiUrl("https://play.example.com/api/ad_list"))
        assertTrue(AdFilter.isAdApiUrl("https://play.example.com/vmap/schedule.xml"))
        assertTrue(AdFilter.isAdApiUrl("https://play.example.com/vast/pre_roll"))
        assertFalse(AdFilter.isAdApiUrl("https://play.example.com/api/video/detail"))
        assertFalse(AdFilter.isAdApiUrl("https://play.example.com/dplay/123/ep1"))
        assertFalse(AdFilter.isAdApiUrl("https://play.example.com/play/vod/123"))
        assertFalse(AdFilter.isAdApiUrl("https://cdn.example.com/video/movie-1080p.m3u8"))
    }
}
