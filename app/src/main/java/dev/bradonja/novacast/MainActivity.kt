package dev.bradonja.novacast

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import dev.bradonja.novacast.core.UrlUtils
import dev.bradonja.novacast.detect.MediaUrlClassifier
import dev.bradonja.novacast.core.CastableMedia
import dev.bradonja.novacast.ui.MainTab
import dev.bradonja.novacast.ui.NavState
import dev.bradonja.novacast.ui.NovaCastRoot
import dev.bradonja.novacast.ui.library.localMedia
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val container get() = (application as NovaCastApp).container
    private val nav = NavState()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        container.browser.attach(this)
        lifecycleScope.launch { container.browser.restore() }
        // A video in page-fullscreen gets the whole screen; the system bars come back with it.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                container.browser.fullscreenView.collect { view ->
                    val controller = WindowCompat.getInsetsController(window, window.decorView)
                    if (view != null) {
                        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                        controller.hide(WindowInsetsCompat.Type.systemBars())
                    } else controller.show(WindowInsetsCompat.Type.systemBars())
                }
            }
        }
        setContent { NovaCastRoot(container, nav, onExit = { moveTaskToBack(true) }) }
        if (savedInstanceState == null) handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        container.browser.onResume()
    }

    override fun onPause() {
        container.browser.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        container.browser.detach(this)
        super.onDestroy()
    }

    /** Links and media handed over by other apps. Only http(s) links and readable media files are accepted. */
    private fun handleIntent(intent: Intent?) {
        intent ?: return
        when (intent.action) {
            Intent.ACTION_VIEW -> {
                val data = intent.data ?: return
                if (data.scheme == "content") playLocal(data) else openLink(data.toString())
            }
            Intent.ACTION_SEND -> {
                @Suppress("DEPRECATION")
                val stream = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
                if (stream != null && stream.scheme == "content") { playLocal(stream); return }
                val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
                URL_IN_TEXT.find(text)?.value?.let(::openLink)
            }
        }
    }

    private fun openLink(url: String) {
        if (!UrlUtils.isHttpUrl(url)) return
        val c = MediaUrlClassifier.classify(url)
        if (c.kind == MediaUrlClassifier.Kind.MEDIA) {
            // A direct media link needs no page: offer it to the TV straight away.
            container.playback.play(CastableMedia(id = "shared-" + url.hashCode().toUInt().toString(16), url = url, title = UrlUtils.fileTitle(url) ?: UrlUtils.displayHost(url), type = c.type, mimeType = c.mimeType))
            nav.tab = MainTab.HOME
        } else nav.openInBrowser(container, url)
    }

    private fun playLocal(uri: Uri) {
        localMedia(this, uri)?.let(container.playback::play)
    }

    private companion object {
        val URL_IN_TEXT = Regex("https?://[^\\s<>\"]+")
    }
}
