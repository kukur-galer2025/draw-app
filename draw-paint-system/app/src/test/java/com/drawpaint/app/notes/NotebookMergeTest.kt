package com.drawpaint.app.notes

import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.NotebookMerge
import com.drawpaint.app.data.OutlineEntry
import com.drawpaint.app.data.PaperSpec
import com.drawpaint.app.data.Recording
import org.junit.Assert.assertEquals
import org.junit.Test

/** Perubahan yang dihitung dari salinan lama tidak boleh membuang perubahan pihak lain. */
class NotebookMergeTest {
    private val book = Notebook("nb_1", "Buku", PaperSpec(), listOf("a", "b", "c"), 1, 1)
    private fun pages(from: String, to: String, now: String) =
        NotebookMerge.list(from.toList(), to.toList(), now.toList()) { it }.joinToString("")

    @Test
    fun twoPagesAddedAtOnceBothStay() {
        // Dua ketukan cepat: keduanya dihitung dari buku yang sama.
        val first = book.copy(pages = book.pages + "x")
        val second = book.copy(pages = book.pages + "y")
        val saved = NotebookMerge.rebase(book, first, book)
        assertEquals(setOf("a", "b", "c", "x", "y"), NotebookMerge.rebase(book, second, saved).pages.toSet())
        assertEquals(5, NotebookMerge.rebase(book, second, saved).pages.size)
    }

    @Test
    fun addedPageKeepsItsNeighbour() {
        assertEquals("aybcx", pages("abc", "aybc", "abcx"))
        assertEquals("yabcx", pages("abc", "yabc", "abcx"))
    }

    @Test
    fun removedPageStaysRemoved() {
        assertEquals("acx", pages("abc", "ac", "abcx"))
        // Yang sudah dibuang pihak lain tidak kembali karena salinan lama masih memuatnya.
        assertEquals("abx", pages("abc", "abcx", "ab"))
    }

    @Test
    fun newOrderIsAppliedAroundUnknownPages() {
        assertEquals("cxba", pages("abc", "cba", "abcx"))
        assertEquals("cb", pages("abc", "cba", "bc"))
    }

    @Test
    fun nothingChangedHereKeepsTheOtherSide() {
        assertEquals("cab", pages("abc", "abc", "cab"))
        assertEquals("bca", pages("abc", "bca", "abc"))
    }

    @Test
    fun aBookNeverEndsUpEmpty() {
        val two = book.copy(pages = listOf("a", "b"))
        val merged = NotebookMerge.rebase(two, two.copy(pages = listOf("b")), two.copy(pages = listOf("a")))
        assertEquals(listOf("a"), merged.pages)
    }

    @Test
    fun differentFieldsOfTheSameRecordingAreBothKept() {
        val from = book.copy(recordings = listOf(Recording("r", "Rekaman", 5, 0)))
        val named = from.copy(recordings = listOf(Recording("r", "Rapat", 5, 0)))
        val stopped = from.copy(recordings = listOf(Recording("r", "Rekaman", 5, 9000), Recording("s", "Lain", 6, 10)))
        assertEquals(listOf(Recording("r", "Rapat", 5, 9000), Recording("s", "Lain", 6, 10)), NotebookMerge.rebase(from, named, stopped).recordings)
    }

    @Test
    fun shelfAndPagesDoNotOverwriteEachOther() {
        val shelf = book.copy(folder = "Kerja", tags = listOf("t"), favorite = true, shelfUpdatedAt = 50)
        val edited = book.copy(pages = book.pages + "x", outline = listOf(OutlineEntry("a", "Awal")), outlineUpdatedAt = 60)
        val merged = NotebookMerge.rebase(book, edited, shelf)
        assertEquals("Kerja", merged.folder)
        assertEquals(listOf("t"), merged.tags)
        assertEquals(listOf("a", "b", "c", "x"), merged.pages)
        assertEquals(listOf(OutlineEntry("a", "Awal")), merged.outline)
        assertEquals(50L, merged.shelfUpdatedAt)
        assertEquals(60L, merged.outlineUpdatedAt)
    }

    @Test
    fun clearedFieldIsAChangeToo() {
        val from = book.copy(folder = "Kerja", cover = "ink")
        val merged = NotebookMerge.rebase(from, from.copy(folder = ""), from.copy(name = "Baru"))
        assertEquals("", merged.folder)
        assertEquals("ink", merged.cover)
        assertEquals("Baru", merged.name)
    }
}
