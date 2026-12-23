package dev.bradonja.novacast.detect

import dev.bradonja.novacast.core.StreamType
import dev.bradonja.novacast.core.TestStreams
import dev.bradonja.novacast.core.readAtMost
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** The analyzer against a real HTTP server, through the real OkHttp probe. */
class HttpIntegrationTest {
    private val web = MockWebServer()
    private val analyzer = StreamCompatibilityAnalyzer(probe = OkHttpProbe(OkHttpClient()))
    private val manifest = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1,RESOLUTION=1920x1080\nhd.m3u8\n"

    @Before fun setUp() {
        web.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.url.encodedPath) {
                "/open.m3u8" -> hls().addHeader("Access-Control-Allow-Origin", "*").build()
                "/nocors.m3u8" -> hls().build()
                "/redirect.m3u8" -> MockResponse.Builder().code(302).addHeader("Location", "/open.m3u8").build()
                "/gated.mp4" -> if (request.headers["Referer"] == "https://site.tld/ep") mp4() else MockResponse(code = 403)
                "/plain.mp4" -> mp4()
                "/gone.mp4" -> MockResponse(code = 410)
                "/login" -> MockResponse.Builder().addHeader("Content-Type", "text/html").body("<html>login</html>").build()
                else -> MockResponse(code = 404)
            }
        }
        web.start()
    }

    @After fun tearDown() = web.close()

    private fun hls() = MockResponse.Builder().addHeader("Content-Type", "application/vnd.apple.mpegurl").body(manifest)
    private fun mp4() = MockResponse.Builder().code(206).addHeader("Content-Type", "video/mp4").body("ab").build()
    private fun analyze(path: String, type: StreamType) = runBlocking {
        analyzer.analyze(web.url(path).toString(), type, mapOf("Referer" to "https://site.tld/ep", "Cookie" to "sid=1"))
    }

    @Test fun `verdicts over real http`() {
        val open = analyze("/open.m3u8", StreamType.HLS)
        assertEquals(CompatVerdict.DIRECT, open.verdict); assertEquals("1080p", open.qualityLabel); assertEquals(true, open.corsOpen)
        assertEquals(CompatVerdict.DIRECT, analyze("/redirect.m3u8", StreamType.HLS).verdict)
        assertEquals(CompatVerdict.NEEDS_PROXY, analyze("/nocors.m3u8", StreamType.HLS).verdict)
        assertEquals(CompatVerdict.NEEDS_PROXY, analyze("/gated.mp4", StreamType.MP4).verdict)
        val plain = analyze("/plain.mp4", StreamType.MP4)
        assertEquals(CompatVerdict.DIRECT, plain.verdict); assertEquals(false, plain.corsOpen)
        assertEquals(CompatVerdict.UNREACHABLE, analyze("/gone.mp4", StreamType.MP4).verdict)
        assertEquals(CompatVerdict.NOT_MEDIA, analyze("/login", StreamType.MP4).verdict)
        repeat(web.requestCount) { assertNull(web.takeRequest().headers["Cookie"]) }
    }

    @Test fun `unreachable server is a network problem, not a crash`() {
        val url = web.url("/open.m3u8").toString()
        web.close()
        val a = runBlocking { analyzer.analyze(url, StreamType.HLS) }
        assertEquals(CompatVerdict.UNREACHABLE, a.verdict); assertTrue(CompatIssue.NETWORK in a.issues)
    }

    /** Opt-in (`NOVA_NETWORK_TESTS=1`): checks that the built-in test streams are still online and castable. */
    @Test fun `built-in test streams are castable`() {
        assumeTrue(System.getenv("NOVA_NETWORK_TESTS") == "1")
        val mp4 = runBlocking { analyzer.analyze(TestStreams.MP4.url, TestStreams.MP4.type) }
        val hls = runBlocking { analyzer.analyze(TestStreams.HLS.url, TestStreams.HLS.type) }
        println("MP4 $mp4\nHLS $hls")
        assertEquals(CompatVerdict.DIRECT, mp4.verdict); assertEquals(StreamType.MP4, mp4.type)
        assertEquals(CompatVerdict.DIRECT, hls.verdict); assertEquals(StreamType.HLS, hls.type); assertTrue(hls.variantUrls.isNotEmpty())
    }

    @Test fun `bounded reads`() {
        assertEquals(5, "hello world".byteInputStream().readAtMost(5).size)
        assertEquals("hi", "hi".byteInputStream().readAtMost(100).decodeToString())
    }
}
