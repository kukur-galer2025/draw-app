package com.drawpaint.app.notes

import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.Outline
import com.drawpaint.app.data.OutlineEntry
import com.drawpaint.app.data.PageText
import com.drawpaint.app.data.PaperPattern
import com.drawpaint.app.data.PaperSpec
import com.drawpaint.app.data.PaperTemplates
import com.drawpaint.app.data.Shelf
import com.drawpaint.app.data.ShelfFilter
import com.drawpaint.app.data.ShelfSort
import com.drawpaint.app.data.TextLine
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.YearMonth

class ShelfTest {
    private fun book(id: String, name: String, updated: Long, created: Long = updated, folder: String = "", tags: List<String> = emptyList(), fav: Boolean = false) =
        Notebook(id, name, PaperSpec(), listOf("p1_$id", "p2_$id", "p3_$id"), created, updated, folder = folder, tags = tags, favorite = fav)

    private val books = listOf(
        book("a", "Kalkulus", 300, 10, folder = "Semester 3", tags = listOf("uts", "matematika")),
        book("b", "Fisika Dasar", 200, 30, folder = "Semester 3", tags = listOf("uts")),
        book("c", "Agenda", 100, 20, fav = true),
        book("d", "Bahasa Inggris", 400, 40, folder = "Semester 2"),
    )

    @Test fun parseTagsNormalizes() {
        assertEquals(listOf("kalkulus", "uts-semester-3", "ipa"), Shelf.parseTags("#Kalkulus, UTS semester 3 ;  #IPA, kalkulus,,"))
        assertEquals(listOf("café"), Shelf.parseTags("  Café!  "))
        assertEquals(Shelf.MAX_TAGS, Shelf.parseTags((1..30).joinToString(",") { "t$it" }).size)
        assertEquals(emptyList<String>(), Shelf.parseTags(" , # ,"))
    }

    @Test fun foldersAndTagsCounted() {
        assertEquals(listOf("Semester 2" to 1, "Semester 3" to 2), com.drawpaint.app.data.Folders.tree(emptyList(), books).map { it.path to it.total })
        assertEquals(listOf("uts" to 2, "matematika" to 1), Shelf.tags(books))
    }

    @Test fun filterSortAndFavoritesFirst() {
        assertEquals(listOf("c", "d", "a", "b"), Shelf.apply(books, ShelfFilter.All, ShelfSort.RECENT).map { it.id })
        assertEquals(listOf("c", "d", "b", "a"), Shelf.apply(books, ShelfFilter.All, ShelfSort.NAME).map { it.id })
        assertEquals(listOf("c", "d", "b", "a"), Shelf.apply(books, ShelfFilter.All, ShelfSort.CREATED).map { it.id })
        assertEquals(listOf("a", "b"), Shelf.apply(books, ShelfFilter.Folder("Semester 3"), ShelfSort.RECENT).map { it.id })
        assertEquals(listOf("a", "b"), Shelf.apply(books, ShelfFilter.Tag("uts"), ShelfSort.RECENT).map { it.id })
        assertEquals(listOf("c"), Shelf.apply(books, ShelfFilter.Favorites, ShelfSort.RECENT).map { it.id })
        assertEquals(listOf("c"), Shelf.apply(books, ShelfFilter.Folder(""), ShelfSort.RECENT).map { it.id })
    }

    @Test fun queryMatchesNameFolderAndTag() {
        assertEquals(listOf("b"), Shelf.apply(books, ShelfFilter.All, ShelfSort.RECENT, "fisika").map { it.id })
        assertEquals(listOf("a"), Shelf.apply(books, ShelfFilter.All, ShelfSort.RECENT, "matem").map { it.id })
        assertEquals(listOf("a", "b"), Shelf.apply(books, ShelfFilter.All, ShelfSort.RECENT, "semester 3").map { it.id })
    }

    @Test fun documentsAndSubfoldersAreSeparate() {
        val list = books + book("e", "Modul", 50, folder = "Semester 3 / Fisika").copy(source = Notebook.SOURCE_DOC)
        assertEquals(listOf("e"), Shelf.apply(list, ShelfFilter.Documents, ShelfSort.RECENT).map { it.id })
        assertEquals(4, Shelf.apply(list, ShelfFilter.Books, ShelfSort.RECENT).size)
        // Folder menampilkan isinya sendiri; pencarian di dalamnya menembus subfolder.
        assertEquals(listOf("a", "b"), Shelf.apply(list, ShelfFilter.Folder("Semester 3"), ShelfSort.RECENT).map { it.id })
        assertEquals(listOf("e"), Shelf.apply(list, ShelfFilter.Folder("Semester 3"), ShelfSort.RECENT, "modul").map { it.id })
    }

    @Test fun whiteboardsLiveInFoldersToo() {
        val list = books + book("w", "Papan ide", 500, folder = "Semester 3").copy(paper = PaperSpec.board())
        assertEquals(listOf("w"), Shelf.apply(list, ShelfFilter.Boards, ShelfSort.RECENT).map { it.id })
        assertEquals(4, Shelf.apply(list, ShelfFilter.Books, ShelfSort.RECENT).size)
        assertEquals(listOf("w", "a", "b"), Shelf.apply(list, ShelfFilter.Folder("Semester 3"), ShelfSort.RECENT).map { it.id })
        assertEquals(3, com.drawpaint.app.data.Folders.tree(emptyList(), list).single { it.path == "Semester 3" }.total)
    }

    @Test fun outlineFollowsPageOrder() {
        var nb = book("x", "Catatan", 1).copy(pages = listOf("p1", "p2", "p3", "p4"))
        nb = Outline.set(nb, "p3", "  Bab 2   Turunan ", 0)
        nb = Outline.set(nb, "p1", "Bab 1", 0)
        nb = Outline.set(nb, "p2", "Limit", 1)
        nb = Outline.set(nb, "nope", "Tidak ada", 0)
        assertEquals(listOf("Bab 1", "Limit", "Bab 2 Turunan"), Outline.sorted(nb).map { it.title })
        assertEquals(1, Outline.entry(nb, "p2")!!.level)
        // Ubah judul menggantikan entri lama, judul kosong menghapus.
        nb = Outline.set(nb, "p2", "Limit fungsi", 5)
        assertEquals(listOf("Bab 1", "Limit fungsi", "Bab 2 Turunan"), Outline.sorted(nb).map { it.title })
        assertEquals(1, Outline.entry(nb, "p2")!!.level)
        nb = Outline.set(nb, "p2", "   ", 0)
        assertNull(Outline.entry(nb, "p2"))
        // Halaman dipindah: urutan daftar isi ikut.
        nb = nb.copy(pages = listOf("p3", "p1", "p2", "p4"))
        assertEquals(listOf("Bab 2 Turunan", "Bab 1"), Outline.sorted(nb).map { it.title })
        assertEquals("Bab 1", Outline.sectionOf(nb, 3)!!.title)
        assertEquals("Bab 2 Turunan", Outline.sectionOf(nb, 0)!!.title)
        nb = Outline.remove(nb, "p3")
        assertNull(Outline.sectionOf(nb, 0))
        assertEquals(listOf(OutlineEntry("p1", "Bab 1", 0)), Outline.sorted(nb))
    }

    @Test fun outlineSuggestionUsesFirstRecognizedLine() {
        val text = PageText("sig", listOf(TextLine(listOf(""), FloatArray(4)), TextLine(listOf("Integral tentu", "Integral tenta"), FloatArray(4))))
        assertEquals("Integral tentu", Outline.suggest(text))
        assertEquals("", Outline.suggest(null))
    }

    @Test fun paperSpecKeepsTemplatePatternAndFallsBack() {
        val spec = PaperSpec(pattern = PaperPattern.CORNELL, landscape = true)
        assertEquals(spec, PaperSpec.fromJson(JSONObject(spec.toJson().toString())))
        // Pola dari versi aplikasi lebih baru yang belum dikenal jatuh ke Garis.
        val unknown = JSONObject(spec.toJson().toString()).put("pattern", "HEXAGON")
        assertEquals(PaperPattern.LINED, PaperSpec.fromJson(unknown).pattern)
    }

    @Test fun calendarGridStartsMonday() {
        assertEquals(1 to 5, PaperTemplates.monthGrid(YearMonth.of(2026, 12)))   // 1 Des 2026 = Selasa
        assertEquals(0 to 4, PaperTemplates.monthGrid(YearMonth.of(2027, 2)))    // 1 Feb 2027 = Senin, 28 hari
        assertEquals(6 to 6, PaperTemplates.monthGrid(YearMonth.of(2026, 3)))    // 1 Mar 2026 = Minggu, 31 hari
    }
}
