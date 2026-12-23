package dev.bradonja.novacast.detect

import dev.bradonja.novacast.core.StreamType
import dev.bradonja.novacast.core.SubtitleTrack
import dev.bradonja.novacast.core.UrlUtils
import java.util.concurrent.ConcurrentHashMap

/** Minimal HTTP access the analyzer needs; faked in tests. Keys of [ProbeResponse.headers] are lower-case. */
fun interface HttpProbe {
    suspend fun get(url: String, headers: Map<String, String>, maxBodyBytes: Int): ProbeResponse
}

data class ProbeResponse(
    val status: Int,
    val headers: Map<String, String> = emptyMap(),
    val body: String? = null,
    val error: String? = null,
) {
    val ok: Boolean get() = error == null && status in 200..299
    val contentType: String? get() = headers["content-type"]?.substringBefore(';')?.trim()?.lowercase()
}

enum class CompatIssue {
    /** Adaptive stream without `Access-Control-Allow-Origin`; the receiver's player cannot read it. */
    NO_CORS,

    /** The server only answers when the page's Referer/Origin is sent. */
    NEEDS_REFERER,
    HTTP_ERROR,

    /** 401/403/410: typically a signed link that has run out. */
    EXPIRED_OR_FORBIDDEN,
    NETWORK,
    DRM,
    NOT_MEDIA,
    HEVC_ONLY,
    RISKY_CONTAINER,
    CLEARTEXT_HTTP,
}

enum class CompatVerdict { DIRECT, NEEDS_PROXY, BLOCKED_DRM, UNREACHABLE, NOT_MEDIA }

data class StreamAnalysis(
    val verdict: CompatVerdict,
    val type: StreamType,
    val mimeType: String? = null,
    val issues: Set<CompatIssue> = emptySet(),
    val httpStatus: Int? = null,
    val drmSystem: String? = null,
    /** Only set when a manifest states a resolution. */
    val maxHeight: Int? = null,
    val isLive: Boolean? = null,
    val durationMs: Long? = null,
    val hlsSegmentFormat: HlsSegmentFormat? = null,
    val variantUrls: List<String> = emptyList(),
    val subtitles: List<SubtitleTrack> = emptyList(),
    /** False when the server does not allow the receiver's origin; null when never observed. */
    val corsOpen: Boolean? = null,
) {
    val qualityLabel: String? get() = maxHeight?.let { "${it}p" }
    val castable: Boolean get() = verdict == CompatVerdict.DIRECT || verdict == CompatVerdict.NEEDS_PROXY
}

/**
 * Checks a stream the way the TV will meet it. A URL the WebView could load is not automatically
 * one a Cast receiver can play: the receiver sends no Referer and no cookies, and its player needs
 * CORS for manifests. The first probe therefore imitates the receiver; only if that fails does a
 * second probe add the page's headers to find out whether relaying through the phone would help.
 */
class StreamCompatibilityAnalyzer(private val clock: () -> Long = System::currentTimeMillis, private val probe: HttpProbe) {

    private class Remembered(val at: Long, val analysis: StreamAnalysis)
    private val recent = ConcurrentHashMap<String, Remembered>()

    /** Reuses a good verdict from the last minute, so that playing a stream found just now starts sooner. */
    suspend fun analyzeRecent(url: String, hintedType: StreamType, pageHeaders: Map<String, String> = emptyMap()): StreamAnalysis =
        recent[url]?.takeIf { clock() - it.at < REUSE_MS }?.analysis ?: analyze(url, hintedType, pageHeaders)

    suspend fun analyze(url: String, hintedType: StreamType, pageHeaders: Map<String, String> = emptyMap()): StreamAnalysis {
        val analysis = check(url, hintedType, pageHeaders)
        if (recent.size > 60) recent.clear()
        if (analysis.castable) recent[url] = Remembered(clock(), analysis) else recent.remove(url)
        return analysis
    }

    private suspend fun check(url: String, hintedType: StreamType, pageHeaders: Map<String, String>): StreamAnalysis {
        val issues = LinkedHashSet<CompatIssue>()
        if (url.startsWith("http://", ignoreCase = true) && !UrlUtils.isPrivateHost(UrlUtils.parse(url)?.host)) {
            issues += CompatIssue.CLEARTEXT_HTTP
        }
        val maxBody = if (hintedType.isAdaptive || hintedType == StreamType.UNKNOWN) MANIFEST_BYTES else 0

        val asReceiver = probe.get(url, mapOf("Origin" to RECEIVER_ORIGIN) + rangeFor(maxBody), maxBody)
        var response = asReceiver
        var needsPageHeaders = false

        if (!usable(asReceiver, hintedType)) {
            val safeHeaders = allowedPageHeaders(pageHeaders)
            if (safeHeaders.isNotEmpty()) {
                val withPage = probe.get(url, safeHeaders + rangeFor(maxBody), maxBody)
                if (usable(withPage, hintedType)) {
                    response = withPage
                    needsPageHeaders = true
                    issues += CompatIssue.NEEDS_REFERER
                }
            }
            if (!needsPageHeaders) {
                issues += when {
                    asReceiver.error != null -> CompatIssue.NETWORK
                    asReceiver.status in setOf(401, 403, 410) -> CompatIssue.EXPIRED_OR_FORBIDDEN
                    asReceiver.status >= 400 -> CompatIssue.HTTP_ERROR
                    else -> CompatIssue.NOT_MEDIA
                }
                val verdict = if (CompatIssue.NOT_MEDIA in issues) CompatVerdict.NOT_MEDIA else CompatVerdict.UNREACHABLE
                return StreamAnalysis(verdict, hintedType, asReceiver.contentType, issues, asReceiver.status.takeIf { it > 0 })
            }
        }

        val body = response.body
        val byMime = MediaUrlClassifier.fromMime(response.contentType)
        val type = when {
            body != null && HlsManifestParser.looksLikeHls(body) -> StreamType.HLS
            body != null && body.contains("<MPD", ignoreCase = true) -> StreamType.DASH
            byMime?.kind == MediaUrlClassifier.Kind.MEDIA && byMime.type != StreamType.UNKNOWN -> byMime.type
            hintedType != StreamType.UNKNOWN -> hintedType
            else -> byMime?.type ?: StreamType.UNKNOWN
        }
        val mime = byMime?.mimeType ?: response.contentType?.takeIf { it.startsWith("video/") || it.startsWith("audio/") }
        if (MediaUrlClassifier.isRiskyContainer(mime ?: MediaUrlClassifier.classify(url).mimeType)) issues += CompatIssue.RISKY_CONTAINER

        var drm: String? = null
        var maxHeight: Int? = null
        var live: Boolean? = null
        var durationMs: Long? = null
        var segmentFormat: HlsSegmentFormat? = null
        var variants = emptyList<String>()
        var subtitles = emptyList<SubtitleTrack>()

        if (type == StreamType.HLS && body != null) {
            when (val manifest = HlsManifestParser.parse(body, url)) {
                is HlsManifest.Master -> {
                    drm = manifest.drm
                    maxHeight = manifest.maxHeight
                    variants = manifest.variants.map { it.url }
                    subtitles = manifest.subtitles
                    if (manifest.allHevc) issues += CompatIssue.HEVC_ONLY
                    // A master playlist says nothing about live/VOD, length or segment format; one rendition does.
                    variants.firstOrNull()?.let { variant ->
                        val headers = if (needsPageHeaders) allowedPageHeaders(pageHeaders) else mapOf("Origin" to RECEIVER_ORIGIN)
                        val rendition = probe.get(variant, headers, MANIFEST_BYTES).takeIf { it.ok }?.body
                        (rendition?.let { HlsManifestParser.parse(it, variant) } as? HlsManifest.Media)?.let { media ->
                            drm = drm ?: media.drm
                            live = media.isLive
                            durationMs = if (media.isLive) null else (media.durationSec * 1000).toLong().takeIf { it > 0 }
                            segmentFormat = media.segmentFormat
                        }
                    }
                }
                is HlsManifest.Media -> {
                    drm = manifest.drm
                    live = manifest.isLive
                    durationMs = if (manifest.isLive) null else (manifest.durationSec * 1000).toLong().takeIf { it > 0 }
                    segmentFormat = manifest.segmentFormat
                }
                HlsManifest.Invalid -> issues += CompatIssue.NOT_MEDIA
            }
        } else if (type == StreamType.DASH && body != null) {
            DashManifestInspector.inspect(body)?.let { info ->
                drm = info.drm
                maxHeight = info.maxHeight
                live = info.isLive
                durationMs = info.durationSec?.let { (it * 1000).toLong() }?.takeIf { it > 0 && !info.isLive }
                if (info.allHevc) issues += CompatIssue.HEVC_ONLY
            }
        }

        if (drm != null) {
            issues += CompatIssue.DRM
            return StreamAnalysis(CompatVerdict.BLOCKED_DRM, type, mime, issues, response.status, drm, maxHeight, live, durationMs)
        }
        if (CompatIssue.NOT_MEDIA in issues) {
            return StreamAnalysis(CompatVerdict.NOT_MEDIA, type, mime, issues, response.status)
        }

        // Only the receiver-style probe says anything about CORS as the TV would see it.
        if (type.isAdaptive && !needsPageHeaders && !allowsReceiverOrigin(asReceiver)) issues += CompatIssue.NO_CORS

        val proxy = needsPageHeaders || CompatIssue.NO_CORS in issues
        return StreamAnalysis(
            verdict = if (proxy) CompatVerdict.NEEDS_PROXY else CompatVerdict.DIRECT,
            type = type, mimeType = mime, issues = issues, httpStatus = response.status,
            maxHeight = maxHeight, isLive = live, durationMs = durationMs,
            hlsSegmentFormat = segmentFormat, variantUrls = variants, subtitles = subtitles,
            corsOpen = !needsPageHeaders && allowsReceiverOrigin(asReceiver),
        )
    }

    private fun usable(r: ProbeResponse, hinted: StreamType): Boolean {
        if (!r.ok) return false
        val kind = MediaUrlClassifier.fromMime(r.contentType)?.kind
        if (kind == MediaUrlClassifier.Kind.MEDIA) return true
        val body = r.body
        if (body != null && (HlsManifestParser.looksLikeHls(body) || body.contains("<MPD", ignoreCase = true))) return true
        // HTML or JSON where media was expected is an error page or a login wall.
        if (kind == MediaUrlClassifier.Kind.NOT_MEDIA) return false
        return hinted != StreamType.UNKNOWN && !hinted.isAdaptive
    }

    private fun allowsReceiverOrigin(r: ProbeResponse): Boolean {
        val allow = r.headers["access-control-allow-origin"]?.trim() ?: return false
        return allow == "*" || allow.equals(RECEIVER_ORIGIN, ignoreCase = true)
    }

    private fun rangeFor(maxBody: Int): Map<String, String> = if (maxBody == 0) mapOf("Range" to "bytes=0-1") else emptyMap()

    companion object {
        /** Origin the Default Media Receiver page is served from. */
        const val RECEIVER_ORIGIN = "https://www.gstatic.com"
        private const val REUSE_MS = 60_000L
        const val MANIFEST_BYTES = 512 * 1024

        private val ALLOWED = setOf("referer", "origin", "user-agent")

        /** The only page headers that may ever accompany a stream request. Cookies never qualify. */
        fun allowedPageHeaders(headers: Map<String, String>): Map<String, String> =
            headers.filterKeys { it.lowercase() in ALLOWED }.filterValues { it.isNotBlank() }
    }
}
