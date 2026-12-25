package com.makingiants.android.banjotuner

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class MicCaptureTest {
    private val crashes = CopyOnWriteArrayList<Throwable>()
    private val scope =
        CoroutineScope(
            Dispatchers.Default + SupervisorJob() + kotlinx.coroutines.CoroutineExceptionHandler { _, e -> crashes += e },
        )
    private val reports = CopyOnWriteArrayList<Throwable>()
    private val opened = AtomicInteger()
    private val closed = AtomicInteger()

    @After
    fun tearDown() = scope.cancel()

    /** Plays [pluck]; [onRead] can fail. */
    private inner class FakeStream(
        private val pluck: Pluck,
        @Volatile override var silenced: Boolean = false,
        private val onRead: (Int) -> Unit = {},
    ) : MicStream {
        @Volatile var position = 0
        private var reads = 0

        override fun read(
            into: FloatArray,
            offset: Int,
            count: Int,
        ) {
            Thread.sleep(1)
            onRead(reads++)
            pluck.samples(count, position).copyInto(into, offset)
            position += count
        }

        override fun readWaiting(
            into: FloatArray,
            offset: Int,
            count: Int,
        ) = 0

        override fun close() {
            closed.incrementAndGet()
        }
    }

    private fun pluck(hz: Double = 196.0) = Pluck(hz, listOf(0.5, 1.0, 0.5), listOf(0.0, 1.0, 2.0), decayPerSecond = 0.0)

    private fun capture(open: (Int) -> MicStream) =
        MicCapture({ open(opened.incrementAndGet()) }, { _, e -> reports += e }, { System.nanoTime() / 1e6 })

    private fun MicCapture.await(ms: Long = 5000): MicReading? {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            take().firstOrNull()?.let { return it }
            Thread.sleep(2)
        }
        return null
    }

    private fun awaitTrue(condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 5000
        while (!condition()) {
            assertTrue(System.currentTimeMillis() < end, "timed out")
            Thread.sleep(2)
        }
    }

    private fun assertHears(
        capture: MicCapture,
        hz: Double,
    ) = assertEquals(hz, assertNotNull(capture.await()).sound.hz, 0.5)

    @Test
    fun `hears the string and closes the microphone`() {
        val capture = capture { FakeStream(pluck()) }
        capture.start(scope)
        assertHears(capture, 196.0)
        capture.stop()
        awaitTrue { closed.get() == 1 }
        Thread.sleep(20)
        assertEquals(emptyList(), capture.take())
        assertTrue(reports.isEmpty() && crashes.isEmpty())
    }

    @Test
    fun `any failure is reported once and retried until it works`() =
        listOf<Throwable>(MicException("busy"), IllegalStateException("dead"), SecurityException("revoked")).forEach { failure ->
            opened.set(0)
            reports.clear()
            val capture = capture { attempt -> if (attempt < 4) throw failure else FakeStream(pluck()) }
            capture.start(scope)
            assertHears(capture, 196.0)
            capture.stop()
            assertEquals(listOf(failure), reports.toList())
            assertTrue(crashes.isEmpty())
        }

    @Test
    fun `a microphone that dies while listening is closed and opened again`() {
        val capture =
            capture { attempt ->
                FakeStream(pluck(if (attempt == 1) 196.0 else 247.0)) { if (attempt == 1 && it == 3) throw MicException("dead") }
            }
        capture.start(scope)
        awaitTrue { opened.get() == 2 }
        assertEquals(1, closed.get())
        capture.take()
        assertHears(capture, 247.0)
        assertEquals(1, reports.size)
    }

    @Test
    fun `a microphone that fails to open after the stop is no failure`() {
        val stopped = CountDownLatch(1)
        val capture =
            capture {
                stopped.await()
                throw MicException("let go")
            }
        capture.start(scope)
        awaitTrue { opened.get() == 1 }
        capture.stop()
        stopped.countDown()
        Thread.sleep(50)
        assertTrue(reports.isEmpty() && crashes.isEmpty())
        assertEquals(1, opened.get())
    }

    @Test
    fun `failing right after every start counts as one failure`() {
        val capture = capture { FakeStream(pluck()) { if (it == 2) throw MicException("flaky") } }
        capture.start(scope)
        awaitTrue { opened.get() == 4 }
        assertEquals(1, reports.size)
    }

    @Test
    fun `silence that Android forces on the app is marked, for as long as it lasts`() {
        val stream = FakeStream(pluck().copy(level = 0.0), silenced = true)
        val capture = capture { stream }
        capture.start(scope)
        awaitTrue { capture.take().any { it.silenced } }
        stream.silenced = false
        awaitTrue { capture.take().any { !it.silenced } }
        assertTrue(reports.isEmpty())
    }

    @Test
    fun `the first readings are not silenced by a word that is already out of date`() {
        var stream: FakeStream? = null
        val capture =
            capture {
                FakeStream(pluck().copy(level = 0.0), silenced = true) { if (it == 5) stream!!.silenced = false }.also { stream = it }
            }
        capture.start(scope)
        val readings = ArrayList<MicReading>()
        awaitTrue { readings.addAll(capture.take()) && readings.size > 40 }
        assertTrue(readings.none { it.silenced })
    }

    @Test
    fun `sound that arrives anyway is heard, whatever Android says about the microphone`() {
        val capture = capture { FakeStream(pluck(), silenced = true) }
        capture.start(scope)
        val readings = ArrayList<MicReading>()
        awaitTrue { readings.addAll(capture.take()) && readings.size > 60 }
        assertTrue(readings.takeLast(30).none { it.silenced })
        assertEquals(196.0, readings.last().sound.hz, 0.5)
    }

    @Test
    fun `exact silence without a word from Android is delivered, for the check to say so`() {
        val capture = capture { FakeStream(pluck().copy(level = 0.0)) }
        capture.start(scope)
        val reading = assertNotNull(capture.await())
        assertEquals(0.0, reading.sound.level)
        assertTrue(!reading.silenced)
    }

    @Test
    fun `keeps up with the sound several times over`() {
        val detector = PitchDetector(MicCapture.SAMPLE_RATE)
        val samples = pluck().samples(detector.frameSize)
        repeat(200) { detector.listen(samples) }
        val start = System.nanoTime()
        repeat(100) { assertTrue(abs(detector.listen(samples).hz - 196) < 1) }
        val msPerReading = (System.nanoTime() - start) / 1e8
        assertTrue(msPerReading < 10, "$msPerReading ms for 23 ms of sound")
    }

    @Test
    fun `retries quickly, then calms down`() {
        assertEquals(listOf(100L, 200L, 400L, 800L, 1600L, 2000L, 2000L), (1..7).map(::micRetryDelayMs))
        assertEquals(2000L, micRetryDelayMs(Int.MAX_VALUE))
    }
}
