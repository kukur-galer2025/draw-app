package com.drawpaint.app.notes

import com.drawpaint.app.engine.BrushPresets
import com.drawpaint.app.engine.UndoManager
import com.drawpaint.app.engine.VectorEdit
import com.drawpaint.app.engine.VectorStroke
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Riwayat urungkan: tidak menghabiskan memori, dan selalu kembali ke isi yang sama. */
class UndoHistoryTest {
    private fun ink(seed: Long, numbers: Int = 250) = VectorStroke(BrushPresets.notePen, FloatArray(numbers), seed)
    private fun UndoManager.steps(): Int { var n = 0; while (popUndo() != null) n++; return n }

    @Test fun oldestStepsGoWhenThereAreTooMany() {
        val undo = UndoManager(maxSteps = 5, releaseLayer = {})
        repeat(12) { undo.push(VectorEdit("tinta", List(it) { i -> ink(i.toLong()) })) }
        assertEquals("yang terbaru yang disimpan", 11, (undo.popUndo() as VectorEdit).strokes.size)
        assertEquals(4, undo.steps())
    }

    @Test fun oldestStepsGoWhenMemoryRunsShortButOneAlwaysStays() {
        val undo = UndoManager(maxBytes = 3_500, releaseLayer = {})
        repeat(10) { undo.push(VectorEdit("tinta", listOf(ink(it.toLong())))) } // 1.000 byte per langkah
        assertEquals(3, undo.steps())
        undo.push(VectorEdit("tinta", listOf(ink(1, numbers = 5_000))))
        assertTrue("goresan terakhir selalu bisa diurungkan", undo.canUndo)
    }

    @Test fun trimmingFreesOldStepsFirst() {
        val undo = UndoManager(releaseLayer = {})
        repeat(6) { undo.push(VectorEdit("tinta", listOf(ink(it.toLong())))) }
        undo.trim(2_000)
        assertEquals(5L, (undo.popUndo() as VectorEdit).strokes.single().seed)
        assertEquals(1, undo.steps())
        undo.trim(0)
        assertFalse(undo.canUndo)
    }

    @Test fun typingIsUndoneAtOnceButNotTogetherWithWhatCameBefore() {
        val undo = UndoManager(releaseLayer = {})
        undo.push(VectorEdit("tinta", emptyList()))
        repeat(8) { undo.push(VectorEdit("objek", List(it) { i -> ink(i.toLong()) }, session = 7)) }
        undo.push(VectorEdit("objek", listOf(ink(1)), session = 8))
        assertEquals(1, (undo.popUndo() as VectorEdit).strokes.size)
        assertEquals("kembali ke sebelum mengetik", 0, (undo.popUndo() as VectorEdit).strokes.size)
        assertEquals("tinta", (undo.popUndo() as VectorEdit).layerId)
    }

    @Test fun newWorkAfterAnUndoDropsTheRedo() {
        val undo = UndoManager(releaseLayer = {})
        repeat(3) { undo.push(VectorEdit("tinta", emptyList())) }
        undo.pushRedo(undo.popUndo()!!)
        assertTrue(undo.canRedo)
        undo.push(VectorEdit("tinta", emptyList()))
        assertFalse(undo.canRedo)
    }

    @Test fun hundredsOfUndosAndRedosEndWhereTheyStarted() {
        val undo = UndoManager(maxSteps = 500, releaseLayer = {})
        var page = emptyList<VectorStroke>()
        repeat(300) { undo.push(VectorEdit("tinta", page)); page = page + ink(it.toLong(), 20) }
        val full = page
        repeat(4) {
            while (undo.canUndo) { val e = undo.popUndo() as VectorEdit; undo.pushRedo(VectorEdit("tinta", page)); page = e.strokes }
            assertTrue(page.isEmpty())
            while (undo.canRedo) { val e = undo.popRedo() as VectorEdit; undo.pushUndoFromRedo(VectorEdit("tinta", page)); page = e.strokes }
            assertEquals(full, page)
        }
    }
}
