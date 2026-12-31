package com.drawpaint.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.drawpaint.app.data.PictureReader
import com.drawpaint.app.data.PrintedText
import com.drawpaint.app.data.TextLine
import com.drawpaint.app.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Bagian halaman yang tulisannya mau diambil. [read]: null = gambarnya tidak bisa dibuka. [area] = kotaknya di halaman. */
internal class PickText(val area: FloatArray, val read: suspend (PictureReader) -> List<TextLine>?)

/** Tulisan cetak di foto atau bagian halaman sebagai teks yang bisa diperbaiki, disalin, atau ditaruh di halaman. Dibaca di perangkat ini saja. */
@Composable
internal fun PickTextSheet(ask: PickText, onPlace: ((String) -> Unit)?, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var text by remember(ask) { mutableStateOf<String?>(null) }
    var failed by remember(ask) { mutableStateOf(false) }
    var none by remember(ask) { mutableStateOf(false) }
    LaunchedEffect(ask) {
        text = withContext(Dispatchers.IO) {
            try {
                PictureReader().use { ask.read(it) }?.let(PrintedText::join)
            } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        }.also { failed = it == null; none = it?.isEmpty() == true }.orEmpty()
    }
    val now = text
    val title = tr("Teks di gambar")
    when {
        now == null -> AppSheet(title, onDismiss, footer = { AppButton(tr("Batal"), onDismiss, kind = ButtonKind.TEXT) }) { Working(tr("Membaca tulisannya…")) }
        failed -> AppSheet(title, onDismiss, footer = { AppButton(tr("Tutup"), onDismiss) }) { PanelNote(tr("Gambarnya tidak bisa dibuka. Kalau belum selesai diunduh, coba lagi sebentar lagi.")) }
        none -> AppSheet(title, onDismiss, footer = { AppButton(tr("Tutup"), onDismiss) }) {
            PanelNote(tr("Tidak ada tulisan cetak yang terbaca di sini. Tulisan tangan tidak dibaca dengan cara ini; pilih tulisannya, lalu ketuk Ke teks."))
        }
        else -> Editable(title, now, { text = it }, { copyPlain(context, now.trim()) }, onPlace?.let { place -> { place(now.trim()) } }, onDismiss)
    }
}

@Composable
private fun Editable(title: String, text: String, onText: (String) -> Unit, onCopy: () -> Unit, onPlace: (() -> Unit)?, onDismiss: () -> Unit) =
    AppSheet(title, onDismiss, width = 600.dp, note = tr("Dibaca di perangkat ini. Perbaiki dulu kalau ada huruf yang keliru."), footer = {
        AppButton(tr("Salin"), onCopy, kind = if (onPlace != null) ButtonKind.SOFT else ButtonKind.FILL, icon = "copy", enabled = text.isNotBlank())
        if (onPlace != null) AppButton(tr("Taruh di halaman"), onPlace, enabled = text.isNotBlank())
    }) { AppField(text, onText, tr("Teks"), max = 20_000, lines = 6) }
