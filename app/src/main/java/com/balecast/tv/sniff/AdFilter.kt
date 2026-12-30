package com.balecast.tv.sniff

import java.util.Locale

object AdFilter {
    private val adHostSuffixes = listOf(
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "google-analytics.com",
        "googletagmanager.com",
        "googletagservices.com",
        "adservice.google.com",
        "pagead2.googlesyndication.com",
        "adnxs.com",
        "adsrvr.org",
        "adsafeprotected.com",
        "moatads.com",
        "scorecardresearch.com",
        "advertising.com",
        "adform.net",
        "adcolony.com",
        "applovin.com",
        "unityads.unity3d.com",
        "vungle.com",
        "inmobi.com",
        "mopub.com",
        "criteo.com",
        "criteo.net",
        "pubmatic.com",
        "openx.net",
        "rubiconproject.com",
        "casalemedia.com",
        "taboola.com",
        "outbrain.com",
        "popads.net",
        "popcash.net",
        "propellerads.com",
        "exoclick.com",
        "juicyads.com",
        "trafficjunky.net",
        "adsterra.com",
        "hilltopads.net",
        "mgid.com",
        "revcontent.com",
        "smartadserver.com",
        "2mdn.net",
        "admob.com",
        "facebook.net",
        "ads-twitter.com",
        "amazon-adsystem.com",
        "cnzz.com",
        "umeng.com",
        "umengcloud.com",
        "tanx.com",
        "alimama.com",
        "mmstat.com",
        "pos.baidu.com",
        "cpro.baidu.com",
        "cbjs.baidu.com",
        "hm.baidu.com",
        "51.la",
        "gia.jd.com",
        "mediav.com",
        "irs01.com",
        "gentags.net"
    )

    private val adHostLabels = setOf(
        "ad", "ads", "adv", "adx", "adserver", "adservice", "advert", "banner", "tracker", "tracking", "beacon", "pixel"
    )

    private val adPathMarkers = listOf(
        "/ads/",
        "/ad/",
        "/adv/",
        "/advert",
        "/pagead/",
        "/adserver",
        "/preroll",
        "/midroll",
        "/postroll",
        "googleads",
        "/pixel.",
        "/beacon",
        "/tracker",
        "/tracking",
        "adsbygoogle",
        "/commercial/",
        "/ggad/",
        "/adview"
    )

    private val tinyAdClipMarkers = listOf(
        "/ad.mp4",
        "/ads.mp4",
        "advertisement",
        "/ad_",
        "_ad.mp4",
        "/gg.mp4",
        "/adv.mp4",
        "preroll.mp4",
        "adclip"
    )

    fun isAdOrTracker(url: String): Boolean {
        if (url.isBlank()) return false
        val lower = url.lowercase(Locale.US)
        val host = StreamClassifier.hostOf(lower)
        if (host.isNotEmpty()) {
            if (adHostSuffixes.any { host == it || host.endsWith(".$it") }) return true
            val labels = host.split('.', '-', '_')
            if (labels.any { it in adHostLabels }) return true
        }
        if (adPathMarkers.any { lower.contains(it) }) return true
        if (tinyAdClipMarkers.any { lower.contains(it) }) return true
        return false
    }

    fun isTinyAdClip(url: String, contentLength: Long? = null): Boolean {
        val lower = url.lowercase(Locale.US)
        if (tinyAdClipMarkers.any { lower.contains(it) }) return true
        if (contentLength != null && contentLength in 1 until 180_000 && StreamClassifier.looksLikeProgressive(url)) {
            if (isAdOrTracker(url)) return true
        }
        return false
    }

    fun shouldReject(url: String, contentLength: Long? = null): Boolean {
        return isAdOrTracker(url) || isTinyAdClip(url, contentLength)
    }

    fun isAdApiUrl(url: String): Boolean {
        if (url.isBlank()) return false
        val target = pathAndQuery(url).lowercase(Locale.US)
        if (target.isBlank()) return false
        return adApiMarkers.any { target.contains(it) }
    }

    private fun pathAndQuery(url: String): String {
        val trimmed = url.trim()
        val noFragment = trimmed.substringBefore('#')
        val schemeIdx = noFragment.indexOf("://")
        val pathStart = if (schemeIdx >= 0) {
            val slash = noFragment.indexOf('/', schemeIdx + 3)
            if (slash >= 0) slash else noFragment.length
        } else {
            0
        }
        return if (pathStart < noFragment.length) noFragment.substring(pathStart) else "/"
    }

    private val adApiMarkers = listOf(
        "getads",
        "adsdata",
        "adlist",
        "ad_list",
        "advert",
        "preroll",
        "pre_roll",
        "vast",
        "vmap",
        "/ads/",
        "/ad/",
        "adplay",
        "sponsor",
        "banner"
    )
}
