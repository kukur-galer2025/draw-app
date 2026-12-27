package com.drawpaint.app.data.cloud

/**
 * Memisahkan perubahan yang sudah dikirim satu per satu (goresan, hapusan, tulisan kolaborator) dari perubahan lain di
 * halaman (foto, teks, kertas, urungkan), yang hanya bisa dikirim sebagai isi halaman.
 *
 * Yang dikirim satu per satu didaftarkan dengan [told] sebelum mesin gambar melaporkan perubahannya lewat [changed].
 */
internal class ChangeLedger {
    private val told = HashMap<String, Int>()

    @Synchronized fun told(page: String) { told[page] = (told[page] ?: 0) + 1 }

    /** [page] berubah [count] kali; true = sebagian belum dikirim dengan cara lain. */
    @Synchronized fun changed(page: String, count: Int): Boolean {
        val known = told[page] ?: 0
        if (known > count) told[page] = known - count else told.remove(page)
        return count > known
    }

    /** [page] baru dibuka: catatan yang tersisa tidak berlaku lagi. */
    @Synchronized fun opened(page: String) { told.remove(page) }
}
