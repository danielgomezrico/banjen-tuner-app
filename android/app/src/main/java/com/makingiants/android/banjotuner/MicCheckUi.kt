package com.makingiants.android.banjotuner

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Paper = Color(0xFFFFFBE9)
private val StripPaper = Color(0xFFEDE4C8)
private val Rule = Color(0xFFD6C9A8)
private val SoftInk = Color(0xFF5C4A3E)
private val PillBorder = Color(0xFF6B4035)
private val PillShape = RoundedCornerShape(50)
private val MicButtonHeight = 52.dp
private val Balanced = TextStyle(lineBreak = LineBreak.Heading)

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

/** The way in, shown while the check is off. */
@Composable
fun MicCheckButton(
    justTurnedOff: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.94f else 1f, tween(100), label = "mic-button-scale")
    val fill by animateColorAsState(if (justTurnedOff) Paper else MicInk, tween(250), label = "mic-button-fill")
    AnimatedContent(
        targetState = justTurnedOff,
        contentAlignment = Alignment.Center,
        transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(120)) using SizeTransform(clip = false) },
        label = "mic-button",
        modifier =
            modifier
                .testTag("mic_check_button")
                .graphicsLayer(scaleX = scale, scaleY = scale)
                .clip(PillShape)
                .background(fill)
                .border(1.dp, PillBorder, PillShape)
                .clickable(
                    interactionSource = interactionSource,
                    indication = LocalIndication.current,
                    enabled = !justTurnedOff,
                    role = Role.Button,
                    onClick = onClick,
                ),
    ) { off ->
        val ink = if (off) SoftInk else Paper
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.heightIn(min = MicButtonHeight).padding(start = 16.dp, end = 20.dp),
        ) {
            Icon(if (off) AppIcons.MicOff else AppIcons.Mic, contentDescription = null, tint = ink, modifier = Modifier.size(22.dp))
            Text(
                stringResource(if (off) R.string.mic_is_off else R.string.mic_check),
                color = ink,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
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
    reducedMotion: Boolean,
    onTurnOn: () -> Unit,
    onDismiss: () -> Unit,
) {
    MicSheet(
        title = stringResource(R.string.mic_intro_title),
        body = stringResource(R.string.mic_intro_body),
        primary = stringResource(R.string.mic_turn_on),
        primaryIcon = AppIcons.Mic,
        secondary = stringResource(R.string.mic_not_now),
        plays = true,
        reducedMotion = reducedMotion,
        onPrimary = onTurnOn,
        onDismiss = onDismiss,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.rise(2).padding(top = 22.dp).fillMaxWidth(),
        ) {
            IconNote(AppIcons.Headphones, stringResource(R.string.mic_tip_headphones))
            IconNote(AppIcons.Lock, stringResource(R.string.mic_intro_permission))
        }
    }
}

@Composable
fun MicBlockedSheet(
    reducedMotion: Boolean,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    MicSheet(
        title = stringResource(R.string.mic_blocked_title),
        body = stringResource(R.string.mic_blocked_body),
        primary = stringResource(R.string.mic_open_settings),
        secondary = stringResource(R.string.mic_keep_by_ear),
        plays = false,
        reducedMotion = reducedMotion,
        onPrimary = onOpenSettings,
        onDismiss = onDismiss,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MicSheet(
    title: String,
    body: String,
    primary: String,
    secondary: String,
    plays: Boolean,
    reducedMotion: Boolean,
    onPrimary: () -> Unit,
    onDismiss: () -> Unit,
    primaryIcon: ImageVector? = null,
    notes: @Composable () -> Unit = {},
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Paper,
        dragHandle = null,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.navigationBarsPadding().padding(bottom = 12.dp)) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            ) {
                MatchScene(plays, reducedMotion, Paper)
                Text(
                    title,
                    color = MicInk,
                    fontSize = 23.sp,
                    lineHeight = 29.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    style = Balanced,
                    modifier =
                        Modifier
                            .rise(0)
                            .padding(start = 28.dp, end = 28.dp, top = 12.dp)
                            .semantics { heading() },
                )
                Text(
                    body,
                    color = SoftInk,
                    fontSize = 17.sp,
                    lineHeight = 25.sp,
                    textAlign = TextAlign.Center,
                    style = Balanced,
                    modifier = Modifier.rise(1).padding(start = 28.dp, end = 28.dp, top = 8.dp),
                )
                Box(Modifier.padding(horizontal = 24.dp)) { notes() }
            }
            Button(
                onClick = onPrimary,
                colors = ButtonDefaults.buttonColors(containerColor = MicInk, contentColor = Paper),
                modifier =
                    Modifier
                        .rise(3)
                        .padding(start = 24.dp, end = 24.dp, top = 22.dp)
                        .fillMaxWidth()
                        .heightIn(min = 60.dp),
            ) {
                if (primaryIcon != null) {
                    Icon(primaryIcon, contentDescription = null, modifier = Modifier.padding(end = 8.dp).size(22.dp))
                }
                Text(primary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            }
            TextButton(
                onClick = onDismiss,
                colors = ButtonDefaults.textButtonColors(contentColor = MicInk),
                modifier =
                    Modifier
                        .rise(4)
                        .padding(start = 24.dp, end = 24.dp, top = 4.dp)
                        .fillMaxWidth()
                        .heightIn(min = 52.dp),
            ) {
                Text(secondary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** Fades and floats in, each [order] a beat after the one before. */
@Composable
private fun Modifier.rise(order: Int): Modifier {
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, tween(420, delayMillis = 160 + 80 * order, easing = LinearOutSlowInEasing)) }
    return graphicsLayer {
        alpha = shown.value
        translationY = (1 - shown.value) * 22.dp.toPx()
    }
}

@Composable
private fun RowScope.IconNote(
    icon: ImageVector,
    text: String,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
        Icon(
            icon,
            contentDescription = null,
            tint = MicInk,
            modifier = Modifier.background(StripPaper, PillShape).padding(11.dp).size(22.dp),
        )
        Text(
            text,
            color = SoftInk,
            fontSize = 15.sp,
            lineHeight = 20.sp,
            textAlign = TextAlign.Center,
            style = Balanced,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}
