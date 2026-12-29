package com.drawpaint.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.I18n
import com.drawpaint.app.data.ObjectCodec
import com.drawpaint.app.engine.LineStyle
import com.drawpaint.app.engine.ShapeArt
import com.drawpaint.app.engine.ShapeKind
import com.drawpaint.app.engine.ShapeSpec
import com.drawpaint.app.engine.Tip
import com.drawpaint.app.tr
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.drawscope.Stroke

/** Kelompok bentuk di menunya. */
internal enum class ShapeGroup(val label: String, val kinds: List<ShapeKind>) {
    LINES(tr("Garis"), listOf(ShapeKind.LINE, ShapeKind.ARROW, ShapeKind.AXES)),
    BASIC(tr("Dasar"), listOf(
        ShapeKind.RECT, ShapeKind.ELLIPSE, ShapeKind.TRIANGLE, ShapeKind.RIGHT_TRIANGLE, ShapeKind.TRAPEZOID, ShapeKind.PENTAGON, ShapeKind.HEXAGON, ShapeKind.OCTAGON,
    )),
    CHART(tr("Diagram"), listOf(
        ShapeKind.PILL, ShapeKind.DIAMOND, ShapeKind.PARALLELOGRAM, ShapeKind.DOCUMENT, ShapeKind.CYLINDER, ShapeKind.CLOUD, ShapeKind.SPEECH, ShapeKind.TABLE,
    )),
    MORE(tr("Lainnya"), listOf(ShapeKind.STAR, ShapeKind.HEART, ShapeKind.PLUS, ShapeKind.BLOCK_ARROW, ShapeKind.CUBE)),
}

/** Isi bentuk yang lembut, supaya tulisan di dalamnya tetap terbaca. */
private val SOFT_FILLS = listOf(0xFFFFF1B8, 0xFFFFDCC7, 0xFFFBD3DE, 0xFFE5DBFF, 0xFFD3E3FF, 0xFFCDEFE8, 0xFFD9F2CF, 0xFFE7E9EE, 0xFFFFFFFF).map { it.toInt() }

/** Gambar kecil sebuah bentuk, dengan cara yang sama seperti di kertas. */
@Composable
internal fun ShapeGlyph(kind: ShapeKind, color: Color, modifier: Modifier = Modifier) = SpecGlyph(
    ShapeSpec(kind, 0, 1f, end = if (kind == ShapeKind.ARROW) Tip.ARROW else Tip.NONE, rows = 3, cols = 2), color, modifier,
)

/** [spec] sebesar tempatnya; ketebalannya untuk ukuran ikon. */
@Composable
internal fun SpecGlyph(spec: ShapeSpec, color: Color, modifier: Modifier, slanted: Boolean = true, thick: Dp = 1.7.dp) {
    Canvas(modifier) {
        val pad = 2.dp.toPx(); val w = size.width - pad * 2; val h = size.height - pad * 2
        val s = spec.copy(color = color.toArgb(), line = thick.toPx())
        drawIntoCanvas { c ->
            val n = c.nativeCanvas
            n.save()
            if (spec.straight) {
                val tilt = if (slanted) -40f else 0f
                n.translate(size.width / 2, size.height / 2)
                n.rotate(tilt)
                n.translate(-w / 2, 0f)
                ShapeArt(s, w, 0f).draw(n)
            } else {
                val flat = when (spec.kind) {
                    ShapeKind.RECT, ShapeKind.ELLIPSE, ShapeKind.SPEECH, ShapeKind.TABLE, ShapeKind.CLOUD, ShapeKind.BLOCK_ARROW -> 0.76f
                    ShapeKind.PARALLELOGRAM, ShapeKind.TRAPEZOID, ShapeKind.DOCUMENT -> 0.68f
                    ShapeKind.PILL -> 0.52f
                    else -> 1f
                }
                n.translate(pad, pad + h * (1 - flat) / 2)
                ShapeArt(s, w, h * flat).draw(n)
            }
            n.restore()
        }
    }
}

/** Tombol bentuk di bar alat, di menunya, dan di panelnya. */
@Composable
internal fun ShapeChoice(kind: ShapeKind, selected: Boolean, size: Dp = 44.dp, onClick: () -> Unit) = GlyphChoice(kind.label, selected, onClick, size) { fg -> ShapeGlyph(kind, fg, Modifier.size(size * 0.5f)) }

@Composable
private fun GlyphChoice(label: String, selected: Boolean, onClick: () -> Unit, width: Dp, height: Dp = width, glyph: @Composable (Color) -> Unit) {
    val source = remember { MutableInteractionSource() }
    val tick = rememberTick()
    val bg by animateColorAsState(if (selected) AccentSelected else AccentSelected.copy(alpha = 0f), soft(Motion.SELECT), label = "latar")
    val line by animateColorAsState(if (selected) Accent else Accent.copy(alpha = 0f), soft(Motion.SELECT), label = "garis")
    Box(
        Modifier.size(width, height).pressScale(source, 0.94f).clip(Radii.button).background(bg).border(1.5.dp, line, Radii.button)
            .clickable(source, LocalIndication.current, role = Role.RadioButton) { if (!selected) tick(); onClick() }
            .semantics { contentDescription = label; this.selected = selected },
        contentAlignment = Alignment.Center,
    ) { glyph(if (selected) AccentStrong else TextPrimary) }
}

/** Semua bentuk, berkelompok. */
@Composable
internal fun ShapeGrid(current: ShapeKind?, onPick: (ShapeKind) -> Unit, modifier: Modifier = Modifier, allow: (ShapeKind) -> Boolean = { true }, columns: Int = 6) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ShapeGroup.entries.forEach { g ->
            val kinds = g.kinds.filter(allow)
            if (kinds.isEmpty()) return@forEach
            Text(g.label, color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 6.dp, top = 4.dp))
            kinds.chunked(columns).forEach { row -> Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { row.forEach { k -> ShapeChoice(k, k == current, 48.dp) { onPick(k) } } } }
        }
    }
}

/** Ketebalan, corak, dan ujung garis. [spec].line dalam milimeter. */
@Composable
internal fun LineControls(spec: ShapeSpec, onChange: ((ShapeSpec) -> ShapeSpec) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        LabeledSlider(tr("Tebal garis"), String.format(I18n.locale, "%.1f mm", spec.line), lineToSlider(spec.line), 0f..1f) { v -> onChange { it.copy(line = sliderToLine(v)) } }
        Titled(tr("Corak")) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                LineStyle.entries.forEach { st ->
                    val label = when (st) { LineStyle.SOLID -> tr("Penuh"); LineStyle.DASHED -> tr("Putus-putus"); LineStyle.DOTTED -> tr("Titik-titik") }
                    GlyphChoice(label, spec.style == st, { onChange { it.copy(style = st) } }, 76.dp, 44.dp) { fg -> SpecGlyph(ShapeSpec(ShapeKind.LINE, 0, 1f, style = st), fg, Modifier.size(52.dp, 20.dp), slanted = false, thick = 2.dp) }
                }
            }
        }
        if (spec.straight) {
            Titled(tr("Jalur")) {
                val now = if (spec.elbow != null) LinePath.ELBOW else if (spec.bend != 0f) LinePath.CURVE else LinePath.DIRECT
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    LinePath.entries.forEach { p -> GlyphChoice(p.label, p == now, { if (p != now) onChange(p::of) }, 76.dp, 44.dp) { fg -> PathGlyph(p, fg, Modifier.size(44.dp, 24.dp)) } }
                }
            }
            Tips(tr("Awal garis"), spec.start, atStart = true) { t -> onChange { it.copy(start = t) } }
            Tips(tr("Akhir garis"), spec.end, atStart = false) { t -> onChange { it.copy(end = t) } }
        }
        if (spec.kind.cornered) LabeledSlider(tr("Sudut membulat"), "${(spec.corner * 100).toInt()}%", spec.corner, 0f..1f) { v -> onChange { it.copy(corner = v) } }
        if (spec.kind == ShapeKind.TABLE) {
            Stepper(tr("Baris"), spec.rows) { d -> onChange { it.copy(rows = (it.rows + d).coerceIn(1, ObjectCodec.MAX_CELLS)) } }
            Stepper(tr("Kolom"), spec.cols) { d -> onChange { it.copy(cols = (it.cols + d).coerceIn(1, ObjectCodec.MAX_CELLS)) } }
            ToggleRow(tr("Baris judul"), spec.head, { v -> onChange { it.copy(head = v) } }, inset = 0.dp)
        }
    }
}

/** Jalur garis dari ujung ke ujung. */
internal enum class LinePath {
    DIRECT, CURVE, ELBOW;

    val label get() = when (this) { DIRECT -> tr("Lurus"); CURVE -> tr("Melengkung"); ELBOW -> tr("Siku") }
    fun of(s: ShapeSpec) = when (this) {
        DIRECT -> s.copy(bend = 0f, elbow = null)
        CURVE -> s.copy(bend = 0.2f, elbow = null)
        // Sudutnya dihitung begitu letak ujung-ujungnya diketahui.
        ELBOW -> s.copy(bend = 0f, elbow = emptyList())
    }
}

@Composable
private fun PathGlyph(path: LinePath, color: Color, modifier: Modifier) = Canvas(modifier) {
    val x = 3.dp.toPx(); val r = size.width - x; val t = size.height * 0.2f; val b = size.height * 0.8f
    val p = androidx.compose.ui.graphics.Path().apply {
        moveTo(x, b)
        when (path) {
            LinePath.DIRECT -> lineTo(r, t)
            LinePath.CURVE -> cubicTo(size.width * 0.6f, b, size.width * 0.4f, t, r, t)
            LinePath.ELBOW -> { lineTo(size.width / 2, b); lineTo(size.width / 2, t); lineTo(r, t) }
        }
    }
    drawPath(p, color, style = Stroke(1.7.dp.toPx(), join = androidx.compose.ui.graphics.StrokeJoin.Round, cap = androidx.compose.ui.graphics.StrokeCap.Round))
}

@Composable
private fun Titled(title: String, content: @Composable () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Text(title, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    content()
}

@Composable
private fun Tips(title: String, current: Tip, atStart: Boolean, onPick: (Tip) -> Unit) = Titled(title) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Tip.entries.forEach { t ->
            val label = when (t) { Tip.NONE -> tr("Polos"); Tip.ARROW -> tr("Panah"); Tip.SOLID -> tr("Panah padat"); Tip.DOT -> tr("Bulatan"); Tip.BAR -> tr("Batang") }
            GlyphChoice(label, t == current, { onPick(t) }, 48.dp, 44.dp) { fg ->
                SpecGlyph(ShapeSpec(ShapeKind.LINE, 0, 1f, start = if (atStart) t else Tip.NONE, end = if (atStart) Tip.NONE else t), fg, Modifier.size(32.dp, 24.dp), slanted = false)
            }
        }
    }
}

@Composable
internal fun Stepper(label: String, value: Int, onStep: (Int) -> Unit) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Text(label, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
    IconBtn("minus", tr("Kurangi %1\$s", label.lowercase()), { onStep(-1) }, enabled = value > 1)
    Text("$value", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    IconBtn("add", tr("Tambah %1\$s", label.lowercase()), { onStep(1) }, enabled = value < ObjectCodec.MAX_CELLS)
}

/** Warna isi bentuk; paling awal = kosong. */
@Composable
internal fun FillChoices(current: Int, colors: List<Int>, onPick: (Int) -> Unit, onMore: () -> Unit) {
    val all = (SOFT_FILLS + colors).distinct().take(17)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        (listOf(0) + all).chunked(6).forEach { row ->
            Row { row.forEach { c -> if (c == 0) NoFill(current == 0) { onPick(0) } else ColorDot(c, c == current, size = 28.dp, footprint = 44.dp) { onPick(c) } } }
        }
        AppButton(tr("Warna lain"), onMore, Modifier.width(264.dp), ButtonKind.SOFT, "palette", height = 44.dp)
    }
}

@Composable
private fun NoFill(selected: Boolean, onClick: () -> Unit) = GlyphChoice(tr("Tanpa isi"), selected, onClick, 44.dp) { EmptyDot(26.dp) }

/** Lingkaran bergaris miring: tidak ada warna. */
@Composable
private fun EmptyDot(size: Dp) = Canvas(Modifier.size(size)) {
    val r = this.size.minDimension / 2 - 1.dp.toPx(); val d = r * 0.7f
    drawCircle(ControlBorder, r, style = Stroke(1.5.dp.toPx()))
    drawLine(Danger, center.copy(center.x - d, center.y + d), center.copy(center.x + d, center.y - d), 1.8.dp.toPx())
}

/** Menu di bar alat dengan isi bebas; [face] = tombolnya. */
@Composable
internal fun ToolMenu(label: String, face: @Composable () -> Unit, menu: @Composable (close: () -> Unit) -> Unit) {
    val source = remember { MutableInteractionSource() }
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.height(44.dp).pressScale(source, 0.96f).clip(Radii.button).clickable(source, LocalIndication.current, role = Role.DropdownList) { open = true }
                .semantics { contentDescription = label }.padding(start = 10.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            face()
            Icon(ToolIcons.of("down"), null, Modifier.size(16.dp), tint = TextSecondary)
        }
        AppMenu(open, { open = false }) { menu { open = false } }
    }
}

/** Yang bisa dilakukan bar alat Bentuk; perubahan gaya juga berlaku untuk bentuk yang sedang terpilih. */
internal class ShapeStyling(
    val kind: (ShapeKind) -> Unit, val change: ((ShapeSpec) -> ShapeSpec) -> Unit, val color: (Int) -> Unit, val fill: (Int) -> Unit,
    val moreColor: () -> Unit, val moreFill: () -> Unit,
)

/** Bentuk yang selalu ada di bar; sisanya di menunya. */
private val QUICK_SHAPES = listOf(ShapeKind.LINE, ShapeKind.ARROW, ShapeKind.RECT, ShapeKind.ELLIPSE)

/** Alat Bentuk di mode Menggambar: bentuknya digambar dengan kuas yang sedang dipakai. */
@Composable
internal fun BrushShapes(current: ShapeKind, onPick: (ShapeKind) -> Unit) {
    QUICK_SHAPES.forEach { k -> ShapeChoice(k, current == k) { onPick(k) } }
    MoreShapes(current, { it.single }, onPick)
}

@Composable
private fun MoreShapes(current: ShapeKind, allow: (ShapeKind) -> Boolean, onPick: (ShapeKind) -> Unit) = ToolMenu(tr("Semua bentuk"), {
    val other = current.takeIf { it !in QUICK_SHAPES }
    if (other != null) ShapeGlyph(other, AccentStrong, Modifier.size(22.dp))
    else Text(tr("Lainnya"), color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
}) { close -> ShapeGrid(current, { onPick(it); close() }, Modifier.padding(horizontal = 10.dp, vertical = 4.dp), allow) }

@Composable
internal fun ShapeOptions(spec: ShapeSpec, inks: List<Int>, act: ShapeStyling, picked: Boolean, onText: (() -> Unit)?, onDuplicate: () -> Unit, onDelete: () -> Unit) {
    QUICK_SHAPES.forEach { k -> ShapeChoice(k, spec.kind == k) { act.kind(k) } }
    MoreShapes(spec.kind, { true }, act.kind)
    ToolDivider(false)
    ToolMenu(tr("Garis"), { LineSample(spec) }) { LineControls(spec, act.change, Modifier.padding(horizontal = 16.dp, vertical = 6.dp).width(268.dp)) }
    ToolMenu(tr("Warna garis"), { Box(Modifier.size(22.dp).background(Color(spec.color), CircleShape).border(1.dp, ControlBorder, CircleShape)) }) { close ->
        RecolorMenu(inks, spec.color, { act.color(it); close() }) { close(); act.moreColor() }
    }
    // Saat ada yang terpilih barnya bertambah tiga tombol; tanpa tulisan "Isi" semuanya tetap muat di tablet.
    if (spec.kind.closed) ToolMenu(tr("Warna isi"), { FillFace(spec.fill, label = !picked) }) { close ->
        Box(Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) { FillChoices(spec.fill, inks, { act.fill(it); close() }) { close(); act.moreFill() } }
    }
    if (picked) {
        ToolDivider(false)
        if (onText != null) IconAction("text", tr("Tulis di dalamnya"), onClick = onText)
        IconAction("duplicate", tr("Duplikat"), onClick = onDuplicate)
        IconAction("delete", tr("Hapus"), onClick = onDelete)
    }
}

@Composable
private fun FillFace(fill: Int, label: Boolean) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    if (label) Text(tr("Isi"), color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
    if (fill == 0) EmptyDot(20.dp) else Box(Modifier.size(20.dp).background(Color(fill), Radii.small).border(1.dp, ControlBorder, Radii.small))
}

/** Contoh garis di tombolnya: corak, ujung, dan tebalnya. */
@Composable
private fun LineSample(spec: ShapeSpec) = SpecGlyph(
    ShapeSpec(ShapeKind.LINE, 0, 1f, style = spec.style, start = if (spec.straight) spec.start else Tip.NONE, end = if (spec.straight) spec.end else Tip.NONE),
    TextPrimary, Modifier.size(40.dp, 24.dp), slanted = false, thick = (0.8f + min(spec.line, 3f) * 1.6f).dp,
)

private const val LINE_MIN = 0.1f
private const val LINE_MAX = 6f

/** Tebal garis di geserannya: yang tipis mendapat tempat lebih banyak. */
internal fun lineToSlider(mm: Float) = kotlin.math.ln(mm.coerceIn(LINE_MIN, LINE_MAX) / LINE_MIN) / kotlin.math.ln(LINE_MAX / LINE_MIN)
internal fun sliderToLine(v: Float): Float {
    val mm = LINE_MIN * kotlin.math.exp(v * kotlin.math.ln(LINE_MAX / LINE_MIN))
    return max(LINE_MIN, (mm * 10).let { if (abs(it) < 1000) kotlin.math.round(it) / 10f else mm })
}
