package com.drawpaint.app.data.cloud

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Satu buku disinkron dari satu tempat pada satu waktu: sesi editornya, atau pengiriman di latar setelah bukunya ditutup.
 * Keduanya menulis halaman dan cloud.json yang sama. Yang di latar mengalah begitu bukunya dibuka lagi.
 */
internal object SyncTurn {
    private const val WAIT_MS = 10_000L

    private class Turn { val lock = Mutex(); var waiting = 0; var background: Job? = null }
    private val turns = HashMap<String, Turn>()
    private fun of(book: String) = synchronized(turns) { turns.getOrPut(book) { Turn() } }

    /** Buku [book] dibuka. Dipanggil sebelum halamannya dibaca; gilirannya kemudian diambil dengan [take]. */
    fun want(book: String) { val t = of(book); synchronized(t) { t.waiting++; t.background?.cancel() } }

    suspend fun take(book: String) { val t = of(book); try { t.lock.lock() } finally { synchronized(t) { t.waiting-- } } }

    fun leave(book: String) = of(book).lock.unlock()

    /** Ada yang membuka buku ini lagi, jadi isi halamannya tidak boleh diganti dari latar. */
    fun wanted(book: String): Boolean { val t = of(book); return synchronized(t) { t.waiting > 0 } }

    /** Buku ini sedang ditangani sesi editornya, atau sebentar lagi. */
    fun busy(book: String) = wanted(book) || of(book).lock.isLocked

    /** Kerjakan [work] selama paling lama [limitMs], atau sampai bukunya dibuka lagi. Gilirannya sudah dipegang pemanggil. */
    suspend fun yielding(book: String, limitMs: Long, work: suspend () -> Unit) = coroutineScope {
        val t = of(book)
        val job = launch(start = CoroutineStart.LAZY) { withTimeoutOrNull(limitMs) { work() } }
        synchronized(t) { t.background = job; if (t.waiting > 0) job.cancel() }
        try { job.join() } finally { synchronized(t) { t.background = null } }
    }

    /** Seperti [yielding], untuk buku yang tidak sedang dibuka. False = gilirannya tidak didapat. */
    suspend fun inBackground(book: String, work: suspend () -> Unit): Boolean {
        if (wanted(book) || withTimeoutOrNull(WAIT_MS) { of(book).lock.lock() } == null) return false
        try { yielding(book, Long.MAX_VALUE, work) } finally { leave(book) }
        return true
    }
}
