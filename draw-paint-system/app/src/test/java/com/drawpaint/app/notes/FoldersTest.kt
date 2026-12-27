package com.drawpaint.app.notes

import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.AudioMark
import com.drawpaint.app.data.Backup
import com.drawpaint.app.data.CardSide
import com.drawpaint.app.data.Covers
import com.drawpaint.app.data.FolderStore
import com.drawpaint.app.data.Folders
import com.drawpaint.app.data.Flashcards
import com.drawpaint.app.data.LastPage
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.data.OutlineEntry
import com.drawpaint.app.data.PaperPattern
import com.drawpaint.app.data.PaperSpec
import com.drawpaint.app.data.RecentGroup
import com.drawpaint.app.data.Recording
import com.drawpaint.app.data.Tapes
import com.drawpaint.app.data.cloud.ShelfSync
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class FoldersTest {
    private lateinit var base: File
    private lateinit var store: ArtworkStore
    private lateinit var books: NotebookStore
    private lateinit var folders: FolderStore

    @Before fun setUp() {
        base = File.createTempFile("folder", "").also { it.delete(); it.mkdirs() }
        store = ArtworkStore(File(base, "artworks").apply { mkdirs() })
        books = NotebookStore(store)
        folders = FolderStore(store)
    }

    @After fun tearDown() { base.deleteRecursively() }

    private fun page(nbId: String): String = store.create("Halaman", 100, 200).also { File(store.dir(it), ArtworkStore.PAGE_MARK).writeText(nbId) }

    private fun book(name: String, folder: String = "", pages: Int = 1): Notebook {
        val nb = books.createEmpty(name, PaperSpec())
        return nb.copy(pages = List(pages) { page(nb.id) }, folder = folder).also(books::save).let { books.load(it.id) }
    }

    private fun folderOf(name: String) = books.list().first { it.name == name }.folder

    // ---------------------------------------------------------------- jalur

    @Test fun pathsKeepOldNamesAndLimits() {
        // Nama lama dengan garis miring tanpa spasi tetap satu folder.
        assertEquals("Semester 3/4", Folders.normalize("  Semester   3/4 "))
        assertEquals("Kerja / Klien A", Folders.normalize("Kerja /  Klien A / "))
        assertEquals("", Folders.normalize(" /  / "))
        assertEquals("Klien A", Folders.name("Kerja / Klien A")); assertEquals("Kerja", Folders.parent("Kerja / Klien A")); assertEquals("", Folders.parent("Kerja"))
        assertEquals("Kerja / Baru", Folders.child("Kerja", " Baru ")); assertEquals("Baru", Folders.child("", "Baru"))
        assertEquals(Folders.MAX_DEPTH, Folders.depth(Folders.normalize((1..9).joinToString(Folders.SEP) { "f$it" })))
        val long = Folders.normalize(List(5) { "x".repeat(60) }.joinToString(Folders.SEP))
        assertTrue(long.length <= Folders.MAX_PATH); assertEquals(40, Folders.segments(long).first().length)
        assertEquals(listOf("A", "A / B", "A / B / C"), Folders.trail("A / B / C"))
        assertTrue(Folders.isUnder("Kerja / Klien", "Kerja")); assertFalse(Folders.isUnder("Kerjaan", "Kerja")); assertTrue(Folders.isUnder("Apa pun", ""))
    }

    @Test fun treeIncludesParentsAndCountsDeep() {
        val list = listOf(book("1", "Kerja / Klien A"), book("2", "Kerja / Klien A"), book("3", "Kerja"), book("4"))
        val tree = Folders.tree(listOf("arsip", "Kerja / Klien B"), list)
        assertEquals(listOf("arsip", "Kerja", "Kerja / Klien A", "Kerja / Klien B"), tree.map { it.path })
        val kerja = tree[1]
        assertEquals(1, kerja.direct); assertEquals(3, kerja.total); assertTrue(kerja.hasChildren); assertEquals(1, kerja.depth)
        assertEquals("Klien B", tree[3].name); assertEquals(0, tree[3].total)
        assertEquals(listOf("Kerja / Klien A", "Kerja / Klien B"), Folders.children(tree.map { it.path }, "Kerja"))
        assertEquals(listOf("arsip", "Kerja"), Folders.children(tree.map { it.path }, ""))
        assertEquals("Kerja", Folders.existing(tree.map { it.path }, "kerja"))
    }

    // ---------------------------------------------------------------- ubah folder

    @Test fun renamingMovesBooksAndSubfolders() {
        book("1", "Kerja / Klien A"); book("2", "Kerja"); book("3", "Kerjaan")
        folders.save(listOf("Kerja / Kosong"))
        assertEquals(2, folders.move(books, "Kerja", "Proyek").size)
        assertEquals("Proyek / Klien A", folderOf("1")); assertEquals("Proyek", folderOf("2")); assertEquals("Kerjaan", folderOf("3"))
        assertEquals(listOf("Kerjaan", "Proyek", "Proyek / Klien A", "Proyek / Kosong"), Folders.all(folders.list(), books.list()))
        // Perubahan folder dicatat sebagai perubahan rak supaya terkirim, tanpa mengubah urutan terbaru.
        assertTrue(books.list().first { it.name == "1" }.shelfUpdatedAt > 0)
    }

    @Test fun movingRefusesOwnContentsAndTooDeep() {
        val all = listOf("A", "A / B", "A / B / C", "Z")
        assertFalse(Folders.canMove(all, "A", "A / B / A")); assertFalse(Folders.canMove(all, "A", "A")); assertFalse(Folders.canMove(all, "A", ""))
        assertTrue(Folders.canMove(all, "A", "Z / A"))
        assertFalse(Folders.canMove(all, "A", "1 / 2 / 3 / A"))
        assertFalse(Folders.canMove(listOf("A", "A / " + "b".repeat(40)), "A", "x".repeat(40) + " / " + "y".repeat(40)))
    }

    @Test fun dissolvingKeepsEverythingOneLevelUp() {
        book("1", "A / B / C"); book("2", "A / B"); book("3", "A")
        folders.save(listOf("A / B / Kosong"))
        folders.dissolve(books, "A / B")
        assertEquals("A / C", folderOf("1")); assertEquals("A", folderOf("2"))
        assertEquals(listOf("A", "A / C", "A / Kosong"), Folders.all(folders.list(), books.list()))
        folders.dissolve(books, "A")
        assertEquals(listOf("C", "", ""), listOf("1", "2", "3").map(::folderOf))
        assertEquals(listOf("C", "Kosong"), Folders.all(folders.list(), books.list()))
    }

    @Test fun emptyFoldersSurviveBackup() {
        book("1", "Kerja"); folders.add("Resep / Kue")
        val zip = ByteArrayOutputStream().also { Backup.write(store, it) }.toByteArray()
        val other = ArtworkStore(File(base, "lain").apply { mkdirs() })
        FolderStore(other).add("Punya sini")
        Backup.restore(other, ByteArrayInputStream(zip))
        assertEquals(listOf("Kerja", "Punya sini", "Resep", "Resep / Kue"), Folders.all(FolderStore(other).list(), NotebookStore(other).list()))
        // Berkas rusak atau hilang tidak mengganggu.
        File(store.root, FolderStore.FILE).writeText("rusak")
        assertEquals(emptyList<String>(), folders.list())
    }

    // ---------------------------------------------------------------- duplikat

    @Test fun duplicateCopiesPagesExtrasAndRecordings() {
        var nb = book("Asli", "Kerja", pages = 3)
        nb = nb.copy(outline = listOf(OutlineEntry(nb.pages[1], "Bab")), recordings = listOf(Recording("rec", "Suara", 1, 2)), favorite = true, locked = true).also(books::save)
        Tapes.save(books.tapesFile(nb.id), listOf(Tapes.create(nb.pages[2], floatArrayOf(0f, 0f, 9f, 9f), 1)))
        fun side(p: String) = CardSide(p, 1f, 1f, 9f, 9f)
        Flashcards.commit(books.cardsFile(nb.id), emptyList(), listOf(Flashcards.create(side(nb.pages[0]), side(nb.pages[1]))))
        books.audioFile(nb, "rec").writeBytes(byteArrayOf(1, 2, 3))
        books.appendMark(nb.id, AudioMark("rec", 500, nb.pages[2], 0f, 0f, 5f, 5f))

        val copy = books.duplicate(books.load(nb.id), "Salinan").let { books.load(it.id) }
        assertNotEquals(nb.id, copy.id); assertEquals("Salinan", copy.name)
        assertEquals(3, copy.pages.size); assertTrue(copy.pages.none { it in nb.pages })
        assertEquals("Kerja", copy.folder); assertTrue(copy.locked); assertFalse(copy.favorite)
        assertEquals(copy.pages[1], copy.outline.single().pageId)
        assertEquals(copy.pages[2], Tapes.load(books.tapesFile(copy.id)).single().pageId)
        assertEquals(copy.pages[0], Flashcards.load(books.cardsFile(copy.id)).single().front.pageId)
        assertEquals(3L, books.audioFile(copy, "rec").length())
        assertEquals(copy.pages[2], books.marks(copy).single().pageId)
        // Sampulnya sama walau judulnya berbeda, dan buku aslinya tidak berubah.
        assertEquals(Covers.of(nb), Covers.of(copy))
        assertEquals(nb.pages, books.load(nb.id).pages); assertEquals(nb.pages[2], books.marks(books.load(nb.id)).single().pageId)
        assertEquals(nb.id, File(store.dir(nb.pages[0]), ArtworkStore.PAGE_MARK).readText())
        assertEquals(copy.id, File(store.dir(copy.pages[0]), ArtworkStore.PAGE_MARK).readText())
    }

    // ---------------------------------------------------------------- sampul & halaman terakhir

    @Test fun coverFollowsShelfAndSurvivesOldServers() {
        val nb = book("Resep").copy(cover = "2e6f6c:BAND", shelfUpdatedAt = 5)
        assertEquals("2e6f6c:BAND", ShelfSync.shelfJson(nb).getString("cover"))
        val newer = JSONObject().put("favorite", true).put("folder", "Dapur").put("updated_at", 9)
        assertEquals("2e6f6c:BAND", ShelfSync.applyShelf(nb, newer)!!.cover)
        assertEquals("a9573f:DOTS", ShelfSync.applyShelf(nb, JSONObject(newer.toString()).put("cover", "a9573f:DOTS"))!!.cover)
        assertEquals("2e6f6c:BAND", ShelfSync.applyShelf(nb, JSONObject(newer.toString()).put("cover", "bukan sampul"))!!.cover)
        assertNull(ShelfSync.applyShelf(nb, JSONObject().put("updated_at", 5)))
    }

    @Test fun renamingKeepsTheFace() {
        val nb = book("Kalkulus")
        val before = Covers.of(nb)
        val after = books.rename(nb, "Sesuatu yang lain")
        assertEquals(before, Covers.of(books.load(after.id)))
        assertTrue(books.load(after.id).shelfUpdatedAt > 0)
    }

    @Test fun lastPageFollowsThePageNotTheNumber() {
        val nb = book("Buku", pages = 4)
        assertEquals(2, LastPage(nb.pages[2], 2, 1).indexIn(nb))
        val moved = nb.copy(pages = listOf(nb.pages[2], nb.pages[0], nb.pages[1], nb.pages[3]))
        assertEquals(0, LastPage(nb.pages[2], 2, 1).indexIn(moved))
        assertEquals(1, LastPage("hilang", 7, 1).indexIn(nb.copy(pages = nb.pages.take(2))))
        assertEquals(0, LastPage("hilang", 3, 1).indexIn(nb.copy(pages = emptyList())))
    }

    @Test fun recentGroupsByCalendarDay() {
        val zone = ZoneId.of("Asia/Jakarta"); val today = LocalDate.of(2026, 12, 25)
        fun at(d: LocalDateTime) = RecentGroup.of(d.atZone(zone).toInstant().toEpochMilli(), today, zone)
        assertEquals(RecentGroup.TODAY, at(today.atTime(0, 1)))
        assertEquals(RecentGroup.YESTERDAY, at(today.minusDays(1).atTime(23, 59)))
        assertEquals(RecentGroup.WEEK, at(today.minusDays(6).atTime(8, 0)))
        assertEquals(RecentGroup.MONTH, at(today.minusDays(7).atTime(8, 0)))
        assertEquals(RecentGroup.OLDER, at(today.minusDays(30).atTime(8, 0)))
    }

    @Test fun paperOfCopyIsKept() {
        val nb = books.createEmpty("Kotak", PaperSpec(pattern = PaperPattern.GRID, gap = 7f)).let { it.copy(pages = listOf(page(it.id))) }.also(books::save)
        assertEquals(nb.paper, books.load(books.duplicate(books.load(nb.id), "K2").id).paper)
    }
}
