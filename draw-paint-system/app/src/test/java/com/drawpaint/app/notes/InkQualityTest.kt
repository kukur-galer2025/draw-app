package com.drawpaint.app.notes

import com.drawpaint.app.engine.BrushPresets
import com.drawpaint.app.engine.BrushSettings
import com.drawpaint.app.engine.InkCurve
import com.drawpaint.app.engine.InkFilter
import com.drawpaint.app.engine.PressureProfile
import com.drawpaint.app.engine.PressureSense
import com.drawpaint.app.engine.SharpZoom
import com.drawpaint.app.engine.Smoothing
import com.drawpaint.app.engine.StampList
import com.drawpaint.app.engine.Stroke
import com.drawpaint.app.engine.StrokeBuilder
import com.drawpaint.app.engine.VectorStroke
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/** Kurva tinta, penghalus getaran, dan pemakaian tekanan pena. */
class InkQualityTest {
    private val pen = BrushPresets.notePen.copy(curve = true, sizePressure = false)

    private fun draw(brush: BrushSettings, points: List<FloatArray>, seed: Long = 7L): StampList {
        val b = StrokeBuilder(brush, seed)
        val out = StampList()
        points.forEach { b.addPoint(it[0], it[1], it.getOrElse(2) { 0.5f }, out, it.getOrElse(3) { 0f }) }
        b.finish(out)
        return out
    }

    private fun circle(n: Int, r: Float) = (0..n).map { floatArrayOf(100f + r * cos(it * 2 * PI / n).toFloat(), 100f + r * sin(it * 2 * PI / n).toFloat()) }

    private fun maxRadiusError(s: StampList, r: Float) = (0 until s.size).maxOf { abs(hypot(s.x(it) - 100f, s.y(it) - 100f) - r) }

    // ---------------------------------------------------------------- kurva

    /** Lingkaran cepat dari sedikit titik: garis lurus antar titik terlihat bersudut, kurva tetap bulat. */
    @Test fun sparsePointsStayRound() {
        val pts = circle(14, 40f)
        val straight = maxRadiusError(draw(pen.copy(curve = false), pts), 40f)
        val curved = maxRadiusError(draw(pen, pts), 40f)
        assertTrue("lurus $straight", straight > 0.9f)
        assertTrue("kurva $curved", curved < 0.15f)
    }

    @Test fun curvePassesThroughEveryPoint() {
        val pts = listOf(floatArrayOf(0f, 0f), floatArrayOf(20f, 5f), floatArrayOf(28f, 24f), floatArrayOf(60f, 30f), floatArrayOf(61f, 50f))
        val s = draw(pen, pts)
        for (p in pts) assertTrue((0 until s.size).any { hypot(s.x(it) - p[0], s.y(it) - p[1]) < 0.6f })
    }

    /** Huruf bersudut (N, z, tanda centang) tidak dibulatkan dan tidak membentuk simpul. */
    @Test fun sharpCornersStaySharp() {
        val pts = listOf(floatArrayOf(0f, 0f), floatArrayOf(0f, 30f), floatArrayOf(0f, 60f), floatArrayOf(6f, 30f), floatArrayOf(12f, 0f))
        val s = draw(pen, pts)
        for (i in 0 until s.size) assertTrue("melewati ujung: ${s.y(i)}", s.y(i) in -0.6f..60.6f && s.x(i) in -0.6f..12.6f)
    }

    @Test fun controlsOfAStraightLineStayOnIt() {
        val c = FloatArray(4)
        InkCurve.controls(0f, 0f, 10f, 0f, 30f, 0f, 35f, 0f, c)
        assertEquals(0f, c[1], 1e-4f); assertEquals(0f, c[3], 1e-4f)
        assertTrue(c[0] in 10f..30f && c[2] in c[0]..30f)
        assertEquals(1, InkCurve.pieces(10f, 0f, 30f, 0f, c))
    }

    /** Yang tampil saat menulis harus sama persis dengan yang disimpan dan digambar ulang. */
    @Test fun liveStampsEqualRebuiltStamps() {
        val brush = BrushPresets.notePencil.copy(curve = true, tilt = 1f, scatter = 0.1f, sizeJitter = 0.2f)
        val pts = (0 until 90).map { floatArrayOf(20f + it * 2.3f, 60f + 25f * sin(it / 5f), 0.3f + 0.3f * sin(it / 9f), 0.7f + it * 0.006f) }
        val live = StampList()
        val b = StrokeBuilder(brush, 99L)
        // Ekor pratinjau dibuat dari salinan setiap kali, dan tidak boleh mengubah goresannya.
        for (p in pts) {
            b.addPoint(p[0], p[1], p[2], live, p[3])
            b.copy().also { g -> val t = StampList(); g.addPoint(p[0] + 4f, p[1] + 3f, p[2], t); g.finish(t) }
        }
        b.finish(live)
        val flat = FloatArray(pts.size * Stroke.POINT_STRIDE)
        pts.forEachIndexed { i, p -> flat[i * 5] = p[0]; flat[i * 5 + 1] = p[1]; flat[i * 5 + 2] = p[2]; flat[i * 5 + 3] = p[3]; flat[i * 5 + 4] = i * 4f }
        val saved = VectorStroke(brush, flat, 99L).stamps()
        assertEquals(live.size, saved.size)
        assertArrayEquals(live.data.copyOf(live.size * StampList.STRIDE), saved.data.copyOf(saved.size * StampList.STRIDE), 0f)
    }

    /** Tulisan dari versi lama tidak punya tanda kurva: bentuknya harus tetap seperti dulu. */
    @Test fun oldStrokesKeepTheirShape() {
        val pts = circle(12, 30f)
        val s = draw(pen.copy(curve = false), pts)
        var i = 0
        for (k in 1 until pts.size) {
            val (ax, ay) = pts[k - 1]; val (bx, by) = pts[k]
            while (i < s.size) {
                val d = abs((s.x(i) - ax) * (by - ay) - (s.y(i) - ay) * (bx - ax)) / hypot(bx - ax, by - ay)
                val t = ((s.x(i) - ax) * (bx - ax) + (s.y(i) - ay) * (by - ay)) / ((bx - ax) * (bx - ax) + (by - ay) * (by - ay))
                if (t > 1.0001f) break
                assertTrue("stamp $i keluar dari garis lurus: $d", d < 0.01f)
                i++
            }
        }
        assertEquals(s.size, i)
    }

    @Test fun dotsAndTinyMarksSurvive() {
        // Titik: pena turun dengan tekanan yang masih kecil, lalu ditekan di tempat.
        val brush = BrushPresets.noteBrushPen.copy(curve = true)
        val dot = draw(brush, listOf(floatArrayOf(10f, 10f, 0.05f), floatArrayOf(10.1f, 10f, 0.3f), floatArrayOf(10.1f, 10.1f, 0.6f), floatArrayOf(10f, 10f, 0.2f)))
        assertTrue(dot.size >= 1)
        val widest = (0 until dot.size).maxOf { dot.r(it) }
        assertEquals(brush.radiusFor(0.6f), widest, 0.05f)
        // Koma sepanjang 1 mm.
        val comma = draw(pen, listOf(floatArrayOf(10f, 10f), floatArrayOf(11f, 13f), floatArrayOf(9f, 17f)))
        assertTrue(comma.size > 10)
        assertEquals(17f, comma.y(comma.size - 1), 0.6f)
        // Ketukan ringan setebal garis biasa; pensil menumpuk beberapa kali supaya tidak samar, brush lukis tidak berubah.
        for (b in BrushPresets.notePens) {
            val tap = draw(b.copy(curve = true), listOf(floatArrayOf(5f, 5f, 0.08f)))
            assertTrue("${b.id}: ${tap.size} stamp", tap.size in 2..11)
            assertEquals(b.id, b.radiusFor(0.5f), (0 until tap.size).maxOf { tap.r(it) }, 1e-3f)
            assertTrue(b.id, (0 until tap.size).all { tap.x(it) == 5f && tap.y(it) == 5f })
        }
        val airbrush = BrushPresets.all.first { !it.dots }
        assertEquals(1, draw(airbrush.copy(curve = true, scatter = 0f), listOf(floatArrayOf(5f, 5f, 0.08f))).size)
        // Goresan yang sudah berjalan tidak mendapat titik tambahan di ujungnya.
        val line = StrokeBuilder(pen, 7L); val out = StampList()
        line.addPoint(0f, 0f, 0.5f, out); line.addPoint(20f, 0f, 0.5f, out); line.finish(out)
        val before = out.size
        line.finish(out)
        assertEquals(before, out.size)
    }

    @Test fun boxCoversTheCurveAndTheShadingWidth() {
        val pts = listOf(floatArrayOf(0f, 0f, 1f, 0f), floatArrayOf(60f, 0f, 1f, 1.3f), floatArrayOf(110f, 70f, 1f, 1.3f), floatArrayOf(40f, 140f, 1f, 0.2f))
        val brush = BrushPresets.notePencil.copy(curve = true, tilt = 1f)
        val flat = FloatArray(pts.size * 5)
        pts.forEachIndexed { i, p -> p.copyInto(flat, i * 5) }
        val v = VectorStroke(brush, flat, 3L)
        val b = v.box!!
        val s = v.stamps()
        for (i in 0 until s.size) {
            val r = s.r(i)
            assertTrue(s.x(i) - r >= b[0] && s.y(i) - r >= b[1] && s.x(i) + r <= b[2] && s.y(i) + r <= b[3])
        }
    }

    // ---------------------------------------------------------------- pena berbeda

    @Test fun tiltShadesOnlyWhenThePenLiesDown() {
        val p = BrushPresets.notePencil.copy(tilt = 1f)
        assertEquals(p.radiusFor(0.5f), p.radiusFor(0.5f, 0.7f), 0f)
        assertTrue(p.radiusFor(0.5f, 1.25f) > p.radiusFor(0.5f) * 5f)
        assertTrue(p.alphaFor(0.5f, 1.25f) < p.alphaFor(0.5f) * 0.6f)
        assertEquals(BrushPresets.notePen.radiusFor(0.5f), BrushPresets.notePen.radiusFor(0.5f, 1.4f), 0f)
    }

    // ---------------------------------------------------------------- penghalus

    /** Jarak titik hasil dari garis sebenarnya, untuk garis lurus berkecepatan [speed] mm/detik dengan getaran [noise] mm. */
    private fun jitterAndLag(level: Smoothing, speed: Float, noise: Float): Pair<Float, Float> {
        val f = InkFilter().also { it.level = level; it.pxPerMm = 10f }
        var worst = 0f
        var lag = 0f
        f.reset(0f, 0f, 0.5f, 0L)
        for (i in 1..240) {
            val t = i * 4L
            val x = speed * 10f * t / 1000f
            f.feed(x, noise * 10f * if (i % 2 == 0) 1f else -1f, 0.5f, t)
            if (i > 40) { worst = max(worst, abs(f.y) / 10f); lag = max(lag, (x - f.x) / 10f) }
        }
        return worst to lag
    }

    @Test fun smoothingRemovesTremorButNotSpeed() {
        val (offJitter, offLag) = jitterAndLag(Smoothing.OFF, 10f, 0.05f)
        assertEquals(0.05f, offJitter, 1e-3f); assertEquals(0f, offLag, 1e-3f)
        val (slowJitter, _) = jitterAndLag(Smoothing.LOW, 10f, 0.05f)
        assertTrue("getaran pelan $slowJitter", slowJitter < 0.03f)
        // Tulisan cepat: tertinggal kurang dari setengah milimeter sebelum ekor pratinjau menutupinya.
        val (_, fastLag) = jitterAndLag(Smoothing.LOW, 200f, 0f)
        assertTrue("tertinggal $fastLag mm", fastLag < 0.5f)
        val strong = Smoothing.entries.map { jitterAndLag(it, 10f, 0.05f).first }
        assertEquals(strong.sortedDescending(), strong)
    }

    @Test fun filterStartsExactlyWhereThePenLands() {
        val f = InkFilter()
        f.reset(123.4f, 56.7f, 0.2f, 1000L)
        assertEquals(123.4f, f.x, 0f); assertEquals(56.7f, f.y, 0f); assertEquals(0.2f, f.p, 0f)
        // Dua titik dengan waktu yang sama tidak boleh menghasilkan angka tak hingga.
        f.feed(124f, 57f, 0.3f, 1000L)
        assertTrue(f.x.isFinite() && f.x in 123.4f..124f)
    }

    // ---------------------------------------------------------------- tekanan

    @Test fun constantPressureIsTreatedAsNoPressure() {
        val s = PressureSense()
        assertTrue(s.live)
        repeat(239) { assertFalse(s.observe(1f)) }
        assertTrue("kesimpulan berubah sekali", s.observe(1f))
        assertFalse(s.live)
        assertFalse(s.observe(1f))
        // Ternyata bisa berubah: dipakai lagi.
        assertTrue(s.observe(0.4f)); assertTrue(s.live)
    }

    @Test fun realPressureIsRecognisedAtOnce() {
        val s = PressureSense()
        s.observe(0.10f)
        assertTrue(s.observe(0.18f))
        assertEquals(true, s.varies)
        assertFalse(PressureSense(known = false).live)
    }

    @Test fun pressurePresets() {
        val mid = PressureProfile.presets.filter { !it.fixed }.map { it.map(0.4f) }
        assertTrue("ringan paling tebal, kuat paling tipis: $mid", mid[0] > mid[1] && mid[1] > mid[2])
        for (p in PressureProfile.presets) { assertEquals(0f, p.map(0f), 1e-4f); assertEquals(1f, p.map(1f), 1e-4f) }
        assertEquals(1, PressureProfile.presets.count { it.fixed })
        val calibrated = PressureProfile("x", "Pena saya", min = 0.1f, max = 0.6f)
        assertEquals(0.5f, calibrated.map(0.35f), 1e-4f)
        assertEquals(1f, calibrated.map(0.9f), 1e-4f)
    }

    // ---------------------------------------------------------------- area gambar goresan tembus pandang

    @Test fun pixelBoxCoversTheStroke() {
        // Proyeksi dokumen ke layar buram (y dibalik) dan ke layar yang di-zoom.
        val m = FloatArray(16)
        m[0] = 2f / 200; m[5] = -2f / 100; m[12] = -1f; m[13] = 1f; m[15] = 1f
        val b = SharpZoom.pixelBox(floatArrayOf(10f, 30f, 30f, 40f), m, 200, 100)
        assertTrue("${b.toList()}", b[0] in 9..10 && b[1] in 59..60 && b[0] + b[2] in 30..31 && b[1] + b[3] in 70..71)
        assertArrayEquals(intArrayOf(0, 0, 200, 100), SharpZoom.pixelBox(floatArrayOf(-50f, -50f, 900f, 900f), m, 200, 100))
        assertEquals(0, SharpZoom.pixelBox(floatArrayOf(300f, 10f, 400f, 20f), m, 200, 100)[2])
    }
}
