package com.drawpaint.app.notes

import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.ObjectCodec
import com.drawpaint.app.data.Elements
import com.drawpaint.app.data.VectorFile
import com.drawpaint.app.data.cloud.PageArchive
import com.drawpaint.app.data.cloud.PageMerge
import com.drawpaint.app.engine.BrushPresets
import com.drawpaint.app.engine.CharStyle
import com.drawpaint.app.engine.Crop
import com.drawpaint.app.engine.FrameMath
import com.drawpaint.app.engine.InkClip
import com.drawpaint.app.engine.LayerMeta
import com.drawpaint.app.engine.LayerType
import com.drawpaint.app.engine.ListKind
import com.drawpaint.app.engine.ObjectLayer
import com.drawpaint.app.engine.ObjectMath
import com.drawpaint.app.engine.PageObject
import com.drawpaint.app.engine.Para
import com.drawpaint.app.engine.Pictures
import com.drawpaint.app.engine.RichText
import com.drawpaint.app.engine.SaveData
import com.drawpaint.app.engine.ShapeKind
import com.drawpaint.app.engine.ShapeSpec
import com.drawpaint.app.engine.TextRun
import com.drawpaint.app.engine.TextSide
import com.drawpaint.app.engine.TextSpec
import com.drawpaint.app.engine.VectorStroke
import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PageObjectTest {
    @get:Rule val temp = TemporaryFolder()
    private val photo = PageObject(400f, 300f, image = "abc", crop = Crop(0.1f, 0.2f, 0.9f, 1f), opacity = 0.5f, locked = true)
    private val note = TextSpec(
        RichText("Judul\nisi", listOf(TextRun(5, CharStyle(bold = true, color = 0xFFFF0000.toInt(), size = 60f)), TextRun(4, CharStyle(font = "google:inter"))),
            listOf(Para(TextSide.CENTER), Para(list = ListKind.NUMBER, level = 2))),
        size = 33f, color = 0xFF112233.toInt(), font = "system:serif", wrap = 412f, room = 900f, spacing = 1.4f, fill = 0xFFFFEE88.toInt(), pad = 12f,
    )

    private fun thing(o: PageObject, quad: FloatArray, seed: Long = 5) = VectorStroke(ObjectCodec.holder, ObjectMath.points(quad), seed, obj = o)

    @Test fun jsonKeepsEverything() {
        for (o in listOf(photo, PageObject(500f, 90f, text = note), PageObject(10f, 10f, text = note.copy(body = RichText.plain("x"), room = 0f)))) {
            val back = ObjectCodec.obj(JSONObject(ObjectCodec.line(thing(o, ObjectMath.upright(0f, 0f, o.width, o.height)))))
            assertEquals(o, back)
        }
        assertNull(ObjectCodec.obj(ObjectCodec.head(VectorStroke(BrushPresets.notePen, FloatArray(5), 1))))
    }

    @Test fun damagedTextStillShowsItsLetters() {
        val o = JSONObject(ObjectCodec.toJson(PageObject(500f, 90f, text = note)).toString())
        o.getJSONObject("t").put("r", org.json.JSONArray("[[3,{}]]")).put("p", org.json.JSONArray("[]"))
        val t = ObjectCodec.fromJson(o).text!!
        assertEquals("Judul\nisi", t.body.text)
        assertEquals(9, t.body.runs.sumOf { it.length })
        assertEquals(2, t.body.paras.size)
    }

    @Test fun oversizedStylesGiveWayToTheText() {
        // Gaya berganti di setiap huruf: tidak muat di satu catatan, tulisannya tetap utuh.
        val text = "é".repeat(RichText.MAX_LENGTH)
        val wild = RichText(text, List(text.length) { TextRun(1, CharStyle(bold = it % 2 == 0, color = it)) }, listOf(Para()))
        val line = ObjectCodec.line(thing(PageObject(500f, 900f, text = note.copy(body = wild)), ObjectMath.upright(0f, 0f, 500f, 900f)))
        assertTrue(line.toByteArray().size <= 65_535)
        assertEquals(text, ObjectCodec.obj(JSONObject(line))!!.text!!.body.text)
    }

    @Test fun croppingLeavesTheVisiblePartInPlace() {
        // Benda diputar 90°: sumbu mendatarnya ke bawah.
        val quad = floatArrayOf(100f, 0f, 100f, 200f, 0f, 200f, 0f, 0f)
        val (o, q) = ObjectMath.cropped(PageObject(200f, 100f, image = "a"), quad, Crop(0.25f, 0f, 0.75f, 0.5f))
        assertEquals(100f, o.width, 0.01f); assertEquals(50f, o.height, 0.01f)
        assertArrayEquals(floatArrayOf(100f, 50f, 100f, 150f, 50f, 150f, 50f, 50f), q, 0.01f)
        // Ditampilkan utuh lagi: persis seperti semula.
        val (full, back) = ObjectMath.cropped(o, q, Crop.WHOLE)
        assertEquals(200f, full.width, 0.01f)
        assertArrayEquals(quad, back, 0.02f)
    }

    @Test fun replacedPhotoFitsTheOldPlaceUndistorted() {
        val q = ObjectMath.swapped(ObjectMath.upright(0f, 0f, 200f, 100f), 300f, 300f)
        assertArrayEquals(floatArrayOf(50f, 0f, 150f, 0f, 150f, 100f, 50f, 100f), q, 0.01f)
        // Yang tercermin tetap tercermin.
        val m = ObjectMath.swapped(floatArrayOf(200f, 0f, 0f, 0f, 0f, 100f, 200f, 100f), 200f, 100f)
        assertArrayEquals(floatArrayOf(200f, 0f, 0f, 0f, 0f, 100f, 200f, 100f), m, 0.01f)
    }

    @Test fun severalPhotosGetTheirOwnPlaces() {
        for (n in 1..12) {
            val quads = ObjectMath.arrange(List(n) { if (it % 2 == 0) floatArrayOf(1600f, 1200f) else floatArrayOf(900f, 1600f) }, null, floatArrayOf(827f, 2300f), 1654f, 2339f)
            val boxes = quads.map(FrameMath::boundsOf)
            boxes.forEach { b -> assertTrue(b[0] >= 0f && b[1] >= 0f && b[2] <= 1654f && b[3] <= 2339f) }
            for (i in boxes.indices) for (j in 0 until i) {
                val a = boxes[i]; val b = boxes[j]
                assertTrue("$n: $i menimpa $j", a[2] <= b[0] + 0.5f || b[2] <= a[0] + 0.5f || a[3] <= b[1] + 0.5f || b[3] <= a[1] + 0.5f)
            }
        }
        assertArrayEquals(ObjectMath.upright(40f, 60f, 100f, 50f), ObjectMath.arrange(listOf(floatArrayOf(100f, 50f)), floatArrayOf(40f, 60f), floatArrayOf(0f, 0f), 1000f, 1000f)[0], 0.01f)
    }

    @Test fun manyPhotosFitOnAnyScreenAndStayAsBigAsPossible() {
        for ((w, h) in listOf(1654f to 2339f, 2339f to 1654f, 3000f to 1000f)) for (n in 2..30) {
            val boxes = ObjectMath.arrange(List(n) { floatArrayOf(1600f, 1200f) }, null, floatArrayOf(w / 2, h / 2), w, h).map(FrameMath::boundsOf)
            boxes.forEach { b -> assertTrue("$n di $w x $h", b[0] >= -0.5f && b[1] >= -0.5f && b[2] <= w + 0.5f && b[3] <= h + 0.5f) }
            for (i in boxes.indices) for (j in 0 until i) {
                val a = boxes[i]; val b = boxes[j]
                assertTrue("$n: $i menimpa $j", a[2] <= b[0] + 0.5f || b[2] <= a[0] + 0.5f || a[3] <= b[1] + 0.5f || b[3] <= a[1] + 0.5f)
            }
        }
        // Layar mendatar: 30 foto dalam 4 kolom hanya setinggi 100 px lebih.
        val wide = ObjectMath.arrange(List(30) { floatArrayOf(1600f, 1200f) }, null, floatArrayOf(1170f, 827f), 2339f, 1654f).map(FrameMath::boundsOf)
        assertTrue(wide[0][3] - wide[0][1] > 180f)
    }

    @Test fun photosWithoutTapOrderGoFromOldestToNewest() {
        assertEquals(listOf("a", "b", "c", "x", "y"), com.drawpaint.app.data.PickPhotos.byAge(listOf("c" to 30L, "x" to null, "a" to 10L, "y" to null, "b" to 20L)))
    }

    @Test fun pointsMapBetweenPageAndObject() {
        val quad = floatArrayOf(100f, 0f, 100f, 200f, 0f, 200f, 0f, 0f)
        assertArrayEquals(floatArrayOf(50f, 25f), ObjectMath.inside(quad, 100f, 50f, 50f, 100f)!!, 0.01f)
        assertNull(ObjectMath.inside(FloatArray(8), 10f, 10f, 0f, 0f))
        assertTrue(ObjectMath.hit(quad, 50f, 100f, 0f))
        assertTrue(ObjectMath.hit(quad, 105f, 100f, 6f))
        assertTrue(!ObjectMath.hit(quad, 120f, 100f, 6f))
        assertEquals(0.5f, ObjectMath.share(quad) { _, y -> y < 100f }, 0.01f)
    }

    @Test fun objectMovedOnBothDevicesStaysOne() {
        fun at(x: Float, seed: Long = 5) = VectorFile.item(thing(photo, ObjectMath.upright(x, 0f, 40f, 30f), seed))
        fun seeds(f: ByteArray?) = VectorFile.items(f)!!.map { it.id.seed }
        val base = VectorFile.file(listOf(at(0f), at(0f, 6)))
        val mine = VectorFile.file(listOf(at(10f), at(0f, 6)))
        val theirs = VectorFile.file(listOf(at(20f), at(0f, 6), at(0f, 7)))
        val merged = PageMerge.mergeVectors(base, mine, theirs)
        assertEquals(listOf(5L, 6L, 7L), seeds(merged))
        assertTrue("yang dipakai versi kita", VectorFile.items(merged)!!.any { VectorFile.same(it, at(10f)) })
        // Dipindah teman, tidak disentuh di sini: ikut yang baru, tetap satu.
        val moved = VectorFile.items(PageMerge.mergeVectors(base, base, theirs))!!
        assertEquals(listOf(5L, 6L, 7L), moved.map { it.id.seed })
        assertEquals(20f, moved[0].stroke.quad!![0], 0.001f)
        // Dibawa ke depan oleh teman: susunannya ikut.
        assertEquals(listOf(6L, 5L), seeds(PageMerge.mergeVectors(base, base, VectorFile.file(listOf(at(0f, 6), at(0f))))))
    }

    @Test fun aPhotoAShapeAndATextArriveWholeOnTheOtherDevice() {
        val here = temp.newFolder("sini"); val there = temp.newFolder("sana")
        val store = ArtworkStore(File(here, "artworks").apply { mkdirs() })
        val layer = LayerMeta(ObjectLayer.BACK.id, "Objek", true, 1f, false, LayerType.VECTOR)
        val id = store.create("Halaman 1", 600, 800).also { store.save(it, SaveData(listOf(layer), layer.id, emptyList(), null)) }
        fun put(page: String, vararg things: VectorStroke) = store.save(page, SaveData(listOf(layer), layer.id, emptyList(), null, vectors = mapOf(layer.id to things.toList())))
        val picture = ByteArray(5000) { (it * 31).toByte() }
        val things = listOf(
            thing(PageObject(400f, 300f, image = Pictures.add(picture), crop = Crop(0f, 0f, 0.5f, 1f)), ObjectMath.upright(10f, 20f, 200f, 300f), 1),
            thing(PageObject(120f, 90f, shape = ShapeSpec(ShapeKind.DIAMOND, 0xFF112233.toInt(), 4f, 0x335856D6)), ObjectMath.upright(300f, 40f, 120f, 90f), 2),
            thing(PageObject(412f, 90f, text = note), ObjectMath.upright(20f, 500f, 412f, 90f), 3),
        )
        val friend = store.duplicate(id)
        val base = PageMerge.readZip(File(here, "dasar.zip").also { PageArchive.zip(store, id, it) })
        put(friend, *things.toTypedArray())
        val sent = File(here, "kiriman.zip").also { PageArchive.zip(store, friend, it) }
        val other = ArtworkStore(File(there, "artworks").apply { mkdirs() })
        val copy = other.create("Halaman 1", 600, 800)
        PageArchive.restore(other, copy, sent)
        assertEquals(things.map { it.obj }, other.vectors(copy, layer.id).map { it.obj })
        fun pictureIn(files: Map<String, ByteArray>) = files.entries.single { it.key.endsWith("${things[0].obj!!.image}.${ArtworkStore.PICTURE}") }.value
        assertArrayEquals(picture, File(other.dir(copy), "layers/${layer.id}/${things[0].obj!!.image}.${ArtworkStore.PICTURE}").readBytes())
        // Sementara itu di sini ditambahkan bentuk lain: gabungannya memuat semuanya, termasuk berkas fotonya.
        val mine = thing(PageObject(50f, 50f, shape = ShapeSpec(ShapeKind.ELLIPSE, 0xFF000000.toInt(), 2f, 0)), ObjectMath.upright(0f, 700f, 50f, 50f), 4)
        put(id, mine)
        val merged = PageMerge.merge(base, PageMerge.readZip(File(here, "sini.zip").also { PageArchive.zip(store, id, it) }), PageMerge.readZip(sent))
        assertArrayEquals(picture, pictureIn(merged))
        assertEquals(setOf(1L, 2L, 3L, 4L), VectorFile.items(merged["layers/${layer.id}/vector.bin"])!!.map { it.id.seed }.toSet())
    }

    @Test fun savedStickerKeepsPhotosAndText() {
        val quad = ObjectMath.upright(10f, 20f, 400f, 300f)
        val clip = InkClip(linkedMapOf("Objek" to listOf(thing(photo, quad), thing(PageObject(90f, 40f, text = note), ObjectMath.upright(0f, 0f, 90f, 40f), 9)),
            "Tinta" to listOf(VectorStroke(BrushPresets.notePen, FloatArray(10) { it.toFloat() }, 3))), null, floatArrayOf(0f, 0f, 410f, 320f), 7.87f)
        val back = Elements.clipFrom(Elements.strokesJson(clip), null)
        assertNotNull(back)
        assertEquals(listOf(photo, PageObject(90f, 40f, text = note)), back!!.strokes["Objek"]!!.map { it.obj })
        assertArrayEquals(quad, back.strokes["Objek"]!![0].quad, 0.001f)
        assertEquals(1, back.strokes["Tinta"]!!.size)
    }

    /** Tabel kedua tidak menumpuk tepat di atas tabel pertama. */
    @Test fun aNewObjectFindsAFreePlace() {
        fun at(x: Float, y: Float) = ObjectMath.upright(x, y, 400f, 100f)
        assertArrayEquals("kosong: tetap", at(100f, 450f), ObjectMath.clearOf(at(100f, 450f), listOf(at(550f, 450f)), 10f, 1000f, 1000f), 0.01f)
        val second = ObjectMath.clearOf(at(100f, 450f), listOf(at(100f, 450f)), 10f, 1000f, 1000f)
        assertArrayEquals(at(100f, 560f), second, 0.01f)
        assertArrayEquals("di atas kalau lebih dekat", at(100f, 340f), ObjectMath.clearOf(at(100f, 450f), listOf(at(100f, 450f), second), 10f, 1000f, 1000f), 0.01f)
        val full = ObjectMath.upright(0f, 0f, 1000f, 1000f)
        assertArrayEquals("halaman penuh, tempatnya belum dipakai", at(100f, 450f), ObjectMath.clearOf(at(100f, 450f), listOf(full), 10f, 1000f, 1000f), 0.01f)
        assertArrayEquals("halaman penuh: miring sedikit", at(110f, 460f), ObjectMath.clearOf(at(100f, 450f), listOf(full, at(100f, 450f)), 10f, 1000f, 1000f), 0.01f)
    }
}
