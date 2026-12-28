package com.balecast.tv

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.balecast.tv.extract.PageResolver
import com.balecast.tv.extract.ResolveResult
import com.balecast.tv.net.ResolveSession
import com.balecast.tv.net.NetworkUtils
import com.balecast.tv.player.PlayerActivity
import com.balecast.tv.qr.QrBitmaps
import com.balecast.tv.server.LanServerService
import com.balecast.tv.server.PlaybackStatus
import com.balecast.tv.server.StatusSnapshot
import com.balecast.tv.sniff.CapturedHeaders
import com.balecast.tv.sniff.WebViewSniffer
import com.balecast.tv.sniff.StreamCandidate
import com.balecast.tv.sniff.StreamClassifier
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.atomic.AtomicInteger

class MainActivity : AppCompatActivity(), CoordinatorListener {
    private lateinit var qrImage: ImageView
    private lateinit var serverUrl: TextView
    private lateinit var statusLine: TextView
    private lateinit var historyEmpty: TextView
    private lateinit var historyList: RecyclerView
    private lateinit var sniffOverlay: View
    private lateinit var sniffMessage: TextView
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
        statusLine = findViewById(R.id.statusLine)
        historyEmpty = findViewById(R.id.historyEmpty)
        historyList = findViewById(R.id.historyList)
        sniffOverlay = findViewById(R.id.sniffOverlay)
        sniffMessage = findViewById(R.id.sniffMessage)
        hiddenHost = findViewById(R.id.hiddenWebViewHost)

        adapter = HistoryAdapter(
            onPlay = { item ->
                val replayTitle = if (item.customTitle) item.title else null
                BaleCastApp.instance.coordinator.play(item.url, replayTitle)
            },
            onDelete = { item, index ->
                BaleCastApp.instance.coordinator.deleteHistory(item.url)
                reloadHistory()
                restoreHistoryFocus(index)
            },
            onMoveFocus = { fromPosition, toDelete, direction ->
                moveHistoryFocus(fromPosition, toDelete, direction)
            }
        )
        historyList.layoutManager = LinearLayoutManager(this)
        historyList.adapter = adapter
        historyList.itemAnimator = null

        val clearHistory = findViewById<Button>(R.id.clearHistory)
        clearHistory.setOnClickListener {
            BaleCastApp.instance.coordinator.clearHistory()
            reloadHistory()
            clearHistory.requestFocus()
        }
        clearHistory.setOnKeyListener { _, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                focusHistoryTarget(0, delete = false)
            } else {
                false
            }
        }

        LanServerService.start(this)
        BaleCastApp.instance.coordinator.addListener(this)
        reloadHistory()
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
        resolveGeneration.incrementAndGet()
        ResolveSession.cancelAll()
        resolveJob?.cancel(true)
        resolverExecutor.shutdownNow()
        super.onDestroy()
    }

    override fun onSniffRequested(request: PlayRequest) {
        currentRequest = request
        sniffOverlay.visibility = View.VISIBLE
        sniffOverlay.requestFocus()
        sniffMessage.text = "正在读取页面配置… 按返回键取消"
        sniffer?.cancel()
        ResolveSession.cancelAll()
        resolveJob?.cancel(true)
        val generation = resolveGeneration.incrementAndGet()
        BaleCastApp.instance.coordinator.updateResolvingMessage("正在读取页面配置并探测线路")
        resolveJob = resolverExecutor.submit {
            val result = try {
                pageResolver.resolve(request.pageUrl, request.forceSource)
            } catch (e: Exception) {
                ResolveResult.NeedWebView(null, "${e.javaClass.simpleName}: ${e.message ?: "解析失败"}")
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
                        val updated = BaleCastApp.instance.coordinator.applyPageTitle(request, result.seriesTitle.ifBlank { result.title })
                            .copy(pageUrl = result.pageUrl)
                        currentRequest = updated
                        sniffOverlay.visibility = View.GONE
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
                        sniffMessage.text = getString(R.string.sniffing_message)
                        BaleCastApp.instance.coordinator.updateResolvingMessage(
                            "网页嗅探中：${result.detail}"
                        )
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
            onFound = { candidate, cookie ->
                val req = currentRequest ?: return@WebViewSniffer
                sniffOverlay.visibility = View.GONE
                BaleCastApp.instance.coordinator.onStreamFound(req, candidate, cookie)
            },
            onFailed = { reason ->
                sniffOverlay.visibility = View.GONE
                val combined = if (stage1Detail.isBlank()) reason else "$reason；$stage1Detail"
                BaleCastApp.instance.coordinator.onSniffFailed(combined)
            }
        ).also { it.start(request.pageUrl) }
    }

    override fun onPlayResolved(stream: ResolvedStream) {
        sniffOverlay.visibility = View.GONE
        sniffer?.cancel()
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
        resolveGeneration.incrementAndGet()
        ResolveSession.cancelAll()
        resolveJob?.cancel(true)
        sniffer?.cancel()
        sniffOverlay.visibility = View.GONE
    }

    override fun onStateChanged(snapshot: StatusSnapshot) {
        renderStatus(snapshot)
        reloadHistory()
        if (snapshot.status != PlaybackStatus.SNIFFING) {
            sniffOverlay.visibility = View.GONE
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (sniffOverlay.visibility == View.VISIBLE && keyCode == KeyEvent.KEYCODE_BACK) {
            resolveGeneration.incrementAndGet()
            ResolveSession.cancelAll()
            resolveJob?.cancel(true)
            sniffer?.cancel()
            sniffOverlay.visibility = View.GONE
            BaleCastApp.instance.coordinator.onSniffCancelled()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun bindServerAddress() {
        val port = if (LanServerService.port > 0) LanServerService.port else 8080
        val ip = NetworkUtils.localIpv4(this)
        if (ip.isNullOrBlank()) {
            serverUrl.text = getString(R.string.home_no_network)
            qrImage.setImageBitmap(null)
            return
        }
        val url = "http://$ip:$port"
        serverUrl.text = url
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

    private fun reloadHistory() {
        val items = BaleCastApp.instance.coordinator.history()
        adapter.submit(items)
        historyEmpty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        historyList.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun moveHistoryFocus(fromPosition: Int, toDelete: Boolean, direction: Int): Boolean {
        val next = fromPosition + direction
        if (next < 0) {
            findViewById<Button>(R.id.clearHistory).requestFocus()
            return true
        }
        if (next >= adapter.itemCount) return true
        return focusHistoryTarget(next, toDelete)
    }

    private fun restoreHistoryFocus(deletedIndex: Int) {
        historyList.post {
            if (adapter.itemCount == 0) {
                findViewById<Button>(R.id.clearHistory).requestFocus()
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
        val label = when (snapshot.status) {
            PlaybackStatus.IDLE -> getString(R.string.status_idle)
            PlaybackStatus.SNIFFING -> getString(R.string.status_sniffing)
            PlaybackStatus.PLAYING -> getString(R.string.status_playing)
            PlaybackStatus.ERROR -> getString(R.string.status_error)
        }
        val extra = snapshot.message.ifBlank { snapshot.title }
        statusLine.text = if (extra.isBlank()) "状态：$label" else "状态：$label · $extra"
    }
}
