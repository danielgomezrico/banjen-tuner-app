package com.makingiants.android.banjotuner

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

/** What the microphone heard in one frame. [hz] is 0 when there is no clear note; [level] is the RMS, 0..1. */
data class Sound(
    val hz: Double,
    val level: Double,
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
        const val SILENCE = 1e-5
    }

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

    /** Reads the newest [frameSize] samples. */
    fun listen(samples: FloatArray): Sound {
        if (samples.size < frameSize) return Sound(0.0, 0.0)
        filter(samples)
        var energy = 0.0
        for (i in 0 until compared) energy += filtered[i] * filtered[i]
        val level = sqrt(energy / compared)
        if (!level.isFinite()) return Sound(0.0, 0.0)
        if (level < SILENCE) return Sound(0.0, level)
        compare()
        val lag = findPeriod() ?: return Sound(0.0, level)
        return Sound(sampleRate / lag, level)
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
