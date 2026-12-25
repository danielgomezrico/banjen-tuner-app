package com.makingiants.android.banjotuner

import androidx.annotation.StringRes

/**
 * Everything the big words can say while the check is on: one reason or verdict, and one thing to do.
 * The strip only tells the state of the microphone, so nothing is said twice in different words.
 */
enum class MicMessage(
    @param:StringRes val main: Int = 0,
    @param:StringRes val sub: Int = 0,
    val size: MicWords.Size = MicWords.Size.SOFT,
    val aloud: Aloud = Aloud.PROBLEM,
) {
    NOTHING(aloud = Aloud.NEVER),

    /** No string is heard or tapped yet. */
    PLUCK_ANY(R.string.mic_word_pluck_any, R.string.mic_word_pluck_any_sub, aloud = Aloud.NEVER),
    PLUCK(R.string.mic_word_play, aloud = Aloud.NEVER),
    TONE(R.string.mic_word_tone, R.string.mic_word_tone_sub, aloud = Aloud.NEVER),

    /** The session has waited for this string for a while and no note was heard. */
    NOT_HEARD(R.string.mic_word_not_heard, R.string.mic_word_not_heard_sub),
    PLUCK_AGAIN(R.string.mic_word_again, R.string.mic_word_again_sub),
    REST_OTHERS(R.string.mic_word_others, R.string.mic_word_others_sub),
    COME_CLOSER(R.string.mic_word_quiet, R.string.mic_word_quiet_sub),
    TAP_STRING(R.string.mic_word_which, R.string.mic_word_which_sub),
    TOO_SLOW(R.string.mic_word_slow, R.string.mic_word_slow_sub),
    NOISY(R.string.mic_word_noisy, R.string.mic_word_noisy_sub),
    NO_SOUND(R.string.mic_word_no_sound, R.string.mic_word_no_sound_sub),
    SILENCED(R.string.mic_word_silenced, R.string.mic_word_silenced_sub),

    FAR(R.string.mic_word_far, R.string.mic_word_far_sub, aloud = Aloud.VERDICT),
    FAR_LOW(R.string.mic_word_far_low, R.string.mic_word_far_sub, aloud = Aloud.VERDICT),
    FAR_HIGH(R.string.mic_word_far_high, R.string.mic_word_far_sub, aloud = Aloud.VERDICT),

    /** Turn words only for a string that is certain; asking to tap one only when none is tapped. */
    LOW(R.string.mic_word_low, R.string.mic_word_tighten, MicWords.Size.NORMAL, aloud = Aloud.VERDICT),
    LOW_A_LITTLE(R.string.mic_word_low, R.string.mic_word_tighten_little, MicWords.Size.NORMAL, aloud = Aloud.VERDICT),
    LOW_ONLY(R.string.mic_word_low, size = MicWords.Size.NORMAL, aloud = Aloud.VERDICT),
    LOW_UNSURE(R.string.mic_word_low, R.string.mic_word_unsure, MicWords.Size.NORMAL, aloud = Aloud.VERDICT),
    RIGHT(R.string.mic_word_right, R.string.mic_word_hold, MicWords.Size.NORMAL, aloud = Aloud.VERDICT),
    HIGH_A_LITTLE(R.string.mic_word_high, R.string.mic_word_loosen_little, MicWords.Size.NORMAL, aloud = Aloud.VERDICT),
    HIGH(R.string.mic_word_high, R.string.mic_word_loosen, MicWords.Size.NORMAL, aloud = Aloud.VERDICT),
    HIGH_ONLY(R.string.mic_word_high, size = MicWords.Size.NORMAL, aloud = Aloud.VERDICT),
    HIGH_UNSURE(R.string.mic_word_high, R.string.mic_word_unsure, MicWords.Size.NORMAL, aloud = Aloud.VERDICT),
    IN_TUNE(R.string.mic_word_in_tune, size = MicWords.Size.CONFIRM, aloud = Aloud.AT_ONCE),
    ALL_IN_TUNE(R.string.mic_word_all_in_tune, size = MicWords.Size.CONFIRM, aloud = Aloud.AT_ONCE),
    ;

    /** When a screen reader says it: the turns of the tone and the waiting would talk without end. */
    enum class Aloud { NEVER, PROBLEM, VERDICT, AT_ONCE }
}

/** [heardNothing]: the session has waited for this string for a while without a note. */
fun micMessage(
    state: MicCheckState,
    heardNothing: Boolean = false,
): MicMessage =
    when (state.phase) {
        MicCheckPhase.OFF, MicCheckPhase.DENIED -> {
            MicMessage.NOTHING
        }

        MicCheckPhase.UNAVAILABLE -> {
            if (state.hint == MicHint.SILENCED) MicMessage.SILENCED else MicMessage.NO_SOUND
        }

        MicCheckPhase.TONE -> {
            MicMessage.TONE
        }

        MicCheckPhase.IDLE -> {
            reason(state.hint) ?: MicMessage.PLUCK_ANY
        }

        MicCheckPhase.WAITING -> {
            reason(state.hint) ?: if (heardNothing) MicMessage.NOT_HEARD else MicMessage.PLUCK
        }

        MicCheckPhase.NOISY -> {
            reason(state.hint) ?: MicMessage.NOISY
        }

        MicCheckPhase.FAR -> {
            when {
                state.hz <= 0 -> MicMessage.FAR
                state.hz < state.targetHz -> MicMessage.FAR_LOW
                else -> MicMessage.FAR_HIGH
            }
        }

        MicCheckPhase.FLAT -> {
            turn(state, MicMessage.LOW, MicMessage.LOW_ONLY, MicMessage.LOW_UNSURE)
        }

        MicCheckPhase.CLOSE_FLAT -> {
            turn(state, MicMessage.LOW_A_LITTLE, MicMessage.LOW_ONLY, MicMessage.LOW_UNSURE)
        }

        MicCheckPhase.HOLD -> {
            MicMessage.RIGHT
        }

        MicCheckPhase.CLOSE_SHARP -> {
            turn(state, MicMessage.HIGH_A_LITTLE, MicMessage.HIGH_ONLY, MicMessage.HIGH_UNSURE)
        }

        MicCheckPhase.SHARP -> {
            turn(state, MicMessage.HIGH, MicMessage.HIGH_ONLY, MicMessage.HIGH_UNSURE)
        }

        MicCheckPhase.IN_TUNE -> {
            if (state.allDone) MicMessage.ALL_IN_TUNE else MicMessage.IN_TUNE
        }
    }

private fun turn(
    state: MicCheckState,
    certain: MicMessage,
    tapped: MicMessage,
    untapped: MicMessage,
) = when {
    state.sure -> certain
    state.selected >= 0 -> tapped
    else -> untapped
}

private fun reason(hint: MicHint): MicMessage? =
    when (hint) {
        MicHint.NONE -> null
        MicHint.PLUCK_AGAIN -> MicMessage.PLUCK_AGAIN
        MicHint.REST_OTHERS -> MicMessage.REST_OTHERS
        MicHint.COME_CLOSER -> MicMessage.COME_CLOSER
        MicHint.TAP_STRING -> MicMessage.TAP_STRING
        MicHint.NO_SOUND -> MicMessage.NO_SOUND
        MicHint.SILENCED -> MicMessage.SILENCED
        MicHint.TOO_SLOW -> MicMessage.TOO_SLOW
    }

/** The strip's own words: what the microphone is doing, never what the string sounds like. */
enum class MicStripStatus(
    @param:StringRes val text: Int,
) {
    LISTENING(R.string.mic_status_listening),
    PAUSED(R.string.mic_status_paused),
    NO_SOUND(R.string.mic_status_no_sound),
}

fun micStripStatus(state: MicCheckState): MicStripStatus =
    when {
        state.phase == MicCheckPhase.UNAVAILABLE || state.hint == MicHint.SILENCED -> MicStripStatus.NO_SOUND
        state.paused -> MicStripStatus.PAUSED
        else -> MicStripStatus.LISTENING
    }

/** The quieter line under the strip's status, 0 when there is nothing to add. */
@StringRes
fun micStripNote(state: MicCheckState): Int =
    when {
        micStripStatus(state) == MicStripStatus.NO_SOUND -> R.string.mic_note_tones_work
        !state.headphones -> R.string.mic_tip_headphones
        else -> 0
    }

/**
 * Picks what a screen reader says: one verdict for each pluck, once it has settled, another when it turns out to be
 * the other way round, and "in tune" at once. The words on screen change far more often than anyone could listen to.
 * All times are milliseconds.
 */
class MicSpeech {
    companion object {
        const val SETTLED_MS = 600.0

        /** Words that were gone for this long belong to the next pluck; a shorter gap is a moment of doubt. */
        const val NEW_PLUCK_MS = 400.0
    }

    /** What was said last. It stays, so a finger on the words finds it, until something new is to be said. */
    var said = MicMessage.NOTHING
        private set
    private var latest = MicMessage.NOTHING
    private var since = 0.0
    private var quietSince: Double? = null
    private var string = -1

    /** The words of the last pluck are over, so even the same words are news again. */
    private var fresh = true

    /** [string] is the one that [message] is about, -1 for none. */
    fun update(
        message: MicMessage,
        string: Int,
        now: Double,
    ) {
        if (string != this.string) {
            // What was said is not about this string.
            this.string = string
            said = MicMessage.NOTHING
            latest = MicMessage.NOTHING
            fresh = true
        }
        if (message.aloud == MicMessage.Aloud.NEVER) {
            val quiet = quietSince ?: now
            quietSince = quiet
            if (now - quiet >= NEW_PLUCK_MS) fresh = true
            latest = message
            if (message == MicMessage.NOTHING) said = message
            return
        }
        quietSince = null
        if (message != latest) {
            latest = message
            since = now
            if (fresh) {
                fresh = false
                // Emptied for this one update, because a screen reader only reads a text that changes.
                said = MicMessage.NOTHING
                return
            }
        }
        val settled = now - since >= SETTLED_MS
        val due =
            when (message.aloud) {
                MicMessage.Aloud.AT_ONCE -> true
                MicMessage.Aloud.VERDICT -> settled && side(message) != side(said)
                else -> settled
            }
        if (due) said = message
    }

    /** Which way a verdict points: "too low" and "too low, a little" are the same news, "too high" is not. */
    private fun side(message: MicMessage) =
        when (message) {
            MicMessage.LOW, MicMessage.LOW_A_LITTLE, MicMessage.LOW_ONLY, MicMessage.LOW_UNSURE -> MicMessage.LOW
            MicMessage.HIGH, MicMessage.HIGH_A_LITTLE, MicMessage.HIGH_ONLY, MicMessage.HIGH_UNSURE -> MicMessage.HIGH
            else -> message
        }
}
