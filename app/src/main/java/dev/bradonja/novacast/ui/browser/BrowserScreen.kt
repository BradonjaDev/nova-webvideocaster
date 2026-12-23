package dev.bradonja.novacast.ui.browser

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bradonja.novacast.browser.BrowserTab
import dev.bradonja.novacast.core.UrlUtils
import dev.bradonja.novacast.data.db.BookmarkEntity
import dev.bradonja.novacast.data.db.PlaylistWithCount
import dev.bradonja.novacast.data.db.SiteVisits
import dev.bradonja.novacast.detect.DetectedStream
import dev.bradonja.novacast.playback.PlayMode
import dev.bradonja.novacast.ui.LocalContainer
import dev.bradonja.novacast.ui.LocalNav
import dev.bradonja.novacast.ui.components.ButtonKind
import dev.bradonja.novacast.ui.components.CastChip
import dev.bradonja.novacast.ui.components.DetectedPill
import dev.bradonja.novacast.ui.components.EmptyState
import dev.bradonja.novacast.ui.components.ListRow
import dev.bradonja.novacast.ui.components.NovaButton
import dev.bradonja.novacast.ui.components.NovaIconButton
import dev.bradonja.novacast.ui.components.NovaSheet
import dev.bradonja.novacast.ui.components.NovaTextField
import dev.bradonja.novacast.ui.components.PlaylistPickerSheet
import dev.bradonja.novacast.ui.components.SectionHeader
import dev.bradonja.novacast.ui.components.SiteIcon
import dev.bradonja.novacast.ui.components.StreamSheetContent
import dev.bradonja.novacast.ui.theme.Nova
import dev.bradonja.novacast.ui.theme.Radius
import dev.bradonja.novacast.ui.theme.Size
import dev.bradonja.novacast.ui.theme.Space
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private const val BLOCKED_NOTICE_MS = 5000L

@Composable
fun BrowserScreen(contentPadding: PaddingValues, showMessage: (String) -> Unit) {
    val container = LocalContainer.current
    val nav = LocalNav.current
    val browser = container.browser
    val c = Nova.colors
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val focus = LocalFocusManager.current

    val tabs by browser.tabs.collectAsStateWithLifecycle()
    val activeId by browser.activeTabId.collectAsStateWithLifecycle()
    val tab = tabs.firstOrNull { it.id == activeId }
    val detected by container.detection.streams.collectAsStateWithLifecycle()
    val streams = detected[activeId].orEmpty()
    val connection by container.session.state.collectAsStateWithLifecycle()
    val settings by container.settings.collectAsStateWithLifecycle()
    val bookmark by remember(tab?.url) { container.bookmarks.observe(tab?.url.orEmpty()) }.collectAsStateWithLifecycle(null)
    val playlists by remember { container.playlists.observePlaylists() }.collectAsStateWithLifecycle(emptyList<PlaylistWithCount>())

    val episodePages by browser.episodePages.collectAsStateWithLifecycle()
    val episodePage = activeId?.let(episodePages::get)?.takeIf { it.episodes.isNotEmpty() }
    fun openSeries() {
        episodePage?.let { page -> scope.launch {
                val id = container.series.save(page)
                nav.seriesId = id
                // One tap stores the whole series, not only the season on this page.
                container.seriesImport.complete(id)
            } }
    }

    var streamsOpen by remember { mutableStateOf(false) }
    var tabsOpen by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var saveTarget by remember { mutableStateOf<DetectedStream?>(null) }
    var savePage by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { browser.restore() }
    DisposableEffect(Unit) {
        browser.setDetectionActive(true)
        onDispose { browser.setDetectionActive(false) }
    }
    LaunchedEffect(settings.desktopSite, settings.blockPopups) { browser.applySettings() }

    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    var address by remember { mutableStateOf("") }
    LaunchedEffect(tab?.url, focused) { if (!focused) address = tab?.url.orEmpty() }

    Column(Modifier.fillMaxSize().background(c.bg).statusBarsPadding().padding(bottom = contentPadding.calculateBottomPadding()).imePadding()) {
        // Address bar
        Row(Modifier.fillMaxWidth().padding(start = Space.sm, top = Space.xs, bottom = Space.xs), verticalAlignment = Alignment.CenterVertically) {
            NovaTextField(
                value = if (focused) address else tab?.takeIf { !it.isStartPage }?.let { UrlUtils.displayHost(it.url) }.orEmpty(),
                onValueChange = { address = it },
                placeholder = "Suchen oder Adresse eingeben",
                modifier = Modifier.weight(1f),
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Go,
                onImeAction = { if (address.isNotBlank()) browser.load(address); focus.clearFocus() },
                interactionSource = interaction,
                leading = {
                    Icon(
                        when { tab == null || tab.isStartPage || focused -> Icons.Rounded.Search; tab.isSecure -> Icons.Rounded.Lock; else -> Icons.Rounded.Public },
                        if (tab?.isSecure == true) "Verschlüsselte Verbindung" else null,
                        tint = if (tab?.isSecure == true && !focused) c.success else c.textMuted, modifier = Modifier.padding(start = Space.xxs).size(18.dp),
                    )
                },
                trailing = {
                    when {
                        focused && address.isNotEmpty() -> NovaIconButton(Icons.Rounded.Close, "Eingabe löschen", { address = "" }, tint = c.textMuted, iconSize = 20.dp)
                        tab?.isLoading == true -> NovaIconButton(Icons.Rounded.Close, "Laden abbrechen", browser::stopLoading, tint = c.textMuted, iconSize = 20.dp)
                        tab != null && !tab.isStartPage -> NovaIconButton(Icons.Rounded.Refresh, "Neu laden", browser::reload, tint = c.textMuted, iconSize = 20.dp)
                    }
                },
            )
            Spacer(Modifier.width(Space.xs))
            CastChip(connection, { nav.devicePickerOpen = true }, compact = true)
            Box(
                Modifier.size(Size.touch).clip(Radius.pill).clickable(role = Role.Button) { tabsOpen = true }.semantics { contentDescription = "${tabs.size} Tabs anzeigen" },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(24.dp).clip(Radius.sm).background(c.surfaceHigh), contentAlignment = Alignment.Center) {
                    Text(tabs.size.coerceAtMost(99).toString(), style = Nova.type.caption, color = c.text)
                }
            }
            Box {
                NovaIconButton(Icons.Rounded.MoreVert, "Menü", { menuOpen = true })
                DropdownMenu(menuOpen, { menuOpen = false }, containerColor = c.surfaceHigh) {
                    DropdownMenuItem({ Text("Neuer Tab") }, { menuOpen = false; browser.newTab() })
                    if (tab != null && !tab.isStartPage) {
                        DropdownMenuItem({ Text("Seite teilen") }, {
                            menuOpen = false
                            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, tab.url), null))
                        })
                        DropdownMenuItem({ Text("Seite in Playlist speichern") }, { menuOpen = false; savePage = true })
                    }
                    DropdownMenuItem({ Text(if (settings.desktopSite) "Mobile Ansicht" else "Desktop-Ansicht") }, {
                        menuOpen = false
                        scope.launch {
                            val target = !settings.desktopSite
                            container.settingsRepository.update { it.copy(desktopSite = target) }
                            // Reload only once the new user agent is really in place.
                            container.settings.first { it.desktopSite == target }
                            browser.applySettings()
                            browser.reload()
                        }
                    })
                }
            }
        }
        if (tab?.isLoading == true) {
            LinearProgressIndicator(progress = { tab.progress / 100f }, Modifier.fillMaxWidth().height(2.dp), color = c.accent, trackColor = c.surface)
        } else Spacer(Modifier.height(2.dp))

        // Page
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                tab == null || tab.isStartPage -> StartPage(onOpen = { browser.load(it) })
                tab.error != null -> EmptyState(Icons.Rounded.ErrorOutline, "Seite nicht geladen", tab.error, Modifier.align(Alignment.Center), "Neu laden") { browser.load(tab.url) }
                else -> key(tab.id) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { FrameLayout(it) },
                        update = { frame ->
                            val view = browser.webViewFor(tab.id)
                            if (view != null && frame.getChildAt(0) !== view) {
                                frame.removeAllViews()
                                (view.parent as? ViewGroup)?.removeView(view)
                                frame.addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                            }
                        },
                        onRelease = { it.removeAllViews() },
                    )
                }
            }
            // Blocked windows and redirects: a brief notice that leaves on its own.
            val blocked = tab?.blocked
            LaunchedEffect(tab?.id, blocked) {
                if (tab != null && blocked != null) { delay(BLOCKED_NOTICE_MS); browser.dismissBlocked(tab.id) }
            }
            androidx.compose.animation.AnimatedVisibility(blocked != null, Modifier.align(Alignment.BottomCenter).padding(Space.sm), enter = fadeIn(), exit = fadeOut()) {
                if (tab != null && blocked != null) Row(Modifier.clip(Radius.pill).background(c.surfaceHigh).padding(start = Space.md), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f, fill = false)) {
                        Text(if (blocked.isPopup) "Pop-up blockiert" else "Weiterleitung blockiert", style = Nova.type.label, color = c.text)
                        Text(UrlUtils.displayHost(blocked.url), style = Nova.type.caption, color = c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    NovaButton("Öffnen", { browser.openBlocked(tab.id) }, kind = ButtonKind.GHOST)
                    NovaIconButton(Icons.Rounded.Close, "Hinweis schließen", { browser.dismissBlocked(tab.id) }, tint = c.textMuted, iconSize = 18.dp)
                }
            }
        }

        // Toolbar
        Row(Modifier.fillMaxWidth().background(c.surface).padding(horizontal = Space.xs, vertical = Space.xxs), verticalAlignment = Alignment.CenterVertically) {
            NovaIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Zurück", { browser.goBack() }, enabled = tab?.canGoBack == true)
            NovaIconButton(Icons.AutoMirrored.Rounded.ArrowForward, "Vorwärts", browser::goForward, enabled = tab?.canGoForward == true)
            NovaIconButton(Icons.Rounded.Home, "Startseite", browser::goHome, enabled = tab?.isStartPage == false)
            NovaIconButton(
                if (bookmark != null) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                if (bookmark != null) "Aus Favoriten entfernen" else "Zu Favoriten hinzufügen",
                {
                    val current = tab ?: return@NovaIconButton
                    scope.launch { showMessage(if (container.bookmarks.toggle(current.url, current.title)) "Zu Favoriten hinzugefügt" else "Aus Favoriten entfernt") }
                },
                enabled = tab?.isStartPage == false, tint = if (bookmark != null) c.warning else c.text,
            )
            Spacer(Modifier.weight(1f))
            if (episodePage != null) NovaButton("${episodePage.episodes.size} Folgen", ::openSeries, kind = ButtonKind.SECONDARY, modifier = Modifier.padding(end = Space.xs))
            DetectedPill(streams.size, { streamsOpen = true }, Modifier.padding(end = Space.xs))
        }
    }

    if (streamsOpen) {
        NovaSheet({ streamsOpen = false }) {
            StreamSheetContent(
                streams = streams,
                connectedDevice = connection.deviceNameOrNull.takeIf { connection.isConnected },
                onPlay = { streamsOpen = false; browser.pauseMedia(); container.playback.play(it.toMedia(), PlayMode.NOW) },
                onQueueNext = { container.playback.play(it.toMedia(), PlayMode.NEXT) },
                onQueueLast = { container.playback.play(it.toMedia(), PlayMode.LAST) },
                onSave = { saveTarget = it },
                onCopy = {
                    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Video-Link", it.url))
                    showMessage("Link kopiert")
                },
            )
        }
    }
    saveTarget?.let { stream ->
        PlaylistPickerSheet(
            playlists,
            onPick = { id -> scope.launch { container.playlists.addMedia(id, stream.toMedia()); showMessage("In Playlist gespeichert") } },
            onCreate = { name -> scope.launch { container.playlists.addMedia(container.playlists.create(name), stream.toMedia()); showMessage("Playlist „$name“ erstellt") } },
            onDismiss = { saveTarget = null },
        )
    }
    if (savePage && tab != null) {
        PlaylistPickerSheet(
            playlists,
            onPick = { id -> scope.launch { container.playlists.addUrl(id, tab.url, tab.title); showMessage("Seite gespeichert") } },
            onCreate = { name -> scope.launch { container.playlists.addUrl(container.playlists.create(name), tab.url, tab.title); showMessage("Playlist „$name“ erstellt") } },
            onDismiss = { savePage = false },
        )
    }
    if (tabsOpen) TabSheet(tabs, activeId, onSelect = { browser.selectTab(it); tabsOpen = false }, onClose = browser::closeTab, onNew = { browser.newTab(); tabsOpen = false }, onCloseAll = { browser.closeAllTabs(); tabsOpen = false }) { tabsOpen = false }
}

@Composable
private fun TabSheet(tabs: List<BrowserTab>, activeId: String?, onSelect: (String) -> Unit, onClose: (String) -> Unit, onNew: () -> Unit, onCloseAll: () -> Unit, onDismiss: () -> Unit) {
    val container = LocalContainer.current
    val c = Nova.colors
    NovaSheet(onDismiss, "Tabs", if (tabs.size == 1) "1 Tab geöffnet" else "${tabs.size} Tabs geöffnet") {
        LazyColumn(Modifier.heightIn(max = 420.dp)) {
            items(tabs, key = { it.id }) { tab ->
                ListRow(
                    tab.displayTitle, subtitle = if (tab.isStartPage) "Startseite" else UrlUtils.displayHost(tab.url), onClick = { onSelect(tab.id) },
                    modifier = Modifier.background(if (tab.id == activeId) c.surfaceRaised else androidx.compose.ui.graphics.Color.Transparent),
                    titleColor = if (tab.id == activeId) c.accent else c.text,
                    leading = { SiteIcon(tab.url, container.favicons.pathFor(tab.url)) },
                    trailing = { NovaIconButton(Icons.Rounded.Close, "Tab schließen", { onClose(tab.id) }, tint = c.textMuted) },
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = Space.page).padding(top = Space.sm), horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
            NovaButton("Neuer Tab", onNew, Modifier.weight(1f), icon = Icons.Rounded.Add)
            if (tabs.size > 1) NovaButton("Alle schließen", onCloseAll, kind = ButtonKind.SECONDARY)
        }
    }
}

/** What a new tab shows: the user's own favourites and most visited pages, not a web page. */
@Composable
private fun StartPage(onOpen: (String) -> Unit) {
    val container = LocalContainer.current
    val bookmarks by remember { container.bookmarks.observeAll() }.collectAsStateWithLifecycle(emptyList<BookmarkEntity>())
    val visited by remember { container.browserHistory.recentPages(3) }.collectAsStateWithLifecycle(emptyList<SiteVisits>())
    if (bookmarks.isEmpty() && visited.isEmpty()) {
        EmptyState(Icons.Rounded.Search, "Wohin soll es gehen?", "Gib oben eine Adresse oder einen Suchbegriff ein. Seiten mit Stern erscheinen künftig hier.")
        return
    }
    LazyVerticalGrid(GridCells.Adaptive(84.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(Space.sm), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
        if (bookmarks.isNotEmpty()) {
            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) { SectionHeader("Favoriten", Modifier.padding(start = 0.dp)) }
            items(bookmarks.take(16), key = { "b" + it.id }) { b -> Tile(b.url, b.title, container.favicons.pathFor(b.url)) { onOpen(b.url) } }
        }
        if (visited.isNotEmpty()) {
            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) { SectionHeader("Zuletzt besucht") }
            items(visited, key = { "v" + it.url }) { v -> Tile(v.url, v.title, container.favicons.pathFor(v.url)) { onOpen(v.url) } }
        }
    }
}

@Composable
private fun Tile(url: String, title: String, favicon: String?, onClick: () -> Unit) {
    Column(Modifier.clip(Radius.md).clickable(role = Role.Button, onClick = onClick).padding(vertical = Space.xs), horizontalAlignment = Alignment.CenterHorizontally) {
        SiteIcon(url, favicon, size = 56.dp)
        Spacer(Modifier.height(6.dp))
        Text(title, style = Nova.type.caption, color = Nova.colors.text, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

/** Shows the video a page put into fullscreen on top of everything else. */
@Composable
fun FullscreenVideoOverlay() {
    val container = LocalContainer.current
    val view by container.browser.fullscreenView.collectAsStateWithLifecycle()
    val current = view ?: return
    key(current) {
        AndroidView(
            modifier = Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black),
            factory = { ctx ->
                FrameLayout(ctx).apply {
                    (current.parent as? ViewGroup)?.removeView(current)
                    addView(current, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                }
            },
            onRelease = { it.removeAllViews() },
        )
    }
}
