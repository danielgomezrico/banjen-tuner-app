package com.makingiants.android.banjotuner

private const val SHORT_SCREEN = 480f
private const val STRING_TOP = 170f
private const val LABEL_ROOM = 65f
private const val LABEL_GAP = 8f

/** The end of the row with the play button, the name and the gear, below the status bar. */
private const val TOP_ROW = 60f

/** Where the strings and their labels sit, in dp. Mirrors StringLayout.swift. */
data class StringLayout(
    val stringTop: Float,
    val labelY: Float,
    /** Where the strings go on under the labels. */
    val gapBottom: Float,
    /** Makes the labels small enough for their room. */
    val labelFit: Float,
    /** The words of the check go next to the string instead of under its label. */
    val wordsBeside: Boolean,
) {
    val gapTop get() = labelY - LABEL_GAP
}

/** A phone on its side, or a small split-screen window. */
fun isShortScreen(height: Float) = height < SHORT_SCREEN

/**
 * [labelHeight] is the tallest that a label gets. On a tall screen larger labels grow upwards, so that they take
 * nothing from the words below them. A short screen has the labels right under the top row, and all that is left
 * goes to the strings and the words.
 */
fun stringLayout(
    width: Float,
    height: Float,
    statusBar: Float,
    labelHeight: Float,
): StringLayout {
    if (isShortScreen(height)) {
        val labelY = statusBar + TOP_ROW
        return StringLayout(
            stringTop = labelY - LABEL_GAP,
            labelY = labelY,
            gapBottom = labelY + LABEL_ROOM,
            labelFit = minOf(1f, LABEL_ROOM / labelHeight),
            wordsBeside = width > height,
        )
    }
    val gapBottom = height * 0.55f + LABEL_ROOM
    return StringLayout(STRING_TOP, gapBottom - maxOf(LABEL_ROOM, labelHeight), gapBottom, labelFit = 1f, wordsBeside = false)
}
