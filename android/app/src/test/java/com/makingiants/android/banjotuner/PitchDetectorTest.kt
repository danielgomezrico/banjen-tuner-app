package com.makingiants.android.banjotuner

import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PitchDetectorTest {
    private val sampleRate = 44100
    private val detector = PitchDetector(sampleRate)

    private fun generateSineWave(
        frequencyHz: Double,
        numSamples: Int = 4096,
    ): FloatArray =
        FloatArray(numSamples) { i ->
            sin(2.0 * PI * frequencyHz * i / sampleRate).toFloat()
        }

    @Test
    fun `listen returns correct frequency for A4 440Hz sine wave`() {
        val samples = generateSineWave(440.0)
        val detected = detector.listen(samples).hz
        assertTrue(detected > 0, "Expected positive frequency, got $detected")
        assertTrue(abs(detected - 440.0) < 5.0, "Expected ~440Hz, got $detected")
    }

    @Test
    fun `listen returns correct frequency for D4 293Hz banjo string`() {
        val samples = generateSineWave(293.66)
        val detected = detector.listen(samples).hz
        assertTrue(abs(detected - 293.66) < 3.0, "Expected ~293.66Hz, got $detected")
    }

    @Test
    fun `listen returns correct frequency for B3 247Hz banjo string`() {
        val samples = generateSineWave(246.94)
        val detected = detector.listen(samples).hz
        assertTrue(abs(detected - 246.94) < 3.0, "Expected ~246.94Hz, got $detected")
    }

    @Test
    fun `listen returns correct frequency for G3 196Hz banjo string`() {
        val samples = generateSineWave(196.00)
        val detected = detector.listen(samples).hz
        assertTrue(abs(detected - 196.00) < 3.0, "Expected ~196.00Hz, got $detected")
    }

    @Test
    fun `listen returns correct frequency for D3 147Hz banjo string`() {
        val samples = generateSineWave(146.83, numSamples = 8192)
        val detected = detector.listen(samples).hz
        assertTrue(abs(detected - 146.83) < 3.0, "Expected ~146.83Hz, got $detected")
    }

    @Test
    fun `listen returns no note for silence`() {
        val samples = FloatArray(4096) { 0.0f }
        val detected = detector.listen(samples).hz
        assertEquals(0.0, detected, "Expected no pitch for silence, got $detected")
    }

    @Test
    fun `centsFromTarget returns zero for exact match`() {
        val cents = detector.centsFromTarget(440.0, 440.0)
        assertEquals(0.0, cents, 0.001)
    }

    @Test
    fun `centsFromTarget returns positive for sharp`() {
        val cents = detector.centsFromTarget(450.0, 440.0)
        assertTrue(cents > 0, "Expected positive cents for sharp, got $cents")
    }

    @Test
    fun `centsFromTarget returns negative for flat`() {
        val cents = detector.centsFromTarget(430.0, 440.0)
        assertTrue(cents < 0, "Expected negative cents for flat, got $cents")
    }

    @Test
    fun `classifyTuning returns IN_TUNE within 10 cents`() {
        assertEquals(TuningStatus.IN_TUNE, detector.classifyTuning(0.0))
        assertEquals(TuningStatus.IN_TUNE, detector.classifyTuning(5.0))
        assertEquals(TuningStatus.IN_TUNE, detector.classifyTuning(-10.0))
    }

    @Test
    fun `classifyTuning returns CLOSE within 25 cents`() {
        assertEquals(TuningStatus.CLOSE, detector.classifyTuning(15.0))
        assertEquals(TuningStatus.CLOSE, detector.classifyTuning(-20.0))
    }

    @Test
    fun `classifyTuning returns SHARP beyond 25 cents positive`() {
        assertEquals(TuningStatus.SHARP, detector.classifyTuning(30.0))
        assertEquals(TuningStatus.SHARP, detector.classifyTuning(50.0))
    }

    @Test
    fun `classifyTuning returns FLAT beyond 25 cents negative`() {
        assertEquals(TuningStatus.FLAT, detector.classifyTuning(-30.0))
        assertEquals(TuningStatus.FLAT, detector.classifyTuning(-50.0))
    }

    // --- Edge case 1: NaN input propagation ---
    @Test
    fun `listen returns sentinel and never NaN for all-NaN buffer`() {
        val input = FloatArray(4096) { Float.NaN }
        val r = detector.listen(input).hz
        assertFalse(r.isNaN(), "listen must not return NaN for NaN input, got $r")
        assertFalse(r.isInfinite(), "listen must not return Infinite for NaN input, got $r")
        assertEquals(0.0, r, 0.0)
    }

    // --- Edge case 2: Constant non-zero buffer ---
    @Test
    fun `listen returns sentinel and never NaN for constant non-zero buffer`() {
        val input = FloatArray(4096) { 1.0f }
        val r = detector.listen(input).hz
        assertFalse(r.isNaN(), "listen must not return NaN for constant buffer, got $r")
        assertEquals(0.0, r, 0.0)
    }

    // --- Edge case 3: Infinity input ---
    @Test
    fun `listen returns sentinel and never NaN for infinity buffer`() {
        val input = FloatArray(4096) { Float.POSITIVE_INFINITY }
        val r = detector.listen(input).hz
        assertFalse(r.isNaN(), "listen must not return NaN for infinity input, got $r")
        assertFalse(r.isInfinite(), "listen must not return Infinite for infinity input, got $r")
        assertEquals(0.0, r, 0.0)
    }

    // --- Edge case 4: Empty buffer ---
    @Test
    fun `listen returns sentinel for empty buffer`() {
        val r = detector.listen(FloatArray(0)).hz
        assertEquals(0.0, r, 0.0)
    }

    // --- Edge case 5: classifyTuning boundary exactness ---
    @Test
    fun `classifyTuning is IN_TUNE at exactly ten cents boundary`() {
        assertEquals(TuningStatus.IN_TUNE, detector.classifyTuning(10.0))
        assertEquals(TuningStatus.IN_TUNE, detector.classifyTuning(-10.0))
    }

    @Test
    fun `any plucked string gives its pitch or no note, and never a lower one`() {
        var heard = 0
        var quiet = 0
        var heardInQuiet = 0
        var octaveUp = 0
        val runs = 1000
        property(runs) { random ->
            val pluck = Pluck.random(random)
            val hz = PitchDetector(pluck.sampleRate).listen(pluck.samples(4096, from = random.nextInt(4000))).hz
            // 15 dB over the hiss of the room: here a string must be heard, below that it may be declined.
            val inQuiet = pluck.noise <= 0.3
            if (inQuiet) quiet++
            if (hz > 0) {
                heard++
                if (inQuiet) heardInQuiet++
                val cents = 1200 * kotlin.math.log2(hz / pluck.hz)
                // Noise can bury a very weak fundamental. An octave up is harmless: it never says "tighten".
                if (abs(cents - 1200) < 20) octaveUp++ else assertTrue(abs(cents) < 5, "$cents cents off: $pluck")
            }
        }
        assertTrue(heardInQuiet > quiet * 0.97, "only $heardInQuiet of $quiet heard in a quiet room")
        assertTrue(heard > runs * 0.93, "only $heard of $runs heard")
        assertTrue(octaveUp <= runs * 0.005, "$octaveUp of $runs an octave up")
    }

    /** The sound of a cricket or a charger must not take the time in which the strings are read. */
    @Test
    fun `a high tone in the room costs no more than a share of a reading's time`() =
        listOf(44100, 48000).forEach { rate ->
            val detector = PitchDetector(rate)
            for (hz in 1000..16000 step 250) {
                for (string in listOf(0.0, 0.5)) {
                    val samples =
                        FloatArray(5000) {
                            val time = 2 * PI * it / rate
                            (0.01 * (sin(hz * time) + string * (sin(196 * time) + sin(392 * time)))).toFloat()
                        }
                    val before = detector.work
                    detector.listen(samples)
                    val work = detector.work - before
                    assertTrue(work < 5_000_000, "$hz Hz at $rate, string $string: $work")
                }
            }
        }

    @Test
    fun `any garbage of any size is survived`() =
        property { random ->
            val odd = floatArrayOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.MAX_VALUE, 0f, 1f, -1f)
            val garbage = random.nextInt(3) == 0
            val samples =
                FloatArray(random.nextInt(0, 6000)) {
                    if (garbage && random.nextInt(50) == 0) odd.random(random) else random.nextFloat() * 2 - 1
                }
            val sound = detector.listen(samples)
            assertTrue(sound.hz == 0.0 || sound.hz in 80.0..1100.0, "$sound")
            assertTrue(sound.level.isFinite(), "$sound")
        }

    @Test
    fun `every string of every tuning is heard, slack or tight`() =
        ALL_INSTRUMENTS.flatMap { it.tunings }.flatMap { it.notes }.map { it.frequency.toDouble() }.distinct().forEach { target ->
            listOf(-500.0, -20.0, 0.0, 20.0, 400.0).forEach { cents ->
                val hz = target * Math.pow(2.0, cents / 1200)
                val pluck = Pluck(hz, listOf(0.3, 1.0, 0.5, 0.2), List(4) { it.toDouble() }, noise = 0.05)
                assertEquals(0.0, 1200 * kotlin.math.log2(detector.listen(pluck.samples(4096)).hz / hz), 2.0, "$hz Hz")
            }
        }
}
