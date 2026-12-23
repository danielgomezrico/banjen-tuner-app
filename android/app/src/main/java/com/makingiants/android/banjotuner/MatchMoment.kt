package com.makingiants.android.banjotuner

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The animation that plays when a string is confirmed in tune, as pure functions of time.
 * `ms` = milliseconds since the confirmation. Mirrors MatchMoment.swift.
 */
object MatchMoment {
    const val REST_MS = 1800.0
    const val STRING_WIDTH = 26.0

    private const val ZIP_MS = 240.0
    private const val BEAT_MAX_HZ = 4.0
    private const val LEAVE_MS = 60.0
    private const val PER_STRING_MS = 130.0
    private const val ECHO_COUNT = 3
    private const val ECHO_GAP_MS = 110.0

    /** [distance] is how far the ring has travelled, in strings. */
    data class Echo(
        val distance: Double,
        val alpha: Double,
    )

    /**
     * Two close pitches beat |f1 - f2| times a second: the pulse the ear hears slow down and stop.
     * Capped so the drawing never pulses fast.
     */
    fun beatHz(
        targetHz: Double,
        cents: Double,
    ): Double = min(BEAT_MAX_HZ, abs(targetHz * (2.0.pow(cents / 1200) - 1)))

    /** Width of the joined string. [y]: 0 at the label, 1 at the string's far end. */
    fun width(
        ms: Double,
        y: Double,
    ): Double {
        val passed = ms - ZIP_MS * (1 - sqrt(1 - clamp01(y)))
        return STRING_WIDTH * spring(passed, period = 420.0, decay = 130.0).coerceAtLeast(0.0)
    }

    /** Sideways swing of a string [distance] strings away from the matched one (0). */
    fun swing(
        ms: Double,
        distance: Int,
        allDone: Boolean,
    ): Double {
        val t = ms - arrival(distance)
        if (t <= 0 || ms >= REST_MS) return 0.0
        val size =
            when {
                distance == 0 -> 13.0
                allDone -> 12.0
                else -> (11.0 - 2 * distance).coerceAtLeast(3.0)
            }
        return size * min(1.0, t / 50) * exp(-t / 380) * sin(2 * PI * t / 260) * clamp01((REST_MS - ms) / 300)
    }

    /** How far a dimmed neighbour lights up, 0..1. When every string is done they stay lit. */
    fun wake(
        ms: Double,
        distance: Int,
        allDone: Boolean,
    ): Double {
        val t = ms - arrival(distance)
        if (t <= 0) return 0.0
        return clamp01(t / 120) * (if (allDone) 1.0 else 1 - easeOut((t - 350) / 900))
    }

    /** Rings that leave the string and reach each neighbour just as it starts to swing. */
    fun echoes(ms: Double): List<Echo> =
        List(ECHO_COUNT) { k ->
            val x = (ms - LEAVE_MS - k * ECHO_GAP_MS) / PER_STRING_MS
            val alpha = if (x <= 0) 0.0 else clamp01(x * 3) * clamp01(1 - x / 3.6) * (0.75 - 0.2 * k)
            Echo(x, alpha)
        }

    fun glowReach(ms: Double): Double = easeOut(ms / 650)

    fun glowAlpha(ms: Double): Double = 0.55 * easeOut(ms / 260) - 0.33 * easeOut((ms - 500) / 1100)

    fun wordScale(ms: Double): Double = 0.55 + 0.45 * spring(ms - 110, period = 460.0, decay = 120.0)

    fun wordAlpha(ms: Double): Double = clamp01((ms - 110) / 90)

    fun check(ms: Double): Double = easeOut((ms - 420) / 260)

    private fun arrival(distance: Int) = LEAVE_MS + PER_STRING_MS * distance

    private fun clamp01(v: Double) = v.coerceIn(0.0, 1.0)

    private fun easeOut(p: Double) = 1 - (1 - clamp01(p)).pow(3)

    /** 0 to 1 with one visible overshoot. */
    private fun spring(
        ms: Double,
        period: Double,
        decay: Double,
    ) = if (ms <= 0) 0.0 else 1 - exp(-ms / decay) * cos(2 * PI * ms / period)
}
