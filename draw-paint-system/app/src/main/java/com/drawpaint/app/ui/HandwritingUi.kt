package com.drawpaint.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.HandwritingIndex
import com.drawpaint.app.data.HandwritingRecognizer
import com.drawpaint.app.data.InkLanguage
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.PictureReader
import com.drawpaint.app.data.TextMatch
import com.drawpaint.app.data.reasonOf
import com.drawpaint.app.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.IOException
import android.os.Build
import com.drawpaint.app.data.MathInk

/** Model bahasa untuk mengenali tulisan tangan: diunduh sekali, lalu dipakai tanpa internet. */
internal sealed interface ModelState {
    data object Checking : ModelState
    data object Downloading : ModelState
    class Ready(val rec: HandwritingRecognizer) : ModelState
    class Failed(val message: String) : ModelState
}

@Composable
internal fun rememberRecognizer(language: InkLanguage): ModelState {
    var state by remember(language) { mutableStateOf<ModelState>(ModelState.Checking) }
    LaunchedEffect(language) {
        state = ModelState.Checking
        state = try {
            if (!HandwritingRecognizer.isDownloaded(language)) state = ModelState.Downloading
            ModelState.Ready(HandwritingRecognizer.create(language))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ModelState.Failed(
                if (e is IOException || e.message?.contains("network", true) == true)
                    tr("Model bahasa belum terunduh. Sambungkan ke internet sekali untuk mengunduhnya (sekitar 20 MB).")
                else tr("Pengenalan tulisan tidak tersedia: %1\$s", reasonOf(e)),
            )
        }
    }
    val current = state
    DisposableEffect(current) { onDispose { (current as? ModelState.Ready)?.rec?.close() } }
    return current
}

/** Pekerjaan yang sedang berjalan, dalam satu baris. */
@Composable
internal fun Working(text: String) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    CircularProgressIndicator(Modifier.size(16.dp), color = Accent, strokeWidth = 2.dp)
    Text(text, color = TextSecondary, fontSize = 13.sp, lineHeight = 18.sp)
}

@Composable
internal fun ModelStatus(state: ModelState) {
    when (state) {
        ModelState.Checking -> Working(tr("Menyiapkan pengenal tulisan…"))
        ModelState.Downloading -> Working(tr("Mengunduh model bahasa (sekitar 20 MB, sekali saja)…"))
        is ModelState.Failed -> StatusLine("info", state.message, Warning)
        is ModelState.Ready -> Unit
    }
}

@Composable
internal fun LanguagePick(language: InkLanguage, onChange: (InkLanguage) -> Unit) {
    val context = LocalContext.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(tr("Bahasa tulisan"), color = TextSecondary, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Segmented(InkLanguage.entries.map { it to it.label }, language, { InkLanguage.set(context, it); onChange(it) }, Modifier.weight(1.6f), height = 40.dp)
    }
}

// ================================================================ cari tulisan tangan

/**
 * Cari kata di teks PDF, tulisan tangan, dan transkrip [books]. Halaman yang belum pernah dikenali diproses dulu
 * (sekali; hasilnya disimpan), jadi pencarian pertama bisa makan waktu. [query] disimpan pemanggil, supaya kata dan
 * hasilnya kembali saat panel dibuka lagi. [showBook]: sebutkan nama bukunya di tiap hasil.
 */
@Composable
internal fun SearchPane(store: ArtworkStore, books: List<Notebook>, query: String, onQuery: (String) -> Unit, showBook: Boolean, modifier: Modifier = Modifier, onOpen: (HandwritingIndex.Hit) -> Unit) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    var language by remember { mutableStateOf(InkLanguage.get(context)) }
    val model = rememberRecognizer(language)
    var hits by remember { mutableStateOf<List<HandwritingIndex.Hit>>(emptyList()) }
    var progress by remember { mutableStateOf<String?>(null) }
    var searched by remember { mutableStateOf<String?>(null) }
    var at by remember { mutableStateOf<HandwritingIndex.Hit?>(null) }
    val reader = remember { PictureReader() }
    DisposableEffect(reader) { onDispose { reader.close() } }
    // Isi buku berubah selama menulis; yang penting halaman mana saja yang dicari.
    val pages = books.map { it.id to it.pages }

    LaunchedEffect(query, model, pages) {
        // Tanpa model tulisan tangan, teks asli PDF tetap bisa dicari; pencarian diulang saat model siap.
        val rec = (model as? ModelState.Ready)?.rec
        val q = query.trim()
        if (q.length < 2) { hits = emptyList(); searched = null; progress = null; return@LaunchedEffect }
        delay(300) // tunggu selesai mengetik
        val found = ArrayList<HandwritingIndex.Hit>()
        fun show() {
            hits = synchronized(found) { found.toList() }.sortedWith(compareBy({ !it.exact }, { books.indexOfFirst { b -> b.id == it.notebook.id } }, { it.pageIndex }, { it.line.bounds[1] }))
            searched = q
        }
        at = null
        try {
            withContext(Dispatchers.IO) {
                HandwritingIndex.search(store, books, q, rec, reader,
                    // Yang sudah ketemu langsung tampil selama sisanya masih dibaca.
                    onProgress = { done, total -> show(); progress = tr("Membaca halaman %1\$s dari %2\$s (sekali saja)", done, total) },
                    onHit = { h -> synchronized(found) { found.add(h) } })
            }
        } finally {
            progress = null
        }
        show()
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SearchField(query, { onQuery(it.take(80)) }, tr("Cari kata"), Modifier.fillMaxWidth(), focus = remember { query.isEmpty() })
        // Selama mengetik, tempat yang tersisa di atas papan ketik untuk hasilnya.
        if (hits.isEmpty() || WindowInsets.ime.getBottom(LocalDensity.current) == 0) LanguagePick(language) { language = it }
        ModelStatus(model)
        progress?.let { Working(it) }
        when {
            searched == null -> PanelNote(tr("Yang dicari: tulisan tangan, teks ketikan, teks PDF, tulisan di dalam gambar, dan transkrip rekaman."))
            hits.isEmpty() -> if (progress == null) EmptyState("search", tr("Tidak ditemukan"), tr("Tulisan yang sangat miring atau bertumpuk bisa terbaca lain. Coba kata yang lebih pendek."), Modifier.align(Alignment.CenterHorizontally))
            else -> {
                val exact = hits.count { it.exact }
                ResultTitle(if (exact > 0) tr("%1\$s hasil", exact) else tr("Tidak ada yang persis sama. Ini yang mirip:"))
                LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    itemsIndexed(hits) { i, h ->
                        if (i == exact && i > 0) ResultTitle(tr("Mirip"), Modifier.padding(top = 12.dp, bottom = 6.dp))
                        HitRow(h, searched.orEmpty(), showBook, h === at) {
                            at = h
                            focus.clearFocus() // papan ketik menutupi tempat yang dituju
                            onOpen(h)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ResultTitle(text: String, modifier: Modifier = Modifier) = Text(text, modifier, color = TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)

@Composable
private fun HitRow(h: HandwritingIndex.Hit, query: String, showBook: Boolean, selected: Boolean, onClick: () -> Unit) {
    val page = tr("Halaman %1\$s", h.pageIndex + 1)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).choice(selected, onClick, Radii.small, idle = Color.Transparent).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(32.dp).background(AccentSelected, CircleShape), contentAlignment = Alignment.Center) {
            val icon = when (h.source) { HandwritingIndex.Source.TEXT -> "text"; HandwritingIndex.Source.PICTURE -> "image"; HandwritingIndex.Source.INK -> "pen"; HandwritingIndex.Source.SPEECH -> "record" }
            Icon(ToolIcons.of(icon), null, Modifier.size(16.dp), tint = AccentStrong)
        }
        Column(Modifier.weight(1f)) {
            val text = TextMatch.snippet(h.line.text)
            val from = text.indexOf(query, ignoreCase = true)
            Text(buildAnnotatedString {
                if (from < 0) append(text) else {
                    append(text.substring(0, from))
                    withStyle(SpanStyle(color = AccentStrong, fontWeight = FontWeight.Bold)) { append(text.substring(from, from + query.length)) }
                    append(text.substring(from + query.length))
                }
            }, color = TextPrimary, fontSize = 14.sp, lineHeight = 19.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(if (showBook) h.notebook.name + " · " + page else page, color = TextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Pencarian di banyak buku sekaligus, dari rak. */
@Composable
internal fun SearchSheet(store: ArtworkStore, books: List<Notebook>, title: String, initial: String, onDismiss: () -> Unit, onOpen: (HandwritingIndex.Hit) -> Unit) {
    var query by remember { mutableStateOf(initial) }
    AppSheet(title, onDismiss, width = 560.dp, scroll = false) { SearchPane(store, books, query, { query = it }, showBook = true, Modifier.weight(1f, fill = false), onOpen) }
}

// ================================================================ ubah tulisan ke teks

/**
 * Ubah tulisan tangan menjadi teks yang bisa disalin, dibagikan, atau ditempel sebagai teks ketikan.
 * [recognize] menjalankan pengenalan (di IO) dan mengembalikan teks + kotak area tulisan.
 */
@Composable
internal fun ToTextSheet(
    hasSelection: Boolean,
    recognize: suspend (HandwritingRecognizer) -> Pair<String, FloatArray?>,
    recognizeMath: suspend (HandwritingRecognizer) -> MathInk.Result,
    onReplace: ((String, FloatArray) -> Unit)?,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var language by remember { mutableStateOf(InkLanguage.get(context)) }
    val model = rememberRecognizer(language)
    var text by remember { mutableStateOf("") }
    var bounds by remember { mutableStateOf<FloatArray?>(null) }
    var working by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(false) }
    /** Mode rumus: hasil LaTeX, [plain] = versi teks biasa untuk ditempel. */
    var math by remember { mutableStateOf(false) }
    var plain by remember { mutableStateOf("") }

    LaunchedEffect(model, math) {
        val rec = (model as? ModelState.Ready)?.rec ?: return@LaunchedEffect
        working = true; done = false
        val r = runCatching {
            withContext(Dispatchers.IO) {
                if (math) recognizeMath(rec).let { Triple(it.latex, it.plain, it.bounds) } else recognize(rec).let { Triple(it.first, it.first, it.second) }
            }
        }
        working = false; done = true
        r.onSuccess { (t, p, b) -> text = t; plain = p; bounds = b }
            .onFailure { if (it is CancellationException) throw it; text = ""; toastShort(context, tr("Gagal mengenali: %1\$s", reasonOf(it))) }
    }

    val ready = text.isNotBlank() && !working
    val area = bounds
    AppSheet(if (hasSelection) tr("Ubah pilihan ke teks") else tr("Ubah halaman ke teks"), onDismiss, note = tr("Tulisan tanganmu tidak berubah sampai kamu menggantinya."), footer = {
        AppButton(tr("Bagikan"), { shareText(context, text, tr("Bagikan teks")) }, kind = ButtonKind.TEXT, icon = "share", enabled = ready)
        AppButton(tr("Salin"), { copyPlain(context, text) }, kind = if (onReplace != null) ButtonKind.SOFT else ButtonKind.FILL, icon = "copy", enabled = ready)
        if (onReplace != null) AppButton(tr("Ganti tulisan"), { area?.let { onReplace((if (math) plain else text).trim(), it) } }, enabled = ready && area != null)
    }) {
        Segmented(listOf(false to tr("Teks"), true to tr("Rumus")), math, { math = it }, Modifier.fillMaxWidth())
        LanguagePick(language) { language = it }
        ModelStatus(model)
        if (working) Working(tr("Mengenali tulisan…"))
        if (done && !working) {
            if (text.isEmpty()) PanelNote(if (hasSelection) tr("Tidak ada tulisan pena di bagian yang dipilih.") else tr("Belum ada tulisan pena di halaman ini."))
            AppField(text, { text = it; if (!math) plain = it }, if (math) tr("LaTeX, bisa diperbaiki") else tr("Hasil, bisa diperbaiki"), max = 20_000, lines = 6)
        }
        if (math && plain.isNotBlank() && !working) {
            Text(tr("Tampilan: %1\$s", plain), color = TextPrimary, fontSize = 15.sp)
            PanelNote(tr("Pecahan, pangkat, dan indeks dikenali dari posisi tulisannya. Periksa dulu sebelum dipakai. LaTeX bisa ditempel ke Word, persamaan di Google Docs, atau Overleaf."))
        }
        if (!hasSelection) PanelNote(tr("Mau mengubah sebagian saja? Lingkari dulu tulisannya dengan alat Pilih."))
    }
}

internal fun toastShort(context: Context, t: String) = Toast.makeText(context, t, Toast.LENGTH_SHORT).show()

internal fun copyPlain(context: Context, text: String) {
    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(tr("Teks"), text))
    // Android 13 ke atas sudah menampilkan sendiri yang disalin.
    if (Build.VERSION.SDK_INT < 33) toastShort(context, tr("Teks disalin"))
}
