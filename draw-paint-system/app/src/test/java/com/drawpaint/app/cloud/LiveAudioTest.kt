package com.drawpaint.app.cloud

import com.drawpaint.app.data.cloud.LiveAudio
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class LiveAudioTest {
    /** Satu frame ADTS palsu sepanjang [len] byte (header 7 byte + isi). */
    private fun frame(len: Int, fill: Int): ByteArray {
        val f = ByteArray(len) { fill.toByte() }
        f[0] = 0xFF.toByte(); f[1] = 0xF1.toByte(); f[2] = 0x50; f[3] = ((len shr 11) and 0x03).toByte()
        f[4] = ((len shr 3) and 0xFF).toByte(); f[5] = (((len and 0x07) shl 5) or 0x1F).toByte(); f[6] = 0xFC.toByte()
        return f
    }

    private fun temp(bytes: ByteArray) = File.createTempFile("live", ".aac").apply { writeBytes(bytes); deleteOnExit() }

    @Test fun cutsAtTheLastCompleteFrame() {
        val a = frame(200, 1); val b = frame(310, 2); val c = frame(150, 3)
        val f = temp(a + b + c.copyOf(90)) // frame terakhir masih ditulis perekam
        assertEquals(510L, LiveAudio.safeEnd(f, 0))
        assertEquals(510L, LiveAudio.safeEnd(f, 200))
        f.writeBytes(a + b + c)
        assertEquals(660L, LiveAudio.safeEnd(f, 510))
    }

    @Test fun noProgressWithoutACompleteFrameOrOnGarbage() {
        assertEquals(0L, LiveAudio.safeEnd(temp(frame(300, 1).copyOf(100)), 0))
        assertEquals(0L, LiveAudio.safeEnd(temp(ByteArray(400) { 7 }), 0))
        assertEquals(5L, LiveAudio.safeEnd(temp(ByteArray(5)), 5))
    }

    @Test fun piecesJoinBackToTheSameFile() {
        val all = frame(200, 1) + frame(120, 2) + frame(330, 3)
        val f = temp(all)
        val out = File.createTempFile("piece", ".aac").apply { deleteOnExit() }
        val joined = ArrayList<Byte>()
        var from = 0L
        for (end in listOf(200L, 650L)) {
            LiveAudio.copyRange(f, from, end, out)
            joined.addAll(out.readBytes().toList())
            from = end
        }
        assertArrayEquals(all, joined.toByteArray())
    }
}
