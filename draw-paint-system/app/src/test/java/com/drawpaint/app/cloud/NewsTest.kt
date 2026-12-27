package com.drawpaint.app.cloud

import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.News
import com.drawpaint.app.data.NewInk
import com.drawpaint.app.data.VectorFile
import com.drawpaint.app.data.cloud.InkOps
import com.drawpaint.app.data.cloud.NewsWatch
import com.drawpaint.app.data.cloud.PageMerge
import com.drawpaint.app.data.cloud.PendingOps
import com.drawpaint.app.data.cloud.StrokeCodec
import com.drawpaint.app.engine.BrushPresets
import com.drawpaint.app.engine.InkId
import com.drawpaint.app.engine.Stroke
import com.drawpaint.app.engine.VectorStroke
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** Budi (5) dan Sari (6) menulis di buku kita. */
class NewsTest {
    private lateinit var base: File
    private lateinit var store: ArtworkStore
    private lateinit var watch: NewsWatch
    private val book = "buku"

    @Before fun setUp() {
        base = File(System.getProperty("java.io.tmpdir"), "kabar_${System.nanoTime()}")
        store = ArtworkStore(File(base, "artworks").apply { mkdirs() })
        store.dir(book).mkdirs()
        listOf("p1", "p2", "p3").forEach { content(it) }
        watch = NewsWatch(store, book).apply { load(); start() }
    }
    @After fun tearDown() { base.deleteRecursively() }

    private fun content(page: String, vararg strokes: VectorStroke) {
        val d = store.dir(page); File(d, "layers/ink").mkdirs()
        File(d, "meta.json").writeText("""{"name":"h","width":256,"height":256,"background":-1,"layers":[{"id":"ink","name":"Tinta","type":"VECTOR"}]}""")
        File(d, "layers/ink/vector.bin").writeBytes(VectorFile.file(strokes.map(VectorFile::item)))
    }

    private fun stroke(seed: Long, x: Float = seed * 10f, n: Int = 3) =
        VectorStroke(BrushPresets.notePen, FloatArray(n * Stroke.POINT_STRIDE) { i -> when (i % 5) { 0 -> x + i / 5 * 7.033f; 1 -> 50.017f; 2 -> 0.4567f; else -> 0f } }, seed)
    private fun op(type: String, payload: JSONObject, by: Long) = JSONObject().put("type", type).put("user_id", by).put("at", 1000L).put("payload", JSONObject(payload.toString()))
    private fun add(s: VectorStroke, by: Long = 5, erase: Boolean = false) = op(InkOps.ADD, StrokeCodec.encode("ink", "Tinta", s.brush, s.points, erase, s.seed), by)
    private fun remove(s: VectorStroke, by: Long = 5) = op(InkOps.REMOVE, StrokeCodec.encodeRemoval("ink", "Tinta", listOf(s)), by)
    private fun away(page: String, op: JSONObject) = watch.op(page, op, seen = false, here = false)
    private fun report() = watch.report(listOf("p1", "p2", "p3"))
    private fun again() = NewsWatch(store, book).apply { load() }

    @Test fun theIdFromTheWireMatchesTheStrokeOnThePage() {
        val s = stroke(7, 12.34f, 9)
        assertEquals(s.inkId, StrokeCodec.inkId(add(s).getJSONObject("payload")))
        assertNull(StrokeCodec.inkId(add(s, erase = true).getJSONObject("payload")))
        assertNull(StrokeCodec.inkId(JSONObject("{}")))
    }

    @Test fun nothingIsNewInABookThatWasJustJoined() {
        News.stop(store, book)
        val fresh = NewsWatch(store, book).apply { load() }
        fresh.op("p1", add(stroke(1)), seen = false, here = false)
        assertFalse(fresh.flush())
        fresh.start()
        fresh.op("p1", add(stroke(2)), seen = false, here = false)
        assertTrue(fresh.flush())
        assertEquals(listOf(2L), again().ledger.items.map { it.id.seed })
    }

    @Test fun whatArrivedWhileAwayIsReportedInPageAndWritingOrder() {
        content("p1", stroke(1), stroke(2)); content("p3", stroke(9), stroke(3), stroke(4))
        away("p3", add(stroke(4), 6)); away("p1", add(stroke(2))); away("p3", add(stroke(3)))
        val r = report()
        assertEquals(listOf(1, 3), r.map { it.number })
        assertEquals(listOf(4L, 3L), r[1].found.map { it.stroke.seed })
        assertEquals(listOf(6L, 5L), r[1].authors)
        assertTrue(watch.offers(r))
        assertEquals(3, again().ledger.items.size)
    }

    @Test fun strokesStillWaitingToBeSavedCountToo() {
        content("p1")
        PendingOps.append(store, "p1", listOf(add(stroke(1)).put("seq", 3)))
        away("p1", add(stroke(1)))
        assertEquals(listOf(1L), report().single().found.map { it.stroke.seed })
    }

    @Test fun whatIsGoneFromThePageIsForgotten() {
        content("p1", stroke(1))
        away("p1", add(stroke(1))); away("p1", add(stroke(2))); away("lama", add(stroke(3)))
        assertEquals(1, report().single().found.size)
        assertEquals(listOf(1L), again().ledger.items.map { it.id.seed })
    }

    @Test fun leftoversOfErasedOrMovedInkAreNotNew() {
        val old = stroke(1); val moved = stroke(1, 90f)
        away("p1", remove(old)); away("p1", add(moved)) // punya kita, dipindahkan Budi
        away("p1", add(stroke(2))); away("p1", remove(stroke(2))); away("p1", add(stroke(2, 80f))) // tulisannya sendiri, dipindahkan
        content("p1", moved, stroke(2, 80f))
        assertEquals(listOf(2L), report().single().found.map { it.stroke.seed })
    }

    @Test fun whatWasSeenHappeningIsNotNew() {
        content("p1", stroke(1)); content("p2", stroke(2))
        watch.op("p1", add(stroke(1)), seen = true, here = true)
        watch.op("p2", add(stroke(2)), seen = false, here = true)
        val r = report()
        assertEquals(listOf(2), r.map { it.number })
        // Kita sedang di buku ini: tidak menyela, dan terlihat begitu halamannya dibuka.
        assertFalse(watch.offers(r))
        assertTrue(watch.visited("p2"))
        assertTrue(report().isEmpty())
    }

    @Test fun visitingAPageDoesNotHideWhatCameWhileAway() {
        content("p2", stroke(2))
        away("p2", add(stroke(2)))
        report()
        assertFalse(watch.visited("p2"))
        assertEquals(1, report().size)
    }

    @Test fun aClosedOfferStaysClosedUntilSomethingNewComes() {
        content("p1", stroke(1), stroke(2))
        away("p1", add(stroke(1)))
        assertTrue(watch.offers(report()))
        watch.hush()
        assertFalse(watch.offers(report()))
        assertEquals(1, again().ledger.items.size)
        assertFalse(again().run { offers(report(listOf("p1"))) })
        away("p1", add(stroke(2)))
        assertTrue(watch.offers(report()))
    }

    @Test fun seenPagesLeaveTheLedger() {
        content("p1", stroke(1)); content("p2", stroke(2))
        away("p1", add(stroke(1))); away("p2", add(stroke(2)))
        val r = report()
        watch.name(mapOf(5L to "Budi"))
        watch.seen(r[0].found.map { it.ink })
        assertEquals(listOf("p2"), again().ledger.items.map { it.page })
        assertEquals(mapOf(5L to "Budi"), again().ledger.names)
        assertTrue(again().on)
    }

    @Test fun aCutOffLineIsSkipped() {
        away("p1", add(stroke(1))); watch.flush()
        File(store.dir(book), "news.jsonl").appendText("\n[\"p1\",5,10")
        assertEquals(1, again().ledger.items.size)
        val w = again(); w.op("p1", add(stroke(2)), seen = false, here = false); w.flush()
        assertEquals(listOf(1L, 2L), again().ledger.items.map { it.id.seed })
    }

    @Test fun onlyTheNewestAreKept() {
        val l = News.Ledger() + List(News.MAX + 50) { NewInk("p1", 5, 1, InkId.thing(it.toLong())) }
        assertEquals(News.MAX, l.items.size)
        assertEquals(50L, l.items.first().id.seed)
    }

    @Test fun replayFollowsTheHandButNeverDrags() {
        val b = News.beats(listOf(5f, 0.5f, 400f, -1f)) { it == 2 }
        assertEquals(0, b[0].start)
        assertTrue(b.zipWithNext().all { (x, y) -> x.end < y.start })
        assertEquals(45, b[0].end)
        assertEquals(40, b[1].end - b[1].start)
        assertEquals(450, b[2].end - b[2].start)
        assertTrue(b[2].start - b[1].end > b[1].start - b[0].end)
        val many = News.beats(List(3000) { 20f })
        assertTrue(many.last().end <= News.LIMIT + 1)
        assertTrue(many.all { it.end > it.start })
        assertTrue(News.beats(emptyList()).isEmpty())
    }
}
