package com.drawpaint.app.data.cloud

import org.json.JSONObject

enum class AlertKind { MENTION, REPLY, COMMENT }

/** Pemberitahuan komentar. Semua id adalah id server. */
data class CommentAlert(
    val id: String,
    val kind: AlertKind,
    val read: Boolean,
    val createdAt: String,
    val notebookId: String,
    val notebookTitle: String,
    val pageId: String,
    val threadId: String,
    val body: String,
    val userName: String,
    val userColor: String,
) {
    companion object {
        fun from(o: JSONObject): CommentAlert {
            val nb = o.optJSONObject("notebook"); val u = o.optJSONObject("user")
            return CommentAlert(
                o.getString("id"), when (o.optString("kind")) { "mention" -> AlertKind.MENTION; "reply" -> AlertKind.REPLY; else -> AlertKind.COMMENT },
                o.optBoolean("read"), o.optString("created_at"), nb?.optString("id").orEmpty(), nb?.optString("title").orEmpty(),
                o.optString("page_id"), o.optString("thread_id"), o.optString("body"),
                u?.optString("name").orEmpty(), u?.optString("color")?.takeIf { it.isNotEmpty() } ?: "#73737D",
            )
        }
    }
}

data class AlertPage(val alerts: List<CommentAlert>, val unread: Int)

object Alerts {
    /** Terbaru dulu, paling banyak 50. [after] = hanya yang lebih baru dari id itu. */
    suspend fun load(api: CloudApi, after: String? = null, unreadOnly: Boolean = false): AlertPage {
        val res = api.get("/api/v1/alerts", mapOf("after" to after, "unread" to if (unreadOnly) 1 else null))
        return AlertPage(res.getJSONArray("data").objects().map(CommentAlert::from), res.optInt("unread"))
    }

    suspend fun readThread(api: CloudApi, threadId: String) { api.post("/api/v1/alerts/read", JSONObject().put("thread_id", threadId)) }

    suspend fun readAll(api: CloudApi) { api.post("/api/v1/alerts/read", JSONObject().put("all", true)) }
}

/** Menyebut anggota di komentar: "@Nama Lengkap". Server yang menentukan siapa yang diberi tahu. */
object Mentions {
    /** Nama yang sedang diketik setelah "@" tepat sebelum [cursor]; null = tidak sedang menyebut siapa pun. */
    fun query(text: String, cursor: Int): String? {
        val head = text.take(cursor)
        val at = head.lastIndexOf('@')
        if (at < 0 || (at > 0 && !head[at - 1].isWhitespace() && head[at - 1] != '(')) return null
        val q = head.substring(at + 1)
        return q.takeIf { it.length <= 40 && '\n' !in it && !it.startsWith(" ") }
    }

    fun suggest(names: List<String>, query: String): List<String> {
        val q = query.trim().lowercase()
        // Nama yang sudah lengkap diikuti spasi: selesai menyebut.
        if (query.endsWith(" ") && names.any { it.lowercase() == q }) return emptyList()
        return names.distinct().filter { n -> n.lowercase().startsWith(q) || n.lowercase().split(' ').any { it.startsWith(q) } }.take(5)
    }

    /** Ganti "@potongan" sebelum [cursor] dengan nama lengkap; mengembalikan teks dan posisi kursor baru. */
    fun insert(text: String, cursor: Int, name: String): Pair<String, Int> {
        val at = text.take(cursor).lastIndexOf('@')
        if (at < 0) return text to cursor
        val done = text.substring(0, at) + "@$name "
        return done + text.substring(cursor).removePrefix(" ") to done.length
    }

    /** Letak "@nama" anggota yang benar-benar disebut di [body], untuk ditebalkan. */
    fun spans(body: String, names: List<String>): List<IntRange> {
        val out = ArrayList<IntRange>()
        for (n in names.filter { it.isNotBlank() }.sortedByDescending { it.length }) {
            var i = body.indexOf("@$n", ignoreCase = true)
            while (i >= 0) {
                val r = i..i + n.length
                if (out.none { it.first <= r.last && r.first <= it.last }) out.add(r)
                i = body.indexOf("@$n", r.last, ignoreCase = true)
            }
        }
        return out.sortedBy { it.first }
    }
}
