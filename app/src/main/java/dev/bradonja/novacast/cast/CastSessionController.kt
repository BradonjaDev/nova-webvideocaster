package dev.bradonja.novacast.cast

import android.content.Context
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.net.InetAddress
import java.util.concurrent.Executors

/**
 * Owns the one and only Cast session. Every framework callback is turned into a [CastEvent] and
 * run through [CastConnectionReducer]; nothing else writes [state].
 *
 * Main-thread only. [scope] must dispatch on the main thread.
 */
class CastSessionController(
    context: Context,
    private val devices: CastDeviceManager,
    private val scope: CoroutineScope,
) {
    private val appContext = context.applicationContext
    private val _state = MutableStateFlow<CastConnectionState>(CastConnectionState.Disconnected())
    val state: StateFlow<CastConnectionState> = _state.asStateFlow()

    private val _session = MutableStateFlow<CastSession?>(null)

    /** The connected session, or null. The playback controller attaches to this. */
    val session: StateFlow<CastSession?> = _session.asStateFlow()

    private var castContext: CastContext? = null
    private var watchdog: Job? = null
    private var initialised = false

    /** Address of the connected TV; used to restrict the local media server to it. */
    val deviceAddress: InetAddress? get() = _session.value?.castDevice?.inetAddress

    private val listener = object : SessionManagerListener<CastSession> {
        override fun onSessionStarting(session: CastSession) = dispatch(CastEvent.SessionStarting(nameOf(session)))
        override fun onSessionStarted(session: CastSession, sessionId: String) {
            _session.value = session
            dispatch(CastEvent.SessionStarted(nameOf(session)))
        }
        override fun onSessionStartFailed(session: CastSession, error: Int) {
            _session.value = null
            devices.unselect()
            dispatch(CastEvent.SessionStartFailed(error))
        }
        override fun onSessionEnding(session: CastSession) = dispatch(CastEvent.SessionEnding)
        override fun onSessionEnded(session: CastSession, error: Int) {
            _session.value = null
            dispatch(CastEvent.SessionEnded(error))
        }
        override fun onSessionResuming(session: CastSession, sessionId: String) = dispatch(CastEvent.SessionResuming(nameOf(session)))
        override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) {
            _session.value = session
            dispatch(CastEvent.SessionResumed(nameOf(session)))
        }
        override fun onSessionResumeFailed(session: CastSession, error: Int) {
            _session.value = null
            dispatch(CastEvent.SessionResumeFailed(error))
        }
        override fun onSessionSuspended(session: CastSession, reason: Int) = dispatch(CastEvent.SessionSuspended(reason))
    }

    /** Call once from the Application. Cheap; the framework loads asynchronously. */
    fun initialize() {
        if (initialised) return
        initialised = true
        val availability = GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(appContext)
        if (availability != ConnectionResult.SUCCESS) {
            dispatch(CastEvent.FrameworkUnavailable("Google Play-Dienste fehlen oder sind veraltet. Ohne sie kann Android keine Cast-Geräte finden."))
            return
        }
        try {
            CastContext.getSharedInstance(appContext, Executors.newSingleThreadExecutor())
                .addOnSuccessListener { context ->
                    castContext = context
                    context.sessionManager.addSessionManagerListener(listener, CastSession::class.java)
                    dispatch(CastEvent.FrameworkReady)
                    devices.onFrameworkReady()
                    context.sessionManager.currentCastSession?.takeIf { it.isConnected }?.let { existing ->
                        _session.value = existing
                        dispatch(CastEvent.SessionResumed(nameOf(existing)))
                    }
                }
                .addOnFailureListener { error ->
                    dispatch(CastEvent.FrameworkUnavailable("Die Cast-Funktion konnte nicht gestartet werden (${error.javaClass.simpleName})."))
                }
        } catch (e: RuntimeException) {
            dispatch(CastEvent.FrameworkUnavailable("Die Cast-Funktion konnte nicht gestartet werden (${e.javaClass.simpleName})."))
        }
    }

    fun connect(device: CastDevice) {
        val current = _state.value
        if ((current is CastConnectionState.Connected || current is CastConnectionState.Connecting) && current.deviceNameOrNull == device.name) return
        if (current is CastConnectionState.Unavailable) return
        if (!devices.select(device.id)) {
            _state.value = CastConnectionState.Disconnected(
                CastError("Gerät nicht mehr sichtbar", "„${device.name}“ ist gerade nicht erreichbar. Ist der Fernseher eingeschaltet und im selben WLAN?"),
            )
            return
        }
        dispatch(CastEvent.ConnectRequested(device.name))
    }

    /** Ends the session and stops the receiver app on the TV. */
    fun disconnect() {
        dispatch(CastEvent.DisconnectRequested)
        val manager = castContext?.sessionManager
        if (manager?.currentCastSession != null) manager.endCurrentSession(true) else {
            devices.unselect()
            _session.value = null
            dispatch(CastEvent.SessionEnded(CastErrorMapper.SUCCESS))
        }
    }

    fun acknowledgeError() = dispatch(CastEvent.ErrorAcknowledged)

    private fun dispatch(event: CastEvent) {
        val next = CastConnectionReducer.reduce(_state.value, event)
        _state.value = next
        watchdog?.cancel()
        watchdog = if (next is CastConnectionState.Connecting) scope.launch {
            delay(CONNECT_TIMEOUT_MS)
            // Give up visibly instead of spinning forever, and make sure no half-open session lingers.
            castContext?.sessionManager?.endCurrentSession(true)
            devices.unselect()
            dispatch(CastEvent.ConnectTimeout)
        } else null
    }

    private fun nameOf(session: CastSession): String = session.castDevice?.friendlyName?.takeIf { it.isNotBlank() } ?: "Fernseher"

    companion object {
        const val CONNECT_TIMEOUT_MS = 20_000L
    }
}
