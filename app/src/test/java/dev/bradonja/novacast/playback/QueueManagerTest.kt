package dev.bradonja.novacast.playback

import dev.bradonja.novacast.core.CastableMedia
import dev.bradonja.novacast.core.Routing
import dev.bradonja.novacast.core.StreamType
import dev.bradonja.novacast.detect.CompatIssue
import dev.bradonja.novacast.detect.CompatVerdict
import dev.bradonja.novacast.detect.StreamAnalysis
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class QueueManagerTest {
    private fun m(name: String) = CastableMedia(id = name, url = "https://c.d/$name.mp4", title = name)
    private fun QueueManager.titles() = state.value.entries.map { it.media.title }
    private fun QueueManager.currentTitle() = state.value.current?.media?.title

    @Test fun `empty queue`() {
        val q = QueueManager()
        assertTrue(q.state.value.isEmpty); assertNull(q.next(true)); assertNull(q.next(false)); assertNull(q.previous())
        assertNull(q.replace(emptyList())); assertFalse(q.state.value.hasNext)
    }

    @Test fun `replace starts at the requested item`() {
        val q = QueueManager()
        assertEquals("b", q.replace(listOf(m("a"), m("b"), m("c")), 1)?.media?.title)
        assertEquals(listOf("c"), q.state.value.upcoming.map { it.media.title })
        assertEquals("a", q.replace(listOf(m("a")), 9)?.media?.title)
    }

    @Test fun `play now, play next and add last`() {
        val q = QueueManager(); q.replace(listOf(m("a"), m("b")))
        q.addLast(m("z")); q.playNext(m("n"))
        assertEquals(listOf("a", "n", "b", "z"), q.titles()); assertEquals("a", q.currentTitle())
        q.playNow(m("now"))
        assertEquals(listOf("a", "now", "n", "b", "z"), q.titles()); assertEquals("now", q.currentTitle())
    }

    @Test fun `queueing into an empty queue needs no playlist`() {
        val q = QueueManager()
        q.addLast(m("a")); q.addLast(m("b"))
        assertNull(q.state.value.current)
        assertEquals("a", q.next(false)?.media?.title); assertEquals("b", q.next(false)?.media?.title); assertNull(q.next(false))
    }

    @Test fun `the same video may be queued twice`() {
        val q = QueueManager(); q.addLast(m("a")); q.addLast(m("a"))
        assertEquals(2, q.state.value.entries.map { it.entryId }.toSet().size)
    }

    @Test fun `auto advance, end of queue and repeat modes`() {
        val q = QueueManager(); q.replace(listOf(m("a"), m("b")))
        assertEquals("b", q.next(false)?.media?.title); assertNull(q.next(false)); assertEquals("b", q.currentTitle())
        q.cycleRepeat(); assertEquals(RepeatMode.ALL, q.state.value.repeat)
        assertEquals("a", q.next(false)?.media?.title)
        q.cycleRepeat(); assertEquals(RepeatMode.ONE, q.state.value.repeat)
        assertEquals("a", q.next(false)?.media?.title)
        assertEquals("b", q.next(true)?.media?.title)
        q.cycleRepeat(); assertEquals(RepeatMode.OFF, q.state.value.repeat)
    }

    @Test fun `auto advance can be switched off without blocking the skip button`() {
        val q = QueueManager(); q.replace(listOf(m("a"), m("b"))); q.setAutoAdvance(false)
        assertNull(q.next(false)); assertEquals("a", q.currentTitle())
        assertEquals("b", q.next(true)?.media?.title)
    }

    @Test fun `previous and jump`() {
        val q = QueueManager(); q.replace(listOf(m("a"), m("b"), m("c")), 2)
        assertEquals("b", q.previous()?.media?.title)
        val first = q.state.value.entries.first().entryId
        assertEquals("a", q.jumpTo(first)?.media?.title); assertNull(q.previous()); assertNull(q.jumpTo("nope"))
    }

    @Test fun `move keeps the current item current`() {
        val q = QueueManager(); q.replace(listOf(m("a"), m("b"), m("c"), m("d")), 1)
        q.move(3, 0)
        assertEquals(listOf("d", "a", "b", "c"), q.titles()); assertEquals("b", q.currentTitle())
        q.move(2, 0); assertEquals("b", q.currentTitle()); assertEquals(0, q.state.value.currentIndex)
        q.move(9, 0); q.move(0, 0)
        assertEquals(listOf("b", "d", "a", "c"), q.titles())
    }

    @Test fun `remove before, at and after the current item`() {
        val q = QueueManager(); q.replace(listOf(m("a"), m("b"), m("c"), m("d")), 2)
        fun id(t: String) = q.state.value.entries.first { it.media.title == t }.entryId
        q.remove(id("a")); assertEquals("c", q.currentTitle())
        q.remove(id("d")); assertEquals("c", q.currentTitle())
        q.remove(id("c")); assertEquals(listOf("b"), q.titles())
        assertEquals("b", q.state.value.current?.media?.title)
        q.remove(id("b")); assertTrue(q.state.value.isEmpty); assertEquals(-1, q.state.value.currentIndex)
    }

    @Test fun `removing the current item makes its successor next`() {
        val q = QueueManager(); q.replace(listOf(m("a"), m("b"), m("c")), 0)
        q.remove(q.state.value.current!!.entryId)
        assertEquals("b", q.next(false)?.media?.title)
    }

    @Test fun `shuffle keeps the current item and unshuffle restores the order`() {
        val q = QueueManager(random = Random(7)); val items = ('a'..'j').map { m(it.toString()) }
        q.replace(items, 3); q.setShuffle(true)
        assertEquals("d", q.currentTitle()); assertEquals(listOf("a", "b", "c", "d"), q.titles().take(4))
        assertEquals(items.map { it.title }.toSet(), q.titles().toSet())
        assertFalse(q.titles() == items.map { it.title })
        q.addLast(m("new")); q.setShuffle(false)
        assertEquals(items.map { it.title } + "new", q.titles()); assertEquals("d", q.currentTitle())
    }

    @Test fun `state survives serialization`() {
        val q = QueueManager(); q.replace(listOf(m("a"), m("b")), 1); q.cycleRepeat()
        val restored = QueueManager(Json.decodeFromString<QueueState>(Json.encodeToString(QueueState.serializer(), q.state.value)))
        assertEquals("b", restored.state.value.current?.media?.title); assertEquals(RepeatMode.ALL, restored.state.value.repeat)
        assertEquals(-1, QueueManager(QueueState(currentIndex = 5)).state.value.currentIndex)
    }
}

class CastDiagnosticsTest {
    private fun a(verdict: CompatVerdict, vararg issues: CompatIssue, status: Int? = null, drm: String? = null) =
        StreamAnalysis(verdict, StreamType.HLS, issues = issues.toSet(), httpStatus = status, drmSystem = drm)

    @Test fun `castable streams pass`() {
        assertNull(CastDiagnostics.beforeCast(a(CompatVerdict.DIRECT)))
        assertNull(CastDiagnostics.beforeCast(a(CompatVerdict.NEEDS_PROXY, CompatIssue.NO_CORS)))
    }

    @Test fun `every refusal names a cause and a next step`() {
        val cases = listOf(
            a(CompatVerdict.BLOCKED_DRM, CompatIssue.DRM, drm = "Widevine"),
            a(CompatVerdict.UNREACHABLE, CompatIssue.EXPIRED_OR_FORBIDDEN, status = 403),
            a(CompatVerdict.UNREACHABLE, CompatIssue.NETWORK),
            a(CompatVerdict.UNREACHABLE, CompatIssue.HTTP_ERROR, status = 500),
            a(CompatVerdict.NOT_MEDIA, CompatIssue.NOT_MEDIA),
        )
        for (c in cases) {
            val d = assertNotNullAnd(CastDiagnostics.beforeCast(c))
            assertTrue(d.title.isNotBlank()); assertTrue(d.explanation.length > 20); assertTrue(d.actions.isNotEmpty())
        }
        val drm = CastDiagnostics.beforeCast(cases[0])!!
        assertTrue(drm.blocking); assertTrue("Widevine" in drm.explanation); assertFalse(DiagnosisAction.RETRY_VIA_PHONE in drm.actions)
        assertTrue(DiagnosisAction.REOPEN_PAGE in CastDiagnostics.beforeCast(cases[1])!!.actions)
    }

    @Test fun `receiver failures offer the relay only when it was not used yet`() {
        val direct = CastDiagnostics.afterFailure(null, Routing.DIRECT, 301, 2100)
        assertEquals(DiagnosisAction.RETRY_VIA_PHONE, direct.actions.first())
        val proxied = CastDiagnostics.afterFailure(null, Routing.PHONE_PROXY, 301, 2100)
        assertFalse(DiagnosisAction.RETRY_VIA_PHONE in proxied.actions)
        val codec = CastDiagnostics.afterFailure(a(CompatVerdict.DIRECT, CompatIssue.HEVC_ONLY), Routing.DIRECT, 103, null)
        assertTrue("HEVC" in codec.explanation); assertEquals(listOf(DiagnosisAction.TRY_OTHER_STREAM), codec.actions)
        for (code in listOf(null, 0, 104, 250, 311, 412, 500, 905)) {
            val d = CastDiagnostics.afterFailure(null, Routing.DIRECT, code, null)
            assertTrue(d.title.isNotBlank() && d.actions.isNotEmpty())
        }
    }

    private fun <T> assertNotNullAnd(value: T?): T { assertNotNull(value); return value!! }
}
