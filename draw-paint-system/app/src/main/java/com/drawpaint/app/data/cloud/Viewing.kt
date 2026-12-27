package com.drawpaint.app.data.cloud

import com.drawpaint.app.data.text
import org.json.JSONObject

/**
 * "Siapa sedang di halaman mana": tiap perangkat mengumumkan halaman yang sedang dibuka lewat client event
 * `client-viewing` di channel presence buku. Isinya id pengguna dan id halaman server (null = tidak di halaman mana pun).
 * Penampil web memakai format yang sama.
 */
object Viewing {
    const val EVENT = "viewing"

    fun payload(me: Long, remotePage: String?): JSONObject =
        JSONObject().put("user_id", me).put("page_id", remotePage ?: JSONObject.NULL)

    /**
     * Terapkan satu event ke peta pengguna → halaman lokal. Event dari diri sendiri diabaikan;
     * halaman yang belum ada di perangkat ini menghapus entri pengguna itu.
     */
    fun apply(current: Map<Long, String>, data: JSONObject?, me: Long, localPage: (String) -> String?): Map<Long, String> {
        val user = data?.optLong("user_id", -1L) ?: return current
        if (user < 0 || user == me) return current
        val remote = if (data.isNull("page_id")) null else data.text("page_id")
        val local = remote?.let(localPage)
        return if (local == null) current - user else current + (user to local)
    }
}
