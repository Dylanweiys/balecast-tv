package com.balecast.tv

import android.app.Application
import com.balecast.tv.data.HistoryStore
import com.balecast.tv.data.PrefsResumeStore
import com.balecast.tv.data.PrefsStreamCacheStore
import com.balecast.tv.extract.HttpEpisodeListRefresher
import com.balecast.tv.net.ConscryptSupport
import com.balecast.tv.net.HttpClients

class BaleCastApp : Application() {
    lateinit var historyStore: HistoryStore
        private set
    lateinit var resumeStore: PrefsResumeStore
        private set
    lateinit var streamCache: PrefsStreamCacheStore
        private set
    lateinit var coordinator: PlaybackCoordinator
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        historyStore = HistoryStore(this)
        resumeStore = PrefsResumeStore(this)
        streamCache = PrefsStreamCacheStore(this)
        coordinator = PlaybackCoordinator(
            historyStore,
            resumeStore,
            streamCache,
            HttpEpisodeListRefresher()
        )
        ConscryptSupport.installAsync()
        Thread({
            ConscryptSupport.awaitReady()
            HttpClients.html()
            HttpClients.probe()
            HttpClients.media()
        }, "balecast-http-warmup").apply {
            isDaemon = true
            start()
        }
    }

    companion object {
        lateinit var instance: BaleCastApp
            private set
    }
}
