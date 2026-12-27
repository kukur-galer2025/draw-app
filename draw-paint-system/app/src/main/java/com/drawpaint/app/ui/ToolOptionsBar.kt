package com.drawpaint.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.I18n
import com.drawpaint.app.data.EraseTarget
import com.drawpaint.app.data.PenWidths
import com.drawpaint.app.tr
import kotlin.math.exp
import kotlin.math.ln
import android.os.SystemClock

// Pilihan cepat alat yang sedang dipakai, di samping atau di bawah bar alat. Yang jarang diubah ada di panelnya.

/** "0,6" atau "10": tebal dalam milimeter. */
internal fun formatMm(v: Float): String = String.format(I18n.locale, if (v >= 9.95f) "%.0f" else "%.1f", v)

/** Ukuran kuas lukis terbesar (px). */
private const val MAX_SIZE = 400f

/** Skala logaritmis supaya ukuran kecil mudah diatur. */
internal fun sizeToSlider(size: Float): Float = ln(size.coerceIn(1f, MAX_SIZE)) / ln(MAX_SIZE)
internal fun sliderToSize(v: Float): Float = exp(v.coerceIn(0f, 1f) * ln(MAX_SIZE)).coerceIn(1f, MAX_SIZE)

/** Nama alat yang sedang dipakai; membuka panel pengaturannya. */
@Composable
internal fun OptionTitle(text: String, open: Boolean, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val name = tr("Pengaturan %1\$s", text)
    Row(
        Modifier.height(44.dp).pressScale(source).clip(Radii.button).background(if (open) AccentSelected else Color.Transparent)
            .clickable(source, LocalIndication.current, role = Role.Button, onClick = onClick).semantics { contentDescription = name }.padding(start = 12.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(text, color = if (open) AccentStrong else TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
        Icon(ToolIcons.of("down"), null, Modifier.size(16.dp), tint = TextSecondary)
    }
}

/** Satu dari tiga tebal garis: contoh garis (atau lingkaran penghapus) dan ukurannya. */
@Composable
private fun WidthSlot(mm: Float, largest: Float, round: Boolean, selected: Boolean, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val tick = rememberTick()
    val bg by animateColorAsState(if (selected) AccentSelected else AccentSelected.copy(alpha = 0f), soft(Motion.SELECT), label = "latar")
    val line by animateColorAsState(if (selected) Accent else Accent.copy(alpha = 0f), soft(Motion.SELECT), label = "garis")
    val fg = if (selected) AccentStrong else TextPrimary
    val name = tr("Tebal %1\$s mm", formatMm(mm))
    // Ukuran sebenarnya di kertas (1 mm = 6,3 dp), dikecilkan bersama kalau yang terbesar tidak muat.
    val scale = minOf(1f, (if (round) 20f else 13f) / (largest * 6.3f))
    val t = (mm * 6.3f * scale).coerceIn(if (round) 5f else 1.4f, 20f)
    Column(
        Modifier.size(44.dp).pressScale(source, 0.94f).clip(Radii.button).background(bg).border(1.5.dp, line, Radii.button)
            .clickable(source, LocalIndication.current, role = Role.RadioButton) { if (!selected) tick(); onClick() }
            .semantics { contentDescription = name; this.selected = selected },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.size(26.dp, 21.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.matchParentSize()) {
                val w = t.dp.toPx()
                if (round) drawCircle(fg, w / 2f, style = Stroke(1.6.dp.toPx()))
                else drawLine(fg, Offset(w / 2f, size.height / 2f), Offset(size.width - w / 2f, size.height / 2f), w, StrokeCap.Round)
            }
        }
        Text(formatMm(mm), color = if (selected) AccentStrong else TextSecondary, fontSize = 10.sp, lineHeight = 12.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
    }
}

@Composable
internal fun WidthSlots(widths: PenWidths, round: Boolean = false, onSlot: (Int) -> Unit) {
    widths.mm.forEachIndexed { i, mm -> WidthSlot(mm, widths.mm.max(), round, i == widths.slot) { onSlot(i) } }
}

/** Warna di bar alat; tahan untuk mengganti isinya dengan warna yang sedang dipakai. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun QuickColor(color: Int, selected: Boolean, footprint: Dp, onReplace: (() -> Unit)?, onClick: () -> Unit) {
    if (onReplace == null) { ColorDot(color, selected, size = 26.dp, footprint = footprint, onClick = onClick); return }
    val tick = rememberTick()
    val replace = tr("Ganti warna ini")
    Box {
        ColorDot(color, selected, size = 26.dp, footprint = footprint, onClick = onClick)
        // Lapisan sentuh di atasnya: ketuk = pakai, tahan = ganti.
        Box(Modifier.size(footprint).clip(CircleShape).combinedClickable(remember { MutableInteractionSource() }, LocalIndication.current,
            onLongClickLabel = replace, onLongClick = { tick(); onReplace() }, onClick = { if (!selected) tick(); onClick() }))
    }
}

/** Pena, pensil, dan stabilo: tebal, warna, dan jalan ke palet. */
@Composable
internal fun PenOptions(widths: PenWidths, color: Int, colors: List<Int>, onSlot: (Int) -> Unit, onColor: (Int) -> Unit, onReplace: ((Int) -> Unit)?, onPalette: () -> Unit, paletteOpen: Boolean) {
    WidthSlots(widths, onSlot = onSlot)
    ToolDivider(false)
    // Warna yang sedang dipakai selalu terlihat, walau bukan salah satu warna cepat.
    if (color !in colors) ColorDot(color, true, size = 26.dp, footprint = 38.dp) {}
    colors.forEachIndexed { i, c -> QuickColor(c, c == color, 38.dp, onReplace?.let { f -> { f(i) } }) { onColor(c) } }
    IconAction("palette", tr("Warna lain"), selected = paletteOpen, onClick = onPalette)
}

/** Penghapus catatan: ukuran, cara, dan tinta mana yang dihapus. */
@Composable
internal fun EraserOptions(widths: PenWidths, target: EraseTarget, partial: Boolean, wholeStrokes: Boolean, onSlot: (Int) -> Unit, onTarget: (EraseTarget) -> Unit, onPartial: (Boolean) -> Unit) {
    WidthSlots(widths, round = true, onSlot = onSlot)
    if (wholeStrokes) {
        ToolDivider(false)
        MiniChoice(tr("Per goresan"), !partial) { onPartial(false) }
        MiniChoice(tr("Sebagian"), partial) { onPartial(true) }
    }
    ToolDivider(false)
    var open by remember { mutableStateOf(false) }
    Box {
        val source = remember { MutableInteractionSource() }
        Row(Modifier.height(44.dp).clip(Radii.button).clickable(source, LocalIndication.current) { open = true }.padding(start = 10.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(tr("Hapus: %1\$s", target.label), color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
            Icon(ToolIcons.of("down"), null, Modifier.size(16.dp), tint = TextSecondary)
        }
        IconMenu(open, EraseTarget.entries.map { t -> ShelfOption(when (t) { EraseTarget.INK -> "pen"; EraseTarget.HIGHLIGHT -> "highlighter"; EraseTarget.ALL -> "layers" }, t.label, selected = t == target) { onTarget(t) } }) { open = false }
    }
}

/** Pilihan teks pendek di bar alat. */
@Composable
internal fun MiniChoice(label: String, selected: Boolean, icon: String? = null, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val tick = rememberTick()
    val bg by animateColorAsState(if (selected) AccentSelected else AccentSelected.copy(alpha = 0f), soft(Motion.SELECT), label = "latar")
    val line by animateColorAsState(if (selected) Accent else Accent.copy(alpha = 0f), soft(Motion.SELECT), label = "garis")
    Row(
        Modifier.height(40.dp).pressScale(source).clip(Radii.button).background(bg).border(1.5.dp, line, Radii.button)
            .clickable(source, LocalIndication.current, role = Role.RadioButton) { if (!selected) tick(); onClick() }
            .semantics { this.selected = selected }.padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (icon != null) Icon(ToolIcons.of(icon), null, Modifier.size(18.dp), tint = if (selected) AccentStrong else TextSecondary)
        Text(label, color = if (selected) AccentStrong else TextPrimary, fontSize = 13.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, maxLines = 1, softWrap = false)
    }
}

/** Tindakan untuk yang sedang dipilih, dengan nama di bawah ikonnya supaya tidak perlu ditebak. */
@Composable
internal fun SelectionOptions(actions: List<Action>) {
    actions.forEachIndexed { i, a ->
        if (a.id == "delete" && i > 0) ToolDivider(false)
        val source = remember { MutableInteractionSource() }
        val fg = if (!a.enabled) TextDisabled else a.tint ?: TextPrimary
        var open by remember(a.id) { mutableStateOf(false) }
        Box {
            Column(
                Modifier.height(44.dp).widthIn(min = 52.dp).pressScale(source, 0.94f).clip(Radii.button)
                    .clickable(source, LocalIndication.current, a.enabled, role = Role.Button) { if (a.menu != null) open = true else a.onClick() }.padding(horizontal = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                if (a.colorDot != null) Box(Modifier.size(20.dp).background(Color(a.colorDot), CircleShape).border(1.5.dp, ControlBorder, CircleShape))
                else Icon(ToolIcons.of(a.icon), null, Modifier.size(20.dp), tint = fg)
                Text(a.label, color = fg, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, softWrap = false)
            }
            a.menu?.let { menu ->
                AppMenu(open, { open = false }) { menu { open = false } }
            }
        }
    }
}

/** Warna untuk yang terpilih. [current] = warnanya sekarang, null bila tidak tentu. */
@Composable
internal fun RecolorMenu(colors: List<Int>, current: Int?, onPick: (Int) -> Unit, onMore: () -> Unit) {
    Column(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        colors.chunked(6).forEach { row -> Row { row.forEach { c -> ColorDot(c, c == current, size = 28.dp, footprint = 44.dp) { onPick(c) } } } }
        AppButton(tr("Warna lain"), onMore, Modifier.fillMaxWidth(), ButtonKind.SOFT, "palette", height = 44.dp)
    }
}

/** Tebal goresan terpilih, relatif terhadap tebalnya sekarang; menunya tetap terbuka supaya bisa diketuk berkali-kali. */
@Composable
internal fun ThicknessMenu(onScale: (Float) -> Unit) {
    Row(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AppButton(tr("Lebih tipis"), { onScale(1f / THICKNESS_STEP) }, kind = ButtonKind.OUTLINE, icon = "minus", height = 44.dp)
        AppButton(tr("Lebih tebal"), { onScale(THICKNESS_STEP) }, kind = ButtonKind.OUTLINE, icon = "add", height = 44.dp)
    }
}

private const val THICKNESS_STEP = 1.25f

/** Petunjuk satu baris untuk alat yang tidak punya pilihan. */
@Composable
internal fun OptionHint(text: String) {
    Text(text, color = TextSecondary, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 420.dp).padding(horizontal = 10.dp, vertical = 4.dp))
}

/** Kotak transform terbuka: ubah bentuknya. */
@Composable
internal fun TransformOptions(distort: Boolean, onDistort: (Boolean) -> Unit, onFlip: (Boolean) -> Unit, onRotate: () -> Unit) {
    Segmented(listOf(false to tr("Bebas"), true to tr("Perspektif")), distort, onDistort, Modifier.width(190.dp))
    IconAction("flip", tr("Cerminkan kiri-kanan"), onClick = { onFlip(true) })
    IconAction("swap", tr("Cerminkan atas-bawah"), onClick = { onFlip(false) })
    IconAction("rotate", tr("Putar 90°"), enabled = !distort, onClick = onRotate)
}

/** Kepekatan yang terpilih; halamannya langsung berubah selama digeser. */
@Composable
internal fun OpacityMenu(start: Float, onChange: (Float) -> Unit) {
    var now by remember { mutableFloatStateOf(start) }
    Row(Modifier.padding(horizontal = 14.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) { PlaceOptions(now) { now = it; onChange(it) } }
}

/** Gambar yang belum dipasang: kepekatannya. */
@Composable
internal fun PlaceOptions(opacity: Float, onOpacity: (Float) -> Unit) {
    Text(tr("Kepekatan"), color = TextSecondary, fontSize = 13.sp, maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 10.dp))
    AppSlider(opacity, onOpacity, Modifier.padding(horizontal = 10.dp).width(150.dp), 0.05f..1f, label = tr("Kepekatan"))
    Text("${(opacity * 100).toInt()}%", color = TextSecondary, fontSize = 12.sp, maxLines = 1, softWrap = false, modifier = Modifier.width(40.dp))
}

@Composable
internal fun ApplyButtons(apply: String, onCancel: () -> Unit, onApply: () -> Unit) = Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
    AppButton(tr("Batal"), onCancel, kind = ButtonKind.TEXT, height = 40.dp)
    AppButton(apply, onApply, height = 40.dp)
}

// ================================================================ laser di kanvas

internal val LASER_COLORS = listOf(0xFFFF3B30, 0xFF34C759, 0xFF0A84FF, 0xFFFFCC00).map { it.toInt() }

/** Jejak laser: hanya terlihat sebentar, tidak pernah menjadi tinta. */
@Composable
internal fun LaserOverlay(points: SnapshotStateList<LaserPoint>, color: Int, modifier: Modifier = Modifier) {
    if (points.isEmpty()) return
    var now by remember { mutableLongStateOf(SystemClock.uptimeMillis()) }
    LaunchedEffect(Unit) {
        while (points.isNotEmpty()) {
            withFrameMillis { }
            now = SystemClock.uptimeMillis()
            while (points.isNotEmpty() && now - points.first().at > LASER_FADE_MS) points.removeAt(0)
        }
    }
    val trail = remember { LaserTrail() }
    Canvas(modifier) {
        drawIntoCanvas { trail.draw(it.nativeCanvas, points.toList(), now, color, 5.dp.toPx()) { p -> floatArrayOf(p.x, p.y) } }
    }
}
