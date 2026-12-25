package com.makingiants.android.banjotuner

import kotlin.math.ceil

/** At least [atLeast] out of [total]. */
internal data class Share(
    val atLeast: Int,
    val total: Int,
) {
    fun holds(
        count: Int,
        of: Int,
    ) = total == 0 || (of > 0 && count * total >= atLeast * of)

    override fun toString() = if (total == 0) "NONE" else "$atLeast.of($total)"
}

internal fun Int.of(total: Int) = Share(this, total)

internal val NONE = Share(0, 0)

/** How much help a family of scenes gets at least, over its first [scenes] scenes. */
internal data class Floor(
    val scenes: Int,
    /** Clear plucks that got a right answer. */
    val heard: Share = NONE,
    /** The same where nothing else sounds, so an answer is owed. */
    val owed: Share = NONE,
    /** Clear plucks with neither an answer nor a reason, at most. */
    val silent: Int = 0,
    /** Scenes that owe the player a reason and gave it in time. */
    val hinted: Share = NONE,
    /** Notes far from the tapped string that were called far. */
    val far: Share = NONE,
    /** From the pluck to the first right advice in ms, 95 of 100 plucks, the phone's own delay included. */
    val latencyMs: Int = 0,
) {
    fun missedBy(v: Verdict): List<String> =
        listOfNotNull(
            "heard ${v.heard} of ${v.expected}, floor $heard".takeUnless { heard.holds(v.heard, v.expected) },
            "answers owed ${v.owedHeard} of ${v.owed}, floor $owed".takeUnless { owed.holds(v.owedHeard, v.owed) },
            "neither answer nor reason ${v.silent}, at most $silent".takeUnless { v.silent <= silent },
            "reasons ${v.hintsShown} of ${v.hintsOwed}, floor $hinted".takeUnless { hinted.holds(v.hintsShown, v.hintsOwed) },
            "far ${v.farShown} of ${v.farExpected}, floor $far".takeUnless { far.holds(v.farShown, v.farExpected) },
            "p95 latency ${Verdict.percentile(v.latencies, 0.95)} ms, at most $latencyMs"
                .takeUnless { latencyMs == 0 || Verdict.percentile(v.latencies, 0.95) <= latencyMs },
        )

    override fun toString() =
        "Floor($scenes" +
            listOf("heard" to heard, "owed" to owed).filter { it.second != NONE }.joinToString("") { ", ${it.first} = ${it.second}" } +
            (if (silent > 0) ", silent = $silent" else "") +
            listOf("hinted" to hinted, "far" to far).filter { it.second != NONE }.joinToString("") { ", ${it.first} = ${it.second}" } +
            (if (latencyMs > 0) ", latencyMs = $latencyMs" else "") + ")"

    companion object {
        /** One in this many may get lost before a floor breaks, and two screen ticks of latency. */
        private const val SLACK = 30
        private const val SLACK_MS = 35.0

        /** The floor under a measured run, with a little slack: what the report prints. */
        fun of(v: Verdict): Floor {
            fun share(
                count: Int,
                of: Int,
            ) = if (of == 0) NONE else Share((count - 1 - of / SLACK).coerceAtLeast(0), of)
            return Floor(
                v.scenes,
                share(v.heard, v.expected),
                share(v.owedHeard, v.owed),
                v.silent,
                share(v.hintsShown, v.hintsOwed),
                share(v.farShown, v.farExpected),
                if (v.latencies.isEmpty()) 0 else (ceil((Verdict.percentile(v.latencies, 0.95) + SLACK_MS) / 10) * 10).toInt(),
            )
        }
    }
}

/**
 * The ratchet: what the default run of [AcceptanceTest] reaches at least. A row may only be made tighter; a
 * change of the app that needs a looser one makes the app worse. To make the rows again after the app got
 * better, run the default run with -Dacceptance.report=1 (or ACCEPTANCE_REPORT=1) and copy the lines that begin
 * with FLOOR. They are the measured numbers with a little slack. The families where an untrue word is most
 * likely have the most scenes.
 */
internal val FLOORS: Map<String, Floor> =
    mapOf(
        "single" to Floor(12, heard = 11.of(12), owed = 11.of(12), latencyMs = 240),
        "follow" to Floor(12, heard = 11.of(12), owed = 11.of(12), latencyMs = 270),
        "repluck" to Floor(6, heard = 17.of(18), owed = 17.of(18), latencyMs = 230),
        "pegturn" to Floor(8, heard = 7.of(8), owed = 7.of(8), latencyMs = 290),
        "otherstring" to Floor(24, far = 23.of(24)),
        "strum" to Floor(14, heard = 58.of(64), owed = 52.of(55), silent = 1, latencyMs = 290),
        "sympathetic" to Floor(10, heard = 5.of(9), latencyMs = 210),
        "farnoisy" to Floor(10),
        "thin" to Floor(8, heard = 7.of(8), owed = 7.of(8), latencyMs = 210),
        "muted" to Floor(10, heard = 6.of(7), owed = 6.of(7), latencyMs = 240),
        "faroff" to Floor(8, heard = 7.of(8), owed = 7.of(8), latencyMs = 270),
        "ringpair" to Floor(24, heard = 26.of(35), owed = 20.of(21), far = 11.of(12), latencyMs = 220),
        "midnote" to Floor(8, hinted = 7.of(8)),
        "faint" to Floor(5, hinted = 4.of(5)),
        "quiet" to Floor(10, heard = 2.of(3), owed = 2.of(3), latencyMs = 210),
        "aboverange" to Floor(18),
        "commonperiod" to Floor(21, heard = 8.of(12), owed = 6.of(7), far = 17.of(21), latencyMs = 270),
        "nostring" to Floor(10),
        "leakalone" to Floor(5),
        "leakpluck" to Floor(8),
        "sustained" to Floor(5),
        "speakeralone" to Floor(3),
        "speakerpluck" to Floor(4),
        "hpleakalone" to Floor(3),
        "hpleakpluck" to Floor(4),
        "neighbour" to Floor(16, far = 15.of(16)),
        "tunedneighbour" to Floor(14, heard = 13.of(19), owed = 8.of(9), silent = 1, far = 7.of(8), latencyMs = 270),
        "holdrepluck" to Floor(10, heard = 7.of(10), owed = 7.of(10), latencyMs = 210),
        "midrepluck" to Floor(8, heard = 6.of(8), owed = 6.of(8), silent = 1, latencyMs = 210),
        "shortsoft" to Floor(6, heard = 16.of(18), owed = 16.of(18), latencyMs = 240),
        "hardpluck" to Floor(8, heard = 7.of(8), owed = 7.of(8), latencyMs = 360),
        "blip" to Floor(10, heard = 9.of(10), owed = 9.of(10), latencyMs = 360),
        "humtone" to Floor(8),
        "zeros" to Floor(4, hinted = 3.of(4)),
        "gated" to Floor(6, heard = 5.of(6), owed = 5.of(6), latencyMs = 210),
        "burst" to Floor(10, heard = 9.of(10), owed = 9.of(10), latencyMs = 340),
        "stall" to Floor(8),
        "stallslip" to Floor(10),
        "speakerlate" to Floor(4),
        "hpleakfaint" to Floor(4),
    )
