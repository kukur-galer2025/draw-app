package com.drawpaint.app.notes

import com.drawpaint.app.engine.CharStyle
import com.drawpaint.app.engine.ListKind
import com.drawpaint.app.engine.Para
import com.drawpaint.app.engine.RichText
import com.drawpaint.app.engine.TextTyping
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Mengetik di kotak teks: daftar otomatis, keluar dari daftar, dan letak kursornya. */
class TextTypingTest {
    private var body = RichText.plain("")
    private var cursor = 0

    private fun type(s: String) = s.forEach { put(cursor, 0, it.toString()) }
    private fun put(at: Int, removed: Int, added: String, style: CharStyle? = null) {
        val t = TextTyping.type(body, at, removed, added, style)
        body = t.body; cursor = t.cursor
        assertTrue("kursor di luar teks", cursor in 0..body.length)
    }
    private fun back() = put(cursor - 1, 1, "")
    private fun kinds() = body.paras.map { it.list }
    private fun lines() = body.paras.indices.map { TextTyping.written(body, it) }

    @Test fun dashStartsAList() {
        type("- susu\nroti")
        assertEquals(listOf("susu", "roti"), lines())
        assertEquals(listOf(ListKind.BULLET, ListKind.BULLET), kinds())
        assertEquals(body.length, cursor)
    }

    @Test fun numbersAndChecks() {
        type("1. satu"); assertEquals(listOf(ListKind.NUMBER), kinds())
        body = RichText.plain(""); cursor = 0
        type("[] beli"); assertEquals(listOf(ListKind.CHECK), kinds())
        assertEquals(listOf("beli"), lines())
        assertNull(TextTyping.starter("3. "))
    }

    @Test fun aDashInTheMiddleIsJustADash() {
        type("a - b")
        assertEquals("a - b", body.text)
        assertEquals(listOf(ListKind.NONE), kinds())
    }

    @Test fun enterOnAnEmptyItemLeavesTheList() {
        type("- susu\n\nselesai")
        assertEquals(listOf("susu", "selesai"), lines())
        assertEquals(listOf(ListKind.BULLET, ListKind.NONE), kinds())
    }

    @Test fun enterOnAnEmptyIndentedItemStepsOut() {
        type("- a\n")
        body = body.repara(cursor, cursor) { it.copy(level = 2) }
        put(cursor, 0, "\n")
        assertEquals(listOf(0, 1), body.paras.map { it.level })
        assertEquals(ListKind.BULLET, body.paras[1].list)
    }

    @Test fun backspaceAtTheStartOfAnItemKeepsTheLine() {
        type("- susu\nroti")
        put(body.paraStart(1) - 1, 1, "")
        assertEquals(listOf("susu", "roti"), lines())
        assertEquals(listOf(ListKind.BULLET, ListKind.NONE), kinds())
        put(body.paraStart(1) - 1, 1, "")
        assertEquals(listOf("susuroti"), lines())
    }

    @Test fun backspaceInAnEmptyItemLeavesTheList() {
        type("- susu\n")
        assertEquals(listOf(ListKind.BULLET, ListKind.BULLET), kinds())
        back()
        assertEquals(listOf(ListKind.BULLET, ListKind.NONE), kinds())
        assertEquals(listOf("susu", ""), lines())
        // Baris biasa yang kosong tidak menyimpan tanda bantu.
        assertTrue(body.text.endsWith("\n"))
    }

    @Test fun eraseAtTheVeryStart() {
        type("- susu")
        val t = TextTyping.eraseAtStart(body)!!
        assertEquals(listOf(Para()), t.body.paras)
        assertNull(TextTyping.eraseAtStart(t.body))
    }

    /** Papan ketik mengirim ulang seluruh kata setiap huruf. */
    @Test fun keyboardsThatResendTheWord() {
        type("- ")
        put(cursor, 0, "s"); val at = cursor - 1
        put(at, 1, "su"); put(at, 2, "susu"); put(at, 4, "susu ")
        assertEquals("susu ", lines()[0])
        assertEquals(listOf(ListKind.BULLET), kinds())
    }

    @Test fun pickedStyleIsForTheNextLetters() {
        type("ab")
        put(cursor, 0, "C", CharStyle(bold = true))
        assertEquals(listOf(false, false, true), (0..2).map { body.styleAt(it).bold })
        type("d")
        assertTrue(body.styleAt(3).bold)
    }

    @Test fun pastedLinesKeepTheListOfTheirPlace() {
        type("- a")
        put(cursor, 0, "\nb\nc")
        assertEquals(listOf("a", "b", "c"), lines())
        assertTrue(kinds().all { it == ListKind.BULLET })
    }

    @Test fun clearingEverythingLeavesNoMark() {
        type("- a")
        put(0, body.length, "")
        back0()
        assertEquals("", body.text.replace(RichText.MARK.toString(), ""))
    }
    private fun back0() { TextTyping.eraseAtStart(body)?.let { body = it.body; cursor = it.cursor } }
}
