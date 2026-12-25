package com.makingiants.android.banjotuner

import com.makingiants.android.banjotuner.StagedMic.Companion.ANSWERS
import com.makingiants.android.banjotuner.StagedMic.Companion.G3
import com.makingiants.android.banjotuner.StagedMic.Companion.LOUD
import com.makingiants.android.banjotuner.StagedMic.Companion.WORDS
import org.junit.Test
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log2
import kotlin.math.pow
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** With no string tapped, the check follows the string that is plucked. */
class MicCheckFollowTest {
    private val mic = StagedMic(string = -1)
    private val check = mic.check

    private fun assertNoString() {
        assertEquals(-1, check.active)
        assertEquals(setOf(MicCheckPhase.IDLE), mic.phases.toSet())
    }

    @Test
    fun `the plucked string gets advice, and no tone`() =
        listOf(true, false).forEach { headphones ->
            val mic = StagedMic(string = -1, headphones = headphones)
            assertEquals(MicCheckPhase.IDLE, mic.check.phase)
            mic.onTick = { assertFalse(mic.check.wantsTone) }
            mapOf(-40.0 to MicCheckPhase.FLAT, 0.0 to MicCheckPhase.HOLD, 40.0 to MicCheckPhase.SHARP).forEach { (cents, phase) ->
                mic.pluck(400.0, cents)
                assertEquals(phase, mic.check.phase, "$cents cents")
                assertEquals(1, mic.check.active)
                assertEquals(-1, mic.check.selected)
                mic.room(300.0)
            }
        }

    @Test
    fun `a string turned well past its note is advised at the next pluck`() {
        mic.pluck(500.0, cents = -45.0)
        assertEquals(MicCheckPhase.FLAT, check.phase)
        mic.room(300.0)
        mic.pluck(1000.0, cents = 45.0)
        assertEquals(MicCheckPhase.SHARP, check.phase)
    }

    @Test
    fun `a string that fades slowly gets its advice whatever the time is`() =
        listOf(0.5, 0.7, 1.0, 1.5, 3.0).forEach { fade ->
            val mic = StagedMic(string = -1)
            mic.room(5000.0)
            repeat(2) {
                mic.forget()
                mic.pluck(1500.0, cents = -40.0, fadePerSecond = fade)
                assertTrue(MicCheckPhase.FLAT in mic.phases, "$fade a second, pluck $it: ${mic.phases}")
                mic.room(4000.0)
            }
        }

    @Test
    fun `a string plucked again as it leaves the screen gets its advice`() =
        (2000..3600 step 40).forEach { pause ->
            val mic = StagedMic(string = -1)
            mic.pluck(500.0, cents = -40.0)
            mic.room(pause.toDouble())
            mic.forget()
            mic.pluck(1000.0, cents = -40.0)
            assertTrue(MicCheckPhase.FLAT in mic.phases, "after $pause ms: ${mic.phases}")
        }

    @Test
    fun `every string can be tuned in turn`() {
        (0..3).forEach {
            assertEquals(1, mic.pluck(1200.0, string = it))
            assertEquals(it, check.active)
            mic.room(300.0)
        }
        assertTrue(check.allDone)
    }

    @Test
    fun `a string plucked while the last one rings takes over, with no word for the last one`() {
        mic.pluck(600.0, string = 1, fadePerSecond = 4.0)
        assertEquals(1, check.active)
        mic.onTick = { if (check.active == 1) assertFalse(check.phase in WORDS, "${check.phase}") }
        mic.pluck(600.0, cents = -20.0, string = 2)
        assertEquals(2, check.active)
        assertEquals(MicCheckPhase.CLOSE_FLAT, check.phase)
    }

    @Test
    fun `turn words are for a note within 50 cents of its string`() =
        mapOf(-70.0 to false, -40.0 to true, 40.0 to true, 70.0 to false).forEach { (cents, sure) ->
            val check = StagedMic(string = -1).also { it.pluck(400.0, cents) }.check
            assertEquals(1, check.active, "$cents cents")
            assertTrue(check.phase == MicCheckPhase.FLAT || check.phase == MicCheckPhase.SHARP)
            assertEquals(sure, check.sure, "$cents cents")
        }

    @Test
    fun `turn words take the doubt of the reading into account`() {
        val doubtful = StagedMic.clear(G3 * 2.0.pow(-45.0 / 1200)).copy(soft = 0.065)
        mic.play(500.0) { t -> Sound(doubtful.hz, LOUD * exp(-t / 500), listOf(doubtful)) }
        assertEquals(MicCheckPhase.FLAT, check.phase)
        assertFalse(check.sure)
    }

    @Test
    fun `a clear note of no string is not judged`() {
        mic.pluck(1000.0, cents = 200.0)
        assertNoString()
        assertEquals(MicHint.TAP_STRING, check.hint)
    }

    @Test
    fun `the string of a note is the nearest one, or none`() =
        property(runs = 500) { random ->
            val targets =
                ALL_INSTRUMENTS
                    .flatMap { it.tunings }
                    .random(random)
                    .notes
                    .map { it.frequency.toDouble() }
            val hz = random.between(100.0, 700.0)
            val mic = StagedMic(targets, string = -1)

            fun distance(index: Int) = abs(1200 * log2(hz / targets[index]))
            val nearest = targets.indices.minOf(::distance)
            mic.onTick = {
                if (mic.check.active >= 0) assertEquals(nearest, distance(mic.check.active), 1e-9)
                if (mic.check.phase in WORDS && mic.check.sure) assertTrue(nearest < 51, "a word $nearest cents away")
                if (mic.check.phase in ANSWERS) assertTrue(nearest < 101, "an answer $nearest cents away")
            }
            mic.pluckHz(hz, 1000.0)
            assertEquals(nearest <= 100, mic.check.active >= 0, "$nearest cents away")
            assertEquals(if (nearest <= 10) 1 else 0, mic.check.done.size, "$nearest cents away")
        }

    @Test
    fun `turning the peg past the middle keeps the string, without a word once it is far`() {
        mic.pluck(300.0, fadePerSecond = 1.0)
        mic.ring(1800.0, by = 260.0)
        assertEquals(1, check.active)
        assertFalse(check.phase in ANSWERS)
        assertFalse(check.sure)
        assertEquals(MicHint.TAP_STRING, check.hint)
    }

    @Test
    fun `a heard string leaves the screen after a while but stays done`() {
        mic.pluck(800.0)
        assertEquals(MicCheckPhase.IN_TUNE, check.phase)
        mic.room(MicCheck.FOLLOW_MS - 400)
        assertEquals(1, check.active)
        mic.room(500.0)
        assertEquals(MicCheckPhase.IDLE, check.phase)
        assertEquals(-1, check.active)
        assertEquals(setOf(1), check.done)
    }

    @Test
    fun `sliding sounds like speech pick no string`() {
        repeat(5) {
            var step = 0
            mic.play(400.0) { t -> StagedMic.string(G3 * 2.0.pow((if (step++ % 2 == 0) -60 else 60) / 1200.0), LOUD * exp(-t / 500)) }
            mic.room(300.0)
        }
        assertNoString()
    }

    @Test
    fun `a short sound picks no string`() {
        mic.pluck(3 * StagedMic.READING_MS, fadePerSecond = 6.0)
        mic.room(500.0)
        assertNoString()
    }

    @Test
    fun `a reading open to doubt picks no string`() {
        val rough = StagedMic.clear(G3).copy(depth = 0.08)
        mic.play(1000.0) { t -> Sound(G3, LOUD * exp(-t / 500), listOf(rough)) }
        assertNoString()
    }

    @Test
    fun `the last ring of an earlier string does not take the screen back`() {
        mic.pluck(300.0, string = 1)
        mic.pluck(300.0, string = 2)
        assertEquals(2, check.active)
        val faded = mic.level
        // The plucked string is gone; the earlier one was never plucked again.
        mic.play(400.0) { t -> StagedMic.string(G3, faded * 0.9 * exp(-t / 500)) }
        assertEquals(2, check.active)
    }

    @Test
    fun `a tone that does not fade picks a string but is never in tune`() {
        assertEquals(0, mic.play(3000.0) { StagedMic.string(G3, 0.05) })
        assertTrue(mic.phases.none { it in ANSWERS }, "${mic.phases}")
        assertTrue(check.done.isEmpty())
    }
}
