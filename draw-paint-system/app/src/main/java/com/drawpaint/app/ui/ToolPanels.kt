package com.drawpaint.app.ui

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.I18n
import com.drawpaint.app.data.TimelapseEncoder
import com.drawpaint.app.data.TimelapseRatio
import com.drawpaint.app.data.VersionInfo
import com.drawpaint.app.engine.FilterType
import com.drawpaint.app.engine.LiquifyMode
import com.drawpaint.app.engine.SelectMode
import com.drawpaint.app.engine.SelectShape
import com.drawpaint.app.engine.ShapeKind
import com.drawpaint.app.engine.StabilizerMode
import com.drawpaint.app.engine.SymmetryMode
import com.drawpaint.app.engine.VectorOpKind
import com.drawpaint.app.tr
import java.text.SimpleDateFormat
import java.util.Date
import kotlin.math.roundToInt
import com.drawpaint.app.engine.ShapeSpec

private fun pct(v: Float) = "${(v * 100).roundToInt()}%"

/** Jarak antarbagian di semua panel alat. */
@Composable
private fun Parts(content: @Composable () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(20.dp)) { content() }

/** Batal dan Terapkan di bawah panel yang mengubah gambar sementara. */
@Composable
private fun ApplyRow(onCancel: () -> Unit, onApply: () -> Unit) = Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    AppButton(tr("Batal"), onCancel, Modifier.weight(1f), ButtonKind.OUTLINE)
    AppButton(tr("Terapkan"), onApply, Modifier.weight(1f))
}

// ================================================================ parameter filter / adjustment

internal fun filterName(t: FilterType): String = when (t) {
    FilterType.HSL -> tr("Rona dan saturasi")
    FilterType.BRIGHTNESS_CONTRAST -> tr("Terang dan kontras")
    FilterType.BLUR -> tr("Buram")
    FilterType.LEVELS -> tr("Level hitam putih")
    FilterType.SHARPEN -> tr("Pertajam")
    FilterType.NOISE -> tr("Butiran")
    FilterType.COLOR_BALANCE -> tr("Keseimbangan warna")
    FilterType.CURVES -> tr("Kurva")
}

/** Slider parameter untuk [type]. [p] = 4 nilai. */
@Composable
internal fun FilterControls(type: FilterType, p: FloatArray, onChange: (FloatArray) -> Unit) {
    fun set(i: Int, v: Float) = onChange(p.copyOf().also { it[i] = v })
    when (type) {
        FilterType.HSL -> {
            LabeledSlider(tr("Rona"), "${(p[0] * 360).roundToInt()}°", p[0], -0.5f..0.5f) { set(0, it) }
            LabeledSlider(tr("Saturasi"), pct(p[1]), p[1], -1f..1f) { set(1, it) }
            LabeledSlider(tr("Kecerahan"), pct(p[2]), p[2], -1f..1f) { set(2, it) }
        }
        FilterType.BRIGHTNESS_CONTRAST -> {
            LabeledSlider(tr("Kecerahan"), pct(p[0]), p[0], -0.5f..0.5f) { set(0, it) }
            LabeledSlider(tr("Kontras"), pct(p[1]), p[1], -0.9f..1.5f) { set(1, it) }
        }
        FilterType.BLUR -> LabeledSlider(tr("Radius"), "${p[0].roundToInt()} px", p[0], 0f..60f) { set(0, it) }
        FilterType.LEVELS -> {
            LabeledSlider(tr("Hitam"), pct(p[0]), p[0], 0f..0.9f) { set(0, it) }
            LabeledSlider(tr("Putih"), pct(p[1]), p[1], 0.1f..1f) { set(1, it) }
            LabeledSlider("Gamma", String.format(I18n.locale, "%.2f", p[2]), p[2], 0.2f..3f) { set(2, it) }
        }
        FilterType.SHARPEN -> LabeledSlider(tr("Kekuatan"), pct(p[0]), p[0], 0f..2f) { set(0, it) }
        FilterType.NOISE -> {
            LabeledSlider(tr("Jumlah"), pct(p[0]), p[0], 0f..0.6f) { set(0, it) }
            LabeledSlider(tr("Variasi"), String.format(I18n.locale, "%.1f", p[1]), p[1], 0f..10f) { set(1, it) }
        }
        FilterType.COLOR_BALANCE -> {
            LabeledSlider(tr("Sian ke merah"), pct(p[0]), p[0], -1f..1f) { set(0, it) }
            LabeledSlider(tr("Magenta ke hijau"), pct(p[1]), p[1], -1f..1f) { set(1, it) }
            LabeledSlider(tr("Kuning ke biru"), pct(p[2]), p[2], -1f..1f) { set(2, it) }
        }
        FilterType.CURVES -> {
            LabeledSlider(tr("Bayangan"), pct(p[0]), p[0], -0.5f..0.5f) { set(0, it) }
            LabeledSlider(tr("Nada tengah"), pct(p[1]), p[1], -0.5f..0.5f) { set(1, it) }
            LabeledSlider(tr("Terang"), pct(p[2]), p[2], -0.5f..0.5f) { set(2, it) }
        }
    }
}

fun filterDefaults(type: FilterType): FloatArray = when (type) {
    FilterType.LEVELS -> floatArrayOf(0f, 1f, 1f, 0f)
    FilterType.BLUR -> floatArrayOf(8f, 0f, 0f, 0f)
    FilterType.SHARPEN -> floatArrayOf(0.6f, 0f, 0f, 0f)
    FilterType.NOISE -> floatArrayOf(0.15f, 1f, 0f, 0f)
    else -> floatArrayOf(0f, 0f, 0f, 0f)
}

/** Filter layer dengan pratinjau langsung di kanvas. */
@Composable
internal fun FilterPanel(onUpdate: (FilterType, FloatArray) -> Unit, onApply: () -> Unit, onCancel: () -> Unit) {
    var type by remember { mutableStateOf(FilterType.HSL) }
    var p by remember { mutableStateOf(filterDefaults(FilterType.HSL)) }
    Parts {
        CardGrid(136.dp, FilterType.entries.size) { i, m ->
            val t = FilterType.entries[i]
            Choice(filterName(t), t == type, { type = t; p = filterDefaults(t); onUpdate(t, p) }, m)
        }
        Column { FilterControls(type, p) { p = it; onUpdate(type, it) } }
        PanelNote(tr("Berlaku untuk layer aktif, atau hanya area yang terpilih."))
        ApplyRow(onCancel, onApply)
    }
}

// ================================================================ opsi alat

data class ToolOptions(
    val selectShape: SelectShape = SelectShape.RECT,
    val selectMode: SelectMode = SelectMode.NEW,
    val feather: Float = 0f,
    val wandTolerance: Int = 32,
    val wandContiguous: Boolean = true,
    val fillTolerance: Int = 24,
    val fillGap: Int = 0,
    val fillExpand: Int = 2,
    val sampleAll: Boolean = true,
    val radial: Boolean = false,
    val shape: ShapeKind = ShapeKind.LINE,
    val liquifyMode: LiquifyMode = LiquifyMode.PUSH,
    val liquifySize: Float = 120f,
    val liquifyStrength: Float = 0.6f,
    val vectorOp: VectorOpKind = VectorOpKind.DELETE,
    val vectorScale: Float = 1.5f,
)

interface SelectionActions {
    fun selectAll()
    fun deselect()
    fun invert()
    fun layerContent()
    /** Null di buku catatan: ukuran halamannya ditentukan kertasnya. */
    val crop: (() -> Unit)?
    fun clearInside()
    fun fillInside()
    /** Warnai goresan vektor di dalam seleksi dengan warna aktif (null = layer aktif bukan vektor). */
    val recolorStrokes: (() -> Unit)? get() = null
}

/** [simple] = catatan: cukup laso dan kotak, istilah lukis tidak ditampilkan. */
@Composable
internal fun SelectPanel(o: ToolOptions, onChange: (ToolOptions) -> Unit, actions: SelectionActions, simple: Boolean = false) = Parts {
    if (simple) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (s in listOf(SelectShape.LASSO, SelectShape.RECT)) Choice(s.label, o.selectShape == s, { onChange(o.copy(selectShape = s)) }, Modifier.weight(1f))
        }
        AppButton(tr("Pilih semua di halaman ini"), { actions.selectAll() }, Modifier.fillMaxWidth(), ButtonKind.OUTLINE, "select_many")
        PanelNote(tr("Lingkari tulisan untuk memilihnya, atau ketuk satu gambar atau bentuk."))
        return@Parts
    }
    CardGrid(136.dp, SelectShape.entries.size) { i, m -> val s = SelectShape.entries[i]; Choice(s.label, o.selectShape == s, { onChange(o.copy(selectShape = s)) }, m) }
    PanelPart(tr("Seleksi berikutnya")) { Segmented(SelectMode.entries.map { it to it.label }, o.selectMode, { onChange(o.copy(selectMode = it)) }, Modifier.fillMaxWidth()) }
    when (o.selectShape) {
        SelectShape.WAND -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            LabeledSlider(tr("Toleransi warna"), "${o.wandTolerance}", o.wandTolerance.toFloat(), 0f..255f) { onChange(o.copy(wandTolerance = it.roundToInt())) }
            SettingGroup(null) {
                ToggleRow(tr("Hanya yang bersambung"), o.wandContiguous, { onChange(o.copy(wandContiguous = it)) })
                RowDivider()
                ToggleRow(tr("Lihat semua layer"), o.sampleAll, { onChange(o.copy(sampleAll = it)) })
            }
        }
        SelectShape.BRUSH -> PanelNote(tr("Sapukan untuk memilih. Lebarnya mengikuti ukuran kuas."))
        else -> LabeledSlider(tr("Tepi lembut"), "${o.feather.roundToInt()} px", o.feather, 0f..80f) { onChange(o.copy(feather = it)) }
    }
    SettingGroup(null) {
        LinkRow(tr("Pilih semua"), { actions.selectAll() }, icon = "select_many", trailing = null)
        RowDivider()
        LinkRow(tr("Balik seleksi"), { actions.invert() }, icon = "swap", trailing = null)
        RowDivider()
        LinkRow(tr("Pilih isi layer"), { actions.layerContent() }, icon = "layers", trailing = null)
        actions.recolorStrokes?.let { RowDivider(); LinkRow(tr("Warnai goresan yang terpilih"), it, icon = "palette", trailing = null) }
        actions.crop?.let { RowDivider(); LinkRow(tr("Potong kanvas ke seleksi"), it, icon = "crop", trailing = null) }
    }
}

@Composable
internal fun FillPanel(o: ToolOptions, onChange: (ToolOptions) -> Unit) = Parts {
    Column {
        LabeledSlider(tr("Toleransi warna"), "${o.fillTolerance}", o.fillTolerance.toFloat(), 0f..255f) { onChange(o.copy(fillTolerance = it.roundToInt())) }
        LabeledSlider(tr("Tutup celah garis"), "${o.fillGap} px", o.fillGap.toFloat(), 0f..20f) { onChange(o.copy(fillGap = it.roundToInt())) }
        LabeledSlider(tr("Lebihkan ke bawah garis"), "${o.fillExpand} px", o.fillExpand.toFloat(), 0f..8f) { onChange(o.copy(fillExpand = it.roundToInt())) }
    }
    SettingGroup(null) { ToggleRow(tr("Ikuti garis di semua layer"), o.sampleAll, { onChange(o.copy(sampleAll = it)) }, tr("Warnanya bisa ditaruh di layer lain, di bawah gambar garis.")) }
}

@Composable
internal fun GradientPanel(o: ToolOptions, onChange: (ToolOptions) -> Unit) = Parts {
    Segmented(listOf(false to tr("Lurus"), true to tr("Melingkar")), o.radial, { onChange(o.copy(radial = it)) }, Modifier.fillMaxWidth())
    PanelNote(tr("Seret dari titik yang berwarna penuh ke titik yang tembus pandang."))
}

@Composable
internal fun ShapePanel(o: ToolOptions, onChange: (ToolOptions) -> Unit) = Parts {
    ShapeGrid(o.shape, { onChange(o.copy(shape = it)) }, allow = { it.single })
    PanelNote(tr("Garis dan panah melekat ke sudut kelipatan 15°."))
}

/** Bentuk di buku catatan: jenis, garis, dan isinya, semuanya bisa diubah lagi setelah digambar. */
@Composable
internal fun NoteShapePanel(spec: ShapeSpec, inks: List<Int>, act: ShapeStyling) = Parts {
    ShapeGrid(spec.kind, act.kind)
    LineControls(spec, act.change)
    if (spec.kind.closed) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(tr("Isi"))
        FillChoices(spec.fill, inks, act.fill, act.moreFill)
    }
    PanelNote(tr("Ujung garis menempel ke tepi bentuk lain dan ikut saat bentuk itu dipindah."))
}

@Composable
internal fun LiquifyPanel(o: ToolOptions, onChange: (ToolOptions) -> Unit, active: Boolean, onApply: () -> Unit, onCancel: () -> Unit) = Parts {
    CardGrid(136.dp, LiquifyMode.entries.size) { i, m -> val k = LiquifyMode.entries[i]; Choice(k.label, o.liquifyMode == k, { onChange(o.copy(liquifyMode = k)) }, m) }
    Column {
        LabeledSlider(tr("Ukuran"), "${o.liquifySize.roundToInt()} px", o.liquifySize, 10f..600f) { onChange(o.copy(liquifySize = it)) }
        LabeledSlider(tr("Kekuatan"), pct(o.liquifyStrength), o.liquifyStrength, 0.05f..1f) { onChange(o.copy(liquifyStrength = it)) }
    }
    if (active) ApplyRow(onCancel, onApply)
}

@Composable
internal fun VectorPanel(o: ToolOptions, onChange: (ToolOptions) -> Unit) = Parts {
    Segmented(listOf(VectorOpKind.DELETE to tr("Hapus"), VectorOpKind.RECOLOR to tr("Warnai"), VectorOpKind.RESIZE to tr("Tebal")), o.vectorOp, { onChange(o.copy(vectorOp = it)) }, Modifier.fillMaxWidth())
    if (o.vectorOp == VectorOpKind.RESIZE) LabeledSlider(tr("Kali tebal"), String.format(I18n.locale, "%.2f×", o.vectorScale), o.vectorScale, 0.25f..3f) { onChange(o.copy(vectorScale = it)) }
    PanelNote(tr("Ketuk satu goresan di layer garis."))
}

// ================================================================ bantu gambar

data class GuideOptions(
    val symmetry: SymmetryMode = SymmetryMode.OFF,
    val segments: Int = 6,
    val pattern: Boolean = false,
    val perspective: Int = 0,
    val editPoints: Boolean = false,
    val grayscale: Boolean = false,
    val proof: Boolean = false,
    val stabilizer: StabilizerMode = StabilizerMode.OFF,
    val stabilizerStrength: Float = 0.5f,
    val postCorrection: Float = 0f,
    val quickShape: Boolean = true,
)

@Composable
internal fun GuidesPanel(o: GuideOptions, onChange: (GuideOptions) -> Unit, onFlipView: () -> Unit, onFit: () -> Unit, onActual: () -> Unit) = Parts {
    PanelPart(tr("Penstabil garis")) {
        Segmented(StabilizerMode.entries.map { it to it.label }, o.stabilizer, { onChange(o.copy(stabilizer = it)) }, Modifier.fillMaxWidth())
        Column(Modifier.padding(top = 12.dp)) {
            if (o.stabilizer != StabilizerMode.OFF) LabeledSlider(tr("Kekuatan"), pct(o.stabilizerStrength), o.stabilizerStrength, 0f..1f) { onChange(o.copy(stabilizerStrength = it)) }
            LabeledSlider(tr("Rapikan setelah pena diangkat"), pct(o.postCorrection), o.postCorrection, 0f..1f) { onChange(o.copy(postCorrection = it)) }
        }
    }
    SettingGroup(null) { ToggleRow(tr("Bentuk rapi"), o.quickShape, { onChange(o.copy(quickShape = it)) }, tr("Tahan pena di akhir goresan untuk meluruskan garis atau merapikan bentuk.")) }
    PanelPart(tr("Simetri")) {
        CardGrid(136.dp, SymmetryMode.entries.size) { i, m -> val k = SymmetryMode.entries[i]; Choice(k.label, o.symmetry == k, { onChange(o.copy(symmetry = k)) }, m) }
        if (o.symmetry == SymmetryMode.RADIAL || o.symmetry == SymmetryMode.MANDALA) Box(Modifier.padding(top = 12.dp)) {
            LabeledSlider(tr("Jumlah bagian"), "${o.segments}", o.segments.toFloat(), 2f..24f) { onChange(o.copy(segments = it.roundToInt())) }
        }
    }
    PanelPart(tr("Penggaris perspektif")) {
        Segmented(listOf(0 to tr("Mati"), 1 to tr("1 titik"), 2 to tr("2 titik"), 3 to tr("3 titik")), o.perspective, { onChange(o.copy(perspective = it)) }, Modifier.fillMaxWidth())
    }
    SettingGroup(null) {
        if (o.symmetry != SymmetryMode.OFF || o.perspective > 0) {
            ToggleRow(tr("Geser titik pusatnya"), o.editPoints, { onChange(o.copy(editPoints = it)) })
            RowDivider()
        }
        ToggleRow(tr("Pola berulang"), o.pattern, { onChange(o.copy(pattern = it)) }, tr("Yang keluar dari tepi muncul di sisi seberangnya, untuk motif kain atau ubin."))
        RowDivider()
        ToggleRow(tr("Lihat hitam putih"), o.grayscale, { onChange(o.copy(grayscale = it)) }, tr("Hanya tampilan, untuk memeriksa gelap terang."))
        RowDivider()
        ToggleRow(tr("Perkiraan warna cetak"), o.proof, { onChange(o.copy(proof = it)) }, tr("Hanya tampilan. Warna cetak sebenarnya bergantung pada printernya."))
    }
    PanelPart(tr("Tampilan")) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppButton(tr("Cerminkan"), onFlipView, Modifier.weight(1.2f), ButtonKind.OUTLINE, "flip", height = 44.dp)
            AppButton(tr("Pas"), onFit, Modifier.weight(1f), ButtonKind.OUTLINE, "fit", height = 44.dp)
            AppButton("100%", onActual, Modifier.weight(1f), ButtonKind.OUTLINE, height = 44.dp)
        }
    }
}

// ================================================================ bilah transform

// ================================================================ dialog

private val DIGITS = KeyboardOptions(keyboardType = KeyboardType.Number)

/** CV-06: ubah ukuran kanvas, dengan atau tanpa menskalakan isinya. */
@Composable
internal fun CanvasSizeSheet(width: Int, height: Int, onDismiss: () -> Unit, onApply: (Int, Int, Boolean) -> Unit) {
    var w by remember { mutableStateOf(width.toString()) }
    var h by remember { mutableStateOf(height.toString()) }
    var scale by remember { mutableStateOf(true) }
    var keep by remember { mutableStateOf(true) }
    val ratio = width.toFloat() / height
    val wi = w.toIntOrNull() ?: 0; val hi = h.toIntOrNull() ?: 0
    AppSheet(tr("Ukuran kanvas"), onDismiss, width = 460.dp, note = tr("Dari 16 sampai 4096 px. Langkah Urungkan sebelumnya hilang."), footer = {
        AppButton(tr("Batal"), onDismiss, kind = ButtonKind.TEXT)
        AppButton(tr("Terapkan"), { onApply(wi, hi, scale) }, enabled = wi in 16..4096 && hi in 16..4096 && (wi != width || hi != height))
    }) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            AppField(w, { v -> w = v.filter(Char::isDigit); if (keep) w.toIntOrNull()?.let { h = (it / ratio).roundToInt().toString() } }, tr("Lebar (px)"), Modifier.weight(1f), max = 5, keyboard = DIGITS)
            AppField(h, { v -> h = v.filter(Char::isDigit); if (keep) h.toIntOrNull()?.let { w = (it * ratio).roundToInt().toString() } }, tr("Tinggi (px)"), Modifier.weight(1f), max = 5, keyboard = DIGITS)
        }
        SettingGroup(null) {
            ToggleRow(tr("Jaga perbandingan sisi"), keep, { keep = it })
            RowDivider()
            ToggleRow(tr("Ubah juga ukuran isinya"), scale, { scale = it }, tr("Dimatikan = tepinya ditambah atau dipotong."))
        }
    }
}

/** UX-05: ekspor timelapse. */
@Composable
internal fun TimelapseSheet(frames: Int, shape: TimelapseRatio, onDismiss: () -> Unit, onExport: (TimelapseRatio, Int) -> Unit, onClear: () -> Unit) {
    var ratio by remember { mutableStateOf(shape) }
    var seconds by remember { mutableIntStateOf(30) }
    var clearing by remember { mutableStateOf(false) }
    AppSheet(tr("Video proses menggambar"), onDismiss, width = 460.dp, note = if (frames > 0) tr("%1\$s gambar terekam.", frames) else tr("Belum ada yang terekam."), footer = {
        AppButton(tr("Hapus rekaman"), { clearing = true }, kind = ButtonKind.TEXT, enabled = frames > 0)
        Box(Modifier.weight(1f))
        AppButton(tr("Buat video"), { onExport(ratio, seconds) }, enabled = frames > 0)
    }) {
        FieldRowless(tr("Bentuk video")) { Segmented(TimelapseRatio.entries.map { it to it.label }, ratio, { ratio = it }, Modifier.fillMaxWidth()) }
        FieldRowless(tr("Lama")) { Segmented(listOf(15 to tr("15 dtk"), 30 to tr("30 dtk"), 60 to tr("60 dtk"), 0 to tr("Penuh")), seconds, { seconds = it }, Modifier.fillMaxWidth()) }
        // Ditambah gambar yang sekarang sebagai penutupnya.
        if (frames > 0) Text(tr("Videonya %1\$s detik.", TimelapseEncoder.length(frames + 1, seconds)), color = TextSecondary, fontSize = 13.sp)
    }
    if (clearing) ConfirmSheet(tr("Hapus rekaman ini?"), tr("Video proses menggambar tidak bisa dibuat lagi dari rekaman lama. Gambar dan catatanmu tidak berubah."), tr("Hapus"), { clearing = false }) { clearing = false; onClear() }
}

@Composable
private fun FieldRowless(title: String, content: @Composable () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(title, color = TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    content()
}

/** FL-07: riwayat versi halaman buku ([inBook]) atau sketsa. */
@Composable
internal fun VersionsSheet(
    versions: List<VersionInfo>, inBook: Boolean, loadThumb: (VersionInfo) -> Bitmap?, onDismiss: () -> Unit, onCreate: () -> Unit,
    onRestore: (VersionInfo) -> Unit, onCopy: (VersionInfo) -> Unit, onDelete: (VersionInfo) -> Unit,
) = AppSheet(tr("Riwayat versi"), onDismiss, width = 520.dp,
    note = if (inBook) tr("Isi lama disimpan di sini sekali sehari, sebelum halaman ini diubah.") else tr("Versi disimpan sendiri saat dibuka, kalau isinya berubah."),
    footer = { AppButton(tr("Simpan versi sekarang"), onCreate, Modifier.weight(1f), ButtonKind.SOFT, "add") },
) {
    var shown by remember { mutableStateOf<String?>(null) }
    if (versions.isEmpty()) Text(tr("Belum ada versi."), color = TextSecondary, fontSize = 14.sp, modifier = Modifier.padding(vertical = 12.dp))
    else SettingGroup(null) {
        versions.forEachIndexed { i, v ->
            if (i > 0) RowDivider()
            var menu by remember(v.id) { mutableStateOf(false) }
            val picture = remember(v.id) { loadThumb(v)?.asImageBitmap() }
            Row(Modifier.fillMaxWidth().clickable(enabled = picture != null, onClickLabel = tr("Lihat isinya")) { shown = v.id.takeIf { it != shown } }.heightIn(min = 72.dp).padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(52.dp).clip(Radii.small).background(ChromeRaised).border(1.dp, ChromeBorder, Radii.small)) {
                    picture?.let { FinePicture(it, null, Modifier.fillMaxSize()) }
                }
                Column(Modifier.weight(1f)) {
                    Text(if (v.auto) tr("Otomatis") else v.label.ifBlank { tr("Versi tersimpan") }, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(SimpleDateFormat("d MMM yyyy ${I18n.clock}", I18n.locale).format(Date(v.at)), color = TextSecondary, fontSize = 12.sp)
                }
                AppButton(tr("Pulihkan"), { onRestore(v) }, kind = ButtonKind.TEXT, height = 40.dp)
                Box {
                    IconBtn("dots", tr("Menu versi"), { menu = true }, size = 44.dp, iconSize = 20.dp, tint = TextSecondary)
                    IconMenu(menu, listOf(
                        ShelfOption("copy", if (inBook) tr("Buka di halaman baru") else tr("Simpan sebagai sketsa baru")) { onCopy(v) },
                        ShelfOption("delete", tr("Hapus versi ini"), danger = true) { onDelete(v) },
                    )) { menu = false }
                }
            }
            AnimatedVisibility(shown == v.id && picture != null, enter = fadeIn(soft(Motion.PANEL)) + expandVertically(soft(Motion.PANEL)), exit = fadeOut(soft(Motion.PRESS)) + shrinkVertically(soft(Motion.PANEL))) {
                Box(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 16.dp), Alignment.Center) {
                    picture?.let { FinePicture(it, tr("Isi versi ini"), Modifier.heightIn(max = 320.dp).aspectRatio(it.width.toFloat() / it.height).clip(Radii.small).border(1.dp, ChromeBorder, Radii.small)) }
                }
            }
        }
    }
}
