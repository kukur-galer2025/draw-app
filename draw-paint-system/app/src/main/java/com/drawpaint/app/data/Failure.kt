package com.drawpaint.app.data

import com.drawpaint.app.engine.GpuFailure
import com.drawpaint.app.tr
import java.io.FileNotFoundException

private fun causes(e: Throwable) = generateSequence(e) { it.cause }.take(8)

/** Kegagalan karena penyimpanan perangkat penuh. Android melaporkannya sebagai IOException biasa. */
fun storageFull(e: Throwable): Boolean = causes(e).any { it.message?.contains("ENOSPC") == true }

/**
 * Sebab kegagalan dalam kalimat yang bisa ditindaklanjuti, untuk disambung ke "Gagal …: ". Pesan bawaan sistem berbahasa
 * Inggris dan hanya dipakai bila sebabnya tidak dikenal.
 */
fun reasonOf(e: Throwable): String {
    val all = causes(e).toList()
    return when {
        all.any { it is GpuFailure } -> tr("Memori grafis perangkat penuh. Tutup aplikasi lain.")
        all.any { it is OutOfMemoryError } -> tr("Memori perangkat tidak cukup. Tutup aplikasi lain, lalu coba lagi.")
        storageFull(e) -> tr("Penyimpanan perangkat penuh. Kosongkan sedikit ruang, lalu coba lagi.")
        all.any { it is SecurityException } -> tr("Izin membuka berkas ini tidak diberikan. Pilih atau bagikan berkasnya sekali lagi.")
        all.any { it is FileNotFoundException } -> tr("Berkasnya tidak ditemukan. Mungkin sudah dipindahkan atau dihapus.")
        else -> all.firstNotNullOfOrNull { it.message?.takeIf(String::isNotBlank) } ?: tr("Sebabnya tidak diketahui.")
    }
}
