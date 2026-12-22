package dev.bradonja.novacast.data

import dev.bradonja.novacast.core.UrlUtils
import dev.bradonja.novacast.detect.HlsManifestParser

data class M3uEntry(val title: String?, val url: String, val durationSec: Long? = null, val logoUrl: String? = null, val group: String? = null)

sealed interface M3uResult {
    /** A list of independent media: what the user calls a playlist. */
    data class Playlist(val name: String?, val entries: List<M3uEntry>, val skipped: Int) : M3uResult

    /**
     * An HLS master or media playlist. It describes *one* stream (its renditions or segments) and
     * must be played as a single item, never imported as a list of videos.
     */
    data object HlsManifest : M3uResult
    data object NotM3u : M3uResult
}

object M3uParser {
    private val ATTR = Regex("([a-zA-Z0-9-]+)=\"([^\"]*)\"")

    fun parse(text: String): M3uResult {
        val clean = text.removePrefix("\uFEFF")
        if (HlsManifestParser.looksLikeHls(clean)) return M3uResult.HlsManifest
        val lines = clean.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (lines.isEmpty()) return M3uResult.NotM3u

        var name: String? = null
        var pendingTitle: String? = null
        var pendingDuration: Long? = null
        var pendingLogo: String? = null
        var pendingGroup: String? = null
        var skipped = 0
        val entries = mutableListOf<M3uEntry>()

        for (line in lines) {
            when {
                line.startsWith("#PLAYLIST:") -> name = line.substringAfter(':').trim().ifBlank { null }
                line.startsWith("#EXTINF:") -> {
                    val body = line.substringAfter(':')
                    val head = body.substringBefore(',')
                    pendingTitle = body.substringAfter(',', "").trim().ifBlank { null }
                    pendingDuration = head.trim().substringBefore(' ').toDoubleOrNull()?.toLong()?.takeIf { it > 0 }
                    val attrs = ATTR.findAll(head).associate { it.groupValues[1].lowercase() to it.groupValues[2] }
                    pendingLogo = attrs["tvg-logo"]?.takeIf(UrlUtils::isHttpUrl)
                    pendingGroup = attrs["group-title"]?.ifBlank { null }
                    if (pendingTitle == null) pendingTitle = attrs["tvg-name"]?.ifBlank { null }
                }
                line.startsWith("#") -> Unit
                else -> {
                    // Only plain web sources are accepted; local paths, rtmp:// etc. are counted, not imported.
                    if (UrlUtils.isHttpUrl(line)) entries += M3uEntry(pendingTitle, line, pendingDuration, pendingLogo, pendingGroup) else skipped++
                    pendingTitle = null; pendingDuration = null; pendingLogo = null; pendingGroup = null
                }
            }
        }
        if (entries.isEmpty() && skipped == 0 && lines.none { it.startsWith("#EXTM3U") }) return M3uResult.NotM3u
        return M3uResult.Playlist(name, entries, skipped)
    }

    fun write(name: String, entries: List<M3uEntry>): String = buildString {
        append("#EXTM3U\n")
        append("#PLAYLIST:").append(name.replace('\n', ' ')).append('\n')
        for (e in entries) {
            append("#EXTINF:").append(e.durationSec ?: -1)
            e.logoUrl?.let { append(" tvg-logo=\"").append(it.replace("\"", "")).append('"') }
            append(',').append((e.title ?: e.url).replace('\n', ' ')).append('\n')
            append(e.url).append('\n')
        }
    }
}
