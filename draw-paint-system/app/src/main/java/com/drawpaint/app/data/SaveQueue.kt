package com.drawpaint.app.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Menjalankan simpanan satu per satu sesuai urutan dikirim. Halaman bisa disimpan dua kali hampir bersamaan (berhenti
 * menulis lalu langsung pindah halaman); tanpa antrean, isi yang lebih lama bisa selesai belakangan dan menimpa yang baru.
 */
class SaveQueue(private val scope: CoroutineScope) {
    private var last: Job? = null

    @Synchronized
    fun submit(work: suspend () -> Unit): Job {
        val before = last
        return scope.launch { before?.join(); work() }.also { last = it }
    }
}
