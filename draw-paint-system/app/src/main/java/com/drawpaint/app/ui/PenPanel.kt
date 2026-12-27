package com.drawpaint.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.I18n
import com.drawpaint.app.data.EraseTarget
import com.drawpaint.app.data.FavPen
import com.drawpaint.app.data.PenWidths
import com.drawpaint.app.data.pressureInfluence
import com.drawpaint.app.engine.BrushPresets
import com.drawpaint.app.engine.BrushSettings
import com.drawpaint.app.engine.Smoothing
import com.drawpaint.app.engine.StrokeSample
import com.drawpaint.app.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt
import com.drawpaint.app.data.QuickPen

// Panel lengkap pena, penghapus, dan kuas. Pilihan yang sering diubah ada di bar alat; lihat ToolOptionsBar.kt.

/** Lebar 1 mm kertas di contoh goresan. */
private const val MM_DP = 6.3f

/** Contoh goresan [brush] dari mesin tinta yang sama dengan kanvas. Kuas yang terlalu besar diperkecil supaya muat. */
@Composable
internal fun StrokeImage(brush: BrushSettings, color: Int, modifier: Modifier = Modifier, path: StrokeSample.Path = StrokeSample.Path.LOOPS) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current.density
    val key = if (size.width == 0) null else "gores:${size.width}x${size.height}:$path:${brush.copy(color = color)}"
    val bmp by produceState(key?.let(Thumbs::cached), key) {
        value = key?.let(Thumbs::cached) ?: if (key == null) null else withContext(Dispatchers.Default) {
            runCatching {
                val scale = MM_DP * density / (200f / 25.4f)
                val most = size.height * (if (path == StrokeSample.Path.WAVE) 0.62f else 0.4f) / scale
                StrokeSample.bitmap(brush.copy(size = brush.size.coerceAtMost(most)), color, size.width, size.height, scale, path)
            }.getOrNull()?.also { Thumbs.keep(key, it) }
        }
    }
    Box(modifier.onSizeChanged { size = it }) { bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) } }
}

/** Tinta gelap di panel gelap tidak terlihat; contohnya selalu di atas warna kertas. */
@Composable
private fun Sample(brush: BrushSettings, color: Int, paper: Int, modifier: Modifier) {
    val wide = brush.id == BrushPresets.highlighter.id || brush.size > 60f
    Box(modifier.clip(Radii.small).background(Color(paper)).border(1.dp, ChromeBorder, Radii.small)) {
        StrokeImage(brush, color, Modifier.fillMaxSize(), if (wide) StrokeSample.Path.WAVE else StrokeSample.Path.LOOPS)
    }
}

/** Kartu satu jenis pena atau kuas. */
@Composable
private fun BrushCard(brush: BrushSettings, color: Int, paper: Int, selected: Boolean, modifier: Modifier = Modifier, note: String? = null, onClick: () -> Unit) {
    SelectCard(selected, onClick, modifier, Radii.button, label = brush.name + note?.let { ", $it" }.orEmpty(), badge = 20.dp) {
        Column(Modifier.fillMaxWidth().padding(8.dp)) {
            Sample(brush, color, paper, Modifier.fillMaxWidth().height(46.dp))
            Text(brush.name, color = if (selected) AccentStrong else TextPrimary, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 2.dp, top = 6.dp))
            if (note != null) Text(note, color = TextSecondary, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 2.dp))
        }
    }
}

/** Kisi kartu dua kolom atau lebih, sama lebar. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CardGrid(min: Dp, count: Int, cell: @Composable (Int, Modifier) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gap = 8.dp
        val cols = maxOf(2, ((maxWidth + gap) / (min + gap)).toInt())
        // Dibulatkan ke bawah: lebar pecahan yang dibulatkan ke atas membuat kolom terakhir pindah baris.
        val m = Modifier.width((maxWidth - gap * (cols - 1)) / cols - 0.5.dp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(gap), verticalArrangement = Arrangement.spacedBy(gap)) { repeat(count) { cell(it, m) } }
    }
}

/** Judul bagian di dalam panel. */
@Composable
internal fun PanelPart(title: String, value: String? = null, content: @Composable () -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (value != null) Text(value, color = TextSecondary, fontSize = 13.sp, maxLines = 1)
        }
        content()
    }
}

@Composable
internal fun PanelNote(text: String) = Text(text, color = TextSecondary, fontSize = 12.sp, lineHeight = 17.sp)

// Tebal garis terasa rata bila slidernya logaritmis: 0,2 ke 0,4 mm sejauh 4 ke 8 mm.
private fun mmToSlider(mm: Float, max: Float) = (ln(mm.coerceIn(PenWidths.MIN, max) / PenWidths.MIN) / ln(max / PenWidths.MIN)).coerceIn(0f, 1f)
private fun sliderToMm(v: Float, max: Float): Float { val mm = PenWidths.MIN * exp(v * ln(max / PenWidths.MIN)); return if (mm < 3f) (mm * 20).roundToInt() / 20f else (mm * 2).roundToInt() / 2f }

/** Tiga tebal yang bisa dipilih dari bar alat; slider mengubah yang sedang ditandai. */
@Composable
private fun WidthPart(widths: PenWidths, max: Float, round: Boolean, onSlot: (Int) -> Unit, onMm: (Float) -> Unit) {
    PanelPart(if (round) tr("Ukuran") else tr("Tebal"), tr("%1\$s mm", formatMm(widths.current))) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            WidthSlots(widths, round, onSlot)
            AppSlider(mmToSlider(widths.current, max), { onMm(sliderToMm(it, max)) }, Modifier.weight(1f).padding(start = 6.dp), label = tr("Tebal %1\$s mm", formatMm(widths.current)))
        }
    }
}

@Composable
internal fun PenPanel(
    types: List<BrushSettings>, current: BrushSettings, widths: PenWidths, color: Int, paper: Int,
    /** Jenis pena dengan setelan pengguna, untuk contoh di kartunya. */
    styled: (BrushSettings) -> BrushSettings,
    onPick: (BrushSettings) -> Unit, onSlot: (Int) -> Unit, onMm: (Float) -> Unit,
    onPressure: (Float) -> Unit, onOpacity: (Float) -> Unit, onReset: () -> Unit,
    smoothing: Smoothing, onSmoothing: (Smoothing) -> Unit,
    /** true bila pengaturan tekanan sedang dimatikan di Pengaturan. */
    pressureOff: Boolean,
) {
    val highlight = current.id == BrushPresets.highlighter.id
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        if (types.size > 1) CardGrid(136.dp, types.size) { i, m -> val p = types[i]; BrushCard(styled(p), color, paper, p.id == current.id, m, penNote(p.id)) { onPick(p) } }
        else Sample(current, color, paper, Modifier.fillMaxWidth().height(64.dp))
        WidthPart(widths, if (highlight) 15f else 10f, false, onSlot, onMm)
        if (!highlight) PanelPart(tr("Pengaruh tekanan"), if (current.pressureInfluence < 0.02f) tr("Tidak ada") else "${(current.pressureInfluence * 100).roundToInt()}%") {
            AppSlider(current.pressureInfluence, { onPressure((it * 20).roundToInt() / 20f) }, label = tr("Pengaruh tekanan"))
            PanelNote(if (pressureOff) tr("Tekanan sedang dimatikan di Pengaturan, jadi semua goresan sama tebal.") else if (current.pressureOpacity) tr("Ditekan lebih kuat = goresan lebih pekat.") else tr("Ditekan lebih kuat = garis lebih tebal. Butuh pena yang mengirim tekanan."))
        }
        PanelPart(tr("Kepekatan"), "${(current.opacity * 100).roundToInt()}%") {
            AppSlider(current.opacity, { onOpacity((it * 20).roundToInt() / 20f) }, range = 0.1f..1f, label = tr("Kepekatan"))
            PanelNote(tr("Tidak menggelap di dalam satu goresan, hanya saat dua goresan bertumpuk."))
        }
        PanelPart(tr("Kehalusan garis")) { Segmented(Smoothing.entries.map { it to it.label }, smoothing, onSmoothing, Modifier.fillMaxWidth()) }
        val base = BrushPresets.byId(current.id)
        if (base != null && (base.pressureInfluence != current.pressureInfluence || base.opacity != current.opacity)) AppButton(tr("Kembalikan pengaturan bawaan"), onReset, Modifier.fillMaxWidth(), ButtonKind.TEXT, "restore", height = 44.dp)
    }
}

/** Sifat singkat tiap jenis pena. */
private fun penNote(id: String): String? = when (id) {
    BrushPresets.notePen.id -> tr("Hampir sama tebal")
    BrushPresets.noteFountain.id -> tr("Tebal tipis, luwes")
    BrushPresets.noteGel.id -> tr("Pekat, sama tebal")
    BrushPresets.noteFineliner.id -> tr("Tipis dan rapi")
    BrushPresets.noteBrushPen.id -> tr("Sangat ikut tekanan")
    BrushPresets.noteCalligraphy.id -> tr("Ujung pipih 40°")
    BrushPresets.noteMarker.id -> tr("Lebar, tembus")
    BrushPresets.notePencil.id -> tr("Butiran, bisa diarsir")
    BrushPresets.noteMechanical.id -> tr("Tipis, sama tebal")
    else -> null
}

/** Penghapus di buku catatan. */
@Composable
internal fun EraserPanel(
    widths: PenWidths, target: EraseTarget, partial: Boolean,
    /** Halaman lama tidak menyimpan goresan satu per satu, jadi selalu dihapus sebagian. */
    wholeStrokes: Boolean,
    once: Boolean, scribble: Boolean,
    onSlot: (Int) -> Unit, onMm: (Float) -> Unit, onTarget: (EraseTarget) -> Unit, onPartial: (Boolean) -> Unit, onOnce: (Boolean) -> Unit, onScribble: (Boolean) -> Unit,
    onClear: (EraseTarget) -> Unit,
) {
    var clearing by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        WidthPart(widths, PenWidths.MAX, true, onSlot, onMm)
        PanelPart(tr("Cara menghapus")) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice(tr("Per goresan"), wholeStrokes && !partial, { onPartial(false) }, Modifier.weight(1f), enabled = wholeStrokes, note = tr("Sekali sentuh hilang"))
                Choice(tr("Sebagian"), partial || !wholeStrokes, { onPartial(true) }, Modifier.weight(1f), note = tr("Hanya yang tersapu"))
            }
            if (!wholeStrokes) Box(Modifier.padding(top = 8.dp)) { PanelNote(tr("Halaman dari versi lama hanya bisa dihapus sebagian.")) }
        }
        PanelPart(tr("Yang dihapus")) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { EraseTarget.entries.forEach { t -> Choice(t.label, target == t, { onTarget(t) }, Modifier.weight(1f)) } }
        }
        SettingGroup(null) {
            ToggleRow(tr("Kembali ke pena setelah menghapus"), once, onOnce, tr("Alat berganti sendiri setelah satu usapan."))
            RowDivider()
            ToggleRow(tr("Coret untuk menghapus"), scribble, onScribble, tr("Coret-coret di atas tulisan dengan pena untuk menghapusnya."))
        }
        AppButton(tr("Bersihkan halaman ini…"), { clearing = true }, Modifier.fillMaxWidth(), ButtonKind.OUTLINE, "delete", height = 44.dp)
    }
    if (clearing) ClearPageSheet({ clearing = false }) { clearing = false; onClear(it) }
}

/** Hapus isi satu halaman; bisa diurungkan. */
@Composable
internal fun ClearPageSheet(onDismiss: () -> Unit, onClear: (EraseTarget) -> Unit) {
    var what by remember { mutableStateOf(EraseTarget.ALL) }
    AppSheet(tr("Bersihkan halaman ini?"), onDismiss, width = 440.dp, note = tr("Kertas dan halaman lain tidak berubah. Bisa dibatalkan dengan Urungkan."), footer = {
        AppButton(tr("Batal"), onDismiss, kind = ButtonKind.TEXT)
        AppButton(tr("Bersihkan"), { onClear(what) }, kind = ButtonKind.DANGER)
    }) {
        EraseTarget.entries.reversed().forEach { t ->
            PickRow(when (t) { EraseTarget.ALL -> tr("Semua tulisan dan stabilo"); EraseTarget.INK -> tr("Tulisan saja"); EraseTarget.HIGHLIGHT -> tr("Stabilo saja") }, what == t, { what = t }, icon = when (t) { EraseTarget.ALL -> "layers"; EraseTarget.INK -> "pen"; EraseTarget.HIGHLIGHT -> "highlighter" })
        }
    }
}

// ================================================================ pena favorit

/** Pena favorit di bar alat: ketuk untuk langsung memakainya. */
@Composable
internal fun FavoriteMenu(expanded: Boolean, pens: List<FavPen>, ink: Int, paper: Int, styled: (BrushSettings) -> BrushSettings, canSave: Boolean, onDismiss: () -> Unit, onPick: (FavPen) -> Unit, onRemove: (FavPen) -> Unit, onSave: () -> Unit) {
    AppMenu(expanded, onDismiss) {
        Column(Modifier.width(300.dp).padding(horizontal = 10.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(tr("Pena favorit"), color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 4.dp))
            if (pens.isEmpty()) PanelNote(tr("Simpan jenis, tebal, dan warna pena yang sering dipakai, lalu panggil lagi dengan satu ketukan."))
            pens.forEach { f ->
                val base = BrushPresets.byId(f.brushId) ?: return@forEach
                val name = tr("%1\$s, %2\$s mm", base.name, formatMm(f.mm))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).heightIn(min = 52.dp).choice(false, { onPick(f) }, idle = Color.Transparent).semantics { contentDescription = name }.padding(6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        val c = if (f.color == QuickPen.PAPER_INK) ink else f.color
                        Sample(styled(base).copy(size = f.mm * 200f / 25.4f), c, paper, Modifier.size(96.dp, 38.dp))
                        Text(name, color = TextPrimary, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium, maxLines = 2)
                    }
                    IconBtn("close", tr("Hapus dari favorit"), { onRemove(f) }, size = 40.dp, iconSize = 18.dp, tint = TextSecondary)
                }
            }
            if (canSave) AppButton(tr("Simpan pena ini"), onSave, Modifier.fillMaxWidth(), ButtonKind.SOFT, "star", height = 44.dp)
        }
    }
}

// ================================================================ kuas lukis

/** Kuas untuk menggambar: kartu dengan contoh goresannya, setelan dasar, dan setelan lengkap yang bisa dibuka. */
@Composable
internal fun BrushPanel(
    current: BrushSettings, presets: List<BrushSettings>, tips: List<String>, color: Int, paper: Int,
    onChange: (BrushSettings) -> Unit, onPick: (BrushSettings) -> Unit, onSavePreset: (BrushSettings) -> Unit, onDeletePreset: (BrushSettings) -> Unit, onImportTip: () -> Unit,
) {
    var advanced by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    fun percent(v: Float) = "${(v * 100).roundToInt()}%"
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        if (presets.size > 1) CardGrid(136.dp, presets.size) { i, m -> val p = presets[i]; BrushCard(if (p.id == current.id) current else p, color, paper, p.id == current.id, m, if (p.custom) tr("Buatanmu") else null) { onPick(p) } }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            LabeledSlider(tr("Ukuran"), "${current.size.roundToInt()} px", sizeToSlider(current.size), 0f..1f) { onChange(current.copy(size = sliderToSize(it))) }
            LabeledSlider(tr("Kekuatan"), percent(current.flow), current.flow, 0.02f..1f) { onChange(current.copy(flow = it)) }
            LabeledSlider(tr("Kekerasan tepi"), percent(current.hardness), current.hardness, 0f..1f) { onChange(current.copy(hardness = it)) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppButton(if (advanced) tr("Tutup detail") else tr("Atur detail"), { advanced = !advanced }, Modifier.weight(1f), ButtonKind.OUTLINE, "adjust", height = 44.dp)
            AppButton(tr("Simpan kuas"), { saving = true }, Modifier.weight(1f), ButtonKind.SOFT, "add", height = 44.dp)
        }
        if (current.custom) AppButton(tr("Hapus kuas ini"), { onDeletePreset(current) }, Modifier.fillMaxWidth(), ButtonKind.TEXT, "delete", height = 44.dp)
        if (advanced) {
            PanelPart(tr("Tekanan pena")) {
                SettingGroup(null) {
                    ToggleRow(tr("Ukuran ikut tekanan"), current.sizePressure, { onChange(current.copy(sizePressure = it)) })
                    RowDivider()
                    ToggleRow(tr("Kepekatan ikut tekanan"), current.pressureOpacity, { onChange(current.copy(pressureOpacity = it)) })
                }
                if (current.sizePressure) Box(Modifier.padding(top = 12.dp)) { LabeledSlider(tr("Ukuran paling kecil"), percent(current.minSizeRatio), current.minSizeRatio, 0f..1f) { onChange(current.copy(minSizeRatio = it)) } }
            }
            PanelPart(tr("Bentuk ujung")) {
                LabeledSlider(tr("Jarak antar cap"), percent(current.spacing), current.spacing, 0.02f..1f) { onChange(current.copy(spacing = it)) }
                LabeledSlider(tr("Pipih ke bulat"), percent(current.aspect), current.aspect, 0.05f..1f) { onChange(current.copy(aspect = it)) }
                LabeledSlider(tr("Sudut"), "${current.angle.toInt()}°", current.angle, 0f..180f) { onChange(current.copy(angle = it)) }
                TipPicker(tips, current.tipId, { onChange(current.copy(tipId = it)) }, onImportTip)
            }
            PanelPart(tr("Tekstur")) {
                LabeledSlider(tr("Butiran kertas"), percent(current.grain), current.grain, 0f..1f) { onChange(current.copy(grain = it)) }
                if (current.grain > 0f) {
                    LabeledSlider(tr("Besar butiran"), times(current.grainScale), current.grainScale, 0.2f..4f) { onChange(current.copy(grainScale = it)) }
                    LabeledSlider(tr("Butiran ikut tekanan"), percent(current.grainPressure), current.grainPressure, 0f..1f) { onChange(current.copy(grainPressure = it)) }
                }
                LabeledSlider(tr("Serat kuas"), percent(current.dual), current.dual, 0f..1f) { onChange(current.copy(dual = it)) }
                if (current.dual > 0f) LabeledSlider(tr("Besar serat"), times(current.dualScale), current.dualScale, 0.2f..4f) { onChange(current.copy(dualScale = it)) }
                LabeledSlider(tr("Campur dengan warna kanvas"), percent(current.wet), current.wet, 0f..0.95f) { onChange(current.copy(wet = it)) }
            }
            PanelPart(tr("Acak")) {
                LabeledSlider(tr("Ukuran"), percent(current.sizeJitter), current.sizeJitter, 0f..1f) { onChange(current.copy(sizeJitter = it)) }
                LabeledSlider(tr("Kepekatan"), percent(current.opacityJitter), current.opacityJitter, 0f..1f) { onChange(current.copy(opacityJitter = it)) }
                LabeledSlider(tr("Sudut"), "${current.angleJitter.toInt()}°", current.angleJitter, 0f..180f) { onChange(current.copy(angleJitter = it)) }
                LabeledSlider(tr("Sebaran"), percent(current.scatter), current.scatter, 0f..2f) { onChange(current.copy(scatter = it)) }
            }
        }
    }
    if (saving) NameSheet(tr("Simpan kuas"), current.name, tr("Simpan"), { saving = false }, tr("Nama kuas")) { name ->
        saving = false
        onSavePreset(current.copy(id = "custom_" + UUID.randomUUID().toString().take(8), name = name, custom = true))
    }
}

private fun times(v: Float) = String.format(I18n.locale, "%.1f×", v)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TipPicker(tips: List<String>, current: String?, onPick: (String?) -> Unit, onImport: () -> Unit) {
    Text(tr("Gambar ujung kuas"), color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Choice(tr("Bulat"), current == null, { onPick(null) }, leading = { Box(Modifier.size(14.dp).background(TextPrimary, CircleShape)) })
        tips.forEachIndexed { i, t -> Choice(tr("Ujung %1\$s", i + 1), current == t, { onPick(t) }) }
        AppButton(tr("Dari gambar…"), onImport, kind = ButtonKind.OUTLINE, icon = "image_add")
    }
}
