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
import java.util.concurrent.atomic.AtomicReference

/** One reading of the microphone; [at] is when its last sample arrived, in the milliseconds of [MicCapture]'s clock. */
data class MicReading(
    val sound: Sound,
    val at: Double,
)

/** Waits before opening the microphone again: at first quickly, then without draining the battery. */
fun micRetryDelayMs(failures: Int): Long = (100L shl (failures - 1).coerceIn(0, 5)).coerceAtMost(2000L)

/**
 * Listens to the microphone while started, and never gives up: any failure is reported and retried.
 * Keeps only the newest reading, so a busy screen skips readings instead of falling behind.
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
    }

    private val detectorRate = sampleRate
    private val latest = AtomicReference<MicReading?>()
    private var job: Job? = null

    /** The newest reading since the last call, if any. */
    fun take(): MicReading? = latest.getAndSet(null)

    fun start(scope: CoroutineScope) {
        if (job?.isActive == true) return
        latest.set(null)
        job = scope.launch(dispatcher) { keepListening() }
    }

    fun stop() {
        job?.cancel()
        job = null
        latest.set(null)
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
        var readings = 0
        var silenced = false
        while (true) {
            if (readings % SILENCED_CHECK_READINGS == 0) silenced = stream.silenced
            val at = now()
            val sound = detector.listen(frame)
            currentCoroutineContext().ensureActive()
            if (!silenced) latest.set(MicReading(sound, at))
            if (++readings == STEADY_READINGS) onSteady()

            frame.copyInto(frame, 0, HOP)
            stream.read(frame, frame.size - HOP, HOP)
            // After a hiccup, catch up with the sound of now instead of working through the backlog.
            while (true) {
                val more = stream.readWaiting(waiting, 0, HOP)
                if (more == 0) break
                frame.copyInto(frame, 0, more)
                waiting.copyInto(frame, frame.size - more, 0, more)
                if (more < HOP) break
            }
        }
    }
}
