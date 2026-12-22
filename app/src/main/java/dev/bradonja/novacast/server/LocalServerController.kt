package dev.bradonja.novacast.server

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.provider.OpenableColumns
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetAddress

/**
 * Android side of [LocalMediaServer]: finds the Wi-Fi address, turns content URIs into servable
 * resources and keeps a foreground service alive for exactly as long as the server runs.
 */
class LocalServerController(context: Context, httpClient: OkHttpClient) {
    private val appContext = context.applicationContext
    private val relayClient = httpClient.newBuilder().followRedirects(true).build()

    val server = LocalMediaServer { url, headers ->
        val request = Request.Builder().url(url).apply { headers.forEach { (k, v) -> header(k, v) } }.build()
        val response = relayClient.newCall(request).execute()
        UpstreamResponse(
            status = response.code,
            headers = response.headers.toMultimap().mapKeys { it.key.lowercase() }.mapValues { it.value.last() },
            body = response.body.byteStream(),
            onClose = response::close,
        )
    }

    val isRunning: Boolean get() = server.isRunning

    /** Starts the server on the Wi-Fi interface. Returns false when the phone is not on a local network. */
    fun ensureStarted(allowedClient: InetAddress?): Boolean {
        if (server.isRunning) {
            server.setAllowedClient(allowedClient)
            return true
        }
        val address = localAddress() ?: return false
        try {
            server.start(address, allowedClient)
        } catch (_: Exception) {
            server.stop()
            return false
        }
        // Android 12+ refuses this while the app is in the background (e.g. the queue advancing with
        // the screen off). The server still works then, only without protection against being killed.
        runCatching { LocalServerService.start(appContext) }
        return true
    }

    fun stop() {
        if (!server.isRunning) return
        server.stop()
        LocalServerService.stop(appContext)
    }

    fun relay(url: String, headers: Map<String, String>): String? = runCatching { server.relay(url, headers) }.getOrNull()

    fun serveText(text: String, mimeType: String, name: String): String? =
        runCatching { server.register(LocalMediaServer.TextResource(mimeType, text), name) }.getOrNull()

    /** Serves a document the user picked. Reads go through the ContentResolver; no file path is exposed. */
    fun serveContent(uri: Uri, mimeType: String?): String? = runCatching {
        val resolver = appContext.contentResolver
        var name = "media"
        var size = -1L
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                c.getString(0)?.let { name = it }
                if (!c.isNull(1)) size = c.getLong(1)
            }
        }
        if (size <= 0) size = resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
        val type = mimeType ?: resolver.getType(uri) ?: "video/mp4"
        server.register(
            LocalMediaServer.FileResource(type, size) { offset ->
                val stream: InputStream = resolver.openInputStream(uri) ?: throw java.io.FileNotFoundException(uri.toString())
                var skipped = 0L
                while (skipped < offset) {
                    val n = stream.skip(offset - skipped)
                    if (n <= 0) break
                    skipped += n
                }
                stream
            },
            name,
        )
    }.getOrNull()

    /** IPv4 address on Wi-Fi or Ethernet. Mobile data is never used to serve media. */
    private fun localAddress(): InetAddress? {
        val cm = appContext.getSystemService(ConnectivityManager::class.java) ?: return null
        val network = cm.activeNetwork ?: return null
        val caps = cm.getNetworkCapabilities(network) ?: return null
        if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return null
        return cm.getLinkProperties(network)?.linkAddresses?.map { it.address }
            ?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress && !it.isLinkLocalAddress }
    }
}
