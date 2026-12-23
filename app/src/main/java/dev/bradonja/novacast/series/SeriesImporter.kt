package dev.bradonja.novacast.series

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** [seriesId] is null until the first page has been read. */
data class ImportProgress(val seriesId: Long?, val done: Int, val total: Int)

/**
 * Reads the episode lists of a whole series, one season page after the other, and stores them.
 * Only lists are stored, never videos. Pages are read one at a time with a pause in between, so a
 * site sees no more traffic than from someone clicking through the seasons.
 */
class SeriesImporter(
    private val scope: CoroutineScope,
    private val repository: SeriesRepository,
    private val pauseMs: Long = 800,
    private val read: suspend (String) -> EpisodePage?,
) {
    private val _progress = MutableStateFlow<ImportProgress?>(null)

    /** Null while nothing is being read. */
    val progress: StateFlow<ImportProgress?> = _progress.asStateFlow()

    /** Reads the series at [url]. [onResult] gets its id, or null when the page lists no episodes. */
    fun importFrom(url: String, onResult: (Long?) -> Unit) {
        if (_progress.value != null) return
        _progress.value = ImportProgress(null, 0, 0)
        scope.launch {
            try {
                val id = read(url)?.let { repository.save(it) }
                onResult(id)
                if (id != null) readSeasons(id)
            } finally {
                _progress.value = null
            }
        }
    }

    /** Fills in every season of a stored series whose episodes are still unknown. */
    fun complete(seriesId: Long) {
        if (_progress.value != null) return
        _progress.value = ImportProgress(seriesId, 0, 0)
        scope.launch {
            try { readSeasons(seriesId) } finally { _progress.value = null }
        }
    }

    private suspend fun readSeasons(id: Long) {
        val tried = HashSet<Int>()
        while (tried.size < MAX_SEASONS) {
            // Asked again each round: a season page may reveal further seasons.
            val open = repository.missingSeasons(id).filter { it.season !in tried }
            val next = open.firstOrNull() ?: return
            _progress.value = ImportProgress(id, tried.size, tried.size + open.size)
            tried += next.season
            val page = read(next.url)
            if (page != null && page.key == repository.keyOf(id)) repository.save(page)
            delay(pauseMs)
        }
    }

    private companion object {
        const val MAX_SEASONS = 60
    }
}
