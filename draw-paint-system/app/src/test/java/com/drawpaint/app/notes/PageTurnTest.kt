package com.drawpaint.app.notes

import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.CardSide
import com.drawpaint.app.data.Flashcard
import com.drawpaint.app.data.Flashcards
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.data.OutlineEntry
import com.drawpaint.app.data.PageLink
import com.drawpaint.app.data.PagePaper
import com.drawpaint.app.data.PageTurn
import com.drawpaint.app.data.PaperPattern
import com.drawpaint.app.data.PaperSpec
import com.drawpaint.app.data.PdfSource
import com.drawpaint.app.data.PdfText
import com.drawpaint.app.data.Reminder
import com.drawpaint.app.data.Reminders
import com.drawpaint.app.data.Tapes
import com.drawpaint.app.data.TextLine
import com.drawpaint.app.engine.BrushSettings
import com.drawpaint.app.engine.LayerMeta
import com.drawpaint.app.engine.LayerType
import com.drawpaint.app.engine.QuarterTurn
import com.drawpaint.app.engine.SaveData
import com.drawpaint.app.engine.StampList
import com.drawpaint.app.engine.Stroke
import com.drawpaint.app.engine.TILE
import com.drawpaint.app.engine.TileData
import com.drawpaint.app.engine.VectorStroke
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.time.LocalDateTime
import java.time.YearMonth
import kotlin.math.min
import kotlin.random.Random

class PageTurnTest {
    private lateinit var base: File
    private lateinit var store: ArtworkStore
    private lateinit var books: NotebookStore

    private val w = 600; private val h = 300

    @Before fun setUp() {
        base = File.createTempFile("putar", "").also { it.delete(); it.mkdirs() }
        store = ArtworkStore(File(base, "artworks").apply { mkdirs() })
        books = NotebookStore(store)
    }

    @After fun tearDown() { base.deleteRecursively() }

    private fun pen(vararg p: Float) = VectorStroke(BrushSettings("pen", "Pena", 4f), floatArrayOf(*p), 7, false)

    /** Halaman bertile acak: satu layer gambar bertopeng, satu layer tulisan. */
    private fun page(seed: Int = 1): String {
        val id = store.create("Halaman", w, h)
        fill(id, seed)
        return id
    }

    private fun fill(id: String, seed: Int) {
        val r = Random(seed)
        val a = LayerMeta("gambar", "Kertas", true, 1f, false, LayerType.RASTER, hasMask = true)
        val b = LayerMeta("tinta", "Tinta", true, 1f, false, LayerType.VECTOR)
        fun tile(tx: Int, ty: Int, mask: Boolean) = TileData("gambar", tx, ty, r.nextBytes(min(TILE, w - tx * TILE) * min(TILE, h - ty * TILE) * 4), mask)
        // Tile (1, 0) sengaja kosong, dan topengnya hanya punya satu tile.
        val tiles = listOf(tile(0, 0, false), tile(2, 0, false), tile(0, 1, false), tile(1, 1, false), tile(2, 1, false), tile(2, 1, true))
        store.save(id, SaveData(listOf(a, b), "tinta", tiles, null, vectors = mapOf("tinta" to listOf(pen(10f, 20f, .5f, .1f, 0f, 110f, 25f, .7f, .1f, 9f)))))
    }

    /** Piksel (x, y) dari kiri atas; null = tidak ada tile. */
    private fun pixel(id: String, x: Int, y: Int, mask: Boolean = false): Int? {
        val d = store.load(id)
        val t = d.tiles.firstOrNull { it.tx == x / TILE && it.ty == y / TILE && it.mask == mask } ?: return null
        val tw = min(TILE, d.meta.width - t.tx * TILE); val th = min(TILE, d.meta.height - t.ty * TILE)
        val at = ((th - 1 - y % TILE) * tw + x % TILE) * 4
        val p = t.pixels!!
        return (p[at].toInt() and 255 shl 24) or (p[at + 1].toInt() and 255 shl 16) or (p[at + 2].toInt() and 255 shl 8) or (p[at + 3].toInt() and 255)
    }

    @Test fun cornersGoWhereAClockwiseTurnPutsThem() {
        fun at(d: Int, x: Float, y: Float) = QuarterTurn(d, w, h).let { listOf(it.x(x, y), it.y(x, y)) }
        assertEquals("kiri atas ke kanan atas", listOf(300f, 0f), at(90, 0f, 0f))
        assertEquals("kanan atas ke kanan bawah", listOf(300f, 600f), at(90, 600f, 0f))
        assertEquals(listOf(600f, 300f), at(180, 0f, 0f))
        assertEquals("kiri atas ke kiri bawah", listOf(0f, 600f), at(270, 0f, 0f))
        assertEquals("ke kiri sama dengan tiga kali ke kanan", at(270, 5f, 9f), at(-90, 5f, 9f))
        assertArrayEquals(floatArrayOf(260f, 10f, 280f, 50f), QuarterTurn(90, w, h).box(10f, 20f, 50f, 40f), 0f)
        for (d in listOf(0, 90, 180, 270)) {
            val t = QuarterTurn(d, w, h)
            for ((x, y) in listOf(0 to 0, 599 to 0, 13 to 299, 257 to 101)) {
                // Pusat piksel, bukan sudutnya.
                val ox = t.x(x + .5f, y + .5f).toInt(); val oy = t.y(x + .5f, y + .5f).toInt()
                assertEquals("$d", x to y, t.fromX(ox, oy) to t.fromY(ox, oy))
            }
        }
    }

    @Test fun everyPixelMaskAndStrokeTurns() {
        val id = page()
        for (d in listOf(90, 180, 270)) {
            val new = store.turned(id, d)
            val t = QuarterTurn(d, w, h)
            val m = store.meta(new)
            assertEquals(t.outW to t.outH, m.width to m.height)
            val r = Random(d)
            repeat(400) {
                val x = r.nextInt(w); val y = r.nextInt(h)
                val ox = t.x(x + .5f, y + .5f).toInt(); val oy = t.y(x + .5f, y + .5f).toInt()
                assertEquals("$d ($x, $y)", pixel(id, x, y) ?: 0, pixel(new, ox, oy) ?: 0)
                assertEquals("topeng $d ($x, $y)", pixel(id, x, y, true) ?: -1, pixel(new, ox, oy, true) ?: -1)
            }
            val s = store.load(new).vectors.getValue("tinta").single()
            assertEquals(t.x(10f, 20f), s.points[0], 0f); assertEquals(t.y(10f, 20f), s.points[1], 0f)
            assertArrayEquals("tekanan, kemiringan, dan waktu tetap", floatArrayOf(.7f, .1f, 9f), s.points.copyOfRange(7, 10), 0f)
        }
        assertEquals("halaman asalnya tidak disentuh", w, store.meta(id).width)
    }

    @Test fun fourTurnsBringEverythingBack() {
        val id = page(3)
        store.appendStrokes(id, listOf(Stroke("tinta", BrushSettings("pen", "Pena", 4f), StampList(), floatArrayOf(10f, 20f, .5f, .1f, 0f, 110f, 25f, .7f, .1f, 9f), false)))
        PagePaper.note(store.dir(id), PagePaper.Used(PaperSpec(pattern = PaperPattern.LINED), YearMonth.of(2026, 12)))
        PdfText.save(store.dir(id), listOf(TextLine(listOf("Bab satu"), floatArrayOf(10f, 20f, 110f, 45f), floatArrayOf(10f, 60f, 110f))))
        var at = id
        repeat(4) { i ->
            at = store.turned(at, 90)
            assertEquals((i + 1) * 90 % 360, PagePaper.noted(store.dir(at)).single().turn)
            assertEquals("arah bacanya berlawanan", (3 - i) * 90, PdfText.load(store.dir(at)).single().turn)
        }
        val a = store.load(id); val b = store.load(at)
        assertEquals(a.meta.width to a.meta.height, b.meta.width to b.meta.height)
        fun tiles(d: com.drawpaint.app.engine.DocumentData) = d.tiles.associate { Triple(it.tx, it.ty, it.mask) to it.pixels!!.toList() }
        assertEquals("tile kosong tetap tidak ditulis", tiles(a), tiles(b))
        assertArrayEquals(a.vectors.getValue("tinta").single().points, b.vectors.getValue("tinta").single().points, .001f)
        assertArrayEquals(store.dir(id).resolve("strokes.bin").readBytes(), store.dir(at).resolve("strokes.bin").readBytes())
        assertArrayEquals(floatArrayOf(10f, 20f, 110f, 45f), PdfText.load(store.dir(at)).single().bounds, 0f)
    }

    @Test fun versionsTurnTooAndStillRestore() {
        val id = page(4)
        val before = pixel(id, 5, 7)
        val v = store.createVersion(id, "Awal")!!
        Thread.sleep(3)
        fill(id, 5)
        val new = store.turned(id, 90)
        assertEquals(listOf("Awal"), store.listVersions(new).map { it.label })
        store.restoreVersion(new, v)
        assertEquals(h to w, store.meta(new).let { it.width to it.height })
        assertEquals(before, pixel(new, h - 1 - 7, 5))
    }

    @Test fun aDamagedInkFileStopsTheTurnInsteadOfLosingTheWriting() {
        val id = page()
        File(store.dir(id), "layers/tinta").listFiles()!!.first { it.name.startsWith("vector") }.writeBytes(byteArrayOf(1, 2, 3))
        val n = store.root.listFiles()!!.size
        assertTrue(runCatching { store.turned(id, 90) }.isFailure)
        assertEquals("tidak ada salinan setengah jadi", n, store.root.listFiles()!!.size)
    }

    @Test fun aTurnedPdfPageIsUnknownToOlderVersions() {
        val dir = File(base, "p").apply { mkdirs() }
        PdfSource("kunci", 2, 600, 300, 1234L, 90).save(dir)
        val s = PdfSource.of(dir)!!
        assertEquals(1234L, s.paper); assertEquals(90, s.turn); assertEquals(300 to 600, s.turned.let { it.outW to it.outH })
        val raw = org.json.JSONObject(File(dir, PdfSource.MARK).readText())
        assertNotEquals(1234L, raw.getLong("crc")); assertEquals(600, raw.getInt("w"))
        PdfSource("kunci", 2, 600, 300, 1234L).save(dir)
        assertFalse(File(dir, PdfSource.MARK).readText().contains("turn"))
    }

    // ---------------------------------------------------------------- di dalam buku

    private fun folder(nb: Notebook) = books.tapesFile(nb.id).parentFile!!

    private fun book(): Notebook {
        val nb = books.createEmpty("Resep", PaperSpec())
        val pages = List(3) { page(it).also { p -> File(store.dir(p), ArtworkStore.PAGE_MARK).writeText(nb.id) } }
        val (a, b) = pages
        Tapes.save(books.tapesFile(nb.id), listOf(Tapes.create(a, floatArrayOf(10f, 20f, 50f, 40f), 1), Tapes.create(b, floatArrayOf(1f, 2f, 3f, 4f), 1)))
        Flashcards.save(books.cardsFile(nb.id), listOf(Flashcard("k1", CardSide(a, 10f, 20f, 50f, 40f), CardSide(b, 1f, 2f, 3f, 4f), 5L), Flashcard("k2", CardSide.written(a, "Tanya"), CardSide.written(a, "Jawab"), 5L)))
        Reminders.update(books.remindersFile(nb.id)) { listOf(Reminder("i1", "Beli gula", LocalDateTime.of(2027, 1, 2, 9, 0), a, 10f, 20f, 50f, 40f)) }
        File(folder(nb), "audio").apply { mkdirs() }.resolve("rek_1.marks").writeText("1500,$a,10.0,20.0,50.0,40.0\n2500,$b,1.0,2.0,3.0,4.0\n")
        return nb.copy(pages = pages, outline = listOf(OutlineEntry(a, "Kue"), OutlineEntry(b, "Sup")), bookmarks = listOf(a),
            links = listOf(PageLink("t1", a, 10f, 20f, 50f, 40f, b), PageLink("t2", b, 1f, 2f, 3f, 4f, a), PageLink("t3", b, 1f, 2f, 3f, 4f, pages[2]))).also(books::save).let { books.load(it.id) }
    }

    @Test fun everythingAttachedToThePageFollows() {
        val nb = book()
        val (a, b, c) = nb.pages
        val (now, moved) = books.turnPages(nb, listOf(a), 90)
        val new = moved.getValue(a)
        val box = floatArrayOf(260f, 10f, 280f, 50f)
        assertEquals(listOf(new, b, c), now.pages); assertEquals(now, books.load(nb.id).copy(updatedAt = now.updatedAt))
        assertFalse(store.exists(a))
        assertEquals(listOf(new to "Kue", b to "Sup"), now.outline.map { it.pageId to it.title }); assertEquals(listOf(new), now.bookmarks)
        assertEquals(listOf(new to b, b to new, b to c), now.links.map { it.pageId to it.target })
        assertArrayEquals(box, now.links[0].box(), 0f); assertArrayEquals(floatArrayOf(1f, 2f, 3f, 4f), now.links[1].box(), 0f)
        assertEquals("yang tidak terkait tetap sama", nb.links[2], now.links[2])
        assertTrue(now.outlineUpdatedAt > nb.outlineUpdatedAt)

        val tapes = Tapes.load(books.tapesFile(nb.id))
        assertEquals(listOf(new, b), tapes.map { it.pageId }); assertArrayEquals(box, tapes[0].let { floatArrayOf(it.l, it.t, it.r, it.b) }, 0f)
        val cards = Flashcards.load(books.cardsFile(nb.id))
        assertArrayEquals(box, cards.first { it.back.pageId == b }.front.let { floatArrayOf(it.l, it.t, it.r, it.b) }, 0f)
        cards.first { it.front.text == "Tanya" }.let { assertEquals(new, it.front.pageId); assertEquals("kartu ketikan tidak punya kotak", 0f, it.front.r, 0f) }
        Reminders.load(books.remindersFile(nb.id)).single().let { assertEquals("i1", it.id); assertEquals(new, it.pageId); assertArrayEquals(box, it.box(), 0f) }
        assertEquals("1500,$new,260.0,10.0,280.0,50.0\n2500,$b,1.0,2.0,3.0,4.0\n", File(folder(nb), "audio/rek_1.marks").readText())
    }

    @Test fun turningTwiceBeforeSendingIsToldOnce() {
        val nb = book()
        val a = nb.pages[0]
        assertNull(PageTurn.noted(store, a))
        val (one, m1) = books.turnPages(nb, listOf(a), 90)
        val (_, m2) = books.turnPages(one, m1.values.toList(), 90)
        val n = PageTurn.noted(store, m2.values.single())!!
        assertEquals(a, n.from); assertEquals(180, n.degrees); assertEquals(w to h, n.w to n.h)
        PageTurn.told(store, m2.values.single())
        assertNull(PageTurn.noted(store, m2.values.single()))
        assertNull("salinan halaman bukan pengganti", PageTurn.noted(store, store.duplicate(m2.values.single())))
    }

    @Test fun allDevicesGiveTheSameNewIds() {
        val quarter = QuarterTurn(90, w, h); val half = QuarterTurn(180, w, h)
        assertEquals(PageTurn.next("x", half), PageTurn.next(PageTurn.next("x", quarter), quarter))
        assertNotEquals("x", PageTurn.next("x", quarter))
    }

    @Test fun aFailedTurnLeavesTheBookAlone() {
        val nb = book()
        File(store.dir(nb.pages[1]), "layers/tinta").listFiles()!!.first { it.name.startsWith("vector") }.writeBytes(byteArrayOf(1, 2, 3))
        val n = store.root.listFiles()!!.size
        assertTrue(runCatching { books.turnPages(nb, nb.pages, 90) }.isFailure)
        assertEquals(nb, books.load(nb.id)); assertEquals(n, store.root.listFiles()!!.size)
        assertEquals(nb.pages[0], Tapes.load(books.tapesFile(nb.id))[0].pageId)
    }
}
