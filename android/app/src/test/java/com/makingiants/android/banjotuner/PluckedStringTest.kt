package com.makingiants.android.banjotuner

import org.junit.Test
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.assertEquals

/** From raw samples to the verdict: a decaying, harmonic-rich pluck in a slightly noisy room. */
class PluckedStringTest {
    private companion object {
        const val SAMPLE_RATE = 44100
        const val BUFFER = 4096
    }

    private fun pluck(
        hz: Double,
        seconds: Double,
    ): FloatArray {
        val noise = Random(7)
        return FloatArray((seconds * SAMPLE_RATE).toInt()) { n ->
            val t = n.toDouble() / SAMPLE_RATE
            val tone = (1..6).sumOf { k -> sin(2 * PI * hz * k * t + k) * exp(-t * (1.2 + 0.6 * k)) / k }
            (0.15 * tone + 0.002 * (noise.nextDouble() * 2 - 1)).toFloat()
        }
    }

    private fun verdict(
        targetHz: Double,
        cents: Double,
        plucks: Int = 1,
    ): MicCheck {
        val detector = PitchDetector(SAMPLE_RATE)
        val check = MicCheck(stringCount = 4)
        var now = 0.0
        check.turnOn(now)
        check.select(0, targetHz, now)
        repeat(plucks) {
            val samples = pluck(targetHz * 2.0.pow(cents / 1200), seconds = 1.5)
            for (start in 0..samples.size - BUFFER step BUFFER) {
                val end = now + BUFFER * 1000.0 / SAMPLE_RATE
                while (now < end) {
                    now += 16
                    check.tick(now)
                }
                check.hear(detector.detectPitch(samples.copyOfRange(start, start + BUFFER)), 0.05, now)
            }
        }
        check.tick(now)
        return check
    }

    private val strings =
        FIVE_STRING_BANJO.tunings
            .first()
            .notes
            .map { it.frequency.toDouble() }

    @Test
    fun `one pluck in tune is confirmed on every string`() =
        strings.forEach { assertEquals(MicCheckPhase.IN_TUNE, verdict(it, cents = 3.0).phase, "$it Hz") }

    @Test
    fun `a flat or sharp string is never confirmed`() =
        strings.forEach {
            assertEquals(MicCheckPhase.CLOSE_FLAT, verdict(it, cents = -17.0, plucks = 3).phase, "$it Hz")
            assertEquals(MicCheckPhase.SHARP, verdict(it, cents = 40.0, plucks = 3).phase, "$it Hz")
        }
}
