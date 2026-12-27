package com.drawpaint.app.data.cloud

import com.drawpaint.app.data.text
import org.json.JSONObject

/**
 * Komentar di buku bersama. Komentar utama menempel di titik halaman ([x], [y] koordinat dokumen);
 * balasan ([parentId] terisi) tidak punya titik sendiri. [pageId] = id halaman lokal.
 */
data class NoteComment(
    val id: String,
    val pageId: String,
    val parentId: String?,
    val body: String,
    val x: Float,
    val y: Float,
    val userId: Long,
    val userName: String,
    val userColor: String,
    val resolved: Boolean,
    val createdAt: String,
    /** Nama anggota yang disebut dengan @. */
    val mentions: List<String> = emptyList(),
) {
    val isRoot get() = parentId == null

    companion object {
        /** Dari respons server; null bila halamannya belum ada di perangkat ini. */
        fun from(o: JSONObject, localPage: (String) -> String?): NoteComment? {
            val page = localPage(o.text("page_id")) ?: return null
            val user = o.optJSONObject("user")
            fun str(k: String) = if (o.isNull(k)) null else o.optString(k)
            return NoteComment(
                id = o.getString("id"),
                pageId = page,
                parentId = str("parent_id"),
                body = o.text("body"),
                x = if (o.isNull("x")) 0f else o.optDouble("x").toFloat(),
                y = if (o.isNull("y")) 0f else o.optDouble("y").toFloat(),
                userId = user?.optLong("id") ?: -1L,
                userName = user?.text("name")?.takeIf { it.isNotEmpty() } ?: "Anggota terhapus",
                userColor = user?.text("color")?.takeIf { it.isNotEmpty() } ?: "#73737D",
                resolved = str("resolved_at") != null,
                createdAt = o.text("created_at"),
                mentions = o.optJSONArray("mentions")?.objects().orEmpty().map { it.text("name") },
            )
        }
    }
}

/** Satu utas: komentar utama dan balasannya (urut waktu). */
data class CommentThread(val root: NoteComment, val replies: List<NoteComment>)

object Comments {
    const val MAX_BODY = 2000

    fun threads(all: List<NoteComment>): List<CommentThread> {
        val replies = all.filter { !it.isRoot }.groupBy { it.parentId }
        return all.filter { it.isRoot }.map { CommentThread(it, replies[it.id].orEmpty()) }
    }

    /** Utas yang tampil di halaman [pageId]. */
    fun on(threads: List<CommentThread>, pageId: String, showResolved: Boolean) =
        threads.filter { it.root.pageId == pageId && (showResolved || !it.root.resolved) }

    fun canEdit(c: NoteComment, me: Long) = c.userId == me
    fun canResolve(c: NoteComment, me: Long, role: CloudRole) = c.isRoot && (c.userId == me || role.canEdit)
    fun canDelete(c: NoteComment, me: Long, role: CloudRole) = c.userId == me || role == CloudRole.OWNER
}
