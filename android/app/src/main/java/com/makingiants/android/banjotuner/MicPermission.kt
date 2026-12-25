package com.makingiants.android.banjotuner

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

/** What the system said to the question for the microphone. [CLOSED] is a question that went away without an answer. */
enum class MicAnswer { GRANTED, REFUSED, CLOSED }

/** What the phone knows about the microphone permission. A test puts its own answers here. */
interface MicPermission {
    fun isGranted(): Boolean

    /** True after one refusal, when the system will still ask once more. */
    fun mayAskAgain(): Boolean

    fun ask()
}

/** Create it with the activity: an answer can arrive for a question that an earlier copy of the screen asked. */
class SystemMicPermission(
    private val activity: ComponentActivity,
    onAnswer: (MicAnswer) -> Unit,
) : MicPermission {
    private val question =
        activity.registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
            // No entry at all means that the question went away without an answer.
            onAnswer(
                when (answers[Manifest.permission.RECORD_AUDIO]) {
                    null -> MicAnswer.CLOSED
                    true -> MicAnswer.GRANTED
                    false -> MicAnswer.REFUSED
                },
            )
        }

    override fun isGranted() =
        ContextCompat.checkSelfPermission(activity, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    override fun mayAskAgain() = ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.RECORD_AUDIO)

    override fun ask() = question.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
}

/** The one sheet on the way to the microphone. */
enum class MicSheet {
    NONE,

    /** What the microphone is for, before the system asks. */
    EXPLAIN,

    /** How to allow it in the phone's settings, once the system no longer asks. */
    HELP,
}

/** What this run of the app has learned about the system's question. */
enum class MicQuestion {
    /** Not asked yet, or refused in a way that lets the system ask once more. */
    OPEN,

    /** Refused without a sign whether the system showed its question at all. */
    UNCLEAR,

    /** Refused a second time: the system will not ask again. */
    OVER,
}

/**
 * Where the player is on the way to a listening microphone. It is never stored with the app's settings:
 * a backup would carry "refused" to a new phone, where the system can still ask.
 */
data class MicAccess(
    val sheet: MicSheet = MicSheet.NONE,
    val question: MicQuestion = MicQuestion.OPEN,
    /** The system's question is on screen. */
    val asking: Boolean = false,
    /** Whether the system said, just before it was asked, that the player had refused once. */
    val refusedBefore: Boolean = false,
    /** The player went to the phone's settings to allow the microphone. */
    val inSettings: Boolean = false,
) {
    /** For the activity's own saved state: the system may rebuild the screen while its question is up. */
    fun pack() = intArrayOf(sheet.ordinal, question.ordinal, bit(asking), bit(refusedBefore), bit(inSettings))

    companion object {
        fun unpack(packed: IntArray?): MicAccess {
            if (packed == null || packed.size != 5) return MicAccess()
            return MicAccess(
                MicSheet.entries.getOrElse(packed[0]) { MicSheet.NONE },
                MicQuestion.entries.getOrElse(packed[1]) { MicQuestion.OPEN },
                asking = packed[2] == 1,
                refusedBefore = packed[3] == 1,
                inSettings = packed[4] == 1,
            )
        }

        private fun bit(on: Boolean) = if (on) 1 else 0
    }
}

/** [granted]: the permission; [wanted]: the saved choice; [rationale]: what shouldShowRequestPermissionRationale says now. */
sealed interface MicEvent {
    data class Opened(
        val wanted: Boolean,
        val granted: Boolean,
    ) : MicEvent

    /** The way in, or the switch in the app's settings. */
    data class Tapped(
        val wanted: Boolean,
        val granted: Boolean,
        val rationale: Boolean,
    ) : MicEvent

    /** "Continue" in the explanation. */
    data class Continued(
        val rationale: Boolean,
    ) : MicEvent

    data class Answered(
        val answer: MicAnswer,
        val rationale: Boolean,
        /** It came faster than anyone answers: the system did not show its question. */
        val unseen: Boolean = false,
    ) : MicEvent

    data object OpenedSettings : MicEvent

    data object Dismissed : MicEvent

    /** The screen is back in front, from wherever the player was. */
    data class Returned(
        val wanted: Boolean,
        val granted: Boolean,
        val listening: Boolean,
    ) : MicEvent

    data object TurnedOff : MicEvent
}

/** What the activity has to do, in this order. */
enum class MicEffect {
    ASK,
    OPEN_SETTINGS,
    LISTEN,
    STOP,

    /** Remember that the player wants the check, or that they do not. */
    SAVE,
    FORGET,

    /** The one calm line at the way in: the check is off and the tones still work. */
    SAY_OFF,
}

data class MicStep(
    val access: MicAccess,
    val effects: List<MicEffect> = emptyList(),
)

/**
 * The whole way from a tap to a listening microphone, and every way out of it. A "no" ends in the calm off state,
 * never in a sheet: help with the phone's settings comes only when the player taps and the system stays silent.
 */
fun micStep(
    access: MicAccess,
    event: MicEvent,
): MicStep {
    fun ask(rationale: Boolean) =
        MicStep(access.copy(sheet = MicSheet.NONE, asking = true, refusedBefore = rationale), listOf(MicEffect.ASK))

    return when (event) {
        is MicEvent.Opened -> {
            when {
                event.wanted && event.granted -> MicStep(access, listOf(MicEffect.LISTEN))
                event.wanted -> MicStep(access, listOf(MicEffect.SAY_OFF))
                else -> MicStep(access)
            }
        }

        is MicEvent.Tapped -> {
            when {
                event.granted -> {
                    MicStep(MicAccess(), listOf(MicEffect.SAVE, MicEffect.LISTEN))
                }

                access.question == MicQuestion.OVER && !event.rationale -> {
                    MicStep(access.copy(sheet = MicSheet.HELP))
                }

                // They have read the explanation and agreed before: the permission ran out, or no answer was seen.
                event.wanted || access.question == MicQuestion.UNCLEAR -> {
                    ask(event.rationale)
                }

                else -> {
                    MicStep(access.copy(sheet = MicSheet.EXPLAIN))
                }
            }
        }

        is MicEvent.Continued -> {
            ask(event.rationale)
        }

        is MicEvent.Answered -> {
            answered(access.copy(asking = false), event)
        }

        MicEvent.OpenedSettings -> {
            MicStep(access.copy(sheet = MicSheet.NONE, inSettings = true), listOf(MicEffect.OPEN_SETTINGS))
        }

        MicEvent.Dismissed -> {
            MicStep(access.copy(sheet = MicSheet.NONE))
        }

        is MicEvent.Returned -> {
            val back = access.copy(asking = false, inSettings = false)
            when {
                event.granted && access.inSettings -> MicStep(MicAccess(), listOf(MicEffect.SAVE, MicEffect.LISTEN))

                event.granted && event.wanted && !event.listening -> MicStep(MicAccess(), listOf(MicEffect.LISTEN))

                // Taken away meanwhile. The choice stays saved: the player did not change their mind.
                !event.granted && event.listening -> MicStep(back, listOf(MicEffect.STOP, MicEffect.SAY_OFF))

                else -> MicStep(back)
            }
        }

        MicEvent.TurnedOff -> {
            MicStep(access.copy(sheet = MicSheet.NONE), listOf(MicEffect.STOP, MicEffect.FORGET, MicEffect.SAY_OFF))
        }
    }
}

private fun answered(
    access: MicAccess,
    event: MicEvent.Answered,
): MicStep {
    val calm = listOf(MicEffect.FORGET, MicEffect.SAY_OFF)
    return when {
        event.answer == MicAnswer.GRANTED -> {
            MicStep(MicAccess(), listOf(MicEffect.SAVE, MicEffect.LISTEN))
        }

        event.answer == MicAnswer.CLOSED -> {
            MicStep(access, listOf(MicEffect.SAY_OFF))
        }

        event.rationale -> {
            MicStep(access.copy(question = MicQuestion.OPEN), calm)
        }

        access.refusedBefore -> {
            MicStep(access.copy(question = MicQuestion.OVER), calm)
        }

        // Refused for good on an earlier day, or the second silent refusal in a row, after the player asked for it
        // again: only the phone's settings help.
        event.unseen || access.question == MicQuestion.UNCLEAR -> {
            MicStep(access.copy(sheet = MicSheet.HELP, question = MicQuestion.OVER), listOf(MicEffect.FORGET))
        }

        else -> {
            MicStep(access.copy(question = MicQuestion.UNCLEAR), calm)
        }
    }
}
