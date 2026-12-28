package com.drawpaint.app.notes

import com.drawpaint.app.data.PdfExport
import com.drawpaint.app.data.Svg
import com.drawpaint.app.engine.BlendMode
import com.drawpaint.app.engine.BrushSettings
import com.drawpaint.app.engine.Stroke
import com.drawpaint.app.engine.VectorStroke
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

class SvgExportTest {
    private fun stroke(brush: BrushSettings, vararg xyp: Float): VectorStroke {
        val p = FloatArray(xyp.size / 3 * Stroke.POINT_STRIDE)
        for (i in 0 until xyp.size / 3) for (k in 0 until 3) p[i * Stroke.POINT_STRIDE + k] = xyp[i * 3 + k]
        return VectorStroke(brush, p, 1L)
    }

    private val pen = BrushSettings(id = "pen", name = "", size = 6f, color = 0xFF204080.toInt(), hardness = 1f)

    private fun parse(xml: String) = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(ByteArrayInputStream(xml.toByteArray()))

    @Test fun numbersAreShortAndIndependentOfTheLocale() {
        val old = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("id-ID"))
            assertEquals("12.5", Svg.n(12.5f))
            assertEquals("0", Svg.n(-0.001f))
            assertEquals("100", Svg.n(100f))
            assertEquals("0", Svg.n(Float.NaN))
        } finally { Locale.setDefault(old) }
    }

    @Test fun aSteadyStrokeBecomesOneEditableLine() {
        val e = parse(Svg.ink(stroke(pen.copy(sizePressure = false), 10f, 20f, 0.5f, 60f, 20f, 0.5f, 120f, 20f, 0.5f))!!).documentElement
        assertEquals("path", e.tagName)
        assertEquals("none", e.getAttribute("fill"))
        assertEquals("#204080", e.getAttribute("stroke"))
        assertTrue(e.getAttribute("d").startsWith("M"))
        // Titik di tengah garis lurus tidak perlu ditulis.
        assertTrue(e.getAttribute("d"), e.getAttribute("d").length < 60)
    }

    @Test fun aPressureStrokeBecomesAFilledShape() {
        val e = parse(Svg.ink(stroke(pen.copy(color = 0x80FF0000.toInt()), 10f, 20f, 0.1f, 60f, 40f, 0.9f, 120f, 20f, 0.3f))!!).documentElement
        assertEquals("#ff0000", e.getAttribute("fill"))
        assertEquals("0.502", e.getAttribute("fill-opacity"))
        assertEquals("", e.getAttribute("stroke"))
    }

    @Test fun titlesAreEscapedAndTheSizeIsPhysical() {
        val doc = parse(Svg.head(floatArrayOf(100f, 50f, 1654f, 2339f), 200, "Rapat <A> & \"B\"\u0001") + "</svg>")
        assertEquals("Rapat <A> & \"B\"", doc.getElementsByTagName("title").item(0).textContent)
        assertEquals("210.06mm", doc.documentElement.getAttribute("width"))
        assertEquals("100 50 1654 2339", doc.documentElement.getAttribute("viewBox"))
    }

    @Test fun everyBlendHasAKnownName() {
        assertNull(Svg.blend(BlendMode.NORMAL))
        assertEquals("multiply", Svg.blend(BlendMode.MULTIPLY))
        assertEquals("soft-light", Svg.blend(BlendMode.SOFT_LIGHT))
        BlendMode.entries.mapNotNull(Svg::blend).forEach { assertTrue(it, it.matches(Regex("[a-z-]+"))) }
    }

    @Test fun theSelectedPartStaysInsideThePage() {
        assertArrayEquals(intArrayOf(10, 20, 301, 402), PdfExport.frame(floatArrayOf(10.4f, 20.9f, 300.2f, 401.1f), 1000, 1000))
        assertArrayEquals(intArrayOf(0, 900, 100, 1000), PdfExport.frame(floatArrayOf(-50f, 900f, 100f, 1200f), 1000, 1000))
        // Di luar halaman atau tanpa pilihan: seluruh halaman.
        assertArrayEquals(intArrayOf(0, 0, 1000, 800), PdfExport.frame(floatArrayOf(1100f, 10f, 1200f, 50f), 1000, 800))
        assertArrayEquals(intArrayOf(0, 0, 1000, 800), PdfExport.frame(null, 1000, 800))
    }
}
