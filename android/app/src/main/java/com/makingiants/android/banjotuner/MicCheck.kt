package com.makingiants.android.banjotuner

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log2

enum class MicCheckPhase {
    OFF,
    DENIED,
    IDLE,

    /** Speaker only: Banjen's tone is sounding, so the microphone is ignored. */
    TONE,
    WAITING,
    NOISY,
    FLAT,
    CLOSE_FLAT,
    HOLD,
    CLOSE_SHARP,
    SHARP,
    IN_TUNE,
}

/**
 * Decides what the microphone check shows. All times are milliseconds from one monotonic clock.
 * Not thread-safe: call it from the main thread. Mirrors MicCheck.swift.
 */
class MicCheck(
    stringCount: Int,
) {
    companion object {
        const val HOLD_MS = 500.0
        const val TONE_MS = 2500.0
        const val LISTEN_MS = 5000.0
        private const val IN_TUNE_CENTS = 10.0
        private const val CLOSE_CENTS = 25.0
        private const val EXIT_CENTS = 14.0
        private const val EXIT_MS = 400.0

        /** The tone's fade-out plus the room's echo. */
        private const val TONE_TAIL_MS = 300.0
        private const val SILENCE_MS = 600.0
        private const val NOISY_MS = 1500.0
        private const val NOISE_LEVEL = 0.02

        /** Quieter than any plucked string; the detector finds "pitches" in a silent microphone's hum. */
        private const val QUIET_LEVEL = 0.003

        /** Half an octave: farther than this is an overtone or another sound, not the string being tuned. */
        private const val FARTHEST_CENTS = 600.0

        /** The phone's own haptic is audible to the microphone. */
        private const val HAPTIC_MS = 400.0

        /** Farther than this from a string that is already in tune, the player has moved to another string. */
        private const val OTHER_STRING_CENTS = 200.0

        /** Farthest offset drawn; the line stops at the edge of its column. */
        const val MAX_DRAWN_CENTS = 60.0
    }

    var enabled = false
        private set
    var denied = false
        private set
    var selected = -1
        private set
    var phase = MicCheckPhase.OFF
        private set
    var done: Set<Int> = emptySet()
        private set
    var confirmed = false
        private set

    /** Smoothed distance from the target; negative is flat. */
    var cents = 0.0
        private set

    /** Last clear pitch, 0 when nothing is heard. */
    var hz = 0.0
        private set
    var targetHz = 0.0
        private set
    var headphones = true
        private set
    var stringCount = stringCount
        private set

    /** Whether Banjen's reference tone should be sounding now. */
    var wantsTone = false
        private set

    /** Milliseconds since the confirmation, -1 when not in tune. */
    var moment = -1.0
        private set

    /** 0..1, how visible the player's line is. */
    var yours = 0.0
        private set

    /** 0..1, how far the two lines have gone still and drawn together. */
    var gather = 0.0
        private set

    /** Beats counted so far; its fraction is the pulse's phase. */
    var beat = 0.0
        private set

    val allDone: Boolean get() = stringCount > 0 && done.size == stringCount

    private var recent: List<Double> = emptyList()
    private var raw = 0.0
    private var hasCents = false
    private var lastHeard = Double.NEGATIVE_INFINITY
    private var loudSince: Double? = null
    private var holdSince: Double? = null
    private var offSince: Double? = null
    private var confirmedAt = 0.0
    private var cycleStart = 0.0
    private var lastTick: Double? = null

    fun turnOn(now: Double) {
        enabled = true
        denied = false
        restart(now)
    }

    fun turnOff() {
        enabled = false
        denied = false
        done = emptySet()
        forgetPitch()
        confirmed = false
        phase = MicCheckPhase.OFF
        moment = -1.0
        yours = 0.0
        gather = 0.0
        wantsTone = false
        lastTick = null
    }

    fun deny() {
        denied = true
        done = emptySet()
        confirmed = false
        forgetPitch()
    }

    fun select(
        index: Int,
        targetHz: Double,
        now: Double,
    ) {
        selected = index
        this.targetHz = targetHz
        restart(now)
    }

    /** A new reference pitch or tuning moves every target, so earlier results no longer hold. */
    fun retarget(
        stringCount: Int,
        selected: Int,
        targetHz: Double,
        now: Double,
    ) {
        this.stringCount = stringCount
        done = emptySet()
        select(selected, targetHz, now)
    }

    fun setHeadphones(
        on: Boolean,
        now: Double,
    ) {
        if (on == headphones) return
        headphones = on
        restart(now)
    }

    /** One microphone reading. [detectedHz] <= 0 means no clear note; [level] is the RMS, 0..1. */
    fun hear(
        detectedHz: Double,
        level: Double,
        now: Double,
    ) {
        if (!enabled || denied || selected < 0 || targetHz <= 0 || isMuted(now)) return
        if (confirmed && now - confirmedAt < HAPTIC_MS) return
        val distance = if (detectedHz > 0) 1200 * log2(detectedHz / targetHz) else Double.POSITIVE_INFINITY
        if (level < QUIET_LEVEL || abs(distance) > FARTHEST_CENTS) {
            loudSince = if (level > NOISE_LEVEL) loudSince ?: now else null
            return
        }
        if (confirmed && abs(distance) > OTHER_STRING_CENTS) return
        loudSince = null
        if (now - lastHeard > SILENCE_MS) recent = emptyList()
        lastHeard = now
        recent = recent.takeLast(2) + distance
        raw = recent.sorted()[recent.size / 2]
        if (!hasCents) {
            cents = raw
            hasCents = true
        }
        hz = detectedHz
    }

    /** Advances to [now]. Returns true on the one tick that confirms a string. */
    fun tick(
        now: Double,
        reducedMotion: Boolean = false,
    ): Boolean {
        if (!enabled) return false
        val dt = (now - (lastTick ?: now)).coerceIn(0.0, 64.0)
        lastTick = now

        val sounding = hasCents && now - lastHeard < SILENCE_MS
        if (sounding) {
            cents += (raw - cents) * (1 - exp(-dt / 90))
        } else if (hasCents) {
            forgetPitch()
        }

        val justConfirmed = judge(now, sounding)

        // On speaker, never talk over a string that is nearly there or just confirmed.
        if (confirmed || (sounding && abs(cents) <= CLOSE_CENTS)) {
            cycleStart = now - TONE_MS - TONE_TAIL_MS
        }
        wantsTone = selected >= 0 && (denied || headphones || cyclePosition(now) < TONE_MS)
        phase = currentPhase(now, sounding)
        advanceVisuals(now, dt, sounding, reducedMotion)
        return justConfirmed
    }

    private fun judge(
        now: Double,
        sounding: Boolean,
    ): Boolean {
        if (denied || selected < 0) {
            holdSince = null
            return false
        }
        if (confirmed) {
            if (!sounding || abs(cents) <= EXIT_CENTS) {
                offSince = null
                return false
            }
            val since = offSince ?: now
            offSince = since
            if (now - since >= EXIT_MS) {
                confirmed = false
                done = done - selected
                offSince = null
            }
            return false
        }
        if (!sounding || abs(cents) > IN_TUNE_CENTS) {
            holdSince = null
            if (sounding) done = done - selected
            return false
        }
        val since = holdSince ?: now
        holdSince = since
        if (now - since < HOLD_MS) return false
        confirmed = true
        confirmedAt = now
        holdSince = null
        done = done + selected
        return true
    }

    private fun currentPhase(
        now: Double,
        sounding: Boolean,
    ): MicCheckPhase {
        val loud = loudSince
        val distance = abs(cents)
        return when {
            denied -> MicCheckPhase.DENIED
            selected < 0 -> MicCheckPhase.IDLE
            confirmed -> MicCheckPhase.IN_TUNE
            isMuted(now) -> MicCheckPhase.TONE
            !sounding -> if (loud != null && now - loud >= NOISY_MS) MicCheckPhase.NOISY else MicCheckPhase.WAITING
            distance <= IN_TUNE_CENTS -> MicCheckPhase.HOLD
            distance <= CLOSE_CENTS -> if (cents < 0) MicCheckPhase.CLOSE_FLAT else MicCheckPhase.CLOSE_SHARP
            else -> if (cents < 0) MicCheckPhase.FLAT else MicCheckPhase.SHARP
        }
    }

    private fun advanceVisuals(
        now: Double,
        dt: Double,
        sounding: Boolean,
        reducedMotion: Boolean,
    ) {
        fun ease(
            from: Double,
            to: Double,
            ms: Double,
        ) = if (reducedMotion) to else from + (to - from) * (1 - exp(-dt / ms))

        val holding = phase == MicCheckPhase.HOLD
        moment =
            when {
                !confirmed -> -1.0
                reducedMotion -> MatchMoment.REST_MS
                else -> now - confirmedAt
            }
        yours = ease(yours, if (sounding) 1.0 else 0.0, 110.0)
        gather = ease(gather, if (holding) 1.0 else 0.0, if (holding) 150.0 else 110.0)
        if (sounding) beat += MatchMoment.beatHz(targetHz, cents) * dt / 1000
    }

    private fun cyclePosition(now: Double) = (now - cycleStart) % (TONE_MS + LISTEN_MS)

    private fun isMuted(now: Double) = !headphones && !confirmed && cyclePosition(now) < TONE_MS + TONE_TAIL_MS

    private fun restart(now: Double) {
        cycleStart = now
        confirmed = false
        holdSince = null
        offSince = null
        loudSince = null
        yours = 0.0
        gather = 0.0
        moment = -1.0
        forgetPitch()
    }

    private fun forgetPitch() {
        recent = emptyList()
        hasCents = false
        lastHeard = Double.NEGATIVE_INFINITY
        hz = 0.0
    }
}
