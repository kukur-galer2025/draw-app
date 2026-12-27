package com.drawpaint.app.data

import android.content.Context
import android.os.Build
import com.drawpaint.app.data.cloud.CloudApi
import org.json.JSONObject

/** Versi baru yang ditawarkan server. */
data class AppRelease(val code: Long, val name: String, val notes: String, val url: String)

/**
 * Pemberitahuan versi baru untuk APK yang dibagikan sendiri. Memeriksa paling sering sekali sehari; aplikasi dari
 * Play Store tidak memeriksa karena diperbarui oleh Play Store.
 */
class AppUpdate(private val context: Context) {
    private val prefs = context.getSharedPreferences("app_update", Context.MODE_PRIVATE)

    val installed: Long get() = context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode

    private fun fromPlayStore(): Boolean = runCatching {
        val pm = context.packageManager
        val by = if (Build.VERSION.SDK_INT >= 30) pm.getInstallSourceInfo(context.packageName).installingPackageName
        else @Suppress("DEPRECATION") pm.getInstallerPackageName(context.packageName)
        by == "com.android.vending"
    }.getOrDefault(false)

    /** Versi baru yang belum ditutup pengguna; null = tidak ada. [force] = diminta pengguna: selalu bertanya ke server dan tidak menyembunyikan apa pun. */
    suspend fun check(api: CloudApi, now: Long = System.currentTimeMillis(), force: Boolean = false): AppRelease? {
        if (fromPlayStore()) return null
        val last = prefs.getLong("checked", 0L)
        if (!force && !due(last, now)) return cached(api.base)
        val app = api.get("/api/v1/config").optJSONObject("app")
        prefs.edit().putLong("checked", now).putString("app", app?.toString()).apply()
        return cached(api.base, all = force)
    }

    private fun cached(server: String, all: Boolean = false): AppRelease? {
        val o = prefs.getString("app", null)?.let { runCatching { JSONObject(it) }.getOrNull() }
        return parse(o, server)?.takeIf { it.code > installed && (all || it.code > prefs.getLong("dismissed", 0L)) }
    }

    /** Jangan tawarkan versi ini lagi (versi berikutnya tetap ditawarkan). */
    fun dismiss(r: AppRelease) = prefs.edit().putLong("dismissed", r.code).apply()

    companion object {
        const val EVERY_MS = 24L * 60 * 60 * 1000

        /** Jam yang dimundurkan tidak boleh menghentikan pemeriksaan. */
        fun due(last: Long, now: Long) = now - last !in 0 until EVERY_MS

        /** Halaman unduhnya selalu di server yang sama, tidak mengikuti alamat dari jawaban server. */
        fun parse(o: JSONObject?, server: String): AppRelease? {
            val code = o?.optLong("version_code") ?: 0L
            if (o == null || code <= 0) return null
            fun s(k: String) = if (o.isNull(k)) "" else o.optString(k)
            val notes = o.optJSONArray("notes")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
            return AppRelease(code, s("version_name"), notes.joinToString(", "), "$server/unduh")
        }
    }
}
