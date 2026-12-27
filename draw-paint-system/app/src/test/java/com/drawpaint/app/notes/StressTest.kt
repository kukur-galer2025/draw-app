package com.drawpaint.app.notes

import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.data.OutlineEntry
import com.drawpaint.app.data.PageLink
import com.drawpaint.app.data.PaperSpec
import com.drawpaint.app.data.Trash
import com.drawpaint.app.data.VectorFile
import com.drawpaint.app.engine.BrushPresets
import com.drawpaint.app.engine.LayerMeta
import com.drawpaint.app.engine.LayerType
import com.drawpaint.app.engine.SaveData
import com.drawpaint.app.engine.TILE
import com.drawpaint.app.engine.TileData
import com.drawpaint.app.engine.VectorStroke
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.sin

/**
 * Buku dan halaman yang jauh lebih besar dari biasanya, dengan data buatan. Batas waktunya longgar: tes ini menangkap
 * pekerjaan yang membengkak kuadratis, bukan mengukur kecepatan perangkat.
 */
class StressTest {
    private lateinit var base: File
    private lateinit var store: ArtworkStore
    private lateinit var books: NotebookStore

    @Before fun setUp() {
        base = File.createTempFile("beban", "").also { it.delete(); it.mkdirs() }
        store = ArtworkStore(File(base, "artworks").apply { mkdirs() })
        books = NotebookStore(store)
    }

    @After fun tearDown() { base.deleteRecursively() }

    /** Baris tulisan tangan buatan: [points] titik bergelombang mulai dari baris ke-[seed]. */
    private fun ink(seed: Long, points: Int = 40): VectorStroke {
        val x0 = 100f + seed % 45 * 32f; val y0 = 120f + seed / 45 % 80 * 28f
        return VectorStroke(BrushPresets.notePen, FloatArray(points * 5) { i ->
            val n = i / 5
            when (i % 5) { 0 -> x0 + n * 0.7f; 1 -> y0 + sin(n * 0.8f) * 9f; 2 -> 0.4f + n % 7 * 0.05f; 3 -> 0f; else -> n * 4f }
        }, seed)
    }

    private fun within(seconds: Int, what: String, work: () -> Unit) {
        val from = System.nanoTime()
        work()
        val took = (System.nanoTime() - from) / 1e9
        assertTrue("$what: %.1f detik".format(took), took < seconds)
    }

    private val layers = listOf(LayerMeta("tinta", "Tinta", true, 1f, false, LayerType.VECTOR))
    private fun saveInk(id: String, strokes: List<VectorStroke>) = store.save(id, SaveData(layers, "tinta", emptyList(), null, vectors = mapOf("tinta" to strokes)))

    @Test fun aBookOfAHundredAndFiftyPages() = within(40, "buku 150 halaman") {
        val empty = books.createEmpty("Tebal", PaperSpec())
        val pages = List(150) { store.create("Halaman", 64, 64).also { p -> File(store.dir(p), ArtworkStore.PAGE_MARK).writeText(empty.id) } }
        var nb: Notebook = empty.copy(
            pages = pages, bookmarks = pages.filterIndexed { i, _ -> i % 10 == 0 },
            outline = pages.mapIndexed { i, p -> OutlineEntry(p, "Bab $i", i % 2) },
            links = List(149) { PageLink("l$it", pages[it], 0f, 0f, 9f, 9f, target = pages[it + 1]) },
        )
        books.save(nb, touch = false)
        assertEquals(nb, NotebookStore(ArtworkStore(store.root)).load(nb.id))
        // Balik urutannya, buang setiap halaman ketiga, gandakan sepuluh yang pertama.
        nb = books.reorderPages(nb, pages.reversed())
        assertEquals(pages.reversed(), nb.pages)
        nb = books.deletePages(nb, nb.pages.filterIndexed { i, _ -> i % 3 == 0 })
        assertEquals(100, nb.pages.size)
        repeat(10) { nb = books.duplicatePage(nb, it * 2).first }
        val back = NotebookStore(ArtworkStore(store.root)).load(nb.id)
        assertEquals(110, back.pages.size)
        assertEquals(110, back.pages.toSet().size)
        assertTrue(back.pages.all(store::exists))
        assertEquals("yang dibuang bisa dipulihkan", 50, Trash(store).list().size)
    }

    @Test fun sixThousandStrokesOnOnePage() = within(30, "6.000 goresan") {
        val all = List(6_000) { ink(it.toLong()) }
        val id = store.create("Penuh", 1654, 2339)
        saveInk(id, all)
        val back = ArtworkStore(store.root).vectors(id, "tinta")
        assertEquals(all.size, back.size)
        for (i in all.indices) {
            assertEquals(all[i].seed, back[i].seed)
            assertTrue("goresan $i berubah", all[i].points.contentEquals(back[i].points))
        }
        // Menghapus separuhnya di tengah lalu menulis lagi.
        val half = back.filterIndexed { i, _ -> i % 2 == 0 }
        saveInk(id, half + ink(9_999))
        assertEquals(3_001, store.vectors(id, "tinta").size)
    }

    @Test fun oneVeryLongStroke() {
        val long = ink(1, points = 60_000)
        val out = ByteArrayOutputStream()
        VectorFile.write(out, listOf(long))
        assertTrue(long.points.contentEquals(VectorFile.read(out.toByteArray().inputStream()).single().points))
    }

    @Test fun savingAndReopeningAHundredTimesLosesNothing() = within(60, "100 kali simpan dan buka") {
        val id = store.create("Berulang", 512, 512)
        var ink = emptyList<VectorStroke>()
        repeat(100) { round ->
            ink = ink + List(12) { ink((round * 12 + it).toLong()) }
            // Selang-seling: satu ubin gambar ditulis, lalu dihapus lagi pada simpanan berikutnya.
            val px = if (round % 2 == 0) ByteArray(TILE * TILE * 4) { round.toByte() } else null
            store.save(id, SaveData(layers + LayerMeta("gambar", "Gambar", true, 1f, false, LayerType.RASTER), "tinta", listOf(TileData("gambar", 1, 0, px)), null, vectors = mapOf("tinta" to ink)))
            val fresh = ArtworkStore(store.root).load(id)
            assertEquals(ink.map { it.seed }, fresh.vectors.getValue("tinta").map { it.seed })
        }
    }
}
