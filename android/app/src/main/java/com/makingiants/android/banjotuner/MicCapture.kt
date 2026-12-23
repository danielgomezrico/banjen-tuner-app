package com.makingiants.android.banjotuner

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import kotlin.math.sqrt

/** Reads the microphone while started and reports each buffer's pitch (-1 = no clear note) and level. */
class MicCapture(
    private val onReading: (hz: Double, level: Double) -> Unit,
) {
    private companion object {
        const val SAMPLE_RATE = 44100
        const val BUFFER_SIZE = 4096
        const val RETRY_MS = 1000L
    }

    private val detector = PitchDetector(SAMPLE_RATE)
    private var job: Job? = null

    /** Call only with RECORD_AUDIO granted. */
    fun start(scope: CoroutineScope) {
        if (job?.isActive == true) return
        job =
            scope.launch(Dispatchers.IO) {
                while (isActive) {
                    val record = open()
                    if (record != null) {
                        try {
                            listen(record)
                        } finally {
                            runCatching { record.stop() }
                            record.release()
                            Timber.d("micCapture: released")
                        }
                    }
                    // Another app can hold the microphone; keep trying until stopped.
                    delay(RETRY_MS)
                }
            }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    @SuppressLint("MissingPermission")
    private fun open(): AudioRecord? =
        runCatching {
            val minBytes =
                AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT)
            val record =
                AudioRecord(
                    // The source with the least gain control and noise suppression on most phones.
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_FLOAT,
                    maxOf(minBytes, BUFFER_SIZE * Float.SIZE_BYTES * 2),
                )
            if (record.state != AudioRecord.STATE_INITIALIZED) {
                record.release()
                error("AudioRecord not initialized")
            }
            record.startRecording()
            record
        }.onFailure { Timber.w(it, "micCapture: could not open the microphone") }.getOrNull()

    private suspend fun listen(record: AudioRecord) =
        withContext(Dispatchers.IO) {
            Timber.d("micCapture: listening")
            val buffer = FloatArray(BUFFER_SIZE)
            while (isActive) {
                val read = record.read(buffer, 0, BUFFER_SIZE, AudioRecord.READ_BLOCKING)
                if (read < 0) return@withContext
                if (read < BUFFER_SIZE) continue
                val hz = detector.detectPitch(buffer)
                val level = sqrt(buffer.sumOf { (it * it).toDouble() } / BUFFER_SIZE)
                Timber.v("micCapture: hz=%.1f level=%.3f", hz, level)
                withContext(Dispatchers.Main) { onReading(hz, level) }
            }
        }
}
