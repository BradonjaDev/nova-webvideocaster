package dev.bradonja.novacast.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tv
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bradonja.novacast.cast.CastConnectionState
import dev.bradonja.novacast.core.EpisodeInfoParser
import dev.bradonja.novacast.core.TimeFormat
import dev.bradonja.novacast.core.UrlUtils
import dev.bradonja.novacast.data.db.BookmarkEntity
import dev.bradonja.novacast.data.db.PlaylistWithCount
import dev.bradonja.novacast.data.db.SiteVisits
import dev.bradonja.novacast.data.db.WatchHistoryEntity
import dev.bradonja.novacast.data.toMedia
import dev.bradonja.novacast.series.SeriesTile
import dev.bradonja.novacast.series.label
import dev.bradonja.novacast.ui.LibraryTab
import dev.bradonja.novacast.ui.LocalContainer
import dev.bradonja.novacast.ui.LocalNav
import dev.bradonja.novacast.ui.MainTab
import dev.bradonja.novacast.ui.components.Artwork
import dev.bradonja.novacast.ui.components.CastChip
import dev.bradonja.novacast.ui.components.EmptyState
import dev.bradonja.novacast.ui.components.ListRow
import dev.bradonja.novacast.ui.components.NovaIconButton
import dev.bradonja.novacast.ui.components.SectionHeader
import dev.bradonja.novacast.ui.components.SiteIcon
import dev.bradonja.novacast.ui.components.ThinProgress
import dev.bradonja.novacast.ui.components.headerWash
import dev.bradonja.novacast.ui.theme.Nova
import dev.bradonja.novacast.ui.theme.Radius
import dev.bradonja.novacast.ui.theme.Size
import dev.bradonja.novacast.ui.theme.Space
import kotlinx.coroutines.launch

data class ContinueItem(
    val id: Long,
    val title: String,
    val detail: String,
    val artworkUrl: String?,
    /** Null when the TV never reported a position; then no bar is drawn. */
    val progress: Float?,
    val remaining: String?,
)

data class SiteItem(val url: String, val title: String, val faviconPath: String?)

data class HomeUiState(
    val connection: CastConnectionState = CastConnectionState.Disconnected(),
    val continueWatching: List<ContinueItem> = emptyList(),
    val favorites: List<SiteItem> = emptyList(),
    val recentSites: List<SiteItem> = emptyList(),
    val playlists: List<PlaylistWithCount> = emptyList(),
    val loaded: Boolean = true,
    val series: List<SeriesTile> = emptyList(),
)

interface HomeActions {
    fun openCast()
    fun openSettings()
    fun openSearch()
    fun openSite(url: String)
    fun resume(id: Long)
    fun openPage(id: Long)
    fun markCompleted(id: Long)
    fun removeFromHistory(id: Long)
    fun openPlaylist(id: Long)
    fun showAllFavorites()
    fun showAllPlaylists()
    fun showHistory()
    fun openSeries(id: Long) = Unit
    fun playNext(series: SeriesTile) = Unit
    fun showAllSeries() = Unit
}

fun WatchHistoryEntity.toContinueItem(now: Long = System.currentTimeMillis()): ContinueItem {
    val info = EpisodeInfoParser.parse(pageTitle ?: title, pageUrl)
    val name = info.seriesTitle?.takeIf { info.label != null } ?: title
    val source = if (isLocalFile) "Lokale Datei" else UrlUtils.displayHost(pageUrl ?: mediaUrl)
    return ContinueItem(
        id = id, title = name,
        detail = listOfNotNull(info.label, source, TimeFormat.relative(lastPlayedAt, now)).joinToString(" · "),
        artworkUrl = artworkUrl,
        progress = TimeFormat.progress(positionMs, durationMs),
        remaining = TimeFormat.remaining(positionMs, durationMs),
    )
}

@Composable
fun HomeScreen(contentPadding: PaddingValues) {
    val container = LocalContainer.current
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val connection by container.session.state.collectAsStateWithLifecycle()
    val history by remember { container.watchHistory.observeContinueWatching(12) }.collectAsStateWithLifecycle(null)
    val bookmarks by remember { container.bookmarks.observeAll() }.collectAsStateWithLifecycle(emptyList<BookmarkEntity>())
    val visited by remember { container.browserHistory.recentPages(12) }.collectAsStateWithLifecycle(emptyList<SiteVisits>())
    val playlists by remember { container.playlists.observePlaylists() }.collectAsStateWithLifecycle(emptyList<PlaylistWithCount>())

    val series by remember { container.series.observeTiles() }.collectAsStateWithLifecycle(emptyList<SeriesTile>())

    val favoriteUrls = bookmarks.map { it.url }.toSet()
    val state = HomeUiState(
        connection = connection,
        continueWatching = history.orEmpty().map { it.toContinueItem() },
        favorites = bookmarks.filter { it.pinned }.take(12).map { SiteItem(it.url, it.title, container.favicons.pathFor(it.url)) },
        recentSites = visited.filter { it.url !in favoriteUrls }.take(3).map { SiteItem(it.url, it.title, container.favicons.pathFor(it.url)) },
        playlists = playlists.take(8),
        loaded = history != null,
        series = series,
    )
    val actions = remember(container, nav) {
        object : HomeActions {
            override fun openCast() { nav.devicePickerOpen = true }
            override fun openSettings() { nav.settingsOpen = true }
            override fun openSearch() {
                if (container.browser.activeTab?.isStartPage != true) container.browser.newTab()
                nav.tab = MainTab.BROWSER
            }
            override fun openSite(url: String) = nav.openInBrowser(container, url)
            override fun resume(id: Long) { scope.launch { container.watchHistory.byId(id)?.let { container.playback.resume(it.toMedia()) } } }
            override fun openPage(id: Long) { scope.launch { container.watchHistory.byId(id)?.pageUrl?.let { nav.openInBrowser(container, it) } } }
            override fun markCompleted(id: Long) { scope.launch { container.watchHistory.setCompleted(id, true) } }
            override fun removeFromHistory(id: Long) { scope.launch { container.watchHistory.delete(id) } }
            override fun openPlaylist(id: Long) { nav.playlistId = id }
            override fun showAllFavorites() { nav.libraryTab = LibraryTab.FAVORITES; nav.tab = MainTab.LIBRARY }
            override fun showAllPlaylists() { nav.libraryTab = LibraryTab.PLAYLISTS; nav.tab = MainTab.LIBRARY }
            override fun openSeries(id: Long) { nav.seriesId = id }
            override fun playNext(series: SeriesTile) { series.resume?.let { nav.playEpisode(container, it, series.title) } }
            override fun showAllSeries() { nav.libraryTab = LibraryTab.SERIES; nav.tab = MainTab.LIBRARY }
            override fun showHistory() { nav.libraryTab = LibraryTab.HISTORY; nav.tab = MainTab.LIBRARY }
        }
    }
    HomeContent(state, actions, contentPadding)
}

@Composable
fun HomeContent(state: HomeUiState, actions: HomeActions, contentPadding: PaddingValues = PaddingValues()) {
    val c = Nova.colors
    LazyColumn(Modifier.fillMaxSize().background(c.bg), contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + Space.xl)) {
        item(key = "header") {
            Column(Modifier.fillMaxWidth().background(headerWash()).statusBarsPadding().padding(top = Space.sm, bottom = Space.lg)) {
                Row(Modifier.padding(start = Space.page, end = Space.xs), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("NovaCast", style = Nova.type.display, color = c.text)
                        Text(
                            when (val s = state.connection) {
                                is CastConnectionState.Connected -> "Verbunden mit ${s.deviceName}"
                                is CastConnectionState.Connecting -> "Verbinde mit ${s.deviceName} …"
                                is CastConnectionState.Reconnecting -> "Verbindung wird wiederhergestellt …"
                                else -> "Vom Browser auf den Fernseher"
                            },
                            style = Nova.type.body, color = if (state.connection.isConnected) c.ice else c.textMuted,
                        )
                    }
                    CastChip(state.connection, actions::openCast, compact = true)
                    NovaIconButton(Icons.Rounded.Settings, "Einstellungen", actions::openSettings, tint = c.textMuted)
                }
                Spacer(Modifier.height(Space.md))
                Row(
                    Modifier
                        .padding(horizontal = Space.page).fillMaxWidth().heightIn(min = 52.dp)
                        .clip(Radius.pill).background(c.surfaceRaised)
                        .clickable(role = Role.Button, onClick = actions::openSearch)
                        .semantics { contentDescription = "Suchen oder Adresse eingeben" }
                        .padding(horizontal = Space.md),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Search, null, tint = c.textMuted)
                    Spacer(Modifier.width(Space.sm))
                    Text("Suchen oder Adresse eingeben", style = Nova.type.body, color = c.textFaint)
                }
            }
        }

        if (state.continueWatching.isNotEmpty()) {
            item(key = "continue-h") { SectionHeader("Weiterschauen", actionLabel = "Verlauf", onAction = actions::showHistory) }
            item(key = "continue") {
                LazyRow(contentPadding = PaddingValues(horizontal = Space.page), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    items(state.continueWatching, key = { it.id }) { item -> ContinueCard(item, actions) }
                }
            }
        }

        if (state.series.isNotEmpty()) {
            item(key = "series-h") { SectionHeader("Deine Serien", actionLabel = "Alle", onAction = actions::showAllSeries) }
            item(key = "series") {
                LazyRow(contentPadding = PaddingValues(horizontal = Space.page), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    items(state.series, key = { it.id }) { s ->
                        Column(Modifier.width(116.dp).clickable(role = Role.Button) { actions.openSeries(s.id) }) {
                            Artwork(s.artworkUrl, s.title, Modifier.fillMaxWidth().aspectRatio(2f / 3f), shape = Radius.md) {
                                s.resume?.let { next ->
                                    NovaIconButton(Icons.Rounded.PlayArrow, "${s.title}, ${next.label()} abspielen", { actions.playNext(s) }, Modifier.align(Alignment.BottomEnd).padding(6.dp), tint = c.onAccent, background = c.accent, iconSize = 28.dp)
                                }
                            }
                            Spacer(Modifier.height(Space.xs))
                            Text(s.title, style = Nova.type.bodyStrong, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(s.resume?.let { "Weiter: ${it.label()}" } ?: "Alles gesehen", style = Nova.type.caption, color = c.textMuted)
                        }
                    }
                }
            }
        }

        item(key = "fav-h") { SectionHeader("Favoriten", actionLabel = if (state.favorites.isNotEmpty()) "Alle" else null, onAction = actions::showAllFavorites) }
        if (state.favorites.isEmpty()) {
            item(key = "fav-empty") {
                Hint("Seiten, die du oft nutzt, landen mit dem Stern im Browser hier – ein Tipp, und du bist wieder dort.")
            }
        } else {
            item(key = "fav") {
                LazyRow(contentPadding = PaddingValues(horizontal = Space.page), horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                    items(state.favorites, key = { it.url }) { site -> SiteTile(site) { actions.openSite(site.url) } }
                }
            }
        }

        if (state.recentSites.isNotEmpty()) {
            item(key = "recent-h") { SectionHeader("Zuletzt besucht") }
            items(state.recentSites, key = { "r" + it.url }) { site ->
                ListRow(
                    site.title, subtitle = UrlUtils.displayHost(site.url), onClick = { actions.openSite(site.url) },
                    leading = { SiteIcon(site.url, site.faviconPath) },
                )
            }
        }

        item(key = "pl-h") { SectionHeader("Playlists", actionLabel = "Alle", onAction = actions::showAllPlaylists) }
        if (state.playlists.isEmpty()) {
            item(key = "pl-empty") { Hint("Speichere erkannte Videos in Playlists, um ganze Staffeln am Stück auf den Fernseher zu schicken.") }
        } else {
            item(key = "pl") {
                LazyRow(contentPadding = PaddingValues(horizontal = Space.page), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    items(state.playlists, key = { it.id }) { p ->
                        Column(Modifier.width(132.dp).clickable(role = Role.Button) { actions.openPlaylist(p.id) }) {
                            Artwork(p.artworkUrl, p.name, Modifier.fillMaxWidth().aspectRatio(1f), shape = Radius.md)
                            Spacer(Modifier.height(Space.xs))
                            Text(p.name, style = Nova.type.bodyStrong, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (p.itemCount == 1) "1 Eintrag" else "${p.itemCount} Einträge", style = Nova.type.caption, color = c.textMuted)
                        }
                    }
                }
            }
        }

        if (state.loaded && state.continueWatching.isEmpty() && state.favorites.isEmpty() && state.playlists.isEmpty()) {
            item(key = "welcome") {
                EmptyState(
                    Icons.Rounded.Tv, "In drei Schritten zum Bild",
                    "Seite im Browser öffnen, Video starten, auf „Videos“ tippen. NovaCast merkt sich, was du geschaut hast.",
                    actionLabel = "Browser öffnen", onAction = actions::openSearch,
                )
            }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(
        text, style = Nova.type.body, color = Nova.colors.textMuted, textAlign = TextAlign.Start,
        modifier = Modifier.padding(horizontal = Space.page).fillMaxWidth().clip(Radius.md).background(Nova.colors.surface).padding(Space.md),
    )
}

@Composable
private fun SiteTile(site: SiteItem, onClick: () -> Unit) {
    Column(
        Modifier.width(84.dp).clip(Radius.md).clickable(role = Role.Button, onClick = onClick).padding(vertical = Space.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SiteIcon(site.url, site.faviconPath, size = 56.dp)
        Spacer(Modifier.height(6.dp))
        Text(site.title, style = Nova.type.caption, color = Nova.colors.text, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

@Composable
private fun ContinueCard(item: ContinueItem, actions: HomeActions) {
    val c = Nova.colors
    var menu by remember { mutableStateOf(false) }
    Column(Modifier.width(248.dp).clip(Radius.lg).background(c.surface).clickable(role = Role.Button, onClickLabel = "Weiterschauen") { actions.resume(item.id) }) {
        Artwork(item.artworkUrl, item.title, Modifier.fillMaxWidth().aspectRatio(16f / 9f), shape = Radius.lg, showInitial = false) {
            Box(Modifier.align(Alignment.Center).size(Size.touch).clip(Radius.pill).background(c.scrim), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.PlayArrow, null, tint = c.onScrim, modifier = Modifier.size(28.dp))
            }
            item.remaining?.let {
                Text(it, style = Nova.type.caption, color = c.onScrim, modifier = Modifier.align(Alignment.BottomEnd).padding(Space.xs).clip(Radius.sm).background(c.scrim).padding(horizontal = 6.dp, vertical = 2.dp))
            }
        }
        item.progress?.let { ThinProgress(it, Modifier.padding(start = Space.sm, end = Space.sm, top = Space.xs)) } ?: Spacer(Modifier.height(Space.sm - 1.dp))
        Row(Modifier.padding(start = Space.sm, top = Space.xs, bottom = Space.xs), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(item.title, style = Nova.type.bodyStrong, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(item.detail, style = Nova.type.caption, color = c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box {
                NovaIconButton(Icons.Rounded.MoreVert, "Weitere Aktionen für ${item.title}", { menu = true }, tint = c.textMuted)
                DropdownMenu(menu, { menu = false }, containerColor = c.surfaceHigh) {
                    DropdownMenuItem({ Text("Als gesehen markieren") }, { menu = false; actions.markCompleted(item.id) }, leadingIcon = { Icon(Icons.Rounded.Check, null) })
                    DropdownMenuItem({ Text("Seite öffnen") }, { menu = false; actions.openPage(item.id) })
                    DropdownMenuItem({ Text("Aus Verlauf entfernen") }, { menu = false; actions.removeFromHistory(item.id) })
                }
            }
        }
    }
}
