package com.makingiants.android.banjotuner

import org.junit.Test
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** From raw samples to the verdict: decaying, harmonic-rich plucks in a slightly noisy room. */
class PluckedStringTest {
    private companion object {
        const val SAMPLE_RATE = 44100

        /** The room before the first pluck: a string is only judged when it was heard to begin. */
        const val ROOM_SECONDS = 0.3
    }

    private fun pluck(
        hz: Double,
        seconds: Double,
        level: Double = 0.15,
    ) = DoubleArray((seconds * SAMPLE_RATE).toInt()) { n ->
        val t = n.toDouble() / SAMPLE_RATE
        level * (1..6).sumOf { k -> sin(2 * PI * hz * k * t + k) * exp(-t * (1.2 + 0.6 * k)) / k }
    }

    /** What the check showed of [sounds], one after the other, each in the hiss of the room. */
    private class Shown(
        val check: MicCheck,
        val phases: Set<MicCheckPhase>,
    )

    private fun listen(
        targets: List<Double>,
        string: Int,
        vararg sounds: DoubleArray,
    ): Shown {
        val detector = PitchDetector(SAMPLE_RATE)
        val check = MicCheck()
        val noise = Random(7)
        val room = DoubleArray((ROOM_SECONDS * SAMPLE_RATE).toInt() + detector.frameSize)
        val samples =
            (listOf(room) + sounds)
                .flatMap { it.asList() }
                .let { all -> FloatArray(all.size) { (all[it] + 0.002 * (noise.nextDouble() * 2 - 1)).toFloat() } }
        val phases = LinkedHashSet<MicCheckPhase>()
        var now = 0.0
        check.retarget(targets, string, now)
        check.turnOn(now)
        detector.highestHz = check.highestHz
        for (start in 0..samples.size - detector.frameSize step MicCapture.HOP) {
            val end = (start + MicCapture.HOP) * 1000.0 / SAMPLE_RATE
            while (now < end) {
                now += 16
                check.tick(now)
                phases += check.phase
            }
            check.hear(detector.listen(samples.copyOfRange(start, start + detector.frameSize)), now, now)
        }
        check.tick(now)
        return Shown(check, phases + check.phase)
    }

    private fun Double.offBy(cents: Double) = this * 2.0.pow(cents / 1200)

    /** Everything the check says about a string [cents] from its note, plucked [plucks] times. */
    private fun answers(
        targetHz: Double,
        cents: Double,
        plucks: Int = 1,
    ) = listen(listOf(targetHz), 0, *Array(plucks) { pluck(targetHz.offBy(cents), seconds = 1.2) })
        .phases
        .intersect(StagedMic.ANSWERS)

    private fun assertNoAnswer(
        shown: Shown,
        what: String,
    ) {
        assertTrue(shown.phases.none { it in StagedMic.ANSWERS }, "$what: ${shown.phases}")
        assertTrue(shown.check.done.isEmpty(), what)
    }

    private val strings =
        FIVE_STRING_BANJO.tunings
            .first()
            .notes
            .map { it.frequency.toDouble() }

    @Test
    fun `one pluck in tune is confirmed on every string`() =
        strings.forEach {
            assertEquals(setOf(MicCheckPhase.HOLD, MicCheckPhase.IN_TUNE), answers(it, cents = 3.0), "$it Hz")
        }

    @Test
    fun `a flat or sharp string is never confirmed`() =
        strings.forEach {
            assertEquals(setOf(MicCheckPhase.CLOSE_FLAT), answers(it, cents = -17.0, plucks = 3), "$it Hz")
            assertEquals(setOf(MicCheckPhase.SHARP), answers(it, cents = 40.0, plucks = 3), "$it Hz")
        }

    @Test
    fun `any other string of the tuning is far from the tapped one`() =
        strings.indices.forEach { tapped ->
            strings.indices.filter { it != tapped }.forEach { plucked ->
                // Each a little out of tune, on the side of the tapped one.
                val towards = if (strings[plucked] > strings[tapped]) -35.0 else 35.0
                val shown = listen(strings, tapped, pluck(strings[plucked].offBy(towards), seconds = 0.8))
                assertNoAnswer(shown, "$plucked for $tapped")
                assertEquals(MicCheckPhase.FAR, shown.check.phase, "$plucked for $tapped")
            }
        }

    @Test
    fun `the plucked string is found when none is tapped`() =
        strings.indices.forEach {
            val check = listen(strings, -1, pluck(strings[it].offBy(-20.0), seconds = 0.8)).check
            assertEquals(it, check.active)
            assertEquals(MicCheckPhase.CLOSE_FLAT, check.phase, "string $it")
        }

    @Test
    fun `two strings a fifth apart are not the string an octave below them`() {
        val shared = 146.83
        val low = pluck((2 * shared).offBy(6.0), seconds = 1.2)
        val high = pluck((3 * shared).offBy(-4.0), seconds = 1.2)
        val both = DoubleArray(low.size) { low[it] + high[it] }
        assertNoAnswer(listen(listOf(shared, 3 * shared), 0, both), "with the low string tapped")
    }

    @Test
    fun `a tone above the range is no string, wherever its half or third lies`() =
        listOf(1318.51 to 659.26, 1318.51 to 439.5, 1174.7 to 293.66, 1760.0 to 440.0).forEach { (hz, target) ->
            val tone = DoubleArray(SAMPLE_RATE) { 0.15 * exp(-it * 2.0 / SAMPLE_RATE) * sin(2 * PI * hz * it / SAMPLE_RATE) }
            assertNoAnswer(listen(listOf(target), 0, tone), "$hz Hz for $target Hz")
        }

    @Test
    fun `a high string with an overwhelming octave is not the string an octave below`() =
        listOf(1148, 1561, 1825, 3071).forEach { seed ->
            property(only = seed) { random ->
                val pluck = Pluck.random(random).copy(sampleRate = SAMPLE_RATE)
                val sound = pluck.samples(SAMPLE_RATE).map { it.toDouble() }.toDoubleArray()
                assertNoAnswer(listen(listOf(pluck.hz / 2), 0, sound), "${pluck.hz} Hz")
            }
        }

    @Test
    fun `hum of the mains near a string is never a string`() =
        listOf(100.0 to 98.0, 120.0 to 123.5, 150.0 to 146.83, 200.0 to 196.0, 300.0 to 293.66).forEach { (hz, target) ->
            val hum =
                DoubleArray(2 * SAMPLE_RATE) { 0.03 * (sin(2 * PI * hz * it / SAMPLE_RATE) + 0.5 * sin(4 * PI * hz * it / SAMPLE_RATE)) }
            assertNoAnswer(listen(listOf(target), 0, hum), "$hz Hz hum, ${1200 * log2(hz / target)} cents away")
        }
}
