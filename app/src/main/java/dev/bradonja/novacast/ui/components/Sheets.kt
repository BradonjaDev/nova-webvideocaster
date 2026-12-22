package dev.bradonja.novacast.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.WifiFind
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.bradonja.novacast.cast.CastConnectionState
import dev.bradonja.novacast.cast.CastDevice
import dev.bradonja.novacast.cast.PlaybackState
import dev.bradonja.novacast.cast.PlayerStatus
import dev.bradonja.novacast.core.TimeFormat
import dev.bradonja.novacast.core.UrlUtils
import dev.bradonja.novacast.data.db.PlaylistWithCount
import dev.bradonja.novacast.detect.CompatIssue
import dev.bradonja.novacast.detect.CompatVerdict
import dev.bradonja.novacast.detect.DetectedStream
import dev.bradonja.novacast.playback.CastDiagnosis
import dev.bradonja.novacast.playback.DiagnosisAction
import dev.bradonja.novacast.playback.NowPlaying
import dev.bradonja.novacast.ui.theme.Nova
import dev.bradonja.novacast.ui.theme.Radius
import dev.bradonja.novacast.ui.theme.Size
import dev.bradonja.novacast.ui.theme.Space
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NovaSheet(onDismiss: () -> Unit, title: String? = null, subtitle: String? = null, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Nova.colors.surface,
        contentColor = Nova.colors.text,
        shape = Radius.sheet,
        scrimColor = Nova.colors.scrim,
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = Space.md)) {
            SheetHeader(title, subtitle)
            content()
        }
    }
}

@Composable
fun SheetHeader(title: String?, subtitle: String? = null) {
    if (title == null) return
    Column(Modifier.padding(horizontal = Space.page).padding(bottom = Space.sm)) {
        Text(title, style = Nova.type.headline, color = Nova.colors.text, modifier = Modifier.semantics { heading() })
        if (subtitle != null) Text(subtitle, style = Nova.type.body, color = Nova.colors.textMuted)
    }
}

/** Content of the device picker; separated from the sheet so it can be rendered on its own. */
@Composable
fun DevicePickerContent(
    state: CastConnectionState,
    devices: List<CastDevice>,
    pendingTitle: String?,
    onConnect: (CastDevice) -> Unit,
    onDisconnect: () -> Unit,
    onDismissError: () -> Unit,
) {
    val c = Nova.colors
    var searchedLong by remember { mutableStateOf(false) }
    LaunchedEffect(devices.isEmpty()) {
        searchedLong = false
        if (devices.isEmpty()) { delay(8000); searchedLong = true }
    }
    Column {
        SheetHeader(
            if (state is CastConnectionState.Connected) "Verbunden" else "Auf Fernseher abspielen",
            when {
                state is CastConnectionState.Unavailable -> null
                pendingTitle != null && state !is CastConnectionState.Connected -> "Danach startet: $pendingTitle"
                else -> "Geräte im selben WLAN"
            },
        )
        if (state is CastConnectionState.Unavailable) {
            NoticeBanner("Cast ist auf diesem Gerät nicht verfügbar", state.reason, Modifier.padding(horizontal = Space.page))
            return@Column
        }
        (state as? CastConnectionState.Disconnected)?.error?.let { error ->
            NoticeBanner(error.title, error.message, Modifier.padding(horizontal = Space.page).padding(bottom = Space.sm)) {
                NovaButton("Verstanden", onDismissError, kind = ButtonKind.SECONDARY)
            }
        }
        if (devices.isEmpty()) {
            Column(Modifier.fillMaxWidth().padding(horizontal = Space.page, vertical = Space.lg), horizontalAlignment = Alignment.CenterHorizontally) {
                if (!searchedLong) {
                    CircularProgressIndicator(Modifier.size(28.dp), color = c.accent, strokeWidth = 2.5.dp)
                    Spacer(Modifier.height(Space.md))
                    Text("Suche nach Geräten …", style = Nova.type.bodyStrong, color = c.text)
                } else {
                    Icon(Icons.Rounded.WifiFind, null, tint = c.textMuted, modifier = Modifier.size(32.dp))
                    Spacer(Modifier.height(Space.md))
                    Text("Kein Gerät gefunden", style = Nova.type.bodyStrong, color = c.text)
                    Spacer(Modifier.height(Space.xxs))
                    Text(
                        "Fernseher einschalten, Handy und TV ins selbe WLAN bringen. In Gast- oder Firmennetzen ist die Geräteerkennung oft gesperrt. Die Suche läuft weiter.",
                        style = Nova.type.body, color = c.textMuted,
                    )
                }
            }
        }
        devices.forEach { device ->
            val connectedHere = state is CastConnectionState.Connected && state.deviceName == device.name
            val connectingHere = (state is CastConnectionState.Connecting && state.deviceName == device.name) || device.isConnecting
            ListRow(
                title = device.name,
                subtitle = when {
                    connectedHere -> "Verbunden"
                    connectingHere -> "Verbinde …"
                    else -> device.model
                },
                onClick = { if (!connectedHere && !connectingHere) onConnect(device) },
                leading = {
                    Box(Modifier.size(44.dp).clip(CircleShape).background(if (connectedHere) c.ice.copy(alpha = 0.16f) else c.surfaceHigh), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Tv, null, tint = if (connectedHere) c.ice else c.text)
                    }
                },
                trailing = {
                    when {
                        connectingHere -> CircularProgressIndicator(Modifier.padding(end = Space.md).size(22.dp), color = c.accent, strokeWidth = 2.dp)
                        connectedHere -> Icon(Icons.Rounded.Check, "Verbunden", tint = c.ice, modifier = Modifier.padding(end = Space.md))
                        else -> Spacer(Modifier.width(Space.sm))
                    }
                },
                titleColor = if (connectedHere) c.ice else c.text,
            )
        }
        if (state.deviceNameOrNull != null && state !is CastConnectionState.Disconnecting) {
            NovaButton(
                if (state is CastConnectionState.Connected) "Trennen" else "Abbrechen", onDisconnect,
                Modifier.fillMaxWidth().padding(horizontal = Space.page).padding(top = Space.sm), kind = ButtonKind.DANGER,
            )
        }
    }
}

/** Persistent playback strip above the navigation bar: what is on the TV, on which TV, play/pause. */
@Composable
fun MiniPlayer(
    now: NowPlaying,
    playback: PlaybackState,
    deviceName: String?,
    hasNext: Boolean,
    onOpen: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Nova.colors
    val title = now.media?.title ?: playback.title ?: return
    val failed = now.diagnosis != null
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = Space.sm)
            .clip(Radius.lg)
            .background(c.surfaceHigh)
            .clickable(role = Role.Button, onClickLabel = "Player öffnen", onClick = onOpen),
    ) {
        Row(Modifier.heightIn(min = Size.miniPlayer).padding(start = Space.xs), verticalAlignment = Alignment.CenterVertically) {
            Artwork(now.media?.artworkUrl ?: playback.artworkUrl, title, Modifier.size(48.dp), shape = Radius.sm)
            Spacer(Modifier.width(Space.sm))
            Column(Modifier.weight(1f)) {
                Text(title, style = Nova.type.bodyStrong, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    when {
                        failed -> now.diagnosis?.title.orEmpty()
                        now.preparing -> "Wird vorbereitet …"
                        playback.status == PlayerStatus.BUFFERING || playback.status == PlayerStatus.LOADING -> "Lädt auf ${deviceName ?: "TV"} …"
                        else -> "Läuft auf ${deviceName ?: "TV"}"
                    },
                    style = Nova.type.caption, color = if (failed) c.danger else c.ice, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            when {
                failed -> Icon(Icons.Rounded.ErrorOutline, null, tint = c.danger, modifier = Modifier.padding(horizontal = Space.sm))
                now.preparing -> CircularProgressIndicator(Modifier.padding(horizontal = Space.sm).size(22.dp), color = c.accent, strokeWidth = 2.dp)
                else -> {
                    NovaIconButton(
                        if (playback.status == PlayerStatus.PAUSED) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                        if (playback.status == PlayerStatus.PAUSED) "Fortsetzen" else "Pausieren", onPlayPause, iconSize = 28.dp,
                    )
                    if (hasNext) NovaIconButton(Icons.Rounded.SkipNext, "Nächstes Video", onNext)
                }
            }
        }
        val fraction = TimeFormat.progress(playback.positionMs, playback.durationMs)
        if (now.preparing) LinearProgressIndicator(Modifier.fillMaxWidth().height(3.dp), color = c.accent, trackColor = c.surfaceHigh)
        else if (fraction != null) ThinProgress(fraction, color = c.ice, track = c.border)
    }
}

/** How a detected stream will reach the TV, or why it will not. */
@Composable
private fun StreamStatus(stream: DetectedStream) {
    val c = Nova.colors
    val a = stream.analysis
    val (text, color) = when {
        a == null -> "Wird geprüft …" to c.textFaint
        a.verdict == CompatVerdict.BLOCKED_DRM -> "Kopiergeschützt – nicht übertragbar" to c.danger
        a.verdict == CompatVerdict.UNREACHABLE -> "Nicht erreichbar" to c.danger
        a.verdict == CompatVerdict.NOT_MEDIA -> "Kein Video" to c.danger
        CompatIssue.HEVC_ONLY in a.issues -> "HEVC – nicht jeder TV spielt das" to c.warning
        CompatIssue.RISKY_CONTAINER in a.issues -> "Format evtl. nicht unterstützt" to c.warning
        a.verdict == CompatVerdict.NEEDS_PROXY -> "Läuft über das Handy" to c.textMuted
        else -> "Direkt abspielbar" to c.success
    }
    Text(text, style = Nova.type.caption, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
fun StreamSheetContent(
    streams: List<DetectedStream>,
    connectedDevice: String?,
    onPlay: (DetectedStream) -> Unit,
    onQueueNext: (DetectedStream) -> Unit,
    onQueueLast: (DetectedStream) -> Unit,
    onSave: (DetectedStream) -> Unit,
    onCopy: (DetectedStream) -> Unit,
) {
    val c = Nova.colors
    Column {
        SheetHeader(
            when (streams.size) { 0 -> "Noch kein Video erkannt"; 1 -> "1 Video erkannt"; else -> "${streams.size} Videos erkannt" },
            if (streams.isEmpty()) null else connectedDevice?.let { "Bereit für $it" } ?: "Kein Fernseher verbunden – du wählst gleich einen aus",
        )
        if (streams.isEmpty()) {
            Text(
                "Starte das Video in der Seite. Viele Player laden ihre Quelle erst beim Abspielen – sobald sie auftaucht, erscheint sie hier.",
                style = Nova.type.body, color = c.textMuted, modifier = Modifier.padding(horizontal = Space.page, vertical = Space.sm),
            )
            return@Column
        }
        LazyColumn(Modifier.heightIn(max = 520.dp), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            items(streams, key = { it.id }) { stream ->
                val castable = stream.analysis?.castable != false
                Column(Modifier.padding(horizontal = Space.sm).clip(Radius.lg).background(c.surfaceRaised).padding(Space.sm)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Artwork(stream.posterUrl, stream.displayTitle, Modifier.size(width = 72.dp, height = 48.dp), shape = Radius.sm) {
                            if (stream.isPlayingInPage) Tag("läuft", Modifier.align(Alignment.BottomStart).padding(3.dp), color = c.onAccent, background = c.accent)
                        }
                        Spacer(Modifier.width(Space.sm))
                        Column(Modifier.weight(1f)) {
                            Text(stream.displayTitle, style = Nova.type.bodyStrong, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(Space.xxs))
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Tag(stream.type.label)
                                Tag(stream.qualityLabel ?: "Qualität unbekannt", color = if (stream.qualityLabel != null) c.text else c.textFaint)
                                if (stream.isLive) Tag("Live", color = c.danger, background = c.danger.copy(alpha = 0.16f))
                                stream.durationSec?.takeIf { it > 0 && !stream.isLive }?.let { Text(TimeFormat.clock((it * 1000).toLong()), style = Nova.type.caption, color = c.textMuted) }
                            }
                            Spacer(Modifier.height(Space.xxs))
                            StreamStatus(stream)
                        }
                    }
                    Spacer(Modifier.height(Space.sm))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        NovaButton(
                            "Auf TV abspielen", { onPlay(stream) }, Modifier.weight(1f),
                            icon = if (castable) Icons.Rounded.Tv else Icons.Rounded.Lock, enabled = castable,
                        )
                        Spacer(Modifier.width(Space.xxs))
                        NovaIconButton(Icons.Rounded.PlaylistPlay, "Als Nächstes abspielen", { onQueueNext(stream) }, enabled = castable)
                        NovaIconButton(Icons.AutoMirrored.Rounded.QueueMusic, "Zur Warteschlange hinzufügen", { onQueueLast(stream) }, enabled = castable)
                        NovaIconButton(Icons.AutoMirrored.Rounded.PlaylistAdd, "In Playlist speichern", { onSave(stream) })
                        NovaIconButton(Icons.Rounded.ContentCopy, "Link kopieren", { onCopy(stream) })
                    }
                }
            }
        }
    }
}

@Composable
fun PlaylistPickerSheet(playlists: List<PlaylistWithCount>, onPick: (Long) -> Unit, onCreate: (String) -> Unit, onDismiss: () -> Unit) {
    var creating by remember { mutableStateOf(false) }
    NovaSheet(onDismiss, "In Playlist speichern") {
        ListRow(
            "Neue Playlist", onClick = { creating = true },
            leading = { Box(Modifier.size(44.dp).clip(Radius.sm).background(Nova.colors.accentContainer), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Add, null, tint = Nova.colors.onAccentContainer) } },
        )
        LazyColumn(Modifier.heightIn(max = 360.dp)) {
            items(playlists, key = { it.id }) { p ->
                ListRow(
                    p.name, subtitle = if (p.itemCount == 1) "1 Eintrag" else "${p.itemCount} Einträge", onClick = { onPick(p.id); onDismiss() },
                    leading = { Artwork(p.artworkUrl, p.name, Modifier.size(44.dp), shape = Radius.sm) },
                )
            }
        }
    }
    if (creating) InputDialog("Neue Playlist", "Erstellen", "Name", { name, _ -> onCreate(name); onDismiss() }, { creating = false })
}

@Composable
fun DiagnosisCard(diagnosis: CastDiagnosis, onAction: (DiagnosisAction) -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    var details by remember { mutableStateOf(false) }
    NoticeBanner(diagnosis.title, diagnosis.explanation, modifier, tone = if (diagnosis.blocking) Nova.colors.warning else Nova.colors.danger) {
        Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            Row(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                diagnosis.actions.take(2).forEachIndexed { index, action ->
                    NovaButton(
                        when (action) {
                            DiagnosisAction.RETRY_VIA_PHONE -> "Über Handy senden"
                            DiagnosisAction.REOPEN_PAGE -> "Seite öffnen"
                            DiagnosisAction.TRY_OTHER_STREAM -> "Schließen"
                            DiagnosisAction.CHECK_NETWORK -> "Schließen"
                            DiagnosisAction.RETRY -> "Erneut versuchen"
                        },
                        { if (action == DiagnosisAction.TRY_OTHER_STREAM || action == DiagnosisAction.CHECK_NETWORK) onDismiss() else onAction(action) },
                        kind = if (index == 0) ButtonKind.PRIMARY else ButtonKind.SECONDARY,
                    )
                }
            }
            if (diagnosis.technical.isNotEmpty()) {
                Text(
                    if (details) "Details ausblenden" else "Details anzeigen", style = Nova.type.label, color = Nova.colors.textMuted,
                    modifier = Modifier.clip(Radius.sm).clickable { details = !details }.padding(vertical = Space.xs),
                )
                AnimatedVisibility(details, enter = fadeIn(), exit = fadeOut()) {
                    Column { diagnosis.technical.forEach { Text(it, style = Nova.type.caption, color = Nova.colors.textMuted) } }
                }
            }
        }
    }
}

/** "Videos" pill in the browser toolbar; the primary action of the browser. */
@Composable
fun DetectedPill(count: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = Nova.colors
    val active = count > 0
    Row(
        modifier
            .heightIn(min = Size.touch)
            .clip(Radius.pill)
            .background(if (active) c.accent else c.surfaceRaised)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = if (active) "$count erkannte Videos anzeigen" else "Noch keine Videos erkannt" }
            .padding(horizontal = Space.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Videocam, null, tint = if (active) c.onAccent else c.textFaint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(6.dp))
        Text(if (active) "$count ${if (count == 1) "Video" else "Videos"}" else "Videos", style = Nova.type.label, color = if (active) c.onAccent else c.textFaint)
    }
}

internal fun hostLabel(url: String?): String = UrlUtils.displayHost(url)
