package com.balecast.tv.player

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import com.balecast.tv.extract.M3u8Proxy
import com.balecast.tv.sniff.StreamClassifier

object PlayerMediaItems {
    fun fromStream(streamUrl: String): MediaItem {
        val builder = MediaItem.Builder().setUri(Uri.parse(streamUrl))
        mimeTypeOf(streamUrl)?.let { builder.setMimeType(it) }
        return builder.build()
    }

    fun mimeTypeOf(streamUrl: String): String? {
        return when {
            M3u8Proxy.isProxyUrl(streamUrl) || StreamClassifier.looksLikeHls(streamUrl) -> MimeTypes.APPLICATION_M3U8
            StreamClassifier.looksLikeDash(streamUrl) -> MimeTypes.APPLICATION_MPD
            else -> null
        }
    }
}
