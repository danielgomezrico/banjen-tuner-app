package com.makingiants.android.banjotuner

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger

/**
 * One reading of the microphone; [at] is when its last sample was heard, in the milliseconds of [MicCapture]'s
 * clock. It is counted from the samples, so readings are evenly spaced however unevenly the phone delivers them.
 * [silenced]: Android gave this app no sound then, so the silence says nothing about the room.
 */
data class MicReading(
    val sound: Sound,
    val at: Double,
    val silenced: Boolean = false,
)

/** Waits before opening the microphone again: at first quickly, then without draining the battery. */
fun micRetryDelayMs(failures: Int): Long = (100L shl (failures - 1).coerceIn(0, 5)).coerceAtMost(2000L)

/**
 * Listens to the microphone while started, and never gives up: any failure is reported and retried, and so is a
 * microphone that stands still. Keeps every reading until it is taken: the check counts how a sound begins and
 * fades from reading to reading. Call it from the main thread; the listening runs on [dispatcher].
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

        /** Louder than this is sound, whatever Android says about the microphone. */
        private const val SOUND_LEVEL = 0.0003

        /**
         * How often to look whether samples still arrive, and after how many looks without any the microphone
         * has stood still: a second, or longer at the start. Looks are counted instead of time, so a phone
         * that froze the whole app for a while does not make a working microphone look dead.
         */
        private const val LOOK_MS = 250L
        private const val STALLED_LOOKS = 4
        private const val START_LOOKS = 10

        /** Readings kept for a screen that does not take them, about 1.5 s; the oldest go first. */
        const val MAX_WAITING = 64

        /** Further behind the sound of now than this, the listening skips ahead instead of working through it. */
        const val LATE_MS = 250.0
    }

    private val detectorRate = sampleRate
    private val msPerSample = 1000.0 / sampleRate

    /**
     * The field is the main thread's. Each start has a queue of its own, which its listening thread fills and
     * the main thread empties, so a listening that is still ending cannot put old sound into a new one.
     */
    private var waitingReadings = ConcurrentLinkedQueue<MicReading>()

    /** Main thread only. */
    private var job: Job? = null

    /** Held while a stream is open: a new start waits until the last recorder has let go of the microphone. */
    private val microphone = Mutex()

    /**
     * The highest note a string of the tuning in use can sound: see [PitchDetector.highestHz]. Written by the
     * main thread, read by the listening thread.
     */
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
        val readings = ConcurrentLinkedQueue<MicReading>()
        waitingReadings = readings
        job = scope.launch(dispatcher) { microphone.withLock { keepListening(readings) } }
    }

    /** Returns at once; the microphone is released a moment later on [dispatcher], even when its read hangs. */
    fun stop() {
        job?.cancel()
        job = null
        waitingReadings = ConcurrentLinkedQueue()
    }

    private suspend fun keepListening(readings: ConcurrentLinkedQueue<MicReading>) {
        var failures = 0
        while (currentCoroutineContext().isActive) {
            try {
                listenUntilStalled(source.open(), readings) { failures = 0 }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Stopped meanwhile: the failure is only that of a microphone being let go.
                currentCoroutineContext().ensureActive()
                failures++
                if (failures == 1) errors.report("microphone", e)
            }
            delay(micRetryDelayMs(failures))
        }
    }

    /**
     * Listens until something fails or the samples stop coming. The read of a microphone that hangs cannot be
     * cancelled, only ended by closing its stream, so one coroutine reads and this one watches and closes.
     */
    private suspend fun listenUntilStalled(
        stream: MicStream,
        readings: ConcurrentLinkedQueue<MicReading>,
        onSteady: () -> Unit,
    ): Unit =
        coroutineScope {
            // Counted by the listening thread, looked at by this one.
            val reads = AtomicInteger()
            val listening =
                launch {
                    try {
                        listen(stream, readings, reads, onSteady)
                    } catch (e: Exception) {
                        // Once the stream was closed on purpose, its failing read is no news.
                        ensureActive()
                        throw e
                    }
                }
            try {
                awaitStall(reads)
                throw MicException("no samples arrive")
            } finally {
                listening.cancel()
                stream.close()
            }
        }

    private suspend fun awaitStall(reads: AtomicInteger) {
        var seen = 0
        var looks = 0
        while (looks < (if (seen == 0) START_LOOKS else STALLED_LOOKS)) {
            delay(LOOK_MS)
            val read = reads.get()
            looks = if (read == seen) looks + 1 else 0
            seen = read
        }
    }

    private suspend fun listen(
        stream: MicStream,
        readings: ConcurrentLinkedQueue<MicReading>,
        reads: AtomicInteger,
        onSteady: () -> Unit,
    ) {
        Timber.d("micCapture: listening")
        val detector = PitchDetector(detectorRate)
        val frame = FloatArray(maxOf(detector.frameSize, HOP))
        val waiting = FloatArray(HOP)
        stream.read(frame, 0, frame.size)
        reads.incrementAndGet()
        // Phones hand over sound in bursts. The time of a reading is counted from its samples, not taken
        // from when this thread got them.
        var at = now()
        var count = 0
        val silence = Silence(stream)
        while (true) {
            if (count % SILENCED_CHECK_READINGS == 0) silence.look()
            detector.highestHz = highestHz
            val sound = detector.listen(frame)
            currentCoroutineContext().ensureActive()
            silence.hear(sound.level)
            readings.add(MicReading(sound, at, silence.isForced))
            // Only this thread adds, so the size can only be too large by what it added.
            while (readings.size > MAX_WAITING) readings.poll()
            if (++count == STEADY_READINGS) onSteady()

            frame.copyInto(frame, 0, HOP)
            stream.read(frame, frame.size - HOP, HOP)
            reads.incrementAndGet()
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

    /**
     * Whether Android keeps the sound from this app. Its word counts once it holds for two looks: it can be
     * out of date for a moment while the microphone starts. And not while sound arrives anyway, as from a
     * headset's microphone that the phone's switch does not reach. Listening thread only.
     */
    private class Silence(
        private val stream: MicStream,
    ) {
        var isForced = false
            private set
        private var flagged = false
        private var mistaken = false
        private var level = 0.0

        fun look() {
            val before = flagged
            flagged = stream.silenced
            // The newest sound only: what came right after the last look can be from before the flag.
            mistaken = flagged && (mistaken || (before && level > SOUND_LEVEL))
            isForced = flagged && before && !mistaken
        }

        fun hear(level: Double) {
            this.level = level
        }
    }
}
