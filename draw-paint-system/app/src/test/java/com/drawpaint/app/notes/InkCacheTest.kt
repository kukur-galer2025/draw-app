package com.drawpaint.app.notes

import com.drawpaint.app.engine.BrushPresets
import com.drawpaint.app.engine.InkChanges
import com.drawpaint.app.engine.SharpZoom
import com.drawpaint.app.engine.StampCache
import com.drawpaint.app.engine.StampList
import com.drawpaint.app.engine.VectorStroke
import com.drawpaint.app.engine.ViewShift
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Gambar goresan yang dipakai lagi saat papan padat digeser, ditulisi, dan dihapus. */
class InkCacheTest {
    private fun stroke(x: Float = 0f) = VectorStroke(BrushPresets.notePen.copy(size = 4f), floatArrayOf(x, 0f, 1f, 0f, 0f, x + 50f, 20f, 1f, 0f, 0f), 7L, false)

    /** Dokumen -> NDC untuk layar 2000 x 1000: diperbesar [zoom], lalu digeser ([x], [y]) piksel. */
    private fun view(zoom: Float, x: Float, y: Float) = FloatArray(16).also {
        it[0] = 2f * zoom / W; it[5] = 2f * zoom / H; it[10] = 1f; it[15] = 1f
        it[12] = 2f * x / W - 1f; it[13] = 2f * y / H - 1f
    }

    @Test fun nothingChangedIsNull() {
        val list = List(5) { stroke(it * 10f) }
        assertNull(InkChanges.between(list, list.toList()))
        assertNull(InkChanges.between(emptyList(), emptyList()))
    }

    @Test fun writingOnlyAddsAtTheEnd() {
        val old = List(3) { stroke() }; val fresh = stroke()
        val c = InkChanges.between(old, old + fresh)!!
        assertEquals(3, c.from); assertEquals(listOf(fresh), c.touched)
    }

    @Test fun erasingAndUndoTouchOnlyThoseStrokes() {
        val all = List(6) { stroke() }; val left = all - all[2] - all[4]
        val gone = InkChanges.between(all, left)!!
        assertEquals(-1, gone.from); assertEquals(setOf(all[2], all[4]), gone.touched.toSet())
        assertEquals(setOf(all[2], all[4]), InkChanges.between(left, all)!!.touched.toSet())
        // Goresan terakhir dihapus: bukan tambahan di ujung.
        assertEquals(-1, InkChanges.between(all, all.dropLast(1))!!.from)
    }

    @Test fun movedStrokesCountInBothPlaces() {
        val a = stroke(); val b = stroke(); val c = stroke(); val moved = stroke(500f)
        assertEquals(setOf(b, moved), InkChanges.between(listOf(a, b, c), listOf(a, moved, c))!!.touched.toSet())
    }

    @Test fun newOrderRedrawsEverythingThatMoved() {
        val a = stroke(); val b = stroke(); val c = stroke(); val d = stroke()
        assertEquals(setOf(b, c), InkChanges.between(listOf(a, b, c, d), listOf(a, c, b, d))!!.touched.toSet())
    }

    @Test fun panningIsAWholePixelShift() {
        assertArrayEquals(intArrayOf(37, -12), ViewShift.between(view(0.3f, 100f, 200f), view(0.3f, 137.2f, 187.9f), W, H))
        assertArrayEquals(intArrayOf(0, 0), ViewShift.between(view(2f, 5f, 5f), view(2f, 5f, 5f), W, H))
    }

    @Test fun zoomOrTurnIsNotAShift() {
        assertNull(ViewShift.between(view(0.3f, 0f, 0f), view(0.31f, 0f, 0f), W, H))
        val turned = view(1f, 0f, 0f).also { it[1] = 0.0001f; it[4] = -0.0001f }
        assertNull(ViewShift.between(view(1f, 0f, 0f), turned, W, H))
        assertNull(ViewShift.between(FloatArray(16), view(1f, 0f, 0f), W, H))
    }

    @Test fun farFromTheMiddleTheShiftStaysExact() {
        val x = -62_000f * 4f
        assertArrayEquals(intArrayOf(3, 0), ViewShift.between(view(4f, x, 0f), view(4f, x + 3f, 0f), W, H))
    }

    @Test fun carryFollowsThePage() {
        // Titik dokumen (100, 50) di kedua tampilan.
        fun at(m: FloatArray) = floatArrayOf(m[0] * 100f + m[12], m[5] * 50f + m[13])
        val from = view(0.5f, 10f, 20f); val to = view(1.7f, -300f, 40f)
        val p = at(from); ViewShift.carry(from, to, p)
        assertArrayEquals(at(to), p, 1e-4f)
    }

    @Test fun revealedStripsCoverExactlyWhatIsNew() {
        for ((dx, dy) in listOf(30 to 0, 0 to -20, 30 to 20, -30 to 20, -7 to -9, 100 to 5, 5 to -400)) {
            val w = 100; val h = 60; val hit = IntArray(w * h)
            for (b in ViewShift.revealed(dx, dy, w, h)) for (y in b[1] until b[1] + b[3]) for (x in b[0] until b[0] + b[2]) hit[y * w + x]++
            for (y in 0 until h) for (x in 0 until w) {
                val carried = x - dx in 0 until w && y - dy in 0 until h
                assertEquals("($x,$y) digeser ($dx,$dy)", if (carried) 0 else 1, hit[y * w + x])
            }
        }
    }

    @Test fun stampsAreKeptUntilThereAreTooMany() {
        val roomy = StampCache(1_000_000); val s = stroke()
        assertSame(roomy.of(s), roomy.of(s))
        roomy.clear(); assertEquals(0, roomy.size)

        val one = s.stamps().also { it.pack() }.data.size
        val tight = StampCache(one * 8); val list = List(20) { stroke() }
        val first = tight.of(list[0]); list.forEach { tight.of(it) }
        assertTrue(tight.size in 1..8)
        assertNotSame(first, tight.of(list[0]))
        assertSame(tight.of(list[19]), tight.of(list[19]))
    }

    @Test fun closeStampsAreDroppedWithoutLeavingGaps() {
        val s = stroke().copy(brush = BrushPresets.notePen.copy(sizePressure = false)); val all = s.stamps()
        assertTrue(s.brush.solid)
        val cache = StampCache(1_000_000)
        for (scale in listOf(0.5f, 1f, 4f)) {
            val some = cache.of(s, StampCache.levelOf(scale))
            // Diperbesar 4x jarak stampnya sudah lebih dari satu piksel layar: tidak ada yang boleh dilewati.
            if (scale == 4f) assertEquals(all.size, some.size)
            else assertTrue("skala $scale: ${some.size} dari ${all.size}", some.size in 2 until all.size)
            assertEquals(all.x(0), some.x(0), 0f); assertEquals(all.x(all.size - 1), some.x(some.size - 1), 0f)
            for (i in 1 until some.size) {
                val gap = kotlin.math.hypot(some.x(i) - some.x(i - 1), some.y(i) - some.y(i - 1)) * scale
                assertTrue("celah $gap", gap <= 1f + 0.5f * scale + 0.01f)
            }
        }
        assertEquals(all.size, cache.of(s).size)
    }

    @Test fun softPensKeepEveryStamp() {
        val s = stroke().copy(brush = BrushPresets.notePen.copy(hardness = 0.4f))
        assertEquals(s.stamps().size, StampCache(1_000_000).of(s, StampCache.levelOf(0.2f)).size)
    }

    @Test fun piecesCoverTheirStamps() {
        val st = stroke().stamps(); st.pack()
        val b = st.boxes ?: return
        for (i in 0 until st.size) {
            val k = i / StampList.PIECE * 4
            assertTrue(st.x(i) >= b[k] && st.x(i) <= b[k + 2] && st.y(i) >= b[k + 1] && st.y(i) <= b[k + 3])
        }
    }

    @Test fun partOfTheScreenCoversItsStrokes() {
        val m = view(0.5f, 100f, 50f); val out = FloatArray(4)
        SharpZoom.docBox(m, intArrayOf(200, 100, 300, 80), W, H, out)
        // Piksel 200..500 x 100..180, dilebihkan satu piksel di tiap sisi.
        assertArrayEquals(floatArrayOf(198f, 98f, 802f, 262f), out, 0.05f)
    }

    @Test fun onlySameLookingPensAreDrawnTogether() {
        val pen = BrushPresets.notePen
        assertTrue(pen.drawsLike(pen.copy(size = pen.size * 1.5f)))
        assertFalse(pen.drawsLike(pen.copy(color = 0xFFFF0000.toInt())))
        assertFalse(pen.drawsLike(pen.copy(hardness = 0.1f)))
    }

    private companion object { const val W = 2000; const val H = 1000 }
}
