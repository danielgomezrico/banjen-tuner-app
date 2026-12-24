package com.makingiants.android.banjotuner

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import java.io.Closeable
import java.io.IOException

class MicException(
    message: String,
    cause: Throwable? = null,
) : IOException(message, cause)

/** The phone's microphone. Failures are [MicException]s. */
fun interface MicSource {
    fun open(): MicStream
}

interface MicStream : Closeable {
    /** Another app holds the microphone and Android sends zeros instead of sound. */
    val silenced: Boolean

    /** Waits for [count] samples. */
    fun read(
        into: FloatArray,
        offset: Int,
        count: Int,
    )

    /** Takes up to [count] samples that already wait. Returns how many. */
    fun readWaiting(
        into: FloatArray,
        offset: Int,
        count: Int,
    ): Int
}

/** Open it only with RECORD_AUDIO granted. */
class PhoneMicSource(
    private val sampleRate: Int,
) : MicSource {
    @SuppressLint("MissingPermission")
    override fun open(): MicStream {
        val minBytes = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        if (minBytes <= 0) throw MicException("no buffer size: $minBytes")
        val record =
            try {
                AudioRecord(
                    // The source with the least gain control and noise suppression on most phones.
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_FLOAT,
                    maxOf(minBytes, sampleRate / 5 * Float.SIZE_BYTES),
                )
            } catch (e: IllegalArgumentException) {
                throw MicException("could not create the recorder", e)
            }
        try {
            if (record.state != AudioRecord.STATE_INITIALIZED) throw MicException("recorder not initialized")
            record.startRecording()
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) throw MicException("recorder did not start")
        } catch (e: IllegalStateException) {
            record.release()
            throw MicException("could not start the recorder", e)
        } catch (e: MicException) {
            record.release()
            throw e
        }
        return PhoneMicStream(record)
    }
}

private class PhoneMicStream(
    private val record: AudioRecord,
) : MicStream {
    override val silenced: Boolean
        get() =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                record.activeRecordingConfiguration?.isClientSilenced == true

    override fun read(
        into: FloatArray,
        offset: Int,
        count: Int,
    ) {
        var done = 0
        while (done < count) {
            val read = record.read(into, offset + done, count - done, AudioRecord.READ_BLOCKING)
            if (read <= 0) throw MicException("read returned $read")
            done += read
        }
    }

    override fun readWaiting(
        into: FloatArray,
        offset: Int,
        count: Int,
    ): Int {
        val read = record.read(into, offset, count, AudioRecord.READ_NON_BLOCKING)
        if (read < 0) throw MicException("read returned $read")
        return read
    }

    // release() also stops, and unlike stop() it doesn't throw when the recorder is already dead.
    override fun close() = record.release()
}
