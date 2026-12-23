package com.makingiants.android.banjotuner

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SessionModeTest {
    @Test
    fun `clampVolume at minimum returns 0`() {
        assertEquals(0.0f, clampVolume(0.0f))
    }

    @Test
    fun `clampVolume at maximum returns 1`() {
        assertEquals(1.0f, clampVolume(1.0f))
    }

    @Test
    fun `clampVolume below minimum clamps to 0`() {
        assertEquals(0.0f, clampVolume(-0.5f))
    }

    @Test
    fun `clampVolume above maximum clamps to 1`() {
        assertEquals(1.0f, clampVolume(1.5f))
    }

    @Test
    fun `clampVolume mid-range preserves value`() {
        assertEquals(0.3f, clampVolume(0.3f))
    }

    @Test
    fun `isVolumeLow at 100 percent returns false`() {
        assertFalse(isVolumeLow(15, 15))
        assertFalse(isVolumeLow(30, 30))
    }

    @Test
    fun `isVolumeLow below 100 percent returns true`() {
        assertTrue(isVolumeLow(14, 15))
        assertTrue(isVolumeLow(0, 15))
        assertTrue(isVolumeLow(7, 15))
    }

    @Test
    fun `isVolumeLow with max 0 returns false`() {
        assertFalse(isVolumeLow(0, 0))
    }
}
