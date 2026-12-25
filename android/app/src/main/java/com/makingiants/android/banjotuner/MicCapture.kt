package com.makingiants.android.banjotuner

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import timber.log.Timber
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * One reading of the microphone; [at] is when its last sample was heard, in the milliseconds of [MicCapture]'s
 * clock. It is counted from the samples, so readings are evenly spaced however unevenly the phone delivers them.
 */
data class MicReading(
    val sound: Sound,
    val at: Double,
)

/** Waits before opening the microphone again: at first quickly, then without draining the battery. */
fun micRetryDelayMs(failures: Int): Long = (100L shl (failures - 1).coerceIn(0, 5)).coerceAtMost(2000L)

/**
 * Listens to the microphone while started, and never gives up: any failure is reported and retried.
 * Keeps every reading until it is taken: the check counts how a sound begins and fades from reading to reading.
 */
class MicCapture(
    private val source: MicSource,
    private val errors: ErrorReporter,
    private val now: () -> Double,
    sampleRate: Int = SAMPLE_RATE,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    companion object {
        const val SAMPLE_RATE = 44100

        /** New samples per reading, about 23 ms. */
        const val HOP = 1024

        /** Readings, about a second, after which an earlier failure is over. */
        private const val STEADY_READINGS = 43
        private const val SILENCED_CHECK_READINGS = 10

        /** Readings kept for a screen that does not take them, about 1.5 s; the oldest go first. */
        const val MAX_WAITING = 64

        /** Further behind the sound of now than this, the listening skips ahead instead of working through it. */
        const val LATE_MS = 250.0
    }

    private val detectorRate = sampleRate
    private val msPerSample = 1000.0 / sampleRate
    private val waitingReadings = ConcurrentLinkedQueue<MicReading>()
    private var job: Job? = null

    /** The highest note a string of the tuning in use can sound: see [PitchDetector.highestHz]. */
    @Volatile
    var highestHz = Double.MAX_VALUE

    /** The readings since the last call, oldest first. */
    fun take(): List<MicReading> {
        var first = waitingReadings.poll() ?: return emptyList()
        val taken = ArrayList<MicReading>()
        while (true) {
            taken += first
            first = waitingReadings.poll() ?: return taken
        }
    }

    fun start(scope: CoroutineScope) {
        if (job?.isActive == true) return
        waitingReadings.clear()
        job = scope.launch(dispatcher) { keepListening() }
    }

    fun stop() {
        job?.cancel()
        job = null
        waitingReadings.clear()
    }

    private fun keep(reading: MicReading) {
        waitingReadings.add(reading)
        // Only this thread adds, so the size can only be too large by what it added.
        while (waitingReadings.size > MAX_WAITING) waitingReadings.poll()
    }

    private suspend fun keepListening() {
        var failures = 0
        while (currentCoroutineContext().isActive) {
            try {
                source.open().use { stream -> listen(stream) { failures = 0 } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failures++
                if (failures == 1) errors.report("microphone", e)
            }
            delay(micRetryDelayMs(failures))
        }
    }

    private suspend fun listen(
        stream: MicStream,
        onSteady: () -> Unit,
    ) {
        Timber.d("micCapture: listening")
        val detector = PitchDetector(detectorRate)
        val frame = FloatArray(maxOf(detector.frameSize, HOP))
        val waiting = FloatArray(HOP)
        stream.read(frame, 0, frame.size)
        // Phones hand over sound in bursts. The time of a reading is counted from its samples, not taken
        // from when this thread got them.
        var at = now()
        var readings = 0
        var silenced = false
        while (true) {
            if (readings % SILENCED_CHECK_READINGS == 0) silenced = stream.silenced
            detector.highestHz = highestHz
            val sound = detector.listen(frame)
            currentCoroutineContext().ensureActive()
            if (!silenced) keep(MicReading(sound, at))
            if (++readings == STEADY_READINGS) onSteady()

            frame.copyInto(frame, 0, HOP)
            stream.read(frame, frame.size - HOP, HOP)
            at += HOP * msPerSample
            if (now() - at > LATE_MS) {
                // After a hiccup, catch up with the sound of now instead of working through the backlog.
                while (true) {
                    val more = stream.readWaiting(waiting, 0, HOP)
                    if (more == 0) break
                    frame.copyInto(frame, 0, more)
                    waiting.copyInto(frame, frame.size - more, 0, more)
                    at += more * msPerSample
                    if (more < HOP) break
                }
                // Nothing waited: the microphone itself stood still, and its samples are from now.
                if (now() - at > LATE_MS) at = now()
            }
            // The two clocks drift apart slowly; no sample is from the future.
            at = minOf(at, now())
        }
    }
}
