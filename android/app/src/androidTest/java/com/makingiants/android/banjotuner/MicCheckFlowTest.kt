package com.makingiants.android.banjotuner

import android.Manifest
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.pow

/** Feeds readings straight to the check, so the result doesn't depend on the device's microphone. */
@LargeTest
@RunWith(AndroidJUnit4::class)
class MicCheckFlowTest {
    init {
        FeatureFlags.micCheck = true
        InstrumentationRegistry.getInstrumentation().run {
            targetContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .clear()
                .commit()
            uiAutomation.executeShellCommand("pm grant ${targetContext.packageName} ${Manifest.permission.RECORD_AUDIO}").use {
                ParcelFileDescriptor.AutoCloseInputStream(it).readBytes()
            }
        }
    }

    @get:Rule
    val rule = createAndroidComposeRule<EarActivity>()

    private val tuner get() = rule.activity.tuner

    @After
    fun forgetChoice() {
        FeatureFlags.micCheck = false
        rule.activity
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    private fun turnOnWithHeadphones() {
        rule.onNodeWithTag("mic_check_button").performClick()
        rule.runOnUiThread {
            tuner.setHeadphones(true)
            tuner.capture.stop()
        }
    }

    private fun tapString(index: Int) = rule.onNodeWithTag("button_${index + 1}").performSemanticsAction(SemanticsActions.OnClick)

    /**
     * Sounds the selected string, or [string] when none is, while its pitch glides from [from] to 0 cents, until [phase] shows.
     * Readings come from the main thread, so a slow test machine doesn't leave silences between them.
     */
    private fun playUntil(
        phase: MicCheckPhase,
        from: Double = 0.0,
        glideMs: Long = 1,
        string: Int = tuner.check.selected,
    ) {
        val handler = Handler(Looper.getMainLooper())
        val start = SystemClock.elapsedRealtime()
        val reading =
            object : Runnable {
                override fun run() {
                    val p = ((SystemClock.elapsedRealtime() - start).toDouble() / glideMs).coerceAtMost(1.0)
                    val hz = tuner.check.targets[string] * 2.0.pow(from * (1 - p) / 1200)
                    val now = SystemClock.elapsedRealtimeNanos() / 1e6
                    tuner.check.hear(Sound(hz, 0.1), now, now)
                    handler.postDelayed(this, 40)
                }
            }
        handler.post(reading)
        try {
            rule.waitUntil(timeoutMillis = 20_000) { tuner.state.phase == phase }
        } finally {
            handler.removeCallbacks(reading)
        }
    }

    @Test
    fun startsOff_andTurnsOffInOneTap() {
        assertFalse(tuner.state.enabled)
        turnOnWithHeadphones()
        rule.onNodeWithTag("mic_check_strip").assertIsDisplayed()
        rule.onNodeWithTag("mic_check_turn_off").performClick()
        rule.onNodeWithTag("mic_check_button").assertIsDisplayed()
        assertFalse(tuner.state.enabled)
    }

    @Test
    fun everyStringTuned_endsAllInTune() {
        turnOnWithHeadphones()
        for (index in 0..3) {
            tapString(index)
            playUntil(MicCheckPhase.IN_TUNE, from = if (index % 2 == 0) -45.0 else 40.0, glideMs = 1200)
        }
        assertTrue(tuner.state.allDone)
    }

    @Test
    fun offPitch_takesTheConfirmationBack() {
        turnOnWithHeadphones()
        tapString(1)
        playUntil(MicCheckPhase.IN_TUNE)
        playUntil(MicCheckPhase.FLAT, from = -35.0, glideMs = Long.MAX_VALUE)
    }

    @Test
    fun pluckingWithoutTappingAString_followsItLowHighAndInTune() {
        turnOnWithHeadphones()
        for ((phase, cents) in listOf(MicCheckPhase.FLAT to -40.0, MicCheckPhase.SHARP to 40.0)) {
            playUntil(phase, from = cents, glideMs = Long.MAX_VALUE, string = 1)
            assertEquals(1, tuner.state.active)
            assertEquals(-1, tuner.state.selected)
        }
        playUntil(MicCheckPhase.IN_TUNE, string = 1)
        assertEquals(setOf(1), tuner.state.done)
    }
}
