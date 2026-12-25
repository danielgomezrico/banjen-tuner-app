package com.makingiants.android.banjotuner

import org.junit.Test
import kotlin.math.exp
import kotlin.math.pow
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MicPaceTest {
    private fun wait(
        seconds: Int,
        hearing: Boolean,
        inTune: Boolean = false,
        from: MicSessionWait = MicSessionWait(),
    ) = (1..seconds * 10).fold(from) { wait, _ -> wait.after(100, hearing, inTune) }

    @Test
    fun `without the microphone a string has its five seconds`() {
        assertFalse(wait(4, hearing = false).over)
        assertTrue(wait(SECONDS_PER_STRING, hearing = false).over)
        assertFalse(wait(60, hearing = false).offersNext)
    }

    @Test
    fun `a string that is not in tune is offered the way on, and never left by itself`() {
        assertFalse(wait(19, hearing = true).offersNext)
        val long = wait(20, hearing = true)
        assertTrue(long.offersNext)
        assertFalse(wait(600, hearing = true).over)
        val tuned = wait(1, hearing = true, inTune = true, from = long)
        assertFalse(tuned.offersNext)
        assertFalse(tuned.over)
        assertTrue(wait(2, hearing = true, inTune = true, from = tuned).over)
    }

    @Test
    fun `a session never says that nothing was heard of a string that it has read`() {
        assertTrue(wait(20, hearing = true).heardNothing)
        val read = MicSessionWait().after(100, hearing = true, inTune = false, note = true)
        val long = wait(30, hearing = true, from = read)
        assertTrue(long.offersNext)
        assertFalse(long.heardNothing)
        assertFalse(wait(30, hearing = true, from = wait(1, hearing = true, inTune = true)).heardNothing)
    }

    /** The core as the session drives it: a string is tuned when [plucked] says so, or skipped after a while. */
    private fun session(plucked: Set<Int>): MicCheck {
        val targets =
            FOUR_STRING_BANJO.tunings
                .first()
                .notes
                .map { it.frequency.toDouble() }
        val check = MicCheck()
        var now = 0.0
        check.retarget(targets, -1, now)
        check.turnOn(now)
        check.setHeadphones(true, now)
        for ((index, target) in targets.withIndex()) {
            check.select(index, target, now)
            var wait = MicSessionWait()
            while (!wait.over && !wait.offersNext) {
                repeat(4) {
                    now += 25
                    val since = (now % 3000) / 1000
                    val level = if (index in plucked) 0.1 * exp(-1.5 * since) else 0.0005
                    val hz = if (index in plucked) target * 2.0.pow(2.0 / 1200) else 0.0
                    check.hear(Sound(hz, level, if (hz > 0) listOf(Pitch(hz, 0.0)) else emptyList()), now, now)
                    check.tick(now)
                }
                wait = wait.after(100, hearing = check.phase != MicCheckPhase.UNAVAILABLE, inTune = check.phase == MicCheckPhase.IN_TUNE)
            }
        }
        return check
    }

    @Test
    fun `a session is all done only when every string was plucked in tune`() {
        assertTrue(session(setOf(0, 1, 2, 3)).allDone)
        assertEquals(setOf(0, 1, 3), session(setOf(0, 1, 3)).done)
        assertFalse(session(setOf(0, 1, 3)).allDone)
        assertEquals(emptySet(), session(emptySet()).done)
    }

    @Test
    fun `the screen stays on for three minutes after the last touch or note`() {
        val awake = MicScreenAwake()
        assertFalse(awake.isOn(listening = true, now = 0.0))
        awake.used(1000.0)
        assertTrue(awake.isOn(listening = true, now = 180_999.0))
        assertFalse(awake.isOn(listening = false, now = 2000.0))
        assertFalse(awake.isOn(listening = true, now = 181_000.0))
        awake.used(200_000.0)
        assertTrue(awake.isOn(listening = true, now = 201_000.0))
    }
}
