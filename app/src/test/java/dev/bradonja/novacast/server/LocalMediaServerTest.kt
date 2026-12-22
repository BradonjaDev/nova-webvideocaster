package dev.bradonja.novacast.server

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL

class ByteRangeTest {
    @Test fun parsing() {
        assertEquals(ByteRange(0, 99, 1000), ByteRange.parse("bytes=0-99", 1000))
        assertEquals(ByteRange(500, 999, 1000), ByteRange.parse("bytes=500-", 1000))
        assertEquals(ByteRange(900, 999, 1000), ByteRange.parse("bytes=-100", 1000))
        assertEquals(ByteRange(10, 999, 1000), ByteRange.parse("bytes=10-5000", 1000))
        assertEquals(100L, ByteRange.parse("bytes=0-99", 1000)!!.length)
        assertNull(ByteRange.parse(null, 1000)); assertNull(ByteRange.parse("items=0-1", 1000)); assertNull(ByteRange.parse("bytes=a-b", 1000))
        assertNull(ByteRange.parse("bytes=0-1", 0))
        assertFalse(ByteRange.parse("bytes=2000-", 1000)!!.satisfiable)
    }
}

class ProxyUrlMapperTest {
    private val mapper = ProxyUrlMapper("http://192.168.1.5:40000", "tok")

    @Test fun `mapping round trips`() {
        val proxied = mapper.toProxy("https://cdn.x:8443/a/b/master.m3u8?t=1&u=2")!!
        assertEquals("http://192.168.1.5:40000/p/tok/https/cdn.x:8443/a/b/master.m3u8?t=1&u=2", proxied)
        assertEquals("tok" to "https://cdn.x:8443/a/b/master.m3u8?t=1&u=2", ProxyUrlMapper.fromProxyPath(proxied.removePrefix("http://192.168.1.5:40000")))
        assertNull(mapper.toProxy("ftp://x/y")); assertNull(ProxyUrlMapper.fromProxyPath("/p/tok/ftp/x/y")); assertNull(ProxyUrlMapper.fromProxyPath("/m/tok/x"))
    }

    @Test fun `hls rewriting covers segments, keys and absolute urls`() {
        val manifest = "#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"key.bin\"\n#EXT-X-MAP:URI=\"/init.mp4\"\n#EXTINF:4,\nseg1.ts\n#EXTINF:4,\nhttps://other.cdn/seg2.ts\n"
        val out = mapper.rewriteHls(manifest, "https://cdn.x/v/index.m3u8")
        assertTrue("URI=\"http://192.168.1.5:40000/p/tok/https/cdn.x/v/key.bin\"" in out)
        assertTrue("URI=\"http://192.168.1.5:40000/p/tok/https/cdn.x/init.mp4\"" in out)
        assertTrue("\nhttp://192.168.1.5:40000/p/tok/https/cdn.x/v/seg1.ts\n" in out)
        assertTrue("http://192.168.1.5:40000/p/tok/https/other.cdn/seg2.ts" in out)
        assertTrue(out.startsWith("#EXTM3U\n")); assertTrue("#EXTINF:4," in out)
    }

    @Test fun `dash rewriting leaves namespaces alone`() {
        val mpd = """<MPD xmlns="urn:mpeg:dash:schema:mpd:2011" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"><BaseURL>https://cdn.x/v/</BaseURL></MPD>"""
        val out = mapper.rewriteDash(mpd)
        assertTrue("xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\"" in out)
        assertTrue("<BaseURL>http://192.168.1.5:40000/p/tok/https/cdn.x/v/</BaseURL>" in out)
    }
}

class LocalMediaServerTest {
    private val loopback = InetAddress.getLoopbackAddress()
    private val data = ByteArray(1000) { (it % 251).toByte() }
    private val upstreamCalls = mutableListOf<Pair<String, Map<String, String>>>()
    private var upstream: (String, Map<String, String>) -> UpstreamResponse = { _, _ -> UpstreamResponse(404, emptyMap(), ByteArrayInputStream(ByteArray(0))) }
    private val server = LocalMediaServer { url, headers -> upstreamCalls += url to headers; upstream(url, headers) }

    @After fun tearDown() = server.stop()

    private class Reply(val status: Int, val headers: Map<String, String>, val body: ByteArray)

    private fun http(url: String, method: String = "GET", headers: Map<String, String> = emptyMap()): Reply {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = method; c.connectTimeout = 3000; c.readTimeout = 3000
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        val status = c.responseCode
        val body = runCatching { (if (status < 400) c.inputStream else c.errorStream)?.readBytes() }.getOrNull() ?: ByteArray(0)
        return Reply(status, c.headerFields.filterKeys { it != null }.mapKeys { it.key.lowercase() }.mapValues { it.value.first() }, body)
    }

    private fun file() = LocalMediaServer.FileResource("video/mp4", data.size.toLong()) { offset ->
        ByteArrayInputStream(data, offset.toInt(), data.size - offset.toInt())
    }

    @Test fun `serves a file with cors and range support`() {
        server.start(loopback)
        val url = server.register(file(), "mein film.mp4")
        assertTrue(url.endsWith("/mein_film.mp4"))
        val full = http(url)
        assertEquals(200, full.status); assertTrue(full.body.contentEquals(data))
        assertEquals("*", full.headers["access-control-allow-origin"]); assertEquals("bytes", full.headers["accept-ranges"])
        val part = http(url, headers = mapOf("Range" to "bytes=100-199"))
        assertEquals(206, part.status); assertEquals("bytes 100-199/1000", part.headers["content-range"])
        assertTrue(part.body.contentEquals(data.copyOfRange(100, 200)))
        val tail = http(url, headers = mapOf("Range" to "bytes=990-"))
        assertEquals(10, tail.body.size)
        assertEquals(416, http(url, headers = mapOf("Range" to "bytes=5000-")).status)
        val head = http(url, "HEAD"); assertEquals(200, head.status); assertEquals("1000", head.headers["content-length"]); assertEquals(0, head.body.size)
    }

    @Test fun `unknown tokens, paths and methods are refused`() {
        val base = server.start(loopback); server.register(file())
        assertEquals(404, http("$base/m/0000000000000000/x").status)
        assertEquals(404, http("$base/").status)
        assertEquals(404, http("$base/m/../../etc/passwd").status)
        assertEquals(404, http("$base/p/unknown/https/example.com/a.mp4").status)
        assertEquals(405, http("$base/m/x/y", "POST").status)
        assertEquals(204, http("$base/m/x/y", "OPTIONS").status)
    }

    @Test fun `tokens are unguessable and die with the server`() {
        server.start(loopback)
        val a = server.register(file()); val b = server.register(file())
        val tokenA = a.substringAfter("/m/").substringBefore('/')
        assertEquals(32, tokenA.length); assertFalse(a == b)
        assertEquals(200, http(a).status)
        server.stop(); assertFalse(server.isRunning)
        val base = server.start(loopback)
        assertEquals(404, http("$base/m/$tokenA/media").status)
    }

    @Test fun `only the connected tv is answered`() {
        // Loopback stays allowed so the test can reach it; a foreign allowlist must not open it for others.
        server.start(loopback, allowedClient = InetAddress.getByName("192.0.2.77"))
        assertEquals(200, http(server.register(file())).status)
        assertEquals(0, server.rejectedClients.get())
    }

    @Test fun `subtitle text is served as utf8`() {
        server.start(loopback)
        val r = http(server.register(LocalMediaServer.TextResource("text/vtt", "WEBVTT\n\nÄÖÜ"), "sub.vtt"))
        assertEquals("WEBVTT\n\nÄÖÜ", r.body.toString(Charsets.UTF_8)); assertEquals("text/vtt", r.headers["content-type"])
    }

    @Test fun `relay adds the page headers, forwards range and never a cookie`() {
        server.start(loopback)
        upstream = { _, _ -> UpstreamResponse(206, mapOf("content-type" to "video/mp4", "content-range" to "bytes 0-3/10", "content-length" to "4"), ByteArrayInputStream(byteArrayOf(1, 2, 3, 4))) }
        val url = server.relay("https://cdn.example.com/v/a.mp4?t=1", mapOf("Referer" to "https://site.tld/ep", "Cookie" to "sid=1", "Authorization" to "x"))!!
        val r = http(url, headers = mapOf("Range" to "bytes=0-3", "Cookie" to "from-tv=1"))
        assertEquals(206, r.status); assertEquals(4, r.body.size); assertEquals("*", r.headers["access-control-allow-origin"])
        assertEquals("bytes 0-3/10", r.headers["content-range"])
        val (target, sent) = upstreamCalls.single()
        assertEquals("https://cdn.example.com/v/a.mp4?t=1", target)
        assertEquals(mapOf("Referer" to "https://site.tld/ep", "Range" to "bytes=0-3"), sent)
    }

    @Test fun `relayed hls manifests are rewritten so segments come back through the relay`() {
        val base = server.start(loopback)
        upstream = { url, _ ->
            if (url.endsWith(".m3u8")) UpstreamResponse(200, mapOf("content-type" to "application/vnd.apple.mpegurl"), "#EXTM3U\n#EXTINF:4,\nseg1.ts\n#EXT-X-ENDLIST\n".byteInputStream())
            else UpstreamResponse(200, mapOf("content-type" to "video/mp2t"), ByteArrayInputStream(byteArrayOf(7, 7)))
        }
        val url = server.relay("https://cdn.example.com/v/index.m3u8", emptyMap())!!
        val manifest = http(url).body.toString(Charsets.UTF_8)
        val segmentUrl = manifest.lines().first { it.startsWith("http") }
        assertTrue(segmentUrl.startsWith("$base/p/")); assertTrue(segmentUrl.endsWith("/https/cdn.example.com/v/seg1.ts"))
        assertEquals(2, http(segmentUrl).body.size)
        assertEquals("https://cdn.example.com/v/seg1.ts", upstreamCalls.last().first)
    }

    @Test fun `relay refuses the local network and reports upstream failures`() {
        server.start(loopback)
        val url = server.relay("https://cdn.example.com/a.mp4", emptyMap())!!
        val token = url.substringAfter("/p/").substringBefore('/')
        val base = url.substringBefore("/p/")
        assertEquals(403, http("$base/p/$token/http/192.168.1.1/admin").status)
        assertEquals(403, http("$base/p/$token/http/localhost:8080/x").status)
        assertTrue(upstreamCalls.isEmpty())
        upstream = { _, _ -> throw java.io.IOException("down") }
        assertEquals(502, http(url).status)
        assertNull(server.relay("file:///etc/passwd", emptyMap()))
    }
}
