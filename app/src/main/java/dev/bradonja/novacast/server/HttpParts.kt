package dev.bradonja.novacast.server

import dev.bradonja.novacast.core.UrlUtils

/** A resolved `Range: bytes=` request against a resource of known [total] length. */
data class ByteRange(val start: Long, val endInclusive: Long, val total: Long) {
    val length: Long get() = endInclusive - start + 1

    companion object {
        /** Returns null when the header is absent or malformed (serve everything), throws nothing. */
        fun parse(header: String?, total: Long): ByteRange? {
            if (header == null || total <= 0) return null
            val spec = header.trim().removePrefix("bytes=").takeIf { header.trim().startsWith("bytes=") }?.substringBefore(',')?.trim() ?: return null
            val dash = spec.indexOf('-')
            if (dash < 0) return null
            val first = spec.substring(0, dash).trim()
            val last = spec.substring(dash + 1).trim()
            return when {
                first.isEmpty() -> {
                    val suffix = last.toLongOrNull()?.takeIf { it > 0 } ?: return null
                    ByteRange(maxOf(0, total - suffix), total - 1, total)
                }
                else -> {
                    val start = first.toLongOrNull() ?: return null
                    val end = if (last.isEmpty()) total - 1 else minOf(last.toLongOrNull() ?: return null, total - 1)
                    ByteRange(start, end, total)
                }
            }
        }
    }

    /** False when the range starts beyond the end: answer 416. */
    val satisfiable: Boolean get() = start in 0 until total && endInclusive >= start
}

/** Maps upstream URLs into the proxy's path space and back, and rewrites manifests accordingly. */
class ProxyUrlMapper(private val baseUrl: String, private val token: String) {
    /** `https://cdn.example/a/b.m3u8?x=1` -> `http://phone:port/p/<token>/https/cdn.example/a/b.m3u8?x=1` */
    fun toProxy(url: String): String? {
        val uri = UrlUtils.parse(url) ?: return null
        val scheme = uri.scheme?.lowercase()?.takeIf { it == "http" || it == "https" } ?: return null
        val authority = uri.rawAuthority ?: return null
        val path = uri.rawPath.orEmpty().ifEmpty { "/" }
        val query = uri.rawQuery?.let { "?$it" }.orEmpty()
        return "$baseUrl/p/$token/$scheme/$authority$path$query"
    }

    /** Keeping the upstream path intact means relative URLs inside manifests keep working unmodified. */
    fun rewriteHls(manifest: String, manifestUrl: String): String = manifest.lineSequence().joinToString("\n") { raw ->
        val line = raw.trim()
        when {
            line.isEmpty() -> raw
            line.startsWith("#") -> URI_ATTR.replace(raw) { m ->
                val target = UrlUtils.resolve(manifestUrl, m.groupValues[1])?.let(::toProxy)
                if (target != null) "URI=\"$target\"" else m.value
            }
            else -> UrlUtils.resolve(manifestUrl, line)?.let(::toProxy) ?: raw
        }
    }

    /** DASH: relative references already resolve through the proxy; absolute ones are redirected into it. */
    fun rewriteDash(mpd: String): String = ABSOLUTE_URL.replace(mpd) { m ->
        val url = m.groupValues[2]
        // Namespace and scheme identifiers are URLs too, but they are names, not locations.
        if (m.groupValues[1].isNotEmpty() || NAMESPACE_HOSTS.any { url.contains(it) }) m.value else (toProxy(url) ?: url)
    }

    companion object {
        private val URI_ATTR = Regex("URI=\"([^\"]+)\"")
        private val ABSOLUTE_URL = Regex("((?:xmlns(?::\\w+)?|schemeIdUri|xsi:schemaLocation|profiles)=\")?(https?://[^\"<>\\s]+)")
        private val NAMESPACE_HOSTS = listOf("www.w3.org", "dashif.org", "mpeg.org")

        /** Inverse of [toProxy] for a request path of the form `/p/<token>/<scheme>/<authority>/<path>?<query>`. */
        fun fromProxyPath(pathAndQuery: String): Pair<String, String>? {
            val parts = pathAndQuery.removePrefix("/p/").takeIf { pathAndQuery.startsWith("/p/") }?.split("/", limit = 4) ?: return null
            if (parts.size < 3) return null
            val (token, scheme, authority) = parts
            if (scheme != "http" && scheme != "https") return null
            if (authority.isEmpty() || token.isEmpty()) return null
            val rest = parts.getOrElse(3) { "" }
            return token to "$scheme://$authority/$rest"
        }
    }
}
