package com.drawpaint.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.data.BuiltInPalettes
import com.drawpaint.app.data.Harmony
import com.drawpaint.app.data.PaletteTools
import com.drawpaint.app.data.SavedPalette
import com.drawpaint.app.tr
import java.util.UUID
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import android.graphics.Color as AColor

private fun toHsv(color: Int): FloatArray = FloatArray(3).also { AColor.colorToHSV(color, it) }
private fun fromHsv(h: Float, s: Float, v: Float): Int = AColor.HSVToColor(floatArrayOf(h, s, v))

internal fun hexOf(color: Int) = String.format("%06X", color and 0xFFFFFF)

private val HUES = (0..6).map { Color(fromHsv(it * 60f, 1f, 1f)) }

private enum class ColorTab { SQUARE, WHEEL, VALUES, PALETTE }

/**
 * Pemilih warna lengkap. Warna sebelumnya selalu bisa dikembalikan; [opacity] = kepekatan pena yang sedang dipakai
 * (null = alatnya tidak punya).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColorPanel(
    color: Int, recent: List<Int>, palettes: List<SavedPalette>, activePaletteId: String?, opacity: Float?,
    onColor: (Int) -> Unit, onOpacity: (Float) -> Unit, onEyedropper: () -> Unit,
    onPalettes: (List<SavedPalette>) -> Unit, onActivePalette: (String?) -> Unit,
    onPaletteFromImage: () -> Unit, onImportPalette: () -> Unit, onExportPalette: (SavedPalette) -> Unit,
) {
    var tab by remember { mutableStateOf(ColorTab.SQUARE) }
    var renaming by remember { mutableStateOf<SavedPalette?>(null) }
    var naming by remember { mutableStateOf(false) }
    val before = remember { color }
    val (hue, setHue) = rememberHue(color)
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BeforeAfter(before, color) { onColor(before) }
            HexField(color, onColor, Modifier.weight(1f))
            IconBtn("eyedropper", tr("Ambil warna dari halaman"), onEyedropper, size = 44.dp, iconSize = 22.dp)
        }
        Segmented(listOf(ColorTab.SQUARE to tr("Kotak"), ColorTab.WHEEL to tr("Roda"), ColorTab.VALUES to tr("Nilai"), ColorTab.PALETTE to tr("Palet")), tab, { tab = it }, Modifier.fillMaxWidth())
        when (tab) {
            ColorTab.SQUARE -> { SvSquare(color, hue, onColor); HueBar(color, hue, setHue, onColor) }
            ColorTab.WHEEL -> { ColorWheel(color, hue, setHue, onColor); HarmonyPart(color, onColor) }
            ColorTab.VALUES -> ColorValues(color, hue, setHue, onColor)
            ColorTab.PALETTE -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppButton(tr("Palet baru"), { naming = true }, Modifier.weight(1f), ButtonKind.SOFT, "add", height = 44.dp)
                    AppButton(tr("Dari foto"), onPaletteFromImage, Modifier.weight(1f), ButtonKind.OUTLINE, "image", height = 44.dp)
                }
                palettes.forEach { p ->
                    PaletteCard(p, color, p.id == activePaletteId, onColor, onActivePalette, listOf(
                        ShelfOption("add", tr("Tambah warna sekarang")) { onPalettes(palettes.map { if (it.id == p.id) it.copy(colors = (it.colors + color).distinct()) else it }) },
                    ) + (if (color in p.colors && p.colors.size > 1) listOf(ShelfOption("minus", tr("Buang warna sekarang")) { onPalettes(palettes.map { if (it.id == p.id) it.copy(colors = it.colors - color) else it }) }) else emptyList()) + listOf(
                        ShelfOption("rename", tr("Ganti nama")) { renaming = p },
                        ShelfOption("export", tr("Simpan sebagai file"), note = tr("Bisa dibuka di Krita dan GIMP")) { onExportPalette(p) },
                        ShelfOption("delete", tr("Hapus palet"), danger = true) { onPalettes(palettes.filter { it.id != p.id }) },
                    ))
                }
                Text(tr("Siap pakai"), color = TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                BuiltInPalettes.all.forEach { p ->
                    PaletteCard(p, color, p.id == activePaletteId, onColor, onActivePalette, listOf(
                        ShelfOption("copy", tr("Salin untuk diubah")) { onPalettes(palettes + SavedPalette(UUID.randomUUID().toString(), p.name, p.colors)) },
                    ))
                }
                AppButton(tr("Impor palet (.gpl atau .aco)"), onImportPalette, Modifier.fillMaxWidth(), ButtonKind.TEXT, "import", height = 44.dp)
            }
        }
        if (tab != ColorTab.PALETTE) {
            if (opacity != null) GradientSlider(tr("Kepekatan"), "${(opacity * 100).roundToInt()}%", opacity, 0.05f..1f, listOf(Color(color).copy(alpha = 0.05f), Color(color)), checker = true, onOpacity)
            val fav = palettes.firstOrNull { it.id == FAVORITES }
            Swatches(tr("Warna favorit"), fav?.colors.orEmpty(), color, onColor) {
                val on = fav != null && color in fav.colors
                IconBtn(if (on) "star_fill" else "star", if (on) tr("Hapus dari favorit") else tr("Simpan ke favorit"), {
                    val next = SavedPalette(FAVORITES, tr("Warna favorit"), if (on) fav!!.colors - color else (fav?.colors.orEmpty() + color).takeLast(24))
                    onPalettes(if (next.colors.isEmpty()) palettes.filter { it.id != FAVORITES } else if (fav == null) listOf(next) + palettes else palettes.map { if (it.id == FAVORITES) next else it })
                }, size = 40.dp, iconSize = 20.dp, tint = if (on) Favorite else TextSecondary)
            }
            if (recent.isNotEmpty()) Swatches(tr("Terakhir dipakai"), recent.take(16), color, onColor)
        }
    }
    if (naming) NameSheet(tr("Palet baru"), tr("Palet %1\$s", palettes.size + 1), tr("Buat"), { naming = false }, note = tr("Dimulai dengan warna yang sedang dipakai.")) { name ->
        val p = SavedPalette(UUID.randomUUID().toString(), name, listOf(color))
        onPalettes(palettes + p); onActivePalette(p.id); naming = false
    }
    renaming?.let { p -> NameSheet(tr("Ganti nama palet"), p.name, tr("Simpan"), { renaming = null }) { name -> onPalettes(palettes.map { if (it.id == p.id) it.copy(name = name) else it }); renaming = null } }
}

/** Palet yang diisi lewat tombol bintang. */
private const val FAVORITES = "favorit"

/** Versi ringkas untuk lembar "pilih satu warna". */
@Composable
internal fun ColorPicker(color: Int, recent: List<Int>, onColor: (Int) -> Unit, modifier: Modifier = Modifier) {
    val before = remember { color }
    val (hue, setHue) = rememberHue(color)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SvSquare(color, hue, onColor)
        HueBar(color, hue, setHue, onColor)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BeforeAfter(before, color) { onColor(before) }
            HexField(color, onColor, Modifier.weight(1f))
        }
        if (recent.isNotEmpty()) Swatches(tr("Terakhir dipakai"), recent, color, onColor)
        Swatches(tr("Dasar"), DefaultSwatches, color, onColor)
    }
}

/** Rona disimpan terpisah supaya tidak hilang saat warnanya abu-abu atau hitam. */
@Composable
private fun rememberHue(color: Int): Pair<Float, (Float) -> Unit> {
    var hue by remember { mutableFloatStateOf(toHsv(color)[0]) }
    LaunchedEffect(color) { val v = toHsv(color); if (v[1] > 0.02f && v[2] > 0.02f && !(hue >= 359.5f && v[0] < 0.5f)) hue = v[0] }
    return hue to { hue = it }
}

// ---------------------------------------------------------------- bagian-bagiannya

/** Kiri = warna sebelum panel dibuka (ketuk untuk kembali), kanan = sekarang. */
@Composable
private fun BeforeAfter(before: Int, now: Int, onBack: () -> Unit) {
    val back = tr("Kembali ke warna sebelumnya"); val name = tr("Warna sekarang: %1\$s", colorName(now))
    Row(Modifier.size(72.dp, 44.dp).clip(Radii.small).border(1.dp, ControlBorder, Radii.small)) {
        Box(Modifier.weight(1f).fillMaxHeight().background(Color(before or (0xFF shl 24))).clickable(role = Role.Button, onClick = onBack).semantics { contentDescription = back })
        Box(Modifier.weight(1.4f).fillMaxHeight().background(Color(now or (0xFF shl 24))).semantics { contentDescription = name })
    }
}

@Composable
private fun HexField(color: Int, onColor: (Int) -> Unit, modifier: Modifier = Modifier) {
    var text by remember(color) { mutableStateOf(hexOf(color)) }
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val request = remember { FocusRequester() }
    val name = tr("Kode warna HEX")
    Row(modifier.height(44.dp).clip(Radii.small).background(ChromeRaised).border(1.5.dp, if (focused) Accent else Color.Transparent, Radii.small).focusOnTap(request).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("#", color = TextSecondary, fontSize = 15.sp, modifier = Modifier.padding(end = 4.dp))
        BasicTextField(
            text, { v ->
                val clean = v.uppercase().filter { it in "0123456789ABCDEF" }.take(6)
                text = clean
                if (clean.length == 6) onColor((0xFF000000 or clean.toLong(16)).toInt())
            }, Modifier.weight(1f).focusRequester(request).semantics { contentDescription = name }, singleLine = true, interactionSource = source,
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = TextPrimary, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp), cursorBrush = SolidColor(Accent),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
        )
    }
}

/** Posisi yang disentuh, terus selama ditarik. Dimulai sejak sentuhan pertama, tanpa menunggu ambang geser. */
private fun Modifier.follow(key: Any?, onStart: (Offset, IntSize) -> Boolean = { _, _ -> true }, onMove: (Offset, IntSize) -> Unit) = pointerInput(key) {
    awaitEachGesture {
        val down = awaitFirstDown()
        if (!onStart(down.position, size)) return@awaitEachGesture
        down.consume(); onMove(down.position, size)
        while (true) {
            val e = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
            if (!e.pressed) break
            e.consume(); onMove(e.position, size)
        }
    }
}

private fun DrawScope.ring(at: Offset, r: Float) {
    drawCircle(Color.Black.copy(alpha = 0.35f), r + 1.5.dp.toPx(), at, style = Stroke(1.5.dp.toPx()))
    drawCircle(Color.White, r, at, style = Stroke(3.dp.toPx()))
}

private fun DrawScope.saturationValue(hue: Float, topLeft: Offset, area: Size, radius: CornerRadius) {
    drawRoundRect(Brush.horizontalGradient(listOf(Color.White, Color(fromHsv(hue, 1f, 1f))), topLeft.x, topLeft.x + area.width), topLeft, area, radius)
    drawRoundRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black), topLeft.y, topLeft.y + area.height), topLeft, area, radius)
}

/** Kotak saturasi (mendatar) dan terang (tegak) untuk satu rona. */
@Composable
private fun SvSquare(color: Int, hue: Float, onColor: (Int) -> Unit) {
    val h by rememberUpdatedState(hue); val emit by rememberUpdatedState(onColor)
    val hsv = toHsv(color)
    // Mengikuti tinggi layar, supaya bilah rona di bawahnya langsung terlihat juga di HP.
    val height = (LocalConfiguration.current.screenHeightDp * 0.24f).coerceIn(96f, 220f).dp
    val name = tr("Saturasi dan terang")
    Canvas(Modifier.fillMaxWidth().height(height).semantics { contentDescription = name }.follow(Unit) { o, s -> emit(fromHsv(h, (o.x / s.width).coerceIn(0f, 1f), 1f - (o.y / s.height).coerceIn(0f, 1f))) }) {
        saturationValue(hue, Offset.Zero, size, CornerRadius(12.dp.toPx()))
        ring(Offset(hsv[1] * size.width, (1f - hsv[2]) * size.height), 10.dp.toPx())
    }
}

@Composable
private fun HueBar(color: Int, hue: Float, onHue: (Float) -> Unit, onColor: (Int) -> Unit) {
    val hsv = toHsv(color)
    GradientSlider(null, null, hue, 0f..360f, HUES) { onHue(it); onColor(fromHsv(it, hsv[1].coerceAtLeast(0.05f), hsv[2].coerceAtLeast(0.05f))) }
}

/** Cincin rona dengan kotak saturasi di dalamnya. */
@Composable
private fun ColorWheel(color: Int, hue: Float, onHue: (Float) -> Unit, onColor: (Int) -> Unit) {
    val hsv = toHsv(color)
    val h by rememberUpdatedState(hue); val now by rememberUpdatedState(hsv); val emit by rememberUpdatedState(onColor); val turn by rememberUpdatedState(onHue)
    val density = LocalDensity.current
    val band = with(density) { 26.dp.toPx() }
    var onRing by remember { mutableStateOf(false) }
    fun half(s: Float) = (s / 2f - band - with(density) { 10.dp.toPx() }) / sqrt(2f)
    val name = tr("Roda warna")
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Canvas(Modifier.widthIn(max = 260.dp).fillMaxWidth(0.86f).aspectRatio(1f).semantics { contentDescription = name }.follow(Unit, onStart = { o, s ->
            val r = hypot(o.x - s.width / 2f, o.y - s.height / 2f)
            onRing = r > s.width / 2f - band - with(density) { 8.dp.toPx() }
            r <= s.width / 2f + 1f
        }) { o, s ->
            val dx = o.x - s.width / 2f; val dy = o.y - s.height / 2f
            if (onRing) {
                val a = ((Math.toDegrees(atan2(dy, dx).toDouble()).toFloat()) + 360f) % 360f
                turn(a); emit(fromHsv(a, now[1].coerceAtLeast(0.05f), now[2].coerceAtLeast(0.05f)))
            } else { val q = half(s.width.toFloat()); emit(fromHsv(h, ((dx + q) / (2 * q)).coerceIn(0f, 1f), 1f - ((dy + q) / (2 * q)).coerceIn(0f, 1f))) }
        }) {
            val c = Offset(size.width / 2f, size.height / 2f); val r = min(size.width, size.height) / 2f - band / 2f
            drawCircle(Brush.sweepGradient(HUES, c), r, c, style = Stroke(band))
            val a = Math.toRadians(hue.toDouble())
            ring(Offset(c.x + r * cos(a).toFloat(), c.y + r * sin(a).toFloat()), band / 2f - 3.dp.toPx())
            val q = half(size.width)
            saturationValue(hue, Offset(c.x - q, c.y - q), Size(q * 2, q * 2), CornerRadius(8.dp.toPx()))
            ring(Offset(c.x - q + hsv[1] * 2 * q, c.y + q - hsv[2] * 2 * q), 9.dp.toPx())
        }
    }
}

@Composable
private fun HarmonyPart(color: Int, onColor: (Int) -> Unit) {
    var kind by remember { mutableStateOf(Harmony.ANALOGOUS) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        DropPick(tr("Warna yang serasi"), Harmony.entries.map { it to it.label }, kind) { kind = it }
        Row { PaletteTools.harmony(color, kind).forEach { c -> ColorDot(c, c == color, size = 34.dp) { onColor(c) } } }
    }
}

@Composable
private fun ColorValues(color: Int, hue: Float, onHue: (Float) -> Unit, onColor: (Int) -> Unit) {
    val r = AColor.red(color); val g = AColor.green(color); val b = AColor.blue(color)
    val v = toHsv(color)
    fun rgb(x: Int, y: Int, z: Int) = Color(AColor.rgb(x, y, z))
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        GradientSlider(tr("Merah"), "$r", r.toFloat(), 0f..255f, listOf(rgb(0, g, b), rgb(255, g, b))) { onColor(AColor.rgb(it.roundToInt(), g, b)) }
        GradientSlider(tr("Hijau"), "$g", g.toFloat(), 0f..255f, listOf(rgb(r, 0, b), rgb(r, 255, b))) { onColor(AColor.rgb(r, it.roundToInt(), b)) }
        GradientSlider(tr("Biru"), "$b", b.toFloat(), 0f..255f, listOf(rgb(r, g, 0), rgb(r, g, 255))) { onColor(AColor.rgb(r, g, it.roundToInt())) }
        Spacer(Modifier.height(4.dp))
        GradientSlider(tr("Rona"), "${hue.roundToInt()}°", hue, 0f..360f, HUES) { onHue(it); onColor(fromHsv(it, v[1], v[2])) }
        GradientSlider(tr("Saturasi"), "${(v[1] * 100).roundToInt()}%", v[1], 0f..1f, listOf(Color(fromHsv(hue, 0f, v[2])), Color(fromHsv(hue, 1f, v[2])))) { onColor(fromHsv(hue, it, v[2])) }
        GradientSlider(tr("Terang"), "${(v[2] * 100).roundToInt()}%", v[2], 0f..1f, listOf(Color.Black, Color(fromHsv(hue, v[1], 1f)))) { onColor(fromHsv(hue, v[1], it)) }
    }
}

/** Slider yang jalurnya memperlihatkan hasilnya. [checker] = jalur tembus pandang di atas kotak-kotak. */
@Composable
private fun GradientSlider(label: String?, value: String?, current: Float, range: ClosedFloatingPointRange<Float>, colors: List<Color>, checker: Boolean = false, onChange: (Float) -> Unit) {
    val emit by rememberUpdatedState(onChange)
    val span = range.endInclusive - range.start
    val name = label ?: tr("Rona")
    Column {
        if (label != null) Row(Modifier.padding(bottom = 4.dp)) {
            Text(label, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Text(value.orEmpty(), color = TextSecondary, fontSize = 13.sp)
        }
        Box(Modifier.fillMaxWidth().height(32.dp).semantics {
            contentDescription = name
            progressBarRangeInfo = ProgressBarRangeInfo(current, range)
            setProgress { v -> emit(v.coerceIn(range.start, range.endInclusive)); true }
        }.follow(Unit) { o, s -> val pad = s.height / 2f; emit(range.start + ((o.x - pad) / (s.width - 2 * pad)).coerceIn(0f, 1f) * span) }, contentAlignment = Alignment.Center) {
            if (checker) Checker(Modifier.fillMaxWidth().height(20.dp).clip(Radii.pill))
            Canvas(Modifier.fillMaxSize()) {
                val pad = size.height / 2f; val t = 20.dp.toPx()
                drawRoundRect(Brush.horizontalGradient(colors, pad, size.width - pad), Offset(0f, (size.height - t) / 2f), Size(size.width, t), CornerRadius(t / 2f))
                ring(Offset(pad + ((current - range.start) / span).coerceIn(0f, 1f) * (size.width - 2 * pad), size.height / 2f), 12.dp.toPx())
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Swatches(title: String, colors: List<Int>, selected: Int, onColor: (Int) -> Unit, action: (@Composable () -> Unit)? = null) {
    Column {
        Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            action?.invoke()
        }
        if (colors.isEmpty()) PanelNote(tr("Ketuk bintang untuk menyimpan warna yang sedang dipakai."))
        FlowRow { colors.forEach { c -> ColorDot(c, c == selected, size = 28.dp, footprint = 38.dp) { onColor(c) } } }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PaletteCard(p: SavedPalette, color: Int, active: Boolean, onColor: (Int) -> Unit, onActive: (String?) -> Unit, menu: List<ShelfOption>) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clip(Radii.button).background(if (active) AccentSelected else ChromeColor).border(if (active) 2.dp else 1.dp, if (active) Accent else ChromeBorder, Radii.button).padding(start = 8.dp, end = 4.dp, bottom = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(p.name, color = if (active) AccentStrong else TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 6.dp))
            CheckBadge(active, size = 20.dp)
            Box {
                IconBtn("dots", tr("Menu palet %1\$s", p.name), { open = true }, size = 44.dp, iconSize = 20.dp, tint = TextSecondary)
                IconMenu(open, listOf(ShelfOption("palette", tr("Tampilkan di bar alat"), selected = active) { onActive(if (active) null else p.id) }) + menu) { open = false }
            }
        }
        FlowRow { p.colors.forEach { c -> ColorDot(c, c == color, size = 28.dp, footprint = 38.dp) { onColor(c) } } }
    }
}

/** Palet yang sedang dipakai, melayang di atas kanvas di HP. */
@Composable
internal fun PaletteStrip(palette: SavedPalette, color: Int, onColor: (Int) -> Unit, modifier: Modifier = Modifier) {
    Pill(modifier) { palette.colors.take(12).forEach { c -> ColorDot(c, c == color, size = 26.dp, footprint = 38.dp) { onColor(c) } } }
}

// ================================================================ jendela referensi melayang (TL-07)

/**
 * Gambar acuan di atas kanvas: digeser dari pegangannya, dan warnanya bisa diambil dengan pipet. Muncul di sisi yang
 * tidak dipakai penggeser ukuran kuas: kanan, atau kiri kalau [left] (pengguna kidal).
 */
@Composable
internal fun ReferenceWindow(bitmap: Bitmap, top: Dp, side: Dp, left: Boolean, onPick: (Int) -> Unit, onClose: () -> Unit, onReplace: () -> Unit) {
    val density = LocalDensity.current
    val config = LocalConfiguration.current
    val most = with(density) { minOf(560.dp, (config.screenWidthDp - 24).dp).toPx() }; val least = with(density) { 248.dp.toPx() }
    val screen = with(density) { config.screenWidthDp.dp.toPx() }
    var width by remember { mutableFloatStateOf(with(density) { 280.dp.toPx() }.coerceIn(least, most)) }
    var x by remember { mutableFloatStateOf(with(density) { (side + 12.dp).toPx() }.let { if (left) it else screen - width - it }) }
    var y by remember { mutableFloatStateOf(with(density) { (top + 12.dp).toPx() }) }
    var picking by remember { mutableStateOf(false) }
    val pickNow by rememberUpdatedState(picking)
    val w = with(density) { width.toDp() }
    val limitX = screen - with(density) { 96.dp.toPx() }
    val limitY = with(density) { config.screenHeightDp.dp.toPx() } - with(density) { 96.dp.toPx() }
    /** Ukuran berubah dari tepi layar yang terdekat, jadi jendelanya tidak keluar layar. */
    fun resize(to: Float) { val w1 = to.coerceIn(least, most); if (x + width / 2 > screen / 2) x -= w1 - width; width = w1 }
    Column(Modifier.offset { IntOffset(x.coerceAtMost(limitX).roundToInt(), y.coerceAtMost(limitY).roundToInt()) }.size(w, w * (bitmap.height.toFloat() / bitmap.width) + 48.dp).floating(Radii.button).clip(Radii.button).solid()) {
        Row(Modifier.fillMaxWidth().height(48.dp).pointerInput(Unit) {
            detectDragGestures { change, drag -> change.consume(); x = (x + drag.x).coerceIn(-width * 0.5f, limitX); y = (y + drag.y).coerceIn(0f, limitY) }
        }.padding(start = 10.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(ToolIcons.of("grip"), tr("Geser gambar acuan"), Modifier.size(20.dp), tint = TextSecondary)
            Spacer(Modifier.weight(1f))
            IconBtn("eyedropper", tr("Ambil warna dari gambar"), { picking = !picking }, selected = picking, size = 42.dp, iconSize = 20.dp)
            IconBtn("minus", tr("Perkecil"), { resize(width / 1.25f) }, size = 42.dp, iconSize = 20.dp, enabled = width > least + 1f)
            IconBtn("add", tr("Perbesar"), { resize(width * 1.25f) }, size = 42.dp, iconSize = 20.dp, enabled = width < most - 1f)
            IconBtn("image", tr("Ganti gambar"), onReplace, size = 42.dp, iconSize = 20.dp)
            IconBtn("close", tr("Tutup"), onClose, size = 42.dp, iconSize = 20.dp)
        }
        Image(bitmap.asImageBitmap(), tr("Gambar acuan"), Modifier.fillMaxSize().pointerInput(bitmap) {
            detectTapGestures { o ->
                if (!pickNow) return@detectTapGestures
                val bx = (o.x / size.width * bitmap.width).toInt().coerceIn(0, bitmap.width - 1)
                val by = (o.y / size.height * bitmap.height).toInt().coerceIn(0, bitmap.height - 1)
                onPick(bitmap.getPixel(bx, by) or 0xFF000000.toInt())
            }
        }, contentScale = ContentScale.FillBounds)
    }
}
