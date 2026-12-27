package com.drawpaint.app.ui

import com.drawpaint.app.engine.LayerLine
import com.drawpaint.app.engine.LayerOrder
import com.drawpaint.app.engine.Placed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Menyusun layer dan grup di panel. Huruf besar = grup; "aG" = layer a di grup G. Urutannya dari yang teratas. */
class LayerOrderTest {
    private fun of(text: String) = text.split(" ").map { Placed(it.take(1), it.drop(1).ifEmpty { null }) }
    private fun text(all: List<Placed>) = all.joinToString(" ") { it.id + (it.group ?: "") }
    private fun rows(lines: List<LayerLine>) = lines.joinToString(" ") { it.id }

    @Test fun aFoldedGroupShowsOnlyItsHeader() {
        val all = of("a bG cG d eH")
        assertEquals("a G b c d H e", rows(LayerOrder.lines(all)))
        assertEquals("a G d H e", rows(LayerOrder.lines(all, setOf("G"))))
        val lines = LayerOrder.lines(all)
        assertEquals("kepala grup membawa isinya", listOf(1, 3, 1, 1, 1, 2, 1), lines.indices.map { LayerOrder.span(lines, it) })
        assertEquals(1, LayerOrder.span(LayerOrder.lines(all, setOf("G")), 1))
    }

    @Test fun aLayerDroppedInsideAGroupJoinsIt() {
        val all = of("a bG cG d")
        fun drop(from: Int, to: Int, folded: Set<String> = emptySet()) = text(LayerOrder.dropped(all, folded, from, to))
        // Baris: 0 a, 1 G, 2 b, 3 c, 4 d
        assertEquals("tepat di bawah kepala grup", "aG bG cG d", drop(0, 1))
        assertEquals("di antara isinya", "bG aG cG d", drop(0, 2))
        assertEquals("tepi bawah grup berarti di luar", "bG cG a d", drop(0, 3))
        assertEquals("a bG dG cG", drop(4, 3))
        assertEquals("grup yang dilipat dilewati, tidak dimasuki", "bG cG a d", drop(0, 1, setOf("G")))
    }

    @Test fun aLayerLeavesItsGroupByBeingDraggedOutOrFromItsMenu() {
        val all = of("a bG cG d")
        fun drop(from: Int, to: Int) = text(LayerOrder.dropped(all, emptySet(), from, to))
        assertEquals("di atas kepala grup", "a b cG d", drop(2, 1))
        assertEquals("tepi bawah masih di dalam", "a cG bG d", drop(2, 3))
        assertEquals("a cG d b", drop(2, 4))
        assertEquals("yang terbawah keluar ke bawah, susunannya tetap", "a bG c d", text(LayerOrder.out(all, "c")))
        assertEquals("a b cG d", text(LayerOrder.out(all, "b")))
        assertEquals("a b", text(LayerOrder.out(of("a bG"), "b")))
        assertEquals("yang tidak di grup dibiarkan", text(all), text(LayerOrder.out(all, "a")))
    }

    @Test fun aWholeGroupMovesAndNeverEntersAnother() {
        val all = of("a bG cG d eH fH g")
        // Baris: 0 a, 1 G, 2 b, 3 c, 4 d, 5 H, 6 e, 7 f, 8 g
        fun drop(from: Int, to: Int, folded: Set<String> = emptySet()) = text(LayerOrder.dropped(all, folded, from, to))
        assertEquals("bG cG a d eH fH g", drop(1, 0))
        assertEquals("a d bG cG eH fH g", drop(1, 2))
        assertEquals("celah di dalam H diteruskan sampai tepinya", "a d eH fH bG cG g", drop(1, 3))
        assertEquals("ke atas pun begitu", "a eH fH bG cG d g", drop(5, 2))
        assertEquals("a d bG cG eH fH g", drop(1, 2, setOf("G", "H")))
    }

    /** Semua susunan kecil, semua seretan: tidak ada layer yang hilang, dan isi grup selalu berurutan. */
    @Test fun everyDragKeepsGroupsTogether() {
        for (text in listOf("a bG cG d", "aG bG c dH eH", "aG b cH", "aG bG", "a bG cH dH e")) for (folded in listOf(emptySet(), setOf("G"), setOf("G", "H"))) {
            val all = of(text); val lines = LayerOrder.lines(all, folded)
            for (from in lines.indices) for (to in lines.indices) {
                val next = LayerOrder.dropped(all, folded, from, to)
                val where = "$text lipat $folded, $from ke $to: ${text(next)}"
                assertEquals(where, all.map { it.id }.sorted(), next.map { it.id }.sorted())
                assertTrue(where, contiguous(next))
                assertEquals("$where: tidak digeser berarti tidak berubah", if (from == to) all else next, next)
                val still = if (lines[from].head) all.filter { it.group != lines[from].id } else all.filter { it.id != lines[from].id }
                assertEquals("$where: yang lain tetap urut dan tetap di grupnya", still, next.filter { it in still })
            }
        }
    }

    private fun contiguous(all: List<Placed>) = all.mapNotNull { it.group }.distinct().all { g ->
        all.indexOfLast { it.group == g } - all.indexOfFirst { it.group == g } + 1 == all.count { it.group == g }
    }

    @Test fun aMergedLayerStaysInAGroupOnlyWhenItBelongsThere() {
        val all = of("aG bG cG d e") // dari yang terbawah
        assertEquals("masih ada isi lain di grupnya", "G", LayerOrder.afterMerge(all, setOf("b", "c")))
        assertEquals("semua isi grup", "G", LayerOrder.afterMerge(all, setOf("a", "b", "c")))
        assertEquals("grupnya habis, dan ada yang dari luar", null, LayerOrder.afterMerge(all, setOf("a", "b", "c", "d")))
        assertEquals(null, LayerOrder.afterMerge(all, setOf("d", "e")))
        assertEquals("semua layer menjadi satu", null, LayerOrder.afterMerge(all, all.map { it.id }.toSet()))
        assertEquals(null, LayerOrder.afterMerge(of("aG bG"), setOf("a", "b")))
    }

    @Test fun movedLayersFollowTheirNewNeighbours() {
        assertEquals("terjepit di dalam grup", "aG cG bG", text(LayerOrder.settle(of("aG c bG"), setOf("c"))))
        assertEquals("terlepas dari grupnya", "aG c b", text(LayerOrder.settle(of("aG c bG"), setOf("b"))))
        assertEquals("sendirian di grupnya, grupnya ikut", "a bG c", text(LayerOrder.settle(of("a bG c"), setOf("b"))))
        assertEquals("aG bG c", text(LayerOrder.settle(of("aG bG c"), setOf("c"))))
        assertEquals("grup yang terbelah berkumpul lagi", "aG bG cH d", text(LayerOrder.gathered(of("aG cH bG d"))))
    }
}
