package com.drawpaint.app.data

import com.drawpaint.app.tr
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Pindai dokumen lewat pemindai Google Play services: kamera dengan deteksi tepi otomatis, pelurusan, dan pembersih
 * bayangan. Hasilnya PDF yang lalu diimpor seperti PDF biasa (satu halaman pindaian = satu halaman catatan).
 */
object DocScanner {
    const val MAX_PAGES = 100

    private tailrec fun Context.activity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.activity()
        else -> null
    }

    /** Minta intent pemindai. [onError] dipanggil kalau Google Play services tidak ada atau modul belum bisa dipasang. */
    fun start(context: Context, onReady: (IntentSender) -> Unit, onError: (String) -> Unit) {
        val activity = context.activity() ?: return onError(tr("Pemindai tidak bisa dibuka di sini"))
        val options = GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true)
            .setPageLimit(MAX_PAGES)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_PDF)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .build()
        GmsDocumentScanning.getClient(options).getStartScanIntent(activity)
            .addOnSuccessListener(onReady)
            .addOnFailureListener {
                onError(tr("Pemindai belum tersedia. Pastikan Google Play services terbaru dan tersambung internet untuk pemasangan pertama."))
            }
    }

    /** PDF hasil pindaian dari hasil aktivitas, atau null kalau dibatalkan. */
    fun pdf(data: Intent?): Uri? = runCatching { GmsDocumentScanningResult.fromActivityResultIntent(data)?.pdf?.uri }.getOrNull()

    /** Nama buku pindaian, misal "Pindaian 24 Des 08.15". */
    fun defaultName(now: LocalDateTime = LocalDateTime.now()): String =
        tr("Pindaian ") + now.format(DateTimeFormatter.ofPattern("d MMM HH.mm", com.drawpaint.app.I18n.locale))
}
