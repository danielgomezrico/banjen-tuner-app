package com.makingiants.android.banjotuner

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log2

enum class MicCheckPhase {
    OFF,
    DENIED,

    /** Permission is given, but no sound arrives: another app or a call has the microphone, or it failed. */
    UNAVAILABLE,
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
class MicCheck : MatchPose {
    companion object {
        const val HOLD_MS = 500.0
        const val TONE_MS = 2500.0
        const val LISTEN_MS = 5000.0
        private const val IN_TUNE_CENTS = 10.0
        private const val CLOSE_CENTS = 25.0
        private const val EXIT_CENTS = 14.0
        private const val EXIT_MS = 400.0

        /** The room's echo after the tone, plus the length of one reading. */
        const val ECHO_MS = 100.0

        /** Advice older than this is gone: the player is still turning the peg. */
        const val SILENCE_MS = 250.0

        /** A reading that took longer than this to get here says nothing about the string now. */
        const val STALE_MS = 150.0
        private const val MEDIAN_MS = 120.0

        /** One reading alone may be a knock or the pick. */
        private const val MIN_READINGS = 2
        private const val SMOOTHING_MS = 45.0

        /** Without any reading for this long, the microphone is not working. */
        const val DEAF_MS = 1000.0

        /** The first reading takes longer: a microphone can need over a second to start. */
        const val START_MS = 2500.0

        /** At least this far off and near the pitch of another string, it probably is that other string. */
        private const val WRONG_STRING_CENTS = 120.0
        private const val SAME_PITCH_CENTS = 75.0

        /** A plucked string fades; a sound that keeps its pitch and level for this long is a hum. */
        private const val HUM_MS = 1500.0
        private const val HUM_SWING = 1.25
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

        /** With no string selected, this many alike readings in a row are a string; speech and knocks rarely are. */
        private const val STEADY_READINGS = 4
        private const val STEADY_CENTS = 35.0

        /** Turning a peg never moves the pitch this far between two readings; another string does. */
        private const val LEAP_CENTS = 80.0

        /** Farther than this from the nearest string, it may be another string that is badly out of tune. */
        private const val SURE_CENTS = 100.0

        /** How long a string that was only heard, not selected, stays on screen. */
        const val FOLLOW_MS = 3000.0

        /** Farthest offset drawn; the line stops at the edge of its column. */
        const val MAX_DRAWN_CENTS = 60.0
    }

    var enabled = false
        private set
    var denied = false
        private set
    var selected = -1
        private set

    /** The string the readings are compared with: the selected one, or else the one being plucked; -1 when none. */
    val active: Int get() = if (selected >= 0) selected else followed

    /** Whether [active] is certainly the string being plucked, so it is safe to say which way to turn its peg. */
    val sure: Boolean get() = selected >= 0 || abs(cents) <= SURE_CENTS
    var phase = MicCheckPhase.OFF
        private set
    var done: Set<Int> = emptySet()
        private set
    var confirmed = false
        private set

    /** Smoothed distance from the target; negative is flat. */
    override var cents = 0.0
        private set

    /** Last clear pitch, 0 when nothing is heard. */
    var hz = 0.0
        private set
    var targetHz = 0.0
        private set
    var headphones = true
        private set
    var targets: List<Double> = emptyList()
        private set

    /** Whether Banjen's reference tone should be sounding now. */
    override var wantsTone = false
        private set

    /** Milliseconds since the confirmation, -1 when not in tune. */
    override var moment = -1.0
        private set

    /** 0..1, how visible the player's line is. */
    override var yours = 0.0
        private set

    /** 0..1, how far the two lines have gone still and drawn together. */
    override var gather = 0.0
        private set

    /** Beats counted so far; its fraction is the pulse's phase. */
    override var beat = 0.0
        private set

    override val allDone: Boolean get() = targets.isNotEmpty() && done.size == targets.size

    private class Heard(
        val cents: Double,
        val at: Double,
    )

    /** The current pitch, from 1 Hz, for as long as it sounds at the same level. */
    private var steady: Heard? = null
    private var steadyLow = 0.0
    private var steadyHigh = 0.0
    private var followed = -1
    private var followedAt = 0.0

    /** Readings that don't belong to [followed]; their cents are from 1 Hz. */
    private var strangers: List<Heard> = emptyList()
    private var toneSounding = false
    private var quietUntil = 0.0
    private var recent: List<Heard> = emptyList()
    private var raw = 0.0
    private var hasCents = false
    private var lastHeard = Double.NEGATIVE_INFINITY
    private var lastReading = 0.0
    private var started = false
    private var deaf = false
    private var loudSince: Double? = null
    private var holdSince: Double? = null
    private var offSince: Double? = null
    private var confirmedAt = 0.0
    private var cycleStart = 0.0
    private var lastTick: Double? = null

    fun turnOn(now: Double) {
        enabled = true
        denied = false
        started = false
        deaf = false
        lastReading = now
        restart(now)
    }

    fun turnOff() {
        enabled = false
        denied = false
        done = emptySet()
        forgetPitch()
        unfollow()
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
        unfollow()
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
        targets: List<Double>,
        selected: Int,
        now: Double,
    ) {
        this.targets = targets
        done = emptySet()
        select(selected, targets.getOrElse(selected) { 0.0 }, now)
    }

    fun setHeadphones(
        on: Boolean,
        now: Double,
    ) {
        if (on == headphones) return
        headphones = on
        restart(now)
    }

    /** Whether Banjen's tone can really be heard now, its fade-out included; it ends later than [wantsTone]. */
    fun setToneSounding(
        on: Boolean,
        now: Double,
    ) {
        if (toneSounding && !on) quietUntil = now + ECHO_MS
        toneSounding = on
    }

    /** One microphone reading, recorded [at] and processed [now]. */
    fun hear(
        sound: Sound,
        at: Double,
        now: Double,
    ) {
        if (!enabled || denied) return
        if (at < lastReading) return
        lastReading = at
        started = true
        if (deaf && now - lastReading < DEAF_MS) {
            deaf = false
            // The tone was sounding all along; on speaker, it is the microphone's turn.
            cycleStart = now - TONE_MS
        }
        if (now - at > STALE_MS || isMuted(at) || isMuted(now)) return
        if (confirmed && at - confirmedAt < HAPTIC_MS) return
        if (isHum(sound, at)) {
            if (selected < 0 && followed >= 0) {
                restart(now)
            } else if (!confirmed) {
                forgetPitch()
            }
            return
        }
        if (selected < 0 && !follow(sound, at, now)) return
        if (targetHz <= 0) return
        val detectedHz = sound.hz
        val level = sound.level
        val distance = if (detectedHz > 0) 1200 * log2(detectedHz / targetHz) else Double.POSITIVE_INFINITY
        if (level < QUIET_LEVEL || abs(distance) > FARTHEST_CENTS) {
            loudSince = if (level > NOISE_LEVEL) loudSince ?: at else null
            return
        }
        if (confirmed && abs(distance) > OTHER_STRING_CENTS) {
            forgetPitch()
            return
        }
        loudSince = null
        lastHeard = at
        followedAt = at
        recent = recent.filter { at - it.at < MEDIAN_MS } + Heard(distance, at)
        if (recent.size < MIN_READINGS && !hasCents) return
        // Never keep saying "tighten" to a string that just went sharp.
        val turnedSharp = distance > 0 && hasCents && (cents < -IN_TUNE_CENTS || median() < -IN_TUNE_CENTS)
        if (turnedSharp) recent = recent.filter { it.cents > 0 }
        raw = median()
        // Gliding over from another string's pitch would give advice for the pitches between.
        if (!hasCents || turnedSharp || abs(raw - cents) > WRONG_STRING_CENTS) {
            cents = raw
            hasCents = true
        }
        hz = detectedHz
    }

    private fun isHum(
        sound: Sound,
        at: Double,
    ): Boolean {
        if (sound.hz <= 0 || sound.level < QUIET_LEVEL) return false
        val pitch = 1200 * log2(sound.hz)
        val since = steady?.takeIf { abs(pitch - it.cents) < STEADY_CENTS }
        val low = minOf(steadyLow, sound.level)
        val high = maxOf(steadyHigh, sound.level)
        if (since == null || high > low * HUM_SWING) {
            steady = Heard(pitch, at)
            steadyLow = sound.level
            steadyHigh = sound.level
            return false
        }
        steadyLow = low
        steadyHigh = high
        return at - since.at >= HUM_MS
    }

    /** With no string selected, finds the one being plucked. Returns whether this reading belongs to it. */
    private fun follow(
        sound: Sound,
        at: Double,
        now: Double,
    ): Boolean {
        if (sound.hz <= 0 || sound.level < QUIET_LEVEL) return followed >= 0
        val last = recent.lastOrNull()
        if (last != null && at - last.at < SILENCE_MS && abs(1200 * log2(sound.hz / targetHz) - last.cents) < LEAP_CENTS) {
            strangers = emptyList()
            return true
        }
        val pitch = 1200 * log2(sound.hz)
        val alike = strangers.lastOrNull()?.let { at - it.at < SILENCE_MS && abs(pitch - it.cents) < STEADY_CENTS } == true
        strangers = (if (alike) strangers else emptyList()) + Heard(pitch, at)
        if (strangers.size < STEADY_READINGS) return false

        fun distance(index: Int) = abs(pitch - 1200 * log2(targets[index]))
        val nearest = targets.indices.minByOrNull(::distance)?.takeIf { distance(it) <= FARTHEST_CENTS } ?: return false
        if (nearest == followed) {
            strangers = emptyList()
            forgetPitch()
        } else {
            restart(now)
            followed = nearest
            targetHz = targets[nearest]
        }
        return true
    }

    private fun unfollow() {
        followed = -1
        strangers = emptyList()
        if (selected < 0) targetHz = 0.0
    }

    private fun median() = recent.map { it.cents }.sorted()[recent.size / 2]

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
            cents += (raw - cents) * (1 - exp(-dt / SMOOTHING_MS))
        } else if (hasCents) {
            forgetPitch()
        }

        if (followed >= 0 && now - followedAt >= FOLLOW_MS) restart(now)

        val justConfirmed = judge(now, sounding)
        if (now - lastReading >= (if (started) DEAF_MS else START_MS)) deaf = true

        // On speaker, never talk over a string that is sounding: its player is turning the peg right now.
        if (confirmed || sounding) {
            cycleStart = now - TONE_MS - ECHO_MS
        }
        wantsTone = selected >= 0 && (denied || deaf || headphones || cyclePosition(now) < TONE_MS)
        phase = currentPhase(now, sounding)
        advanceVisuals(now, dt, sounding, reducedMotion)
        return justConfirmed
    }

    private fun judge(
        now: Double,
        sounding: Boolean,
    ): Boolean {
        if (denied || active < 0) {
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
                done = done - active
                offSince = null
            }
            return false
        }
        if (!sounding || abs(cents) > IN_TUNE_CENTS) {
            holdSince = null
            if (sounding && sure) done = done - active
            return false
        }
        val since = holdSince ?: now
        holdSince = since
        if (now - since < HOLD_MS) return false
        confirmed = true
        confirmedAt = now
        holdSince = null
        done = done + active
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
            confirmed -> MicCheckPhase.IN_TUNE
            deaf -> MicCheckPhase.UNAVAILABLE
            active < 0 -> MicCheckPhase.IDLE
            isMuted(now) -> MicCheckPhase.TONE
            !sounding -> if (loud != null && now - loud >= NOISY_MS) MicCheckPhase.NOISY else MicCheckPhase.WAITING
            isOtherString() -> MicCheckPhase.NOISY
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
        yours = ease(yours, if (sounding && phase != MicCheckPhase.NOISY) 1.0 else 0.0, 110.0)
        gather = ease(gather, if (holding) 1.0 else 0.0, if (holding) 150.0 else 110.0)
        if (sounding) beat += MatchMoment.beatHz(targetHz, cents) * dt / 1000
    }

    /** Plucking a neighbour must not tell the player to turn the selected string's peg, maybe until it snaps. */
    private fun isOtherString() =
        abs(cents) > WRONG_STRING_CENTS &&
            targets.withIndex().any { (index, target) ->
                index != active && abs(1200 * log2(targetHz / target) + cents) < SAME_PITCH_CENTS
            }

    private fun cyclePosition(now: Double) = (now - cycleStart) % (TONE_MS + LISTEN_MS)

    /** On speaker the microphone would hear Banjen's own tone, so the two take turns. */
    private fun isMuted(now: Double) = !headphones && (wantsTone || toneSounding || now < quietUntil)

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
        unfollow()
    }

    private fun forgetPitch() {
        recent = emptyList()
        hasCents = false
        lastHeard = Double.NEGATIVE_INFINITY
        hz = 0.0
    }
}
