package com.makingiants.android.banjotuner

import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A microphone whose read hangs. These tests wait in real time, as the capture does. */
class MicCaptureWatchdogTest {
    private val crashes = CopyOnWriteArrayList<Throwable>()
    private val scope =
        CoroutineScope(Dispatchers.Default + SupervisorJob() + CoroutineExceptionHandler { _, e -> crashes += e })
    private val reports = CopyOnWriteArrayList<Throwable>()
    private val phone = FakePhone()
    private val capture = MicCapture(phone, { _, e -> reports += e }, { System.nanoTime() / 1e6 })
    private val sound =
        Pluck(196.0, listOf(1.0, 0.5), listOf(0.0, 1.0), decayPerSecond = 0.0)
            .samples(PitchDetector(MicCapture.SAMPLE_RATE).frameSize)

    @After
    fun tearDown() {
        scope.cancel()
        assertTrue(crashes.isEmpty(), "$crashes")
    }

    private fun begin() {
        capture.start(scope)
        phone.settle()
        phone.deliver(sound)
        phone.settle()
        assertEquals(1, capture.take().size)
    }

    private fun msUntil(condition: () -> Boolean): Double {
        val start = System.nanoTime()
        phone.await("the capture to notice", condition)
        return (System.nanoTime() - start) / 1e6
    }

    @Test
    fun `a microphone that stands still is closed, reported once and opened again`() {
        begin()
        val ms = msUntil { phone.closed == 1 }
        assertTrue(ms in 750.0..2500.0, "$ms ms")
        phone.settle()
        assertEquals(2, phone.opened)
        assertEquals(listOf("no samples arrive"), reports.map { it.message })
        phone.deliver(sound)
        phone.settle()
        assertEquals(
            196.0,
            capture
                .take()
                .single()
                .sound.hz,
            0.5,
        )
        assertEquals(1, phone.mostOpen)
    }

    @Test
    fun `a microphone that never starts gets longer, and is still reported only once`() {
        capture.start(scope)
        val ms = msUntil { phone.closed == 1 }
        assertTrue(ms in 2400.0..4500.0, "$ms ms")
        msUntil { phone.closed == 2 }
        assertEquals(1, reports.size)
    }

    @Test
    fun `stopping closes a microphone that hangs, and is no failure`() {
        begin()
        capture.stop()
        val ms = msUntil { phone.closed == 1 }
        assertTrue(ms < 500, "$ms ms")
        Thread.sleep(300)
        assertEquals(1, phone.opened)
        assertTrue(reports.isEmpty())
    }

    @Test
    fun `starting again and again never holds two microphones`() {
        repeat(200) {
            capture.start(scope)
            if (it % 3 == 0) phone.await("the microphone") { phone.isOpen }
            capture.stop()
        }
        capture.start(scope)
        // The last microphone may still be closing, so the first sound can be lost with it.
        phone.await("a reading") {
            phone.deliver(sound)
            capture.take().isNotEmpty()
        }
        assertEquals(1, phone.mostOpen)
        assertEquals(1, phone.opened - phone.closed)
        assertTrue(reports.isEmpty(), "$reports")
    }

    @Test
    fun `the end of the screen closes a microphone that hangs`() {
        begin()
        scope.cancel()
        msUntil { phone.closed == 1 }
        assertTrue(reports.isEmpty())
    }
}
