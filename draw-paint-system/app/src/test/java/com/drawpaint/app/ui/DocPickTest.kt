package com.drawpaint.app.ui

import com.drawpaint.app.data.DocText
import com.drawpaint.app.data.TextLine
import com.drawpaint.app.engine.TextDrag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DocPickTest {
    /** Tiap huruf selebar 10 piksel, mulai dari x = 100. */
    private fun pick(text: String) = DocPick(
        DocText(listOf(TextLine(listOf(text), floatArrayOf(100f, 100f, 100f + 10 * text.length, 120f)))) { l -> FloatArray(l.text.length + 1) { 100f + 10 * it } }, 5f)

    @Test fun holdingAWordPicksAllItsLetters() {
        val p = pick("Daun yang memucat")
        assertTrue(p.on(TextDrag.HOLD, 165f, 110f))
        assertEquals("yang", p.chosen)
        p.on(TextDrag.MOVE, 252f, 110f)
        assertEquals("yang memuc", p.chosen)
        // Ditarik ke kiri: kata yang tadi ditahan tetap ikut.
        p.on(TextDrag.MOVE, 121f, 110f)
        assertEquals("un yang", p.chosen)
        p.on(TextDrag.END, 121f, 110f)
        assertFalse(p.dragging)
        assertEquals("un yang", p.chosen)
    }

    @Test fun tappingAWordPicksItAndTappingBesideTextClears() {
        val p = pick("Daun yang memucat")
        p.on(TextDrag.TAP, 105f, 110f)
        assertEquals("Daun", p.chosen)
        p.on(TextDrag.TAP, 262f, 110f)
        assertEquals("memucat", p.chosen)
        p.on(TextDrag.TAP, 150f, 400f)
        assertFalse(p.active)
    }

    @Test fun pullingAnEndPastTheOtherKeepsOneLetter() {
        val p = pick("Daun yang memucat")
        p.on(TextDrag.HOLD, 165f, 110f)
        p.pull(end = true, 100f, 110f)
        assertEquals("y", p.chosen)
        p.pull(end = false, 270f, 110f)
        assertEquals("y", p.chosen)
    }
}
