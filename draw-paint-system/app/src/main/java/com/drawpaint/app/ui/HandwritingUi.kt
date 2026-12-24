package com.drawpaint.app.ui

import com.drawpaint.app.tr
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.HandwritingIndex
import com.drawpaint.app.data.HandwritingRecognizer
import com.drawpaint.app.data.InkLanguage
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.TextMatch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.IOException

/** Status model pengenalan tulisan: diunduh sekali, lalu dipakai offline. */
private sealed interface ModelState {
    data object Checking : ModelState
    data object Downloading : ModelState
    class Ready(val rec: HandwritingRecognizer) : ModelState
    class Failed(val message: String) : ModelState
}

@Composable
private fun rememberRecognizer(language: InkLanguage): ModelState {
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
                else tr("Pengenalan tulisan tidak tersedia: %1\$s", e.message),
            )
        }
    }
    val current = state
    DisposableEffect(current) { onDispose { (current as? ModelState.Ready)?.rec?.close() } }
    return current
}

@Composable
private fun ModelStatus(state: ModelState) {
    when (state) {
        ModelState.Checking -> Text(tr("Menyiapkan pengenal tulisan…"), color = TextSecondary, fontSize = 13.sp)
        ModelState.Downloading -> Text(tr("Mengunduh model bahasa (sekitar 20 MB, sekali saja)…"), color = TextSecondary, fontSize = 13.sp)
        is ModelState.Failed -> Text(state.message, color = Danger, fontSize = 13.sp)
        is ModelState.Ready -> Unit
    }
}

@Composable
private fun LanguageChips(language: InkLanguage, onChange: (InkLanguage) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        InkLanguage.entries.forEach { l -> ToolButton(l.label, Modifier.weight(1f), selected = language == l) { onChange(l) } }
    }
}

// ================================================================ cari tulisan tangan

/**
 * Cari kata di tulisan tangan [books]. Halaman yang belum pernah dikenali diproses dulu (sekali; hasilnya disimpan),
 * jadi pencarian pertama bisa makan waktu.
 */
@Composable
fun HandwritingSearchDialog(
    store: ArtworkStore,
    books: List<Notebook>,
    title: String,
    onOpen: (HandwritingIndex.Hit) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var language by remember { mutableStateOf(InkLanguage.get(context)) }
    val model = rememberRecognizer(language)
    var query by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<HandwritingIndex.Hit>>(emptyList()) }
    var progress by remember { mutableStateOf<String?>(null) }
    var searched by remember { mutableStateOf(false) }

    LaunchedEffect(query, model, books) {
        // Tanpa model tulisan tangan, teks asli PDF tetap bisa dicari; pencarian diulang saat model siap.
        val rec = (model as? ModelState.Ready)?.rec
        val q = query.trim()
        if (q.length < 2) { hits = emptyList(); searched = false; return@LaunchedEffect }
        delay(350) // tunggu selesai mengetik
        val found = ArrayList<HandwritingIndex.Hit>()
        withContext(Dispatchers.IO) {
            HandwritingIndex.search(store, books, q, rec,
                onProgress = { done, total -> progress = tr("Mengenali tulisan: halaman %1\$s dari %2\$s (sekali saja)", done, total) },
                onHit = { synchronized(found) { found.add(it) } })
        }
        progress = null
        hits = found
        searched = true
    }

    AlertDialog(
        scrollable = false,
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(query, { query = it.take(80) }, singleLine = true, label = { Text(tr("Kata yang dicari")) },
                    modifier = Modifier.fillMaxWidth())
                LanguageChips(language) { language = it; InkLanguage.set(context, it) }
                ModelStatus(model)
                progress?.let { Text(it, color = TextSecondary, fontSize = 12.sp) }
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (searched && hits.isEmpty() && progress == null) {
                        Text(tr("Tidak ditemukan. Tulisan yang sangat miring atau bertumpuk bisa terbaca lain; coba kata yang lebih pendek."),
                            color = TextSecondary, fontSize = 13.sp)
                    }
                    hits.forEach { h ->
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(ChromeRaised)
                                .clickable { onOpen(h) }.padding(10.dp),
                        ) {
                            Text(tr("%1\$s · hal. %2\$s", h.notebook.name, h.pageIndex + 1), fontSize = 12.sp, color = TextSecondary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(TextMatch.snippet(h.line.text), fontWeight = FontWeight.Medium, color = TextPrimary)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("Tutup")) } },
    )
}

// ================================================================ ubah tulisan ke teks

/**
 * Ubah tulisan tangan menjadi teks yang bisa disalin, dibagikan, atau ditempel sebagai teks ketikan.
 * [recognize] menjalankan pengenalan (di IO) dan mengembalikan teks + kotak area tulisan.
 */
@Composable
fun ToTextDialog(
    hasSelection: Boolean,
    recognize: suspend (HandwritingRecognizer) -> Pair<String, FloatArray?>,
    onReplace: ((String, FloatArray) -> Unit)?,
    onDismiss: () -> Unit,
    recognizeMath: (suspend (HandwritingRecognizer) -> com.drawpaint.app.data.MathInk.Result)? = null,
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
        val mathFn = recognizeMath
        val r = runCatching {
            withContext(Dispatchers.IO) {
                if (math && mathFn != null) mathFn(rec).let { Triple(it.latex, it.plain, it.bounds) }
                else recognize(rec).let { Triple(it.first, it.first, it.second) }
            }
        }
        working = false
        done = true
        r.onSuccess { (t, p, b) -> text = t; plain = p; bounds = b }
            .onFailure { if (it is CancellationException) throw it; text = ""; toastShort(context, tr("Gagal mengenali: %1\$s", it.message)) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (hasSelection) tr("Ubah seleksi ke teks") else tr("Ubah halaman ke teks")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LanguageChips(language) { language = it; InkLanguage.set(context, it) }
                if (recognizeMath != null) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ToolButton(tr("Teks"), selected = !math) { math = false }
                    ToolButton(tr("∑ Rumus (LaTeX)"), selected = math) { math = true }
                }
                ModelStatus(model)
                if (working) Text(tr("Mengenali tulisan…"), color = TextSecondary, fontSize = 13.sp)
                if (done && text.isEmpty() && !working) {
                    Text(if (hasSelection) tr("Tidak ada tulisan pulpen/pensil di area seleksi.") else tr("Belum ada tulisan pulpen/pensil di halaman ini."),
                        color = TextSecondary, fontSize = 13.sp)
                }
                if (text.isNotEmpty() || (done && !working)) {
                    OutlinedTextField(text, { text = it; if (!math) plain = it }, minLines = 3, maxLines = 12,
                        label = { Text(if (math) tr("LaTeX (bisa diperbaiki)") else tr("Hasil (bisa diperbaiki)")) },
                        modifier = Modifier.fillMaxWidth())
                }
                if (math && plain.isNotBlank() && !working) {
                    Text(tr("Tampilan: %1\$s", plain), color = TextPrimary, fontSize = 15.sp)
                    Text(tr("Pecahan, pangkat, dan indeks dikenali dari posisi tulisan. Periksa hasilnya sebelum dipakai; ") +
                        tr("LaTeX bisa ditempel ke Word, Google Docs (Sisipkan → Persamaan), atau Overleaf."), color = TextSecondary, fontSize = 11.sp)
                }
                if (!hasSelection && onReplace == null) {
                    Text(tr("Tip: pakai alat Seleksi dulu untuk mengubah sebagian tulisan dan menggantinya dengan teks ketikan."),
                        color = TextSecondary, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            Row {
                TextButton(enabled = text.isNotBlank(), onClick = { copy(context, text) }) { Text(tr("Salin")) }
                TextButton(enabled = text.isNotBlank(), onClick = { shareText(context, text, tr("Bagikan teks")) }) { Text(tr("Bagikan")) }
                val b = bounds
                if (onReplace != null && b != null) {
                    TextButton(enabled = text.isNotBlank(), onClick = { onReplace((if (math) plain else text).trim(), b) }) { Text(tr("Ganti jadi ketikan")) }
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Tutup")) } },
    )
}

private fun toastShort(context: Context, t: String) = Toast.makeText(context, t, Toast.LENGTH_SHORT).show()

private fun copy(context: Context, text: String) {
    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(tr("Teks"), text))
    toastShort(context, tr("Teks disalin"))
}
