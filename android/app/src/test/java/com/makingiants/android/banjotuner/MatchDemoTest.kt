package com.makingiants.android.banjotuner

import com.makingiants.android.banjotuner.MatchDemo.Cue
import org.junit.Test
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MatchDemoTest {
    private val everyFrame = generateSequence(0.0) { it + 16 }.takeWhile { it < MatchDemo.LOOP_MS }.toList()

    @Test
    fun `tells the story in order, each word once`() {
        val cues = everyFrame.map(MatchDemo::cue)
        assertEquals(listOf(Cue.LOW, Cue.HIGH, Cue.RIGHT, Cue.IN_TUNE), cues.filterIndexed { i, cue -> i == 0 || cues[i - 1] != cue })
    }

    @Test
    fun `the word agrees with the side the string is drawn on`() {
        for (ms in everyFrame) {
            val pose = MatchDemo.pose(ms)
            when (MatchDemo.cue(ms)) {
                Cue.LOW -> assertTrue(pose.cents < 0)
                Cue.HIGH -> assertTrue(pose.cents >= 0)
                Cue.RIGHT -> assertTrue(abs(pose.cents) <= 8)
                Cue.IN_TUNE -> assertTrue(pose.cents == 0.0 && pose.gather == 1.0 && pose.moment >= 0)
            }
        }
    }

    @Test
    fun `the match settles before the loop starts over, unseen`() {
        assertTrue(MatchDemo.pose(MatchDemo.LOOP_MS - 350).moment >= MatchMoment.REST_MS)
        assertEquals(0.0, MatchDemo.alpha(0.0))
        assertEquals(0.0, MatchDemo.alpha(MatchDemo.LOOP_MS))
        assertEquals(1.0, MatchDemo.alpha(2000.0))
    }

    // The same numbers are asserted in MatchDemoTests.swift.
    @Test
    fun `timeline values`() {
        assertEquals(-8.0, MatchDemo.pose(1800.0).cents, 0.001)
        assertEquals(13.0, MatchDemo.pose(3900.0).cents, 0.001)
        assertEquals(0.5, MatchDemo.pose(4700.0).gather, 0.001)
    }
}
