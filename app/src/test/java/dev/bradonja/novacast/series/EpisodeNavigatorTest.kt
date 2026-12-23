package dev.bradonja.novacast.series

import dev.bradonja.novacast.core.EpisodeInfoParser
import dev.bradonja.novacast.core.StreamType
import dev.bradonja.novacast.data.db.EpisodeEntity
import dev.bradonja.novacast.detect.CompatVerdict
import dev.bradonja.novacast.detect.DetectedStream
import dev.bradonja.novacast.detect.DetectionSource
import dev.bradonja.novacast.detect.StreamAnalysis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EpisodeNavigatorTest {
    private fun stream(id: String, verdict: CompatVerdict?, seconds: Double? = null, analysedMs: Long? = null) = DetectedStream(
        id, "https://cdn.x/$id.m3u8", StreamType.HLS, source = DetectionSource.NETWORK, pageUrl = "https://a.tld/redirected", durationSec = seconds,
        requestHeaders = mapOf("Referer" to "https://player.tld/"), analysis = verdict?.let { StreamAnalysis(it, StreamType.HLS, durationMs = analysedMs) },
    )

    @Test fun `only checked, castable and long enough videos are sent to the tv`() {
        assertNull(EpisodeNavigator.pick(emptyList()))
        assertNull(EpisodeNavigator.pick(listOf(stream("unchecked", null), stream("drm", CompatVerdict.BLOCKED_DRM), stream("dead", CompatVerdict.UNREACHABLE))))
        assertNull(EpisodeNavigator.pick(listOf(stream("ad", CompatVerdict.DIRECT, 20.0), stream("ad2", CompatVerdict.DIRECT, null, 30_000))))
        assertEquals("ep", EpisodeNavigator.pick(listOf(stream("ad", CompatVerdict.DIRECT, 20.0), stream("ep", CompatVerdict.NEEDS_PROXY, 1400.0)))!!.id)
        assertEquals("unknown", EpisodeNavigator.pick(listOf(stream("unknown", CompatVerdict.DIRECT)))!!.id)
    }

    @Test fun `media is filed under the episode page`() {
        val m = EpisodeNavigator.toMedia(stream("ep", CompatVerdict.DIRECT), EpisodeEntity(1, 1, 2, 5, null, "https://a.tld/show/staffel-2/folge-5"), "Show")
        assertEquals("Show · S2 · F5", m.title); assertEquals("https://a.tld/show/staffel-2/folge-5", m.historyKey); assertEquals("https://player.tld/", m.requestHeaders["Referer"])
        val info = EpisodeInfoParser.parse(m.pageTitle); assertEquals("Show", info.seriesTitle); assertEquals(2 to 5, info.season to info.episode)
        assertEquals("Folge 5", EpisodeEntity(1, 1, 0, 5, null, "u").label())
    }
}
