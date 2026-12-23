package dev.bradonja.novacast.ui.library

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bradonja.novacast.core.CastableMedia
import dev.bradonja.novacast.core.StreamType
import dev.bradonja.novacast.core.TimeFormat
import dev.bradonja.novacast.core.UrlUtils
import dev.bradonja.novacast.core.readAtMost
import dev.bradonja.novacast.data.M3uImportResult
import dev.bradonja.novacast.data.db.BookmarkEntity
import dev.bradonja.novacast.data.db.BookmarkFolderEntity
import dev.bradonja.novacast.data.db.BrowserHistoryEntity
import dev.bradonja.novacast.data.db.PlaylistWithCount
import dev.bradonja.novacast.data.db.WatchHistoryEntity
import dev.bradonja.novacast.data.toMedia
import dev.bradonja.novacast.ui.LibraryTab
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
import dev.bradonja.novacast.ui.components.NovaTextField
import dev.bradonja.novacast.ui.components.SiteIcon
import dev.bradonja.novacast.ui.components.ThinProgress
import dev.bradonja.novacast.ui.home.toContinueItem
import dev.bradonja.novacast.ui.theme.Nova
import dev.bradonja.novacast.ui.theme.Radius
import dev.bradonja.novacast.ui.theme.Size
import dev.bradonja.novacast.ui.theme.Space
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun LibraryScreen(contentPadding: PaddingValues, showMessage: (String) -> Unit) {
    val nav = LocalNav.current
    val c = Nova.colors
    Column(Modifier.fillMaxSize().background(c.bg).statusBarsPadding().padding(bottom = contentPadding.calculateBottomPadding())) {
        Text("Bibliothek", style = Nova.type.display, color = c.text, modifier = Modifier.padding(start = Space.page, top = Space.sm, bottom = Space.sm))
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Space.page), horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
            LibraryTab.entries.forEach { tab -> Chip(tab.label, nav.libraryTab == tab) { nav.libraryTab = tab } }
        }
        Spacer(Modifier.height(Space.xs))
        when (nav.libraryTab) {
            LibraryTab.SERIES -> SeriesTab(showMessage)
            LibraryTab.PLAYLISTS -> PlaylistsTab(showMessage)
            LibraryTab.FAVORITES -> FavoritesTab(showMessage)
            LibraryTab.HISTORY -> HistoryTab()
            LibraryTab.LOCAL -> LocalTab(showMessage)
        }
    }
}

@Composable
internal fun Chip(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = Nova.colors
    Box(
        modifier.heightIn(min = Size.touch).semantics { this.selected = selected }.clickable(role = Role.Tab, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label, style = Nova.type.label, color = if (selected) c.onAccent else c.textMuted,
            modifier = Modifier.clip(Radius.pill).background(if (selected) c.accent else c.surfaceRaised).padding(horizontal = Space.md, vertical = Space.xs),
        )
    }
}

@Composable
private fun PlaylistsTab(showMessage: (String) -> Unit) {
    val container = LocalContainer.current
    val nav = LocalNav.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val playlists by remember { container.playlists.observePlaylists() }.collectAsStateWithLifecycle(null)
    var creating by remember { mutableStateOf(false) }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val (name, text) = withContext(Dispatchers.IO) {
                val display = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
                display?.substringBeforeLast('.') to runCatching { context.contentResolver.openInputStream(uri)?.use { it.readAtMost(4 * 1024 * 1024).toString(Charsets.UTF_8) } }.getOrNull()
            }
            when (val result = text?.let { container.playlists.importM3u(it, name ?: "Importierte Playlist") }) {
                is M3uImportResult.Imported -> {
                    showMessage("${result.count} Einträge importiert" + if (result.skipped > 0) " · ${result.skipped} übersprungen (keine Web-Adresse)" else "")
                    nav.playlistId = result.playlistId
                }
                M3uImportResult.IsHlsManifest -> showMessage("Das ist das Manifest eines einzelnen HLS-Streams, keine Playlist. Füge stattdessen seine Adresse einer Playlist hinzu.")
                else -> showMessage("In der Datei wurden keine abspielbaren Web-Adressen gefunden.")
            }
        }
    }

    Row(Modifier.padding(horizontal = Space.page, vertical = Space.xs), horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
        NovaButton("Neue Playlist", { creating = true }, icon = Icons.Rounded.Add)
        NovaButton("M3U importieren", { importer.launch(arrayOf("*/*")) }, kind = ButtonKind.SECONDARY)
    }
    SeriesImportButton(showMessage, Modifier.padding(horizontal = Space.page))
    val list = playlists
    when {
        list == null -> Unit
        list.isEmpty() -> EmptyState(Icons.AutoMirrored.Rounded.PlaylistPlay, "Noch keine Playlists", "Sammle Folgen oder Lieblingsvideos und schicke sie am Stück auf den Fernseher.")
        else -> LazyColumn(Modifier.fillMaxSize()) {
            items(list, key = { it.id }) { p -> PlaylistRow(p) { nav.playlistId = p.id } }
        }
    }
    if (creating) InputDialog("Neue Playlist", "Erstellen", "Name", { name, description -> scope.launch { nav.playlistId = container.playlists.create(name, description) } }, { creating = false }, secondLabel = "Beschreibung (optional)")
}

@Composable
private fun PlaylistRow(p: PlaylistWithCount, onClick: () -> Unit) {
    ListRow(
        p.name,
        subtitle = listOfNotNull(if (p.itemCount == 1) "1 Eintrag" else "${p.itemCount} Einträge", p.lastPlayedAt?.let { "zuletzt " + TimeFormat.relative(it) }).joinToString(" · "),
        onClick = onClick,
        leading = { Artwork(p.artworkUrl, p.name, Modifier.size(52.dp), shape = Radius.sm) },
    )
}

@Composable
private fun FavoritesTab(showMessage: (String) -> Unit) {
    val container = LocalContainer.current
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val c = Nova.colors
    var query by remember { mutableStateOf("") }
    var folderId by remember { mutableStateOf<Long?>(null) }
    val all by remember { container.bookmarks.observeAll() }.collectAsStateWithLifecycle(null)
    val folders by remember { container.bookmarks.observeFolders() }.collectAsStateWithLifecycle(emptyList<BookmarkFolderEntity>())
    var editing by remember { mutableStateOf<BookmarkEntity?>(null) }
    var moving by remember { mutableStateOf<BookmarkEntity?>(null) }
    var addingFolder by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var deletingFolder by remember { mutableStateOf<BookmarkFolderEntity?>(null) }

    NovaTextField(query, { query = it }, "Favoriten durchsuchen", Modifier.padding(horizontal = Space.page), leading = { Icon(Icons.Rounded.Search, null, tint = c.textMuted) })
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Space.page), horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
        Chip("Alle", folderId == null) { folderId = null }
        folders.forEach { f -> Chip(f.name, folderId == f.id) { folderId = f.id } }
        Chip("+ Ordner", false) { addingFolder = true }
    }
    folders.firstOrNull { it.id == folderId }?.let { folder ->
        Row(Modifier.padding(horizontal = Space.page)) { NovaButton("Ordner „${folder.name}“ löschen", { deletingFolder = folder }, kind = ButtonKind.GHOST) }
    }
    val list = all?.filter { (folderId == null || it.folderId == folderId) && (query.isBlank() || it.title.contains(query, true) || it.url.contains(query, true)) }
    when {
        list == null -> Unit
        all.isNullOrEmpty() -> EmptyState(Icons.Rounded.StarBorder, "Noch keine Favoriten", "Tippe im Browser auf den Stern, um eine Seite zu merken – oder füge hier eine Adresse hinzu.", actionLabel = "Adresse hinzufügen", onAction = { adding = true })
        list.isEmpty() -> EmptyState(Icons.Rounded.Search, "Nichts gefunden", "Kein Favorit passt zu dieser Suche oder diesem Ordner.")
        else -> LazyColumn(Modifier.fillMaxSize()) {
            items(list, key = { it.id }) { b ->
                var menu by remember { mutableStateOf(false) }
                ListRow(
                    b.title,
                    subtitle = listOfNotNull(UrlUtils.displayHost(b.url), folders.firstOrNull { it.id == b.folderId }?.name, b.visitCount.takeIf { it > 0 }?.let { "${it}× besucht" }).joinToString(" · "),
                    onClick = { nav.openInBrowser(container, b.url) },
                    leading = { SiteIcon(b.url, container.favicons.pathFor(b.url)) },
                    trailing = {
                        if (b.pinned) Icon(Icons.Rounded.PushPin, "Im Schnellzugriff", tint = c.textFaint, modifier = Modifier.size(16.dp))
                        Box {
                            NovaIconButton(Icons.Rounded.MoreVert, "Aktionen für ${b.title}", { menu = true }, tint = c.textMuted)
                            DropdownMenu(menu, { menu = false }, containerColor = c.surfaceHigh) {
                                DropdownMenuItem({ Text("Bearbeiten") }, { menu = false; editing = b })
                                DropdownMenuItem({ Text("In Ordner verschieben") }, { menu = false; moving = b }, leadingIcon = { Icon(Icons.Rounded.Folder, null) })
                                DropdownMenuItem({ Text(if (b.pinned) "Aus Schnellzugriff entfernen" else "Zum Schnellzugriff") }, { menu = false; scope.launch { container.bookmarks.update(b.copy(pinned = !b.pinned)) } })
                                DropdownMenuItem({ Text("Löschen", color = c.danger) }, { menu = false; scope.launch { container.bookmarks.delete(b.id); showMessage("Favorit gelöscht") } })
                            }
                        }
                    },
                )
            }
            item { Row(Modifier.padding(Space.page)) { NovaButton("Adresse hinzufügen", { adding = true }, kind = ButtonKind.SECONDARY, icon = Icons.Rounded.Add) } }
        }
    }

    editing?.let { b ->
        InputDialog("Favorit bearbeiten", "Speichern", "Titel", { title, url -> scope.launch { if (UrlUtils.isHttpUrl(url)) container.bookmarks.update(b.copy(title = title, url = url)) else showMessage("Das ist keine gültige Web-Adresse.") } }, { editing = null }, initialFirst = b.title, secondLabel = "Adresse", initialSecond = b.url)
    }
    if (adding) {
        InputDialog("Favorit hinzufügen", "Hinzufügen", "Adresse, z. B. beispiel.de", { url, title ->
            scope.launch {
                val full = UrlUtils.toNavigableUrl(url, "%s")?.takeIf(UrlUtils::isHttpUrl)
                if (full == null || container.bookmarks.add(full, title, folderId) == null) showMessage("Das ist keine gültige Web-Adresse.")
            }
        }, { adding = false }, secondLabel = "Titel (optional)", firstKeyboard = KeyboardType.Uri)
    }
    if (addingFolder) InputDialog("Neuer Ordner", "Erstellen", "Name", { name, _ -> scope.launch { folderId = container.bookmarks.createFolder(name) } }, { addingFolder = false })
    moving?.let { b ->
        dev.bradonja.novacast.ui.components.NovaSheet({ moving = null }, "In Ordner verschieben") {
            ListRow("Kein Ordner", onClick = { scope.launch { container.bookmarks.update(b.copy(folderId = null)) }; moving = null })
            folders.forEach { f -> ListRow(f.name, onClick = { scope.launch { container.bookmarks.update(b.copy(folderId = f.id)) }; moving = null }, leading = { Icon(Icons.Rounded.Folder, null, tint = c.textMuted) }) }
        }
    }
    deletingFolder?.let { f ->
        ConfirmDialog("Ordner löschen?", "Die Favoriten im Ordner „${f.name}“ bleiben erhalten und stehen danach ohne Ordner in der Liste.", "Löschen", { scope.launch { container.bookmarks.deleteFolder(f.id); folderId = null } }, { deletingFolder = null }, destructive = true)
    }
}

@Composable
private fun HistoryTab() {
    val container = LocalContainer.current
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    var videos by remember { mutableStateOf(true) }
    var clearing by remember { mutableStateOf(false) }
    val watched by remember { container.watchHistory.observeRecent() }.collectAsStateWithLifecycle(null)
    val pages by remember { container.browserHistory.observeRecent() }.collectAsStateWithLifecycle(null)

    Row(Modifier.padding(horizontal = Space.page), horizontalArrangement = Arrangement.spacedBy(Space.xs), verticalAlignment = Alignment.CenterVertically) {
        Chip("Videos", videos) { videos = true }
        Chip("Webseiten", !videos) { videos = false }
        Spacer(Modifier.weight(1f))
        if ((videos && !watched.isNullOrEmpty()) || (!videos && !pages.isNullOrEmpty())) NovaButton("Leeren", { clearing = true }, kind = ButtonKind.GHOST)
    }
    if (videos) {
        val list = watched
        when {
            list == null -> Unit
            list.isEmpty() -> EmptyState(Icons.Rounded.History, "Noch nichts geschaut", "Alles, was du auf den Fernseher schickst, erscheint hier – mit der Stelle, an der du aufgehört hast.")
            else -> LazyColumn(Modifier.fillMaxSize()) { items(list, key = { it.id }) { entry -> WatchRow(entry) } }
        }
    } else {
        val list = pages
        when {
            list == null -> Unit
            list.isEmpty() -> EmptyState(Icons.Rounded.History, "Kein Browserverlauf", "Besuchte Seiten erscheinen hier. In den Einstellungen lässt sich das Speichern abschalten.")
            else -> LazyColumn(Modifier.fillMaxSize()) {
                items(list, key = { it.id }) { page: BrowserHistoryEntity ->
                    ListRow(
                        page.title, subtitle = UrlUtils.displayHost(page.url) + " · " + TimeFormat.relative(page.visitedAt), onClick = { nav.openInBrowser(container, page.url) },
                        leading = { SiteIcon(page.url, container.favicons.pathFor(page.url)) },
                    )
                }
            }
        }
    }
    if (clearing) {
        ConfirmDialog(
            if (videos) "Videoverlauf leeren?" else "Browserverlauf leeren?",
            if (videos) "Alle Einträge unter „Weiterschauen“ und ihre gespeicherten Positionen werden gelöscht." else "Alle besuchten Seiten werden aus dem Verlauf entfernt.",
            "Leeren", { scope.launch { if (videos) container.watchHistory.clear() else container.browserHistory.clear() } }, { clearing = false }, destructive = true,
        )
    }
}

@Composable
private fun WatchRow(entry: WatchHistoryEntity) {
    val container = LocalContainer.current
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val c = Nova.colors
    val item = remember(entry) { entry.toContinueItem() }
    var menu by remember { mutableStateOf(false) }
    Column {
        ListRow(
            item.title,
            subtitle = listOfNotNull(item.detail, item.remaining?.takeIf { !entry.completed }).joinToString(" · "),
            onClick = { container.playback.resume(entry.toMedia()) },
            leading = {
                Artwork(entry.artworkUrl, item.title, Modifier.size(width = 80.dp, height = 48.dp), shape = Radius.sm) {
                    if (entry.completed) Icon(Icons.Rounded.CheckCircle, "Gesehen", tint = c.success, modifier = Modifier.align(Alignment.TopEnd).padding(3.dp).size(18.dp))
                }
            },
            trailing = {
                Box {
                    NovaIconButton(Icons.Rounded.MoreVert, "Aktionen für ${item.title}", { menu = true }, tint = c.textMuted)
                    DropdownMenu(menu, { menu = false }, containerColor = c.surfaceHigh) {
                        DropdownMenuItem({ Text(if (entry.completed) "Als ungesehen markieren" else "Als gesehen markieren") }, { menu = false; scope.launch { container.watchHistory.setCompleted(entry.id, !entry.completed) } })
                        entry.pageUrl?.let { page -> DropdownMenuItem({ Text("Seite öffnen") }, { menu = false; nav.openInBrowser(container, page) }) }
                        DropdownMenuItem({ Text("Entfernen", color = c.danger) }, { menu = false; scope.launch { container.watchHistory.delete(entry.id) } })
                    }
                }
            },
        )
        if (!entry.completed) item.progress?.let { ThinProgress(it, Modifier.padding(start = Space.page, end = Space.page)) }
    }
}

@Composable
private fun LocalTab(showMessage: (String) -> Unit) {
    val container = LocalContainer.current
    val context = LocalContext.current
    val watched by remember { container.watchHistory.observeRecent() }.collectAsStateWithLifecycle(emptyList<WatchHistoryEntity>())
    val local = watched.filter { it.isLocalFile }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        // Keep read access so the file can be continued later from "Weiterschauen".
        runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        val media = localMedia(context, uri)
        if (media == null) showMessage("Diese Datei kann nicht gelesen werden.") else container.playback.play(media)
    }
    Column(Modifier.padding(horizontal = Space.page, vertical = Space.xs)) {
        NovaButton("Video- oder Audiodatei wählen", { picker.launch(arrayOf("video/*", "audio/*")) }, Modifier.fillMaxWidth(), icon = Icons.Rounded.VideoFile)
        Spacer(Modifier.height(Space.xs))
        Text(
            "Lokale Dateien liefert das Handy selbst über das WLAN an den Fernseher. NovaCast wandelt nichts um: Der Fernseher muss das Format abspielen können (am sichersten MP4 mit H.264/AAC).",
            style = Nova.type.caption, color = Nova.colors.textMuted,
        )
    }
    if (local.isEmpty()) {
        EmptyState(Icons.Rounded.VideoFile, "Noch keine lokalen Medien", "Dateien, die du von hier aus abspielst, erscheinen zum Fortsetzen in dieser Liste.")
    } else {
        LazyColumn(Modifier.fillMaxSize()) { items(local, key = { it.id }) { entry -> WatchRow(entry) } }
    }
}

/** Builds a castable item for a document URI. Returns null when the provider gives no access. */
fun localMedia(context: android.content.Context, uri: Uri): CastableMedia? = runCatching {
    val resolver = context.contentResolver
    var name: String? = null
    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) name = it.getString(0) }
    val mime = resolver.getType(uri)
    resolver.openAssetFileDescriptor(uri, "r")?.close() ?: return null
    CastableMedia(
        id = "local-" + uri.toString().hashCode().toUInt().toString(16),
        url = uri.toString(),
        title = name?.substringBeforeLast('.') ?: "Lokale Datei",
        type = if (mime?.startsWith("audio/") == true) StreamType.AUDIO else StreamType.MP4,
        mimeType = mime,
        isLocalFile = true,
    )
}.getOrNull()
