package com.drawpaint.app.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.data.AppSettings
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.BookExport
import com.drawpaint.app.data.ExportException
import com.drawpaint.app.data.ExportFormat
import com.drawpaint.app.data.ExportPlan
import com.drawpaint.app.data.Exporter
import com.drawpaint.app.data.HandwritingRecognizer
import com.drawpaint.app.data.InkLanguage
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.PageSpan
import com.drawpaint.app.data.PdfExport
import com.drawpaint.app.data.PrintSize
import com.drawpaint.app.data.cloud.PendingOps
import com.drawpaint.app.data.cloud.WaitingInk
import com.drawpaint.app.data.reasonOf
import com.drawpaint.app.engine.shrunkTo
import com.drawpaint.app.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt
import android.app.Activity

/** Yang diekspor: halaman-halaman [book], atau satu sketsa bila [book] null. */
internal class ExportItem(
    val name: String,
    val book: Notebook?,
    val pages: List<String>,
    val dpi: Int,
    /** Halaman yang sedang dibuka; null dari rak. */
    val current: String? = null,
    /** Halaman yang sudah dipilih sebelumnya. */
    val picked: List<String>? = null,
    /** Bagian yang sedang dipilih di halaman [current] (atau di sketsanya): kiri, atas, kanan, bawah. */
    val area: FloatArray? = null,
    /** Diminta dari pilihan itu, jadi hanya bagian itu yang keluar kecuali diganti. */
    val areaFirst: Boolean = false,
    /** Gambar sketsa dari kanvasnya; argumennya: tanpa latar. */
    val canvas: (suspend (Boolean) -> Bitmap?)? = null,
    val onTimelapse: (() -> Unit)? = null,
    /** Tunggu sampai tulisan terakhir tersimpan. */
    val prepare: suspend () -> Unit = {},
)

/** Pilih tempat menyimpan berkas; masukannya nama dan jenis berkas. */
private class SaveAs : ActivityResultContract<Pair<String, String>, Uri?>() {
    override fun createIntent(context: Context, input: Pair<String, String>): Intent =
        Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(input.second).putExtra(Intent.EXTRA_TITLE, input.first)
    override fun parseResult(resultCode: Int, intent: Intent?): Uri? = intent?.takeIf { resultCode == Activity.RESULT_OK }?.data
}

private fun ExportFormat.label(): String = when (this) {
    ExportFormat.PDF -> "PDF"
    ExportFormat.PNG -> "PNG"
    ExportFormat.JPEG -> "JPEG"
    ExportFormat.SVG -> "SVG"
    ExportFormat.WORD -> "Word"
    ExportFormat.TEXT -> tr("Teks")
    ExportFormat.BOOK -> "Prima-Notes"
    ExportFormat.PSD -> "PSD"
    ExportFormat.ORA -> "ORA"
}

private fun ExportFormat.icon(): String = when (this) {
    ExportFormat.PDF -> "pdf"
    ExportFormat.PNG, ExportFormat.JPEG -> "image"
    ExportFormat.SVG -> "shape"
    ExportFormat.WORD -> "note_add"
    ExportFormat.TEXT -> "text"
    ExportFormat.BOOK -> "book"
    ExportFormat.PSD, ExportFormat.ORA -> "layers"
}

private fun ExportFormat.note(book: Boolean): String = when (this) {
    ExportFormat.PDF -> if (book) tr("Tulisan tetap tajam. Bisa dibuka di GoodNotes, dicetak, dan dikirim ke siapa saja.") else tr("Gambarnya di satu lembar, siap dicetak.")
    ExportFormat.PNG -> if (book) tr("Satu gambar untuk tiap halaman, tanpa penurunan mutu.") else tr("Tanpa penurunan mutu, bisa tanpa latar.")
    ExportFormat.JPEG -> tr("Ukuran berkas kecil, cocok untuk dikirim lewat chat.")
    ExportFormat.SVG -> tr("Tulisan dan bentuknya jadi garis yang bisa disunting di Figma, Illustrator, atau Inkscape. Foto tetap gambar.")
    ExportFormat.WORD -> tr("Teks yang diketik tetap bisa disunting di Word dan Google Docs.")
    ExportFormat.TEXT -> tr("Hanya kata-katanya, tanpa gambar.")
    ExportFormat.BOOK -> if (book) tr("Seluruh buku beserta rekamannya, tetap bisa disunting di Prima-Notes lain. Buka lewat Buat baru, Impor.") else tr("Semua layernya, tetap bisa disunting di Prima-Notes lain. Buka lewat Buat baru, Impor.")
    ExportFormat.PSD -> tr("Layer terpisah untuk Photoshop dan aplikasi gambar lain.")
    ExportFormat.ORA -> tr("Layer terpisah untuk Krita dan aplikasi gambar terbuka.")
}

/** Langkah terakhir di layar setelah berkasnya jadi. */
private fun interface Done { fun run() }

private enum class Span { ALL, CURRENT, RANGE, AREA }
private enum class Goal { SHARE, GALLERY, PRINT }

/** Satu lembar untuk semua cara mengeluarkan buku, halaman, dan sketsa dari aplikasi. */
@Composable
internal fun ExportSheet(store: ArtworkStore, settings: AppSettings, item: ExportItem, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val book = item.book
    val formats = remember(item) {
        if (book == null) listOf(ExportFormat.PNG, ExportFormat.JPEG, ExportFormat.PDF, ExportFormat.PSD, ExportFormat.ORA, ExportFormat.BOOK)
        else listOf(ExportFormat.PDF, ExportFormat.PNG, ExportFormat.JPEG, ExportFormat.SVG, ExportFormat.WORD, ExportFormat.TEXT, ExportFormat.BOOK)
    }
    var format by remember { mutableStateOf(formats.firstOrNull { it.name == settings.exportFormat(book != null) && (item.picked == null || it != ExportFormat.BOOK) && (!item.areaFirst || it.framed) } ?: formats[0]) }
    var name by remember { mutableStateOf(item.name) }
    var span by remember { mutableStateOf(if (item.areaFirst) Span.AREA else if (item.picked != null) Span.RANGE else Span.ALL) }
    var range by remember { mutableStateOf(item.picked?.let { p -> PageSpan.format(p.map(item.pages::indexOf).filter { it >= 0 }) }.orEmpty()) }
    var paper by remember { mutableStateOf(true) }
    var writing by remember { mutableStateOf(true) }
    var size by remember { mutableStateOf(PrintSize.ORIGINAL) }
    var scale by remember { mutableFloatStateOf(1f) }
    var quality by remember { mutableStateOf(90) }
    var pictures by remember { mutableStateOf(true) }
    var ink by remember { mutableStateOf(false) }
    var language by remember { mutableStateOf(InkLanguage.get(context)) }
    val model = if (ink && format.words) rememberRecognizer(language) else null
    var ready by remember { mutableStateOf(false) }
    var work by remember { mutableStateOf<Job?>(null) }
    var progress by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(item) {
        item.prepare()
        ready = true
        // Tidak mengunduh apa pun tanpa diminta: hanya menyala sendiri bila modelnya sudah ada.
        if (book != null && !ink) ink = runCatching { HandwritingRecognizer.isDownloaded(language) }.getOrDefault(false)
    }

    val whole = format == ExportFormat.BOOK
    // Teks dan berkas buku tidak punya bidang: dari pilihan, yang keluar halamannya.
    val area = item.area?.takeIf { span == Span.AREA && format.framed }
    val chosen: List<String>? = when {
        book == null || whole || span == Span.ALL -> item.pages
        span == Span.CURRENT || span == Span.AREA -> listOfNotNull(item.current)
        else -> PageSpan.parse(range, item.pages.size)?.map { item.pages[it] }
    }
    val waiting by produceState(emptyList<Int>(), ready, chosen) {
        value = withContext(Dispatchers.IO) { chosen.orEmpty().filter { it != item.current && PendingOps.has(store, it) && !WaitingInk.settle(store, it) }.map(item.pages::indexOf) }
    }
    val plan = ExportPlan(format, name.trim().ifEmpty { item.name }, chosen.orEmpty(), paper, writing, size, scale, quality, pictures, area)
    val many = format.single && plan.pages.size > 1
    val can = ready && work == null && !chosen.isNullOrEmpty() && (model == null || model is ModelState.Ready)

    fun say(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    /** Susun berkasnya, lalu serahkan ke [then] di IO; hasilnya dijalankan di layar. */
    fun make(cleanup: () -> Unit = {}, then: suspend (List<File>) -> Done) {
        settings.setExportFormat(book != null, format.name)
        progress = 0f
        work = scope.launch {
            try {
                val files = BookExport.run(context, store, book, item.dpi, plan, (model as? ModelState.Ready)?.rec, item.canvas) { p -> scope.launch { progress = p } }
                val show = withContext(Dispatchers.IO) { then(files) }
                onDismiss()
                show.run()
            } catch (e: CancellationException) {
                withContext(NonCancellable + Dispatchers.IO) { cleanup() }
                throw e
            } catch (e: Throwable) {
                withContext(Dispatchers.IO) { cleanup() }
                say(when (e) {
                    is ExportException -> e.message.orEmpty()
                    is OutOfMemoryError -> tr("Memori perangkat tidak cukup. Coba halaman yang lebih sedikit atau resolusi yang lebih rendah.")
                    else -> tr("Gagal mengekspor: %1\$s", reasonOf(e))
                })
            } finally {
                work = null
            }
        }
    }
    val saveAs = rememberLauncherForActivityResult(SaveAs()) { uri ->
        if (uri != null) make(cleanup = { runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) } }) { files ->
            val f = if (files.size > 1) BookExport.zip(context, plan.name, files) else files[0]
            context.contentResolver.openOutputStream(uri, "w")!!.use { out -> f.inputStream().use { it.copyTo(out) } }
            Done { say(tr("Tersimpan: %1\$s", f.name)) }
        }
    }
    fun save() = try {
        saveAs.launch(if (many) "${Exporter.safe(plan.name)}.zip" to "application/zip" else "${Exporter.safe(plan.name)}.${format.ext}" to format.mime)
    } catch (e: ActivityNotFoundException) {
        say(tr("Perangkat ini tidak punya pemilih berkas. Pakai Bagikan."))
    }
    fun run(goal: Goal) = make { files ->
        when (goal) {
            Goal.SHARE -> { val intent = Exporter.shareFiles(context, files, format.mime); Done { context.startActivity(intent) } }
            Goal.GALLERY -> {
                files.forEach { Exporter.imageToGallery(context, it, format.mime) ?: throw ExportException(tr("Gagal menyimpan gambar")) }
                Done { say(tr("Tersimpan di Galeri > Pictures/Prima-Notes")) }
            }
            Goal.PRINT -> Done { printPdf(context, files[0], files[0].nameWithoutExtension, plan.pages.size) }
        }
    }
    val close = { if (work == null) onDismiss() }

    val wide = LocalConfiguration.current.screenWidthDp >= 720
    AppSheet(tr("Ekspor"), close, width = 820.dp, scroll = !wide, footer = {
        val w = work
        if (w != null) Working(progress, Modifier.weight(1f)) { w.cancel() }
        else {
            val narrow = !wide
            if (format == ExportFormat.PDF) AppButton(tr("Cetak"), { run(Goal.PRINT) }, kind = ButtonKind.TEXT, icon = "export".takeIf { !narrow }, enabled = can)
            if (format.image) AppButton(tr("Ke galeri"), { run(Goal.GALLERY) }, kind = ButtonKind.TEXT, icon = "image_add".takeIf { !narrow }, enabled = can)
            AppButton(tr("Simpan ke…"), ::save, kind = ButtonKind.SOFT, icon = "storage".takeIf { !narrow }, enabled = can)
            AppButton(tr("Bagikan"), { run(Goal.SHARE) }, icon = "share".takeIf { !narrow }, enabled = can)
        }
    }) {
        if (work != null) BackHandler { work?.cancel() }
        val options: @Composable () -> Unit = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CardGrid(if (wide) 124.dp else 104.dp, formats.size) { i, m ->
                        val f = formats[i]
                        Choice(f.label(), f == format, { format = f }, m, enabled = work == null, leading = if (!wide) null else ({ Icon(ToolIcons.of(f.icon()), null, Modifier.size(20.dp), tint = if (f == format) Accent else TextSecondary) }))
                    }
                    PanelNote(format.note(book != null))
                }
                AppField(name, { name = it }, tr("Nama berkas"), max = 80, placeholder = item.name)
                val part = item.area != null && format.framed
                if (book == null && part) PanelPart(tr("Yang diekspor")) {
                    Segmented(listOf(Span.ALL to tr("Seluruh gambar"), Span.AREA to tr("Yang dipilih")), if (span == Span.AREA) span else Span.ALL, { span = it }, Modifier.fillMaxWidth())
                }
                if (book != null && !whole && (part || item.pages.size > 1)) PanelPart(tr("Halaman"), chosen?.size?.let { tr("%1\$s halaman", it) }.takeIf { area == null }) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Segmented(
                            listOfNotNull(Span.ALL to tr("Semua"), (Span.CURRENT to tr("Halaman ini")).takeIf { item.current != null && item.pages.size > 1 },
                                (Span.RANGE to tr("Rentang")).takeIf { item.pages.size > 1 }, (Span.AREA to tr("Yang dipilih")).takeIf { part }),
                            if (span == Span.AREA && !part) (if (item.pages.size > 1) Span.CURRENT else Span.ALL) else span, { span = it }, Modifier.fillMaxWidth(),
                        )
                        if (span == Span.RANGE) {
                            AppField(range, { range = it }, tr("Nomor halaman"), placeholder = tr("Contoh: 1-3, 5"), keyboard = KeyboardOptions(keyboardType = KeyboardType.Text))
                            if (chosen == null && range.isNotBlank()) Text(tr("Tulis nomor antara 1 dan %1\$s, misalnya 1-3, 5.", item.pages.size), color = Danger, fontSize = 12.sp, lineHeight = 17.sp)
                        }
                    }
                }
                if (format == ExportFormat.PDF) PanelPart(tr("Ukuran lembar")) {
                    CardGrid(76.dp, PrintSize.entries.size) { i, m -> PrintSize.entries[i].let { s -> Choice(s.label, s == size, { size = s }, m) } }
                }
                if (format.image && book != null) PanelPart(tr("Ketajaman")) {
                    Segmented(listOf(1f to tr("Biasa"), 1.5f to tr("Tajam"), 2f to tr("Sangat tajam")), scale, { scale = it }, Modifier.fillMaxWidth())
                }
                if (format == ExportFormat.JPEG) PanelPart(tr("Ukuran berkas")) {
                    Segmented(listOf(70 to tr("Kecil"), 90 to tr("Sedang"), 97 to tr("Besar")), quality, { quality = it }, Modifier.fillMaxWidth())
                }
                if (book != null && format.framed) SettingGroup(null) {
                    ToggleRow(tr("Kertas"), paper, { paper = it }, tr("Garis, warna, dan halaman dokumennya"), "book")
                    RowDivider()
                    ToggleRow(tr("Tulisanmu"), writing, { writing = it }, tr("Matikan untuk mendapat halaman yang masih bersih"), "pen")
                }
                if (book == null && format == ExportFormat.PNG) SettingGroup(null) { ToggleRow(tr("Latar"), paper, { paper = it }, tr("Matikan untuk latar tembus pandang"), "image") }
                if (format.words) {
                    SettingGroup(null) {
                        ToggleRow(tr("Tulisan tangan jadi teks"), ink, { ink = it }, tr("Dikenali di perangkat ini, tidak dikirim ke mana pun"), "totext")
                        if (format == ExportFormat.WORD) { RowDivider(); ToggleRow(tr("Sertakan gambar halaman"), pictures, { pictures = it }, tr("Coretan dan gambarnya ikut di bawah teks"), "image") }
                    }
                    if (model != null) { LanguagePick(language) { language = it }; ModelStatus(model) }
                }
                if (format.layered) {
                    val skipped by produceState(0) { value = withContext(Dispatchers.IO) { BookExport.skippedLayers(store, item.pages.first()) } }
                    if (skipped > 0) StatusLine("info", tr("%1\$s layer penyesuaian tidak ikut, karena %2\$s tidak mengenalnya.", skipped, format.label()), Warning)
                }
                if (waiting.isNotEmpty()) StatusLine("info", tr("Ada tulisan teman yang belum dimuat di hal. %1\$s. Buka halaman itu sekali supaya ikut diekspor.", PageSpan.format(waiting)), Warning)
                item.onTimelapse?.let { open -> AppButton(tr("Video timelapse"), { onDismiss(); open() }, kind = ButtonKind.TEXT, icon = "play") }
            }
        }
        val first = chosen?.firstOrNull()
        val preview by produceState<Bitmap?>(null, ready, first, paper, writing, format.framed, area) {
            if (!ready || first == null) return@produceState
            value = withContext(Dispatchers.IO) {
                runCatching {
                    val plain = !format.framed
                    val clear = !paper && format == ExportFormat.PNG
                    if (book == null && (clear || area != null)) item.canvas?.invoke(clear)?.let { BookExport.framed(it, area) }?.shrunkTo(900)
                    else if (book == null) BitmapFactory.decodeFile(File(store.dir(first), "thumb.png").path)
                    else {
                        val look = PdfExport.Options(book, plain || paper, plain || writing, area = area)
                        val f = look.frame(store, first, store.meta(first))
                        PdfExport.image(store, first, 640f / maxOf(f.width(), f.height()), look)
                    }
                }.getOrNull()
            }
        }
        val caption = when { chosen.isNullOrEmpty() -> ""; area != null -> tr("Yang dipilih"); chosen.size == 1 -> tr("1 halaman"); else -> tr("%1\$s halaman", chosen.size) }
        if (wide) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Preview(preview, caption.takeIf { book != null }, !paper, Modifier.width(260.dp).height(380.dp))
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { options() }
        } else {
            Preview(preview, caption.takeIf { book != null }, !paper, Modifier.fillMaxWidth().height(170.dp))
            options()
        }
    }
}

/** Halaman pertama persis seperti yang akan keluar. */
@Composable
private fun Preview(bmp: Bitmap?, caption: String?, clear: Boolean, modifier: Modifier) {
    Column(modifier.clip(Radii.card).background(CanvasSurround).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically)) {
        BoxWithConstraints(Modifier.weight(1f, fill = false), contentAlignment = Alignment.Center) {
            if (bmp == null) CircularProgressIndicator(Modifier.size(24.dp), color = Accent, strokeWidth = 2.dp)
            else {
                val ratio = bmp.width / bmp.height.toFloat()
                val fits = ratio > maxWidth / maxHeight
                Box(Modifier.aspectRatio(ratio, matchHeightConstraintsFirst = !fits).shadow(3.dp).then(if (clear) Modifier.background(ChromeColor) else Modifier).border(1.dp, ChromeBorder)) {
                    if (clear) Checker(Modifier.fillMaxSize())
                    FinePicture(remember(bmp) { bmp.asImageBitmap() }, tr("Pratinjau halaman pertama"), Modifier.fillMaxSize())
                }
            }
        }
        if (caption != null) Text(caption, color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun Working(progress: Float, modifier: Modifier, onCancel: () -> Unit) {
    val at by animateFloatAsState(progress, soft(Motion.PANEL), label = "kemajuan")
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr("Menyiapkan berkas… %1\$s%%", (progress * 100).roundToInt()), color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            LinearProgressIndicator({ at }, Modifier.fillMaxWidth().height(4.dp), color = AccentFill, trackColor = ChromeRaised, drawStopIndicator = {})
        }
        AppButton(tr("Batal"), onCancel, kind = ButtonKind.OUTLINE)
    }
}
