package dev.bradonja.novacast.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

@Serializable
@Entity(tableName = "series", indices = [Index("seriesKey", unique = true)])
data class SeriesEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val seriesKey: String,
    val title: String,
    val pageUrl: String,
    val artworkUrl: String? = null,
    val addedAt: Long = 0,
    val lastPlayedAt: Long? = null,
)

/** One episode page. The address of the page is kept, not of the stream, because streams expire. */
@Serializable
@Entity(
    tableName = "episodes",
    indices = [Index("seriesId", "season", "number", unique = true), Index("url")],
    foreignKeys = [ForeignKey(SeriesEntity::class, ["id"], ["seriesId"], onDelete = ForeignKey.CASCADE)],
)
data class EpisodeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val seriesId: Long,
    /** 0 when the site does not use seasons. */
    val season: Int,
    val number: Int,
    val title: String? = null,
    val url: String,
)

@Serializable
@Entity(
    tableName = "series_seasons",
    primaryKeys = ["seriesId", "season"],
    foreignKeys = [ForeignKey(SeriesEntity::class, ["id"], ["seriesId"], onDelete = ForeignKey.CASCADE)],
)
data class SeasonEntity(val seriesId: Long, val season: Int, val url: String)

data class SeriesWithCount(val id: Long, val title: String, val artworkUrl: String?, val lastPlayedAt: Long?, val episodeCount: Int)

@Dao
interface SeriesDao {
    @Query(
        """SELECT s.id, s.title, s.artworkUrl, s.lastPlayedAt, (SELECT COUNT(*) FROM episodes e WHERE e.seriesId = s.id) AS episodeCount
           FROM series s ORDER BY COALESCE(s.lastPlayedAt, s.addedAt) DESC, s.id DESC""",
    )
    fun observeAll(): Flow<List<SeriesWithCount>>
    @Query("SELECT * FROM series") suspend fun all(): List<SeriesEntity>
    @Query("SELECT * FROM series WHERE id = :id") fun observe(id: Long): Flow<SeriesEntity?>
    @Query("SELECT * FROM series WHERE id = :id") suspend fun byId(id: Long): SeriesEntity?
    @Query("SELECT * FROM series WHERE seriesKey = :key") suspend fun byKey(key: String): SeriesEntity?
    @Query("SELECT * FROM episodes WHERE seriesId = :id ORDER BY season, number") fun observeEpisodes(id: Long): Flow<List<EpisodeEntity>>
    @Query("SELECT * FROM episodes WHERE seriesId = :id ORDER BY season, number") suspend fun episodes(id: Long): List<EpisodeEntity>
    @Query("SELECT * FROM episodes WHERE url = :url LIMIT 1") suspend fun episodeByUrl(url: String): EpisodeEntity?
    @Query("SELECT * FROM series_seasons WHERE seriesId = :id ORDER BY season") fun observeSeasons(id: Long): Flow<List<SeasonEntity>>
    @Query("SELECT * FROM series_seasons WHERE seriesId = :id ORDER BY season") suspend fun seasons(id: Long): List<SeasonEntity>
    @Insert suspend fun insert(series: SeriesEntity): Long
    @Update suspend fun update(series: SeriesEntity)
    @Insert suspend fun insertEpisode(episode: EpisodeEntity): Long
    @Update suspend fun updateEpisode(episode: EpisodeEntity)
    @androidx.room.Upsert suspend fun upsertSeason(season: SeasonEntity)
    @Query("UPDATE series SET lastPlayedAt = :now WHERE id = :id") suspend fun touch(id: Long, now: Long)
    @Query("DELETE FROM series WHERE id = :id") suspend fun delete(id: Long)
}
