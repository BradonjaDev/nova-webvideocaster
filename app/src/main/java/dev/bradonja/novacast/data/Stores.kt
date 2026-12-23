package dev.bradonja.novacast.data

import android.content.Context
import android.graphics.Bitmap
import dev.bradonja.novacast.core.UrlUtils
import dev.bradonja.novacast.playback.QueueState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** Keeps the playback queue across app restarts as a small JSON file. */
class QueueStore(private val file: File) {
    constructor(context: Context) : this(File(context.filesDir, "queue.json"))

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun load(): QueueState = withContext(Dispatchers.IO) {
        runCatching { json.decodeFromString<QueueState>(file.readText()) }.getOrDefault(QueueState())
    }

    suspend fun save(state: QueueState) = withContext(Dispatchers.IO) {
        runCatching {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(json.encodeToString(QueueState.serializer(), state))
            if (!tmp.renameTo(file)) { file.writeText(tmp.readText()); tmp.delete() }
        }
        Unit
    }
}

/** Site icons as the browser received them, one small PNG per host. */
class FaviconStore(context: Context) {
    private val dir = File(context.filesDir, "favicons").apply { mkdirs() }

    fun fileFor(url: String?): File? = UrlUtils.host(url)?.let { File(dir, it.replace(Regex("[^a-z0-9.-]"), "_") + ".png") }

    /** Known paths per host ("" = no icon), because lists ask for them while drawing. */
    private val known = ConcurrentHashMap<String, String>()

    /** Path to the stored icon, or null when the site has not been visited yet. */
    fun pathFor(url: String?): String? {
        val host = UrlUtils.host(url) ?: return null
        return known.getOrPut(host) { fileFor(url)?.takeIf { it.exists() && it.length() > 0 }?.absolutePath.orEmpty() }.ifEmpty { null }
    }

    suspend fun save(url: String?, icon: Bitmap) = withContext(Dispatchers.IO) {
        val file = fileFor(url) ?: return@withContext
        if (file.exists() && System.currentTimeMillis() - file.lastModified() < REFRESH_MS) return@withContext
        runCatching {
            val scaled = if (icon.width > MAX_PX) Bitmap.createScaledBitmap(icon, MAX_PX, MAX_PX, true) else icon
            file.outputStream().use { scaled.compress(Bitmap.CompressFormat.PNG, 100, it) }
            UrlUtils.host(url)?.let { known[it] = file.absolutePath }
        }
    }

    private companion object {
        const val MAX_PX = 96
        const val REFRESH_MS = 7L * 24 * 3600 * 1000
    }
}
