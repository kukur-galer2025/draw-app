package com.drawpaint.app.notes

import com.drawpaint.app.engine.WriteBox
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WriteBoxTest {
    /** Halaman 1.200 × 1.600 bergaris tiap 80 px mulai 200, bidang tulis 5 : 1, zoom 3× → kotak 400 × 80. */
    private val ruled = WriteBox(1200f, 1600f, aspect = 0.2f, zoom = 3f, margin = 100f, first = 200f, gap = 80f)
    private val blank = WriteBox(1200f, 1600f, aspect = 0.2f, zoom = 3f, margin = 100f)

    private fun same(l: Float, t: Float, r: Float, b: Float, box: FloatArray?) = assertArrayEquals(floatArrayOf(l, t, r, b), box, 0.01f)

    @Test fun staysOnThePage() {
        same(0f, 0f, 400f, 80f, ruled.at(-50f, -10f))
        same(800f, 1520f, 1200f, 1600f, ruled.at(5000f, 5000f))
        same(400f, 760f, 800f, 840f, ruled.around(600f, 800f))
    }

    @Test fun linesOfThePaperKeepTheirPlaceInTheBox() {
        val a = ruled.line(0f)
        assertEquals("garis pertama agak di bawah tengah kotak", 0.68f, (200f - a[1]) / 80f, 0.001f)
        val b = ruled.newLine(a)!!
        assertEquals("turun tepat satu garis", 80f, b[1] - a[1], 0.001f)
        assertEquals(a[1] + 160f, ruled.line(345f)[1], 0.001f) // 345 ada di atas garis 360
        same(100f, 40f, 500f, 120f, blank.newLine(blank.at(300f, 0f)))
    }

    @Test fun movesAlongTheLineThenDown() {
        val a = ruled.line(300f)
        val b = ruled.next(a)!!
        assertEquals(340f, b[0], 0.001f)
        assertEquals(a[1], b[1], 0.001f)
        same(100f, a[1], 500f, a[3], ruled.prev(b))
        val end = ruled.at(9999f, a[1])
        assertEquals("ujung kanan halaman: baris berikutnya", 100f, ruled.next(end)!![0], 0.001f)
        assertEquals(a[1] + 80f, ruled.next(end)!![1], 0.001f)
        assertNull("dasar halaman", ruled.newLine(ruled.at(100f, 1600f)))
        assertNull(ruled.next(ruled.at(9999f, 9999f)))
    }

    @Test fun advancesOnlyAfterTheZone() {
        val a = ruled.at(100f, 200f)
        assertFalse(ruled.full(a, 419f))
        assertTrue(ruled.full(a, 421f))
        val end = ruled.at(9999f, 200f)
        assertFalse("di ujung baris masih boleh diisi lebih penuh", ruled.full(end, 1165f))
        assertTrue(ruled.full(end, 1170f))
    }

    @Test fun continuesAfterTheLastWriting() {
        val row = ruled.line(300f)[1]
        same(480f, row, 880f, row + 80f, ruled.after(600f, 300f))
        same(100f, row, 500f, row + 80f, ruled.after(150f, 300f))
        same(100f, row + 80f, 500f, row + 160f, ruled.after(1150f, 300f)) // barisnya sudah penuh
    }
}
