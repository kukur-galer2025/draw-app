package com.drawpaint.app.notes

import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.ImportedLayer
import com.drawpaint.app.data.LayeredDoc
import com.drawpaint.app.data.LayeredExport
import com.drawpaint.app.data.LayeredImport
import com.drawpaint.app.data.LayerSource
import com.drawpaint.app.data.Psd
import com.drawpaint.app.engine.BlendMode
import com.drawpaint.app.engine.LayerGroup
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.util.zip.DeflaterOutputStream
import kotlin.random.Random

/** Berkas PSD: tulis dan baca kembali, satu layer per satu layer. */
class LayeredFileTest {
    private lateinit var base: File
    private lateinit var store: ArtworkStore

    @Before fun setUp() {
        base = File.createTempFile("berlapis", "").also { it.delete(); it.mkdirs() }
        store = ArtworkStore(File(base, "artworks").apply { mkdirs() })
    }

    @After fun tearDown() { base.deleteRecursively() }

    /** Kotak ([x0], [y0]) sampai ([x1], [y1]) berisi warna acak dengan kepekatan beragam, premultiplied. */
    private fun picture(w: Int, h: Int, x0: Int, y0: Int, x1: Int, y1: Int, seed: Int): ByteArray {
        val px = ByteArray(w * h * 4); val r = Random(seed)
        for (y in y0 until y1) for (x in x0 until x1) {
            val a = if (r.nextBoolean()) 255 else r.nextInt(1, 255)
            for (c in 0..2) px[(y * w + x) * 4 + c] = r.nextInt(0, a + 1).toByte()
            px[(y * w + x) * 4 + 3] = a.toByte()
        }
        return px
    }

    private fun write(doc: LayeredDoc): File = File(base, "gambar.psd").also { f -> f.outputStream().use { Psd.write(doc, it, File(base, "sementara")) } }

    private class Read(val width: Int, val height: Int, val layers: List<ImportedLayer>, val groups: List<LayerGroup>)

    private fun read(bytes: ByteArray): Read {
        var size = 0 to 0; val layers = ArrayList<ImportedLayer>()
        val groups = Psd.read(bytes.inputStream()) { w, h -> size = w to h; { l -> layers.add(l) } }
        return Read(size.first, size.second, layers, groups)
    }

    @Test fun aPsdKeepsEveryLayerWithItsPixelsAndSettings() {
        val w = 300; val h = 270
        val below = picture(w, h, 0, 0, w, h, 1); val mid = picture(w, h, 40, 30, 90, 200, 2); val top = picture(w, h, 299, 269, 300, 270, 3)
        val doc = LayeredDoc(w, h, listOf(
            LayerSource("Dasar") { below.copyOf() },
            LayerSource("Bayangan – gelap", opacity = 0.4f, visible = false, blend = BlendMode.MULTIPLY, clip = true, group = "g") { mid.copyOf() },
            LayerSource("Kosong", group = "g") { ByteArray(w * h * 4) },
            LayerSource("Titik di pojok") { top.copyOf() },
        ), listOf(LayerGroup("g", "Orang", visible = true, opacity = 0.5f, collapsed = true)), merged = null)
        val got = read(write(doc).readBytes())

        assertEquals(w to h, got.width to got.height)
        assertEquals(listOf("Dasar", "Bayangan – gelap", "Kosong", "Titik di pojok"), got.layers.map { it.name })
        assertArrayEquals("setengah tembus pun kembali persis", below, got.layers[0].rgba)
        assertArrayEquals(mid, got.layers[1].rgba)
        assertTrue(got.layers[2].rgba.all { it.toInt() == 0 })
        assertArrayEquals(top, got.layers[3].rgba)
        val m = got.layers[1]
        assertEquals(0.4f, m.opacity, 0.003f)
        assertEquals(listOf(false, BlendMode.MULTIPLY, true), listOf(m.visible, m.blend, m.clip))
        val g = got.groups.single()
        assertEquals(listOf("Orang", true, true), listOf(g.name, g.visible, g.collapsed))
        assertEquals(listOf(null, g.id, g.id, null), got.layers.map { it.group })
    }

    @Test fun onlyOneLayerIsHeldWhileWriting() {
        val asked = ArrayList<Int>()
        val doc = LayeredDoc(64, 64, List(5) { i -> LayerSource("Layer $i") { asked.add(i); picture(64, 64, 0, 0, 64, 64, i) } }, emptyList(), null)
        assertTrue("belum ada yang dibaca sebelum ditulis", asked.isEmpty())
        write(doc)
        assertEquals("tiap layer diminta sekali, berurutan", listOf(0, 1, 2, 3, 4), asked)
    }

    @Test fun aSketchGoesOutAndComesBackTheSame() {
        val w = 520; val h = 300
        val a = picture(w, h, 0, 0, w, h, 7); val b = picture(w, h, 250, 100, 270, 290, 8)
        val id = store.createFromLayers("Sketsa", w, h, listOf(ImportedLayer("Bawah", a), ImportedLayer("Atas", b, opacity = 0.6f)))
        val steps = ArrayList<Pair<Int, Int>>()
        val file = write(LayeredExport.fromStore(store, id, null) { i, n -> steps.add(i to n) })
        assertEquals(listOf(0 to 2, 1 to 2), steps)

        val (copy, n) = LayeredImport.sketch(store, file, "Salinan", 4096)
        assertEquals(2, n)
        val meta = store.meta(copy)
        assertEquals(listOf("Salinan", w, h), listOf(meta.name, meta.width, meta.height))
        assertEquals(listOf("Bawah", "Atas"), meta.layers.map { it.name })
        assertArrayEquals(a, store.layerPixels(copy, meta.layers[0].id))
        assertArrayEquals(b, store.layerPixels(copy, meta.layers[1].id))
    }

    @Test fun aRefusedOrBrokenFileLeavesNoSketchBehind() {
        val whole = write(LayeredDoc(600, 40, listOf(LayerSource("A") { picture(600, 40, 0, 0, 600, 40, 4) }, LayerSource("B") { picture(600, 40, 0, 0, 600, 40, 5) }), emptyList(), null)).readBytes()
        val file = File(base, "rusak.psd")
        file.writeBytes(whole)
        assertThrows(IllegalArgumentException::class.java) { LayeredImport.sketch(store, file, "Terlalu besar", 512) }
        file.writeBytes(whole.copyOf(whole.size / 2))
        assertThrows(Exception::class.java) { LayeredImport.sketch(store, file, "Terpotong", 4096) }
        file.writeBytes("bukan gambar".toByteArray())
        assertThrows(IllegalArgumentException::class.java) { LayeredImport.sketch(store, file, "Teks", 4096) }
        assertTrue(store.list().isEmpty())
        assertFalse("berkas setengah jadi ikut dibuang", File(base, "artworks").walk().any { it.isFile })
    }

    /** PSD satu layer 3 x 2 yang mulai di (-1, 1) pada dokumen 4 x 3, dengan tiap channel dikemas berbeda. */
    @Test fun layersFromOtherAppsAreReadWhateverTheirPacking() {
        fun deflated(b: ByteArray) = ByteArrayOutputStream().also { o -> DeflaterOutputStream(o).use { it.write(b) } }.toByteArray()
        fun channel(how: Int, data: ByteArray) = ByteArrayOutputStream().also { DataOutputStream(it).run { writeShort(how); write(data) } }.toByteArray()
        val red = byteArrayOf(10, 20, 30, 40, 50, 60)
        val chans = listOf(
            0 to channel(0, red),
            1 to channel(2, deflated(red)),
            // Selisih dengan piksel di kirinya.
            2 to channel(3, deflated(byteArrayOf(10, 10, 10, 40, 10, 10))),
        )
        val out = ByteArrayOutputStream(); val o = DataOutputStream(out)
        o.writeBytes("8BPS"); o.writeShort(1); o.write(ByteArray(6)); o.writeShort(3); o.writeInt(3); o.writeInt(4); o.writeShort(8); o.writeShort(3)
        o.writeInt(0); o.writeInt(0)
        val info = ByteArrayOutputStream(); val i = DataOutputStream(info)
        i.writeShort(-1) // negatif: jumlah layernya tetap satu
        i.writeInt(1); i.writeInt(-1); i.writeInt(3); i.writeInt(2)
        i.writeShort(3); chans.forEach { (id, data) -> i.writeShort(id); i.writeInt(data.size) }
        i.writeBytes("8BIMnorm"); i.write(byteArrayOf(-1, 0, 0, 0))
        i.writeInt(12); i.writeInt(0); i.writeInt(0); i.writeByte(1); i.writeBytes("x"); i.write(ByteArray(2))
        chans.forEach { (_, data) -> i.write(data) }
        o.writeInt(info.size() + 8); o.writeInt(info.size()); info.writeTo(o); o.writeInt(0)

        val l = read(out.toByteArray()).layers.single()
        fun at(x: Int, y: Int) = List(4) { l.rgba[(y * 4 + x) * 4 + it].toInt() and 0xFF }
        assertEquals("x", l.name)
        assertEquals("kolom pertamanya di luar kertas", listOf(20, 20, 20, 255), at(0, 1))
        assertEquals(listOf(30, 30, 30, 255), at(1, 1))
        assertEquals(listOf(50, 50, 50, 255), at(0, 2))
        assertEquals(listOf(60, 60, 60, 255), at(1, 2))
        assertEquals("di luar layer tetap kosong", listOf(0, 0, 0, 0), at(2, 1))
        assertEquals(listOf(0, 0, 0, 0), at(0, 0))
    }
}
