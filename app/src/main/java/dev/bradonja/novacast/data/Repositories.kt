package dev.bradonja.novacast.data

import androidx.room.withTransaction
import dev.bradonja.novacast.core.CastableMedia
import dev.bradonja.novacast.core.StreamType
import dev.bradonja.novacast.core.UrlUtils
import dev.bradonja.novacast.data.db.BookmarkEntity
import dev.bradonja.novacast.data.db.BookmarkFolderEntity
import dev.bradonja.novacast.data.db.BrowserHistoryEntity
import dev.bradonja.novacast.data.db.NovaDatabase
import dev.bradonja.novacast.data.db.PlaylistEntity
import dev.bradonja.novacast.data.db.PlaylistItemEntity
import dev.bradonja.novacast.data.db.PlaylistWithCount
import dev.bradonja.novacast.data.db.SiteVisits
import dev.bradonja.novacast.data.db.WatchHistoryEntity
import dev.bradonja.novacast.detect.MediaUrlClassifier
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.Json

private val headerJson = Json { ignoreUnknownKeys = true }

internal fun Map<String, String>.toHeadersJson(): String? = takeIf { it.isNotEmpty() }?.let { headerJson.encodeToString(it) }
internal fun String?.toHeaders(): Map<String, String> =
    this?.let { runCatching { headerJson.decodeFromString<Map<String, String>>(it) }.getOrNull() }.orEmpty()

fun PlaylistItemEntity.toMedia(): CastableMedia? {
    val url = mediaUrl?.takeIf(UrlUtils::isHttpUrl) ?: return null
    return CastableMedia(
        id = "pl$playlistId-$id", url = url, title = title,
        type = runCatching { StreamType.valueOf(streamType) }.getOrDefault(StreamType.UNKNOWN),
        mimeType = mimeType, pageUrl = pageUrl, artworkUrl = artworkUrl, durationMs = durationMs,
        requestHeaders = headersJson.toHeaders(), playlistId = playlistId, playlistItemId = id,
    )
}

fun WatchHistoryEntity.toMedia(): CastableMedia = CastableMedia(
    id = "h$id", url = mediaUrl, title = title,
    type = runCatching { StreamType.valueOf(streamType) }.getOrDefault(StreamType.UNKNOWN),
    mimeType = mimeType, pageUrl = pageUrl, pageTitle = pageTitle, artworkUrl = artworkUrl, durationMs = durationMs,
    isLive = isLive, requestHeaders = headersJson.toHeaders(), playlistId = playlistId, playlistItemId = playlistItemId, isLocalFile = isLocalFile,
)

class BookmarkRepository(private val db: NovaDatabase, private val clock: () -> Long = System::currentTimeMillis) {
    private val dao = db.bookmarks()

    fun observeAll(): Flow<List<BookmarkEntity>> = dao.observeAll()
    fun observeFolders(): Flow<List<BookmarkFolderEntity>> = dao.observeFolders()
    fun observe(url: String): Flow<BookmarkEntity?> = dao.observeByUrl(normalize(url))
    fun search(query: String): Flow<List<BookmarkEntity>> = dao.search(query.trim())
    fun recentlyVisited(limit: Int = 8): Flow<List<BookmarkEntity>> = dao.recentlyVisited(limit)
    fun mostVisited(limit: Int = 8): Flow<List<BookmarkEntity>> = dao.mostVisited(limit)

    suspend fun isBookmarked(url: String): Boolean = dao.byUrl(normalize(url)) != null

    /** Adds the page, or returns the existing bookmark. Null for anything that is not a web URL. */
    suspend fun add(url: String, title: String?, folderId: Long? = null): BookmarkEntity? {
        if (!UrlUtils.isHttpUrl(url)) return null
        val key = normalize(url)
        dao.byUrl(key)?.let { return it }
        val entity = BookmarkEntity(
            url = key, title = title?.trim()?.takeIf { it.isNotEmpty() } ?: UrlUtils.displayHost(key),
            folderId = folderId, position = dao.nextPosition(), createdAt = clock(),
        )
        return entity.copy(id = dao.insert(entity))
    }

    /** Returns true when the page is a favourite afterwards. */
    suspend fun toggle(url: String, title: String?): Boolean {
        val key = normalize(url)
        return if (dao.byUrl(key) != null) { dao.deleteByUrl(key); false } else add(url, title) != null
    }

    suspend fun update(bookmark: BookmarkEntity) {
        if (!UrlUtils.isHttpUrl(bookmark.url)) return
        dao.update(bookmark.copy(url = normalize(bookmark.url), title = bookmark.title.trim().ifEmpty { UrlUtils.displayHost(bookmark.url) }))
    }

    suspend fun delete(id: Long) = dao.delete(id)
    suspend fun recordVisit(url: String) { dao.recordVisit(normalize(url), clock()) }

    suspend fun createFolder(name: String): Long? {
        val clean = name.trim().takeIf { it.isNotEmpty() } ?: return null
        dao.folderByName(clean)?.let { return it.id }
        return dao.insertFolder(BookmarkFolderEntity(name = clean, position = dao.folders().size))
    }

    suspend fun renameFolder(folder: BookmarkFolderEntity, name: String) {
        name.trim().takeIf { it.isNotEmpty() }?.let { dao.updateFolder(folder.copy(name = it)) }
    }

    /** Deleting a folder keeps its bookmarks; they move to the top level. */
    suspend fun deleteFolder(id: Long) = dao.deleteFolder(id)

    private fun normalize(url: String): String = UrlUtils.stripFragment(url.trim())
}

sealed interface M3uImportResult {
    data class Imported(val playlistId: Long, val count: Int, val skipped: Int) : M3uImportResult
    data object IsHlsManifest : M3uImportResult
    data object Empty : M3uImportResult
}

class PlaylistRepository(private val db: NovaDatabase, private val clock: () -> Long = System::currentTimeMillis) {
    private val dao = db.playlists()

    fun observePlaylists(): Flow<List<PlaylistWithCount>> = dao.observeWithCounts()
    fun observe(id: Long): Flow<PlaylistEntity?> = dao.observe(id)
    fun observeItems(playlistId: Long): Flow<List<PlaylistItemEntity>> = dao.observeItems(playlistId)
    suspend fun items(playlistId: Long): List<PlaylistItemEntity> = dao.items(playlistId)
    suspend fun get(id: Long): PlaylistEntity? = dao.byId(id)

    suspend fun create(name: String, description: String = ""): Long {
        val now = clock()
        return dao.insert(PlaylistEntity(name = name.trim().ifEmpty { "Neue Playlist" }, description = description.trim(), createdAt = now, updatedAt = now))
    }

    suspend fun updateDetails(id: Long, name: String, description: String) {
        val playlist = dao.byId(id) ?: return
        dao.update(playlist.copy(name = name.trim().ifEmpty { playlist.name }, description = description.trim(), updatedAt = clock()))
    }

    suspend fun delete(id: Long) = dao.delete(id)

    suspend fun duplicate(id: Long): Long? = db.withTransaction {
        val source = dao.byId(id) ?: return@withTransaction null
        val now = clock()
        val copyId = dao.insert(PlaylistEntity(name = "${source.name} (Kopie)", description = source.description, createdAt = now, updatedAt = now))
        dao.insertItems(dao.items(id).map { it.copy(id = 0, playlistId = copyId, addedAt = now) })
        copyId
    }

    /** Stores a detected or known stream. The page URL is kept alongside the media URL. */
    suspend fun addMedia(playlistId: Long, media: CastableMedia): Long? {
        if (!UrlUtils.isHttpUrl(media.url)) return null
        return insert(
            PlaylistItemEntity(
                playlistId = playlistId, title = media.title, mediaUrl = media.url, pageUrl = media.pageUrl?.takeIf(UrlUtils::isHttpUrl),
                streamType = media.type.name, mimeType = media.mimeType, artworkUrl = media.artworkUrl, durationMs = media.durationMs,
                headersJson = media.requestHeaders.toHeadersJson(),
            ),
        )
    }

    /** Adds a URL typed by the user: a media link becomes a media entry, anything else a web page source. */
    suspend fun addUrl(playlistId: Long, url: String, title: String? = null): Long? {
        val clean = url.trim()
        if (!UrlUtils.isHttpUrl(clean)) return null
        val c = MediaUrlClassifier.classify(clean)
        val isMedia = c.kind == MediaUrlClassifier.Kind.MEDIA
        val name = title?.trim()?.takeIf { it.isNotEmpty() } ?: UrlUtils.fileTitle(clean) ?: UrlUtils.displayHost(clean)
        return insert(
            PlaylistItemEntity(
                playlistId = playlistId, title = name, mediaUrl = clean.takeIf { isMedia }, pageUrl = clean.takeIf { !isMedia },
                streamType = c.type.name, mimeType = c.mimeType,
            ),
        )
    }

    private suspend fun insert(item: PlaylistItemEntity): Long = db.withTransaction {
        val now = clock()
        val id = dao.insertItem(item.copy(position = dao.nextPosition(item.playlistId), addedAt = now))
        dao.touch(item.playlistId, now)
        id
    }

    suspend fun updateItem(item: PlaylistItemEntity) {
        dao.updateItem(item.copy(title = item.title.trim().ifEmpty { "Ohne Titel" }))
        dao.touch(item.playlistId, clock())
    }

    suspend fun deleteItem(item: PlaylistItemEntity) = db.withTransaction {
        dao.deleteItem(item.id)
        dao.reorder(dao.items(item.playlistId))
        dao.touch(item.playlistId, clock())
    }

    suspend fun moveItem(playlistId: Long, from: Int, to: Int) = db.withTransaction {
        val items = dao.items(playlistId).toMutableList()
        if (from !in items.indices || to !in items.indices || from == to) return@withTransaction
        items.add(to, items.removeAt(from))
        dao.reorder(items)
        dao.touch(playlistId, clock())
    }

    suspend fun markPlayed(playlistId: Long, itemId: Long?) = dao.markPlayed(playlistId, itemId, clock())

    /** Imports an M3U list. HLS manifests are refused: they describe one stream, not a list of videos. */
    suspend fun importM3u(text: String, fallbackName: String): M3uImportResult = when (val parsed = M3uParser.parse(text)) {
        M3uResult.HlsManifest -> M3uImportResult.IsHlsManifest
        M3uResult.NotM3u -> M3uImportResult.Empty
        is M3uResult.Playlist -> if (parsed.entries.isEmpty()) M3uImportResult.Empty else db.withTransaction {
            val now = clock()
            val id = dao.insert(PlaylistEntity(name = parsed.name ?: fallbackName.trim().ifEmpty { "Importierte Playlist" }, createdAt = now, updatedAt = now))
            dao.insertItems(
                parsed.entries.mapIndexed { index, e ->
                    val c = MediaUrlClassifier.classify(e.url)
                    PlaylistItemEntity(
                        playlistId = id, position = index, title = e.title ?: UrlUtils.fileTitle(e.url) ?: UrlUtils.displayHost(e.url),
                        mediaUrl = e.url, streamType = c.type.name, mimeType = c.mimeType, artworkUrl = e.logoUrl,
                        durationMs = e.durationSec?.times(1000), addedAt = now,
                    )
                },
            )
            M3uImportResult.Imported(id, parsed.entries.size, parsed.skipped)
        }
    }

    /** Exports media entries as M3U. Web page sources are not media and are left out. */
    suspend fun exportM3u(playlistId: Long): String? {
        val playlist = dao.byId(playlistId) ?: return null
        val entries = dao.items(playlistId).filter { !it.isWebPage }.map { M3uEntry(it.title, it.mediaUrl!!, it.durationMs?.div(1000), it.artworkUrl) }
        return M3uParser.write(playlist.name, entries)
    }
}

class PlaybackHistoryRepository(private val db: NovaDatabase, private val clock: () -> Long = System::currentTimeMillis) {
    private val dao = db.watchHistory()

    fun observeRecent(limit: Int = 200): Flow<List<WatchHistoryEntity>> = dao.observeRecent(limit)
    fun observeContinueWatching(limit: Int = 12): Flow<List<WatchHistoryEntity>> = dao.observeContinue(limit)
    suspend fun get(key: String): WatchHistoryEntity? = dao.byKey(key)
    suspend fun byId(id: Long): WatchHistoryEntity? = dao.byId(id)

    /** Records that [media] was started. An existing entry keeps its position until the TV reports a new one. */
    suspend fun recordStart(media: CastableMedia, deviceName: String?): WatchHistoryEntity {
        val existing = dao.byKey(media.historyKey)
        val entity = (existing ?: WatchHistoryEntity(historyKey = media.historyKey, title = media.title, mediaUrl = media.url)).copy(
            title = media.title, mediaUrl = media.url, pageUrl = media.pageUrl, pageTitle = media.pageTitle,
            artworkUrl = media.artworkUrl ?: existing?.artworkUrl, streamType = media.type.name, mimeType = media.mimeType,
            durationMs = media.durationMs ?: existing?.durationMs, lastPlayedAt = clock(), completed = false,
            playlistId = media.playlistId, playlistItemId = media.playlistItemId, deviceName = deviceName,
            isLocalFile = media.isLocalFile, isLive = media.isLive, headersJson = media.requestHeaders.toHeadersJson(),
        )
        return entity.copy(id = dao.upsert(entity))
    }

    /** Stores what the receiver reported. A null position is stored as "unknown", never as a guess. */
    suspend fun updateProgress(key: String, positionMs: Long?, durationMs: Long?) {
        dao.updateProgress(key, positionMs, durationMs, isComplete(positionMs, durationMs), clock())
    }

    suspend fun markCompleted(key: String) = dao.markCompleted(key)
    suspend fun setCompleted(id: Long, completed: Boolean) = dao.setCompleted(id, completed)
    suspend fun delete(id: Long) = dao.delete(id)
    suspend fun clear() = dao.clear()

    companion object {
        const val COMPLETE_FRACTION = 0.95

        /** Positions this close to the start are not worth resuming from. */
        const val RESUME_MIN_MS = 20_000L

        fun isComplete(positionMs: Long?, durationMs: Long?): Boolean =
            positionMs != null && durationMs != null && durationMs > 0 && positionMs >= durationMs * COMPLETE_FRACTION

        /** Where to continue, or null when starting from the beginning is right. */
        fun resumePosition(entry: WatchHistoryEntity?): Long? {
            val position = entry?.positionMs ?: return null
            if (entry.completed || entry.isLive || position < RESUME_MIN_MS) return null
            if (isComplete(position, entry.durationMs)) return null
            return position
        }
    }
}

class BrowserHistoryRepository(private val db: NovaDatabase, private val clock: () -> Long = System::currentTimeMillis) {
    private val dao = db.browserHistory()

    fun observeRecent(limit: Int = 300): Flow<List<BrowserHistoryEntity>> = dao.observeRecent(limit)
    fun search(query: String, limit: Int = 100): Flow<List<BrowserHistoryEntity>> = dao.search(query.trim(), limit)
    fun mostVisited(limit: Int = 8): Flow<List<SiteVisits>> = dao.mostVisited(limit)

    /** Latest pages, each listed once. */
    fun recentPages(limit: Int = 3): Flow<List<SiteVisits>> = dao.recentPages(limit)

    /** Reloads and redirects to the same URL within a short time count as one visit. */
    suspend fun record(url: String, title: String?) {
        if (!UrlUtils.isHttpUrl(url)) return
        val now = clock()
        val name = title?.trim()?.takeIf { it.isNotEmpty() } ?: UrlUtils.displayHost(url)
        val latest = dao.latest()
        if (latest != null && latest.url == url && now - latest.visitedAt < DUPLICATE_WINDOW_MS) {
            dao.update(latest.copy(title = name, visitedAt = now))
        } else {
            dao.insert(BrowserHistoryEntity(url = url, title = name, visitedAt = now))
            dao.trim(MAX_ENTRIES)
        }
    }

    suspend fun delete(entry: BrowserHistoryEntity) = dao.delete(entry)
    suspend fun clear() = dao.clear()

    private companion object {
        const val DUPLICATE_WINDOW_MS = 30_000L
        const val MAX_ENTRIES = 2000
    }
}
