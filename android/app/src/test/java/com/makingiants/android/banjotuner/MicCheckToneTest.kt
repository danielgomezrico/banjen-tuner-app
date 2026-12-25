package com.makingiants.android.banjotuner

import com.makingiants.android.banjotuner.StagedMic.Companion.ANSWERS
import com.makingiants.android.banjotuner.StagedMic.Companion.G3
import com.makingiants.android.banjotuner.StagedMic.Companion.LOUD
import com.makingiants.android.banjotuner.StagedMic.Companion.ROOM
import org.junit.Test
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** How the check shares the room with Banjen's own tone, and what it shows of the microphone's level. */
class MicCheckToneTest {
    private val mic = StagedMic()
    private val check = mic.check

    /** On the phone's speaker, from the moment the string is tapped. */
    private val speaker = StagedMic(headphones = false)

    private fun StagedMic.toListeningTurn() = room(MicCheck.TONE_MS + 100)

    @Test
    fun `speaker tone never reaches the result`() {
        speaker.pluck(MicCheck.TONE_MS - 300)
        assertEquals(setOf(MicCheckPhase.TONE), speaker.phases.toSet())
        assertTrue(speaker.check.wantsTone)
        assertEquals(0.0, speaker.check.hz)
        assertTrue(speaker.check.done.isEmpty())
        speaker.room(500.0)
        assertFalse(speaker.check.wantsTone)
        assertEquals(MicCheckPhase.WAITING, speaker.check.phase)
        assertEquals(1, speaker.pluck(1000.0))
    }

    @Test
    fun `the microphone is paused while the speaker tone has its turn, and only then`() {
        assertTrue(speaker.check.paused)
        speaker.toListeningTurn()
        assertFalse(speaker.check.paused)
        assertEquals(MicCheckPhase.WAITING, speaker.check.phase)
        speaker.room(MicCheck.LISTEN_MS)
        assertTrue(speaker.check.paused)
        assertEquals(MicCheckPhase.TONE, speaker.check.phase)
    }

    @Test
    fun `headphones keep the tone on and the microphone never pauses`() {
        mic.onTick = {
            assertTrue(check.wantsTone)
            assertFalse(check.paused)
        }
        mic.room(9000.0)
        mic.pluck(1500.0)
        assertEquals(MicCheckPhase.IN_TUNE, check.phase)
    }

    @Test
    fun `speaker tone never starts while a string sounds`() {
        speaker.toListeningTurn()
        speaker.onTick = { assertFalse(speaker.check.wantsTone) }
        listOf(20.0, -80.0, 90.0).forEach { cents -> repeat(4) { speaker.pluck(1500.0, cents) } }
        speaker.onTick = {}
        speaker.room(MicCheck.LISTEN_MS + 700)
        assertTrue(speaker.check.wantsTone)
    }

    @Test
    fun `on speaker a new string starts with its tone`() {
        speaker.toListeningTurn()
        speaker.pluck(1200.0)
        speaker.tap(2)
        speaker.room(100.0)
        assertTrue(speaker.check.wantsTone)
        assertEquals(MicCheckPhase.TONE, speaker.check.phase)
    }

    @Test
    fun `on speaker nothing is heard until the tone has really ended`() {
        speaker.toneSounds = true
        speaker.toListeningTurn()
        assertFalse(speaker.check.wantsTone)
        assertEquals(0, speaker.pluck(1500.0))
        assertEquals(MicCheckPhase.TONE, speaker.check.phase)
        assertEquals(0.0, speaker.check.hz)
        speaker.toneSounds = false
        speaker.room(300.0)
        assertEquals(1, speaker.pluck(1000.0))
    }

    @Test
    fun `the echo of the tone is still not listened to`() {
        speaker.toneSounds = true
        speaker.toListeningTurn()
        speaker.toneSounds = false
        speaker.room(MicCheck.ECHO_MS - 16)
        assertTrue(speaker.check.paused)
        speaker.room(48.0)
        assertFalse(speaker.check.paused)
    }

    @Test
    fun `the fading tone of a string just stopped is not a string`() {
        speaker.room(500.0)
        speaker.tap(-1)
        speaker.toneSounds = true
        speaker.play(800.0) { StagedMic.string(G3, LOUD) }
        speaker.toneSounds = false
        speaker.play(400.0) { t -> StagedMic.string(G3, LOUD * exp(-t / 100)) }
        assertEquals(setOf(MicCheckPhase.IDLE), speaker.phases.toSet() - MicCheckPhase.TONE)
        speaker.room(200.0)
        speaker.pluck(400.0)
        assertEquals(MicCheckPhase.HOLD, speaker.check.phase)
    }

    @Test
    fun `a string that rings on after the tone stops is asked for again within a second`() {
        speaker.room(1700.0)
        speaker.pluck(MicCheck.TONE_MS - speaker.now + 100, fadePerSecond = 1.5)
        speaker.forget()
        speaker.ring(1000.0)
        assertTrue(MicHint.PLUCK_AGAIN in speaker.hints, "${speaker.hints}")
        assertTrue(speaker.phases.none { it in ANSWERS }, "${speaker.phases}")
    }

    @Test
    fun `unplugging headphones stops listening while the tone sounds`() {
        mic.pluck(400.0, cents = -40.0)
        assertEquals(MicCheckPhase.FLAT, check.phase)
        check.setHeadphones(false, mic.now)
        mic.ring(500.0)
        assertEquals(MicCheckPhase.TONE, check.phase)
        assertTrue(check.paused)
    }

    @Test
    fun `denied keeps the tone`() {
        speaker.check.deny()
        speaker.onTick = { assertTrue(speaker.check.wantsTone) }
        speaker.pluck(9000.0)
    }

    @Test
    fun `a microphone that does not work keeps the tone on, and then takes its turn without hearing it`() {
        speaker.nothing(8500.0)
        assertEquals(MicCheckPhase.UNAVAILABLE, speaker.check.phase)
        assertTrue(speaker.check.wantsTone)
        speaker.toneSounds = true
        assertEquals(0, speaker.play(250.0) { StagedMic.string(G3, LOUD) })
        assertEquals(MicCheckPhase.TONE, speaker.check.phase)
        assertFalse(speaker.check.wantsTone)
        speaker.toneSounds = false
        speaker.room(300.0)
        assertEquals(1, speaker.pluck(1000.0))
    }

    @Test
    fun `the tone leaking from headphones never earns in tune, and then takes turns`() =
        listOf(0.002, 0.02, 0.2).forEach { loud ->
            val leaky = StagedMic()
            leaky.play(1000.0) { if (leaky.check.wantsTone) StagedMic.string(G3, loud) else Sound(0.0, ROOM) }
            assertFalse(leaky.check.wantsTone, "level $loud")
            assertFalse(leaky.check.paused)
            leaky.room(MicCheck.LISTEN_MS)
            leaky.play(MicCheck.TONE_MS - 1000) { StagedMic.string(G3, loud) }
            assertTrue(leaky.check.paused)
            assertEquals(MicCheckPhase.TONE, leaky.check.phase)
            assertTrue(leaky.phases.none { it in ANSWERS }, "level $loud: ${leaky.phases}")
        }

    @Test
    fun `a flat string under a leaking tone is never in tune`() {
        mic.play(200.0) { StagedMic.string(G3, 0.01) }
        // The leak pulls the reading most of the way to the tone once the string has faded under it.
        mic.play(2500.0) { t ->
            val string = LOUD * exp(-3 * t / 1000)
            val share = 0.01 / (0.01 + string)
            if (check.wantsTone) StagedMic.string(G3 - 3 * (1 - share), hypot(string, 0.01)) else StagedMic.string(G3 - 3, string)
        }
        assertFalse(MicCheckPhase.IN_TUNE in mic.phases)
        assertTrue(check.done.isEmpty())
    }

    @Test
    fun `a string plucked at the very pitch of the tone is no leak`() {
        mic.pluck(1500.0)
        assertEquals(MicCheckPhase.IN_TUNE, check.phase)
        assertFalse(check.paused)
    }

    @Test
    fun `new headphones are trusted again`() {
        mic.play(1000.0) { StagedMic.string(G3, 0.02) }
        assertFalse(check.wantsTone)
        check.setHeadphones(false, mic.now)
        check.setHeadphones(true, mic.now)
        mic.onTick = { assertTrue(check.wantsTone) }
        mic.room(9000.0)
    }

    @Test
    fun `bars are empty in a quiet room and rise within 100 ms of a pluck`() {
        mic.onTick = { assertEquals(0, check.bars) }
        mic.room(2000.0)
        mic.onTick = {}
        mic.pluck(100.0)
        assertTrue(check.bars >= 3, "${check.bars} bars")
    }

    @Test
    fun `bars show any sound, also one that is no note`() {
        mic.play(200.0) { Sound(0.0, 0.02) }
        assertTrue(check.bars > 0)
    }

    @Test
    fun `louder shows more bars, and never more than five`() {
        val bars =
            listOf(0.003, 0.01, 0.03, 1.0).map { loud ->
                StagedMic().run {
                    play(200.0) { Sound(0.0, loud) }
                    check.bars
                }
            }
        assertEquals(bars.sorted().distinct(), bars)
        assertEquals(5, bars.last())
    }

    @Test
    fun `bars go down when the sound ends or the microphone does`() {
        mic.pluck(200.0)
        assertTrue(check.bars > 0)
        mic.room(1500.0)
        assertEquals(0, check.bars)
        mic.pluck(200.0)
        mic.nothing(1000.0)
        assertEquals(0, check.bars)
    }

    @Test
    fun `bars are empty while the speaker tone has its turn`() {
        speaker.onTick = { assertEquals(0, speaker.check.bars) }
        speaker.play(MicCheck.TONE_MS - 200) { StagedMic.string(G3, 0.2) }
        speaker.onTick = {}
        speaker.room(300.0)
        // It is loud in the room until the tone starts, and after.
        speaker.play(MicCheck.LISTEN_MS) { Sound(0.0, 0.2) }
        speaker.play(1500.0) { Sound(0.0, 0.2) }
        assertTrue(speaker.check.paused)
        assertEquals(0, speaker.check.bars)
    }

    @Test
    fun `bars stay within zero and five for any sound`() =
        property { random ->
            val any = StagedMic(headphones = random.nextBoolean())
            any.onTick = { assertTrue(any.check.bars in 0..5) }
            repeat(10) { any.play(random.between(20.0, 300.0)) { Sound(0.0, random.nextDouble() * random.nextDouble()) } }
        }
}
