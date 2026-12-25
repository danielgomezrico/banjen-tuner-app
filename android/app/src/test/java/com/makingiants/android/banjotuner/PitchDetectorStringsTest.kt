package com.makingiants.android.banjotuner

import org.junit.Ignore
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** What the detector says about one string, about two at once, and about tones that no string makes. */
class PitchDetectorStringsTest {
    private val detector = PitchDetector(44100)

    /** Every open string of every tuning. */
    private val strings =
        ALL_INSTRUMENTS
            .flatMap { it.tunings }
            .flatMap { it.notes }
            .map { it.frequency.toDouble() }
            .distinct()

    /** The part of the sound that is only one note's own is at least this for a string: [MicCheck] asks for it. */
    private val ownOfString = 0.006

    /** Seeds of [Pluck.random] with a note over 500 Hz whose octave, or the fifth over it, is much louder than itself. */
    private val readLow = listOf(1148, 1561, 1825, 3071, 3512)

    private fun cents(
        a: Double,
        b: Double,
    ) = 1200 * log2(a / b)

    private fun Double.offBy(cents: Double) = this * 2.0.pow(cents / 1200)

    private fun Sound.near(hz: Double) = pitches.filter { abs(cents(it.hz, hz)) < 30 }.minByOrNull { it.depth }

    private fun string(
        hz: Double,
        random: Random,
        level: Double = 0.1,
    ) = Pluck(
        hz,
        listOf(random.between(0.3, 1.0), random.between(0.3, 1.0), random.between(0.2, 0.7), 0.25, 0.15, 0.1),
        List(6) { random.between(0.0, 2 * PI) },
        level = level,
        noise = random.between(0.0, 0.05),
        stiffness = random.between(0.0, 2e-5),
    ).samples(4096, from = random.nextInt(4000), seed = random.nextInt())

    private fun tone(hz: Double) = FloatArray(4096) { (0.1 * sin(2 * PI * hz * it / 44100)).toFloat() }

    @Test
    fun `every open string is read within two cents and has overtones of its own`() =
        property(runs = 10) { random ->
            strings.forEach { hz ->
                val sound = detector.listen(string(hz, random))
                assertEquals(0.0, cents(sound.hz, hz), 2.0, "$hz Hz")
                val pitch = assertNotNull(sound.near(hz), "$hz Hz")
                assertTrue(pitch.own > 5 * ownOfString, "$hz Hz: own ${pitch.own}")
                assertTrue(pitch.own > pitch.depth, "$hz Hz: $pitch")
            }
        }

    @Test
    fun `sharpness and softness say how far off a reading can be`() {
        fun doubt(pitch: Pitch) = 800 * pitch.soft / pitch.sharpness
        var quiet = 0.0
        var noisy = 0.0
        property(runs = 200) { random ->
            val hz = strings.random(random)
            val clear = Pluck.random(random, hz).copy(noise = 0.0, hum = 0.0, clipAt = 1.0, sampleRate = 44100, decayPerSecond = 2.0)
            detector.listen(clear.samples(4096)).near(hz)?.let { quiet = maxOf(quiet, doubt(it)) }
            val rough = clear.copy(noise = random.between(0.2, 0.9))
            val pitch = detector.listen(rough.samples(4096, seed = random.nextInt())).near(hz) ?: return@property
            noisy = maxOf(noisy, doubt(pitch))
            assertTrue(abs(cents(pitch.hz, hz)) <= 3 + doubt(pitch), "$hz Hz read as $pitch")
        }
        assertTrue(quiet < 3, "a string in silence is up to $quiet cents in doubt")
        assertTrue(noisy > 5, "noise leaves only $noisy cents of doubt")
    }

    @Test
    fun `the sharp overtones of a stiff string do not pull its pitch`() =
        strings.filter { it < 300 }.forEach { hz ->
            val pluck = Pluck(hz, listOf(0.6, 0.6, 0.5, 0.5, 0.5, 0.6, 0.7, 0.8), List(8) { it.toDouble() }, stiffness = 5e-5)
            assertEquals(0.0, cents(detector.listen(pluck.samples(4096)).hz, hz), 2.0, "$hz Hz")
        }

    /** Two strings whose pitches are as small whole numbers repeat together at a pitch that neither has. */
    @Test
    fun `no third string is read from two`() {
        var together = 0
        property(runs = 60) { random ->
            listOf(2 to 3, 3 to 4, 2 to 5, 3 to 5, 4 to 5).forEach { (low, high) ->
                val shared = random.between(maxOf(90.0, 196.0 / low), minOf(200.0, 660.0 / high))
                val first = string((low * shared).offBy(random.between(-25.0, 25.0)), random)
                val second = string((high * shared).offBy(random.between(-25.0, 25.0)), random, level = random.between(0.05, 0.2))
                val sound = detector.listen(FloatArray(4096) { first[it] + second[it] })
                val pitch = sound.near(shared) ?: return@forEach
                together++
                assertTrue(pitch.own < maxOf(ownOfString, pitch.depth), "$low:$high over $shared Hz read as a string: $pitch")
            }
        }
        assertTrue(together > 30, "only $together of the pairs repeated together at all")
    }

    @Test
    fun `a tone above the range is never read lower`() {
        (1100..2000 step 7).map { it.toDouble() }.plus(1318.51).forEach { hz ->
            val sound = detector.listen(tone(hz))
            assertEquals(0.0, sound.hz, "$hz Hz read as ${sound.hz}")
            assertTrue(sound.pitches.isEmpty(), "$hz Hz read as ${sound.pitches}")
        }
    }

    @Test
    fun `a tone above the range in a noisy room is no string`() =
        property(runs = 200) { random ->
            val hz = random.between(1100.0, 2000.0)
            val noise = random.between(0.0, 0.03)
            val sound = detector.listen(tone(hz).also { for (i in it.indices) it[i] += (noise * random.between(-1.0, 1.0)).toFloat() })
            assertTrue(sound.pitches.none { it.own >= maxOf(ownOfString, it.depth) }, "$hz Hz read as ${sound.pitches}")
        }

    @Test
    fun `a string with a loud octave is not taken for a tone above the range`() =
        strings.forEach { hz ->
            val pluck = Pluck(hz, listOf(0.4, 1.0, 0.2), listOf(0.0, 1.0, 2.0))
            assertEquals(0.0, cents(detector.listen(pluck.samples(4096)).hz, hz), 2.0, "$hz Hz")
        }

    @Test
    fun `only notes that a string can sound take overtones away from a lower one`() {
        // Two strings a fifth apart, 440 and 660 Hz, over the pitch they share.
        val high = PitchDetector(44100)
        val low = PitchDetector(44100).also { it.highestHz = 420.0 }
        val shared = 220.0
        val samples =
            FloatArray(4096) { i -> (0.1 * (sin(2 * PI * 2 * shared * i / 44100) + sin(2 * PI * 3 * shared * i / 44100))).toFloat() }
        val withThem = assertNotNull(high.listen(samples).near(shared))
        val withoutThem = assertNotNull(low.listen(samples).near(shared))
        assertTrue(withThem.own < ownOfString, "own ${withThem.own}")
        assertTrue(withoutThem.own > 0.3, "own ${withoutThem.own}")
    }

    @Test
    fun `the highest note follows the tuning`() {
        val check = MicCheck()
        assertEquals(Double.MAX_VALUE, check.highestHz)
        check.retarget(listOf(146.83, 293.66), -1, 0.0)
        assertEquals(293.66 * 2.0.pow(0.5), check.highestHz, 0.01)
        check.retarget(listOf(146.83, 392.0), -1, 0.0)
        assertEquals(392.0 * 2.0.pow(0.5), check.highestHz, 0.01)
    }

    /** Below the note only pitches that the overtones or the level betray: the check takes them for no string. */
    @Test
    fun `a pitch below a plucked string never passes for a string`() {
        fun check(random: Random) {
            val pluck = Pluck.random(random)
            val sound = PitchDetector(pluck.sampleRate).listen(pluck.samples(4096, from = random.nextInt(4000)))
            val lower = sound.pitches.filter { cents(it.hz, pluck.hz) < -50 && it.depth <= 0.1 }
            val alone = sound.near(pluck.hz) == null
            if (alone) assertTrue(lower.none { it.own >= maxOf(ownOfString, it.depth) }, "${pluck.hz} Hz read as $lower")
        }
        property(runs = 1000, check = ::check)
        readLow.forEach { property(only = it, check = ::check) }
    }

    @Ignore("core: a string over 500 Hz with an octave ten times as loud is read an octave or a twelfth low")
    @Test
    fun `a high string with an overwhelming octave is not read lower`() =
        readLow.forEach { seed ->
            property(only = seed) { random ->
                val pluck = Pluck.random(random)
                val hz = PitchDetector(pluck.sampleRate).listen(pluck.samples(4096, from = random.nextInt(4000))).hz
                assertTrue(hz == 0.0 || cents(hz, pluck.hz) > -5, "${pluck.hz} Hz read as $hz")
            }
        }
}
