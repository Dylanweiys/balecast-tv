package com.balecast.tv

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.balecast.tv.extract.PageResolver
import com.balecast.tv.extract.ResolveResult
import com.balecast.tv.net.NetworkUtils
import com.balecast.tv.net.ResolveSession
import com.balecast.tv.player.PlaybackLaunchGuard
import com.balecast.tv.player.PlayerActivity
import com.balecast.tv.qr.QrBitmaps
import com.balecast.tv.server.HistoryItem
import com.balecast.tv.server.LanServerService
import com.balecast.tv.server.PlaybackStatus
import com.balecast.tv.server.StatusSnapshot
import com.balecast.tv.sniff.CapturedHeaders
import com.balecast.tv.sniff.StreamCandidate
import com.balecast.tv.sniff.StreamClassifier
import com.balecast.tv.sniff.WebViewSniffer
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.atomic.AtomicInteger

class MainActivity : AppCompatActivity(), CoordinatorListener {
    private lateinit var qrImage: ImageView
    private lateinit var serverUrl: TextView
    private lateinit var connectGroup: View
    private lateinit var loadingGroup: View
    private lateinit var offlineGroup: View
    private lateinit var historyEmpty: View
    private lateinit var historyList: RecyclerView
    private lateinit var loadingOverlay: View
    private lateinit var errorOverlay: View
    private lateinit var errorRetry: View
    private lateinit var errorSwitch: View
    private lateinit var errorSubtitle: TextView
    private lateinit var hiddenHost: ViewGroup
    private lateinit var adapter: HistoryAdapter
    private var sniffer: WebViewSniffer? = null
    private var currentRequest: PlayRequest? = null
    private val main = Handler(Looper.getMainLooper())
    private val resolverExecutor = Executors.newSingleThreadExecutor()
    private val resolveGeneration = AtomicInteger(0)
    private val pageResolver by lazy { PageResolver() }
    private var resolveJob: Future<*>? = null
    private var lastQrUrl: String = ""
    private var lastHistory: List<HistoryItem> = emptyList()
    private var addressWaitStartedAt = 0L
    private var lastLeftState: LeftState? = null

    private val refreshUi = object : Runnable {
        override fun run() {
            bindServerAddress()
            main.postDelayed(this, 4000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        qrImage = findViewById(R.id.qrImage)
        serverUrl = findViewById(R.id.serverUrl)
        connectGroup = findViewById(R.id.connectGroup)
        loadingGroup = findViewById(R.id.loadingGroup)
        offlineGroup = findViewById(R.id.offlineGroup)
        historyEmpty = findViewById(R.id.historyEmpty)
        historyList = findViewById(R.id.historyList)
        loadingOverlay = findViewById(R.id.loadingOverlay)
        errorOverlay = findViewById(R.id.errorOverlay)
        errorRetry = findViewById(R.id.errorRetry)
        errorSwitch = findViewById(R.id.errorSwitch)
        errorSubtitle = findViewById(R.id.errorSubtitle)
        hiddenHost = findViewById(R.id.hiddenWebViewHost)

        adapter = HistoryAdapter(
            finishedLabel = getString(R.string.history_finished),
            onPlay = { item ->
                openHistoryItem(item)
            },
            onDelete = { item, index ->
                BaleCastApp.instance.coordinator.deleteHistory(item.url)
                reloadHistory(force = true)
                restoreHistoryFocus(index)
            },
            onMoveFocus = { fromPosition, toDelete, direction ->
                moveHistoryFocus(fromPosition, toDelete, direction)
            }
        )
        historyList.layoutManager = LinearLayoutManager(this)
        historyList.adapter = adapter
        historyList.itemAnimator = null
        historyList.setHasFixedSize(true)

        errorRetry.setOnClickListener { retryLastPlay() }
        errorSwitch.visibility = View.GONE
        errorRetry.setOnKeyListener { _, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN &&
                (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER)
            ) {
                retryLastPlay()
                true
            } else {
                false
            }
        }

        LanServerService.start(this)
        BaleCastApp.instance.coordinator.addListener(this)
        addressWaitStartedAt = System.currentTimeMillis()
        reloadHistory(force = true)
        bindServerAddress()
        renderStatus(BaleCastApp.instance.coordinator.status())
    }

    override fun onResume() {
        super.onResume()
        reloadHistory()
        bindServerAddress()
        main.post(refreshUi)
    }

    override fun onPause() {
        main.removeCallbacks(refreshUi)
        super.onPause()
    }

    override fun onDestroy() {
        BaleCastApp.instance.coordinator.removeListener(this)
        sniffer?.cancel()
        sniffer = null
        resolveGeneration.incrementAndGet()
        ResolveSession.cancelAll()
        resolveJob?.cancel(true)
        resolverExecutor.shutdownNow()
        hiddenHost.removeAllViews()
        super.onDestroy()
    }

    override fun onSniffRequested(request: PlayRequest) {
        currentRequest = request
        hideError()
        if (!PlayerActivity.isRunning) showLoading()
        sniffer?.cancel()
        ResolveSession.cancelAll()
        resolveJob?.cancel(true)
        val generation = resolveGeneration.incrementAndGet()
        BaleCastApp.instance.coordinator.updateResolvingMessage("resolving")
        resolveJob = resolverExecutor.submit {
            val result = try {
                pageResolver.resolve(request.pageUrl, request.forceSource)
            } catch (e: Exception) {
                ResolveResult.NeedWebView(null, "${e.javaClass.simpleName}: ${e.message ?: "resolve failed"}")
            }
            main.post {
                if (generation != resolveGeneration.get()) return@post
                when (result) {
                    is ResolveResult.Found -> {
                        BaleCastApp.instance.coordinator.applyPlaylist(result.playlist, result.pageUrl)
                        BaleCastApp.instance.coordinator.applySources(
                            result.sources,
                            result.pageUrl,
                            result.sourceName,
                            result.quality
                        )
                        BaleCastApp.instance.coordinator.applySeriesMeta(
                            result.pageUrl,
                            result.seriesKey,
                            result.seriesTitle.ifBlank { result.title },
                            result.episodeLabel
                        )
                        val updated = BaleCastApp.instance.coordinator.applyPageTitle(
                            request,
                            result.seriesTitle.ifBlank { result.title }
                        ).copy(pageUrl = result.pageUrl)
                        currentRequest = updated
                        hideLoading()
                        val kind = StreamClassifier.classify(result.streamUrl, null)
                        val candidate = StreamCandidate(
                            url = result.streamUrl,
                            kind = kind,
                            headers = CapturedHeaders(
                                referer = result.referer.ifBlank {
                                    PlaybackCoordinator.originOf(result.pageUrl)?.plus("/") ?: result.pageUrl
                                },
                                origin = result.origin.ifBlank { PlaybackCoordinator.originOf(result.pageUrl) },
                                userAgent = result.userAgent.ifBlank { PlaybackCoordinator.DEFAULT_UA },
                                cookie = result.cookie.ifBlank { null }
                            )
                        )
                        BaleCastApp.instance.coordinator.onStreamFound(
                            updated,
                            candidate,
                            cookie = result.cookie.ifBlank { null }
                        )
                    }
                    is ResolveResult.NeedWebView -> {
                        BaleCastApp.instance.coordinator.applyPlaylist(result.playlist, request.pageUrl)
                        BaleCastApp.instance.coordinator.applySources(result.sources, request.pageUrl)
                        BaleCastApp.instance.coordinator.applySeriesMeta(
                            request.pageUrl,
                            result.seriesKey,
                            result.seriesTitle.ifBlank { result.title },
                            result.episodeLabel
                        )
                        val updated = BaleCastApp.instance.coordinator.applyPageTitle(
                            request,
                            result.seriesTitle.ifBlank { result.title }
                        )
                        currentRequest = updated
                        Log.i(TAG, "webview fallback: ${result.detail}")
                        BaleCastApp.instance.coordinator.updateResolvingMessage("sniffing")
                        startWebViewSniffer(updated, result.detail)
                    }
                }
            }
        }
    }

    private fun startWebViewSniffer(request: PlayRequest, stage1Detail: String) {
        sniffer?.cancel()
        sniffer = WebViewSniffer(
            host = hiddenHost,
            onFound = { found ->
                val req = currentRequest ?: return@WebViewSniffer
                hideLoading()
                sniffer = null
                if (found.sources.isNotEmpty()) {
                    BaleCastApp.instance.coordinator.applySniffedSources(
                        req.pageUrl,
                        found.sources,
                        found.candidate.url,
                        found.sourceName,
                        found.quality
                    )
                }
                if (found.playlist.episodes.size > 1) {
                    BaleCastApp.instance.coordinator.applyPlaylist(found.playlist, req.pageUrl)
                }
                BaleCastApp.instance.coordinator.onStreamFound(req, found.candidate, found.cookie)
            },
            onFailed = { reason ->
                if (BaleCastApp.instance.coordinator.status().status != PlaybackStatus.SNIFFING) {
                    sniffer = null
                    return@WebViewSniffer
                }
                hideLoading()
                sniffer = null
                val combined = if (stage1Detail.isBlank()) reason else "$reason；$stage1Detail"
                Log.w(TAG, "sniff failed: $combined")
                BaleCastApp.instance.coordinator.onSniffFailed(combined)
            }
        ).also { it.start(request.pageUrl) }
    }

    override fun onPlayResolved(stream: ResolvedStream) {
        hideLoading()
        hideError()
        sniffer?.cancel()
        sniffer = null
        if (!PlaybackLaunchGuard.shouldStartPlayerActivity(PlayerActivity.isRunning)) {
            reloadHistory()
            return
        }
        val intent = Intent(this, PlayerActivity::class.java).apply {
            putExtra(PlayerActivity.EXTRA_STREAM, stream.streamUrl)
            putExtra(PlayerActivity.EXTRA_PAGE, stream.pageUrl)
            putExtra(PlayerActivity.EXTRA_TITLE, stream.title)
            putExtra(PlayerActivity.EXTRA_UA, stream.headers.userAgent)
            putExtra(PlayerActivity.EXTRA_REFERER, stream.headers.referer)
            putExtra(PlayerActivity.EXTRA_ORIGIN, stream.headers.origin)
            putExtra(PlayerActivity.EXTRA_COOKIE, stream.headers.cookie)
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        startActivity(intent)
        reloadHistory()
    }

    override fun onStopPlayback() {
        cancelActiveResolve()
    }

    override fun onStateChanged(snapshot: StatusSnapshot) {
        if (snapshot.status == PlaybackStatus.IDLE) {
            cancelActiveResolve()
        }
        renderStatus(snapshot)
        reloadHistory()
        if (snapshot.status != PlaybackStatus.SNIFFING) {
            hideLoading()
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (loadingOverlay.visibility == View.VISIBLE && keyCode == KeyEvent.KEYCODE_BACK) {
            resolveGeneration.incrementAndGet()
            ResolveSession.cancelAll()
            resolveJob?.cancel(true)
            sniffer?.cancel()
            sniffer = null
            hideLoading()
            BaleCastApp.instance.coordinator.onSniffCancelled()
            return true
        }
        if (errorOverlay.visibility == View.VISIBLE && keyCode == KeyEvent.KEYCODE_BACK) {
            hideError()
            BaleCastApp.instance.coordinator.markIdle()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun bindServerAddress() {
        val port = if (LanServerService.port > 0) LanServerService.port else 8080
        val ip = NetworkUtils.localIpv4(this)
        if (ip.isNullOrBlank()) {
            val connected = NetworkUtils.isConnected(this)
            val waited = System.currentTimeMillis() - addressWaitStartedAt
            if (!connected || waited >= ADDRESS_WAIT_MS) {
                showLeftState(LeftState.OFFLINE)
            } else {
                showLeftState(LeftState.LOADING)
            }
            qrImage.setImageBitmap(null)
            lastQrUrl = ""
            return
        }
        showLeftState(LeftState.CONNECTED)
        val url = "http://$ip:$port"
        if (serverUrl.text?.toString() != url) serverUrl.text = url
        if (url == lastQrUrl && qrImage.drawable != null) return
        lastQrUrl = url
        Thread({
            val bitmap = try {
                QrBitmaps.encode(url, 384)
            } catch (_: Exception) {
                null
            }
            main.post {
                if (lastQrUrl == url && bitmap != null) {
                    qrImage.setImageBitmap(bitmap)
                }
            }
        }, "balecast-qr").apply {
            isDaemon = true
            start()
        }
    }

    private fun showLeftState(state: LeftState) {
        if (lastLeftState == state) return
        lastLeftState = state
        connectGroup.visibility = if (state == LeftState.CONNECTED) View.VISIBLE else View.GONE
        loadingGroup.visibility = if (state == LeftState.LOADING) View.VISIBLE else View.GONE
        offlineGroup.visibility = if (state == LeftState.OFFLINE) View.VISIBLE else View.GONE
    }

    private fun reloadHistory(force: Boolean = false) {
        val items = BaleCastApp.instance.coordinator.history()
        if (!force && items == lastHistory) return
        lastHistory = items
        adapter.submit(items)
        val empty = items.isEmpty()
        historyEmpty.visibility = if (empty) View.VISIBLE else View.GONE
        historyList.visibility = if (empty) View.GONE else View.VISIBLE
    }

    private fun moveHistoryFocus(fromPosition: Int, toDelete: Boolean, direction: Int): Boolean {
        val next = fromPosition + direction
        if (next < 0 || next >= adapter.itemCount) return true
        return focusHistoryTarget(next, toDelete)
    }

    private fun restoreHistoryFocus(deletedIndex: Int) {
        historyList.post {
            if (adapter.itemCount == 0) {
                historyEmpty.requestFocus()
            } else {
                focusHistoryTarget(deletedIndex.coerceAtMost(adapter.itemCount - 1), delete = true)
            }
        }
    }

    private fun focusHistoryTarget(position: Int, delete: Boolean): Boolean {
        if (position !in 0 until adapter.itemCount) return false
        historyList.scrollToPosition(position)
        historyList.post {
            val holder = historyList.findViewHolderForAdapterPosition(position) as? HistoryAdapter.Holder
            if (holder != null) {
                if (delete) holder.delete.requestFocus() else holder.body.requestFocus()
            } else {
                historyList.post {
                    val retry = historyList.findViewHolderForAdapterPosition(position) as? HistoryAdapter.Holder
                    if (retry != null) {
                        if (delete) retry.delete.requestFocus() else retry.body.requestFocus()
                    }
                }
            }
        }
        return true
    }

    private fun renderStatus(snapshot: StatusSnapshot) {
        when (snapshot.status) {
            PlaybackStatus.SNIFFING -> {
                hideError()
                if (!PlayerActivity.isRunning) showLoading()
            }
            PlaybackStatus.ERROR -> {
                hideLoading()
                if (!PlayerActivity.isRunning && BaleCastApp.instance.coordinator.status().status == PlaybackStatus.ERROR) {
                    showError()
                }
            }
            else -> hideError()
        }
    }

    private fun cancelActiveResolve() {
        resolveGeneration.incrementAndGet()
        ResolveSession.cancelAll()
        resolveJob?.cancel(true)
        sniffer?.cancel()
        sniffer = null
        hideLoading()
        hideError()
    }

    private fun showLoading() {
        loadingOverlay.visibility = View.VISIBLE
        loadingOverlay.requestFocus()
    }

    private fun hideLoading() {
        loadingOverlay.visibility = View.GONE
    }

    private fun showError() {
        errorSubtitle.setText(R.string.player_error_retry_only)
        errorSwitch.visibility = View.GONE
        errorOverlay.visibility = View.VISIBLE
        errorRetry.requestFocus()
    }

    private fun hideError() {
        errorOverlay.visibility = View.GONE
    }

    private fun retryLastPlay() {
        val request = currentRequest
        val url = request?.pageUrl ?: BaleCastApp.instance.coordinator.status().url
        if (url.isBlank()) {
            hideError()
            return
        }
        hideError()
        BaleCastApp.instance.coordinator.play(url, request?.title?.takeIf { request.customTitle })
    }

    private fun openHistoryItem(item: HistoryItem) {
        val replayTitle = if (item.customTitle) item.title else null
        PlayerActivity.isRunning = true
        hideLoading()
        val intent = Intent(this, PlayerActivity::class.java).apply {
            putExtra(PlayerActivity.EXTRA_PAGE, item.url)
            putExtra(PlayerActivity.EXTRA_TITLE, item.title)
            putExtra(PlayerActivity.EXTRA_PENDING, true)
            putExtra(PlayerActivity.EXTRA_CUSTOM_TITLE, replayTitle)
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        startActivity(intent)
    }

    private enum class LeftState { LOADING, CONNECTED, OFFLINE }

    companion object {
        private const val TAG = "BaleCast"
        private const val ADDRESS_WAIT_MS = 8_000L
    }
}
