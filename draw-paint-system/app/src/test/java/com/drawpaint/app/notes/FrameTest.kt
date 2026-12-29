package com.drawpaint.app.notes

import com.drawpaint.app.data.ObjectCodec
import com.drawpaint.app.engine.ObjectMath
import com.drawpaint.app.engine.PageObject
import com.drawpaint.app.engine.RichText
import com.drawpaint.app.engine.ShapeKind
import com.drawpaint.app.engine.ShapeSpec
import com.drawpaint.app.engine.TextSpec
import com.drawpaint.app.engine.VectorStroke
import com.drawpaint.app.ui.frameName
import com.drawpaint.app.ui.slideId
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameTest {
    private fun frame(name: String?) = PageObject(400f, 300f, shape = ShapeSpec(ShapeKind.RECT, 0xFF336699.toInt(), 3f, frame = true),
        text = name?.let { TextSpec(RichText.plain(it), 20f, 0xFF000000.toInt(), wrap = 100f) })
    private fun at(o: PageObject, x: Float, y: Float) = VectorStroke(ObjectCodec.holder, ObjectMath.points(ObjectMath.upright(x, y, o.width, o.height)), 7, obj = o)

    @Test fun savesAndOpensAsAFrame() {
        val o = frame("Tahap 1")
        val line = JSONObject(ObjectCodec.line(at(o, 10f, 20f)))
        assertEquals(o, ObjectCodec.obj(line))
        // Kotak biasa tidak membawa tanda bingkai, jadi berkas lama dan baru sama persis.
        val plain = o.copy(shape = o.shape!!.copy(frame = false))
        assertFalse(ObjectCodec.toJson(plain).toString().contains("\"F\""))
        assertEquals(plain, ObjectCodec.fromJson(ObjectCodec.toJson(plain)))
    }

    @Test fun linesNeverAttachToAFrame() {
        assertFalse(frame(null).shape!!.joins)
        assertTrue(ShapeSpec(ShapeKind.RECT, 0, 3f).joins)
        assertFalse(ShapeSpec(ShapeKind.ARROW, 0, 3f).joins)
    }

    @Test fun onlyTheBorderCanBeTouched() {
        val s = at(frame(null), 100f, 100f)
        assertTrue(s.hit(100f, 250f, 5f)); assertTrue(s.hit(300f, 400f, 5f))
        // Bagian dalamnya milik isinya.
        assertFalse(s.hit(300f, 250f, 5f)); assertFalse(s.hit(50f, 50f, 5f))
    }

    @Test fun unnamedFramesAreNumbered() {
        assertEquals("Tahap 1", frameName(at(frame("  Tahap 1 \nlanjutan"), 0f, 0f), 4))
        assertEquals(frameName(at(frame(null), 0f, 0f), 4), frameName(at(frame("  "), 0f, 0f), 4))
        assertTrue(frameName(at(frame(null), 0f, 0f), 4).contains("5"))
        assertNotEquals(slideId("hal", 1), slideId("hal", 11))
    }
}
