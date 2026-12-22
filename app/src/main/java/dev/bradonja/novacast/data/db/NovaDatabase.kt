package dev.bradonja.novacast.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        BookmarkFolderEntity::class, BookmarkEntity::class, PlaylistEntity::class, PlaylistItemEntity::class,
        WatchHistoryEntity::class, BrowserHistoryEntity::class, TabEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class NovaDatabase : RoomDatabase() {
    abstract fun bookmarks(): BookmarkDao
    abstract fun playlists(): PlaylistDao
    abstract fun watchHistory(): WatchHistoryDao
    abstract fun browserHistory(): BrowserHistoryDao
    abstract fun tabs(): TabDao

    companion object {
        fun create(context: Context): NovaDatabase =
            Room.databaseBuilder(context.applicationContext, NovaDatabase::class.java, "novacast.db").build()

        fun inMemory(context: Context): NovaDatabase =
            Room.inMemoryDatabaseBuilder(context.applicationContext, NovaDatabase::class.java).allowMainThreadQueries().build()
    }
}
