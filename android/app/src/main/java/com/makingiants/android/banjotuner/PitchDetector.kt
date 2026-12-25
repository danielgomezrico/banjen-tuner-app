package com.makingiants.android.banjotuner

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

/** What the microphone heard in one frame. [hz] is 0 when there is no clear note; [level] is the RMS, 0..1. */
data class Sound(
    val hz: Double,
    val level: Double,
    /** Every pitch the frame can be read as, highest first; empty when the source knows only [hz]. */
    val pitches: List<Pitch> = emptyList(),
)

/**
 * One way to read a frame. [depth] is the share of the frame that does not repeat at this pitch; 0 is a pure note.
 * [own] is the share that only this pitch explains: its overtones that are overtones of no higher note that a
 * string of the instrument can sound. Higher notes that only together repeat at this pitch leave it at 0, and so
 * does one higher note; noise alone leaves a quarter to a third of [depth] there.
 * [sharpness] is how narrow the dip at the period is, 1 for a pure tone and more the richer the note; [soft]
 * is the share of the frame that does not repeat at the fitted period. Together they say how far off [hz] can be.
 */
data class Pitch(
    val hz: Double,
    val depth: Double,
    val own: Double = 1.0,
    val sharpness: Double = 1.0,
    val soft: Double = 0.0,
)

/** YIN pitch detection. Reuses its buffers, so use one instance per thread. Mirrors PitchDetector.swift. */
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

        /** Up to here a pitch is still offered, for a listener that knows which note to expect. */
        const val ROUGH_APERIODICITY = 0.3

        /** A longer period must repeat better than a shorter one by more than this to be believed over it. */
        const val AS_GOOD = 1.15
        const val SILENCE = 1e-5

        /**
         * A stiff string's overtones are sharp, and how well a period repeats depends on the high ones most.
         * The pitch is therefore measured on the low overtones only: under this, twice over.
         */
        const val MELLOW_HZ = 1000.0

        /**
         * A tone above the range repeats after every multiple of its period, and would be read at one of
         * those: octaves, a fifth or a seventh too low. A string does not repeat after a part of its period:
         * its lowest overtones need all of it. Less than this share of the frame that repeats after the
         * period but not after the part, and the period is no string's.
         */
        const val PART_SHARE = 0.15

        /**
         * The same for a half, a quarter or an eighth of the period. A string whose octave is louder than
         * itself still has this much in its odd overtones; a tone an octave up has nothing there.
         */
        const val ODD_SHARE = 0.02

        /** Only a part that shows a dip of its own, this deep, is looked at closely. */
        const val PART_DEPTH = 0.5

        /** Two periods closer than this are one, read twice. */
        const val SAME_PERIOD = 0.03

        /** The shortest part of a period that is looked at, in samples; and every which sample is. */
        const val SHORTEST_PART = 8
        const val PART_STEP = 3

        /**
         * The same for a first look, which only settles what is far from any tone: this much is left of it. Each
         * step is one sample longer than the last, so that no tone looks alike at all of them.
         */
        const val GLANCE_STEP = 32
        const val NEARLY_ALL = 0.8

        /** A note two, three, five or seven times higher shares every second, third, fifth or seventh overtone. */
        val SHARED = intArrayOf(2, 3, 5, 7)
    }

    /**
     * The highest note that another string of the instrument can sound. A note above it is no string, so it
     * cannot be what a lower note's overtones really are: see [Pitch.own].
     */
    @Volatile
    var highestHz = MAX_HZ

    private val minLag = (sampleRate / MAX_HZ).toInt()
    private val maxLag = (sampleRate / MIN_HZ).toInt()
    private val window = (sampleRate * WINDOW_SECONDS).toInt()

    /** Older samples that only let the filter settle. */
    private val settle = sampleRate / 80
    private val compared = window + maxLag + 2

    /** Samples needed for one reading. */
    val frameSize = settle + compared + 2

    private val filtered = FloatArray(frameSize)
    private val difference = FloatArray(maxLag + 2)
    private val normalized = FloatArray(maxLag + 2)
    private val highPass = exp(-2 * PI * HIGH_PASS_HZ / sampleRate).toFloat()
    private val mellow = FloatArray(frameSize)
    private val unshared = Array(2) { FloatArray(frameSize) }

    /** The periods of this frame that were found to be several of a tone above the range. */
    private val tooShort = ArrayList<Double>()

    /** For one period: the numbers of parts that it cannot be made of; and the last lag each number was counted for. */
    private val ruledOut = BooleanArray(maxLag / SHORTEST_PART + 2)
    private val counted = IntArray(ruledOut.size)

    /** How far each part begins after the first, in samples: whole ones and the rest. */
    private val shifts = IntArray(ruledOut.size)
    private val nexts = DoubleArray(ruledOut.size)

    /** How many samples were looked at to find the tones above the range, in all. A reading has little time. */
    internal var work = 0L
        private set
    private var frameEnergy = 0.0
    private var sharpness = 0.0
    private var soft = 0.0
    private val mellowing = (1 - exp(-2 * PI * MELLOW_HZ / sampleRate)).toFloat()

    /** Reads the newest [frameSize] samples. */
    fun listen(samples: FloatArray): Sound {
        if (samples.size < frameSize) return Sound(0.0, 0.0)
        filter(samples)
        frameEnergy = 0.0
        for (i in 0 until compared) frameEnergy += filtered[i] * filtered[i]
        val level = sqrt(frameEnergy / compared)
        if (!level.isFinite()) return Sound(0.0, 0.0)
        if (level < SILENCE) return Sound(0.0, level)
        compare()
        val pitches = ArrayList<Pitch>()
        tooShort.clear()
        counted.fill(0)
        for (lag in minLag..maxLag) {
            if (isDip(lag) && depth(lag) <= ROUGH_APERIODICITY && !isAboveRange(lag)) {
                val period = refine(lag)
                pitches += Pitch(sampleRate / period, depth(lag), own(period), sharpness, soft)
            }
        }
        return Sound(clearest(pitches), level, pitches)
    }

    /**
     * The highest pitch that repeats about as well as the best one. A fixed threshold would stop at half the
     * period when the octave is louder than the fundamental; taking the best alone would land on a multiple
     * of it, or on a pitch below two strings that ring together.
     */
    private fun clearest(pitches: List<Pitch>): Double {
        val best = pitches.minOfOrNull { it.depth } ?: return 0.0
        if (best > MAX_APERIODICITY) return 0.0
        return pitches.first { it.depth <= best * AS_GOOD + 0.005 }.hz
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
        // The same with its high overtones turned down. It settles on the older samples too: a filter that
        // starts inside the compared part bends the period.
        var first = filtered[0]
        var second = filtered[0]
        for (i in 0 until frameSize) {
            first += mellowing * (filtered[i] - first)
            second += mellowing * (first - second)
            mellow[i] = second
        }
        for (i in 0 until compared) mellow[i] = mellow[settle + i + 1]
        // Hiss above every useful overtone.
        for (i in 0 until compared) {
            filtered[i] = (filtered[settle + i] + 2 * filtered[settle + i + 1] + filtered[settle + i + 2]) / 4
        }
    }

    private fun compare() {
        var runningSum = 0f
        normalized[0] = 1f
        for (lag in 1..maxLag + 1) {
            var sum = 0f
            for (i in 0 until window) {
                val diff = filtered[i] - filtered[i + lag]
                sum += diff * diff
            }
            difference[lag] = sum
            runningSum += sum
            normalized[lag] = if (runningSum > 0f) sum * lag / runningSum else 1f
        }
    }

    /** How little the mellowed frame repeats after [lag] samples. */
    private fun mellowDifference(lag: Int): Double {
        var sum = 0.0
        for (i in 0 until window) {
            val diff = mellow[i] - mellow[i + lag]
            sum += diff * diff
        }
        return sum
    }

    /**
     * The period near [lag], to a fraction of a sample: a parabola through many points around the dip, so
     * noise in one of them hardly moves the result.
     */
    private fun refine(lag: Int): Double {
        val reach = minOf(lag / 20, sampleRate / 6000).coerceIn(1, maxLag + 1 - lag)
        var sum2 = 0.0
        var sum4 = 0.0
        var sumY = 0.0
        var sumXY = 0.0
        var sumX2Y = 0.0
        for (x in -reach..reach) {
            val x2 = (x * x).toDouble()
            val y = mellowDifference(lag + x)
            sum2 += x2
            sum4 += x2 * x2
            sumY += y
            sumXY += x * y
            sumX2Y += x2 * y
        }
        val count = 2 * reach + 1
        val curve = (count * sumX2Y - sum2 * sumY) / (count * sum4 - sum2 * sum2)
        var energy = 0.0
        for (i in 0 until window) energy += mellow[i] * mellow[i] + mellow[i + lag] * mellow[i + lag]
        sharpness = 0.0
        soft = 1.0
        if (curve <= 0 || energy <= 0) return lag.toDouble()
        val slope = sumXY / sum2
        val lowest = (sumY - curve * sum2) / count - slope * slope / (4 * curve)
        sharpness = curve * lag * lag / (2 * PI * PI * energy)
        soft = (lowest / energy).coerceAtLeast(0.0)
        return lag + (-slope / (2 * curve)).coerceIn(-reach.toDouble(), reach.toDouble())
    }

    /**
     * The share of the frame in the overtones of [period] that no higher string has too. A note a whole number
     * of times higher repeats after that part of the period: the frame without its mean over those parts keeps
     * none of it. One step for each such part that is still the period of a note up to [highestHz].
     */
    private fun own(period: Double): Double {
        var source = filtered
        var length = compared
        var step = 0
        for (parts in SHARED) {
            if (period / parts < minLag || parts * sampleRate > highestHz * period) break
            val target = unshared[step++ % 2]
            val count = length - (period * (parts - 1) / parts).toInt() - 2
            val weight = 1f / parts
            for (i in 0 until count) target[i] = source[i] * (1 - weight)
            for (part in 1 until parts) {
                val shift = part * period / parts
                val whole = shift.toInt()
                val next = (shift - whole).toFloat() * weight
                val here = weight - next
                for (i in 0 until count) target[i] -= source[i + whole] * here + source[i + whole + 1] * next
            }
            source = target
            length = count
        }
        var total = 0.0
        var kept = 0.0
        for (i in 0 until length) {
            kept += source[i] * source[i]
            total += filtered[i] * filtered[i]
        }
        return if (total > 0) kept / total else 0.0
    }

    /**
     * Whether the sound repeats after a part of [lag] that is too short to be read: then [lag] is several
     * periods of a tone above the range. What does not repeat after [lag] either, noise, is left out of the
     * count: it says nothing about which of the two it is.
     */
    private fun isAboveRange(lag: Int): Boolean {
        val whole = lag + offset(lag)
        val noise = difference[lag] / (2 * frameEnergy * window / compared)

        fun isMadeOf(parts: Int): Boolean {
            val octaves = parts and (parts - 1) == 0
            val share = (if (octaves) ODD_SHARE else PART_SHARE) + noise * (parts - 1) / parts
            return !leavesNearlyAll(whole, parts) && beside(whole, parts, share) <= share
        }
        // Several of a period that was turned down are no better than one.
        for (period in tooShort) {
            val parts = Math.round(whole / period).toInt()
            if (parts > 1 && abs(whole / (parts * period) - 1) < SAME_PERIOD && isMadeOf(parts)) return true
        }
        val most = (whole / SHORTEST_PART).toInt()
        ruledOut.fill(false)
        for (parts in lag / minLag + 1..most) {
            if (ruledOut[parts] || dipNear(whole / parts) > PART_DEPTH) continue
            // What does not repeat after a half does not after a quarter either, nor after any part of a half.
            // Few parts are quick to count, many are not: without this, a high tone in the room takes a whole
            // reading's time for each of its many dips.
            for (few in 2..parts / 2) {
                if (parts % few != 0 || counted[few] == lag) continue
                counted[few] = lag
                if (leavesNearlyAll(whole, few)) {
                    for (many in few..most step few) ruledOut[many] = true
                    break
                }
            }
            if (!ruledOut[parts] && isMadeOf(parts)) {
                tooShort += whole
                return true
            }
        }
        return false
    }

    /** How deep the dip next to [lag] is, between samples too. */
    private fun dipNear(lag: Double): Double {
        val middle = Math.round(lag).toInt().coerceIn(1, maxLag)
        val before = normalized[middle - 1].toDouble()
        val at = normalized[middle].toDouble()
        val after = normalized[middle + 1].toDouble()
        val curve = before - 2 * at + after
        val slope = before - after
        if (curve <= 0 || abs(slope) > 2 * curve) return minOf(before, at, after)
        return (at - slope * slope / (8 * curve)).coerceAtLeast(0.0)
    }

    /**
     * The share of the frame that does not repeat after one of [parts] equal parts of [period]: what is left
     * of each sample without the mean of the samples that lie whole parts after it. For a string that is
     * nearly all of it: its lowest overtones cancel in that mean. It counts no further than it takes to know
     * that it is more than [enough].
     */
    private fun beside(
        period: Double,
        parts: Int,
        enough: Double,
    ): Double {
        val count = compared - (maxLag + 3)
        var total = 0.0
        for (i in 0 until count step PART_STEP) total += filtered[i] * filtered[i]
        if (total <= 0) return 1.0
        split(period, parts)
        var kept = 0.0
        for (i in 0 until count step PART_STEP) {
            kept += rest(i, parts)
            if (kept > enough * total) break
        }
        return kept / total
    }

    /** Whether a look at a few samples is enough to tell that [beside] is far more than any tone leaves. */
    private fun leavesNearlyAll(
        period: Double,
        parts: Int,
    ): Boolean {
        val count = compared - (maxLag + 3)
        split(period, parts)
        var total = 0.0
        var kept = 0.0
        var looks = 0
        var i = 0
        while (i < count) {
            total += filtered[i] * filtered[i]
            kept += rest(i, parts)
            i += GLANCE_STEP + looks++
        }
        // A look that finds little of the sound says nothing.
        return kept >= NEARLY_ALL * total && total / looks >= frameEnergy / compared / 2
    }

    /** Where the [parts] of [period] begin. */
    private fun split(
        period: Double,
        parts: Int,
    ) {
        for (part in 0 until parts) {
            val shift = part * period / parts
            shifts[part] = shift.toInt()
            nexts[part] = shift - shifts[part]
        }
    }

    /** The energy of the sample at [i] without the mean of those that lie whole parts after it. */
    private fun rest(
        i: Int,
        parts: Int,
    ): Double {
        var mean = 0.0
        for (part in 0 until parts) {
            val index = i + shifts[part]
            mean += filtered[index] * (1 - nexts[part]) + filtered[index + 1] * nexts[part]
        }
        work += parts
        val rest = filtered[i] - mean / parts
        return rest * rest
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
