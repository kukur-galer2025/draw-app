package com.drawpaint.app.notes

import com.drawpaint.app.engine.CharStyle
import com.drawpaint.app.engine.ListKind
import com.drawpaint.app.engine.Para
import com.drawpaint.app.engine.RichText
import com.drawpaint.app.engine.TextRun
import com.drawpaint.app.engine.TextSide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RichTextTest {
    private val bold = CharStyle(bold = true)

    private fun check(t: RichText) {
        assertEquals(t.text.length, t.runs.sumOf { it.length })
        assertEquals(t.text.count { it == '\n' } + 1, t.paras.size)
        assertTrue(t.runs.all { it.length > 0 })
    }

    @Test fun typingContinuesTheStyleBeforeTheCursor() {
        val t = RichText.plain("halo dunia").restyle(0, 4) { it.copy(bold = true) }
        assertEquals(listOf(TextRun(4, bold), TextRun(6, CharStyle())), t.runs)
        val typed = t.splice(4, 0, "o")
        assertEquals("haloo dunia", typed.text)
        assertEquals(TextRun(5, bold), typed.runs.first())
        // Di awal kotak tidak ada huruf sebelumnya: mengikuti huruf sesudahnya.
        assertEquals(TextRun(5, bold), t.splice(0, 0, "x").runs.first())
        check(typed)
    }

    @Test fun replacingKeepsTheStyleOfUnchangedLetters() {
        // Papan ketik sering mengirim ulang seluruh kata: hanya huruf yang benar-benar baru yang berubah.
        val t = RichText.plain("satu dua").restyle(5, 8) { it.copy(bold = true) }
        val fixed = t.splice(0, 8, "satu, dua")
        assertEquals("satu, dua", fixed.text)
        assertEquals(TextRun(3, bold), fixed.runs.last())
        check(fixed)
    }

    @Test fun enterCarriesTheListButNotTheTick() {
        val t = RichText.plain("beli susu", Para(list = ListKind.DONE))
        val next = t.splice(9, 0, "\n")
        assertEquals(listOf(ListKind.DONE, ListKind.CHECK), next.paras.map { it.list })
        // Enter di depan tulisan: tulisannya turun bersama centangnya.
        val pushed = t.splice(0, 0, "\n")
        assertEquals(listOf(ListKind.CHECK, ListKind.DONE), pushed.paras.map { it.list })
        check(next); check(pushed)
    }

    @Test fun joiningParagraphsKeepsTheFirst() {
        val t = RichText("a\nb\nc", listOf(TextRun(5, CharStyle())), listOf(Para(TextSide.CENTER), Para(list = ListKind.BULLET), Para()))
        val joined = t.splice(1, 1, "")
        assertEquals("ab\nc", joined.text)
        assertEquals(listOf(Para(TextSide.CENTER), Para()), joined.paras)
        check(joined)
        assertEquals(RichText.plain("").copy(paras = listOf(Para(TextSide.CENTER))), t.splice(0, 5, ""))
    }

    @Test fun numbersRestartAfterABreakAndSurviveSubItems() {
        fun n(level: Int = 0) = Para(list = ListKind.NUMBER, level = level)
        val t = RichText.plain("a\nb\nc\nd\ne\nf").copy(paras = listOf(n(), n(1), n(1), n(), Para(), n()))
        assertEquals(listOf(1, 1, 2, 2, 0, 1), t.numbers())
    }

    @Test fun cleaningRemovesHelpersAndTrailingBlankLines() {
        val t = RichText.plain("satu\n${RichText.MARK}\n\n")
        assertEquals("satu", t.clean().text)
        check(t.clean())
        assertEquals("", RichText.plain("${RichText.MARK}").clean().text)
        assertEquals("  satu", RichText.plain("  satu").clean().text)
    }

    @Test fun selectionStyleQueries() {
        val t = RichText.plain("abcdef").restyle(0, 3) { it.copy(bold = true) }
        assertTrue(t.all(0, 3) { it.bold })
        assertFalse(t.all(0, 4) { it.bold })
        assertTrue(t.all(3, 3) { it.bold }) // kursor di belakang huruf tebal
        assertFalse(t.all(4, 4) { it.bold })
        assertEquals(1, RichText.plain("a\nb").paraAt(2))
        assertEquals(2, RichText.plain("a\nb").paraStart(1))
    }

    @Test fun randomEditsNeverBreakTheStructure() {
        val r = kotlin.random.Random(7)
        var t = RichText.plain("mulai")
        repeat(3000) {
            val at = r.nextInt(t.length + 1); val gone = r.nextInt(minOf(6, t.length - at) + 1)
            val add = String(CharArray(r.nextInt(5)) { "ab \n".random(r) })
            val want = t.text.replaceRange(at, at + gone, add)
            t = t.splice(at, gone, add)
            assertEquals(want, t.text)
            if (r.nextInt(3) == 0 && t.length > 1) { val a = r.nextInt(t.length); t = t.restyle(a, r.nextInt(a, t.length + 1)) { it.copy(bold = !it.bold) } }
            if (r.nextInt(5) == 0) t = t.repara(at.coerceAtMost(t.length), t.length) { it.copy(list = ListKind.entries.random(r)) }
            check(t)
            if (t.length > 80) t = t.splice(0, 60, "")
        }
    }
}
