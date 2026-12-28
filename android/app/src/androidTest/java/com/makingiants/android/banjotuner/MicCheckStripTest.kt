package com.makingiants.android.banjotuner

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MicCheckStripTest {
    @get:Rule
    val rule = createComposeRule()

    private var state by mutableStateOf(MicCheckState(phase = MicCheckPhase.IDLE))
    private var canDeselect by mutableStateOf(true)

    private fun string(
        id: Int,
        vararg args: Any,
    ) = InstrumentationRegistry.getInstrumentation().targetContext.getString(id, *args)

    private fun show() =
        rule.setContent {
            MicCheckStrip(state, FOUR_STRING_BANJO.tunings[0].notes, canDeselect, onTurnOff = {}, onFix = {})
        }

    @Test
    fun noString_saysAnyStringWorks() {
        show()
        rule.onNodeWithText(string(R.string.mic_match_any)).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.mic_match_any_hint)).assertIsDisplayed()
    }

    @Test
    fun heardString_isNamedOnScreenAndAloud() {
        state = MicCheckState(phase = MicCheckPhase.FLAT, active = 1, hz = 191.5, targetHz = 196.0)
        show()
        val heard = string(R.string.mic_match_heard, "G3", 3)
        rule.onNodeWithText(heard).assertIsDisplayed()
        val words = listOf(R.string.mic_word_low, R.string.mic_word_tighten).map { string(it).replace('\n', ' ') }
        rule.onNodeWithContentDescription("$heard. ${words[0]}. ${words[1]}").assertIsDisplayed()
    }

    @Test
    fun unsureString_isOnlyTheClosest() {
        state = MicCheckState(phase = MicCheckPhase.FLAT, active = 0, sure = false, hz = 130.8, targetHz = 146.8)
        show()
        rule.onNodeWithText(string(R.string.mic_match_closest, "D3", 4)).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.mic_match_closest_hint)).assertIsDisplayed()
    }

    @Test
    fun tappedString_saysHowToLetGo_exceptInASession() {
        state = MicCheckState(phase = MicCheckPhase.WAITING, selected = 3, active = 3, targetHz = 293.7)
        show()
        rule.onNodeWithText(string(R.string.mic_match_selected, "D4", 1)).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.mic_match_selected_hint)).assertIsDisplayed()
        canDeselect = false
        rule.onNodeWithText(string(R.string.mic_match_selected_hint)).assertDoesNotExist()
    }
}
