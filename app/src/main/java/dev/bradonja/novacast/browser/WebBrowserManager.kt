package dev.bradonja.novacast.browser

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.net.http.SslError
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import dev.bradonja.novacast.core.UrlUtils
import dev.bradonja.novacast.data.BookmarkRepository
import dev.bradonja.novacast.data.BrowserHistoryRepository
import dev.bradonja.novacast.data.FaviconStore
import dev.bradonja.novacast.data.Settings
import dev.bradonja.novacast.data.db.TabDao
import dev.bradonja.novacast.data.db.TabEntity
import dev.bradonja.novacast.detect.DomScan
import dev.bradonja.novacast.detect.MediaUrlClassifier
import dev.bradonja.novacast.detect.StreamCompatibilityAnalyzer
import dev.bradonja.novacast.detect.VideoDetectionEngine
import dev.bradonja.novacast.series.EpisodePage
import dev.bradonja.novacast.series.EpisodeParser
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayInputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class BlockedNavigation(val url: String, val isPopup: Boolean)

data class BrowserTab(
    val id: String,
    /** Empty for a new tab that shows the start page. */
    val url: String = "",
    val title: String = "",
    val progress: Int = 100,
    val isLoading: Boolean = false,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val isSecure: Boolean = false,
    val error: String? = null,
    /** The last window or redirect that was stopped; the user may still open it deliberately. */
    val blocked: BlockedNavigation? = null,
) {
    val isStartPage: Boolean get() = url.isBlank()
    val displayTitle: String get() = title.ifBlank { if (isStartPage) "Neuer Tab" else UrlUtils.displayHost(url) }
}

sealed interface BrowserEvent {
    data class ExternalLinkBlocked(val url: String) : BrowserEvent
}

/**
 * Tabs, their WebViews and everything a page is allowed to do.
 *
 * Security posture: JavaScript is on (the web needs it), but pages get no JavaScript interface,
 * no file or content access, no geolocation, camera or microphone, and may only navigate to
 * http(s). Other schemes and unsolicited windows are stopped and reported instead of followed.
 *
 * Main-thread only, except where noted.
 */
class WebBrowserManager(
    context: Context,
    private val engine: VideoDetectionEngine,
    private val analyzer: StreamCompatibilityAnalyzer,
    private val history: BrowserHistoryRepository,
    private val bookmarks: BookmarkRepository,
    private val favicons: FaviconStore,
    private val tabDao: TabDao,
    private val scope: CoroutineScope,
    private val settings: StateFlow<Settings>,
) {
    private val appContext = context.applicationContext
    private val contextWrapper = MutableContextWrapper(appContext)
    private val webViews = HashMap<String, WebView>()
    private val guards = HashMap<String, NavigationGuard>()
    private fun guardFor(tabId: String) = guards.getOrPut(tabId) { NavigationGuard() }

    private val _tabs = MutableStateFlow<List<BrowserTab>>(emptyList())
    val tabs: StateFlow<List<BrowserTab>> = _tabs.asStateFlow()

    private val _activeTabId = MutableStateFlow<String?>(null)
    val activeTabId: StateFlow<String?> = _activeTabId.asStateFlow()

    private val _fullscreenView = MutableStateFlow<View?>(null)

    /** The video view a page put into fullscreen, or null. */
    val fullscreenView: StateFlow<View?> = _fullscreenView.asStateFlow()
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null

    private val _events = MutableSharedFlow<BrowserEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<BrowserEvent> = _events.asSharedFlow()

    private var restored = false
    private var foreground = false
    private var browserVisible = false
    private var scanJob: Job? = null
    private var persistJob: Job? = null
    private val probing = ConcurrentHashMap.newKeySet<String>()
    private val defaultUserAgent: String by lazy { WebSettings.getDefaultUserAgent(appContext).replace("; wv", "") }

    val activeTab: BrowserTab? get() = _tabs.value.firstOrNull { it.id == _activeTabId.value }

    fun attach(activity: Activity) { contextWrapper.baseContext = activity }

    fun detach(activity: Activity) {
        if (contextWrapper.baseContext === activity) contextWrapper.baseContext = appContext
        exitFullscreen()
    }

    /** Restores last session's tabs (titles and URLs; pages load when a tab is first shown). */
    suspend fun restore() {
        if (restored) return
        restored = true
        val saved = if (settings.value.restoreTabs) tabDao.all() else emptyList()
        if (saved.isEmpty()) {
            if (_tabs.value.isEmpty()) newTab()
            return
        }
        if (_tabs.value.isNotEmpty()) return
        _tabs.value = saved.map { BrowserTab(id = it.id, url = it.url, title = it.title) }
        _activeTabId.value = saved.firstOrNull { it.active }?.id ?: saved.first().id
    }

    fun newTab(input: String? = null, activate: Boolean = true): String {
        val id = UUID.randomUUID().toString()
        val url = input?.let { UrlUtils.toNavigableUrl(it, settings.value.searchEngine.template) }.orEmpty()
        _tabs.value = _tabs.value + BrowserTab(id = id, url = url, isLoading = url.isNotEmpty())
        if (activate || _activeTabId.value == null) _activeTabId.value = id
        persist()
        return id
    }

    fun selectTab(id: String) {
        if (_tabs.value.any { it.id == id }) {
            _activeTabId.value = id
            persist()
        }
    }

    fun closeTab(id: String) {
        val list = _tabs.value
        val index = list.indexOfFirst { it.id == id }
        if (index < 0) return
        webViews.remove(id)?.let(::destroy)
        engine.onTabClosed(id)
        guards.remove(id)
        _episodePages.value = _episodePages.value - id
        val remaining = list.filterNot { it.id == id }
        _tabs.value = remaining
        if (_activeTabId.value == id) _activeTabId.value = remaining.getOrNull(index.coerceAtMost(remaining.lastIndex))?.id
        if (remaining.isEmpty()) newTab()
        persist()
    }

    fun closeAllTabs() {
        webViews.values.forEach(::destroy)
        webViews.clear()
        guards.clear()
        _episodePages.value = emptyMap()
        _tabs.value.forEach { engine.onTabClosed(it.id) }
        _tabs.value = emptyList()
        _activeTabId.value = null
        newTab()
    }

    /** Loads address-bar input in the active tab: a URL as is, anything else as a search. */
    fun load(input: String, tabId: String? = _activeTabId.value) {
        val id = tabId ?: newTab()
        val url = UrlUtils.toNavigableUrl(input, settings.value.searchEngine.template) ?: return
        update(id) { it.copy(url = url, error = null, isLoading = true, blocked = null) }
        guardFor(id).onUserNavigation(url)
        webViews[id]?.loadUrl(url)
        persist()
    }

    /** Opens [url] in the active tab if it is empty, otherwise in a new one. */
    fun open(url: String) {
        val active = activeTab
        if (active != null && active.isStartPage) load(url, active.id) else newTab(url)
    }

    fun reload() { activeWebView()?.reload() }
    fun stopLoading() { activeWebView()?.stopLoading() }
    fun goForward() { activeWebView()?.takeIf { it.canGoForward() }?.goForward() }

    /** Returns false when there is nothing to go back to. */
    fun goBack(): Boolean {
        if (_fullscreenView.value != null) { exitFullscreen(); return true }
        val view = activeWebView() ?: return false
        if (!view.canGoBack()) return false
        view.goBack()
        return true
    }

    /** Leaves the current page for the start page of the active tab. */
    fun goHome() {
        val id = _activeTabId.value ?: return
        webViews.remove(id)?.let(::destroy)
        engine.onPageStarted(id, null)
        _episodePages.value = _episodePages.value - id
        update(id) { BrowserTab(id = id) }
        persist()
    }

    /** Opens what was blocked: a window in a new tab, a redirect right here. */
    fun openBlocked(tabId: String) {
        val blocked = _tabs.value.firstOrNull { it.id == tabId }?.blocked ?: return
        dismissBlocked(tabId)
        if (blocked.isPopup) newTab(blocked.url) else load(blocked.url, tabId)
    }

    fun dismissBlocked(tabId: String) = update(tabId) { it.copy(blocked = null) }

    fun exitFullscreen() {
        if (_fullscreenView.value == null) return
        runCatching { fullscreenCallback?.onCustomViewHidden() }
        fullscreenCallback = null
        _fullscreenView.value = null
    }

    fun applySettings() {
        webViews.values.forEach { configure(it.settings) }
    }

    fun onPause() {
        foreground = false
        updateScanning()
        webViews.values.forEach { it.onPause() }
    }

    fun onResume() {
        foreground = true
        activeWebView()?.onResume()
        updateScanning()
    }

    /** Clears cookies, cache and web storage of the built-in browser. */
    fun clearBrowsingData() {
        CookieManager.getInstance().removeAllCookies(null)
        android.webkit.WebStorage.getInstance().deleteAllData()
        webViews.values.forEach { it.clearCache(true); it.clearHistory() }
    }

    /**
     * While the browser is on screen: snapshot the page's media elements and probe new candidates.
     * Stops as soon as the browser or the whole app is hidden, so nothing runs in the background.
     */
    fun setDetectionActive(active: Boolean) {
        browserVisible = active
        updateScanning()
    }

    private fun updateScanning() {
        val active = (browserVisible || watchedTab != null) && foreground
        if (active == (scanJob != null)) return
        scanJob?.cancel()
        scanJob = if (!active) null else scope.launch {
            while (true) {
                for (id in setOfNotNull(_activeTabId.value.takeIf { browserVisible }, watchedTab)) {
                    scan(id)
                    probe(id)
                }
                delay(SCAN_INTERVAL_MS)
            }
        }
    }

    private val _episodePages = MutableStateFlow<Map<String, EpisodePage>>(emptyMap())

    /** Per tab, the episode list its current page contains. */
    val episodePages: StateFlow<Map<String, EpisodePage>> = _episodePages.asStateFlow()

    private var watchedTab: String? = null

    /** Keeps looking for videos in [tabId] even while the browser is not on screen. */
    fun watch(tabId: String?) {
        watchedTab = tabId
        updateScanning()
    }

    /** Opens [url] in a new tab, loads it right away and watches it for videos. */
    fun openWatched(url: String): String {
        val id = newTab(url, activate = false)
        watch(id)
        webViewFor(id)?.let { view ->
            // The user pressed play in the app, so the page may start; it stays silent because the TV does the talking.
            view.settings.mediaPlaybackRequiresUserGesture = false
            setMuted(view, true)
        }
        return id
    }

    private fun setMuted(view: WebView, muted: Boolean) {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.MUTE_AUDIO)) WebViewCompat.setAudioMuted(view, muted)
    }

    /** Hands a watched page back to normal browsing, with sound. */
    fun release(tabId: String) { webViews[tabId]?.let { setMuted(it, false) } }

    /** Presses play on the page once. Returns what was found; a human check is reported, not touched. */
    suspend fun pressPlay(tabId: String): PlayPoint {
        val view = webViews[tabId] ?: return PlayPoint()
        val raw = CompletableDeferred<String?>()
        view.evaluateJavascript(PlayPress.SCRIPT) { raw.complete(it) }
        val point = PlayPress.decode(withTimeoutOrNull(2000) { raw.await() })
        if (point.isTap && view.width > 0 && view.height > 0) {
            delay(250) // the spot was just scrolled into view
            val x = point.x * view.width
            val y = point.y * view.height
            val down = SystemClock.uptimeMillis()
            fun send(action: Int) = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0).let { view.dispatchTouchEvent(it); it.recycle() }
            appTap = true
            try {
                send(MotionEvent.ACTION_DOWN)
                delay(70)
                send(MotionEvent.ACTION_UP)
            } finally {
                appTap = false
            }
        }
        return point
    }

    /** True while the app itself taps. Such a tap is no evidence that the user wanted to follow a link. */
    private var appTap = false

    /** Drops the loaded page of a tab, and with it any sound; the tab stays and loads again when shown. */
    fun unload(tabId: String) {
        webViews.remove(tabId)?.let(::destroy)
    }

    /** Silences the page once its video moves to the TV. Players in frames of other sites are out of reach. */
    fun pauseMedia() {
        activeWebView()?.evaluateJavascript("(function(){try{document.querySelectorAll('video,audio').forEach(function(m){m.pause()})}catch(e){}})()", null)
    }

    /** Loads one page out of sight and returns the episodes it links to, or null. */
    suspend fun readEpisodes(url: String): EpisodePage? {
        if (!UrlUtils.isHttpUrl(url)) return null
        val view = WebView(contextWrapper)
        configure(view.settings)
        view.settings.blockNetworkImage = true
        val loaded = CompletableDeferred<Unit>()
        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean =
                request.isForMainFrame && !NavigationGuard.sameSite(url, request.url.toString())
            override fun shouldInterceptRequest(v: WebView, request: WebResourceRequest): WebResourceResponse? =
                if (MediaUrlClassifier.isAdHost(request.url.toString())) WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0))) else null
            override fun onPageFinished(v: WebView, finished: String) { loaded.complete(Unit) }
            override fun onRenderProcessGone(v: WebView, detail: RenderProcessGoneDetail): Boolean { loaded.complete(Unit); return true }
        }
        return try {
            view.loadUrl(url)
            withTimeoutOrNull(READ_TIMEOUT_MS) { loaded.await() }
            // Lists built by scripts need a moment longer than the page itself.
            var page: EpisodePage? = null
            repeat(4) { if (page == null) { delay(700); page = episodesIn(view) } }
            page
        } finally {
            destroy(view)
        }
    }

    private suspend fun episodesIn(view: WebView): EpisodePage? = withTimeoutOrNull(3000) {
        val raw = CompletableDeferred<String?>()
        view.evaluateJavascript(EpisodeParser.SCRIPT) { raw.complete(it) }
        val json = raw.await()
        withContext(Dispatchers.Default) { EpisodeParser.decode(json)?.let(EpisodeParser::parse) }
    }

    private fun scanEpisodes(tabId: String) {
        val view = webViews[tabId] ?: return
        scope.launch {
            val page = episodesIn(view)
            // The tab may have moved on while the page was being read.
            val here = _tabs.value.firstOrNull { it.id == tabId }?.url?.let(EpisodeParser::normalize) ?: return@launch
            _episodePages.value = if (page != null && page.pageUrl == here) _episodePages.value + (tabId to page) else if (page == null) _episodePages.value - tabId else return@launch
        }
    }

    private fun scan(tabId: String) {
        val view = webViews[tabId] ?: return
        if (_tabs.value.firstOrNull { it.id == tabId }?.isStartPage != false) return
        view.evaluateJavascript(DomScan.SCRIPT) { raw -> DomScan.parse(raw)?.let { engine.onDomScan(tabId, it) } }
    }

    private fun probe(tabId: String) {
        for (stream in engine.pendingAnalysis(tabId).take(MAX_PROBES_PER_PASS)) {
            if (probing.size >= MAX_PARALLEL_PROBES || !probing.add(stream.id)) continue
            scope.launch(Dispatchers.IO) {
                try {
                    withTimeoutOrNull(PROBE_TIMEOUT_MS) { analyzer.analyze(stream.url, stream.type, stream.requestHeaders) }
                        ?.let { engine.onAnalysis(tabId, stream.id, it) }
                } catch (_: Exception) {
                } finally {
                    // Kept in the set briefly so a failing URL is not hammered.
                    delay(PROBE_RETRY_MS)
                    probing.remove(stream.id)
                }
            }
        }
    }

    /** The WebView of [tabId], created on first use. Null for tabs showing the start page. */
    fun webViewFor(tabId: String): WebView? {
        val tab = _tabs.value.firstOrNull { it.id == tabId } ?: return null
        if (tab.isStartPage) return null
        return webViews.getOrPut(tabId) {
            guardFor(tabId).onUserNavigation(tab.url)
            create(tabId).also { it.loadUrl(tab.url) }
        }
    }

    private fun activeWebView(): WebView? = _activeTabId.value?.let(webViews::get)

    @SuppressLint("SetJavaScriptEnabled")
    private fun configure(s: WebSettings) {
        val prefs = settings.value
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.mediaPlaybackRequiresUserGesture = true
        s.allowFileAccess = false
        s.allowContentAccess = false
        s.setGeolocationEnabled(false)
        s.javaScriptCanOpenWindowsAutomatically = false
        s.setSupportMultipleWindows(true)
        s.safeBrowsingEnabled = true
        s.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        s.builtInZoomControls = true
        s.displayZoomControls = false
        s.loadWithOverviewMode = true
        s.useWideViewPort = true
        s.userAgentString = if (prefs.desktopSite) DESKTOP_USER_AGENT else defaultUserAgent
    }

    private fun create(tabId: String): WebView = WebView(contextWrapper).apply {
        configure(getSettings())
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
        isFocusable = true
        isFocusableInTouchMode = true
        webViewClient = Client(tabId)
        webChromeClient = Chrome(tabId)
        rememberTappedLinks(tabId)
        setDownloadListener { url, _, _, mimeType, _ ->
            // Downloads are not offered; a media download is simply another stream candidate.
            if (UrlUtils.isHttpUrl(url)) engine.onResourceRequest(tabId, url, emptyMap(), mimeType)
        }
    }

    /** Notes which link, if any, is under each tap, so the guard can tell real links from hijacked taps. */
    @SuppressLint("ClickableViewAccessibility")
    private fun WebView.rememberTappedLinks(tabId: String) {
        val receiver = Handler(Looper.getMainLooper()) { message ->
            guardFor(tabId).onTap(message.data.getString("url"), SystemClock.elapsedRealtime())
            true
        }
        setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_UP) {
                if (appTap) guardFor(tabId).onTap(null, SystemClock.elapsedRealtime()) else requestFocusNodeHref(receiver.obtainMessage())
            }
            false
        }
    }

    private fun destroy(view: WebView) {
        (view.parent as? android.view.ViewGroup)?.removeView(view)
        view.stopLoading()
        view.webChromeClient = null
        view.destroy()
    }

    private fun update(tabId: String, transform: (BrowserTab) -> BrowserTab) {
        _tabs.value = _tabs.value.map { if (it.id == tabId) transform(it) else it }
    }

    private fun persist() {
        persistJob?.cancel()
        persistJob = scope.launch {
            delay(PERSIST_DEBOUNCE_MS)
            val active = _activeTabId.value
            val rows = _tabs.value.mapIndexed { i, t -> TabEntity(t.id, t.url, t.title, i, t.id == active) }
            launch(Dispatchers.IO) { runCatching { tabDao.replaceAll(rows) } }
        }
    }

    private inner class Client(private val tabId: String) : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url.toString()
            if (UrlUtils.isHttpUrl(url)) {
                if (!request.isForMainFrame || !settings.value.blockRedirects) return false
                if (guardFor(tabId).allows(view.url, url, request.isRedirect, SystemClock.elapsedRealtime())) return false
                update(tabId) { it.copy(blocked = BlockedNavigation(url, isPopup = false), isLoading = false, progress = 100) }
                return true
            }
            // intent:, market:, tel:, custom app schemes … never leave the browser on a page's say-so.
            if (request.isForMainFrame && !url.startsWith("about:")) _events.tryEmit(BrowserEvent.ExternalLinkBlocked(url))
            return true
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            engine.onPageStarted(tabId, url.takeIf(UrlUtils::isHttpUrl))
            update(tabId) { it.copy(url = url, isLoading = true, progress = 5, error = null, isSecure = url.startsWith("https://"), blocked = null) }
        }

        override fun onPageFinished(view: WebView, url: String) {
            update(tabId) { it.copy(isLoading = false, progress = 100, canGoBack = view.canGoBack(), canGoForward = view.canGoForward(), title = view.title?.takeIf { t -> t != url } ?: it.title) }
            persist()
            guardFor(tabId).onPageFinished()
            if (!UrlUtils.isHttpUrl(url)) return
            val title = view.title
            scope.launch(Dispatchers.IO) {
                if (settings.value.keepBrowserHistory) history.record(url, title)
                bookmarks.recordVisit(url)
            }
            scan(tabId)
            scanEpisodes(tabId)
            // Once more for lists that scripts add after loading.
            view.postDelayed({ if (_episodePages.value[tabId] == null) scanEpisodes(tabId) }, 2500)
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            // Single-page apps change the URL without a page load; treat it as a new page for detection.
            if (!isReload && UrlUtils.isHttpUrl(url)) engine.onPageStarted(tabId, url)
            update(tabId) { it.copy(url = url, canGoBack = view.canGoBack(), canGoForward = view.canGoForward(), isSecure = url.startsWith("https://")) }
        }

        /** Runs on a WebView worker thread. Observes only; the response is never replaced, except for known ad hosts. */
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val url = request.url.toString()
            if (!url.startsWith("http")) return null
            if (!request.isForMainFrame && settings.value.blockAdHosts && MediaUrlClassifier.isAdHost(url)) {
                return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
            }
            engine.onResourceRequest(tabId, url, request.requestHeaders ?: emptyMap())
            return null
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (!request.isForMainFrame) return
            val text = when (error.errorCode) {
                ERROR_HOST_LOOKUP -> "Die Adresse wurde nicht gefunden. Prüfe die Schreibweise oder deine Internetverbindung."
                ERROR_CONNECT, ERROR_TIMEOUT, ERROR_IO -> "Die Seite antwortet nicht. Versuche es später erneut."
                ERROR_FAILED_SSL_HANDSHAKE -> "Die sichere Verbindung konnte nicht aufgebaut werden."
                else -> "Die Seite konnte nicht geladen werden (${error.description})."
            }
            update(tabId) { it.copy(error = text, isLoading = false, progress = 100) }
        }

        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel()
            if (error.url == view.url || view.url == null) {
                update(tabId) { it.copy(error = "Das Sicherheitszertifikat dieser Seite ist ungültig. Die Verbindung wurde abgebrochen.", isLoading = false, progress = 100) }
            }
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            webViews.remove(tabId)?.let(::destroy)
            update(tabId) { it.copy(error = "Die Seite wurde wegen Speichermangel beendet. Tippe auf Neu laden.", isLoading = false, progress = 100) }
            return true
        }
    }

    private inner class Chrome(private val tabId: String) : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) = update(tabId) { it.copy(progress = newProgress) }

        override fun onReceivedTitle(view: WebView, title: String?) {
            if (title.isNullOrBlank() || title.startsWith("http")) return
            update(tabId) { it.copy(title = title) }
            engine.onPageTitle(tabId, title)
        }

        override fun onReceivedIcon(view: WebView, icon: Bitmap?) {
            val url = view.url
            if (icon != null && UrlUtils.isHttpUrl(url)) scope.launch { favicons.save(url, icon) }
        }

        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            exitFullscreen()
            fullscreenCallback = callback
            _fullscreenView.value = view
        }

        override fun onHideCustomView() {
            fullscreenCallback = null
            _fullscreenView.value = null
        }

        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
            val block = settings.value.blockPopups
            // Windows nobody tapped for are dropped without a word; a notice would only be another distraction.
            if (block && !isUserGesture) return false
            // Out of sight, every window is unwanted.
            val outOfSight = tabId == watchedTab && tabId != _activeTabId.value
            val opener = view.url
            // Capture where the new window wants to go without ever showing it.
            val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
            val probe = WebView(contextWrapper)
            probe.webViewClient = object : WebViewClient() {
                private var handled = false

                private fun handle(v: WebView, target: String) {
                    if (handled || !UrlUtils.isHttpUrl(target)) return
                    handled = true
                    v.stopLoading()
                    if (outOfSight) Unit
                    else if (!block || NavigationGuard.sameSite(opener, target)) newTab(target)
                    else update(tabId) { it.copy(blocked = BlockedNavigation(target, isPopup = true)) }
                    v.post { destroy(v) }
                }

                override fun onRenderProcessGone(v: WebView, detail: RenderProcessGoneDetail): Boolean {
                    destroy(v)
                    return true
                }

                override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean {
                    handle(v, request.url.toString())
                    return true
                }

                // Some windows start loading without asking first; they must not run unseen either.
                override fun onPageStarted(v: WebView, url: String, favicon: Bitmap?) = handle(v, url)
            }
            transport.webView = probe
            resultMsg.sendToTarget()
            return true
        }

        override fun onPermissionRequest(request: PermissionRequest) = request.deny()
        override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) = callback.invoke(origin, false, false)

        /** "Really leave this page?" dialogs are a favourite of pop-up traps; leaving is always allowed. */
        override fun onJsBeforeUnload(view: WebView, url: String, message: String, result: JsResult): Boolean {
            result.confirm()
            return true
        }
    }

    companion object {
        private const val SCAN_INTERVAL_MS = 2500L
        private const val READ_TIMEOUT_MS = 15_000L
        private const val PERSIST_DEBOUNCE_MS = 800L
        private const val PROBE_TIMEOUT_MS = 9000L
        private const val PROBE_RETRY_MS = 20_000L
        private const val MAX_PARALLEL_PROBES = 3
        private const val MAX_PROBES_PER_PASS = 6
        const val DESKTOP_USER_AGENT = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36"

        /** Headers that may accompany a stream when it is relayed; mirrors the analyzer's whitelist. */
        fun safeHeaders(headers: Map<String, String>): Map<String, String> = StreamCompatibilityAnalyzer.allowedPageHeaders(headers)
    }
}
