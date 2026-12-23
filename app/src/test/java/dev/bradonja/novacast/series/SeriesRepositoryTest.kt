package dev.bradonja.novacast.series

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.bradonja.novacast.data.BookmarkRepository
import dev.bradonja.novacast.data.db.NovaDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class SeriesRepositoryTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private fun url(s: Int, e: Int) = "https://a.tld/show/staffel-$s/folge-$e"
    private fun page(season: Int, vararg numbers: Int) = EpisodePage("a.tld/show", "Show", "https://a.tld/show", null,
        numbers.map { EpisodeRef(season, it, url(season, it), null) }, mapOf(1 to "https://a.tld/show/staffel-1", 2 to "https://a.tld/show/staffel-2"))

    @Test fun `pages of a series add up and episodes follow each other across seasons`() = runTest {
        val db = NovaDatabase.inMemory(context); val repo = SeriesRepository(db)
        val id = repo.save(page(1, 1, 2)); assertEquals(id, repo.save(page(2, 1, 2))); repo.save(page(1, 1, 2, 3))
        assertEquals(5, repo.observeEpisodes(id).first().size); assertEquals(2, repo.observeSeasons(id).first().size)
        val c = repo.context(url(1, 2) + "/#x")!!
        assertEquals(3, c.next!!.number); assertEquals(1, c.previous!!.number)
        val lastOfSeason = repo.context(url(1, 3))!!
        assertEquals(2 to 1, lastOfSeason.next!!.let { it.season to it.number })
        assertNull(repo.context(url(2, 2))!!.next); assertNull(repo.context("https://a.tld/other")); assertNull(repo.context(null))
        assertEquals("https://a.tld/show/staffel-2", repo.seasonUrl(id, 2)); assertNull(repo.seasonUrl(id, 3)); assertNull(repo.seasonUrl(id, 1))
        repo.delete(id); assertNull(repo.context(url(1, 1))); assertTrue(repo.observeAll().first().isEmpty())
        db.close()
    }

    @Test fun `updating from version 1 keeps the user's data`() = runTest {
        val name = "migration-test.db"; context.deleteDatabase(name)
        val schema = Json.parseToJsonElement(File("schemas/dev.bradonja.novacast.data.db.NovaDatabase/1.json").readText()).jsonObject["database"]!!.jsonObject
        val path = context.getDatabasePath(name).apply { parentFile!!.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(path, null).use { old ->
            for (entity in schema["entities"]!!.jsonArray.map { it.jsonObject }) {
                val table = entity["tableName"]!!.jsonPrimitive.content
                old.execSQL(entity["createSql"]!!.jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                entity["indices"]?.jsonArray?.forEach { old.execSQL(it.jsonObject["createSql"]!!.jsonPrimitive.content.replace("\${TABLE_NAME}", table)) }
            }
            schema["setupQueries"]!!.jsonArray.forEach { old.execSQL(it.jsonPrimitive.content) }
            old.execSQL("INSERT INTO bookmarks (url, title, position, createdAt, visitCount, pinned) VALUES ('https://alt.tld', 'Alt', 0, 0, 3, 1)")
            old.version = 1
        }
        val db = Room.databaseBuilder(context, NovaDatabase::class.java, name).allowMainThreadQueries().build()
        assertEquals("Alt", BookmarkRepository(db).observeAll().first().single().title)
        assertEquals(2, SeriesRepository(db).run { observeEpisodes(save(page(1, 1, 2))).first().size })
        db.close(); context.deleteDatabase(name)
    }
}
