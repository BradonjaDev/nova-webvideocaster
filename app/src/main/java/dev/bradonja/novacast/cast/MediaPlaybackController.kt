package dev.bradonja.novacast.cast

import android.net.Uri
import com.google.android.gms.cast.Cast
import com.google.android.gms.cast.HlsSegmentFormat as CastHlsSegmentFormat
import com.google.android.gms.cast.HlsVideoSegmentFormat
import com.google.android.gms.cast.MediaError
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaSeekOptions
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.MediaTrack
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import com.google.android.gms.common.images.WebImage
import dev.bradonja.novacast.core.CastableMedia
import dev.bradonja.novacast.core.StreamType
import dev.bradonja.novacast.core.SubtitleTrack
import dev.bradonja.novacast.core.UrlUtils
import dev.bradonja.novacast.detect.HlsSegmentFormat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import kotlin.coroutines.resume

enum class PlayerStatus { IDLE, LOADING, BUFFERING, PLAYING, PAUSED }

/** What the TV reports. Position and duration stay null until the receiver has actually sent them. */
data class PlaybackState(
    val status: PlayerStatus = PlayerStatus.IDLE,
    val mediaId: String? = null,
    val title: String? = null,
    val subtitle: String? = null,
    val artworkUrl: String? = null,
    val positionMs: Long? = null,
    val durationMs: Long? = null,
    val isLive: Boolean = false,
    val volume: Double? = null,
    val muted: Boolean = false,
    /** Index into the subtitle list given at load time, or null when captions are off. */
    val activeSubtitle: Int? = null,
    val subtitleCount: Int = 0,
) {
    val hasMedia: Boolean get() = status != PlayerStatus.IDLE
    val isPlaying: Boolean get() = status == PlayerStatus.PLAYING || status == PlayerStatus.BUFFERING || status == PlayerStatus.LOADING
}

sealed interface PlaybackEvent {
    data class Finished(val mediaId: String?) : PlaybackEvent
    data class Failed(val mediaId: String?, val detailedErrorCode: Int?, val reason: String?) : PlaybackEvent
}

data class LoadResult(val success: Boolean, val statusCode: Int? = null, val detailedErrorCode: Int? = null)

/** Maps the receiver's raw player state to ours. Kept free of framework objects so it can be unit-tested. */
object PlayerStateMapper {
    enum class End { FINISHED, ERROR, OTHER }

    fun status(playerState: Int): PlayerStatus = when (playerState) {
        MediaStatus.PLAYER_STATE_PLAYING -> PlayerStatus.PLAYING
        MediaStatus.PLAYER_STATE_PAUSED -> PlayerStatus.PAUSED
        MediaStatus.PLAYER_STATE_BUFFERING -> PlayerStatus.BUFFERING
        MediaStatus.PLAYER_STATE_LOADING -> PlayerStatus.LOADING
        else -> PlayerStatus.IDLE
    }

    /** Why playback ended, or null while something is still loaded. */
    fun end(playerState: Int, idleReason: Int): End? {
        if (playerState != MediaStatus.PLAYER_STATE_IDLE) return null
        return when (idleReason) {
            MediaStatus.IDLE_REASON_FINISHED -> End.FINISHED
            MediaStatus.IDLE_REASON_ERROR -> End.ERROR
            else -> End.OTHER
        }
    }
}

/**
 * Remote control for whatever the connected receiver is playing. The phone never touches the
 * media itself here: it tells the TV what to load and then mirrors the TV's status.
 *
 * Main-thread only.
 */
class MediaPlaybackController(sessionController: CastSessionController, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<PlaybackEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<PlaybackEvent> = _events.asSharedFlow()

    private var session: CastSession? = null
    private var client: RemoteMediaClient? = null
    private var lastMediaId: String? = null
    private var hadMedia = false
    private var lastMediaError: MediaError? = null
    private var loading = false

    private val callback = object : RemoteMediaClient.Callback() {
        override fun onStatusUpdated() = sync()
        override fun onMetadataUpdated() = sync()
        override fun onMediaError(error: MediaError) { lastMediaError = error }
    }
    private val progress = RemoteMediaClient.ProgressListener { position, duration ->
        if (_state.value.hasMedia) {
            _state.value = _state.value.copy(positionMs = position.takeIf { it >= 0 }, durationMs = duration.takeIf { it > 0 })
        }
    }
    private val castListener = object : Cast.Listener() {
        override fun onVolumeChanged() = syncVolume()
    }

    init {
        scope.launch { sessionController.session.collect(::attach) }
    }

    private fun attach(newSession: CastSession?) {
        if (newSession === session) return
        client?.let { it.unregisterCallback(callback); it.removeProgressListener(progress) }
        session?.removeCastListener(castListener)
        session = newSession
        client = newSession?.remoteMediaClient
        if (newSession == null) {
            hadMedia = false
            _state.value = PlaybackState()
            return
        }
        newSession.addCastListener(castListener)
        client?.let { it.registerCallback(callback); it.addProgressListener(progress, PROGRESS_INTERVAL_MS) }
        sync()
        syncVolume()
    }

    /**
     * Loads [media] on the TV from [loadUrl] (which differs from `media.url` when the stream is
     * relayed or served by the phone). Suspends until the receiver accepted or rejected the request.
     */
    suspend fun load(
        media: CastableMedia,
        loadUrl: String,
        subtitles: List<SubtitleTrack> = emptyList(),
        activeSubtitle: Int? = null,
        startPositionMs: Long? = null,
        hlsSegmentFormat: HlsSegmentFormat? = null,
    ): LoadResult {
        val remote = client ?: return LoadResult(false)
        val request = MediaLoadRequestData.Builder()
            .setMediaInfo(buildMediaInfo(media, loadUrl, subtitles, hlsSegmentFormat))
            .setAutoplay(true)
            // Left unset otherwise: 0 would send a live stream to the start of its window instead of the live edge.
            .apply { startPositionMs?.takeIf { it > 0 && !media.isLive }?.let(::setCurrentTime) }
            .setActiveTrackIds(activeSubtitle?.takeIf { it in subtitles.indices }?.let { longArrayOf(trackId(it)) })
            .build()
        lastMediaError = null
        lastMediaId = media.id
        loading = true
        _state.value = _state.value.copy(
            status = PlayerStatus.LOADING, mediaId = media.id, title = media.title, subtitle = UrlUtils.displayHost(media.pageUrl ?: media.url),
            artworkUrl = media.artworkUrl, positionMs = null, durationMs = null, isLive = media.isLive,
            activeSubtitle = activeSubtitle, subtitleCount = subtitles.size,
        )
        val result = withTimeoutOrNull(LOAD_TIMEOUT_MS) {
            suspendCancellableCoroutine { cont ->
                remote.load(request).setResultCallback { r ->
                    if (cont.isActive) cont.resume(LoadResult(r.status.isSuccess, r.status.statusCode, r.mediaError?.detailedErrorCode ?: lastMediaError?.detailedErrorCode))
                }
            }
        } ?: LoadResult(false, CastErrorMapper.TIMEOUT, lastMediaError?.detailedErrorCode)
        loading = false
        if (result.success) hadMedia = true else sync()
        return result
    }

    private fun buildMediaInfo(media: CastableMedia, loadUrl: String, subtitles: List<SubtitleTrack>, hlsFormat: HlsSegmentFormat?): MediaInfo {
        val metadata = MediaMetadata(if (media.type == StreamType.AUDIO) MediaMetadata.MEDIA_TYPE_MUSIC_TRACK else MediaMetadata.MEDIA_TYPE_MOVIE).apply {
            putString(MediaMetadata.KEY_TITLE, media.title)
            UrlUtils.displayHost(media.pageUrl ?: media.url).takeIf { it.isNotBlank() }?.let { putString(MediaMetadata.KEY_SUBTITLE, it) }
            media.artworkUrl?.takeIf(UrlUtils::isHttpUrl)?.let { addImage(WebImage(Uri.parse(it))) }
        }
        val tracks = subtitles.mapIndexed { index, track ->
            MediaTrack.Builder(trackId(index), MediaTrack.TYPE_TEXT)
                .setSubtype(MediaTrack.SUBTYPE_SUBTITLES)
                .setContentId(track.url)
                .setContentType("text/vtt")
                .setName(track.label)
                .setLanguage(track.language ?: "und")
                .build()
        }
        return MediaInfo.Builder(loadUrl)
            .setContentUrl(loadUrl)
            .setContentType(media.contentType)
            .setStreamType(if (media.isLive) MediaInfo.STREAM_TYPE_LIVE else MediaInfo.STREAM_TYPE_BUFFERED)
            .setMetadata(metadata)
            .setMediaTracks(tracks)
            .setCustomData(JSONObject().put(KEY_MEDIA_ID, media.id))
            .apply {
                media.durationMs?.takeIf { it > 0 && !media.isLive }?.let(::setStreamDuration)
                when (hlsFormat) {
                    HlsSegmentFormat.FMP4 -> setHlsVideoSegmentFormat(HlsVideoSegmentFormat.FMP4)
                    HlsSegmentFormat.TS -> setHlsVideoSegmentFormat(HlsVideoSegmentFormat.MPEG2_TS)
                    HlsSegmentFormat.AUDIO -> setHlsSegmentFormat(CastHlsSegmentFormat.AAC)
                    else -> Unit
                }
            }
            .build()
    }

    fun play() { client?.play() }
    fun pause() { client?.pause() }
    fun togglePlayPause() { if (_state.value.status == PlayerStatus.PAUSED) play() else pause() }

    fun seekTo(positionMs: Long) {
        val remote = client ?: return
        val target = positionMs.coerceIn(0, _state.value.durationMs ?: Long.MAX_VALUE)
        remote.seek(MediaSeekOptions.Builder().setPosition(target).build())
        _state.value = _state.value.copy(positionMs = target)
    }

    fun seekBy(deltaMs: Long) {
        val position = client?.approximateStreamPosition ?: return
        seekTo(position + deltaMs)
    }

    /** Stops playback on the TV but keeps the session, so the next video starts instantly. */
    fun stop() { client?.stop() }

    /** Device volume 0..1, i.e. the TV's own volume, not a per-stream gain. */
    fun setVolume(volume: Double) {
        val s = session ?: return
        runCatching { s.volume = volume.coerceIn(0.0, 1.0) }
        _state.value = _state.value.copy(volume = volume.coerceIn(0.0, 1.0))
    }

    fun setMuted(muted: Boolean) {
        val s = session ?: return
        runCatching { s.isMute = muted }
        _state.value = _state.value.copy(muted = muted)
    }

    fun setActiveSubtitle(index: Int?) {
        val remote = client ?: return
        remote.setActiveMediaTracks(index?.let { longArrayOf(trackId(it)) } ?: LongArray(0))
        _state.value = _state.value.copy(activeSubtitle = index)
    }

    private fun syncVolume() {
        val s = session ?: return
        runCatching { _state.value = _state.value.copy(volume = s.volume, muted = s.isMute) }
    }

    private fun sync() {
        val remote = client ?: return
        val playerState = remote.playerState
        val status = PlayerStateMapper.status(playerState)
        val info = remote.mediaInfo
        val id = info?.customData?.optString(KEY_MEDIA_ID)?.takeIf { it.isNotEmpty() } ?: lastMediaId
        if (status != PlayerStatus.IDLE) {
            hadMedia = true
            lastMediaId = id
            val meta = info?.metadata
            val active = remote.mediaStatus?.activeTrackIds?.firstOrNull()?.let { (it - TRACK_ID_BASE).toInt() }
            _state.value = _state.value.copy(
                status = status,
                mediaId = id,
                title = meta?.getString(MediaMetadata.KEY_TITLE) ?: _state.value.title,
                subtitle = meta?.getString(MediaMetadata.KEY_SUBTITLE) ?: _state.value.subtitle,
                artworkUrl = meta?.images?.firstOrNull()?.url?.toString() ?: _state.value.artworkUrl,
                isLive = remote.isLiveStream,
                durationMs = remote.streamDuration.takeIf { it > 0 } ?: _state.value.durationMs,
                positionMs = remote.approximateStreamPosition.takeIf { it >= 0 && remote.hasMediaSession() } ?: _state.value.positionMs,
                activeSubtitle = active,
                subtitleCount = info?.mediaTracks?.count { it.type == MediaTrack.TYPE_TEXT } ?: _state.value.subtitleCount,
            )
            return
        }
        // Idle. While a load request is in flight the receiver reports idle for a moment; ignore that.
        if (loading) return
        val end = PlayerStateMapper.end(playerState, remote.idleReason)
        val finishedId = lastMediaId
        val wasActive = hadMedia
        hadMedia = false
        _state.value = _state.value.copy(status = PlayerStatus.IDLE, positionMs = null, durationMs = null, mediaId = null, activeSubtitle = null, subtitleCount = 0)
        if (!wasActive) return
        when (end) {
            PlayerStateMapper.End.FINISHED -> _events.tryEmit(PlaybackEvent.Finished(finishedId))
            PlayerStateMapper.End.ERROR -> _events.tryEmit(PlaybackEvent.Failed(finishedId, lastMediaError?.detailedErrorCode, lastMediaError?.reason))
            else -> Unit
        }
    }

    private fun trackId(index: Int): Long = TRACK_ID_BASE + index

    companion object {
        const val KEY_MEDIA_ID = "novaId"
        private const val TRACK_ID_BASE = 1L
        private const val PROGRESS_INTERVAL_MS = 1000L
        private const val LOAD_TIMEOUT_MS = 30_000L
    }
}
