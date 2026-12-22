package dev.bradonja.novacast.cast

import android.content.Context
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
import com.google.android.gms.cast.CastMediaControlIntent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.google.android.gms.cast.CastDevice as GmsCastDevice

/** A Cast receiver found on the local network. */
data class CastDevice(
    val id: String,
    val name: String,
    val model: String? = null,
    val isConnecting: Boolean = false,
    val isConnected: Boolean = false,
)

/**
 * Finds Cast devices through the framework's media route provider. Discovery only runs while the
 * app is in the foreground; an active scan only while the device picker is open.
 *
 * All methods must be called on the main thread.
 */
class CastDeviceManager(context: Context) {
    private val appContext = context.applicationContext
    private val router: MediaRouter by lazy { MediaRouter.getInstance(appContext) }
    private val selector: MediaRouteSelector = MediaRouteSelector.Builder()
        .addControlCategory(CastMediaControlIntent.categoryForCast(CastOptionsProvider.RECEIVER_APP_ID))
        .build()

    private val _devices = MutableStateFlow<List<CastDevice>>(emptyList())
    val devices: StateFlow<List<CastDevice>> = _devices.asStateFlow()

    private var ready = false
    private var started = false
    private var activeScan = false
    private var registered = false

    private val callback = object : MediaRouter.Callback() {
        override fun onRouteAdded(router: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
        override fun onRouteRemoved(router: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
        override fun onRouteChanged(router: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
        override fun onRouteSelected(router: MediaRouter, route: MediaRouter.RouteInfo, reason: Int) = refresh()
        override fun onRouteUnselected(router: MediaRouter, route: MediaRouter.RouteInfo, reason: Int) = refresh()
    }

    /** The Cast framework registered its route provider; discovery can produce results from now on. */
    fun onFrameworkReady() {
        ready = true
        apply()
    }

    fun start() { started = true; apply() }

    fun stop() { started = false; apply() }

    /** Asks for an active scan (picker is open). Costs battery, so it is off by default. */
    fun setActiveScan(active: Boolean) {
        if (activeScan == active) return
        activeScan = active
        apply()
    }

    fun select(deviceId: String): Boolean {
        if (!ready) return false
        val route = router.routes.firstOrNull { it.id == deviceId && it.isEnabled } ?: return false
        if (!route.isSelected) router.selectRoute(route)
        return true
    }

    fun unselect() {
        if (ready) runCatching { router.unselect(MediaRouter.UNSELECT_REASON_STOPPED) }
    }

    private fun apply() {
        if (!ready) return
        if (started) {
            val flags = if (activeScan) MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY or MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN
            else MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY
            // Adding the same callback again only updates its flags.
            router.addCallback(selector, callback, flags)
            registered = true
            refresh()
        } else if (registered) {
            router.removeCallback(callback)
            registered = false
        }
    }

    private fun refresh() {
        _devices.value = router.routes
            .filter { it.isEnabled && !it.isDefault && it.matchesSelector(selector) }
            .map { route ->
                CastDevice(
                    id = route.id,
                    name = route.name,
                    model = GmsCastDevice.getFromBundle(route.extras)?.modelName?.takeIf { it.isNotBlank() } ?: route.description,
                    isConnecting = route.connectionState == MediaRouter.RouteInfo.CONNECTION_STATE_CONNECTING,
                    isConnected = route.isSelected && route.connectionState == MediaRouter.RouteInfo.CONNECTION_STATE_CONNECTED,
                )
            }
            .sortedBy { it.name.lowercase() }
    }
}
