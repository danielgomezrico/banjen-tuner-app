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
    ) = repeat(ms / 16) {
        val before = speech.said
        now += 16
        speech.update(message, now)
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
