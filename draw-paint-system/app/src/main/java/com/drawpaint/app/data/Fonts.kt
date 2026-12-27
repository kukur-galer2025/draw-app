package com.drawpaint.app.data

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.core.provider.FontRequest
import androidx.core.provider.FontsContractCompat
import com.drawpaint.app.R
import com.drawpaint.app.engine.TextArt
import com.drawpaint.app.engine.TextSpec
import com.drawpaint.app.tr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Asal huruf: bawaan Android, Google Fonts (diunduh sekali lalu disimpan), atau berkas milik pengguna. */
enum class FontSource { SYSTEM, GOOGLE, FILE }

/** [id] = yang disimpan di [TextSpec.font]. */
data class FontChoice(val id: String, val label: String, val source: FontSource, val note: String? = null)

/**
 * Huruf untuk teks di halaman. Id-nya "" (bawaan), "system:serif", "google:Lora", atau "file:NamaBerkas.ttf". Huruf yang
 * belum ada di perangkat ini diambil di latar belakang; sementara itu teksnya memakai huruf bawaan.
 */
class Fonts private constructor(private val app: Context) {
    private val dir = File(app.filesDir, "fonts")
    private val downloaded = File(dir, "google")
    private val scope = CoroutineScope(Dispatchers.IO)
    private val ready = ConcurrentHashMap<String, Typeface>()
    private val waiting = ConcurrentHashMap<String, Boolean>()
    private val _state = MutableStateFlow(0)
    private val _failed = MutableStateFlow(emptySet<String>())

    /** Bertambah setiap ada huruf baru yang siap dipakai. */
    val state: StateFlow<Int> = _state
    /** Huruf Google yang belum berhasil diambil (biasanya karena tidak ada internet). */
    val failed: StateFlow<Set<String>> = _failed

    /** Huruf untuk [id]; null = belum siap. Tidak pernah menunggu jaringan. */
    fun resolve(id: String, bold: Boolean, italic: Boolean): Typeface? {
        val style = TextArt.style(bold, italic)
        val key = "$id|$style"
        ready[key]?.let { return it }
        val name = id.substringAfter(':', "")
        val face = when (id.substringBefore(':')) {
            "" -> Typeface.create(Typeface.DEFAULT, style)
            "system" -> Typeface.create(name, style)
            "file" -> open(File(dir, name))?.let { Typeface.create(it, style) }
            "google" -> open(googleFile(name, bold, italic)) ?: run { fetch(name, bold, italic); null }
            else -> null
        } ?: return null
        ready[key] = face
        return face
    }

    /** Tunggu sampai [id] siap (mengunduhnya bila perlu); false = tidak bisa. Memblokir. */
    fun await(id: String): Boolean {
        if (resolve(id, false, false) != null) return true
        if (!id.startsWith("google:")) return false
        return download(id.substringAfter(':'), bold = false, italic = false)
    }

    fun has(id: String): Boolean = when (id.substringBefore(':')) {
        "google" -> googleFile(id.substringAfter(':'), false, false).exists()
        "file" -> File(dir, id.substringAfter(':')).exists()
        else -> true
    }

    private fun open(f: File): Typeface? = if (f.exists()) runCatching { Typeface.createFromFile(f) }.getOrNull() else null

    private fun googleFile(name: String, bold: Boolean, italic: Boolean) =
        File(downloaded, name.replace(Regex("[^A-Za-z0-9 _-]"), "_") + (if (bold) "-b" else "") + (if (italic) "-i" else "") + ".ttf")

    private fun fetch(name: String, bold: Boolean, italic: Boolean) {
        val f = googleFile(name, bold, italic)
        if (waiting.putIfAbsent(f.name, true) != null) return
        scope.launch {
            // Yang gagal boleh dicoba lagi nanti (mis. setelah internetnya kembali), tidak di setiap gambar.
            if (!download(name, bold, italic)) delay(RETRY_MS)
            waiting.remove(f.name)
        }
    }

    private fun download(name: String, bold: Boolean, italic: Boolean): Boolean {
        val id = "google:$name"
        val to = googleFile(name, bold, italic)
        // Satu huruf bisa diminta dari beberapa tempat sekaligus: yang kedua menunggu dan memakai hasil yang pertama.
        val ok = synchronized(locks.getOrPut(to.name) { Any() }) { to.exists() || fromProvider(name, bold, italic, to) || fromWeb(name, bold, italic, to) }
        _failed.update { if (ok) it - id else it + id }
        if (ok) _state.update { it + 1 }
        return ok
    }

    private val locks = ConcurrentHashMap<String, Any>()

    /** Lewat layanan Google di perangkat, yang menyimpan huruf bersama untuk semua aplikasi. */
    private fun fromProvider(name: String, bold: Boolean, italic: Boolean, to: File): Boolean =
        runCatching {
            val request = FontRequest(
                "com.google.android.gms.fonts", "com.google.android.gms",
                "name=$name&weight=${if (bold) 700 else 400}&italic=${if (italic) 1 else 0}&besteffort=true",
                R.array.com_google_android_gms_fonts_certs,
            )
            val font = FontsContractCompat.fetchFonts(app, null, request).fonts.orEmpty()
                .firstOrNull { it.resultCode == FontsContractCompat.Columns.RESULT_CODE_OK } ?: return@runCatching false
            keep(app.contentResolver.openInputStream(font.uri)!!, to)
        }.onFailure { Log.w("Fonts", "layanan Google: $name", it) }.getOrDefault(false)

    /** Langsung dari Google Fonts, untuk perangkat tanpa layanan Google. Yang dikirim hanya nama hurufnya. */
    private fun fromWeb(name: String, bold: Boolean, italic: Boolean, to: File): Boolean = runCatching {
        val family = URLEncoder.encode(name, "UTF-8")
        val plain = "https://fonts.googleapis.com/css2?family=$family"
        val css = (if (bold || italic) web("$plain:ital,wght@${if (italic) 1 else 0},${if (bold) 700 else 400}") else null) ?: web(plain) ?: return@runCatching false
        val file = Regex("url\\((https://fonts\\.gstatic\\.com/[^)\"']+\\.(?:ttf|otf))\\)").find(css.decodeToString())?.groupValues?.get(1) ?: return@runCatching false
        keep((web(file) ?: return@runCatching false).inputStream(), to)
    }.onFailure { Log.w("Fonts", "Google Fonts: $name", it) }.getOrDefault(false)

    private fun web(url: String): ByteArray? {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000; c.readTimeout = 15_000
        // Peramban lama diberi berkas .ttf; yang baru diberi woff2, yang tidak bisa dibaca Android.
        c.setRequestProperty("User-Agent", "Mozilla/4.0")
        return try { if (c.responseCode == 200) c.inputStream.use { it.readBytes() } else null } finally { c.disconnect() }
    }

    private fun keep(input: InputStream, to: File): Boolean {
        downloaded.mkdirs()
        val part = File(downloaded, to.name + ".part")
        input.use { i -> part.outputStream().use { i.copyTo(it) } }
        // Pastikan berkasnya benar-benar huruf sebelum dipakai.
        Typeface.createFromFile(part)
        return part.renameTo(to)
    }

    // ---------------------------------------------------------------- daftar

    val system get() = listOf(
        FontChoice("", tr("Bawaan"), FontSource.SYSTEM),
        FontChoice("system:serif", "Serif", FontSource.SYSTEM),
        FontChoice("system:monospace", "Monospace", FontSource.SYSTEM),
        FontChoice("system:sans-serif-condensed", "Condensed", FontSource.SYSTEM),
        FontChoice("system:sans-serif-light", "Light", FontSource.SYSTEM),
        FontChoice("system:sans-serif-black", "Black", FontSource.SYSTEM),
        FontChoice("system:cursive", tr("Tulisan sambung"), FontSource.SYSTEM),
        FontChoice("system:casual", tr("Santai"), FontSource.SYSTEM),
    )

    fun imported(): List<FontChoice> = dir.listFiles().orEmpty()
        .filter { it.isFile && it.extension.lowercase() in TYPES }.sortedBy { it.name.lowercase() }
        .map { FontChoice("file:${it.name}", it.nameWithoutExtension, FontSource.FILE) }

    fun label(id: String): String = (system + GOOGLE).firstOrNull { it.id == id }?.label ?: id.substringAfter(':').let {
        if (id.startsWith("file:")) it.substringBeforeLast('.') else it
    }

    /** Salin berkas huruf [uri] ke aplikasi; null bila bukan huruf. */
    fun import(uri: Uri): FontChoice? {
        val shown = runCatching {
            app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull() ?: uri.lastPathSegment.orEmpty().substringAfterLast('/').substringAfterLast(':')
        val type = shown.substringAfterLast('.', "").lowercase().takeIf { it in TYPES } ?: "ttf"
        val name = shown.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9 _-]"), "_").trim().ifEmpty { "font" }.take(60)
        dir.mkdirs()
        val part = File(dir, "$name.part")
        return runCatching {
            app.contentResolver.openInputStream(uri)!!.use { input -> part.outputStream().use { input.copyTo(it) } }
            Typeface.createFromFile(part)
            val to = File(dir, "$name.$type")
            check(part.renameTo(to))
            ready.keys.removeAll { it.startsWith("file:${to.name}|") }
            _state.update { it + 1 }
            FontChoice("file:${to.name}", name, FontSource.FILE)
        }.getOrElse { part.delete(); null }
    }

    fun remove(id: String) {
        File(dir, id.substringAfter("file:")).delete()
        ready.keys.removeAll { it.startsWith("$id|") }
        _state.update { it + 1 }
    }

    companion object {
        private val TYPES = setOf("ttf", "otf")
        private const val RETRY_MS = 60_000L

        @Volatile private var one: Fonts? = null
        fun get(context: Context): Fonts = one ?: synchronized(this) { one ?: Fonts(context.applicationContext).also { one = it } }

        /** Huruf populer. Tinos, Arimo, Cousine, Carlito, dan Caladea selebar huruf Microsoft yang disebut di keterangannya. */
        val GOOGLE: List<FontChoice> = listOf(
            "Tinos" to "Times New Roman", "Arimo" to "Arial", "Cousine" to "Courier New", "Carlito" to "Calibri", "Caladea" to "Cambria",
            "Roboto" to null, "Open Sans" to null, "Lato" to null, "Montserrat" to null, "Poppins" to null, "Inter" to null,
            "Nunito" to null, "Merriweather" to null, "Lora" to null, "Playfair Display" to null, "Libre Baskerville" to null,
            "EB Garamond" to null, "Source Serif 4" to null, "Oswald" to null, "Bebas Neue" to null, "Comic Neue" to null,
            "Caveat" to null, "Patrick Hand" to null, "Indie Flower" to null, "Dancing Script" to null, "Pacifico" to null,
            "Kalam" to null, "Shadows Into Light" to null, "Fira Code" to null, "JetBrains Mono" to null,
        ).map { (name, like) -> FontChoice("google:$name", name, FontSource.GOOGLE, like) }
    }
}
