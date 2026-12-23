package dev.bradonja.novacast.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM bookmarks ORDER BY position, id") fun observeAll(): Flow<List<BookmarkEntity>>
    @Query("SELECT * FROM bookmarks ORDER BY position, id") suspend fun all(): List<BookmarkEntity>
    @Query("SELECT * FROM bookmark_folders ORDER BY position, id") fun observeFolders(): Flow<List<BookmarkFolderEntity>>
    @Query("SELECT * FROM bookmark_folders ORDER BY position, id") suspend fun folders(): List<BookmarkFolderEntity>
    @Query("SELECT * FROM bookmarks WHERE url = :url LIMIT 1") suspend fun byUrl(url: String): BookmarkEntity?
    @Query("SELECT * FROM bookmarks WHERE url = :url LIMIT 1") fun observeByUrl(url: String): Flow<BookmarkEntity?>
    @Query("SELECT * FROM bookmarks WHERE title LIKE '%' || :q || '%' OR url LIKE '%' || :q || '%' ORDER BY visitCount DESC, title")
    fun search(q: String): Flow<List<BookmarkEntity>>
    @Query("SELECT * FROM bookmarks WHERE lastVisitedAt IS NOT NULL ORDER BY lastVisitedAt DESC LIMIT :limit") fun recentlyVisited(limit: Int): Flow<List<BookmarkEntity>>
    @Query("SELECT * FROM bookmarks WHERE visitCount > 0 ORDER BY visitCount DESC, lastVisitedAt DESC LIMIT :limit") fun mostVisited(limit: Int): Flow<List<BookmarkEntity>>
    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM bookmarks") suspend fun nextPosition(): Int
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insert(bookmark: BookmarkEntity): Long
    @Update suspend fun update(bookmark: BookmarkEntity)
    @Query("DELETE FROM bookmarks WHERE id = :id") suspend fun delete(id: Long)
    @Query("DELETE FROM bookmarks WHERE url = :url") suspend fun deleteByUrl(url: String)
    @Query("UPDATE bookmarks SET visitCount = visitCount + 1, lastVisitedAt = :now WHERE url = :url") suspend fun recordVisit(url: String, now: Long): Int
    @Insert suspend fun insertFolder(folder: BookmarkFolderEntity): Long
    @Update suspend fun updateFolder(folder: BookmarkFolderEntity)
    @Query("DELETE FROM bookmark_folders WHERE id = :id") suspend fun deleteFolder(id: Long)
    @Query("SELECT * FROM bookmark_folders WHERE name = :name LIMIT 1") suspend fun folderByName(name: String): BookmarkFolderEntity?
}

@Dao
interface PlaylistDao {
    @Query(
        """SELECT p.id, p.name, p.description, p.createdAt, p.updatedAt, p.lastPlayedAt, p.lastPlayedItemId,
           (SELECT COUNT(*) FROM playlist_items i WHERE i.playlistId = p.id) AS itemCount,
           (SELECT i.artworkUrl FROM playlist_items i WHERE i.playlistId = p.id AND i.artworkUrl IS NOT NULL ORDER BY i.position LIMIT 1) AS artworkUrl
           FROM playlists p ORDER BY COALESCE(p.lastPlayedAt, p.updatedAt) DESC, p.id DESC""",
    )
    fun observeWithCounts(): Flow<List<PlaylistWithCount>>
    @Query("SELECT * FROM playlists ORDER BY id") suspend fun all(): List<PlaylistEntity>
    @Query("SELECT * FROM playlists WHERE id = :id") suspend fun byId(id: Long): PlaylistEntity?
    @Query("SELECT * FROM playlists WHERE id = :id") fun observe(id: Long): Flow<PlaylistEntity?>
    @Query("SELECT * FROM playlist_items WHERE playlistId = :playlistId ORDER BY position, id") fun observeItems(playlistId: Long): Flow<List<PlaylistItemEntity>>
    @Query("SELECT * FROM playlist_items WHERE playlistId = :playlistId ORDER BY position, id") suspend fun items(playlistId: Long): List<PlaylistItemEntity>
    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM playlist_items WHERE playlistId = :playlistId") suspend fun nextPosition(playlistId: Long): Int
    @Insert suspend fun insert(playlist: PlaylistEntity): Long
    @Update suspend fun update(playlist: PlaylistEntity)
    @Query("DELETE FROM playlists WHERE id = :id") suspend fun delete(id: Long)
    @Insert suspend fun insertItem(item: PlaylistItemEntity): Long
    @Insert suspend fun insertItems(items: List<PlaylistItemEntity>)
    @Update suspend fun updateItem(item: PlaylistItemEntity)
    @Update suspend fun updateItems(items: List<PlaylistItemEntity>)
    @Query("DELETE FROM playlist_items WHERE id = :id") suspend fun deleteItem(id: Long)
    @Query("UPDATE playlists SET updatedAt = :now WHERE id = :id") suspend fun touch(id: Long, now: Long)
    @Query("UPDATE playlists SET lastPlayedAt = :now, lastPlayedItemId = :itemId WHERE id = :id") suspend fun markPlayed(id: Long, itemId: Long?, now: Long)

    /** Rewrites positions so they are dense and match [ordered]. */
    @Transaction
    suspend fun reorder(ordered: List<PlaylistItemEntity>) {
        updateItems(ordered.mapIndexed { index, item -> item.copy(position = index) })
    }
}

@Dao
interface WatchHistoryDao {
    @Query("SELECT * FROM watch_history ORDER BY lastPlayedAt DESC LIMIT :limit") fun observeRecent(limit: Int): Flow<List<WatchHistoryEntity>>
    @Query("SELECT * FROM watch_history WHERE completed = 0 AND isLive = 0 ORDER BY lastPlayedAt DESC LIMIT :limit") fun observeContinue(limit: Int): Flow<List<WatchHistoryEntity>>
    @Query("SELECT * FROM watch_history ORDER BY lastPlayedAt DESC") suspend fun all(): List<WatchHistoryEntity>
    @Query("SELECT * FROM watch_history WHERE historyKey = :key LIMIT 1") suspend fun byKey(key: String): WatchHistoryEntity?
    @Query("SELECT * FROM watch_history WHERE id = :id") suspend fun byId(id: Long): WatchHistoryEntity?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(entry: WatchHistoryEntity): Long
    @Query("UPDATE watch_history SET positionMs = :positionMs, durationMs = COALESCE(:durationMs, durationMs), lastPlayedAt = :now, completed = :completed WHERE historyKey = :key")
    suspend fun updateProgress(key: String, positionMs: Long?, durationMs: Long?, completed: Boolean, now: Long): Int
    @Query("UPDATE watch_history SET completed = :completed WHERE id = :id") suspend fun setCompleted(id: Long, completed: Boolean)
    @Query("UPDATE watch_history SET completed = 1 WHERE historyKey = :key") suspend fun markCompleted(key: String)
    @Query("DELETE FROM watch_history WHERE id = :id") suspend fun delete(id: Long)
    @Query("DELETE FROM watch_history") suspend fun clear()
}

@Dao
interface BrowserHistoryDao {
    @Query("SELECT * FROM browser_history ORDER BY visitedAt DESC LIMIT :limit") fun observeRecent(limit: Int): Flow<List<BrowserHistoryEntity>>
    @Query("SELECT * FROM browser_history ORDER BY visitedAt DESC LIMIT 1") suspend fun latest(): BrowserHistoryEntity?
    @Query("SELECT * FROM browser_history WHERE title LIKE '%' || :q || '%' OR url LIKE '%' || :q || '%' ORDER BY visitedAt DESC LIMIT :limit")
    fun search(q: String, limit: Int): Flow<List<BrowserHistoryEntity>>
    @Query("SELECT url, MAX(title) AS title, COUNT(*) AS visits, MAX(visitedAt) AS lastVisit FROM browser_history GROUP BY url ORDER BY visits DESC, lastVisit DESC LIMIT :limit")
    fun mostVisited(limit: Int): Flow<List<SiteVisits>>
    @Query("SELECT url, MAX(title) AS title, COUNT(*) AS visits, MAX(visitedAt) AS lastVisit FROM browser_history GROUP BY url ORDER BY lastVisit DESC LIMIT :limit")
    fun recentPages(limit: Int): Flow<List<SiteVisits>>
    @Insert suspend fun insert(entry: BrowserHistoryEntity): Long
    @Update suspend fun update(entry: BrowserHistoryEntity)
    @Delete suspend fun delete(entry: BrowserHistoryEntity)
    @Query("DELETE FROM browser_history") suspend fun clear()
    @Query("DELETE FROM browser_history WHERE id NOT IN (SELECT id FROM browser_history ORDER BY visitedAt DESC LIMIT :keep)") suspend fun trim(keep: Int)
}

@Dao
interface TabDao {
    @Query("SELECT * FROM tabs ORDER BY position") suspend fun all(): List<TabEntity>
    @Query("DELETE FROM tabs") suspend fun clear()
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertAll(tabs: List<TabEntity>)

    @Transaction
    suspend fun replaceAll(tabs: List<TabEntity>) {
        clear()
        insertAll(tabs)
    }
}
