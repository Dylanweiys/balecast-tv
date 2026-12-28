package com.balecast.tv.net

import android.util.Log
import org.conscrypt.Conscrypt
import java.security.Provider
import java.security.Security

object ConscryptSupport {
    @Volatile
    var provider: Provider? = null
        private set

    @Volatile
    var installed: Boolean = false
        private set

    @Volatile
    private var started = false

    @Volatile
    private var finished = false

    private val lock = Object()

    fun installAsync() {
        synchronized(lock) {
            if (started) return
            started = true
        }
        Thread({
            install()
        }, "balecast-conscrypt").apply {
            isDaemon = true
            start()
        }
    }

    fun awaitReady(timeoutMs: Long = 10_000L) {
        if (finished) return
        if (!started) {
            install()
            return
        }
        val deadline = System.currentTimeMillis() + timeoutMs
        synchronized(lock) {
            while (!finished) {
                val remaining = deadline - System.currentTimeMillis()
                if (remaining <= 0L) break
                try {
                    lock.wait(remaining)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    break
                }
            }
        }
        if (!finished) install()
    }

    @Synchronized
    fun install() {
        if (finished) return
        try {
            if (!Conscrypt.isAvailable()) {
                Log.w(TAG, "Conscrypt is not available on this device")
                return
            }
            val conscrypt = Conscrypt.newProvider()
            Security.insertProviderAt(conscrypt, 1)
            provider = conscrypt
            installed = true
            Log.d(TAG, "Conscrypt installed: ${Conscrypt.version()} provider=${conscrypt.name}")
        } catch (t: Throwable) {
            installed = false
            provider = null
            Log.e(TAG, "Conscrypt install failed: ${TlsLog.exceptionChain(t)}")
        } finally {
            finished = true
            started = true
            synchronized(lock) { lock.notifyAll() }
        }
    }

    const val TAG = "BaleCast"
}
