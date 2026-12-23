package dev.bradonja.novacast.browser

import dev.bradonja.novacast.core.UrlUtils
import java.net.URLDecoder

/**
 * Decides whether a page may take its tab to another site. Ad scripts hijack taps (a click on the
 * player sends the whole tab elsewhere), so leaving a site needs evidence that the user wanted it:
 * they typed or opened the address, or tapped a link that really points there.
 *
 * One instance per tab. Pure Kotlin.
 */
class NavigationGuard {
    /** Sites the user deliberately opened in this tab; going back to them (e.g. after a login) is fine. */
    private val trusted = HashSet<String>()
    private var tappedLink: String? = null
    private var tappedAt = 0L

    /** True while a navigation the user asked for is still being redirected by servers. */
    private var chainOpen = false

    fun onUserNavigation(url: String) {
        siteOf(url)?.let(trusted::add)
        chainOpen = true
    }

    fun onPageFinished() { chainOpen = false }

    /** [link] is the address of the link under the finger, or null when there was none. */
    fun onTap(link: String?, now: Long) {
        tappedLink = link
        tappedAt = now
        chainOpen = false
    }

    fun allows(currentUrl: String?, targetUrl: String, isServerRedirect: Boolean, now: Long): Boolean {
        val current = siteOf(currentUrl) ?: return true
        val target = siteOf(targetUrl) ?: return false
        val tapped = tappedLink?.takeIf { now - tappedAt < TAP_WINDOW_MS }
        if (tapped != null && siteOf(tapped) == target) {
            onUserNavigation(targetUrl)
            return true
        }
        if (current == target || target in trusted) return true
        if (isServerRedirect && chainOpen) {
            trusted += target
            return true
        }
        return isRedirector(currentUrl, targetUrl)
    }

    /** Search engines send results through pages such as `/l/?uddg=https%3A%2F%2Ftarget…`. */
    private fun isRedirector(currentUrl: String?, targetUrl: String): Boolean {
        val query = currentUrl?.substringAfter('?', "")?.takeIf { it.isNotEmpty() } ?: return false
        val host = UrlUtils.parse(targetUrl)?.host ?: return false
        val decoded = runCatching { URLDecoder.decode(query, "UTF-8") }.getOrDefault(query)
        return Regex("=https?://" + Regex.escape(host) + "([/?#:&]|$)", RegexOption.IGNORE_CASE).containsMatchIn(decoded)
    }

    companion object {
        const val TAP_WINDOW_MS = 4000L
        private val SECOND_LEVEL = setOf("co", "com", "org", "net", "gov", "ac", "edu", "or", "ne")

        /** `www.shop.example.co.uk` -> `example.co.uk`. An approximation that needs no suffix list. */
        fun siteOf(url: String?): String? {
            val host = UrlUtils.host(url)?.trimEnd('.') ?: return null
            if (host.contains(':') || host.all { it.isDigit() || it == '.' }) return host
            val labels = host.split('.')
            if (labels.size <= 2) return host
            val keep = if (labels.last().length == 2 && labels[labels.size - 2] in SECOND_LEVEL) 3 else 2
            return labels.takeLast(keep).joinToString(".")
        }

        fun sameSite(a: String?, b: String?): Boolean = siteOf(a)?.let { it == siteOf(b) } ?: false
    }
}
