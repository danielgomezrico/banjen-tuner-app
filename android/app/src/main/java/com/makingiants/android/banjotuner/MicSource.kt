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
    /** Android says that this app gets no sound: another app or a call has the microphone, or the phone's is switched off. */
    val silenced: Boolean

    /** Waits for [count] samples. Fails when the stream is closed, also while it waits. */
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

    /** Called from another thread than the one that reads, because that one may be waiting. */
    override fun close()
}

/** Open it only with RECORD_AUDIO granted. [isMicMuted] tells whether the microphone is off for the whole phone. */
class PhoneMicSource(
    private val sampleRate: Int,
    private val isMicMuted: () -> Boolean = { false },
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
        } catch (e: Exception) {
            record.release()
            throw e
        }
        return PhoneMicStream(record, isMicMuted)
    }
}

private class PhoneMicStream(
    private val record: AudioRecord,
    private val isMicMuted: () -> Boolean,
) : MicStream {
    // Android only flags the app that lost the microphone. A phone whose microphone is muted flags nobody.
    override val silenced: Boolean
        get() =
            isMicMuted() ||
                (
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                        record.activeRecordingConfiguration?.isClientSilenced == true
                )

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

    // release() also stops, which ends a read that waits on another thread, and unlike stop() it doesn't
    // throw when the recorder is already dead.
    override fun close() = record.release()
}
