package dev.bradonja.novacast.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bradonja.novacast.core.TimeFormat
import dev.bradonja.novacast.core.UrlUtils
import dev.bradonja.novacast.data.db.EpisodeEntity
import dev.bradonja.novacast.data.db.SeasonEntity
import dev.bradonja.novacast.data.db.SeriesWithCount
import dev.bradonja.novacast.data.db.WatchHistoryEntity
import dev.bradonja.novacast.series.EpisodeParser
import dev.bradonja.novacast.series.OpeningEpisode
import dev.bradonja.novacast.series.label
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
import dev.bradonja.novacast.ui.components.NovaSheet
import dev.bradonja.novacast.ui.components.ThinProgress
import dev.bradonja.novacast.ui.theme.Nova
import dev.bradonja.novacast.ui.theme.Radius
import dev.bradonja.novacast.ui.theme.Space
import kotlinx.coroutines.launch

data class EpisodeRow(val episode: EpisodeEntity, val progress: Float?, val completed: Boolean, val playing: Boolean)

@Composable
internal fun SeriesTab(showMessage: (String) -> Unit) {
    val container = LocalContainer.current
    val nav = LocalNav.current
    val list by remember { container.series.observeAll() }.collectAsStateWithLifecycle(null)
    val series = list ?: return
    SeriesImportButton(showMessage, Modifier.padding(horizontal = Space.page, vertical = Space.xs))
    if (series.isEmpty()) {
        EmptyState(Icons.Rounded.VideoLibrary, "Noch keine Serien", "Öffne im Browser die Seite einer Serie oder Folge. Findet NovaCast eine Folgenliste, erscheint unten „Folgen“ – ein Tipp, und die Serie liegt hier.")
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        items(series, key = { it.id }) { s: SeriesWithCount ->
            ListRow(
                s.title, subtitle = listOfNotNull("${s.episodeCount} Folgen", s.lastPlayedAt?.let { "zuletzt " + TimeFormat.relative(it) }).joinToString(" · "),
                onClick = { nav.seriesId = s.id }, leading = { Artwork(s.artworkUrl, s.title, Modifier.size(width = 44.dp, height = 64.dp), shape = Radius.sm) },
            )
        }
    }
}

/** Stores a whole series from the address of its page, without opening the browser. */
@Composable
internal fun SeriesImportButton(showMessage: (String) -> Unit, modifier: Modifier = Modifier) {
    val container = LocalContainer.current
    val nav = LocalNav.current
    val progress by container.seriesImport.progress.collectAsStateWithLifecycle()
    var asking by remember { mutableStateOf(false) }
    NovaButton(
        if (progress != null) "Serie wird gelesen …" else "Serie von Webseite", { asking = true }, modifier.fillMaxWidth(),
        kind = ButtonKind.SECONDARY, icon = Icons.Rounded.VideoLibrary, enabled = progress == null, loading = progress != null,
    )
    if (asking) {
        InputDialog("Ganze Serie speichern", "Auslesen", "Adresse der Serienseite", { input, _ ->
            val url = UrlUtils.toNavigableUrl(input, "%s")?.takeIf(UrlUtils::isHttpUrl)
            if (url == null) showMessage("Das ist keine gültige Web-Adresse.")
            else container.seriesImport.importFrom(url) { id -> if (id != null) nav.seriesId = id else showMessage("Auf dieser Seite wurde keine Folgenliste gefunden.") }
        }, { asking = false }, firstKeyboard = KeyboardType.Uri)
    }
}

@Composable
fun SeriesScreen(seriesId: Long, showMessage: (String) -> Unit) {
    val container = LocalContainer.current
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val series by remember(seriesId) { container.series.observe(seriesId) }.collectAsStateWithLifecycle(null)
    val episodes by remember(seriesId) { container.series.observeEpisodes(seriesId) }.collectAsStateWithLifecycle(null)
    val seasons by remember(seriesId) { container.series.observeSeasons(seriesId) }.collectAsStateWithLifecycle(emptyList<SeasonEntity>())
    val history by remember { container.watchHistory.observeRecent(1000) }.collectAsStateWithLifecycle(emptyList<WatchHistoryEntity>())
    val current by container.episodes.current.collectAsStateWithLifecycle()
    var chosen by remember(seriesId) { mutableStateOf<Int?>(null) }
    var loading by remember(seriesId) { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val progress by container.seriesImport.progress.collectAsStateWithLifecycle()
    val reading = progress?.takeIf { it.seriesId == seriesId }

    val all = episodes ?: return
    val watched = remember(history) { history.associateBy { EpisodeParser.normalize(it.historyKey) } }
    val rows = all.map { e ->
        val h = watched[e.url]
        EpisodeRow(e, TimeFormat.progress(h?.positionMs, h?.durationMs), h?.completed == true, current?.current?.id == e.id)
    }
    // Continue after what was watched last: the same episode if unfinished, otherwise the one after it.
    val last = rows.filter { watched[it.episode.url] != null }.maxByOrNull { watched[it.episode.url]!!.lastPlayedAt }
    val resume = when {
        last == null -> rows.firstOrNull { it.episode.season > 0 } ?: rows.firstOrNull()
        !last.completed -> last
        else -> rows.getOrNull(rows.indexOf(last) + 1)
    }
    val season = chosen ?: resume?.episode?.season ?: rows.firstOrNull()?.episode?.season ?: 0

    fun load(target: Int) {
        val url = seasons.firstOrNull { it.season == target }?.url ?: all.firstOrNull { it.season == target }?.url ?: series?.pageUrl ?: return
        if (loading) return
        loading = true
        scope.launch {
            val page = container.browser.readEpisodes(url)
            // A list that belongs to another series must not be mixed in.
            if (page != null && page.key == series?.seriesKey) container.series.save(page) else showMessage("Auf der Seite wurde keine Folgenliste gefunden.")
            loading = false
        }
    }
    LaunchedEffect(season, seasons.size) { if (chosen != null && all.none { it.season == season }) load(season) }

    SeriesContent(
        title = series?.title.orEmpty(), artworkUrl = series?.artworkUrl,
        seasons = (all.map { it.season } + seasons.map { it.season }).distinct().sorted(), season = season,
        rows = rows.filter { it.episode.season == season }, resume = resume, loading = loading || reading != null,
        readingLabel = reading?.takeIf { it.total > 0 }?.let { "Staffel ${it.done + 1} von ${it.total} wird gelesen …" },
        missingSeasons = seasons.count { s -> all.none { it.season == s.season } }, onLoadAll = { container.seriesImport.complete(seriesId) },
        onBack = { nav.seriesId = null }, onSeason = { chosen = it }, onRefresh = { load(season) }, onDelete = { deleting = true },
        onPage = { series?.let { nav.openInBrowser(container, it.pageUrl) } },
        onPlay = { nav.playEpisode(container, it, series?.title.orEmpty()) },
    )
    if (deleting) ConfirmDialog("Serie entfernen?", "Die Folgenliste wird gelöscht. Dein Verlauf bleibt erhalten.", "Entfernen", { scope.launch { container.series.delete(seriesId); nav.seriesId = null } }, { deleting = false }, destructive = true)
}

@Composable
fun SeriesContent(
    title: String, artworkUrl: String?, seasons: List<Int>, season: Int, rows: List<EpisodeRow>, resume: EpisodeRow?, loading: Boolean,
    onBack: () -> Unit, onSeason: (Int) -> Unit, onRefresh: () -> Unit, onDelete: () -> Unit, onPage: () -> Unit, onPlay: (EpisodeEntity) -> Unit,
    readingLabel: String? = null, missingSeasons: Int = 0, onLoadAll: () -> Unit = {},
) {
    val c = Nova.colors
    Column(Modifier.fillMaxSize().background(c.bg).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = Space.xs), verticalAlignment = Alignment.CenterVertically) {
            NovaIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Zurück", onBack)
            Spacer(Modifier.weight(1f))
            if (loading) CircularProgressIndicator(Modifier.padding(horizontal = Space.sm).size(22.dp), color = c.accent, strokeWidth = 2.dp)
            else NovaIconButton(Icons.Rounded.Refresh, "Folgenliste aktualisieren", onRefresh, tint = c.textMuted)
            NovaIconButton(Icons.Rounded.Public, "Webseite öffnen", onPage, tint = c.textMuted)
            NovaIconButton(Icons.Rounded.Delete, "Serie entfernen", onDelete, tint = c.textMuted)
        }
        Row(Modifier.padding(horizontal = Space.page), verticalAlignment = Alignment.CenterVertically) {
            Artwork(artworkUrl, title, Modifier.size(width = 84.dp, height = 120.dp), shape = Radius.md)
            Spacer(Modifier.width(Space.md))
            Column {
                Text(title, style = Nova.type.headline, color = c.text, maxLines = 3, overflow = TextOverflow.Ellipsis)
                if (resume != null) {
                    Spacer(Modifier.height(Space.sm))
                    NovaButton((if (resume.progress != null && !resume.completed) "Weiter: " else "Abspielen: ") + resume.episode.label(), { onPlay(resume.episode) }, icon = Icons.Rounded.PlayArrow)
                }
            }
        }
        if (seasons.size > 1) {
            Row(Modifier.padding(top = Space.sm).horizontalScroll(rememberScrollState()).padding(horizontal = Space.page), horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                seasons.forEach { s -> Chip(if (s == 0) "Extras" else "Staffel $s", s == season) { onSeason(s) } }
            }
        } else Spacer(Modifier.height(Space.md))
        if (readingLabel != null) Text(readingLabel, style = Nova.type.caption, color = c.accent, modifier = Modifier.padding(horizontal = Space.page, vertical = Space.xs))
        else if (missingSeasons > 0 && !loading) NovaButton(if (missingSeasons == 1) "Fehlende Staffel laden" else "$missingSeasons fehlende Staffeln laden", onLoadAll, Modifier.padding(horizontal = Space.xs), kind = ButtonKind.GHOST)
        if (rows.isEmpty()) {
            EmptyState(Icons.Rounded.VideoLibrary, if (loading) "Folgen werden geladen …" else "Keine Folgen geladen", if (loading) "Die Seite der Staffel wird gelesen." else "Tippe oben auf Aktualisieren, um die Folgen dieser Staffel zu laden.")
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(rows, key = { it.episode.id }) { row ->
                Column {
                    EpisodeListRow(row) { onPlay(row.episode) }
                    if (!row.completed) row.progress?.let { ThinProgress(it, Modifier.padding(horizontal = Space.page)) }
                }
            }
        }
    }
}

@Composable
private fun EpisodeListRow(row: EpisodeRow, onClick: () -> Unit) {
    val c = Nova.colors
    ListRow(
        row.episode.title ?: "Folge ${row.episode.number}",
        subtitle = when { row.playing -> "Läuft gerade"; row.episode.title != null -> "Folge ${row.episode.number}"; else -> null },
        onClick = { onClick() }, titleColor = if (row.playing) c.accent else c.text,
        leading = {
            Box(Modifier.size(44.dp).clip(Radius.sm).background(if (row.playing) c.accentContainer else c.surfaceRaised), contentAlignment = Alignment.Center) {
                Text(row.episode.number.toString(), style = Nova.type.bodyStrong, color = if (row.playing) c.onAccentContainer else c.textMuted)
            }
        },
        trailing = { if (row.completed) Icon(Icons.Rounded.CheckCircle, "Gesehen", tint = c.success, modifier = Modifier.padding(end = Space.md).size(20.dp)) else Spacer(Modifier.width(Space.md)) },
    )
}

/** Seasons and episodes inside the player: pick one and it plays, without leaving. */
@Composable
fun EpisodeSheet(seriesId: Long, seriesTitle: String, currentSeason: Int, onDismiss: () -> Unit) {
    val container = LocalContainer.current
    val nav = LocalNav.current
    val all by remember(seriesId) { container.series.observeEpisodes(seriesId) }.collectAsStateWithLifecycle(emptyList<EpisodeEntity>())
    val history by remember { container.watchHistory.observeRecent(1000) }.collectAsStateWithLifecycle(emptyList<WatchHistoryEntity>())
    val current by container.episodes.current.collectAsStateWithLifecycle()
    val done = remember(history) { history.filter { it.completed }.map { EpisodeParser.normalize(it.historyKey) }.toSet() }
    var season by remember { mutableStateOf(currentSeason) }
    val seasons = all.map { it.season }.distinct()
    NovaSheet(onDismiss, seriesTitle) {
        if (seasons.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Space.page), horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
            seasons.forEach { s -> Chip(if (s == 0) "Extras" else "Staffel $s", s == season) { season = s } }
        }
        LazyColumn(Modifier.heightIn(max = 460.dp)) {
            items(all.filter { it.season == season }, key = { it.id }) { e ->
                val playing = current?.current?.id == e.id
                EpisodeListRow(EpisodeRow(e, null, e.url in done, playing)) { nav.playEpisode(container, e, seriesTitle); onDismiss() }
            }
        }
    }
}

/** Tells the user an episode is on its way and, if its player needs one, asks for the tap. */
@Composable
fun EpisodeBanner(opening: OpeningEpisode, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    val c = Nova.colors
    Row(
        modifier.statusBarsPadding().padding(horizontal = Space.sm, vertical = Space.xs).fillMaxWidth().clip(Radius.lg).background(c.accentContainer).padding(start = Space.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(Modifier.size(20.dp), color = c.onAccentContainer, strokeWidth = 2.dp)
        Column(Modifier.weight(1f).padding(horizontal = Space.sm, vertical = Space.xs)) {
            Text("${opening.seriesTitle} · ${opening.episode.label()}", style = Nova.type.label, color = c.onAccentContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (opening.needsTap) "Starte das Video in der Seite. Es wechselt dann von selbst auf den TV." else "Video wird gesucht …", style = Nova.type.caption, color = c.onAccentContainer)
        }
        NovaIconButton(Icons.Rounded.Close, "Abbrechen", onCancel, tint = c.onAccentContainer, iconSize = 20.dp)
    }
}
