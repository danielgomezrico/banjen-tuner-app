package com.makingiants.android.banjotuner

import android.os.SystemClock
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope

/** What the screen shows about the microphone check. Changes only when something visible changes. */
data class MicCheckState(
    val phase: MicCheckPhase = MicCheckPhase.OFF,
    val selected: Int = -1,
    val active: Int = -1,
    val sure: Boolean = true,
    /** Why there is no verdict, when there is none: say so, instead of waiting in silence. */
    val hint: MicHint = MicHint.NONE,
    /** The input level in five steps, and whether the microphone waits for Banjen's own tone to end. */
    val bars: Int = 0,
    val paused: Boolean = false,
    val done: Set<Int> = emptySet(),
    val allDone: Boolean = false,
    val headphones: Boolean = true,
    val hz: Double = 0.0,
    val targetHz: Double = 0.0,
) {
    val enabled get() = phase != MicCheckPhase.OFF
    val denied get() = phase == MicCheckPhase.DENIED
    val listening get() = enabled && !denied

    /** Whether a verdict can still come. */
    val hearing get() = listening && phase != MicCheckPhase.UNAVAILABLE
}

/** The tone of a string, played until it is stopped. */
interface ReferenceTone {
    /** Also true while the tone fades out: the microphone still hears it. */
    val isAudible: Boolean

    fun play(frequency: Float)

    fun stop()
}

/** Owns the selected string: its reference tone and, when turned on, the microphone check. Main thread only. */
class TunerController(
    private val tone: ReferenceTone,
    private val scope: CoroutineScope,
    private val isHeadphonesOn: () -> Boolean,
    source: MicSource,
    errors: ErrorReporter,
    private val onInTune: (string: Int, allDone: Boolean) -> Unit,
    /** Milliseconds that never jump. The listening thread asks for them too. */
    private val now: () -> Double = { SystemClock.elapsedRealtimeNanos() / 1e6 },
) {
    private companion object {
        const val HZ_REFRESH_MS = 100.0
    }

    val check = MicCheck()

    var state by mutableStateOf(MicCheckState())
        private set

    /** Bumped on every tick, so a draw scope that reads it redraws. */
    var frame by mutableLongStateOf(0L)
        private set

    @VisibleForTesting
    internal val capture = MicCapture(source, errors, now)
    private var targetHz = 0f
    private var soundingHz = 0f
    private var hzShownAt = 0.0

    /** When the last reading was taken, whatever it said. */
    private var heardAt = 0.0

    fun select(
        index: Int,
        hz: Float,
    ) {
        targetHz = hz
        check.select(index, hz.toDouble(), now())
        soundingHz = 0f
        if (index < 0) tone.stop()
        refresh()
    }

    fun deselect() = select(-1, 0f)

    /** The tuning or the reference pitch changed. */
    fun retarget(
        targetsHz: List<Float>,
        index: Int,
    ) {
        check.retarget(targetsHz.map { it.toDouble() }, index, now())
        capture.highestHz = check.highestHz
        select(index, targetsHz.getOrElse(index) { 0f })
    }

    /** Call only with RECORD_AUDIO granted. */
    fun turnOnMic() {
        // What the phone said before is over; the first readings bring its word of now.
        check.setMicOff(false)
        heardAt = now()
        check.setHeadphones(isHeadphonesOn(), now())
        check.turnOn(now())
        capture.start(scope)
        refresh()
    }

    fun denyMic() {
        capture.stop()
        check.turnOn(now())
        check.deny()
        refresh()
    }

    fun turnOffMic() {
        capture.stop()
        check.turnOff()
        refresh()
    }

    fun setHeadphones(on: Boolean) {
        check.setHeadphones(on, now())
        refresh()
    }

    /** The screen went away: release the microphone and stop the tone, but remember the choice. */
    fun pause(keepString: Boolean) {
        capture.stop()
        if (!keepString) check.select(-1, 0.0, now())
        soundingHz = 0f
        tone.stop()
        publish()
    }

    fun resume() {
        if (check.enabled && !check.denied) turnOnMic() else refresh()
    }

    fun tick(reducedMotion: Boolean) {
        followTone()
        hearAll()
        advance(reducedMotion)
        if (check.enabled) frame++
    }

    private fun hearAll() {
        val readings = capture.take()
        val time = now()
        for (reading in readings) {
            heardAt = time
            check.setMicOff(reading.silenced)
            check.hear(reading.sound, reading.at, time)
        }
        // Nothing arrives at all: what the last reading said about the phone's switch may no longer be the reason.
        if (time - heardAt >= MicCheck.DEAF_MS) check.setMicOff(false)
    }

    private fun followTone() = check.setToneSounding(soundingHz > 0f || tone.isAudible, now())

    private fun refresh() {
        followTone()
        advance(reducedMotion = false)
    }

    private fun advance(reducedMotion: Boolean) {
        if (check.tick(now(), reducedMotion)) onInTune(check.active, check.allDone)
        syncTone()
        publish()
    }

    private fun syncTone() {
        val wanted = if (check.enabled) check.wantsTone else check.selected >= 0
        val hz = if (wanted) targetHz else 0f
        if (hz == soundingHz) return
        soundingHz = hz
        if (hz > 0f) tone.play(hz) else tone.stop()
    }

    private fun publish() {
        // A number for a string that went quiet disappears at once.
        // And a new note, or other words, bring theirs at once.
        val refreshHz =
            check.hz <= 0 || state.hz <= 0 || check.phase != state.phase || now() - hzShownAt >= HZ_REFRESH_MS
        if (refreshHz) hzShownAt = now()
        state =
            MicCheckState(
                phase = check.phase,
                selected = check.selected,
                active = check.active,
                sure = check.sure,
                hint = check.hint,
                bars = check.bars,
                paused = check.paused,
                done = check.done,
                allDone = check.allDone,
                headphones = check.headphones,
                hz = if (refreshHz) check.hz else state.hz,
                targetHz = check.targetHz,
            )
    }
}
