package dev.bradonja.novacast.detect

import dev.bradonja.novacast.core.SubtitleTrack
import dev.bradonja.novacast.core.UrlUtils

data class HlsVariant(
    val url: String,
    val bandwidth: Long? = null,
    val width: Int? = null,
    val height: Int? = null,
    val codecs: String? = null,
)

enum class HlsSegmentFormat { TS, FMP4, AUDIO, UNKNOWN }

/**
 * An HLS manifest is either a *master* playlist (a menu of renditions) or a *media* playlist (the
 * segments of one rendition). Neither is a playback playlist in the user's sense; see [dev.bradonja.novacast.data.M3uParser].
 */
sealed interface HlsManifest {
    val drm: String?

    data class Master(
        val variants: List<HlsVariant>,
        val subtitles: List<SubtitleTrack>,
        override val drm: String?,
    ) : HlsManifest {
        /** Highest resolution that the manifest states explicitly; null when it states none. */
        val maxHeight: Int? get() = variants.mapNotNull { it.height }.maxOrNull()
        val allHevc: Boolean
            get() = variants.isNotEmpty() && variants.all { v -> v.codecs?.let { c -> HEVC.containsMatchIn(c) } == true }
    }

    data class Media(
        val isLive: Boolean,
        val durationSec: Double,
        val segmentCount: Int,
        val segmentFormat: HlsSegmentFormat,
        val firstSegmentUrl: String?,
        override val drm: String?,
    ) : HlsManifest

    data object Invalid : HlsManifest {
        override val drm: String? = null
    }

    companion object {
        private val HEVC = Regex("(?i)\\b(hvc1|hev1|dvh1|dvhe)")
    }
}

object HlsManifestParser {
    fun parse(text: String, baseUrl: String): HlsManifest {
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (lines.none { it.startsWith("#EXTM3U") } && lines.none { it.startsWith("#EXT-X-") || it.startsWith("#EXTINF") }) {
            return HlsManifest.Invalid
        }
        val drm = lines.firstNotNullOfOrNull(::drmOf)
        return if (lines.any { it.startsWith("#EXT-X-STREAM-INF") }) parseMaster(lines, baseUrl, drm) else parseMedia(lines, baseUrl, drm)
    }

    /** A plain M3U with `#EXT-X-` tags is a stream manifest, not a list of videos. */
    fun looksLikeHls(text: String): Boolean =
        text.lineSequence().take(200).any { it.trimStart().startsWith("#EXT-X-") }

    private fun parseMaster(lines: List<String>, baseUrl: String, drm: String?): HlsManifest {
        val variants = mutableListOf<HlsVariant>()
        val subtitles = mutableListOf<SubtitleTrack>()
        var pending: Map<String, String>? = null
        for (line in lines) {
            when {
                line.startsWith("#EXT-X-STREAM-INF:") -> pending = attributes(line.substringAfter(':'))
                line.startsWith("#EXT-X-MEDIA:") -> {
                    val a = attributes(line.substringAfter(':'))
                    val uri = a["URI"]?.let { UrlUtils.resolve(baseUrl, it) }
                    if (a["TYPE"] == "SUBTITLES" && uri != null) {
                        subtitles += SubtitleTrack(uri, a["NAME"] ?: a["LANGUAGE"] ?: "Untertitel", a["LANGUAGE"])
                    }
                }
                !line.startsWith("#") && pending != null -> {
                    val a = pending
                    pending = null
                    val url = UrlUtils.resolve(baseUrl, line) ?: continue
                    val (w, h) = a["RESOLUTION"]?.lowercase()?.split('x')?.takeIf { it.size == 2 }
                        ?.let { it[0].toIntOrNull() to it[1].toIntOrNull() } ?: (null to null)
                    variants += HlsVariant(url, (a["AVERAGE-BANDWIDTH"] ?: a["BANDWIDTH"])?.toLongOrNull(), w, h, a["CODECS"])
                }
            }
        }
        return HlsManifest.Master(variants.distinctBy { it.url }, subtitles.distinctBy { it.url }, drm)
    }

    private fun parseMedia(lines: List<String>, baseUrl: String, drm: String?): HlsManifest {
        var duration = 0.0
        var segments = 0
        var hasMap = false
        var firstSegment: String? = null
        for (line in lines) {
            when {
                line.startsWith("#EXTINF:") -> duration += line.substringAfter(':').substringBefore(',').toDoubleOrNull() ?: 0.0
                line.startsWith("#EXT-X-MAP") -> hasMap = true
                !line.startsWith("#") -> {
                    segments++
                    if (firstSegment == null) firstSegment = UrlUtils.resolve(baseUrl, line)
                }
            }
        }
        if (segments == 0) return HlsManifest.Invalid
        val ext = firstSegment?.let(UrlUtils::extensionOf)
        val format = when {
            hasMap || ext in setOf("m4s", "mp4", "m4f", "cmfv", "m4v") -> HlsSegmentFormat.FMP4
            ext in setOf("aac", "mp3", "m4a", "cmfa") -> HlsSegmentFormat.AUDIO
            ext == "ts" -> HlsSegmentFormat.TS
            else -> HlsSegmentFormat.UNKNOWN
        }
        val live = lines.none { it.startsWith("#EXT-X-ENDLIST") } && lines.none { it.startsWith("#EXT-X-PLAYLIST-TYPE:VOD") }
        return HlsManifest.Media(live, duration, segments, format, firstSegment, drm)
    }

    /** Names the DRM system when a key tag announces one. AES-128 with a plain key URL is not DRM. */
    private fun drmOf(line: String): String? {
        if (!line.startsWith("#EXT-X-KEY:") && !line.startsWith("#EXT-X-SESSION-KEY:")) return null
        val a = attributes(line.substringAfter(':'))
        val format = a["KEYFORMAT"]?.lowercase().orEmpty()
        val uri = a["URI"]?.lowercase().orEmpty()
        val method = a["METHOD"]?.uppercase().orEmpty()
        return when {
            "edef8ba9-79d6-4ace-a3c8-27dcd51d21ed" in format || "widevine" in format -> "Widevine"
            "streamingkeydelivery" in format || uri.startsWith("skd://") -> "FairPlay"
            "playready" in format || "9a04f079-9840-4286-ab92-e65be0885f95" in format -> "PlayReady"
            method.startsWith("SAMPLE-AES") && (format.isNotEmpty() && format != "identity") -> "DRM"
            method == "SAMPLE-AES-CTR" -> "DRM"
            else -> null
        }
    }

    /** Parses `KEY=value,KEY="quoted, value"` attribute lists. */
    internal fun attributes(list: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        var i = 0
        while (i < list.length) {
            val eq = list.indexOf('=', i)
            if (eq < 0) break
            val key = list.substring(i, eq).trim().trimStart(',').trim()
            var j = eq + 1
            val value: String
            if (j < list.length && list[j] == '"') {
                val end = list.indexOf('"', j + 1).let { if (it < 0) list.length else it }
                value = list.substring(j + 1, end)
                j = end + 1
            } else {
                val end = list.indexOf(',', j).let { if (it < 0) list.length else it }
                value = list.substring(j, end).trim()
                j = end
            }
            if (key.isNotEmpty()) out[key.uppercase()] = value
            i = if (j < list.length && list[j] == ',') j + 1 else j
        }
        return out
    }
}
