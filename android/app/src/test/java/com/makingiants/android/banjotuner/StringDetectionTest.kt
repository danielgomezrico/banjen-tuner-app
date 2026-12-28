package com.makingiants.android.banjotuner

import org.junit.Test
import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.pow
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** From raw samples to the named string, in the scenes where the wrong one could be named. Mirrors StringDetectionTests.swift. */
class StringDetectionTest {
    private companion object {
        const val HOP_MS = MicCapture.HOP * 1000.0 / 44100
        const val SECOND = 44100
    }

    private val openG = FIVE_STRING_BANJO.tunings.first()
    private val advice =
        setOf(
            MicCheckPhase.FLAT,
            MicCheckPhase.CLOSE_FLAT,
            MicCheckPhase.HOLD,
            MicCheckPhase.CLOSE_SHARP,
            MicCheckPhase.SHARP,
            MicCheckPhase.IN_TUNE,
        )

    private fun Tuning.hz() = notes.map { it.frequency.toDouble() }

    private fun string(
        hz: Double,
        seed: Int = 1,
        fundamental: Double = 0.6,
    ) = Pluck(
        hz = hz,
        harmonics = listOf(fundamental, 1.0, 0.6, 0.35, 0.25, 0.15),
        phases = Random(seed).let { r -> List(6) { r.between(0.0, 6.28) } },
        noise = 0.02,
    )

    private fun together(vararg sounds: FloatArray) =
        FloatArray(sounds.minOf { it.size }) { i -> sounds.sumOf { it[i].toDouble() }.toFloat() }

    private var lastPhase = MicCheckPhase.OFF

    /** Milliseconds of advice given for each string from [after] ms on; [selected] -1 lets the check find the string. */
    private fun advised(
        tuning: Tuning,
        samples: FloatArray,
        selected: Int = -1,
        after: Double = 0.0,
    ): Map<String, Double> {
        val detector = PitchDetector()
        val check = MicCheck()
        check.retarget(tuning.hz(), selected, 0.0)
        check.turnOn(0.0)
        val shown = mutableMapOf<String, Double>()
        var now = 0.0
        for (start in 0..samples.size - detector.frameSize step MicCapture.HOP) {
            val at = (start + detector.frameSize) * 1000.0 / 44100
            check.hear(detector.listen(samples.copyOfRange(start, start + detector.frameSize)), at, at)
            now = at
            while (now < at + HOP_MS) {
                check.tick(now)
                lastPhase = check.phase
                if (now >= after && check.phase in advice) shown.merge(tuning.notes[check.active].name, 8.0, Double::plus)
                now += 8
            }
        }
        return shown
    }

    private fun pairs(tuning: Tuning) =
        tuning.notes.indices.flatMap { a ->
            tuning.notes.indices
                .filter { it != a }
                .map { a to it }
        }

    @Test
    fun `two strings struck together never name a third`() =
        ALL_INSTRUMENTS.flatMap { it.tunings }.forEach { tuning ->
            pairs(tuning).filter { (a, b) -> a < b }.forEach { (a, b) ->
                val hz = tuning.hz()
                val named = advised(tuning, together(string(hz[a]).samples(SECOND / 2), string(hz[b], seed = 2).samples(SECOND / 2))).keys
                val struck = setOf(tuning.notes[a].name, tuning.notes[b].name)
                assertTrue(struck.containsAll(named), "${tuning.name}: $struck named $named")
            }
        }

    @Test
    fun `a string plucked while another rings is named`() {
        val hz = openG.hz()
        // An octave above a ringing string adds nothing but overtones that string has too.
        pairs(openG).filter { (a, b) -> abs(hz[b] / hz[a] - 2) > 0.02 }.forEach { (a, b) ->
            val before = string(hz[a]).copy(decayPerSecond = 1.0, level = 0.12)
            val ringing = before.samples(2 * SECOND)
            val plucked = string(hz[b], seed = 2).samples(SECOND)
            for (i in plucked.indices) ringing[SECOND + i] = ringing[SECOND + i] + plucked[i]
            val shown = advised(openG, ringing, after = 1100.0)
            val name = openG.notes[b].name
            assertTrue((shown[name] ?: 0.0) > 200, "${openG.notes[a].name} rings, $name plucked: $shown")
        }
    }

    /** The pitch heard in every reading from [after] ms on, in cents from [hz]. */
    private fun heard(
        samples: FloatArray,
        hz: Double,
        after: Double,
    ): List<Double> {
        val detector = PitchDetector()
        return (0..samples.size - detector.frameSize step MicCapture.HOP)
            .map { (it + detector.frameSize) * 1000.0 / 44100 to detector.listen(samples.copyOfRange(it, it + detector.frameSize)).hz }
            .filter { (at, heard) -> at >= after && heard > 0 }
            .map { (_, heard) -> 1200 * log2(heard / hz) }
    }

    @Test
    fun `a string that still rings does not pull the pitch of the next one`() {
        val c3 = noteFrequency(48).toDouble()
        val scene = string(noteFrequency(59).toDouble()).copy(decayPerSecond = 0.8).samples(5 * SECOND / 2)
        val harmonics = listOf(0.4, 0.44, 0.24, 0.2, 0.01, 0.2)
        val plucked = string(c3, seed = 2).copy(harmonics = harmonics, decayPerSecond = 2.0).samples(3 * SECOND / 2)
        for (i in plucked.indices) scene[SECOND + i] = scene[SECOND + i] + plucked[i]
        val cents = heard(scene, c3, after = 1200.0)
        assertTrue(cents.size > 30, "only ${cents.size} readings")
        cents.forEach { assertEquals(0.0, it, 8.0, "$cents") }
    }

    @Test
    fun `a neighbour that fades away does not turn the string into a lower one`() =
        listOf(62 to 55, 67 to 60, 69 to 62).forEach { (rang, plucked) ->
            val hz = noteFrequency(plucked).toDouble()
            val scene = string(noteFrequency(rang).toDouble()).copy(level = 0.012, decayPerSecond = 1.0).samples(5 * SECOND / 2)
            val harmonics = listOf(0.4, 0.44, 0.24, 0.2, 0.01, 0.2)
            val next = string(hz, seed = 2).copy(harmonics = harmonics).samples(3 * SECOND / 2)
            for (i in next.indices) scene[SECOND + i] = scene[SECOND + i] + next[i]
            val cents = heard(scene, hz, after = 1200.0)
            assertTrue(cents.size > 30, "only ${cents.size} readings")
            cents.forEach { assertEquals(0.0, it, 8.0, "$rang then $plucked: $cents") }
        }

    @Test
    fun `going back to a string that still rings is noticed`() {
        val hz = openG.hz()
        listOf(2 to 3, 3 to 4, 3 to 2, 1 to 3, 2 to 1).forEach { (first, second) ->
            (1..6).forEach { seed ->
                val scene = string(hz[first], seed = seed * 10 + 1).copy(decayPerSecond = 1.0).samples(5 * SECOND / 2)
                listOf(second to 1.0, first to 1.6).forEachIndexed { index, (string, at) ->
                    val plucked = string(hz[string], seed = seed * 10 + 2 + index).samples(9 * SECOND / 10)
                    val from = (at * SECOND).toInt()
                    for (i in plucked.indices) scene[from + i] = scene[from + i] + plucked[i]
                }
                val shown = advised(openG, scene, after = 1750.0)
                val name = openG.notes[first].name
                assertTrue((shown[name] ?: 0.0) > 300, "back to $name from ${openG.notes[second].name}, seed $seed: $shown")
            }
        }
    }

    @Test
    fun `moving on from another string gives no advice for the pitches between`() =
        pairs(openG).forEach { (rang, tapped) ->
            val hz = openG.hz()
            val check = MicCheck()
            check.retarget(hz, tapped, 0.0)
            check.turnOn(0.0)
            (1..40).forEach {
                val now = it * 23.0
                check.hear(Sound(hz[if (it < 20) rang else tapped], 0.1 - it * 0.001), now, now)
                check.tick(now)
                assertTrue(
                    check.phase != MicCheckPhase.FLAT && check.phase != MicCheckPhase.SHARP,
                    "${openG.notes[rang].name} then ${openG.notes[tapped].name}: ${check.phase} at ${check.cents}",
                )
            }
        }

    @Test
    fun `an out of tune neighbour is never taken for the tapped string`() =
        ALL_INSTRUMENTS.flatMap { it.tunings }.forEach { tuning ->
            pairs(tuning).forEach { (tapped, plucked) ->
                listOf(-60.0, 0.0, 60.0).forEach { cents ->
                    val sound = Sound(tuning.hz()[plucked] * 2.0.pow(cents / 1200), 0.1)
                    val check = MicCheck()
                    check.retarget(tuning.hz(), tapped, 0.0)
                    check.turnOn(0.0)
                    (1..30).forEach {
                        check.hear(sound, it * 23.0, it * 23.0)
                        check.tick(it * 23.0)
                        assertTrue(
                            check.phase !in advice,
                            "${tuning.name}: ${tuning.notes[tapped].name} tapped, ${tuning.notes[plucked].name} at $cents: ${check.phase}",
                        )
                    }
                }
            }
        }

    @Test
    fun `a string with a faint fundamental is not the string an octave up`() =
        listOf(146.83, 196.0, 130.81).forEach { hz ->
            (1..20).forEach { seed ->
                val r = Random(seed)
                val pluck =
                    Pluck(hz, listOf(0.03, 3.0, 0.15, 0.5, 0.05, 0.3), List(6) { r.between(0.0, 6.28) }, noise = 0.05)
                val heard = PitchDetector().listen(pluck.samples(4096, seed = seed)).hz
                assertEquals(0.0, 1200 * log2(heard / hz), 5.0, "$hz Hz, seed $seed: $heard")
            }
        }

    @Test
    fun `a steady hum is not a string`() =
        listOf(120.0, 150.0, 200.0, 240.0, 300.0).forEach { hz ->
            val hum = Pluck(hz, listOf(1.0, 0.4, 0.2), listOf(0.0, 1.0, 2.0), level = 0.01, noise = 0.05, decayPerSecond = 0.0)
            assertEquals(emptyMap(), advised(openG, hum.samples(4 * SECOND), after = 2000.0), "$hz Hz")
        }

    @Test
    fun `a string plucked over a hum is still named`() {
        val hum = Pluck(200.0, listOf(1.0, 0.4), listOf(0.0, 1.0), level = 0.005, decayPerSecond = 0.0).samples(4 * SECOND)
        val plucked = string(openG.hz()[4]).samples(SECOND)
        for (i in plucked.indices) hum[3 * SECOND + i] = hum[3 * SECOND + i] + plucked[i]
        assertTrue((advised(openG, hum, after = 3000.0)["D4"] ?: 0.0) > 300)
    }

    @Test
    fun `each string of a real tenor banjo is named and confirmed, tapped or not`() {
        val tuning = FOUR_STRING_BANJO.tunings[1]
        listOf(98.0, 146.83, 220.0, 329.63).forEachIndexed { index, hz ->
            listOf(0.6, 0.1).forEach { fundamental ->
                listOf(-1, index).forEach { selected ->
                    val samples = string(hz, fundamental = fundamental).samples(3 * SECOND / 2)
                    assertEquals(setOf(tuning.notes[index].name), advised(tuning, samples, selected).keys, "$hz Hz, tapped $selected")
                    assertEquals(MicCheckPhase.IN_TUNE, lastPhase, "$hz Hz, tapped $selected")
                }
            }
        }
    }
}
