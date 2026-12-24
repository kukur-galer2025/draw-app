package com.drawpaint.app.ui

import com.drawpaint.app.tr
import android.graphics.Bitmap
import android.graphics.Color as AColor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.data.Harmony
import com.drawpaint.app.data.PaletteTools
import com.drawpaint.app.data.SavedPalette
import java.util.UUID
import kotlin.math.roundToInt

private enum class ColorTab(val label: String) { WHEEL(tr("Kotak warna")), SLIDERS("Slider"), HARMONY(tr("Harmoni")), PALETTE(tr("Palet")) }

/** CL-01..CL-08: pemilih warna, slider RGB/HSL, harmoni, dan palet. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColorPanel(
    color: Int,
    recent: List<Int>,
    palettes: List<SavedPalette>,
    activePaletteId: String?,
    onColor: (Int) -> Unit,
    onPalettes: (List<SavedPalette>) -> Unit,
    onActivePalette: (String?) -> Unit,
    onPaletteFromImage: () -> Unit,
    onImportPalette: () -> Unit,
    onExportPalette: (SavedPalette) -> Unit,
) {
    var tab by remember { mutableStateOf(ColorTab.WHEEL) }
    var naming by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<SavedPalette?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle(tr("Warna"))
            Box(Modifier.padding(start = 10.dp, bottom = 8.dp).size(28.dp).clip(RoundedCornerShape(6.dp)).background(Color(color)).border(1.dp, ControlBorder, RoundedCornerShape(6.dp)))
            Text("#" + hexOf(color), color = TextSecondary, fontSize = 12.sp, modifier = Modifier.padding(start = 8.dp, bottom = 8.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ColorTab.entries.forEach { t -> ToolButton(t.label, Modifier.weight(1f), selected = tab == t) { tab = t } }
        }
        when (tab) {
            ColorTab.WHEEL -> ColorPicker(color, recent, onColor)
            ColorTab.SLIDERS -> ColorSliders(color, onColor)
            ColorTab.HARMONY -> Harmony.entries.forEach { h ->
                Text(h.label, color = TextPrimary, fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PaletteTools.harmony(color, h).forEach { c -> Swatch(c, c == color, 36.dp) { onColor(c) } }
                }
            }
            ColorTab.PALETTE -> {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ToolButton(tr("+ Palet baru")) { naming = true }
                    ToolButton(tr("Dari foto")) { onPaletteFromImage() }
                    ToolButton(tr("Impor .gpl/.aco")) { onImportPalette() }
                }
                if (palettes.isEmpty()) Text(tr("Belum ada palet. Buat baru, ambil dari foto referensi, atau impor dari Krita/GIMP/Photoshop."), color = TextSecondary, fontSize = 12.sp)
                palettes.forEach { p ->
                    val active = p.id == activePaletteId
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (active) ChromeRaised else Color.Transparent)
                            .border(1.dp, if (active) Accent else ChromeBorder, RoundedCornerShape(10.dp)).padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(p.name, color = TextPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                            Text(tr("%1\$s warna", p.colors.size), color = TextSecondary, fontSize = 11.sp)
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            p.colors.forEach { c -> Swatch(c, c == color, 30.dp) { onColor(c); onActivePalette(p.id) } }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            ToolButton(tr("+ Warna ini")) { onPalettes(palettes.map { if (it.id == p.id) it.copy(colors = (it.colors + color).distinct()) else it }) }
                            ToolButton(tr("- Warna ini"), enabled = color in p.colors) { onPalettes(palettes.map { if (it.id == p.id) it.copy(colors = it.colors - color) else it }) }
                            ToolButton(tr("Nama")) { renaming = p }
                            ToolButton(tr("Ekspor")) { onExportPalette(p) }
                            ToolButton(tr("Hapus")) { onPalettes(palettes.filter { it.id != p.id }) }
                        }
                    }
                }
            }
        }
    }
    if (naming) {
        TextInputDialog(tr("Nama palet"), tr("Palet %1\$s", palettes.size + 1), onDismiss = { naming = false }) { name ->
            val p = SavedPalette(UUID.randomUUID().toString(), name, listOf(color))
            onPalettes(palettes + p); onActivePalette(p.id); naming = false
        }
    }
    renaming?.let { p ->
        TextInputDialog(tr("Nama palet"), p.name, onDismiss = { renaming = null }) { name ->
            onPalettes(palettes.map { if (it.id == p.id) it.copy(name = name) else it }); renaming = null
        }
    }
}

@Composable
private fun ColorSliders(color: Int, onColor: (Int) -> Unit) {
    val r = AColor.red(color); val g = AColor.green(color); val b = AColor.blue(color)
    val hsl = FloatArray(3)
    androidx.core.graphics.ColorUtils.colorToHSL(color, hsl)
    Column {
        SubTitle("RGB")
        LabeledSlider(tr("Merah"), "$r", r.toFloat(), 0f..255f) { onColor(AColor.rgb(it.roundToInt(), g, b)) }
        LabeledSlider(tr("Hijau"), "$g", g.toFloat(), 0f..255f) { onColor(AColor.rgb(r, it.roundToInt(), b)) }
        LabeledSlider(tr("Biru"), "$b", b.toFloat(), 0f..255f) { onColor(AColor.rgb(r, g, it.roundToInt())) }
        SubTitle("HSL")
        LabeledSlider("Hue", "${hsl[0].roundToInt()}°", hsl[0], 0f..360f) { onColor(androidx.core.graphics.ColorUtils.HSLToColor(floatArrayOf(it, hsl[1], hsl[2]))) }
        LabeledSlider(tr("Saturasi"), "${(hsl[1] * 100).roundToInt()}%", hsl[1], 0f..1f) { onColor(androidx.core.graphics.ColorUtils.HSLToColor(floatArrayOf(hsl[0], it, hsl[2]))) }
        LabeledSlider("Lightness", "${(hsl[2] * 100).roundToInt()}%", hsl[2], 0f..1f) { onColor(androidx.core.graphics.ColorUtils.HSLToColor(floatArrayOf(hsl[0], hsl[1], it))) }
    }
}

/** Strip palet aktif yang selalu terlihat di atas canvas. */
@Composable
fun PaletteStrip(palette: SavedPalette?, color: Int, onColor: (Int) -> Unit, modifier: Modifier = Modifier) {
    if (palette == null || palette.colors.isEmpty()) return
    Row(
        modifier.clip(RoundedCornerShape(20.dp)).background(ChromeColor.copy(alpha = 0.9f)).padding(6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) { palette.colors.take(16).forEach { c -> Swatch(c, c == color, 26.dp) { onColor(c) } } }
}

// ================================================================ jendela referensi melayang (TL-07)

@Composable
fun ReferenceWindow(
    bitmap: Bitmap,
    onPick: (Int) -> Unit,
    onClose: () -> Unit,
    onReplace: () -> Unit,
) {
    val density = LocalDensity.current
    var x by remember { mutableFloatStateOf(with(density) { 120.dp.toPx() }) }
    var y by remember { mutableFloatStateOf(with(density) { 80.dp.toPx() }) }
    var width by remember { mutableFloatStateOf(with(density) { 260.dp.toPx() }) }
    var picking by remember { mutableStateOf(false) }
    val pickNow by rememberUpdatedState(picking)
    val aspect = bitmap.height.toFloat() / bitmap.width
    val wDp = with(density) { width.toDp() }
    Column(
        Modifier.offset { IntOffset(x.roundToInt(), y.roundToInt()) }.size(wDp, wDp * aspect + 44.dp)
            .clip(RoundedCornerShape(12.dp)).background(ChromeColor).border(1.dp, ChromeBorder, RoundedCornerShape(12.dp)),
    ) {
        Row(
            Modifier.fillMaxWidth().background(ChromeRaised).pointerInput(Unit) {
                detectDragGestures { change, drag -> change.consume(); x += drag.x; y += drag.y }
            }.padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(tr("Referensi"), color = TextPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f))
            SmallButton(if (picking) tr("Pipet ✓") else tr("Pipet"), picking) { picking = !picking }
            SmallButton("−", false) { width = (width * 0.8f).coerceAtLeast(with(density) { 140.dp.toPx() }) }
            SmallButton("+", false) { width = (width * 1.25f).coerceAtMost(with(density) { 700.dp.toPx() }) }
            SmallButton(tr("Ganti"), false, onReplace)
            SmallButton("×", false, onClose)
        }
        Box(Modifier.fillMaxSize().pointerInput(bitmap) {
            detectTapGestures { o ->
                if (!pickNow) return@detectTapGestures
                val bx = (o.x / size.width * bitmap.width).toInt().coerceIn(0, bitmap.width - 1)
                val by = (o.y / size.height * bitmap.height).toInt().coerceIn(0, bitmap.height - 1)
                onPick(bitmap.getPixel(bx, by) or 0xFF000000.toInt())
            }
        }) {
            Image(bitmap.asImageBitmap(), null, contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun SmallButton(label: String, on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(6.dp)).background(if (on) AccentSelected else ChromeColor)
            .clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 8.dp),
    ) { Text(label, color = TextPrimary, fontSize = 11.sp) }
}
