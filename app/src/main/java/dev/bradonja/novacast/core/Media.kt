package dev.bradonja.novacast.core

import kotlinx.serialization.Serializable

/** Container/transport of a media source, as far as it could be determined. */
@Serializable
enum class StreamType(val label: String, val castContentType: String) {
    HLS("HLS", "application/x-mpegURL"),
    DASH("DASH", "application/dash+xml"),
    MP4("MP4", "video/mp4"),
    WEBM("WebM", "video/webm"),
    AUDIO("Audio", "audio/mpeg"),
    UNKNOWN("Video", "video/mp4");

    val isAdaptive: Boolean get() = this == HLS || this == DASH
}

/** How the receiver reaches the media. */
@Serializable
enum class Routing {
    /** The TV fetches the stream straight from the media server. */
    DIRECT,

    /** The phone relays the stream (adds Referer/CORS). Nothing but the stream leaves the phone. */
    PHONE_PROXY,

    /** A file on this phone, served by the local media server. */
    LOCAL_FILE,
}

@Serializable
data class SubtitleTrack(
    val url: String,
    val label: String,
    val language: String? = null,
    /** True when the track is a local file that has to be served by the phone. */
    val local: Boolean = false,
)

/**
 * Everything needed to put one item on the TV and to find it again later.
 * [pageUrl] is kept next to [url] on purpose: direct stream links expire, the page does not.
 */
@Serializable
data class CastableMedia(
    val id: String,
    val url: String,
    val title: String,
    val type: StreamType = StreamType.UNKNOWN,
    val mimeType: String? = null,
    val pageUrl: String? = null,
    val pageTitle: String? = null,
    val artworkUrl: String? = null,
    val durationMs: Long? = null,
    val isLive: Boolean = false,
    val subtitles: List<SubtitleTrack> = emptyList(),
    /** Only Referer / Origin / User-Agent. Never cookies or authorization. */
    val requestHeaders: Map<String, String> = emptyMap(),
    val playlistId: Long? = null,
    val playlistItemId: Long? = null,
    val isLocalFile: Boolean = false,
) {
    /** Stable key for history: the page when known (survives expiring stream URLs), else the media URL. */
    val historyKey: String get() = UrlUtils.stripFragment(pageUrl?.takeIf { it.isNotBlank() } ?: url)

    val contentType: String get() = mimeType?.takeIf { it.isNotBlank() && !it.startsWith("application/octet") } ?: type.castContentType
}
