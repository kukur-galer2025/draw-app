package com.drawpaint.app.cloud

import com.drawpaint.app.data.PaperPattern
import com.drawpaint.app.data.PaperSize
import com.drawpaint.app.data.PdfImport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max

class PdfImportTest {
    @Test fun a4PortraitAt200Dpi() {
        val p = PdfImport.paperFor(595, 842, PdfImport.dpiFor(595, 842))
        assertEquals(PaperSize.A4, p.size)
        assertFalse(p.landscape)
        assertEquals(200, p.dpi)
        assertEquals(PaperPattern.BLANK, p.pattern)
    }

    @Test fun slide16by9IsLandscape() {
        val p = PdfImport.paperFor(960, 540, PdfImport.dpiFor(960, 540))
        assertTrue(p.landscape)
        assertEquals(PaperSize.A4, p.size)
        assertEquals(200, p.dpi)
    }

    @Test fun a3AndA5() {
        assertEquals(PaperSize.A3, PdfImport.paperFor(842, 1191, 200).size)
        assertEquals(PaperSize.A5, PdfImport.paperFor(420, 595, 200).size)
        assertEquals(PaperSize.A4, PdfImport.paperFor(612, 792, 200).size) // US Letter
    }

    @Test fun hugePagesStayUnderLimit() {
        listOf(2384 to 3370, 14400 to 14400, 595 to 842, 1 to 1).forEach { (w, h) ->
            val dpi = PdfImport.dpiFor(w, h)
            val longPx = max(w, h) * dpi / 72f
            assertTrue("$w x $h -> $dpi dpi = $longPx px", longPx <= PdfImport.MAX_SIDE + 1 || dpi == 36)
            assertTrue(dpi in 36..PdfImport.DPI)
        }
    }
}
