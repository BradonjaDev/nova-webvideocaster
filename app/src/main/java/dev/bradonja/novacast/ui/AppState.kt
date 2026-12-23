package dev.bradonja.novacast.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import dev.bradonja.novacast.AppContainer
import dev.bradonja.novacast.data.db.EpisodeEntity

enum class MainTab(val label: String) { HOME("Start"), BROWSER("Browser"), LIBRARY("Bibliothek") }
enum class LibraryTab(val label: String) { SERIES("Serien"), PLAYLISTS("Playlists"), FAVORITES("Favoriten"), HISTORY("Verlauf"), LOCAL("Lokal") }

/** Where the user is. Three tabs plus a few things that open on top of them. */
@Stable
class NavState {
    var tab by mutableStateOf(MainTab.HOME)
    var libraryTab by mutableStateOf(LibraryTab.PLAYLISTS)
    var playerOpen by mutableStateOf(false)
    var settingsOpen by mutableStateOf(false)
    var devicePickerOpen by mutableStateOf(false)
    var playlistId by mutableStateOf<Long?>(null)
    var seriesId by mutableStateOf<Long?>(null)

    /** Closes the topmost overlay. Returns false when there was none. */
    fun back(): Boolean = when {
        devicePickerOpen -> { devicePickerOpen = false; true }
        playerOpen -> { playerOpen = false; true }
        settingsOpen -> { settingsOpen = false; true }
        playlistId != null -> { playlistId = null; true }
        seriesId != null -> { seriesId = null; true }
        else -> false
    }

    /** Starts an episode and stays in the app: the player shows progress, a missing TV is asked for at once. */
    fun playEpisode(container: AppContainer, episode: EpisodeEntity, seriesTitle: String) {
        container.episodes.open(episode, seriesTitle)
        playerOpen = true
        if (!container.session.state.value.isConnected) devicePickerOpen = true
    }

    /** Closes everything on top and shows the browser's current tab. */
    fun showBrowser() {
        playerOpen = false; settingsOpen = false; playlistId = null; seriesId = null
        tab = MainTab.BROWSER
    }

    fun openInBrowser(container: AppContainer, url: String) {
        container.browser.open(url)
        playerOpen = false
        settingsOpen = false
        playlistId = null
        seriesId = null
        tab = MainTab.BROWSER
    }
}

val LocalContainer = staticCompositionLocalOf<AppContainer> { error("AppContainer not provided") }
val LocalNav = staticCompositionLocalOf<NavState> { error("NavState not provided") }
