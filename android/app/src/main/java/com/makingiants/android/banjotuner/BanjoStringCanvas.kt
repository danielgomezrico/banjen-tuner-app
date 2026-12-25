package com.makingiants.android.banjotuner

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseInOutSine
import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.EaseOutQuad
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import timber.log.Timber
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin

// --- Color Palette ---

private val bgGradientStops =
    listOf(
        0.00f to Color(0xFFFFFBE9),
        0.35f to Color(0xFFF8F4E0),
        0.65f to Color(0xFFF2EBD5),
        1.00f to Color(0xFFEDE4C8),
    )

private data class StringColors(
    val idle: Color,
    val active: Color,
    val glow: Color,
    val label: Color,
)

// 5-entry palette: index 0 = g4 drone (5-string only), indices 1-4 = D3/G3/B3/D4
// Access via paletteIdx = (i + (5 - numStrings)) % 5
// 4-string: i=0→1(D3), i=1→2(G3), i=2→3(B3), i=3→4(D4)  — unchanged
// 5-string: i=0→0(g4), i=1→1(D3), i=2→2(G3), i=3→3(B3), i=4→4(D4)
private val stringPalette =
    listOf(
        StringColors(Color(0xFF4F6B7A), Color(0xFF9BC8DC), Color(0xFF9BC8DC), Color(0xFF6B8A9A)), // g4 drone (blue family)
        StringColors(Color(0xFF49251E), Color(0xFF8D5746), Color(0xFF8D5746), Color(0xFF3D2A25)), // D3 dark brown
        StringColors(Color(0xFF5A7C90), Color(0xFFCBE6F7), Color(0xFFCBE6F7), Color(0xFF2E2420)), // G3 light blue
        StringColors(Color(0xFF9C5C2A), Color(0xFFE89C5A), Color(0xFFE89C5A), Color(0xFF3D322A)), // B3 orange
        StringColors(Color(0xFFBF4A1A), Color(0xFFFB6A2A), Color(0xFFFB6A2A), Color(0xFF5C2F1F)), // D4 peach orange
    )

private const val BREATHING_PERIOD_MS = 2400
private const val BREATHING_OPACITY_MIN = 0.70f
private const val BREATHING_OPACITY_MAX = 1.0f
private const val DIMMED_OPACITY = 0.35f
private const val BLUR_WIDTH_RATIO = 2.0f
private const val HAZE_WIDTH_RATIO = 3.5f

// --- Per-string physics derived from frequency ---

private data class StringPhysics(
    val idleThickDp: Float,
    val activeThickDp: Float,
    val vibAmpDp: Float,
    val vibFreqHz: Float,
    val vibWavePeaks: Float,
    val springStiffness: Float,
    val springDamping: Float,
    val releaseDurationMs: Int,
    val initialSharpness: Float,
    val sharpnessTransMs: Int,
    val breathingAmplitude: Float,
    val breathingPeriodS: Float,
    val isWound: Boolean,
)

private fun lerp(
    start: Float,
    end: Float,
    fraction: Float,
): Float = start + (end - start) * fraction.coerceIn(0f, 1f)

/** The first string first. */
private val Ordinals =
    listOf(
        R.string.string_ordinal_1,
        R.string.string_ordinal_2,
        R.string.string_ordinal_3,
        R.string.string_ordinal_4,
        R.string.string_ordinal_5,
    )

private fun computeStringPhysics(notes: List<Note>): List<StringPhysics> {
    val freqMin = notes.minOf { it.frequency }
    val freqMax = notes.maxOf { it.frequency }
    val golden = 0.6180339887f
    return notes.mapIndexed { i, note ->
        val fn = if (freqMax > freqMin) (note.frequency - freqMin) / (freqMax - freqMin) else 0.5f
        StringPhysics(
            idleThickDp = lerp(2.0f, 1.2f, fn),
            activeThickDp = lerp(3.2f, 1.8f, fn),
            vibAmpDp = lerp(8.0f, 4.0f, fn),
            vibFreqHz = lerp(3.0f, 6.0f, fn),
            vibWavePeaks = lerp(2.5f, 4.0f, fn),
            springStiffness = lerp(300f, 500f, fn),
            springDamping = lerp(0.50f, 0.65f, fn),
            releaseDurationMs = lerp(400f, 220f, fn).toInt(),
            initialSharpness = lerp(0.7f, 1.2f, fn),
            sharpnessTransMs = lerp(250f, 120f, fn).toInt(),
            breathingAmplitude = lerp(0.09f, 0.04f, fn),
            breathingPeriodS = 1.5f + 1.8f * ((i.toFloat() * golden) % 1.0f),
            isWound = note.frequency < 220f,
        )
    }
}

@Composable
fun BanjoStringCanvas(
    notes: List<Note>,
    selectedString: Int,
    onStringSelected: (index: Int) -> Unit,
    modifier: Modifier = Modifier,
    tuner: TunerController? = null,
    micWords: MicWords? = null,
    stripHeight: Dp = MicStripHeight,
    reducedMotion: Boolean = false,
) {
    val numStrings = notes.size
    val micState = tuner?.state ?: MicCheckState()
    val inTuneDescription = stringResource(R.string.mic_word_in_tune).replace('\n', ' ')
    val playingDescription = stringResource(R.string.string_playing)
    val ordinals = Ordinals.map { stringResource(it) }
    val statusBar = WindowInsets.statusBars.getTop(LocalDensity.current)
    val physics = remember(notes) { computeStringPhysics(notes) }

    val textMeasurer = rememberTextMeasurer()
    val coroutineScope = rememberCoroutineScope()
    val infiniteTransition = rememberInfiniteTransition(label = "strings-breathe")

    // Breathing animation (opacity)
    val breatheAlpha by infiniteTransition.animateFloat(
        initialValue = BREATHING_OPACITY_MIN,
        targetValue = BREATHING_OPACITY_MAX,
        animationSpec =
            infiniteRepeatable(
                animation = tween(BREATHING_PERIOD_MS / 2, easing = EaseInOutSine),
                repeatMode = RepeatMode.Reverse,
            ),
        label = "breathe-alpha",
    )

    // Idle shimmer phase
    val shimmerPhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec =
            infiniteRepeatable(
                animation = tween(3200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
        label = "shimmer-phase",
    )

    // Per-string vibration amplitude animatable
    val vibrationAmplitudes = remember(numStrings) { Array(numStrings) { Animatable(0f) } }

    // Per-string color lerp factor (0 = idle, 1 = active)
    val colorFactors = remember(numStrings) { Array(numStrings) { Animatable(0f) } }

    // Per-string opacity (1.0 = full, 0.35 = dimmed)
    val stringOpacities = remember(numStrings) { Array(numStrings) { Animatable(1f) } }

    // Per-string wave sharpness (3.0=pure sine, ~0.7=angular at D3 pluck)
    val waveSharpness = remember(numStrings) { Array(numStrings) { Animatable(3.0f) } }

    // Tap zone: 0=nut, 1=center, 2=bridge (set during tap, used in sharpness offset)
    val tapZone = remember { mutableIntStateOf(1) }

    // Per-string attack progress (0=biased envelope, 1=symmetric)
    val attackProgress = remember(numStrings) { Array(numStrings) { Animatable(1f) } }

    // Per-string reveal progress (0=hidden, 1=fully drawn) — opening animation
    val revealProgress = remember(numStrings) { Array(numStrings) { Animatable(0f) } }

    // Per-string last tap Y normalized (0=nut, 1=bridge)
    val touchYNorms = remember(numStrings) { FloatArray(numStrings) { 0.5f } }

    // String geometry refs for pointerInput scope (updated each draw frame)
    val stringTopPx = remember { mutableFloatStateOf(0f) }
    val stringBottomPx = remember { mutableFloatStateOf(0f) }

    // Continuous phase for sine wave animation
    var wavePhase by remember { mutableFloatStateOf(0f) }

    // Advance wave phase continuously using frame callbacks
    LaunchedEffect(Unit) {
        var lastNanos = 0L
        while (true) {
            kotlinx.coroutines.delay(16L) // ~60fps
            val now = System.nanoTime()
            if (lastNanos > 0L) {
                val dtSeconds = (now - lastNanos) / 1_000_000_000f
                wavePhase += dtSeconds
            }
            lastNanos = now
        }
    }

    // Opening animation: reveal each string top-to-bridge, staggered left-to-right
    // Re-runs when numStrings changes (instrument switch)
    LaunchedEffect(numStrings) {
        for (i in 0 until numStrings) {
            launch {
                delay(i * 150L)
                revealProgress[i].animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 380, easing = EaseOutCubic),
                )
            }
        }
    }

    // React to selectedString changes: animate amplitudes, colors, opacities
    for (i in 0 until numStrings) {
        val p = physics[i]
        LaunchedEffect(selectedString, i) {
            if (selectedString == i) {
                // This string is now active — spring onset (parallel with color + sharpness)
                launch { vibrationAmplitudes[i].animateTo(1f, spring(stiffness = p.springStiffness, dampingRatio = p.springDamping)) }
                val sharpnessOffset =
                    when (tapZone.intValue) {
                        0 -> 0.05f
                        2 -> 0.10f
                        else -> 0f
                    }
                launch {
                    waveSharpness[i].snapTo(p.initialSharpness + sharpnessOffset)
                    waveSharpness[i].animateTo(3.0f, tween(p.sharpnessTransMs, easing = EaseOutCubic))
                }
                launch {
                    attackProgress[i].snapTo(0f)
                    attackProgress[i].animateTo(1f, tween(300, easing = EaseOutCubic))
                }
                colorFactors[i].animateTo(1f, tween(200, easing = EaseOutCubic))
            } else if (selectedString >= 0) {
                // Another string is active — decay and dim
                val easing = if (i < numStrings / 2) EaseOutCubic else EaseOutQuad
                vibrationAmplitudes[i].animateTo(0f, tween(p.releaseDurationMs, easing = easing))
                colorFactors[i].animateTo(0f, tween(350, easing = EaseOutCubic))
                stringOpacities[i].animateTo(DIMMED_OPACITY, tween(300, easing = EaseOutCubic))
            } else {
                // No string selected — return to idle
                val easing = if (i < numStrings / 2) EaseOutCubic else EaseOutQuad
                vibrationAmplitudes[i].animateTo(0f, tween(p.releaseDurationMs, easing = easing))
                colorFactors[i].animateTo(0f, tween(350, easing = EaseOutCubic))
                stringOpacities[i].animateTo(1f, tween(300, easing = EaseOutCubic))
            }
        }

        // Keep active string at full opacity
        LaunchedEffect(selectedString, i) {
            if (selectedString == i) {
                stringOpacities[i].animateTo(1f, tween(200, easing = EaseOutCubic))
            }
        }
    }

    Box(modifier = modifier) {
        Canvas(
            modifier =
                Modifier
                    .fillMaxSize()
                    .clipToBounds()
                    .pointerInput(selectedString, numStrings) {
                        detectTapGestures { offset ->
                            // Interrupt opening animation so tone starts immediately on tap
                            if (revealProgress.any { it.value < 1f }) {
                                Timber.d("tap: interrupted opening animation — snapping to full reveal")
                                coroutineScope.launch {
                                    revealProgress.forEach { it.snapTo(1f) }
                                }
                            }
                            val hPad = 0f // full edge-to-edge hit areas
                            val availableWidth = size.width
                            val bandWidth = availableWidth / numStrings
                            val relX = offset.x - hPad
                            if (relX < 0 || relX > availableWidth) return@detectTapGestures
                            val tappedIndex = (relX / bandWidth).toInt().coerceIn(0, numStrings - 1)

                            // Precise Y normalization using string geometry refs
                            val sTop = stringTopPx.floatValue
                            val sBottom = stringBottomPx.floatValue
                            val sLength = sBottom - sTop
                            val yNorm =
                                if (sLength > 0f) {
                                    ((offset.y.coerceIn(sTop, sBottom) - sTop) / sLength).coerceIn(0.05f, 0.95f)
                                } else {
                                    0.5f
                                }
                            touchYNorms[tappedIndex] = yNorm
                            tapZone.intValue =
                                when {
                                    yNorm < 0.3f -> 0
                                    yNorm > 0.7f -> 2
                                    else -> 1
                                }

                            val zone =
                                when (tapZone.intValue) {
                                    0 -> "nut"
                                    2 -> "bridge"
                                    else -> "center"
                                }
                            val action = if (tappedIndex == selectedString) "toggle-off" else "select"
                            Timber.d("tap: index=%d zone=%s yNorm=%.2f action=%s", tappedIndex, zone, yNorm, action)

                            if (tappedIndex == selectedString) {
                                onStringSelected(-1)
                            } else {
                                onStringSelected(tappedIndex)
                            }
                        }
                    },
        ) {
            val w = size.width
            val h = size.height
            val density = this.density
            val hPad = 0f // strings from both screen edges completely (no side padding)
            val barLeft = 0f
            val barWidth = w

            val layout = stringLayout(w / density, h / density, statusBar / density, matchLabelHeight(textMeasurer) / density)
            val stringTop = layout.stringTop * density
            val stringBottom = h

            // --- Background gradient (full) ---
            drawRect(
                brush =
                    Brush.verticalGradient(
                        colorStops = bgGradientStops.toTypedArray(),
                    ),
            )

            // --- Vignette ---
            drawRect(
                brush =
                    Brush.radialGradient(
                        colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.40f)),
                        center = Offset(w / 2, h / 2),
                        radius = maxOf(w, h) * 0.85f,
                    ),
            )

            // Update refs for pointerInput scope
            stringTopPx.floatValue = stringTop
            stringBottomPx.floatValue = stringBottom

            // No frets for clean string look (matches target UI)

            // --- Strings ---
            val availableWidth = w
            val bandWidth = availableWidth / numStrings

            val labelY = layout.labelY * density
            val gapTop = layout.gapTop * density
            val gapBottom = layout.gapBottom * density
            val upperLen = (gapTop - stringTop).coerceAtLeast(0f)
            val lowerLen = (stringBottom - gapBottom).coerceAtLeast(0f)

            // Reading the frame counter redraws the canvas on every tick of the microphone check.
            val check = tuner?.takeIf { it.frame >= 0 }?.check?.takeIf { it.enabled && !it.denied }
            val live = check?.takeIf { it.active in notes.indices }

            val reach = (bandWidth / 2 - 9.dp.toPx()).let { if (layout.wordsBeside) minOf(it, 40.dp.toPx()) else it }

            fun column(i: Int) = StringColumn(bandWidth * (i + 0.5f), bandWidth, reach, stringTop, gapTop, gapBottom, stringBottom)

            val words =
                if (check != null && micWords != null) {
                    val wordsX = live?.let { column(it.active).centerX } ?: (w / 2)
                    val margin = 6.dp.toPx()
                    val clear = reach + 16.dp.toPx()
                    val room =
                        when {
                            live == null || !layout.wordsBeside -> margin..w - margin
                            wordsX < w * 0.6f -> wordsX + clear..w - margin
                            else -> margin..wordsX - clear
                        }
                    val wordsTop = gapBottom + 1.dp.toPx()
                    layoutMicWords(textMeasurer, micWords, wordsX, room, wordsTop, h - stripHeight.toPx(), onPaper = live == null)
                } else {
                    null
                }
            if (live != null && live.moment >= 0) {
                val matched = column(live.active)
                val matchedPalette = stringPalette[(live.active + (5 - numStrings)) % 5]
                drawMatchGlow(live, matched.centerX, glowColor(matchedPalette.idle, matchedPalette.active))
                drawMatchEchoes(live, matched, matchedPalette.idle, words?.bounds?.inflate(6.dp.toPx()) ?: Rect.Zero)
            }

            for (i in 0 until numStrings) {
                val centerX = bandWidth * (i + 0.5f) // edge-to-edge, no hPad offset
                val paletteIdx = (i + (5 - numStrings)) % 5
                val palette = stringPalette[paletteIdx]
                val p = physics[i]
                val vibAmp = vibrationAmplitudes[i].value
                val colorFactor = colorFactors[i].value
                val distance = live?.let { abs(i - it.active) } ?: 0
                val opacity = live?.let { asideAlpha(it, distance) } ?: stringOpacities[i].value
                val sway = live?.let { sway(it, distance) } ?: 0f
                val ordinal = ordinals[numStrings - i - 1]

                if (live != null && i == live.active) {
                    drawMicPair(
                        check = live,
                        column = column(i),
                        wordsBottom = words?.takeIf { !layout.wordsBeside }?.run { bounds.bottom + 8.dp.toPx() } ?: gapBottom,
                        idle = palette.idle,
                        active = palette.active,
                        seconds = wavePhase,
                        reducedMotion = reducedMotion,
                    )
                    drawMatchLabel(textMeasurer, live, notes[i].name, ordinal, centerX, labelY, palette.label, layout.labelFit)
                    continue
                }
                val isDone = check != null && i in check.done
                if (isDone) {
                    drawDoneString(column(i), palette.idle, palette.active, opacity, sway, aside = live != null)
                }

                // Lerp between idle and active colors
                val stringColor = lerpColor(palette.idle, palette.active, colorFactor)
                val glowColor = palette.glow

                // Determine effective alpha (breathing for idle, full for active)
                val effectiveAlpha =
                    if (vibAmp > 0.01f) {
                        opacity
                    } else {
                        opacity * breatheAlpha
                    }

                // String thickness
                val idleThick = p.idleThickDp * density
                val activeThick = p.activeThickDp * density
                val currentThick = idleThick + (activeThick - idleThick) * colorFactor

                // Amplitude in pixels
                val maxAmplitudePx = p.vibAmpDp * density * vibAmp
                val shimmerAmpPx = 0.3f * density

                // Breathing width factor during sustain
                val isActive = vibAmp > 0.01f
                val breathFactor =
                    if (isActive) {
                        1f + p.breathingAmplitude * sin(2f * PI.toFloat() * wavePhase / p.breathingPeriodS)
                    } else {
                        1f
                    }
                val glowAlpha = if (isActive) 0.45f else 0.08f

                val coreWidth = currentThick * breathFactor
                val blurWidth = coreWidth * if (isActive) BLUR_WIDTH_RATIO else 1.15f
                val hazeWidth = coreWidth * if (isActive) HAZE_WIDTH_RATIO else 1.5f

                // Strings are full length to bottom (no container). Draw in two parts so the
                // names can float on top in the gap (matches the example: long upper + short lower tails).
                if (upperLen > 0f && !isDone) {
                    // Layer 1: haze (upper)
                    drawStringPath(
                        centerX = centerX,
                        stringTop = stringTop,
                        stringLength = upperLen,
                        amplitude = maxAmplitudePx,
                        shimmerAmp = if (!isActive) shimmerAmpPx else 0f,
                        shimmerPhase = shimmerPhase,
                        wavePhase = wavePhase,
                        wavePeaks = p.vibWavePeaks,
                        waveFreqHz = p.vibFreqHz,
                        color = glowColor,
                        alpha = glowAlpha * 0.15f * effectiveAlpha,
                        strokeWidth = hazeWidth,
                        revealProgress = revealProgress[i].value,
                        sway = sway,
                    )
                    // Layer 2: blur (upper)
                    drawStringPath(
                        centerX = centerX,
                        stringTop = stringTop,
                        stringLength = upperLen,
                        amplitude = maxAmplitudePx,
                        shimmerAmp = if (!isActive) shimmerAmpPx else 0f,
                        shimmerPhase = shimmerPhase,
                        wavePhase = wavePhase,
                        wavePeaks = p.vibWavePeaks,
                        waveFreqHz = p.vibFreqHz,
                        color = glowColor,
                        alpha = glowAlpha * 0.40f * effectiveAlpha,
                        strokeWidth = blurWidth,
                        revealProgress = revealProgress[i].value,
                        sway = sway,
                    )

                    // Layer 3: core (upper)
                    drawStringPath(
                        centerX = centerX,
                        stringTop = stringTop,
                        stringLength = upperLen,
                        amplitude = maxAmplitudePx,
                        shimmerAmp = if (!isActive) shimmerAmpPx else 0f,
                        shimmerPhase = shimmerPhase,
                        wavePhase = wavePhase,
                        wavePeaks = p.vibWavePeaks,
                        waveFreqHz = p.vibFreqHz,
                        color = stringColor,
                        alpha = effectiveAlpha,
                        strokeWidth = coreWidth,
                        sharpness = waveSharpness[i].value,
                        touchYNorm = touchYNorms[i],
                        attackProgress = attackProgress[i].value,
                        revealProgress = revealProgress[i].value,
                        sway = sway,
                        isWound = p.isWound,
                    )
                }

                if (lowerLen > 0f && !isDone) {
                    // Layer 1: haze (lower tail)
                    drawStringPath(
                        centerX = centerX,
                        stringTop = gapBottom,
                        stringLength = lowerLen,
                        amplitude = maxAmplitudePx,
                        shimmerAmp = if (!isActive) shimmerAmpPx else 0f,
                        shimmerPhase = shimmerPhase,
                        wavePhase = wavePhase,
                        wavePeaks = p.vibWavePeaks,
                        waveFreqHz = p.vibFreqHz,
                        color = glowColor,
                        alpha = glowAlpha * 0.15f * effectiveAlpha,
                        strokeWidth = hazeWidth,
                        revealProgress = revealProgress[i].value,
                        sway = sway,
                    )
                    // Layer 2: blur (lower)
                    drawStringPath(
                        centerX = centerX,
                        stringTop = gapBottom,
                        stringLength = lowerLen,
                        amplitude = maxAmplitudePx,
                        shimmerAmp = if (!isActive) shimmerAmpPx else 0f,
                        shimmerPhase = shimmerPhase,
                        wavePhase = wavePhase,
                        wavePeaks = p.vibWavePeaks,
                        waveFreqHz = p.vibFreqHz,
                        color = glowColor,
                        alpha = glowAlpha * 0.40f * effectiveAlpha,
                        strokeWidth = blurWidth,
                        revealProgress = revealProgress[i].value,
                        sway = sway,
                    )

                    // Layer 3: core (lower)
                    drawStringPath(
                        centerX = centerX,
                        stringTop = gapBottom,
                        stringLength = lowerLen,
                        amplitude = maxAmplitudePx,
                        shimmerAmp = if (!isActive) shimmerAmpPx else 0f,
                        shimmerPhase = shimmerPhase,
                        wavePhase = wavePhase,
                        wavePeaks = p.vibWavePeaks,
                        waveFreqHz = p.vibFreqHz,
                        color = stringColor,
                        alpha = effectiveAlpha,
                        strokeWidth = coreWidth,
                        sharpness = waveSharpness[i].value,
                        touchYNorm = touchYNorms[i],
                        attackProgress = attackProgress[i].value,
                        revealProgress = revealProgress[i].value,
                        sway = sway,
                        isWound = p.isWound,
                    )
                }

                // --- Labels floating on top of the strings (no dedicated container area) ---
                val labelColor = palette.label
                val restingAlpha = if (isDone) maxOf(opacity, 0.7f) else effectiveAlpha * 0.85f
                val labelAlpha = (if (isActive) 1f else restingAlpha) * revealProgress[i].value

                drawStringLabel(
                    textMeasurer = textMeasurer,
                    primary = notes[i].name,
                    secondary = ordinal,
                    centerX = centerX,
                    primaryY = labelY,
                    color = labelColor,
                    alpha = labelAlpha,
                    density = density,
                    fontScale = colorFactor,
                    fit = layout.labelFit,
                    isDone = isDone,
                )
            }
            words?.draw(this, live?.moment ?: -1.0)
        }

        // A11y overlay: one focusable semantic node per string band.
        // No clickable/pointerInput, so touches still reach the Canvas underneath
        // and zone-based pluck shaping (nut/center/bridge) keeps working for sighted users.
        Row(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 0.dp), // match edge-to-edge strings
        ) {
            for (i in 0 until numStrings) {
                val ordinalNum = numStrings - i
                val noteName = notes[i].name
                val isSelected = selectedString == i
                val descriptionText = stringResource(R.string.string_description, ordinalNum, noteName)
                val clickLabel = stringResource(if (isSelected) R.string.string_stop else R.string.string_play, noteName)
                Box(
                    modifier =
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .testTag("button_${i + 1}")
                            .semantics(mergeDescendants = false) {
                                role = Role.Button
                                contentDescription = descriptionText
                                selected = isSelected
                                if (i in micState.done && (!isSelected || micState.phase == MicCheckPhase.IN_TUNE)) {
                                    stateDescription = inTuneDescription
                                } else if (isSelected) {
                                    stateDescription = playingDescription
                                }
                                onClick(label = clickLabel) {
                                    onStringSelected(if (isSelected) -1 else i)
                                    true
                                }
                            },
                )
            }
        }
    }
}

private fun DrawScope.drawStringPath(
    centerX: Float,
    stringTop: Float,
    stringLength: Float,
    amplitude: Float,
    shimmerAmp: Float,
    shimmerPhase: Float,
    wavePhase: Float,
    wavePeaks: Float,
    waveFreqHz: Float,
    color: Color,
    alpha: Float,
    strokeWidth: Float,
    sharpness: Float = 3.0f,
    touchYNorm: Float = 0.5f,
    attackProgress: Float = 1.0f,
    revealProgress: Float = 1.0f,
    isWound: Boolean = false,
    sway: Float = 0f,
) {
    if (alpha <= 0.001f) return

    val path = Path()
    val segments = 80
    val segmentHeight = stringLength / segments

    if (revealProgress <= 0f) return
    val revealSegments = (revealProgress * segments).toInt().coerceAtLeast(1)
    for (s in 0..revealSegments) {
        val y = stringTop + s * segmentHeight
        val yNorm = if (stringLength > 0) (s.toFloat() / segments) else 0f

        // Amplitude envelope with gaussian bias during attack
        val symmetricEnv = sin(PI * yNorm).toFloat()
        val gaussianBias = exp((-((yNorm - touchYNorm) * (yNorm - touchYNorm)) / (2f * 0.35f * 0.35f)).toDouble()).toFloat()
        val biasedEnv = (symmetricEnv * gaussianBias).coerceAtLeast(0f)
        val envelope = symmetricEnv * attackProgress + biasedEnv * (1f - attackProgress)

        // Sine wave vibration with sharpness shaping
        val vibrationOffset =
            if (amplitude > 0.01f) {
                val rawSine = sin(2.0 * PI * wavePeaks * yNorm + wavePhase * waveFreqHz * 2.0 * PI)
                val shapedSine =
                    if (sharpness >= 2.9f) {
                        rawSine.toFloat()
                    } else {
                        val s = rawSine.toFloat()
                        sign(s) * abs(s).pow(1f / sharpness)
                    }
                amplitude * envelope * shapedSine
            } else {
                0f
            }

        // Wound-string micro-texture (D3/G3 only)
        val microTexture =
            if (isWound && amplitude > 0.01f) {
                sin(47.0 * yNorm * 2.0 * PI).toFloat() * 0.03f * amplitude
            } else {
                0f
            }

        // Idle shimmer
        val shimmerOffset =
            shimmerAmp * envelope *
                sin(
                    2.0 * PI * yNorm + shimmerPhase.toDouble(),
                ).toFloat()

        val x = centerX + vibrationOffset + microTexture + shimmerOffset + sway * symmetricEnv

        if (s == 0) {
            path.moveTo(x, y)
        } else {
            path.lineTo(x, y)
        }
    }

    drawPath(
        path = path,
        color = color.copy(alpha = alpha.coerceIn(0f, 1f)),
        style = Stroke(width = strokeWidth, join = StrokeJoin.Round),
    )
}

private fun DrawScope.drawStringLabel(
    textMeasurer: TextMeasurer,
    primary: String,
    secondary: String,
    centerX: Float,
    primaryY: Float,
    color: Color,
    alpha: Float,
    density: Float,
    fontScale: Float,
    fit: Float,
    isDone: Boolean,
) {
    // Increased letter size for the note names and ordinals (floating on strings).
    val primarySp = 20f + (24f - 20f) * fontScale.coerceIn(0f, 1f)
    val secondarySp = 13f + (15f - 13f) * fontScale.coerceIn(0f, 1f)
    val primaryStyle =
        TextStyle(
            fontSize = shrunk(primarySp.sp, fit),
            fontWeight = FontWeight.Medium,
            color = color.copy(alpha = alpha.coerceIn(0f, 1f)),
            letterSpacing = 0.8.sp,
        )
    val secondaryStyle =
        TextStyle(
            fontSize = shrunk(secondarySp.sp, fit),
            fontWeight = FontWeight.Normal,
            color = color.copy(alpha = (alpha * 0.85f).coerceIn(0f, 1f)),
            letterSpacing = 0.3.sp,
        )

    val primaryResult = textMeasurer.measure(primary, primaryStyle)
    val secondaryResult = textMeasurer.measure(secondary, secondaryStyle)

    drawText(
        textLayoutResult = primaryResult,
        topLeft =
            Offset(
                centerX - primaryResult.size.width / 2f,
                primaryY,
            ),
    )
    drawText(
        textLayoutResult = secondaryResult,
        topLeft =
            Offset(
                centerX - secondaryResult.size.width / 2f,
                primaryY + primaryResult.size.height + 1.5f * density,
            ),
    )
    if (isDone) {
        val side = 12f * density
        val x = centerX + maxOf(13f * density, secondaryResult.size.width / 2f + 4f * density)
        val y = primaryY + primaryResult.size.height + 1.5f * density + (secondaryResult.size.height - side) / 2
        drawCheckMark(Offset(x, y), side, color, 1f)
    }
}

private fun lerpColor(
    start: Color,
    end: Color,
    fraction: Float,
): Color {
    val f = fraction.coerceIn(0f, 1f)
    return Color(
        red = start.red + (end.red - start.red) * f,
        green = start.green + (end.green - start.green) * f,
        blue = start.blue + (end.blue - start.blue) * f,
        alpha = start.alpha + (end.alpha - start.alpha) * f,
    )
}
