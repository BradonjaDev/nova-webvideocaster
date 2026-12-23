package dev.bradonja.novacast.data.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        BookmarkFolderEntity::class, BookmarkEntity::class, PlaylistEntity::class, PlaylistItemEntity::class,
        WatchHistoryEntity::class, BrowserHistoryEntity::class, TabEntity::class,
        SeriesEntity::class, EpisodeEntity::class, SeasonEntity::class,
    ],
    version = 2,
    exportSchema = true,
    // Version 2 only adds the series tables.
    autoMigrations = [AutoMigration(from = 1, to = 2)],
)
abstract class NovaDatabase : RoomDatabase() {
    abstract fun bookmarks(): BookmarkDao
    abstract fun playlists(): PlaylistDao
    abstract fun watchHistory(): WatchHistoryDao
    abstract fun browserHistory(): BrowserHistoryDao
    abstract fun tabs(): TabDao
    abstract fun series(): SeriesDao

    companion object {
        fun create(context: Context): NovaDatabase =
            Room.databaseBuilder(context.applicationContext, NovaDatabase::class.java, "novacast.db").build()

        fun inMemory(context: Context): NovaDatabase =
            Room.inMemoryDatabaseBuilder(context.applicationContext, NovaDatabase::class.java).allowMainThreadQueries().build()
    }
}
