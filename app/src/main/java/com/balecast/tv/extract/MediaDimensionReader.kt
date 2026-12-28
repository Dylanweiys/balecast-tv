package com.balecast.tv.extract

import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import android.util.Log
import com.balecast.tv.net.ConscryptSupport

fun interface DimensionReader {
    fun read(sample: ByteArray): Pair<Int, Int>?
}

class MediaExtractorDimensionReader : DimensionReader {
    override fun read(sample: ByteArray): Pair<Int, Int>? {
        if (sample.size < 32) return null
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(ByteArrayMediaDataSource(sample))
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (!mime.startsWith("video/")) continue
                val width = if (format.containsKey(MediaFormat.KEY_WIDTH)) format.getInteger(MediaFormat.KEY_WIDTH) else 0
                val height = if (format.containsKey(MediaFormat.KEY_HEIGHT)) format.getInteger(MediaFormat.KEY_HEIGHT) else 0
                if (width > 0 && height > 0) return width to height
            }
            null
        } catch (e: Exception) {
            Log.d(ConscryptSupport.TAG, "MediaExtractor sample parse failed: ${e.javaClass.simpleName}")
            null
        } finally {
            try {
                extractor.release()
            } catch (_: Exception) {
            }
        }
    }
}

private class ByteArrayMediaDataSource(
    private val data: ByteArray
) : MediaDataSource() {
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (position < 0 || position >= data.size) return -1
        val start = position.toInt()
        val length = minOf(size, data.size - start)
        System.arraycopy(data, start, buffer, offset, length)
        return length
    }

    override fun getSize(): Long = data.size.toLong()

    override fun close() {}
}
