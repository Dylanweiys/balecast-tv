package com.balecast.tv.player

import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.balecast.tv.CoordinatorListener
import com.balecast.tv.PlaybackCoordinator
import com.balecast.tv.BaleCastApp
import com.balecast.tv.R
import com.balecast.tv.ResolvedStream
import com.balecast.tv.net.HttpClients
import com.balecast.tv.server.PlaybackStatus
import com.balecast.tv.server.StatusSnapshot
import java.util.Locale

class PlayerActivity : AppCompatActivity(), CoordinatorListener {
    private lateinit var playerView: PlayerView
    private lateinit var hud: View
    private lateinit var hudTitle: TextView
    private lateinit var hudHost: TextView
    private lateinit var hudQuality: TextView
    private lateinit var hudProgress: ProgressBar
    private lateinit var hudTime: TextView
    private lateinit var hudEpisodeHint: TextView
    private lateinit var errorView: TextView
    private lateinit var episodeOverlay: View
    private lateinit var episodeList: RecyclerView
    private lateinit var sourceList: RecyclerView
    private lateinit var sourceOverlayTitle: TextView
    private lateinit var playerToast: TextView
    private lateinit var episodeAdapter: EpisodeAdapter
    private lateinit var sourceAdapter: SourceAdapter

    private var player: ExoPlayer? = null
    private val main = Handler(Looper.getMainLooper())
    private var streamUrl: String = ""
    private var pageUrl: String = ""
    private var titleText: String = ""
    private var switchingEpisode = false
    private var pendingResumeMs: Long? = null
    private var resumeToastShown = false

    private val hideHud = Runnable { hud.visibility = View.GONE }
    private val progressTick = object : Runnable {
        override fun run() {
            updateHud()
            player?.let {
                BaleCastApp.instance.coordinator.updateProgress(it.currentPosition, it.duration.coerceAtLeast(0L), it.isPlaying)
            }
            main.postDelayed(this, 500L)
        }
    }
    private val saveTick = object : Runnable {
        override fun run() {
            if (player?.isPlaying == true) saveCurrentProgress()
            main.postDelayed(this, SAVE_INTERVAL_MS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_player)
        hideSystemUi()

        playerView = findViewById(R.id.playerView)
        hud = findViewById(R.id.hud)
        hudTitle = findViewById(R.id.hudTitle)
        hudHost = findViewById(R.id.hudHost)
        hudQuality = findViewById(R.id.hudQuality)
        hudProgress = findViewById(R.id.hudProgress)
        hudTime = findViewById(R.id.hudTime)
        hudEpisodeHint = findViewById(R.id.hudEpisodeHint)
        errorView = findViewById(R.id.playerError)
        episodeOverlay = findViewById(R.id.episodeOverlay)
        episodeList = findViewById(R.id.episodeList)
        sourceList = findViewById(R.id.sourceList)
        sourceOverlayTitle = findViewById(R.id.sourceOverlayTitle)
        playerToast = findViewById(R.id.playerToast)
        episodeAdapter = EpisodeAdapter { episode ->
            hideEpisodeOverlay()
            switchingEpisode = true
            saveCurrentProgress()
            showToast("正在切换到 ${episode.title.ifBlank { "选集" }}...")
            BaleCastApp.instance.coordinator.play(episode.url, null)
        }
        episodeList.layoutManager = GridLayoutManager(this, 8)
        episodeList.adapter = episodeAdapter
        episodeList.itemAnimator = null
        sourceAdapter = SourceAdapter { source ->
            hideEpisodeOverlay()
            switchingEpisode = true
            saveCurrentProgress()
            showToast("正在切换到 ${source.name.ifBlank { "线路" }}...")
            BaleCastApp.instance.coordinator.play(source.url, null, true)
        }
        sourceList.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        sourceList.adapter = sourceAdapter
        sourceList.itemAnimator = null

        BaleCastApp.instance.coordinator.addListener(this)
        bindFromIntent()
        startPlayback()
        refreshEpisodeUi(BaleCastApp.instance.coordinator.status())
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        saveCurrentProgress()
        setIntent(intent)
        bindFromIntent()
        startPlayback()
        refreshEpisodeUi(BaleCastApp.instance.coordinator.status())
    }

    override fun onPause() {
        saveCurrentProgress()
        super.onPause()
    }

    override fun onStop() {
        saveCurrentProgress()
        super.onStop()
    }

    override fun onStateChanged(snapshot: StatusSnapshot) {
        refreshEpisodeUi(snapshot)
        if (snapshot.status == PlaybackStatus.SNIFFING) {
            saveCurrentProgress()
            releasePlayer()
            if (switchingEpisode) {
                showToast(snapshot.message.ifBlank { "正在解析视频流..." })
            }
        }
        if (snapshot.status == PlaybackStatus.ERROR) {
            switchingEpisode = false
            showError(snapshot.message)
        }
    }

    override fun onDestroy() {
        saveCurrentProgress()
        main.removeCallbacksAndMessages(null)
        BaleCastApp.instance.coordinator.removeListener(this)
        releasePlayer()
        super.onDestroy()
    }

    override fun onPlayResolved(stream: ResolvedStream) {
        saveCurrentProgress()
        streamUrl = stream.streamUrl
        pageUrl = stream.pageUrl
        titleText = stream.title
        intent.putExtra(EXTRA_STREAM, stream.streamUrl)
        intent.putExtra(EXTRA_PAGE, stream.pageUrl)
        intent.putExtra(EXTRA_TITLE, stream.title)
        intent.putExtra(EXTRA_UA, stream.headers.userAgent)
        intent.putExtra(EXTRA_REFERER, stream.headers.referer)
        intent.putExtra(EXTRA_ORIGIN, stream.headers.origin)
        intent.putExtra(EXTRA_COOKIE, stream.headers.cookie)
        switchingEpisode = false
        hideToast()
        hideEpisodeOverlay()
        startPlayback()
        refreshEpisodeUi(BaleCastApp.instance.coordinator.status())
    }

    override fun onControl(action: String) {
        val exo = player ?: return
        when (action) {
            "play" -> exo.play()
            "pause" -> {
                exo.pause()
                saveCurrentProgress()
            }
            "playpause" -> {
                if (exo.isPlaying) {
                    exo.pause()
                    saveCurrentProgress()
                } else {
                    exo.play()
                }
            }
            "seek_back" -> {
                exo.seekTo((exo.currentPosition - 15_000L).coerceAtLeast(0L))
                saveCurrentProgress()
            }
            "seek_forward" -> {
                val duration = exo.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
                exo.seekTo((exo.currentPosition + 15_000L).coerceAtMost(duration))
                saveCurrentProgress()
            }
        }
        showHud()
    }

    override fun onStopPlayback() {
        finishCleanly()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && episodeOverlay.visibility == View.VISIBLE) {
            if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                hideEpisodeOverlay()
                return true
            }
            return super.dispatchKeyEvent(event)
        }
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                KeyEvent.KEYCODE_BUTTON_A -> {
                    onControl("playpause")
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PLAY -> {
                    onControl("play")
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                    onControl("pause")
                    return true
                }
                KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.KEYCODE_MEDIA_REWIND -> {
                    onControl("seek_back")
                    return true
                }
                KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                    onControl("seek_forward")
                    return true
                }
                KeyEvent.KEYCODE_BACK,
                KeyEvent.KEYCODE_MEDIA_STOP -> {
                    finishCleanly()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_MENU -> {
                    val snapshot = BaleCastApp.instance.coordinator.status()
                    if (snapshot.episodes.size > 1 || snapshot.sources.size > 1) {
                        showEpisodeOverlay()
                    } else {
                        showHud()
                    }
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun bindFromIntent() {
        streamUrl = intent.getStringExtra(EXTRA_STREAM).orEmpty()
        pageUrl = intent.getStringExtra(EXTRA_PAGE).orEmpty()
        titleText = intent.getStringExtra(EXTRA_TITLE).orEmpty()
    }

    private fun startPlayback() {
        errorView.visibility = View.GONE
        if (streamUrl.isBlank()) {
            showError("没有可播放的视频地址")
            return
        }
        releasePlayer()
        val ua = intent.getStringExtra(EXTRA_UA) ?: PlaybackCoordinator.DEFAULT_UA
        val referer = intent.getStringExtra(EXTRA_REFERER)
        val origin = intent.getStringExtra(EXTRA_ORIGIN)
        val cookie = intent.getStringExtra(EXTRA_COOKIE)
        val headers = LinkedHashMap<String, String>()
        if (!referer.isNullOrBlank()) headers["Referer"] = referer
        if (!origin.isNullOrBlank()) headers["Origin"] = origin
        if (!cookie.isNullOrBlank()) headers["Cookie"] = cookie

        val httpFactory = OkHttpDataSource.Factory(HttpClients.media())
            .setUserAgent(ua)
            .setDefaultRequestProperties(headers)

        val trackSelector = DefaultTrackSelector(this)
        val exo = ExoPlayer.Builder(this)
            .setTrackSelector(trackSelector)
            .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
            .build()
        player = exo
        playerView.player = exo
        val resumeMs = BaleCastApp.instance.coordinator.resumePosition(pageUrl, streamUrl)
        pendingResumeMs = resumeMs
        resumeToastShown = false
        val mediaItem = MediaItem.fromUri(Uri.parse(streamUrl))
        if (resumeMs != null) {
            exo.setMediaItem(mediaItem, resumeMs)
        } else {
            exo.setMediaItem(mediaItem)
        }
        exo.prepare()
        exo.playWhenReady = true
        exo.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                val fallback = BaleCastApp.instance.coordinator.tryFallbackSource()
                if (fallback != null) {
                    switchingEpisode = true
                    showToast("当前线路失败，正在切换到 ${fallback.name}...")
                    return
                }
                val msg = PlaybackErrors.describe(error)
                showError(msg)
                BaleCastApp.instance.coordinator.onPlaybackError(msg)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (!isPlaying) saveCurrentProgress()
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                BaleCastApp.instance.coordinator.updateResolution(videoSize.width, videoSize.height)
                refreshQualityHud(BaleCastApp.instance.coordinator.status())
            }

            override fun onTracksChanged(tracks: Tracks) {
                prefer1080OrHighest(exo)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    prefer1080OrHighest(exo)
                    maybeShowResumeToast()
                }
                if (playbackState == Player.STATE_ENDED) {
                    saveCurrentProgress()
                    val coordinator = BaleCastApp.instance.coordinator
                    if (coordinator.hasNextEpisode()) {
                        switchingEpisode = true
                        showToast("正在自动播放下一集...")
                        coordinator.playNextEpisode()
                    } else {
                        coordinator.onPlaybackEnded()
                        finish()
                    }
                }
            }
        })
        hudTitle.text = titleText.ifBlank { "正在播放" }
        hudHost.text = hostLabel()
        refreshEpisodeUi(BaleCastApp.instance.coordinator.status())
        refreshQualityHud(BaleCastApp.instance.coordinator.status())
        showHud()
        main.removeCallbacks(progressTick)
        main.removeCallbacks(saveTick)
        main.post(progressTick)
        main.postDelayed(saveTick, SAVE_INTERVAL_MS)
    }

    private fun maybeShowResumeToast() {
        val resumeMs = pendingResumeMs ?: return
        if (resumeToastShown) return
        resumeToastShown = true
        val exo = player
        if (exo != null && exo.currentPosition + 1_500L < resumeMs) {
            exo.seekTo(resumeMs)
        }
        showToast("已从 ${formatTime(resumeMs)} 继续播放")
        showHud()
    }

    private fun saveCurrentProgress() {
        val exo = player ?: return
        val durationMs = exo.duration.takeIf { it > 0L } ?: 0L
        val positionMs = exo.currentPosition.coerceAtLeast(0L)
        BaleCastApp.instance.coordinator.saveProgress(pageUrl, streamUrl, positionMs, durationMs)
    }

    private fun updateHud() {
        val exo = player ?: return
        val duration = exo.duration
        val position = exo.currentPosition.coerceAtLeast(0L)
        if (duration > 0) {
            hudProgress.progress = ((position * 1000L) / duration).toInt().coerceIn(0, 1000)
            hudTime.text = "${formatTime(position)} / ${formatTime(duration)}"
        } else {
            hudProgress.progress = 0
            hudTime.text = formatTime(position)
        }
    }

    private fun showHud() {
        hud.visibility = View.VISIBLE
        main.removeCallbacks(hideHud)
        main.postDelayed(hideHud, 4000L)
    }

    private fun refreshEpisodeUi(snapshot: StatusSnapshot) {
        val count = snapshot.episodes.size
        if (count > 1 && snapshot.currentEpisodeIndex >= 0) {
            hudEpisodeHint.visibility = View.VISIBLE
            hudEpisodeHint.text = "选集 (${snapshot.currentEpisodeIndex + 1}/$count) · 按下键切换"
        } else if (snapshot.sources.size > 1) {
            hudEpisodeHint.visibility = View.VISIBLE
            hudEpisodeHint.text = "按下键切换线路 / 选集"
        } else {
            hudEpisodeHint.visibility = View.GONE
        }
        episodeAdapter.submit(snapshot.episodes)
        sourceAdapter.submit(snapshot.sources)
        refreshQualityHud(snapshot)
        if (episodeOverlay.visibility == View.VISIBLE) {
            episodeAdapter.notifyDataSetChanged()
            sourceAdapter.notifyDataSetChanged()
        }
    }

    private fun refreshQualityHud(snapshot: StatusSnapshot) {
        val badge = listOf(snapshot.sourceName, snapshot.resolution).filter { it.isNotBlank() }.joinToString(" · ")
        if (badge.isBlank()) {
            hudQuality.visibility = View.GONE
        } else {
            hudQuality.visibility = View.VISIBLE
            hudQuality.text = badge
        }
    }

    private fun prefer1080OrHighest(exo: ExoPlayer) {
        data class Candidate(val group: Tracks.Group, val index: Int, val width: Int, val height: Int, val bitrate: Int)
        val candidates = ArrayList<Candidate>()
        exo.currentTracks.groups.forEach { group ->
            if (group.type != C.TRACK_TYPE_VIDEO) return@forEach
            for (i in 0 until group.length) {
                if (!group.isTrackSupported(i)) continue
                val format = group.getTrackFormat(i)
                candidates.add(
                    Candidate(
                        group,
                        i,
                        format.width.coerceAtLeast(0),
                        format.height.coerceAtLeast(0),
                        format.bitrate.coerceAtLeast(0)
                    )
                )
            }
        }
        if (candidates.size <= 1) return
        val preferred = candidates.filter { candidate ->
            candidate.width >= 1800 || candidate.height >= 1000
        }.filter { candidate ->
            candidate.width < 2400 && candidate.height < 1400
        }.maxByOrNull { it.bitrate }
            ?: candidates.maxWithOrNull(compareBy<Candidate> { it.width * it.height }.thenBy { it.bitrate })
            ?: return
        val current = exo.trackSelectionParameters
        val existing = current.overrides[preferred.group.mediaTrackGroup]
        if (existing != null && existing.trackIndices == listOf(preferred.index)) return
        exo.trackSelectionParameters = current.buildUpon()
            .setOverrideForType(TrackSelectionOverride(preferred.group.mediaTrackGroup, preferred.index))
            .build()
    }

    private fun showEpisodeOverlay() {
        val snapshot = BaleCastApp.instance.coordinator.status()
        if (snapshot.episodes.size <= 1 && snapshot.sources.size <= 1) return
        episodeAdapter.submit(snapshot.episodes)
        sourceAdapter.submit(snapshot.sources)
        val showSources = snapshot.sources.size > 1
        sourceOverlayTitle.visibility = if (showSources) View.VISIBLE else View.GONE
        sourceList.visibility = if (showSources) View.VISIBLE else View.GONE
        episodeOverlay.visibility = View.VISIBLE
        hud.visibility = View.GONE
        if (showSources) {
            val sourceIndex = sourceAdapter.currentIndex()
            sourceList.scrollToPosition(sourceIndex)
            sourceList.post {
                sourceList.findViewHolderForAdapterPosition(sourceIndex)?.itemView?.requestFocus()
                    ?: sourceList.requestFocus()
            }
        } else {
            val index = snapshot.currentEpisodeIndex.coerceAtLeast(0)
            episodeList.scrollToPosition(index)
            episodeList.post {
                episodeList.findViewHolderForAdapterPosition(index)?.itemView?.requestFocus()
                    ?: episodeList.requestFocus()
            }
        }
    }

    private fun hideEpisodeOverlay() {
        episodeOverlay.visibility = View.GONE
        playerView.requestFocus()
    }

    private fun showToast(message: String) {
        playerToast.text = message
        playerToast.visibility = View.VISIBLE
        main.removeCallbacks(hideToastRunnable)
        main.postDelayed(hideToastRunnable, 2800L)
    }

    private val hideToastRunnable = Runnable { hideToast() }

    private fun hideToast() {
        playerToast.visibility = View.GONE
    }

    private fun showError(message: String) {
        errorView.visibility = View.VISIBLE
        errorView.text = message.ifBlank { getString(R.string.player_error_generic) }
        showHud()
    }

    private fun finishCleanly() {
        saveCurrentProgress()
        releasePlayer()
        BaleCastApp.instance.coordinator.markIdle("已退出播放")
        finish()
    }

    private fun releasePlayer() {
        main.removeCallbacks(progressTick)
        main.removeCallbacks(saveTick)
        playerView.player = null
        player?.release()
        player = null
    }

    private fun hideSystemUi() {
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            )
    }

    private fun hostLabel(): String {
        return try {
            Uri.parse(streamUrl).host ?: Uri.parse(pageUrl).host.orEmpty()
        } catch (_: Exception) {
            pageUrl
        }
    }

    private fun formatTime(ms: Long): String {
        val total = (ms / 1000L).coerceAtLeast(0L)
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%02d:%02d", m, s)
    }

    companion object {
        const val EXTRA_STREAM = "stream"
        const val EXTRA_PAGE = "page"
        const val EXTRA_TITLE = "title"
        const val EXTRA_UA = "ua"
        const val EXTRA_REFERER = "referer"
        const val EXTRA_ORIGIN = "origin"
        const val EXTRA_COOKIE = "cookie"
        private const val SAVE_INTERVAL_MS = 5_000L
    }
}
