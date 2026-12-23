package dev.bradonja.novacast.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationGuardTest {
    private val page = "https://anime.example/serie/folge-1"
    private val ad = "https://win-a-prize.click/go?id=1"
    private fun guard() = NavigationGuard().apply { onUserNavigation(page); onPageFinished() }

    @Test fun `a script cannot take the tab to another site, with or without a tap`() {
        val g = guard()
        assertFalse(g.allows(page, ad, false, 1000))
        g.onTap(null, 1000)
        assertFalse(g.allows(page, ad, false, 1100))
        assertFalse(g.allows(page, ad, true, 1100))
    }

    @Test fun `tapping an episode that a script swaps for an ad is caught`() {
        val g = guard()
        g.onTap("https://anime.example/serie/folge-2", 1000)
        assertFalse(g.allows(page, ad, false, 1100))
        assertTrue(g.allows(page, "https://anime.example/serie/folge-2", false, 1200))
    }

    @Test fun `browsing within a site and tapping real links works`() {
        val g = guard()
        assertTrue(g.allows(page, "https://www.anime.example/suche", false, 1000))
        g.onTap("https://news.example.org/a", 1000)
        assertTrue(g.allows(page, "https://news.example.org/a", false, 1200))
        // … including the server redirects that follow the link …
        assertTrue(g.allows(page, "https://consent.other.tld/x", true, 1300))
        // … but the tap does not count forever.
        val late = guard(); late.onTap(ad, 1000)
        assertFalse(late.allows(page, ad, false, 1000 + NavigationGuard.TAP_WINDOW_MS))
    }

    @Test fun `typed addresses may redirect, finished pages may not`() {
        val g = NavigationGuard()
        assertTrue(g.allows(null, page, false, 0))
        g.onUserNavigation("http://kurz.tld/x")
        assertTrue(g.allows("http://kurz.tld/x", "https://ziel.tld/", true, 0))
        g.onPageFinished()
        assertFalse(g.allows("https://ziel.tld/", ad, true, 0))
    }

    @Test fun `returning from a login to a site the user opened works`() {
        val g = guard()
        g.onUserNavigation("https://login.tld/auth"); g.onPageFinished()
        assertTrue(g.allows("https://login.tld/auth", "https://anime.example/callback", false, 0))
    }

    @Test fun `search result redirectors pass, lookalikes do not`() {
        val g = NavigationGuard().apply { onUserNavigation("https://duckduckgo.com/?q=x"); onPageFinished() }
        assertTrue(g.allows("https://duckduckgo.com/l/?uddg=https%3A%2F%2Fziel.tld%2Fa&rut=1", "https://ziel.tld/a", false, 0))
        assertFalse(g.allows("https://duckduckgo.com/l/?uddg=https%3A%2F%2Fziel.tld.evil.com%2F", "https://ziel.tld/a", false, 0))
        assertFalse(g.allows("https://duckduckgo.com/?q=x", ad, false, 0))
    }

    @Test fun sites() {
        assertEquals("example.com", NavigationGuard.siteOf("https://a.b.example.com/x"))
        assertEquals("example.co.uk", NavigationGuard.siteOf("https://www.shop.example.co.uk"))
        assertEquals("192.168.1.10", NavigationGuard.siteOf("http://192.168.1.10:80/"))
        assertNull(NavigationGuard.siteOf(null))
        assertTrue(NavigationGuard.sameSite("https://a.x.tld", "https://x.tld")); assertFalse(NavigationGuard.sameSite(null, null))
    }
}
