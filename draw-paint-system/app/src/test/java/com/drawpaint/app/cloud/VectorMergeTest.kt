package com.drawpaint.app.cloud

import com.drawpaint.app.data.cloud.PageMerge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

class VectorMergeTest {
    /** Satu goresan vector.bin: brush JSON, seed, erase, titik. */
    private fun stroke(seed: Long, vararg pts: Float): ByteArray {
        val bos = ByteArrayOutputStream()
        DataOutputStream(bos).use { o ->
            o.writeUTF("""{"id":"note_pen","color":-16777216}""")
            o.writeLong(seed); o.writeBoolean(false)
            o.writeInt(pts.size); pts.forEach { o.writeFloat(it) }
        }
        return bos.toByteArray()
    }

    private fun seeds(file: ByteArray?): List<Long> =
        PageMerge.vectorChunks(file)!!.map { c -> java.nio.ByteBuffer.wrap(c).let { b -> b.position(2 + (b.short.toInt() and 0xFFFF)); b.long } }

    private val a = stroke(1, 1f, 1f, 1f, 0f, 0f)
    private val b = stroke(2, 2f, 2f, 1f, 0f, 0f)
    private val c = stroke(3, 3f, 3f, 1f, 0f, 0f, 4f, 4f, 1f, 0f, 10f)
    private val d = stroke(4, 5f, 5f, 1f, 0f, 0f)

    @Test fun keepsOurOrderDropsTheirDeletionsAndAddsTheirNewStrokes() {
        val base = PageMerge.vectorFile(listOf(a, b))
        val mine = PageMerge.vectorFile(listOf(a, b, c))   // kita menambah C
        val theirs = PageMerge.vectorFile(listOf(b, d))    // mereka menghapus A dan menambah D
        assertEquals(listOf(2L, 3L, 4L), seeds(PageMerge.mergeVectors(base, mine, theirs)))
    }

    @Test fun ourDeletionStaysDeletedAndSameNewStrokeIsNotDuplicated() {
        val base = PageMerge.vectorFile(listOf(a, b))
        val mine = PageMerge.vectorFile(listOf(b, c))      // kita menghapus A, menambah C
        val theirs = PageMerge.vectorFile(listOf(a, b, c)) // mereka juga punya C yang sama (sudah tersinkron langsung)
        assertEquals(listOf(2L, 3L), seeds(PageMerge.mergeVectors(base, mine, theirs)))
        // Tanpa asal bersama: semua goresan mereka yang belum kita punya ditambahkan.
        assertEquals(listOf(3L, 1L), seeds(PageMerge.mergeVectors(null, PageMerge.vectorFile(listOf(c)), PageMerge.vectorFile(listOf(a)))))
    }

    @Test fun meshMovesStrokePointsWithTheTransform() {
        // Kotak 10×10 digeser (5, 5) dan diperbesar 2×: titik ikut, ketebalan dikali 2.
        val mesh = com.drawpaint.app.engine.Mesh(1, 1, floatArrayOf(0f, 0f, 10f, 10f), floatArrayOf(5f, 5f, 25f, 5f, 5f, 25f, 25f, 25f))
        val p = FloatArray(2)
        mesh.map(5f, 5f, p); assertEquals(15f, p[0], 1e-4f); assertEquals(15f, p[1], 1e-4f)
        mesh.map(0f, 10f, p); assertEquals(5f, p[0], 1e-4f); assertEquals(25f, p[1], 1e-4f)
        mesh.map(12f, 5f, p); assertEquals(29f, p[0], 1e-4f) // di luar kotak: ikut diekstrapolasi
        assertEquals(2f, mesh.areaScale(), 1e-4f)
    }

    @Test fun roundTripAndBrokenFilesFallBack() {
        val f = PageMerge.vectorFile(listOf(a, c))
        assertEquals(listOf(1L, 3L), seeds(f))
        assertNull(PageMerge.mergeVectors(null, "rusak".toByteArray(), f))
        assertNull(PageMerge.vectorChunks(f.copyOf(f.size / 2)))
    }
}
