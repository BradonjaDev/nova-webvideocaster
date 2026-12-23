package dev.bradonja.novacast.data

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.bradonja.novacast.core.CastableMedia
import dev.bradonja.novacast.core.StreamType
import dev.bradonja.novacast.data.db.NovaDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RepositoriesTest {
    private lateinit var db: NovaDatabase
    private var now = 1_000_000L
    private val clock = { now }
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Before fun setUp() { db = NovaDatabase.inMemory(context) }
    @After fun tearDown() = db.close()

    private fun media(n: Int, page: String? = "https://site.tld/show/episode-$n") =
        CastableMedia(id = "m$n", url = "https://cdn.x/$n.m3u8?token=$n", title = "Show Episode $n", type = StreamType.HLS, pageUrl = page, requestHeaders = mapOf("Referer" to "https://site.tld/"))

    // region bookmarks

    @Test fun `bookmarks are added once, toggled and found`() = runTest {
        val repo = BookmarkRepository(db, clock)
        val a = repo.add("https://anime.site/#top", "Anime Site")!!
        assertEquals("https://anime.site/", a.url)
        assertEquals(a.id, repo.add("https://anime.site/", "Other title")!!.id)
        assertTrue(repo.isBookmarked("https://anime.site/#x"))
        assertNull(repo.add("javascript:alert(1)", "bad"))
        assertEquals("example.org", repo.add("https://example.org", "  ")!!.title)
        assertEquals(listOf("Anime Site"), repo.search("anime").first().map { it.title })
        assertFalse(repo.toggle("https://anime.site/", null))
        assertTrue(repo.toggle("https://anime.site/", "Back"))
        assertEquals(2, repo.observeAll().first().size)
    }

    @Test fun `folders, editing, visits and quick access`() = runTest {
        val repo = BookmarkRepository(db, clock)
        val folder = repo.createFolder(" Anime ")!!
        assertEquals(folder, repo.createFolder("Anime"))
        assertNull(repo.createFolder("  "))
        val b = repo.add("https://a.tld", "A", folder)!!
        repo.add("https://b.tld", "B")
        repo.update(b.copy(title = "A2", pinned = false))
        repo.recordVisit("https://a.tld"); now += 10; repo.recordVisit("https://a.tld"); repo.recordVisit("https://nobookmark.tld")
        val stored = repo.observeAll().first().first { it.url == "https://a.tld" }
        assertEquals("A2", stored.title); assertEquals(2, stored.visitCount); assertEquals(now, stored.lastVisitedAt); assertFalse(stored.pinned)
        assertEquals(listOf("A2"), repo.mostVisited().first().map { it.title })
        assertEquals(listOf("A2"), repo.recentlyVisited().first().map { it.title })
        repo.deleteFolder(folder)
        assertNull(repo.observeAll().first().first { it.url == "https://a.tld" }.folderId)
        assertEquals(2, repo.observeAll().first().size)
    }

    // endregion
    // region playlists

    @Test fun `playlist create, add, edit, reorder, delete`() = runTest {
        val repo = PlaylistRepository(db, clock)
        val id = repo.create("  Staffel 1 ", "Beschreibung")
        repeat(4) { repo.addMedia(id, media(it)) }
        assertNull(repo.addMedia(id, media(9).copy(url = "blob:https://x/1")))
        assertEquals(listOf(0, 1, 2, 3), repo.items(id).map { it.position })
        repo.moveItem(id, 3, 0)
        assertEquals(listOf("Show Episode 3", "Show Episode 0", "Show Episode 1", "Show Episode 2"), repo.items(id).map { it.title })
        repo.deleteItem(repo.items(id)[1])
        assertEquals(listOf(0, 1, 2), repo.items(id).map { it.position })
        repo.updateItem(repo.items(id)[0].copy(title = "Neu"))
        repo.updateDetails(id, "Staffel Eins", "")
        assertEquals("Staffel Eins", repo.get(id)!!.name)
        val summary = repo.observePlaylists().first().single()
        assertEquals(3, summary.itemCount); assertEquals("Neu", repo.items(id)[0].title)
        // The page is stored next to the stream, and the headers survive.
        val restored = repo.items(id)[1].toMedia()!!
        assertEquals("https://site.tld/show/episode-1", restored.pageUrl); assertEquals("https://site.tld/", restored.requestHeaders["Referer"])
        assertEquals(id, restored.playlistId)
    }

    @Test fun `typed urls become media or web page sources`() = runTest {
        val repo = PlaylistRepository(db, clock)
        val id = repo.create("Mix")
        repo.addUrl(id, "https://cdn.x/film.mp4")
        repo.addUrl(id, "https://site.tld/watch/123", "Zum Anschauen")
        assertNull(repo.addUrl(id, "not a url"))
        val (video, page) = repo.items(id)
        assertFalse(video.isWebPage); assertEquals("MP4", video.streamType); assertEquals("film", video.title)
        assertTrue(page.isWebPage); assertEquals("https://site.tld/watch/123", page.pageUrl); assertNull(page.toMedia())
    }

    @Test fun `duplicate, empty playlist and delete cascade`() = runTest {
        val repo = PlaylistRepository(db, clock)
        val id = repo.create("Leer")
        assertTrue(repo.items(id).isEmpty())
        assertEquals("#EXTM3U\n#PLAYLIST:Leer\n", repo.exportM3u(id))
        repo.addMedia(id, media(1)); repo.addMedia(id, media(2))
        val copy = repo.duplicate(id)!!
        assertEquals("Leer (Kopie)", repo.get(copy)!!.name)
        assertEquals(repo.items(id).map { it.title }, repo.items(copy).map { it.title })
        repo.delete(id)
        assertTrue(repo.items(id).isEmpty()); assertEquals(2, repo.items(copy).size); assertNull(repo.duplicate(999))
    }

    @Test fun `m3u import and export, hls manifests refused`() = runTest {
        val repo = PlaylistRepository(db, clock)
        val result = repo.importM3u("#EXTM3U\n#PLAYLIST:Import\n#EXTINF:60,Eins\nhttps://c.d/1.mp4\n#EXTINF:-1,Zwei\nhttps://c.d/2.m3u8\n/local/3.mp4\n", "Datei") as M3uImportResult.Imported
        assertEquals(2, result.count); assertEquals(1, result.skipped)
        assertEquals("Import", repo.get(result.playlistId)!!.name)
        assertEquals(listOf("MP4", "HLS"), repo.items(result.playlistId).map { it.streamType })
        assertEquals(60_000L, repo.items(result.playlistId)[0].durationMs)
        assertTrue(repo.exportM3u(result.playlistId)!!.contains("#EXTINF:60,Eins\nhttps://c.d/1.mp4"))
        assertEquals(M3uImportResult.IsHlsManifest, repo.importM3u("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\na.m3u8\n", "x"))
        assertEquals(M3uImportResult.Empty, repo.importM3u("", "x"))
        assertEquals(M3uImportResult.Empty, repo.importM3u("#EXTM3U\n", "x"))
    }

    // endregion
    // region watch history / resume

    @Test fun `history keeps page and position, never invents one`() = runTest {
        val repo = PlaybackHistoryRepository(db, clock)
        val m = media(5)
        repo.recordStart(m, "Wohnzimmer")
        val fresh = repo.get(m.historyKey)!!
        assertEquals("https://site.tld/show/episode-5", fresh.historyKey); assertEquals(m.url, fresh.mediaUrl)
        assertNull(fresh.positionMs); assertNull(fresh.durationMs); assertNull(PlaybackHistoryRepository.resumePosition(fresh))
        now += 60_000
        repo.updateProgress(m.historyKey, 600_000, 1_400_000)
        val mid = repo.get(m.historyKey)!!
        assertEquals(600_000L, mid.positionMs); assertEquals(now, mid.lastPlayedAt); assertFalse(mid.completed)
        assertEquals(600_000L, PlaybackHistoryRepository.resumePosition(mid))
        repo.updateProgress(m.historyKey, null, null)
        assertNull(repo.get(m.historyKey)!!.positionMs)
        assertEquals(1_400_000L, repo.get(m.historyKey)!!.durationMs)
    }

    @Test fun `a fresh stream url for the same page updates the same entry`() = runTest {
        val repo = PlaybackHistoryRepository(db, clock)
        repo.recordStart(media(5), "TV")
        repo.updateProgress(media(5).historyKey, 300_000, 1_400_000)
        val renewed = media(5).copy(url = "https://cdn.x/5.m3u8?token=NEW")
        repo.recordStart(renewed, "TV")
        val all = repo.observeRecent().first()
        assertEquals(1, all.size); assertEquals("https://cdn.x/5.m3u8?token=NEW", all[0].mediaUrl); assertEquals(300_000L, all[0].positionMs)
    }

    @Test fun `completion, continue watching and cleanup`() = runTest {
        val repo = PlaybackHistoryRepository(db, clock)
        repeat(3) { now += 1000; repo.recordStart(media(it), "TV") }
        now += 1000
        repo.updateProgress(media(0).historyKey, 1_390_000, 1_400_000)
        assertTrue(repo.get(media(0).historyKey)!!.completed)
        repo.markCompleted(media(1).historyKey)
        assertEquals(listOf("Show Episode 2"), repo.observeContinueWatching().first().map { it.title })
        val first = repo.get(media(0).historyKey)!!
        repo.setCompleted(first.id, false)
        assertEquals(2, repo.observeContinueWatching().first().size)
        // Episode 0 was watched last, so it leads.
        assertEquals(listOf("Show Episode 0", "Show Episode 2", "Show Episode 1"), repo.observeRecent().first().map { it.title })
        repo.delete(first.id); assertEquals(2, repo.observeRecent().first().size)
        repo.clear(); assertTrue(repo.observeRecent().first().isEmpty())
    }

    @Test fun `resume rules`() {
        assertFalse(PlaybackHistoryRepository.isComplete(null, 100))
        assertFalse(PlaybackHistoryRepository.isComplete(50, null))
        assertTrue(PlaybackHistoryRepository.isComplete(95, 100))
        assertNull(PlaybackHistoryRepository.resumePosition(null))
        val base = dev.bradonja.novacast.data.db.WatchHistoryEntity(historyKey = "k", title = "t", mediaUrl = "https://c.d/a.mp4")
        assertNull(PlaybackHistoryRepository.resumePosition(base.copy(positionMs = 5_000, durationMs = 100_000)))
        assertNull(PlaybackHistoryRepository.resumePosition(base.copy(positionMs = 50_000, durationMs = 100_000, completed = true)))
        assertNull(PlaybackHistoryRepository.resumePosition(base.copy(positionMs = 50_000, isLive = true)))
        assertEquals(50_000L, PlaybackHistoryRepository.resumePosition(base.copy(positionMs = 50_000)))
    }

    // endregion

    @Test fun `browser history collapses reloads and ranks sites`() = runTest {
        val repo = BrowserHistoryRepository(db, clock)
        repo.record("https://a.tld/", "A"); now += 5_000; repo.record("https://a.tld/", "A geladen")
        now += 60_000; repo.record("https://b.tld/", null); now += 60_000; repo.record("https://a.tld/", "A")
        repo.record("file:///x", "nope")
        val recent = repo.observeRecent().first()
        assertEquals(3, recent.size); assertEquals("b.tld", recent[1].title); assertEquals("A geladen", recent[2].title)
        assertEquals("https://a.tld/", repo.mostVisited().first().first().url)
        assertEquals(2, repo.search("a.tld").first().size)
        assertEquals(listOf("https://a.tld/", "https://b.tld/"), repo.recentPages().first().map { it.url })
        repeat(5) { now += 60_000; repo.record("https://c.tld/$it", "C$it") }
        assertEquals(listOf("https://c.tld/4", "https://c.tld/3", "https://c.tld/2"), repo.recentPages().first().map { it.url })
        repo.clear(); assertTrue(repo.observeRecent().first().isEmpty())
    }

    @Test fun `everything survives closing and reopening the database`() = runTest {
        val name = "persist-test.db"
        context.deleteDatabase(name)
        fun open() = Room.databaseBuilder(context, NovaDatabase::class.java, name).allowMainThreadQueries().build()
        val first = open()
        val playlistId = PlaylistRepository(first).create("Bleibt")
        PlaylistRepository(first).addMedia(playlistId, media(1))
        BookmarkRepository(first).add("https://bleibt.tld", "Bleibt")
        PlaybackHistoryRepository(first).recordStart(media(1), "TV")
        PlaybackHistoryRepository(first).updateProgress(media(1).historyKey, 123_000, 1_000_000)
        first.close()

        val second = open()
        assertEquals("Bleibt", PlaylistRepository(second).get(playlistId)!!.name)
        assertEquals(1, PlaylistRepository(second).items(playlistId).size)
        assertTrue(BookmarkRepository(second).isBookmarked("https://bleibt.tld"))
        assertEquals(123_000L, PlaybackHistoryRepository(second).get(media(1).historyKey)!!.positionMs)
        second.close()
        context.deleteDatabase(name)
    }

    @Test fun `backup round trip merges without duplicating`() = runTest {
        // Own store: the app's is being initialised on the main thread, which runTest blocks here.
        val file = java.io.File(context.cacheDir, "backup-test.preferences_pb").apply { delete() }
        val settings = SettingsRepository(PreferenceDataStoreFactory.create { file })
        val bookmarks = BookmarkRepository(db, clock)
        val playlists = PlaylistRepository(db, clock)
        val folder = bookmarks.createFolder("Ordner")
        bookmarks.add("https://a.tld", "A", folder)
        val pid = playlists.create("Liste"); playlists.addMedia(pid, media(1))
        PlaybackHistoryRepository(db, clock).recordStart(media(1), "TV")
        settings.update { it.copy(skipSeconds = 30, routingMode = RoutingMode.PHONE) }
        val json = BackupManager(db, settings, clock).export()

        val target = NovaDatabase.inMemory(context)
        BookmarkRepository(target).add("https://a.tld", "schon da")
        settings.update { Settings() }
        val manager = BackupManager(target, settings, clock)
        val summary = manager.restore(json)!!
        assertEquals(RestoreSummary(bookmarks = 0, playlists = 1, history = 1), summary)
        assertEquals("schon da", BookmarkRepository(target).observeAll().first().single().title)
        assertEquals(1, PlaylistRepository(target).items(PlaylistRepository(target).observePlaylists().first().single().id).size)
        assertEquals(30, settings.settings.first().skipSeconds); assertEquals(RoutingMode.PHONE, settings.settings.first().routingMode)
        assertNull(manager.restore("{\"app\":\"Other\"}")); assertNull(manager.restore("not json"))
        assertNotNull(manager.restore(json))
        target.close()
        settings.update { Settings() }
    }
}
