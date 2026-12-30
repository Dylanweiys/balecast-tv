package com.balecast.tv.player

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.balecast.tv.BaleCastApp
import com.balecast.tv.CoordinatorListener
import com.balecast.tv.PlaybackCoordinator
import com.balecast.tv.R
import com.balecast.tv.ResolvedStream
import com.balecast.tv.data.HistoryProgress
import com.balecast.tv.extract.M3u8Proxy
import com.balecast.tv.extract.PlaybackHeaders
import com.balecast.tv.net.HttpClients
import com.balecast.tv.server.PlaybackStatus
import com.balecast.tv.server.StatusSnapshot

class PlayerActivity : AppCompatActivity(), CoordinatorListener {
    private lateinit var playerView: PlayerView
    private lateinit var hud: View
    private lateinit var hudProgress: SeekBar
    private lateinit var pauseBadge: View
    private lateinit var bufferingSpinner: View
    private lateinit var episodeButton: View
    private lateinit var sourceButton: View
    private lateinit var loadingOverlay: View
    private lateinit var errorOverlay: View
    private lateinit var errorRetry: View
    private lateinit var errorSwitch: View
    private lateinit var errorSubtitle: TextView
    private lateinit var episodeAdapter: EpisodeAdapter
    private lateinit var sourceAdapter: SourceAdapter
    private lateinit var hudController: PlayerHudController
    private lateinit var drawerController: PlayerDrawerController

    private var player: ExoPlayer? = null
    private val main = Handler(Looper.getMainLooper())
    private var streamUrl: String = ""
    private var pageUrl: String = ""
    private var titleText: String = ""
    private var switchingEpisode = false
    private var pendingResumeMs: Long? = null
    private var resumeToastShown = false

    private val progressTick = object : Runnable {
        override fun run() {
            hudController.updateHud()
            player?.let {
                BaleCastApp.instance.coordinator.updateProgress(
                    it.currentPosition,
                    it.duration.coerceAtLeast(0L),
                    it.isPlaying
                )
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
        bindViews()
        hudController = PlayerHudController(
            main = main,
            hud = hud,
            hudTitle = findViewById(R.id.hudTitle),
            hudProgress = hudProgress,
            hudTime = findViewById(R.id.hudTime),
            pauseBadge = pauseBadge,
            bufferingSpinner = bufferingSpinner,
            episodeButton = episodeButton,
            sourceButton = sourceButton,
            sourceButtonLabel = findViewById(R.id.sourceButtonLabel),
            loadingOverlay = loadingOverlay,
            errorOverlay = errorOverlay,
            playerToast = findViewById(R.id.playerToast),
            playerProvider = { player },
            drawerOpen = { drawerController.drawerOpen() }
        )
        hudController.bindSeekBar()

        episodeAdapter = EpisodeAdapter { episode ->
            drawerController.hideDrawers()
            switchingEpisode = true
            saveCurrentProgress()
            showLoading()
            BaleCastApp.instance.coordinator.play(episode.url, null)
        }
        findViewById<RecyclerView>(R.id.episodeList).apply {
            layoutManager = GridLayoutManager(this@PlayerActivity, 5)
            adapter = episodeAdapter
            itemAnimator = null
        }
        sourceAdapter = SourceAdapter { source ->
            drawerController.hideDrawers()
            switchingEpisode = true
            saveCurrentProgress()
            showLoading()
            BaleCastApp.instance.coordinator.play(source.url, null, true)
        }
        findViewById<RecyclerView>(R.id.sourceList).apply {
            layoutManager = LinearLayoutManager(this@PlayerActivity, LinearLayoutManager.HORIZONTAL, false)
            adapter = sourceAdapter
            itemAnimator = null
        }

        drawerController = PlayerDrawerController(
            episodeButton = episodeButton,
            sourceButton = sourceButton,
            episodeDrawer = findViewById(R.id.episodeDrawer),
            sourceDrawer = findViewById(R.id.sourceDrawer),
            episodeList = findViewById(R.id.episodeList),
            sourceList = findViewById(R.id.sourceList),
            hudProgress = hudProgress,
            episodeAdapter = episodeAdapter,
            sourceAdapter = sourceAdapter,
            hideError = { hideError() },
            showHud = { hudController.showHud() },
            hideHud = { hudController.hideHudNow() },
            pageUrl = { pageUrl }
        )
        drawerController.sizeDrawers(resources.displayMetrics.heightPixels)
        drawerController.bindTriggers()
        errorRetry.setOnClickListener { retryPlayback() }
        errorSwitch.setOnClickListener {
            hideError()
            drawerController.showSourceDrawer()
        }

        isRunning = true
        BaleCastApp.instance.coordinator.addListener(this)
        bindFromIntent()
        if (intent.getBooleanExtra(EXTRA_PENDING, false) && streamUrl.isBlank()) {
            showLoading()
            val customTitle = intent.getStringExtra(EXTRA_CUSTOM_TITLE)
            BaleCastApp.instance.coordinator.play(pageUrl, customTitle)
        } else {
            showLoading()
            startPlayback()
        }
        refreshEpisodeUi(BaleCastApp.instance.coordinator.status())
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        val incomingStream = intent.getStringExtra(EXTRA_STREAM).orEmpty()
        val incomingPage = intent.getStringExtra(EXTRA_PAGE).orEmpty()
        if (!PlaybackLaunchGuard.shouldRestartPlayback(
                playerLive = player != null,
                activeStreamUrl = streamUrl,
                activePageUrl = pageUrl,
                incomingStreamUrl = incomingStream,
                incomingPageUrl = incomingPage
            )
        ) {
            setIntent(intent)
            refreshEpisodeUi(BaleCastApp.instance.coordinator.status())
            return
        }
        saveCurrentProgress()
        setIntent(intent)
        bindFromIntent()
        hideError()
        if (streamUrl.isBlank()) {
            showLoading()
        } else {
            startPlayback()
        }
        refreshEpisodeUi(BaleCastApp.instance.coordinator.status())
    }

    override fun onPause() {
        hudController.hideBufferingSpinner()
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
            showLoading()
        }
        if (snapshot.status == PlaybackStatus.ERROR) {
            switchingEpisode = false
            hideLoading()
            showError()
        }
    }

    override fun onDestroy() {
        saveCurrentProgress()
        main.removeCallbacksAndMessages(null)
        hudController.release()
        BaleCastApp.instance.coordinator.removeListener(this)
        releasePlayer()
        isRunning = false
        super.onDestroy()
    }

    override fun onPlayResolved(stream: ResolvedStream) {
        val previousPage = pageUrl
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
        val switchedSource = previousPage.isNotBlank() && previousPage != pageUrl && switchingEpisode
        switchingEpisode = false
        hudController.hideToast()
        drawerController.hideDrawersWithoutFocus()
        hideError()
        showLoading()
        startPlayback()
        refreshEpisodeUi(BaleCastApp.instance.coordinator.status())
        if (switchedSource) {
            val snapshot = BaleCastApp.instance.coordinator.status()
            val label = SourceLabels.currentPill(this, snapshot.sources, snapshot.sourceName, snapshot.resolution)
            hudController.showToast(getString(R.string.player_switched_source, label))
        }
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
                val keepPlaying = exo.playWhenReady
                exo.seekTo((exo.currentPosition - 15_000L).coerceAtLeast(0L))
                exo.playWhenReady = PlayerPausePolicy.playWhenReadyAfterSeek(keepPlaying)
                saveCurrentProgress()
            }
            "seek_forward" -> {
                val keepPlaying = exo.playWhenReady
                val duration = exo.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
                exo.seekTo((exo.currentPosition + 15_000L).coerceAtMost(duration))
                exo.playWhenReady = PlayerPausePolicy.playWhenReadyAfterSeek(keepPlaying)
                saveCurrentProgress()
            }
        }
        hudController.updatePauseUi()
        hudController.showHud()
    }

    override fun onStopPlayback() {
        finishCleanly()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val layer = when {
            errorOverlay.visibility == View.VISIBLE -> PlayerInputLayer.ERROR
            drawerController.drawerOpen() -> PlayerInputLayer.DRAWER
            loadingOverlay.visibility == View.VISIBLE -> PlayerInputLayer.LOADING
            else -> PlayerInputLayer.PLAYBACK
        }
        val result = PlayerInputHandler.route(
            keyCode = event.keyCode,
            actionDown = event.action == KeyEvent.ACTION_DOWN,
            context = PlayerInputContext(
                layer = layer,
                hudVisible = hudController.hudVisible(),
                focusedPill = episodeButton.isFocused || sourceButton.isFocused
            )
        )
        return when (result) {
            PlayerInputResult.Finish -> {
                finishCleanly()
                true
            }
            PlayerInputResult.HideDrawers -> {
                drawerController.hideDrawers()
                true
            }
            PlayerInputResult.PlayPause -> {
                onControl("playpause")
                true
            }
            PlayerInputResult.Play -> {
                onControl("play")
                true
            }
            PlayerInputResult.Pause -> {
                onControl("pause")
                true
            }
            PlayerInputResult.SeekBack -> {
                onControl("seek_back")
                true
            }
            PlayerInputResult.SeekForward -> {
                onControl("seek_forward")
                true
            }
            PlayerInputResult.RevealHudOnSeekBar -> {
                hudController.revealHudOnSeekBar()
                true
            }
            PlayerInputResult.FocusHudControls -> {
                hudController.focusHudControls()
                true
            }
            PlayerInputResult.FocusSeekBar -> {
                hudProgress.requestFocus()
                true
            }
            PlayerInputResult.Consume -> true
            PlayerInputResult.Super -> super.dispatchKeyEvent(event)
        }
    }

    private fun bindViews() {
        playerView = findViewById(R.id.playerView)
        hud = findViewById(R.id.hud)
        hudProgress = findViewById(R.id.hudProgress)
        pauseBadge = findViewById(R.id.pauseBadge)
        bufferingSpinner = findViewById(R.id.bufferingSpinner)
        episodeButton = findViewById(R.id.episodeButton)
        sourceButton = findViewById(R.id.sourceButton)
        loadingOverlay = findViewById(R.id.loadingOverlay)
        errorOverlay = findViewById(R.id.errorOverlay)
        errorRetry = findViewById(R.id.errorRetry)
        errorSwitch = findViewById(R.id.errorSwitch)
        errorSubtitle = findViewById(R.id.errorSubtitle)
    }

    private fun bindFromIntent() {
        streamUrl = intent.getStringExtra(EXTRA_STREAM).orEmpty()
        pageUrl = intent.getStringExtra(EXTRA_PAGE).orEmpty()
        titleText = intent.getStringExtra(EXTRA_TITLE).orEmpty()
    }

    private fun startPlayback() {
        hideError()
        if (streamUrl.isBlank()) {
            showError()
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
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(8_000, 24_000, 1_100, 2_000)
            .build()
        val exo = ExoPlayer.Builder(this)
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
            .build()
        player = exo
        playerView.player = exo
        val resumeMs = BaleCastApp.instance.coordinator.resumePosition(pageUrl, streamUrl)
        pendingResumeMs = resumeMs
        resumeToastShown = false
        val playbackUrl = M3u8Proxy.playbackUrl(
            streamUrl,
            PlaybackHeaders(
                referer = referer.orEmpty(),
                origin = origin.orEmpty(),
                userAgent = ua,
                cookie = cookie.orEmpty()
            )
        )
        val mediaItem = PlayerMediaItems.fromStream(playbackUrl)
        if (resumeMs != null) {
            exo.setMediaItem(mediaItem, resumeMs)
        } else {
            exo.setMediaItem(mediaItem)
        }
        exo.prepare()
        exo.playWhenReady = true
        exo.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                Log.w(TAG, PlaybackErrors.describe(error))
                if (BaleCastApp.instance.coordinator.onCachedStreamFailed()) {
                    switchingEpisode = true
                    showLoading()
                    return
                }
                val fallback = BaleCastApp.instance.coordinator.tryFallbackSource()
                if (fallback != null) {
                    switchingEpisode = true
                    showLoading()
                    return
                }
                showError()
                BaleCastApp.instance.coordinator.onPlaybackError(PlaybackErrors.describe(error))
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (!isPlaying) saveCurrentProgress()
                hudController.updatePauseUi()
                if (isPlaying) {
                    hudController.showHud()
                } else {
                    hudController.keepHudVisible()
                }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                BaleCastApp.instance.coordinator.updateResolution(videoSize.width, videoSize.height)
                hudController.refreshQualityHud(BaleCastApp.instance.coordinator.status(), this@PlayerActivity)
            }

            override fun onTracksChanged(tracks: Tracks) {
                prefer1080OrHighest(exo)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                hudController.updatePauseUi()
                hudController.updateBufferingUi()
                if (playbackState == Player.STATE_READY) {
                    prefer1080OrHighest(exo)
                    BaleCastApp.instance.coordinator.markPlaybackStarted()
                    maybeShowResumeToast()
                    hideLoading()
                }
                if (playbackState == Player.STATE_ENDED) {
                    saveCurrentProgress()
                    val coordinator = BaleCastApp.instance.coordinator
                    if (coordinator.hasNextEpisode()) {
                        switchingEpisode = true
                        hudController.showToast(getString(R.string.player_next_episode))
                        coordinator.playNextEpisode()
                    } else {
                        coordinator.onPlaybackEnded()
                        finish()
                    }
                }
            }
        })
        bindTitle()
        refreshEpisodeUi(BaleCastApp.instance.coordinator.status())
        hudController.refreshQualityHud(BaleCastApp.instance.coordinator.status(), this)
        hudController.showHud()
        hudController.updatePauseUi()
        hudController.updateBufferingUi()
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
        hudController.showToast(getString(R.string.player_resume, HistoryProgress.formatTime(resumeMs)))
        hudController.showHud()
    }

    private fun saveCurrentProgress() {
        val exo = player ?: return
        val durationMs = exo.duration.takeIf { it > 0L } ?: 0L
        val positionMs = exo.currentPosition.coerceAtLeast(0L)
        BaleCastApp.instance.coordinator.saveProgress(pageUrl, streamUrl, positionMs, durationMs)
    }

    private fun refreshEpisodeUi(snapshot: StatusSnapshot) {
        episodeButton.visibility = if (snapshot.episodes.size > 1) View.VISIBLE else View.GONE
        sourceButton.nextFocusLeftId = if (snapshot.episodes.size > 1) R.id.episodeButton else R.id.sourceButton
        hudProgress.nextFocusDownId = if (snapshot.episodes.size > 1) R.id.episodeButton else R.id.sourceButton
        episodeAdapter.submit(snapshot.episodes)
        sourceAdapter.submit(snapshot.sources)
        hudController.refreshQualityHud(snapshot, this)
        bindTitle(snapshot)
        drawerController.refreshIfOpen()
    }

    private fun bindTitle(snapshot: StatusSnapshot = BaleCastApp.instance.coordinator.status()) {
        hudController.bindTitle(titleText, snapshot, getString(R.string.player_now_playing))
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

    private fun showLoading() {
        loadingOverlay.visibility = View.VISIBLE
        hudController.hideBufferingSpinner()
        hudController.updatePauseUi()
    }

    private fun hideLoading() {
        loadingOverlay.visibility = View.GONE
        hudController.updateBufferingUi()
    }

    private fun showError() {
        hideLoading()
        drawerController.hideDrawersWithoutFocus()
        val sources = BaleCastApp.instance.coordinator.status().sources
        val canSwitch = sources.size > 1
        errorSubtitle.setText(
            if (canSwitch) R.string.player_error_retry_switch else R.string.player_error_retry_only
        )
        errorSwitch.visibility = if (canSwitch) View.VISIBLE else View.GONE
        errorOverlay.visibility = View.VISIBLE
        hudController.hideHudNow()
        hudController.hidePauseBadge()
        hudController.hideBufferingSpinner()
        errorRetry.requestFocus()
    }

    private fun hideError() {
        errorOverlay.visibility = View.GONE
    }

    private fun retryPlayback() {
        hideError()
        val url = pageUrl.ifBlank { BaleCastApp.instance.coordinator.status().url }
        if (url.isBlank()) {
            startPlayback()
            return
        }
        showLoading()
        BaleCastApp.instance.coordinator.play(url, null)
    }

    private fun finishCleanly() {
        saveCurrentProgress()
        releasePlayer()
        val coordinator = BaleCastApp.instance.coordinator
        val sniffing = loadingOverlay.visibility == View.VISIBLE ||
            coordinator.status().status == PlaybackStatus.SNIFFING
        if (sniffing) {
            coordinator.onSniffCancelled()
        } else {
            coordinator.markIdle()
        }
        finish()
    }

    private fun releasePlayer() {
        main.removeCallbacks(progressTick)
        main.removeCallbacks(saveTick)
        hudController.hideBufferingSpinner()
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

    companion object {
        const val EXTRA_STREAM = "stream"
        const val EXTRA_PAGE = "page"
        const val EXTRA_TITLE = "title"
        const val EXTRA_UA = "ua"
        const val EXTRA_REFERER = "referer"
        const val EXTRA_ORIGIN = "origin"
        const val EXTRA_COOKIE = "cookie"
        const val EXTRA_PENDING = "pending"
        const val EXTRA_CUSTOM_TITLE = "customTitle"
        @Volatile
        var isRunning: Boolean = false
        private const val SAVE_INTERVAL_MS = 5_000L
        private const val TAG = "BaleCast"
    }
}
