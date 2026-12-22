package dev.bradonja.novacast.detect

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** [HttpProbe] backed by OkHttp. Sends no cookies: the client has no cookie jar. */
class OkHttpProbe(client: OkHttpClient) : HttpProbe {
    private val client = client.newBuilder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .callTimeout(8, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    override suspend fun get(url: String, headers: Map<String, String>, maxBodyBytes: Int): ProbeResponse = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder().url(url).apply { headers.forEach { (k, v) -> header(k, v) } }.build()
            client.newCall(request).execute().use { response ->
                val body = if (maxBodyBytes > 0 && response.isSuccessful) {
                    val source = response.body.source()
                    source.request(maxBodyBytes.toLong())
                    val bytes = source.buffer.snapshot().let { if (it.size > maxBodyBytes) it.substring(0, maxBodyBytes) else it }
                    // Binary answers are not manifests; do not turn megabytes of video into a string.
                    bytes.utf8().takeIf { text -> text.take(512).none { it == '\u0000' } }
                } else null
                ProbeResponse(
                    status = response.code,
                    headers = response.headers.toMultimap().mapKeys { it.key.lowercase() }.mapValues { it.value.last() },
                    body = body,
                )
            }
        } catch (e: Exception) {
            ProbeResponse(0, error = e.javaClass.simpleName)
        }
    }
}
