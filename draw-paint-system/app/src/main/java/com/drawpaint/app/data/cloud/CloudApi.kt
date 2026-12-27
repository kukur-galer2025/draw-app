package com.drawpaint.app.data.cloud

import com.drawpaint.app.data.text
import com.drawpaint.app.tr
import android.content.Context
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dispatcher
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.io.RandomAccessFile
import java.net.URLEncoder
import java.security.MessageDigest

/** Pengguna yang sedang masuk ke server kolaborasi. */
/** [hasPassword] = false: dibuat lewat Google dan belum punya kata sandi sendiri. */
data class CloudUser(val id: Long, val name: String, val email: String, val color: String, val hasPassword: Boolean = true)

class ApiException(val status: Int, message: String, val code: String? = null, val body: JSONObject? = null) : IOException(message) {
    /** Sudah tidak ada, atau bukan (lagi) untuk akun ini. */
    val noAccess get() = status == 403 || status == 404
}

/** Akun dan alamat server. Dipisah dari Android supaya klien bisa diuji di JVM melawan server asli. */
interface AccountStore {
    val user: StateFlow<CloudUser?>
    var server: String
    val token: String?
    val signedIn get() = token != null && user.value != null
    var autoSync: Boolean
    var ignored: Set<String>
    var localOnly: Set<String>
    fun signIn(token: String, user: CloudUser)
    fun update(user: CloudUser)
    fun signOut()
}

/** Token dan alamat server, disimpan di SharedPreferences privat aplikasi. */
class CloudAccount private constructor(context: Context) : AccountStore {
    private val prefs = context.getSharedPreferences("cloud", Context.MODE_PRIVATE)
    private val _user = MutableStateFlow(readUser())
    override val user: StateFlow<CloudUser?> = _user

    override var server: String
        get() = prefs.getString("server", DEFAULT_SERVER) ?: DEFAULT_SERVER
        set(v) = prefs.edit().putString("server", v.trim().trimEnd('/').ifEmpty { DEFAULT_SERVER }).apply()

    override val token: String? get() = prefs.getString("token", null)

    /** Sinkron otomatis semua buku catatan milik sendiri ke cloud. */
    override var autoSync: Boolean
        get() = prefs.getBoolean("auto_sync", true)
        set(v) = prefs.edit().putBoolean("auto_sync", v).apply()

    /** Buku cloud yang sengaja dihapus dari perangkat ini: tidak diunduh lagi oleh sinkron otomatis. */
    override var ignored: Set<String>
        get() = prefs.getStringSet("ignored", emptySet()).orEmpty().toSet()
        set(v) = prefs.edit().putStringSet("ignored", v.toSet()).apply()

    /** Buku di perangkat ini (id lokal) yang sengaja dilepas dari cloud: tidak diunggah oleh sinkron otomatis. */
    override var localOnly: Set<String>
        get() = prefs.getStringSet("local_only", emptySet()).orEmpty().toSet()
        set(v) = prefs.edit().putStringSet("local_only", v.toSet()).apply()

    override fun signIn(token: String, user: CloudUser) {
        prefs.edit().putString("token", token).putLong("uid", user.id).putString("name", user.name)
            .putString("email", user.email).putString("color", user.color).putBoolean("has_password", user.hasPassword).apply()
        _user.value = user
    }

    override fun update(user: CloudUser) {
        prefs.edit().putString("name", user.name).putString("color", user.color).apply()
        _user.value = user
    }

    override fun signOut() {
        prefs.edit().remove("token").remove("uid").remove("name").remove("email").remove("color").remove("has_password").apply()
        _user.value = null
    }

    private fun readUser(): CloudUser? {
        if (prefs.getString("token", null) == null) return null
        return CloudUser(prefs.getLong("uid", 0), prefs.getString("name", "") ?: "", prefs.getString("email", "") ?: "",
            prefs.getString("color", "#3949AB") ?: "#3949AB", prefs.getBoolean("has_password", true))
    }

    companion object {
        const val DEFAULT_SERVER = "https://draw.amania.id"
        @Volatile private var instance: CloudAccount? = null
        fun get(context: Context): CloudAccount =
            instance ?: synchronized(this) { instance ?: CloudAccount(context.applicationContext).also { instance = it } }
    }
}

/** Klien HTTP untuk API /api/v1. Semua fungsi suspend dan berjalan di Dispatchers.IO. */
class CloudApi(val account: AccountStore) {

    val base get() = account.server

    suspend fun get(path: String, query: Map<String, Any?> = emptyMap()): JSONObject =
        call("GET", path + queryString(query), null)

    suspend fun post(path: String, body: JSONObject? = JSONObject(), socketId: String? = null): JSONObject =
        call("POST", path, (body ?: JSONObject()).toString().toRequestBody(JSON), socketId)

    suspend fun put(path: String, body: JSONObject, socketId: String? = null): JSONObject =
        call("PUT", path, body.toString().toRequestBody(JSON), socketId)

    /** Kirim [bytes] apa adanya (potongan dokumen yang akan diubah ke PDF). */
    suspend fun putBytes(path: String, bytes: ByteArray): JSONObject = call("PUT", path, bytes.toRequestBody(OCTET))

    suspend fun patch(path: String, body: JSONObject, socketId: String? = null): JSONObject =
        call("PATCH", path, body.toString().toRequestBody(JSON), socketId)

    suspend fun delete(path: String, body: JSONObject? = null, socketId: String? = null): JSONObject =
        call("DELETE", path, body?.toString()?.toRequestBody(JSON), socketId)

    /** Kirim halaman untuk dibaca AI. Jawabannya bisa jauh lebih lama daripada permintaan biasa. */
    suspend fun askAi(path: String, body: MultipartBody): JSONObject = call("POST", path, body, client = patient)

    /** Upload file langsung (≤ 20 MB) sebagai aset buku. */
    suspend fun uploadAsset(notebookId: String, file: File, kind: String, mime: String, socketId: String? = null): JSONObject {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("kind", kind)
            .addFormDataPart("file", file.name, file.asRequestBody(mime.toMediaType()))
            .build()
        return call("POST", "/api/v1/notebooks/$notebookId/assets", body, socketId).getJSONObject("data")
    }

    suspend fun uploadTemplate(path: String, id: String, name: String, paper: JSONObject, createdAt: Long, image: File): JSONObject {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("id", id).addFormDataPart("name", name)
            .addFormDataPart("paper", paper.toString()).addFormDataPart("created_at", createdAt.toString())
            .addFormDataPart("file", image.name, image.asRequestBody("image/png".toMediaType()))
            .build()
        return call("POST", path, body).getJSONObject("data")
    }

    /**
     * Upload file sebesar apa pun (rekaman berjam-jam): langsung bila kecil,
     * kalau tidak per potongan 4 MB. Potongan yang sudah diterima server tidak dikirim ulang.
     */
    suspend fun uploadFile(notebookId: String, file: File, kind: String, mime: String, socketId: String? = null): JSONObject {
        val size = file.length()
        if (size <= DIRECT_MAX_BYTES) return uploadAsset(notebookId, file, kind, mime, socketId)
        val base = "/api/v1/notebooks/$notebookId/uploads"
        val start = post(base, JSONObject().put("kind", kind).put("mime", mime).put("filename", file.name)
            .put("size", size).put("sha256", sha256(file)).put("chunk_size", CHUNK_BYTES))
        if (start.optBoolean("complete")) return start.getJSONObject("asset")
        val id = start.getString("id")
        val chunkSize = start.getLong("chunk_size")
        val count = start.getInt("chunk_count")
        val received = start.optJSONArray("received")?.let { a -> (0 until a.length()).map { a.getInt(it) }.toSet() }.orEmpty()
        withContext(Dispatchers.IO) {
            RandomAccessFile(file, "r").use { raf ->
                for (i in 0 until count) {
                    if (i in received) continue
                    val len = minOf(chunkSize, size - i * chunkSize).toInt()
                    val buf = ByteArray(len)
                    raf.seek(i * chunkSize)
                    raf.readFully(buf)
                    call("PUT", "$base/$id/chunks/$i", buf.toRequestBody(OCTET))
                }
            }
        }
        return post("$base/$id/complete", JSONObject(), socketId).getJSONObject("asset")
    }

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) { val n = input.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    suspend fun download(path: String, dest: File) = withContext(Dispatchers.IO) {
        val req = request(path).get().build()
        send(req) { res ->
            if (!res.isSuccessful) throw ApiException(res.code, tr("Gagal mengunduh (%1\$s)", res.code))
            val tmp = File(dest.parentFile, dest.name + ".part")
            res.body!!.byteStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
            if (!tmp.renameTo(dest)) { dest.delete(); tmp.renameTo(dest) }
        }
    }

    /** Otorisasi channel websocket privat/presence (tanpa prefix /v1). */
    suspend fun broadcastAuth(socketId: String, channel: String): JSONObject =
        post("/api/broadcasting/auth", JSONObject().put("socket_id", socketId).put("channel_name", channel))

    private suspend fun call(method: String, path: String, body: RequestBody?, socketId: String? = null, client: OkHttpClient = http): JSONObject =
        withContext(Dispatchers.IO) {
            val b = request(path)
            if (socketId != null) b.header("X-Socket-ID", socketId)
            val req = when (method) {
                "GET" -> b.get()
                "DELETE" -> if (body != null) b.delete(body) else b.delete()
                else -> b.method(method, body ?: ByteArray(0).toRequestBody(JSON))
            }.build()
            send(req, client) { res ->
                val text = res.body?.string().orEmpty()
                val json = runCatching { if (text.trimStart().startsWith("[")) JSONObject().put("data", JSONArray(text)) else JSONObject(text) }
                    .getOrDefault(JSONObject())
                if (res.code == 401 && path != "/api/v1/auth/login") account.signOut()
                if (!res.isSuccessful) {
                    val firstError = json.optJSONObject("errors")?.let { e -> e.keys().asSequence().firstOrNull()?.let { e.optJSONArray(it)?.optString(0) } }
                    throw ApiException(res.code, ServerWords.of(res.code, firstError ?: json.text("message")), json.text("code").ifEmpty { null }, json)
                }
                json
            }
        }

    /** Kirim [req] lalu [read] jawabannya. Berhenti begitu coroutine-nya dibatalkan, tanpa menunggu server yang tidak menjawab. */
    private suspend fun <T> send(req: Request, client: OkHttpClient = http, read: (Response) -> T): T = suspendCancellableCoroutine { wait ->
        val call = client.newCall(req)
        wait.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = wait.resumeWithException(e)
            override fun onResponse(call: Call, response: Response) = wait.resumeWith(runCatching { response.use(read) })
        })
    }

    private fun request(path: String): Request.Builder {
        val b = Request.Builder().url(if (path.startsWith("http")) path else base + path).header("Accept", "application/json")
        account.token?.let { b.header("Authorization", "Bearer $it") }
        return b
    }

    private fun queryString(q: Map<String, Any?>): String {
        val parts = q.filterValues { it != null }.map { (k, v) -> "$k=" + URLEncoder.encode(v.toString(), "UTF-8") }
        return if (parts.isEmpty()) "" else "?" + parts.joinToString("&")
    }

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()
        private val OCTET = "application/octet-stream".toMediaType()
        /** Batas upload langsung di server 20 MB; sisakan ruang untuk header multipart. */
        private const val DIRECT_MAX_BYTES = 19L * 1024 * 1024
        private const val CHUNK_BYTES = 4 * 1024 * 1024
        val http: OkHttpClient = OkHttpClient.Builder()
            .dispatcher(Dispatcher().apply { maxRequestsPerHost = 16 })
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .pingInterval(25, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()

        /** Server mencoba dua model bergantian, masing-masing paling lama 40 detik. */
        private val patient: OkHttpClient by lazy { http.newBuilder().readTimeout(100, TimeUnit.SECONDS).build() }

        fun userFrom(o: JSONObject) = CloudUser(o.getLong("id"), o.text("name"), o.text("email"), o.text("color", "#3949AB"), o.optBoolean("has_password", true))
    }
}
