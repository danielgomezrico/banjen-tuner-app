package com.makingiants.android.banjotuner

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val Paper = Color(0xFFFFFBE9)
private val StripPaper = Color(0xFFEDE4C8)
private val Rule = Color(0xFFD6C9A8)
private val SoftInk = Color(0xFF5C4A3E)
private val PillBorder = Color(0xFF6B4035)

private val StatusStyle = TextStyle(fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold)
private val NoteStyle = TextStyle(fontSize = 14.sp, lineHeight = 18.sp)
private val ButtonStyle = TextStyle(fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold)
private val StripSide = 16.dp
private val StripGap = 12.dp
private val StripEdge = 8.dp
private val TurnOffSide = 16.dp
private val TurnOffHeight = 56.dp
private val GlyphSize = 24.dp
private val SheetSide = 24.dp
private const val LEVEL_DOTS = 5

/** The strip's size on this screen, the size at which every status fits on one line, and whether a second line fits. */
data class MicStripSize(
    val height: Dp,
    val status: TextStyle,
    val showsNote: Boolean,
)

/**
 * One height for every phase, measured from the longest text of each kind at the player's text size: the strip
 * never grows or shrinks between two plucks. The second line is the first to go, so that large text takes no
 * room from the words above the strip.
 */
@Composable
fun rememberMicStripSize(): MicStripSize {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val insets = WindowInsets.navigationBars
    val screen = LocalWindowInfo.current.containerSize.width - insets.getLeft(density, direction) - insets.getRight(density, direction)
    val statuses = MicStripStatus.entries.map { stringResource(it.text) }
    val notes = listOf(stringResource(R.string.mic_note_tones_work), stringResource(R.string.mic_tip_headphones))
    val turnOff = stringResource(R.string.mic_turn_off)
    return remember(measurer, density, screen, statuses, notes, turnOff) {
        with(density) {
            val button = measurer.measure(turnOff, ButtonStyle, maxLines = 1).size
            val room = screen - (StripSide * 2 + StripGap + TurnOffSide * 2 + 1.dp).roundToPx() - button.width
            val across = Constraints(maxWidth = room.coerceAtLeast(1))

            // Very large text would break a status inside its only word; it is made just small enough instead.
            val widest = statuses.maxOf { measurer.measure(it, StatusStyle, maxLines = 1, softWrap = false).size.width }
            val fit = (room.toFloat() / widest).coerceIn(0.5f, 1f)
            val status = StatusStyle.copy(fontSize = StatusStyle.fontSize * fit, lineHeight = StatusStyle.lineHeight * fit)
            val statusHeight = statuses.maxOf { measurer.measure(it, status, maxLines = 1).size.height }
            val noteHeight = notes.maxOf { measurer.measure(it, NoteStyle, constraints = across).size.height }
            val needed = GlyphSize.roundToPx() + statusHeight + (StripEdge * 2).roundToPx()
            val withNote = needed + noteHeight
            val least = maxOf(MicStripHeight.roundToPx(), button.height + (StripEdge * 2).roundToPx())
            MicStripSize(maxOf(needed, least).toDp(), status, showsNote = withNote <= least)
        }
    }
}

@Composable
fun micWords(message: MicMessage): MicWords? =
    if (message == MicMessage.NOTHING) {
        null
    } else {
        MicWords(
            stringResource(message.main),
            if (message.sub == 0) "" else stringResource(message.sub),
            message.size,
        )
    }

/** The way in, always in the same place while the check is off. */
@Composable
fun MicCheckButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedButton(
        onClick = onClick,
        border = BorderStroke(1.dp, PillBorder),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = Paper, contentColor = MicInk),
        modifier = modifier.testTag("mic_check_button").heightIn(min = 56.dp),
    ) {
        Icon(AppIcons.Mic, contentDescription = null, modifier = Modifier.size(20.dp))
        Text(
            stringResource(R.string.mic_check),
            style = ButtonStyle,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

/**
 * Said once after the check went off, in the empty place of the ad. Its text grows with the system's text size
 * only as far as two lines still fit under the way in.
 */
@Composable
fun MicOffNotice(modifier: Modifier = Modifier) {
    val size = with(LocalDensity.current) { minOf(16.sp.toPx(), 21.dp.toPx()).toSp() }
    Text(
        text = stringResource(R.string.mic_is_off),
        color = MicInk,
        textAlign = TextAlign.Center,
        style = TextStyle(fontSize = size, lineHeight = size * 1.25f),
        modifier =
            modifier
                .testTag("mic_check_off")
                .background(Paper.copy(alpha = 0.85f), RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp, vertical = 4.dp),
    )
}

/** Always visible while the check is on: what the microphone is doing, and turning it off is one tap. */
@Composable
fun MicCheckStrip(
    state: MicCheckState,
    size: MicStripSize,
    onTurnOff: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val turnOffLabel = stringResource(R.string.mic_turn_off_label)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(StripGap),
        modifier =
            modifier
                .testTag("mic_check_strip")
                .fillMaxWidth()
                // A tap beside the button must not play the string underneath.
                .pointerInput(Unit) { detectTapGestures { } }
                .background(StripPaper)
                .drawBehind { drawLine(Rule, Offset.Zero, Offset(this.size.width, 0f), 1.dp.toPx()) }
                .height(size.height)
                .padding(horizontal = StripSide),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            MicLevel(state.bars, state.paused)
            Text(
                text = stringResource(micStripStatus(state).text),
                color = MicInk,
                style = size.status,
                maxLines = 1,
                modifier = Modifier.testTag("mic_check_status"),
            )
            val note = micStripNote(state)
            if (size.showsNote && note != 0) Text(stringResource(note), color = SoftInk, style = NoteStyle)
        }
        OutlinedButton(
            onClick = onTurnOff,
            border = BorderStroke(1.dp, PillBorder),
            contentPadding = PaddingValues(horizontal = TurnOffSide),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MicInk),
            modifier =
                Modifier
                    .testTag("mic_check_turn_off")
                    .heightIn(min = TurnOffHeight)
                    .semantics { contentDescription = turnOffLabel },
        ) {
            Text(stringResource(R.string.mic_turn_off), style = ButtonStyle, maxLines = 1)
        }
    }
}

/**
 * Proof that the microphone hears: dots that fill with the sound, before there is any verdict. They are rings
 * while Banjen's own tone has its turn, so a microphone that waits does not look like one that is deaf.
 */
@Composable
private fun MicLevel(
    bars: Int,
    paused: Boolean,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.testTag("mic_check_level").clearAndSetSemantics { },
    ) {
        Icon(
            AppIcons.Mic,
            contentDescription = null,
            tint = if (paused) SoftInk.copy(alpha = 0.5f) else MicInk,
            modifier = Modifier.size(GlyphSize),
        )
        Canvas(modifier = Modifier.padding(start = 6.dp).size(70.dp, 10.dp)) {
            val radius = this.size.height / 2
            val step = (this.size.width - this.size.height) / (LEVEL_DOTS - 1)
            for (dot in 0 until LEVEL_DOTS) {
                val at = Offset(radius + dot * step, radius)
                when {
                    paused -> drawCircle(SoftInk, radius - 0.75.dp.toPx(), at, style = Stroke(1.5.dp.toPx()))
                    dot < bars -> drawCircle(MicInk, radius, at)
                    else -> drawCircle(SoftInk, radius / 2, at, alpha = 0.6f)
                }
            }
        }
    }
}

/** The way on when a session waits for a string that does not get in tune. */
@Composable
fun MicNextStringButton(
    isLast: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedButton(
        onClick = onClick,
        border = BorderStroke(1.dp, PillBorder),
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 8.dp),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = Paper, contentColor = MicInk),
        modifier = modifier.testTag("mic_next_string").heightIn(min = 56.dp),
    ) {
        Text(stringResource(if (isLast) R.string.session_stop else R.string.mic_next_string), style = ButtonStyle)
    }
}

/** What a screen reader says by itself. Always there, because only a change of a known node is read aloud. */
@Composable
fun MicSaid(
    text: String,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .testTag("mic_check_said")
            .fillMaxWidth()
            .height(1.dp)
            .semantics {
                liveRegion = LiveRegionMode.Polite
                if (text.isNotEmpty()) contentDescription = text
            },
    )
}

/** The words of [message] as one sentence. [note] is the string they are about. */
@Composable
fun micSaidText(
    message: MicMessage,
    note: String?,
): String =
    when {
        message == MicMessage.ALL_IN_TUNE -> {
            stringResource(R.string.mic_said_all_in_tune)
        }

        message == MicMessage.IN_TUNE && note != null -> {
            stringResource(R.string.mic_said_in_tune, note)
        }

        else -> {
            micWords(message)?.run { listOf(main, sub).filter { it.isNotEmpty() }.joinToString(". ").replace('\n', ' ') }.orEmpty()
        }
    }

/** The switch shows whether Banjen really listens, not what was once chosen. */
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
                .toggleable(value = state.listening, role = Role.Switch, onValueChange = onChange)
                .heightIn(min = 60.dp)
                .padding(vertical = 8.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(stringResource(R.string.mic_check), color = MicInk, fontSize = 18.sp)
            Text(
                text =
                    stringResource(
                        when {
                            !state.listening -> R.string.mic_note_off
                            micStripStatus(state) == MicStripStatus.NO_SOUND -> R.string.mic_note_no_sound
                            else -> R.string.mic_note_on
                        },
                    ),
                color = SoftInk,
                fontSize = 16.sp,
            )
        }
        Switch(
            checked = state.listening,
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

/** Shown before Android's own question, so that question is no surprise. What happens to the sound comes first. */
@Composable
fun MicIntroSheet(
    onContinue: () -> Unit,
    onDismiss: () -> Unit,
) {
    MicSheet(
        title = stringResource(R.string.mic_intro_title),
        primary = stringResource(R.string.mic_continue),
        secondary = stringResource(R.string.mic_not_now),
        onPrimary = onContinue,
        onDismiss = onDismiss,
    ) {
        SheetText(stringResource(R.string.mic_intro_privacy), FontWeight.SemiBold)
        Row(modifier = Modifier.fillMaxWidth().clearAndSetSemantics { }) {
            val low = stringResource(R.string.mic_word_low).replace('\n', ' ')
            val high = stringResource(R.string.mic_word_high).replace('\n', ' ')
            val inTune = stringResource(R.string.mic_word_in_tune).replace('\n', ' ')
            val style = legendStyle(listOf(low, high, inTune))
            LegendItem(low, style, yours = -11)
            LegendItem(high, style, yours = 11)
            LegendItem(inTune, style, yours = null)
        }
        SheetText(stringResource(R.string.mic_intro_body))
        SheetText(stringResource(R.string.mic_intro_headphones))
        SheetText(stringResource(R.string.mic_intro_permission))
    }
}

/** Only for a player who asked for the microphone again after the phone stopped asking. */
@Composable
fun MicHelpSheet(
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    MicSheet(
        title = stringResource(R.string.mic_help_title),
        primary = stringResource(R.string.mic_open_settings),
        secondary = stringResource(R.string.mic_keep_by_ear),
        onPrimary = onOpenSettings,
        onDismiss = onDismiss,
    ) {
        SheetText(stringResource(R.string.mic_help_body))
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
        val scroll = rememberScrollState()
        Column(modifier = Modifier.navigationBarsPadding().padding(start = SheetSide, end = SheetSide, bottom = 16.dp)) {
            Column(
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier =
                    Modifier
                        .weight(1f, fill = false)
                        .drawWithContent {
                            drawContent()
                            // The text goes on: it fades out instead of being cut by the buttons.
                            if (scroll.canScrollForward) {
                                val from = size.height - 40.dp.toPx()
                                drawRect(Brush.verticalGradient(listOf(Paper.copy(alpha = 0f), Paper), from), Offset(0f, from))
                            }
                        }.verticalScroll(scroll),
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
            val window = LocalWindowInfo.current.containerSize
            val isShort = isShortScreen(with(LocalDensity.current) { window.height.toDp().value })
            if (isShort && window.width > window.height) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(top = 12.dp)) {
                    SheetPrimary(primary, onPrimary, Modifier.weight(1f))
                    SheetSecondary(secondary, onDismiss, Modifier.weight(1f))
                }
            } else {
                SheetPrimary(primary, onPrimary, Modifier.padding(top = 20.dp).fillMaxWidth())
                SheetSecondary(secondary, onDismiss, Modifier.padding(top = 16.dp).fillMaxWidth())
            }
        }
    }
}

@Composable
private fun SheetPrimary(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(containerColor = MicInk, contentColor = Paper),
        modifier = modifier.heightIn(min = 60.dp),
    ) {
        Text(text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    }
}

@Composable
private fun SheetSecondary(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    OutlinedButton(
        onClick = onClick,
        border = BorderStroke(1.dp, PillBorder),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = MicInk),
        modifier = modifier.heightIn(min = 60.dp),
    ) {
        Text(text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    }
}

@Composable
private fun SheetText(
    text: String,
    weight: FontWeight = FontWeight.Normal,
) {
    Text(text, color = MicInk, fontSize = 18.sp, lineHeight = 26.sp, fontWeight = weight)
}

/** Large text is made just small enough that no word breaks inside its third of the sheet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun legendStyle(labels: List<String>): TextStyle {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val sheet =
        with(density) {
            minOf(
                LocalWindowInfo.current.containerSize.width
                    .toDp(),
                BottomSheetDefaults.SheetMaxWidth,
            )
        }
    return remember(measurer, density, sheet, labels) {
        val style = TextStyle(fontSize = 16.sp, textAlign = TextAlign.Center)
        val widest = labels.flatMap { it.split(' ') }.maxOf { measurer.measure(it, style, maxLines = 1).size.width }
        val room = with(density) { ((sheet - SheetSide * 2) / 3 - 4.dp).toPx() }
        style.copy(fontSize = density.shrunk(style.fontSize, (room / widest).coerceIn(0.5f, 1f)))
    }
}

/** [yours] is the dashed line's side in dp; null draws the joined string. */
@Composable
private fun androidx.compose.foundation.layout.RowScope.LegendItem(
    label: String,
    style: TextStyle,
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
        Text(label, color = MicInk, style = style)
    }
}
