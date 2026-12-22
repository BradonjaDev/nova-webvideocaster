package dev.bradonja.novacast.data

import dev.bradonja.novacast.subtitles.SubtitleConverter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class M3uParserTest {
    @Test fun `extended m3u`() {
        val text = "﻿#EXTM3U\r\n#PLAYLIST:Meine Liste\r\n#EXTINF:1420 tvg-logo=\"https://i.x/a.png\" group-title=\"Anime\",Folge 1\r\nhttps://c.d/1.mp4\r\n#EXTINF:-1,Live, mit Komma\r\nhttps://c.d/live.m3u8\r\n"
        val p = M3uParser.parse(text) as M3uResult.Playlist
        assertEquals("Meine Liste", p.name); assertEquals(2, p.entries.size); assertEquals(0, p.skipped)
        assertEquals(M3uEntry("Folge 1", "https://c.d/1.mp4", 1420, "https://i.x/a.png", "Anime"), p.entries[0])
        assertEquals("Live, mit Komma", p.entries[1].title); assertNull(p.entries[1].durationSec)
    }

    @Test fun `plain list of urls`() {
        val p = M3uParser.parse("https://c.d/1.mp4\n\nhttps://c.d/2.mp4\n") as M3uResult.Playlist
        assertEquals(2, p.entries.size); assertNull(p.entries[0].title)
    }

    @Test fun `only web sources are imported`() {
        val p = M3uParser.parse("#EXTM3U\n#EXTINF:-1,ok\nhttps://c.d/1.mp4\n#EXTINF:-1,local\n/sdcard/a.mp4\nrtmp://x/y\nfile:///a.mp4\n") as M3uResult.Playlist
        assertEquals(listOf("ok"), p.entries.map { it.title }); assertEquals(3, p.skipped)
    }

    @Test fun `hls manifests are not playlists`() {
        assertEquals(M3uResult.HlsManifest, M3uParser.parse("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\na.m3u8\n"))
        assertEquals(M3uResult.HlsManifest, M3uParser.parse("#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXTINF:6,\ns.ts\n#EXT-X-ENDLIST\n"))
    }

    @Test fun `empty and foreign input`() {
        assertEquals(M3uResult.NotM3u, M3uParser.parse(""))
        assertEquals(M3uResult.NotM3u, M3uParser.parse("   \n  "))
        assertEquals(0, (M3uParser.parse("#EXTM3U\n") as M3uResult.Playlist).entries.size)
    }

    @Test fun `write then parse round trips`() {
        val entries = listOf(M3uEntry("A \"quoted\"\ntitle", "https://c.d/1.mp4", 60, "https://i.x/a.png"), M3uEntry(null, "https://c.d/2.m3u8"))
        val p = M3uParser.parse(M3uParser.write("Liste", entries)) as M3uResult.Playlist
        assertEquals("Liste", p.name); assertEquals(entries.map { it.url }, p.entries.map { it.url })
        assertEquals(60L, p.entries[0].durationSec); assertEquals("https://i.x/a.png", p.entries[0].logoUrl)
    }
}

class SubtitleConverterTest {
    private val srt = "﻿1\r\n00:00:01,000 --> 00:00:03,500\r\nHallo <i>Welt</i>\r\nzweite Zeile\r\n\r\n2\r\n00:01:02,5 --> 00:01:04,250\r\n<font color=\"#fff\">{\\an8}Farbe</font>\r\n"

    @Test fun `srt becomes webvtt`() {
        val vtt = SubtitleConverter.toVtt(srt)!!
        assertTrue(vtt.startsWith("WEBVTT\n\n"))
        assertTrue("00:00:01.000 --> 00:00:03.500\nHallo <i>Welt</i>\nzweite Zeile\n" in vtt)
        assertTrue("00:01:02.500 --> 00:01:04.250\nFarbe\n" in vtt)
        assertFalse(",000" in vtt); assertFalse("font" in vtt)
        assertTrue(SubtitleConverter.looksLikeSrt(srt))
    }

    @Test fun `vtt passes through and garbage is rejected`() {
        val vtt = "WEBVTT\n\n00:01.000 --> 00:02.000\nHi\n"
        assertEquals(vtt, SubtitleConverter.toVtt(vtt)); assertTrue(SubtitleConverter.isVtt(vtt))
        assertNull(SubtitleConverter.toVtt("just some text")); assertNull(SubtitleConverter.toVtt(""))
    }
}
