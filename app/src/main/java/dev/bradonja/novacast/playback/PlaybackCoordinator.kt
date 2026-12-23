package dev.bradonja.novacast.playback

import android.net.Uri
import dev.bradonja.novacast.cast.CastConnectionState
import dev.bradonja.novacast.cast.CastSessionController
import dev.bradonja.novacast.cast.MediaPlaybackController
import dev.bradonja.novacast.cast.PlaybackEvent
import dev.bradonja.novacast.cast.PlayerStatus
import dev.bradonja.novacast.core.CastableMedia
import dev.bradonja.novacast.core.EpisodeInfoParser
import dev.bradonja.novacast.core.Routing
import dev.bradonja.novacast.core.SubtitleTrack
import dev.bradonja.novacast.core.TimeFormat
import dev.bradonja.novacast.data.PlaybackHistoryRepository
import dev.bradonja.novacast.data.PlaylistRepository
import dev.bradonja.novacast.data.QueueStore
import dev.bradonja.novacast.data.RoutingMode
import dev.bradonja.novacast.data.Settings
import dev.bradonja.novacast.data.WatchProgress
import dev.bradonja.novacast.data.WatchProgressSync
import dev.bradonja.novacast.detect.CompatVerdict
import dev.bradonja.novacast.detect.StreamAnalysis
import dev.bradonja.novacast.detect.StreamCompatibilityAnalyzer
import dev.bradonja.novacast.server.LocalServerController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

enum class PlayMode { NOW, NEXT, LAST }

data class NowPlaying(
    val media: CastableMedia? = null,
    val routing: Routing? = null,
    /** True from the tap until the TV has accepted (or refused) the stream. */
    val preparing: Boolean = false,
    /** Something is waiting for a device to be chosen. */
    val pending: CastableMedia? = null,
    val diagnosis: CastDiagnosis? = null,
    val subtitles: List<SubtitleTrack> = emptyList(),
    val analysis: StreamAnalysis? = null,
)

sealed interface PlaybackUiEvent {
    /** No TV is connected yet: show the device picker. The pending item starts once connected. */
    data object PickDevice : PlaybackUiEvent
    data class Message(val text: String, val actionLabel: String? = null, val action: (() -> Unit)? = null) : PlaybackUiEvent
    data class OpenPage(val url: String) : PlaybackUiEvent
}

/**
 * The one place that turns "play this" into something happening on the TV: it checks the stream,
 * picks the route (direct, relayed, local file), loads it, keeps the queue moving and writes the
 * watch history.
 *
 * Runs on the main dispatcher of [scope].
 */
class PlaybackCoordinator(
    private val scope: CoroutineScope,
    private val session: CastSessionController,
    private val player: MediaPlaybackController,
    val queue: QueueManager,
    private val queueStore: QueueStore,
    private val history: PlaybackHistoryRepository,
    private val playlists: PlaylistRepository,
    private val analyzer: StreamCompatibilityAnalyzer,
    private val server: LocalServerController,
    private val settings: StateFlow<Settings>,
    private val sync: WatchProgressSync = WatchProgressSync.None,
) {
    private val _nowPlaying = MutableStateFlow(NowPlaying())
    val nowPlaying: StateFlow<NowPlaying> = _nowPlaying.asStateFlow()

    private val _events = MutableSharedFlow<PlaybackUiEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<PlaybackUiEvent> = _events.asSharedFlow()

    private var startJob: Job? = null
    private var lastSavedPosition = -1L
    private var lastSaveAt = 0L
    private var currentEntryId: String? = null

    init {
        scope.launch { session.state.collect(::onConnection) }
        scope.launch { player.events.collect(::onPlaybackEvent) }
        scope.launch { player.state.collect { saveProgress(force = it.status == PlayerStatus.PAUSED) } }
        // Persist the queue, but not the initial value it was restored from.
        scope.launch { queue.state.drop(1).collect { queueStore.save(it) } }
    }

    // region entry points

    fun play(media: CastableMedia, mode: PlayMode = PlayMode.NOW) {
        when (mode) {
            PlayMode.NOW -> start(queue.playNow(media))
            PlayMode.NEXT -> {
                queue.playNext(media)
                afterQueued("Als Nächstes: ${media.title}")
            }
            PlayMode.LAST -> {
                queue.addLast(media)
                afterQueued("Zur Warteschlange hinzugefügt")
            }
        }
    }

    /** Queueing while nothing plays should not strand the item: start it right away if a TV is connected. */
    private fun afterQueued(message: String) {
        if (session.state.value.isConnected && !player.state.value.hasMedia && !_nowPlaying.value.preparing && queue.state.value.current == null) {
            queue.next(userInitiated = true)?.let(::start)
        } else {
            _events.tryEmit(PlaybackUiEvent.Message(message))
        }
    }

    /** Replaces the queue with [items] and starts at [startIndex]. */
    fun playAll(items: List<CastableMedia>, startIndex: Int = 0) {
        val entry = queue.replace(items, startIndex)
        if (entry == null) {
            _events.tryEmit(PlaybackUiEvent.Message("Diese Playlist enthält keine abspielbaren Videos."))
            return
        }
        start(entry)
    }

    /** Continues a history entry where it stopped. Falls back to the page when the stream link is gone. */
    fun resume(media: CastableMedia) = start(queue.playNow(media), fromHistory = true)

    /** Asked when the queue has nothing more; returns true when it found something to go on with. */
    var onQueueEnd: () -> Boolean = { false }

    fun next() {
        val entry = queue.next(userInitiated = true)
        if (entry != null) start(entry) else if (!onQueueEnd()) _events.tryEmit(PlaybackUiEvent.Message("Ende der Warteschlange"))
    }
    fun previous() {
        val position = player.state.value.positionMs ?: 0
        if (position > RESTART_THRESHOLD_MS || !queue.state.value.hasPrevious) player.seekTo(0) else queue.previous()?.let(::start)
    }
    fun jumpTo(entryId: String) { queue.jumpTo(entryId)?.let(::start) }

    fun stop() {
        saveProgress(force = true)
        startJob?.cancel()
        player.stop()
        queue.clearCurrent()
        currentEntryId = null
        server.stop()
        _nowPlaying.value = NowPlaying()
    }

    fun dismissDiagnosis() { _nowPlaying.value = _nowPlaying.value.copy(diagnosis = null) }
    fun cancelPending() { _nowPlaying.value = _nowPlaying.value.copy(pending = null) }

    fun retry() { queue.state.value.current?.let { start(it, recheck = true) } }
    fun retryViaPhone() { queue.state.value.current?.let { start(it, forceRouting = Routing.PHONE_PROXY) } }
    fun reopenPage() {
        val page = (_nowPlaying.value.media ?: queue.state.value.current?.media)?.pageUrl ?: return
        dismissDiagnosis()
        _events.tryEmit(PlaybackUiEvent.OpenPage(page))
    }

    /** Adds a subtitle (already WebVTT text) from a file the user chose and switches it on. */
    fun addSubtitle(label: String, vtt: String) {
        val now = _nowPlaying.value
        val media = now.media ?: return
        val entry = queue.state.value.current ?: return
        if (!server.ensureStarted(allowedClient())) {
            _events.tryEmit(PlaybackUiEvent.Message("Untertitel brauchen eine WLAN-Verbindung des Handys."))
            return
        }
        val url = server.serveText(vtt, "text/vtt", "untertitel.vtt") ?: return
        val tracks = now.subtitles + SubtitleTrack(url, label, local = true)
        // Tracks are fixed at load time on the Default Media Receiver, so reload at the current position.
        start(entry.copy(media = media), forceRouting = now.routing, startAt = player.state.value.positionMs, subtitles = tracks, activeSubtitle = tracks.lastIndex, keepServer = true)
    }

    // endregion

    private fun start(
        entry: QueueEntry,
        forceRouting: Routing? = null,
        startAt: Long? = null,
        fromHistory: Boolean = false,
        subtitles: List<SubtitleTrack>? = null,
        activeSubtitle: Int? = null,
        keepServer: Boolean = false,
        recheck: Boolean = false,
    ) {
        val media = entry.media
        if (!session.state.value.isConnected) {
            _nowPlaying.value = _nowPlaying.value.copy(pending = media, diagnosis = null)
            _events.tryEmit(PlaybackUiEvent.PickDevice)
            return
        }
        saveProgress(force = true)
        startJob?.cancel()
        startJob = scope.launch {
            currentEntryId = entry.entryId
            _nowPlaying.value = NowPlaying(media = media, preparing = true)
            val prefs = settings.value

            var analysis: StreamAnalysis? = null
            var routing = forceRouting ?: Routing.DIRECT
            var dropTracks = false
            val loadUrl: String?

            if (media.isLocalFile) {
                routing = Routing.LOCAL_FILE
                loadUrl = if (server.ensureStarted(allowedClient())) server.serveContent(Uri.parse(media.url), media.mimeType) else null
                if (loadUrl == null) return@launch fail(media, routing, CastDiagnosis(
                    "Datei kann nicht gesendet werden",
                    "Lokale Dateien liefert das Handy selbst aus. Dafür muss es im selben WLAN wie der Fernseher sein und die Datei noch vorhanden sein.",
                    listOf(DiagnosisAction.CHECK_NETWORK),
                ))
            } else {
                analysis = withTimeoutOrNull(ANALYSIS_TIMEOUT_MS) {
                    withContext(Dispatchers.IO) { runCatching {
                        if (recheck) analyzer.analyze(media.url, media.type, media.requestHeaders) else analyzer.analyzeRecent(media.url, media.type, media.requestHeaders)
                    }.getOrNull() }
                }
                analysis?.let(CastDiagnostics::beforeCast)?.let { diagnosis ->
                    // A dead link from the history is expected: go back to the page for a fresh one.
                    if (fromHistory && analysis.verdict == CompatVerdict.UNREACHABLE && media.pageUrl != null) {
                        _nowPlaying.value = NowPlaying()
                        queue.remove(entry.entryId)
                        _events.tryEmit(PlaybackUiEvent.Message("Der gespeicherte Link ist abgelaufen. Die Seite wird neu geöffnet."))
                        _events.tryEmit(PlaybackUiEvent.OpenPage(media.pageUrl))
                        return@launch
                    }
                    return@launch fail(media, routing, diagnosis, analysis)
                }
                if (forceRouting == null) {
                    routing = when (prefs.routingMode) {
                        RoutingMode.DIRECT -> Routing.DIRECT
                        RoutingMode.PHONE -> Routing.PHONE_PROXY
                        RoutingMode.AUTO -> if (analysis?.verdict == CompatVerdict.NEEDS_PROXY) Routing.PHONE_PROXY else Routing.DIRECT
                    }
                }
                // With text tracks the receiver fetches the video itself with CORS, so even a plain MP4
                // fails if its server does not allow that. Relaying fixes it; "always direct" goes without subtitles.
                val hasTracks = subtitles != null || playableTracks(media, analysis).isNotEmpty()
                if (hasTracks && routing == Routing.DIRECT && analysis?.corsOpen == false) {
                    if (subtitles != null || (forceRouting == null && prefs.routingMode == RoutingMode.AUTO)) routing = Routing.PHONE_PROXY else dropTracks = true
                }
                if (!keepServer && routing == Routing.DIRECT) server.stop()
                loadUrl = if (routing == Routing.PHONE_PROXY) {
                    if (server.ensureStarted(allowedClient())) server.relay(media.url, media.requestHeaders) else null
                } else media.url
                if (loadUrl == null) return@launch fail(media, routing, CastDiagnosis(
                    "Weiterleitung nicht möglich",
                    "Dieser Stream muss über das Handy laufen. Dafür muss das Handy im selben WLAN wie der Fernseher sein.",
                    listOf(DiagnosisAction.CHECK_NETWORK, DiagnosisAction.RETRY),
                ), analysis)
            }

            val enriched = media.copy(
                type = analysis?.type?.takeIf { it != dev.bradonja.novacast.core.StreamType.UNKNOWN } ?: media.type,
                mimeType = analysis?.mimeType ?: media.mimeType,
                isLive = analysis?.isLive ?: media.isLive,
                durationMs = analysis?.durationMs ?: media.durationMs,
            )
            val previous = withContext(Dispatchers.IO) { history.get(media.historyKey) }
            val resumeAt = startAt ?: PlaybackHistoryRepository.resumePosition(previous).takeIf { prefs.autoResume || fromHistory }
            val tracks = subtitles ?: if (dropTracks) emptyList() else prepareSubtitles(playableTracks(media, analysis), routing)

            val result = player.load(enriched, loadUrl, tracks, activeSubtitle, resumeAt, analysis?.hlsSegmentFormat)
            if (!result.success) {
                return@launch fail(enriched, routing, CastDiagnostics.afterFailure(analysis, routing, result.detailedErrorCode, result.statusCode), analysis)
            }
            _nowPlaying.value = NowPlaying(media = enriched, routing = routing, subtitles = tracks, analysis = analysis)
            lastSavedPosition = -1
            withContext(Dispatchers.IO) {
                history.recordStart(enriched, session.state.value.deviceNameOrNull)
                media.playlistId?.let { playlists.markPlayed(it, media.playlistItemId) }
            }
            if (resumeAt != null && startAt == null) {
                _events.tryEmit(PlaybackUiEvent.Message("Fortgesetzt bei ${TimeFormat.clock(resumeAt)}", "Von vorn") { player.seekTo(0) })
            }
        }
    }

    /** Remote subtitle files need CORS on the receiver; when the stream is relayed, relay them as well. */
    private fun prepareSubtitles(tracks: List<SubtitleTrack>, routing: Routing): List<SubtitleTrack> =
        tracks.map { track ->
            if (routing == Routing.PHONE_PROXY && !track.local) track.copy(url = server.relay(track.url, emptyMap()) ?: track.url) else track
        }

    /** Side-loaded WebVTT files only. Renditions inside an HLS manifest are handled by the receiver itself. */
    private fun playableTracks(media: CastableMedia, analysis: StreamAnalysis?): List<SubtitleTrack> =
        (media.subtitles + analysis?.subtitles.orEmpty()).distinctBy { it.url }
            .filter { it.url.substringBefore('?').endsWith(".vtt", true) || it.local }.take(MAX_SUBTITLES)

    private fun fail(media: CastableMedia, routing: Routing, diagnosis: CastDiagnosis, analysis: StreamAnalysis? = null) {
        _nowPlaying.value = NowPlaying(media = media, routing = routing, diagnosis = diagnosis, analysis = analysis)
    }

    private fun allowedClient() = session.deviceAddress.takeIf { settings.value.restrictServerToTv }

    private fun onConnection(state: CastConnectionState) {
        when (state) {
            is CastConnectionState.Connected -> {
                val pending = _nowPlaying.value.pending
                if (pending != null) {
                    _nowPlaying.value = _nowPlaying.value.copy(pending = null)
                    queue.state.value.entries.lastOrNull { it.media.id == pending.id }?.let { queue.jumpTo(it.entryId)?.let(::start) }
                } else if (_nowPlaying.value.media == null) {
                    // App restart with a session that survived: show what the TV is already playing.
                    val id = player.state.value.mediaId
                    queue.state.value.entries.firstOrNull { it.media.id == id }?.let { entry ->
                        currentEntryId = entry.entryId
                        _nowPlaying.value = NowPlaying(media = entry.media)
                    }
                }
            }
            is CastConnectionState.Disconnected -> {
                startJob?.cancel()
                server.stop()
                currentEntryId = null
                _nowPlaying.value = NowPlaying(pending = _nowPlaying.value.pending)
            }
            else -> Unit
        }
    }

    private fun onPlaybackEvent(event: PlaybackEvent) {
        val now = _nowPlaying.value
        val media = now.media ?: return
        if (event is PlaybackEvent.Finished && event.mediaId != null && event.mediaId != media.id) return
        when (event) {
            is PlaybackEvent.Finished -> {
                scope.launch(Dispatchers.IO) {
                    history.markCompleted(media.historyKey)
                    report(media, null, null, completed = true)
                }
                val next = queue.next(userInitiated = false)
                if (next != null) start(next) else {
                    if (queue.state.value.autoAdvance) onQueueEnd()
                    queue.clearCurrent()
                    server.stop()
                    _nowPlaying.value = NowPlaying()
                }
            }
            is PlaybackEvent.Failed -> {
                val routing = now.routing ?: Routing.DIRECT
                _nowPlaying.value = now.copy(diagnosis = CastDiagnostics.afterFailure(now.analysis, routing, event.detailedErrorCode, null))
            }
        }
    }

    /** Writes the position the TV reported. Throttled; forced on pause, stop and item change. */
    private fun saveProgress(force: Boolean) {
        val media = _nowPlaying.value.media ?: return
        val state = player.state.value
        if (state.mediaId != media.id || media.isLive) return
        val position = state.positionMs ?: return
        val nowMs = System.currentTimeMillis()
        if (!force && (nowMs - lastSaveAt < SAVE_INTERVAL_MS || position == lastSavedPosition)) return
        if (position == lastSavedPosition) return
        lastSavedPosition = position
        lastSaveAt = nowMs
        val duration = state.durationMs
        scope.launch(Dispatchers.IO) {
            history.updateProgress(media.historyKey, position, duration)
            report(media, position, duration, PlaybackHistoryRepository.isComplete(position, duration))
        }
    }

    private suspend fun report(media: CastableMedia, position: Long?, duration: Long?, completed: Boolean) {
        if (!sync.isConnected) return
        runCatching { sync.onProgress(WatchProgress(media.title, EpisodeInfoParser.parse(media.pageTitle ?: media.title, media.pageUrl), media.pageUrl, position, duration, completed)) }
    }

    private companion object {
        const val ANALYSIS_TIMEOUT_MS = 9000L
        const val SAVE_INTERVAL_MS = 10_000L
        const val RESTART_THRESHOLD_MS = 5000L
        const val MAX_SUBTITLES = 8
    }
}
