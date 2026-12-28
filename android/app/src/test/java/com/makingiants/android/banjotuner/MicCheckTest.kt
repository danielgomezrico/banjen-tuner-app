package com.makingiants.android.banjotuner

import org.junit.Test
import kotlin.math.exp
import kotlin.math.log2
import kotlin.math.pow
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MicCheckTest {
    private val target = 196.0
    private val targets = listOf(146.83, target, 246.94, 293.66)
    private val check = MicCheck().also { it.retarget(targets, -1, 0.0) }
    private var now = 0.0

    private fun hz(cents: Double) = target * 2.0.pow(cents / 1200)

    /** Runs at 60 fps with a reading every 32 ms, fading as a string does. [cents] null = silence. Returns the confirmations seen. */
    private fun run(
        ms: Double,
        cents: Double? = null,
        level: Double = if (cents == null) 0.0 else 0.1,
        fadeOut: Boolean = false,
    ): Int =
        (1..(ms / 16).toInt()).count { step ->
            now += 16
            check.setToneSounding(check.wantsTone || fadeOut, now)
            val faded = level * exp(-step * 16 / 2000.0)
            if (step % 2 == 0) check.hear(Sound(cents?.let(::hz) ?: 0.0, faded), now, now)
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
    fun `speaker tone never starts while a string sounds`() {
        start(headphones = false)
        run(MicCheck.TONE_MS + 400)
        listOf(20.0, -80.0, 90.0).forEach { cents ->
            repeat(4) {
                run(2000.0, cents)
                assertFalse(check.wantsTone, "$cents cents")
            }
        }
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
        check.hear(Sound(target * 2, 0.1), now, now)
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
        check.retarget(targets + 392.0, selected = 1, now = now)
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
            check.hear(Sound(target, 0.1), now, now)
            check.tick(now, reducedMotion = true)
        }
        assertEquals(MatchMoment.REST_MS, check.moment)
    }

    @Test
    fun `advice disappears soon after the sound does`() {
        start()
        run(400.0, cents = -40.0)
        assertEquals(MicCheckPhase.FLAT, check.phase)
        run(MicCheck.SILENCE_MS + 32)
        assertEquals(MicCheckPhase.WAITING, check.phase)
        assertEquals(0.0, check.hz)
    }

    @Test
    fun `a reading that arrives late is not advice`() {
        start()
        repeat(60) {
            now += 16
            check.hear(Sound(hz(-40.0), 0.1), at = now - MicCheck.STALE_MS - 1, now = now)
            check.tick(now)
        }
        assertEquals(MicCheckPhase.WAITING, check.phase)
    }

    @Test
    fun `one reading alone is not advice`() {
        start()
        check.hear(Sound(hz(-40.0), 0.1), now, now)
        check.tick(now)
        assertEquals(MicCheckPhase.WAITING, check.phase)
    }

    @Test
    fun `a neighbouring string never says tighten`() {
        start(string = 2)
        check.select(2, targets[2], now)
        repeat(60) {
            now += 16
            check.hear(Sound(targets[1], 0.1), now, now)
            check.tick(now)
            assertTrue(check.phase == MicCheckPhase.WAITING || check.phase == MicCheckPhase.NOISY, "${check.phase}")
        }
        assertEquals(MicCheckPhase.NOISY, check.phase)
    }

    private fun tickOnly(ms: Double) =
        repeat((ms / 16).toInt()) {
            now += 16
            check.tick(now)
        }

    @Test
    fun `no readings at all means the microphone is not working, and the tone goes on`() {
        start(headphones = false)
        tickOnly(MicCheck.START_MS - 100)
        assertEquals(MicCheckPhase.TONE, check.phase)
        tickOnly(6000.0)
        assertEquals(MicCheckPhase.UNAVAILABLE, check.phase)
        assertTrue(check.wantsTone)
    }

    @Test
    fun `a microphone that stops is noticed within a second`() {
        start()
        run(400.0)
        tickOnly(MicCheck.DEAF_MS - 100)
        assertEquals(MicCheckPhase.WAITING, check.phase)
        tickOnly(200.0)
        assertEquals(MicCheckPhase.UNAVAILABLE, check.phase)
    }

    @Test
    fun `the microphone comes back without hearing the tone`() {
        start(headphones = false)
        tickOnly(6000.0)
        assertEquals(0, run(250.0, cents = 0.0, fadeOut = true))
        assertEquals(MicCheckPhase.TONE, check.phase)
        assertFalse(check.wantsTone)
        assertEquals(1, run(1000.0, cents = 0.0))
    }

    /** Any order of sounds, silences, stalls, late readings and taps. */
    @Test
    fun `tighten always rests on a fresh, flat reading`() =
        property(runs = 400) { random ->
            now = 0.0
            check.retarget(targets, -1, now)
            check.turnOn(now)
            check.setHeadphones(random.nextBoolean(), now)
            var string = 1
            check.select(string, targets[string], now)
            var lastFlat = Double.NEGATIVE_INFINITY
            var lastSharp = Double.NEGATIVE_INFINITY
            var at = 0.0
            repeat(40) {
                val cents = random.between(-700.0, 700.0)
                val drift = random.between(-20.0, 20.0)
                val delay = if (random.nextInt(4) == 0) random.between(0.0, 400.0) else random.between(0.0, 60.0)
                val sounds = random.nextInt(4) != 0
                if (random.nextInt(6) == 0) {
                    string = random.nextInt(targets.size)
                    check.select(string, targets[string], now)
                    lastFlat = Double.NEGATIVE_INFINITY
                }
                if (random.nextInt(10) == 0) now += random.between(0.0, 1500.0)
                repeat(random.nextInt(1, 25)) { step ->
                    now += random.between(8.0, 30.0)
                    if (sounds) {
                        val heard = cents + drift * step
                        val late = maxOf(at + 0.01, now - delay).also { at = it }
                        check.hear(Sound(targets[string] * 2.0.pow(heard / 1200), 0.1), late, now)
                        if (now - at <= MicCheck.STALE_MS && heard < 0) lastFlat = at
                        if (now - at <= MicCheck.STALE_MS && heard > 0 && heard < 600) lastSharp = at
                    }
                    check.tick(now)
                    if (check.phase == MicCheckPhase.FLAT || check.phase == MicCheckPhase.CLOSE_FLAT) {
                        assertTrue(now - lastFlat < MicCheck.SILENCE_MS, "stale: ${now - lastFlat} ms")
                        assertTrue(lastFlat > lastSharp, "tighten on a sharp string")
                    }
                    assertTrue(check.cents.isFinite() && check.hz.isFinite())
                }
            }
        }

    @Test
    fun `on speaker a slightly late reading still counts while the string sounds`() {
        start(headphones = false)
        run(MicCheck.TONE_MS + 400)
        repeat(60) {
            now += 16
            check.hear(Sound(hz(if (it < 30) -80.0 else 40.0), 0.1), at = now - 100, now = now)
            check.tick(now)
        }
        assertEquals(MicCheckPhase.SHARP, check.phase)
    }

    private fun listenToAll(headphones: Boolean = true) {
        check.turnOn(now)
        check.setHeadphones(headphones, now)
        check.select(-1, 0.0, now)
        run(400.0)
    }

    @Test
    fun `with no string selected the plucked one gets advice, and no tone`() =
        listOf(true, false).forEach { headphones ->
            listenToAll(headphones)
            assertEquals(MicCheckPhase.IDLE, check.phase)
            mapOf(-40.0 to MicCheckPhase.FLAT, 40.0 to MicCheckPhase.SHARP, 0.0 to MicCheckPhase.HOLD).forEach { (cents, phase) ->
                run(300.0, cents)
                assertEquals(phase, check.phase, "$cents cents")
                assertEquals(1, check.active)
                assertEquals(-1, check.selected)
                assertFalse(check.wantsTone)
            }
        }

    @Test
    fun `with no string selected every string can be tuned in turn`() {
        listenToAll()
        targets.forEachIndexed { index, target ->
            assertEquals(1, run(1200.0, cents = 1200 * log2(target / this.target)))
            assertEquals(index, check.active)
        }
        assertTrue(check.allDone)
    }

    @Test
    fun `turning the peg past the middle keeps the string`() {
        listenToAll()
        run(300.0, cents = 0.0)
        for (cents in 0..260 step 10) run(32.0, cents.toDouble())
        assertEquals(1, check.active)
        assertEquals(MicCheckPhase.SHARP, check.phase)
        assertFalse(check.sure)
    }

    @Test
    fun `a heard string leaves the screen after a while but stays done`() {
        listenToAll()
        run(1200.0, cents = 0.0)
        assertEquals(MicCheckPhase.IN_TUNE, check.phase)
        run(MicCheck.FOLLOW_MS + 100)
        assertEquals(MicCheckPhase.IDLE, check.phase)
        assertEquals(-1, check.active)
        assertEquals(setOf(1), check.done)
    }

    @Test
    fun `sliding sounds like speech pick no string`() {
        listenToAll()
        repeat(60) { step ->
            now += 32
            check.hear(Sound(hz(if (step % 2 == 0) -60.0 else 60.0), 0.1), now, now)
            check.tick(now)
            assertEquals(MicCheckPhase.IDLE, check.phase)
        }
    }

    @Test
    fun `the fading tone of a string just stopped is not a string`() {
        start(headphones = false)
        run(500.0, cents = 0.0)
        check.select(-1, 0.0, now)
        run(800.0, cents = 0.0, fadeOut = true)
        run(MicCheck.ECHO_MS - 16, cents = 0.0)
        assertEquals(MicCheckPhase.IDLE, check.phase)
        run(300.0, cents = 0.0)
        assertEquals(MicCheckPhase.HOLD, check.phase)
    }

    @Test
    fun `on speaker nothing is heard until the tone has really ended`() {
        start(headphones = false)
        run(MicCheck.TONE_MS + 100)
        assertFalse(check.wantsTone)
        assertEquals(0, run(1500.0, cents = 0.0, fadeOut = true))
        assertEquals(MicCheckPhase.TONE, check.phase)
        assertEquals(0.0, check.hz)
        assertEquals(1, run(1000.0, cents = 0.0))
    }

    @Test
    fun `unplugging headphones stops listening while the tone sounds`() {
        start()
        run(300.0, cents = -40.0)
        assertEquals(MicCheckPhase.FLAT, check.phase)
        check.setHeadphones(false, now)
        run(1000.0, cents = -40.0)
        assertEquals(MicCheckPhase.TONE, check.phase)
    }
}
