package dev.bradonja.novacast.data

import androidx.room.withTransaction
import dev.bradonja.novacast.core.UrlUtils
import dev.bradonja.novacast.data.db.BookmarkEntity
import dev.bradonja.novacast.data.db.BookmarkFolderEntity
import dev.bradonja.novacast.data.db.EpisodeEntity
import dev.bradonja.novacast.data.db.NovaDatabase
import dev.bradonja.novacast.data.db.SeasonEntity
import dev.bradonja.novacast.data.db.SeriesEntity
import dev.bradonja.novacast.data.db.PlaylistEntity
import dev.bradonja.novacast.data.db.PlaylistItemEntity
import dev.bradonja.novacast.data.db.WatchHistoryEntity
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class BackupPlaylist(val playlist: PlaylistEntity, val items: List<PlaylistItemEntity>)

@Serializable
data class BackupSeries(val series: SeriesEntity, val episodes: List<EpisodeEntity>, val seasons: List<SeasonEntity>)

@Serializable
data class Backup(
    val app: String = "NovaCast",
    val version: Int = 1,
    val exportedAt: Long = 0,
    val folders: List<BookmarkFolderEntity> = emptyList(),
    val bookmarks: List<BookmarkEntity> = emptyList(),
    val playlists: List<BackupPlaylist> = emptyList(),
    val history: List<WatchHistoryEntity> = emptyList(),
    val settings: Settings? = null,
    val series: List<BackupSeries> = emptyList(),
)

data class RestoreSummary(val bookmarks: Int, val playlists: Int, val history: Int)

/** Local export/import of the user's data as one JSON document. No cloud, no account. */
class BackupManager(private val db: NovaDatabase, private val settings: SettingsRepository, private val clock: () -> Long = System::currentTimeMillis) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }

    suspend fun export(): String {
        val playlists = db.playlists().all().map { BackupPlaylist(it, db.playlists().items(it.id)) }
        return json.encodeToString(
            Backup.serializer(),
            Backup(
                exportedAt = clock(), folders = db.bookmarks().folders(), bookmarks = db.bookmarks().all(),
                playlists = playlists, history = db.watchHistory().all(), settings = settings.settings.first(),
                series = db.series().all().map { BackupSeries(it, db.series().episodes(it.id), db.series().seasons(it.id)) },
            ),
        )
    }

    /**
     * Merges a backup into the current data: existing bookmarks and history entries are kept,
     * playlists are added as new ones. Returns null when [text] is not a NovaCast backup.
     */
    suspend fun restore(text: String): RestoreSummary? {
        val backup = runCatching { json.decodeFromString(Backup.serializer(), text) }.getOrNull() ?: return null
        if (backup.app != "NovaCast" || backup.version > 1) return null
        var bookmarks = 0
        var playlists = 0
        var history = 0
        db.withTransaction {
            val folderIds = HashMap<Long, Long>()
            for (folder in backup.folders) {
                val existing = db.bookmarks().folderByName(folder.name)
                folderIds[folder.id] = existing?.id ?: db.bookmarks().insertFolder(folder.copy(id = 0))
            }
            for (b in backup.bookmarks) {
                if (!UrlUtils.isHttpUrl(b.url) || db.bookmarks().byUrl(b.url) != null) continue
                if (db.bookmarks().insert(b.copy(id = 0, folderId = b.folderId?.let(folderIds::get))) > 0) bookmarks++
            }
            for (p in backup.playlists) {
                val id = db.playlists().insert(p.playlist.copy(id = 0, lastPlayedItemId = null))
                db.playlists().insertItems(
                    p.items.filter { (it.mediaUrl == null || UrlUtils.isHttpUrl(it.mediaUrl)) && (it.pageUrl == null || UrlUtils.isHttpUrl(it.pageUrl)) }
                        .map { it.copy(id = 0, playlistId = id) },
                )
                playlists++
            }
            for (s in backup.series) {
                if (db.series().byKey(s.series.seriesKey) != null) continue
                val id = db.series().insert(s.series.copy(id = 0))
                s.episodes.filter { UrlUtils.isHttpUrl(it.url) }.forEach { db.series().insertEpisode(it.copy(id = 0, seriesId = id)) }
                s.seasons.filter { UrlUtils.isHttpUrl(it.url) }.forEach { db.series().upsertSeason(it.copy(seriesId = id)) }
            }
            for (h in backup.history) {
                if (!h.isLocalFile && !UrlUtils.isHttpUrl(h.mediaUrl)) continue
                if (db.watchHistory().byKey(h.historyKey) != null) continue
                db.watchHistory().upsert(h.copy(id = 0, playlistId = null, playlistItemId = null))
                history++
            }
        }
        backup.settings?.let { restored -> settings.update { restored } }
        return RestoreSummary(bookmarks, playlists, history)
    }
}
