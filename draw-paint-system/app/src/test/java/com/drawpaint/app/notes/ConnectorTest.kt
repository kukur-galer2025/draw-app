package com.drawpaint.app.notes

import com.drawpaint.app.data.ObjectCodec
import com.drawpaint.app.engine.Elbow
import com.drawpaint.app.engine.FrameMath
import com.drawpaint.app.engine.ObjectMath
import com.drawpaint.app.engine.ShapeKind
import com.drawpaint.app.engine.ShapeLines
import com.drawpaint.app.engine.ShapeSpec
import com.drawpaint.app.engine.Sprouts
import com.drawpaint.app.engine.Tip
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ConnectorTest {
    private val elbow = ShapeSpec(ShapeKind.ARROW, 0xFF000000.toInt(), 4f, end = Tip.SOLID, elbow = emptyList())

    private fun full(a: FloatArray, p: FloatArray, b: FloatArray) = a + p + b

    /** Arah satuan ruas ke-[i]. */
    private fun dir(p: FloatArray, i: Int) = Elbow.side(p[i * 2 + 2] - p[i * 2], p[i * 2 + 3] - p[i * 2 + 1])

    @Test fun semuaRuasMendatarAtauTegakDanTibaDariArahYangBenar() {
        val a = floatArrayOf(500f, 500f)
        val spots = listOf(900f to 500f, 900f to 800f, 500f to 900f, 100f to 520f, 80f to 90f, 510f to 480f, 700f to 100f, 480f to 900f)
        for ((x, y) in spots) for (out in 0..3) for (into in 0..3) {
            val b = floatArrayOf(x, y)
            val p = full(a, Elbow.route(a[0], a[1], x, y, out, into, 40f), b)
            val why = "ke $x,$y keluar $out masuk $into: ${p.toList()}"
            for (i in 0 until p.size / 2 - 1) assertTrue(why, abs(p[i * 2] - p[i * 2 + 2]) < 0.1f || abs(p[i * 2 + 1] - p[i * 2 + 3]) < 0.1f)
            assertEquals(why, out, dir(p, 0))
            assertEquals(why, Elbow.opposite(into), dir(p, p.size / 2 - 2))
        }
    }

    @Test fun ujungBebasMemilihJalurTerpendek() {
        assertArrayEquals(floatArrayOf(300f, 0f, 300f, 200f), Elbow.route(0f, 0f, 600f, 200f), 0.1f)
        assertArrayEquals(floatArrayOf(0f, 300f, 200f, 300f), Elbow.route(0f, 0f, 200f, 600f), 0.1f)
        // Lurus tidak punya sudut.
        assertEquals(0, Elbow.route(0f, 0f, 600f, 0f, Elbow.RIGHT, Elbow.LEFT, 40f).size)
        // Ruas tengahnya bisa digeser, ke arah yang sama dari mana pun garisnya berangkat.
        assertEquals(350f, Elbow.route(0f, 0f, 600f, 200f, shift = 50f)[0], 0.1f)
        assertEquals(350f, Elbow.route(600f, 200f, 0f, 0f, shift = 50f)[0], 0.1f)
    }

    private fun line(ax: Float, ay: Float, bx: Float, by: Float) = ShapeLines.relined(Sprouts.line(ax, ay, bx, by, elbow, 7L, ObjectCodec.holder), ax, ay, bx, by)

    @Test fun garisSikuTetapSamaSetelahDisimpanDanDitarik() {
        val s = line(100f, 100f, 700f, 400f)
        val drawn = s.shapeLines()[0]
        assertEquals(100f, drawn[0], 0.5f); assertEquals(400f, drawn[drawn.size - 1], 0.5f)
        assertTrue(ShapeLines.distance(s.shapeLines(), 400f, 250f) < 0.5f)
        assertTrue(ShapeLines.distance(s.shapeLines(), 250f, 100f) < 0.5f)
        // Yang tergambar tidak pernah keluar dari kotak yang digambar ulang.
        val b = s.box!!
        for (i in drawn.indices) assertTrue(if (i % 2 == 0) drawn[i] in b[0]..b[2] else drawn[i] in b[1]..b[3])
        val back = ObjectCodec.shape(JSONObject(ObjectCodec.shape(s.obj!!.shape!!).toString()))
        assertEquals(s.obj!!.shape!!.elbow!!.size, back.elbow!!.size)
        back.elbow!!.forEachIndexed { i, v -> assertEquals(s.obj!!.shape!!.elbow!![i], v, 1e-4f) }
        // Pegangan tengahnya menggeser ruas tegaknya, lalu bertahan saat ujungnya pindah.
        val e = ShapeLines.ends(s.obj!!.shape!!, s.quad)
        assertEquals(400f, e[4], 0.5f); assertEquals(250f, e[5], 0.5f)
        val shift = ShapeLines.shiftTo(s.obj!!.shape!!, s.quad, 550f, 10f, 1.5f)
        val moved = ShapeLines.relined(s, 100f, 100f, 700f, 400f, shift)
        assertEquals(550f, ShapeLines.ends(moved.obj!!.shape!!, moved.quad)[4], 1f)
    }

    @Test fun jsonLamaDanRusakTetapTerbaca() {
        assertNull(ObjectCodec.shape(JSONObject("""{"k":"ARROW","l":4}""")).elbow)
        assertEquals(emptyList<Float>(), ObjectCodec.shape(JSONObject("""{"k":"ARROW","l":4,"p":[1,2,3]}""")).elbow)
        assertEquals(emptyList<Float>(), ObjectCodec.shape(JSONObject("""{"k":"ARROW","l":4,"p":[1,9999]}""")).elbow)
    }

    @Test fun bentukBaruDiSampingTanpaMenimpaYangAda() {
        val q = ObjectMath.upright(400f, 400f, 100f, 80f)
        val right = Sprouts.place(q, Elbow.RIGHT, 100f, 80f, 50f, emptyList(), 1000f, 1000f)!!
        assertArrayEquals(ObjectMath.upright(550f, 400f, 100f, 80f), right, 0.01f)
        val up = Sprouts.place(q, Elbow.UP, 100f, 80f, 50f, emptyList(), 1000f, 1000f)!!
        assertArrayEquals(ObjectMath.upright(400f, 270f, 100f, 80f), up, 0.01f)
        // Tempatnya sudah terisi: yang berikutnya di sebelahnya, berkali-kali tanpa bertumpuk.
        val taken = arrayListOf(FrameMath.boundsOf(q))
        repeat(6) {
            val at = Sprouts.place(q, Elbow.RIGHT, 100f, 80f, 50f, taken, 1000f, 1000f)
            assertNotNull(at)
            val b = FrameMath.boundsOf(at!!)
            assertTrue(taken.none { it[0] < b[2] && it[2] > b[0] && it[1] < b[3] && it[3] > b[1] })
            assertEquals(550f, b[0], 0.01f)
            taken.add(b)
        }
        assertNull(Sprouts.place(ObjectMath.upright(900f, 400f, 100f, 80f), Elbow.RIGHT, 100f, 80f, 50f, emptyList(), 1000f, 1000f))
    }

    @Test fun aLabelStaysAtTheSamePartOfItsLine() {
        val was = floatArrayOf(0f, 0f, 100f, 0f)
        // Garis lurus menjadi siku yang panjangnya 200: tengahnya di sudutnya.
        assertArrayEquals(floatArrayOf(100f, -6f), ShapeLines.carried(was, floatArrayOf(0f, 0f, 100f, 0f, 100f, 100f), 50f, -6f), 0.01f)
        assertArrayEquals(floatArrayOf(100f, 50f), ShapeLines.carried(was, floatArrayOf(0f, 0f, 100f, 0f, 100f, 100f), 75f, 0f), 0.01f)
        assertArrayEquals(floatArrayOf(50f, -6f), ShapeLines.carried(was, was, 50f, -6f), 0.01f)
        assertArrayEquals(floatArrayOf(3f, 4f), ShapeLines.carried(floatArrayOf(0f, 0f, 0f, 0f), floatArrayOf(0f, 0f, 0f, 0f), 3f, 4f), 0.01f)
    }
}
