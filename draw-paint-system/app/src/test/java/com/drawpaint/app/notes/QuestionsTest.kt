package com.drawpaint.app.notes

import com.drawpaint.app.data.AudioMark
import com.drawpaint.app.data.LoggedStroke
import com.drawpaint.app.data.Question
import com.drawpaint.app.data.Questions
import com.drawpaint.app.data.Recording
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

class QuestionsTest {
    private var seeds = 1L

    /** Goresan lewat titik-titik [p] (x, y bergantian, 0..1), diperbesar [h] mulai dari ([x], [y]). */
    private fun ink(x: Float, y: Float, h: Float, vararg p: Double, jitter: Float = 0f, seed: Long = seeds++): LoggedStroke {
        val rnd = Random(seed)
        val dots = ArrayList<Pair<Double, Double>>()
        for (i in 0 until p.size / 2 - 1) {
            val ax = p[i * 2]; val ay = p[i * 2 + 1]; val bx = p[i * 2 + 2]; val by = p[i * 2 + 3]
            val n = (hypot(bx - ax, by - ay) * 24).toInt().coerceAtLeast(1)
            for (k in 0 until n) dots.add(ax + (bx - ax) * k / n to ay + (by - ay) * k / n)
        }
        dots.add(p[p.size - 2] to p[p.size - 1])
        val pts = FloatArray(dots.size * 5)
        dots.forEachIndexed { i, (a, b) ->
            pts[i * 5] = x + a.toFloat() * h + (rnd.nextFloat() - 0.5f) * jitter * h
            pts[i * 5 + 1] = y + b.toFloat() * h + (rnd.nextFloat() - 0.5f) * jitter * h
            pts[i * 5 + 4] = i * 8f
        }
        return LoggedStroke("ink", "pen", 0, 3f, false, pts, seed)
    }

    /** Lengkung setengah lingkaran lalu turun, seperti kebanyakan orang menulisnya. */
    private fun hook(x: Float, y: Float, h: Float, from: Double = 180.0, to: Double = 395.0, w: Double = 0.27, tail: Double = 0.8, jitter: Float = 0.02f): LoggedStroke {
        val p = ArrayList<Double>()
        var a = from
        while (a <= to) { val r = a * PI / 180; p.add(w + w * cos(r)); p.add(0.26 + 0.26 * sin(r)); a += 15.0 }
        p.add(w); p.add(0.62); p.add(w); p.add(tail)
        return ink(x, y, h, *p.toDoubleArray(), jitter = jitter)
    }

    private fun dot(x: Float, y: Float, h: Float, cx: Double = 0.27, cy: Double = 1.0) = ink(x, y, h, cx, cy, cx + 0.03, cy + 0.03)
    private fun mark(x: Float, y: Float, h: Float = 60f) = listOf(hook(x, y, h), dot(x, y, h))

    /** Huruf-huruf sederhana berderet, sebagai tulisan di sekitarnya. */
    private fun word(x: Float, y: Float, n: Int, h: Float = 40f) = (0 until n).map { ink(x + it * h * 0.7f, y, h, 0.0, 0.5, 0.25, 0.0, 0.5, 0.5, 0.25, 1.0, 0.0, 0.5) }

    @Test fun marginMarksAreFound() {
        val page = word(300f, 400f, 12) + mark(120f, 390f) + word(300f, 480f, 9)
        val q = Questions.find(page).single()
        assertTrue(q.l < 130f && q.r > 145f && q.b > 440f)
    }

    @Test fun manyWaysToWriteIt() {
        for (h in listOf(18f, 40f, 90f, 260f)) for (w in listOf(0.18, 0.27, 0.38)) for (from in listOf(150.0, 180.0, 215.0)) for (to in listOf(370.0, 400.0, 430.0)) {
            val page = listOf(hook(100f, 100f, h, from, to, w), dot(100f, 100f, h, w))
            assertEquals("tinggi $h lebar $w dari $from sampai $to", 1, Questions.find(page).size)
        }
        // Bersudut, dan titiknya digores.
        assertEquals(1, Questions.find(listOf(ink(0f, 0f, 80f, 0.0, 0.18, 0.2, 0.0, 0.45, 0.1, 0.5, 0.3, 0.3, 0.5, 0.25, 0.75), ink(0f, 0f, 80f, 0.24, 0.92, 0.27, 1.02))).size)
        // Seperti huruf S di bagian bawahnya.
        assertEquals(1, Questions.find(listOf(ink(0f, 0f, 80f, 0.0, 0.2, 0.15, 0.02, 0.4, 0.02, 0.5, 0.2, 0.42, 0.38, 0.25, 0.5, 0.2, 0.65, 0.28, 0.78), ink(0f, 0f, 80f, 0.27, 0.95, 0.28, 0.96))).size)
    }

    @Test fun questionMarksInASentenceAreNot() {
        val h = 40f
        val sentence = word(100f, 200f, 8, h)
        val end = 100f + 8 * h * 0.7f
        assertEquals(0, Questions.find(sentence + mark(end + 4f, 195f, 46f)).size)
        assertEquals(1, Questions.find(sentence + mark(end + 80f, 195f, 46f)).size)
    }

    @Test fun lettersAndNumbersAreNot() {
        val dot = { x: Double, y: Double -> ink(0f, 0f, 80f, x, y, x + 0.02, y + 0.02) }
        fun none(name: String, vararg s: LoggedStroke) = assertEquals(name, 0, Questions.find(s.toList()).size)
        none("2 dan titik", ink(0f, 0f, 80f, 0.0, 0.2, 0.2, 0.0, 0.45, 0.15, 0.4, 0.45, 0.0, 1.0, 0.55, 1.0), dot(0.6, 1.0))
        none("7 dan titik", ink(0f, 0f, 80f, 0.0, 0.0, 0.5, 0.0, 0.2, 1.0), dot(0.35, 1.0))
        none("7 di atas titik", ink(0f, 0f, 80f, 0.0, 0.0, 0.5, 0.0, 0.2, 0.8), dot(0.2, 1.0))
        none("tanda seru", ink(0f, 0f, 80f, 0.02, 0.0, 0.03, 0.4, 0.0, 0.8), dot(0.0, 1.0))
        none("i", dot(0.0, 0.0), ink(0f, 0f, 80f, 0.0, 0.3, 0.02, 1.0))
        none("huruf S", ink(0f, 0f, 80f, 0.5, 0.05, 0.1, 0.1, 0.1, 0.4, 0.5, 0.6, 0.4, 0.95, 0.0, 0.95), dot(0.2, 1.15))
        none("lengkung tanpa titik", hook(0f, 0f, 80f))
        none("titiknya di samping", hook(0f, 0f, 80f), dot(0.9, 0.95))
        none("lingkaran", ink(0f, 0f, 80f, 0.0, 0.5, 0.2, 0.0, 0.6, 0.1, 0.7, 0.5, 0.5, 0.95, 0.1, 0.9, 0.0, 0.5), dot(0.3, 1.2))
        none("kurung tutup jauh dari titiknya", hook(0f, 0f, 80f), dot(0.27, 1.9))
    }

    @Test fun circledAndDoubledMarksCountOnce() {
        val circle = ink(0f, 0f, 200f, 0.0, 0.5, 0.15, 0.15, 0.5, 0.0, 0.85, 0.15, 1.0, 0.5, 0.85, 0.85, 0.5, 1.0, 0.15, 0.85, 0.0, 0.5)
        assertEquals(1, Questions.find(mark(80f, 60f, 80f) + circle).size)
        assertEquals(1, Questions.find(mark(100f, 100f) + mark(140f, 102f)).size)
        assertEquals(2, Questions.find(mark(100f, 100f) + mark(100f, 400f)).size)
    }

    @Test fun keyFollowsTheStroke() {
        val a = mark(100f, 100f)
        assertEquals(Questions.find(a).single().key, Questions.find(a + word(400f, 100f, 3)).single().key)
        // Halaman lama tanpa benih: dari letaknya, dan beda tempat beda tanda.
        fun old(x: Float) = mark(x, 100f).map { LoggedStroke(it.layerId, it.brushId, it.color, it.size, it.erase, it.points) }
        assertTrue(Questions.find(old(100f)).single().key != Questions.find(old(160f)).single().key)
    }

    @Test fun recordingMoment() {
        val q = Question("k", 100f, 100f, 130f, 160f)
        val recs = listOf(Recording("r", "Rapat", 0, 60_000))
        val own = AudioMark("r", 9000, "p", 100f, 100f, 130f, 148f)
        val beside = AudioMark("r", 4000, "p", 300f, 110f, 340f, 150f)
        val far = AudioMark("r", 1000, "p", 300f, 900f, 340f, 940f)
        assertEquals(own, Questions.moment(listOf(far, beside, own), recs, "p", q))
        assertEquals(beside, Questions.moment(listOf(far, beside), recs, "p", q))
        assertNull(Questions.moment(listOf(far), recs, "p", q))
        assertNull(Questions.moment(listOf(own), recs, "lain", q))
        assertNull("rekamannya sudah dihapus", Questions.moment(listOf(own), emptyList(), "p", q))
        assertNotNull(Questions.moment(listOf(own), recs, "p", q))
    }

    @Test fun cropStaysOnThePage() {
        for (x in listOf(0f, 40f, 800f, 1580f)) for (y in listOf(0f, 1100f, 2270f)) {
            val a = Questions.around(Question("k", x, y, x + 30f, y + 60f), 1654, 2339)
            assertTrue(a[0] >= 0 && a[1] >= 0 && a[2] <= 1654 && a[3] <= 2339 && a[2] > a[0] && a[3] > a[1])
            assertTrue("tandanya ada di potongannya", a[0] <= x && a[2] >= x + 30f && a[1] <= y && a[3] >= y + 60f)
        }
    }
}
