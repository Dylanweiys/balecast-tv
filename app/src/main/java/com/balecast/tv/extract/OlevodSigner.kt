package com.balecast.tv.extract

import java.security.MessageDigest

object OlevodSigner {
    fun vv(unixSeconds: Long): String {
        val timestamp = unixSeconds.toString()
        val buckets = Array(4) { StringBuilder() }
        timestamp.forEach { ch ->
            val bits = Integer.toBinaryString(ch.code)
            buckets[0].append(bits.getOrElse(2) { '0' })
            buckets[1].append(bits.getOrElse(3) { '0' })
            buckets[2].append(bits.getOrElse(4) { '0' })
            if (bits.length > 5) buckets[3].append(bits.substring(5))
        }
        val hexParts = buckets.map { bucket ->
            val value = if (bucket.isEmpty()) 0 else bucket.toString().toInt(2)
            value.toString(16).padStart(3, '0')
        }
        val md5 = md5(timestamp)
        return md5.substring(0, 3) + hexParts[0] +
            md5.substring(6, 11) + hexParts[1] +
            md5.substring(14, 19) + hexParts[2] +
            md5.substring(22, 27) + hexParts[3] +
            md5.substring(30)
    }

    fun md5(value: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(value.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { byte -> "%02x".format(byte) }
    }
}
