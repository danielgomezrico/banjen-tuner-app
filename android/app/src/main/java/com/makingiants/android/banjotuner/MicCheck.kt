package com.makingiants.android.banjotuner

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.sqrt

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

    /** A clear note far from the string: another string, or this one far off. It gets no word for the peg. */
    FAR,
    FLAT,
    CLOSE_FLAT,
    HOLD,
    CLOSE_SHARP,
    SHARP,
    IN_TUNE,
}

/** Why the check has no answer right now, for the screen to say in words. */
enum class MicHint {
    NONE,

    /** A sound was heard, but not one string being plucked: it rang already, it was not clear, or it ended too soon. */
    PLUCK_AGAIN,

    /** Other strings ring on too loud to judge this one. */
    REST_OTHERS,

    /** A pluck was heard, but too quiet to read. */
    COME_CLOSER,

    /** No string is selected, and the note is not close enough to one to be sure which it is. */
    TAP_STRING,

    /** No sound arrives from the microphone. */
    NO_SOUND,

    /** The microphone delivers exact silence: it is switched off or muted. */
    SILENCED,

    /** The readings arrive with gaps: the phone cannot keep up. */
    TOO_SLOW,
}

/**
 * Decides what the microphone check shows. All times are milliseconds from one monotonic clock.
 * Not thread-safe: call it from the main thread. Mirrors MicCheck.swift.
 */
class MicCheck {
    companion object {
        const val HOLD_MS = 500.0
        const val TONE_MS = 2500.0
        const val LISTEN_MS = 5000.0
        private const val IN_TUNE_CENTS = 10.0
        private const val CLOSE_CENTS = 25.0
        private const val EXIT_CENTS = 13.0
        private const val EXIT_MS = 150.0

        /** The room's echo after the tone, plus the length of one reading. */
        const val ECHO_MS = 100.0

        /** Advice older than this is gone: the player is still turning the peg. */
        const val SILENCE_MS = 200.0

        /** Readings further apart than this are not one sound: what began in between was not heard to begin. */
        const val GAP_MS = 100.0

        /** The longest time between two looks at the readings that counts in full. */
        private const val TICK_MS = 120.0
        private const val MEDIAN_MS = 120.0

        /** A string holds its pitch over this many readings in a row; a knock, the pick or a voice does not. */
        private const val STEADY_READINGS = 4
        private const val STEADY_CENTS = 15.0

        /** Far from the target it may be a voice or another sound: it has to hold its pitch for longer. */
        private const val FAR_READINGS = 6
        private const val SMOOTHING_MS = 45.0

        /** Only a reading that repeats this well counts; two strings at once or a noisy room pull the pitch. */
        private const val CLEAR_DEPTH = 0.1

        /** Which string is being plucked is only told from a reading that repeats this well. */
        private const val SURE_DEPTH = 0.05

        /**
         * How far off a reading can be, in cents. Another sound moves the pitch by its share of the reading,
         * and by less the more sharply the note's own overtones pin the pitch down. [NEW_DOUBT] is for the
         * share that does not repeat with the note: what began with the pluck or after it. [OLD_DOUBT] is for
         * what rang before the pluck and is not at the note's own pitch. The first [FREE_DOUBT] cents are
         * free: no reading is finer, and "in tune" is no sharper a line.
         */
        private const val NEW_DOUBT = 800.0
        private const val OLD_DOUBT = 200.0
        private const val FREE_DOUBT = 3.0

        /**
         * A sound this close to the note that rang before the pluck is the same string still ringing, or a
         * tone at its pitch. It pulls the reading towards itself, by its share of the distance between them.
         */
        private const val SAME_CENTS = 100.0

        /** How long the level is averaged over to know what rings on: longer than the dips of two close pitches. */
        private const val RINGING_MS = 250.0

        /** A low note that may be mostly the string an octave above: never "right there", "too low" only far off. */
        private const val DOUBTED_CENTS = 12.0

        /** Advice that the readings no longer decide stays for this long: the string does not move that fast. */
        private const val UNDECIDED_MS = 150.0

        /** "In tune" is for a string that stands still: one that moved this far is still being tuned. */
        private const val STILL_CENTS = 5.0

        /**
         * A note also repeats at twice and three times its period. A lower pitch whose multiple repeats this
         * well is that higher note, with at most the last ring of a lower string under it.
         */
        private const val ECHO_DEPTH = 0.2

        /** A note began with the pluck when the part of the sound that is only its own grew this much. */
        private const val BEGAN = 2.0

        /** The noise of the attack is gone after this many clean readings. */
        private const val GROWN_READINGS = 3

        /** The same string plucked again has this much of its own again. */
        private const val OWN_AGAIN = 0.7
        private const val MASKED = 3.0
        private const val MASK_OWN = 0.9
        private const val MASK_CENTS = 200.0

        /** Two clean notes farther apart than this are not one string ringing on. */
        private const val MOVED_CENTS = 12.0

        /** A real low note under its octave has this many times more of its own than it fails to repeat. */
        private const val OWN_OVER_DEPTH = 3.0

        /**
         * A string begins with overtones of its own. Two higher strings a fifth apart repeat together at the
         * pitch an octave below the lower one, but none of the sound is that pitch's alone.
         */
        private const val OWN_SHARE = 0.006

        /**
         * Two strings struck at once can repeat together at the pitch of a third, and the noise of the attack
         * passes for its overtones. That share is small and is soon gone; a string keeps its own as it fades.
         */
        private const val OWN_PLENTY = 0.02
        private const val OWN_KEPT = 0.5

        /** A pluck is at least this much louder than the three readings before it. */
        private const val PLUCK_RISE = 1.4

        /** A string is at least this much louder than the room was before it. */
        private const val OVER_ROOM = 2.5

        /** Two tones that beat swing no higher than this over their average. */
        private const val OVER_SWING = 1.8

        /** A string never fades this fast from one reading to the next; a knock does. */
        private const val COLLAPSE = 0.5

        /** How fast the remembered room level may grow, per reading: it doubles in about three seconds. */
        private const val ROOM_GROWTH = 1.0055

        /**
         * A plucked string starts sharp and falls to its pitch. While it still falls, it may fall on for
         * about this long; until its fall can be measured, it may be this many cents above its pitch.
         */
        private const val SETTLE_MS = 250.0
        private const val GLIDE_CENTS = 30.0
        private const val SLOPE_MS = 150.0
        private const val SLOPE_READINGS = 3

        /** A pluck goes on rising for this long while it fills the reading; a later rise is a new pluck. */
        private const val ATTACK_MS = 60.0

        /**
         * A plucked string fades from its first moment. Banjen's own tone in the microphone, a hum, a voice
         * or a tone from another device does not: it gets no advice, and never "in tune".
         */
        private const val FADED = 0.93
        private const val CLEARLY_FADED = 0.9
        private const val SUSTAIN_MS = 450.0

        /** No string takes longer than this to fade to a third. A tone that swings a little does fade by a few percent. */
        private const val SLOWEST_MS = 2500.0
        private const val PEAK_RISE = 1.1

        /**
         * What sounded before the pluck makes the level of a quiet sound swing. The closer a sound is to that
         * level, the further it has to fall before the fall counts as fading.
         */
        private const val SWING = 0.7

        /** A pluck that has not become a note after this long was no string. */
        private const val PLUCK_MS = 600.0

        /**
         * With headphones on, a tone this close to Banjen's own that keeps this share of its level for this
         * long is Banjen's own: the headphones are off the ears, or the phone takes a speaker for headphones.
         * No plucked banjo string holds its level like that.
         */
        private const val LEAK_CENTS = 20.0
        private const val LEAK_MS = 400.0
        private const val RISE_MS = 130.0
        private const val LEAK_HELD = 0.8

        /** A pluck that is loud this long and still gives no pitch gets the hint to pluck again. A hint stays [HINT_MS]. */
        private const val UNCLEAR_MS = 350.0
        const val HINT_MS = 2000.0

        /** New advice needs readings that agree over this long; one stray reading only ends the advice on screen. */
        private const val SETTLED_MS = 60.0

        /** Advice that doubt keeps open for this long gets a hint: to rest the other strings, or to come closer. */
        private const val REST_MS = 400.0
        private const val MIXED_BELOW = 0.8
        private const val MIXED_DEPTH = 0.5
        private const val MIXED_LESS = 0.005

        /** A pluck that never got this many times louder than what sounded before it and gave no pitch was too quiet, not unclear. */
        private const val FAINT_PEAK = 8.0

        /** A string that still rings after its advice ended is asked for again only after this long. */
        private const val RING_AFTER_MS = 1000.0

        /**
         * A string that rang before the microphone listened was not heard to begin, so it gets no advice.
         * Once it has faded this much over this long it is clearly a string, and the player is asked to pluck again.
         */
        private const val RING_MS = 300.0
        private const val RING_FADED = 0.8

        /** Two tones that beat are faint for a moment, again and again; a string stays so. */
        private const val FADE_READINGS = 15

        /**
         * A pluck too quiet to read: a rise under what counts as a sound, then a rough pitch near a string
         * that holds for [FAINT_READINGS] readings within [FAINT_PLUCK_MS]. Two of them in [FAINT_MS] get the
         * hint to come closer.
         */
        private const val FAINT_READINGS = 3
        private const val FAINT_PLUCK_MS = 300.0
        private const val FAINT_MS = 6000.0

        /** This many gaps between the readings within [SLOW_MS]: the phone cannot keep up. */
        private const val SLOW_GAPS = 3
        private const val SLOW_MS = 3000.0

        /** For this long after a gap a string may ring that was plucked in it. */
        private const val AFTER_GAP_MS = 500.0

        /** In-tune time earned by one pluck is kept this long for the next one: a banjo note is short. */
        const val KEEP_HOLD_MS = 3000.0

        /**
         * A microphone that is switched off for the whole phone delivers exact silence. A quiet room does not,
         * as far as is known: so this long of it is only said, and changes nothing else.
         */
        const val SILENT_MS = 2000.0
        private const val SILENT_LEVEL = 1e-6

        /** Without any reading for this long, the microphone is not working. */
        const val DEAF_MS = 1000.0

        /** The first reading takes longer: a microphone can need over a second to start. */
        const val START_MS = 2500.0

        /**
         * Farther than this from the string, a note may as well be another string: it is said to be far, with
         * no word for the peg. Turning the wrong peg on such advice is how a string snaps.
         */
        private const val FAR_CENTS = 100.0

        private const val NOISY_MS = 1500.0
        private const val NOISE_LEVEL = 0.02

        /**
         * Under this, a microphone only hums to itself. What counts as a sound is measured against the room,
         * not against a fixed level: phones differ in how loud they record the same string.
         */
        private const val QUIET_LEVEL = 0.0003

        /** Half an octave: farther than this is an overtone or another sound, not the string being tuned. */
        private const val FARTHEST_CENTS = 600.0

        /** The phone's own haptic is audible to the microphone. */
        private const val HAPTIC_MS = 400.0

        /** With no string selected, this many alike readings in a row are a string; speech and knocks rarely are. */
        private const val FOLLOW_READINGS = 4
        private const val FOLLOW_CENTS = 15.0

        /** Turning a peg never moves the pitch this far between two readings; another string does. */
        private const val LEAP_CENTS = 80.0

        /** With no string selected, farther than this from the nearest one it may be another, badly out of tune. */
        private const val SURE_CENTS = 50.0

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
    val sure: Boolean get() = abs(cents) + unsure <= (if (selected >= 0) FAR_CENTS else SURE_CENTS)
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
    var targets: List<Double> = emptyList()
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

    val allDone: Boolean get() = targets.isNotEmpty() && done.size == targets.size

    /** Loudness of the newest reading, 0..1 of full scale. */
    var level = 0.0
        private set

    /**
     * How far the sound is above the room, from 0 (the room) to 1 (40 dB over it), eased for drawing:
     * proof on screen that the microphone hears, before there is any verdict.
     */
    var meter = 0.0
        private set
    private var loudness = 0.0

    /** The input level in five steps, for dots on screen that change only when something visible does. */
    val bars: Int get() = ((meter + 0.1) * 5).toInt().coerceIn(0, 5)

    /** Whether the microphone is not listened to right now: Banjen's own tone has its turn. */
    var paused = false
        private set

    /** Why there is no answer, when there is none. */
    var hint = MicHint.NONE
        private set

    /**
     * One reading of the string: [doubt] is how many cents it can be off beyond the usual, and [others]
     * whether that is for what rang on from before the pluck.
     */
    private class Heard(
        val cents: Double,
        val at: Double,
        val doubt: Double = 0.0,
        val alone: Boolean = true,
        val others: Boolean = false,
        /** A tone that sounded before the pluck at almost this pitch: how far it can pull the reading, and how fast the two beat. */
        val swing: Double = 0.0,
        val beatHz: Double = 0.0,
    )

    /** How far off one reading can be: see [Heard]. */
    private class Doubt(
        val cents: Double,
        val others: Boolean,
        val swing: Double = 0.0,
        val beatHz: Double = 0.0,
    )

    /**
     * One note a reading can be. [doubted]: it may be mostly the string an octave above. [under]: the pitch of
     * a lower note that repeats noticeably better, 0 when there is none: this one may be only its overtones.
     */
    private class Note(
        val hz: Double,
        val depth: Double,
        val own: Double,
        val doubted: Boolean,
        val sharpness: Double,
        val soft: Double,
        val under: Double = 0.0,
    )

    private var followed = -1
    private var followedAt = 0.0

    /** Readings that don't belong to [followed]; their cents are from 1 Hz. */
    private var strangers: List<Heard> = emptyList()
    private var toneSounding = false
    private var quietUntil = 0.0

    /** The microphone hears Banjen's tone although headphones are on, since when, and between which levels. */
    private var leaking = false
    private var leakSince: Double? = null
    private var leakHigh = 0.0
    private var leakRises = false

    /** Only the player hears the tone, so the microphone can listen while it sounds. */
    private val alone get() = headphones && !leaking
    private var recent: List<Heard> = emptyList()
    private var raw = 0.0
    private var hasCents = false
    private var lastHeard = Double.NEGATIVE_INFINITY
    private var lastReading = 0.0
    private var started = false
    private var deaf = false
    private var loudSince: Double? = null
    private var offSince: Double? = null
    private var confirmedAt = 0.0
    private var cycleStart = 0.0
    private var lastTick: Double? = null

    /** The last three levels, to notice a pluck. */
    private val levels = DoubleArray(3)
    private var levelCount = 0
    private var levelAt = 0.0

    /** The quietest the room has been lately. */
    private var room = Double.MAX_VALUE

    /** Whether the sound that is heard now was heard to begin: a tone that fades in or was there all along is no string. */
    private var plucked = false
    private var pluckedAt = 0.0

    /** How loud it was just before the pluck, and the loudest reading with a pitch since. */
    private var floor = 0.0
    private var peak = 0.0
    private var peakAt = 0.0
    private var peakLevel = 0.0

    /** The level averaged over [RINGING_MS], as energy; and what it was at the pluck: a tone that sounds on is this loud. */
    private var ringing = 0.0
    private var rang = 0.0

    /** The pitch of the string that was heard to fade until the pluck, 0 when what sounded may have been a tone. */
    private var rangHz = 0.0

    /** For how many readings a string that was not heard to begin has been as faint as only a string gets. */
    private var ringFades = 0

    /** Since when a string rings that was not heard to begin, and how loud it was then. */
    private var ringSince: Double? = null
    private var ringLevel = 0.0

    /** For how many readings a string that was not heard to begin has contradicted "in tune". */
    private var ringsOff = 0

    /** A rise too quiet to be a pluck, the rough pitch that followed it and for how many readings; and such plucks so far. */
    private var faintAt = Double.NEGATIVE_INFINITY
    private var faintPitch = 0.0
    private var faintRun = 0
    private var faints: List<Double> = emptyList()

    /** When readings arrived late enough to leave a gap. */
    private var gaps: List<Double> = emptyList()

    /** The phone says that it gives this app no sound. */
    private var micOff = false

    /** The loudest moment of the pluck, also when it gave no note. */
    private var loudest = 0.0

    /** Counts the plucks, and the pluck that brought the followed string on screen. */
    private var pluck = 0
    private var followedPluck = -1

    /** The last readings, and the ones just before the pluck. */
    private var lately: List<Sound> = emptyList()
    private var before: List<Sound> = emptyList()

    /** The pitches that began with the pluck: a string that only goes on ringing is not among them. */
    private var began: List<Double> = emptyList()

    /** The most of the sound that was only its own, for each pitch since the pluck. */
    private var ownMost: List<Pitch> = emptyList()

    /** The pitches that clearly grew with the pluck, once for each clean reading that showed it, [GROWN_READINGS] at most. */
    private var grew: List<Double> = emptyList()

    /** Whether the readings since the pluck agree on one pitch; [steady] once the note has also begun to fade. */
    private var agreed = false

    /**
     * The level the note has to fade below next and when it was set; the level at which the readings agreed
     * and the note had begun to fade, and whether it has gone on fading since.
     */
    private var anchor = 0.0
    private var anchorAt = 0.0
    private var steadyLevel = 0.0
    private var fading = false
    private var hinted = MicHint.NONE
    private var hintUntil = 0.0

    /** Whether this pluck got advice; and while it got none for the doubt: what would help, and since when. */
    private var answered = false
    private var open = MicHint.NONE
    private var openSince = 0.0

    /** A string was heard since the pluck and the screen has not said anything about it yet, since [owedAt]. */
    private var owed = false
    private var owedAt = 0.0

    /** The last reading of the followed string, kept over a new pluck to know it is the same string again. */
    private var lastOfFollowed: Heard? = null

    /** The lowest the string may settle, and whether the readings leave no doubt that it is in tune. */
    private var lowest = 0.0
    private var unsure = 0.0
    private var decidedAt = 0.0
    private var heldFrom = 0.0
    private var surelyInTune = false

    /** Whether a pluck after "in tune" was off when it was last heard, be it too short to be sure. */
    private var endedOff = false

    /** When the last reading of the note arrived, by the clock of [tick]. */
    private var heardAt = 0.0

    /** Whether the readings since the pluck have agreed on one pitch. */
    private var steady = false
    private var fell = false

    /** Whether the last reading was of quite another pitch than the note. */
    private var leapt = false

    /** In-tune time earned so far, and when the last of it was earned. */
    private var held = 0.0
    private var heldAt = 0.0

    /** The advice on screen, kept through a moment of doubt as long as it can still be true. */
    private var advice: MicCheckPhase? = null
    private var lastSignal = 0.0

    fun turnOn(now: Double) {
        enabled = true
        denied = false
        started = false
        deaf = false
        lastReading = now
        lastSignal = now
        levelCount = 0
        room = Double.MAX_VALUE
        lately = emptyList()
        before = emptyList()
        began = emptyList()
        ownMost = emptyList()
        grew = emptyList()
        leaking = false
        leakSince = null
        faints = emptyList()
        faintRun = 0
        gaps = emptyList()
        restart(now)
    }

    /** The phone's own word on whether it gives this app sound: its microphone switch, or a call that has it. */
    fun setMicOff(off: Boolean) {
        micOff = off
    }

    fun turnOff() {
        enabled = false
        denied = false
        done = emptySet()
        forgetPitch()
        plucked = false
        unfollow()
        confirmed = false
        phase = MicCheckPhase.OFF
        moment = -1.0
        yours = 0.0
        gather = 0.0
        wantsTone = false
        lastTick = null
        level = 0.0
        loudness = 0.0
        meter = 0.0
        paused = false
        hint = MicHint.NONE
        hintUntil = 0.0
    }

    fun deny() {
        denied = true
        done = emptySet()
        confirmed = false
        forgetPitch()
        plucked = false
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

    /** The highest note a string of this tuning can sound when it is as far off as the check still reads it. */
    val highestHz: Double
        get() = targets.maxOrNull()?.let { it * 2.0.pow(FARTHEST_CENTS / 1200) } ?: Double.MAX_VALUE

    fun setHeadphones(
        on: Boolean,
        now: Double,
    ) {
        if (on == headphones) return
        headphones = on
        leaking = false
        leakSince = null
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
        val gap = at - lastReading > GAP_MS
        if (gap && started) gaps = gaps.filter { at - it < SLOW_MS } + at
        lastReading = at
        started = true
        level = sound.level
        if (sound.level > SILENT_LEVEL) lastSignal = at
        if (deaf && !micOff && now - lastReading < DEAF_MS) {
            deaf = false
            // The tone was sounding all along; on speaker, it is the microphone's turn.
            cycleStart = now - TONE_MS
        }
        if (gap || isMuted(at) || isMuted(now)) {
            // What sounds when the microphone listens again was not heard to begin.
            plucked = false
            levelCount = 0
            lately = emptyList()
            loudness = 0.0
            ringSince = null
            faintRun = 0
            if (!gap) return
            // The string may have been turned or plucked meanwhile: what was said of it is not known to hold.
            forgetPitch()
        }
        if (confirmed && at - confirmedAt < HAPTIC_MS) {
            // The string rings on meanwhile: it is read again right after, and its peg may be turned.
            if (steady) {
                lastHeard = at
                anchorAt = at
            }
            return
        }
        val earlier = pluck
        val loud = notice(sound.level, at)
        loudness = (log10(sound.level / room) / 2).coerceIn(0.0, 1.0)
        if (alone && hearsOwnTone(sound, at)) {
            // A string would be read as a blend with the tone. Take turns with it, as on the speaker.
            leaking = true
            cycleStart = now - TONE_MS
            forgetPitch()
            plucked = false
            return
        }
        if (pluck != earlier) {
            before = lately
            began = emptyList()
            ownMost = emptyList()
            grew = emptyList()
        }
        lately = (lately + sound).takeLast(3)
        if (plucked) {
            for (pitch in sound.pitches) {
                if ((outgrows(pitch, sound.level) || isAgain(pitch, sound.level)) &&
                    began.none { same(it, pitch.hz) }
                ) {
                    began = began + pitch.hz
                }
                if (pitch.depth <= SURE_DEPTH && !hasGrown(pitch.hz) && outgrows(pitch, sound.level)) grew = grew + pitch.hz
                val most = ownMost.firstOrNull { same(it.hz, pitch.hz) }
                if (most == null || pitch.own > most.own) ownMost = ownMost.filter { it !== most } + pitch
            }
        }
        val celebrating = confirmed && at - confirmedAt < MatchMoment.REST_MS
        if (plucked && !agreed && loud && at - pluckedAt >= UNCLEAR_MS && !celebrating) {
            suggest(unclear(), at)
            // "In tune" was for an earlier pluck. This one could not be read: the screen must not go on
            // as if it had been.
            if (confirmed && pluckedAt > confirmedAt) {
                confirmed = false
                offSince = null
            }
        }
        // "In tune" was for a string that was heard to its end. One that rings clearly off now was turned, or plucked
        // again, while the microphone did not hear it or could not read it.
        val unread = !plucked || (!agreed && pluckedAt > confirmedAt && at - pluckedAt >= SETTLE_MS)
        // After a gap, or the phone's own buzz, the room is not known yet, and what rings may have been plucked in it
        // and be faint by now.
        val afterGap = (gaps.isNotEmpty() && at - gaps.last() < AFTER_GAP_MS) || at - confirmedAt < HAPTIC_MS + AFTER_GAP_MS
        val off = readsOff(sound, if (afterGap) ECHO_DEPTH else CLEAR_DEPTH)
        ringsOff = if (confirmed && (afterGap || (unread && loud)) && off) ringsOff + 1 else 0
        if (ringsOff >= STEADY_READINGS) {
            // Nor does "right there" hold, until the string is heard anew.
            lastHeard = Double.NEGATIVE_INFINITY
            confirmed = false
            offSince = null
        }
        if (!plucked && sound.level >= QUIET_LEVEL && at - lastHeard >= RING_AFTER_MS) ringsOn(sound, at) else ringSince = null
        if (loud) faintRun = 0 else faint(sound, at)
        if (selected < 0 && !follow(sound, loud, at, now)) return
        if (targetHz <= 0) return
        val note = if (loud && plucked) noteFor(sound) else null
        if (note == null) {
            loudSince = if (sound.level > NOISE_LEVEL) loudSince ?: at else null
            return
        }
        val distance = 1200 * log2(note.hz / targetHz)
        // The moment of "in tune" is not cut short by the next string, plucked early.
        if (celebrating && abs(distance) > FAR_CENTS) {
            forgetPitch()
            return
        }
        loudSince = null
        // One string does not leap: this is a stray reading or, when it stays, another note that starts anew.
        if (steady && recent.isNotEmpty() && abs(distance - recent.last().cents) > LEAP_CENTS) {
            if (!leapt) {
                leapt = true
                return
            }
            forgetPitch()
            peak = 0.0
        }
        leapt = false
        val doubt = doubt(note, sound.level)
        val heard =
            Heard(
                distance,
                at,
                doubt.cents,
                note.own >= OWN_SHARE,
                doubt.others || (doubt.cents > 0 && isMixed(note, sound)),
                doubt.swing,
                doubt.beatHz,
            )
        recent = recent.filter { at - it.at < SLOPE_MS } + heard
        owed = !answered
        owedAt = at
        keepPeak(sound.level, at)
        if (!steady) {
            val needed = if (abs(distance) > FAR_CENTS) FAR_READINGS else STEADY_READINGS
            val newest = recent.takeLast(needed)
            agreed = newest.size == needed &&
                newest.maxOf { it.cents } - newest.minOf { it.cents } <= STEADY_CENTS &&
                newest.count { it.alone } >= needed - 1
            // A string fades from its first moment; a tone that holds its level is no string.
            val falls = sound.level <= minOf(faded(peak), peak * exp(-(at - peakAt) / SLOWEST_MS))
            // By little, twice in a row: one low reading may be the wobble of a tone.
            steady = agreed && falls && (fell || sound.level <= CLEARLY_FADED * peak)
            fell = falls
            if (!steady) {
                if (agreed && at - peakAt >= SUSTAIN_MS) {
                    forgetPitch()
                    plucked = false
                }
                return
            }
            anchor = sound.level
            anchorAt = at
            steadyLevel = sound.level
            fading = false
            // A new note starts where it is, not where the last one was.
            hasCents = false
            if (hinted == MicHint.PLUCK_AGAIN) hintUntil = 0.0
        } else if (sound.level <= FADED * anchor) {
            anchor = sound.level
            anchorAt = at
            fading = fading || anchor <= faded(steadyLevel)
        } else if (at - anchorAt >= SUSTAIN_MS) {
            // It stopped fading: what is left is a tone, a hum or a voice, not the plucked string.
            forgetPitch()
            plucked = false
            return
        }
        lastHeard = at
        heardAt = now
        followedAt = at
        if (selected < 0) lastOfFollowed = heard
        // Never keep saying "tighten" to a string that just went sharp.
        val turnedSharp = distance > 0 && hasCents && (cents < -IN_TUNE_CENTS || median() < -IN_TUNE_CENTS)
        if (turnedSharp) recent = recent.filter { it.cents > 0 }
        raw = median()
        unsure = doubt()
        if (!hasCents || turnedSharp) {
            cents = raw
            hasCents = true
        }
        endedOff = confirmed && pluckedAt > confirmedAt && abs(cents) in EXIT_CENTS..FAR_CENTS
        hz = note.hz
    }

    /**
     * Whether Banjen's own tone has reached the microphone: for [LEAK_MS] a tone at its pitch has held its level, or
     * has risen for longer than the sound of a pluck does.
     */
    private fun hearsOwnTone(
        sound: Sound,
        at: Double,
    ): Boolean {
        val tone =
            toneSounding && selected >= 0 && sound.level >= QUIET_LEVEL &&
                sound.pitches.any { abs(1200 * log2(it.hz / targetHz)) <= LEAK_CENTS }
        val since = leakSince
        if (!tone || since == null || sound.level < LEAK_HELD * leakHigh) {
            leakSince = if (tone) at else null
            leakHigh = sound.level
            leakRises = true
            return false
        }
        leakRises = leakRises && sound.level > leakHigh
        leakHigh = maxOf(leakHigh, sound.level)
        return at - since >= if (leakRises) RISE_MS else LEAK_MS
    }

    private fun suggest(
        what: MicHint,
        at: Double,
    ) {
        hinted = what
        hintUntil = at + HINT_MS
        owed = false
    }

    /** Whether [sound] is clearly the active string, but no longer in tune. */
    private fun readsOff(
        sound: Sound,
        depth: Double,
    ) = targetHz > 0 &&
        notes(sound).any { it.depth <= depth && abs(1200 * log2(it.hz / targetHz)) in EXIT_CENTS..FAR_CENTS }

    /** Why a pluck gave no note: too quiet over what sounded already, or simply not clear. */
    private fun unclear(): MicHint {
        if (loudest >= FAINT_PEAK * maxOf(floor, QUIET_LEVEL / OVER_ROOM)) return MicHint.PLUCK_AGAIN
        val strings = before.any { old -> old.pitches.any { it.depth <= CLEAR_DEPTH } }
        return if (strings) MicHint.REST_OTHERS else MicHint.COME_CLOSER
    }

    /** Whether [hz] can be the string that is being tuned: near the active one, or else near any. */
    private fun isNearString(hz: Double) =
        if (active >= 0) {
            abs(1200 * log2(hz / targetHz)) <= FARTHEST_CENTS
        } else {
            targets.any { abs(1200 * log2(hz / it)) <= FAR_CENTS }
        }

    /** A string that rang before the microphone listened: its pluck was not heard, so the player is asked for another. */
    private fun ringsOn(
        sound: Sound,
        at: Double,
    ) {
        val since = ringSince
        if (notes(sound).none { it.depth <= CLEAR_DEPTH && isNearString(it.hz) }) {
            ringSince = null
        } else if (since == null) {
            ringSince = at
            ringLevel = sound.level
            ringFades = 0
        } else {
            val low = sound.level <= RING_FADED * ringLevel
            ringFades = if (low && sound.level <= ringLevel * exp(-(at - since) / SLOWEST_MS)) ringFades + 1 else 0
            if (at - since >= RING_MS && low) suggest(MicHint.PLUCK_AGAIN, at)
        }
    }

    /** Counts the plucks that are too quiet to read. */
    private fun faint(
        sound: Sound,
        at: Double,
    ) {
        val pitch =
            sound.pitches
                .filter { isNearString(it.hz) }
                .minByOrNull { it.depth }
                ?.let { 1200 * log2(it.hz) }
        if (pitch == null || at - faintAt > FAINT_PLUCK_MS) {
            faintRun = 0
            return
        }
        faintRun = if (faintRun > 0 && abs(pitch - faintPitch) <= STEADY_CENTS) faintRun + 1 else 1
        faintPitch = pitch
        if (faintRun != FAINT_READINGS) return
        faints = faints.filter { at - it < FAINT_MS } + at
        if (faints.size >= 2) suggest(MicHint.COME_CLOSER, at)
    }

    /** Keeps the peak of the note. A tone that only wobbles does not begin again with each new high. */
    private fun keepPeak(
        level: Double,
        at: Double,
    ) {
        if (peak == 0.0 || level > PEAK_RISE * peakLevel) {
            peakLevel = level
            peakAt = at
        }
        peak = maxOf(peak, level)
    }

    /** The level a sound that was as loud as [from] has to fall to before it counts as fading. */
    private fun faded(from: Double) = from * minOf(FADED, 1 - SWING * floor / from)

    /**
     * Keeps track of how loud the room is and whether a pluck just began.
     * Returns whether this reading is loud enough to be a string.
     */
    private fun notice(
        level: Double,
        at: Double,
    ): Boolean {
        val before = if (levelCount < levels.size) Double.MAX_VALUE else levels.min()
        val last = if (levelCount == 0) 0.0 else levels[(levelCount - 1) % levels.size]
        val average = sqrt(ringing)
        ringing = if (levelCount == 0) level * level else ringing + (level * level - ringing) * (1 - exp(-(at - levelAt) / RINGING_MS))
        levelAt = at
        levels[levelCount % levels.size] = level
        levelCount++
        // Two sounds at almost one pitch cancel for a moment, again and again: the room is no quieter for that.
        // And no louder for a string that sounds in it: else a player who never pauses would drown in their own notes.
        room = minOf(sqrt(ringing), if (plucked) room else room * ROOM_GROWTH).coerceAtLeast(QUIET_LEVEL / OVER_ROOM)
        // So high above the last moment, and above any swing of two tones that beat: what rang until now was no room.
        if (level > OVER_ROOM * before && level > OVER_SWING * room) room = minOf(room, before).coerceAtLeast(QUIET_LEVEL / OVER_ROOM)
        val loud = level >= QUIET_LEVEL && level >= OVER_ROOM * room
        if (!loud && level > PLUCK_RISE * before) faintAt = at
        if (loud && level > PLUCK_RISE * before) {
            if (!plucked || at - pluckedAt > ATTACK_MS) {
                rangHz =
                    when {
                        // With a tone at its pitch from before, that tone may be what rang until now.
                        steady && recent.isNotEmpty() && recent.none { it.beatHz > 0 } -> hz

                        ringSince != null && ringFades >= FADE_READINGS -> lately.lastOrNull()?.hz ?: 0.0

                        else -> 0.0
                    }
                floor = before
                rang = maxOf(before, average)
                pluck++
            }
            plucked = true
            pluckedAt = at
            peak = 0.0
            loudest = level
            agreed = false
            steady = false
            fell = false
            fading = false
            answered = false
            owed = false
            open = MicHint.NONE
            recent = emptyList()
        } else if (level < COLLAPSE * last) {
            // Gone at once: a knock, or a hand on the string.
            forgetPitch()
            plucked = false
        }
        loudest = maxOf(loudest, level)
        return loud
    }

    /**
     * The notes [sound] can be. A note also repeats at two and three times its period, so a pitch with a
     * multiple that repeats well is not a note of its own: plucking the high D must not be read as the low D,
     * also not while the low D still rings under it. The higher note is then as clear as the two together.
     */
    private fun notes(sound: Sound): List<Note> {
        val pitches = sound.pitches.ifEmpty { if (sound.hz > 0) listOf(Pitch(sound.hz, 0.0)) else emptyList() }.sortedBy { it.hz }
        val depth = DoubleArray(pitches.size) { pitches[it].depth }
        val echo = BooleanArray(pitches.size)
        val doubted = BooleanArray(pitches.size)
        val under = DoubleArray(pitches.size)
        for (low in pitches.indices) {
            for (high in low + 1 until pitches.size) {
                val times = pitches[high].hz / pitches[low].hz
                if (times < 1.5 || abs(times - Math.round(times)) >= 0.03 * times) continue
                val lower = pitches[low]
                // A note that no string can reach and that does not repeat well is only an overtone of the lower one.
                if (pitches[high].hz > highestHz && pitches[high].depth > maxOf(SURE_DEPTH, 2 * lower.depth)) continue
                val clearer = lower.depth < pitches[high].depth - maxOf(OWN_SHARE, lower.depth)
                // The noise of the attack can pass for overtones of a low string. When the low string only rings on
                // from before the pluck, no more of the sound is its own than was then.
                val grown = hasGrown(lower.hz) || outgrows(lower, sound.level)
                if (clearer && grown && lower.own >= maxOf(OWN_SHARE, lower.depth)) under[high] = lower.hz
                // A low string plucked under its ringing octave has overtones of its own that grew with the pluck.
                val itself =
                    grown && lower.own >= OWN_SHARE && lower.own >= OWN_OVER_DEPTH * lower.depth &&
                        began.any { same(it, lower.hz) }
                if (pitches[high].depth <= ECHO_DEPTH && !itself) {
                    echo[low] = true
                    depth[high] = minOf(depth[high], depth[low])
                } else {
                    doubted[low] = true
                }
            }
        }
        // Nearly all of the sound repeats with another note: this one is only what the overtones of that note suggest.
        val absent =
            pitches.map { one ->
                one.depth > SURE_DEPTH &&
                    pitches.any { all ->
                        val times = one.hz / all.hz
                        all.depth < OWN_SHARE / 2 && (times < 1 / 1.03 || abs(times - Math.round(times)) >= 0.03 * times)
                    }
            }
        return pitches.indices.filter { !echo[it] && !absent[it] }.map {
            Note(pitches[it].hz, depth[it], pitches[it].own, doubted[it], pitches[it].sharpness, pitches[it].soft, under[it])
        }
    }

    private fun hasGrown(hz: Double) = grew.count { same(it, hz) } >= GROWN_READINGS

    /** Whether clearly more of a sound this loud is [pitch]'s own than was before the pluck. */
    private fun outgrows(
        pitch: Pitch,
        level: Double,
    ): Boolean {
        val earlier =
            before.maxOfOrNull { old ->
                old.pitches.filter { same(it.hz, pitch.hz) }.maxOfOrNull { it.own * old.level * old.level } ?: 0.0
            } ?: 0.0
        return pitch.own * level * level > BEGAN * earlier
    }

    /**
     * Whether [pitch] is the string that sounded before the pluck, plucked again: turned to clearly another pitch, or
     * heard to fade until then. It is as clean as before and as much of the sound is its own: under another string,
     * an octave above it for one, neither would hold. And it is no quieter than it was: else it only comes out again
     * from under a string that is gone.
     */
    private fun isAgain(
        pitch: Pitch,
        level: Double,
    ): Boolean {
        if (pitch.depth > SURE_DEPTH || before.any { level < it.level }) return false
        val old =
            before
                .mapNotNull { sound -> sound.pitches.filter { same(it.hz, pitch.hz) && it.depth <= SURE_DEPTH }.minByOrNull { it.depth } }
                .filter { pitch.own >= OWN_AGAIN * it.own }
        return old.any { abs(1200 * log2(pitch.hz / it.hz)) >= MOVED_CENTS } || (old.isNotEmpty() && wasRinging(pitch.hz))
    }

    /** Whether the string that was heard to fade before the pluck is the one that sounds at [hz]. */
    private fun wasRinging(hz: Double) = rangHz > 0 && abs(1200 * log2(hz / rangHz)) <= SAME_CENTS

    private fun same(
        a: Double,
        b: Double,
    ) = abs(a / b - 1) < 0.03

    /** The way to read [sound] that lies within reach of [target], if the sound is that note. */
    private fun noteNear(
        target: Double,
        sound: Sound,
    ): Note? =
        notes(sound)
            .filter { it.depth <= CLEAR_DEPTH && abs(1200 * log2(it.hz / target)) <= FARTHEST_CENTS }
            // What sounded like this before the pluck is not what was plucked.
            .filter { note -> isOwn(note) && began.any { same(it, note.hz) } && !isMasked(note, sound) }
            // A lower note that came with the pluck and repeats better: this one may be only its overtones.
            .filter { note -> note.under <= 0 || began.none { same(it, note.under) } }
            .minByOrNull { it.depth }

    /**
     * Whether [note] may be the string that rang before, with the string an octave above it plucked: that one takes
     * most of the sound, and the two repeat together at a pitch that is neither's.
     */
    private fun isMasked(
        note: Note,
        sound: Sound,
    ) = sound.pitches.any { it.hz > 1.5 * note.hz && it.own >= MASK_OWN } &&
        before.any { old ->
            old.pitches.any {
                it.depth <= SURE_DEPTH && it.own > MASKED * note.own && abs(1200 * log2(it.hz / note.hz)) <= MASK_CENTS
            }
        }

    /**
     * Whether [note] has overtones that are only its own, more of them than noise alone leaves there. Without
     * them it can be two other strings that only together repeat at its pitch, with this string silent.
     */
    private fun isOwn(note: Note): Boolean {
        val most = ownMost.firstOrNull { same(it.hz, note.hz) }?.own ?: 0.0
        return note.own >= maxOf(OWN_SHARE, note.depth) && note.own >= minOf(OWN_PLENTY, OWN_KEPT * most)
    }

    /**
     * Whether other notes sound along with [note]: then a longer period repeats much better than the note's own.
     * For one string in a noisy room it repeats about as well.
     */
    private fun isMixed(
        note: Note,
        sound: Sound,
    ): Boolean {
        val own = sound.pitches.minByOrNull { abs(it.hz - note.hz) }?.depth ?: return false
        return sound.pitches.any { it.hz < MIXED_BELOW * note.hz && it.depth < MIXED_DEPTH * own - MIXED_LESS }
    }

    /**
     * The note of [sound] to judge the string by: one within reach of the string or else, for a selected
     * string, a clean one anywhere. Far from the string it must not be open to doubt: with two strings
     * sounding, what repeats best can be a period of both, an octave or more below either.
     */
    private fun noteFor(sound: Sound): Note? {
        val note = noteNear(targetHz, sound) ?: (if (selected >= 0) clean(sound) else null) ?: return null
        if ((note.doubted || note.under > 0) && abs(1200 * log2(note.hz / targetHz)) > FAR_CENTS) return null
        return if (hidesActive(note, sound)) null else note
    }

    /**
     * Whether [note], far from the active string, is clear only together with a lower note that is right at that
     * string and has overtones of its own: which of the two was plucked cannot be told.
     */
    private fun hidesActive(
        note: Note,
        sound: Sound,
    ): Boolean {
        fun isActive(hz: Double) = abs(1200 * log2(hz / targetHz)) <= FAR_CENTS
        return !isActive(note.hz) &&
            sound.pitches.any { it.hz == note.hz && it.depth > SURE_DEPTH } &&
            sound.pitches.any { isActive(it.hz) && it.depth <= SURE_DEPTH && it.own >= OWN_SHARE / 2 }
    }

    /** A note that is beyond doubt a string: it repeats well, has overtones of its own and began with the pluck. */
    private fun clean(sound: Sound): Note? =
        notes(sound)
            .filter { it.depth <= SURE_DEPTH && isOwn(it) && began.any { hz -> same(hz, it.hz) } }
            .minByOrNull { it.depth }

    /** With no string selected, finds the one being plucked. Returns whether this reading belongs to it. */
    private fun follow(
        sound: Sound,
        loud: Boolean,
        at: Double,
        now: Double,
    ): Boolean {
        if (!loud || !plucked) return followed >= 0
        val last = lastOfFollowed
        val same = if (last != null && at - last.at < FOLLOW_MS) noteNear(targetHz, sound) else null
        if (same != null && abs(1200 * log2(same.hz / targetHz) - last!!.cents) < LEAP_CENTS) {
            strangers = emptyList()
            return true
        }
        // Which string it is must be beyond doubt: only a clean note close to a string moves the screen to it.
        val note = clean(sound) ?: return followed >= 0 && sound.hz <= 0
        keepPeak(sound.level, at)
        val pitch = 1200 * log2(note.hz)
        val alike = strangers.lastOrNull()?.let { at - it.at < SILENCE_MS && abs(pitch - it.cents) < FOLLOW_CENTS } == true
        strangers =
            (if (alike) strangers else emptyList()) +
            doubt(note, sound.level).let { Heard(pitch, at, it.cents, swing = it.swing, beatHz = it.beatHz) }
        owed = true
        owedAt = at
        if (strangers.size < FOLLOW_READINGS) return false

        fun distance(index: Int) = abs(pitch - 1200 * log2(targets[index]))
        val nearest = targets.indices.minByOrNull(::distance)?.takeIf { distance(it) <= FAR_CENTS }
        if (nearest == null) {
            // A clear note, but of no string in particular.
            suggest(MicHint.TAP_STRING, at)
            return false
        }
        if (nearest != followed) {
            // A string that was not plucked is not the one being tuned: the last ring of an earlier string
            // must not take the screen back once the plucked one has faded.
            if (followed >= 0 && pluck == followedPluck) return false
            val earlier = strangers
            val highest = peak
            restart(now)
            followed = nearest
            targetHz = targets[nearest]
            // The readings that named the string are its first readings.
            recent = earlier.dropLast(1).map(::fromTarget)
            peak = highest
            plucked = true
            pluckedAt = at
        } else {
            // The same string, turned far since its last note: its readings go on from here.
            recent = strangers.dropLast(1).map(::fromTarget)
            lastOfFollowed = fromTarget(strangers.last())
        }
        followedPluck = pluck
        followedAt = at
        strangers = emptyList()
        return true
    }

    /** A reading whose cents are from 1 Hz, as one of the active string. */
    private fun fromTarget(it: Heard) = Heard(it.cents - 1200 * log2(targetHz), it.at, it.doubt, swing = it.swing, beatHz = it.beatHz)

    private fun unfollow() {
        followed = -1
        lastOfFollowed = null
        strangers = emptyList()
        if (selected < 0) targetHz = 0.0
    }

    private fun median() = recent.map { it.cents }.sorted()[recent.size / 2]

    /**
     * How far off the readings can be beyond the usual: the middle one of theirs. A tone that beats with the
     * note makes the readings sway around the note's pitch, once for each beat: readings that have stayed
     * together through a whole beat are no farther off than they are apart.
     */
    private fun doubt(): Double {
        val plain = recent.map { it.doubt }.sorted()[recent.size / 2]
        val swing = recent.map { it.swing }.sorted()[recent.size / 2]
        if (swing <= FREE_DOUBT) return plain
        // The tone from before the pluck may be all that is left.
        if (swing >= FARTHEST_CENTS) return FARTHEST_CENTS
        val apart = recent.maxOf { it.cents } - recent.minOf { it.cents }
        val beats = recent.last().beatHz * (recent.last().at - recent.first().at) / 1000
        val seen =
            if (beats >= 1) {
                apart
            } else if (beats > 0) {
                2 * apart / (1 - cos(PI * beats))
            } else {
                FARTHEST_CENTS
            }
        return maxOf(plain, minOf(swing, seen) - FREE_DOUBT)
    }

    /** How far off a reading of [note] can be beyond the usual, and whether that is for what rang before the pluck. */
    private fun doubt(
        note: Note,
        level: Double,
    ): Doubt {
        if (note.sharpness <= 0) return Doubt(FARTHEST_CENTS, false)
        var cents = NEW_DOUBT * note.soft / note.sharpness
        // What rang before is another string when it had a pitch; else it is the room.
        val strings = before.any { old -> old.pitches.any { it.depth <= CLEAR_DEPTH } }
        val others = floorOfOthers(note)
        if (level <= others) return Doubt(FARTHEST_CENTS, strings)
        // What rang before the pluck and still does pulls the reading towards its own overtones.
        val ring = OLD_DOUBT * others * others / (level * level - others * others) / note.sharpness
        val ringing = strings && ring > cents && ring > FREE_DOUBT
        cents = maxOf(cents, ring)
        if (note.doubted) cents = maxOf(cents, DOUBTED_CENTS + FREE_DOUBT)
        // A tone at almost the note's pitch, as loud as what the old sound had at that pitch alone. Whether it
        // still sounds is not known: the same string plucked again has ended it, another string has not.
        // If it does, the two beat, and the reading swings by the tone's share of the distance between them.
        val same =
            before
                .flatMap { it.pitches }
                .filter { abs(1200 * log2(note.hz / it.hz)) <= SAME_CENTS }
                .minByOrNull { it.depth }
        var swing = 0.0
        var beat = 0.0
        if (same != null && !wasRinging(note.hz)) {
            val tone = maxOf(floor, rang) * sqrt(minOf(1.0, same.own))
            val share = if (level > tone) tone / (level - tone) else 1.0
            val apart = abs(1200 * log2(note.hz / same.hz))
            swing = if (share < 1) share / (1 - share) * apart else FARTHEST_CENTS
            // Over a whole beat it still draws the reading towards itself, by its share of the energy.
            cents = maxOf(cents, minOf(1.0, tone * tone / (level * level)) * apart)
            beat = abs(note.hz - same.hz)
        }
        return Doubt((cents - FREE_DOUBT).coerceAtLeast(0.0), ringing, swing, beat)
    }

    /**
     * How loud everything but [note]'s own string was before the pluck. When that string alone was ringing, that
     * is only what did not repeat with it: the pluck ended the rest.
     */
    private fun floorOfOthers(note: Note): Double {
        val old = before.lastOrNull() ?: return floor
        val own = old.pitches.firstOrNull { it.hz == old.hz } ?: return floor
        if (own.depth > SURE_DEPTH || abs(1200 * log2(note.hz / own.hz)) > SAME_CENTS) return floor
        return floor * sqrt(own.depth)
    }

    /** Advances to [now]. Returns true on the one tick that confirms a string. */
    fun tick(
        now: Double,
        reducedMotion: Boolean = false,
    ): Boolean {
        if (!enabled) return false
        val dt = (now - (lastTick ?: now)).coerceIn(0.0, TICK_MS)
        lastTick = now

        val sounding = hasCents && now - lastHeard < SILENCE_MS
        if (sounding) {
            cents += (raw - cents) * (1 - exp(-dt / SMOOTHING_MS))
        } else if (steady) {
            forgetPitch()
        } else if (hasCents) {
            // The note is over, but the readings of a pluck that is just beginning stay.
            hasCents = false
            hz = 0.0
        }

        // A pluck that has just begun may be that string again: it gets its time to become a note.
        if (followed >= 0 && now - followedAt >= FOLLOW_MS + (if (plucked) PLUCK_MS else 0.0)) restart(now)
        // A knock is a pluck that no string followed.
        if (plucked && !sounding && now - maxOf(pluckedAt, lastHeard) >= PLUCK_MS) plucked = false

        if (sounding && active >= 0 && !denied) {
            advice = advise(now)
        } else {
            advice = null
            surelyInTune = false
            // The note ended and doubt kept it without advice: say what would help.
            if (open != MicHint.NONE) suggest(open, now)
            open = MicHint.NONE
            // A string was heard, but not long or clearly enough to say anything about it: say that.
            if (owed && now - owedAt >= UNCLEAR_MS) suggest(unclear(), now)
        }
        val justConfirmed = judge(now, dt, sounding)
        if (micOff || now - lastReading >= (if (started) DEAF_MS else START_MS)) deaf = true
        if (deaf || now - lastReading >= SILENCE_MS) loudness = 0.0
        // A dead microphone confirms nothing: "in tune" must not stay on screen over it.
        if (deaf && confirmed) {
            confirmed = false
            offSince = null
        }

        // On speaker, never talk over a string that is sounding: its player is turning the peg right now.
        if (confirmed || sounding) {
            cycleStart = now - TONE_MS - ECHO_MS
        }
        wantsTone = selected >= 0 && (denied || deaf || alone || cyclePosition(now) < TONE_MS)
        paused = isMuted(now)
        phase = currentPhase(now, sounding)
        hint = currentHint(now, sounding)
        advanceVisuals(now, dt, sounding, reducedMotion)
        return justConfirmed
    }

    /**
     * How far the string may still fall. A plucked string starts sharp and settles within a moment,
     * so only a pitch that stands still, or one that is too low already, says where the string is.
     */
    private fun stillFalling(): Double {
        val first = recent.firstOrNull() ?: return GLIDE_CENTS
        val last = recent.last()
        if (recent.size < SLOPE_READINGS || last.at - first.at < SLOPE_MS / 4) return GLIDE_CENTS
        // The middle one of the slopes between every two readings: one stray reading doesn't move it.
        val slopes = ArrayList<Double>()
        for (i in recent.indices) {
            for (j in i + 1 until recent.size) slopes += (recent[j].cents - recent[i].cents) / (recent[j].at - recent[i].at)
        }
        slopes.sort()
        return (-slopes[slopes.size / 2] * SETTLE_MS).coerceIn(0.0, GLIDE_CENTS)
    }

    /** What the readings say, or null while they leave it open and the advice on screen can't stay. */
    private fun advise(now: Double): MicCheckPhase? {
        lowest = cents - stillFalling()
        surelyInTune = false
        // One stray reading can end the advice on screen; only readings that agree for a moment start another.
        // Right after a new pluck, [cents] is still the last note's.
        val settled = steady && recent.size >= SLOPE_READINGS && recent.last().at - recent.first().at >= SETTLED_MS
        val low = if (cents < -CLOSE_CENTS) MicCheckPhase.FLAT else MicCheckPhase.CLOSE_FLAT
        val high = if (cents > CLOSE_CENTS) MicCheckPhase.SHARP else MicCheckPhase.CLOSE_SHARP
        // Said only where it stays true however far off the readings are.
        val decided =
            when {
                !settled -> null

                cents + unsure < -FAR_CENTS || lowest - unsure > FAR_CENTS -> farther()

                // It may be far: no word for the peg.
                cents - unsure < -FAR_CENTS || cents + unsure > FAR_CENTS -> null

                cents + unsure < -IN_TUNE_CENTS -> low

                lowest - unsure > IN_TUNE_CENTS -> high

                lowest - unsure >= -IN_TUNE_CENTS && cents + unsure <= IN_TUNE_CENTS -> MicCheckPhase.HOLD

                else -> null
            }
        if (decided != null) {
            decidedAt = now
            answered = true
            owed = false
            open = MicHint.NONE
            // The time counts only once the note has faded as a string does.
            // After a stall of the app the last readings are old: the string may have been turned since.
            surelyInTune = decided == MicCheckPhase.HOLD && fading && now - heardAt <= GAP_MS
            return decided
        }
        if (settled && unsure > 0 && !answered) {
            // Open for the doubt alone: that has a reason the player can do something about.
            if (open == MicHint.NONE) openSince = now
            val others = recent.count { it.others || it.swing > it.doubt + FREE_DOUBT } * 2 > recent.size
            open = if (others) MicHint.REST_OTHERS else unclear()
            if (now - openSince >= REST_MS) suggest(open, now)
        }
        // Still open: the string may yet fall, or the room is too loud to be sure. What the screen says stays
        // for a moment while the readings still lean that way; then it is better to say nothing.
        if (now - decidedAt > UNDECIDED_MS) return null
        return when (advice) {
            MicCheckPhase.FLAT, MicCheckPhase.CLOSE_FLAT -> low.takeIf { cents < -IN_TUNE_CENTS && cents >= -FAR_CENTS }
            MicCheckPhase.SHARP, MicCheckPhase.CLOSE_SHARP -> high.takeIf { cents > IN_TUNE_CENTS && cents <= FAR_CENTS }
            MicCheckPhase.HOLD -> MicCheckPhase.HOLD.takeIf { abs(cents) <= IN_TUNE_CENTS }
            MicCheckPhase.FAR -> MicCheckPhase.FAR.takeIf { abs(cents) > FAR_CENTS }
            else -> null
        }
    }

    /** A note far from the string. With no string selected there is no telling whose it is. */
    private fun farther(): MicCheckPhase? {
        if (selected >= 0) return MicCheckPhase.FAR
        suggest(MicHint.TAP_STRING, lastHeard)
        return null
    }

    private fun judge(
        now: Double,
        dt: Double,
        sounding: Boolean,
    ): Boolean {
        if (denied || active < 0) {
            held = 0.0
            return false
        }
        // A note far from the string may be another string: it earns no "in tune", and it takes none away.
        val far = sounding && advice == MicCheckPhase.FAR
        val near = sounding && abs(cents) <= FAR_CENTS
        val off = near && (cents < -IN_TUNE_CENTS || lowest > IN_TUNE_CENTS)
        if (confirmed) {
            if (far) {
                // The mark of the string stays; the words on screen are for what sounds now.
                confirmed = false
                offSince = null
                return false
            }
            if (!sounding && endedOff) {
                confirmed = false
                offSince = null
                return false
            }
            if (!near || (cents >= -EXIT_CENTS && lowest <= EXIT_CENTS)) {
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
        if (off || far || now - heldAt > KEEP_HOLD_MS) {
            held = 0.0
            if (off && sure) done = done - active
        }
        if (!surelyInTune) return false
        if (held == 0.0 || abs(cents - heldFrom) > STILL_CENTS) {
            held = 0.0
            heldFrom = cents
        }
        held += dt
        heldAt = now
        if (held < HOLD_MS) return false
        // The newest reading may be of another pluck already.
        if (leapt || recent.isEmpty() || abs(recent.last().cents) > EXIT_CENTS) return false
        confirmed = true
        endedOff = false
        confirmedAt = now
        held = 0.0
        done = done + active
        return true
    }

    private fun currentPhase(
        now: Double,
        sounding: Boolean,
    ): MicCheckPhase {
        val loud = loudSince
        return when {
            denied -> MicCheckPhase.DENIED
            deaf -> MicCheckPhase.UNAVAILABLE
            confirmed -> MicCheckPhase.IN_TUNE
            active < 0 -> MicCheckPhase.IDLE
            isMuted(now) -> MicCheckPhase.TONE
            !sounding -> if (loud != null && now - loud >= NOISY_MS) MicCheckPhase.NOISY else MicCheckPhase.WAITING
            else -> advice ?: MicCheckPhase.WAITING
        }
    }

    private fun currentHint(
        now: Double,
        sounding: Boolean,
    ): MicHint {
        val turns = advice != null && advice != MicCheckPhase.HOLD && advice != MicCheckPhase.FAR
        return when {
            denied -> MicHint.NONE

            deaf -> if (micOff) MicHint.SILENCED else MicHint.NO_SOUND

            confirmed || paused -> MicHint.NONE

            sounding && advice != null -> if (turns && !sure && selected < 0) MicHint.TAP_STRING else MicHint.NONE

            started && now - lastSignal >= SILENT_MS -> MicHint.SILENCED

            // In-tune time was earned, but the note ended before it was enough.
            !sounding && held > 0 && now - heldAt <= KEEP_HOLD_MS -> MicHint.PLUCK_AGAIN

            now < hintUntil -> hinted

            gaps.size >= SLOW_GAPS && now - gaps.last() < SLOW_MS -> MicHint.TOO_SLOW

            else -> MicHint.NONE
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
        // Up at once, down slowly, as the needle of a level meter.
        meter = ease(meter, loudness, if (loudness > meter) 30.0 else 250.0)
        yours = ease(yours, if (sounding) 1.0 else 0.0, 110.0)
        gather = ease(gather, if (holding) 1.0 else 0.0, if (holding) 150.0 else 110.0)
        if (sounding) beat += MatchMoment.beatHz(targetHz, cents) * dt / 1000
    }

    private fun cyclePosition(now: Double) = (now - cycleStart) % (TONE_MS + LISTEN_MS)

    /** On speaker the microphone would hear Banjen's own tone, so the two take turns. */
    private fun isMuted(now: Double) = !alone && (wantsTone || toneSounding || now < quietUntil)

    private fun restart(now: Double) {
        cycleStart = now
        confirmed = false
        held = 0.0
        offSince = null
        loudSince = null
        advice = null
        hintUntil = 0.0
        answered = false
        owed = false
        open = MicHint.NONE
        ringSince = null
        yours = 0.0
        gather = 0.0
        moment = -1.0
        forgetPitch()
        plucked = false
        unfollow()
    }

    private fun forgetPitch() {
        recent = emptyList()
        agreed = false
        steady = false
        fell = false
        fading = false
        hasCents = false
        lastHeard = Double.NEGATIVE_INFINITY
        hz = 0.0
    }
}
