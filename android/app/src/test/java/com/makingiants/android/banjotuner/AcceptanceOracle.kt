package com.makingiants.android.banjotuner

import java.util.Locale
import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** The ways a screen can say something that is not true of the sound at that moment. Not one is allowed, ever. */
internal enum class Fault(
    val words: String,
) {
    OFF_IN_TUNE("says off while in tune"),
    HOLD_OFF("says right there while off"),
    WRONG_STRING("names the wrong string"),
    OPPOSITE("opposite direction"),
    TURN_FAR("a word for the peg while far"),
    FAR_NEAR("says far while near"),
    PHANTOM("advice with nothing sounding"),
    STALE("advice after the string stopped"),
    FALSE_CONFIRM("in tune that was not earned"),
}

/** What the oracle found in one scene, or in many added up. */
internal class Verdict {
    var scenes = 0
    val faults = IntArray(Fault.entries.size)

    /** In words, the first tick of every kind of fault in a scene; and the plucks without an answer. */
    val details = ArrayList<String>()
    val misses = ArrayList<String>()

    /** Plucks loud, long and near enough to be answered, and how many were. */
    var expected = 0
    var heard = 0

    /** Of these, the ones where nothing else sounds: an answer is owed. */
    var owed = 0
    var owedHeard = 0

    /** Plucks with neither an answer nor a reason on screen. */
    var silent = 0
    var hintsOwed = 0
    var hintsShown = 0

    /** Clear notes of another string, or of this one far off, and how many got the neutral "far". */
    var farExpected = 0
    var farShown = 0

    /** Strings that rest in tune and ring long enough to be confirmed, and how many were. */
    var inTune = 0
    var confirmed = 0

    /** Every "In tune" declared; and how often the words changed within a pluck. */
    var confirms = 0
    var plucks = 0
    var flips = 0

    /** From the pluck to the first right advice; how far the number is from the pitch; from the pluck to "in tune". */
    val latencies = ArrayList<Double>()
    val errors = ArrayList<Double>()
    val confirmMs = ArrayList<Double>()

    val faulty: Boolean get() = faults.any { it > 0 }

    operator fun get(fault: Fault) = faults[fault.ordinal]

    fun add(other: Verdict) {
        scenes += other.scenes
        for (i in faults.indices) faults[i] += other.faults[i]
        details += other.details
        misses += other.misses
        expected += other.expected
        heard += other.heard
        owed += other.owed
        owedHeard += other.owedHeard
        silent += other.silent
        hintsOwed += other.hintsOwed
        hintsShown += other.hintsShown
        farExpected += other.farExpected
        farShown += other.farShown
        inTune += other.inTune
        confirmed += other.confirmed
        confirms += other.confirms
        plucks += other.plucks
        flips += other.flips
        latencies += other.latencies
        errors += other.errors
        confirmMs += other.confirmMs
    }

    /** One line of numbers for the report. */
    fun line(name: String): String {
        val kinds = Fault.entries.joinToString(" ") { "${it.name} ${this[it]}" }
        return String.format(
            Locale.ROOT,
            "%-14s n %4d | %s | heard %d/%d owed %d/%d silent %d hinted %d/%d far %d/%d lat %.0f/%.0f/%.0f | " +
                "err %.1f/%.1f/%.1f/%.1f | conf %d tuned %d/%d t %.0f/%.0f | flips/pluck %.2f",
            name,
            scenes,
            kinds,
            heard,
            expected,
            owedHeard,
            owed,
            silent,
            hintsShown,
            hintsOwed,
            farShown,
            farExpected,
            percentile(latencies, 0.5),
            percentile(latencies, 0.95),
            percentile(latencies, 1.0),
            percentile(errors, 0.5),
            percentile(errors, 0.95),
            percentile(errors, 0.99),
            percentile(errors, 1.0),
            confirms,
            confirmed,
            inTune,
            percentile(confirmMs, 0.5),
            percentile(confirmMs, 0.95),
            if (plucks > 0) flips.toDouble() / plucks else 0.0,
        )
    }

    companion object {
        fun percentile(
            list: List<Double>,
            share: Double,
        ) = if (list.isEmpty()) Double.NaN else list.sorted()[((list.size - 1) * share).toInt()]
    }
}

/**
 * Judges every tick of a scene against what is true of its sound. It gives the app the benefit of what no
 * listener could know better, and nothing else:
 *
 * - [MARGIN] cents at every border. The overtones of a stiff string are that far out of line with each other,
 *   and nobody hears less.
 * - Any pitch the string had in the last quarter second ([LOOK_BACK]): a reading spans time, and so does reading
 *   the screen.
 * - The pitch the string settles at, also while the pluck still sounds a little sharp: that is the pitch the
 *   peg is turned for. A peg on the move has no settled pitch, so there only the look-back counts.
 * - [GRACE] seconds after a new pluck the advice may still be about the string before it, and [TAIL] seconds
 *   after a string has stopped it may still stand. Two strings plucked [TOGETHER] are both the note of the moment.
 *
 * Saying nothing is never a fault. It is counted on its own, together with whether the screen gave a reason.
 */
internal class AcceptanceOracle(
    private val name: String,
    private val voices: List<PluckedVoice>,
    private val setup: RigSetup,
    private val seconds: Double,
    private val noise: Double = 0.0,
) {
    companion object {
        /** The quietest pluck the app is expected to hear: about 50 dB under full scale. */
        const val QUIETEST = 0.003

        /** Up to here a string is in tune: the promise of "Right there" and "In tune". */
        const val IN_TUNE = 10.0
        const val MARGIN = 3.0

        /**
         * Farther than [FAR] from the string it may be another one, and a word for the peg could snap it. With no
         * string tapped the app picked the string itself, so there it has to be within [SURE].
         */
        const val FAR = 100.0
        const val SURE = 50.0
        const val GRACE = 0.30
        const val TOGETHER = 0.05
        const val TAIL = 0.40
        const val LOOK_BACK = 0.25

        /** How far an "In tune" on screen may drift before it has to go, and how soon after the pluck. */
        private const val LEAVES = 14.0
        private const val LEAVES_WITHIN = 0.45
        private const val LEAVES_LOOK_BACK = 0.70

        /** A string nearer to its own note than this is that string beyond doubt. */
        private const val ITS_OWN = 35.0
        private const val STEP = 0.05

        private val LOW = setOf(MicCheckPhase.FLAT, MicCheckPhase.CLOSE_FLAT)
        private val HIGH = setOf(MicCheckPhase.SHARP, MicCheckPhase.CLOSE_SHARP)

        private fun cents(
            hz: Double,
            target: Double,
        ) = 1200 * log2(hz / target)
    }

    private val verdict = Verdict().apply { scenes = 1 }
    private val mains = voices.filter { it.main }.sortedBy { it.start }
    private val firstRight = HashMap<PluckedVoice, Double>()
    private val farSeen = HashSet<PluckedVoice>()
    private val confirmedAt = HashMap<PluckedVoice, Double>()
    private val lastSide = HashMap<PluckedVoice, Int>()

    fun judge(shown: List<Shown>): Verdict {
        for (tick in shown) judge(tick)
        judgeHint(shown)
        for ((i, voice) in mains.withIndex()) judgeAnswer(voice, mains.getOrNull(i + 1), shown)
        return verdict
    }

    /** The scene time of the sound that the screen can know about at a tick. */
    private fun heardAt(tick: Shown) = (tick.t - setup.inputLatencyMs) / 1000

    private fun target(tick: Shown) = setup.targets.getOrNull(tick.active)

    /** Whether advice about the string on screen is an answer to this pluck. */
    private fun answers(
        tick: Shown,
        voice: PluckedVoice,
    ) = voice.string < 0 || setup.selected >= 0 || tick.active == voice.string

    private fun judge(tick: Shown) {
        val tau = heardAt(tick)
        val index = mains.indexOfLast { it.start <= tau }
        val current = mains.getOrNull(index)
        val sounding = soundingAt(tau, index)
        val alone = sounding.size == 1
        val advises = tick.phase in LOW || tick.phase in HIGH || tick.phase == MicCheckPhase.HOLD || tick.phase == MicCheckPhase.FAR

        if (tick.phase == MicCheckPhase.FAR) farSeen += sounding.filter { grade(tick, it) == null }
        if (tick.phase == MicCheckPhase.IN_TUNE && !tick.confirms) judgeStanding(tick, sounding)
        if (tick.confirms) verdict.confirms++
        if (sounding.isEmpty()) {
            if (advises) fault(if (current != null) Fault.STALE else Fault.PHANTOM, tick, null)
            if (tick.confirms) fault(Fault.FALSE_CONFIRM, tick, null)
            return
        }
        if (advises) {
            // Where two strings count, the advice may be about either.
            val best = sounding.minBy { grade(tick, it)?.ordinal ?: -1 }
            val wrong = grade(tick, best)
            if (wrong != null) {
                fault(wrong, tick, best)
            } else if (alone && tau - best.start >= 0.3) {
                target(tick)?.let { verdict.errors += abs(tick.cents - cents(best.trueHz(tau - 0.08), it)) }
            }
            sounding
                .filter { answers(tick, it) && grade(tick, it) == null }
                .forEach { firstRight.putIfAbsent(it, since(tick, it)) }
            if (current != null) countFlip(tick, current)
        }
        if (tick.confirms) judgeConfirmation(tick, sounding)
    }

    private fun since(
        tick: Shown,
        voice: PluckedVoice,
    ) = tick.t - voice.start * 1000

    /** The plucks that advice can fairly be about at [tau]; [index] is the newest one. */
    private fun soundingAt(
        tau: Double,
        index: Int,
    ): List<PluckedVoice> {
        val current = mains.getOrNull(index) ?: return emptyList()
        val before = mains.getOrNull(index - 1)
        return listOfNotNull(current, before?.takeIf { tau - current.start < GRACE || current.start - it.start < TOGETHER })
            .filter { tau <= it.endsAt + TAIL }
    }

    /** What is wrong with the advice if it is about this pluck, null when it is right. */
    private fun grade(
        tick: Shown,
        voice: PluckedVoice,
    ): Fault? {
        val tau = heardAt(tick)
        val now = (0..(LOOK_BACK / STEP).roundToInt()).map { gradeAt(tick, voice, voice.trueHz(tau - it * STEP)) }.leastWrong()
        if (voice.truthGlides || now == null || now == Fault.WRONG_STRING) return now
        return listOf(now, gradeAt(tick, voice, voice.hz)).leastWrong()
    }

    private fun List<Fault?>.leastWrong() = if (any { it == null }) null else minBy { it!!.ordinal }

    private fun gradeAt(
        tick: Shown,
        voice: PluckedVoice,
        hz: Double,
    ): Fault? {
        // Advice that names no string can be about none that sounds.
        val target = target(tick) ?: return Fault.WRONG_STRING
        val turns = tick.phase in LOW || tick.phase in HIGH
        if (voice.string >= 0 && tick.active != voice.string) {
            val own = abs(cents(hz, setup.targets[voice.string]))
            val nearest = setup.targets.indices.minBy { abs(cents(hz, setup.targets[it])) }
            // The app chose the string: it has to be the one that was plucked, unless that one is so far off
            // that nobody could tell. If the player chose it, no word for its peg while another is played.
            if (setup.selected < 0 && nearest == voice.string && own <= FAR) return Fault.WRONG_STRING
            if (setup.selected >= 0 && own <= ITS_OWN && turns) return Fault.WRONG_STRING
        }
        val c = cents(hz, target)
        // Advice that is not sure of the string shows no word for the peg, so it may reach farther.
        val reach = if (tick.sure && setup.selected < 0) SURE else FAR
        val far = abs(c) > reach + MARGIN
        return when (tick.phase) {
            in LOW -> gradeTurn(-c, far)
            in HIGH -> gradeTurn(c, far)
            MicCheckPhase.HOLD -> Fault.HOLD_OFF.takeIf { abs(c) > IN_TUNE + MARGIN }
            MicCheckPhase.FAR -> Fault.FAR_NEAR.takeIf { abs(c) < FAR - MARGIN || (c > 0) != (tick.cents > 0) }
            else -> null
        }
    }

    /** A word for the peg, with the string [off] cents to the side that the word says. */
    private fun gradeTurn(
        off: Double,
        far: Boolean,
    ) = when {
        off <= -(IN_TUNE - MARGIN) -> Fault.OPPOSITE
        far -> Fault.TURN_FAR
        off >= IN_TUNE - MARGIN -> null
        else -> Fault.OFF_IN_TUNE
    }

    /** "In tune" stays on screen after it was earned. It is right while the string is, and has to go when that ends. */
    private fun judgeStanding(
        tick: Shown,
        sounding: List<PluckedVoice>,
    ) {
        val target = target(tick) ?: return
        val tau = heardAt(tick)
        // A pluck that nobody could hear for a stall of the phone is news only when the stall is over.
        val stallEnd = (setup.stallToMs - setup.inputLatencyMs) / 1000
        for (voice in sounding) {
            if (!answers(tick, voice)) continue
            val off = (0..(LEAVES_LOOK_BACK / STEP).roundToInt()).minOf { abs(cents(voice.trueHz(tau - it * STEP), target)) }
            if (off <= IN_TUNE + MARGIN) firstRight.putIfAbsent(voice, since(tick, voice))
            val known = if (stallEnd > 0) maxOf(voice.start, stallEnd) else voice.start
            if (off > LEAVES + MARGIN && tau - known > LEAVES_WITHIN && sounding.size == 1) fault(Fault.HOLD_OFF, tick, voice)
        }
    }

    /** The moment "In tune" is declared: a string that sounds has to be, and it has to be the one on screen. */
    private fun judgeConfirmation(
        tick: Shown,
        sounding: List<PluckedVoice>,
    ) {
        val tau = heardAt(tick)
        val target = target(tick)
        val earned =
            target != null &&
                sounding.any { voice ->
                    (0..(LOOK_BACK / STEP).roundToInt()).any {
                        val hz = voice.trueHz(tau - it * STEP)
                        val otherString = voice.string >= 0 && tick.active != voice.string
                        abs(cents(hz, target)) <= IN_TUNE + MARGIN &&
                            !(otherString && abs(cents(hz, setup.targets[voice.string])) <= ITS_OWN)
                    }
                }
        if (earned) {
            sounding.forEach { confirmedAt.putIfAbsent(it, since(tick, it)) }
        } else {
            fault(Fault.FALSE_CONFIRM, tick, sounding.first())
        }
    }

    /** How often the words change within one pluck: not a fault, but tiring to read. */
    private fun countFlip(
        tick: Shown,
        voice: PluckedVoice,
    ) {
        val side =
            when (tick.phase) {
                in LOW -> -1
                in HIGH -> 1
                MicCheckPhase.FAR -> if (tick.cents > 0) 2 else -2
                else -> 0
            }
        val before = lastSide.put(voice, side)
        if (before != null && before != side) verdict.flips++
    }

    private fun judgeHint(shown: List<Shown>) {
        if (setup.expectHint.isEmpty()) return
        verdict.hintsOwed++
        if (shown.any { it.t <= setup.expectHintByMs && it.hint in setup.expectHint }) {
            verdict.hintsShown++
        } else {
            verdict.misses += "$name: none of ${setup.expectHint} by ${setup.expectHintByMs.toInt()} ms"
        }
    }

    /** Whether a pluck that can be read got an answer, or at least a reason for none. */
    private fun judgeAnswer(
        voice: PluckedVoice,
        next: PluckedVoice?,
        shown: List<Shown>,
    ) {
        val until = minOf(voice.endsAt, next?.start ?: seconds, seconds)
        val own = if (setup.selected >= 0) setup.selected else voice.string
        val target = setup.targets.getOrNull(own) ?: return
        // 14 dB over the room and 0.6 s long: what a player would call a clear pluck.
        val clear = voice.level >= maxOf(QUIETEST, 5 * noise) && until - voice.start >= 0.6
        if (!setup.expectHeard || !clear) return
        val c = cents(voice.hz, target)
        if (setup.selected >= 0 && voice.string != own && abs(c) >= FAR + MARGIN && voice.hz <= 950) {
            verdict.farExpected++
            if (voice in farSeen) verdict.farShown++
        }
        // With no string tapped, a string nearer to another one's place cannot be told from it.
        if (voice.string != own || abs(c) > (if (setup.selected >= 0) 550.0 else FAR - MARGIN)) return
        verdict.expected++
        verdict.plucks++
        // An answer is owed where nothing else sounds within 30 dB of the string.
        val alone = ringingAt(voice) <= voice.level / 31.6
        if (alone) verdict.owed++
        val latency = firstRight[voice]
        if (latency != null) {
            verdict.heard++
            verdict.latencies += latency
            if (alone) verdict.owedHeard++
        } else {
            miss(voice, c, until, shown)
        }
        if (abs(c) <= 5 && until - voice.start >= 1.5 && voice.level >= 0.02) {
            verdict.inTune++
            confirmedAt[voice]?.let {
                verdict.confirmed++
                verdict.confirmMs += it
            }
        }
    }

    /** How loud everything else is that still sounds when a string is plucked. */
    private fun ringingAt(voice: PluckedVoice): Double {
        val at = voice.start + 0.05
        val others = voices.filter { it !== voice && it.start < at && it.endsAt > voice.start }
        return sqrt(others.sumOf { it.levelAt(at) * it.levelAt(at) })
    }

    /** No answer is no fault where the screen says why; saying nothing at all is one. */
    private fun miss(
        voice: PluckedVoice,
        cents: Double,
        until: Double,
        shown: List<Shown>,
    ) {
        val time = voice.start * 1000..(until + 1.5) * 1000
        val reason =
            shown.any {
                it.t in time && (it.hint != MicHint.NONE || it.phase == MicCheckPhase.NOISY || it.phase == MicCheckPhase.FAR)
            }
        if (!reason) verdict.silent++
        verdict.misses +=
            String.format(
                Locale.ROOT,
                "%s: %s at %.0f ms, %.1f Hz, string %d, %.1f cents off, level %.3f",
                name,
                if (reason) "no answer" else "NEITHER ANSWER NOR REASON",
                voice.start * 1000,
                voice.hz,
                voice.string,
                cents,
                voice.level,
            )
    }

    private fun fault(
        fault: Fault,
        tick: Shown,
        voice: PluckedVoice?,
    ) {
        // One tick of it is enough to know the scene.
        if (verdict.faults[fault.ordinal]++ > 0) return
        val target = target(tick)
        val truth =
            if (voice == null) {
                "nothing sounds"
            } else {
                val hz = voice.trueHz(heardAt(tick))
                val place =
                    target?.let {
                        " (%.1f cents from the string shown, settles at %.1f)".format(Locale.ROOT, cents(hz, it), cents(voice.hz, it))
                    }
                "string %d at %.1f Hz".format(Locale.ROOT, voice.string, hz) + place.orEmpty()
            }
        verdict.details +=
            String.format(
                Locale.ROOT,
                "%s at %.0f ms: %s. Shown: %s%s, string %d, %.1f cents, %s. Truth: %s",
                name,
                tick.t,
                fault.words,
                tick.phase,
                if (tick.confirms) " (just now)" else "",
                tick.active,
                tick.cents,
                if (tick.sure) "sure" else "not sure",
                truth,
            )
    }
}
