package com.drawpaint.app.cloud

import com.drawpaint.app.data.VectorFile
import com.drawpaint.app.data.cloud.PageMerge
import com.drawpaint.app.engine.BrushPresets
import com.drawpaint.app.engine.Mesh
import com.drawpaint.app.engine.VectorStroke
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class VectorMergeTest {
    private fun stroke(seed: Long, vararg pts: Float) = VectorStroke(BrushPresets.notePen, pts, seed)

    private fun file(vararg s: VectorStroke) = VectorFile.file(s.map(VectorFile::item))

    private fun seeds(file: ByteArray?): List<Long> = VectorFile.items(file)!!.map { it.id.seed }

    private val a = stroke(1, 1f, 1f, 1f, 0f, 0f)
    private val b = stroke(2, 2f, 2f, 1f, 0f, 0f)
    private val c = stroke(3, 3f, 3f, 1f, 0f, 0f, 4f, 4f, 1f, 0f, 10f)
    private val d = stroke(4, 5f, 5f, 1f, 0f, 0f)

    @Test fun keepsOurOrderDropsTheirDeletionsAndAddsTheirNewStrokes() {
        // Kita menambah C; mereka menghapus A dan menambah D.
        assertEquals(listOf(2L, 3L, 4L), seeds(PageMerge.mergeVectors(file(a, b), file(a, b, c), file(b, d))))
    }

    @Test fun ourDeletionStaysDeletedAndSameNewStrokeIsNotDuplicated() {
        // Kita menghapus A dan menambah C; mereka juga punya C yang sama (sudah tersinkron langsung).
        assertEquals(listOf(2L, 3L), seeds(PageMerge.mergeVectors(file(a, b), file(b, c), file(a, b, c))))
        // Tanpa asal bersama: semua goresan mereka yang belum kita punya ditambahkan.
        assertEquals(listOf(3L, 1L), seeds(PageMerge.mergeVectors(null, file(c), file(a))))
    }

    @Test fun strokeRoundedOnTheWayIsStillTheSameStroke() {
        // Dikirim satu per satu: titik dibulatkan 0,1 px, tekanan 0,001, waktunya tidak ikut.
        val exact = stroke(7, 10.04f, 20.26f, 0.51234f, 0f, 3f, 14.96f, 22.31f, 0.6f, 0f, 9f)
        val sent = stroke(7, 10f, 20.3f, 0.512f, 0f, 0f, 15f, 22.3f, 0.6f, 0f, 0f)
        assertEquals(exact.inkId, sent.inkId)
        assertTrue(VectorFile.same(exact, sent))
        assertEquals(listOf(1L, 7L), seeds(PageMerge.mergeVectors(file(a), file(a, exact), file(a, sent))))
        assertEquals(listOf(1L), seeds(PageMerge.mergeVectors(file(a, exact), file(a, sent), file(a))))
    }

    @Test fun halfwayPointsRoundTheSameWayOnBothSides() {
        for (i in -400..4000) {
            val x = i * 0.05f + 0.013f * (i % 7)
            val sent = ((x * 10f).let { Math.round(it) } / 10.0).toFloat()
            assertEquals("$x", stroke(1, x, x, 1f, 0f, 0f).inkId, stroke(1, sent, sent, 1f, 0f, 0f).inkId)
        }
    }

    @Test fun twoPensWithTheSameSeedStayTwoStrokes() {
        assertNotEquals(stroke(9, 1f, 1f, 1f, 0f, 0f).inkId, stroke(9, 5f, 1f, 1f, 0f, 0f).inkId)
        assertEquals(2, seeds(PageMerge.mergeVectors(null, file(stroke(9, 1f, 1f, 1f, 0f, 0f)), file(stroke(9, 5f, 1f, 1f, 0f, 0f)))).size)
    }

    @Test fun meshMovesStrokePointsWithTheTransform() {
        // Kotak 10×10 digeser (5, 5) dan diperbesar 2×: titik ikut, ketebalan dikali 2.
        val mesh = Mesh(1, 1, floatArrayOf(0f, 0f, 10f, 10f), floatArrayOf(5f, 5f, 25f, 5f, 5f, 25f, 25f, 25f))
        val p = FloatArray(2)
        mesh.map(5f, 5f, p); assertEquals(15f, p[0], 1e-4f); assertEquals(15f, p[1], 1e-4f)
        mesh.map(0f, 10f, p); assertEquals(5f, p[0], 1e-4f); assertEquals(25f, p[1], 1e-4f)
        mesh.map(12f, 5f, p); assertEquals(29f, p[0], 1e-4f) // di luar kotak: ikut diekstrapolasi
        assertEquals(2f, mesh.areaScale(), 1e-4f)
    }

    @Test fun roundTripAndBrokenFilesFallBack() {
        val f = file(a, c)
        assertEquals(listOf(1L, 3L), seeds(f))
        assertNull(PageMerge.mergeVectors(null, "rusak".toByteArray(), f))
        assertNull(VectorFile.items(f.copyOf(f.size / 2)))
        assertNull(VectorFile.items(null))
    }

    @Test fun whatIsSavedIsReadBackExactly() {
        val all = listOf(a, c, VectorStroke(BrushPresets.highlighter, FloatArray(15) { it * 1.5f }, 11, erase = true))
        val out = ByteArrayOutputStream().also { VectorFile.write(it, all) }.toByteArray()
        val back = VectorFile.read(out.inputStream())
        assertEquals(all.map { it.seed }, back.map { it.seed })
        assertEquals(all.map { it.erase }, back.map { it.erase })
        assertEquals(all.map { it.brush }, back.map { it.brush })
        all.zip(back).forEach { (x, y) -> assertArrayEquals(x.points, y.points, 0f) }
        // Dibaca sepotong-sepotong hasilnya sama, dan tanpa perubahan bytenya tidak berubah.
        assertEquals(back.map { it.inkId }, VectorFile.items(out)!!.map { it.id })
        assertTrue(VectorFile.items(out)!!.zip(all).all { (i, s) -> VectorFile.same(i.stroke, s) })
        assertEquals(all.map { it.seed }, VectorFile.read(VectorFile.file(VectorFile.items(out)!!).inputStream()).map { it.seed })
    }
}
