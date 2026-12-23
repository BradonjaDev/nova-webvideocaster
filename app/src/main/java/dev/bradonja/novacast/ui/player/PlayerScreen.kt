package dev.bradonja.novacast.ui.player

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Forward30
import androidx.compose.material.icons.rounded.Forward5
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Replay30
import androidx.compose.material.icons.rounded.Replay5
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bradonja.novacast.cast.CastConnectionState
import dev.bradonja.novacast.cast.PlaybackState
import dev.bradonja.novacast.cast.PlayerStatus
import dev.bradonja.novacast.core.TimeFormat
import dev.bradonja.novacast.core.UrlUtils
import dev.bradonja.novacast.core.readAtMost
import dev.bradonja.novacast.playback.CastDiagnostics
import dev.bradonja.novacast.playback.DiagnosisAction
import dev.bradonja.novacast.playback.NowPlaying
import dev.bradonja.novacast.playback.QueueState
import dev.bradonja.novacast.playback.RepeatMode
import dev.bradonja.novacast.series.label
import dev.bradonja.novacast.subtitles.SubtitleConverter
import dev.bradonja.novacast.ui.LocalContainer
import dev.bradonja.novacast.ui.LocalNav
import dev.bradonja.novacast.ui.components.Artwork
import dev.bradonja.novacast.ui.components.ButtonKind
import dev.bradonja.novacast.ui.components.DiagnosisCard
import dev.bradonja.novacast.ui.components.EmptyState
import dev.bradonja.novacast.ui.components.ListRow
import dev.bradonja.novacast.ui.components.NovaButton
import dev.bradonja.novacast.ui.components.NovaIconButton
import dev.bradonja.novacast.ui.components.NovaSheet
import dev.bradonja.novacast.ui.components.Tag
import dev.bradonja.novacast.ui.components.headerWash
import dev.bradonja.novacast.ui.library.EpisodeSheet
import dev.bradonja.novacast.ui.theme.Nova
import dev.bradonja.novacast.ui.theme.Radius
import dev.bradonja.novacast.ui.theme.Space
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

interface PlayerActions {
    fun close()
    fun playPause()
    fun seekTo(positionMs: Long)
    fun seekBy(deltaMs: Long)
    fun next()
    fun previous()
    fun stop()
    fun setVolume(volume: Double)
    fun toggleMute()
    fun openDevices()
    fun openQueue()
    fun openSubtitles()
    fun openPage()
    fun diagnosis(action: DiagnosisAction)
    fun dismissDiagnosis()
    fun openEpisodes() = Unit
}

@Composable
fun PlayerScreen() {
    val container = LocalContainer.current
    val nav = LocalNav.current
    val now by container.playback.nowPlaying.collectAsStateWithLifecycle()
    val playback by container.player.state.collectAsStateWithLifecycle()
    val connection by container.session.state.collectAsStateWithLifecycle()
    val queue by container.queue.state.collectAsStateWithLifecycle()
    val settings by container.settings.collectAsStateWithLifecycle()
    var queueOpen by remember { mutableStateOf(false) }
    var subtitlesOpen by remember { mutableStateOf(false) }
    var episodesOpen by remember { mutableStateOf(false) }
    val skip = settings.skipSeconds * 1000L

    val episode by container.episodes.current.collectAsStateWithLifecycle()
    val opening by container.episodes.opening.collectAsStateWithLifecycle()
    val actions = remember(container, nav, skip) {
        object : PlayerActions {
            override fun close() { nav.playerOpen = false }
            override fun playPause() = container.player.togglePlayPause()
            override fun seekTo(positionMs: Long) = container.player.seekTo(positionMs)
            override fun seekBy(deltaMs: Long) = container.player.seekBy(deltaMs)
            override fun next() = container.playback.next()
            override fun previous() = container.playback.previous()
            override fun stop() { container.playback.stop(); nav.playerOpen = false }
            override fun setVolume(volume: Double) = container.player.setVolume(volume)
            override fun toggleMute() = container.player.setMuted(!container.player.state.value.muted)
            override fun openDevices() { nav.devicePickerOpen = true }
            override fun openQueue() { queueOpen = true }
            override fun openSubtitles() { subtitlesOpen = true }
            override fun openPage() { container.playback.nowPlaying.value.media?.pageUrl?.let { nav.openInBrowser(container, it) } }
            override fun diagnosis(action: DiagnosisAction) = when (action) {
                DiagnosisAction.RETRY_VIA_PHONE -> container.playback.retryViaPhone()
                DiagnosisAction.REOPEN_PAGE -> container.playback.reopenPage()
                DiagnosisAction.RETRY -> container.playback.retry()
                else -> container.playback.dismissDiagnosis()
            }
            override fun dismissDiagnosis() = container.playback.dismissDiagnosis()
            override fun openEpisodes() { episodesOpen = true }
        }
    }
    PlayerContent(
        now, playback, connection, queue, settings.skipSeconds, actions,
        hasEpisodes = episode != null, nextEpisode = episode?.next?.let { listOfNotNull(it.label(), it.title).joinToString(" · ") }, openingEpisode = opening?.let { "${it.seriesTitle} · ${it.episode.label()}" }, onCancelOpening = container.episodes::cancel,
    )

    val episodeContext = episode
    if (episodesOpen && episodeContext != null) EpisodeSheet(episodeContext.series.id, episodeContext.series.title, episodeContext.current.season) { episodesOpen = false }
    if (queueOpen) QueueSheet(queue, { queueOpen = false })
    if (subtitlesOpen) SubtitleSheet(now, playback) { subtitlesOpen = false }
}

@Composable
fun PlayerContent(now: NowPlaying, playback: PlaybackState, connection: CastConnectionState, queue: QueueState, skipSeconds: Int, actions: PlayerActions, hasEpisodes: Boolean = false, nextEpisode: String? = null, openingEpisode: String? = null, onCancelOpening: () -> Unit = {}) {
    val c = Nova.colors
    val media = now.media
    val title = media?.title ?: playback.title
    Column(Modifier.fillMaxSize().background(c.bg).background(headerWash()).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = Space.xs), verticalAlignment = Alignment.CenterVertically) {
            NovaIconButton(Icons.Rounded.KeyboardArrowDown, "Player schließen", actions::close, iconSize = 28.dp)
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("WIEDERGABE AUF", style = Nova.type.overline, color = c.textMuted)
                Text(connection.deviceNameOrNull ?: "Kein Gerät", style = Nova.type.label, color = if (connection.isConnected) c.ice else c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            NovaIconButton(Icons.Rounded.Tv, "Gerät wechseln oder trennen", actions::openDevices, tint = if (connection.isConnected) c.ice else c.text)
        }

        if (title == null && openingEpisode != null) {
            Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = Space.xl), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Artwork(null, openingEpisode, Modifier.fillMaxWidth().aspectRatio(16f / 10f), shape = Radius.xl, showInitial = false) { CircularProgressIndicator(color = c.accent, strokeWidth = 3.dp) }
                Spacer(Modifier.height(Space.lg))
                Text(openingEpisode, style = Nova.type.headline, color = c.text, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(Space.xxs))
                Text("Video wird geladen …", style = Nova.type.body, color = c.textMuted)
                Spacer(Modifier.height(Space.lg))
                NovaButton("Abbrechen", onCancelOpening, kind = ButtonKind.SECONDARY)
            }
            return@Column
        }
        if (title == null) {
            EmptyState(Icons.Rounded.Tv, "Nichts in Wiedergabe", "Wähle ein Video im Browser oder in der Bibliothek, um es auf dem Fernseher zu starten.", Modifier.weight(1f))
            return@Column
        }

        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Space.xl), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Spacer(Modifier.height(Space.md))
            Artwork(media?.artworkUrl ?: playback.artworkUrl, title, Modifier.fillMaxWidth().aspectRatio(16f / 10f), shape = Radius.xl) {
                if (now.preparing || playback.status == PlayerStatus.LOADING || playback.status == PlayerStatus.BUFFERING) {
                    Box(Modifier.matchParentSize().background(c.scrim), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = c.onScrim, strokeWidth = 3.dp)
                    }
                }
            }
            Spacer(Modifier.height(Space.lg))
            Text(title, style = Nova.type.headline, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            Spacer(Modifier.height(Space.xxs))
            Row(horizontalArrangement = Arrangement.spacedBy(Space.xs), verticalAlignment = Alignment.CenterVertically) {
                Text(UrlUtils.displayHost(media?.pageUrl ?: media?.url).ifBlank { playback.subtitle.orEmpty() }, style = Nova.type.body, color = c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                media?.let { Tag(it.type.label) }
                if (playback.isLive) Tag("Live", color = c.danger, background = c.danger.copy(alpha = 0.16f))
            }
            now.routing?.let {
                Spacer(Modifier.height(Space.xxs))
                Text(CastDiagnostics.routingLabel(it).replaceFirstChar(Char::uppercase), style = Nova.type.caption, color = c.textFaint)
            }

            now.diagnosis?.let { diagnosis ->
                Spacer(Modifier.height(Space.md))
                DiagnosisCard(diagnosis, actions::diagnosis, actions::dismissDiagnosis)
            }
            Spacer(Modifier.height(Space.md))
        }

        Column(Modifier.padding(horizontal = Space.xl)) {
            val upNext = when {
                openingEpisode != null -> "$openingEpisode wird geöffnet …"
                queue.hasNext -> queue.upcoming.firstOrNull()?.media?.title?.let { "Als Nächstes: $it" }
                else -> nextEpisode?.let { "Als Nächstes: $it" }
            }
            if (upNext != null) Text(upNext, style = Nova.type.label, color = c.accent, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            SeekBar(playback, enabled = now.diagnosis == null && !now.preparing, onSeek = actions::seekTo)
            Spacer(Modifier.height(Space.xs))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                val canControl = playback.hasMedia && !now.preparing
                NovaIconButton(Icons.Rounded.SkipPrevious, "Zurück", actions::previous, enabled = canControl, iconSize = 30.dp)
                NovaIconButton(when (skipSeconds) { 5 -> Icons.Rounded.Replay5; 10 -> Icons.Rounded.Replay10; 30 -> Icons.Rounded.Replay30; else -> Icons.Rounded.FastRewind }, "$skipSeconds Sekunden zurück", { actions.seekBy(-skipSeconds * 1000L) }, enabled = canControl && !playback.isLive, iconSize = 30.dp)
                val paused = playback.status == PlayerStatus.PAUSED
                Box(
                    Modifier.size(72.dp).clip(CircleShape).background(if (canControl) c.accent else c.surfaceHigh)
                        .semantics { contentDescription = if (paused) "Fortsetzen" else "Pausieren"; stateDescription = if (paused) "pausiert" else "läuft" }
                        .clickable(enabled = canControl, role = Role.Button, onClick = actions::playPause),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(if (paused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause, null, tint = if (canControl) c.onAccent else c.textFaint, modifier = Modifier.size(38.dp))
                }
                NovaIconButton(when (skipSeconds) { 5 -> Icons.Rounded.Forward5; 10 -> Icons.Rounded.Forward10; 30 -> Icons.Rounded.Forward30; else -> Icons.Rounded.FastForward }, "$skipSeconds Sekunden vor", { actions.seekBy(skipSeconds * 1000L) }, enabled = canControl && !playback.isLive, iconSize = 30.dp)
                NovaIconButton(Icons.Rounded.SkipNext, "Nächstes Video", actions::next, enabled = queue.hasNext || nextEpisode != null, iconSize = 30.dp)
            }
            Spacer(Modifier.height(Space.sm))
            Row(verticalAlignment = Alignment.CenterVertically) {
                NovaIconButton(if (playback.muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp, if (playback.muted) "Ton einschalten" else "Stumm schalten", actions::toggleMute, enabled = playback.volume != null, tint = c.textMuted)
                Slider(
                    value = (playback.volume ?: 0.0).toFloat(), onValueChange = { actions.setVolume(it.toDouble()) }, enabled = playback.volume != null,
                    modifier = Modifier.weight(1f).semantics { contentDescription = "Lautstärke des Fernsehers" },
                    colors = SliderDefaults.colors(thumbColor = c.textMuted, activeTrackColor = c.textMuted, inactiveTrackColor = c.surfaceHigh),
                )
            }
            Row(Modifier.fillMaxWidth().padding(bottom = Space.sm), horizontalArrangement = Arrangement.SpaceBetween) {
                NovaButton((if (hasEpisodes) "Queue" else "Warteschlange") + if (queue.upcoming.isNotEmpty()) " · ${queue.upcoming.size}" else "", actions::openQueue, kind = ButtonKind.SECONDARY, icon = Icons.AutoMirrored.Rounded.QueueMusic)
                Row {
                    if (hasEpisodes) NovaIconButton(Icons.Rounded.VideoLibrary, "Alle Folgen", actions::openEpisodes)
                    NovaIconButton(Icons.Rounded.Subtitles, "Untertitel", actions::openSubtitles, enabled = playback.hasMedia, tint = if (playback.activeSubtitle != null) c.accent else c.text)
                    if (media?.pageUrl != null) NovaIconButton(Icons.Rounded.Public, "Ursprungsseite öffnen", actions::openPage)
                    NovaIconButton(Icons.Rounded.Stop, "Wiedergabe beenden", actions::stop, tint = c.danger)
                }
            }
        }
    }
}

@Composable
private fun SeekBar(playback: PlaybackState, enabled: Boolean, onSeek: (Long) -> Unit) {
    val c = Nova.colors
    val duration = playback.durationMs
    val position = playback.positionMs
    var dragging by remember { mutableStateOf<Float?>(null) }
    val seekable = enabled && duration != null && position != null && !playback.isLive
    val fraction = dragging ?: TimeFormat.progress(position, duration) ?: 0f
    Column {
        Slider(
            value = fraction,
            onValueChange = { dragging = it },
            onValueChangeFinished = { dragging?.let { f -> duration?.let { d -> onSeek((f * d).toLong()) } }; dragging = null },
            enabled = seekable,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Wiedergabeposition" },
            colors = SliderDefaults.colors(thumbColor = c.accent, activeTrackColor = c.accent, inactiveTrackColor = c.surfaceHigh, disabledThumbColor = Color.Transparent, disabledActiveTrackColor = c.textFaint, disabledInactiveTrackColor = c.surfaceHigh),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            val shown = dragging?.let { f -> duration?.let { (f * it).toLong() } } ?: position
            Text(if (playback.isLive) "Live" else TimeFormat.clock(shown), style = Nova.type.caption, color = c.textMuted)
            Text(if (playback.isLive) "" else TimeFormat.clock(duration), style = Nova.type.caption, color = c.textMuted)
        }
    }
}

@Composable
fun QueueSheet(queue: QueueState, onDismiss: () -> Unit) {
    val container = LocalContainer.current
    val c = Nova.colors
    NovaSheet(onDismiss, "Warteschlange", if (queue.isEmpty) null else "${queue.entries.size} ${if (queue.entries.size == 1) "Video" else "Videos"}") {
        Row(Modifier.padding(horizontal = Space.sm), verticalAlignment = Alignment.CenterVertically) {
            NovaIconButton(Icons.Rounded.Shuffle, if (queue.shuffle) "Zufällige Reihenfolge ausschalten" else "Zufällige Reihenfolge", { container.queue.setShuffle(!queue.shuffle) }, tint = if (queue.shuffle) c.accent else c.textMuted)
            NovaIconButton(
                if (queue.repeat == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                when (queue.repeat) { RepeatMode.OFF -> "Wiederholen: aus"; RepeatMode.ALL -> "Wiederholen: alle"; RepeatMode.ONE -> "Wiederholen: dieses Video" },
                container.queue::cycleRepeat, tint = if (queue.repeat != RepeatMode.OFF) c.accent else c.textMuted,
            )
            Spacer(Modifier.weight(1f))
            NovaButton(if (queue.autoAdvance) "Autoplay an" else "Autoplay aus", { container.queue.setAutoAdvance(!queue.autoAdvance) }, kind = ButtonKind.GHOST)
            if (!queue.isEmpty) NovaButton("Leeren", container.queue::clear, kind = ButtonKind.GHOST)
        }
        if (queue.isEmpty) {
            EmptyState(Icons.AutoMirrored.Rounded.QueueMusic, "Warteschlange ist leer", "Füge erkannte Videos mit „Als Nächstes“ oder „Zur Warteschlange“ hinzu – ganz ohne Playlist.")
            return@NovaSheet
        }
        val listState = rememberLazyListState()
        val reorder = rememberReorderableLazyListState(listState) { from, to -> container.queue.move(from.index, to.index) }
        LazyColumn(Modifier.heightIn(max = 460.dp), state = listState) {
            itemsIndexed(queue.entries, key = { _, e -> e.entryId }) { index, entry ->
                ReorderableItem(reorder, key = entry.entryId) { dragging ->
                    val current = index == queue.currentIndex
                    ListRow(
                        entry.media.title,
                        modifier = Modifier.background(if (dragging) c.surfaceHigh else Color.Transparent),
                        subtitle = if (current) "Läuft gerade" else listOfNotNull(entry.media.type.label, UrlUtils.displayHost(entry.media.pageUrl ?: entry.media.url)).joinToString(" · "),
                        onClick = { container.playback.jumpTo(entry.entryId) },
                        titleColor = if (current) c.accent else c.text,
                        leading = { Artwork(entry.media.artworkUrl, entry.media.title, Modifier.size(width = 64.dp, height = 40.dp), shape = Radius.sm) },
                        trailing = {
                            NovaIconButton(Icons.Rounded.Close, "Aus Warteschlange entfernen", { container.queue.remove(entry.entryId) }, tint = c.textMuted)
                            NovaIconButton(Icons.Rounded.DragHandle, "Verschieben", {}, tint = c.textMuted, modifier = Modifier.draggableHandle())
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun SubtitleSheet(now: NowPlaying, playback: PlaybackState, onDismiss: () -> Unit) {
    val container = LocalContainer.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)?.use { it.readAtMost(MAX_SUBTITLE_BYTES).toString(Charsets.UTF_8) } }.getOrNull()
            }
            val vtt = text?.let(SubtitleConverter::toVtt)
            if (vtt == null) error = "Diese Datei ist weder SRT noch WebVTT."
            else { container.playback.addSubtitle("Eigene Untertitel", vtt); onDismiss() }
        }
    }
    NovaSheet(onDismiss, "Untertitel", if (now.subtitles.isEmpty()) "Für dieses Video wurden keine Untertitel gefunden." else null) {
        ListRow("Aus", onClick = { container.player.setActiveSubtitle(null); onDismiss() }, trailing = { if (playback.activeSubtitle == null) Check() })
        now.subtitles.forEachIndexed { index, track ->
            ListRow(track.label, subtitle = track.language, onClick = { container.player.setActiveSubtitle(index); onDismiss() }, trailing = { if (playback.activeSubtitle == index) Check() })
        }
        error?.let { Text(it, style = Nova.type.body, color = Nova.colors.danger, modifier = Modifier.padding(horizontal = Space.page)) }
        NovaButton("SRT- oder VTT-Datei laden", { picker.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth().padding(horizontal = Space.page).padding(top = Space.sm), kind = ButtonKind.SECONDARY)
        Text(
            "Eigene Untertitel liefert das Handy an den Fernseher. Das Video startet dafür an der aktuellen Stelle neu.",
            style = Nova.type.caption, color = Nova.colors.textFaint, modifier = Modifier.padding(horizontal = Space.page, vertical = Space.xs),
        )
    }
}

@Composable
private fun Check() = Icon(Icons.Rounded.Check, "Ausgewählt", tint = Nova.colors.accent, modifier = Modifier.padding(end = Space.md))

private const val MAX_SUBTITLE_BYTES = 2 * 1024 * 1024
