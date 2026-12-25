package com.makingiants.android.banjotuner

import com.makingiants.android.banjotuner.StagedMic.Companion.ANSWERS
import com.makingiants.android.banjotuner.StagedMic.Companion.B3
import com.makingiants.android.banjotuner.StagedMic.Companion.D3
import com.makingiants.android.banjotuner.StagedMic.Companion.D4
import com.makingiants.android.banjotuner.StagedMic.Companion.G3
import com.makingiants.android.banjotuner.StagedMic.Companion.LOUD
import com.makingiants.android.banjotuner.StagedMic.Companion.READING_MS
import com.makingiants.android.banjotuner.StagedMic.Companion.WORDS
import org.junit.Ignore
import org.junit.Test
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What has to be true before the check says anything about a tapped string. */
class MicCheckAdviceTest {
    private val mic = StagedMic()
    private val check = mic.check

    private fun hz(cents: Double) = G3 * 2.0.pow(cents / 1200)

    private fun assertNoAnswer() = assertTrue(mic.phases.none { it in ANSWERS }, "${mic.phases}")

    @Test
    fun `a note more than 100 cents away is far, on either side, and gets no word`() =
        listOf(-1500.0, -700.0, -300.0, -110.0, 110.0, 300.0, 700.0, 1500.0).forEach { cents ->
            val mic = StagedMic()
            mic.pluck(1000.0, cents)
            assertEquals(MicCheckPhase.FAR, mic.check.phase, "$cents cents")
            assertTrue(mic.phases.none { it in ANSWERS }, "$cents cents: ${mic.phases}")
            assertTrue(mic.check.done.isEmpty())
            assertFalse(mic.check.sure)
        }

    @Test
    fun `another string of the tuning never gets a word or a mark, however far it is off`() {
        var far = 0
        property(runs = 600) { random ->
            val targets =
                ALL_INSTRUMENTS
                    .flatMap { it.tunings }
                    .random(random)
                    .notes
                    .map { it.frequency.toDouble() }
            val tapped = random.nextInt(targets.size)
            val plucked = random.nextInt(targets.size)
            val hz = targets[plucked] * 2.0.pow(random.between(-300.0, 300.0) / 1200)
            val cents = 1200 * kotlin.math.log2(hz / targets[tapped])
            if (kotlin.math.abs(cents) < 103) return@property
            val mic = StagedMic(targets, string = tapped)
            mic.pluckHz(hz, 1000.0, level = random.between(0.01, 0.3), fadePerSecond = random.between(1.0, 4.0))
            assertTrue(mic.phases.none { it in ANSWERS }, "$cents cents: ${mic.phases}")
            assertTrue(mic.check.done.isEmpty())
            if (MicCheckPhase.FAR in mic.phases) far++
        }
        assertTrue(far > 300, "only $far were said to be far")
    }

    @Test
    fun `one, two or three readings of a pluck are no advice`() {
        mic.pluck(4 * READING_MS, cents = -40.0, fadePerSecond = 6.0)
        mic.room(500.0)
        assertNoAnswer()
    }

    @Test
    fun `one contrary reading never flips the direction`() =
        listOf(-40.0, 40.0).forEach { cents ->
            mic.pluck(300.0, cents)
            assertTrue(check.phase in WORDS)
            mic.forget()
            check.hear(StagedMic.string(hz(-cents), mic.level), mic.now, mic.now)
            mic.ring(300.0)
            val opposite =
                if (cents < 0) {
                    setOf(MicCheckPhase.SHARP, MicCheckPhase.CLOSE_SHARP)
                } else {
                    setOf(MicCheckPhase.FLAT, MicCheckPhase.CLOSE_FLAT)
                }
            assertTrue(mic.phases.none { it in opposite }, "$cents cents: ${mic.phases}")
            assertTrue(check.phase in WORDS)
            mic.room(300.0)
        }

    @Test
    fun `tighten turns into loosen only after readings that agree for 60 ms`() {
        mic.pluck(400.0, cents = -40.0)
        var now = mic.now
        val phases =
            (1..6).map {
                now += READING_MS
                check.hear(StagedMic.string(hz(40.0), mic.level * 0.98.pow(it)), now, now)
                check.tick(now)
                check.phase
            }
        assertTrue(phases.take(3).none { it in ANSWERS - MicCheckPhase.HOLD }, "$phases")
        assertEquals(MicCheckPhase.SHARP, phases.last())
    }

    @Test
    fun `a string turned past its note never keeps tighten`() {
        mic.pluck(400.0, cents = -40.0)
        assertEquals(MicCheckPhase.FLAT, check.phase)
        check.hear(StagedMic.string(hz(20.0), mic.level * 0.98), mic.now, mic.now)
        check.tick(mic.now)
        assertFalse(check.phase == MicCheckPhase.FLAT || check.phase == MicCheckPhase.CLOSE_FLAT, "${check.phase}")
    }

    @Test
    fun `one wild reading is ignored`() {
        mic.pluck(400.0)
        check.hear(StagedMic.string(2 * G3, mic.level), mic.now, mic.now)
        mic.ring(48.0)
        assertEquals(MicCheckPhase.HOLD, check.phase)
    }

    @Test
    fun `a tone that does not fade never gets an answer`() =
        listOf(-40.0, 0.0, 40.0, 300.0).forEach { cents ->
            // The tone of the app is off: this is a hum, a whistle or another tuner.
            val mic = StagedMic(headphones = false)
            mic.room(MicCheck.TONE_MS + 100)
            mic.forget()
            mic.play(MicCheck.LISTEN_MS - 300) { StagedMic.string(hz(cents), 0.05) }
            assertTrue(mic.phases.none { it in ANSWERS + MicCheckPhase.FAR }, "$cents cents: ${mic.phases}")
            assertTrue(mic.check.done.isEmpty())
        }

    @Test
    fun `a held tone is no string either when it ends`() {
        mic.play(2500.0) { t -> StagedMic.string(hz(-40.0), 0.05 * exp(-maxOf(0.0, t - 1200) / 500)) }
        assertNoAnswer()
    }

    @Test
    fun `a hum that swings with the noise of the room gets no answer`() {
        mic.play(3000.0) { Sound(0.0, 0.02) }
        mic.play(2000.0) { t -> StagedMic.string(hz(-40.0), 0.06 * (1 + 0.09 * sin(t / 32))) }
        assertNoAnswer()
    }

    @Test
    fun `a string whose level shivers still gets its answer`() {
        var step = 0
        mic.play(300.0) { t -> StagedMic.string(hz(-40.0), LOUD * exp(-t / 500)) }
        mic.forget()
        mic.play(500.0) { t -> StagedMic.string(hz(-40.0), 0.055 * exp(-t / 500) * (if (step++ % 3 == 0) 1.12 else 1.0)) }
        assertEquals(setOf(MicCheckPhase.FLAT), mic.phases.toSet())
    }

    @Test
    fun `a sound that swells long after a knock is no string`() {
        mic.play(400.0) { t -> Sound(0.0, maxOf(StagedMic.ROOM, LOUD * exp(-t / 60))) }
        mic.room(900.0)
        mic.play(2500.0) { t -> StagedMic.string(hz(-40.0), 0.001 * exp(if (t < 1200) t / 300 else (4 - (t - 1200) / 500))) }
        assertNoAnswer()
    }

    @Test
    fun `under the hum of the microphone itself nothing is a string`() {
        mic.play(1500.0) { Sound(0.0, 0.00001) }
        mic.pluck(800.0, cents = -40.0, level = 0.00025)
        assertNoAnswer()
    }

    @Test
    fun `a tone that swells gets no answer`() {
        mic.play(2000.0) { t -> StagedMic.string(hz(-40.0), 0.002 + 0.00003 * t) }
        assertNoAnswer()
    }

    @Test
    fun `advice ends when the string stops fading`() {
        mic.pluck(400.0, cents = -40.0)
        assertEquals(MicCheckPhase.FLAT, check.phase)
        val rest = mic.level
        mic.play(900.0) { StagedMic.string(hz(-40.0), rest) }
        assertEquals(MicCheckPhase.WAITING, check.phase)
    }

    @Test
    fun `a knock with a pitch is not a string`() {
        repeat(5) {
            mic.play(200.0) { t -> StagedMic.string(hz(-40.0), 0.8 * exp(-t / 30)) }
            mic.room(500.0)
        }
        assertNoAnswer()
    }

    @Test
    fun `a voice that slides gets no answer`() {
        repeat(4) {
            mic.play(500.0) { t -> StagedMic.string(hz(-60 + 0.6 * t), LOUD * exp(-t / 500)) }
            mic.room(300.0)
        }
        assertNoAnswer()
    }

    @Test
    fun `a pluck that starts sharp and settles in tune never says loosen`() {
        val glide = { t: Double -> StagedMic.string(hz(25 * exp(-t / 100)), LOUD * exp(-t / 500)) }
        assertEquals(1, mic.play(1400.0, glide))
        assertTrue(mic.phases.none { it in WORDS }, "${mic.phases}")
    }

    @Test
    fun `a hold that is too short for one pluck adds up over the next`() {
        repeat(4) {
            if (check.done.isEmpty()) {
                mic.pluck(400.0)
                mic.room(1000.0)
            }
        }
        assertEquals(setOf(1), check.done)
        assertEquals(MicCheckPhase.IN_TUNE, check.phase)
    }

    @Test
    fun `one short pluck alone is not enough`() {
        assertEquals(0, mic.pluck(400.0))
        assertEquals(0, mic.room(1000.0))
        assertTrue(check.done.isEmpty())
    }

    @Test
    fun `a hold is forgotten after three seconds of silence`() {
        repeat(5) {
            mic.pluck(400.0)
            mic.room(MicCheck.KEEP_HOLD_MS + 300)
        }
        assertTrue(check.done.isEmpty())
    }

    @Test
    fun `a hold is lost when the string is heard off its note`() {
        repeat(5) {
            mic.pluck(400.0)
            mic.room(300.0)
            mic.pluck(400.0, cents = -20.0)
            mic.room(300.0)
        }
        assertTrue(check.done.isEmpty())
        assertFalse(MicCheckPhase.IN_TUNE in mic.phases)
    }

    @Test
    fun `a string that rests outside the note is never confirmed, however often it is plucked`() =
        listOf(-20.0, -14.0, 14.0, 20.0).forEach { rest ->
            val mic = StagedMic()
            repeat(8) {
                mic.play(900.0) { t -> StagedMic.string(hz(rest + 25 * exp(-t / 80)), LOUD * exp(-t / 400)) }
                mic.room(400.0)
            }
            assertFalse(MicCheckPhase.IN_TUNE in mic.phases, "$rest cents")
            assertTrue(mic.check.done.isEmpty())
        }

    @Test
    fun `readings that do not come do not count as time in tune`() {
        mic.pluck(350.0)
        assertEquals(MicCheckPhase.HOLD, check.phase)
        val confirmed = mic.nothing(900.0)
        assertEquals(0, confirmed)
        check.hear(StagedMic.string(G3, mic.level), mic.now, mic.now)
        assertFalse(check.tick(mic.now + 1000))
        assertTrue(check.done.isEmpty())
    }

    @Test
    fun `a screen that froze while the string rang does not confirm it`() {
        mic.pluck(250.0)
        assertEquals(MicCheckPhase.HOLD, check.phase)
        var now = mic.now
        repeat(26) {
            now += READING_MS
            check.hear(StagedMic.string(G3, mic.level * 0.96.pow(it + 1)), now, now)
        }
        assertFalse(check.tick(now))
        assertTrue(check.done.isEmpty())
    }

    @Test
    fun `time in tune of one string does not count for the next`() {
        mic.pluck(450.0)
        assertEquals(MicCheckPhase.HOLD, check.phase)
        mic.tap(2)
        mic.room(300.0)
        assertEquals(0, mic.pluck(450.0, string = 2))
        assertEquals(MicCheckPhase.HOLD, check.phase)
    }

    @Test
    fun `a string that began while no readings came is asked for again`() {
        mic.nothing(200.0)
        mic.forget()
        mic.play(1000.0) { t -> StagedMic.string(hz(-40.0), LOUD * exp(-t / 500)) }
        assertNoAnswer()
        assertTrue(MicHint.PLUCK_AGAIN in mic.hints)
    }

    @Test
    fun `what sounds after a stall may be another string`() {
        mic.pluck(300.0, cents = -40.0)
        mic.nothing(300.0)
        mic.forget()
        mic.ring(1000.0, by = 1.0)
        assertNoAnswer()
    }

    @Test
    fun `a lost reading now and then changes nothing`() {
        var step = 0
        mic.pluck(300.0, cents = -40.0)
        mic.forget()
        mic.play(500.0) { t -> if (step++ % 3 == 1) null else StagedMic.string(hz(-40.0), mic.level * exp(-t / 500)) }
        assertEquals(setOf(MicCheckPhase.FLAT), mic.phases.toSet())
    }

    @Test
    fun `readings that arrive out of order are left out`() {
        mic.pluck(400.0, cents = -40.0)
        repeat(8) { check.hear(StagedMic.string(G3, mic.level), at = mic.now - 60 + it, now = mic.now) }
        check.tick(mic.now + 1)
        assertEquals(MicCheckPhase.FLAT, check.phase)
        assertEquals(hz(-40.0), check.hz, 0.01)
    }

    @Test
    fun `after a tap advice needs a new pluck`() {
        mic.pluck(400.0, cents = -40.0)
        assertEquals(MicCheckPhase.FLAT, check.phase)
        mic.tap(1)
        mic.forget()
        mic.ring(1500.0)
        assertNoAnswer()
        mic.pluck(400.0, cents = -40.0)
        assertEquals(MicCheckPhase.FLAT, check.phase)
    }

    @Test
    fun `after a new tuning advice needs a new pluck`() {
        mic.pluck(300.0)
        check.retarget(listOf(D3, hz(-20.0), B3, D4), selected = 1, now = mic.now)
        mic.forget()
        mic.ring(1500.0)
        assertNoAnswer()
        mic.pluckHz(G3, 400.0)
        assertEquals(MicCheckPhase.CLOSE_SHARP, check.phase)
    }

    @Test
    fun `after the headphones change advice needs a new pluck`() {
        val mic = StagedMic(headphones = false)
        mic.room(MicCheck.TONE_MS + 100)
        mic.pluck(300.0, cents = -40.0)
        assertEquals(MicCheckPhase.FLAT, mic.check.phase)
        mic.check.setHeadphones(true, mic.now)
        mic.forget()
        mic.ring(1000.0)
        assertTrue(mic.phases.none { it in ANSWERS }, "${mic.phases}")
    }

    @Test
    fun `a string that rings on is not judged when another one is plucked`() {
        mic.pluck(300.0, cents = -40.0)
        mic.tap(1)
        mic.forget()
        val ringing = mic.level
        mic.play(1000.0) { t ->
            val loud = LOUD * exp(-t / 500)
            val quiet = ringing * exp(-t / 500)
            // The low string still explains its share of the frame, no more than before.
            val own = 0.5 * quiet * quiet / (loud * loud)
            Sound(hz(-40.0), loud, listOf(StagedMic.clear(D4), StagedMic.clear(hz(-40.0)).copy(own = own)))
        }
        assertNoAnswer()
    }

    @Test
    fun `a string that rings on quietly is not judged by the pluck of another one`() {
        mic.pluck(300.0, cents = -40.0, level = 0.04)
        mic.tap(1)
        mic.forget()
        val quiet = StagedMic.clear(hz(-40.0)).copy(own = 0.02)
        mic.play(1000.0) { t -> Sound(D4, LOUD * exp(-t / 500), listOf(StagedMic.clear(D4), quiet)) }
        assertNoAnswer()
        assertTrue(MicCheckPhase.FAR in mic.phases)
    }

    @Test
    fun `a knock does not make a ringing string the plucked one`() {
        mic.pluckHz(D4, 300.0, level = 0.04)
        mic.tap(1)
        mic.forget()
        mic.play(600.0) { t -> Sound(D4, LOUD * exp(-t / 500), listOf(StagedMic.clear(D4).copy(own = 0.02))) }
        assertEquals(setOf(MicCheckPhase.WAITING), mic.phases.toSet())
    }

    @Test
    fun `a pitch that nothing sounds alone is no string`() =
        // Two strings a fifth apart repeat together an octave below the lower one. In a noisy room a part of
        // the noise is left there too, but less than there is noise.
        listOf(0.001 to 0.0, 0.004 to 0.002, 0.02 to 0.04).forEach { (own, depth) ->
            val mic = StagedMic()
            val shared = StagedMic.clear(G3).copy(own = own, depth = depth)
            mic.play(1000.0) { t -> Sound(G3, LOUD * exp(-t / 500), listOf(shared)) }
            assertTrue(mic.phases.none { it in ANSWERS }, "own $own of $depth: ${mic.phases}")
        }

    @Test
    fun `the overtone of a lower string is not judged as the tapped one`() {
        // The string an octave below repeats far better than its overtone does.
        val overtone = StagedMic.clear(hz(-40.0)).copy(depth = 0.05, own = 0.3)
        val lower = StagedMic.clear(hz(-40.0) / 2)
        mic.play(1000.0) { t -> Sound(lower.hz, LOUD * exp(-t / 500), listOf(overtone, lower)) }
        assertNoAnswer()
    }

    @Test
    fun `a far note that may be two is not said to be far`() {
        val mic = StagedMic(string = 3)
        val upper = StagedMic.clear(G3)
        val lower = StagedMic.clear(G3 / 2)
        mic.play(1000.0) { t -> Sound(lower.hz, LOUD * exp(-t / 500), listOf(upper, lower)) }
        assertEquals(setOf(MicCheckPhase.WAITING), mic.phases.toSet())
    }

    @Test
    fun `a string far off is said to be far in a noisier room too, but not a sound beyond its reach`() {
        fun phase(cents: Double) =
            StagedMic().run {
                val rough = StagedMic.clear(hz(cents)).copy(depth = 0.08, own = 0.3)
                play(1000.0) { t -> Sound(rough.hz, LOUD * exp(-t / 500), listOf(rough)) }
                check.phase
            }
        assertEquals(MicCheckPhase.FAR, phase(400.0))
        assertEquals(MicCheckPhase.WAITING, phase(900.0))
    }

    @Test
    fun `the high string is not read as the low one an octave below`() {
        // A period of the high D is half of one of the low D: it repeats there too, with a little noise left.
        listOf(0.0001 to 0.004, 0.03 to 0.02).forEach { (own, depth) ->
            val mic = StagedMic(string = 0)
            val high = StagedMic.clear(D4).copy(depth = depth)
            val low = StagedMic.clear(D4 / 2).copy(own = own, depth = depth)
            mic.play(1000.0) { t -> Sound(D4, LOUD * exp(-t / 500), listOf(high, low)) }
            assertTrue(mic.phases.none { it in ANSWERS }, "own $own of $depth: ${mic.phases}")
            assertEquals(MicCheckPhase.FAR, mic.check.phase)
        }
    }

    @Test
    fun `an unclear reading is no advice`() {
        val rough = Pitch(hz(-40.0), depth = 0.2, own = 0.5, sharpness = 4.0, soft = 0.1)
        mic.play(1000.0) { t -> Sound(hz(-40.0), LOUD * exp(-t / 500), listOf(rough)) }
        assertNoAnswer()
    }

    @Test
    fun `words need more distance from the note than the reading can be off`() {
        // 800 cents times the share that is not the note, over how sharply the overtones pin it: 20 cents.
        val doubtful = { cents: Double -> StagedMic.clear(hz(cents)).copy(soft = 0.115, sharpness = 4.0) }

        fun play(cents: Double) =
            StagedMic().run {
                play(600.0) { t -> Sound(hz(cents), LOUD * exp(-t / 500), listOf(doubtful(cents))) }
                phases
            }
        assertTrue(play(-22.0).none { it in ANSWERS })
        assertTrue(play(0.0).none { it in ANSWERS })
        assertTrue(play(22.0).none { it in ANSWERS })
        assertTrue(MicCheckPhase.FLAT in play(-60.0))
        assertTrue(MicCheckPhase.SHARP in play(60.0))
    }

    @Test
    fun `a word stays through a moment of doubt, and not longer`() {
        mic.pluck(400.0, cents = -40.0)
        mic.forget()
        val loud = mic.level
        val doubtful = StagedMic.clear(hz(-40.0)).copy(soft = 0.3)
        mic.play(130.0) { t -> Sound(doubtful.hz, loud * exp(-t / 500), listOf(doubtful)) }
        assertEquals(setOf(MicCheckPhase.FLAT), mic.phases.toSet())
        mic.play(400.0) { t -> Sound(doubtful.hz, loud * 0.75 * exp(-t / 500), listOf(doubtful)) }
        assertEquals(MicCheckPhase.WAITING, check.phase)
    }

    @Ignore("core: the remembered room level grows while a player keeps plucking, until the plucks are not loud over it")
    @Test
    fun `a player who plucks again and again gets an answer for every pluck`() =
        repeat(20) {
            mic.forget()
            mic.pluck(1500.0, cents = -40.0, fadePerSecond = 1.0)
            assertTrue(MicCheckPhase.FLAT in mic.phases, "pluck ${it + 1}: ${mic.phases}")
        }

    @Test
    fun `a slightly late reading still counts`() {
        repeat(60) {
            val now = mic.now + 16 * (it + 1)
            val sound = if (it < 8) Sound(0.0, StagedMic.ROOM) else StagedMic.string(hz(40.0), LOUD * 0.97.pow(it))
            check.hear(sound, at = now - 100, now = now)
            check.tick(now)
        }
        assertEquals(MicCheckPhase.SHARP, check.phase)
    }
}
