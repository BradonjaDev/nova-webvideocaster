package dev.bradonja.novacast.detect

import dev.bradonja.novacast.core.StreamType
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamCompatibilityAnalyzerTest {
    private val page = mapOf("Referer" to "https://site.tld/ep1", "User-Agent" to "UA", "Cookie" to "sid=1")
    private val calls = mutableListOf<Map<String, String>>()

    /** [handler] sees the request headers and decides the answer, like a real server would. */
    private fun analyzer(handler: (Map<String, String>) -> ProbeResponse) = StreamCompatibilityAnalyzer { _, headers, _ ->
        calls += headers
        handler(headers)
    }

    private val masterBody = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1,RESOLUTION=1280x720\nv/720.m3u8\n"
    private fun hls(cors: Boolean, body: String = masterBody) = ProbeResponse(
        200, buildMap { put("content-type", "application/vnd.apple.mpegurl"); if (cors) put("access-control-allow-origin", "*") }, body,
    )

    @Test fun `open hls with cors plays directly and states its quality`() = runTest {
        val a = analyzer { hls(cors = true) }.analyze("https://cdn.x/m.m3u8", StreamType.HLS, page)
        assertEquals(CompatVerdict.DIRECT, a.verdict); assertEquals("720p", a.qualityLabel)
        assertEquals(listOf("https://cdn.x/v/720.m3u8"), a.variantUrls); assertTrue(a.issues.isEmpty())
        // The master and one rendition, both asked the way the receiver would ask.
        assertEquals(2, calls.size)
        assertEquals(StreamCompatibilityAnalyzer.RECEIVER_ORIGIN, calls[0]["Origin"])
        assertFalse(calls[0].containsKey("Referer"))
    }

    @Test fun `live state and segment format of a master come from its rendition`() = runTest {
        fun analyzerFor(rendition: String) = StreamCompatibilityAnalyzer { url, _, _ -> hls(cors = true, body = if (url.endsWith("/m.m3u8")) masterBody else rendition) }
        val live = analyzerFor("#EXTM3U\n#EXTINF:4,\na.ts\n").analyze("https://cdn.x/m.m3u8", StreamType.HLS)
        assertEquals(true, live.isLive); assertNull(live.durationMs); assertEquals(HlsSegmentFormat.TS, live.hlsSegmentFormat)
        val vod = analyzerFor("#EXTM3U\n#EXT-X-MAP:URI=\"i.mp4\"\n#EXTINF:4,\na.m4s\n#EXT-X-ENDLIST\n").analyze("https://cdn.x/m.m3u8", StreamType.HLS)
        assertEquals(false, vod.isLive); assertEquals(4000L, vod.durationMs); assertEquals(HlsSegmentFormat.FMP4, vod.hlsSegmentFormat)
        assertEquals("720p", vod.qualityLabel)
    }

    @Test fun `hls without cors needs the phone relay`() = runTest {
        val a = analyzer { hls(cors = false) }.analyze("https://cdn.x/m.m3u8", StreamType.HLS, page)
        assertEquals(CompatVerdict.NEEDS_PROXY, a.verdict); assertTrue(CompatIssue.NO_CORS in a.issues)
    }

    @Test fun `progressive mp4 does not need cors`() = runTest {
        val a = analyzer { ProbeResponse(206, mapOf("content-type" to "video/mp4")) }.analyze("https://cdn.x/a.mp4", StreamType.MP4, page)
        assertEquals(CompatVerdict.DIRECT, a.verdict); assertEquals("bytes=0-1", calls[0]["Range"]); assertNull(a.qualityLabel)
    }

    @Test fun `referer gated stream is detected and cookies are never sent`() = runTest {
        val a = analyzer { h -> if (h["Referer"] == "https://site.tld/ep1") ProbeResponse(206, mapOf("content-type" to "video/mp4")) else ProbeResponse(403) }
            .analyze("https://cdn.x/a.mp4", StreamType.MP4, page)
        assertEquals(CompatVerdict.NEEDS_PROXY, a.verdict); assertTrue(CompatIssue.NEEDS_REFERER in a.issues)
        assertEquals(2, calls.size)
        assertTrue(calls.none { c -> c.keys.any { it.equals("Cookie", true) } })
    }

    @Test fun `expired link is unreachable either way`() = runTest {
        val a = analyzer { ProbeResponse(403) }.analyze("https://cdn.x/a.mp4", StreamType.MP4, page)
        assertEquals(CompatVerdict.UNREACHABLE, a.verdict); assertTrue(CompatIssue.EXPIRED_OR_FORBIDDEN in a.issues); assertEquals(403, a.httpStatus)
        assertFalse(a.castable)
    }

    @Test fun `network failure and server error`() = runTest {
        assertTrue(CompatIssue.NETWORK in analyzer { ProbeResponse(0, error = "timeout") }.analyze("https://cdn.x/a.mp4", StreamType.MP4).issues)
        assertTrue(CompatIssue.HTTP_ERROR in analyzer { ProbeResponse(500) }.analyze("https://cdn.x/a.mp4", StreamType.MP4).issues)
    }

    @Test fun `html where video was expected is not media`() = runTest {
        val a = analyzer { ProbeResponse(200, mapOf("content-type" to "text/html"), "<html>login</html>") }.analyze("https://cdn.x/a.mp4", StreamType.MP4, page)
        assertEquals(CompatVerdict.NOT_MEDIA, a.verdict)
    }

    @Test fun `drm is refused, not worked around`() = runTest {
        val body = "#EXTM3U\n#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"data:x\",KEYFORMAT=\"urn:uuid:edef8ba9-79d6-4ace-a3c8-27dcd51d21ed\"\n#EXTINF:4,\na.ts\n"
        val a = analyzer { hls(cors = true, body = body) }.analyze("https://cdn.x/m.m3u8", StreamType.HLS, page)
        assertEquals(CompatVerdict.BLOCKED_DRM, a.verdict); assertEquals("Widevine", a.drmSystem); assertFalse(a.castable)
    }

    @Test fun `type is taken from the answer, not from the guess`() = runTest {
        val a = analyzer { hls(cors = true) }.analyze("https://cdn.x/play?id=1", StreamType.UNKNOWN)
        assertEquals(StreamType.HLS, a.type)
        val live = analyzer { hls(cors = true, body = "#EXTM3U\n#EXTINF:4,\na.ts\n#EXTINF:4,\nb.ts\n") }.analyze("https://cdn.x/l.m3u8", StreamType.HLS)
        assertEquals(true, live.isLive); assertNull(live.durationMs)
        val vod = analyzer { hls(cors = true, body = "#EXTM3U\n#EXTINF:4,\na.ts\n#EXT-X-ENDLIST\n") }.analyze("https://cdn.x/l.m3u8", StreamType.HLS)
        assertEquals(false, vod.isLive); assertEquals(4000L, vod.durationMs)
    }

    @Test fun `hevc only, mkv and cleartext are flagged but still attempted`() = runTest {
        val hevc = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1,CODECS=\"hvc1.2.4.L120\"\na.m3u8\n"
        assertTrue(CompatIssue.HEVC_ONLY in analyzer { hls(true, hevc) }.analyze("https://cdn.x/m.m3u8", StreamType.HLS).issues)
        val mkv = analyzer { ProbeResponse(206, mapOf("content-type" to "video/x-matroska")) }.analyze("http://cdn.x/a.mkv", StreamType.UNKNOWN)
        assertEquals(CompatVerdict.DIRECT, mkv.verdict)
        assertTrue(CompatIssue.RISKY_CONTAINER in mkv.issues); assertTrue(CompatIssue.CLEARTEXT_HTTP in mkv.issues)
    }

    @Test fun `a fresh good verdict is reused, bad and old ones are not`() = runTest {
        var now = 0L; var status = 206
        val a = StreamCompatibilityAnalyzer({ now }) { _, h, _ -> calls += h; ProbeResponse(status, mapOf("content-type" to "video/mp4")) }
        a.analyze("https://cdn.x/a.mp4", StreamType.MP4); a.analyzeRecent("https://cdn.x/a.mp4", StreamType.MP4)
        assertEquals(1, calls.size)
        now = 61_000; a.analyzeRecent("https://cdn.x/a.mp4", StreamType.MP4); assertEquals(2, calls.size)
        status = 403; assertFalse(a.analyze("https://cdn.x/a.mp4", StreamType.MP4).castable)
        a.analyzeRecent("https://cdn.x/a.mp4", StreamType.MP4); assertEquals(4, calls.size)
    }

    @Test fun `header whitelist`() {
        val kept = StreamCompatibilityAnalyzer.allowedPageHeaders(mapOf("referer" to "r", "Origin" to "o", "User-Agent" to "u", "Cookie" to "c", "Authorization" to "a", "X-Token" to "t", "Accept" to "*/*"))
        assertEquals(setOf("referer", "Origin", "User-Agent"), kept.keys)
    }
}
