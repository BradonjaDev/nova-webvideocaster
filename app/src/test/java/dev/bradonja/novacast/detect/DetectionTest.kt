package dev.bradonja.novacast.detect

import dev.bradonja.novacast.core.StreamType
import dev.bradonja.novacast.detect.MediaUrlClassifier.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaUrlClassifierTest {
    @Test fun `by extension`() {
        assertEquals(StreamType.HLS, MediaUrlClassifier.classify("https://c.d/a/master.m3u8?t=1").type)
        assertEquals(StreamType.DASH, MediaUrlClassifier.classify("https://c.d/a/manifest.mpd").type)
        assertEquals(StreamType.MP4, MediaUrlClassifier.classify("https://c.d/a/film.MP4").type)
        assertEquals(StreamType.WEBM, MediaUrlClassifier.classify("https://c.d/a/film.webm").type)
        assertEquals(StreamType.AUDIO, MediaUrlClassifier.classify("https://c.d/a/song.mp3").type)
        assertEquals(Kind.SEGMENT, MediaUrlClassifier.classify("https://c.d/a/seg-00012.ts").kind)
        assertEquals(Kind.SEGMENT, MediaUrlClassifier.classify("https://c.d/a/chunk.m4s").kind)
        assertEquals(Kind.SUBTITLE, MediaUrlClassifier.classify("https://c.d/a/de.vtt").kind)
        assertEquals(Kind.NOT_MEDIA, MediaUrlClassifier.classify("https://c.d/a/app.js").kind)
        assertEquals(Kind.NOT_MEDIA, MediaUrlClassifier.classify("https://c.d/a/poster.jpg").kind)
        assertEquals(Kind.AMBIGUOUS, MediaUrlClassifier.classify("https://c.d/get_video?id=5").kind)
    }

    @Test fun `manifest hidden behind a handler`() {
        val c = MediaUrlClassifier.classify("https://c.d/proxy.php?url=https%3A%2F%2Fx.y%2Fa.m3u8")
        assertEquals(Kind.MEDIA, c.kind); assertEquals(StreamType.HLS, c.type)
    }

    @Test fun `mime type wins over the url`() {
        assertEquals(StreamType.HLS, MediaUrlClassifier.classify("https://c.d/stream", "application/vnd.apple.mpegurl").type)
        assertEquals(StreamType.MP4, MediaUrlClassifier.classify("https://c.d/stream", "video/mp4; codecs=avc1").type)
        assertEquals(Kind.SEGMENT, MediaUrlClassifier.classify("https://c.d/stream", "video/mp2t").kind)
        assertEquals(Kind.NOT_MEDIA, MediaUrlClassifier.classify("https://c.d/video.mp4", "text/html").kind)
    }

    @Test fun `non web schemes are never media`() {
        assertEquals(Kind.NOT_MEDIA, MediaUrlClassifier.classify("blob:https://c.d/1234").kind)
        assertEquals(Kind.NOT_MEDIA, MediaUrlClassifier.classify("data:video/mp4;base64,AAAA").kind)
    }

    @Test fun `ad hosts and risky containers`() {
        assertTrue(MediaUrlClassifier.isAdHost("https://pubads.g.doubleclick.net/x/ad.mp4"))
        assertTrue(MediaUrlClassifier.isAdHost("https://imasdk.googleapis.com/a.mp4"))
        assertFalse(MediaUrlClassifier.isAdHost("https://cdn.example.com/doubleclick.net/a.mp4"))
        assertTrue(MediaUrlClassifier.isRiskyContainer(MediaUrlClassifier.classify("https://c.d/a.mkv").mimeType))
        assertFalse(MediaUrlClassifier.isRiskyContainer("video/mp4"))
    }
}

class HlsManifestParserTest {
    private val master = """
        #EXTM3U
        #EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="subs",NAME="Deutsch",LANGUAGE="de",URI="subs/de.m3u8"
        #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360,CODECS="avc1.4d401e,mp4a.40.2"
        360p/index.m3u8
        #EXT-X-STREAM-INF:BANDWIDTH=5000000,AVERAGE-BANDWIDTH=4500000,RESOLUTION=1920x1080,CODECS="avc1.640028,mp4a.40.2"
        https://other.cdn/1080p/index.m3u8
    """.trimIndent()

    @Test fun `master playlist lists variants with resolution`() {
        val m = HlsManifestParser.parse(master, "https://cdn.example/v/master.m3u8") as HlsManifest.Master
        assertEquals(2, m.variants.size)
        assertEquals("https://cdn.example/v/360p/index.m3u8", m.variants[0].url)
        assertEquals("https://other.cdn/1080p/index.m3u8", m.variants[1].url)
        assertEquals(1080, m.maxHeight)
        assertEquals(4_500_000L, m.variants[1].bandwidth)
        assertEquals("avc1.640028,mp4a.40.2", m.variants[1].codecs)
        assertEquals("https://cdn.example/v/subs/de.m3u8", m.subtitles.single().url)
        assertNull(m.drm); assertFalse(m.allHevc)
    }

    @Test fun `no resolution means no quality claim`() {
        val m = HlsManifestParser.parse("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\na.m3u8\n", "https://c.d/m.m3u8") as HlsManifest.Master
        assertNull(m.maxHeight)
    }

    @Test fun `vod media playlist`() {
        val text = "#EXTM3U\n#EXT-X-TARGETDURATION:10\n#EXTINF:9.5,\ns0.ts\n#EXTINF:10,\ns1.ts\n#EXT-X-ENDLIST\n"
        val m = HlsManifestParser.parse(text, "https://c.d/x/i.m3u8") as HlsManifest.Media
        assertFalse(m.isLive); assertEquals(19.5, m.durationSec, 0.001); assertEquals(2, m.segmentCount)
        assertEquals(HlsSegmentFormat.TS, m.segmentFormat); assertEquals("https://c.d/x/s0.ts", m.firstSegmentUrl)
    }

    @Test fun `live playlist and fmp4`() {
        val text = "#EXTM3U\n#EXT-X-MAP:URI=\"init.mp4\"\n#EXTINF:4,\ns100.m4s\n#EXTINF:4,\ns101.m4s\n"
        val m = HlsManifestParser.parse(text, "https://c.d/i.m3u8") as HlsManifest.Media
        assertTrue(m.isLive); assertEquals(HlsSegmentFormat.FMP4, m.segmentFormat)
    }

    @Test fun `drm is named, plain aes is not drm`() {
        val widevine = "#EXTM3U\n#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"data:x\",KEYFORMAT=\"urn:uuid:edef8ba9-79d6-4ace-a3c8-27dcd51d21ed\"\n#EXTINF:4,\na.ts\n"
        assertEquals("Widevine", HlsManifestParser.parse(widevine, "https://c.d/i.m3u8").drm)
        val fairplay = "#EXTM3U\n#EXT-X-SESSION-KEY:METHOD=SAMPLE-AES,URI=\"skd://key\",KEYFORMAT=\"com.apple.streamingkeydelivery\"\n#EXT-X-STREAM-INF:BANDWIDTH=1\na.m3u8\n"
        assertEquals("FairPlay", HlsManifestParser.parse(fairplay, "https://c.d/i.m3u8").drm)
        val aes = "#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"https://c.d/key\",IV=0x1\n#EXTINF:4,\na.ts\n#EXT-X-ENDLIST\n"
        assertNull(HlsManifestParser.parse(aes, "https://c.d/i.m3u8").drm)
    }

    @Test fun `hevc only and garbage`() {
        val hevc = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1,CODECS=\"hvc1.2.4.L120.B0,mp4a.40.2\"\na.m3u8\n"
        assertTrue((HlsManifestParser.parse(hevc, "https://c.d/m.m3u8") as HlsManifest.Master).allHevc)
        assertEquals(HlsManifest.Invalid, HlsManifestParser.parse("<html>404</html>", "https://c.d/m.m3u8"))
        assertEquals(HlsManifest.Invalid, HlsManifestParser.parse("#EXTM3U\n", "https://c.d/m.m3u8"))
    }

    @Test fun `attribute lists keep quoted commas`() {
        val a = HlsManifestParser.attributes("BANDWIDTH=1,CODECS=\"a,b\",RESOLUTION=1x2")
        assertEquals("a,b", a["CODECS"]); assertEquals("1x2", a["RESOLUTION"]); assertEquals("1", a["BANDWIDTH"])
    }
}

class DashManifestInspectorTest {
    @Test fun `clear vod`() {
        val xml = """<MPD type="static" mediaPresentationDuration="PT1H2M3.5S"><Representation height="720" codecs="avc1.64001f"/><Representation height="1080" codecs="avc1.640028"/></MPD>"""
        val info = DashManifestInspector.inspect(xml)!!
        assertNull(info.drm); assertEquals(1080, info.maxHeight); assertFalse(info.isLive)
        assertEquals(3723.5, info.durationSec!!, 0.001); assertFalse(info.allHevc)
    }

    @Test fun `widevine and live`() {
        val xml = """<MPD type="dynamic"><ContentProtection schemeIdUri="urn:uuid:EDEF8BA9-79D6-4ACE-A3C8-27DCD51D21ED"/></MPD>"""
        val info = DashManifestInspector.inspect(xml)!!
        assertEquals("Widevine", info.drm); assertTrue(info.isLive); assertNull(info.maxHeight)
        assertNull(DashManifestInspector.inspect("not xml"))
    }
}

class DomScanTest {
    @Test fun `parses the double encoded result`() {
        val inner = """{"url":"https://s.t/ep-1","title":"Show Episode 1","ogTitle":"","ogImage":"https://s.t/p.jpg","videos":[{"src":"https://c.d/a.mp4","sources":["https://c.d/b.webm"],"types":["video/webm"],"poster":"","duration":1420.5,"w":1280,"h":720,"paused":false,"ct":12.0,"audio":false,"tracks":[{"src":"https://c.d/de.vtt","label":"Deutsch","lang":"de","kind":"subtitles"}],"extra":1}]}"""
        val raw = kotlinx.serialization.json.Json.encodeToString(kotlinx.serialization.serializer<String>(), inner)
        val scan = DomScan.parse(raw)!!
        assertEquals("https://s.t/ep-1", scan.url)
        assertEquals(720, scan.videos.single().h)
        assertEquals("de", scan.videos.single().tracks.single().lang)
    }

    @Test fun `hostile or empty input yields null`() {
        assertNull(DomScan.parse(null)); assertNull(DomScan.parse("null")); assertNull(DomScan.parse("\"<script>\""))
        assertNotNull(DomScan.parse("\"{}\""))
    }
}

class VideoDetectionEngineTest {
    private var now = 0L
    private fun engine() = VideoDetectionEngine { ++now }
    private val page = "https://anime.site/show/episode-5"

    @Test fun `network requests become candidates, segments do not`() {
        val e = engine(); e.onPageStarted("t", page)
        e.onResourceRequest("t", "https://cdn.x/v/master.m3u8?token=1", mapOf("Referer" to page, "Cookie" to "sid=secret"))
        e.onResourceRequest("t", "https://cdn.x/v/seg1.ts", emptyMap())
        e.onResourceRequest("t", "https://anime.site/app.js", emptyMap())
        val s = e.streamsFor("t").single()
        assertEquals(StreamType.HLS, s.type); assertEquals(page, s.pageUrl)
        assertEquals(mapOf("Referer" to page), s.requestHeaders)
    }

    @Test fun `cookies and authorization are never captured`() {
        val e = engine(); e.onPageStarted("t", page)
        e.onResourceRequest("t", "https://cdn.x/a.mp4", mapOf("cookie" to "a=b", "Authorization" to "Bearer x", "User-Agent" to "UA", "Origin" to "https://anime.site"))
        assertEquals(setOf("User-Agent", "Origin", "Referer"), e.streamsFor("t").single().requestHeaders.keys)
    }

    @Test fun `same url is listed once and dom data enriches it`() {
        val e = engine(); e.onPageStarted("t", page)
        e.onResourceRequest("t", "https://cdn.x/a.mp4", emptyMap())
        e.onResourceRequest("t", "https://cdn.x/a.mp4#t=10", emptyMap())
        e.onDomScan("t", DomScanResult(url = page, title = "Show Episode 5", videos = listOf(DomVideo(src = "https://cdn.x/a.mp4", duration = 1400.0, w = 1920, h = 1080, paused = false, ct = 3.0))))
        val s = e.streamsFor("t").single()
        assertEquals(DetectionSource.BOTH, s.source); assertEquals("1080p", s.qualityLabel)
        assertTrue(s.isPlayingInPage); assertEquals("Show · Folge 5", s.displayTitle)
    }

    @Test fun `variants of a known master playlist are hidden`() {
        val e = engine(); e.onPageStarted("t", page)
        e.onResourceRequest("t", "https://cdn.x/master.m3u8", emptyMap())
        e.onResourceRequest("t", "https://cdn.x/720/index.m3u8", emptyMap())
        assertEquals(2, e.streamsFor("t").size)
        val master = e.streamsFor("t").first { it.url.endsWith("master.m3u8") }
        e.onAnalysis("t", master.id, StreamAnalysis(CompatVerdict.DIRECT, StreamType.HLS, maxHeight = 720, variantUrls = listOf("https://cdn.x/720/index.m3u8")))
        val only = e.streamsFor("t").single()
        assertEquals("720p", only.qualityLabel); assertTrue(only.url.endsWith("master.m3u8"))
    }

    @Test fun `quality is unknown until something states it`() {
        val e = engine(); e.onPageStarted("t", page)
        e.onResourceRequest("t", "https://cdn.x/master.m3u8", emptyMap())
        assertNull(e.streamsFor("t").single().qualityLabel)
    }

    @Test fun `ad hosts are filtered and ambiguous requests wait for a probe`() {
        val e = engine(); e.onPageStarted("t", page)
        e.onResourceRequest("t", "https://pubads.g.doubleclick.net/ad.mp4", emptyMap())
        e.onResourceRequest("t", "https://cdn.x/get?id=1", mapOf("Range" to "bytes=0-"))
        e.onResourceRequest("t", "https://cdn.x/api/data", emptyMap())
        assertTrue(e.streamsFor("t").isEmpty())
        val pending = e.pendingAnalysis("t").single()
        e.onAnalysis("t", pending.id, StreamAnalysis(CompatVerdict.DIRECT, StreamType.MP4, "video/mp4"))
        assertEquals(StreamType.MP4, e.streamsFor("t").single().type)
    }

    @Test fun `a probe that finds no media removes the guess`() {
        val e = engine(); e.onPageStarted("t", page)
        e.onResourceRequest("t", "https://cdn.x/get?id=1", mapOf("Range" to "bytes=0-"))
        e.onAnalysis("t", e.pendingAnalysis("t").single().id, StreamAnalysis(CompatVerdict.NOT_MEDIA, StreamType.UNKNOWN))
        assertTrue(e.streamsFor("t").isEmpty()); assertTrue(e.pendingAnalysis("t").isEmpty())
    }

    @Test fun `ranking prefers what is playing, then long playable streams`() {
        val e = engine(); e.onPageStarted("t", page)
        e.onDomScan("t", DomScanResult(url = page, videos = listOf(
            DomVideo(src = "https://cdn.x/preroll.mp4", duration = 15.0),
            DomVideo(src = "https://cdn.x/episode.mp4", duration = 1400.0),
            DomVideo(src = "https://cdn.x/playing.webm", duration = 600.0, paused = false, ct = 5.0),
        )))
        assertEquals(listOf("playing.webm", "episode.mp4", "preroll.mp4"), e.streamsFor("t").map { it.url.substringAfterLast('/') })
    }

    @Test fun `navigation clears the tab, tabs are isolated`() {
        val e = engine(); e.onPageStarted("a", page); e.onPageStarted("b", "https://other.site/")
        e.onResourceRequest("a", "https://cdn.x/a.mp4", emptyMap())
        assertTrue(e.streamsFor("b").isEmpty())
        e.onPageStarted("a", "$page#comments")
        assertEquals(1, e.streamsFor("a").size)
        e.onPageStarted("a", "https://anime.site/show/episode-6")
        assertTrue(e.streamsFor("a").isEmpty())
        e.onTabClosed("a"); assertFalse(e.streams.value.containsKey("a"))
    }

    @Test fun `subtitles from page and network are attached, non web sources ignored`() {
        val e = engine(); e.onPageStarted("t", page)
        e.onResourceRequest("t", "https://cdn.x/subs/de.vtt", emptyMap())
        e.onDomScan("t", DomScanResult(url = page, videos = listOf(DomVideo(src = "blob:https://anime.site/1", sources = listOf("https://cdn.x/a.mp4"),
            tracks = listOf(DomTrack("https://cdn.x/en.vtt", "English", "en", "subtitles"), DomTrack("javascript:x", "bad", "", "subtitles"))))))
        val s = e.streamsFor("t").single()
        assertEquals("https://cdn.x/a.mp4", s.url)
        assertEquals(setOf("https://cdn.x/subs/de.vtt", "https://cdn.x/en.vtt"), s.subtitles.map { it.url }.toSet())
        assertEquals(2, s.toMedia().subtitles.size)
    }
}
