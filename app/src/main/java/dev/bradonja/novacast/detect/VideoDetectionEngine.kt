package dev.bradonja.novacast.detect

import dev.bradonja.novacast.core.StreamType
import dev.bradonja.novacast.core.SubtitleTrack
import dev.bradonja.novacast.core.UrlUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.MessageDigest

/**
 * Collects media candidates per browser tab from two independent observers — the requests the
 * WebView makes (which also covers cross-origin player iframes) and snapshots of the page's media
 * elements — then merges, de-duplicates and ranks them.
 *
 * Pure Kotlin; safe to call from any thread.
 */
class VideoDetectionEngine(private val clock: () -> Long = System::currentTimeMillis) {
    private class TabState(var pageUrl: String?) {
        var pageTitle: String? = null
        var poster: String? = null
        val streams = LinkedHashMap<String, DetectedStream>()

        /** Media playlists that belong to an already listed master playlist. */
        val variantKeys = HashSet<String>()
        val subtitles = LinkedHashMap<String, SubtitleTrack>()
    }

    private val lock = Any()
    private val tabs = HashMap<String, TabState>()
    private val _streams = MutableStateFlow<Map<String, List<DetectedStream>>>(emptyMap())

    /** Ranked streams per tab id. */
    val streams: StateFlow<Map<String, List<DetectedStream>>> = _streams.asStateFlow()

    fun streamsFor(tabId: String): List<DetectedStream> = _streams.value[tabId].orEmpty()

    /** A new document (or an in-page navigation to another URL) starts with a clean slate. */
    fun onPageStarted(tabId: String, pageUrl: String?): Unit = synchronized(lock) {
        val current = tabs[tabId]
        if (current != null && current.pageUrl != null && UrlUtils.stripFragment(current.pageUrl!!) == pageUrl?.let(UrlUtils::stripFragment)) return
        tabs[tabId] = TabState(pageUrl)
        publish(tabId)
    }

    fun onPageTitle(tabId: String, title: String?): Unit = synchronized(lock) {
        val tab = tabs[tabId] ?: return
        if (title.isNullOrBlank() || title == tab.pageTitle) return
        tab.pageTitle = title
        publish(tabId)
    }

    fun onTabClosed(tabId: String): Unit = synchronized(lock) {
        tabs.remove(tabId)
        _streams.value = _streams.value - tabId
    }

    /**
     * Called for every request a tab makes. [headers] are the request headers the WebView exposes;
     * only Referer, Origin and User-Agent are kept.
     */
    fun onResourceRequest(tabId: String, url: String, headers: Map<String, String>, mimeHint: String? = null) {
        val c = MediaUrlClassifier.classify(url, mimeHint)
        val hasRange = headers.keys.any { it.equals("Range", ignoreCase = true) }
        synchronized(lock) {
            val tab = tabs.getOrPut(tabId) { TabState(null) }
            when (c.kind) {
                MediaUrlClassifier.Kind.SUBTITLE -> {
                    tab.subtitles.getOrPut(url) { SubtitleTrack(url, UrlUtils.fileTitle(url) ?: "Untertitel") }
                    publish(tabId)
                }
                MediaUrlClassifier.Kind.MEDIA -> add(tab, tabId, url, c.type, c.mimeType, DetectionSource.NETWORK, headers, needsProbe = false)
                // A ranged request to an extension-less URL is how players fetch progressive video.
                MediaUrlClassifier.Kind.AMBIGUOUS -> if (hasRange && tab.streams.size < MAX_PER_TAB) {
                    add(tab, tabId, url, StreamType.UNKNOWN, null, DetectionSource.NETWORK, headers, needsProbe = true)
                }
                else -> Unit
            }
        }
    }

    fun onDomScan(tabId: String, scan: DomScanResult): Unit = synchronized(lock) {
        val tab = tabs.getOrPut(tabId) { TabState(scan.url.takeIf(UrlUtils::isHttpUrl)) }
        var changed = false
        val title = scan.ogTitle.ifBlank { scan.title }
        if (title.isNotBlank() && title != tab.pageTitle) { tab.pageTitle = title; changed = true }
        if (UrlUtils.isHttpUrl(scan.ogImage) && tab.poster != scan.ogImage) { tab.poster = scan.ogImage; changed = true }

        for (video in scan.videos) {
            for (track in video.tracks) {
                if (UrlUtils.isHttpUrl(track.src) && track.kind.lowercase() in setOf("", "subtitles", "captions")) {
                    if (tab.subtitles.put(track.src, SubtitleTrack(track.src, track.label.ifBlank { track.lang.ifBlank { "Untertitel" } }, track.lang.ifBlank { null })) == null) changed = true
                }
            }
            val candidates = (listOf(video.src to "") + video.sources.mapIndexed { i, s -> s to video.types.getOrElse(i) { "" } })
                .filter { UrlUtils.isHttpUrl(it.first) }.distinctBy { it.first }
            for ((src, mime) in candidates) {
                val c = MediaUrlClassifier.classify(src, mime.ifBlank { null })
                if (c.kind == MediaUrlClassifier.Kind.SEGMENT || c.kind == MediaUrlClassifier.Kind.SUBTITLE || c.kind == MediaUrlClassifier.Kind.NOT_MEDIA) continue
                val type = if (c.type == StreamType.UNKNOWN && video.audio) StreamType.AUDIO else c.type
                val key = keyOf(src)
                val existing = tab.streams[key]
                val playing = !video.paused && video.ct > 0
                val merged = (existing ?: newStream(tab, key, src, type, c.mimeType, DetectionSource.DOM, emptyMap(), needsProbe = c.kind == MediaUrlClassifier.Kind.AMBIGUOUS)).copy(
                    source = if (existing != null && existing.source != DetectionSource.DOM) DetectionSource.BOTH else existing?.source ?: DetectionSource.DOM,
                    posterUrl = video.poster.takeIf(UrlUtils::isHttpUrl) ?: existing?.posterUrl,
                    durationSec = video.duration.takeIf { it > 0 } ?: existing?.durationSec,
                    width = video.w.takeIf { it > 0 } ?: existing?.width,
                    height = video.h.takeIf { it > 0 } ?: existing?.height,
                    isPlayingInPage = playing,
                    // The page element answered for it, so it is media even without a telling URL.
                    needsProbe = false,
                )
                if (merged != existing) { tab.streams[key] = merged; changed = true }
            }
        }
        if (changed) publish(tabId)
    }

    /** Feeds a probe result back in. A master playlist hides its own renditions from the list. */
    fun onAnalysis(tabId: String, streamId: String, analysis: StreamAnalysis): Unit = synchronized(lock) {
        val tab = tabs[tabId] ?: return
        val entry = tab.streams.entries.firstOrNull { it.value.id == streamId } ?: return
        if (analysis.verdict == CompatVerdict.NOT_MEDIA && entry.value.needsProbe) {
            tab.streams.remove(entry.key)
        } else {
            tab.streams[entry.key] = entry.value.copy(
                analysis = analysis,
                needsProbe = false,
                type = analysis.type.takeIf { it != StreamType.UNKNOWN } ?: entry.value.type,
            )
            analysis.variantUrls.forEach { tab.variantKeys += keyOf(it) }
        }
        publish(tabId)
    }

    private fun add(tab: TabState, tabId: String, url: String, type: StreamType, mime: String?, source: DetectionSource, headers: Map<String, String>, needsProbe: Boolean) {
        val key = keyOf(url)
        val existing = tab.streams[key]
        if (existing != null) {
            val upgraded = existing.copy(
                source = if (existing.source == DetectionSource.DOM) DetectionSource.BOTH else existing.source,
                requestHeaders = existing.requestHeaders.ifEmpty { StreamCompatibilityAnalyzer.allowedPageHeaders(headers) },
            )
            if (upgraded != existing) { tab.streams[key] = upgraded; publish(tabId) }
            return
        }
        if (tab.streams.size >= MAX_PER_TAB) return
        tab.streams[key] = newStream(tab, key, url, type, mime, source, headers, needsProbe)
        publish(tabId)
    }

    private fun newStream(tab: TabState, key: String, url: String, type: StreamType, mime: String?, source: DetectionSource, headers: Map<String, String>, needsProbe: Boolean): DetectedStream {
        val kept = StreamCompatibilityAnalyzer.allowedPageHeaders(headers).toMutableMap()
        // WebView omits Referer for some requests; the page URL is what a browser would send.
        if (kept.keys.none { it.equals("Referer", true) }) tab.pageUrl?.let { kept["Referer"] = it }
        return DetectedStream(
            id = idOf(key), url = url, type = type, mimeType = mime, source = source,
            pageUrl = tab.pageUrl, requestHeaders = kept,
            likelyAd = MediaUrlClassifier.isAdHost(url), needsProbe = needsProbe, firstSeen = clock(),
        )
    }

    private fun publish(tabId: String) {
        val tab = tabs[tabId]
        val list = tab?.let { t ->
            val subs = t.subtitles.values.toList()
            t.streams.entries
                .filter { (key, s) -> key !in t.variantKeys && !s.likelyAd && !s.needsProbe }
                .map { (_, s) -> s.copy(pageTitle = t.pageTitle, posterUrl = s.posterUrl ?: t.poster, subtitles = subs) }
                .sortedWith(RANKING)
        }.orEmpty()
        _streams.value = _streams.value + (tabId to list)
    }

    /** True once the page has asked for any video at all, checked or not. */
    fun hasCandidates(tabId: String): Boolean = streamsFor(tabId).isNotEmpty() || pendingAnalysis(tabId).isNotEmpty()

    /** Streams that still need a network probe before they may be listed or labelled. */
    fun pendingAnalysis(tabId: String): List<DetectedStream> = synchronized(lock) {
        tabs[tabId]?.let { t -> t.streams.entries.filter { (k, s) -> s.analysis == null && k !in t.variantKeys && !s.likelyAd }.map { it.value } }.orEmpty()
    }

    companion object {
        const val MAX_PER_TAB = 40
        private const val AD_CLIP_SECONDS = 45.0

        /** Same file, different cache-buster: ignore the fragment, keep the query (it may carry the token). */
        fun keyOf(url: String): String = UrlUtils.stripFragment(url.trim())

        fun idOf(key: String): String =
            MessageDigest.getInstance("SHA-1").digest(key.toByteArray()).take(8).joinToString("") { "%02x".format(it) }

        private fun typeRank(s: DetectedStream) = when (s.type) {
            StreamType.HLS -> if (s.analysis?.variantUrls?.isNotEmpty() == true) 0 else 1
            StreamType.MP4 -> 2
            StreamType.DASH -> 3
            StreamType.WEBM -> 4
            StreamType.UNKNOWN -> 5
            StreamType.AUDIO -> 6
        }

        /** What the user is watching comes first; unplayable and suspiciously short clips sink. */
        val RANKING: Comparator<DetectedStream> = compareBy<DetectedStream> { if (it.isPlayingInPage) 0 else 1 }
            .thenBy { if (it.analysis?.castable == false) 1 else 0 }
            .thenBy { if ((it.durationSec ?: Double.MAX_VALUE) < AD_CLIP_SECONDS) 1 else 0 }
            .thenBy(::typeRank)
            .thenByDescending { it.analysis?.maxHeight ?: it.height ?: 0 }
            .thenBy { it.firstSeen }
    }
}
