package dev.bradonja.novacast.ui.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bradonja.novacast.BuildConfig
import dev.bradonja.novacast.core.readAtMost
import dev.bradonja.novacast.core.TestStreams
import dev.bradonja.novacast.data.RoutingMode
import dev.bradonja.novacast.data.SearchEngine
import dev.bradonja.novacast.data.Settings
import dev.bradonja.novacast.data.ThemeMode
import dev.bradonja.novacast.ui.LocalContainer
import dev.bradonja.novacast.ui.LocalNav
import dev.bradonja.novacast.ui.components.ConfirmDialog
import dev.bradonja.novacast.ui.components.ListRow
import dev.bradonja.novacast.ui.components.NovaIconButton
import dev.bradonja.novacast.ui.components.NovaSheet
import dev.bradonja.novacast.ui.theme.Nova
import dev.bradonja.novacast.ui.theme.Space
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(showMessage: (String) -> Unit) {
    val container = LocalContainer.current
    val nav = LocalNav.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val c = Nova.colors
    val settings by container.settings.collectAsStateWithLifecycle()
    fun update(transform: (Settings) -> Settings) { scope.launch { container.settingsRepository.update(transform) } }

    var picker by remember { mutableStateOf<String?>(null) }
    var clearData by remember { mutableStateOf(false) }

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(container.backup.export().toByteArray()) } != null }.getOrDefault(false) }
            showMessage(if (ok) "Sicherung gespeichert" else "Sicherung fehlgeschlagen")
        }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val summary = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)?.use { it.readAtMost(32 * 1024 * 1024).toString(Charsets.UTF_8) } }.getOrNull()?.let { container.backup.restore(it) }
            }
            showMessage(summary?.let { "Wiederhergestellt: ${it.bookmarks} Favoriten, ${it.playlists} Playlists, ${it.history} Verlaufseinträge" } ?: "Das ist keine NovaCast-Sicherung.")
        }
    }

    Column(Modifier.fillMaxSize().background(c.bg).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.padding(horizontal = Space.xs), verticalAlignment = Alignment.CenterVertically) {
            NovaIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Zurück", { nav.settingsOpen = false })
            Text("Einstellungen", style = Nova.type.headline, color = c.text, modifier = Modifier.padding(start = Space.xs))
        }
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Group("Wiedergabe")
            Choice("Übertragungsweg", settings.routingMode.label) { picker = "routing" }
            Toggle("Zuletzt genutzten Fernseher sofort verbinden", "Beim Abspielen entfällt die Geräteauswahl, wenn er im WLAN gefunden wird.", settings.quickConnect) { v -> update { it.copy(quickConnect = v) } }
            Toggle("Automatisch fortsetzen", "Startet bekannte Videos an der zuletzt gemeldeten Stelle.", settings.autoResume) { v -> update { it.copy(autoResume = v) } }
            Choice("Sprungweite", "${settings.skipSeconds} Sekunden") { picker = "skip" }
            Toggle("Weiterleitung nur für den verbundenen Fernseher", "Der lokale Server des Handys antwortet ausschließlich dem verbundenen Gerät.", settings.restrictServerToTv) { v -> update { it.copy(restrictServerToTv = v) } }

            Group("Browser")
            Choice("Suchmaschine", settings.searchEngine.label) { picker = "search" }
            Toggle("Pop-ups blockieren", "Neue Fenster öffnen sich nie von selbst. Du kannst sie bei Bedarf gezielt öffnen.", settings.blockPopups) { v -> update { it.copy(blockPopups = v) } }
            Toggle("Fremde Weiterleitungen blockieren", "Eine Seite darf dich nur dorthin schicken, wo du wirklich hingetippt hast.", settings.blockRedirects) { v -> update { it.copy(blockRedirects = v) } }
            Toggle("Bekannte Werbe-Server blockieren", "Kleine eingebaute Liste; kein vollständiger Werbeblocker.", settings.blockAdHosts) { v -> update { it.copy(blockAdHosts = v) } }
            Toggle("Desktop-Ansicht anfordern", null, settings.desktopSite) { v -> update { it.copy(desktopSite = v) } }
            Toggle("Tabs beim Start wiederherstellen", null, settings.restoreTabs) { v -> update { it.copy(restoreTabs = v) } }
            Toggle("Browserverlauf speichern", null, settings.keepBrowserHistory) { v -> update { it.copy(keepBrowserHistory = v) } }
            ListRow("Browserdaten löschen", subtitle = "Cookies, Cache und Website-Daten des eingebauten Browsers", onClick = { clearData = true }, titleColor = c.danger)

            Group("Darstellung")
            Choice("Design", settings.themeMode.label) { picker = "theme" }

            Group("Daten")
            ListRow("Sicherung exportieren", subtitle = "Favoriten, Playlists, Verlauf und Einstellungen als Datei", onClick = { exporter.launch("novacast-sicherung.json") })
            ListRow("Sicherung importieren", subtitle = "Fügt Daten hinzu, überschreibt nichts Bestehendes", onClick = { importer.launch(arrayOf("application/json", "*/*")) })

            Group("Verbindung testen")
            ListRow("Testvideo abspielen (MP4)", subtitle = "Prüft Verbindung und Wiedergabe ohne Webseite", onClick = { container.playback.play(TestStreams.MP4) })
            ListRow("Teststream abspielen (HLS)", subtitle = "Adaptiver Stream mit mehreren Qualitätsstufen", onClick = { container.playback.play(TestStreams.HLS) })

            Group("Über")
            ListRow("NovaCast ${BuildConfig.VERSION_NAME}", subtitle = "Empfänger: Google Default Media Receiver · kein Konto, keine Werbung, kein Tracking")
            ListRow("Listen-Synchronisierung", subtitle = "AniList / MyAnimeList: vorbereitet, noch nicht verfügbar")
            Spacer(Modifier.height(Space.xxl))
        }
    }

    when (picker) {
        "routing" -> OptionSheet("Übertragungsweg", RoutingMode.entries, settings.routingMode, { it.label }, { it.description }, { m -> update { it.copy(routingMode = m) } }) { picker = null }
        "search" -> OptionSheet("Suchmaschine", SearchEngine.entries, settings.searchEngine, { it.label }, { null }, { e -> update { it.copy(searchEngine = e) } }) { picker = null }
        "theme" -> OptionSheet("Design", ThemeMode.entries, settings.themeMode, { it.label }, { null }, { t -> update { it.copy(themeMode = t) } }) { picker = null }
        "skip" -> OptionSheet("Sprungweite", listOf(5, 10, 15, 30), settings.skipSeconds, { "$it Sekunden" }, { null }, { s -> update { it.copy(skipSeconds = s) } }) { picker = null }
    }
    if (clearData) {
        ConfirmDialog("Browserdaten löschen?", "Du wirst auf Websites abgemeldet. Favoriten, Playlists und Verlauf bleiben erhalten.", "Löschen", { container.browser.clearBrowsingData(); showMessage("Browserdaten gelöscht") }, { clearData = false }, destructive = true)
    }
}

@Composable
private fun Group(title: String) {
    Text(title.uppercase(), style = Nova.type.overline, color = Nova.colors.accent, modifier = Modifier.padding(start = Space.page, top = Space.xl, bottom = Space.xxs).semantics { heading() })
}

@Composable
private fun Choice(title: String, value: String, onClick: () -> Unit) {
    ListRow(title, subtitle = value, onClick = onClick)
}

@Composable
private fun Toggle(title: String, description: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    val c = Nova.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(role = Role.Switch) { onChange(!checked) }.padding(start = Space.page, end = Space.md, top = Space.xs, bottom = Space.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = Space.sm)) {
            Text(title, style = Nova.type.bodyStrong, color = c.text)
            if (description != null) Text(description, style = Nova.type.caption, color = c.textMuted)
        }
        Switch(
            checked, null,
            colors = SwitchDefaults.colors(checkedThumbColor = c.onAccent, checkedTrackColor = c.accent, uncheckedThumbColor = c.textMuted, uncheckedTrackColor = c.surfaceHigh, uncheckedBorderColor = c.border),
        )
    }
}

@Composable
private fun <T> OptionSheet(title: String, options: List<T>, selected: T, label: (T) -> String, description: (T) -> String?, onSelect: (T) -> Unit, onDismiss: () -> Unit) {
    NovaSheet(onDismiss, title) {
        options.forEach { option ->
            ListRow(label(option), subtitle = description(option), onClick = { onSelect(option); onDismiss() }, titleColor = if (option == selected) Nova.colors.accent else Nova.colors.text)
        }
    }
}
