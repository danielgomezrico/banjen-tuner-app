package com.makingiants.android.banjotuner

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sin

internal val MicInk = Color(0xFF49251E)

/** The strip's height at usual text sizes; see [rememberMicStripSize]. */
internal val MicStripHeight = 88.dp

private const val DIMMED = 0.35
private const val SEGMENTS = 60

/** The one short message on the canvas. [size] picks its weight against the strings. */
data class MicWords(
    val main: String,
    val sub: String = "",
    val size: Size = Size.NORMAL,
) {
    enum class Size { SOFT, NORMAL, CONFIRM }
}

/** Where one string's column sits. The label splits the string into an upper and a lower part. */
internal class StringColumn(
    val centerX: Float,
    val bandWidth: Float,
    /** How far from the middle the player's string is drawn at most. */
    val reach: Float,
    val top: Float,
    val gapTop: Float,
    val gapBottom: Float,
    val bottom: Float,
)

/** Opacity of a string that is not the selected one, while the check is listening. */
internal fun asideAlpha(
    check: MicCheck,
    distance: Int,
): Float {
    val wake = if (check.moment >= 0) MatchMoment.wake(check.moment, distance, check.allDone) else 0.0
    return (DIMMED - 0.13 * check.gather + 0.55 * wake).toFloat()
}

internal fun DrawScope.sway(
    check: MicCheck,
    distance: Int,
): Float = if (check.moment < 0) 0f else MatchMoment.swing(check.moment, distance, check.allDone).dp.toPx()

/** The matched string's colour washing over the screen. */
internal fun DrawScope.drawMatchGlow(
    check: MicCheck,
    centerX: Float,
    color: Color,
) {
    val alpha = MatchMoment.glowAlpha(check.moment).toFloat()
    val reach = (size.width * 0.95f * MatchMoment.glowReach(check.moment).toFloat()).coerceAtLeast(1f)
    drawRect(
        brush =
            Brush.horizontalGradient(
                0f to color.copy(alpha = 0f),
                0.25f to color.copy(alpha = 0.3f * alpha),
                0.5f to color.copy(alpha = alpha),
                0.75f to color.copy(alpha = 0.3f * alpha),
                1f to color.copy(alpha = 0f),
                startX = centerX - reach,
                endX = centerX + reach,
            ),
    )
}

/** Rings leaving the string; [avoid] keeps them off the words. */
internal fun DrawScope.drawMatchEchoes(
    check: MicCheck,
    column: StringColumn,
    color: Color,
    avoid: Rect,
) {
    if (check.moment >= MatchMoment.REST_MS) return
    clipRect(avoid.left, avoid.top, avoid.right, avoid.bottom, ClipOp.Difference) {
        MatchMoment.echoes(check.moment).filter { it.alpha > 0 }.forEach { echo ->
            val reach = column.bandWidth * echo.distance.toFloat()
            for (side in listOf(-1, 1)) {
                for ((from, to) in listOf(column.top to column.gapTop, column.gapBottom to column.bottom)) {
                    if (to <= from) continue
                    val path = Path()
                    path.moveTo(column.centerX + side * reach * 0.8f, from)
                    path.quadraticTo(
                        column.centerX + side * reach * 1.2f,
                        (from + to) / 2,
                        column.centerX + side * reach * 0.8f,
                        to,
                    )
                    drawPath(path, color, echo.alpha.toFloat(), Stroke(2.5.dp.toPx()))
                }
            }
        }
    }
}

/** Banjen's string and the player's, or the one string they became. */
internal fun DrawScope.drawMicPair(
    check: MicCheck,
    column: StringColumn,
    wordsBottom: Float,
    idle: Color,
    active: Color,
    seconds: Float,
    reducedMotion: Boolean,
) {
    val parts = listOf(Triple(column.top, column.gapTop, true), Triple(wordsBottom, column.bottom, false))
    if (check.moment >= 0) {
        parts.forEach { (from, to, labelAtEnd) ->
            if (to <= from) return@forEach
            drawPath(zippedString(check, column.centerX, from, to, labelAtEnd, extra = 6.dp.toPx()), idle)
            drawPath(zippedString(check, column.centerX, from, to, labelAtEnd, extra = 0f), active)
        }
        return
    }

    val near =
        if (reducedMotion) 0.0 else ((60 - abs(check.cents)) / 35).coerceIn(0.0, 1.0) * check.yours * (1 - check.gather)
    val pulse = near * cos(PI * check.beat).let { it * it }
    val toneSway = if (check.wantsTone && !reducedMotion) 2.5 else 0.0
    val amplitude = (toneSway * (1 - near) + 6 * pulse) * (1 - check.gather)
    val yoursAmplitude = maxOf(amplitude * 0.8, if (reducedMotion) 0.0 else 1.2 * (1 - check.gather))
    val offset = drawnOffset(check.cents, column.reach) * (1 - 0.75f * check.gather.toFloat())
    val gap = 9.dp.toPx() * (1 - check.gather.toFloat())
    val dashes =
        if (gap < 0.5f) null else PathEffect.dashPathEffect(floatArrayOf(16.dp.toPx() + 9.dp.toPx() - gap, gap))

    parts.forEach { (from, to, _) ->
        if (to <= from) return@forEach
        val tone = wavyString(column.centerX, from, to, amplitude.dp.toPx(), seconds)
        drawPath(tone, idle, style = Stroke(8.dp.toPx(), join = StrokeJoin.Round))
        drawPath(tone, active, style = Stroke(5.dp.toPx(), join = StrokeJoin.Round))
        if (check.yours > 0.02) {
            drawPath(
                wavyString(column.centerX + offset, from, to, yoursAmplitude.dp.toPx(), seconds),
                MicInk,
                check.yours.toFloat(),
                Stroke(3.5.dp.toPx(), join = StrokeJoin.Round, pathEffect = dashes),
            )
        }
    }
}

/** A string that is already in tune while it is not the selected one: thicker. */
internal fun DrawScope.drawDoneString(
    column: StringColumn,
    idle: Color,
    active: Color,
    alpha: Float,
    sway: Float,
    aside: Boolean,
) {
    val width = (if (aside) 4.dp else 14.dp).toPx()
    val edge = (if (aside) 1.dp else 2.dp).toPx()
    for ((from, to) in listOf(column.top to column.gapTop, column.gapBottom to column.bottom)) {
        drawPath(swayingString(column.centerX, from, to, sway), active, alpha, Stroke(width))
        for (side in listOf(-1, 1)) {
            val x = column.centerX + side * (width + edge) / 2
            drawPath(swayingString(x, from, to, sway), idle, alpha, Stroke(edge))
        }
    }
}

private val NoteStyle = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Medium)
private val OrdinalStyle = TextStyle(fontSize = 15.sp)
private const val NOTE_GROWTH = 0.7f

/** How far a grown note pushes its ordinal down, in heights of the note; the letters leave some of their line empty. */
private const val ORDINAL_PUSH = 0.6f

/** [size] drawn [fit] times as large. Android enlarges small text more than big text, so a multiplied sp comes out too large. */
internal fun Density.shrunk(
    size: TextUnit,
    fit: Float,
): TextUnit = if (fit < 1f) (size.toPx() * fit).toSp() else size

/** The tallest that [drawMatchLabel] gets, at the player's text size. */
internal fun DrawScope.matchLabelHeight(measurer: TextMeasurer): Float {
    val note = measurer.measure("G3", NoteStyle).size.height
    return note * (1 + ORDINAL_PUSH) + 1.5.dp.toPx() + measurer.measure("1", OrdinalStyle).size.height
}

internal fun DrawScope.drawMatchLabel(
    measurer: TextMeasurer,
    check: MicCheck,
    note: String,
    ordinal: String,
    centerX: Float,
    y: Float,
    color: Color,
    fit: Float,
) {
    val primary = measurer.measure(note, NoteStyle.copy(color = color, fontSize = shrunk(NoteStyle.fontSize, fit)))
    val secondary = measurer.measure(ordinal, OrdinalStyle.copy(color = color, fontSize = shrunk(OrdinalStyle.fontSize, fit)))
    val moment = check.moment
    val grow = if (moment < 0) 0f else ((MatchMoment.wordScale(moment) - 0.55) / 0.45).toFloat()
    scale(1 + NOTE_GROWTH * grow, Offset(centerX, y)) {
        drawText(primary, topLeft = Offset(centerX - primary.size.width / 2f, y))
    }
    val secondaryY = y + primary.size.height * (1 + ORDINAL_PUSH * grow) + 1.5.dp.toPx()
    drawText(secondary, topLeft = Offset(centerX - secondary.size.width / 2f, secondaryY))
    if (moment >= 0) {
        val side = 18.dp.toPx()
        val at = Offset(centerX + secondary.size.width / 2f + 5.dp.toPx(), secondaryY + (secondary.size.height - side) / 2)
        drawCheckMark(at, side, color, MatchMoment.check(moment).toFloat())
    }
}

/** Measured once per frame, so the string can stop where the words start. */
internal class MicWordsLayout(
    private val main: TextLayoutResult,
    private val sub: TextLayoutResult?,
    private val fit: Float,
    private val gap: Float,
    private val centerX: Float,
    private val top: Float,
    room: ClosedFloatingPointRange<Float>,
    /** With no string of their own the words cross the strings, so they get paper behind them. */
    private val onPaper: Boolean,
) {
    private val width = maxOf(main.size.width, sub?.size?.width ?: 0) * fit
    private val height = (main.size.height + (sub?.let { it.size.height + gap } ?: 0f)) * fit
    private val x = centerX.coerceIn(room.start + width / 2, maxOf(room.start + width / 2, room.endInclusive - width / 2))
    val bounds = Rect(Offset(x - width / 2, top), Size(width, height))

    fun draw(
        scope: DrawScope,
        moment: Double,
    ) = with(scope) {
        val pose = if (moment < 0) 1f else MatchMoment.wordScale(moment).toFloat()
        val alpha = if (moment < 0) 1f else MatchMoment.wordAlpha(moment).toFloat()
        scale(pose, bounds.center) {
            if (onPaper) {
                val paper = bounds.inflate(6.dp.toPx())
                drawRoundRect(Paper, paper.topLeft, paper.size, CornerRadius(12.dp.toPx()), alpha = 0.85f)
            }
            scale(fit, Offset(x, top)) {
                drawText(main, topLeft = Offset(x - main.size.width / 2f, top), alpha = alpha)
                sub?.let {
                    drawText(it, topLeft = Offset(x - it.size.width / 2f, top + main.size.height + gap), alpha = alpha)
                }
            }
        }
    }
}

/** As close to [centerX] as [room] allows. [bottom] is where the strip starts; long words or large system text shrink to stay above it. */
internal fun DrawScope.layoutMicWords(
    measurer: TextMeasurer,
    words: MicWords,
    centerX: Float,
    room: ClosedFloatingPointRange<Float>,
    top: Float,
    bottom: Float,
    onPaper: Boolean = false,
): MicWordsLayout {
    val (fontSize, weight) =
        when (words.size) {
            MicWords.Size.SOFT -> 28.sp to FontWeight.SemiBold
            MicWords.Size.NORMAL -> 36.sp to FontWeight.Bold
            MicWords.Size.CONFIRM -> 56.sp to FontWeight.Bold
        }
    val lineHeight = fontSize * (if (words.size == MicWords.Size.CONFIRM) 1.0 else 1.1)
    val style = TextStyle(color = MicInk, textAlign = TextAlign.Center)
    val main = measurer.measure(words.main, style.copy(fontSize = fontSize, fontWeight = weight, lineHeight = lineHeight))
    val sub = words.sub.takeIf { it.isNotEmpty() }?.let { measurer.measure(it, style.copy(fontSize = 19.sp)) }
    val gap = 4.dp.toPx()
    val margin = 6.dp.toPx()
    val fullWidth = maxOf(main.size.width, sub?.size?.width ?: 0).toFloat()
    val fullHeight = main.size.height + (sub?.let { it.size.height + gap } ?: 0f)
    val fit = min(1f, min((room.endInclusive - room.start) / fullWidth, (bottom - top - margin) / fullHeight)).coerceAtLeast(0.3f)
    return MicWordsLayout(main, sub, fit, gap, centerX, top, room, onPaper)
}

internal fun glowColor(
    idle: Color,
    active: Color,
): Color = lerp(idle, active, 0.6f)

/** Compresses toward the column's edge, so every cent up to the limit still moves the line. */
private fun drawnOffset(
    cents: Double,
    limit: Float,
): Float {
    val a = min(MicCheck.MAX_DRAWN_CENTS, abs(cents))
    return (sign(cents) * limit * 2 * a / (a + MicCheck.MAX_DRAWN_CENTS)).toFloat()
}

private fun wavyString(
    x: Float,
    from: Float,
    to: Float,
    amplitude: Float,
    seconds: Float,
) = string(from, to) { p -> x + amplitude * sin(PI * p).toFloat() * sin(2 * PI * (3 * p + 4.0 * seconds)).toFloat() }

private fun swayingString(
    x: Float,
    from: Float,
    to: Float,
    sway: Float,
) = string(from, to) { p -> x + sway * sin(PI * p).toFloat() }

private fun string(
    from: Float,
    to: Float,
    xAt: (Double) -> Float,
) = Path().apply {
    for (k in 0..SEGMENTS) {
        val p = k.toDouble() / SEGMENTS
        val y = from + (to - from) * p.toFloat()
        if (k == 0) moveTo(xAt(p), y) else lineTo(xAt(p), y)
    }
}

/** One filled shape whose width follows the zip from the label to the string's far end. */
private fun DrawScope.zippedString(
    check: MicCheck,
    x: Float,
    from: Float,
    to: Float,
    labelAtEnd: Boolean,
    extra: Float,
): Path {
    val swing = sway(check, 0)

    fun half(p: Double) = (MatchMoment.width(check.moment, if (labelAtEnd) 1 - p else p).dp.toPx() + extra) / 2

    fun center(p: Double) = x + swing * sin(PI * p).toFloat()
    return Path().apply {
        for (k in 0..SEGMENTS) {
            val p = k.toDouble() / SEGMENTS
            val y = from + (to - from) * p.toFloat()
            if (k == 0) moveTo(center(p) - half(p), y) else lineTo(center(p) - half(p), y)
        }
        for (k in SEGMENTS downTo 0) {
            val p = k.toDouble() / SEGMENTS
            lineTo(center(p) + half(p), from + (to - from) * p.toFloat())
        }
        close()
    }
}

internal fun DrawScope.drawCheckMark(
    topLeft: Offset,
    side: Float,
    color: Color,
    progress: Float,
) {
    if (progress <= 0f) return
    val full =
        Path().apply {
            moveTo(topLeft.x, topLeft.y + side * 0.55f)
            lineTo(topLeft.x + side * 0.33f, topLeft.y + side * 0.85f)
            lineTo(topLeft.x + side, topLeft.y + side * 0.12f)
        }
    val drawn = Path()
    val measure = PathMeasure().apply { setPath(full, false) }
    measure.getSegment(0f, measure.length * progress, drawn, true)
    drawPath(drawn, color, style = Stroke(side * 0.2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
}
