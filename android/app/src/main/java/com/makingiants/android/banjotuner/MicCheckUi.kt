package com.makingiants.android.banjotuner

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Paper = Color(0xFFFFFBE9)
private val StripPaper = Color(0xFFEDE4C8)
private val Rule = Color(0xFFD6C9A8)
private val SoftInk = Color(0xFF5C4A3E)
private val PillBorder = Color(0xFF6B4035)
private val PillShape = RoundedCornerShape(50)

@Composable
fun micWords(state: MicCheckState): MicWords? {
    val aLittle = stringResource(R.string.mic_word_a_little)

    fun turn(way: String) = if (state.sure) way else ""
    return when (state.phase) {
        MicCheckPhase.OFF, MicCheckPhase.DENIED, MicCheckPhase.IDLE -> {
            null
        }

        MicCheckPhase.UNAVAILABLE -> {
            MicWords(
                stringResource(R.string.mic_word_unavailable),
                stringResource(R.string.mic_word_unavailable_sub),
                MicWords.Size.SOFT,
            )
        }

        MicCheckPhase.TONE -> {
            MicWords(
                stringResource(R.string.mic_word_tone),
                stringResource(R.string.mic_word_tone_sub),
                MicWords.Size.SOFT,
            )
        }

        MicCheckPhase.WAITING -> {
            MicWords(stringResource(R.string.mic_word_play), size = MicWords.Size.SOFT)
        }

        MicCheckPhase.NOISY -> {
            MicWords(
                stringResource(R.string.mic_word_noisy),
                stringResource(R.string.mic_word_noisy_sub),
                MicWords.Size.SOFT,
            )
        }

        MicCheckPhase.FLAT -> {
            MicWords(stringResource(R.string.mic_word_low), turn(stringResource(R.string.mic_word_tighten)))
        }

        MicCheckPhase.CLOSE_FLAT -> {
            MicWords(stringResource(R.string.mic_word_low), "${stringResource(R.string.mic_word_tighten)}\n$aLittle")
        }

        MicCheckPhase.HOLD -> {
            MicWords(stringResource(R.string.mic_word_right), stringResource(R.string.mic_word_hold))
        }

        MicCheckPhase.CLOSE_SHARP -> {
            MicWords(stringResource(R.string.mic_word_high), "${stringResource(R.string.mic_word_loosen)}\n$aLittle")
        }

        MicCheckPhase.SHARP -> {
            MicWords(stringResource(R.string.mic_word_high), turn(stringResource(R.string.mic_word_loosen)))
        }

        MicCheckPhase.IN_TUNE -> {
            MicWords(
                stringResource(if (state.allDone) R.string.mic_word_all_in_tune else R.string.mic_word_in_tune),
                size = MicWords.Size.CONFIRM,
            )
        }
    }
}

/** The quiet way in, shown while the check is off. */
@Composable
fun MicCheckLink(
    justTurnedOff: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Text(
        text = stringResource(if (justTurnedOff) R.string.mic_is_off else R.string.mic_check),
        color = SoftInk,
        fontSize = 16.sp,
        textDecoration = if (justTurnedOff) null else TextDecoration.Underline,
        modifier =
            modifier
                .testTag("mic_check_link")
                .clip(PillShape)
                .clickable(enabled = !justTurnedOff, role = Role.Button, onClick = onClick)
                .heightIn(min = 48.dp)
                .padding(vertical = 12.dp)
                .background(Paper.copy(alpha = 0.85f), PillShape)
                .padding(horizontal = 12.dp),
    )
}

/** Always visible while the check is on, so turning it off is one tap. */
@Composable
fun MicCheckStrip(
    state: MicCheckState,
    notes: List<Note>,
    canDeselect: Boolean,
    onTurnOff: () -> Unit,
    onFix: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val turnOffLabel = stringResource(R.string.mic_turn_off_label)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier =
            modifier
                .testTag("mic_check_strip")
                .fillMaxWidth()
                .background(StripPaper)
                .drawBehind { drawLine(Rule, Offset.Zero, Offset(size.width, 0f), 1.dp.toPx()) }
                .heightIn(min = MicStripHeight)
                .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            val spoken = spokenStatus(state, notes)
            val hint = matchHint(state, canDeselect)
            Text(
                text = matchTitle(state, notes),
                color = MicInk,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 21.sp,
                modifier =
                    Modifier.semantics {
                        liveRegion = LiveRegionMode.Polite
                        contentDescription = spoken
                    },
            )
            if (state.denied) {
                Text(
                    text = stringResource(R.string.mic_fix),
                    color = MicInk,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    textDecoration = TextDecoration.Underline,
                    modifier =
                        Modifier
                            .clickable(role = Role.Button, onClick = onFix)
                            .heightIn(min = 48.dp)
                            .padding(vertical = 12.dp),
                )
            } else if (hint != null) {
                Text(stringResource(hint), color = SoftInk, fontSize = 14.sp, lineHeight = 18.sp)
            } else if (state.active >= 0) {
                val target = "%.1f".format(state.targetHz)
                Text(
                    text =
                        if (state.hz > 0) {
                            stringResource(R.string.mic_hz_heard, "%.1f".format(state.hz), target)
                        } else {
                            stringResource(R.string.mic_hz_target, target)
                        },
                    color = SoftInk,
                    fontSize = 14.sp,
                )
            }
            if (state.listening && state.active < 0 && !state.headphones) {
                Text(stringResource(R.string.mic_tip_headphones), color = SoftInk, fontSize = 14.sp)
            }
        }
        OutlinedButton(
            onClick = onTurnOff,
            border = BorderStroke(1.dp, PillBorder),
            contentPadding = PaddingValues(horizontal = 16.dp),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MicInk),
            modifier =
                Modifier
                    .testTag("mic_check_turn_off")
                    .heightIn(min = 52.dp)
                    .semantics { contentDescription = turnOffLabel },
        ) {
            Text(stringResource(R.string.mic_turn_off), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** Which string the readings are compared with, and whether the player or Banjen chose it. */
@Composable
private fun matchTitle(
    state: MicCheckState,
    notes: List<Note>,
): String {
    val note = notes.getOrNull(state.active)
    return when {
        state.denied -> {
            stringResource(R.string.mic_status_blocked)
        }

        state.phase == MicCheckPhase.UNAVAILABLE -> {
            stringResource(R.string.mic_status_unavailable)
        }

        note == null -> {
            stringResource(R.string.mic_match_any)
        }

        else -> {
            val title =
                when {
                    state.selected >= 0 -> R.string.mic_match_selected
                    state.sure -> R.string.mic_match_heard
                    else -> R.string.mic_match_closest
                }
            stringResource(title, note.name, notes.size - state.active)
        }
    }
}

private fun matchHint(
    state: MicCheckState,
    canDeselect: Boolean,
): Int? =
    when {
        !state.hearing -> null
        state.active < 0 -> R.string.mic_match_any_hint
        state.selected >= 0 -> R.string.mic_match_selected_hint.takeIf { canDeselect && state.hz <= 0 }
        state.sure -> null
        else -> R.string.mic_match_closest_hint
    }

@Composable
private fun spokenStatus(
    state: MicCheckState,
    notes: List<Note>,
): String {
    val title = matchTitle(state, notes)
    val words = micWords(state)
    return when {
        words == null || state.phase == MicCheckPhase.UNAVAILABLE -> {
            title
        }

        state.phase == MicCheckPhase.IN_TUNE && state.allDone -> {
            stringResource(R.string.mic_said_all_in_tune)
        }

        state.phase == MicCheckPhase.IN_TUNE -> {
            stringResource(R.string.mic_said_in_tune, notes.getOrNull(state.active)?.name.orEmpty())
        }

        else -> {
            "$title. ${words.main}. ${words.sub}".replace('\n', ' ').trim()
        }
    }
}

@Composable
fun MicCheckSettingRow(
    state: MicCheckState,
    onChange: (Boolean) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier =
            Modifier
                .testTag("mic_check_setting")
                .fillMaxWidth()
                .toggleable(value = state.enabled, role = Role.Switch, onValueChange = onChange)
                .heightIn(min = 60.dp)
                .padding(vertical = 8.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(stringResource(R.string.mic_check), color = MicInk, fontSize = 18.sp)
            Text(
                text =
                    stringResource(
                        when {
                            state.denied -> R.string.mic_note_blocked
                            state.enabled -> R.string.mic_note_on
                            else -> R.string.mic_note_off
                        },
                    ),
                color = SoftInk,
                fontSize = 16.sp,
            )
        }
        Switch(
            checked = state.enabled,
            onCheckedChange = null,
            colors =
                SwitchDefaults.colors(
                    checkedTrackColor = MicInk,
                    checkedThumbColor = Paper,
                    uncheckedTrackColor = StripPaper,
                    uncheckedThumbColor = SoftInk,
                    uncheckedBorderColor = SoftInk,
                ),
        )
    }
}

/** Shown before Android's own permission question, so that question is no surprise. */
@Composable
fun MicIntroSheet(
    onTurnOn: () -> Unit,
    onDismiss: () -> Unit,
) {
    MicSheet(
        title = stringResource(R.string.mic_intro_title),
        primary = stringResource(R.string.mic_turn_on),
        secondary = stringResource(R.string.mic_not_now),
        onPrimary = onTurnOn,
        onDismiss = onDismiss,
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            LegendItem(stringResource(R.string.mic_word_low).replace('\n', ' '), yours = -11)
            LegendItem(stringResource(R.string.mic_word_high).replace('\n', ' '), yours = 11)
            LegendItem(stringResource(R.string.mic_word_in_tune).replace('\n', ' '), yours = null)
        }
        SheetText(buildAnnotatedString { append(stringResource(R.string.mic_intro_body)) })
        SheetText(
            buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(stringResource(R.string.mic_intro_headphones)) }
                append(" ")
                append(stringResource(R.string.mic_intro_headphones_why))
            },
        )
        SheetText(buildAnnotatedString { append(stringResource(R.string.mic_intro_permission)) })
    }
}

@Composable
fun MicBlockedSheet(
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    MicSheet(
        title = stringResource(R.string.mic_blocked_title),
        primary = stringResource(R.string.mic_open_settings),
        secondary = stringResource(R.string.mic_keep_by_ear),
        onPrimary = onOpenSettings,
        onDismiss = onDismiss,
    ) {
        SheetText(buildAnnotatedString { append(stringResource(R.string.mic_blocked_body)) })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MicSheet(
    title: String,
    primary: String,
    secondary: String,
    onPrimary: () -> Unit,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Paper,
    ) {
        Column(modifier = Modifier.navigationBarsPadding().padding(start = 24.dp, end = 24.dp, bottom = 16.dp)) {
            Column(
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            ) {
                Text(
                    title,
                    color = MicInk,
                    fontSize = 26.sp,
                    lineHeight = 31.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.semantics { heading() },
                )
                content()
            }
            Button(
                onClick = onPrimary,
                colors = ButtonDefaults.buttonColors(containerColor = MicInk, contentColor = Paper),
                modifier = Modifier.padding(top = 20.dp).fillMaxWidth().heightIn(min = 60.dp),
            ) {
                Text(primary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            }
            OutlinedButton(
                onClick = onDismiss,
                border = BorderStroke(1.dp, PillBorder),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MicInk),
                modifier = Modifier.padding(top = 8.dp).fillMaxWidth().heightIn(min = 60.dp),
            ) {
                Text(secondary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun SheetText(text: androidx.compose.ui.text.AnnotatedString) {
    Text(text, color = MicInk, fontSize = 18.sp, lineHeight = 26.sp)
}

/** [yours] is the dashed line's side in dp; null draws the joined string. */
@Composable
private fun androidx.compose.foundation.layout.RowScope.LegendItem(
    label: String,
    yours: Int?,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
        Canvas(modifier = Modifier.size(64.dp, 56.dp)) {
            val x = center.x - (yours ?: 0) / 2f * density

            fun line(
                at: Float,
                color: Color,
                width: Float,
                dashes: PathEffect? = null,
            ) = drawLine(color, Offset(at, 0f), Offset(at, size.height), width * density, pathEffect = dashes)
            line(x, Color(0xFF9C5C2A), if (yours == null) 32f else 8f)
            line(x, Color(0xFFE89C5A), if (yours == null) 26f else 5f)
            if (yours != null) {
                val dashes = PathEffect.dashPathEffect(floatArrayOf(16 * density, 9 * density))
                line(center.x + yours * density, MicInk, 3.5f, dashes)
            }
        }
        Text(label, color = MicInk, fontSize = 16.sp, textAlign = TextAlign.Center)
    }
}
