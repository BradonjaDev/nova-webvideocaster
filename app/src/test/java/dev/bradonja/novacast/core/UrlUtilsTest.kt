package dev.bradonja.novacast.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlUtilsTest {
    private val ddg = "https://duckduckgo.com/?q=%s"

    @Test fun `only http and https count as web urls`() {
        assertTrue(UrlUtils.isHttpUrl("https://example.com/a.mp4"))
        assertTrue(UrlUtils.isHttpUrl("http://192.168.1.4:8080/x"))
        assertFalse(UrlUtils.isHttpUrl("javascript:alert(1)"))
        assertFalse(UrlUtils.isHttpUrl("file:///sdcard/a.mp4"))
        assertFalse(UrlUtils.isHttpUrl("intent://scan/#Intent;scheme=zxing;end"))
        assertFalse(UrlUtils.isHttpUrl("blob:https://example.com/123"))
        assertFalse(UrlUtils.isHttpUrl("https://"))
        assertFalse(UrlUtils.isHttpUrl(null))
        assertFalse(UrlUtils.isHttpUrl("   "))
    }

    @Test fun `address bar input becomes url or search`() {
        assertEquals("https://example.com", UrlUtils.toNavigableUrl("example.com", ddg))
        assertEquals("https://sub.example.co.uk/path?q=1", UrlUtils.toNavigableUrl(" sub.example.co.uk/path?q=1 ", ddg))
        assertEquals("http://192.168.0.10:8080/x", UrlUtils.toNavigableUrl("192.168.0.10:8080/x", ddg))
        assertEquals("https://example.com/a", UrlUtils.toNavigableUrl("https://example.com/a", ddg))
        assertEquals("https://duckduckgo.com/?q=one+piece+folge+12", UrlUtils.toNavigableUrl("one piece folge 12", ddg))
        assertEquals("https://duckduckgo.com/?q=was+ist+hls.js", UrlUtils.toNavigableUrl("was ist hls.js", ddg))
        assertNull(UrlUtils.toNavigableUrl("   ", ddg))
    }

    @Test fun `dangerous schemes typed into the address bar are searched, never loaded`() {
        assertTrue(UrlUtils.toNavigableUrl("javascript:alert(1)", ddg)!!.startsWith("https://duckduckgo.com/?q="))
        assertTrue(UrlUtils.toNavigableUrl("file:///etc/hosts", ddg)!!.startsWith("https://duckduckgo.com/?q="))
    }

    @Test fun `host, origin, extension and resolve`() {
        assertEquals("example.com", UrlUtils.host("https://www.Example.com/x"))
        assertEquals("https://cdn.example.com:8443", UrlUtils.origin("https://cdn.example.com:8443/a/b?c"))
        assertEquals("m3u8", UrlUtils.extensionOf("https://a.b/x/master.M3U8?token=abc.def"))
        assertNull(UrlUtils.extensionOf("https://a.b/watch"))
        assertEquals("https://a.b/x/seg1.ts", UrlUtils.resolve("https://a.b/x/index.m3u8?t=1", "seg1.ts"))
        assertEquals("https://a.b/root.ts", UrlUtils.resolve("https://a.b/x/index.m3u8", "/root.ts"))
        assertEquals("https://c.d/e.ts", UrlUtils.resolve("https://a.b/x/index.m3u8", "https://c.d/e.ts"))
        assertNull(UrlUtils.resolve("https://a.b/x/index.m3u8", "javascript:void(0)"))
    }

    @Test fun `file titles are readable or absent`() {
        assertEquals("my show e05", UrlUtils.fileTitle("https://a.b/v/my-show_e05.mp4"))
        assertNull(UrlUtils.fileTitle("https://a.b/v/master.m3u8"))
        assertNull(UrlUtils.fileTitle("https://a.b/v/0a1b2c3d4e5f6a7b8c9d.mp4"))
    }

    @Test fun `private hosts are recognised`() {
        listOf("localhost", "127.0.0.1", "10.0.0.5", "192.168.1.1", "172.16.4.4", "169.254.1.1", "::1", "fe80::1", "printer.local")
            .forEach { assertTrue(it, UrlUtils.isPrivateHost(it)) }
        listOf("example.com", "8.8.8.8", "172.32.0.1", "2001:4860:4860::8888").forEach { assertFalse(it, UrlUtils.isPrivateHost(it)) }
        assertTrue(UrlUtils.isPrivateHost(null))
    }
}

class TimeFormatTest {
    @Test fun clock() {
        assertEquals("0:07", TimeFormat.clock(7_000))
        assertEquals("12:34", TimeFormat.clock(754_000))
        assertEquals("1:02:03", TimeFormat.clock(3_723_000))
        assertEquals("–:––", TimeFormat.clock(null))
        assertEquals("–:––", TimeFormat.clock(-1))
    }

    @Test fun `progress is never invented`() {
        assertNull(TimeFormat.progress(10_000, null))
        assertNull(TimeFormat.progress(null, 60_000))
        assertNull(TimeFormat.progress(10_000, 0))
        assertEquals(0.5f, TimeFormat.progress(30_000, 60_000)!!, 0.0001f)
        assertEquals(1f, TimeFormat.progress(90_000, 60_000)!!, 0.0001f)
        assertNull(TimeFormat.remaining(1, null))
        assertEquals("noch 12 Min.", TimeFormat.remaining(0, 12 * 60_000L))
        assertEquals("noch 1 Std. 5 Min.", TimeFormat.remaining(0, 65 * 60_000L))
    }

    @Test fun relative() {
        val now = 1_000_000_000_000L
        assertEquals("gerade eben", TimeFormat.relative(now - 20_000, now))
        assertEquals("vor 5 Min.", TimeFormat.relative(now - 5 * 60_000, now))
        assertEquals("vor 3 Std.", TimeFormat.relative(now - 3 * 3_600_000, now))
        assertEquals("gestern", TimeFormat.relative(now - 30 * 3_600_000L, now))
        assertEquals("vor 4 Tagen", TimeFormat.relative(now - 4 * 86_400_000L, now))
    }
}

class EpisodeInfoParserTest {
    @Test fun `season and episode notations`() {
        assertEquals(EpisodeInfo("Attack on Titan", 3, 12), EpisodeInfoParser.parse("Attack on Titan S03E12 - Watch Online | SomeSite"))
        assertEquals(EpisodeInfo("Dark", 2, 5), EpisodeInfoParser.parse("Dark Staffel 2 Folge 5"))
        assertEquals(EpisodeInfo("The Show", 1, 9), EpisodeInfoParser.parse("The Show 1x09"))
        assertEquals(EpisodeInfo("One Piece", null, 1071), EpisodeInfoParser.parse("One Piece Episode 1071 Ger Sub"))
        assertEquals(EpisodeInfo("Frieren", null, 7), EpisodeInfoParser.parse("Frieren - Folge 7"))
    }

    @Test fun `falls back to the url slug`() {
        val info = EpisodeInfoParser.parse("Solo Leveling", "https://site.tld/anime/solo-leveling/episode-12")
        assertEquals(12, info.episode)
        assertEquals("Solo Leveling", info.seriesTitle)
        assertEquals("Folge 12", info.label)
    }

    @Test fun `no numbers means no episode`() {
        val info = EpisodeInfoParser.parse("Big Buck Bunny")
        assertNull(info.episode); assertNull(info.season); assertNull(info.label)
        assertEquals("Big Buck Bunny", info.seriesTitle)
        assertEquals("S2 · F5", EpisodeInfo("x", 2, 5).label)
    }
}
