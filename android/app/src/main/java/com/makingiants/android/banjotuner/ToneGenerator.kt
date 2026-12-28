package com.makingiants.android.banjotuner

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

const val TONE_SAMPLE_RATE = 44100

// Fade duration: 200ms/20-step ramp. Each step is 10ms, well above Android's
// ~4ms timer floor, ensuring the ramp completes reliably. 200ms covers the
// hardware cold-start transient window (50–200ms) so the tone is silent when
// the amplifier is noisy. The 200ms attack/release is imperceptible as a
// "ramp" but eliminates the CRSHSHHH noise on all tested devices.
private const val FADE_DURATION_MS = 200L
private const val FADE_STEPS = 20

// Amplitude scale: 0.7 = -3 dBFS. Leaves headroom for OEM DSP effects
// (loudness enhancers, equalizers) in the hardware audio pipeline.
internal const val AMPLITUDE_SCALE = 0.7f

// Warm-up track buffer: 4096 frames at 44100 Hz = ~93ms per write() call.
// Short enough to stay responsive to release(), long enough to avoid
// excessive CPU wake-ups.
private const val WARM_BUFFER_FRAMES = 4096

// A phone speaker hardly plays a pure tone this low; its overtones let the ear hear the pitch anyway.
private const val LOW_TONE_HZ = 115f
private val PURE_TONE = listOf(1.0)
private val LOW_TONE = listOf(0.3, 0.3, 0.2, 0.2)

fun generateToneSamples(
    frequency: Float,
    sampleRate: Int,
    numSamples: Int,
): ShortArray {
    val samples = ShortArray(numSamples)
    val twoPiF = 2.0 * PI * frequency
    val overtones = if (frequency < LOW_TONE_HZ) LOW_TONE else PURE_TONE
    for (i in 0 until numSamples) {
        val t = i.toDouble() / sampleRate
        var value = 0.0
        overtones.forEachIndexed { index, strength -> value += strength * sin(twoPiF * (index + 1) * t) }
        samples[i] = (value * Short.MAX_VALUE * AMPLITUDE_SCALE).toInt().toShort()
    }
    return samples
}

fun calculateLoopSampleCount(
    frequency: Float,
    sampleRate: Int,
): Int {
    if (frequency <= 0f) return sampleRate
    val samplesPerCycle = sampleRate.toFloat() / frequency
    val cycles = (sampleRate / samplesPerCycle).roundToInt()
    val nominal = (cycles * samplesPerCycle).roundToInt()
    val halfPeriod = maxOf(1, (samplesPerCycle / 2).toInt())
    val twoPiFOverFs = 2.0 * PI * frequency / sampleRate
    // Minimize 1-cos instead of |sin|: cos=1 only at complete cycles, while |sin|=0
    // at both complete AND half cycles. A half-cycle boundary reverses waveform phase
    // on every loop restart, causing an audible thump.
    return (nominal - halfPeriod..nominal + halfPeriod).minByOrNull { n ->
        if (n <= 0) Double.MAX_VALUE else (1.0 - cos(twoPiFOverFs * n))
    } ?: nominal
}

class ToneGenerator(
    errors: ErrorReporter,
) {
    private val scope =
        CoroutineScope(
            Dispatchers.Default + SupervisorJob() + CoroutineExceptionHandler { _, error -> errors.report("tone", error) },
        )
    private val trackMutex = Mutex()
    private var audioTrack: AudioTrack? = null
    private var activeJob: Job? = null

    // Silent keep-alive track — keeps the audio hardware path active so that
    // play() never triggers a cold-start transient (CRSHSHHH noise).
    // Runs at volume 0 for the lifetime of this ToneGenerator instance.
    private val warmTrack: AudioTrack = buildWarmTrack()
    private val warmJob: Job

    init {
        warmTrack.play()
        warmJob =
            scope.launch(Dispatchers.IO) {
                val silence = ShortArray(WARM_BUFFER_FRAMES) // zero-filled by JVM
                while (isActive) {
                    val written = warmTrack.write(silence, 0, silence.size)
                    if (written <= 0) break // error or track released
                }
            }
    }

    val isPlaying: Boolean
        get() = audioTrack?.playState == AudioTrack.PLAYSTATE_PLAYING

    /** Also true while a tone starts, fades out or drains from the hardware, even one already replaced. */
    val isAudible: Boolean
        get() =
            isPlaying ||
                scope.coroutineContext.job.children
                    .any { it !== warmJob && !it.isCompleted }

    /**
     * Begin playing a tone at [frequency] Hz with a short fade-in.
     * If a tone is already playing it fades out first. Safe to call from the main thread.
     */
    fun play(frequency: Float) {
        activeJob?.cancel()
        Timber.d("play: freq=%fHz replacing=%b", frequency, audioTrack != null)
        activeJob =
            scope.launch {
                fadeOutAndRelease()
                if (!isActive) return@launch

                val loopSamples = calculateLoopSampleCount(frequency, TONE_SAMPLE_RATE)
                val samples = generateToneSamples(frequency, TONE_SAMPLE_RATE, loopSamples)
                val bufferSize = loopSamples * 2
                val minBuf =
                    AudioTrack.getMinBufferSize(
                        TONE_SAMPLE_RATE,
                        AudioFormat.CHANNEL_OUT_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                    )
                val track =
                    AudioTrack
                        .Builder()
                        .setAudioAttributes(
                            AudioAttributes
                                .Builder()
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                                .build(),
                        ).setAudioFormat(
                            AudioFormat
                                .Builder()
                                .setSampleRate(TONE_SAMPLE_RATE)
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                                .build(),
                        ).setBufferSizeInBytes(bufferSize.coerceAtLeast(minBuf))
                        .setTransferMode(AudioTrack.MODE_STATIC)
                        .build()

                track.write(samples, 0, samples.size)
                track.setLoopPoints(0, loopSamples, -1)

                if (!isActive) {
                    track.release()
                    return@launch
                }

                track.setVolume(0f)
                track.play()

                trackMutex.withLock { audioTrack = track }

                fadeIn(track)
                Timber.d(
                    "play: fade-in complete freq=%fHz loopSamples=%d bufferSize=%d",
                    frequency,
                    loopSamples,
                    bufferSize.coerceAtLeast(minBuf),
                )
            }
    }

    /**
     * Stop the currently playing tone with a short fade-out to avoid a click.
     * Safe to call from the main thread — returns immediately.
     */
    fun stop() {
        Timber.d("stop: wasPlaying=%b", isPlaying)
        activeJob?.cancel()
        activeJob =
            scope.launch {
                fadeOutAndRelease()
            }
    }

    /**
     * Release all resources. Call when this ToneGenerator will no longer be used.
     */
    fun release() {
        activeJob?.cancel()
        warmJob.cancel()
        scope.cancel()
        // Cancel the write loop before stopping/releasing to avoid
        // writing into a released track.
        warmTrack.stop()
        warmTrack.release()
    }

    private suspend fun fadeOutAndRelease() {
        val track =
            trackMutex.withLock {
                audioTrack.also { audioTrack = null }
            } ?: return

        Timber.d("fadeOutAndRelease: track playing=%b", track.playState == AudioTrack.PLAYSTATE_PLAYING)
        withContext(NonCancellable) {
            if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                fadeOut(track)
            }
            track.setVolume(0f)
            // 300ms drain (was 150ms). 2x safety margin over worst-case HAL buffer
            // latency. Volume is already 0 during this window so no audio is heard.
            delay(300L)
            runCatching { track.stop() }
            track.release()
            Timber.d("fadeOutAndRelease: track released")
        }
    }

    // delay() is a cancellation-cooperative suspend point — it throws
    // CancellationException when the parent coroutine is cancelled, so
    // no explicit isActive check is needed inside these loops.

    private suspend fun fadeOut(track: AudioTrack) {
        val stepDelayMs = FADE_DURATION_MS / FADE_STEPS
        for (step in FADE_STEPS downTo 0) {
            track.setVolume(step.toFloat() / FADE_STEPS)
            if (step > 0) delay(stepDelayMs)
        }
    }

    private suspend fun fadeIn(track: AudioTrack) {
        val stepDelayMs = FADE_DURATION_MS / FADE_STEPS
        for (step in 0..FADE_STEPS) {
            track.setVolume(step.toFloat() / FADE_STEPS)
            if (step < FADE_STEPS) delay(stepDelayMs)
        }
    }

    private fun buildWarmTrack(): AudioTrack {
        val bufferBytes = WARM_BUFFER_FRAMES * 2 // 16-bit = 2 bytes per frame
        val minBuf =
            AudioTrack.getMinBufferSize(
                TONE_SAMPLE_RATE,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
        return AudioTrack
            .Builder()
            .setAudioAttributes(
                AudioAttributes
                    .Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            ).setAudioFormat(
                AudioFormat
                    .Builder()
                    .setSampleRate(TONE_SAMPLE_RATE)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            ).setBufferSizeInBytes(bufferBytes.coerceAtLeast(minBuf))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
            .also { it.setVolume(0f) }
    }
}
