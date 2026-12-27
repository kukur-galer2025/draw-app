package com.drawpaint.app.notes

import com.drawpaint.app.engine.InkDelta
import com.drawpaint.app.engine.InkId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Goresan diwakili huruf; angka di belakangnya = versi isinya ("b2" = benda b yang sudah diubah). */
class InkDeltaTest {
    private fun id(s: String) = InkId.thing(s[0].code.toLong())
    private fun delta(base: List<String>, theirs: List<String>) = InkDelta(base, theirs, ::id) { a, b -> a == b }
    private fun l(s: String) = s.split(" ").filter { it.isNotEmpty() }
    private fun check(base: String, theirs: String, mine: String, want: String): InkDelta<String>.Step =
        delta(l(base), l(theirs)).on(l(mine)).also { assertEquals(l(want), it.list) }

    @Test fun nothingChangedMeansNothingToDo() {
        assertTrue(delta(l("a b c"), l("a b c")).empty)
        val s = check("a b c", "a b c", "c a x", "c a x") // susunan kita sendiri dibiarkan
        assertTrue(s.nothing)
    }

    @Test fun theirNewStrokesArriveWhereTheyPutThem() {
        check("a b", "a x b", "a b", "a x b")
        check("a b", "a b x y", "a b m", "a b m x y") // yang paling atas tetap paling atas
        check("a b", "x a b", "b a", "b x a")
        check("", "a b", "", "a b")
        val s = check("a", "a x", "a x", "a x") // sudah diterima satu per satu
        assertTrue(s.nothing)
    }

    @Test fun whatTheyRemovedGoesUnlessWeChangedIt() {
        check("a b c", "a c", "a b c m", "a c m")
        check("a b c", "a c", "a b2 c", "a b2 c")
        check("a b", "", "a b m", "m")
        check("a b", "a", "a", "a") // kita juga menghapusnya
    }

    @Test fun whatTheyChangedReplacesOursOnlyWhenUntouchedHere() {
        val s = check("a b", "a b2", "a b m", "a b2 m")
        assertEquals(l("b b2"), s.touched)
        assertTrue(s.added.isEmpty())
        check("a b", "a b2", "a b3 m", "a b3 m")
        check("a b", "a b2", "a", "a") // kita hapus
    }

    @Test fun theirStackingIsFollowedWithoutMovingOurs() {
        val s = check("a b c", "b c a", "a m b c", "b m c a")
        assertTrue(s.reordered)
        check("a b c", "b c a", "c b a", "b c a")
        assertFalse(check("a b", "a b x", "b a", "b a x").reordered) // hanya kita yang menata ulang
    }

    @Test fun afterTellsWhatBecomesOfOneStroke() {
        val d = delta(l("a b c"), l("a c2 d"))
        assertEquals("a", d.after("a"))
        assertNull(d.after("b"))
        assertEquals("b7", d.after("b7"))
        assertEquals("c2", d.after("c"))
        assertEquals("z", d.after("z"))
    }

    @Test fun undoKeepsTheirChanges() {
        // Kita menulis m sesudah cuplikan diambil; mereka menghapus a, mengubah b, dan menambah x.
        val s = check("a b", "b2 x", "a b m", "b2 m x")
        assertEquals(l("b2 x"), s.on(l("a b")))
        // Cuplikan dari sebelum kita menghapus c: c tetap kembali.
        assertEquals(l("b2 c x"), s.on(l("a b c")))
        // Yang di layar tidak berubah karena kita sudah mengubahnya sendiri: riwayatnya juga dibiarkan.
        val kept = check("a", "", "a2", "a2")
        assertEquals(l("a"), kept.on(l("a")))
    }

    @Test fun strokesReceivedTwiceCountOnce() {
        check("a", "a x x", "a", "a x")
    }
}
