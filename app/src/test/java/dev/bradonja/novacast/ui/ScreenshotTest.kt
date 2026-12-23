package dev.bradonja.novacast.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import dev.bradonja.novacast.cast.CastConnectionState
import dev.bradonja.novacast.cast.CastDevice
import dev.bradonja.novacast.cast.CastError
import dev.bradonja.novacast.cast.PlaybackState
import dev.bradonja.novacast.cast.PlayerStatus
import dev.bradonja.novacast.core.CastableMedia
import dev.bradonja.novacast.core.Routing
import dev.bradonja.novacast.core.StreamType
import dev.bradonja.novacast.data.db.PlaylistWithCount
import dev.bradonja.novacast.detect.CompatIssue
import dev.bradonja.novacast.detect.CompatVerdict
import dev.bradonja.novacast.detect.DetectedStream
import dev.bradonja.novacast.detect.DetectionSource
import dev.bradonja.novacast.detect.StreamAnalysis
import dev.bradonja.novacast.playback.CastDiagnostics
import dev.bradonja.novacast.playback.DiagnosisAction
import dev.bradonja.novacast.playback.NowPlaying
import dev.bradonja.novacast.playback.QueueEntry
import dev.bradonja.novacast.playback.QueueState
import dev.bradonja.novacast.ui.components.DevicePickerContent
import dev.bradonja.novacast.ui.components.MiniPlayer
import dev.bradonja.novacast.ui.components.StreamSheetContent
import dev.bradonja.novacast.data.db.EpisodeEntity
import dev.bradonja.novacast.series.SeriesTile
import dev.bradonja.novacast.ui.library.EpisodeRow
import dev.bradonja.novacast.ui.library.SeriesContent
import dev.bradonja.novacast.ui.home.ContinueItem
import dev.bradonja.novacast.ui.home.HomeActions
import dev.bradonja.novacast.ui.home.HomeContent
import dev.bradonja.novacast.ui.home.HomeUiState
import dev.bradonja.novacast.ui.home.SiteItem
import dev.bradonja.novacast.ui.player.PlayerActions
import dev.bradonja.novacast.ui.player.PlayerContent
import dev.bradonja.novacast.ui.theme.Nova
import dev.bradonja.novacast.ui.theme.NovaTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders the main surfaces off-device so the design can be reviewed without a phone.
 * Images land in app/build/outputs/roborazzi/. These are visual checks, not behaviour tests.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h892dp-xxhdpi")
class ScreenshotTest {
    @get:Rule val compose = createComposeRule()

    private val tv = "Wohnzimmer TV"
    private val media = CastableMedia("m1", "https://cdn.example/ep12/master.m3u8", "Frieren · Folge 12", StreamType.HLS, pageUrl = "https://anime.example/frieren/folge-12")

    private fun shot(name: String, dark: Boolean = true, content: @Composable () -> Unit) {
        compose.setContent { NovaTheme(dark) { Box(Modifier.fillMaxSize().background(Nova.colors.bg)) { content() } } }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    private val homeState = HomeUiState(
        connection = CastConnectionState.Connected(tv),
        continueWatching = listOf(
            ContinueItem(1, "Frieren", "Folge 12 · anime.example · vor 2 Std.", null, 0.42f, "noch 14 Min."),
            ContinueItem(2, "Dark", "S2 · F5 · serien.example · gestern", null, 0.8f, "noch 9 Min."),
            ContinueItem(3, "Urlaubsvideo", "Lokale Datei · vor 3 Tagen", null, null, null),
        ),
        favorites = listOf("anime.example" to "Anime", "serien.example" to "Serien", "mediathek.example" to "Mediathek", "doku.example" to "Dokus", "live.example" to "Live TV")
            .map { (host, title) -> SiteItem("https://$host", title, null) },
        recentSites = listOf(SiteItem("https://news.example/video", "Nachrichten – Videos", null)),
        playlists = listOf(
            PlaylistWithCount(1, "Frieren Staffel 1", "", 0, 0, null, null, 28, null),
            PlaylistWithCount(2, "Samstagabend", "", 0, 0, null, null, 6, null),
            PlaylistWithCount(3, "Dokus", "", 0, 0, null, null, 1, null),
        ),
        series = listOf("Der lange Weg", "Nordlicht", "Hafenviertel", "Zeitlos").mapIndexed { i, t -> SeriesTile(i.toLong(), t, null, EpisodeEntity(1, 1, 1, i + 4, null, "u").takeIf { i != 2 }) },
    )

    private object NoHome : HomeActions {
        override fun openCast() = Unit; override fun openSettings() = Unit; override fun openSearch() = Unit
        override fun openSite(url: String) = Unit; override fun resume(id: Long) = Unit; override fun openPage(id: Long) = Unit
        override fun markCompleted(id: Long) = Unit; override fun removeFromHistory(id: Long) = Unit; override fun openPlaylist(id: Long) = Unit
        override fun showAllFavorites() = Unit; override fun showAllPlaylists() = Unit; override fun showHistory() = Unit
    }

    private object NoPlayer : PlayerActions {
        override fun close() = Unit; override fun playPause() = Unit; override fun seekTo(positionMs: Long) = Unit; override fun seekBy(deltaMs: Long) = Unit
        override fun next() = Unit; override fun previous() = Unit; override fun stop() = Unit; override fun setVolume(volume: Double) = Unit
        override fun toggleMute() = Unit; override fun openDevices() = Unit; override fun openQueue() = Unit; override fun openSubtitles() = Unit
        override fun openPage() = Unit; override fun diagnosis(action: DiagnosisAction) = Unit; override fun dismissDiagnosis() = Unit
    }

    @Test fun home_filled() = shot("home_filled") { HomeContent(homeState, NoHome) }
    @Test fun home_filled_light() = shot("home_filled_light", dark = false) { HomeContent(homeState, NoHome) }
    @Test fun home_empty() = shot("home_empty") { HomeContent(HomeUiState(), NoHome) }

    private val playing = PlaybackState(PlayerStatus.PLAYING, "m1", media.title, "anime.example", null, 9 * 60_000L + 41_000, 23 * 60_000L + 40_000, volume = 0.6, subtitleCount = 1)
    private val queue = QueueState(entries = listOf(QueueEntry("a", media), QueueEntry("b", media.copy(id = "m2", title = "Frieren · Folge 13"))), currentIndex = 0)

    @Test fun player_playing() = shot("player_playing") {
        PlayerContent(NowPlaying(media, Routing.DIRECT), playing, CastConnectionState.Connected(tv), queue, 10, NoPlayer)
    }

    @Test fun player_episode() = shot("player_episode") {
        PlayerContent(NowPlaying(media, Routing.DIRECT), playing, CastConnectionState.Connected(tv), QueueState(entries = queue.entries.take(1), currentIndex = 0), 10, NoPlayer, hasEpisodes = true, nextEpisode = "S1 · F13 · Der lange Weg")
    }

    @Test fun player_opening() = shot("player_opening") {
        PlayerContent(NowPlaying(), PlaybackState(), CastConnectionState.Connected(tv), QueueState(), 10, NoPlayer, openingEpisode = "Der lange Weg · S1 · F4")
    }

    @Test fun series() = shot("series") {
        val titles = listOf("Der Aufbruch", null, "Regen über der Stadt", "Ein sehr langer Folgentitel, der auf zwei Zeilen umbricht und trotzdem lesbar bleibt", "Wiedersehen", "Das Ende der Reise")
        val rows = titles.mapIndexed { i, t -> EpisodeRow(EpisodeEntity(i + 1L, 1, 1, i + 1, t, "https://a.tld/${i + 1}"), if (i == 2) 0.4f else null, i < 2, i == 2) }
        SeriesContent("Der lange Weg", null, listOf(0, 1, 2, 3), 1, rows, rows[2], false, {}, {}, {}, {}, {}, {})
    }

    @Test fun player_error() = shot("player_error") {
        val diagnosis = CastDiagnostics.afterFailure(null, Routing.DIRECT, 301, 2100)
        PlayerContent(NowPlaying(media, Routing.DIRECT, diagnosis = diagnosis), PlaybackState(), CastConnectionState.Connected(tv), queue, 10, NoPlayer)
    }

    @Test fun player_idle() = shot("player_idle") {
        PlayerContent(NowPlaying(), PlaybackState(), CastConnectionState.Disconnected(), QueueState(), 10, NoPlayer)
    }

    private fun stream(id: String, type: StreamType, analysis: StreamAnalysis?, playing: Boolean = false, duration: Double? = 1420.0, height: Int? = null) = DetectedStream(
        id = id, url = "https://cdn.example/$id", type = type, source = DetectionSource.BOTH, pageUrl = "https://anime.example/frieren/folge-12",
        pageTitle = "Frieren Folge 12 | Anime Example", durationSec = duration, height = height, isPlayingInPage = playing, analysis = analysis,
    )

    @Test fun stream_sheet() = shot("stream_sheet") {
        Column(Modifier.fillMaxWidth().background(Nova.colors.surface).padding(top = 20.dp)) {
            StreamSheetContent(
                listOf(
                    stream("a", StreamType.HLS, StreamAnalysis(CompatVerdict.DIRECT, StreamType.HLS, maxHeight = 1080), playing = true),
                    stream("b", StreamType.MP4, StreamAnalysis(CompatVerdict.NEEDS_PROXY, StreamType.MP4, issues = setOf(CompatIssue.NEEDS_REFERER)), height = 720),
                    stream("c", StreamType.HLS, null, duration = null),
                    stream("d", StreamType.DASH, StreamAnalysis(CompatVerdict.BLOCKED_DRM, StreamType.DASH, drmSystem = "Widevine")),
                ),
                tv, {}, {}, {}, {}, {},
            )
        }
    }

    @Test fun stream_sheet_empty() = shot("stream_sheet_empty") {
        Column(Modifier.fillMaxWidth().background(Nova.colors.surface).padding(top = 20.dp)) { StreamSheetContent(emptyList(), null, {}, {}, {}, {}, {}) }
    }

    @Test fun device_picker() = shot("device_picker") {
        Column(Modifier.fillMaxWidth().background(Nova.colors.surface).padding(top = 20.dp)) {
            DevicePickerContent(
                CastConnectionState.Connecting("Schlafzimmer"),
                listOf(CastDevice("1", tv, "Chromecast with Google TV"), CastDevice("2", "Schlafzimmer", "Google TV Streamer", isConnecting = true)),
                "Frieren · Folge 12", {}, {}, {},
            )
        }
    }

    @Test fun device_picker_error() = shot("device_picker_error") {
        Column(Modifier.fillMaxWidth().background(Nova.colors.surface).padding(top = 20.dp)) {
            DevicePickerContent(
                CastConnectionState.Disconnected(CastError("Keine Antwort vom Gerät", "„$tv“ hat nicht rechtzeitig geantwortet. Prüfe, ob der Fernseher an ist und im selben WLAN hängt, und versuche es erneut.")),
                listOf(CastDevice("1", tv, "Chromecast with Google TV")), null, {}, {}, {},
            )
        }
    }

    @Test fun mini_player() = shot("mini_player") {
        Column(Modifier.padding(top = 40.dp)) { MiniPlayer(NowPlaying(media, Routing.PHONE_PROXY), playing, tv, true, {}, {}, {}) }
    }
}
