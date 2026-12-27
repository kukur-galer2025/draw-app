package com.drawpaint.app.notes

import com.drawpaint.app.RecordingService
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.data.PaperSpec
import com.drawpaint.app.data.Recording
import com.drawpaint.app.data.StorageUsage
import com.drawpaint.app.data.StorageUsage.Kind
import com.drawpaint.app.data.Trash
import com.drawpaint.app.data.cloud.ShelfSync
import com.drawpaint.app.ui.Order
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

class NotebookPagesTest {
    private lateinit var base: File
    private lateinit var store: ArtworkStore
    private lateinit var books: NotebookStore

    @Before fun setUp() {
        base = File.createTempFile("halaman", "").also { it.delete(); it.mkdirs() }
        store = ArtworkStore(File(base, "artworks").apply { mkdirs() })
        books = NotebookStore(store)
    }

    @After fun tearDown() { base.deleteRecursively() }

    private fun page(nbId: String): String = store.create("Halaman", 100, 200).also { File(store.dir(it), ArtworkStore.PAGE_MARK).writeText(nbId) }
    private fun book(pages: Int): Notebook = books.createEmpty("Buku", PaperSpec()).let { nb -> nb.copy(pages = List(pages) { page(nb.id) }) }.also(books::save).let { books.load(it.id) }

    // ---------------------------------------------------------------- halaman

    @Test fun reorderingKeepsAPageThatArrivedMeanwhile() {
        val nb = book(4)
        val (a, b, c, d) = nb.pages
        // Panel masih menampilkan tiga halaman saat halaman d datang dari anggota lain.
        val next = books.reorderPages(nb, listOf(c, a, b))
        assertEquals(listOf(c, a, b, d), next.pages)
        assertEquals("halaman asing dan yang berulang diabaikan", listOf(d, c, a, b), books.reorderPages(next, listOf(d, d, "tidak-ada", c)).pages)
        assertEquals(listOf(d, c, a, b), books.load(nb.id).pages)
    }

    @Test fun bookmarkIsAddedAndRemovedWithoutChangingTheDate() {
        val nb = book(2)
        val marked = books.toggleBookmark(nb, nb.pages[1])
        assertEquals(listOf(nb.pages[1]), books.load(nb.id).bookmarks)
        assertEquals("urutan terbaru di rak tidak berubah", nb.updatedAt, books.load(nb.id).updatedAt)
        books.toggleBookmark(marked, nb.pages[1])
        assertTrue(books.load(nb.id).bookmarks.isEmpty())
    }

    @Test fun aDuplicateStandsRightBehindItsOriginal() {
        val nb = book(3)
        val (next, copy) = books.duplicatePage(nb, 1)
        assertEquals(listOf(nb.pages[0], nb.pages[1], copy, nb.pages[2]), next.pages)
        assertEquals("salinan milik buku yang sama", nb.id, File(store.dir(copy), ArtworkStore.PAGE_MARK).readText())
    }

    @Test fun draggingOneItemMovesOnlyWhatIsInBetween() {
        val list = listOf("a", "b", "c", "d", "e")
        assertEquals(listOf("a", "c", "d", "b", "e"), Order.moved(list, 1, 3))
        assertEquals(listOf("e", "a", "b", "c", "d"), Order.moved(list, 4, -7))
        assertEquals(list, Order.moved(list, 9, 0))
        // Selama masih diseret, baris lain sudah bergeser ke tempat akhirnya.
        for (from in list.indices) for (to in list.indices) {
            val end = Order.moved(list, from, to)
            for (i in list.indices) if (i != from) assertEquals("$from ke $to", list[i], end[i + Order.shift(i, from, to)])
        }
    }

    // ---------------------------------------------------------------- rekaman

    @Test fun pausesAreNotPartOfTheRecording() {
        val r = RecordingService.Active("nb", "r1", "r1.aac", startedElapsed = 1_000, startedAt = 0)
        assertEquals(5_000, r.elapsedMs(6_000))
        val held = r.pause(6_000)
        assertTrue(held.paused)
        assertEquals("berhenti selama dijeda", 5_000, held.elapsedMs(60_000))
        assertEquals("ketukan kedua tidak menggeser jamnya", held, held.pause(9_000))
        val on = held.resume(16_000)
        assertFalse(on.paused)
        assertEquals(7_000, on.elapsedMs(18_000))
        assertEquals(7_000, on.pause(18_000).resume(30_000).elapsedMs(30_000))
        assertEquals(on, on.resume(20_000))
    }

    @Test fun aRecordingRenamedOnOneSideKeepsThatName() {
        assertEquals("sama di keduanya", "Rapat" to false, Recording.mergeLabel("Rapat", "Rapat", "Rekaman 1"))
        assertEquals("diganti di sini", "Rapat" to true, Recording.mergeLabel("Rapat", "Rekaman 1", "Rekaman 1"))
        assertEquals("diganti di server", "Kelas" to false, Recording.mergeLabel("Rekaman 1", "Kelas", "Rekaman 1"))
        assertEquals("dua-duanya: milik server", "Kelas" to false, Recording.mergeLabel("Rapat", "Kelas", "Rekaman 1"))
        assertEquals("server lama tanpa nama", "Rapat" to false, Recording.mergeLabel("Rapat", "", null))
    }

    // ---------------------------------------------------------------- asal buku

    @Test fun anImportedDocumentStaysADocumentOnTheOtherDevice() {
        val nb = book(1)
        assertFalse(nb.isDocument)
        val doc = ShelfSync.applySource(nb, JSONObject().put("source", Notebook.SOURCE_DOC))!!
        assertTrue(doc.isDocument)
        assertNull("sudah tahu asalnya", ShelfSync.applySource(doc, JSONObject().put("source", Notebook.SOURCE_DOC)))
        assertNull(ShelfSync.applySource(nb, null))
        assertNull(ShelfSync.applySource(nb, JSONObject()))
        assertNull("Laravel mengirim teks kosong sebagai null", ShelfSync.applySource(nb, JSONObject("""{"source":null}""")))
    }

    // ---------------------------------------------------------------- ruang penyimpanan

    @Test fun storageIsCountedByWhatItHolds() {
        val nb = book(2)
        val sketch = store.create("Sketsa", 10, 10)
        fun put(path: String, size: Int) = File(store.root, path).apply { parentFile!!.mkdirs(); writeBytes(ByteArray(size)) }
        put("${nb.id}/audio/r1.aac", 7_000)
        put("$sketch/versions/v1/meta.json", 600)
        put("$sketch/timelapse/0001.jpg", 900)
        val cache = File(base, "cache").apply { mkdirs() }
        File(cache, "lama.pdf").apply { writeBytes(ByteArray(300)); setLastModified(System.currentTimeMillis() - 2 * StorageUsage.FRESH_MS) }
        val fresh = File(cache, "sedang-diekspor.pdf").apply { writeBytes(ByteArray(50)) }

        val used = StorageUsage.measure(store, cache)
        assertEquals(7_000, used[Kind.AUDIO]); assertEquals(600, used[Kind.VERSIONS]); assertEquals(900, used[Kind.TIMELAPSE]); assertEquals(300, used[Kind.TEMPORARY])
        assertTrue(used[Kind.NOTES] > 0); assertTrue(used[Kind.SKETCHES] > 0); assertEquals(0, used[Kind.TRASH])
        val all = store.root.walkTopDown().filter { it.isFile }.sumOf { it.length() } + 300
        assertEquals("tidak ada yang terhitung dua kali atau terlewat", all, used.total)

        StorageUsage.clearTemporary(cache)
        assertTrue("ekspor yang sedang berjalan tidak dihapus", fresh.exists())
        StorageUsage.clearTimelapse(store, keep = setOf(sketch))
        assertEquals("karya yang terbuka", 900, StorageUsage.measure(store, cache)[Kind.TIMELAPSE])
        StorageUsage.clearTimelapse(store, keep = emptySet())
        Trash(store).putBook(nb, false)
        val after = StorageUsage.measure(store, cache)
        assertEquals(0, after[Kind.TIMELAPSE]); assertEquals(0, after[Kind.TEMPORARY]); assertEquals(0, after[Kind.AUDIO]); assertTrue(after[Kind.TRASH] > 7_000)
    }
}
