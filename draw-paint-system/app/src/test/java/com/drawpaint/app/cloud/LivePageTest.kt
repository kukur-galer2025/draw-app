package com.drawpaint.app.cloud

import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.VectorFile
import com.drawpaint.app.data.cloud.CloudLink
import com.drawpaint.app.data.cloud.CloudRole
import com.drawpaint.app.data.cloud.InkFold
import com.drawpaint.app.data.cloud.InkOps
import com.drawpaint.app.data.cloud.PageMerge
import com.drawpaint.app.data.cloud.PagePlan
import com.drawpaint.app.data.cloud.PendingOps
import com.drawpaint.app.data.cloud.StrokeCodec
import com.drawpaint.app.data.cloud.WaitingInk
import com.drawpaint.app.engine.BrushPresets
import com.drawpaint.app.engine.InkChange
import com.drawpaint.app.engine.Stroke
import com.drawpaint.app.engine.TILE
import com.drawpaint.app.engine.VectorStroke
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.DeflaterOutputStream

/** Isi halaman dan goresan satu per satu yang datang lewat jalan berbeda harus berakhir sama. */
class LivePageTest {
    private lateinit var base: File
    private lateinit var store: ArtworkStore

    @Before fun setUp() {
        base = File(System.getProperty("java.io.tmpdir"), "hidup_${System.nanoTime()}")
        store = ArtworkStore(File(base, "artworks").apply { mkdirs() })
    }
    @After fun tearDown() { base.deleteRecursively() }

    private class L(val id: String, val name: String, val type: String, val extra: String = "")

    private val ink = L("ink", "Tinta", "VECTOR")
    private val high = L("high", "Stabilo", "VECTOR")
    private val paper = L("paper", "Kertas", "RASTER")
    private val paint = L("paint", "Lukisan", "RASTER")
    private val things = L("objek", "Objek", "OBJECT")

    private fun stroke(seed: Long, x: Float = seed * 10f, n: Int = 3) =
        VectorStroke(BrushPresets.notePen, FloatArray(n * Stroke.POINT_STRIDE) { i -> when (i % 5) { 0 -> x + i / 5 * 7.033f; 1 -> 50.017f; 2 -> 0.4567f; else -> i.toFloat() } }, seed)

    private fun page(layers: List<L>, vectors: Map<String, List<VectorStroke>> = emptyMap(), tiles: Map<String, ByteArray> = emptyMap(), background: Int = -1, w: Int = TILE, h: Int = TILE): Map<String, ByteArray> {
        val meta = JSONObject().put("name", "h").put("width", w).put("height", h).put("background", background)
            .put("layers", JSONArray().apply { layers.forEach { put(JSONObject("""{"id":"${it.id}","name":"${it.name}","type":"${it.type}"${it.extra}}""")) } })
        return mapOf(PageMerge.META to meta.toString().toByteArray()) +
            vectors.map { (id, list) -> "layers/$id/vector.bin" to VectorFile.file(list.map(VectorFile::item)) } + tiles.map { (k, v) -> "layers/$k.bin" to deflate(v) }
    }

    private fun deflate(px: ByteArray) = ByteArrayOutputStream().also { DeflaterOutputStream(it).use { d -> d.write(px) } }.toByteArray()
    private fun tile(v: Int) = ByteArray(TILE * TILE * 4) { v.toByte() }

    private fun add(s: VectorStroke, layer: L = ink, seq: Long = 1) = JSONObject().put("seq", seq).put("type", InkOps.ADD)
        .put("payload", JSONObject(StrokeCodec.encode(layer.id, layer.name, s.brush, s.points, s.erase, s.seed).toString()))
    private fun remove(s: VectorStroke, layer: L = ink, seq: Long = 1) = JSONObject().put("seq", seq).put("type", InkOps.REMOVE)
        .put("payload", JSONObject(StrokeCodec.encodeRemoval(layer.id, layer.name, listOf(s)).toString()))
    private fun seeds(page: Map<String, ByteArray>, layer: String = "ink") = VectorFile.items(page["layers/$layer/vector.bin"])?.map { it.id.seed }

    // ------------------------------------------------------------------ melipat goresan

    @Test fun strokesAreFoldedIntoTheContentOnce() {
        val p = page(listOf(high, ink), mapOf("ink" to listOf(stroke(1))))
        val r = InkFold.fold(p, listOf(add(stroke(1)), add(stroke(2)), add(stroke(2)), add(stroke(3), high)))
        assertEquals(listOf(1L, 2L), seeds(r.page))
        assertEquals(listOf(3L), seeds(r.page, "high"))
        assertFalse(r.painted)
    }

    /** Server mengubah teks kosong menjadi null; di Android itu dulu terbaca sebagai ujung kuas bernama "null". */
    @Test fun emptyTextComesBackFromTheServerAsNothing() {
        val s = stroke(1)
        for (tip in listOf(JSONObject.NULL, "null", "")) {
            val op = add(s).also { it.getJSONObject("payload").getJSONObject("b").put("tipId", tip) }
            val got = StrokeCodec.decode(op.getJSONObject("payload"))!!
            assertNull(got.brush.tipId)
            assertTrue(VectorFile.same(s, VectorStroke(got.brush, got.full(), got.seed)))
        }
    }

    @Test fun removalsFindRoundedStrokesAndLayersByName() {
        val p = page(listOf(high, ink), mapOf("ink" to listOf(stroke(1), stroke(2), stroke(3))))
        val theirInk = L("lain", "Tinta", "VECTOR") // id layernya berbeda di perangkat pengirim
        assertEquals(listOf(1L, 3L), seeds(InkFold.fold(p, listOf(remove(stroke(2), theirInk))).page))
        // Penghapus versi lama: goresan yang dilewatinya hilang.
        val sweep = VectorStroke(BrushPresets.notePen.copy(size = 6f), floatArrayOf(30f, 40f, 1f, 0f, 0f, 30f, 60f, 1f, 0f, 0f), 9, erase = true)
        assertEquals(listOf(1L, 2L), seeds(InkFold.fold(page(listOf(ink), mapOf("ink" to listOf(stroke(1, 0f), stroke(2, 100f), stroke(3, 25f)))), listOf(add(sweep))).page))
    }

    @Test fun paintedLayersAreLeftToTheCanvas() {
        val p = page(listOf(paint, ink))
        val r = InkFold.fold(p, listOf(add(stroke(1), paint), add(stroke(2))))
        assertTrue(r.painted)
        assertEquals(listOf(2L), seeds(r.page))
        assertFalse(InkFold.fold(p, listOf(add(stroke(1), L("x", "Tak dikenal", "VECTOR")))).painted)
    }

    // ------------------------------------------------------------------ rencana tambalan

    private fun plan(b: Map<String, ByteArray>, t: Map<String, ByteArray>) = PagePlan.of(b, t)

    @Test fun onlyWhatTheyChangedIsInThePlan() {
        val b = page(listOf(paper, high, ink), mapOf("ink" to listOf(stroke(1), stroke(2)), "high" to listOf(stroke(5))), mapOf("paper/0_0" to tile(3)))
        assertEquals(0, plan(b, b)!!.layers.size)
        val t = page(listOf(paper, high, ink), mapOf("ink" to listOf(stroke(1), stroke(3)), "high" to listOf(stroke(5))), mapOf("paper/0_0" to tile(3)))
        val p = plan(b, t)!!.layers.single()
        assertEquals("ink", p.meta.id); assertNull(p.below); assertTrue(p.tiles.isEmpty())
        // Yang kita tulis sendiri tetap ada.
        val mine = listOf(stroke(1), stroke(2), stroke(9))
        assertEquals(listOf(1L, 9L, 3L), p.ink!!.on(mine).list.map { it.seed })
    }

    @Test fun theirUndoOfAStrokeWeReceivedRemovesItHereToo() {
        val before = page(listOf(ink), mapOf("ink" to listOf(stroke(1))))
        // Goresan 2 datang satu per satu, lalu mereka mengurungkannya; isi halaman mereka tidak memuatnya lagi.
        val advanced = InkFold.fold(before, listOf(add(stroke(2)))).page
        val p = plan(advanced, before)!!.layers.single()
        assertEquals(listOf(1L, 7L), p.ink!!.on(listOf(stroke(1), stroke(2), stroke(7))).list.map { it.seed })
    }

    @Test fun aNewLayerComesWithItsPlaceAndContent() {
        val b = page(listOf(paper, ink))
        val t = page(listOf(paper, things, paint, ink), tiles = mapOf("paint/0_0" to tile(200)))
        val p = plan(b, t)!!.layers
        assertEquals(listOf("objek", "paint"), p.map { it.meta.id })
        assertEquals(listOf("paper"), p[0].below)
        assertEquals(listOf("objek", "paper"), p[1].below)
        val (old, new) = p[1].tiles.single().read()
        assertNull(old); assertArrayEquals(tile(200), new)
    }

    @Test fun whatCannotBePatchedIsReloaded() {
        val b = page(listOf(paper, ink))
        assertNull("ukuran", plan(b, page(listOf(paper, ink), w = TILE * 2)))
        assertNull("kertas", plan(b, page(listOf(paper, ink), background = 0xFF000000.toInt())))
        assertNull("layer hilang", plan(b, page(listOf(ink))))
        assertNull("urutan", plan(b, page(listOf(ink, paper))))
        assertNull("sifat layer", plan(b, page(listOf(paper, L("ink", "Tinta", "VECTOR", ""","visible":false""")))))
        assertNull("isi rusak", plan(b, b + ("layers/ink/vector.bin" to byteArrayOf(1, 2, 3))))
        assertNull("masker", plan(b, page(listOf(paper, ink), tiles = mapOf("paper/mask/0_0" to tile(9)))))
        assertNotNull("tile layer tulisan digambar dari goresannya", plan(b, page(listOf(paper, ink), tiles = mapOf("ink/0_0" to tile(9))))?.takeIf { it.layers.isEmpty() })
    }

    // ------------------------------------------------------------------ catatan goresan

    private fun newPage() = store.create("h", 100, 100)

    @Test fun waitingStrokesAreKeptUntilThePageIsSaved() {
        val id = newPage()
        assertFalse(PendingOps.has(store, id))
        PendingOps.append(store, id, listOf(add(stroke(1), seq = 4), add(stroke(2), seq = 5)))
        PendingOps.append(store, id, listOf(add(stroke(2), seq = 5), add(stroke(3), seq = 6)))
        assertEquals("yang datang dua kali hanya sekali", listOf(4L, 5L, 6L), PendingOps.read(store, id).map { it.getLong("seq") })
        PendingOps.dropUpTo(store, id, PendingOps.Drawn(5, -1))
        assertEquals(listOf(6L), PendingOps.read(store, id).map { it.getLong("seq") })
        PendingOps.dropUpTo(store, id, PendingOps.Drawn(5, -1))
        assertTrue(PendingOps.has(store, id))
        PendingOps.dropUpTo(store, id, PendingOps.Drawn(6, -1))
        assertFalse(PendingOps.has(store, id))
    }

    @Test fun aLineCutShortDoesNotSpoilTheNextOnes() {
        val id = newPage()
        PendingOps.append(store, id, listOf(add(stroke(1), seq = 1)))
        File(store.dir(id), "remote_ops.jsonl").appendText("""{"seq":2,"type":"stro""")
        PendingOps.append(store, id, listOf(add(stroke(3), seq = 3)))
        assertEquals(listOf(1L, 3L), PendingOps.read(store, id).map { it.getLong("seq") })
        PendingOps.append(store, "sudah-dihapus", listOf(add(stroke(1))))
        assertFalse(store.dir("sudah-dihapus").exists())
    }

    /** Sudah terkirim tetapi aplikasinya mati sebelum halamannya disimpan: tetap ada saat halamannya dibuka lagi. */
    @Test fun ourOwnStrokesWaitForTheirOwnSave() {
        val id = newPage()
        fun mine(seed: Long, order: Long) = PendingOps.own(add(stroke(seed), seq = 0), order)
        PendingOps.append(store, id, listOf(mine(1, 11), add(stroke(2), seq = 5), mine(3, 12)))
        PendingOps.dropUpTo(store, id, PendingOps.Drawn(9, -1))
        assertEquals("op server ikut simpanan, goresan sendiri belum", listOf(11L, 12L), PendingOps.read(store, id).map { PendingOps.ownOrder(it) })
        PendingOps.dropUpTo(store, id, PendingOps.Drawn(9, 11))
        assertEquals(listOf(12L), PendingOps.read(store, id).map { PendingOps.ownOrder(it) })
        PendingOps.dropUpTo(store, id, PendingOps.Drawn(-1, 12))
        assertFalse(PendingOps.has(store, id))
    }

    private fun written(vararg layers: L): String {
        val id = newPage()
        page(layers.toList(), mapOf("ink" to listOf(stroke(1)))).forEach { (k, v) -> File(store.dir(id), k).apply { parentFile!!.mkdirs(); writeBytes(v) } }
        return id
    }

    @Test fun waitingStrokesGoIntoAPageThatIsNotOpen() {
        val id = written(high, ink)
        PendingOps.append(store, id, listOf(add(stroke(2)), add(stroke(3), seq = 2), remove(stroke(1), seq = 3)))
        assertTrue(WaitingInk.settle(store, id))
        assertFalse(PendingOps.has(store, id))
        assertEquals(listOf(2L, 3L), store.vectors(id, "ink").map { it.seed })
        assertEquals(listOf("high", "ink"), store.meta(id).layers.map { it.id })
        assertTrue("tidak ada yang menunggu", WaitingInk.settle(store, id))
    }

    @Test fun strokesForPixelLayersKeepWaitingForTheCanvas() {
        val id = written(paint, ink)
        PendingOps.append(store, id, listOf(add(stroke(2)), add(stroke(3), paint, seq = 2)))
        assertFalse(WaitingInk.settle(store, id))
        assertEquals(2, PendingOps.read(store, id).size)
        assertEquals(listOf(1L), store.vectors(id, "ink").map { it.seed })
    }

    @Test fun strokesThatArriveWhileOthersAreStoredAreKept() {
        val id = newPage()
        PendingOps.append(store, id, listOf(add(stroke(1), seq = 1), add(stroke(2), seq = 2)))
        val read = PendingOps.read(store, id).size
        PendingOps.append(store, id, listOf(add(stroke(3), seq = 3)))
        PendingOps.done(store, id, read)
        assertEquals(listOf(3L), PendingOps.read(store, id).map { it.getLong("seq") })
    }

    @Test fun theLinkRemembersHowFarEachPageGoes() {
        val link = CloudLink("remote", CloudRole.EDITOR).also { it.sending("h", "aset"); it.based("h", "aset", 41) }
        val back = CloudLink.fromJson(JSONObject(link.toJson().toString()))
        assertEquals("aset", back.bases["h"]); assertEquals(41L, back.baseSeqs["h"])
        assertFalse(back.isOurs("h", "aset"))
        // Sambungan dari versi lama.
        assertTrue(CloudLink.fromJson(JSONObject(link.toJson().toString()).apply { remove("baseSeqs") }).baseSeqs.isEmpty())
    }

    // ------------------------------------------------------------------ mengurungkan tulisan

    @Test fun undoneWritingTravelsAsRemovalAndAddition() {
        val s = stroke(1); val back = stroke(2)
        val ops = InkOps.encode(InkChange("ink", "Tinta", listOf(s), listOf(back)))
        assertEquals(listOf(InkOps.REMOVE, InkOps.ADD), ops.map { it.first })
        val p = page(listOf(ink), mapOf("ink" to listOf(s)))
        val r = InkFold.fold(p, ops.map { (t, o) -> JSONObject().put("type", t).put("payload", JSONObject(o.toString())) })
        assertEquals(listOf(2L), seeds(r.page))
    }
}
