package com.makingiants.android.banjotuner

import org.junit.Test
import kotlin.math.pow
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MicCheckTest {
    private val target = 196.0
    private val check = MicCheck(stringCount = 4)
    private var now = 0.0

    private fun hz(cents: Double) = target * 2.0.pow(cents / 1200)

    /** Runs at 60 fps with a reading every 96 ms. [cents] null = silence. Returns the confirmations seen. */
    private fun run(
        ms: Double,
        cents: Double? = null,
        level: Double = if (cents == null) 0.0 else 0.1,
    ): Int =
        (1..(ms / 16).toInt()).count { step ->
            now += 16
            if (step % 6 == 0) check.hear(cents?.let(::hz) ?: -1.0, level, now)
            check.tick(now)
        }

    private fun start(
        headphones: Boolean = true,
        string: Int = 1,
    ) {
        check.turnOn(now)
        check.setHeadphones(headphones, now)
        check.select(string, target, now)
    }

    @Test
    fun `off ignores the microphone`() {
        run(1000.0, cents = 0.0)
        assertEquals(MicCheckPhase.OFF, check.phase)
        assertEquals(0.0, check.hz)
    }

    @Test
    fun `phases follow the pitch`() {
        mapOf(
            -40.0 to MicCheckPhase.FLAT,
            -18.0 to MicCheckPhase.CLOSE_FLAT,
            18.0 to MicCheckPhase.CLOSE_SHARP,
            40.0 to MicCheckPhase.SHARP,
        ).forEach { (cents, phase) ->
            start()
            run(400.0, cents)
            assertEquals(phase, check.phase, "$cents cents")
        }
    }

    @Test
    fun `confirms once after half a second`() {
        start()
        assertEquals(0, run(480.0, cents = 3.0))
        assertEquals(MicCheckPhase.HOLD, check.phase)
        assertEquals(1, run(1000.0, cents = 3.0))
        assertEquals(MicCheckPhase.IN_TUNE, check.phase)
        assertEquals(setOf(1), check.done)
    }

    @Test
    fun `passing through pitch does not confirm`() {
        start()
        run(400.0, cents = -40.0)
        assertEquals(0, run(300.0, cents = 0.0))
        assertEquals(0, run(1000.0, cents = 40.0))
        assertEquals(MicCheckPhase.SHARP, check.phase)
    }

    @Test
    fun `confirmation survives silence, small drift and another string`() {
        start()
        run(1200.0, cents = 0.0)
        run(3000.0)
        assertEquals(MicCheckPhase.IN_TUNE, check.phase)
        run(1000.0, cents = 12.0)
        assertEquals(MicCheckPhase.IN_TUNE, check.phase)
        run(1000.0, cents = 400.0)
        assertEquals(MicCheckPhase.IN_TUNE, check.phase)
        assertEquals(setOf(1), check.done)
    }

    @Test
    fun `drifting off pitch takes the confirmation back`() {
        start()
        run(1200.0, cents = 0.0)
        run(1500.0, cents = -30.0)
        assertEquals(MicCheckPhase.FLAT, check.phase)
        assertTrue(check.done.isEmpty())
        assertEquals(-1.0, check.moment)
    }

    @Test
    fun `speaker tone never reaches the result`() {
        start(headphones = false)
        assertEquals(0, run(MicCheck.TONE_MS - 16, cents = 0.0))
        assertEquals(MicCheckPhase.TONE, check.phase)
        assertTrue(check.wantsTone)
        run(400.0)
        assertFalse(check.wantsTone)
        assertEquals(MicCheckPhase.WAITING, check.phase)
        assertEquals(1, run(1000.0, cents = 0.0))
    }

    @Test
    fun `speaker tone waits while the string is close`() {
        start(headphones = false)
        run(MicCheck.TONE_MS + 400)
        run(8000.0, cents = 20.0)
        assertFalse(check.wantsTone)
        run(MicCheck.LISTEN_MS + 700)
        assertTrue(check.wantsTone)
    }

    @Test
    fun `on speaker a new string starts with its tone`() {
        start(headphones = false)
        run(MicCheck.TONE_MS + 400)
        run(1200.0, cents = 0.0)
        check.select(2, 246.94, now)
        run(100.0)
        assertTrue(check.wantsTone)
        assertEquals(MicCheckPhase.TONE, check.phase)
    }

    @Test
    fun `headphones keep the tone on`() {
        start()
        run(9000.0)
        assertTrue(check.wantsTone)
        assertEquals(MicCheckPhase.WAITING, check.phase)
    }

    @Test
    fun `loud without a note is noisy`() {
        start()
        run(1000.0, level = 0.2)
        assertEquals(MicCheckPhase.WAITING, check.phase)
        run(1000.0, level = 0.2)
        assertEquals(MicCheckPhase.NOISY, check.phase)
        run(400.0, cents = -40.0)
        assertEquals(MicCheckPhase.FLAT, check.phase)
    }

    @Test
    fun `one wild reading is ignored`() {
        start()
        run(400.0, cents = 0.0)
        check.hear(target * 2, 0.1, now)
        run(48.0)
        assertEquals(MicCheckPhase.HOLD, check.phase)
    }

    @Test
    fun `hum in a silent room is not a string`() {
        start()
        assertEquals(0, run(2000.0, cents = 0.0, level = 0.0005))
        assertEquals(MicCheckPhase.WAITING, check.phase)
    }

    @Test
    fun `an overtone or a far sound is not the string`() {
        start()
        run(1000.0, cents = 1200.0)
        assertEquals(MicCheckPhase.WAITING, check.phase)
        run(1000.0, cents = -900.0)
        assertEquals(MicCheckPhase.NOISY, check.phase)
    }

    @Test
    fun `retarget clears results`() {
        start()
        run(1200.0, cents = 0.0)
        check.retarget(stringCount = 5, selected = 1, targetHz = 198.0, now = now)
        run(100.0)
        assertTrue(check.done.isEmpty())
        assertEquals(MicCheckPhase.WAITING, check.phase)
    }

    @Test
    fun `all done needs every string`() {
        (0..3).forEach {
            assertFalse(check.allDone)
            start(string = it)
            run(1200.0, cents = 0.0)
        }
        assertTrue(check.allDone)
    }

    @Test
    fun `denied keeps the tone`() {
        start(headphones = false)
        check.deny()
        run(5000.0, cents = 0.0)
        assertEquals(MicCheckPhase.DENIED, check.phase)
        assertTrue(check.wantsTone)
    }

    @Test
    fun `reduced motion goes straight to rest`() {
        start()
        repeat(60) {
            now += 16
            check.hear(target, 0.1, now)
            check.tick(now, reducedMotion = true)
        }
        assertEquals(MatchMoment.REST_MS, check.moment)
    }
}
