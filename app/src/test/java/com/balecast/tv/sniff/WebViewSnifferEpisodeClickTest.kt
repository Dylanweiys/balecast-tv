package com.balecast.tv.sniff

import com.balecast.tv.extract.OnclickEpisodeExtractor
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebViewSnifferEpisodeClickTest {
    @Test
    fun episodeClickScriptTargetsGenericSlugAttributes() {
        val script = OnclickEpisodeExtractor.episodeClickJs("ep2")
        assertTrue(script.contains("var slug = 'ep2'"))
        assertTrue(script.contains("ep_slug"))
        assertTrue(script.contains("data-ep"))
        assertTrue(script.contains("data-slug"))
        assertTrue(script.contains("querySelectorAll('[onclick]')"))
        assertTrue(script.contains("node.click()"))
        assertFalse(script.contains("drama.example.com"))
    }

    @Test
    fun episodeClickScriptEscapesQuotesInSlug() {
        val script = OnclickEpisodeExtractor.episodeClickJs("ep'2")
        assertTrue(script.contains("var slug = 'ep\\'2'"))
    }
}
