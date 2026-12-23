package dev.bradonja.novacast.detect

import dev.bradonja.novacast.core.StreamType
import dev.bradonja.novacast.core.UrlUtils

/** Decides from a URL (and a MIME type, when one is known) whether a request is worth offering. */
object MediaUrlClassifier {
    enum class Kind {
        /** A playable top-level source: manifest or progressive file. */
        MEDIA,

        /** A piece of an adaptive stream (segment, key, init). Never offered on its own. */
        SEGMENT,
        SUBTITLE,
        NOT_MEDIA,

        /** Cannot tell from the URL. Needs a MIME type or a probe. */
        AMBIGUOUS,
    }

    data class Classification(val kind: Kind, val type: StreamType = StreamType.UNKNOWN, val mimeType: String? = null)

    private val MEDIA_EXT = mapOf(
        "m3u8" to StreamType.HLS, "mpd" to StreamType.DASH,
        "mp4" to StreamType.MP4, "m4v" to StreamType.MP4, "mov" to StreamType.MP4,
        "webm" to StreamType.WEBM,
        "mp3" to StreamType.AUDIO, "m4a" to StreamType.AUDIO, "ogg" to StreamType.AUDIO, "oga" to StreamType.AUDIO,
        "flac" to StreamType.AUDIO, "wav" to StreamType.AUDIO, "opus" to StreamType.AUDIO,
        "mkv" to StreamType.UNKNOWN, "avi" to StreamType.UNKNOWN, "flv" to StreamType.UNKNOWN, "wmv" to StreamType.UNKNOWN,
    )
    private val CONTAINER_MIME = mapOf("mkv" to "video/x-matroska", "avi" to "video/x-msvideo", "flv" to "video/x-flv", "wmv" to "video/x-ms-wmv")
    private val MPD_HINT = Regex("\\.mpd([?&#/]|$)")
    private val SEGMENT_EXT = setOf("ts", "m4s", "m4f", "cmfv", "cmfa", "aac", "key", "init", "m2ts")
    private val SUBTITLE_EXT = setOf("vtt", "srt")
    private val NOT_MEDIA_EXT = setOf(
        "js", "mjs", "css", "png", "jpg", "jpeg", "gif", "webp", "avif", "svg", "ico", "bmp", "woff", "woff2", "ttf", "otf", "eot",
        "json", "xml", "html", "htm", "txt", "map", "wasm", "pdf", "zip", "gz", "php", "aspx", "jsp",
    )

    /** Hosts that only ever serve advertising or measurement media. Small on purpose: no false positives. */
    private val AD_HOST_PARTS = listOf(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com", "imasdk.googleapis.com", "adservice.google.",
        "adnxs.com", "adsrvr.org", "moatads.com", "scorecardresearch.com", "taboola.com", "outbrain.com", "popads.net",
        "propellerads.com", "popcash.net", "adcash.com", "hilltopads.net", "clickadu.com", "onclickads.net", "monetag.com", "admaven.com", "exoclick.com", "exosrv.com", "juicyads.com", "adsterra.com", "trafficjunky.net", "magsrv.com",
        "amazon-adsystem.com", "criteo.com", "pubmatic.com", "rubiconproject.com", "openx.net", "springserve.com", "vidoomy.com",
    )

    fun classify(url: String, mimeType: String? = null): Classification {
        if (!UrlUtils.isHttpUrl(url)) return Classification(Kind.NOT_MEDIA)
        fromMime(mimeType)?.let { return it }

        val ext = UrlUtils.extensionOf(url)
        if (ext != null) {
            MEDIA_EXT[ext]?.let { return Classification(Kind.MEDIA, it, CONTAINER_MIME[ext]) }
            if (ext in SEGMENT_EXT) return Classification(Kind.SEGMENT)
            if (ext in SUBTITLE_EXT) return Classification(Kind.SUBTITLE)
            if (ext in NOT_MEDIA_EXT && !hasManifestHint(url)) return Classification(Kind.NOT_MEDIA)
        }
        // Manifests are often behind handlers such as /play?file=…/master.m3u8
        val lower = url.lowercase()
        if (".m3u8" in lower) return Classification(Kind.MEDIA, StreamType.HLS)
        if (MPD_HINT.containsMatchIn(lower)) return Classification(Kind.MEDIA, StreamType.DASH)
        return Classification(Kind.AMBIGUOUS)
    }

    private fun hasManifestHint(url: String): Boolean = url.lowercase().let { ".m3u8" in it || ".mpd" in it }

    fun fromMime(mimeType: String?): Classification? {
        val mime = mimeType?.substringBefore(';')?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
        return when {
            mime == "application/vnd.apple.mpegurl" || mime == "application/x-mpegurl" || mime == "audio/mpegurl" ||
                mime == "audio/x-mpegurl" -> Classification(Kind.MEDIA, StreamType.HLS, "application/x-mpegURL")
            mime == "application/dash+xml" -> Classification(Kind.MEDIA, StreamType.DASH, mime)
            mime == "video/mp2t" || mime == "video/iso.segment" -> Classification(Kind.SEGMENT)
            mime == "video/mp4" || mime == "video/quicktime" || mime == "video/x-m4v" -> Classification(Kind.MEDIA, StreamType.MP4, "video/mp4")
            mime == "video/webm" -> Classification(Kind.MEDIA, StreamType.WEBM, mime)
            mime.startsWith("video/") -> Classification(Kind.MEDIA, StreamType.UNKNOWN, mime)
            mime.startsWith("audio/") -> Classification(Kind.MEDIA, StreamType.AUDIO, mime)
            mime == "text/vtt" || mime == "application/x-subrip" -> Classification(Kind.SUBTITLE)
            mime.startsWith("text/") || mime.startsWith("image/") || mime.startsWith("font/") ||
                mime == "application/json" || mime == "application/javascript" -> Classification(Kind.NOT_MEDIA)
            else -> null
        }
    }

    fun isAdHost(url: String): Boolean {
        val host = UrlUtils.parse(url)?.host?.lowercase() ?: return false
        return AD_HOST_PARTS.any { host == it || host.endsWith(".$it") || (it.endsWith(".") && host.contains(it)) }
    }

    /** Containers the Default Media Receiver does not promise to play. */
    fun isRiskyContainer(mimeType: String?): Boolean =
        mimeType in setOf("video/x-matroska", "video/x-msvideo", "video/x-flv", "video/x-ms-wmv")
}
