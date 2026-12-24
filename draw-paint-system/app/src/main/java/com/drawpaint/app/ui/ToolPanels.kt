package com.drawpaint.app.ui

import com.drawpaint.app.tr
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private fun pct(v: Float) = "${(v * 100).roundToInt()}%"

// ================================================================ parameter filter / adjustment

/** Slider parameter untuk [type]. [p] = 4 nilai. */
@Composable
fun FilterControls(type: FilterType, p: FloatArray, onChange: (FloatArray) -> Unit) {
    fun set(i: Int, v: Float) = onChange(p.copyOf().also { it[i] = v })
    when (type) {
        FilterType.HSL -> {
            LabeledSlider("Hue", "${(p[0] * 360).roundToInt()}°", p[0], -0.5f..0.5f) { set(0, it) }
            LabeledSlider(tr("Saturasi"), pct(p[1]), p[1], -1f..1f) { set(1, it) }
            LabeledSlider(tr("Kecerahan"), pct(p[2]), p[2], -1f..1f) { set(2, it) }
        }
        FilterType.BRIGHTNESS_CONTRAST -> {
            LabeledSlider(tr("Kecerahan"), pct(p[0]), p[0], -0.5f..0.5f) { set(0, it) }
            LabeledSlider(tr("Kontras"), pct(p[1]), p[1], -0.9f..1.5f) { set(1, it) }
        }
        FilterType.BLUR -> LabeledSlider("Radius", "${p[0].roundToInt()} px", p[0], 0f..60f) { set(0, it) }
        FilterType.LEVELS -> {
            LabeledSlider(tr("Hitam"), pct(p[0]), p[0], 0f..0.9f) { set(0, it) }
            LabeledSlider(tr("Putih"), pct(p[1]), p[1], 0.1f..1f) { set(1, it) }
            LabeledSlider("Gamma", String.format(Locale.US, "%.2f", p[2]), p[2], 0.2f..3f) { set(2, it) }
        }
        FilterType.SHARPEN -> LabeledSlider(tr("Kekuatan"), pct(p[0]), p[0], 0f..2f) { set(0, it) }
        FilterType.NOISE -> {
            LabeledSlider(tr("Jumlah"), pct(p[0]), p[0], 0f..0.6f) { set(0, it) }
            LabeledSlider(tr("Variasi"), String.format(Locale.US, "%.1f", p[1]), p[1], 0f..10f) { set(1, it) }
        }
        FilterType.COLOR_BALANCE -> {
            LabeledSlider(tr("Cyan - Merah"), pct(p[0]), p[0], -1f..1f) { set(0, it) }
            LabeledSlider(tr("Magenta - Hijau"), pct(p[1]), p[1], -1f..1f) { set(1, it) }
            LabeledSlider(tr("Kuning - Biru"), pct(p[2]), p[2], -1f..1f) { set(2, it) }
        }
        FilterType.CURVES -> {
            LabeledSlider(tr("Bayangan"), pct(p[0]), p[0], -0.5f..0.5f) { set(0, it) }
            LabeledSlider(tr("Midtone"), pct(p[1]), p[1], -0.5f..0.5f) { set(1, it) }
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

/** Filter layer dengan pratinjau langsung. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FilterPanel(onUpdate: (FilterType, FloatArray) -> Unit, onApply: () -> Unit, onCancel: () -> Unit) {
    var type by remember { mutableStateOf(FilterType.HSL) }
    var p by remember { mutableStateOf(filterDefaults(FilterType.HSL)) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SectionTitle(tr("Filter layer"))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterType.entries.forEach { t ->
                ToolButton(t.label, selected = t == type) {
                    type = t; p = filterDefaults(t); onUpdate(t, p)
                }
            }
        }
        FilterControls(type, p) { p = it; onUpdate(type, it) }
        Text(tr("Bila ada seleksi, filter hanya berlaku di area seleksi."), color = TextSecondary, fontSize = 11.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ToolButton(tr("Batal"), Modifier.weight(1f), onClick = onCancel)
            ToolButton(tr("Terapkan"), Modifier.weight(1f), selected = true, onClick = onApply)
        }
    }
}

// ================================================================ opsi alat

class ToolOptions(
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
) {
    fun copy(
        selectShape: SelectShape = this.selectShape, selectMode: SelectMode = this.selectMode, feather: Float = this.feather,
        wandTolerance: Int = this.wandTolerance, wandContiguous: Boolean = this.wandContiguous, fillTolerance: Int = this.fillTolerance,
        fillGap: Int = this.fillGap, fillExpand: Int = this.fillExpand, sampleAll: Boolean = this.sampleAll, radial: Boolean = this.radial,
        shape: ShapeKind = this.shape, liquifyMode: LiquifyMode = this.liquifyMode, liquifySize: Float = this.liquifySize,
        liquifyStrength: Float = this.liquifyStrength, vectorOp: VectorOpKind = this.vectorOp, vectorScale: Float = this.vectorScale,
    ) = ToolOptions(selectShape, selectMode, feather, wandTolerance, wandContiguous, fillTolerance, fillGap, fillExpand, sampleAll,
        radial, shape, liquifyMode, liquifySize, liquifyStrength, vectorOp, vectorScale)
}

interface SelectionActions {
    fun selectAll()
    fun deselect()
    fun invert()
    fun layerContent()
    fun crop()
    fun clearInside()
    fun fillInside()
    /** Warnai goresan vektor di dalam seleksi dengan warna aktif (null = layer aktif bukan vektor). */
    val recolorStrokes: (() -> Unit)? get() = null
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SelectPanel(o: ToolOptions, onChange: (ToolOptions) -> Unit, actions: SelectionActions, simple: Boolean = false) {
    // Catatan cukup laso dan kotak; istilah lukis dilipat.
    var all by remember { mutableStateOf(!simple || o.selectShape !in listOf(SelectShape.LASSO, SelectShape.RECT) || o.selectMode != SelectMode.NEW) }
    if (!all) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionTitle(tr("Seleksi"))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (s in listOf(SelectShape.LASSO, SelectShape.RECT)) ToolButton(s.label, Modifier.weight(1f), selected = o.selectShape == s) { onChange(o.copy(selectShape = s)) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ToolButton(tr("Pilih semua"), Modifier.weight(1f)) { actions.selectAll() }
                ToolButton(tr("Batalkan seleksi"), Modifier.weight(1f)) { actions.deselect() }
            }
            TextButton(onClick = { all = true }) { Text(tr("Setelan lanjutan")) }
        }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SectionTitle(tr("Seleksi"))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SelectShape.entries.forEach { s -> ToolButton(s.label, selected = o.selectShape == s) { onChange(o.copy(selectShape = s)) } }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SelectMode.entries.forEach { m -> ToolButton(m.label, selected = o.selectMode == m) { onChange(o.copy(selectMode = m)) } }
        }
        if (o.selectShape != SelectShape.WAND && o.selectShape != SelectShape.BRUSH) {
            LabeledSlider(tr("Feather (tepi lembut)"), "${o.feather.roundToInt()} px", o.feather, 0f..80f) { onChange(o.copy(feather = it)) }
        }
        if (o.selectShape == SelectShape.WAND) {
            LabeledSlider(tr("Toleransi"), "${o.wandTolerance}", o.wandTolerance.toFloat(), 0f..255f) { onChange(o.copy(wandTolerance = it.roundToInt())) }
            SwitchRow(tr("Hanya area tersambung"), o.wandContiguous) { onChange(o.copy(wandContiguous = it)) }
            SwitchRow(tr("Ambil dari semua layer"), o.sampleAll) { onChange(o.copy(sampleAll = it)) }
        }
        if (o.selectShape == SelectShape.BRUSH) Text(tr("Kuas seleksi memakai ukuran brush. Mode Kurangi menghapus seleksi."), color = TextSecondary, fontSize = 11.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ToolButton(tr("Pilih semua")) { actions.selectAll() }
            ToolButton(tr("Batalkan seleksi")) { actions.deselect() }
            ToolButton(tr("Balik")) { actions.invert() }
            ToolButton(tr("Dari isi layer")) { actions.layerContent() }
            ToolButton(tr("Isi warna")) { actions.fillInside() }
            ToolButton(tr("Hapus isi")) { actions.clearInside() }
            actions.recolorStrokes?.let { ToolButton(tr("🎨 Warnai goresan"), onClick = it) }
            ToolButton(tr("Potong canvas")) { actions.crop() }
        }
    }
}

@Composable
fun FillPanel(o: ToolOptions, onChange: (ToolOptions) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SectionTitle(tr("Isi warna"))
        LabeledSlider(tr("Toleransi"), "${o.fillTolerance}", o.fillTolerance.toFloat(), 0f..255f) { onChange(o.copy(fillTolerance = it.roundToInt())) }
        LabeledSlider(tr("Tutup celah garis"), "${o.fillGap} px", o.fillGap.toFloat(), 0f..20f) { onChange(o.copy(fillGap = it.roundToInt())) }
        LabeledSlider(tr("Perluas ke bawah garis"), "${o.fillExpand} px", o.fillExpand.toFloat(), 0f..8f) { onChange(o.copy(fillExpand = it.roundToInt())) }
        SwitchRow(tr("Referensi semua layer"), o.sampleAll) { onChange(o.copy(sampleAll = it)) }
        Text(tr("Ketuk area untuk mengisi. Dengan referensi semua layer, isi warna bisa di layer terpisah di bawah lineart."), color = TextSecondary, fontSize = 11.sp)
    }
}

@Composable
fun GradientPanel(o: ToolOptions, onChange: (ToolOptions) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionTitle(tr("Gradien"))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ToolButton(tr("Linier"), Modifier.weight(1f), selected = !o.radial) { onChange(o.copy(radial = false)) }
            ToolButton("Radial", Modifier.weight(1f), selected = o.radial) { onChange(o.copy(radial = true)) }
        }
        Text(tr("Seret dari titik warna penuh ke titik transparan. Memakai warna aktif."), color = TextSecondary, fontSize = 11.sp)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ShapePanel(o: ToolOptions, onChange: (ToolOptions) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionTitle(tr("Bentuk"))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ShapeKind.entries.forEach { k -> ToolButton(k.label, selected = o.shape == k) { onChange(o.copy(shape = k)) } }
        }
        Text(tr("Seret untuk menggambar dengan pen aktif. Garis dan panah mengunci tiap 15° bila mendekati."), color = TextSecondary, fontSize = 11.sp)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LiquifyPanel(o: ToolOptions, onChange: (ToolOptions) -> Unit, active: Boolean, onApply: () -> Unit, onCancel: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SectionTitle("Liquify")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            LiquifyMode.entries.forEach { m -> ToolButton(m.label, selected = o.liquifyMode == m) { onChange(o.copy(liquifyMode = m)) } }
        }
        LabeledSlider(tr("Ukuran"), "${o.liquifySize.roundToInt()} px", o.liquifySize, 10f..600f) { onChange(o.copy(liquifySize = it)) }
        LabeledSlider(tr("Kekuatan"), pct(o.liquifyStrength), o.liquifyStrength, 0.05f..1f) { onChange(o.copy(liquifyStrength = it)) }
        if (active) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ToolButton(tr("Batal"), Modifier.weight(1f), onClick = onCancel)
            ToolButton(tr("Terapkan"), Modifier.weight(1f), selected = true, onClick = onApply)
        }
    }
}

@Composable
fun VectorPanel(o: ToolOptions, onChange: (ToolOptions) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SectionTitle(tr("Edit goresan vektor"))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ToolButton(tr("Hapus"), Modifier.weight(1f), selected = o.vectorOp == VectorOpKind.DELETE) { onChange(o.copy(vectorOp = VectorOpKind.DELETE)) }
            ToolButton(tr("Warnai"), Modifier.weight(1f), selected = o.vectorOp == VectorOpKind.RECOLOR) { onChange(o.copy(vectorOp = VectorOpKind.RECOLOR)) }
            ToolButton(tr("Ubah tebal"), Modifier.weight(1f), selected = o.vectorOp == VectorOpKind.RESIZE) { onChange(o.copy(vectorOp = VectorOpKind.RESIZE)) }
        }
        if (o.vectorOp == VectorOpKind.RESIZE) {
            LabeledSlider(tr("Kali tebal"), String.format(Locale.US, "%.2fx", o.vectorScale), o.vectorScale, 0.25f..3f) { onChange(o.copy(vectorScale = it)) }
        }
        Text(tr("Ketuk goresan di layer vektor. Warnai memakai warna aktif. Penghapus di layer vektor menghapus goresan utuh."), color = TextSecondary, fontSize = 11.sp)
    }
}

// ================================================================ bantu gambar

class GuideOptions(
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
) {
    fun copy(
        symmetry: SymmetryMode = this.symmetry, segments: Int = this.segments, pattern: Boolean = this.pattern,
        perspective: Int = this.perspective, editPoints: Boolean = this.editPoints, grayscale: Boolean = this.grayscale,
        proof: Boolean = this.proof, stabilizer: StabilizerMode = this.stabilizer, stabilizerStrength: Float = this.stabilizerStrength,
        postCorrection: Float = this.postCorrection, quickShape: Boolean = this.quickShape,
    ) = GuideOptions(symmetry, segments, pattern, perspective, editPoints, grayscale, proof, stabilizer, stabilizerStrength, postCorrection, quickShape)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GuidesPanel(o: GuideOptions, onChange: (GuideOptions) -> Unit, onFlipView: () -> Unit, onFit: () -> Unit, onActual: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SectionTitle(tr("Bantu gambar"))
        SubTitle("Stabilizer")
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StabilizerMode.entries.forEach { m -> ToolButton(m.label, Modifier.weight(1f), selected = o.stabilizer == m) { onChange(o.copy(stabilizer = m)) } }
        }
        if (o.stabilizer != StabilizerMode.OFF) LabeledSlider(tr("Kekuatan"), pct(o.stabilizerStrength), o.stabilizerStrength, 0f..1f) { onChange(o.copy(stabilizerStrength = it)) }
        LabeledSlider(tr("Koreksi setelah goresan"), pct(o.postCorrection), o.postCorrection, 0f..1f) { onChange(o.copy(postCorrection = it)) }
        SwitchRow(tr("QuickShape (tahan pen di akhir goresan)"), o.quickShape) { onChange(o.copy(quickShape = it)) }
        SubTitle(tr("Simetri"))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SymmetryMode.entries.forEach { m -> ToolButton(m.label, selected = o.symmetry == m) { onChange(o.copy(symmetry = m)) } }
        }
        if (o.symmetry == SymmetryMode.RADIAL || o.symmetry == SymmetryMode.MANDALA) {
            LabeledSlider(tr("Jumlah segmen"), "${o.segments}", o.segments.toFloat(), 2f..24f) { onChange(o.copy(segments = it.roundToInt())) }
        }
        SwitchRow(tr("Pola berulang (batik, tekstil)"), o.pattern) { onChange(o.copy(pattern = it)) }
        SubTitle(tr("Penggaris perspektif"))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(0 to tr("Mati"), 1 to tr("1 titik"), 2 to tr("2 titik"), 3 to tr("3 titik")).forEach { (n, l) ->
                ToolButton(l, Modifier.weight(1f), selected = o.perspective == n) { onChange(o.copy(perspective = n)) }
            }
        }
        if (o.symmetry != SymmetryMode.OFF || o.perspective > 0) {
            SwitchRow(tr("Geser titik pusat / titik hilang"), o.editPoints) { onChange(o.copy(editPoints = it)) }
        }
        SubTitle(tr("Tampilan"))
        SwitchRow(tr("Pratinjau hitam putih"), o.grayscale) { onChange(o.copy(grayscale = it)) }
        SwitchRow(tr("Perkiraan cetak (CMYK)"), o.proof) { onChange(o.copy(proof = it)) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ToolButton(tr("Cermin tampilan"), onClick = onFlipView)
            ToolButton(tr("Pas layar"), onClick = onFit)
            ToolButton("100%", onClick = onActual)
        }
    }
}

// ================================================================ bilah transform

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TransformBar(
    distort: Boolean,
    onDistort: (Boolean) -> Unit,
    onFlipH: () -> Unit,
    onFlipV: () -> Unit,
    onRotate: () -> Unit,
    onApply: () -> Unit,
    onCancel: () -> Unit,
) {
    if (shortScreen()) {
        // HP mendatar: satu baris saja, supaya yang sedang diubah tetap terlihat.
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ToolButton(tr("Bebas"), Modifier.weight(1f), selected = !distort) { onDistort(false) }
            ToolButton(tr("Perspektif"), Modifier.weight(1.2f), selected = distort) { onDistort(true) }
            ToolButton(tr("Balik ↔"), Modifier.weight(1f), onClick = onFlipH)
            ToolButton(tr("Balik ↕"), Modifier.weight(1f), onClick = onFlipV)
            ToolButton(tr("Putar 90°"), Modifier.weight(1f), enabled = !distort, onClick = onRotate)
            ToolButton(tr("Batal"), Modifier.weight(1f), onClick = onCancel)
            ToolButton(tr("Terapkan"), Modifier.weight(1.1f), selected = true, onClick = onApply)
        }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // Di HP, bar bawah sudah memuat petunjuk geser/cubit: kartu dibuat pendek supaya halamannya tetap terlihat.
        if (distort || LocalConfiguration.current.screenWidthDp >= 600) Text(
            if (distort) tr("Seret keempat sudut untuk perspektif/distorsi.")
            else tr("Seret isi untuk geser, seret sudut untuk skala, dua jari untuk skala dan putar."),
            color = TextPrimary, fontSize = 12.sp,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
            maxItemsInEachRow = if (LocalConfiguration.current.screenWidthDp >= 480) 5 else 3) {
            ToolButton(tr("Bebas"), Modifier.weight(1f), selected = !distort) { onDistort(false) }
            ToolButton(tr("Perspektif"), Modifier.weight(1f), selected = distort) { onDistort(true) }
            ToolButton(tr("Balik ↔"), Modifier.weight(1f), onClick = onFlipH)
            ToolButton(tr("Balik ↕"), Modifier.weight(1f), onClick = onFlipV)
            ToolButton(tr("Putar 90°"), Modifier.weight(1f), enabled = !distort, onClick = onRotate)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ToolButton(tr("Batal"), Modifier.weight(1f), onClick = onCancel)
            ToolButton(tr("Terapkan"), Modifier.weight(1f), selected = true, onClick = onApply)
        }
    }
}

// ================================================================ dialog

/** CV-06: ubah ukuran canvas, dengan atau tanpa menskalakan isi. */
@Composable
fun CanvasSizeDialog(width: Int, height: Int, onDismiss: () -> Unit, onApply: (Int, Int, Boolean) -> Unit) {
    var w by remember { mutableStateOf(width.toString()) }
    var h by remember { mutableStateOf(height.toString()) }
    var scale by remember { mutableStateOf(true) }
    var keepRatio by remember { mutableStateOf(true) }
    val ratio = width.toFloat() / height
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Ukuran canvas")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(w, { v -> w = v.filter { it.isDigit() }.take(5); if (keepRatio) w.toIntOrNull()?.let { h = (it / ratio).roundToInt().toString() } },
                        Modifier.weight(1f), label = { Text(tr("Lebar")) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    OutlinedTextField(h, { v -> h = v.filter { it.isDigit() }.take(5); if (keepRatio) h.toIntOrNull()?.let { w = (it * ratio).roundToInt().toString() } },
                        Modifier.weight(1f), label = { Text(tr("Tinggi")) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                }
                SwitchRow(tr("Jaga rasio"), keepRatio) { keepRatio = it }
                SwitchRow(tr("Skalakan gambar (mati = tambah/potong tepi)"), scale) { scale = it }
                Text(tr("Riwayat undo dikosongkan setelah ukuran canvas berubah. Maksimum 4096 px."), color = TextSecondary, fontSize = 11.sp)
            }
        },
        confirmButton = {
            val wi = w.toIntOrNull(); val hi = h.toIntOrNull()
            TextButton(enabled = wi != null && hi != null && wi in 16..4096 && hi in 16..4096, onClick = { onApply(wi!!, hi!!, scale) }) { Text(tr("Terapkan")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Batal")) } },
    )
}

/** UX-05: ekspor timelapse. */
@Composable
fun TimelapseDialog(frames: Int, progress: Float?, onDismiss: () -> Unit, onExport: (TimelapseRatio, Int) -> Unit, onClear: () -> Unit) {
    var ratio by remember { mutableStateOf(TimelapseRatio.PORTRAIT) }
    var seconds by remember { mutableIntStateOf(30) }
    AlertDialog(
        onDismissRequest = { if (progress == null) onDismiss() },
        title = { Text("Timelapse") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("%1\$s frame terekam.", frames), fontSize = 13.sp)
                Text(tr("Rasio"), fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TimelapseRatio.entries.forEach { r -> ToolButton(r.label, Modifier.weight(1f), selected = ratio == r) { ratio = r } }
                }
                Text(tr("Durasi"), fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(15 to tr("15 dtk"), 30 to tr("30 dtk"), 60 to tr("60 dtk"), 0 to tr("Penuh")).forEach { (s, l) ->
                        ToolButton(l, Modifier.weight(1f), selected = seconds == s) { seconds = s }
                    }
                }
                progress?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth()) }
            }
        },
        confirmButton = {
            TextButton(enabled = frames > 0 && progress == null, onClick = { onExport(ratio, seconds) }) { Text(tr("Buat video")) }
        },
        dismissButton = {
            Row {
                TextButton(enabled = progress == null && frames > 0, onClick = onClear) { Text(tr("Hapus rekaman")) }
                TextButton(enabled = progress == null, onClick = onDismiss) { Text(tr("Tutup")) }
            }
        },
    )
}

/** FL-07: riwayat versi karya. */
@Composable
fun VersionsDialog(
    versions: List<VersionInfo>,
    loadThumb: (VersionInfo) -> Bitmap?,
    onDismiss: () -> Unit,
    onCreate: () -> Unit,
    onRestore: (VersionInfo) -> Unit,
    onCopy: (VersionInfo) -> Unit,
    onDelete: (VersionInfo) -> Unit,
) {
    AlertDialog(
        scrollable = false,
        onDismissRequest = onDismiss,
        title = { Text(tr("Riwayat versi")) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ToolButton(tr("Simpan versi sekarang"), Modifier.fillMaxWidth(), selected = true, onClick = onCreate)
                if (versions.isEmpty()) Text(tr("Belum ada versi. Versi otomatis dibuat setiap kali karya dibuka."), fontSize = 13.sp)
                versions.forEach { v ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Box(Modifier.size(56.dp).clip(RoundedCornerShape(6.dp)).background(ChromeRaised)) {
                            val bmp = remember(v.id) { loadThumb(v) }
                            bmp?.let { Image(it.asImageBitmap(), null, contentScale = ContentScale.Fit, modifier = Modifier.size(56.dp)) }
                        }
                        Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                            Text(v.label, fontSize = 13.sp, maxLines = 1)
                            Text(SimpleDateFormat("d MMM yyyy HH:mm", com.drawpaint.app.I18n.locale).format(Date(v.createdAt)), fontSize = 11.sp, color = TextSecondary)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ToolButton(tr("Pulihkan"), Modifier.weight(1f)) { onRestore(v) }
                        ToolButton(tr("Buka salinan"), Modifier.weight(1f)) { onCopy(v) }
                        ToolButton(tr("Hapus"), Modifier.weight(1f)) { onDelete(v) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("Tutup")) } },
    )
}

@Composable
fun Spacer8() = Box(Modifier.height(8.dp))
