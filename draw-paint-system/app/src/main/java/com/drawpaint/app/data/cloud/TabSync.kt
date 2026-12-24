package com.drawpaint.app.data.cloud

import org.json.JSONArray
import org.json.JSONObject

/** Tab buku yang terbuka + waktu perubahan terakhir dan waktu yang sudah terkirim (ms). */
interface TabPrefs {
    var openTabs: List<String>
    var openTabsUpdatedAt: Long
    var openTabsSentAt: Long
}

/**
 * Sinkron tab buku antar perangkat milik pengguna yang sama. Server menyimpan id buku cloud; buku yang hanya ada
 * di perangkat ini tetap jadi tab lokal. Yang lebih baru menang.
 */
object TabSync {
    const val MAX = 8

    /** Tab dari server (id cloud) dipetakan ke id lokal; tab buku lokal-saja tetap dipertahankan di belakang. */
    fun fromRemote(remote: List<String>, local: List<String>, remoteToLocal: Map<String, String>): List<String> {
        val cloudLocals = remoteToLocal.values.toSet()
        val mapped = remote.mapNotNull { remoteToLocal[it] }
        return (mapped + local.filter { it !in cloudLocals }).distinct().take(MAX)
    }

    fun toRemote(local: List<String>, remoteToLocal: Map<String, String>): List<String> {
        val localToRemote = remoteToLocal.entries.associate { (r, l) -> l to r }
        return local.mapNotNull { localToRemote[it] }.distinct().take(MAX)
    }

    /** True kalau tab lokal diganti dengan versi server. */
    suspend fun sync(api: CloudApi, prefs: TabPrefs, remoteToLocal: Map<String, String>): Boolean {
        fun adopt(me: JSONObject): Boolean {
            val at = me.optLong("open_tabs_updated_at")
            if (at <= prefs.openTabsUpdatedAt) return false
            val ids = me.optJSONArray("open_tabs")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
            prefs.openTabs = fromRemote(ids, prefs.openTabs, remoteToLocal)
            prefs.openTabsUpdatedAt = at
            prefs.openTabsSentAt = at
            return true
        }
        if (adopt(api.get("/api/v1/me").getJSONObject("data"))) return true
        if (prefs.openTabsUpdatedAt <= prefs.openTabsSentAt) return false
        val sentAt = prefs.openTabsUpdatedAt
        val res = api.patch("/api/v1/me", JSONObject()
            .put("open_tabs", JSONArray(toRemote(prefs.openTabs, remoteToLocal))).put("open_tabs_updated_at", sentAt))
        if (adopt(res.getJSONObject("data"))) return true
        prefs.openTabsSentAt = sentAt
        return false
    }
}
