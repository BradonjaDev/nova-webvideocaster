package dev.bradonja.novacast.detect

import dev.bradonja.novacast.core.CastableMedia
import dev.bradonja.novacast.core.EpisodeInfoParser
import dev.bradonja.novacast.core.StreamType
import dev.bradonja.novacast.core.SubtitleTrack
import dev.bradonja.novacast.core.UrlUtils

enum class DetectionSource { DOM, NETWORK, BOTH }

data class DetectedStream(
    val id: String,
    val url: String,
    val type: StreamType,
    val mimeType: String? = null,
    val source: DetectionSource,
    val pageUrl: String?,
    val pageTitle: String? = null,
    val posterUrl: String? = null,
    /** From the page's own video element; null when the page did not expose it. */
    val durationSec: Double? = null,
    val width: Int? = null,
    val height: Int? = null,
    val isPlayingInPage: Boolean = false,
    val requestHeaders: Map<String, String> = emptyMap(),
    val subtitles: List<SubtitleTrack> = emptyList(),
    val likelyAd: Boolean = false,
    val needsProbe: Boolean = false,
    val analysis: StreamAnalysis? = null,
    val firstSeen: Long = 0L,
) {
    /** Shown only when a manifest or the video element reported a real size. */
    val qualityLabel: String?
        get() = analysis?.qualityLabel ?: height?.takeIf { it > 0 && !type.isAdaptive }?.let { "${it}p" }

    val isLive: Boolean get() = analysis?.isLive == true

    val displayTitle: String
        get() = pageTitle?.takeIf { it.isNotBlank() }?.let { EpisodeInfoParser.parse(it, pageUrl) }?.let { info ->
            listOfNotNull(info.seriesTitle, info.label).joinToString(" · ").takeIf { it.isNotBlank() }
        } ?: pageTitle?.takeIf { it.isNotBlank() } ?: UrlUtils.fileTitle(url) ?: UrlUtils.displayHost(url)

    fun toMedia(): CastableMedia = CastableMedia(
        id = id,
        url = url,
        title = displayTitle,
        type = analysis?.type?.takeIf { it != StreamType.UNKNOWN } ?: type,
        mimeType = analysis?.mimeType ?: mimeType,
        pageUrl = pageUrl,
        pageTitle = pageTitle,
        artworkUrl = posterUrl,
        durationMs = analysis?.durationMs ?: durationSec?.takeIf { it.isFinite() && it > 0 }?.let { (it * 1000).toLong() },
        isLive = isLive,
        subtitles = (subtitles + analysis?.subtitles.orEmpty()).distinctBy { it.url },
        requestHeaders = requestHeaders,
    )
}
