package dev.bradonja.novacast.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Serializable
@Entity(tableName = "bookmark_folders")
data class BookmarkFolderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val position: Int = 0,
)

@Serializable
@Entity(
    tableName = "bookmarks",
    indices = [Index("url", unique = true), Index("folderId")],
    foreignKeys = [ForeignKey(BookmarkFolderEntity::class, ["id"], ["folderId"], onDelete = ForeignKey.SET_NULL)],
)
data class BookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val url: String,
    val title: String,
    val folderId: Long? = null,
    val position: Int = 0,
    val createdAt: Long = 0,
    val lastVisitedAt: Long? = null,
    val visitCount: Int = 0,
    /** Shown in the quick-access row on the home screen. */
    val pinned: Boolean = true,
)

@Serializable
@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val description: String = "",
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
    val lastPlayedAt: Long? = null,
    val lastPlayedItemId: Long? = null,
)

/** A playlist entry is either a media source ([mediaUrl] set) or a web page to open ([mediaUrl] null). */
@Serializable
@Entity(
    tableName = "playlist_items",
    indices = [Index("playlistId", "position")],
    foreignKeys = [ForeignKey(PlaylistEntity::class, ["id"], ["playlistId"], onDelete = ForeignKey.CASCADE)],
)
data class PlaylistItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val playlistId: Long,
    val position: Int = 0,
    val title: String,
    val mediaUrl: String? = null,
    val pageUrl: String? = null,
    val streamType: String = "UNKNOWN",
    val mimeType: String? = null,
    val artworkUrl: String? = null,
    val durationMs: Long? = null,
    val headersJson: String? = null,
    val addedAt: Long = 0,
) {
    val isWebPage: Boolean get() = mediaUrl.isNullOrBlank()
}

@Serializable
@Entity(tableName = "watch_history", indices = [Index("historyKey", unique = true), Index("lastPlayedAt")])
data class WatchHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Page URL when known, else media URL. One row per thing watched. */
    val historyKey: String,
    val title: String,
    val mediaUrl: String,
    val pageUrl: String? = null,
    val pageTitle: String? = null,
    val artworkUrl: String? = null,
    val streamType: String = "UNKNOWN",
    val mimeType: String? = null,
    /** Null until the receiver reported a position. Never estimated. */
    val positionMs: Long? = null,
    val durationMs: Long? = null,
    val lastPlayedAt: Long = 0,
    val completed: Boolean = false,
    val playlistId: Long? = null,
    val playlistItemId: Long? = null,
    val deviceName: String? = null,
    val isLocalFile: Boolean = false,
    val isLive: Boolean = false,
    val headersJson: String? = null,
)

@Entity(tableName = "browser_history", indices = [Index("url"), Index("visitedAt")])
data class BrowserHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val url: String,
    val title: String,
    val visitedAt: Long,
)

@Entity(tableName = "tabs")
data class TabEntity(
    @PrimaryKey val id: String,
    val url: String,
    val title: String,
    val position: Int,
    val active: Boolean,
)

data class PlaylistWithCount(
    val id: Long,
    val name: String,
    val description: String,
    val createdAt: Long,
    val updatedAt: Long,
    val lastPlayedAt: Long?,
    val lastPlayedItemId: Long?,
    val itemCount: Int,
    val artworkUrl: String?,
)

data class SiteVisits(val url: String, val title: String, val visits: Int, val lastVisit: Long)
