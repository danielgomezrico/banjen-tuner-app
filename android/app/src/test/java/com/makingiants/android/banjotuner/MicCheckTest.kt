package com.makingiants.android.banjotuner

import com.makingiants.android.banjotuner.StagedMic.Companion.ANSWERS
import com.makingiants.android.banjotuner.StagedMic.Companion.D3
import com.makingiants.android.banjotuner.StagedMic.Companion.G3
import com.makingiants.android.banjotuner.StagedMic.Companion.WORDS
import org.junit.Ignore
import org.junit.Test
import kotlin.math.exp
import kotlin.math.pow
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What the check says about a string that is tapped, from its pluck to "in tune" and after. */
class MicCheckTest {
    private val mic = StagedMic()
    private val check = mic.check

    /** Ends what sounds and lets the room settle, so the next pluck is a new one. */
    private fun damp() = mic.room(300.0)

    @Test
    fun `off ignores the microphone`() {
        check.turnOff()
        mic.pluck(1000.0)
        assertEquals(setOf(MicCheckPhase.OFF), mic.phases.toSet())
        assertEquals(0.0, check.hz)
        assertEquals(0, check.bars)
    }

    @Test
    fun `phases follow the pitch`() =
        mapOf(
            -90.0 to MicCheckPhase.FLAT,
            -40.0 to MicCheckPhase.FLAT,
            -18.0 to MicCheckPhase.CLOSE_FLAT,
            0.0 to MicCheckPhase.HOLD,
            18.0 to MicCheckPhase.CLOSE_SHARP,
            40.0 to MicCheckPhase.SHARP,
            90.0 to MicCheckPhase.SHARP,
        ).forEach { (cents, phase) ->
            mic.pluck(400.0, cents)
            assertEquals(phase, check.phase, "$cents cents")
            assertTrue(check.sure)
            damp()
        }

    @Test
    fun `advice comes within 300 ms of the pluck`() =
        listOf(-40.0, -18.0, 0.0).forEach { cents ->
            mic.pluck(300.0, cents)
            assertTrue(check.phase in ANSWERS, "$cents cents: ${check.phase}")
            damp()
        }

    @Test
    fun `confirms once after half a second`() {
        assertEquals(0, mic.pluck(480.0, cents = 3.0))
        assertEquals(MicCheckPhase.HOLD, check.phase)
        assertEquals(1, mic.ring(1000.0))
        assertEquals(MicCheckPhase.IN_TUNE, check.phase)
        assertEquals(setOf(1), check.done)
    }

    @Test
    fun `passing through pitch does not confirm`() {
        mic.pluck(400.0, cents = -40.0)
        assertEquals(0, mic.ring(600.0, by = 80.0))
        assertEquals(0, mic.ring(400.0))
        assertEquals(MicCheckPhase.SHARP, check.phase)
    }

    @Test
    fun `a peg that still moves is not confirmed, however slowly it passes`() {
        mic.pluck(300.0, cents = -9.0, fadePerSecond = 1.0)
        assertEquals(0, mic.ring(900.0, by = 18.0))
        assertTrue(check.done.isEmpty())
    }

    @Test
    fun `confirmation survives silence and a small drift`() {
        mic.pluck(1200.0)
        mic.room(3000.0)
        assertEquals(MicCheckPhase.IN_TUNE, check.phase)
        mic.pluck(1000.0, cents = 12.0)
        assertEquals(MicCheckPhase.IN_TUNE, check.phase)
        assertEquals(setOf(1), check.done)
    }

    @Test
    fun `a knock does not end the confirmation`() {
        mic.pluck(1200.0)
        mic.room(1000.0)
        mic.play(100.0) { Sound(0.0, 0.2) }
        mic.room(1000.0)
        assertEquals(MicCheckPhase.IN_TUNE, check.phase)
    }

    @Test
    fun `another string ends in tune on screen and keeps the mark`() {
        mic.pluck(1200.0)
        mic.room(1500.0)
        mic.pluck(800.0, string = 2)
        assertEquals(MicCheckPhase.FAR, check.phase)
        assertEquals(setOf(1), check.done)
    }

    @Test
    fun `the next string, only just plucked, does not end in tune`() {
        mic.pluck(1000.0)
        mic.forget()
        mic.pluck(300.0, string = 2)
        assertEquals(setOf(MicCheckPhase.IN_TUNE), mic.phases.toSet())
    }

    @Test
    fun `the phone's own buzz does not take in tune back`() {
        mic.pluck(400.0)
        while (check.phase != MicCheckPhase.IN_TUNE) mic.ring(16.0)
        mic.play(350.0) { t -> StagedMic.string(190.0, 0.3 * exp(-t / 300)) }
        mic.room(500.0)
        assertEquals(MicCheckPhase.IN_TUNE, check.phase)
        assertEquals(setOf(1), check.done)
    }

    @Ignore("core: the next string, plucked early, ends the moment of in tune after 350 ms with a hint")
    @Test
    fun `the next string, plucked early, does not cut the moment of in tune short`() {
        mic.pluck(1000.0)
        assertEquals(MicCheckPhase.IN_TUNE, check.phase)
        mic.forget()
        mic.pluck(MatchMoment.REST_MS - 700, string = 2)
        assertEquals(setOf(MicCheckPhase.IN_TUNE), mic.phases.toSet())
    }

    @Test
    fun `a pluck off pitch takes the confirmation back`() {
        mic.pluck(1200.0)
        mic.pluck(800.0, cents = -30.0)
        assertEquals(MicCheckPhase.FLAT, check.phase)
        assertTrue(check.done.isEmpty())
        assertEquals(-1.0, check.moment)
    }

    @Ignore("core: after in tune the string that still rings is not read again, so turning its peg goes unnoticed until the next pluck")
    @Test
    fun `a ringing string that is turned off pitch takes the confirmation back`() {
        mic.pluck(1200.0, fadePerSecond = 1.0)
        mic.ring(300.0, by = -30.0)
        mic.ring(800.0)
        assertEquals(MicCheckPhase.FLAT, check.phase)
        assertTrue(check.done.isEmpty())
        assertEquals(-1.0, check.moment)
    }

    @Test
    fun `in tune ends within 800 ms of a pluck that rests outside the tolerance`() =
        listOf(-16.0 to MicCheckPhase.CLOSE_FLAT, 16.0 to MicCheckPhase.CLOSE_SHARP).forEach { (cents, phase) ->
            mic.pluck(1200.0)
            mic.room(1000.0)
            assertEquals(MicCheckPhase.IN_TUNE, check.phase)
            mic.pluck(800.0, cents)
            assertEquals(phase, check.phase, "$cents cents")
            assertTrue(check.done.isEmpty())
            damp()
        }

    @Test
    fun `loud without a note is noisy`() {
        mic.play(1000.0) { Sound(0.0, 0.2) }
        assertEquals(MicCheckPhase.WAITING, check.phase)
        mic.play(1000.0) { Sound(0.0, 0.2) }
        assertEquals(MicCheckPhase.NOISY, check.phase)
        damp()
        mic.pluck(400.0, cents = -40.0)
        assertEquals(MicCheckPhase.FLAT, check.phase)
    }

    @Test
    fun `hum in a silent room is not a string`() {
        assertEquals(0, mic.play(2000.0) { StagedMic.string(G3 * 0.98, 0.0005) })
        assertEquals(setOf(MicCheckPhase.WAITING), mic.phases.toSet())
    }

    @Test
    fun `an overtone or a far sound is not the string`() =
        listOf(1200.0, -900.0).forEach { cents ->
            mic.pluck(1000.0, cents)
            assertEquals(MicCheckPhase.FAR, check.phase, "$cents cents")
            damp()
        }

    @Test
    fun `retarget clears results`() {
        mic.pluck(1200.0)
        check.retarget(listOf(D3, G3, 392.0), selected = 1, now = mic.now)
        mic.room(100.0)
        assertTrue(check.done.isEmpty())
        assertEquals(MicCheckPhase.WAITING, check.phase)
    }

    @Test
    fun `all done needs every string`() {
        (0..3).forEach {
            assertFalse(check.allDone)
            mic.tap(it)
            damp()
            mic.pluck(1200.0, string = it)
        }
        assertTrue(check.allDone)
    }

    @Test
    fun `reduced motion goes straight to rest`() {
        mic.pluck(300.0)
        repeat(80) { mic.ring(16.0).also { check.tick(mic.now, reducedMotion = true) } }
        assertEquals(MatchMoment.REST_MS, check.moment)
    }

    @Test
    fun `advice disappears soon after the sound does`() {
        mic.pluck(400.0, cents = -40.0)
        assertEquals(MicCheckPhase.FLAT, check.phase)
        mic.room(MicCheck.SILENCE_MS + 48)
        assertEquals(MicCheckPhase.WAITING, check.phase)
        assertEquals(0.0, check.hz)
    }

    @Test
    fun `a reading that arrives late is not advice`() {
        val late = MicCheck.SILENCE_MS + 1
        repeat(60) {
            val at = mic.now + 16 * (it + 1)
            check.hear(StagedMic.string(G3 * 2.0.pow(-40.0 / 1200), 0.1 * 0.96.pow(it)), at = at - late, now = at)
            check.tick(at)
            assertEquals(MicCheckPhase.WAITING, check.phase)
        }
    }

    @Test
    fun `denied says so whatever sounds`() {
        mic.pluck(1200.0)
        assertEquals(setOf(1), check.done)
        check.deny()
        mic.forget()
        mic.pluck(1000.0)
        assertEquals(setOf(MicCheckPhase.DENIED), mic.phases.toSet())
        assertEquals(setOf(MicHint.NONE), mic.hints.toSet())
        assertTrue(check.done.isEmpty())
    }

    @Test
    fun `no readings at all means the microphone is not working`() {
        val fresh = MicCheck().also { it.retarget(listOf(G3), 0, 0.0) }
        fresh.turnOn(0.0)
        fresh.tick(MicCheck.START_MS - 1)
        assertEquals(MicCheckPhase.WAITING, fresh.phase)
        fresh.tick(MicCheck.START_MS)
        assertEquals(MicCheckPhase.UNAVAILABLE, fresh.phase)
    }

    @Test
    fun `a microphone that stops is noticed within a second`() {
        mic.nothing(MicCheck.DEAF_MS - 100)
        assertEquals(MicCheckPhase.WAITING, check.phase)
        mic.nothing(200.0)
        assertEquals(MicCheckPhase.UNAVAILABLE, check.phase)
    }

    @Test
    fun `a dead microphone ends in tune on screen while the mark stays`() {
        mic.pluck(1200.0)
        assertEquals(MicCheckPhase.IN_TUNE, check.phase)
        mic.nothing(MicCheck.DEAF_MS + 100)
        assertEquals(MicCheckPhase.UNAVAILABLE, check.phase)
        assertEquals(setOf(1), check.done)
        mic.room(500.0)
        assertEquals(MicCheckPhase.WAITING, check.phase)
    }

    @Test
    fun `a pluck that cannot be read ends an earlier in tune`() {
        mic.pluck(1200.0)
        mic.room(1000.0)
        mic.play(500.0) { t -> Sound(0.0, 0.1 - 0.0001 * t) }
        assertEquals(MicCheckPhase.WAITING, check.phase)
        assertEquals(MicHint.PLUCK_AGAIN, check.hint)
        assertEquals(setOf(1), check.done)
    }

    /** Any order of plucks, silences, stalls, late readings and taps, with the peg turning all the time. */
    @Test
    fun `tighten always rests on a fresh, flat reading`() {
        var tighten = 0
        property(runs = 400) { random ->
            val targets = listOf(146.83, 196.0, 246.94, 293.66)
            val check = MicCheck()
            var now = 0.0
            check.retarget(targets, -1, now)
            check.setHeadphones(random.nextInt(4) != 0, now)
            check.turnOn(now)
            var string = 1
            check.select(string, targets[string], now)
            var lastFlat = Double.NEGATIVE_INFINITY
            var at = 0.0
            repeat(40) { sounds ->
                val cents = if (random.nextBoolean()) random.between(-110.0, 110.0) else random.between(-700.0, 700.0)
                val drift = random.between(-6.0, 6.0)
                val delay = if (random.nextInt(6) == 0) random.between(0.0, 400.0) else random.between(0.0, 60.0)
                val loud = random.between(0.01, 0.3)
                val fade = random.between(0.9, 0.99)
                if (random.nextInt(6) == 0) {
                    string = random.nextInt(targets.size)
                    check.select(string, targets[string], now)
                    lastFlat = Double.NEGATIVE_INFINITY
                }
                if (random.nextInt(10) == 0) now += random.between(0.0, 1500.0)
                repeat(random.nextInt(4, 40)) { step ->
                    now += random.between(8.0, 30.0)
                    val late = maxOf(at + 0.01, now - delay).also { at = it }
                    if (sounds % 2 == 0) {
                        check.hear(Sound(0.0, StagedMic.ROOM), late, now)
                    } else {
                        val heard = cents + drift * step
                        check.hear(StagedMic.string(targets[string] * 2.0.pow(heard / 1200), loud * fade.pow(step)), late, now)
                        if (now - at <= MicCheck.SILENCE_MS && heard < 0) lastFlat = at
                    }
                    check.tick(now)
                    if (check.phase == MicCheckPhase.FLAT || check.phase == MicCheckPhase.CLOSE_FLAT) {
                        tighten++
                        assertTrue(now - lastFlat < MicCheck.SILENCE_MS, "stale: ${now - lastFlat} ms")
                        assertTrue(check.hz <= targets[string], "tighten on a sharp string, ${check.hz} Hz")
                    }
                    if (check.phase in WORDS) assertTrue(check.cents in -100.0..100.0, "words ${check.cents} cents away")
                    assertTrue(check.cents.isFinite() && check.hz.isFinite())
                }
            }
        }
        assertTrue(tighten > 1000, "only $tighten ticks said tighten: the sounds are no strings")
    }
}
