package com.drawpaint.app.notes

import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.AudioMark
import com.drawpaint.app.data.CardSide
import com.drawpaint.app.data.Flashcards
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.data.OutlineEntry
import com.drawpaint.app.data.PageLink
import com.drawpaint.app.data.PageTransfer
import com.drawpaint.app.data.Reminder
import com.drawpaint.app.data.Reminders
import com.drawpaint.app.data.Repeat
import com.drawpaint.app.data.PaperSpec
import com.drawpaint.app.data.Recording
import com.drawpaint.app.data.Tapes
import com.drawpaint.app.data.Trash
import com.drawpaint.app.data.TrashKind
import com.drawpaint.app.data.cloud.CloudLink
import com.drawpaint.app.data.cloud.CloudRole
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

class TrashTest {
    private lateinit var base: File
    private lateinit var store: ArtworkStore
    private lateinit var books: NotebookStore
    private lateinit var trash: Trash

    @Before fun setUp() {
        base = File.createTempFile("trash", "").also { it.delete(); it.mkdirs() }
        store = ArtworkStore(File(base, "artworks").apply { mkdirs() })
        books = NotebookStore(store)
        trash = Trash(store)
    }

    @After fun tearDown() { base.deleteRecursively() }

    private fun page(nbId: String): String = store.create("Halaman", 100, 200).also { File(store.dir(it), ArtworkStore.PAGE_MARK).writeText(nbId) }

    private fun book(name: String, pages: Int): Notebook {
        val nb = books.createEmpty(name, PaperSpec())
        return nb.copy(pages = List(pages) { page(nb.id) }).also(books::save).let { books.load(it.id) }
    }

    private fun side(p: String, x: Float = 1f) = CardSide(p, x, 1f, x + 10f, 20f)
    private fun first() = trash.list().first()

    @Test fun deletedBookComesBackWithEverything() {
        val nb = book("Kalkulus", 3)
        Tapes.save(books.tapesFile(nb.id), listOf(Tapes.create(nb.pages[1], floatArrayOf(0f, 0f, 9f, 9f), 1)))
        books.delete(nb)
        assertTrue(books.list().isEmpty())
        assertTrue(store.root.listFiles()!!.isEmpty())
        val item = first()
        assertEquals("Kalkulus", item.name); assertEquals(3, item.pages.size); assertEquals(30, item.daysLeft(item.deletedAt))
        val back = (trash.restoreBook(item, true) as Trash.Restored.Book).notebook
        assertEquals(nb, back)
        assertEquals(1, Tapes.load(books.tapesFile(nb.id)).size)
        assertTrue(trash.list().isEmpty())
    }

    @Test fun artworkRoundTripAndPermanentDelete() {
        val id = store.create("Lukisan", 10, 10)
        trash.putArtwork(id, "Lukisan")
        assertTrue(store.list().isEmpty())
        assertEquals(TrashKind.ART, first().kind)
        trash.restoreArtwork(first())
        assertEquals(listOf(id), store.list().map { it.id })
        trash.putArtwork(id, "Lukisan")
        trash.remove(first())
        assertTrue(trash.list().isEmpty()); assertFalse(store.exists(id)); assertEquals(0L, trash.size())
    }

    @Test fun purgeDropsOnlyItemsOlderThanThirtyDays() {
        val now = 100L * Trash.DAY_MS
        trash.putArtwork(store.create("Lama", 1, 1), "Lama", now - Trash.KEEP_MS)
        trash.putArtwork(store.create("Baru", 1, 1), "Baru", now - Trash.KEEP_MS + 1)
        trash.purge(now)
        assertEquals(listOf("Baru"), trash.list().map { it.name })
        assertEquals(1, first().daysLeft(now))
    }

    @Test fun pageReturnsToItsPlaceWithTapeCardAndTitle() {
        var nb = book("Fisika", 4)
        val (a, b) = nb.pages[1] to nb.pages[3]
        nb = nb.copy(outline = listOf(OutlineEntry(a, "Bab 1")), links = listOf(PageLink("l", b, 0f, 0f, 5f, 5f, a))).also(books::save)
        Tapes.save(books.tapesFile(nb.id), listOf(Tapes.create(a, floatArrayOf(0f, 0f, 9f, 9f), 1)))
        Flashcards.save(books.cardsFile(nb.id), listOf(Flashcards.create(side(a), side(b))))
        val left = books.deletePages(nb, listOf(a))
        assertEquals(3, left.pages.size); assertTrue(books.load(nb.id).outline.isEmpty())
        val r = trash.restorePage(first()) as Trash.Restored.Page
        assertEquals(nb.pages, r.notebook.pages); assertEquals(a, r.pageId)
        val saved = books.load(nb.id)
        assertEquals("Bab 1", saved.outline.single().title); assertEquals("l", saved.links.single().id)
        assertEquals(1, Tapes.load(books.tapesFile(nb.id)).size); assertEquals(1, Flashcards.load(books.cardsFile(nb.id)).size)
    }

    @Test fun pageOfCloudBookReturnsUnderNewIdEverywhere() {
        var nb = book("Bersama", 3)
        val a = nb.pages[0]; val b = nb.pages[1]
        nb = nb.copy(recordings = listOf(Recording("rec", "R", 1, 1000)), outline = listOf(OutlineEntry(a, "Awal"))).also(books::save)
        books.appendMark(nb.id, AudioMark("rec", 5, a, 0f, 0f, 1f, 1f)); books.appendMark(nb.id, AudioMark("rec", 9, b, 0f, 0f, 1f, 1f))
        Tapes.save(books.tapesFile(nb.id), listOf(Tapes.create(a, floatArrayOf(0f, 0f, 9f, 9f), 1), Tapes.create(b, floatArrayOf(0f, 0f, 9f, 9f), 1)))
        Flashcards.save(books.cardsFile(nb.id), listOf(Flashcards.create(side(a), side(b))))
        Reminders.put(books.remindersFile(nb.id), remind("bayar", a))
        File(store.dir(a), "sync_base.zip").writeText("x")
        CloudLink.save(store, nb.id, CloudLink("remote", CloudRole.OWNER))
        books.deletePages(nb, listOf(a, b))
        // Pulihkan dua-duanya, urutan bebas: kartu yang memakai keduanya harus tersambung lagi, tidak dobel.
        val nb1 = (trash.restorePage(trash.list().first { it.target == b }) as Trash.Restored.Page)
        val nb2 = (trash.restorePage(trash.list().first { it.target == a }) as Trash.Restored.Page)
        assertNotEquals(a, nb2.pageId); assertNotEquals(b, nb1.pageId)
        assertFalse(File(store.dir(nb2.pageId), "sync_base.zip").exists())
        val saved = books.load(nb.id)
        assertEquals(3, saved.pages.size); assertEquals(nb2.pageId, saved.pages[0])
        assertEquals(nb2.pageId, saved.outline.single().pageId)
        assertEquals(listOf(nb2.pageId, nb1.pageId), books.marks(saved).map { it.pageId })
        assertEquals(setOf(nb2.pageId, nb1.pageId), Tapes.load(books.tapesFile(nb.id)).map { it.pageId }.toSet())
        val cards = Flashcards.valid(Flashcards.load(books.cardsFile(nb.id)), saved.pages)
        assertEquals(1, cards.size); assertEquals(nb2.pageId, cards[0].front.pageId); assertEquals(nb1.pageId, cards[0].back.pageId)
        assertEquals(nb2.pageId, Reminders.load(books.remindersFile(nb.id)).single().pageId)
    }

    @Test fun remindersFollowAMovedPageButAreNotDoubledByACopy() {
        val from = book("Rumah", 3); val to = book("Kantor", 1)
        val a = from.pages[0]; val b = from.pages[1]
        Reminders.update(books.remindersFile(from.id)) { listOf(remind("bayar", a), remind("servis", b)) }
        PageTransfer.copy(store, books, from, listOf(a), to)
        assertEquals(emptyList<Reminder>(), Reminders.load(books.remindersFile(to.id)))
        val (_, target) = PageTransfer.move(store, books, from, listOf(a), books.load(to.id))
        val moved = Reminders.load(books.remindersFile(to.id)).single()
        assertEquals("bayar", moved.text); assertEquals(target.pages.last(), moved.pageId)
        assertEquals(listOf("servis"), Reminders.load(books.remindersFile(from.id)).map { it.text })
    }

    private fun remind(text: String, page: String) = Reminders.create(text, java.time.LocalDateTime.of(2027, 1, 8, 10, 0), Repeat.NONE, page, floatArrayOf(0f, 0f, 9f, 9f))

    @Test fun pageWaitsForItsBookOrGetsANewOne() {
        val nb = book("Biologi", 3)
        books.deletePages(nb, nb.pages.take(2))
        books.delete(books.load(nb.id))
        val pages = trash.list().filter { it.kind == TrashKind.PAGE }
        assertEquals(Trash.Restored.BookInTrash("Biologi"), trash.restorePage(pages[0]))
        trash.remove(trash.list().first { it.kind == TrashKind.BOOK })
        val one = trash.restorePage(pages[0]) as Trash.Restored.Page
        val two = trash.restorePage(trash.list().single()) as Trash.Restored.Page
        assertEquals("Biologi", one.notebook.name)
        assertEquals("halaman kedua masuk ke buku yang sama", one.notebook.id, two.notebook.id)
        assertEquals(2, books.load(two.notebook.id).pages.size)
    }

    @Test fun bookGoneFromServerBecomesANewLocalBook() {
        val nb = book("Kimia", 2)
        CloudLink.save(store, nb.id, CloudLink("remote", CloudRole.OWNER))
        books.deletePages(nb, listOf(nb.pages[1]))
        books.delete(books.load(nb.id), remoteDeleted = true)
        val item = trash.list().first { it.kind == TrashKind.BOOK }
        assertTrue(item.remoteDeleted); assertEquals("remote", item.remoteId)
        val back = (trash.restoreBook(item, keepLink = false) as Trash.Restored.Book).notebook
        assertNotEquals(nb.id, back.id); assertNull(CloudLink.load(store, back.id))
        assertEquals(back.id, File(store.dir(back.pages[0]), ArtworkStore.PAGE_MARK).readText())
        // Halamannya yang juga dibuang ikut mengenali buku barunya.
        assertEquals(back.id, (trash.restorePage(trash.list().single()) as Trash.Restored.Page).notebook.id)
    }

    @Test fun cloudBookDownloadedAgainIsNotDuplicated() {
        val nb = book("Kimia", 1)
        CloudLink.save(store, nb.id, CloudLink("remote", CloudRole.OWNER))
        books.delete(nb)
        val again = book("Kimia lagi", 1)
        CloudLink.save(store, again.id, CloudLink("remote", CloudRole.OWNER))
        assertEquals(Trash.Restored.AlreadyOnShelf("Kimia lagi"), trash.restoreBook(first(), true))
        assertEquals(1, trash.list().size)
    }

    @Test fun interruptedDeleteIsFinishedAndInterruptedRestoreLosesNothing() {
        val nb = book("Sejarah", 2)
        books.delete(nb)
        val item = first()
        // Terhenti di tengah: satu halaman masih (atau sudah) di folder karya.
        val stray = nb.pages[1]
        File(base, "trash/${item.id}/files/$stray").renameTo(store.dir(stray))
        trash.purge()
        assertFalse(store.exists(stray))
        assertEquals(nb.pages, (trash.restoreBook(first(), true) as Trash.Restored.Book).notebook.pages)
        // Keterangan tertinggal setelah pemulihan selesai: buku di rak tidak boleh tersentuh.
        File(base, "trash/${item.id}").mkdirs()
        File(base, "trash/${item.id}/info.json").writeText("""{"kind":"BOOK","name":"Sejarah","deletedAt":${System.currentTimeMillis()},"target":"${nb.id}","pages":["${nb.pages[0]}"]}""")
        trash.purge()
        assertEquals(2, books.load(nb.id).pages.size); assertTrue(trash.list().isEmpty())
    }

    @Test fun copyAndMoveCarryPageDataToTheOtherBook() {
        var from = book("Asal", 4)
        val to = book("Tujuan", 1)
        val (a, b, c) = from.pages
        from = from.copy(outline = listOf(OutlineEntry(b, "Judul")), links = listOf(PageLink("x", a, 0f, 0f, 1f, 1f, b), PageLink("y", a, 0f, 0f, 1f, 1f, c))).also(books::save)
        Tapes.save(books.tapesFile(from.id), listOf(Tapes.create(a, floatArrayOf(0f, 0f, 9f, 9f), 1), Tapes.create(c, floatArrayOf(0f, 0f, 9f, 9f), 1)))
        Flashcards.save(books.cardsFile(from.id), listOf(Flashcards.create(side(a), side(b)), Flashcards.create(side(a, 50f), side(c))))
        File(store.dir(a), "remote_ops.jsonl").writeText("{}\n")
        // Urutan mengikuti buku, bukan urutan memilih.
        val copied = PageTransfer.copy(store, books, from, listOf(b, a), to)
        assertEquals(3, copied.pages.size); assertEquals(4, books.load(from.id).pages.size)
        val (na, nbb) = copied.pages[1] to copied.pages[2]
        assertEquals(to.id, File(store.dir(na), ArtworkStore.PAGE_MARK).readText())
        assertFalse(File(store.dir(na), "remote_ops.jsonl").exists())
        assertEquals(OutlineEntry(nbb, "Judul"), copied.outline.single())
        assertEquals(na to nbb, copied.links.single().let { it.pageId to it.target })
        assertEquals(listOf(na), Tapes.load(books.tapesFile(to.id)).map { it.pageId })
        assertEquals(na to nbb, Flashcards.load(books.cardsFile(to.id)).single().let { it.front.pageId to it.back.pageId })

        val (left, target) = PageTransfer.move(store, books, from, listOf(c), copied)
        assertEquals(3, left.pages.size); assertEquals(4, target.pages.size); assertFalse(store.exists(c))
        assertTrue("pindah tidak lewat Sampah", trash.list().isEmpty())
        assertTrue(runCatching { PageTransfer.move(store, books, left, left.pages, target) }.isFailure)
        assertEquals(3, books.load(from.id).pages.size)
    }

    @Test fun bookNeverLosesItsLastPage() {
        val nb = book("Satu", 2)
        assertEquals(nb, books.deletePages(nb, nb.pages))
        assertEquals(1, books.deletePages(nb, listOf(nb.pages[0])).pages.size)
        assertEquals(1, trash.list().size)
    }
}
