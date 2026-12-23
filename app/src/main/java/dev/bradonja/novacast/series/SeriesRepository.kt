package dev.bradonja.novacast.series

import androidx.room.withTransaction
import dev.bradonja.novacast.data.db.EpisodeEntity
import dev.bradonja.novacast.data.db.NovaDatabase
import dev.bradonja.novacast.data.db.SeasonEntity
import dev.bradonja.novacast.data.db.SeriesEntity
import dev.bradonja.novacast.data.db.SeriesWithCount
import kotlinx.coroutines.flow.Flow

/** Where an episode sits in its series. */
data class EpisodeContext(val series: SeriesEntity, val current: EpisodeEntity, val next: EpisodeEntity?, val previous: EpisodeEntity?)

fun EpisodeEntity.label(): String = if (season > 0) "S$season · F$number" else "Folge $number"

class SeriesRepository(private val db: NovaDatabase, private val clock: () -> Long = System::currentTimeMillis) {
    private val dao = db.series()

    fun observeAll(): Flow<List<SeriesWithCount>> = dao.observeAll()
    fun observe(id: Long): Flow<SeriesEntity?> = dao.observe(id)
    fun observeEpisodes(id: Long): Flow<List<EpisodeEntity>> = dao.observeEpisodes(id)
    fun observeSeasons(id: Long): Flow<List<SeasonEntity>> = dao.observeSeasons(id)

    /** Adds what [page] shows to its series. Seasons read from other pages earlier stay. */
    suspend fun save(page: EpisodePage): Long = db.withTransaction {
        val known = dao.byKey(page.key)
        val id = known?.id ?: dao.insert(SeriesEntity(seriesKey = page.key, title = page.title, pageUrl = page.pageUrl, artworkUrl = page.imageUrl, addedAt = clock()))
        if (known != null && known.artworkUrl == null && page.imageUrl != null) dao.update(known.copy(artworkUrl = page.imageUrl))
        val existing = dao.episodes(id).associateBy { it.season to it.number }
        for (e in page.episodes) {
            val old = existing[(e.season ?: 0) to e.number]
            if (old == null) dao.insertEpisode(EpisodeEntity(seriesId = id, season = e.season ?: 0, number = e.number, title = e.title, url = e.url))
            else if (old.url != e.url || (e.title != null && old.title == null)) dao.updateEpisode(old.copy(url = e.url, title = old.title ?: e.title))
        }
        page.seasonUrls.forEach { (season, url) -> dao.upsertSeason(SeasonEntity(id, season, url)) }
        id
    }

    suspend fun context(pageUrl: String?): EpisodeContext? {
        val current = pageUrl?.let { dao.episodeByUrl(EpisodeParser.normalize(it)) } ?: return null
        val series = dao.byId(current.seriesId) ?: return null
        val all = dao.episodes(series.id)
        val index = all.indexOfFirst { it.id == current.id }
        return EpisodeContext(series, current, nextOf(all, index), all.getOrNull(index - 1)?.takeIf { it.season == current.season || current.number <= 1 })
    }

    /** The page of a season the site links to; null for season numbers it does not have. */
    suspend fun seasonUrl(seriesId: Long, season: Int): String? = if (season < 2) null else dao.seasons(seriesId).firstOrNull { it.season == season }?.url

    /** Seasons the site links to whose episodes have not been read yet. */
    suspend fun missingSeasons(seriesId: Long): List<SeasonEntity> {
        val known = dao.episodes(seriesId).map { it.season }.toSet()
        return dao.seasons(seriesId).filter { it.season !in known }
    }

    suspend fun keyOf(seriesId: Long): String? = dao.byId(seriesId)?.seriesKey

    suspend fun touch(seriesId: Long) = dao.touch(seriesId, clock())
    suspend fun delete(id: Long) = dao.delete(id)

    private fun nextOf(all: List<EpisodeEntity>, index: Int): EpisodeEntity? {
        val current = all.getOrNull(index) ?: return null
        val next = all.getOrNull(index + 1) ?: return null
        // Season 0 holds films and specials; they are not "followed" by season 1.
        return next.takeIf { it.season == current.season || current.season > 0 }
    }
}
