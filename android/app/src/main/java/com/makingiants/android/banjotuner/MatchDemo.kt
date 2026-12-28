package com.makingiants.android.banjotuner

import kotlin.math.abs

/** What the match drawing needs to know, whether it comes from the microphone or from [MatchDemo]. */
interface MatchPose {
    val cents: Double
    val moment: Double
    val yours: Double
    val gather: Double
    val beat: Double
    val wantsTone: Boolean
    val allDone: Boolean
}

/**
 * A string being tuned, on a loop, as pure functions of time: too low, past it, back, joined.
 * Mirrors MatchDemo.swift.
 */
object MatchDemo {
    enum class Cue { LOW, HIGH, RIGHT, IN_TUNE }

    data class Pose(
        override val cents: Double = 0.0,
        override val moment: Double = -1.0,
        override val yours: Double = 0.0,
        override val gather: Double = 0.0,
        override val beat: Double = 0.0,
        override val wantsTone: Boolean = false,
    ) : MatchPose {
        override val allDone = false
    }

    const val LOOP_MS = 7800.0

    /** Banjen's string sounding with nobody else's beside it. */
    val ALONE = Pose(wantsTone = true)

    /** The two strings apart, for people who turned animations off. */
    val STILL = Pose(cents = FLAT_CENTS, yours = 1.0)

    private const val FLAT_CENTS = -42.0
    private const val SHARP_CENTS = 26.0
    private const val TARGET_HZ = 196.0
    private const val RISE_AT = 1000.0
    private const val RISEN_AT = 2600.0
    private const val RETURN_AT = 3300.0
    private const val RETURNED_AT = 4500.0
    private const val JOINED_AT = 4900.0
    private const val FADE_MS = 350.0
    private const val BEAT_STEP_MS = 10

    private val beats =
        (0..RETURNED_AT.toInt() step BEAT_STEP_MS).runningFold(0.0) { sum, ms ->
            sum + MatchMoment.beatHz(TARGET_HZ, cents(ms.toDouble())) * BEAT_STEP_MS / 1000
        }

    fun pose(ms: Double) =
        Pose(
            cents = cents(ms),
            moment = if (ms < JOINED_AT) -1.0 else ms - JOINED_AT,
            yours = ((ms - FADE_MS) / 400).coerceIn(0.0, 1.0),
            gather = smooth((ms - RETURNED_AT) / (JOINED_AT - RETURNED_AT)),
            beat = beats[(ms / BEAT_STEP_MS).toInt().coerceIn(beats.indices)],
            wantsTone = true,
        )

    fun cue(ms: Double): Cue =
        when {
            ms >= JOINED_AT -> Cue.IN_TUNE
            ms < RISEN_AT && cents(ms) < 0 -> Cue.LOW
            ms < RETURN_AT || abs(cents(ms)) > 8 -> Cue.HIGH
            else -> Cue.RIGHT
        }

    /** Hides the jump from the joined string back to two. */
    fun alpha(ms: Double): Double = (minOf(ms, LOOP_MS - ms) / FADE_MS).coerceIn(0.0, 1.0)

    private fun cents(ms: Double): Double =
        FLAT_CENTS + (SHARP_CENTS - FLAT_CENTS) * smooth((ms - RISE_AT) / (RISEN_AT - RISE_AT)) -
            SHARP_CENTS * smooth((ms - RETURN_AT) / (RETURNED_AT - RETURN_AT))

    private fun smooth(p: Double) = p.coerceIn(0.0, 1.0).let { it * it * (3 - 2 * it) }
}
