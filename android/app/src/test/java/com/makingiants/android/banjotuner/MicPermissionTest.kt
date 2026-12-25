package com.makingiants.android.banjotuner

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MicPermissionTest {
    private val calm = listOf(MicEffect.FORGET, MicEffect.SAY_OFF)
    private val on = listOf(MicEffect.SAVE, MicEffect.LISTEN)

    private fun tapped(
        wanted: Boolean = false,
        granted: Boolean = false,
        rationale: Boolean = false,
    ) = MicEvent.Tapped(wanted, granted, rationale)

    /** Asks and answers once from [access], the way the system reports it. */
    private fun asked(
        access: MicAccess,
        answer: MicAnswer,
        before: Boolean,
        after: Boolean,
    ): MicStep {
        val asking = micStep(access, MicEvent.Continued(before))
        assertEquals(listOf(MicEffect.ASK), asking.effects)
        assertEquals(MicSheet.NONE, asking.access.sheet)
        assertTrue(asking.access.asking)
        return micStep(asking.access, MicEvent.Answered(answer, after)).also { assertFalse(it.access.asking) }
    }

    private val afterFirstNo = asked(MicAccess(), MicAnswer.REFUSED, before = false, after = true).access
    private val afterSecondNo = asked(afterFirstNo, MicAnswer.REFUSED, before = true, after = false).access

    @Test
    fun `opened without the choice does nothing`() {
        for (granted in listOf(true, false)) {
            assertEquals(MicStep(MicAccess()), micStep(MicAccess(), MicEvent.Opened(wanted = false, granted = granted)))
        }
    }

    @Test
    fun `opened with the choice and the permission listens`() =
        assertEquals(
            MicStep(MicAccess(), listOf(MicEffect.LISTEN)),
            micStep(MicAccess(), MicEvent.Opened(wanted = true, granted = true)),
        )

    @Test
    fun `opened with the choice but no permission says one line and asks nothing`() =
        assertEquals(
            MicStep(MicAccess(), listOf(MicEffect.SAY_OFF)),
            micStep(MicAccess(), MicEvent.Opened(wanted = true, granted = false)),
        )

    @Test
    fun `a tap with the permission listens at once`() =
        assertEquals(MicStep(MicAccess(), on), micStep(afterSecondNo, tapped(granted = true)))

    @Test
    fun `the first tap explains before the system asks`() =
        assertEquals(MicStep(MicAccess(MicSheet.EXPLAIN)), micStep(MicAccess(), tapped()))

    @Test
    fun `a tap for a choice whose permission ran out asks at once`() {
        val step = micStep(MicAccess(), tapped(wanted = true))
        assertEquals(listOf(MicEffect.ASK), step.effects)
        assertEquals(MicSheet.NONE, step.access.sheet)
    }

    @Test
    fun `continue closes the explanation and asks`() {
        val step = micStep(MicAccess(MicSheet.EXPLAIN), MicEvent.Continued(rationale = false))
        assertEquals(MicStep(MicAccess(asking = true), listOf(MicEffect.ASK)), step)
    }

    @Test
    fun `yes listens and saves the choice`() =
        assertEquals(MicStep(MicAccess(), on), asked(MicAccess(), MicAnswer.GRANTED, before = false, after = false))

    @Test
    fun `the first no ends calmly and a tap can ask again`() {
        val step = asked(MicAccess(), MicAnswer.REFUSED, before = false, after = true)
        assertEquals(calm, step.effects)
        assertEquals(MicSheet.NONE, step.access.sheet)
        assertEquals(MicSheet.EXPLAIN, micStep(step.access, tapped(rationale = true)).access.sheet)
    }

    @Test
    fun `the second no ends calmly and only the next tap offers the settings`() {
        val step = asked(afterFirstNo, MicAnswer.REFUSED, before = true, after = false)
        assertEquals(calm, step.effects)
        assertEquals(MicSheet.NONE, step.access.sheet)
        assertEquals(MicSheet.HELP, micStep(step.access, tapped()).access.sheet)
    }

    @Test
    fun `a closed question ends calmly and is not a no`() {
        for ((access, rationale) in listOf(MicAccess() to false, afterFirstNo to true)) {
            val step = asked(access, MicAnswer.CLOSED, before = rationale, after = rationale)
            assertEquals(listOf(MicEffect.SAY_OFF), step.effects)
            assertEquals(MicSheet.NONE, step.access.sheet)
            assertEquals(MicSheet.EXPLAIN, micStep(step.access, tapped(rationale = rationale)).access.sheet)
        }
    }

    @Test
    fun `a silent no ends calmly, and the second one in a row offers the settings`() {
        val first = asked(MicAccess(), MicAnswer.REFUSED, before = false, after = false)
        assertEquals(calm, first.effects)
        assertEquals(MicSheet.NONE, first.access.sheet)
        val again = micStep(first.access, tapped())
        assertEquals(listOf(MicEffect.ASK), again.effects)
        val second = micStep(again.access, MicEvent.Answered(MicAnswer.REFUSED, rationale = false))
        assertEquals(listOf(MicEffect.FORGET), second.effects)
        assertEquals(MicSheet.HELP, second.access.sheet)
    }

    @Test
    fun `a no for which no question was shown offers the settings at once`() {
        val asking = micStep(MicAccess(), MicEvent.Continued(rationale = false)).access
        val step = micStep(asking, MicEvent.Answered(MicAnswer.REFUSED, rationale = false, unseen = true))
        assertEquals(MicSheet.HELP, step.access.sheet)
        assertEquals(listOf(MicEffect.FORGET), step.effects)
        val dismissed = micStep(step.access, MicEvent.Dismissed).access
        assertEquals(MicSheet.HELP, micStep(dismissed, tapped()).access.sheet)
        // A no to a question that was shown is still only a no, however quick it was.
        val quick = micStep(asking, MicEvent.Answered(MicAnswer.REFUSED, rationale = true, unseen = true))
        assertEquals(calm, quick.effects)
    }

    @Test
    fun `the system asking again after all is believed`() =
        assertEquals(MicSheet.EXPLAIN, micStep(afterSecondNo, tapped(rationale = true)).access.sheet)

    @Test
    fun `back from the settings with the permission listens and saves`() {
        val left = micStep(afterSecondNo.copy(sheet = MicSheet.HELP), MicEvent.OpenedSettings)
        assertEquals(listOf(MicEffect.OPEN_SETTINGS), left.effects)
        assertEquals(MicSheet.NONE, left.access.sheet)
        assertEquals(
            MicStep(MicAccess(), on),
            micStep(left.access, MicEvent.Returned(wanted = false, granted = true, listening = false)),
        )
    }

    @Test
    fun `back from the settings without the permission stays quiet and still offers them`() {
        val left = micStep(afterSecondNo, MicEvent.OpenedSettings).access
        val back = micStep(left, MicEvent.Returned(wanted = false, granted = false, listening = false))
        assertEquals(emptyList(), back.effects)
        assertEquals(MicSheet.HELP, micStep(back.access, tapped()).access.sheet)
    }

    @Test
    fun `a permission taken away while listening stops and keeps the choice`() {
        val step = micStep(MicAccess(), MicEvent.Returned(wanted = true, granted = false, listening = true))
        assertEquals(MicStep(MicAccess(), listOf(MicEffect.STOP, MicEffect.SAY_OFF)), step)
    }

    @Test
    fun `a permission given back to a saved choice listens`() {
        val step = micStep(MicAccess(), MicEvent.Returned(wanted = true, granted = true, listening = false))
        assertEquals(MicStep(MicAccess(), listOf(MicEffect.LISTEN)), step)
    }

    @Test
    fun `an ordinary return changes nothing`() {
        for (event in listOf(
            MicEvent.Returned(true, true, true),
            MicEvent.Returned(false, true, false),
            MicEvent.Returned(false, false, false),
        )) {
            assertEquals(MicStep(MicAccess()), micStep(MicAccess(), event), "$event")
        }
    }

    @Test
    fun `a dismissed sheet is only gone`() {
        for (sheet in MicSheet.entries) assertEquals(MicStep(MicAccess()), micStep(MicAccess(sheet), MicEvent.Dismissed))
    }

    @Test
    fun `turning off forgets the choice and says so`() =
        assertEquals(
            MicStep(MicAccess(), listOf(MicEffect.STOP, MicEffect.FORGET, MicEffect.SAY_OFF)),
            micStep(MicAccess(), MicEvent.TurnedOff),
        )

    @Test
    fun `survives the activity being rebuilt`() {
        for (sheet in MicSheet.entries) {
            for (question in MicQuestion.entries) {
                for (bits in 0..7) {
                    val access = MicAccess(sheet, question, bits and 1 != 0, bits and 2 != 0, bits and 4 != 0)
                    assertEquals(access, MicAccess.unpack(access.pack()))
                }
            }
        }
        assertEquals(MicAccess(), MicAccess.unpack(null))
        assertEquals(MicAccess(), MicAccess.unpack(intArrayOf(9, 9, 0, 0, 0)))
    }
}
