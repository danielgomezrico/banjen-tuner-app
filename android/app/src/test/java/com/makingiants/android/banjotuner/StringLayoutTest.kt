package com.makingiants.android.banjotuner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StringLayoutTest {
    private val usual = 64f

    @Test
    fun `a phone held upright has the labels a little below the middle`() {
        val layout = stringLayout(width = 360f, height = 776f, statusBar = 24f, labelHeight = usual)

        assertEquals(StringLayout(170f, 776 * 0.55f, 776 * 0.55f + 65, labelFit = 1f, wordsBeside = false), layout)
    }

    @Test
    fun `larger labels grow upwards and leave the words where they are`() {
        val small = stringLayout(360f, 776f, 24f, usual)
        val large = stringLayout(360f, 776f, 24f, 2 * usual)

        assertEquals(small.gapBottom, large.gapBottom, 0f)
        assertTrue(large.gapBottom - large.labelY >= 2 * usual)
        assertEquals(1f, large.labelFit, 0f)
    }

    @Test
    fun `a phone on its side keeps room for the string and the words above the strip`() {
        val strip = 336f - 88f
        for (labels in listOf(usual, 2 * usual)) {
            val layout = stringLayout(800f, 336f, 24f, labels)

            assertTrue(layout.wordsBeside)
            assertTrue(strip - layout.gapBottom >= 90)
            assertTrue(labels * layout.labelFit <= layout.gapBottom - layout.labelY)
        }
    }

    @Test
    fun `a small window that is not wider than high keeps the words under the label`() {
        val layout = stringLayout(360f, 400f, 0f, usual)

        assertFalse(layout.wordsBeside)
        assertEquals(60f, layout.labelY, 0f)
    }
}
