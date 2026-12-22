package dev.bradonja.novacast.ui

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.bradonja.novacast.MainActivity
import dev.bradonja.novacast.NovaCastApp
import dev.bradonja.novacast.cast.CastConnectionState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import android.os.Looper

/** Starts the real application object graph and activity on the JVM. */
@RunWith(AndroidJUnit4::class)
class AppStartTest {
    @Test fun `app starts and reports honestly when play services are missing`() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        shadowOf(Looper.getMainLooper()).idle()
        val container = (controller.get().application as NovaCastApp).container
        // Robolectric has no Google Play services: the app must say so instead of showing a dead cast button.
        assertTrue(container.session.state.value is CastConnectionState.Unavailable)
        assertTrue(container.devices.devices.value.isEmpty())
        assertFalse(container.server.isRunning)
        assertEquals(1, container.browser.tabs.value.size)
        controller.pause().stop().destroy()
    }
}
