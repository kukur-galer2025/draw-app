package com.drawpaint.app.cloud

import com.drawpaint.app.data.BrushCodec
import com.drawpaint.app.data.cloud.CloudRole
import com.drawpaint.app.data.cloud.StrokeCodec
import com.drawpaint.app.engine.BrushPresets
import com.drawpaint.app.engine.StampList
import com.drawpaint.app.engine.Stroke
import com.drawpaint.app.engine.StrokeBuilder
import com.drawpaint.app.ui.inviteTokenFrom
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sin

class SyncLogicTest {
    private val token = "Ab3dEf6hIj9kLm2nOp5qRs8tUv1wXy4z"

    @Test fun inviteTokenFromLinks() {
        assertEquals(token, inviteTokenFrom("https://draw.amania.id/i/$token"))
        assertEquals(token, inviteTokenFrom("  https://draw.amania.id/i/$token?x=1  "))
        assertEquals(token, inviteTokenFrom("drawpaint://invite/$token"))
        assertEquals(token, inviteTokenFrom("Ayo menulis bersama: https://draw.amania.id/i/$token"))
        assertEquals(token, inviteTokenFrom(token))
        assertNull(inviteTokenFrom(""))
        assertNull(inviteTokenFrom(null))
        assertNull(inviteTokenFrom("https://draw.amania.id/i/pendek"))
        assertNull(inviteTokenFrom("bukan link"))
    }

    @Test fun roles() {
        assertEquals(CloudRole.EDITOR, CloudRole.of("editor"))
        assertEquals(CloudRole.OWNER, CloudRole.of("owner"))
        assertEquals(CloudRole.VIEWER, CloudRole.of("viewer"))
        assertTrue(CloudRole.EDITOR.canEdit)
        assertFalse(CloudRole.VIEWER.canEdit)
    }

    /** Goresan seperti dari engine: titik stride 5 (x, y, tekanan, tilt, waktu) dan stamp dari StrokeBuilder. */
    private fun makeStroke(n: Int = 120, erase: Boolean = false, tilt: Float = 0f): Stroke {
        val brush = BrushPresets.notePen.copy(color = 0xFF1565C0.toInt(), curve = true, tilt = tilt)
        val seed = 123456789L
        val b = StrokeBuilder(brush, seed)
        val stamps = StampList()
        val pts = FloatArray(n * Stroke.POINT_STRIDE)
        for (i in 0 until n) {
            val x = 100f + i * 3.37f
            val y = 400f + 40f * sin(i / 9f)
            val p = 0.3f + 0.5f * abs(sin(i / 17f))
            pts[i * 5] = x; pts[i * 5 + 1] = y; pts[i * 5 + 2] = p; pts[i * 5 + 3] = 0.8f + i * 0.004f; pts[i * 5 + 4] = i * 8f
            b.addPoint(x, y, p, stamps, pts[i * 5 + 3])
        }
        b.finish(stamps)
        return Stroke("layer-ink", brush, stamps, pts, erase, seed)
    }

    @Test fun strokeCodecRoundTrip() {
        val s = makeStroke()
        // Lewat JSON teks, persis seperti dikirim ke server.
        val wire = JSONObject(StrokeCodec.encode(s, "Tinta").toString())
        val d = StrokeCodec.decode(wire)
        assertNotNull(d); d!!
        assertEquals("layer-ink", d.layerId)
        assertEquals("Tinta", d.layerName)
        assertEquals(s.seed, d.seed)
        assertFalse(d.erase)
        assertEquals(s.brush, d.brush)
        assertEquals(s.points.size / Stroke.POINT_STRIDE * 3, d.points.size)
        for (i in 0 until s.points.size / Stroke.POINT_STRIDE) {
            assertEquals(s.points[i * 5], d.points[i * 3], 0.051f)
            assertEquals(s.points[i * 5 + 1], d.points[i * 3 + 1], 0.051f)
            assertEquals(s.points[i * 5 + 2], d.points[i * 3 + 2], 0.0006f)
        }
        assertTrue(StrokeCodec.decode(JSONObject(StrokeCodec.encode(makeStroke(erase = true), null).toString()))!!.erase)
    }

    /** Perangkat lain menggambar ulang dari payload: hasilnya harus sama dengan goresan asli. */
    @Test fun replayMatchesOriginal() = listOf(0f, 1f).forEach { tilt -> replay(makeStroke(300, tilt = tilt)) }

    private fun replay(s: Stroke) {
        val d = StrokeCodec.decode(JSONObject(StrokeCodec.encode(s, "Tinta").toString()))!!
        // Kemiringan hanya dikirim bila brush-nya memakainya.
        assertEquals(s.brush.tilt > 0f, d.lean != null)
        val b = StrokeBuilder(d.brush, d.seed)
        val replay = StampList()
        var i = 0
        while (i < d.points.size) { b.addPoint(d.points[i], d.points[i + 1], d.points[i + 2], replay, d.lean?.get(i / 3) ?: 0f); i += 3 }
        b.finish(replay)
        // Koordinat dibulatkan 0,1 px: jumlah stamp boleh beda 1-2, posisinya tetap berimpit.
        assertTrue("stamp ${s.stamps.size} vs ${replay.size}", abs(s.stamps.size - replay.size) <= 2)
        val n = minOf(s.stamps.size, replay.size)
        var maxErr = 0f
        for (k in 0 until n) {
            maxErr = maxOf(maxErr, abs(s.stamps.x(k) - replay.x(k)), abs(s.stamps.y(k) - replay.y(k)))
        }
        assertTrue("selisih posisi stamp $maxErr px", maxErr < 1.0f)
    }

    @Test fun payloadFitsServerLimit() {
        // Goresan panjang (±2000 titik) tetap di bawah batas payload op server (64 KB).
        val len = StrokeCodec.encode(makeStroke(2000), "Tinta").toString().length
        assertTrue("payload $len byte", len < 60_000)
    }

    @Test fun brushCodecKeepsAllFields() {
        val all = BrushPresets.all + BrushPresets.notePens + BrushPresets.highlighter
        all.forEach { b -> assertEquals(b.id, b, BrushCodec.fromJson(JSONObject(BrushCodec.toJson(b).toString()))) }
    }
}
