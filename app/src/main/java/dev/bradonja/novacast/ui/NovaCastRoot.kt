package dev.bradonja.novacast.ui

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bradonja.novacast.AppContainer
import dev.bradonja.novacast.browser.BrowserEvent
import dev.bradonja.novacast.cast.CastConnectionState
import dev.bradonja.novacast.data.ThemeMode
import dev.bradonja.novacast.playback.PlaybackUiEvent
import dev.bradonja.novacast.ui.browser.BrowserScreen
import dev.bradonja.novacast.ui.browser.FullscreenVideoOverlay
import dev.bradonja.novacast.ui.components.DevicePickerContent
import dev.bradonja.novacast.ui.components.MiniPlayer
import dev.bradonja.novacast.ui.components.NovaSheet
import dev.bradonja.novacast.ui.home.HomeScreen
import dev.bradonja.novacast.ui.library.LibraryScreen
import dev.bradonja.novacast.ui.library.PlaylistDetailScreen
import dev.bradonja.novacast.ui.library.EpisodeBanner
import dev.bradonja.novacast.ui.library.SeriesScreen
import dev.bradonja.novacast.ui.player.PlayerScreen
import dev.bradonja.novacast.ui.settings.SettingsScreen
import dev.bradonja.novacast.ui.theme.Motion
import dev.bradonja.novacast.ui.theme.Nova
import dev.bradonja.novacast.ui.theme.NovaTheme
import dev.bradonja.novacast.ui.theme.Radius
import dev.bradonja.novacast.ui.theme.Size
import dev.bradonja.novacast.ui.theme.Space
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

@Composable
fun NovaCastRoot(container: AppContainer, nav: NavState, onExit: () -> Unit) {
    val settings by container.settings.collectAsStateWithLifecycle()
    val dark = when (settings.themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val view = LocalView.current
    SideEffect {
        (view.context as? Activity)?.window?.let { window ->
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    NovaTheme(dark) {
        CompositionLocalProvider(LocalContainer provides container, LocalNav provides nav) {
            Shell(onExit)
        }
    }
}

@Composable
private fun Shell(onExit: () -> Unit) {
    val container = LocalContainer.current
    val nav = LocalNav.current
    val context = LocalContext.current
    val c = Nova.colors
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    val connection by container.session.state.collectAsStateWithLifecycle()
    val devices by container.devices.devices.collectAsStateWithLifecycle()
    val now by container.playback.nowPlaying.collectAsStateWithLifecycle()
    // Only whether something plays, not where: the position changes every second and must not redraw the app.
    val hasMedia by remember { container.player.state.map { it.hasMedia }.distinctUntilChanged() }.collectAsStateWithLifecycle(false)

    val opening by container.episodes.opening.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { container.episodes.showPage.collect { nav.showBrowser() } }
    LaunchedEffect(Unit) { container.episodes.casting.collect { nav.playerOpen = true } }

    val showMessage: (String) -> Unit = remember {
        { text ->
            scope.launch {
                snackbar.currentSnackbarData?.dismiss()
                snackbar.showSnackbar(text, duration = SnackbarDuration.Short)
            }
        }
    }

    // Asked for when something is first sent to the TV, not at launch.
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    fun askForNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    LaunchedEffect(Unit) {
        container.playback.events.collect { event ->
            when (event) {
                PlaybackUiEvent.PickDevice -> nav.askForDevice(container)
                is PlaybackUiEvent.OpenPage -> if (!container.episodes.openPage(event.url)) nav.openInBrowser(container, event.url)
                is PlaybackUiEvent.Message -> scope.launch {
                    snackbar.currentSnackbarData?.dismiss()
                    val result = snackbar.showSnackbar(event.text, event.actionLabel, duration = if (event.actionLabel != null) SnackbarDuration.Long else SnackbarDuration.Short)
                    if (result == SnackbarResult.ActionPerformed) event.action?.invoke()
                }
            }
        }
    }
    LaunchedEffect(Unit) {
        container.browser.events.collect { event ->
            when (event) {
                is BrowserEvent.ExternalLinkBlocked -> showMessage("Die Seite wollte eine andere App öffnen – blockiert.")
            }
        }
    }
    // The picker closes by itself once connected with something waiting; a pure "manage connection" visit stays open.
    LaunchedEffect(connection) {
        if (connection is CastConnectionState.Connected) {
            askForNotifications()
            if (now.pending != null || now.preparing || opening != null) nav.devicePickerOpen = false
        }
    }
    // A quick connection that failed must not leave the waiting video hanging: let the user choose.
    LaunchedEffect(connection) {
        val failed = (connection as? CastConnectionState.Disconnected)?.error != null
        if (failed && (now.pending != null || opening != null)) nav.devicePickerOpen = true
    }
    DisposableEffect(nav.devicePickerOpen) {
        container.devices.setActiveScan(nav.devicePickerOpen)
        onDispose { container.devices.setActiveScan(false) }
    }

    BackHandler {
        when {
            nav.back() -> Unit
            nav.tab == MainTab.BROWSER && container.browser.goBack() -> Unit
            nav.tab != MainTab.HOME -> nav.tab = MainTab.HOME
            else -> onExit()
        }
    }

    val showMini = now.media != null || hasMedia
    val bottomInset = Size.navBar + if (showMini) Size.miniPlayer + Space.xs else 0.dp

    Box(Modifier.fillMaxSize().background(c.bg)) {
        // The episode's page works behind the app: attached, so that it behaves normally, but covered.
        opening?.takeIf { !it.needsTap }?.let { HiddenPage(it.tabId) }
        val padding = PaddingValues(bottom = bottomInset)
        Box(Modifier.fillMaxSize().background(c.bg).navigationBarsPadding()) {
            when (nav.tab) {
                MainTab.HOME -> HomeScreen(padding)
                MainTab.BROWSER -> BrowserScreen(padding, showMessage)
                MainTab.LIBRARY -> LibraryScreen(padding, showMessage)
            }
        }

        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
            SnackbarHost(snackbar, Modifier.padding(bottom = Space.xs)) { data ->
                Snackbar(data, containerColor = c.surfaceHigh, contentColor = c.text, actionColor = c.accent, shape = Radius.md)
            }
            AnimatedVisibility(showMini, enter = slideInVertically(tween(Motion.BASE)) { it } + fadeIn(), exit = slideOutVertically(tween(Motion.FAST)) { it } + fadeOut()) {
                LiveMiniPlayer(connection.deviceNameOrNull, Modifier.padding(bottom = Space.xs)) { nav.playerOpen = true }
            }
            Row(Modifier.fillMaxWidth().background(c.surface).navigationBarsPadding().height(Size.navBar), verticalAlignment = Alignment.CenterVertically) {
                NavItem(MainTab.HOME, Icons.Rounded.Home, nav.tab == MainTab.HOME, Modifier.weight(1f)) { nav.tab = MainTab.HOME }
                NavItem(MainTab.BROWSER, Icons.Rounded.Public, nav.tab == MainTab.BROWSER, Modifier.weight(1f)) { nav.tab = MainTab.BROWSER }
                NavItem(MainTab.LIBRARY, Icons.Rounded.VideoLibrary, nav.tab == MainTab.LIBRARY, Modifier.weight(1f)) { nav.tab = MainTab.LIBRARY }
            }
        }

        Overlay(nav.seriesId != null) { nav.seriesId?.let { SeriesScreen(it, showMessage) } }
        Overlay(nav.playlistId != null) { nav.playlistId?.let { PlaylistDetailScreen(it, showMessage) } }
        Overlay(nav.settingsOpen) { SettingsScreen(showMessage) }
        Overlay(nav.playerOpen) { PlayerScreen() }
        opening?.takeIf { it.needsTap || !nav.playerOpen }?.let { EpisodeBanner(it, container.episodes::cancel, Modifier.align(Alignment.TopCenter)) }
        FullscreenVideoOverlay()
    }

    if (nav.devicePickerOpen) {
        NovaSheet({ nav.devicePickerOpen = false; if (!connection.isBusy) container.playback.cancelPending() }) {
            DevicePickerContent(
                state = connection,
                devices = devices,
                pendingTitle = now.pending?.title,
                onConnect = container.session::connect,
                onDisconnect = { container.session.disconnect(); nav.devicePickerOpen = false },
                onDismissError = container.session::acknowledgeError,
            )
        }
    }
}

/** The one part of the shell that follows the playback position. */
@Composable
private fun LiveMiniPlayer(deviceName: String?, modifier: Modifier, onOpen: () -> Unit) {
    val container = LocalContainer.current
    val now by container.playback.nowPlaying.collectAsStateWithLifecycle()
    val playback by container.player.state.collectAsStateWithLifecycle()
    val queue by container.queue.state.collectAsStateWithLifecycle()
    val episode by container.episodes.current.collectAsStateWithLifecycle()
    MiniPlayer(
        now, playback, deviceName, queue.hasNext || episode?.next != null,
        onOpen = onOpen, onPlayPause = container.player::togglePlayPause, onNext = container.playback::next, modifier = modifier,
    )
}

@Composable
private fun HiddenPage(tabId: String) {
    val browser = LocalContainer.current.browser
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { FrameLayout(it).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS } },
        update = { frame ->
            val view = browser.webViewFor(tabId)
            if (view != null && frame.getChildAt(0) !== view) {
                frame.removeAllViews()
                (view.parent as? ViewGroup)?.removeView(view)
                frame.addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            }
        },
        onRelease = { it.removeAllViews() },
    )
}

@Composable
private fun Overlay(visible: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible,
        enter = slideInVertically(tween(Motion.SLOW)) { it / 6 } + fadeIn(tween(Motion.BASE)),
        exit = slideOutVertically(tween(Motion.BASE)) { it / 6 } + fadeOut(tween(Motion.FAST)),
    ) {
        // Swallow touches so nothing underneath reacts.
        Box(Modifier.fillMaxSize().background(Nova.colors.bg).pointerInput(Unit) { detectTapGestures {} }) { content() }
    }
}

@Composable
private fun NavItem(tab: MainTab, icon: androidx.compose.ui.graphics.vector.ImageVector, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = Nova.colors
    Column(
        modifier.height(Size.navBar).semantics { this.selected = selected }.clickable(role = Role.Tab, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
    ) {
        Box(Modifier.clip(Radius.pill).background(if (selected) c.accentContainer else androidx.compose.ui.graphics.Color.Transparent).padding(horizontal = Space.lg, vertical = 4.dp)) {
            Icon(icon, null, tint = if (selected) c.onAccentContainer else c.textMuted, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.height(2.dp))
        Text(tab.label, style = Nova.type.caption, color = if (selected) c.text else c.textMuted)
    }
}
