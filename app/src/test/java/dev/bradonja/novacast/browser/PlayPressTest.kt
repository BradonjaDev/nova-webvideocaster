package dev.bradonja.novacast.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayPressTest {
    @Test fun `only plausible spots are tapped and human checks go to the user`() {
        assertTrue(PlayPress.decode("\"{\\\"state\\\":\\\"tap\\\",\\\"x\\\":0.5,\\\"y\\\":0.4}\"").isTap)
        assertFalse(PlayPoint("tap", 1.7f, 0.5f).isTap); assertFalse(PlayPoint("started", 0.5f, 0.5f).isTap)
        assertTrue(PlayPress.decode("{\"state\":\"challenge\"}").needsUser)
        for (bad in listOf(null, "null", "{}", "\"<html>\"", "[1]")) assertEquals(PlayPoint(), PlayPress.decode(bad))
    }
}
