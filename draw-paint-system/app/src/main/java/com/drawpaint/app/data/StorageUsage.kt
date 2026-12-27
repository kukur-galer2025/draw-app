package com.drawpaint.app.data

import com.drawpaint.app.tr
import com.drawpaint.app.trMany
import java.io.File

/** Ruang yang dipakai aplikasi, dipilah menurut isinya. [autoVersions] = bagian [Kind.VERSIONS] yang dibuat sendiri. */
data class StorageUsage(val bytes: Map<Kind, Long>, val free: Long, val autoVersions: Long) {
    enum class Kind(val label: String) {
        NOTES(trMany("Buku catatan")), SKETCHES(trMany("Sketsa")), AUDIO(tr("Rekaman suara")), VERSIONS(tr("Riwayat versi")),
        TIMELAPSE(tr("Timelapse")), TRASH(tr("Sampah")), TEMPORARY(tr("Berkas sementara")),
    }

    operator fun get(k: Kind) = bytes[k] ?: 0L
    val total get() = bytes.values.sum()

    companion object {
        /** Berkas sementara yang lebih baru dari ini mungkin masih dipakai (ekspor atau impor yang sedang berjalan). */
        const val FRESH_MS = 60L * 60 * 1000

        fun measure(store: ArtworkStore, cache: File): StorageUsage {
            val out = HashMap<Kind, Long>()
            fun add(k: Kind, n: Long) { out[k] = (out[k] ?: 0L) + n }
            store.root.listFiles().orEmpty().forEach { dir ->
                if (!dir.isDirectory) { add(Kind.NOTES, dir.length()); return@forEach }
                val sketch = File(dir, ArtworkStore.META).exists() && !File(dir, ArtworkStore.PAGE_MARK).exists()
                val own = if (sketch) Kind.SKETCHES else Kind.NOTES
                dir.walkTopDown().filter { it.isFile }.forEach { f ->
                    add(when (f.relativeTo(dir).invariantSeparatorsPath.substringBefore('/', "")) { "audio" -> Kind.AUDIO; "versions" -> Kind.VERSIONS; "timelapse" -> Kind.TIMELAPSE; else -> own }, f.length())
                }
            }
            add(Kind.TRASH, Trash(store).size())
            add(Kind.TEMPORARY, stale(cache, System.currentTimeMillis()).sumOf { it.length() })
            val autos = store.root.list().orEmpty().sumOf { id -> store.autoVersions(id).sumOf { v -> v.walkTopDown().filter { it.isFile }.sumOf { it.length() } } }
            return StorageUsage(out, store.root.usableSpace, autos)
        }

        private fun stale(cache: File, now: Long) = cache.walkTopDown().filter { it.isFile && now - it.lastModified() > FRESH_MS }.toList()

        fun clearTemporary(cache: File) = stale(cache, System.currentTimeMillis()).forEach { it.delete() }

        /** Hapus semua gambar timelapse kecuali milik karya [keep] yang sedang terbuka (masih menambah gambar). */
        fun clearTimelapse(store: ArtworkStore, keep: Set<String>) =
            store.root.listFiles().orEmpty().filter { it.isDirectory && it.name !in keep }.forEach { File(it, "timelapse").deleteRecursively() }
    }
}
