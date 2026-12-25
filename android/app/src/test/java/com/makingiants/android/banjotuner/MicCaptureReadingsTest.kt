package com.makingiants.android.banjotuner

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A phone whose clock and sound the test moves: sound arrives when [deliver] brings it, and [settle] waits until
 * the listening thread has worked through all of it.
 */
internal class FakePhone : MicSource {
    private val lock = ReentrantLock()
    private val changed = lock.newCondition()
    private var arrived = FloatArray(0)
    private var wanted = 0
    private var stream: Stream? = null

    @Volatile var now = 10_000.0

    /** The phone's word that this app gets no sound. */
    @Volatile var silenced = false

    /** Thrown when the microphone is opened. */
    @Volatile var failure: Exception? = null

    var opened = 0
        private set
    var closed = 0
        private set
    var mostOpen = 0
        private set
    val isOpen get() = lock.withLock { stream != null }

    override fun open(): MicStream {
        failure?.let { throw it }
        lock.withLock {
            opened++
            mostOpen = maxOf(mostOpen, opened - closed)
            arrived = FloatArray(0)
            wanted = 0
            return Stream().also { stream = it }
        }
    }

    fun deliver(samples: FloatArray) =
        lock.withLock {
            arrived += samples
            changed.signalAll()
        }

    fun settle() = await("the listening thread to wait for sound") { stream != null && wanted > arrived.size }

    fun await(
        what: String,
        condition: () -> Boolean,
    ) = lock.withLock {
        val end = System.currentTimeMillis() + 10_000
        while (!condition()) {
            assertTrue(System.currentTimeMillis() < end, "waited too long for $what")
            changed.await(5, TimeUnit.MILLISECONDS)
        }
    }

    private inner class Stream : MicStream {
        private var open = true
        override val silenced get() = this@FakePhone.silenced

        private fun takeOut(
            into: FloatArray,
            offset: Int,
            count: Int,
        ) {
            arrived.copyInto(into, offset, 0, count)
            arrived = arrived.copyOfRange(count, arrived.size)
        }

        override fun read(
            into: FloatArray,
            offset: Int,
            count: Int,
        ) = lock.withLock {
            while (open && arrived.size < count) {
                wanted = count
                changed.signalAll()
                changed.await()
            }
            if (!open) throw MicException("read returned -3")
            wanted = 0
            takeOut(into, offset, count)
        }

        override fun readWaiting(
            into: FloatArray,
            offset: Int,
            count: Int,
        ) = lock.withLock { minOf(count, arrived.size).also { takeOut(into, offset, it) } }

        override fun close() =
            lock.withLock {
                assertTrue(open, "closed twice")
                open = false
                closed++
                stream = null
                changed.signalAll()
            }
    }
}

class MicCaptureReadingsTest {
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val reports = CopyOnWriteArrayList<Throwable>()
    private val phone = FakePhone()
    private val capture = MicCapture(phone, { _, e -> reports += e }, { phone.now })
    private val low = Pluck(196.0, listOf(1.0, 0.5), listOf(0.0, 1.0), decayPerSecond = 0.0)
    private val high = low.copy(hz = 247.0)
    private val frameSize = PitchDetector(MicCapture.SAMPLE_RATE).frameSize
    private val hopMs = MicCapture.HOP * 1000.0 / MicCapture.SAMPLE_RATE

    @After
    fun tearDown() = scope.cancel()

    /** The first reading, at [FakePhone.now]. */
    private fun begin(): MicReading {
        capture.start(scope)
        phone.settle()
        phone.deliver(low.samples(frameSize))
        phone.settle()
        return capture.take().single()
    }

    private fun hop(pluck: Pluck = low) {
        phone.now += hopMs
        phone.deliver(pluck.samples(MicCapture.HOP))
        phone.settle()
    }

    private fun assertEven(readings: List<MicReading>) = readings.zipWithNext { a, b -> assertEquals(hopMs, b.at - a.at, 1e-6) }

    @Test
    fun `a slow screen loses no reading and gets them in order`() {
        val first = begin()
        repeat(MicCapture.MAX_WAITING) { hop() }
        val readings = capture.take()
        assertEquals(MicCapture.MAX_WAITING, readings.size)
        assertEven(listOf(first) + readings)
        assertEquals(emptyList(), capture.take())
    }

    @Test
    fun `a screen that stands still loses the oldest readings first`() {
        begin()
        repeat(MicCapture.MAX_WAITING + 40) { hop() }
        val readings = capture.take()
        assertEquals(MicCapture.MAX_WAITING, readings.size)
        assertEven(readings)
        assertEquals(phone.now, readings.last().at, 1e-6)
    }

    @Test
    fun `sound that comes in bursts gives every reading, evenly spaced`() {
        val first = begin()
        repeat(4) {
            phone.now += 8 * hopMs
            phone.deliver(low.samples(8 * MicCapture.HOP))
            phone.settle()
        }
        val readings = capture.take()
        assertEquals(32, readings.size)
        assertEven(listOf(first) + readings)
        assertEquals(phone.now, readings.last().at, 1e-6)
    }

    @Test
    fun `after a hiccup it goes on with the sound of now, at the time of now`() {
        val first = begin()
        phone.now += 40 * hopMs
        phone.deliver(low.samples(20 * MicCapture.HOP) + high.samples(20 * MicCapture.HOP))
        phone.settle()
        val reading = capture.take().single()
        assertEquals(247.0, reading.sound.hz, 0.5)
        assertEquals(first.at + 40 * hopMs, reading.at, 1e-6)
        hop(high)
        assertEquals(phone.now, capture.take().single().at, 1e-6)
    }

    @Test
    fun `after the microphone itself stood still, its samples are from now`() {
        begin()
        phone.now += 600
        hop()
        val reading = capture.take().single()
        assertEquals(phone.now, reading.at, 1e-6)
        hop()
        assertEven(listOf(reading) + capture.take())
    }

    @Test
    fun `no reading is from the future or earlier than the one before`() {
        begin()
        val readings = ArrayList<MicReading>()
        // The phone's samples come faster than its clock says.
        repeat(100) {
            phone.now += hopMs * (if (it % 7 == 0) 0.0 else 1.0)
            phone.deliver(low.samples(MicCapture.HOP))
            phone.settle()
            readings += capture.take()
            assertTrue(readings.last().at <= phone.now)
        }
        assertTrue(readings.zipWithNext().all { (a, b) -> a.at <= b.at })
        assertTrue(abs(readings.last().at - phone.now) < hopMs)
    }

    @Test
    fun `a new start brings no reading of the last one`() {
        begin()
        hop()
        capture.stop()
        assertEquals(emptyList(), capture.take())
        phone.await("the microphone to close") { phone.closed == 1 }
        phone.now += 5000
        assertEquals(phone.now, begin().at)
        assertTrue(reports.isEmpty())
    }
}
