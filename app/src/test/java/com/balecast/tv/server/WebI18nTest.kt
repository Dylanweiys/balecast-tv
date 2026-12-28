package com.balecast.tv.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WebI18nTest {
    @Test
    fun everyLanguageHasCompleteKeyParityWithEnglish() {
        val english = WebI18n.dictionary(SupportedLanguage.EN)
        assertTrue(english.isNotEmpty())
        SupportedLanguage.registry.forEach { language ->
            val dict = WebI18n.dictionary(language)
            assertEquals("missing keys for ${language.code}", english.keys, dict.keys)
            english.keys.forEach { key ->
                assertTrue("${language.code} has blank value for $key", dict.getValue(key).isNotBlank())
            }
        }
    }

    @Test
    fun resolvesLanguageFromQueryHeaderAndAcceptLanguage() {
        assertEquals(SupportedLanguage.ZH, WebI18n.resolve(queryLang = "zh-CN"))
        assertEquals(SupportedLanguage.JA, WebI18n.resolve(headerLang = "ja"))
        assertEquals(SupportedLanguage.KO, WebI18n.resolve(acceptLanguage = "ko-KR,ko;q=0.9,en;q=0.8"))
        assertEquals(SupportedLanguage.ES, WebI18n.resolve(acceptLanguage = "es-MX,es;q=0.9"))
        assertEquals(SupportedLanguage.EN, WebI18n.resolve(acceptLanguage = "fr-FR,fr;q=0.9"))
        assertEquals(SupportedLanguage.EN, WebI18n.resolve())
        assertEquals("推送播放", WebI18n.t(SupportedLanguage.ZH, "pushPlay"))
        assertEquals("Push to TV", WebI18n.t(SupportedLanguage.EN, "pushPlay"))
    }

    @Test
    fun phonePageEmbedsAllRegisteredLanguages() {
        val html = PhonePage.html(SupportedLanguage.EN)
        SupportedLanguage.registry.forEach { language ->
            assertTrue(html.contains("\"${language.code}\""))
            assertTrue(html.contains(WebI18n.t(language, "pushPlay")))
        }
        assertTrue(html.contains("localStorage"))
        assertTrue(html.contains("navigator.language"))
        assertTrue(!html.contains("小宝影院"))
        assertTrue(!html.contains("清空记录"))
        assertTrue(html.contains("<textarea id=\"url\" rows=\"3\""))
        assertTrue(!html.contains("pasteBtn"))
        assertTrue(html.contains("data:image/png;base64,"))
    }
}
