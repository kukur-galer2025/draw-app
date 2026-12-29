package com.drawpaint.app.notes

import com.drawpaint.app.engine.Gif
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GifTest {
    private fun gif(w: Int, h: Int, frames: Int, ownColors: Boolean = false): ByteArray = ByteArrayOutputStream().apply {
        fun u16(v: Int) { write(v and 255); write(v shr 8) }
        write("GIF89a".toByteArray()); u16(w); u16(h); write(0x80); write(0); write(0)
        write(ByteArray(6))
        // Pengulangan, seperti GIF dari internet.
        write(byteArrayOf(0x21, 0xFF.toByte(), 11)); write("NETSCAPE2.0".toByteArray()); write(byteArrayOf(3, 1, 0, 0, 0))
        repeat(frames) {
            write(byteArrayOf(0x21, 0xF9.toByte(), 4, 0, 10, 0, 0, 0))
            write(0x2C); u16(0); u16(0); u16(w); u16(h); write(if (ownColors) 0x81 else 0)
            if (ownColors) write(ByteArray(12))
            // Datanya sengaja berisi tanda gambar dan penutup: keduanya tidak boleh ikut dihitung.
            write(byteArrayOf(2, 3, 0x2C, 0x3B, 0x21, 1, 0x3B, 0))
        }
        write(0x3B)
    }.toByteArray()

    @Test fun countsPictures() {
        for (own in listOf(false, true)) {
            val i = Gif.read(gif(40, 30, 5, own))!!
            assertEquals(40, i.width); assertEquals(30, i.height); assertEquals(5, i.frames); assertEquals(6000L, i.cells)
            assertTrue(i.moves)
        }
        assertFalse(Gif.read(gif(40, 30, 1))!!.moves)
    }

    @Test fun hugeOnesStayStill() {
        assertFalse(Gif.read(gif(2000, 30, 3))!!.moves)
        assertFalse(Gif.read(gif(1200, 1200, 60))!!.moves)
    }

    @Test fun brokenFilesNeverFail() {
        val whole = gif(40, 30, 3)
        for (n in 0..whole.size) Gif.read(whole.copyOf(n))?.let { assertTrue(it.frames in 0..3) }
        assertNull(Gif.read("PNG bukan GIF sama sekali".toByteArray()))
        assertNull(Gif.read(ByteArray(0)))
    }
}
