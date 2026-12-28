package com.makingiants.android.banjotuner

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.pow

private const val MIDDLE = 2
private const val MIDDLE_COLOURS = 3
private const val REVEAL_MS = 700.0
private const val REVEAL_STAGGER_MS = 90.0

/** The main screen in miniature, with the same strings and the same match. [plays] shows one being tuned; otherwise it only hums. */
@Composable
fun MatchScene(
    plays: Boolean,
    reducedMotion: Boolean,
    paper: Color,
    modifier: Modifier = Modifier,
) {
    var elapsed by remember { mutableDoubleStateOf(0.0) }
    if (!reducedMotion) {
        LaunchedEffect(Unit) {
            val start = withFrameNanos { it }
            while (true) withFrameNanos { elapsed = (it - start) / 1e6 }
        }
    }
    val cue by remember(plays) {
        derivedStateOf { MatchDemo.cue(elapsed % MatchDemo.LOOP_MS).takeIf { plays } }
    }
    Box(modifier.fillMaxWidth().height(if (plays) 268.dp else 180.dp).clearAndSetSemantics {}) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Brush.verticalGradient(colorStops = bgGradientStops.toTypedArray()))
            drawRect(
                Brush.radialGradient(
                    listOf(Color.Transparent, Color.Black.copy(alpha = 0.18f)),
                    Offset(size.width / 2, size.height * 0.45f),
                    size.width * 0.75f,
                ),
            )
        }
        Canvas(
            Modifier.fillMaxSize().graphicsLayer {
                if (plays &&
                    !reducedMotion
                ) {
                    alpha = MatchDemo.alpha(elapsed % MatchDemo.LOOP_MS).toFloat()
                }
            },
        ) {
            val pose =
                when {
                    !plays -> MatchDemo.ALONE
                    reducedMotion -> MatchDemo.STILL
                    else -> MatchDemo.pose(elapsed % MatchDemo.LOOP_MS)
                }
            drawMatchedString(pose, end = size.height * (if (plays) 0.72f else 1f), elapsed, reducedMotion)
        }
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Brush.verticalGradient(listOf(paper.copy(alpha = 0f), paper), startY = size.height * 0.5f, endY = size.height * 0.92f))
        }
        cue?.let { now ->
            AnimatedContent(
                targetState = now,
                contentAlignment = Alignment.Center,
                transitionSpec = {
                    val pop = spring<Float>(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow)
                    (fadeIn(tween(160)) + scaleIn(pop, if (targetState == MatchDemo.Cue.IN_TUNE) 0.5f else 0.85f)) togetherWith
                        fadeOut(tween(110))
                },
                label = "match-cue",
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp).fillMaxWidth(),
            ) { shown ->
                Text(
                    stringResource(
                        when (shown) {
                            MatchDemo.Cue.LOW -> R.string.mic_word_low
                            MatchDemo.Cue.HIGH -> R.string.mic_word_high
                            MatchDemo.Cue.RIGHT -> R.string.mic_word_right
                            MatchDemo.Cue.IN_TUNE -> R.string.mic_word_in_tune
                        },
                    ).replace('\n', ' '),
                    color = MicInk,
                    fontSize = 34.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            }
        }
    }
}

private fun DrawScope.drawMatchedString(
    pose: MatchPose,
    end: Float,
    elapsed: Double,
    reducedMotion: Boolean,
) {
    val band = size.width / stringPalette.size

    fun revealed(distance: Int) =
        if (reducedMotion) 1f else (1 - (1 - ((elapsed - distance * REVEAL_STAGGER_MS) / REVEAL_MS).coerceIn(0.0, 1.0)).pow(3)).toFloat()
    val column = StringColumn(band * (MIDDLE + 0.5f), band, top = 0f, gapTop = end, gapBottom = end, bottom = end)
    val colors = stringPalette[MIDDLE_COLOURS]
    if (pose.moment >= 0) {
        drawMatchGlow(pose, column.centerX, glowColor(colors.idle, colors.active))
        drawMatchEchoes(pose, column, colors.idle, Rect.Zero)
    }
    // The middle string borrows the orange of the one it displaces, so no colour shows twice.
    val neighbours = stringPalette.filterIndexed { i, _ -> i != MIDDLE_COLOURS }
    for (i in stringPalette.indices.filter { it != MIDDLE }) {
        val distance = abs(i - MIDDLE)
        clipRect(bottom = size.height * revealed(distance)) {
            drawPath(
                swayingString(band * (i + 0.5f), 0f, size.height, sway(pose, distance)),
                neighbours[if (i < MIDDLE) i else i - 1].idle,
                asideAlpha(pose, distance).coerceIn(0f, 1f),
                Stroke(3.dp.toPx()),
            )
        }
    }
    clipRect(bottom = size.height * revealed(0)) {
        drawMicPair(pose, column, wordsBottom = end, colors.idle, colors.active, (elapsed / 1000).toFloat(), reducedMotion)
    }
}
