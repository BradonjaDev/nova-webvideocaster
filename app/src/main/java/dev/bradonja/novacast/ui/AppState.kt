package dev.bradonja.novacast.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import dev.bradonja.novacast.AppContainer

enum class MainTab(val label: String) { HOME("Start"), BROWSER("Browser"), LIBRARY("Bibliothek") }
enum class LibraryTab(val label: String) { PLAYLISTS("Playlists"), FAVORITES("Favoriten"), HISTORY("Verlauf"), LOCAL("Lokal") }

/** Where the user is. Three tabs plus a few things that open on top of them. */
@Stable
class NavState {
    var tab by mutableStateOf(MainTab.HOME)
    var libraryTab by mutableStateOf(LibraryTab.PLAYLISTS)
    var playerOpen by mutableStateOf(false)
    var settingsOpen by mutableStateOf(false)
    var devicePickerOpen by mutableStateOf(false)
    var playlistId by mutableStateOf<Long?>(null)

    /** Closes the topmost overlay. Returns false when there was none. */
    fun back(): Boolean = when {
        devicePickerOpen -> { devicePickerOpen = false; true }
        playerOpen -> { playerOpen = false; true }
        settingsOpen -> { settingsOpen = false; true }
        playlistId != null -> { playlistId = null; true }
        else -> false
    }

    fun openInBrowser(container: AppContainer, url: String) {
        container.browser.open(url)
        playerOpen = false
        settingsOpen = false
        playlistId = null
        tab = MainTab.BROWSER
    }
}

val LocalContainer = staticCompositionLocalOf<AppContainer> { error("AppContainer not provided") }
val LocalNav = staticCompositionLocalOf<NavState> { error("NavState not provided") }
