package com.drawpaint.app.data.cloud

import android.content.Context
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.Story
import com.drawpaint.app.data.StoryMaker
import com.drawpaint.app.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.UUID

/** Satu link halaman bercerita yang masih bisa dibuka siapa pun. */
data class StoryLink(val id: String, val title: String, val url: String, val pages: Int, val lengthMs: Long, val voice: Boolean, val expiresAt: String) {
    companion object {
        fun from(o: JSONObject) = StoryLink(o.getString("id"), o.getString("title"), o.getString("url"), o.getInt("pages"), o.getLong("length_ms"), o.getBoolean("voice"), o.getString("expires_at"))
    }
}

/** Halaman bercerita di server: dibuat, didaftar, dan dicabut. */
class Stories(private val api: CloudApi) {
    /** Ukuran terbesar satu cerita (MB), atau null bila server ini belum mendukungnya. */
    suspend fun limit(): Long? = api.get("/api/v1/config").optJSONObject("stories")?.getLong("max_mb")

    suspend fun list(): List<StoryLink> = api.get(PATH).getJSONArray("data").let { a -> (0 until a.length()).map { StoryLink.from(a.getJSONObject(it)) } }

    /** Link-nya langsung mati dan isinya dihapus dari server. */
    suspend fun revoke(id: String) { api.delete("$PATH/$id") }

    /** Siapkan, kirim, dan terbitkan. [say] = yang sedang dikerjakan dan bagian yang sudah selesai (0..1). */
    suspend fun create(context: Context, store: ArtworkStore, plan: Story.Plan, voice: File?, title: String, days: Int, say: (String, Float) -> Unit): StoryLink = withContext(Dispatchers.IO) {
        val limit = limit() ?: throw IOException(tr("Server ini belum mendukung halaman bercerita."))
        val dir = File(context.cacheDir, "story_${UUID.randomUUID()}")
        val ctx = currentCoroutineContext()
        try {
            say(tr("Menyiapkan halaman…"), 0f)
            val made = StoryMaker.make(store, plan, voice, dir, { say(tr("Menyiapkan halaman…"), it * PREPARING) }) { ctx.isActive }
            if (made.size > limit * 1024 * 1024) throw IOException(tr("Ceritanya terlalu besar, maksimal %1\$s MB. Pilih satu halaman saja atau rekaman yang lebih pendek.", limit))
            val sizes = JSONObject().apply { made.files.forEach { put(it.name, it.length()) } }
            val id = api.post(PATH, JSONObject().put("title", title).put("days", days).put("pages", made.pages).put("length_ms", made.lengthMs).put("voice", made.voice).put("files", sizes)).getString("id")
            var published = false
            try {
                var sent = 0L
                for (f in made.files) sent = send(id, f, sent) { say(tr("Mengirim… %1\$s%%", (it * 100 / made.size)), PREPARING + (1 - PREPARING) * it / made.size) }
                retrying { api.post("$PATH/$id/publish") }.let { StoryLink.from(it.getJSONObject("data")) }.also { published = true }
            } finally {
                // Batal atau gagal: yang sudah terkirim tidak ditinggal di server.
                if (!published) withContext(NonCancellable) { runCatching { revoke(id) } }
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    private suspend fun send(id: String, f: File, before: Long, progress: (Long) -> Unit): Long {
        val size = f.length()
        var at = 0L
        RandomAccessFile(f, "r").use { raf ->
            while (at < size) {
                currentCoroutineContext().ensureActive()
                progress(before + at)
                val piece = ByteArray(minOf(PIECE, size - at).toInt())
                raf.seek(at); raf.readFully(piece)
                val got = retrying { api.putBytes("$PATH/$id/files/${f.name}?offset=$at", piece) }.getLong("received")
                if (got <= at) throw IOException(tr("Halamannya gagal dikirim. Coba lagi."))
                at = got
            }
        }
        progress(before + size)
        return before + size
    }

    private companion object {
        const val PATH = "/api/v1/stories"
        const val PIECE = 2L * 1024 * 1024
        /** Bagian kemajuan untuk menyiapkan berkasnya. */
        const val PREPARING = 0.3f
    }
}
