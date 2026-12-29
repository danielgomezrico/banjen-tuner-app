package com.makingiants.android.banjotuner

import android.Manifest
import android.content.Context
import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Starts as a tester who had left the mic check on, with the microphone allowed. */
@LargeTest
@RunWith(AndroidJUnit4::class)
class MicCheckFlagTest {
    private val prefs =
        InstrumentationRegistry
            .getInstrumentation()
            .targetContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    init {
        prefs
            .edit()
            .clear()
            .putBoolean("mic_check", true)
            .commit()
        InstrumentationRegistry.getInstrumentation().run {
            uiAutomation.executeShellCommand("pm grant ${targetContext.packageName} ${Manifest.permission.RECORD_AUDIO}").use {
                ParcelFileDescriptor.AutoCloseInputStream(it).readBytes()
            }
        }
    }

    @get:Rule
    val rule = createAndroidComposeRule<EarActivity>()

    @After
    fun forgetChoice() {
        prefs.edit().clear().commit()
    }

    @Test
    fun flagOff_neverShowsOrStartsTheMicCheck() {
        rule.onNodeWithTag("button_1").assertIsDisplayed()
        assertFalse(rule.activity.tuner.state.enabled)
        rule.onNodeWithTag("mic_check_strip").assertDoesNotExist()
        rule.onNodeWithTag("mic_check_button").assertDoesNotExist()

        rule.onNodeWithContentDescription(rule.activity.getString(R.string.settings_label)).performClick()
        rule.onNodeWithText("A=$DEFAULT_PITCH").assertIsDisplayed()
        rule.onNodeWithTag("mic_check_setting").assertDoesNotExist()
    }
}
