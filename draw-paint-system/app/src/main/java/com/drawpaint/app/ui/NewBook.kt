package com.drawpaint.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.I18n
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.Cover
import com.drawpaint.app.data.Covers
import com.drawpaint.app.data.PageTemplate
import com.drawpaint.app.data.PageTemplates
import com.drawpaint.app.data.PaperColor
import com.drawpaint.app.data.PaperGroup
import com.drawpaint.app.data.PaperPattern
import com.drawpaint.app.data.PaperSize
import com.drawpaint.app.data.PaperSpec
import com.drawpaint.app.data.PaperTexture
import com.drawpaint.app.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Rancangan buku yang sedang dibuat. Sumber tunggal untuk pratinjau, pilihan yang ditandai, dan buku yang jadi. */
data class BookDraft(
    val name: String,
    val paper: PaperSpec = PaperSpec(),
    /** null = mengikuti judulnya sampai pengguna memilih sendiri. */
    val cover: Cover? = null,
    val template: PageTemplate? = null,
    val folder: String = "",
) {
    val shownCover: Cover get() = cover ?: Covers.auto(name)

    fun pattern(p: PaperPattern) = copy(paper = paper.copy(pattern = p, gap = 0f), template = null)
    fun template(t: PageTemplate) = copy(paper = t.paper, template = t)

    /** Ganti ukuran. Papan tulis punya resolusinya sendiri; "Pas layar" mengikuti layar [screenW]×[screenH] piksel. */
    fun size(s: PaperSize, screenW: Int, screenH: Int): BookDraft {
        val high = paper.dpi > 200
        val p = when {
            s.board -> paper.copy(size = s, landscape = false, dpi = PaperSize.BOARD_DPI)
            s.open -> paper.copy(size = s, landscape = false, dpi = PaperSize.OPEN_DPI)
            s == PaperSize.TABLET -> PaperSize.screenMm(screenW, screenH).let { (w, h) -> paper.copy(size = s, customW = w, customH = h, dpi = if (high) 300 else 200) }
            s == PaperSize.CUSTOM -> paper.copy(size = s, customW = paper.widthMmTall.coerceIn(PaperSize.MIN_MM, PaperSize.MAX_MM), customH = paper.heightMmTall.coerceIn(PaperSize.MIN_MM, PaperSize.MAX_MM), dpi = 200)
            else -> paper.copy(size = s, landscape = paper.landscape && s != PaperSize.SQUARE, dpi = if (high && s != PaperSize.A3) 300 else 200)
        }
        return copy(paper = p)
    }

    /** Kualitas tinggi hanya kalau sisi terpanjangnya masih muat di batas halaman. */
    val canBeSharper get() = !paper.size.board && !paper.size.open && maxOf(paper.widthMm, paper.heightMm) / 25.4f * 300 <= MAX_CANVAS
    val hasOrientation get() = !paper.size.board && !paper.size.open && paper.size != PaperSize.SQUARE
}

private val PaperSpec.widthMmTall get() = if (landscape) heightMm else widthMm
private val PaperSpec.heightMmTall get() = if (landscape) widthMm else heightMm

/** Gambar mini kertas selalu tegak dan seukuran A4, supaya kartu pilihannya seragam. */
internal fun PaperSpec.forThumb() = copy(size = PaperSize.A4, landscape = false)

/**
 * Buku catatan baru: pratinjau langsung di kiri (atas di HP), pilihan di kanan, tombol buat selalu terlihat.
 */
@Composable
internal fun NewBookScreen(
    initial: BookDraft, store: ArtworkStore, folders: List<String>, onDismiss: () -> Unit,
    /** Hanya memilih kertas (setelan kertas awal), tanpa nama, folder, dan sampul. */
    paperOnly: Boolean = false,
    onCreate: (BookDraft) -> Unit,
) {
    var draft by remember { mutableStateOf(initial) }
    var reload by remember { mutableIntStateOf(0) }
    val templates by produceState(emptyList<PageTemplate>(), reload) { value = withContext(Dispatchers.IO) { PageTemplates(store).list() } }
    val ready = paperOnly || draft.name.isNotBlank()
    PreviewScreen(
        if (paperOnly) tr("Kertas awal") else tr("Buku baru"), onDismiss, if (paperOnly) tr("Pakai kertas ini") else tr("Buat buku"), { onCreate(draft) }, ready,
        name = if (paperOnly) draft.paper.pattern.label else draft.name.ifBlank { tr("Tanpa judul") },
        summary = { align -> DraftSummary(draft, align) },
        preview = { DraftPreview(draft, store, it, cover = !paperOnly) },
    ) {
        if (!paperOnly) BookOptions(draft, { draft = it }, folders)
        // Template berisi gambar, jadi tidak bisa jadi kertas awal.
        PaperOptions(draft, { draft = it }, store, if (paperOnly) emptyList() else templates) { reload++; if (draft.template?.id == it) draft = draft.copy(template = null) }
    }
}

/**
 * Layar memilih kertas: [preview] besar di kiri dan [options] di kanan; di HP pratinjaunya di atas, di samping [name].
 * Tombol [action] selalu terlihat.
 */
@Composable
internal fun PreviewScreen(
    title: String, onDismiss: () -> Unit, action: String, onAction: () -> Unit, ready: Boolean, name: String,
    summary: @Composable (TextAlign) -> Unit, preview: @Composable (Modifier) -> Unit, options: @Composable ColumnScope.() -> Unit,
) = FullScreenDialog(onDismiss) {
    BoxWithConstraints(Modifier.fillMaxSize().background(AppBackground).safeDrawingPadding().imePadding()) {
        val full = maxWidth; val tall = maxHeight
        if (full >= 760.dp) Row(Modifier.fillMaxSize()) {
            Column(Modifier.width((full * 0.38f).coerceIn(300.dp, 460.dp)).fillMaxHeight().background(ChromeColor).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconBtn("back", tr("Kembali"), onDismiss, Modifier.offset(x = (-12).dp))
                    Text(title, color = TextPrimary, style = MaterialTheme.typography.titleLarge)
                }
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { preview(Modifier.fillMaxSize().padding(vertical = 16.dp)) }
                summary(TextAlign.Center)
                AppButton(action, onAction, Modifier.fillMaxWidth().padding(top = 16.dp), enabled = ready, height = 52.dp)
            }
            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(horizontal = 32.dp, vertical = 28.dp).widthIn(max = 720.dp),
                verticalArrangement = Arrangement.spacedBy(28.dp), content = options)
        } else Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBtn("back", tr("Kembali"), onDismiss)
                Text(title, color = TextPrimary, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            }
            // Layar pendek (HP mendatar): pratinjau ikut tergulir supaya pilihannya tetap punya tempat.
            val short = tall < 560.dp
            val top: @Composable () -> Unit = {
                Row(Modifier.fillMaxWidth().height(if (short) 120.dp else 148.dp).padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    preview(Modifier.width(150.dp).fillMaxHeight())
                    Column(Modifier.weight(1f)) {
                        Text(name, color = TextPrimary, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        summary(TextAlign.Start)
                    }
                }
            }
            if (!short) top()
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(28.dp)) {
                if (short) top()
                options()
            }
            Column(Modifier.fillMaxWidth().background(ChromeColor)) {
                RowDividerFull()
                AppButton(action, onAction, Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), enabled = ready, height = 52.dp)
            }
        }
    }
}

@Composable
internal fun RowDividerFull() = Box(Modifier.fillMaxWidth().height(1.dp).background(ChromeBorder))

/** Sampul di belakang dan halaman pertamanya di depan; tanpa [cover] hanya kertasnya. */
@Composable
private fun DraftPreview(draft: BookDraft, store: ArtworkStore, modifier: Modifier, cover: Boolean = true) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val paper = draft.paper
        if (!cover) {
            val r = paper.widthMm / paper.heightMm
            val h = minOf(maxHeight, maxWidth / r) * 0.94f
            PaperPreview(paper, Modifier.size(h * r, h), lift = 10.dp)
            return@BoxWithConstraints
        }
        // Susunan selebar 1,55 × lebar sampul: halaman menyembul di kanan bawah.
        val coverW = minOf(maxWidth / 1.62f, maxHeight * 0.86f * COVER_RATIO)
        val pageH = coverW / COVER_RATIO * 0.86f
        val ratio = paper.widthMm / paper.heightMm
        val w: Dp; val h: Dp
        if (pageH * ratio > coverW * 1.05f) { w = coverW * 1.05f; h = w / ratio } else { h = pageH; w = h * ratio }
        val large = coverW > 130.dp
        Box(Modifier.size(coverW * 1.58f, coverW / COVER_RATIO * 1.12f)) {
            BookCover(draft.shownCover, draft.name, Modifier.width(coverW).align(Alignment.TopStart), paper = Color(paper.color.argb))
            Box(Modifier.align(Alignment.BottomEnd).size(w, h)) {
                val t = draft.template
                if (t == null) PaperPreview(paper, Modifier.fillMaxSize(), lift = if (large) 10.dp else 5.dp)
                else TemplatePreview(store, t, paper, Modifier.fillMaxSize(), lift = if (large) 10.dp else 5.dp)
            }
        }
    }
}

@Composable
private fun DraftSummary(draft: BookDraft, align: TextAlign = TextAlign.Center) {
    val p = draft.paper
    val shape = if (!draft.hasOrientation) null else if (p.landscape) tr("Mendatar") else tr("Tegak")
    Text(listOfNotNull(draft.template?.name ?: p.pattern.label, p.sizeLabel, shape, p.color.label).joinToString(" · "), color = TextSecondary, fontSize = 13.sp, lineHeight = 19.sp,
        textAlign = align, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
}

/** Pilihan jenis kertas: kelompoknya di atas, gambar kertasnya di bawah. Dipakai untuk buku baru dan halaman baru. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PaperChooser(paper: PaperSpec, template: PageTemplate?, templates: List<PageTemplate>, store: ArtworkStore, onPattern: (PaperPattern) -> Unit, onTemplate: (PageTemplate) -> Unit) {
    // null = template buatan pengguna.
    var group by remember { mutableStateOf(if (template != null) null else paper.pattern.group) }
    Column {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 14.dp, top = 4.dp, end = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PaperGroup.entries.forEach { g -> Choice(g.label, group == g, { group = g }) }
            if (templates.isNotEmpty()) Choice(tr("Buatanmu"), group == null, { group = null })
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val gap = 10.dp
            val cols = maxOf(3, ((maxWidth + gap) / (112.dp + gap)).toInt())
            // Dikurangi sedikit: lebar pecahan yang dibulatkan ke atas membuat kolom terakhir pindah baris.
            val cell = Modifier.width((maxWidth - gap * (cols - 1)) / cols - 0.5.dp)
            val g = group
            FlowRow(horizontalArrangement = Arrangement.spacedBy(gap), verticalArrangement = Arrangement.spacedBy(gap)) {
                if (g != null) PaperPattern.entries.filter { it.group == g }.forEach { p ->
                    val on = template == null && paper.pattern == p
                    PaperCard(p.label, on, { onPattern(p) }, cell) { PaperPreview(paper.forThumb().copy(pattern = p, gap = if (on) paper.gap else 0f), Modifier.fillMaxHeight()) }
                } else templates.forEach { t ->
                    PaperCard(t.name, template?.id == t.id, { onTemplate(t) }, cell) { TemplatePreview(store, t, t.paper, Modifier.fillMaxHeight()) }
                }
            }
        }
    }
}

/** Nama, folder, dan sampul. */
@Composable
private fun ColumnScope.BookOptions(draft: BookDraft, onChange: (BookDraft) -> Unit, folders: List<String>) {
    var picking by remember { mutableStateOf(false) }
    Column {
        AppField(draft.name, { onChange(draft.copy(name = it)) }, tr("Nama buku"), placeholder = tr("Tanpa judul"))
        SettingGroup(null, Modifier.padding(top = 12.dp)) { LinkRow(tr("Folder"), { picking = true }, icon = "folder", value = draft.folder.ifEmpty { tr("Di luar folder") }) }
    }

    Column {
        PartTitle(tr("Sampul"), Covers.label(draft.shownCover.color) + " · " + draft.shownCover.pattern.label)
        CoverPicker(draft.shownCover, draft.name, { onChange(draft.copy(cover = it)) }, paper = Color(draft.paper.color.argb))
    }
    if (picking) FolderPickerSheet(tr("Simpan di folder"), folders, draft.folder, { picking = false }) { picking = false; onChange(draft.copy(folder = it)) }
}

/** Jenis kertas, ukuran, warna, dan penyesuaiannya. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.PaperOptions(draft: BookDraft, onChange: (BookDraft) -> Unit, store: ArtworkStore, templates: List<PageTemplate>, onTemplateDeleted: (String) -> Unit) {
    val paper = draft.paper
    val metrics = LocalContext.current.resources.displayMetrics
    fun paper(change: PaperSpec.() -> PaperSpec) = onChange(draft.copy(paper = paper.change()))
    var deleting by remember { mutableStateOf<PageTemplate?>(null) }
    val scope = rememberCoroutineScope()

    Column {
        PartTitle(tr("Kertas"), draft.template?.name ?: paper.pattern.label)
        PaperChooser(paper, draft.template, templates, store, { onChange(draft.pattern(it)) }, { onChange(draft.template(it)) })
        draft.template?.let { t -> AppButton(tr("Hapus template \"%1\$s\"", t.name), { deleting = t }, Modifier.padding(top = 8.dp), ButtonKind.TEXT, "delete", height = 44.dp) }
    }

    Column {
        PartTitle(tr("Ukuran"), if (paper.size.fixed) "${(paper.widthMm / 10).trim()} × ${(paper.heightMm / 10).trim()} cm" else paper.sizeLabel)
        val sizes = listOf(PaperSize.A3, PaperSize.A4, PaperSize.A5, PaperSize.A6, PaperSize.LETTER, PaperSize.SQUARE, PaperSize.TABLET, PaperSize.OPEN, PaperSize.CUSTOM) + listOfNotNull(PaperSize.BOARD.takeIf { paper.size == it })
        CardGrid(92.dp, sizes.size) { i, cell ->
            sizes[i].let { s ->
                val on = paper.size == s
                val (w, h) = when {
                    s == PaperSize.TABLET -> PaperSize.screenMm(metrics.widthPixels, metrics.heightPixels)
                    s == PaperSize.CUSTOM -> if (on) paper.widthMmTall to paper.heightMmTall else 180f to 240f
                    else -> s.wMm to s.hMm
                }
                SelectCard(on, { if (!on) onChange(draft.size(s, metrics.widthPixels, metrics.heightPixels)) }, cell, Radii.button, label = s.label, badge = 20.dp) {
                    Column(Modifier.fillMaxWidth().padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.fillMaxWidth().height(52.dp)) { SheetShape(w, h, on) }
                        Text(s.label, color = if (on) AccentStrong else TextPrimary, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, textAlign = TextAlign.Center,
                            maxLines = 2, modifier = Modifier.padding(top = 8.dp).height(30.dp))
                    }
                }
            }
        }
        if (paper.size.open) Text(tr("Ruang bebas 2,5 × 2,5 meter, seluas kira-kira seratus lembar A4. Dibuka di tengahnya."), color = TextSecondary, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 10.dp))
        if (paper.size.board) Text(tr("Papan persegi 42 × 42 cm. Bisa diperluas ke kanan dan ke bawah dari panel halaman."), color = TextSecondary, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 10.dp))
        if (paper.size == PaperSize.CUSTOM) CustomSize(paper) { w, h -> paper { copy(customW = w, customH = h) } }
        if (draft.hasOrientation) Segmented(listOf(false to tr("Tegak"), true to tr("Mendatar")), paper.landscape, { v -> paper { copy(landscape = v) } }, Modifier.padding(top = 14.dp).widthIn(min = 240.dp))
    }

    PaperColors(paper.color) { c -> paper { copy(color = c) } }
    if (draft.template == null) PaperTuning(paper, draft.canBeSharper) { onChange(draft.copy(paper = it)) }
    deleting?.let { t ->
        ConfirmSheet(tr("Hapus template?"), tr("Halaman yang sudah memakai \"%1\$s\" tidak berubah.", t.name), tr("Hapus"), { deleting = null }) {
            deleting = null
            scope.launch { withContext(Dispatchers.IO) { PageTemplates(store).delete(t.id) }; onTemplateDeleted(t.id) }
        }
    }
}

/** Warna kertas: bawaan, atau warna sendiri. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PaperColors(color: PaperColor, note: String? = null, onPick: (PaperColor) -> Unit) {
    var custom by remember { mutableStateOf(false) }
    Column {
        PartTitle(tr("Warna kertas"), color.label)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            PaperColor.entries.forEach { c -> ColorDot(c.argb, color == c, size = 36.dp, label = c.label) { onPick(c) } }
            CustomDot(color.argb.takeIf { c -> PaperColor.entries.none { it.argb == c } }, { custom = true })
        }
        if (note != null) Text(note, color = TextSecondary, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 8.dp))
    }
    if (custom) ColorSheet(tr("Warna kertas"), color.argb, { custom = false }) { custom = false; onPick(PaperColor.custom(it)) }
}

private fun Float.trim() = if (this % 1f == 0f) toInt().toString() else String.format(I18n.locale, "%.1f", this)

/** Dua angka milimeter; dipakai begitu keduanya masuk akal. */
@Composable
private fun CustomSize(paper: PaperSpec, onChange: (Float, Float) -> Unit) {
    var w by remember { mutableStateOf(paper.widthMmTall.roundToInt().toString()) }
    var h by remember { mutableStateOf(paper.heightMmTall.roundToInt().toString()) }
    fun valid(t: String) = t.toFloatOrNull()?.takeIf { it in PaperSize.MIN_MM..PaperSize.MAX_MM }
    fun send() { val a = valid(w); val b = valid(h); if (a != null && b != null) onChange(a, b) }
    Row(Modifier.padding(top = 14.dp).widthIn(max = 420.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        AppField(w, { t -> w = t.filter(Char::isDigit); send() }, tr("Lebar (mm)"), Modifier.weight(1f), max = 3, keyboard = KeyboardOptions(keyboardType = KeyboardType.Number))
        AppField(h, { t -> h = t.filter(Char::isDigit); send() }, tr("Tinggi (mm)"), Modifier.weight(1f), max = 3, keyboard = KeyboardOptions(keyboardType = KeyboardType.Number))
    }
    if (valid(w) == null || valid(h) == null) Text(tr("Isi antara %1\$s dan %2\$s mm.", PaperSize.MIN_MM.toInt(), PaperSize.MAX_MM.toInt()), color = Danger, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
}

/** Setelan halus kertas: jarak, garis tepi, kepekatan, tekstur, dan ketajaman. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PaperTuning(paper: PaperSpec, canBeSharper: Boolean, onChange: (PaperSpec) -> Unit) {
    fun mm(v: Float) = tr("%1\$s mm", String.format(I18n.locale, "%.1f", v).removeSuffix(".0").removeSuffix(",0"))
    val pattern = paper.pattern
    Column {
        PartTitle(tr("Penyesuaian"))
        SettingGroup(null) {
            if (pattern.gapMm > 0f) {
                FieldRow(if (pattern.ruled) tr("Jarak garis") else tr("Jarak kotak"), value = mm(paper.gapMm)) {
                    AppSlider(paper.gapMm, { onChange(paper.copy(gap = (it * 2).roundToInt() / 2f)) }, range = 3f..15f, label = tr("Jarak garis"))
                }
                RowDivider()
            }
            if (pattern.ruled) {
                FieldRow(tr("Garis tepi kiri"), value = if (paper.margin == 0f) tr("Tanpa") else mm(paper.margin)) {
                    AppSlider(paper.margin, { onChange(paper.copy(margin = it.roundToInt().toFloat().let { v -> if (v < 5f) 0f else v })) }, range = 0f..50f, label = tr("Garis tepi kiri"))
                }
                RowDivider()
            }
            if (pattern != PaperPattern.BLANK) {
                FieldRow(tr("Kepekatan garis"), value = "${(paper.lineStrength * 100).roundToInt()}%") {
                    AppSlider(paper.lineStrength, { onChange(paper.copy(lineStrength = (it * 20).roundToInt() / 20f)) }, range = 0.3f..1.6f, label = tr("Kepekatan garis"))
                }
                RowDivider()
            }
            FieldRow(tr("Tekstur kertas")) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PaperTexture.entries.forEach { t -> Choice(t.label, paper.texture == t, { onChange(paper.copy(texture = t)) }) }
                }
            }
            if (canBeSharper) {
                RowDivider()
                ToggleRow(tr("Kualitas tinggi"), paper.dpi > 200, { onChange(paper.copy(dpi = if (it) 300 else 200)) }, tr("Lebih tajam saat dicetak dan diekspor. Memori yang dipakai sekitar dua kali lipat."))
            }
        }
    }
}
