package com.balecast.tv.net

import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

object ResolveSession {
    private val generation = AtomicInteger(0)
    private val calls = ConcurrentHashMap.newKeySet<Call>()

    fun begin(): Int {
        cancelAll()
        return generation.incrementAndGet()
    }

    fun current(): Int = generation.get()

    fun isActive(token: Int): Boolean = token == generation.get()

    fun cancelAll() {
        generation.incrementAndGet()
        calls.forEach { call ->
            try {
                call.cancel()
            } catch (_: Exception) {
            }
        }
        calls.clear()
    }

    fun execute(client: OkHttpClient, request: Request): Response {
        ConscryptSupport.awaitReady()
        val call = client.newCall(request)
        calls.add(call)
        return try {
            call.execute()
        } finally {
            calls.remove(call)
        }
    }
}
