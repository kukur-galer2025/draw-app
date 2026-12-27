package com.drawpaint.app.notes

import com.drawpaint.app.data.ObjectCodec
import com.drawpaint.app.engine.AreaMath
import com.drawpaint.app.engine.FrameMath
import com.drawpaint.app.engine.LineStyle
import com.drawpaint.app.engine.ObjectMath
import com.drawpaint.app.engine.PageObject
import com.drawpaint.app.engine.ShapeKind
import com.drawpaint.app.engine.ShapeLines
import com.drawpaint.app.engine.ShapeSpec
import com.drawpaint.app.engine.Tip
import com.drawpaint.app.engine.VectorStroke
import com.drawpaint.app.ui.ShapeGroup
import com.drawpaint.app.ui.lineToSlider
import com.drawpaint.app.ui.sliderToLine
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class ShapeTest {
    private val black = 0xFF000000.toInt()
    private fun shape(s: ShapeSpec, quad: FloatArray, w: Float = ObjectMath.scaleX(quad, 1f), h: Float = ObjectMath.scaleY(quad, 1f)) =
        VectorStroke(ObjectCodec.holder, ObjectMath.points(quad), 7, obj = PageObject(w, h, shape = s))
    private fun line(ax: Float, ay: Float, bx: Float, by: Float, s: ShapeSpec = ShapeSpec(ShapeKind.LINE, black, 4f)) =
        shape(s, ShapeLines.lineQuad(ax, ay, bx, by), hypot(bx - ax, by - ay), 1f)

    @Test fun everyShapeFillsItsBoxAndClosesItsEdge() {
        for (k in ShapeKind.entries) for (corner in listOf(0f, 0.6f)) {
            val p = ShapeLines.of(ShapeSpec(k, black, 4f, corner = corner), 300f, 200f)
            val b = FrameMath.boundsOf(p.fold(FloatArray(0)) { a, l -> a + l })
            assertTrue("$k keluar kotak ${b.toList()}", b[0] > -0.6f && b[1] > -0.6f && b[2] < 300.6f && b[3] < 200.6f)
            // Sudut runcing yang dibulatkan mundur sedikit dari tepi kotaknya; yang lain menyentuh keempat sisi.
            if (corner == 0f && !ShapeSpec(k, black, 4f).straight) assertTrue("$k tidak mengisi ${b.toList()}", b[0] < 1f && b[1] < 1f && b[2] > 299f && b[3] > 199f)
            if (k.closed) { val e = p[0]; assertEquals("$k", 0f, hypot(e[0] - e[e.size - 2], e[1] - e[e.size - 1]), 0.6f) }
        }
    }

    @Test fun everyKindIsInTheMenuOnce() {
        assertEquals(ShapeKind.entries.toSet(), ShapeGroup.entries.flatMap { it.kinds }.toSet())
        assertEquals(ShapeKind.entries.size, ShapeGroup.entries.sumOf { it.kinds.size })
    }

    @Test fun wordsAndAnchorsStayInsideTheShape() {
        for (k in ShapeKind.entries.filter { it.closed }) {
            val s = ShapeSpec(k, black, 4f)
            val edge = ShapeLines.of(s, 300f, 200f)[0]
            val a = ShapeLines.anchors(s, 300f, 200f)
            for (i in 0 until 4) assertTrue("$k titik $i", ShapeLines.distance(listOf(edge), a[i * 2], a[i * 2 + 1]) < 1.5f)
            if (k.roomy) { val r = ShapeLines.room(k); assertTrue("$k tengah", AreaMath.inside(edge, r[2] * 300f, r[3] * 200f)) }
        }
    }

    @Test fun jsonKeepsTheStyle() {
        val all = ShapeSpec(ShapeKind.TABLE, 0xFF123456.toInt(), 3.5f, 0x80FFEE00.toInt(), LineStyle.DOTTED, Tip.DOT, Tip.SOLID, 0.4f, -0.25f, 5, 7)
        val o = PageObject(120f, 90f, shape = all, opacity = 0.7f, locked = true, group = 987654321012345678L)
        assertEquals(o, ObjectCodec.fromJson(JSONObject(ObjectCodec.toJson(o).toString())))
        val plain = ShapeSpec(ShapeKind.RECT, black, 4f)
        assertEquals(setOf("k", "c", "l"), ObjectCodec.shape(plain).keys().asSequence().toSet())
        assertEquals(plain, ObjectCodec.shape(ObjectCodec.shape(plain)))
    }

    @Test fun unknownOrBrokenStyleStillReads() {
        val s = ObjectCodec.shape(JSONObject("""{"k":"SPIRAL","c":-1,"l":99999,"s":77,"a":-3,"n":50,"y":900}"""))
        assertEquals(ShapeKind.RECT, s.kind)
        assertEquals(LineStyle.SOLID, s.style); assertEquals(Tip.NONE, s.start)
        assertEquals(400f, s.line, 0f); assertEquals(ObjectCodec.MAX_BEND, s.bend, 0f); assertEquals(ObjectCodec.MAX_CELLS, s.rows)
    }

    @Test fun sidesStretchAloneAndTheOtherSideStays() {
        val q = ObjectMath.upright(100f, 100f, 200f, 100f)
        assertArrayEquals(ObjectMath.upright(100f, 100f, 260f, 100f), ShapeLines.stretched(q, ShapeLines.SIDES + 1, 360f, 999f, 10f), 0.01f)
        assertArrayEquals(ObjectMath.upright(100f, 60f, 200f, 140f), ShapeLines.stretched(q, ShapeLines.SIDES, 0f, 60f, 10f), 0.01f)
        assertArrayEquals(ObjectMath.upright(100f, 100f, 300f, 200f), ShapeLines.stretched(q, 2, 400f, 300f, 10f), 0.01f)
        // Tidak bisa terbalik.
        assertArrayEquals(ObjectMath.upright(100f, 100f, 10f, 100f), ShapeLines.stretched(q, ShapeLines.SIDES + 1, -500f, 0f, 10f), 0.01f)
        // Hampir persegi menjadi persegi.
        val sq = ShapeLines.stretched(q, 2, 300f, 296f, 10f)
        assertEquals(ObjectMath.scaleX(sq, 1f), ObjectMath.scaleY(sq, 1f), 0.01f)
    }

    @Test fun stretchingARotatedShapeKeepsItsAngle() {
        val c = 0.8f; val s = 0.6f
        fun at(x: Float, y: Float) = floatArrayOf(500 + x * c - y * s, 500 + x * s + y * c)
        val q = at(0f, 0f) + at(200f, 0f) + at(200f, 100f) + at(0f, 100f)
        val pen = at(320f, 40f)
        assertArrayEquals(at(0f, 0f) + at(320f, 0f) + at(320f, 100f) + at(0f, 100f), ShapeLines.stretched(q, ShapeLines.SIDES + 1, pen[0], pen[1], 10f), 0.05f)
    }

    @Test fun lineEndsMoveAloneAndTheBendStays() {
        val s = line(100f, 100f, 300f, 100f, ShapeSpec(ShapeKind.ARROW, black, 4f, end = Tip.SOLID, bend = 0.25f))
        assertArrayEquals(floatArrayOf(100f, 100f, 300f, 100f, 200f, 150f), ShapeLines.ends(s.obj!!.shape!!, s.quad), 0.01f)
        val moved = ShapeLines.relined(s, 100f, 100f, 100f, 500f)
        assertArrayEquals(floatArrayOf(100f, 100f, 100f, 500f, 0f, 300f), ShapeLines.ends(moved.obj!!.shape!!, moved.quad), 0.01f)
        assertEquals(400f, moved.obj!!.width, 0.01f)
        val back = ShapeLines.relined(moved, 100f, 100f, 300f, 100f)
        assertArrayEquals(s.quad, back.quad, 0.01f); assertEquals(0.25f, back.obj!!.shape!!.bend, 1e-4f)
    }

    @Test fun mirroredLineKeepsItsSide() {
        val s = line(100f, 100f, 300f, 100f, ShapeSpec(ShapeKind.LINE, black, 4f, bend = 0.2f))
        val q = s.quad
        val flipped = s.with(s.obj!!, FloatArray(8) { if (it % 2 == 0) q[it] else 200f - q[it] })
        val e = ShapeLines.ends(flipped.obj!!.shape!!, flipped.quad)
        assertEquals(60f, e[5], 0.01f)
        val again = ShapeLines.relined(flipped, e[0], e[1], e[2], e[3])
        assertEquals(60f, ShapeLines.ends(again.obj!!.shape!!, again.quad)[5], 0.01f)
    }

    @Test fun bendFollowsThePenAndSnapsStraight() {
        val e = floatArrayOf(0f, 0f, 200f, 0f, 100f, 0f)
        assertEquals(0.3f, ShapeLines.bendTo(e, 100f, 60f, 1.5f), 1e-4f)
        assertEquals(0f, ShapeLines.bendTo(e, 100f, 4f, 1.5f), 0f)
        assertEquals(-1.5f, ShapeLines.bendTo(e, 100f, -4000f, 1.5f), 0f)
    }

    @Test fun emptyShapesAreHitOnTheirEdgeOnly() {
        val q = ObjectMath.upright(100f, 100f, 200f, 200f)
        val empty = shape(ShapeSpec(ShapeKind.RECT, black, 4f), q)
        assertTrue(empty.hit(100f, 200f, 6f)); assertTrue(empty.hit(94f, 200f, 6f)); assertFalse(empty.hit(200f, 200f, 6f)); assertFalse(empty.hit(60f, 200f, 6f))
        val full = shape(ShapeSpec(ShapeKind.ELLIPSE, black, 4f, fill = -1), q)
        assertTrue(full.hit(200f, 200f, 6f)); assertFalse("pojok kotaknya di luar elips", full.hit(106f, 106f, 6f))
        assertFalse("penghapus hanya di garisnya", full.onShape(200f, 200f, 6f, inside = false))
    }

    @Test fun lassoCountsTheLineNotTheBox() {
        val s = line(0f, 0f, 200f, 0f)
        assertEquals(0.5f, s.share(2f) { x, _ -> x < 100f }, 0.02f)
        val b = s.box!!
        assertTrue(b[1] < -2f && b[3] > 2f)
    }

    @Test fun lineWidthSliderRoundTrips() {
        for (mm in listOf(0.1f, 0.5f, 1f, 2.4f, 6f)) assertEquals(mm, sliderToLine(lineToSlider(mm)), 0.051f)
        assertEquals(0f, lineToSlider(0.1f), 1e-4f); assertEquals(1f, lineToSlider(6f), 1e-4f)
    }
}
