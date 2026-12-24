package com.drawpaint.app.data.cloud

import java.io.File
import java.io.RandomAccessFile

/**
 * Rekaman dikirim per potongan selagi berjalan. File AAC ADTS terdiri dari frame berurutan,
 * jadi potongan dipotong di awal frame: tiap potongan dimulai dengan header ADTS dan frame terakhir
 * yang masih ditulis perekam tidak ikut terpotong.
 */
object LiveAudio {
    private const val HEADER = 7

    /**
     * Akhir potongan berikutnya: awal frame pertama sesudah [from] yang belum lengkap di [file]
     * (atau panjang file bila semua frame lengkap). [from] harus awal frame.
     * Sama dengan [from] bila belum ada frame lengkap atau data tidak dikenali.
     */
    fun safeEnd(file: File, from: Long): Long {
        val length = file.length()
        if (from >= length) return from
        RandomAccessFile(file, "r").use { raf ->
            val h = ByteArray(HEADER)
            var pos = from
            while (pos + HEADER <= length) {
                raf.seek(pos)
                raf.readFully(h)
                val frame = frameLength(h)
                if (frame <= 0 || pos + frame > length) break
                pos += frame
            }
            return pos
        }
    }

    /** Panjang frame dari header ADTS, -1 bila bukan header ADTS. */
    fun frameLength(h: ByteArray): Int {
        if ((h[0].toInt() and 0xFF) != 0xFF || (h[1].toInt() and 0xF6) != 0xF0) return -1
        val len = ((h[3].toInt() and 0x03) shl 11) or ((h[4].toInt() and 0xFF) shl 3) or ((h[5].toInt() and 0xE0) ushr 5)
        return if (len >= HEADER) len else -1
    }

    /** Salin byte [from, to) dari [file] ke [out]. */
    fun copyRange(file: File, from: Long, to: Long, out: File) {
        RandomAccessFile(file, "r").use { raf ->
            out.outputStream().use { o ->
                raf.seek(from)
                val buf = ByteArray(64 * 1024)
                var left = to - from
                while (left > 0) {
                    val n = raf.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                    if (n < 0) break
                    o.write(buf, 0, n)
                    left -= n
                }
            }
        }
    }
}
