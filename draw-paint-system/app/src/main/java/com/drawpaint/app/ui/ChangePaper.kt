package com.drawpaint.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.Flatten
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.data.PagePaper
import com.drawpaint.app.data.PageTemplate
import com.drawpaint.app.data.PageTemplates
import com.drawpaint.app.data.PaperSpec
import com.drawpaint.app.engine.LayerLook
import com.drawpaint.app.engine.PaintEngine
import com.drawpaint.app.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import com.drawpaint.app.engine.BlendMode as LayerBlend

/** Kertas halaman yang sedang dipilihkan gantinya. [sheet] dibaca dari penyimpanan, [spec] = kertas seukuran halamannya. */
private class Current(val sheet: PagePaper.Sheet, val spec: PaperSpec)

/** Tulisan halaman, terpisah dari kertasnya. */
private class Writing(val image: ImageBitmap, val look: LayerLook, val layer: String?)

/** Lebar gambar tulisan di pratinjau; cukup tajam di tablet tanpa memakan banyak memori. */
private const val PREVIEW_PX = 760

/**
 * Ganti kertas halaman yang sudah ditulisi. Pratinjaunya memakai tulisan halaman itu sendiri, jadi terlihat dulu apakah tintanya
 * masih terbaca di kertas yang baru. Isi PDF dan hasil pindai hanya diganti kalau halamannya sendiri yang dipilih.
 */
@Composable
internal fun ChangePaperScreen(store: ArtworkStore, nb: Notebook, pageId: String, onDismiss: () -> Unit, onChange: (PagePaper.Used, all: Boolean, adapt: Boolean) -> Unit) {
    val now by produceState<Current?>(null, pageId) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val meta = store.meta(pageId)
                val sheet = PagePaper.sheet(store, pageId, nb.paper)
                Current(sheet, (sheet as? PagePaper.Sheet.Drawn)?.used?.paper?.covering(meta.width, meta.height) ?: PagePaper.blank(store, pageId, nb.paper))
            }.getOrElse { Current(PagePaper.Sheet.Picture, nb.paper.forPage(false)) }
        }
    }
    val templates by produceState(emptyList<PageTemplate>()) { value = withContext(Dispatchers.IO) { PageTemplates(store).list() } }
    val page = now
    val drawn = page?.sheet as? PagePaper.Sheet.Drawn
    val used = drawn?.used
    var paper by remember(page) { mutableStateOf(used?.paper ?: page?.spec ?: nb.paper) }
    var templateId by remember(page) { mutableStateOf(used?.template.orEmpty()) }
    // Isi PDF atau gambarnya hanya diganti kalau halaman ini sendiri yang dipilih.
    val picture = page != null && used == null
    var all by remember { mutableStateOf(false) }
    val others = picture && all
    /** Warna tulisan ikut disesuaikan kalau kertasnya berganti gelap-terang. */
    var adapt by remember { mutableStateOf(true) }
    val flip = page?.spec?.color?.flipTo(paper.color)
    val ink = flip.takeIf { adapt }
    val writing by produceState(emptyList<Writing>(), pageId, ink) {
        value = withContext(Dispatchers.IO) {
            runCatching { Flatten.writing(store, pageId, NotebookStore.PAPER_LAYER, PREVIEW_PX, ink).map { Writing(it.image.asImageBitmap(), it.look, it.layer) } }.getOrDefault(emptyList())
        }
    }
    val template = templates.firstOrNull { it.id == templateId }
    val name = template?.name ?: paper.pattern.label
    // Kertas yang ikut terputar bisa ditegakkan lagi tanpa mengganti polanya.
    val changed = used == null || !drawn.whole || used.turn != 0 || paper != used.paper || templateId != used.template

    PreviewScreen(
        tr("Ganti kertas"), onDismiss,
        if (others) tr("Ganti halaman lainnya") else if (all) tr("Ganti semua halaman") else tr("Ganti kertas"),
        { onChange(PagePaper.Used(paper, template = templateId), all, adapt) },
        ready = page != null && (all || changed), name = name,
        summary = { align ->
            Text(listOfNotNull(name, if (template == null) paper.color.label else null, paper.sizeLabel).joinToString(" · "), color = TextSecondary, fontSize = 13.sp, lineHeight = 19.sp,
                textAlign = align, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
        },
        preview = { m ->
            BoxWithConstraints(m, contentAlignment = Alignment.Center) {
                if (page == null) { CircularProgressIndicator(Modifier.size(28.dp), color = Accent, strokeWidth = 3.dp); return@BoxWithConstraints }
                val shown = paper.onSheet(page.spec)
                val r = shown.widthMm / shown.heightMm
                val h = minOf(maxHeight, maxWidth / r) * 0.94f
                WrittenPaper(store, shown, template, if (others) emptyList() else writing, Modifier.size(h * r, h))
            }
        },
    ) {
        if (page == null) return@PreviewScreen
        Column {
            if (!picture || nb.pages.size > 1) Segmented(listOf(false to tr("Halaman ini"), true to tr("Semua halaman")), all, { all = it }, Modifier.fillMaxWidth())
            if (picture) Row(Modifier.padding(top = if (nb.pages.size > 1) 12.dp else 0.dp).fillMaxWidth().background(ChromeRaised, Radii.button).padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(ToolIcons.of("info"), null, Modifier.size(20.dp), tint = TextSecondary)
                Text(
                    if (others) (if (page.sheet is PagePaper.Sheet.Pdf) tr("Halaman ini berasal dari PDF, jadi kertasnya tetap seperti aslinya.") else tr("Kertas halaman ini berupa gambar, jadi tetap seperti aslinya.")) + " " + tr("Pilihan di bawah berlaku untuk halaman lain di buku ini.")
                    else (if (page.sheet is PagePaper.Sheet.Pdf) tr("Halaman ini berasal dari PDF. Isi PDF-nya akan diganti kertas yang dipilih, tulisanmu tetap ada.") else tr("Kertas halaman ini berupa gambar. Gambarnya akan diganti kertas yang dipilih, tulisanmu tetap ada.")) + " " + tr("Isi lamanya tetap tersimpan di Riwayat versi."),
                    color = TextPrimary, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.weight(1f),
                )
            }
            // Halaman baru di buku papan tulis tetap mengikuti papannya.
            if (all) Text(if (nb.paper.size.open) tr("Papan tulis, halaman PDF, dan hasil pindai tidak berubah.") else tr("Halaman baru di buku ini juga memakai kertas ini. Halaman PDF dan hasil pindai tidak berubah."), color = TextSecondary, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 10.dp))
        }
        Column {
            PartTitle(tr("Kertas"), name)
            // Dibangun setelah daftar templatenya terbaca, supaya kelompok yang terbuka sesuai pilihannya.
            if (templateId.isEmpty() || templates.isNotEmpty()) PaperChooser(paper, template, templates, store, { paper = paper.copy(pattern = it, gap = 0f); templateId = "" }) {
                templateId = it.id; paper = it.paper.onSheet(paper)
            }
        }
        Column {
            if (templateId.isEmpty()) PaperColors(paper.color) { paper = paper.copy(color = it) }
            // Untuk halaman PDF tidak ada pratinjaunya, tetapi halaman lain di buku ini tetap ikut.
            if (flip != null || others && paper.color.dark != nb.paper.color.dark) SettingGroup(null, Modifier.padding(top = 12.dp)) {
                ToggleRow(tr("Sesuaikan warna tulisan"), adapt, { adapt = it }, tr("Tinta yang sulit dibaca di kertas ini dibalik terang-gelapnya. Foto dan lukisan tidak berubah."))
            }
        }
        if (templateId.isEmpty()) PaperTuning(paper, false) { paper = it }
    }
}

/** Ganti latar papan tulis [pageId]. */
@Composable
internal fun BoardPaperSheet(store: ArtworkStore, nb: Notebook, pageId: String, onDismiss: () -> Unit, onChange: (PagePaper.Used, adapt: Boolean) -> Unit) {
    val now by produceState<PaperSpec?>(null, pageId) {
        value = withContext(Dispatchers.IO) { runCatching { (PagePaper.sheet(store, pageId, nb.paper) as? PagePaper.Sheet.Drawn)?.used?.paper }.getOrNull() } ?: nb.paper.forPage(true)
    }
    val old = now ?: return
    var paper by remember(old) { mutableStateOf(old) }
    var adapt by remember { mutableStateOf(true) }
    AppSheet(tr("Latar papan tulis"), onDismiss, width = 540.dp, footer = {
        AppButton(tr("Batal"), onDismiss, kind = ButtonKind.TEXT)
        AppButton(tr("Terapkan"), { onChange(PagePaper.Used(paper), adapt) }, enabled = paper.pattern != old.pattern || paper.color != old.color)
    }) {
        BoardPaper(paper) { paper = it }
        if (old.color.flipTo(paper.color) != null) SettingGroup(null, Modifier.padding(top = 12.dp)) {
            ToggleRow(tr("Sesuaikan warna tulisan"), adapt, { adapt = it }, tr("Tinta yang sulit dibaca di kertas ini dibalik terang-gelapnya. Foto dan lukisan tidak berubah."))
        }
    }
}

@Composable
private fun WrittenPaper(store: ArtworkStore, paper: PaperSpec, template: PageTemplate?, writing: List<Writing>, modifier: Modifier) = Box(modifier) {
    if (template == null) PaperPreview(paper, Modifier.fillMaxSize(), lift = 10.dp) else TemplatePreview(store, template, paper, Modifier.fillMaxSize(), lift = 10.dp)
    val looks = NotebookStore.looksOn(paper.color)
    Canvas(Modifier.fillMaxSize()) {
        val to = IntSize(size.width.roundToInt(), size.height.roundToInt())
        for (w in writing) {
            val look = looks[w.layer]?.takeIf { it.blend != w.look.blend } ?: w.look
            val mix = when (look.blend) { LayerBlend.MULTIPLY -> BlendMode.Multiply; LayerBlend.SCREEN -> BlendMode.Screen; else -> BlendMode.SrcOver }
            drawImage(w.image, dstSize = to, alpha = look.opacity, blendMode = mix, filterQuality = FilterQuality.High)
        }
    }
}

/**
 * Ganti kertas halaman [page] yang terbuka di [engine]. Kertas dari PDF atau berupa gambar hanya diganti kalau [pictures];
 * hasilnya false kalau dibiarkan. [book] = kertas bukunya, [adapt] = sesuaikan warna tulisannya, [still] = halamannya masih terbuka.
 */
internal suspend fun changeOpenPaper(engine: PaintEngine, store: ArtworkStore, page: String, book: PaperSpec, to: PagePaper.Used, adapt: Boolean, pictures: Boolean, still: () -> Boolean): Boolean {
    val doc = engine.state.value
    val (next, image, ink) = withContext(Dispatchers.IO) {
        val now = (PagePaper.sheet(store, page, book) as? PagePaper.Sheet.Drawn)?.used?.paper
        if (now == null && !pictures) return@withContext null
        val old = now ?: PagePaper.blank(store, page, book)
        val next = to.paper.onSheet(old)
        val image = to.copy(paper = next).image(store, doc.width, doc.height)
        if (now == null) NotebookStore.replacing(store, page, to.copy(paper = next)) else store.writing(page) { PagePaper.note(store.dir(page), to.copy(paper = next)) }
        Triple(next.color, image, if (adapt) old.color.flipTo(next.color) else null)
    } ?: return false
    if (!still()) { image?.recycle(); return false }
    engine.changePaper(NotebookStore.PAPER_LAYER, image, next.argb, NotebookStore.looksOn(next), ink, NotebookStore::holdsInk)
    return true
}
