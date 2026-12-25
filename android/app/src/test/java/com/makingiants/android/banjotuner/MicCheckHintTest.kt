package com.makingiants.android.banjotuner

import com.makingiants.android.banjotuner.StagedMic.Companion.ANSWERS
import com.makingiants.android.banjotuner.StagedMic.Companion.B3
import com.makingiants.android.banjotuner.StagedMic.Companion.G3
import com.makingiants.android.banjotuner.StagedMic.Companion.LOUD
import com.makingiants.android.banjotuner.StagedMic.Companion.ROOM
import org.junit.Ignore
import org.junit.Test
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The reason on screen when there is no answer: each one when it is true, and not in the near case. */
class MicCheckHintTest {
    private val mic = StagedMic()
    private val check = mic.check

    private fun assertOnly(
        hint: MicHint,
        mic: StagedMic = this.mic,
    ) = assertEquals(setOf(MicHint.NONE, hint), mic.hints.toSet() + MicHint.NONE)

    private fun assertNoHint(mic: StagedMic = this.mic) = assertEquals(setOf(MicHint.NONE), mic.hints.toSet())

    /** Listening opens while a string is already ringing. */
    private fun ringing(fadePerSecond: Double) =
        MicCheck().let { check ->
            check.retarget(listOf(G3), 0, 0.0)
            check.turnOn(0.0)
            var hint = MicHint.NONE
            for (step in 1..60) {
                val now = step * 16.0
                check.hear(StagedMic.string(G3 * 0.99, LOUD * exp(-fadePerSecond * now / 1000)), now, now)
                check.tick(now)
                assertFalse(check.phase in ANSWERS)
                if (check.hint != MicHint.NONE) hint = check.hint
            }
            hint
        }

    @Test
    fun `a quiet room needs no hint`() {
        mic.room(20_000.0)
        assertNoHint()
        assertEquals(setOf(MicCheckPhase.WAITING), mic.phases.toSet())
    }

    @Test
    fun `a string that rang already when listening opened is asked for again`() =
        assertEquals(MicHint.PLUCK_AGAIN, ringing(fadePerSecond = 2.0))

    @Test
    fun `a tone that sounded already and does not fade is not asked for again`() = assertEquals(MicHint.NONE, ringing(fadePerSecond = 0.0))

    @Test
    fun `a hold that ends too soon is asked for again`() {
        mic.pluck(400.0)
        assertEquals(MicHint.NONE, check.hint)
        mic.room(500.0)
        assertOnly(MicHint.PLUCK_AGAIN)
        assertEquals(MicHint.PLUCK_AGAIN, check.hint)
        mic.room(MicCheck.KEEP_HOLD_MS)
        assertEquals(MicHint.NONE, check.hint)
    }

    @Test
    fun `a pluck that ends before it can be judged is asked for again`() {
        mic.pluck(110.0, cents = -40.0)
        mic.room(700.0)
        assertTrue(mic.phases.none { it in ANSWERS }, "${mic.phases}")
        assertOnly(MicHint.PLUCK_AGAIN)
    }

    @Test
    fun `a pluck that got its word is not asked for again`() {
        mic.pluck(500.0, cents = -40.0)
        mic.room(3000.0)
        assertNoHint()
    }

    @Test
    fun `a confirmed string is not asked for again`() {
        mic.pluck(1500.0)
        mic.room(3000.0)
        assertNoHint()
    }

    @Test
    fun `a loud pluck without a pitch is asked for again`() {
        mic.play(500.0) { t -> Sound(0.0, LOUD * exp(-t / 500)) }
        assertOnly(MicHint.PLUCK_AGAIN)
        mic.room(MicCheck.HINT_MS)
        assertEquals(MicHint.NONE, check.hint)
    }

    @Test
    fun `a knock is not asked for again`() {
        mic.play(200.0) { t -> Sound(0.0, LOUD * exp(-t / 100)) }
        mic.room(1000.0)
        assertNoHint()
    }

    /** Plucks the string [cents] off while B3 rings on, [other] times as loud as the string. */
    private fun pluckOver(
        other: Double,
        cents: Double = -30.0,
        tapped: Boolean = true,
        ms: Double = 1400.0,
    ) {
        mic.pluckHz(B3, 300.0, level = other * LOUD, fadePerSecond = 0.5)
        if (tapped) mic.tap(1)
        mic.forget()
        val ringing = mic.level
        mic.play(ms) { t ->
            val string = LOUD * exp(-t / 500)
            val level = hypot(string, ringing)
            val share = string * string / (level * level)
            val pitch = Pitch(G3 * 2.0.pow(cents / 1200), depth = 0.02, own = 0.5 * share, sharpness = 4.0, soft = 0.001)
            Sound(pitch.hz, level, listOf(pitch))
        }
    }

    @Test
    fun `another string that rings on as loud has to rest`() {
        pluckOver(other = 1.0)
        assertTrue(mic.phases.none { it in ANSWERS }, "${mic.phases}")
        assertOnly(MicHint.REST_OTHERS)
    }

    @Test
    fun `another string that pulls the reading has to rest, and the screen says so while they ring`() {
        pluckOver(other = 0.3, cents = -12.0, ms = 900.0)
        assertTrue(mic.phases.none { it in ANSWERS }, "${mic.phases}")
        assertEquals(MicHint.REST_OTHERS, check.hint)
    }

    @Ignore("core: the last reading of the other string answers for the new pluck, so its missing answer gets no reason")
    @Test
    fun `another string that was just said to be far has to rest too`() {
        pluckOver(other = 1.0, tapped = false)
        assertTrue(MicHint.REST_OTHERS in mic.hints, "${mic.hints}")
    }

    @Test
    fun `another string that only rings along quietly does not matter`() {
        pluckOver(other = 0.05)
        assertEquals(MicCheckPhase.FLAT, check.phase)
        assertNoHint()
    }

    /** A string too quiet to be told from the room, but with a rough pitch. */
    private fun faintPluck(cents: Double = 0.0) {
        val rough = Pitch(G3 * 2.0.pow(cents / 1200), depth = 0.2, own = 0.3, sharpness = 4.0, soft = 0.2)
        mic.play(250.0) { t -> Sound(0.0, 2 * ROOM * exp(-t / 800), listOf(rough)) }
        mic.room(1000.0)
    }

    @Test
    fun `two plucks too quiet to read ask to come closer`() {
        faintPluck()
        assertNoHint()
        faintPluck()
        assertOnly(MicHint.COME_CLOSER)
    }

    @Test
    fun `two quiet plucks long apart do not`() {
        faintPluck()
        mic.room(6000.0)
        faintPluck()
        assertNoHint()
    }

    @Test
    fun `quiet sounds far from the string do not ask to come closer`() {
        repeat(4) { faintPluck(cents = 800.0) }
        assertNoHint()
    }

    @Test
    fun `quiet steps in the room do not ask to come closer`() {
        repeat(4) {
            mic.play(250.0) { Sound(0.0, 2 * ROOM) }
            mic.room(1000.0)
        }
        assertNoHint()
    }

    @Test
    fun `a clear note of no string asks to tap one`() {
        val open = StagedMic(string = -1)
        open.pluck(800.0, cents = 200.0)
        assertEquals(MicCheckPhase.IDLE, open.check.phase)
        assertOnly(MicHint.TAP_STRING, open)
    }

    @Test
    fun `a direction for a string that is not certain comes with tap your string`() {
        val open = StagedMic(string = -1)
        open.pluck(500.0, cents = -70.0)
        assertEquals(MicCheckPhase.FLAT, open.check.phase)
        assertEquals(MicHint.TAP_STRING, open.check.hint)
    }

    @Test
    fun `a note near its string needs no tap`() {
        val open = StagedMic(string = -1)
        open.pluck(500.0, cents = -40.0)
        assertEquals(MicCheckPhase.FLAT, open.check.phase)
        assertNoHint(open)
    }

    @Test
    fun `with a string tapped nobody is asked to tap one`() {
        listOf(-300.0, -70.0, 70.0, 200.0).forEach {
            mic.pluck(800.0, it)
            mic.room(300.0)
        }
        assertFalse(MicHint.TAP_STRING in mic.hints)
    }

    @Ignore("core: advice kept through a moment of doubt asks to tap a string that is tapped already")
    @Test
    fun `with a string tapped nobody is asked to tap one, also in a moment of doubt`() {
        mic.pluck(400.0, cents = -40.0)
        assertEquals(MicCheckPhase.FLAT, check.phase)
        val loud = mic.level
        val flat = G3 * 2.0.pow(-40.0 / 1200)
        // A noise that does not end: the reading can now be 80 cents off.
        mic.play(400.0) { t ->
            Sound(flat, loud * exp(-t / 500), listOf(StagedMic.clear(flat).copy(depth = 0.09, own = 0.3, soft = 0.4)))
        }
        assertFalse(MicHint.TAP_STRING in mic.hints, "${mic.hints}")
    }

    @Test
    fun `no readings say that no sound arrives`() {
        mic.nothing(MicCheck.DEAF_MS + 100)
        assertEquals(MicCheckPhase.UNAVAILABLE, check.phase)
        assertEquals(MicHint.NO_SOUND, check.hint)
    }

    @Test
    fun `a short stall is no dead microphone`() {
        mic.nothing(MicCheck.DEAF_MS - 200)
        mic.room(1000.0)
        assertNoHint()
        assertFalse(MicCheckPhase.UNAVAILABLE in mic.phases)
    }

    @Test
    fun `a microphone the phone holds back is silenced at once, also while readings arrive`() {
        check.setMicOff(true)
        mic.play(500.0) { Sound(0.0, 0.0) }
        assertEquals(MicCheckPhase.UNAVAILABLE, check.phase)
        assertEquals(MicHint.SILENCED, check.hint)
        check.setMicOff(false)
        mic.room(100.0)
        assertEquals(MicCheckPhase.WAITING, check.phase)
        assertEquals(MicHint.NONE, check.hint)
    }

    @Test
    fun `exact silence for two seconds says silenced, and changes nothing else`() {
        mic.play(MicCheck.SILENT_MS - 100) { Sound(0.0, 0.0) }
        assertNoHint()
        mic.play(300.0) { Sound(0.0, 0.0) }
        assertEquals(MicHint.SILENCED, check.hint)
        assertEquals(MicCheckPhase.WAITING, check.phase)
        mic.room(100.0)
        mic.pluck(400.0, cents = -40.0)
        assertEquals(MicHint.NONE, check.hint)
        assertEquals(MicCheckPhase.FLAT, check.phase)
    }

    @Test
    fun `a very quiet room is not silenced`() {
        mic.play(10_000.0) { Sound(0.0, 1e-5) }
        assertNoHint()
    }

    @Test
    fun `readings with gaps say that the phone is too slow`() {
        repeat(3) {
            mic.nothing(150.0)
            mic.room(200.0)
        }
        assertOnly(MicHint.TOO_SLOW)
        mic.room(3000.0)
        assertEquals(MicHint.NONE, check.hint)
    }

    @Test
    fun `two gaps, or three over a long time, are not too slow`() {
        repeat(5) {
            mic.nothing(150.0)
            mic.room(1500.0)
        }
        assertNoHint()
    }

    @Test
    fun `off and denied have no hint`() {
        mic.pluck(300.0)
        mic.room(500.0)
        assertEquals(MicHint.PLUCK_AGAIN, check.hint)
        check.deny()
        mic.room(100.0)
        assertEquals(MicHint.NONE, check.hint)
        check.turnOff()
        assertEquals(MicHint.NONE, check.hint)
    }
}
