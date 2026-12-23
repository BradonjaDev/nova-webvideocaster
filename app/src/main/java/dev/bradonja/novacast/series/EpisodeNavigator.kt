package dev.bradonja.novacast.series

import dev.bradonja.novacast.browser.WebBrowserManager
import dev.bradonja.novacast.core.CastableMedia
import dev.bradonja.novacast.data.db.EpisodeEntity
import dev.bradonja.novacast.detect.DetectedStream
import dev.bradonja.novacast.detect.VideoDetectionEngine
import dev.bradonja.novacast.playback.PlaybackCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** An episode whose page is open and whose video has not shown up yet. */
data class OpeningEpisode(val episode: EpisodeEntity, val seriesTitle: String, val needsTap: Boolean = false, val tabId: String = "")

/**
 * Plays episodes by opening their page and handing the first real video found there to the TV.
 * The page works out of sight; the app presses its play button for the user, a few times at most.
 * Only if that does not help, or the page wants to know whether a human is there, is it shown.
 */
class EpisodeNavigator(
    private val scope: CoroutineScope,
    private val browser: WebBrowserManager,
    private val detection: VideoDetectionEngine,
    private val playback: PlaybackCoordinator,
    private val repository: SeriesRepository,
) {
    private val _opening = MutableStateFlow<OpeningEpisode?>(null)
    val opening: StateFlow<OpeningEpisode?> = _opening.asStateFlow()

    private val _current = MutableStateFlow<EpisodeContext?>(null)

    /** The episode on the TV with its neighbours, or null when something else is playing. */
    val current: StateFlow<EpisodeContext?> = _current.asStateFlow()

    private val _showPage = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** The page needs the user's tap: bring the browser to the front. */
    val showPage: SharedFlow<Unit> = _showPage.asSharedFlow()

    private val _casting = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** The video was found and handed over: the player takes it from here. */
    val casting: SharedFlow<Unit> = _casting.asSharedFlow()

    private var job: Job? = null
    private var tabId: String? = null

    init {
        playback.onQueueEnd = { playNext() }
        scope.launch { playback.nowPlaying.map { it.media?.pageUrl }.distinctUntilChanged().collect(::onMedia) }
        // The list may be read after the video started; look again when it arrives.
        scope.launch { browser.episodePages.collect { if (_current.value == null) onMedia(playback.nowPlaying.value.media?.pageUrl) } }
    }

    private suspend fun onMedia(pageUrl: String?) {
        if (pageUrl == null) { _current.value = null; return }
        val url = EpisodeParser.normalize(pageUrl)
        // Watching an episode is what puts its series into the library.
        browser.episodePages.value.values.firstOrNull { page -> page.episodes.any { it.url == url } }
            ?.let { withContext(Dispatchers.IO) { repository.save(it) } }
        val context = withContext(Dispatchers.IO) { repository.context(url)?.also { repository.touch(it.series.id) } }
        _current.value = context
        if (context != null && context.next == null) loadFollowingSeason(context, url)
    }

    /** At the end of a season, reads the next season's page so that "next" can go on. */
    private fun loadFollowingSeason(context: EpisodeContext, url: String) {
        scope.launch {
            val seasonUrl = withContext(Dispatchers.IO) { repository.seasonUrl(context.series.id, context.current.season + 1) } ?: return@launch
            val page = browser.readEpisodes(seasonUrl)?.takeIf { it.key == context.series.seriesKey } ?: return@launch
            withContext(Dispatchers.IO) { repository.save(page) }
            if (_current.value?.current?.id == context.current.id) _current.value = withContext(Dispatchers.IO) { repository.context(url) }
        }
    }

    /** Returns false when there is no next episode. */
    fun playNext(): Boolean {
        val context = _current.value ?: return false
        open(context.next ?: return false, context.series.title)
        return true
    }

    /** Opens [url] as an episode if it is one. Returns false for ordinary pages. */
    suspend fun openPage(url: String): Boolean {
        val context = withContext(Dispatchers.IO) { repository.context(url) } ?: return false
        open(context.current, context.series.title)
        return true
    }

    fun open(episode: EpisodeEntity, seriesTitle: String) {
        cancel()
        val previousTab = tabId
        // Always a fresh tab: nothing the previous page still loads can be mistaken for this episode.
        val id = browser.openWatched(episode.url)
        tabId = id
        previousTab?.let(browser::closeTab)
        _opening.value = OpeningEpisode(episode, seriesTitle, tabId = id)
        job = scope.launch {
            var waited = 0L
            var presses = 0
            while (waited < GIVE_UP_MS) {
                delay(POLL_MS); waited += POLL_MS
                if (browser.tabs.value.none { it.id == id }) break
                val stream = pick(detection.streamsFor(id))
                if (stream != null) {
                    // Let slower, better candidates (e.g. the master playlist) arrive before deciding.
                    delay(SETTLE_MS)
                    cast(pick(detection.streamsFor(id)) ?: stream, episode, seriesTitle)
                    browser.unload(id)
                    _casting.tryEmit(Unit)
                    break
                }
                if (_opening.value?.needsTap != false) continue
                var askUser = waited >= SHOW_PAGE_AFTER_MS
                // Once the page has requested a video, pressing again would only pause it.
                if (!askUser && presses < PRESS_AT_MS.size && waited >= PRESS_AT_MS[presses] && !detection.hasCandidates(id)) {
                    presses++
                    askUser = browser.pressPlay(id).needsUser
                }
                if (askUser) {
                    browser.selectTab(id)
                    _opening.value = _opening.value?.copy(needsTap = true)
                    _showPage.tryEmit(Unit)
                }
            }
            finish()
        }
    }

    fun cancel() {
        job?.cancel()
        tabId?.let(browser::release)
        finish()
    }

    private fun finish() {
        _opening.value = null
        browser.watch(null)
    }

    private fun cast(stream: DetectedStream, episode: EpisodeEntity, seriesTitle: String) = playback.play(toMedia(stream, episode, seriesTitle))

    companion object {
        private const val POLL_MS = 500L
        private const val SETTLE_MS = 1500L
        /** The first tap often only clears an overlay, hence more than one try. */
        private val PRESS_AT_MS = longArrayOf(3000, 6000, 9500, 13_000)
        private const val SHOW_PAGE_AFTER_MS = 20_000L
        private const val GIVE_UP_MS = 10 * 60_000L
        private const val MIN_EPISODE_SECONDS = 120.0

        /** The best stream that is checked, castable and not obviously an advert. The list is already ranked. */
        fun pick(streams: List<DetectedStream>): DetectedStream? =
            streams.firstOrNull { it.analysis?.castable == true && (it.durationSec == null || it.durationSec >= MIN_EPISODE_SECONDS) && (it.analysis.durationMs ?: Long.MAX_VALUE) >= MIN_EPISODE_SECONDS * 1000 }

        /** Filed under the episode's page, so history, resume and "next" find it again. */
        fun toMedia(stream: DetectedStream, episode: EpisodeEntity, seriesTitle: String): CastableMedia =
            stream.toMedia().copy(title = "$seriesTitle · ${episode.label()}", pageUrl = episode.url, pageTitle = "$seriesTitle " + (if (episode.season > 0) "S${episode.season}E${episode.number}" else "Folge ${episode.number}"))
    }
}
