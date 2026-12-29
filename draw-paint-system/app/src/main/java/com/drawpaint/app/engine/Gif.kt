package com.drawpaint.app.engine

/** Isi berkas GIF yang perlu diketahui sebelum menggerakkannya. */
object Gif {
    /** [frames] = banyak gambar di dalamnya; [cells] = luas semua gambarnya, yaitu memori yang dipakai saat bergerak. */
    class Info(val width: Int, val height: Int, val frames: Int, val cells: Long) {
        val moves get() = frames > 1 && width > 0 && height > 0 && width <= MAX_SIDE && height <= MAX_SIDE && cells <= MAX_CELLS
    }

    fun its(head: ByteArray) = head.size >= 6 && head[0] == 'G'.code.toByte() && head[1] == 'I'.code.toByte() && head[2] == 'F'.code.toByte() && head[3] == '8'.code.toByte()

    /** Null = bukan GIF. Berkas yang terpotong dihitung sampai gambar terakhir yang utuh. */
    fun read(b: ByteArray): Info? {
        if (!its(b) || b.size < 13) return null
        fun u8(i: Int) = b[i].toInt() and 0xFF
        fun u16(i: Int) = u8(i) or (u8(i + 1) shl 8)
        val width = u16(6); val height = u16(8)
        var at = 13 + table(u8(10))
        var frames = 0; var cells = 0L
        /** Lewati potongan data sampai penutupnya; -1 = berkasnya habis. */
        fun blocks(from: Int): Int {
            var i = from
            while (i < b.size) { val n = u8(i); i++; if (n == 0) return i; i += n }
            return -1
        }
        while (at in 0 until b.size) when (u8(at)) {
            0x21 -> at = blocks(at + 2)
            0x2C -> {
                if (at + 10 >= b.size) break
                val w = u16(at + 5); val h = u16(at + 7)
                at = blocks(at + 10 + table(u8(at + 9)) + 1)
                if (at < 0) break
                frames++
                cells += w.toLong() * h
            }
            else -> break
        }
        return Info(width, height, frames, cells)
    }

    /** Panjang daftar warna menurut tandanya. */
    private fun table(flags: Int) = if (flags and 0x80 == 0) 0 else 3 shl ((flags and 7) + 1)

    /** Berkas yang lebih besar dari ini disimpan sebagai gambar diam. */
    const val MAX_BYTES = 8 * 1024 * 1024
    private const val MAX_SIDE = 1280
    private const val MAX_CELLS = 48L * 1024 * 1024
}
