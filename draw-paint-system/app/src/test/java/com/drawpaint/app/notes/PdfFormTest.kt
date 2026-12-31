package com.drawpaint.app.notes

import com.drawpaint.app.data.FieldKind
import com.drawpaint.app.data.FormField
import com.drawpaint.app.data.ObjectCodec
import com.drawpaint.app.data.PdfForm
import com.drawpaint.app.engine.InkClip
import com.drawpaint.app.engine.ObjectMath
import com.drawpaint.app.engine.PageObject
import com.drawpaint.app.engine.QuarterTurn
import com.drawpaint.app.engine.RichText
import com.drawpaint.app.engine.TextSpec
import com.drawpaint.app.engine.VectorStroke
import com.drawpaint.app.ui.Signature
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PdfFormTest {
    @get:Rule val temp = TemporaryFolder()
    private val a4 = floatArrayOf(0f, 0f, 600f, 800f)
    private val name = FormField(FieldKind.TEXT, "nama", "Nama lengkap", floatArrayOf(100f, 200f, 500f, 240f), false, 24f, value = "Budi", printed = true)
    private val city = FormField(FieldKind.CHOICE, "kota", "", floatArrayOf(1f, 2f, 30f, 40f), options = listOf("Solo", "Medan"))

    @Test fun fieldsKeepEverythingOnDisk() {
        val back = PdfForm.decode(PdfForm.encode(listOf(name, city)))
        assertEquals(listOf(FieldKind.TEXT, FieldKind.CHOICE), back.map { it.kind })
        back[0].let { assertEquals("nama", it.name); assertEquals("Nama lengkap", it.label); assertEquals(24f, it.size, 0f); assertEquals("Budi", it.value); assertTrue(it.printed); assertArrayEquals(name.box, it.box, 0f) }
        assertEquals(listOf("Solo", "Medan"), back[1].options)
        assertTrue(PdfForm.decode("""{"v":2,"fields":[{"k":"BARCODE","n":"x","b":[0,0,1,1]}]}""").isEmpty())
    }

    @Test fun pdfCoordinatesLandOnTheShownPage() {
        // Kolom 100 poin dari kiri, 50 poin dari bawah.
        val box = floatArrayOf(100f, 50f, 300f, 70f)
        assertArrayEquals(floatArrayOf(200f, 1460f, 600f, 1500f), PdfForm.shown(box, a4, 0, 2f), 0.01f)
        // Halaman yang tepinya dipotong.
        assertArrayEquals(floatArrayOf(90f, 710f, 290f, 730f), PdfForm.shown(box, floatArrayOf(10f, 20f, 600f, 780f), 0, 1f), 0.01f)
        // Diputar 90 derajat searah jarum jam: tepi bawah menjadi kiri.
        assertArrayEquals(floatArrayOf(50f, 100f, 70f, 300f), PdfForm.shown(box, a4, 90, 1f), 0.01f)
        assertArrayEquals(floatArrayOf(300f, 50f, 500f, 70f), PdfForm.shown(box, a4, 180, 1f), 0.01f)
        assertArrayEquals(floatArrayOf(730f, 300f, 750f, 500f), PdfForm.shown(box, a4, 270, 1f), 0.01f)
    }

    @Test fun fontSizeFromTheAppearance() {
        assertEquals(12f, PdfForm.fontSize("/Helv 12 Tf 0 g"), 0f)
        assertEquals(9.5f, PdfForm.fontSize("0 g /F1 9.5 Tf"), 0f)
        assertEquals(0f, PdfForm.fontSize("/Helv 0 Tf 0 g"), 0f)
        assertEquals(0f, PdfForm.fontSize(null), 0f)
    }

    @Test fun turnedPageTurnsItsFields() {
        val a = temp.newFolder(); val b = temp.newFolder()
        PdfForm.save(a, listOf(name))
        PdfForm.turned(a, b, QuarterTurn(90, 600, 800))
        assertArrayEquals(floatArrayOf(560f, 100f, 600f, 500f), PdfForm.load(b)[0].box, 0.01f)
        val none = temp.newFolder(); PdfForm.turned(temp.newFolder(), none, QuarterTurn(90, 600, 800)); assertTrue(none.list()!!.isEmpty())
    }

    private fun text(x: Float, y: Float, w: Float, h: Float) =
        VectorStroke(ObjectCodec.holder, ObjectMath.points(ObjectMath.upright(x, y, w, h)), 1, obj = PageObject(w, h, text = TextSpec(RichText.plain("a"), 20f, 0, wrap = w)))

    @Test fun answersAreRecognisedByTheirPlace() {
        assertTrue(name.filled(text(100f, 205f, 400f, 30f)))
        // Tumbuh menjadi beberapa baris, tetapi mulai di kolomnya.
        assertTrue(name.filled(text(100f, 205f, 400f, 300f)))
        assertFalse(name.filled(text(100f, 260f, 400f, 30f)))
        assertFalse(name.filled(text(520f, 205f, 40f, 30f)))
        assertFalse(name.filled(VectorStroke(ObjectCodec.holder, ObjectMath.points(name.box.let { ObjectMath.upright(it[0], it[1], 400f, 40f) }), 1, obj = PageObject(400f, 40f, image = "x"))))
    }

    @Test fun textFitsTheFieldHeight() {
        assertEquals(24f, name.textSize(2.7f), 0.01f)
        assertEquals(32f, FormField(FieldKind.TEXT, "", "", name.box, false, 90f).textSize(2.7f), 0.01f)
        assertTrue(FormField(FieldKind.TEXT, "", "", name.box).textSize(2.7f) <= 40f * 0.8f)
        assertEquals(11f * 2.7f, FormField(FieldKind.TEXT, "", "", floatArrayOf(0f, 0f, 400f, 300f), true).textSize(2.7f), 0.01f)
    }

    @Test fun signatureKeepsItsSizeOnPaper() {
        assertNull(Signature.clip(emptyList(), 900f, 0))
        val line = floatArrayOf(100f, 100f, 0.5f, 0f, 0f, 500f, 200f, 0.5f, 0f, 90f)
        val c = Signature.clip(listOf(line), 900f, 0xFF000000.toInt())!!
        val mm = 7.87f
        fun wide(k: InkClip) = k.width * k.scaleFor(mm, 10_000, 10_000)
        assertEquals(45f * mm, wide(Signature.sized(c, null, mm)), 1f)
        // Di kolom formulir harus muat di kedua arahnya.
        val box = floatArrayOf(0f, 0f, 300f, 40f)
        val s = Signature.sized(c, box, mm); val k = s.scaleFor(mm, 10_000, 10_000)
        assertTrue(s.width * k <= 300f && s.height * k <= 40f); assertTrue(s.height * k > 30f)
    }
}
