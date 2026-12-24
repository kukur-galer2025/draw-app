package com.drawpaint.app.ui

import com.drawpaint.app.tr
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.provider.FontRequest
import androidx.core.provider.FontsContractCompat
import com.drawpaint.app.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.math.roundToInt

/** Sumber font: bawaan Android, Google Fonts (diunduh lewat Play Services), atau file milik pengguna. */
enum class FontSource { SYSTEM, GOOGLE, FILE }

data class FontChoice(val label: String, val source: FontSource, val key: String)

object Fonts {
    val system = listOf(
        FontChoice("Sans (Roboto)", FontSource.SYSTEM, "sans-serif"),
        FontChoice("Serif", FontSource.SYSTEM, "serif"),
        FontChoice("Monospace", FontSource.SYSTEM, "monospace"),
        FontChoice("Sans condensed", FontSource.SYSTEM, "sans-serif-condensed"),
        FontChoice("Sans light", FontSource.SYSTEM, "sans-serif-light"),
        FontChoice("Sans black", FontSource.SYSTEM, "sans-serif-black"),
        FontChoice("Tulisan tangan (cursive)", FontSource.SYSTEM, "cursive"),
        FontChoice("Santai (casual)", FontSource.SYSTEM, "casual"),
    )

    /** Font populer. Tinos/Arimo/Cousine/Carlito/Caladea punya ukuran huruf sama dengan font Microsoft. */
    val google = listOf(
        "Tinos" to "Times New Roman (Tinos)", "Arimo" to "Arial (Arimo)", "Cousine" to "Courier New (Cousine)",
        "Carlito" to "Calibri (Carlito)", "Caladea" to "Cambria (Caladea)",
        "Roboto" to null, "Open Sans" to null, "Lato" to null, "Montserrat" to null, "Poppins" to null, "Inter" to null,
        "Nunito" to null, "Merriweather" to null, "Lora" to null, "Playfair Display" to null, "Libre Baskerville" to null,
        "EB Garamond" to null, "Source Serif 4" to null, "Oswald" to null, "Bebas Neue" to null, "Comic Neue" to null,
        "Caveat" to null, "Patrick Hand" to null, "Indie Flower" to null, "Dancing Script" to null, "Pacifico" to null,
        "Kalam" to null, "Shadows Into Light" to null, "Fira Code" to null, "JetBrains Mono" to null,
    ).map { (name, label) -> FontChoice(label ?: name, FontSource.GOOGLE, name) }

    private val cache = HashMap<String, Typeface>()

    fun fontDir(context: Context) = File(context.filesDir, "fonts").apply { mkdirs() }

    fun imported(context: Context): List<FontChoice> = fontDir(context).listFiles().orEmpty()
        .filter { it.extension.lowercase() in setOf("ttf", "otf") }.sortedBy { it.name }
        .map { FontChoice(it.nameWithoutExtension, FontSource.FILE, it.path) }

    /** Muat typeface. Google Fonts butuh internet saat pertama kali, setelah itu tersimpan di perangkat. */
    suspend fun load(context: Context, f: FontChoice, bold: Boolean, italic: Boolean): Typeface? {
        val style = when { bold && italic -> Typeface.BOLD_ITALIC; bold -> Typeface.BOLD; italic -> Typeface.ITALIC; else -> Typeface.NORMAL }
        val cacheKey = "${f.source}:${f.key}:$style"
        cache[cacheKey]?.let { return it }
        val tf = when (f.source) {
            FontSource.SYSTEM -> Typeface.create(f.key, style)
            FontSource.FILE -> withContext(Dispatchers.IO) { runCatching { Typeface.create(Typeface.createFromFile(f.key), style) }.getOrNull() }
            FontSource.GOOGLE -> requestGoogle(context, f.key, if (bold) 700 else 400, italic)
        }
        tf?.let { cache[cacheKey] = it }
        return tf
    }

    private suspend fun requestGoogle(context: Context, name: String, weight: Int, italic: Boolean): Typeface? =
        suspendCancellableCoroutine { cont ->
            val req = FontRequest(
                "com.google.android.gms.fonts", "com.google.android.gms",
                "name=$name&weight=$weight&italic=${if (italic) 1 else 0}&besteffort=true",
                R.array.com_google_android_gms_fonts_certs,
            )
            @Suppress("DEPRECATION")
            FontsContractCompat.requestFont(context, req, object : FontsContractCompat.FontRequestCallback() {
                override fun onTypefaceRetrieved(typeface: Typeface) { if (cont.isActive) cont.resume(typeface) }
                override fun onTypefaceRequestFailed(reason: Int) { if (cont.isActive) cont.resume(null) }
            }, Handler(Looper.getMainLooper()))
        }

    fun importFile(context: Context, uri: Uri): FontChoice? = runCatching {
        val name = (uri.lastPathSegment ?: "font").substringAfterLast('/').substringAfterLast(':')
        val ext = name.substringAfterLast('.', "ttf").lowercase().takeIf { it == "ttf" || it == "otf" } ?: "ttf"
        val base = name.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9 _-]"), "_").ifBlank { "font" }
        val target = File(fontDir(context), "$base.$ext")
        context.contentResolver.openInputStream(uri)!!.use { input -> target.outputStream().use { input.copyTo(it) } }
        // Pastikan file benar-benar font.
        Typeface.createFromFile(target)
        FontChoice(base, FontSource.FILE, target.path)
    }.getOrNull()
}

enum class TextAlignment(val label: String) { LEFT(tr("Kiri")), CENTER(tr("Tengah")), RIGHT(tr("Kanan")) }

/**
 * NT-06: tambah teks dengan font pilihan. Teks dirender ke bitmap lalu ditempatkan seperti gambar.
 * [pxPerPt] diisi pada halaman catatan supaya ukuran tampil dalam pt seperti di pengolah kata.
 */
@Composable
fun TextDialog(color: Int, pxPerPt: Float?, onDismiss: () -> Unit, onCreate: (Bitmap) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var size by remember { mutableFloatStateOf(if (pxPerPt != null) 12f else 96f) }
    var bold by remember { mutableStateOf(false) }
    var italic by remember { mutableStateOf(false) }
    var underline by remember { mutableStateOf(false) }
    var align by remember { mutableStateOf(TextAlignment.LEFT) }
    var font by remember { mutableStateOf(Fonts.system.first()) }
    var picking by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var typeface by remember { mutableStateOf<Typeface?>(Typeface.DEFAULT) }

    LaunchedEffect(font, bold, italic) {
        status = if (font.source == FontSource.GOOGLE) tr("Memuat font…") else null
        val tf = Fonts.load(context, font, bold, italic)
        typeface = tf
        status = if (tf == null) tr("Font tidak bisa dimuat (perlu internet saat pertama kali)") else null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Tambah teks")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(value = text, onValueChange = { text = it.take(2000) }, modifier = Modifier.fillMaxWidth(), minLines = if (shortScreen()) 1 else 3, label = { Text(tr("Ketik teks")) },
                    textStyle = androidx.compose.ui.text.TextStyle(fontFamily = typeface?.let { FontFamily(it) }))
                ToolButton("Font: ${font.label}", Modifier.fillMaxWidth()) { picking = true }
                status?.let { Text(it, fontSize = 12.sp, color = TextSecondary) }
                if (pxPerPt != null) LabeledSlider(tr("Ukuran"), "${size.roundToInt()} pt", size, 6f..96f) { size = it }
                else LabeledSlider(tr("Ukuran"), "${size.roundToInt()} px", size, 16f..400f) { size = it }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ToolButton("B", Modifier.weight(1f), selected = bold) { bold = !bold }
                    ToolButton("I", Modifier.weight(1f), selected = italic) { italic = !italic }
                    ToolButton("U", Modifier.weight(1f), selected = underline) { underline = !underline }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextAlignment.entries.forEach { a -> ToolButton(a.label, Modifier.weight(1f), selected = align == a) { align = a } }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = text.isNotBlank() && typeface != null, onClick = {
                val px = if (pxPerPt != null) size * pxPerPt else size
                onCreate(renderText(text, px, typeface ?: Typeface.DEFAULT, underline, align, color))
            }) { Text(tr("Tempatkan")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Batal")) } },
    )

    if (picking) FontPicker(onDismiss = { picking = false }) { f -> font = f; picking = false }
}

@Composable
private fun FontPicker(onDismiss: () -> Unit, onPick: (FontChoice) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var imported by remember { mutableStateOf(Fonts.imported(context)) }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val f = withContext(Dispatchers.IO) { Fonts.importFile(context, uri) }
            if (f != null) { imported = Fonts.imported(context); onPick(f) }
        }
    }
    val all = imported + Fonts.google + Fonts.system
    val shown = all.filter { query.isBlank() || it.label.contains(query, true) || it.key.contains(query, true) }
    AlertDialog(
        scrollable = false,
        onDismissRequest = onDismiss,
        title = { Text(tr("Pilih font")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(value = query, onValueChange = { query = it.take(60) }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(tr("Cari, atau ketik nama Google Font apa pun")) })
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    item { ToolButton(tr("+ Impor file font (.ttf / .otf)"), Modifier.fillMaxWidth()) { importer.launch(arrayOf("*/*")) } }
                    if (query.isNotBlank() && shown.none { it.key.equals(query.trim(), true) }) {
                        item {
                            FontRow("Google Fonts: \"${query.trim()}\"", tr("Unduh dari Google Fonts")) {
                                onPick(FontChoice(query.trim(), FontSource.GOOGLE, query.trim()))
                            }
                        }
                    }
                    items(shown, key = { it.source.name + it.key }) { f ->
                        FontRow(f.label, when (f.source) { FontSource.SYSTEM -> tr("Bawaan"); FontSource.GOOGLE -> "Google Fonts"; FontSource.FILE -> tr("File Anda") }) { onPick(f) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("Tutup")) } },
    )
}

@Composable
private fun FontRow(label: String, hint: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 15.sp, modifier = Modifier.weight(1f))
        Text(hint, fontSize = 11.sp, color = TextSecondary)
    }
}

fun renderText(text: String, size: Float, typeface: Typeface, underline: Boolean, align: TextAlignment, color: Int): Bitmap {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        textSize = size
        this.color = color
        this.typeface = typeface
        isUnderlineText = underline
    }
    val lines = text.lines()
    val fm = paint.fontMetrics
    val lineH = (fm.descent - fm.ascent + fm.leading) * 1.1f
    val pad = size * 0.1f
    val textW = lines.maxOf { paint.measureText(it) }
    val w = (textW + pad * 2).toInt().coerceAtLeast(1)
    val h = (lineH * lines.size + pad).toInt().coerceAtLeast(1)
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    lines.forEachIndexed { i, l ->
        val x = when (align) {
            TextAlignment.LEFT -> pad
            TextAlignment.CENTER -> pad + (textW - paint.measureText(l)) / 2f
            TextAlignment.RIGHT -> pad + textW - paint.measureText(l)
        }
        c.drawText(l, x, -fm.ascent + i * lineH, paint)
    }
    return bmp
}
