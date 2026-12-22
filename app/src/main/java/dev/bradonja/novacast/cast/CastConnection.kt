package dev.bradonja.novacast.cast

/** A user-facing explanation of something that went wrong, with the raw code kept for diagnostics. */
data class CastError(val title: String, val message: String, val code: Int? = null)

sealed interface CastConnectionState {
    /** Google Play services / Cast framework cannot be used on this phone. */
    data class Unavailable(val reason: String) : CastConnectionState
    data class Disconnected(val error: CastError? = null) : CastConnectionState
    data class Connecting(val deviceName: String) : CastConnectionState
    data class Connected(val deviceName: String) : CastConnectionState

    /** The session exists but the link is interrupted; the framework is trying to get it back. */
    data class Reconnecting(val deviceName: String) : CastConnectionState
    data class Disconnecting(val deviceName: String) : CastConnectionState

    val deviceNameOrNull: String?
        get() = when (this) {
            is Connecting -> deviceName
            is Connected -> deviceName
            is Reconnecting -> deviceName
            is Disconnecting -> deviceName
            else -> null
        }
    val isConnected: Boolean get() = this is Connected
    val isBusy: Boolean get() = this is Connecting || this is Reconnecting || this is Disconnecting
}

sealed interface CastEvent {
    data class FrameworkUnavailable(val reason: String) : CastEvent
    data object FrameworkReady : CastEvent
    data class ConnectRequested(val deviceName: String) : CastEvent
    data object DisconnectRequested : CastEvent
    data class SessionStarting(val deviceName: String) : CastEvent
    data class SessionStarted(val deviceName: String) : CastEvent
    data class SessionStartFailed(val code: Int) : CastEvent
    data class SessionSuspended(val reason: Int) : CastEvent
    data class SessionResuming(val deviceName: String) : CastEvent
    data class SessionResumed(val deviceName: String) : CastEvent
    data class SessionResumeFailed(val code: Int) : CastEvent
    data object SessionEnding : CastEvent
    data class SessionEnded(val code: Int) : CastEvent

    /** The watchdog fired: connecting took longer than allowed. */
    data object ConnectTimeout : CastEvent
    data object ErrorAcknowledged : CastEvent
}

/**
 * The connection state machine. All session callbacks of the Cast framework are funnelled through
 * here, so there is exactly one place that decides what the UI shows — and one place to test.
 */
object CastConnectionReducer {
    fun reduce(state: CastConnectionState, event: CastEvent): CastConnectionState = when (event) {
        is CastEvent.FrameworkUnavailable -> CastConnectionState.Unavailable(event.reason)
        CastEvent.FrameworkReady -> if (state is CastConnectionState.Unavailable) CastConnectionState.Disconnected() else state

        is CastEvent.ConnectRequested -> when (state) {
            is CastConnectionState.Unavailable -> state
            // Tapping the same device again must not start a second session.
            is CastConnectionState.Connecting -> if (state.deviceName == event.deviceName) state else CastConnectionState.Connecting(event.deviceName)
            is CastConnectionState.Connected -> if (state.deviceName == event.deviceName) state else CastConnectionState.Connecting(event.deviceName)
            is CastConnectionState.Reconnecting -> if (state.deviceName == event.deviceName) state else CastConnectionState.Connecting(event.deviceName)
            else -> CastConnectionState.Connecting(event.deviceName)
        }

        is CastEvent.SessionStarting -> if (state is CastConnectionState.Unavailable) state else CastConnectionState.Connecting(event.deviceName)
        is CastEvent.SessionStarted -> CastConnectionState.Connected(event.deviceName)
        is CastEvent.SessionResuming -> if (state is CastConnectionState.Connected) state else CastConnectionState.Reconnecting(event.deviceName)
        is CastEvent.SessionResumed -> CastConnectionState.Connected(event.deviceName)

        is CastEvent.SessionSuspended -> state.deviceNameOrNull?.let { CastConnectionState.Reconnecting(it) } ?: state

        is CastEvent.SessionStartFailed -> CastConnectionState.Disconnected(CastErrorMapper.connection(event.code))
        // A session that silently fails to come back after an app restart is not an error the user caused.
        is CastEvent.SessionResumeFailed ->
            if (state is CastConnectionState.Reconnecting && state.deviceName.isNotEmpty()) {
                CastConnectionState.Disconnected(CastErrorMapper.connection(event.code).takeIf { CastErrorMapper.isWorthShowing(event.code) })
            } else CastConnectionState.Disconnected()

        CastEvent.DisconnectRequested -> state.deviceNameOrNull?.let { CastConnectionState.Disconnecting(it) } ?: state
        CastEvent.SessionEnding -> state.deviceNameOrNull?.let { CastConnectionState.Disconnecting(it) } ?: state

        is CastEvent.SessionEnded -> when (state) {
            is CastConnectionState.Unavailable -> state
            // A user-requested disconnect is never reported as a failure.
            is CastConnectionState.Disconnecting -> CastConnectionState.Disconnected()
            else -> CastConnectionState.Disconnected(CastErrorMapper.connection(event.code).takeIf { CastErrorMapper.isWorthShowing(event.code) })
        }

        CastEvent.ConnectTimeout -> if (state is CastConnectionState.Connecting) {
            CastConnectionState.Disconnected(
                CastError(
                    "Keine Antwort vom Gerät",
                    "„${state.deviceName}“ hat nicht rechtzeitig geantwortet. Prüfe, ob der Fernseher an ist und im selben WLAN hängt, und versuche es erneut.",
                    CastErrorMapper.TIMEOUT,
                ),
            )
        } else state

        CastEvent.ErrorAcknowledged -> if (state is CastConnectionState.Disconnected && state.error != null) CastConnectionState.Disconnected() else state
    }
}

/** Translates Cast status codes into words. Numeric values mirror `CastStatusCodes` / `CommonStatusCodes`. */
object CastErrorMapper {
    const val SUCCESS = 0
    const val NETWORK_ERROR = 7
    const val INTERNAL_ERROR = 8
    const val TIMEOUT = 15
    const val CANCELED_COMMON = 16
    const val AUTHENTICATION_FAILED = 2000
    const val INVALID_REQUEST = 2001
    const val CANCELED = 2002
    const val NOT_ALLOWED = 2003
    const val APPLICATION_NOT_FOUND = 2004
    const val APPLICATION_NOT_RUNNING = 2005
    const val FAILED = 2100
    const val REPLACED = 2103
    const val ERROR_SERVICE_CREATION_FAILED = 2200
    const val ERROR_SERVICE_DISCONNECTED = 2201

    /** Ends that are normal (user stopped, another sender took over) are not shown as errors. */
    fun isWorthShowing(code: Int): Boolean = code !in setOf(SUCCESS, CANCELED, CANCELED_COMMON, APPLICATION_NOT_RUNNING, REPLACED)

    fun connection(code: Int): CastError = when (code) {
        NETWORK_ERROR -> CastError("Netzwerkproblem", "Die Verbindung zum Fernseher ist abgebrochen. Prüfe das WLAN an Handy und TV.", code)
        TIMEOUT -> CastError("Zeitüberschreitung", "Das Gerät hat nicht rechtzeitig geantwortet. Versuche es erneut.", code)
        AUTHENTICATION_FAILED -> CastError("Gerät lehnt ab", "Das Gerät konnte nicht verifiziert werden. Starte den Fernseher neu.", code)
        NOT_ALLOWED -> CastError("Nicht erlaubt", "Das Gerät erlaubt die Verbindung gerade nicht (z. B. Gastmodus aus oder anderes Netz).", code)
        APPLICATION_NOT_FOUND -> CastError("Empfänger nicht gefunden", "Der Standard-Medienempfänger ließ sich auf dem Gerät nicht starten.", code)
        ERROR_SERVICE_CREATION_FAILED, ERROR_SERVICE_DISCONNECTED ->
            CastError("Cast-Dienst nicht erreichbar", "Die Google-Play-Dienste haben die Verbindung beendet. Öffne die App erneut.", code)
        INTERNAL_ERROR -> CastError("Interner Fehler", "Die Cast-Verbindung ist intern fehlgeschlagen. Versuche es noch einmal.", code)
        else -> CastError("Verbindung getrennt", "Die Verbindung zum Gerät wurde beendet (Code $code).", code)
    }
}
