package dev.bradonja.novacast.core

import java.net.IDN
import java.net.URI
import java.net.URLEncoder

object UrlUtils {
    private val SCHEME = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:")
    private val HOST_LIKE = Regex("^([a-zA-Z0-9-]+\\.)+[a-zA-Z]{2,}(:\\d{1,5})?([/?#].*)?$")
    private val IPV4 = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$")
    private val SEPARATORS = Regex("[_+.-]+")
    private val HEX_ID = Regex("^[0-9a-fA-F ]{12,}$")
    private val IPV4_LIKE = Regex("^\\d{1,3}(\\.\\d{1,3}){3}(:\\d{1,5})?([/?#].*)?$")
    private val LOCALHOST_LIKE = Regex("^localhost(:\\d{1,5})?([/?#].*)?$", RegexOption.IGNORE_CASE)

    /** Only plain web URLs are ever loaded, cast or stored. */
    fun isHttpUrl(value: String?): Boolean {
        if (value.isNullOrBlank()) return false
        val uri = parse(value) ?: return false
        val scheme = uri.scheme?.lowercase() ?: return false
        return (scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()
    }

    fun parse(value: String): URI? = try {
        URI(value.trim())
    } catch (_: Exception) {
        try {
            // Tolerate spaces and other characters real-world URLs carry.
            URI(value.trim().replace(" ", "%20").replace("|", "%7C").replace("{", "%7B").replace("}", "%7D"))
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Turns address-bar input into something loadable: a URL stays a URL, a bare host gets https,
     * everything else becomes a search with [searchTemplate] (must contain `%s`).
     */
    fun toNavigableUrl(input: String, searchTemplate: String): String? {
        val text = input.trim()
        if (text.isEmpty()) return null
        if (SCHEME.containsMatchIn(text)) {
            return if (isHttpUrl(text)) text else if (text.startsWith("about:blank")) "about:blank" else search(text, searchTemplate)
        }
        if (!text.contains(' ') && (HOST_LIKE.matches(text) || IPV4_LIKE.matches(text) || LOCALHOST_LIKE.matches(text))) {
            val scheme = if (IPV4_LIKE.matches(text) || LOCALHOST_LIKE.matches(text)) "http" else "https"
            return "$scheme://$text"
        }
        return search(text, searchTemplate)
    }

    private fun search(query: String, template: String): String =
        template.replace("%s", URLEncoder.encode(query, "UTF-8"))

    fun host(url: String?): String? = url?.let { parse(it)?.host }?.lowercase()?.removePrefix("www.")

    /** Host for display, punycode decoded. */
    fun displayHost(url: String?): String {
        val h = host(url) ?: return url.orEmpty()
        return try { IDN.toUnicode(h) } catch (_: Exception) { h }
    }

    fun origin(url: String?): String? {
        val uri = url?.let { parse(it) } ?: return null
        val scheme = uri.scheme ?: return null
        val host = uri.host ?: return null
        val port = if (uri.port > 0) ":${uri.port}" else ""
        return "$scheme://$host$port"
    }

    fun stripFragment(url: String): String = url.substringBefore('#')

    /** Path without query, lower-cased; used for extension sniffing. */
    fun pathOf(url: String): String =
        (parse(url)?.rawPath ?: url.substringBefore('?').substringBefore('#')).lowercase()

    fun extensionOf(url: String): String? {
        val last = pathOf(url).substringAfterLast('/')
        val ext = last.substringAfterLast('.', "")
        return ext.takeIf { it.isNotEmpty() && it.length <= 5 && it.all(Char::isLetterOrDigit) }
    }

    /** Resolves [reference] against [base]; returns null when the result is not a web URL. */
    fun resolve(base: String, reference: String): String? {
        val ref = reference.trim()
        if (ref.isEmpty()) return null
        val resolved = try {
            (parse(base) ?: return null).resolve(parse(ref) ?: return null).toString()
        } catch (_: Exception) {
            return null
        }
        return resolved.takeIf(::isHttpUrl)
    }

    /** A readable name from a URL's last path segment, e.g. `my-show_e05.mp4` -> `my show e05`. */
    fun fileTitle(url: String): String? {
        val raw = (parse(url)?.path ?: return null).substringAfterLast('/').substringBeforeLast('.')
        val cleaned = raw.replace(SEPARATORS, " ").trim()
        // Reject opaque ids such as "index", "master" or hashes.
        if (cleaned.length < 3 || cleaned.lowercase() in GENERIC_NAMES) return null
        if (HEX_ID.matches(cleaned)) return null
        return cleaned
    }

    private val GENERIC_NAMES = setOf("index", "master", "playlist", "video", "manifest", "stream", "chunklist", "main", "media", "source", "file")

    /** True for loopback, link-local and private ranges; used to keep the phone proxy off the LAN. */
    fun isPrivateHost(host: String?): Boolean {
        val h = host?.lowercase()?.trim('[', ']') ?: return true
        if (h == "localhost" || h.endsWith(".local") || h.endsWith(".localhost") || h.endsWith(".internal")) return true
        val v4 = IPV4.find(h)
        if (v4 != null) {
            val (a, b) = v4.destructured.let { (x, y) -> (x.toIntOrNull() ?: 256) to (y.toIntOrNull() ?: 256) }
            return a == 10 || a == 127 || a == 0 || (a == 172 && b in 16..31) || (a == 192 && b == 168) ||
                (a == 169 && b == 254) || (a == 100 && b in 64..127) || a >= 224
        }
        if (h.contains(':')) return h == "::1" || h == "::" || h.startsWith("fe80") || h.startsWith("fc") || h.startsWith("fd")
        return false
    }
}
