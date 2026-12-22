package dev.bradonja.novacast.cast

import dev.bradonja.novacast.cast.CastConnectionState.Connected
import dev.bradonja.novacast.cast.CastConnectionState.Connecting
import dev.bradonja.novacast.cast.CastConnectionState.Disconnected
import dev.bradonja.novacast.cast.CastConnectionState.Disconnecting
import dev.bradonja.novacast.cast.CastConnectionState.Reconnecting
import dev.bradonja.novacast.cast.CastConnectionState.Unavailable
import com.google.android.gms.cast.MediaStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerStateMapperTest {
    @Test fun `receiver states map to ours and only idle ends playback`() {
        assertEquals(PlayerStatus.PLAYING, PlayerStateMapper.status(MediaStatus.PLAYER_STATE_PLAYING))
        assertEquals(PlayerStatus.PAUSED, PlayerStateMapper.status(MediaStatus.PLAYER_STATE_PAUSED))
        assertEquals(PlayerStatus.BUFFERING, PlayerStateMapper.status(MediaStatus.PLAYER_STATE_BUFFERING))
        assertEquals(PlayerStatus.LOADING, PlayerStateMapper.status(MediaStatus.PLAYER_STATE_LOADING))
        assertEquals(PlayerStatus.IDLE, PlayerStateMapper.status(MediaStatus.PLAYER_STATE_UNKNOWN))
        assertNull(PlayerStateMapper.end(MediaStatus.PLAYER_STATE_PLAYING, MediaStatus.IDLE_REASON_FINISHED))
        assertEquals(PlayerStateMapper.End.FINISHED, PlayerStateMapper.end(MediaStatus.PLAYER_STATE_IDLE, MediaStatus.IDLE_REASON_FINISHED))
        assertEquals(PlayerStateMapper.End.ERROR, PlayerStateMapper.end(MediaStatus.PLAYER_STATE_IDLE, MediaStatus.IDLE_REASON_ERROR))
        assertEquals(PlayerStateMapper.End.OTHER, PlayerStateMapper.end(MediaStatus.PLAYER_STATE_IDLE, MediaStatus.IDLE_REASON_CANCELED))
    }
}

class CastConnectionReducerTest {
    private fun run(start: CastConnectionState, vararg events: CastEvent) = events.fold(start, CastConnectionReducer::reduce)
    private val tv = "Wohnzimmer TV"

    @Test fun `happy path`() {
        assertEquals(Connecting(tv), run(Disconnected(), CastEvent.ConnectRequested(tv)))
        assertEquals(Connected(tv), run(Disconnected(), CastEvent.ConnectRequested(tv), CastEvent.SessionStarting(tv), CastEvent.SessionStarted(tv)))
    }

    @Test fun `tapping the same device twice does not start a second session`() {
        assertEquals(Connecting(tv), run(Connecting(tv), CastEvent.ConnectRequested(tv)))
        assertEquals(Connected(tv), run(Connected(tv), CastEvent.ConnectRequested(tv)))
        assertEquals(Connecting("Schlafzimmer"), run(Connected(tv), CastEvent.ConnectRequested("Schlafzimmer")))
    }

    @Test fun `device not found or not answering ends in an explained error, never in a spinner`() {
        val s = run(Disconnected(), CastEvent.ConnectRequested(tv), CastEvent.ConnectTimeout) as Disconnected
        assertNotNull(s.error); assertTrue(tv in s.error!!.message); assertFalse(s.isBusy)
        assertEquals(Connected(tv), run(Connected(tv), CastEvent.ConnectTimeout))
    }

    @Test fun `start failure is explained`() {
        val s = run(Connecting(tv), CastEvent.SessionStartFailed(CastErrorMapper.NETWORK_ERROR)) as Disconnected
        assertEquals(CastErrorMapper.NETWORK_ERROR, s.error?.code)
    }

    @Test fun `wifi drop suspends, then resumes or ends`() {
        assertEquals(Reconnecting(tv), run(Connected(tv), CastEvent.SessionSuspended(2)))
        assertEquals(Connected(tv), run(Connected(tv), CastEvent.SessionSuspended(2), CastEvent.SessionResuming(tv), CastEvent.SessionResumed(tv)))
        val lost = run(Connected(tv), CastEvent.SessionSuspended(2), CastEvent.SessionEnded(CastErrorMapper.NETWORK_ERROR)) as Disconnected
        assertEquals("Netzwerkproblem", lost.error?.title)
    }

    @Test fun `user disconnect is clean and silent`() {
        val s = run(Connected(tv), CastEvent.DisconnectRequested, CastEvent.SessionEnding, CastEvent.SessionEnded(CastErrorMapper.NETWORK_ERROR))
        assertEquals(Disconnected(), s)
        assertEquals(Disconnecting(tv), run(Connected(tv), CastEvent.DisconnectRequested))
        assertEquals(Disconnected(), run(Disconnected(), CastEvent.DisconnectRequested))
    }

    @Test fun `normal ends are not errors`() {
        for (code in listOf(CastErrorMapper.SUCCESS, CastErrorMapper.CANCELED, CastErrorMapper.REPLACED, CastErrorMapper.APPLICATION_NOT_RUNNING)) {
            assertNull((run(Connected(tv), CastEvent.SessionEnded(code)) as Disconnected).error)
        }
    }

    @Test fun `app restart resumes the saved session or quietly gives up`() {
        assertEquals(Connected(tv), run(Disconnected(), CastEvent.SessionResuming(tv), CastEvent.SessionResumed(tv)))
        assertEquals(Disconnected(), run(Disconnected(), CastEvent.SessionResumeFailed(CastErrorMapper.TIMEOUT)))
        val failed = run(Disconnected(), CastEvent.SessionResuming(tv), CastEvent.SessionResumeFailed(CastErrorMapper.NETWORK_ERROR)) as Disconnected
        assertNotNull(failed.error)
    }

    @Test fun `without play services nothing pretends to work`() {
        val u = run(Disconnected(), CastEvent.FrameworkUnavailable("Google Play-Dienste fehlen"))
        assertTrue(u is Unavailable)
        assertEquals(u, run(u, CastEvent.ConnectRequested(tv), CastEvent.SessionStarting(tv)))
        assertEquals(Disconnected(), run(u, CastEvent.FrameworkReady))
    }

    @Test fun `error can be acknowledged`() {
        val withError = run(Connecting(tv), CastEvent.ConnectTimeout)
        assertEquals(Disconnected(), run(withError, CastEvent.ErrorAcknowledged))
    }

    @Test fun `every known code maps to a message`() {
        for (code in listOf(7, 8, 15, 2000, 2003, 2004, 2200, 2201, 9999)) {
            val e = CastErrorMapper.connection(code)
            assertTrue(e.title.isNotBlank() && e.message.isNotBlank()); assertEquals(code, e.code)
        }
    }
}
