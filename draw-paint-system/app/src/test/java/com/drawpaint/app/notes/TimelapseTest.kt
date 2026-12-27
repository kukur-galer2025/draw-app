package com.drawpaint.app.notes

import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.TimelapseEncoder
import com.drawpaint.app.data.TimelapseRatio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Video proses menggambar: lamanya, bentuknya, dan rekamannya. */
class TimelapseTest {
    @Test fun aShortRecordingGivesAShortVideo() {
        // Gambar terakhir selalu diam 2 detik.
        assertEquals("8 gambar tidak ditarik menjadi 30 detik", 4, TimelapseEncoder.length(8, 30))
        assertEquals(32, TimelapseEncoder.length(600, 30))
        assertEquals("rekaman panjang tetap sesuai pilihan", 17, TimelapseEncoder.length(5000, 15))
        assertEquals("penuh = satu frame tiap gambar", 12, TimelapseEncoder.length(300, 0))
    }

    @Test fun theVideoTakesTheShapeClosestToTheCanvas() {
        assertEquals(TimelapseRatio.WIDE, TimelapseRatio.closest(2560, 1480))
        assertEquals(TimelapseRatio.SQUARE, TimelapseRatio.closest(2000, 2000))
        assertEquals("A4 tegak", TimelapseRatio.PORTRAIT, TimelapseRatio.closest(1654, 2339))
        assertEquals(TimelapseRatio.STORY, TimelapseRatio.closest(1080, 2340))
    }

    @Test fun coloursSurviveTheVideoFormat() {
        fun of(vararg argb: Long) = TimelapseEncoder.Yuv(2, 2).apply { set(IntArray(4) { argb[it % argb.size].toInt() }) }
        fun TimelapseEncoder.Yuv.at() = listOf(y[0], u[0], v[0]).map { it.toInt() and 0xFF }
        assertEquals("putih", listOf(235, 128, 128), of(0xFFFFFFFF).at())
        assertEquals("hitam", listOf(16, 128, 128), of(0xFF000000).at())
        assertEquals("merah", listOf(82, 90, 240), of(0xFFFF0000).at())
        val half = of(0xFFFFFFFF, 0xFFFF0000)
        assertEquals("terang tiap piksel tetap sendiri-sendiri", listOf(235, 82, 235, 82), half.y.map { it.toInt() and 0xFF })
        assertTrue("garis merah setebal satu piksel masih terlihat merah", (half.v[0].toInt() and 0xFF) in 180..188)
    }

    @Test fun aVeryLongRecordingIsThinnedNotCut() {
        val base = File.createTempFile("proses", "").also { it.delete(); it.mkdirs() }
        try {
            val store = ArtworkStore(File(base, "artworks").apply { mkdirs() })
            val id = store.create("Sketsa", 100, 100)
            repeat(ArtworkStore.MAX_FRAMES) { store.nextFrame(id).writeText("$it") }
            assertEquals(ArtworkStore.MAX_FRAMES, store.timelapseFrames(id).size)
            store.nextFrame(id).writeText("baru")
            val kept = store.timelapseFrames(id)
            assertEquals(ArtworkStore.MAX_FRAMES / 2 + 1, kept.size)
            assertEquals("awal, tengah, dan akhirnya masih ada, tetap berurutan", listOf("0", "2", "4"), kept.take(3).map { it.readText() })
            assertEquals("baru", kept.last().readText())
        } finally {
            base.deleteRecursively()
        }
    }
}
