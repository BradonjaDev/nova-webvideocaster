package dev.bradonja.novacast.server

import dev.bradonja.novacast.core.UrlUtils
import dev.bradonja.novacast.core.readAtMost
import dev.bradonja.novacast.detect.StreamCompatibilityAnalyzer
import java.io.BufferedInputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Fetches an upstream URL for the relay. Implemented with OkHttp in the app, faked in tests. */
fun interface UpstreamFetcher {
    fun fetch(url: String, headers: Map<String, String>): UpstreamResponse
}

class UpstreamResponse(
    val status: Int,
    /** Lower-case header names. */
    val headers: Map<String, String>,
    val body: InputStream,
    private val onClose: () -> Unit = {},
) : AutoCloseable {
    override fun close() {
        runCatching { body.close() }
        runCatching(onClose)
    }
}

/**
 * A deliberately small HTTP server that exists for one purpose: let the connected TV fetch a
 * local file, a converted subtitle, or a stream relayed through the phone.
 *
 * Safety properties:
 *  - binds to one interface address (the Wi-Fi address), never to all interfaces;
 *  - every resource lives behind an unguessable 128-bit token and vanishes on [stop];
 *  - optionally answers only the IP address of the connected Cast device;
 *  - GET / HEAD / OPTIONS only, no directory listing, no path traversal (paths are never files);
 *  - the relay forwards Range plus the page's Referer/Origin/User-Agent — never cookies or
 *    authorization — and refuses private-network targets.
 */
class LocalMediaServer(private val fetcher: UpstreamFetcher? = null) {

    sealed interface Resource
    class FileResource(val mimeType: String, val length: Long, val open: (offset: Long) -> InputStream) : Resource
    class TextResource(val mimeType: String, val text: String) : Resource
    class RelaySession(val headers: Map<String, String>) : Resource

    private val resources = ConcurrentHashMap<String, Resource>()
    private val random = SecureRandom()
    private var serverSocket: ServerSocket? = null
    private var executor: ExecutorService? = null
    @Volatile private var allowedClient: InetAddress? = null
    @Volatile private var baseUrl: String? = null

    /** Requests refused because they came from a device other than the connected TV. */
    val rejectedClients = AtomicInteger(0)
    val servedRequests = AtomicInteger(0)

    val isRunning: Boolean get() = serverSocket?.isClosed == false
    val port: Int get() = serverSocket?.localPort ?: -1

    @Synchronized
    fun start(bindAddress: InetAddress, allowedClient: InetAddress? = null): String {
        this.allowedClient = allowedClient
        baseUrl?.takeIf { isRunning }?.let { return it }
        val socket = ServerSocket()
        socket.reuseAddress = true
        socket.bind(InetSocketAddress(bindAddress, 0), 16)
        serverSocket = socket
        val pool = ThreadPoolExecutor(0, MAX_CONNECTIONS, 30, TimeUnit.SECONDS, SynchronousQueue()) { r ->
            Thread(r, "nova-media-server").apply { isDaemon = true }
        }
        executor = pool
        val host = bindAddress.hostAddress.orEmpty().let { if (it.contains(':')) "[$it]" else it }
        val url = "http://$host:${socket.localPort}"
        baseUrl = url
        Thread({ acceptLoop(socket, pool) }, "nova-media-accept").apply { isDaemon = true }.start()
        return url
    }

    fun setAllowedClient(address: InetAddress?) { allowedClient = address }

    /** Stops listening and forgets every token. Safe to call repeatedly. */
    @Synchronized
    fun stop() {
        runCatching { serverSocket?.close() }
        serverSocket = null
        executor?.shutdownNow()
        executor = null
        resources.clear()
        baseUrl = null
    }

    /** Registers [resource] and returns its URL. [fileName] only makes the URL readable for the receiver. */
    fun register(resource: Resource, fileName: String = "media"): String {
        val base = checkNotNull(baseUrl) { "server not started" }
        val token = newToken()
        resources[token] = resource
        return "$base/m/$token/${fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")}"
    }

    /** Opens a relay session for [targetUrl] and returns the URL the TV should load. */
    fun relay(targetUrl: String, pageHeaders: Map<String, String>): String? {
        val base = checkNotNull(baseUrl) { "server not started" }
        if (fetcher == null || !UrlUtils.isHttpUrl(targetUrl)) return null
        val token = newToken()
        resources[token] = RelaySession(StreamCompatibilityAnalyzer.allowedPageHeaders(pageHeaders))
        return ProxyUrlMapper(base, token).toProxy(targetUrl)
    }

    fun clearResources() = resources.clear()

    private fun newToken(): String = ByteArray(16).also(random::nextBytes).joinToString("") { "%02x".format(it) }

    private fun acceptLoop(socket: ServerSocket, pool: ExecutorService) {
        while (!socket.isClosed) {
            val client = try { socket.accept() } catch (_: Exception) { break }
            try {
                pool.execute { client.use(::handle) }
            } catch (_: Exception) {
                runCatching { client.close() } // pool saturated or shut down
            }
        }
    }

    private fun handle(socket: Socket) {
        try {
            socket.soTimeout = SOCKET_TIMEOUT_MS
            val out = socket.getOutputStream()
            val allowed = allowedClient
            if (allowed != null && socket.inetAddress != allowed && !socket.inetAddress.isLoopbackAddress) {
                rejectedClients.incrementAndGet()
                return respond(out, 403, "Forbidden")
            }
            val request = readRequest(BufferedInputStream(socket.getInputStream())) ?: return respond(out, 400, "Bad Request")
            servedRequests.incrementAndGet()
            when (request.method) {
                "OPTIONS" -> writeHead(out, 204, "No Content", cors() + ("Content-Length" to "0"))
                "GET", "HEAD" -> route(request, out)
                else -> respond(out, 405, "Method Not Allowed")
            }
            out.flush()
        } catch (_: SocketException) {
            // The receiver closes connections whenever it seeks; that is normal.
        } catch (_: Exception) {
        }
    }

    private class Request(val method: String, val target: String, val headers: Map<String, String>)

    private fun readRequest(input: InputStream): Request? {
        val head = StringBuilder()
        var matched = 0
        while (matched < 4) {
            val b = input.read()
            if (b < 0) return null
            head.append(b.toChar())
            if (head.length > MAX_HEADER_BYTES) return null
            matched = if (b == TERMINATOR[matched].code) matched + 1 else if (b == '\r'.code) 1 else 0
        }
        val lines = head.toString().split("\r\n").filter { it.isNotEmpty() }
        val parts = lines.firstOrNull()?.split(' ') ?: return null
        if (parts.size < 3 || !parts[1].startsWith("/")) return null
        val headers = lines.drop(1).mapNotNull { l -> l.indexOf(':').takeIf { it > 0 }?.let { l.substring(0, it).trim().lowercase() to l.substring(it + 1).trim() } }.toMap()
        return Request(parts[0].uppercase(), parts[1], headers)
    }

    private fun route(request: Request, out: OutputStream) {
        val head = request.method == "HEAD"
        val target = request.target
        when {
            target.startsWith("/m/") -> {
                val token = target.removePrefix("/m/").substringBefore('/').substringBefore('?')
                when (val resource = resources[token]) {
                    is FileResource -> serveFile(resource, request, out, head)
                    is TextResource -> {
                        val bytes = resource.text.toByteArray(Charsets.UTF_8)
                        writeHead(out, 200, "OK", cors() + mapOf("Content-Type" to resource.mimeType, "Content-Length" to bytes.size.toString(), "Cache-Control" to "no-store"))
                        if (!head) out.write(bytes)
                    }
                    else -> respond(out, 404, "Not Found")
                }
            }
            target.startsWith("/p/") -> {
                val (token, upstream) = ProxyUrlMapper.fromProxyPath(target) ?: return respond(out, 404, "Not Found")
                val session = resources[token] as? RelaySession ?: return respond(out, 404, "Not Found")
                relay(session, token, upstream, request, out, head)
            }
            else -> respond(out, 404, "Not Found")
        }
    }

    private fun serveFile(file: FileResource, request: Request, out: OutputStream, head: Boolean) {
        val base = cors() + mapOf("Content-Type" to file.mimeType, "Cache-Control" to "no-store")
        if (file.length <= 0) {
            // Unknown length: stream until the source ends; seeking is not possible then.
            writeHead(out, 200, "OK", base)
            if (!head) file.open(0).use { it.copyTo(out, BUFFER) }
            return
        }
        val range = ByteRange.parse(request.headers["range"], file.length)
        if (range != null && !range.satisfiable) {
            return writeHead(out, 416, "Range Not Satisfiable", base + mapOf("Content-Range" to "bytes */${file.length}", "Content-Length" to "0"))
        }
        val start = range?.start ?: 0
        val length = range?.length ?: file.length
        val headers = base + mapOf("Accept-Ranges" to "bytes", "Content-Length" to length.toString()) +
            (range?.let { mapOf("Content-Range" to "bytes ${it.start}-${it.endInclusive}/${it.total}") } ?: emptyMap())
        writeHead(out, if (range != null) 206 else 200, if (range != null) "Partial Content" else "OK", headers)
        if (head) return
        file.open(start).use { input ->
            var remaining = length
            val buffer = ByteArray(BUFFER)
            while (remaining > 0) {
                val n = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                if (n < 0) break
                out.write(buffer, 0, n)
                remaining -= n
            }
        }
    }

    private fun relay(session: RelaySession, token: String, upstream: String, request: Request, out: OutputStream, head: Boolean) {
        val fetch = fetcher ?: return respond(out, 501, "Not Implemented")
        if (UrlUtils.isPrivateHost(UrlUtils.parse(upstream)?.host)) return respond(out, 403, "Forbidden")
        val headers = session.headers + (request.headers["range"]?.let { mapOf("Range" to it) } ?: emptyMap())
        val response = try { fetch.fetch(upstream, headers) } catch (_: Exception) { return respond(out, 502, "Bad Gateway") }
        response.use { r ->
            val type = r.headers["content-type"].orEmpty()
            val lowerType = type.lowercase()
            val path = UrlUtils.pathOf(upstream)
            val isHls = "mpegurl" in lowerType || path.endsWith(".m3u8")
            val isDash = "dash+xml" in lowerType || path.endsWith(".mpd")
            val out0 = cors() + mapOf("Cache-Control" to "no-store")
            if (r.status in 200..299 && (isHls || isDash)) {
                val text = r.body.readAtMost(MAX_MANIFEST_BYTES).toString(Charsets.UTF_8)
                val mapper = ProxyUrlMapper(checkNotNull(baseUrl), token)
                val rewritten = (if (isHls) mapper.rewriteHls(text, upstream) else mapper.rewriteDash(text)).toByteArray(Charsets.UTF_8)
                val contentType = type.ifBlank { if (isHls) "application/x-mpegURL" else "application/dash+xml" }
                writeHead(out, 200, "OK", out0 + mapOf("Content-Type" to contentType, "Content-Length" to rewritten.size.toString()))
                if (!head) out.write(rewritten)
                return
            }
            val passthrough = listOf("content-type", "content-length", "content-range", "accept-ranges", "last-modified", "etag")
                .mapNotNull { name -> r.headers[name]?.let { canonical(name) to it } }.toMap()
            writeHead(out, r.status, reason(r.status), out0 + passthrough)
            if (!head) r.body.copyTo(out, BUFFER)
        }
    }

    private fun cors() = mapOf(
        "Access-Control-Allow-Origin" to "*",
        "Access-Control-Allow-Methods" to "GET, HEAD, OPTIONS",
        "Access-Control-Allow-Headers" to "Range, Content-Type, Accept-Encoding",
        "Access-Control-Expose-Headers" to "Content-Length, Content-Range, Accept-Ranges",
        "Connection" to "close",
    )

    private fun respond(out: OutputStream, status: Int, reason: String) {
        writeHead(out, status, reason, mapOf("Content-Length" to "0", "Connection" to "close"))
        out.flush()
    }

    private fun writeHead(out: OutputStream, status: Int, reason: String, headers: Map<String, String>) {
        val sb = StringBuilder("HTTP/1.1 $status $reason\r\n")
        headers.forEach { (k, v) -> sb.append(k).append(": ").append(v.replace("\r", "").replace("\n", "")).append("\r\n") }
        sb.append("\r\n")
        out.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
    }

    private fun canonical(name: String) = name.split('-').joinToString("-") { it.replaceFirstChar(Char::uppercase) }

    private fun reason(status: Int) = when (status) {
        200 -> "OK"; 206 -> "Partial Content"; 301 -> "Moved Permanently"; 302 -> "Found"; 304 -> "Not Modified"
        400 -> "Bad Request"; 401 -> "Unauthorized"; 403 -> "Forbidden"; 404 -> "Not Found"; 410 -> "Gone"
        416 -> "Range Not Satisfiable"; 500 -> "Internal Server Error"; 502 -> "Bad Gateway"; 503 -> "Service Unavailable"
        else -> "Status"
    }

    private companion object {
        const val MAX_CONNECTIONS = 24
        const val SOCKET_TIMEOUT_MS = 30_000
        const val MAX_HEADER_BYTES = 16 * 1024
        const val MAX_MANIFEST_BYTES = 4 * 1024 * 1024
        const val BUFFER = 64 * 1024
        const val TERMINATOR = "\r\n\r\n"
    }
}
