package com.drawpaint.app.data.cloud

import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.Flatten
import com.drawpaint.app.data.VectorFile

/** Memasukkan goresan yang menunggu di [PendingOps] ke isi halaman, tanpa membuka halamannya. */
internal object WaitingInk {
    /** False = sebagian untuk layer piksel (halaman dari versi lama) yang hanya bisa digambar kanvas; semuanya tetap menunggu. */
    fun settle(store: ArtworkStore, pageId: String): Boolean = store.writing(pageId) {
        val ops = PendingOps.read(store, pageId)
        val old = PageArchive.entries(store, pageId) { it == PageMerge.META || it.endsWith("/${ArtworkStore.VECTOR}") }
        val folded = InkFold.fold(old, ops)
        if (folded.painted) return@writing false
        var changed = false
        for ((name, file) in folded.page) {
            if (file === old[name] || PageMerge.bytesEqual(file, old[name])) continue
            val before = VectorFile.items(old[name]).orEmpty(); val after = VectorFile.items(file).orEmpty()
            val was = before.mapTo(HashSet()) { it.id }; val now = after.mapTo(HashSet()) { it.id }
            val touched = before.filter { it.id !in now } + after.filter { it.id !in was }
            if (touched.isEmpty()) continue
            store.replaceInk(pageId, name.removePrefix("layers/").substringBefore('/'), file, after.map { it.stroke }, touched.map { it.stroke })
            changed = true
        }
        PendingOps.done(store, pageId, ops.size)
        if (changed) Flatten.thumb(store, pageId)
        true
    }

    /** Bukunya dilepas dari server asal goresan ini. Yang hanya bisa digambar kanvas menunggu sebagai goresan kita sendiri. */
    fun keep(store: ArtworkStore, pageId: String) = store.writing(pageId) {
        if (PendingOps.has(store, pageId) && !settle(store, pageId))
            PendingOps.replace(store, pageId, PendingOps.read(store, pageId).map { PendingOps.own(it.put("seq", 0), 0) })
    }
}
