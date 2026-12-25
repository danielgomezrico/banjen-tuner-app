package com.makingiants.android.banjotuner

import org.junit.Test
import kotlin.test.assertEquals

class MicSpeechTest {
    private val speech = MicSpeech()
    private var now = 0.0
    private val said = mutableListOf<MicMessage>()

    /** What a screen reader hears: every change of the text that is not empty. */
    private fun show(
        message: MicMessage,
        ms: Int,
        string: Int = 1,
    ) = repeat(ms / 16) {
        val before = speech.said
        now += 16
        speech.update(message, string, now)
        if (speech.said != before && speech.said != MicMessage.NOTHING) said += speech.said
    }

    @Test
    fun `one settled verdict for each pluck, also when it is the same again`() {
        repeat(2) {
            show(MicMessage.PLUCK, 1000)
            show(MicMessage.HIGH, 100)
            show(MicMessage.LOW, 1500)
            show(MicMessage.PLUCK, 100)
            show(MicMessage.LOW_A_LITTLE, 1500)
        }
        assertEquals(listOf(MicMessage.LOW, MicMessage.LOW), said)
    }

    @Test
    fun `in tune is said at once, and again for the next string`() {
        show(MicMessage.LOW, 1000)
        show(MicMessage.RIGHT, 500)
        repeat(2) {
            show(MicMessage.IN_TUNE, 32)
            show(MicMessage.PLUCK, 1000)
        }
        assertEquals(listOf(MicMessage.LOW, MicMessage.IN_TUNE, MicMessage.IN_TUNE), said)
    }

    @Test
    fun `a string that leaves its pitch gets its verdict without a pause`() {
        show(MicMessage.IN_TUNE, 1000)
        show(MicMessage.HIGH_A_LITTLE, 1000)
        assertEquals(listOf(MicMessage.IN_TUNE, MicMessage.HIGH_A_LITTLE), said)
    }

    @Test
    fun `a reason is said also after a verdict`() {
        show(MicMessage.RIGHT, 1000)
        show(MicMessage.PLUCK_AGAIN, 1000)
        assertEquals(listOf(MicMessage.RIGHT, MicMessage.PLUCK_AGAIN), said)
    }

    @Test
    fun `the opposite verdict is said although the string never went quiet`() {
        show(MicMessage.LOW, 1500)
        show(MicMessage.PLUCK, 100)
        show(MicMessage.HIGH_A_LITTLE, 1000)
        show(MicMessage.HIGH, 1000)
        show(MicMessage.LOW, 1000)
        assertEquals(listOf(MicMessage.LOW, MicMessage.HIGH_A_LITTLE, MicMessage.LOW), said)
    }

    @Test
    fun `a verdict after a reason is said, also when it is the one from before`() {
        show(MicMessage.LOW, 1000)
        show(MicMessage.PLUCK_AGAIN, 1000)
        show(MicMessage.LOW, 1000)
        assertEquals(listOf(MicMessage.LOW, MicMessage.PLUCK_AGAIN, MicMessage.LOW), said)
    }

    @Test
    fun `another string in tune is said although the first one never went quiet`() {
        show(MicMessage.IN_TUNE, 1000, string = 0)
        show(MicMessage.PLUCK, 100, string = 1)
        show(MicMessage.RIGHT, 500, string = 1)
        show(MicMessage.IN_TUNE, 1000, string = 1)
        show(MicMessage.IN_TUNE, 1000, string = 2)
        assertEquals(List(3) { MicMessage.IN_TUNE }, said)
    }

    @Test
    fun `what was said does not stay for another string, or for none`() {
        for (next in listOf(2, -1)) {
            show(MicMessage.HIGH, 1000, string = 1)
            assertEquals(MicMessage.HIGH, speech.said)
            show(MicMessage.PLUCK, 16, string = next)
            assertEquals(MicMessage.NOTHING, speech.said)
        }
    }

    @Test
    fun `waiting and the tone are never said, and turning off leaves nothing`() {
        repeat(3) {
            show(MicMessage.TONE, 2500)
            show(MicMessage.PLUCK, 5000)
        }
        assertEquals(emptyList(), said)
        show(MicMessage.LOW, 1000)
        show(MicMessage.NOTHING, 16)
        assertEquals(MicMessage.NOTHING, speech.said)
    }
}
