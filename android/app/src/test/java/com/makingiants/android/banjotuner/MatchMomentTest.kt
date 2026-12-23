package com.makingiants.android.banjotuner

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class MatchMomentTest {
    @Test
    fun `beat slows to a stop at pitch`() {
        assertEquals(0.0, MatchMoment.beatHz(196.0, 0.0))
        assertEquals(1.135, MatchMoment.beatHz(196.0, 10.0), 0.001)
        assertEquals(4.0, MatchMoment.beatHz(293.66, 60.0))
    }

    // The same numbers are asserted in MicCheckTests.swift.
    @Test
    fun `timeline values`() {
        assertEquals(0.0, MatchMoment.width(0.0, 0.0))
        assertEquals(0.0, MatchMoment.width(100.0, 1.0))
        assertEquals(31.5201, MatchMoment.width(200.0, 0.0), 0.001)
        assertEquals(10.9561, MatchMoment.swing(125.0, 0, false), 0.001)
        assertEquals(0.55, MatchMoment.glowAlpha(260.0), 0.001)
    }

    @Test
    fun `echo reaches a neighbour when it starts to swing`() {
        (1..3).forEach { distance ->
            val arrival = 60.0 + 130 * distance
            assertEquals(distance.toDouble(), MatchMoment.echoes(arrival)[0].distance, 0.0001)
            assertEquals(0.0, MatchMoment.swing(arrival, distance, false))
            assertNotEquals(0.0, MatchMoment.swing(arrival + 30, distance, false))
        }
    }

    @Test
    fun `everything rests`() {
        val rest = MatchMoment.REST_MS
        assertEquals(MatchMoment.STRING_WIDTH, MatchMoment.width(rest, 1.0), 0.05)
        assertEquals(0.0, MatchMoment.swing(rest, 0, true))
        assertEquals(1.0, MatchMoment.wordScale(rest), 0.001)
        assertEquals(1.0, MatchMoment.check(rest))
        assertTrue(MatchMoment.echoes(rest).all { it.alpha == 0.0 })
        assertEquals(0.0, MatchMoment.wake(rest, 1, false))
        assertEquals(1.0, MatchMoment.wake(rest, 1, true))
    }
}
