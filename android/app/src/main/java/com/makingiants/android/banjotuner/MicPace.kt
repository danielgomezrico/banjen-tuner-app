package com.makingiants.android.banjotuner

/**
 * How long a session has been on one string. Without the microphone it moves on by time; while the microphone
 * can hear, a string is left once it is in tune, or when the player asks for the next one.
 */
data class MicSessionWait(
    val waitedMs: Long = 0,
    val untunedMs: Long = 0,
    /** A note of the string was heard since the session came to it. */
    val heard: Boolean = false,
) {
    companion object {
        /** How far into a string's time the session waits until it is in tune. */
        const val IN_TUNE_FROM_MS = 2500L

        /** After this long without "in tune" the session offers the way on. */
        const val OFFER_NEXT_MS = 20_000L
    }

    val over get() = waitedMs >= SECONDS_PER_STRING * 1000L
    val offersNext get() = untunedMs >= OFFER_NEXT_MS

    /** Only then may the screen say that nothing was heard. */
    val heardNothing get() = offersNext && !heard

    fun after(
        ms: Long,
        hearing: Boolean,
        inTune: Boolean,
        note: Boolean = false,
    ) = if (hearing && !inTune) {
        MicSessionWait(IN_TUNE_FROM_MS, untunedMs + ms, heard || note || inTune)
    } else {
        MicSessionWait(waitedMs + ms, heard = heard || note || inTune)
    }
}

/**
 * Keeps the screen on while the player tunes with both hands on the banjo, but not for a phone that was left
 * listening in an empty room. All times are milliseconds.
 */
class MicScreenAwake {
    companion object {
        const val LIMIT_MS = 180_000.0
    }

    private var active = Double.NEGATIVE_INFINITY

    /** A finger on the screen, or a string that is heard. */
    fun used(now: Double) {
        active = now
    }

    fun isOn(
        listening: Boolean,
        now: Double,
    ) = listening && now - active < LIMIT_MS
}
