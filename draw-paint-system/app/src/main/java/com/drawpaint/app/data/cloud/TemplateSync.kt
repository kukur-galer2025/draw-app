package com.drawpaint.app.data.cloud

import com.drawpaint.app.data.PageTemplates
import com.drawpaint.app.data.PaperSpec
import com.drawpaint.app.data.text
import java.io.File
import java.io.IOException

/** Sinkron template kertas buatan sendiri antar perangkat pengguna yang sama. Template tidak pernah berubah, hanya dibuat atau dihapus. */
object TemplateSync {
    private const val PATH = "/api/v1/templates"

    /** Mengembalikan jumlah template yang gagal (dicoba lagi di sinkron berikutnya). */
    suspend fun sync(api: CloudApi, templates: PageTemplates): Int {
        var failed = 0
        // Yang dihapus di perangkat ini, mungkin saat offline.
        for (id in templates.deletedIds()) {
            try { api.delete("$PATH/$id") } catch (e: ApiException) { if (e.status != 404) { failed++; continue } }
            templates.forgetDeleted(id)
        }
        val waiting = templates.deletedIds().toSet()
        val res = api.get(PATH)
        res.optJSONArray("deleted")?.let { a -> for (i in 0 until a.length()) templates.remove(a.getString(i)) }
        val remote = res.getJSONArray("data").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
        val remoteIds = remote.mapTo(HashSet()) { it.getString("id") }
        for (o in remote) {
            val id = o.getString("id")
            if (id in waiting || templates.get(id) != null) continue
            runCatching {
                val tmp = File.createTempFile("tpl", ".img")
                try {
                    api.download("$PATH/$id/image", tmp)
                    templates.import(id, o.text("name"), PaperSpec.fromJson(o.optJSONObject("paper")), o.optLong("created_at"), tmp)
                } finally { tmp.delete() }
            }.onFailure { failed++ }
        }
        for (t in templates.list()) {
            if (t.id in remoteIds) continue
            try {
                api.uploadTemplate(PATH, t.id, t.name, t.paper.toJson(), t.createdAt, templates.imageFile(t.id))
            } catch (e: ApiException) {
                if (e.status == 410) templates.remove(t.id) else failed++
            } catch (e: IOException) {
                failed++
            }
        }
        return failed
    }
}
