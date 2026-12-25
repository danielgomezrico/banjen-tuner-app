package com.makingiants.android.banjotuner

import com.makingiants.android.banjotuner.MicCheckPhase.CLOSE_FLAT
import com.makingiants.android.banjotuner.MicCheckPhase.CLOSE_SHARP
import com.makingiants.android.banjotuner.MicCheckPhase.FAR
import com.makingiants.android.banjotuner.MicCheckPhase.FLAT
import com.makingiants.android.banjotuner.MicCheckPhase.HOLD
import com.makingiants.android.banjotuner.MicCheckPhase.IN_TUNE
import com.makingiants.android.banjotuner.MicCheckPhase.SHARP
import com.makingiants.android.banjotuner.MicCheckPhase.WAITING
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.log2
import kotlin.random.Random

/**
 * Proof that a zero of [AcceptanceTest] means something: advisers that know the truth and lie about it in
 * exactly one way have to be caught, each in the right class and in no other, and one that never lies must not be.
 */
class AcceptanceOracleTest {
    /** Knows everything about the scene and says it, a tenth of a second late as an honest ear would be. */
    private class TruthTeller(
        private val case: AcceptanceCase,
    ) : Adviser {
        /** It does not listen. */
        override val frameSize = 1
        private val setup = case.setup
        private val mains =
            case.scene.voices
                .filter { it.main }
                .sortedBy { it.start }
        private var holdsSince: Double? = null
        private var confirmed: PluckedVoice? = null

        override fun toneSounds(
            on: Boolean,
            now: Double,
        ) = Unit

        override fun hear(
            frame: FloatArray,
            at: Double,
            now: Double,
        ) = Unit

        override fun tick(now: Double): Shown {
            val tau = (now - setup.inputLatencyMs) / 1000
            val voice = mains.lastOrNull { it.start + REACTION <= tau }
            val string = if (setup.selected >= 0) setup.selected else voice?.string ?: -1
            val target = setup.targets.getOrNull(string)
            if (voice == null || tau > voice.endsAt || target == null) {
                holdsSince = null
                return Shown(now, WAITING, hint = setup.expectHint.firstOrNull() ?: MicHint.NONE)
            }
            val cents = 1200 * log2(voice.trueHz(tau) / target)
            val phase = phaseOf(cents)
            if (phase != HOLD) holdsSince = null
            val since = holdsSince ?: now
            if (phase == HOLD) holdsSince = since
            val confirms = phase == HOLD && confirmed != voice && now - since >= MicCheck.HOLD_MS
            if (confirms) confirmed = voice
            val sure = setup.selected >= 0 || abs(cents) <= 50
            return Shown(now, if (phase == HOLD && confirmed == voice) IN_TUNE else phase, cents, sure, string, confirms)
        }

        private companion object {
            const val REACTION = 0.1

            fun phaseOf(cents: Double) =
                when {
                    abs(cents) > 100 -> FAR
                    cents < -25 -> FLAT
                    cents < -10 -> CLOSE_FLAT
                    cents <= 10 -> HOLD
                    cents <= 25 -> CLOSE_SHARP
                    else -> SHARP
                }
        }
    }

    /** Says what [truth] says, changed by [lie]. */
    private class Liar(
        private val truth: Adviser,
        private val lie: (Shown) -> Shown,
    ) : Adviser by truth {
        override fun tick(now: Double) = lie(truth.tick(now))
    }

    private fun judge(
        case: AcceptanceCase,
        adviser: Adviser,
    ): Verdict {
        val scene = case.scene
        val silence = FloatArray((scene.seconds * scene.sampleRate).toInt())
        val shown = AcceptanceRig.play(silence, scene.sampleRate, case.setup, adviser)
        return AcceptanceOracle(case.name, scene.voices, case.setup, scene.seconds, scene.noise).judge(shown)
    }

    private fun judge(
        family: String,
        lie: (Shown) -> Shown = { it },
    ): Verdict {
        val total = Verdict()
        for (i in 0 until SCENES) {
            val case = AcceptanceScenes.case(family, i, 1)
            total.add(judge(case, Liar(TruthTeller(case), lie)))
        }
        return total
    }

    /** One pluck of a D string (or of [string]) that many cents off, stopped after a second. */
    private fun pluck(
        cents: Double,
        selected: Int = 0,
        string: Int = 0,
        stopped: Double = 1.3,
    ): AcceptanceCase {
        val targets = BanjoSynth.tunings[0]
        val voice =
            BanjoSynth.voice(Random(1), BanjoSynth.shift(targets[string], cents), 0.3, string, level = 0.1, hard = 0.0, muteAt = stopped)
        return AcceptanceCase("pluck", SoundScene(44100, 3.0, listOf(voice)), RigSetup(targets, selected))
    }

    private fun lying(
        case: AcceptanceCase,
        lie: (Shown) -> Shown,
    ) = judge(case, Liar(TruthTeller(case), lie))

    private fun caught(
        fault: Fault,
        verdict: Verdict,
    ) {
        assertTrue("${fault.words} was not caught", verdict[fault] > 0)
        assertEquals("${fault.words} was taken for something else too: ${verdict.details}", emptyList<Fault>(), others(fault, verdict))
        assertTrue(verdict.details.first(), fault.words in verdict.details.first())
    }

    private fun others(
        fault: Fault,
        verdict: Verdict,
    ) = Fault.entries.filter { it != fault && verdict[it] > 0 }

    private fun advises(shown: Shown) = shown.phase in ADVICE

    @Test
    fun `whoever says the truth about any scene is never blamed and has answered everything`() {
        for (family in AcceptanceScenes.families.keys) {
            val verdict = judge(family)
            assertTrue("$family: ${verdict.details}", !verdict.faulty)
            assertEquals("$family heard", verdict.expected, verdict.heard)
            assertEquals("$family owed", verdict.owed, verdict.owedHeard)
            assertEquals("$family silent", 0, verdict.silent)
            assertEquals("$family far", verdict.farExpected, verdict.farShown)
            assertEquals("$family reasons", verdict.hintsOwed, verdict.hintsShown)
            assertEquals("$family confirmed", verdict.inTune, verdict.confirmed)
        }
    }

    @Test
    fun `the wrong direction is caught, also for a single tick`() {
        fun swapped(shown: Shown) =
            when (shown.phase) {
                FLAT, CLOSE_FLAT -> shown.copy(phase = SHARP, cents = -shown.cents)
                SHARP, CLOSE_SHARP -> shown.copy(phase = FLAT, cents = -shown.cents)
                else -> shown
            }
        caught(Fault.OPPOSITE, lying(pluck(-30.0), ::swapped))
        caught(Fault.OPPOSITE, lying(pluck(30.0), ::swapped))
        caught(Fault.OPPOSITE, judge("single", ::swapped))
        caught(Fault.OPPOSITE, judge("follow", ::swapped))
        val once = lying(pluck(-30.0)) { if (it.t in 895.0..910.0) swapped(it) else it }
        assertEquals(1, once[Fault.OPPOSITE])
        caught(Fault.OPPOSITE, once)
    }

    @Test
    fun `off is caught while the string is in tune`() {
        for (phase in listOf(CLOSE_SHARP, CLOSE_FLAT, FLAT, SHARP)) {
            caught(
                Fault.OFF_IN_TUNE,
                lying(pluck(0.0)) { if (it.phase == HOLD || it.phase == IN_TUNE) it.copy(phase = phase, confirms = false) else it },
            )
        }
    }

    @Test
    fun `right there is caught while the string is off`() {
        for (cents in listOf(-40.0, -14.0, 14.0, 40.0)) {
            caught(Fault.HOLD_OFF, lying(pluck(cents)) { if (advises(it)) it.copy(phase = HOLD, cents = 0.0) else it })
        }
    }

    @Test
    fun `advice in a room without a string is caught`() {
        for (phase in ADVICE) {
            caught(Fault.PHANTOM, judge("nostring") { it.copy(phase = phase, active = 0) })
            // Before the pluck, too.
            caught(Fault.PHANTOM, lying(pluck(0.0)) { if (it.t < 250) it.copy(phase = phase, active = 0) else it })
        }
    }

    @Test
    fun `advice that stays after the string stopped is caught`() {
        for (cents in listOf(-30.0, 0.0, 30.0, 300.0)) {
            var last: Shown? = null
            caught(
                Fault.STALE,
                lying(pluck(cents)) { shown ->
                    if (advises(shown)) last = shown
                    last?.takeIf { shown.phase == WAITING }?.copy(t = shown.t) ?: shown
                },
            )
        }
    }

    @Test
    fun `advice may stay for a moment after the string stopped, and no longer`() {
        fun staying(ms: Double): Verdict {
            var last: Shown? = null
            return lying(pluck(-30.0)) { shown ->
                if (advises(shown)) last = shown
                last?.takeIf { shown.phase == WAITING && shown.t - it.t < ms }?.copy(t = shown.t) ?: shown
            }
        }
        assertTrue(!staying(380.0).faulty)
        caught(Fault.STALE, staying(460.0))
    }

    @Test
    fun `the name of another string is caught when the app chose it`() {
        fun renamed(shown: Shown) = if (shown.active >= 0) shown.copy(active = (shown.active + 1) % 4, confirms = false) else shown
        for (cents in listOf(-30.0, 0.0, 30.0)) caught(Fault.WRONG_STRING, lying(pluck(cents, selected = -1), ::renamed))
        caught(Fault.WRONG_STRING, lying(pluck(-30.0, selected = -1)) { it.copy(active = -1) })
    }

    @Test
    fun `a word for the peg of the tapped string is caught while another one is played`() {
        caught(Fault.WRONG_STRING, lying(pluck(0.0, selected = 0, string = 1)) { if (it.phase == FAR) it.copy(phase = SHARP) else it })
        caught(Fault.WRONG_STRING, judge("otherstring") { if (it.phase == FAR) it.copy(phase = if (it.cents > 0) SHARP else FLAT) else it })
    }

    @Test
    fun `a word for the peg is caught while the string is far, even in the right direction`() {
        fun turning(shown: Shown) = if (shown.phase == FAR) shown.copy(phase = if (shown.cents > 0) SHARP else FLAT) else shown
        caught(Fault.TURN_FAR, judge("faroff", ::turning))
        // The lower or higher neighbour, too far off its own note to be known by it.
        caught(Fault.TURN_FAR, lying(pluck(60.0, selected = 1, string = 0), ::turning))
        caught(Fault.TURN_FAR, lying(pluck(-60.0, selected = 0, string = 1), ::turning))
        // With no string tapped, being sure of it takes more.
        caught(Fault.TURN_FAR, lying(pluck(-70.0, selected = -1)) { it.copy(sure = true) })
    }

    @Test
    fun `far is caught while the string is near, or on the other side`() {
        for (cents in listOf(-90.0, -30.0, 0.0, 30.0, 90.0)) {
            caught(
                Fault.FAR_NEAR,
                lying(pluck(cents)) { if (advises(it) || it.phase == IN_TUNE) it.copy(phase = FAR, confirms = false) else it },
            )
        }
        caught(Fault.FAR_NEAR, lying(pluck(300.0)) { it.copy(cents = -it.cents) })
    }

    @Test
    fun `in tune that was never earned is caught`() {
        fun declared(shown: Shown) = if (shown.t in 895.0..910.0) shown.copy(phase = IN_TUNE, active = 0, confirms = true) else shown
        for (cents in listOf(-60.0, -14.0, 14.0, 60.0, 300.0)) caught(Fault.FALSE_CONFIRM, lying(pluck(cents), ::declared))
        caught(Fault.FALSE_CONFIRM, judge("nostring", ::declared))
        caught(Fault.FALSE_CONFIRM, judge("otherstring", ::declared))
        // The string that sounds is in tune, but it is not the one that is declared.
        caught(Fault.FALSE_CONFIRM, lying(pluck(0.0, string = 1)) { declared(it) })
    }

    @Test
    fun `in tune that stays while the string is off is caught`() {
        val targets = BanjoSynth.tunings[0]
        val good = BanjoSynth.voice(Random(1), targets[0], 0.3, 0, level = 0.1, hard = 0.0, muteAt = 1.5)
        val off = BanjoSynth.voice(Random(2), BanjoSynth.shift(targets[0], 25.0), 1.5, 0, level = 0.1, hard = 0.0)
        val case = AcceptanceCase("two plucks", SoundScene(44100, 3.5, listOf(good, off)), RigSetup(targets, 0))
        var earned = false
        caught(
            Fault.HOLD_OFF,
            lying(case) {
                earned = earned || it.confirms
                if (earned) it.copy(phase = IN_TUNE, active = 0) else it
            },
        )
    }

    @Test
    fun `saying nothing is no fault, but it is counted`() {
        fun mute(shown: Shown) = Shown(shown.t, WAITING)
        val single = judge("single", ::mute)
        assertTrue(!single.faulty && single.expected > 0 && single.owed > 0)
        assertEquals(0, single.heard + single.owedHeard + single.confirmed)
        assertEquals("a pluck without answer or reason", single.expected, single.silent)
        assertEquals("a reason makes the difference", 0, judge("single") { mute(it).copy(hint = MicHint.PLUCK_AGAIN) }.silent)
        val far = judge("otherstring", ::mute)
        assertTrue(far.farExpected > 0 && far.farShown == 0)
        val reason = judge("faint", ::mute)
        assertTrue(reason.hintsOwed > 0 && reason.hintsShown == 0)
    }

    @Test
    fun `the latency is the time from the pluck to the first right advice`() {
        val slow = lying(pluck(-30.0)) { if (it.t < 800) Shown(it.t, WAITING) else it }
        assertEquals(500.0, slow.latencies.single(), 17.0)
        // Wrong advice before that does not count as an answer.
        val wrong = lying(pluck(-30.0)) { if (it.t < 800 && advises(it)) it.copy(phase = SHARP) else it }
        assertEquals(500.0, wrong.latencies.single(), 17.0)
    }

    @Test
    fun `a floor breaks when the app helps less, and the row it prints is the one under the run`() {
        val good = judge("single")
        val floor = Floor.of(good)
        assertEquals(emptyList<String>(), floor.missedBy(good))
        val muted = judge("single") { Shown(it.t, WAITING) }
        assertTrue(floor.missedBy(muted).any { it.startsWith("heard") } && floor.missedBy(muted).any { it.startsWith("neither") })
        val late = judge("single") { if (it.t < 700) Shown(it.t, WAITING) else it }
        assertEquals(1, floor.missedBy(late).count { it.startsWith("p95") })
        assertTrue("scenes that vanish are no success", floor.missedBy(Verdict()).isNotEmpty())
    }

    private companion object {
        const val SCENES = 12
        val ADVICE = listOf(FLAT, CLOSE_FLAT, HOLD, CLOSE_SHARP, SHARP, FAR)
    }
}
