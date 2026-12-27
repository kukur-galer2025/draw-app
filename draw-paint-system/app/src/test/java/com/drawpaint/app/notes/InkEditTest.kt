package com.drawpaint.app.notes

import com.drawpaint.app.data.cloud.InkOps
import com.drawpaint.app.data.cloud.StrokeCodec
import com.drawpaint.app.engine.BrushPresets
import com.drawpaint.app.engine.InkChange
import com.drawpaint.app.engine.InkCut
import com.drawpaint.app.engine.InkHit
import com.drawpaint.app.engine.PenGestures
import com.drawpaint.app.engine.StrokeKey
import com.drawpaint.app.engine.VectorEdit
import com.drawpaint.app.engine.VectorStroke
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

/** Piksel per mm halaman 200 dpi, seperti buku catatan sungguhan. */
private const val MM = 7.87f

class InkEditTest {
    private var seed = 100L

    /** Goresan dari titik x-y (mm), digeser ke (ox, oy) mm; tekanan = urutan titik supaya interpolasinya bisa diperiksa. */
    private fun stroke(xy: List<Pair<Float, Float>>, ox: Float = 0f, oy: Float = 0f, size: Float = 4f, ms: Float = 6f) = VectorStroke(
        BrushPresets.notePen.copy(size = size),
        FloatArray(xy.size * 5) { i ->
            val (x, y) = xy[i / 5]
            when (i % 5) { 0 -> (x + ox) * MM; 1 -> (y + oy) * MM; 2 -> (i / 5) / 10f; 3 -> 0f; else -> (i / 5) * ms }
        }, seed++, false,
    )

    private fun line(x0: Float, y0: Float, x1: Float, y1: Float) = stroke(listOf(x0 to y0, x1 to y1))

    /** Titik rapat di sepanjang polyline (mm), seperti pen yang bergerak. */
    private fun path(vararg p: Pair<Float, Float>, step: Float = 0.5f): List<Pair<Float, Float>> {
        val out = arrayListOf(p[0])
        for (i in 1 until p.size) {
            val (x0, y0) = p[i - 1]; val (x1, y1) = p[i]
            val n = maxOf(1, (hypot(x1 - x0, y1 - y0) / step).toInt())
            for (k in 1..n) out.add(x0 + (x1 - x0) * k / n to y0 + (y1 - y0) * k / n)
        }
        return out
    }

    private fun jitter(p: List<Pair<Float, Float>>, amount: Float, r: Random) =
        p.map { it.first + (r.nextFloat() - 0.5f) * amount to it.second + (r.nextFloat() - 0.5f) * amount }

    private fun circle(rx: Float, ry: Float, from: Float = 0f, turns: Float = 1f, n: Int = 60) =
        (0..n).map { val a = from + it * turns * 2f * PI.toFloat() / n; rx * cos(a) to ry * sin(a) }

    /** Huruf kira-kira: satu kata tulisan sambung selebar [w] mm setinggi 3 mm. */
    private fun word(w: Float, ox: Float, oy: Float, r: Random = Random(1), scale: Float = 1f): VectorStroke {
        val p = ArrayList<Pair<Float, Float>>()
        var x = 0f
        while (x * scale < w) { p.addAll(path(x to 0f, x + 0.8f to -3f, x + 1.4f to -0.3f, x + 2.2f to 0f, step = 0.4f)); x += 2.2f }
        return stroke(jitter(p.map { it.first * scale to it.second * scale }, 0.2f, r), ox, oy)
    }

    /** Coretan bolak-balik mendatar selebar [w], turun total [h], sebanyak [passes] lintasan, digoreskan cepat. */
    private fun zigzag(w: Float, h: Float, passes: Int, ox: Float, oy: Float, r: Random = Random(3)): VectorStroke {
        val pts = (0..passes).map { (if (it % 2 == 0) 0f else w) to h * it / passes }
        return stroke(jitter(path(*pts.toTypedArray()), 0.3f, r), ox, oy, ms = 2f)
    }

    /** Coretan tegak setinggi [h] yang maju [pitch] mm tiap lintasan; [ms] per setengah milimeter. */
    private fun upright(h: Float, pitch: Float, passes: Int, ox: Float, oy: Float, ms: Float = 2f) =
        stroke(jitter(path(*(0..passes).map { it * pitch to (if (it % 2 == 0) 0f else h) }.toTypedArray()), 0.3f, Random(5)), ox, oy, ms = ms)

    // ---------------------------------------------------------------- penghapus

    @Test fun eraserHitsTheMiddleOfAStraightLineThatHasOnlyTwoPoints() {
        val s = line(10f, 20f, 110f, 20f)
        val r = 1.5f * MM
        assertTrue(InkHit.touches(s, 60f * MM, 20f * MM, 60f * MM, 20f * MM, r))
        // Pen bergerak cepat melintasi garis: kedua titiknya jauh dari garis, tapi jalurnya memotong.
        assertTrue(InkHit.touches(s, 60f * MM, 10f * MM, 61f * MM, 30f * MM, r))
        assertFalse(InkHit.touches(s, 60f * MM, 26f * MM, 80f * MM, 26f * MM, r))
        assertFalse(InkHit.touches(s, 130f * MM, 20f * MM, 130f * MM, 20f * MM, r))
    }

    @Test fun partialEraseCutsTheLineAtTheEdgeOfTheTip() {
        val s = line(10f, 20f, 110f, 20f)
        val radius = 2f * MM
        val parts = InkCut.cut(s, 60f * MM, 20f * MM, 60f * MM, 20f * MM, radius)!!
        assertEquals(2, parts.size)
        val edge = radius + s.brush.size * 0.35f
        assertEquals(10f * MM, parts[0].points[0], 0.01f)
        assertEquals(60f * MM - edge, parts[0].points[5], 0.5f)
        assertEquals(60f * MM + edge, parts[1].points[0], 0.5f)
        assertEquals(110f * MM, parts[1].points[parts[1].points.size - 5], 0.01f)
        // Tekanan dan waktu di titik potong diinterpolasi: tidak ada lonjakan tebal di ujung potongan.
        assertEquals(0.1f * (60f * MM - edge - 10f * MM) / (100f * MM), parts[0].points[7], 0.002f)
        assertTrue(parts.all { it.seed == s.seed && it.brush == s.brush })
        assertNull(InkCut.cut(s, 60f * MM, 40f * MM, 70f * MM, 40f * MM, radius))
    }

    @Test fun partialEraseMatchesAPointByPointCheck() {
        val r = Random(42)
        repeat(300) {
            val s = stroke((0 until 12).map { r.nextFloat() * 40f to r.nextFloat() * 40f })
            val ax = r.nextFloat() * 40f * MM; val ay = r.nextFloat() * 40f * MM
            val bx = ax + (r.nextFloat() - 0.5f) * 12f * MM; val by = ay + (r.nextFloat() - 0.5f) * 12f * MM
            val radius = (0.5f + r.nextFloat() * 4f) * MM
            val reach = radius + s.brush.size * 0.35f
            val parts = InkCut.cut(s, ax, ay, bx, by, radius)
            // Semua sisa potongan di luar ujung penghapus.
            parts?.forEach { p ->
                val inside = InkHit.fraction(p.points, 2f) { x, y -> InkHit.pointSegment(x, y, ax, ay, bx, by) < reach - 0.6f }
                assertEquals(0f, inside, 0f)
            }
            // Panjang yang tersisa = panjang bagian goresan di luar ujung penghapus.
            val total = InkHit.length(s.points)
            val outside = total * InkHit.fraction(s.points, 0.5f) { x, y -> InkHit.pointSegment(x, y, ax, ay, bx, by) > reach }
            val left = parts?.sumOf { InkHit.length(it.points).toDouble() }?.toFloat() ?: total
            assertEquals(outside, left, total * 0.02f + 6f)
        }
    }

    @Test fun erasingADotRemovesIt() {
        val dot = stroke(listOf(5f to 5f))
        assertEquals(emptyList<VectorStroke>(), InkCut.cut(dot, 5f * MM, 5f * MM, 5f * MM, 5f * MM, MM))
        assertTrue(InkHit.touches(dot, 5f * MM, 5f * MM, 5f * MM, 5f * MM, MM))
    }

    // ---------------------------------------------------------------- coret untuk menghapus

    @Test fun scribbleOverAWordErasesOnlyThatWord() {
        val target = word(20f, 30f, 50f); val next = word(20f, 62f, 50f); val below = word(20f, 30f, 60f)
        val s = zigzag(23f, 5f, 8, 28.5f, 45.8f)
        assertEquals(listOf(target), PenGestures.scribbled(s.points, listOf(target, next, below), MM))
        // Coretan tegak dan miring juga dikenali.
        assertEquals(listOf(target), PenGestures.scribbled(upright(9f, 2.2f, 10, 29f, 44f).points, listOf(target, next, below), MM))
    }

    @Test fun aLineOrHighlightIsErasedByScribblingOverIt() {
        val line = line(30f, 50f, 70f, 50f)
        assertEquals(listOf(line), PenGestures.scribbled(upright(7f, 1.4f, 30, 29f, 46.5f).points, listOf(line), MM))
        val highlight = stroke(path(30f to 50f, 70f to 50f), size = 5f * MM)
        assertEquals(listOf(highlight), PenGestures.scribbled(upright(8f, 1.4f, 30, 29f, 46f).points, listOf(highlight), MM))
    }

    @Test fun writingOverExistingInkKeepsIt() {
        // Menulis di atas stabilo.
        val highlight = stroke(path(28f to 48.5f, 60f to 48.5f), size = 5f * MM)
        assertEquals(emptyList<VectorStroke>(), PenGestures.scribbled(word(30f, 29f, 50f).points, listOf(highlight), MM))
        // Menebalkan tulisan sambung yang besar dengan menulisnya sekali lagi di tempat yang sama.
        val big = word(40f, 30f, 60f, Random(1), scale = 2f)
        assertEquals(emptyList<VectorStroke>(), PenGestures.scribbled(word(40f, 30.2f, 60.1f, Random(6), scale = 2f).points, listOf(big), MM))
        // Menimpa huruf n dengan m.
        val n = stroke(path(0f to 3f, 0f to 0f, 0.1f to 2f, 1.5f to 0f, 1.6f to 3f, step = 0.3f), 40f, 40f)
        val m = stroke(path(0f to 3f, 0f to 0f, 0.1f to 2f, 1.1f to 0f, 1.2f to 3f, 1.3f to 2f, 2.3f to 0f, 2.4f to 3f, step = 0.3f), 40f, 40f)
        assertEquals(emptyList<VectorStroke>(), PenGestures.scribbled(m.points, listOf(n), MM))
    }

    @Test fun drawingAWaveOverAnAxisKeepsTheAxis() {
        val axis = line(20f, 60f, 90f, 60f)
        // Sinus rapat setinggi 20 mm, periode 8 mm, digambar pelan.
        val wave = stroke((0..900).map { 22f + it * 0.07f to 60f + 10f * sin(it * 0.07f * 2f * PI.toFloat() / 8f) }, ms = 5f)
        assertEquals(emptyList<VectorStroke>(), PenGestures.scribbled(wave.points, listOf(axis), MM))
        // Gelombang segitiga renggang.
        assertEquals(emptyList<VectorStroke>(), PenGestures.scribbled(upright(16f, 5f, 12, 24f, 52f, ms = 6f).points, listOf(axis), MM))
    }

    @Test fun ordinaryWritingIsNotAScribble() {
        val r = Random(9)
        // Tulisan sambung, huruf m/w berulang, gelombang, garis zigzag renggang, spiral, dan kotak centang.
        val writing = listOf(
            word(40f, 0f, 0f, r), word(12f, 0f, 0f, r),
            stroke(path(0f to 0f, 1f to -3f, 2f to 0f, 3f to -3f, 4f to 0f)),
            stroke(path(0f to 0f, 1.5f to 3f, 3f to 0f, 4.5f to 3f, 6f to 0f, 7.5f to 3f, 9f to 0f)),
            stroke((0..120).map { it * 0.5f to 3f * sin(it * 0.35f) }),
            stroke((0..150).map { val a = it * 0.15f; a * 0.6f * cos(a) to a * 0.6f * sin(a) }),
            stroke(path(0f to 3f, 2f to 6f, 9f to -4f)),
            stroke(path(0f to 0f, 30f to 0f, 30f to 20f, 0f to 20f, 0f to 0f)),
        )
        writing.forEachIndexed { i, w -> assertNull("tulisan ke-$i dianggap coretan", PenGestures.scribble(w.points, MM)) }
    }

    @Test fun shadingABoxKeepsItsOutlineAndShadingTwiceKeepsBoth() {
        val box = stroke(path(0f to 0f, 24f to 0f, 24f to 10f, 0f to 10f, 0f to 0f), 30f, 30f)
        val shade = zigzag(22.6f, 8.6f, 12, 30.7f, 30.7f)
        assertNotNull(PenGestures.scribble(shade.points, MM))
        assertEquals(emptyList<VectorStroke>(), PenGestures.scribbled(shade.points, listOf(box), MM))
        val again = zigzag(22f, 8f, 13, 31f, 31f, Random(8))
        assertEquals(emptyList<VectorStroke>(), PenGestures.scribbled(again.points, listOf(box, shade), MM))
    }

    // ---------------------------------------------------------------- lingkari untuk memilih

    @Test fun loopAroundWritingIsRecognised() {
        val w = word(18f, 40f, 40f); val far = word(18f, 40f, 60f)
        // Bulat, lonjong satu baris, kurang sedikit menutup, dan ujungnya bertumpuk.
        for (loop in listOf(circle(14f, 9f), circle(16f, 4.5f), circle(14f, 8f, turns = 0.95f), circle(14f, 8f, from = 1f, turns = 1.12f))) {
            val s = stroke(jitter(loop, 0.3f, Random(2)), 50f, 38.5f)
            val poly = PenGestures.loop(s.points, MM)
            assertNotNull(poly)
            assertEquals(listOf(w), PenGestures.enclosed(poly!!, listOf(w, far, s), MM) { it === s })
            assertTrue(PenGestures.contains(poly, 50f * MM, 38f * MM))
            assertFalse(PenGestures.contains(poly, 50f * MM, 60f * MM))
        }
    }

    @Test fun lettersAndOpenCurvesAreNotLoops() {
        val shapes = listOf(
            stroke(circle(1.6f, 2f)),                                     // huruf o
            stroke(circle(12f, 9f, turns = 0.6f)),                        // busur terbuka
            stroke(path(0f to 0f, 40f to 0f)),                            // garis
            stroke((0..160).map { val a = it * PI.toFloat() / 40f; 10f * sin(a) to 6f * sin(2 * a) }), // angka 8
            word(30f, 0f, 0f), zigzag(20f, 6f, 9, 0f, 0f),
        )
        shapes.forEachIndexed { i, s -> assertNull("bentuk ke-$i dianggap lingkaran", PenGestures.loop(s.points, MM)) }
    }

    // ---------------------------------------------------------------- sinkron

    @Test fun removedStrokesAreFoundAgainOnAnotherDevice() {
        val a = word(10f, 5f, 5f); val b = word(10f, 5f, 15f)
        val parts = InkCut.cut(b, 10f * MM, 14f * MM, 10f * MM, 14f * MM, MM)!!
        val change = InkChange("L1", "Tinta", listOf(b), parts)
        assertTrue(InkOps.fits(change))
        val ops = InkOps.encode(change).map { (t, p) -> t to JSONObject(p.toString()) }
        assertEquals(listOf("stroke.remove") + parts.map { "stroke.add" }, ops.map { it.first })

        // Perangkat lain menerima goresannya lewat op juga: koordinatnya sudah dibulatkan.
        fun received(s: VectorStroke): VectorStroke {
            val d = StrokeCodec.decode(JSONObject(StrokeCodec.encode("L1", "Tinta", s.brush, s.points, false, s.seed).toString()))!!
            return VectorStroke(d.brush, FloatArray(d.points.size / 3 * 5) { i -> if (i % 5 < 3) d.points[i / 5 * 3 + i % 5] else 0f }, d.seed, false)
        }
        val removal = StrokeCodec.decodeRemoval(ops[0].second)!!
        assertEquals("Tinta", removal.layerName)
        val theirs = listOf(received(a), received(b))
        assertEquals(listOf(theirs[1]), theirs.filter { s -> removal.keys.any { it.matches(s) } })
        // Potongan punya benih yang sama tapi penanda berbeda, jadi menghapus satu potongan tidak menghapus yang lain.
        val first = StrokeKey.of(parts[0])!!
        assertTrue(first.matches(received(parts[0])))
        assertFalse(first.matches(received(parts[1])))
    }

    @Test fun hugeChangesAreSentAsAPageInstead() {
        val many = List(61) { line(0f, it.toFloat(), 5f, it.toFloat()) }
        assertFalse(InkOps.fits(InkChange("L1", "Tinta", many, many)))
        assertTrue(InkOps.fits(InkChange("L1", "Tinta", many, emptyList())))
        val keys = InkOps.encode(InkChange("L1", "Tinta", List(1700) { line(0f, it / 10f, 5f, it / 10f) }, emptyList()))
        assertEquals(3, keys.size)
        assertTrue(keys.all { it.second.toString().length < 60_000 })
    }

    @Test fun undoDoesNotBringBackAStrokeAColleagueErased() {
        val a = line(0f, 0f, 5f, 0f); val b = line(0f, 5f, 5f, 5f); val c = line(0f, 9f, 5f, 9f)
        val undo = com.drawpaint.app.engine.UndoManager(releaseLayer = {})
        undo.push(VectorEdit("L1", listOf(a)))
        undo.push(VectorEdit("L1", listOf(a, b)))
        val key = StrokeKey.of(a)!!
        undo.patchVectorSnapshots("L1", listOf(c)) { key.matches(it) }
        assertEquals(listOf(b, c), (undo.popUndo() as VectorEdit).strokes)
        assertEquals(listOf(c), (undo.popUndo() as VectorEdit).strokes)
    }

    @Test fun droppingTheLoopLeavesTheRestOfTheHistory() {
        val a = line(0f, 0f, 5f, 0f)
        val undo = com.drawpaint.app.engine.UndoManager(releaseLayer = {})
        undo.push(VectorEdit("L1", emptyList())); undo.push(VectorEdit("L1", listOf(a)))
        assertFalse(undo.dropLast { it is VectorEdit && it.layerId == "L2" })
        assertTrue(undo.dropLast { it is VectorEdit && it.strokes == listOf(a) })
        assertEquals(emptyList<VectorStroke>(), (undo.popUndo() as VectorEdit).strokes)
        assertFalse(undo.canUndo)
    }

    @Test fun fractionMeasuresLengthNotPoints() {
        // Sembilan titik berdempetan di kiri, satu titik jauh di kanan: hampir seluruh panjangnya di kanan.
        val s = stroke((0 until 9).map { it * 0.1f to 0f } + (50f to 0f))
        val left = InkHit.fraction(s.points, 2f) { x, _ -> x < 5f * MM }
        assertTrue(abs(left - 0.1f) < 0.03f)
    }
}
