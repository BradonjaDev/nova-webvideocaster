package dev.bradonja.novacast.series

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class EpisodeParserTest {
    private fun scan(url: String, title: String = "", vararg links: Pair<String, String>) = LinkScan(url, title, "", links.map { PageLink(it.first, it.second) })
    private val base = "https://serien.example"

    @Test fun `season and episode in the path`() {
        val page = EpisodeParser.parse(scan(
            "$base/serie/der-lange-weg/staffel-1/folge-2", "",
            "$base/serie/der-lange-weg" to "Übersicht",
            "$base/serie/der-lange-weg/staffel-1" to "1", "$base/serie/der-lange-weg/staffel-2" to "2",
            "$base/serie/der-lange-weg/staffel-1/folge-1" to "1", "$base/serie/der-lange-weg/staffel-1/folge-1" to "Der Aufbruch",
            "$base/serie/der-lange-weg/staffel-1/folge-10/" to "Folge 10", "$base/serie/der-lange-weg/staffel-1/folge-3#top" to "Regen",
            "$base/serie/andere/staffel-1/folge-1" to "Tipp", "https://fremd.example/x/folge-9" to "Fremd",
        ))!!
        assertEquals("Der Lange Weg", page.title); assertEquals("serien.example/serie/der-lange-weg", page.key)
        assertEquals(listOf(1, 2, 3, 10), page.episodes.map { it.number })
        assertEquals(listOf("Der Aufbruch", null, "Regen", null), page.episodes.map { it.title })
        assertEquals("$base/serie/der-lange-weg/staffel-1/folge-3", page.episodes[2].url)
        assertEquals(setOf(1, 2), page.seasonUrls.keys)
    }

    @Test fun `all pages of a series share one key`() {
        val eps = arrayOf("$base/s/show/season-2/episode-1" to "", "$base/s/show/season-2/episode-2" to "")
        val keys = listOf("$base/s/show", "$base/s/show/season-2", "$base/s/show/season-2/episode-2").map { EpisodeParser.parse(scan(it, "", *eps))!!.key }
        assertEquals(1, keys.toSet().size)
    }

    @Test fun `other address styles`() {
        fun numbers(vararg urls: String) = EpisodeParser.parse(scan("$base/x", "", *urls.map { it to "" }.toTypedArray()))?.episodes?.map { it.season to it.number }
        assertEquals(listOf(1 to 1, 1 to 2, 2 to 1), numbers("$base/watch/show-s01e01", "$base/watch/show-s01e02", "$base/watch/show-s02e01"))
        assertEquals(listOf(1 to 1, 1 to 2, 1 to 3), numbers("$base/show/1x01", "$base/show/1x02", "$base/show/1x03"))
        assertEquals(listOf(null to 1, null to 2, null to 3), numbers("$base/show-episode-1-omu", "$base/show-episode-2-omu", "$base/show-episode-3-omu"))
        assertEquals(listOf(2 to 1, 2 to 2, 2 to 3), numbers("$base/play?id=7&season=2&episode=1", "$base/play?id=7&season=2&episode=2", "$base/play?id=7&season=2&episode=3"))
    }

    @Test fun `opaque addresses fall back to link texts`() {
        val page = EpisodeParser.parse(scan("$base/sendung/abc", "Tatort Küche | Mediathek",
            "$base/video/a1" to "Folge 1: Anfang (S01/E01)", "$base/video/b2" to "Folge 2: Mitte (S01/E02)", "$base/video/c3" to "Folge 3: Ende (S01/E03)", "$base/hilfe" to "Hilfe"))!!
        assertEquals(listOf(1 to 1, 1 to 2, 1 to 3), page.episodes.map { it.season to it.number }); assertEquals("$base/video/b2", page.episodes[1].url)
        assertEquals("Tatort Küche", page.title)
    }

    @Test fun `overviews and ordinary pages are not a series`() {
        assertNull(EpisodeParser.parse(scan("$base/", "", "$base/a/folge-1" to "", "$base/b/folge-4" to "", "$base/c/folge-2" to "", "$base/d/folge-9" to "")))
        assertNull(EpisodeParser.parse(scan("$base/news", "", "$base/artikel/2024-12-01" to "3 Tipps", "$base/seite/2" to "2")))
        assertNull(EpisodeParser.parse(scan("$base/folge-1", "", "$base/folge-2" to "")))
        assertNull(EpisodeParser.parse(scan("not a url")))
    }

    @Test fun `scan results are decoded defensively`() {
        assertNull(EpisodeParser.decode(null)); assertNull(EpisodeParser.decode("null")); assertNull(EpisodeParser.decode("<html>"))
        assertNotNull(EpisodeParser.decode("\"{\\\"url\\\":\\\"https://a.b/\\\",\\\"links\\\":[{\\\"href\\\":\\\"https://a.b/c\\\"}]}\""))
    }
}
