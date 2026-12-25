package com.makingiants.android.banjotuner

import android.Manifest
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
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
import kotlin.math.exp
import kotlin.math.pow

/** Feeds readings straight to the check, so the result doesn't depend on the device's microphone. */
@LargeTest
@RunWith(AndroidJUnit4::class)
class MicCheckFlowTest {
    init {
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
     * Plucks the selected string, or [string] when none is, while its pitch glides from [from] to 0 cents, until [phase]
     * shows. A pluck fades, as only then the check takes it for one, and is repeated every three seconds.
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
                    val sincePluck = (SystemClock.elapsedRealtime() - start) % 3000 / 1000.0
                    tuner.check.hear(Sound(hz, 0.1 * exp(-1.5 * sincePluck), listOf(Pitch(hz, 0.0))), now, now)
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

    /** The phone's side of the question, so that no system dialog has to be found and tapped. */
    private class FakePermission : MicPermission {
        var granted = false
        var rationale = false
        var asked = 0

        override fun isGranted() = granted

        override fun mayAskAgain() = rationale

        override fun ask() {
            asked++
        }
    }

    private fun tapText(text: Int) = rule.onNodeWithText(rule.activity.getString(text)).performClick()

    @Test
    fun twoRefusals_endCalmly_andOnlyTheNextTapOffersTheSettings() {
        val phone = FakePermission()
        rule.runOnUiThread { rule.activity.micPermission = phone }
        for (stillAsks in listOf(true, false)) {
            rule.onNodeWithTag("mic_check_button").performClick()
            tapText(R.string.mic_continue)
            phone.rationale = stillAsks
            rule.runOnUiThread { rule.activity.onMicAnswer(MicAnswer.REFUSED) }
            rule.onNodeWithTag("mic_check_off").assertIsDisplayed()
            rule.onNodeWithTag("mic_check_button").assertIsDisplayed()
            assertFalse(tuner.state.enabled)
        }
        assertEquals(2, phone.asked)
        rule.onNodeWithTag("mic_check_button").performClick()
        rule.onNodeWithText(rule.activity.getString(R.string.mic_help_title)).assertExists()
        assertEquals(2, phone.asked)
    }

    @Test
    fun yes_startsListening() {
        val phone = FakePermission()
        rule.runOnUiThread { rule.activity.micPermission = phone }
        rule.onNodeWithTag("mic_check_button").performClick()
        tapText(R.string.mic_continue)
        phone.granted = true
        rule.runOnUiThread { rule.activity.onMicAnswer(MicAnswer.GRANTED) }
        rule.onNodeWithTag("mic_check_strip").assertIsDisplayed()
        assertTrue(tuner.state.listening)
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
    fun turningThePhone_keepsTheStringAndTheMarks() {
        turnOnWithHeadphones()
        tapString(0)
        playUntil(MicCheckPhase.IN_TUNE)
        tapString(2)
        val activity = rule.activity
        rule.runOnUiThread { activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
        rule.waitUntil(timeoutMillis = 5_000) { activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE }
        assertFalse(activity.isDestroyed)
        assertEquals(2, tuner.state.selected)
        assertEquals(setOf(0), tuner.state.done)
    }

    @Test
    fun offPitch_takesTheConfirmationBack() {
        turnOnWithHeadphones()
        tapString(1)
        playUntil(MicCheckPhase.IN_TUNE)
        playUntil(MicCheckPhase.FLAT, from = -35.0, glideMs = Long.MAX_VALUE)
    }

    @Test
    fun pluckingWithoutTappingAString_saysLowHighAndInTune() {
        turnOnWithHeadphones()
        for ((phase, cents, words) in listOf(
            Triple(MicCheckPhase.FLAT, -40.0, R.string.mic_word_low to R.string.mic_word_tighten),
            Triple(MicCheckPhase.SHARP, 40.0, R.string.mic_word_high to R.string.mic_word_loosen),
        )) {
            playUntil(phase, from = cents, glideMs = Long.MAX_VALUE, string = 1)
            assertEquals(1, tuner.state.active)
            assertEquals(-1, tuner.state.selected)
            val (main, sub) = words.toList().map { rule.activity.getString(it).replace('\n', ' ') }
            rule.waitUntil(timeoutMillis = 5_000) {
                rule.onAllNodesWithContentDescription("$main. $sub").fetchSemanticsNodes().isNotEmpty()
            }
        }
        playUntil(MicCheckPhase.IN_TUNE, string = 1)
        assertEquals(setOf(1), tuner.state.done)
    }
}
