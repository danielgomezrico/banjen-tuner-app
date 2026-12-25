package com.makingiants.android.banjotuner

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class MicMessageTest {
    private fun state(
        phase: MicCheckPhase,
        hint: MicHint = MicHint.NONE,
        selected: Int = -1,
        sure: Boolean = true,
        hz: Double = 0.0,
    ) = MicCheckState(phase, selected = selected, active = 1, sure = sure, hint = hint, hz = hz, targetHz = 196.0)

    @Test
    fun `every reason has its own words and one thing to do`() {
        val reasons = MicHint.entries.filter { it != MicHint.NONE }
        for (phase in listOf(MicCheckPhase.IDLE, MicCheckPhase.WAITING, MicCheckPhase.NOISY)) {
            val messages = reasons.map { micMessage(state(phase, it)) }
            assertEquals(reasons.map { it.name }, messages.map { it.name }, "$phase")
            assertTrue(messages.all { it.main != 0 && it.sub != 0 })
        }
        val words = MicMessage.entries.filter { it.aloud == MicMessage.Aloud.PROBLEM }.flatMap { listOf(it.main, it.sub) }
        assertEquals(words.size, words.toSet().size)
    }

    @Test
    fun `nothing is said while the check is off, and something always while it is on`() {
        for (phase in MicCheckPhase.entries) {
            for (hint in MicHint.entries) {
                val said = micMessage(state(phase, hint))
                val off = phase == MicCheckPhase.OFF || phase == MicCheckPhase.DENIED
                assertEquals(off, said == MicMessage.NOTHING, "$phase $hint")
            }
        }
    }

    @Test
    fun `no turn word unless the string is certain`() {
        val turns = setOf(MicMessage.LOW, MicMessage.LOW_A_LITTLE, MicMessage.HIGH, MicMessage.HIGH_A_LITTLE)
        val low = setOf(MicCheckPhase.FLAT, MicCheckPhase.CLOSE_FLAT)
        for (phase in low + MicCheckPhase.SHARP + MicCheckPhase.CLOSE_SHARP) {
            assertTrue(micMessage(state(phase)) in turns)
            val untapped = if (phase in low) MicMessage.LOW_UNSURE else MicMessage.HIGH_UNSURE
            val tapped = if (phase in low) MicMessage.LOW_ONLY else MicMessage.HIGH_ONLY
            assertEquals(untapped, micMessage(state(phase, MicHint.TAP_STRING, sure = false)))
            assertEquals(tapped, micMessage(state(phase, selected = 1, sure = false)))
        }
    }

    @Test
    fun `far away names the side only when it is known`() {
        assertEquals(MicMessage.FAR, micMessage(state(MicCheckPhase.FAR)))
        assertEquals(MicMessage.FAR_LOW, micMessage(state(MicCheckPhase.FAR, hz = 150.0)))
        assertEquals(MicMessage.FAR_HIGH, micMessage(state(MicCheckPhase.FAR, hz = 260.0)))
    }

    @Test
    fun `a session that waits long says that nothing was heard, unless it knows why`() {
        assertEquals(MicMessage.NOT_HEARD, micMessage(state(MicCheckPhase.WAITING), heardNothing = true))
        assertEquals(MicMessage.COME_CLOSER, micMessage(state(MicCheckPhase.WAITING, MicHint.COME_CLOSER), heardNothing = true))
        assertEquals(MicMessage.LOW, micMessage(state(MicCheckPhase.FLAT), heardNothing = true))
    }

    @Test
    fun `the strip tells the state of the microphone`() {
        assertEquals(MicStripStatus.LISTENING, micStripStatus(state(MicCheckPhase.WAITING)))
        assertEquals(MicStripStatus.PAUSED, micStripStatus(state(MicCheckPhase.TONE).copy(paused = true)))
        assertEquals(MicStripStatus.NO_SOUND, micStripStatus(state(MicCheckPhase.UNAVAILABLE).copy(paused = true)))
        assertEquals(MicStripStatus.NO_SOUND, micStripStatus(state(MicCheckPhase.WAITING, MicHint.SILENCED)))
        assertNotEquals(micStripNote(state(MicCheckPhase.UNAVAILABLE)), micStripNote(state(MicCheckPhase.WAITING).copy(headphones = false)))
        assertEquals(0, micStripNote(state(MicCheckPhase.WAITING)))
    }
}
