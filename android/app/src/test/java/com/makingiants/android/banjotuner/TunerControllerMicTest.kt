package com.makingiants.android.banjotuner

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** The controller with the real check, detector and capture, on a phone whose clock and sound the test moves. */
class TunerControllerMicTest {
    private class FakeTone : ReferenceTone {
        val played = ArrayList<Float>()
        var sounding = 0f
        override val isAudible get() = sounding > 0f

        override fun play(frequency: Float) {
            played += frequency
            sounding = frequency
        }

        override fun stop() {
            sounding = 0f
        }
    }

    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val reports = CopyOnWriteArrayList<Throwable>()
    private val phone = FakePhone()
    private val tone = FakeTone()
    private val inTune = ArrayList<Pair<Int, Boolean>>()
    private var headphones = true
    private val tuner =
        TunerController(
            tone,
            scope,
            { headphones },
            phone,
            { _, e -> reports += e },
            { string, allDone -> inTune += string to allDone },
            { phone.now },
        )
    private val targets = listOf(146.83f, 196f, 246.94f, 293.66f)
    private val hopMs = MicCapture.HOP * 1000.0 / MicCapture.SAMPLE_RATE
    private val phases = ArrayList<MicCheckPhase>()
    private val hints = ArrayList<MicHint>()

    @After
    fun tearDown() = scope.cancel()

    private fun string(
        cents: Double = 0.0,
        ms: Double = 2000.0,
    ): FloatArray =
        Pluck(196.0 * Math.pow(2.0, cents / 1200), listOf(0.6, 1.0, 0.5, 0.3), listOf(0.0, 1.0, 2.0, 0.5), decayPerSecond = 1.0)
            .samples(samples(ms))

    private fun samples(ms: Double) = (ms / 1000 * MicCapture.SAMPLE_RATE).toInt()

    private val random = Random(7)

    private fun room(ms: Double) = FloatArray(samples(ms)) { (random.nextDouble(-1.0, 1.0) * 1e-4).toFloat() }

    private fun tick() {
        tuner.tick(false)
        phases += tuner.state.phase
        hints += tuner.state.hint
    }

    /** The phone records [sound] while the screen ticks along. */
    private fun play(sound: FloatArray) {
        phone.settle()
        for (start in 0..sound.size - MicCapture.HOP step MicCapture.HOP) {
            phone.now += hopMs
            phone.deliver(sound.copyOfRange(start, start + MicCapture.HOP))
            phone.settle()
            tick()
        }
    }

    /** Time passes and the microphone brings nothing. */
    private fun wait(ms: Double) {
        val end = phone.now + ms
        while (phone.now < end) {
            phone.now += 16
            tick()
        }
    }

    private fun listenTo(
        string: Int = 1,
        onHeadphones: Boolean = true,
    ) {
        headphones = onHeadphones
        tuner.retarget(targets, string)
        tuner.turnOnMic()
    }

    private fun assertStaysClosed() {
        phone.await("the microphone to close") { !phone.isOpen }
        assertEquals(phone.opened, phone.closed)
    }

    @Test
    fun `turning the microphone on, off and denying it opens and closes it`() {
        tuner.retarget(targets, 1)
        assertEquals(MicCheckPhase.OFF, tuner.state.phase)
        tuner.turnOnMic()
        tuner.turnOnMic()
        play(room(300.0))
        assertEquals(1, phone.opened)
        assertTrue(tuner.state.listening)
        tuner.turnOffMic()
        assertStaysClosed()
        assertEquals(MicCheckPhase.OFF, tuner.state.phase)

        tuner.turnOnMic()
        play(room(300.0))
        assertEquals(2, phone.opened)
        tuner.denyMic()
        assertStaysClosed()
        assertEquals(MicCheckPhase.DENIED, tuner.state.phase)
        tuner.pause(keepString = false)
        tuner.resume()
        Thread.sleep(50)
        assertEquals(2, phone.opened)
        assertEquals(1, phone.mostOpen)
        assertTrue(reports.isEmpty())
    }

    @Test
    fun `leaving the screen releases the microphone and the tone, and coming back listens again`() {
        listenTo()
        play(room(300.0))
        assertEquals(196f, tone.sounding)
        tuner.pause(keepString = true)
        assertStaysClosed()
        assertEquals(0f, tone.sounding)
        assertEquals(1, tuner.state.selected)
        assertTrue(tuner.state.enabled)

        tuner.resume()
        play(room(300.0))
        assertEquals(2, phone.opened)
        assertEquals(196f, tone.sounding)

        tuner.pause(keepString = false)
        assertStaysClosed()
        assertEquals(-1, tuner.state.selected)
        tuner.resume()
        play(room(300.0))
        assertEquals(3, phone.opened)
        assertEquals(0f, tone.sounding)
        assertEquals(MicCheckPhase.IDLE, tuner.state.phase)
    }

    @Test
    fun `without the microphone, coming back only plays the kept string`() {
        tuner.retarget(targets, 1)
        assertEquals(196f, tone.sounding)
        tuner.pause(keepString = true)
        assertEquals(0f, tone.sounding)
        tuner.resume()
        assertEquals(196f, tone.sounding)
        tuner.pause(keepString = false)
        tuner.resume()
        assertEquals(0f, tone.sounding)
        assertEquals(0, phone.opened)
    }

    @Test
    fun `a new tuning tells the capture its highest string`() {
        tuner.retarget(targets, 0)
        assertEquals(tuner.check.highestHz, tuner.capture.highestHz)
        val before = tuner.capture.highestHz
        assertTrue(before > targets.last())
        tuner.retarget(targets.map { it * 2 }, 0)
        assertEquals(2 * before, tuner.capture.highestHz, 0.01)
    }

    @Test
    fun `a string in tune is confirmed once, and a dead microphone takes the words away but not the mark`() {
        listenTo()
        play(room(500.0) + string())
        assertEquals(listOf(1 to false), inTune)
        assertEquals(MicCheckPhase.IN_TUNE, tuner.state.phase)
        assertEquals(setOf(1), tuner.state.done)

        wait(1200.0)
        assertEquals(MicCheckPhase.UNAVAILABLE, tuner.state.phase)
        assertEquals(MicHint.NO_SOUND, tuner.state.hint)
        assertEquals(setOf(1), tuner.state.done)
        assertEquals(0, tuner.state.bars)
        assertEquals(1, inTune.size)
    }

    @Test
    fun `a microphone that is switched off is said to be, and is heard again without a touch`() {
        listenTo(onHeadphones = false)
        play(room(500.0))
        phone.silenced = true
        phases.clear()
        play(FloatArray(samples(12_000.0)))
        assertEquals(MicCheckPhase.UNAVAILABLE, tuner.state.phase)
        assertEquals(MicHint.SILENCED, tuner.state.hint)
        // Once, and not over and over.
        assertEquals(1, phases.zipWithNext().count { (a, b) -> a != b && b == MicCheckPhase.UNAVAILABLE })
        assertEquals(1, tone.played.size, "the tone started over: ${tone.played}")

        phone.silenced = false
        hints.clear()
        play(room(600.0))
        assertFalse(MicHint.NO_SOUND in hints)
        assertEquals(MicCheckPhase.WAITING, tuner.state.phase)
        assertEquals(MicHint.NONE, tuner.state.hint)
        play(string())
        assertEquals(setOf(1), tuner.state.done)
        assertTrue(reports.isEmpty())
    }

    @Test
    fun `a quiet room is not a switched off microphone`() {
        listenTo()
        play(room(8000.0))
        assertTrue(MicCheckPhase.UNAVAILABLE !in phases)
        assertEquals(setOf(MicHint.NONE), hints.toSet())
    }

    @Test
    fun `exact silence without a word from the phone is said, and changes nothing else`() {
        listenTo()
        play(FloatArray(samples(6000.0)))
        assertTrue(MicCheckPhase.UNAVAILABLE !in phases)
        assertEquals(MicHint.SILENCED, tuner.state.hint)
        assertEquals(1, hints.zipWithNext().count { (a, b) -> a != b })
        assertEquals(1, tone.played.size)
        play(room(500.0) + string())
        assertEquals(setOf(1), tuner.state.done)
    }

    @Test
    fun `a switched off microphone that then stops altogether is no longer said to be switched off`() {
        listenTo()
        phone.silenced = true
        play(FloatArray(samples(1000.0)))
        assertEquals(MicHint.SILENCED, tuner.state.hint)
        wait(500.0)
        assertEquals(MicHint.SILENCED, tuner.state.hint)
        wait(700.0)
        assertEquals(MicCheckPhase.UNAVAILABLE, tuner.state.phase)
        assertEquals(MicHint.NO_SOUND, tuner.state.hint)
    }

    @Test
    fun `coming back starts without what the phone said before`() {
        listenTo()
        phone.silenced = true
        play(FloatArray(samples(1000.0)))
        tuner.pause(keepString = true)
        phone.silenced = false
        phases.clear()
        tuner.resume()
        assertEquals(MicCheckPhase.WAITING, tuner.state.phase)
        play(room(500.0))
        assertTrue(MicCheckPhase.UNAVAILABLE !in phases)
    }

    @Test
    fun `a microphone that cannot be opened is reported once, however long the screen waits`() {
        phone.failure = MicException("busy")
        listenTo()
        repeat(20) {
            wait(500.0)
            Thread.sleep(50)
        }
        assertEquals(MicCheckPhase.UNAVAILABLE, tuner.state.phase)
        assertEquals(MicHint.NO_SOUND, tuner.state.hint)
        assertEquals(listOf("busy"), reports.map { it.message })
        phone.failure = null
        play(room(500.0) + string())
        assertEquals(setOf(1), tuner.state.done)
        assertEquals(1, reports.size)
    }

    @Test
    fun `a stream that stalls again and again is said to be too slow, and never gives wrong advice`() {
        listenTo()
        val flat = string(cents = -40.0, ms = 1200.0)
        play(room(500.0))
        repeat(8) {
            // What sounded during the stall is lost.
            play(flat.copyOfRange(0, samples(230.0)))
            wait(330.0)
            play(flat.copyOfRange(samples(560.0), samples(700.0)))
            wait(330.0)
        }
        assertTrue(MicHint.TOO_SLOW in hints)
        val wrong = setOf(MicCheckPhase.HOLD, MicCheckPhase.CLOSE_SHARP, MicCheckPhase.SHARP, MicCheckPhase.IN_TUNE)
        assertEquals(emptySet(), phases.toSet() intersect wrong)
        assertTrue(inTune.isEmpty())
    }

    @Test
    fun `a slow screen still hears the whole pluck`() {
        listenTo()
        val sound = room(500.0) + string()
        phone.settle()
        val chunk = 10 * MicCapture.HOP
        for (start in 0..sound.size - chunk step chunk) {
            repeat(10) {
                phone.now += hopMs
                phone.deliver(sound.copyOfRange(start + it * MicCapture.HOP, start + (it + 1) * MicCapture.HOP))
                phone.settle()
            }
            tick()
        }
        assertEquals(setOf(1), tuner.state.done)
        assertEquals(1, inTune.size)
    }

    @Test
    fun `the state stays the same object while nothing visible changes`() {
        listenTo()
        play(room(1500.0))
        val before = tuner.state
        val frame = tuner.frame
        repeat(60) {
            play(room(hopMs + 1))
            assertSame(before, tuner.state)
        }
        assertEquals(frame + 60, tuner.frame)
    }

    @Test
    fun `the input level is shown in steps, and is gone when the string is`() {
        listenTo()
        play(room(500.0))
        assertEquals(0, tuner.state.bars)
        val bars = ArrayList<Int>()
        val sound = string(ms = 1000.0)
        for (start in 0..sound.size - MicCapture.HOP step MicCapture.HOP) {
            play(sound.copyOfRange(start, start + MicCapture.HOP))
            bars += tuner.state.bars
        }
        assertEquals(5, bars.max())
        play(room(1500.0))
        assertEquals(0, tuner.state.bars)
    }

    @Test
    fun `on the speaker the microphone and the tone take turns, and the state says so`() {
        listenTo(onHeadphones = false)
        play(room(500.0))
        assertTrue(tuner.state.paused)
        assertEquals(MicCheckPhase.TONE, tuner.state.phase)
        play(room(MicCheck.TONE_MS))
        assertFalse(tuner.state.paused)
        assertEquals(0f, tone.sounding)
        tuner.setHeadphones(true)
        assertTrue(tuner.state.headphones)
        assertFalse(tuner.state.paused)
        assertEquals(196f, tone.sounding)
    }
}
