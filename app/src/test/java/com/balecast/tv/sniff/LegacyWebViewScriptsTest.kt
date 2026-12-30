package com.balecast.tv.sniff

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LegacyWebViewScriptsTest {
    @Test
    fun polyfillDefinesMissingEs2019AndEs2020Helpers() {
        val script = LegacyWebViewScripts.POLYFILL_JS
        assertTrue(script.contains("Object.fromEntries"))
        assertTrue(script.contains("Array.prototype.flat"))
        assertTrue(script.contains("Array.prototype.flatMap"))
        assertTrue(script.contains("String.prototype.replaceAll"))
        assertTrue(script.contains("Promise.allSettled"))
        assertTrue(script.contains("globalThis"))
        assertTrue(script.contains("__balecastPolyfill"))
        assertTrue(script.contains("typeof Object.fromEntries !== 'function'"))
    }

    @Test
    fun ajaxHookWrapsXhrAndFetchAndTalksToBridge() {
        val script = LegacyWebViewScripts.AJAX_HOOK_JS
        assertTrue(script.contains("XMLHttpRequest.prototype.open"))
        assertTrue(script.contains("XMLHttpRequest.prototype.send"))
        assertTrue(script.contains("window.fetch"))
        assertTrue(script.contains("response.clone"))
        assertTrue(script.contains("BaleCastSniffer"))
        assertTrue(script.contains("onAjaxPayload"))
        assertTrue(script.contains("__balecastAjaxHook"))
        assertTrue(script.contains("responseURL || this.__balecastUrl"))
    }

    @Test
    fun htmlInjectionIsIdempotentAndEarly() {
        val html = "<html><head><title>x</title></head><body></body></html>"
        val injected = LegacyWebViewScripts.injectIntoHtml(html)
        assertTrue(injected.contains("__balecastPolyfill"))
        assertTrue(injected.indexOf("<script>") < injected.indexOf("<title>"))
        val again = LegacyWebViewScripts.injectIntoHtml(injected)
        assertTrue(again == injected)
        assertFalse(LegacyWebViewScripts.looksLikeHtml("video/mp4", "....ftyp"))
        assertTrue(LegacyWebViewScripts.looksLikeHtml("text/html; charset=utf-8", "<html>"))
    }
}
