package com.makingiants.android.banjotuner

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class FeatureFlagsTest {
    @Test
    fun `releases ask for the microphone only when the mic check is on`() {
        val asksForMic = "android.permission.RECORD_AUDIO" in File("src/main/AndroidManifest.xml").readText()
        assertEquals(FeatureFlags.micCheck, asksForMic)
    }
}
