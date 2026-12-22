package dev.bradonja.novacast.ui.library

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bradonja.novacast.core.StreamType
import dev.bradonja.novacast.core.TimeFormat
import dev.bradonja.novacast.core.UrlUtils
import dev.bradonja.novacast.data.db.PlaylistItemEntity
import dev.bradonja.novacast.data.toMedia
import dev.bradonja.novacast.ui.LocalContainer
import dev.bradonja.novacast.ui.LocalNav
import dev.bradonja.novacast.ui.components.Artwork
import dev.bradonja.novacast.ui.components.ButtonKind
import dev.bradonja.novacast.ui.components.ConfirmDialog
import dev.bradonja.novacast.ui.components.EmptyState
import dev.bradonja.novacast.ui.components.InputDialog
import dev.bradonja.novacast.ui.components.ListRow
import dev.bradonja.novacast.ui.components.NovaButton
import dev.bradonja.novacast.ui.components.NovaIconButton
import dev.bradonja.novacast.ui.theme.Nova
import dev.bradonja.novacast.ui.theme.Radius
import dev.bradonja.novacast.ui.theme.Space
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@Composable
fun PlaylistDetailScreen(playlistId: Long, showMessage: (String) -> Unit) {
    val container = LocalContainer.current
    val nav = LocalNav.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val c = Nova.colors
    val playlist by remember(playlistId) { container.playlists.observe(playlistId) }.collectAsStateWithLifecycle(null)
    val stored by remember(playlistId) { container.playlists.observeItems(playlistId) }.collectAsStateWithLifecycle(emptyList<PlaylistItemEntity>())

    // Local copy so dragging feels immediate; the database follows on drop.
    var items by remember { mutableStateOf(stored) }
    LaunchedEffect(stored) { items = stored }

    var menu by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<PlaylistItemEntity?>(null) }

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/x-mpegurl")) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                val text = container.playlists.exportM3u(playlistId) ?: return@withContext false
                runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) } != null }.getOrDefault(false)
            }
            showMessage(if (ok) "Playlist exportiert" else "Export fehlgeschlagen")
        }
    }

    fun play(startAt: PlaylistItemEntity?, shuffle: Boolean = false) {
        val playable = items.filter { !it.isWebPage }
        val media = playable.mapNotNull { it.toMedia() }
        if (media.isEmpty()) { showMessage("Diese Playlist enthält keine abspielbaren Videos."); return }
        container.queue.setShuffle(false)
        val index = startAt?.let { s -> playable.indexOfFirst { it.id == s.id } }?.coerceAtLeast(0) ?: if (shuffle) media.indices.random() else 0
        container.playback.playAll(media, index)
        if (shuffle) container.queue.setShuffle(true)
    }

    Column(Modifier.fillMaxSize().background(c.bg).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = Space.xs), verticalAlignment = Alignment.CenterVertically) {
            NovaIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Zurück", { nav.playlistId = null })
            Spacer(Modifier.weight(1f))
            Box {
                NovaIconButton(Icons.Rounded.MoreVert, "Playlist-Aktionen", { menu = true })
                DropdownMenu(menu, { menu = false }, containerColor = c.surfaceHigh) {
                    DropdownMenuItem({ Text("Name und Beschreibung ändern") }, { menu = false; renaming = true })
                    DropdownMenuItem({ Text("Duplizieren") }, { menu = false; scope.launch { container.playlists.duplicate(playlistId)?.let { nav.playlistId = it; showMessage("Playlist dupliziert") } } })
                    DropdownMenuItem({ Text("Als M3U exportieren") }, { menu = false; exporter.launch("${playlist?.name ?: "playlist"}.m3u") })
                    DropdownMenuItem({ Text("Löschen", color = c.danger) }, { menu = false; deleting = true })
                }
            }
        }
        val listState = rememberLazyListState()
        // Three header items precede the entries in the list.
        val reorder = rememberReorderableLazyListState(listState) { from, to ->
            val f = from.index - HEADER_ITEMS
            val t = to.index - HEADER_ITEMS
            if (f in items.indices && t in items.indices) items = items.toMutableList().apply { add(t, removeAt(f)) }
        }
        LazyColumn(Modifier.fillMaxSize(), state = listState) {
            item(key = "head") {
                Row(Modifier.padding(horizontal = Space.page), verticalAlignment = Alignment.CenterVertically) {
                    Artwork(items.firstNotNullOfOrNull { it.artworkUrl }, playlist?.name.orEmpty(), Modifier.size(96.dp), shape = Radius.lg)
                    Spacer(Modifier.size(Space.md))
                    Column {
                        Text(playlist?.name.orEmpty(), style = Nova.type.headline, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        playlist?.description?.takeIf { it.isNotBlank() }?.let { Text(it, style = Nova.type.body, color = c.textMuted, maxLines = 3, overflow = TextOverflow.Ellipsis) }
                        Text(if (items.size == 1) "1 Eintrag" else "${items.size} Einträge", style = Nova.type.caption, color = c.textFaint)
                    }
                }
            }
            item(key = "actions") {
                Row(Modifier.padding(horizontal = Space.page, vertical = Space.md), horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                    NovaButton("Abspielen", { play(null) }, Modifier.weight(1f), icon = Icons.Rounded.PlayArrow, enabled = items.any { !it.isWebPage })
                    NovaButton("Zufällig", { play(null, shuffle = true) }, kind = ButtonKind.SECONDARY, icon = Icons.Rounded.Shuffle, enabled = items.count { !it.isWebPage } > 1)
                }
            }
            item(key = "add") {
                Row(Modifier.padding(horizontal = Space.page).padding(bottom = Space.xs)) {
                    NovaButton("Adresse hinzufügen", { adding = true }, kind = ButtonKind.GHOST, icon = Icons.Rounded.Add)
                }
            }
            if (items.isEmpty()) {
                item(key = "empty") {
                    EmptyState(Icons.AutoMirrored.Rounded.PlaylistPlay, "Diese Playlist ist leer", "Füge Video-Adressen hinzu oder speichere erkannte Videos direkt aus dem Browser hierher.")
                }
            }
            itemsIndexed(items, key = { _, item -> item.id }) { _, item ->
                ReorderableItem(reorder, key = item.id) { dragging ->
                    var rowMenu by remember { mutableStateOf(false) }
                    ListRow(
                        item.title,
                        modifier = Modifier.background(if (dragging) c.surfaceHigh else Color.Transparent),
                        subtitle = if (item.isWebPage) "Webseite · ${UrlUtils.displayHost(item.pageUrl)}"
                        else listOfNotNull(runCatching { StreamType.valueOf(item.streamType).label }.getOrNull(), UrlUtils.displayHost(item.pageUrl ?: item.mediaUrl), item.durationMs?.let(TimeFormat::clock)).joinToString(" · "),
                        onClick = { if (item.isWebPage) item.pageUrl?.let { nav.openInBrowser(container, it) } else play(item) },
                        leading = {
                            if (item.isWebPage) Box(Modifier.size(width = 64.dp, height = 40.dp).clip(Radius.sm).background(c.surfaceHigh), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Public, null, tint = c.textMuted) }
                            else Artwork(item.artworkUrl, item.title, Modifier.size(width = 64.dp, height = 40.dp), shape = Radius.sm)
                        },
                        trailing = {
                            Box {
                                NovaIconButton(Icons.Rounded.MoreVert, "Aktionen für ${item.title}", { rowMenu = true }, tint = c.textMuted)
                                DropdownMenu(rowMenu, { rowMenu = false }, containerColor = c.surfaceHigh) {
                                    DropdownMenuItem({ Text("Bearbeiten") }, { rowMenu = false; editing = item })
                                    item.pageUrl?.let { page -> DropdownMenuItem({ Text("Seite öffnen") }, { rowMenu = false; nav.openInBrowser(container, page) }) }
                                    DropdownMenuItem({ Text("Entfernen", color = c.danger) }, { rowMenu = false; scope.launch { container.playlists.deleteItem(item) } })
                                }
                            }
                            NovaIconButton(
                                Icons.Rounded.DragHandle, "Verschieben", {}, tint = c.textMuted,
                                modifier = Modifier.draggableHandle(onDragStopped = {
                                    val from = stored.indexOfFirst { it.id == item.id }
                                    val to = items.indexOfFirst { it.id == item.id }
                                    if (from >= 0 && to >= 0 && from != to) scope.launch { container.playlists.moveItem(playlistId, from, to) }
                                }),
                            )
                        },
                    )
                }
            }
            item(key = "bottom") { Spacer(Modifier.height(Space.xxl)) }
        }
    }

    if (renaming) {
        InputDialog("Playlist bearbeiten", "Speichern", "Name", { name, description -> scope.launch { container.playlists.updateDetails(playlistId, name, description) } }, { renaming = false },
            initialFirst = playlist?.name.orEmpty(), secondLabel = "Beschreibung", initialSecond = playlist?.description.orEmpty())
    }
    if (adding) {
        InputDialog("Adresse hinzufügen", "Hinzufügen", "https://…", { url, title ->
            scope.launch {
                val full = UrlUtils.toNavigableUrl(url, "%s")?.takeIf(UrlUtils::isHttpUrl)
                if (full == null || container.playlists.addUrl(playlistId, full, title) == null) showMessage("Das ist keine gültige Web-Adresse.")
            }
        }, { adding = false }, secondLabel = "Titel (optional)", firstKeyboard = KeyboardType.Uri)
    }
    editing?.let { item ->
        InputDialog("Eintrag bearbeiten", "Speichern", "Titel", { title, url ->
            scope.launch {
                if (!UrlUtils.isHttpUrl(url)) showMessage("Das ist keine gültige Web-Adresse.")
                else container.playlists.updateItem(if (item.isWebPage) item.copy(title = title, pageUrl = url) else item.copy(title = title, mediaUrl = url))
            }
        }, { editing = null }, initialFirst = item.title, secondLabel = "Adresse", initialSecond = item.mediaUrl ?: item.pageUrl.orEmpty())
    }
    if (deleting) {
        ConfirmDialog("Playlist löschen?", "„${playlist?.name.orEmpty()}“ und alle Einträge werden entfernt.", "Löschen", { scope.launch { container.playlists.delete(playlistId); nav.playlistId = null } }, { deleting = false }, destructive = true)
    }
}

private const val HEADER_ITEMS = 3
