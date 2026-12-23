package dev.bradonja.novacast.series

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.bradonja.novacast.data.db.NovaDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SeriesImporterTest {
    private val base = "https://a.tld/show"
    private fun page(season: Int, seasons: List<Int>, key: String = "a.tld/show") = EpisodePage(key, "Show", base, null,
        (1..3).map { EpisodeRef(season, it, "$base/staffel-$season/folge-$it", null) }, seasons.associateWith { "$base/staffel-$it" })

    private fun import(pages: Map<String, EpisodePage?>, check: suspend (SeriesRepository, Long?, List<String>) -> Unit) = runBlocking {
        val db = NovaDatabase.inMemory(ApplicationProvider.getApplicationContext<Context>())
        val repo = SeriesRepository(db); val reads = mutableListOf<String>(); var id: Long? = null
        val importer = SeriesImporter(this, repo, pauseMs = 0) { reads += it; pages[it] }
        importer.importFrom(base) { id = it }
        withTimeout(10_000) { importer.progress.first { it == null } }
        check(repo, id, reads); db.close()
    }

    @Test fun `every season is read once, also those found along the way`() = import(
        mapOf(base to page(1, listOf(1, 2, 3)), "$base/staffel-2" to page(2, listOf(1, 2, 3)), "$base/staffel-3" to page(3, listOf(3, 4)), "$base/staffel-4" to page(4, listOf(4))),
    ) { repo, id, reads ->
        assertEquals(12, repo.observeEpisodes(id!!).first().size)
        assertEquals(listOf(base, "$base/staffel-2", "$base/staffel-3", "$base/staffel-4"), reads)
        assertEquals(emptyList<Any>(), repo.missingSeasons(id))
    }

    @Test fun `unreadable or foreign season pages are skipped without looping`() = import(
        mapOf(base to page(1, listOf(1, 2, 3)), "$base/staffel-3" to page(3, listOf(3), key = "a.tld/other")),
    ) { repo, id, reads ->
        assertEquals(3, repo.observeEpisodes(id!!).first().size); assertEquals(3, reads.size)
        assertEquals(listOf(2, 3), repo.missingSeasons(id).map { it.season })
    }

    @Test fun `a page without episodes creates nothing`() = import(emptyMap()) { repo, id, _ ->
        assertNull(id); assertEquals(0, repo.observeAll().first().size)
    }
}
