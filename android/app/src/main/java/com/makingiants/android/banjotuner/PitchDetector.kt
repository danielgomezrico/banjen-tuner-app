package com.makingiants.android.banjotuner

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log2
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** What the microphone heard in one frame. [hz] is 0 when there is no clear note; [level] is the RMS, 0..1. */
data class Sound(
    val hz: Double,
    val level: Double,
)

/**
 * YIN pitch detection that remembers the string that was sounding, to hear the next one over it.
 * Use one instance per recording and thread. Mirrors PitchDetector.swift.
 */
class PitchDetector(
    private val sampleRate: Int = 44100,
) {
    private companion object {
        /** Half an octave below the lowest string at the lowest reference pitch, C3. */
        const val MIN_HZ = 88.0
        const val MAX_HZ = 1000.0
        const val WINDOW_SECONDS = 2048 / 44100.0

        /** Rumble and mains hum below the lowest string would pull the pitch. */
        const val HIGH_PASS_HZ = 90.0
        const val HIGH_PASS_STAGES = 3

        /** Share of a frame that doesn't repeat from one period to the next; above this it isn't a clear note. */
        const val MAX_APERIODICITY = 0.15
        const val SILENCE = 1e-5

        /** Overtones weaker than this share of the note are leftovers of noise. */
        const val FAINT = 1e-4

        /** Overtones as strong as this share of an octave mean that it is not the string itself. */
        const val MISSED = 8e-4

        /** A string that sounds has at least this share. */
        const val CLEAR = 0.005

        /** An overtone stands out this much from the sound [BESIDE_HZ] away. */
        const val PEAK = 4.0
        const val BESIDE_HZ = 35.0
        const val ABOVE_FLOOR = 8.0

        /** Pairs of strings a fifth, fourth or third apart repeat together at a pitch that neither has. */
        val SHARED_OVERTONES = listOf(2 to 3, 3 to 4, 4 to 5, 5 to 6)
        const val OVERTONES = 8

        const val SAME_CENTS = 35.0
        const val STEADY_READINGS = 3
        const val PLUCKED_AGAIN = 1.6
        const val LOUDER = 1.15

        /** While the attack of a pluck still fills the frame, rising levels say nothing about another pluck. */
        const val ATTACK_READINGS = 5
        const val MAX_LAG_MULTIPLE = 5
        const val FORGET_READINGS = 40
    }

    /** The string that sounds now and the one before it, which may still ring; 0 when there is none. */
    private var ringing = 0.0
    private var before = 0.0

    /** The quietest [before] and the whole sound have been since; both louder again means that it was plucked again. */
    private var beforeLevel = 0.0
    private var quietest = 0.0
    private var louder = false
    private var attack = 0
    private var residueLevel = 0.0

    /** A pitch that may become [ringing], and how many readings in a row had it. */
    private var next = 0.0
    private var readings = 0
    private var unclear = 0

    private val minLag = (sampleRate / MAX_HZ).toInt()
    private val maxLag = (sampleRate / MIN_HZ).toInt()
    private val window = (sampleRate * WINDOW_SECONDS).toInt()

    /** Older samples that only let the filter settle. */
    private val settle = sampleRate / 80
    private val compared = window + maxLag + 2

    /** Samples needed for one reading. */
    val frameSize = settle + compared + 2

    private val filtered = FloatArray(frameSize)
    private val residue = FloatArray(compared)
    private val hann = FloatArray(compared) { (0.5 - 0.5 * cos(2 * PI * it / compared)).toFloat() }
    private val difference = FloatArray(maxLag + 2)
    private val normalized = FloatArray(maxLag + 2)
    private val highPass = exp(-2 * PI * HIGH_PASS_HZ / sampleRate).toFloat()

    /** Reads the newest [frameSize] samples. */
    fun listen(samples: FloatArray): Sound {
        if (samples.size < frameSize) return Sound(0.0, 0.0)
        filter(samples)
        var energy = 0.0
        for (i in 0 until compared) energy += filtered[i] * filtered[i]
        val level = sqrt(energy / compared)
        if (!level.isFinite()) return Sound(0.0, 0.0)
        if (level < SILENCE) return Sound(0.0, level)
        if (attack > 0) attack--
        louder = attack == 0 && level > quietest * LOUDER
        quietest = if (attack > 0) level else minOf(quietest, level)
        compare(filtered, window)
        return Sound(name(findPeriod()?.let { sampleRate / lowest(it) } ?: 0.0), level)
    }

    /** What to answer when the whole frame repeats at [heard], 0 for not at all. */
    private fun name(heard: Double): Double {
        if (heard > 0) {
            unclear = 0
        } else if (++unclear >= FORGET_READINGS) {
            forget()
        }
        val old = ringing
        // A fading neighbour can make both repeat together at a lower pitch, but a new string needs a new pluck.
        val overtone = if (louder) 1 else (1..MAX_LAG_MULTIPLE).firstOrNull { isSame(heard * it, old) } ?: 1
        if (isSame(heard * overtone, old)) return stay(heard * overtone)
        val other = if (old > 0) without(old) else 0.0
        if (isSame(other, before)) return besideBefore(other) { without(before) }
        val hidden = other > 0 && !isSame(other, old) && !isSame(other, heard)
        if (!hidden && (heard <= 0 || isShared(heard))) return 0.0
        // The string that rang pulls the pitch of the new one, so the one without it is better.
        val hz = if (other > 0) other else heard
        readings = if (isSame(hz, next)) readings + 1 else 1
        next = hz
        if (readings >= STEADY_READINGS) follow(hz)
        return hz
    }

    /** The current string goes on, alone or with the one before it. */
    private fun stay(heard: Double): Double {
        next = 0.0
        ringing = heard
        if (before <= 0) return heard
        val pure = without(before)
        if (isSame(pure, heard)) ringing = pure
        val other = without(ringing)
        if (isSame(other, before)) return besideBefore(other) { pure }
        before = 0.0
        return ringing
    }

    /** Both the current string and the one before it sound, the latter at [other]: tells which was plucked last. */
    private inline fun besideBefore(
        other: Double,
        withoutBefore: () -> Double,
    ): Double {
        val old = ringing
        if (louder && residueLevel > beforeLevel * PLUCKED_AGAIN) {
            follow(other)
            return other
        }
        beforeLevel = if (attack > 0) residueLevel else minOf(beforeLevel, residueLevel)
        val pure = withoutBefore()
        if (!isSame(pure, old)) return 0.0
        ringing = pure
        return pure
    }

    private fun follow(hz: Double) {
        before = ringing
        attack = ATTACK_READINGS
        ringing = hz
        next = 0.0
    }

    private fun forget() {
        ringing = 0.0
        before = 0.0
        next = 0.0
    }

    private fun isSame(
        a: Double,
        b: Double,
    ) = a > 0 && b > 0 && abs(1200 * log2(a / b)) < SAME_CENTS

    /** The pitch of what is left when everything that repeats at [hz] is taken out; 0 when that is no clear note. */
    private fun without(hz: Double): Double {
        val lag = sampleRate / hz
        val whole = lag.toInt()
        val part = (lag - whole).toFloat()
        val count = compared - whole - 1
        var energy = 0.0
        for (i in 0 until count) {
            residue[i] = filtered[i] - (filtered[i + whole] * (1 - part) + filtered[i + whole + 1] * part)
            energy += residue[i] * residue[i]
        }
        residueLevel = sqrt(energy / count)
        compare(residue, count - maxLag - 1)
        return findPeriod()?.let { sampleRate / it } ?: 0.0
    }

    /** The share of the signal's power near [hz]. */
    private fun power(hz: Double): Double {
        val turn = 2 * cos(2 * PI * hz / sampleRate)
        var last = 0.0
        var older = 0.0
        for (i in 0 until compared) {
            val now = filtered[i] * hann[i] + turn * last - older
            older = last
            last = now
        }
        return last * last + older * older - turn * last * older
    }

    /** The power of an overtone at [hz], 0 when it is only the slope of a stronger one beside it. */
    private fun overtone(hz: Double): Double {
        val at = power(hz)
        return if (at > PEAK * power(hz - BESIDE_HZ) && at > PEAK * power(hz + BESIDE_HZ)) at else 0.0
    }

    /** Whether [hz] is only the pitch at which two higher strings repeat together. */
    private fun isShared(hz: Double): Boolean {
        val powers = DoubleArray(OVERTONES + 1) { if (it == 0) 0.0 else power(hz * it) }

        fun share(belongs: (Int) -> Boolean) = powers.indices.sumOf { if (belongs(it)) powers[it] else 0.0 } / powers.sum()
        return SHARED_OVERTONES.any { (a, b) ->
            share { it % a != 0 && it % b != 0 } < FAINT &&
                share { it % a == 0 && it % b != 0 } > CLEAR &&
                share { it % b == 0 && it % a != 0 } > CLEAR
        }
    }

    /** A faint fundamental hides behind a loud octave: looks for the overtones that only the lower note has. */
    private fun lowest(lag: Double): Double {
        val low = sampleRate / lag / 2
        if (lag * 2 > maxLag) return lag
        val third = overtone(low * 3)
        // The third overtone alone could be a string a fifth higher.
        val own = power(low) + power(low * 5)
        val octave = power(low * 2) + power(low * 4) + power(low * 6)
        val floor = power(low * 1.5) + power(low * 2.5) + power(low * 3.5)
        val present = own > FAINT * octave && third > FAINT * octave
        return if (present && own + third > maxOf(MISSED * octave, ABOVE_FLOOR * floor)) refine((lag * 2).roundToInt()) else lag
    }

    private fun filter(samples: FloatArray) {
        val from = samples.size - frameSize
        for (i in 0 until frameSize) filtered[i] = samples[from + i]
        repeat(HIGH_PASS_STAGES) {
            var previous = filtered[0]
            var out = 0f
            for (i in 0 until frameSize) {
                val sample = filtered[i]
                out = highPass * (out + sample - previous)
                previous = sample
                filtered[i] = out
            }
        }
        // Hiss above every useful overtone.
        for (i in 0 until compared) {
            filtered[i] = (filtered[settle + i] + 2 * filtered[settle + i + 1] + filtered[settle + i + 2]) / 4
        }
    }

    private fun compare(
        signal: FloatArray,
        window: Int,
    ) {
        var runningSum = 0f
        normalized[0] = 1f
        for (lag in 1..maxLag + 1) {
            var sum = 0f
            for (i in 0 until window) {
                val diff = signal[i] - signal[i + lag]
                sum += diff * diff
            }
            difference[lag] = sum
            runningSum += sum
            normalized[lag] = if (runningSum > 0f) sum * lag / runningSum else 1f
        }
    }

    /**
     * The shortest lag that repeats as well as the best one. A fixed threshold would stop at half the period
     * when the octave is louder than the fundamental; taking the best alone would land on a multiple of it.
     */
    private fun findPeriod(): Double? {
        var best = Double.MAX_VALUE
        for (lag in minLag..maxLag) if (isDip(lag)) best = minOf(best, depth(lag))
        if (best > MAX_APERIODICITY) return null
        val enough = best * 1.15 + 0.005
        for (lag in minLag..maxLag) if (isDip(lag) && depth(lag) <= enough) return refine(lag)
        return null
    }

    /** Fits a parabola through many points around the dip, so noise in one of them hardly moves the result. */
    private fun refine(lag: Int): Double {
        val reach = (lag / 20).coerceIn(1, maxLag + 1 - lag)
        var sum2 = 0.0
        var sum4 = 0.0
        var sumY = 0.0
        var sumXY = 0.0
        var sumX2Y = 0.0
        for (x in -reach..reach) {
            val x2 = (x * x).toDouble()
            val y = difference[lag + x].toDouble()
            sum2 += x2
            sum4 += x2 * x2
            sumY += y
            sumXY += x * y
            sumX2Y += x2 * y
        }
        val count = 2 * reach + 1
        val curve = (count * sumX2Y - sum2 * sumY) / (count * sum4 - sum2 * sum2)
        if (curve <= 0) return lag.toDouble()
        return lag + (-sumXY / sum2 / (2 * curve)).coerceIn(-reach.toDouble(), reach.toDouble())
    }

    private fun isDip(lag: Int) = normalized[lag] < normalized[lag - 1] && normalized[lag] <= normalized[lag + 1]

    /** Where the true minimum lies between samples, from a parabola through the dip. */
    private fun offset(lag: Int): Double {
        val before = difference[lag - 1].toDouble()
        val at = difference[lag].toDouble()
        val after = difference[lag + 1].toDouble()
        val curve = before - 2 * at + after
        return if (curve > 0) ((before - after) / (2 * curve)).coerceIn(-1.0, 1.0) else 0.0
    }

    private fun depth(lag: Int): Double {
        val slope = (normalized[lag - 1] - normalized[lag + 1]).toDouble()
        return (normalized[lag] - slope * offset(lag) / 4).coerceAtLeast(0.0)
    }

    /**
     * Calculates the deviation in cents between detected and target frequencies.
     * Negative = flat, positive = sharp.
     */
    fun centsFromTarget(
        detected: Double,
        target: Double,
    ): Double {
        if (detected <= 0 || target <= 0) return 0.0
        return 1200.0 * (Math.log(detected / target) / Math.log(2.0))
    }

    /**
     * Classifies tuning status based on cent deviation.
     */
    fun classifyTuning(cents: Double): TuningStatus {
        val absCents = abs(cents)
        return when {
            absCents <= 10.0 -> TuningStatus.IN_TUNE
            absCents <= 25.0 -> TuningStatus.CLOSE
            cents > 0 -> TuningStatus.SHARP
            else -> TuningStatus.FLAT
        }
    }
}

enum class TuningStatus {
    IN_TUNE,
    CLOSE,
    SHARP,
    FLAT,
    NO_SIGNAL,
}

data class PitchResult(
    val detectedHz: Double,
    val targetHz: Double,
    val centDeviation: Double,
    val status: TuningStatus,
)
