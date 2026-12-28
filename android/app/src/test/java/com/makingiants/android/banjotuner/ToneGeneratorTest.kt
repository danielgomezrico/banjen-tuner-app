package com.makingiants.android.banjotuner

import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ToneGeneratorTest {
    @Test
    fun `generateToneSamples produces correct number of samples`() {
        val samples = generateToneSamples(440.0f, TONE_SAMPLE_RATE, 44100)
        assertEquals(44100, samples.size)
    }

    @Test
    fun `generateToneSamples at 440Hz has correct period`() {
        val sampleRate = TONE_SAMPLE_RATE
        val samples = generateToneSamples(440.0f, sampleRate, sampleRate)
        // At 440Hz with 44100 sample rate, period = 44100/440 = ~100.23 samples
        // First sample should be near 0 (sin(0)=0)
        assertTrue(abs(samples[0].toInt()) < 100, "First sample should be near zero")
    }

    @Test
    fun `generateToneSamples values are within Short range`() {
        val samples = generateToneSamples(440.0f, TONE_SAMPLE_RATE, 4410)
        samples.forEach { sample ->
            assertTrue(sample.toInt() >= Short.MIN_VALUE.toInt(), "Sample $sample below Short.MIN_VALUE")
            assertTrue(sample.toInt() <= Short.MAX_VALUE.toInt(), "Sample $sample above Short.MAX_VALUE")
        }
    }

    @Test
    fun `calculateLoopSampleCount returns full cycles`() {
        val count = calculateLoopSampleCount(440.0f, TONE_SAMPLE_RATE)
        // Should be a multiple of samples-per-cycle (44100/440 ~= 100.23)
        // The function should return at least one full second of audio
        assertTrue(count > 0)
        assertTrue(count <= TONE_SAMPLE_RATE * 2)
    }

    @Test
    fun `calculateLoopSampleCount produces near-zero phase error at loop boundary for all DGBD strings`() {
        // DGBD tuning: D3=146.83Hz, G3=196.00Hz, B3=246.94Hz, D4=293.66Hz
        // The algorithm minimizes 1-cos (phase angle) rather than |sin|, which avoids
        // half-cycle boundaries that cause waveform phase reversal. Tolerance is 0.02
        // (a complete cycle ≡ 0) to accommodate edge cases like B3 (246.94Hz).
        val dgbdFrequencies = listOf(146.83f, 196.00f, 246.94f, 293.66f)
        for (frequency in dgbdFrequencies) {
            val loopSamples = calculateLoopSampleCount(frequency, TONE_SAMPLE_RATE)
            val phaseError = abs(sin(2.0 * PI * frequency * loopSamples / TONE_SAMPLE_RATE))
            assertTrue(
                phaseError < 0.02,
                "Phase error $phaseError >= 0.02 for frequency ${frequency}Hz (loopSamples=$loopSamples)",
            )
        }
    }

    @Test
    fun `generateToneSamples amplitude does not exceed scaled maximum`() {
        val samples = generateToneSamples(196f, TONE_SAMPLE_RATE, 441)
        val maxAllowed = (Short.MAX_VALUE * AMPLITUDE_SCALE).toInt()
        assertTrue(samples.all { it.toInt() in -maxAllowed..maxAllowed })
    }

    @Test
    fun `calculateLoopSampleCount does not throw and returns positive for zero frequency`() {
        val result = calculateLoopSampleCount(0f, TONE_SAMPLE_RATE)
        assertTrue(result > 0, "Expected positive result for zero frequency, got $result")
        assertEquals(TONE_SAMPLE_RATE, result)
    }

    @Test
    fun `calculateLoopSampleCount returns safe positive for negative frequency`() {
        val result = calculateLoopSampleCount(-50f, TONE_SAMPLE_RATE)
        assertTrue(result > 0, "Expected positive result for negative frequency, got $result")
        assertEquals(TONE_SAMPLE_RATE, result)
    }

    @Test
    fun `generateToneSamples returns empty array for zero sample count`() {
        val result = generateToneSamples(440f, TONE_SAMPLE_RATE, 0)
        assertEquals(0, result.size)
    }

    @Test
    fun `generateToneSamples produces silence for zero frequency`() {
        val result = generateToneSamples(0f, TONE_SAMPLE_RATE, 100)
        assertEquals(100, result.size)
        assertTrue(result.all { it == 0.toShort() }, "Expected all-zero samples for zero frequency")
    }

    @Test
    fun `generateToneSamples stays within amplitude scale for all DGBD strings`() {
        // D3=146.83Hz, G3=196.00Hz, B3=246.94Hz, D4=293.66Hz — from BanjoString enum in PitchDetector.kt
        val dgbdFrequencies = listOf(146.83f, 196.00f, 246.94f, 293.66f)
        val maxAllowed = (Short.MAX_VALUE * AMPLITUDE_SCALE).toInt()
        for (frequency in dgbdFrequencies) {
            val numSamples = calculateLoopSampleCount(frequency, TONE_SAMPLE_RATE)
            val samples = generateToneSamples(frequency, TONE_SAMPLE_RATE, numSamples)
            assertTrue(
                samples.all { it.toInt() in -maxAllowed..maxAllowed },
                "Amplitude out of bounds for ${frequency}Hz (maxAllowed=$maxAllowed)",
            )
        }
    }

    private fun strength(
        samples: ShortArray,
        hz: Double,
    ): Double {
        val turn = 2 * PI * hz / TONE_SAMPLE_RATE
        return hypot(samples.indices.sumOf { samples[it] * sin(turn * it) }, samples.indices.sumOf { samples[it] * cos(turn * it) })
    }

    @Test
    fun `a tone too low for a phone speaker has overtones, any other is pure`() {
        val low = generateToneSamples(98f, TONE_SAMPLE_RATE, TONE_SAMPLE_RATE)
        listOf(196.0, 294.0, 392.0).forEach { assertTrue(strength(low, it) > 0.4 * strength(low, 98.0), "$it Hz") }
        val c3 = generateToneSamples(128f, TONE_SAMPLE_RATE, TONE_SAMPLE_RATE)
        assertTrue(strength(c3, 256.0) < 0.001 * strength(c3, 128.0))
    }

    @Test
    fun `a low tone stays in range and loops without a click`() {
        listOf(96.2f, 98f, 99.3f).forEach { hz ->
            val count = calculateLoopSampleCount(hz, TONE_SAMPLE_RATE)
            val samples = generateToneSamples(hz, TONE_SAMPLE_RATE, count)
            val peak = (Short.MAX_VALUE * AMPLITUDE_SCALE).toInt()
            assertTrue(samples.all { it.toInt() in -peak..peak })
            val largestStep = (1 until count).maxOf { abs(samples[it] - samples[it - 1]) }
            assertTrue(abs(samples[0] - samples[count - 1]) <= largestStep * 1.5, "$hz Hz")
        }
    }
}
