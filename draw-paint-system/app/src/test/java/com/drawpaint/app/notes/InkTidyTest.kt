package com.drawpaint.app.notes

import com.drawpaint.app.data.InkTidy
import com.drawpaint.app.engine.BrushPresets
import com.drawpaint.app.engine.PageObject
import com.drawpaint.app.engine.VectorStroke
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

/** Tulisan buatan di halaman 200 dpi: huruf kecil setinggi [X] px, huruf berekor turun sampai [TAIL] px di bawah garis dasar. */
class InkTidyTest {
    private var seed = 1L
    private val X = 24f
    private val TAIL = 20f

    private fun ink(xy: List<Pair<Float, Float>>) = VectorStroke(
        BrushPresets.notePen, FloatArray(xy.size * 5) { i -> val (x, y) = xy[i / 5]; when (i % 5) { 0 -> x; 1 -> y; 2 -> 0.5f; 3 -> 0f; else -> i.toFloat() } }, seed++,
    )

    /** Satu huruf di garis dasar (0, 0): o bulat, l tinggi, g berekor. */
    private fun letter(kind: Char): List<Pair<Float, Float>> = when (kind) {
        'l' -> (0..10).map { 8f to -2f * X + 2f * X * it / 10f }
        'g' -> loop() + (0..10).map { X * 0.8f to -X + (X + TAIL) * it / 10f }
        else -> loop()
    }
    private fun loop() = (0..16).map { val a = it / 16f * 2 * PI.toFloat(); (X * 0.4f + X * 0.4f * sin(a)) to (-X / 2f - X / 2f * cos(a)) }

    /** Satu baris: tiap huruf satu goresan. Garis dasarnya mulai di ([x], [y]) dan naik-turun sebesar [slope]. */
    private fun line(x: Float, y: Float, words: String, slope: Float = 0f, lift: (Int) -> Float = { 0f }): List<VectorStroke> {
        val out = ArrayList<VectorStroke>()
        var at = 0f; var word = 0
        for (c in words) {
            if (c == ' ') { at += X * 1.2f; word++; continue }
            // Garis dasarnya miring dan tiap huruf ikut berputar, seperti menulis di kertas yang dimiringkan.
            out.add(ink(letter(c).map { (dx, dy) -> (x + at + dx - dy * slope) to (y + (at + dx) * slope + dy + lift(word)) }))
            at += X
        }
        return out
    }

    /** Satu kata sambung dalam satu goresan. */
    private fun cursive(x: Float, y: Float, word: String): VectorStroke {
        val out = ArrayList<Pair<Float, Float>>()
        word.forEachIndexed { i, c ->
            val ox = x + i * X
            out.add(ox to y - X * 0.4f)
            letter(c).forEach { (dx, dy) -> out.add(ox + dx to y + dy) }
            out.add(ox + X * 0.9f to y - X * 0.3f)
        }
        return ink(out)
    }

    private fun VectorStroke.xs() = points.indices.filter { it % 5 == 0 }.map { points[it] }
    private fun VectorStroke.ys() = points.indices.filter { it % 5 == 1 }.map { points[it] }
    private fun apply(ink: List<VectorStroke>, plan: Map<VectorStroke, VectorStroke>) = ink.map { plan[it] ?: it }
    /** Garis dasar huruf-huruf tanpa ekor. */
    private fun bases(ink: List<VectorStroke>) = ink.filter { it.points.size == 17 * 5 }.map { it.ys().max() }
    private fun spread(v: List<Float>) = v.max() - v.min()
    private fun base(ink: List<VectorStroke>) = bases(ink).sorted().let { it[it.size / 2] }

    @Test fun slantedLineBecomesLevel() {
        for (slope in listOf(0.09f, -0.13f, 0.02f)) {
            val ink = line(120f, 500f, "oolo gooo olgo ooooo oloo", slope)
            assertTrue(spread(bases(ink)) > 8f)
            val after = apply(ink, InkTidy.plan(ink))
            assertTrue("$slope: ${spread(bases(after))}", spread(bases(after)) < 2f)
        }
    }

    @Test fun lettersKeepTheirShape() {
        val ink = line(120f, 500f, "oolo gooo olgo ooooo", 0.1f)
        val plan = InkTidy.plan(ink)
        assertEquals(ink.size, plan.size)
        for ((a, b) in plan) {
            assertEquals(a.points.size, b.points.size)
            assertEquals(a.seed, b.seed)
            for (i in 5 until a.points.size step 5) {
                fun step(s: VectorStroke) = hypot(s.points[i] - s.points[i - 5], s.points[i + 1] - s.points[i - 4])
                assertEquals(step(a), step(b), 0.02f)
                assertEquals(a.points[i + 2], b.points[i + 2], 0f)
                assertEquals(a.points[i + 4], b.points[i + 4], 0f)
            }
        }
    }

    @Test fun tidyWritingIsLeftAlone() {
        val ink = (0 until 6).flatMap { line(120f, 300f + it * 70f, "oolo gooo olgo ooooo") }
        assertTrue(InkTidy.plan(ink).isEmpty())
        assertTrue(InkTidy.plan(emptyList()).isEmpty())
    }

    @Test fun unevenSpacingIsEvenedOutBetweenFirstAndLast() {
        val ys = listOf(300f, 384f, 446f, 533f, 590f, 680f)
        val rows = ys.map { line(120f, it, "oolo gooo olgo ooooo") }
        val plan = InkTidy.plan(rows.flatten())
        val now = rows.map { base(apply(it, plan)) }
        assertEquals(ys.first(), now.first(), 1f)
        assertEquals(ys.last(), now.last(), 1f)
        now.zipWithNext { a, b -> assertEquals(76f, b - a, 1.5f) }
    }

    @Test fun emptyLinesAndOtherGapsStay() {
        // Baris ketiga kosong; judul di atas berjarak lebih jauh.
        val ys = listOf(300f, 372f, 519f, 588f, 662f)
        val rows = ys.map { line(120f, it, "oolo gooo olgo ooooo") }
        val now = InkTidy.plan(rows.flatten()).let { p -> rows.map { base(apply(it, p)) } }
        assertEquals(2f, (now[2] - now[1]) / (now[1] - now[0]), 0.05f)
        val apart = listOf(300f, 410f, 480f, 550f).map { line(120f, it, "oolo gooo olgo ooooo") }
        val kept = InkTidy.plan(apart.flatten()).let { p -> apart.map { base(apply(it, p)) } }
        assertEquals(110f, kept[1] - kept[0], 1f)
    }

    @Test fun lineStartsAreAlignedButIndentsStay() {
        val xs = listOf(120f, 131f, 114f, 240f, 126f)
        val rows = xs.mapIndexed { i, x -> line(x, 300f + i * 70f, "oolo gooo olgo ooooo") }
        val plan = InkTidy.plan(rows.flatten())
        val left = rows.map { r -> apply(r, plan).minOf { it.xs().min() } }
        assertTrue("$left", spread(left.filterIndexed { i, _ -> i != 3 }) < 1.5f)
        assertEquals(240f, left[3], 1f)
    }

    @Test fun linesAreNotPushedOffThePage() {
        val long = "oolo gooo olgo ooooo oooo oolo"
        val rows = listOf(100f, 118f, 118f).mapIndexed { i, x -> line(x, 300f + i * 70f, long) }
        val right = rows[0].maxOf { it.xs().max() }
        val after = apply(rows[0], InkTidy.plan(rows.flatten(), width = right + 4f))
        assertTrue(after.maxOf { it.xs().max() } <= right + 4.01f)
    }

    @Test fun centeredTitlesKeepTheirPlace() {
        val rows = listOf("oooooooo", "ooooooo", "oooooooo").mapIndexed { i, w -> line(400f - w.length * X / 2f, 300f + i * 70f, w) }
        assertTrue(InkTidy.plan(rows.flatten()).isEmpty())
    }

    @Test fun baselinesLandOnTheRuledLines() {
        val rules = InkTidy.Rules(170f, 63f)
        val rows = listOf(226f, 301f, 352f, 489f).map { line(120f, it, "oolo gooo olgo ooooo") }
        val now = InkTidy.plan(rows.flatten(), rules = rules).let { p -> rows.map { base(apply(it, p)) } }
        listOf(1, 2, 3, 5).forEachIndexed { i, n -> assertEquals(170f + n * 63f, now[i], 1f) }
    }

    @Test fun denseWritingIgnoresTheRuledLines() {
        val rules = InkTidy.Rules(170f, 110f)
        val ys = listOf(300f, 352f, 408f, 460f, 514f)
        val rows = ys.map { line(120f, it, "oolo gooo olgo ooooo") }
        val now = InkTidy.plan(rows.flatten(), rules = rules).let { p -> rows.map { base(apply(it, p)) } }
        assertEquals(ys.first(), now.first(), 1f)
        now.zipWithNext { a, b -> assertEquals(53.5f, b - a, 1.5f) }
    }

    @Test fun aWordOffTheLineIsBroughtBack() {
        val ink = line(120f, 500f, "oolo gooo ollo ooooo", lift = { if (it == 2) -8f else 0f })
        val after = apply(ink, InkTidy.plan(ink))
        assertTrue("${spread(bases(after))}", spread(bases(after)) < 1.5f)
    }

    @Test fun dotsUnderlinesAndHighlightFollowTheirLine() {
        val slope = 0.1f
        val words = line(120f, 500f, "oolo gooo olgo ooooo", slope)
        val dot = ink(listOf(500f to 500f + 380f * slope - 40f, 501f to 500f + 380f * slope - 39f))
        val under = ink((0..20).map { 130f + it * 20f to 512f + it * 20f * slope })
        val mark = ink((0..20).map { 130f + it * 20f to 488f + it * 20f * slope })
        val plan = InkTidy.plan(words + dot + under, listOf(mark))
        assertTrue(spread(plan.getValue(under).ys()) < 2f)
        assertTrue(spread(plan.getValue(mark).ys()) < 2f)
        val level = base(apply(words, plan))
        assertEquals(level - 40f, plan.getValue(dot).ys().first(), 3f)
        assertEquals(level + 12f, plan.getValue(under).ys().first(), 3f)
    }

    @Test fun drawingsObjectsAndEraserStrokesStay() {
        val words = (0 until 3).flatMap { line(120f, 300f + it * 80f + it % 2 * 14f, "oolo gooo olgo ooooo", 0.05f) }
        val box = ink(listOf(700f to 200f, 1100f to 200f, 1100f to 700f, 700f to 700f, 700f to 200f))
        val arrow = ink(listOf(650f to 250f, 660f to 560f))
        val rub = line(120f, 390f, "oooo", 0.1f).first().copy(erase = true)
        val thing = ink(listOf(100f to 300f, 200f to 300f, 200f to 330f, 100f to 330f)).copy(obj = PageObject(100f, 30f))
        val plan = InkTidy.plan(words + box + arrow + rub + thing)
        assertTrue(plan.isNotEmpty())
        listOf(box, arrow, rub, thing).forEach { assertFalse(it in plan) }
    }

    @Test fun steepWritingIsMeantToBeSteep() {
        val ink = line(120f, 900f, "oolo gooo olgo ooooo", -0.7f)
        assertTrue(InkTidy.plan(ink).isEmpty())
    }

    @Test fun joinedWritingWithTailsStaysOnItsBaseline() {
        // Semua kata berekor: kotak goresannya jauh lebih rendah dari garis dasarnya.
        val rows = listOf(300f, 384f, 446f, 530f).map { y -> listOf("gogog", "olo", "gogoo", "oogoo").mapIndexed { i, w -> cursive(120f + i * 180f, y, w) } }
        val rules = InkTidy.Rules(170f, 63f)
        val plan = InkTidy.plan(rows.flatten(), rules = rules)
        val loops = rows.map { r -> val s = apply(r, plan)[1]; s.ys().max() }
        listOf(296f, 359f, 422f, 548f).zip(loops).forEach { (want, got) -> assertTrue("$loops", abs(want - got) < 32f) }
        loops.forEach { assertEquals(0f, ((it - 170f) / 63f).let { n -> n - Math.round(n) }, 0.05f) }
    }

    @Test fun aSketchOfSmallStrokesIsNotWriting() {
        val r = Random(3)
        // Arsiran: garis-garis pendek yang saling tumpang tindih.
        val hatch = (0 until 70).map { val x = 400f + r.nextFloat() * 160f; val y = 400f + r.nextFloat() * 160f; ink(listOf(x to y, x + 14f to y - 22f - r.nextFloat() * 14f)) }
        InkTidy.plan(hatch).size.let { assertTrue("$it", it < hatch.size / 5) }
    }

    @Test fun doingItTwiceChangesNothingMore() {
        val r = Random(7)
        val ink = (0 until 12).flatMap { i -> line(120f + r.nextFloat() * 14f, 300f + i * 72f + r.nextFloat() * 18f, "oolo gooo olgo ooooo oloo", r.nextFloat() * 0.1f - 0.05f) }
        for (rules in listOf(null, InkTidy.Rules(170f, 72f))) {
            val once = apply(ink, InkTidy.plan(ink, rules = rules))
            val again = InkTidy.plan(once, rules = rules)
            val most = again.maxOfOrNull { (a, b) -> a.points.indices.filter { it % 5 < 2 }.maxOf { abs(a.points[it] - b.points[it]) } } ?: 0f
            assertTrue("$most", most < 3f)
        }
    }

    @Test fun aFullPageIsQuick() {
        val ink = (0 until 40).flatMap { i -> line(60f, 200f + i * 52f, "oolo gooo olgo ooooo oloo goog ololo oooog olo ogoo", 0.01f * (i % 5)) }
        assertTrue(ink.size > 1500)
        InkTidy.plan(ink.take(300))
        val t = System.nanoTime()
        assertTrue(InkTidy.plan(ink).isNotEmpty())
        val ms = (System.nanoTime() - t) / 1_000_000
        assertTrue("$ms ms", ms < 3000)
    }
}
