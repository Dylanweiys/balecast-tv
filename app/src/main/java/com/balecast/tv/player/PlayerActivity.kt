package com.balecast.tv.player

import android.net.Uri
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
import androidx.media3.common.MediaItem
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
import com.balecast.tv.net.HttpClients
import com.balecast.tv.server.PlaybackStatus
import com.balecast.tv.server.StatusSnapshot

class PlayerActivity : AppCompatActivity(), CoordinatorListener {
    private lateinit var playerView: PlayerView
    private lateinit var hud: View
    private lateinit var hudTitle: TextView
    private lateinit var hudProgress: SeekBar
    private lateinit var hudTime: TextView
    private lateinit var pauseBadge: View
    private lateinit var bufferingSpinner: View
    private lateinit var episodeButton: View
    private lateinit var sourceButton: View
    private lateinit var sourceButtonLabel: TextView
    private lateinit var episodeDrawer: View
    private lateinit var sourceDrawer: View
    private lateinit var episodeList: RecyclerView
    private lateinit var sourceList: RecyclerView
    private lateinit var loadingOverlay: View
    private lateinit var errorOverlay: View
    private lateinit var errorRetry: View
    private lateinit var errorSwitch: View
    private lateinit var errorSubtitle: TextView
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
    private var lastHudTime: String = ""
    private var lastHudProgress = -1
    private var lastSourceLabel: String = ""
    private var lastTitleLabel: String = ""
    private var lastDrawerTrigger: View? = null
    private var bufferingSpinnerArmed = false

    private val hideHud = Runnable {
        if (player?.isPlaying == true && !drawerOpen() && errorOverlay.visibility != View.VISIBLE) {
            hud.visibility = View.GONE
        }
    }
    private val progressTick = object : Runnable {
        override fun run() {
            updateHud()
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

        playerView = findViewById(R.id.playerView)
        hud = findViewById(R.id.hud)
        hudTitle = findViewById(R.id.hudTitle)
        hudProgress = findViewById(R.id.hudProgress)
        hudTime = findViewById(R.id.hudTime)
        pauseBadge = findViewById(R.id.pauseBadge)
        bufferingSpinner = findViewById(R.id.bufferingSpinner)
        episodeButton = findViewById(R.id.episodeButton)
        sourceButton = findViewById(R.id.sourceButton)
        sourceButtonLabel = findViewById(R.id.sourceButtonLabel)
        episodeDrawer = findViewById(R.id.episodeDrawer)
        sourceDrawer = findViewById(R.id.sourceDrawer)
        episodeList = findViewById(R.id.episodeList)
        sourceList = findViewById(R.id.sourceList)
        loadingOverlay = findViewById(R.id.loadingOverlay)
        errorOverlay = findViewById(R.id.errorOverlay)
        errorRetry = findViewById(R.id.errorRetry)
        errorSwitch = findViewById(R.id.errorSwitch)
        errorSubtitle = findViewById(R.id.errorSubtitle)
        playerToast = findViewById(R.id.playerToast)

        hudProgress.isEnabled = true
        hudProgress.isFocusable = true
        hudProgress.setOnTouchListener { _, _ -> true }
        sizeDrawers()

        episodeAdapter = EpisodeAdapter { episode ->
            hideDrawers()
            switchingEpisode = true
            saveCurrentProgress()
            showLoading()
            BaleCastApp.instance.coordinator.play(episode.url, null)
        }
        episodeList.layoutManager = GridLayoutManager(this, 5)
        episodeList.adapter = episodeAdapter
        episodeList.itemAnimator = null

        sourceAdapter = SourceAdapter { source ->
            hideDrawers()
            switchingEpisode = true
            saveCurrentProgress()
            showLoading()
            BaleCastApp.instance.coordinator.play(source.url, null, true)
        }
        sourceList.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        sourceList.adapter = sourceAdapter
        sourceList.itemAnimator = null

        episodeButton.setOnClickListener {
            lastDrawerTrigger = episodeButton
            showEpisodeDrawer()
        }
        sourceButton.setOnClickListener {
            lastDrawerTrigger = sourceButton
            showSourceDrawer()
        }
        errorRetry.setOnClickListener { retryPlayback() }
        errorSwitch.setOnClickListener {
            hideError()
            showSourceDrawer()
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
        hideBufferingSpinner()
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
        hideToast()
        hideDrawers()
        hideError()
        showLoading()
        startPlayback()
        refreshEpisodeUi(BaleCastApp.instance.coordinator.status())
        if (switchedSource) {
            val snapshot = BaleCastApp.instance.coordinator.status()
            val label = SourceLabels.currentPill(this, snapshot.sources, snapshot.sourceName, snapshot.resolution)
            showToast(getString(R.string.player_switched_source, label))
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
        updatePauseUi()
        showHud()
    }

    override fun onStopPlayback() {
        finishCleanly()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && errorOverlay.visibility == View.VISIBLE) {
            if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                finishCleanly()
                return true
            }
            return super.dispatchKeyEvent(event)
        }
        if (event.action == KeyEvent.ACTION_DOWN && drawerOpen()) {
            if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                hideDrawers()
                return true
            }
            return super.dispatchKeyEvent(event)
        }
        if (event.action == KeyEvent.ACTION_DOWN && loadingOverlay.visibility == View.VISIBLE) {
            if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                finishCleanly()
                return true
            }
            return true
        }
        if (event.action == KeyEvent.ACTION_DOWN) {
            val focusedPill = episodeButton.isFocused || sourceButton.isFocused
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                KeyEvent.KEYCODE_BUTTON_A -> {
                    if (focusedPill) return super.dispatchKeyEvent(event)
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
                    if (focusedPill) return super.dispatchKeyEvent(event)
                    onControl("seek_back")
                    return true
                }
                KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                    if (focusedPill) return super.dispatchKeyEvent(event)
                    onControl("seek_forward")
                    return true
                }
                KeyEvent.KEYCODE_BACK,
                KeyEvent.KEYCODE_MEDIA_STOP -> {
                    finishCleanly()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (hud.visibility != View.VISIBLE) {
                        revealHudOnSeekBar()
                    } else if (!focusedPill) {
                        focusHudControls()
                    }
                    return true
                }
                KeyEvent.KEYCODE_DPAD_UP -> {
                    if (hud.visibility != View.VISIBLE) {
                        revealHudOnSeekBar()
                    } else if (focusedPill) {
                        hudProgress.requestFocus()
                    }
                    return true
                }
                KeyEvent.KEYCODE_MENU -> {
                    revealHudOnSeekBar()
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
            .setBufferDurationsMs(
                8_000,
                24_000,
                1_100,
                2_000
            )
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
                updatePauseUi()
                if (isPlaying) {
                    showHud()
                } else {
                    hud.visibility = View.VISIBLE
                    main.removeCallbacks(hideHud)
                }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                BaleCastApp.instance.coordinator.updateResolution(videoSize.width, videoSize.height)
                refreshQualityHud(BaleCastApp.instance.coordinator.status())
            }

            override fun onTracksChanged(tracks: Tracks) {
                prefer1080OrHighest(exo)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                updatePauseUi()
                updateBufferingUi()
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
                        showToast(getString(R.string.player_next_episode))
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
        refreshQualityHud(BaleCastApp.instance.coordinator.status())
        showHud()
        updatePauseUi()
        updateBufferingUi()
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
        showToast(getString(R.string.player_resume, HistoryProgress.formatTime(resumeMs)))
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
        val progress = if (duration > 0) ((position * 1000L) / duration).toInt().coerceIn(0, 1000) else 0
        val time = if (duration > 0) {
            "${HistoryProgress.formatTime(position)} / ${HistoryProgress.formatTime(duration)}"
        } else {
            HistoryProgress.formatTime(position)
        }
        if (progress != lastHudProgress) {
            hudProgress.progress = progress
            lastHudProgress = progress
        }
        if (time != lastHudTime) {
            hudTime.text = time
            lastHudTime = time
        }
    }

    private fun showHud() {
        hud.visibility = View.VISIBLE
        main.removeCallbacks(hideHud)
        if (player?.isPlaying == true) {
            main.postDelayed(hideHud, 4000L)
        }
    }

    private fun revealHudOnSeekBar() {
        showHud()
        hudProgress.requestFocus()
    }

    private fun refreshEpisodeUi(snapshot: StatusSnapshot) {
        episodeButton.visibility = if (snapshot.episodes.size > 1) View.VISIBLE else View.GONE
        sourceButton.nextFocusLeftId = if (snapshot.episodes.size > 1) R.id.episodeButton else R.id.sourceButton
        hudProgress.nextFocusDownId = if (snapshot.episodes.size > 1) R.id.episodeButton else R.id.sourceButton
        episodeAdapter.submit(snapshot.episodes)
        sourceAdapter.submit(snapshot.sources)
        refreshQualityHud(snapshot)
        bindTitle(snapshot)
        if (episodeDrawer.visibility == View.VISIBLE) {
            episodeAdapter.notifyDataSetChanged()
        }
        if (sourceDrawer.visibility == View.VISIBLE) {
            sourceAdapter.notifyDataSetChanged()
        }
    }

    private fun refreshQualityHud(snapshot: StatusSnapshot) {
        val label = SourceLabels.currentPill(this, snapshot.sources, snapshot.sourceName, snapshot.resolution)
        if (label != lastSourceLabel) {
            sourceButtonLabel.text = label
            lastSourceLabel = label
        }
        sourceButton.visibility = View.VISIBLE
    }

    private fun bindTitle(snapshot: StatusSnapshot = BaleCastApp.instance.coordinator.status()) {
        val episode = snapshot.episodes.firstOrNull { it.current }?.title.orEmpty()
        val base = titleText.ifBlank { snapshot.title }.ifBlank { getString(R.string.player_now_playing) }
        val label = if (episode.isNotBlank() && !base.contains(episode)) "$base · $episode" else base
        if (label != lastTitleLabel) {
            hudTitle.text = label
            lastTitleLabel = label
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

    private fun showEpisodeDrawer() {
        val snapshot = BaleCastApp.instance.coordinator.status()
        if (snapshot.episodes.size <= 1) return
        lastDrawerTrigger = episodeButton
        hideError()
        episodeAdapter.submit(snapshot.episodes)
        episodeDrawer.visibility = View.VISIBLE
        sourceDrawer.visibility = View.GONE
        hud.visibility = View.GONE
        val index = snapshot.currentEpisodeIndex.coerceAtLeast(0)
        episodeList.scrollToPosition(index)
        episodeList.post {
            episodeList.findViewHolderForAdapterPosition(index)?.itemView?.requestFocus()
                ?: episodeList.requestFocus()
        }
    }

    private fun showSourceDrawer() {
        val snapshot = BaleCastApp.instance.coordinator.status()
        val sources = snapshot.sources.ifEmpty {
            listOf(
                com.balecast.tv.server.SourceItem(
                    name = snapshot.sourceName,
                    url = pageUrl.ifBlank { snapshot.url },
                    quality = snapshot.resolution,
                    playable = true,
                    current = true
                )
            )
        }
        lastDrawerTrigger = sourceButton
        hideError()
        sourceAdapter.submit(sources)
        sourceDrawer.visibility = View.VISIBLE
        episodeDrawer.visibility = View.GONE
        hud.visibility = View.GONE
        val sourceIndex = sourceAdapter.currentIndex()
        sourceList.scrollToPosition(sourceIndex)
        sourceList.post {
            sourceList.findViewHolderForAdapterPosition(sourceIndex)?.itemView?.requestFocus()
                ?: sourceList.requestFocus()
        }
    }

    private fun hideDrawers() {
        episodeDrawer.visibility = View.GONE
        sourceDrawer.visibility = View.GONE
        showHud()
        val trigger = lastDrawerTrigger
        if (trigger != null && trigger.visibility == View.VISIBLE) {
            trigger.post { trigger.requestFocus() }
        } else {
            hudProgress.post { hudProgress.requestFocus() }
        }
    }

    private fun drawerOpen(): Boolean {
        return episodeDrawer.visibility == View.VISIBLE || sourceDrawer.visibility == View.VISIBLE
    }

    private fun focusHudControls() {
        showHud()
        if (episodeButton.visibility == View.VISIBLE) {
            episodeButton.requestFocus()
        } else {
            sourceButton.requestFocus()
        }
    }

    private fun showToast(message: String) {
        playerToast.text = message
        playerToast.visibility = View.VISIBLE
        main.removeCallbacks(hideToastRunnable)
        main.postDelayed(hideToastRunnable, 2200L)
    }

    private val hideToastRunnable = Runnable { hideToast() }

    private fun hideToast() {
        playerToast.visibility = View.GONE
    }

    private fun showLoading() {
        loadingOverlay.visibility = View.VISIBLE
        hideBufferingSpinner()
        updatePauseUi()
    }

    private fun hideLoading() {
        loadingOverlay.visibility = View.GONE
        updateBufferingUi()
    }

    private fun showError() {
        hideLoading()
        hideDrawers()
        val sources = BaleCastApp.instance.coordinator.status().sources
        val canSwitch = sources.size > 1
        errorSubtitle.setText(
            if (canSwitch) R.string.player_error_retry_switch else R.string.player_error_retry_only
        )
        errorSwitch.visibility = if (canSwitch) View.VISIBLE else View.GONE
        errorOverlay.visibility = View.VISIBLE
        hud.visibility = View.GONE
        pauseBadge.visibility = View.GONE
        hideBufferingSpinner()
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

    private fun updatePauseUi() {
        val exo = player
        val paused = exo != null && PlayerPausePolicy.shouldShowPauseBadge(
            playWhenReady = exo.playWhenReady,
            buffering = exo.playbackState == Player.STATE_BUFFERING,
            loading = loadingOverlay.visibility == View.VISIBLE,
            error = errorOverlay.visibility == View.VISIBLE
        )
        pauseBadge.visibility = if (paused) View.VISIBLE else View.GONE
        if (paused) {
            hud.visibility = View.VISIBLE
            main.removeCallbacks(hideHud)
        }
        updateBufferingUi()
    }

    private val showBufferingSpinner = Runnable {
        val exo = player
        val show = exo != null && PlayerPausePolicy.shouldShowBufferingSpinner(
            buffering = exo.playbackState == Player.STATE_BUFFERING,
            loading = loadingOverlay.visibility == View.VISIBLE,
            error = errorOverlay.visibility == View.VISIBLE,
            delayElapsed = true
        )
        bufferingSpinner.visibility = if (show) View.VISIBLE else View.GONE
        if (!show) bufferingSpinnerArmed = false
        if (show) pauseBadge.visibility = View.GONE
    }

    private fun updateBufferingUi() {
        val exo = player
        val arm = exo != null && PlayerPausePolicy.shouldArmBufferingSpinner(
            buffering = exo.playbackState == Player.STATE_BUFFERING,
            loading = loadingOverlay.visibility == View.VISIBLE,
            error = errorOverlay.visibility == View.VISIBLE
        )
        if (!arm) {
            hideBufferingSpinner()
            return
        }
        if (bufferingSpinner.visibility == View.VISIBLE) {
            pauseBadge.visibility = View.GONE
            return
        }
        if (!bufferingSpinnerArmed) {
            bufferingSpinnerArmed = true
            main.postDelayed(showBufferingSpinner, PlayerPausePolicy.BUFFERING_SPINNER_DELAY_MS)
        }
    }

    private fun hideBufferingSpinner() {
        main.removeCallbacks(showBufferingSpinner)
        bufferingSpinnerArmed = false
        if (::bufferingSpinner.isInitialized) {
            bufferingSpinner.visibility = View.GONE
        }
    }

    private fun finishCleanly() {
        saveCurrentProgress()
        releasePlayer()
        BaleCastApp.instance.coordinator.markIdle()
        finish()
    }

    private fun releasePlayer() {
        main.removeCallbacks(progressTick)
        main.removeCallbacks(saveTick)
        hideBufferingSpinner()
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

    private fun sizeDrawers() {
        val height = resources.displayMetrics.heightPixels
        episodeDrawer.layoutParams = episodeDrawer.layoutParams.apply {
            this.height = (height * 0.27f).toInt().coerceAtLeast(180)
        }
        sourceDrawer.layoutParams = sourceDrawer.layoutParams.apply {
            this.height = (height * 0.22f).toInt().coerceAtLeast(120)
        }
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
