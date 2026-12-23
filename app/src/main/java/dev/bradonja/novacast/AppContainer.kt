package dev.bradonja.novacast

import android.content.Context
import dev.bradonja.novacast.browser.WebBrowserManager
import dev.bradonja.novacast.cast.CastConnectionState
import dev.bradonja.novacast.cast.CastDeviceManager
import dev.bradonja.novacast.cast.CastSessionController
import dev.bradonja.novacast.cast.MediaPlaybackController
import dev.bradonja.novacast.data.BackupManager
import dev.bradonja.novacast.data.BookmarkRepository
import dev.bradonja.novacast.data.BrowserHistoryRepository
import dev.bradonja.novacast.data.FaviconStore
import dev.bradonja.novacast.data.PlaybackHistoryRepository
import dev.bradonja.novacast.data.PlaylistRepository
import dev.bradonja.novacast.data.QueueStore
import dev.bradonja.novacast.data.Settings
import dev.bradonja.novacast.data.SettingsRepository
import dev.bradonja.novacast.data.db.NovaDatabase
import dev.bradonja.novacast.detect.OkHttpProbe
import dev.bradonja.novacast.detect.StreamCompatibilityAnalyzer
import dev.bradonja.novacast.detect.VideoDetectionEngine
import dev.bradonja.novacast.playback.PlaybackCoordinator
import dev.bradonja.novacast.playback.QueueManager
import dev.bradonja.novacast.series.EpisodeNavigator
import dev.bradonja.novacast.series.SeriesImporter
import dev.bradonja.novacast.series.SeriesRepository
import dev.bradonja.novacast.server.LocalServerController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient

/** Hand-wired object graph. Small enough that a DI framework would only add indirection. */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val database = NovaDatabase.create(appContext)
    val settingsRepository = SettingsRepository(appContext)
    val settings: StateFlow<Settings> = settingsRepository.settings.stateIn(scope, SharingStarted.Eagerly, Settings())

    val bookmarks = BookmarkRepository(database)
    val playlists = PlaylistRepository(database)
    val watchHistory = PlaybackHistoryRepository(database)
    val browserHistory = BrowserHistoryRepository(database)
    val favicons = FaviconStore(appContext)
    val backup = BackupManager(database, settingsRepository)

    /** No cookie jar, no cache: this client only probes and relays streams. */
    private val httpClient = OkHttpClient.Builder().build()
    val analyzer = StreamCompatibilityAnalyzer(probe = OkHttpProbe(httpClient))
    val detection = VideoDetectionEngine()

    val devices = CastDeviceManager(appContext)
    val session = CastSessionController(appContext, devices, scope)
    val player = MediaPlaybackController(session, scope)
    val server = LocalServerController(appContext, httpClient)

    private val queueStore = QueueStore(appContext)
    // Read once at start-up; the file is a few kilobytes.
    val queue = QueueManager(runBlocking { queueStore.load() })

    val playback = PlaybackCoordinator(scope, session, player, queue, queueStore, watchHistory, playlists, analyzer, server, settings)
    val browser = WebBrowserManager(appContext, detection, analyzer, browserHistory, bookmarks, favicons, database.tabs(), scope, settings)

    val series = SeriesRepository(database)
    val seriesImport = SeriesImporter(scope, series, read = browser::readEpisodes)
    val episodes = EpisodeNavigator(scope, browser, detection, playback, series)

    init {
        scope.launch {
            session.state.filterIsInstance<CastConnectionState.Connected>().map { it.deviceName }.distinctUntilChanged()
                .collect { name -> settingsRepository.update { it.copy(lastDevice = name) } }
        }
    }
}
