package com.drawpaint.app.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.I18n
import com.drawpaint.app.data.Dock
import com.drawpaint.app.data.Workspace
import com.drawpaint.app.engine.BrushSettings
import com.drawpaint.app.engine.PaintEngine
import com.drawpaint.app.engine.SelectShape
import com.drawpaint.app.tr

// Kerangka layar tulis: bar yang melayang di atas kanvas, bar bawah HP, dan kartu panel. Isinya diatur EditorScreen.

/** Bar alat dan pilihan alat yang sedang dipakai, melayang di tepi kanvas menurut [plan]. */
@Composable
internal fun BoxScope.FloatingBars(plan: BarPlan, tools: List<Action>, options: (@Composable () -> Unit)?) {
    val edge = BarPlan.EDGE.dp
    val run: @Composable () -> Unit = { ToolRun(tools, plan.dock.vertical, labels = false) }
    when {
        plan.dock.vertical -> {
            val right = plan.dock == Dock.RIGHT
            Pill(Modifier.align(if (right) Alignment.CenterEnd else Alignment.CenterStart).padding(edge), vertical = true, content = run)
            options?.let { Pill(Modifier.align(Alignment.TopCenter).padding(top = edge, start = if (right) edge else plan.side.dp, end = if (right) plan.side.dp else edge), content = it) }
        }
        // Tepi kiri bar alat tetap: tombolnya tidak bergeser saat pilihan alat di sebelahnya berganti panjang.
        plan.beside -> Row(
            Modifier.align(if (plan.dock == Dock.TOP) Alignment.TopStart else Alignment.BottomStart).padding(start = plan.start.dp, top = edge, bottom = edge, end = edge),
            horizontalArrangement = Arrangement.spacedBy(edge),
        ) {
            Pill(content = run)
            options?.let { Pill(Modifier.weight(1f, fill = false), content = it) }
        }
        else -> Column(
            Modifier.align(if (plan.dock == Dock.TOP) Alignment.TopCenter else Alignment.BottomCenter).padding(edge),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(edge),
        ) {
            if (plan.dock == Dock.TOP) Pill(content = run)
            options?.let { Pill(content = it) }
            if (plan.dock != Dock.TOP) Pill(content = run)
        }
    }
}

/** Bar bawah HP: pilihan alat di atas, alat di bawahnya. [slide] = pilihannya digulir ke samping. */
@Composable
internal fun PhoneBar(tools: List<Action>, slide: Boolean, options: @Composable RowScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().background(ChromeColor).solid()) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(ChromeBorder))
        // Pilihan alat lain dibaca dari awal lagi.
        val scroll = remember(slide, tools.firstOrNull { it.selected }?.id) { ScrollState(0) }
        Box {
            Row(Modifier.fillMaxWidth().height(50.dp).then(if (slide) Modifier.horizontalScroll(scroll) else Modifier).padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp), content = options)
            // Tepinya memudar selama masih ada yang tersembunyi di sana.
            if (slide && scroll.canScrollForward) Box(Modifier.align(Alignment.CenterEnd).width(28.dp).height(50.dp).background(Brush.horizontalGradient(listOf(ChromeColor.copy(alpha = 0f), ChromeColor))))
            if (slide && scroll.canScrollBackward) Box(Modifier.align(Alignment.CenterStart).width(28.dp).height(50.dp).background(Brush.horizontalGradient(listOf(ChromeColor, ChromeColor.copy(alpha = 0f)))))
        }
        Row(Modifier.fillMaxWidth().height(54.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            tools.forEach { a -> Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { ToolItem(a) } }
        }
    }
}

/** Kartu panel di tepi kanvas. Judul dan tombol tutupnya tetap di tempat saat isinya digulir. */
@Composable
internal fun PanelCard(title: String, key: Any, onClose: (() -> Unit)?, modifier: Modifier = Modifier, scrolls: Boolean = true, content: @Composable () -> Unit) {
    Column(modifier.floating(Radii.card).clip(Radii.card).solid()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).semantics { heading() })
            if (onClose != null) IconBtn("close", tr("Tutup panel"), onClose, size = 44.dp, iconSize = 20.dp, tint = TextSecondary)
        }
        if (!scrolls) { Box(Modifier.weight(1f, fill = false).padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) { content() }; return@Column }
        val scroll = remember(key) { ScrollState(0) }
        Box(Modifier.weight(1f, fill = false)) {
            Column(Modifier.verticalScroll(scroll).padding(start = 16.dp, end = 16.dp, bottom = 16.dp, top = 2.dp)) { content() }
            if (scroll.value > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(ChromeBorder))
            // Tepi bawah memudar selama isinya masih bisa digulir.
            if (scroll.canScrollForward) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(36.dp)
                .background(Brush.verticalGradient(listOf(ChromeColor.copy(alpha = 0f), ChromeColor))))
        }
    }
}

/** Satu baris di panel Sisipkan atau Ekspor. */
internal class MenuItem(val icon: String, val label: String, val note: String? = null, val onClick: () -> Unit)

/** Daftar tindakan berkelompok di dalam panel. */
@Composable
internal fun MenuPanel(groups: List<Pair<String?, List<MenuItem>>>) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        groups.filter { it.second.isNotEmpty() }.forEach { (title, items) ->
            SettingGroup(title) {
                items.forEachIndexed { i, m ->
                    if (i > 0) RowDivider()
                    LinkRow(m.label, m.onClick, m.note, icon = m.icon, trailing = null)
                }
            }
        }
    }
}

/** Susunan alat yang disimpan: isi bar alat, kuas, dan alat bantunya sekaligus. */
@Composable
internal fun PresetPanel(presets: List<Workspace>, onApply: (Workspace) -> Unit, onDelete: (Workspace) -> Unit, onSave: (String) -> Unit) {
    var naming by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        PanelNote(tr("Simpan isi bar alat, kuas, dan alat bantu yang sedang dipakai, lalu panggil lagi untuk jenis gambar yang sama."))
        if (presets.isNotEmpty()) SettingGroup(null) {
            presets.forEachIndexed { i, w ->
                if (i > 0) RowDivider()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { LinkRow(w.name, { onApply(w) }, icon = "grid", trailing = null) }
                    IconBtn("delete", tr("Hapus %1\$s", w.name), { onDelete(w) }, size = 44.dp, iconSize = 20.dp, tint = TextSecondary)
                }
            }
        }
        AppButton(tr("Simpan susunan sekarang"), { naming = true }, Modifier.fillMaxWidth(), ButtonKind.SOFT, "add", height = 44.dp)
    }
    if (naming) NameSheet(tr("Simpan susunan"), "", tr("Simpan"), { naming = false }, tr("Nama susunan"), max = 30) { naming = false; onSave(it) }
}

/** Pemberitahuan singkat di atas kanvas dengan tindakannya. */
@Composable
internal fun Banner(text: String, modifier: Modifier = Modifier, icon: String? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.widthIn(max = 560.dp).floating(Radii.button).clip(Radii.button).solid().heightIn(min = 48.dp).padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (icon != null) Icon(ToolIcons.of(icon), null, Modifier.size(20.dp), tint = Accent)
        Text(text, color = TextPrimary, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.weight(1f, fill = false).padding(end = 8.dp))
        actions()
    }
}

/** Pekerjaan yang membuat pengguna menunggu. */
@Composable
internal fun BusyCard(text: String, modifier: Modifier = Modifier) {
    Row(modifier.floating(Radii.button).clip(Radii.button).solid().padding(horizontal = 20.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        CircularProgressIndicator(Modifier.size(20.dp), color = Accent, strokeWidth = 2.dp)
        Text(text, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

/** Kartu pengaturan sementara di bawah kanvas: memasang gambar, memindahkan pilihan. */
@Composable
internal fun FloatingCard(modifier: Modifier, content: @Composable () -> Unit) {
    Column(modifier.widthIn(max = 560.dp).floating(Radii.card).clip(Radii.card).solid().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
}

// ================================================================ pilihan alat

/** Ukuran dan kekuatan kuas lukis di sisi kanvas (tablet). */
@Composable
internal fun SideSliders(modifier: Modifier, brush: BrushSettings, onChange: (BrushSettings) -> Unit) {
    Column(modifier.floating(Radii.card).clip(Radii.card).solid().padding(horizontal = 8.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        VerticalSlider(sizeToSlider(brush.size), { onChange(brush.copy(size = sliderToSize(it))) }, "${brush.size.toInt()} px")
        VerticalSlider(brush.flow, { onChange(brush.copy(flow = it.coerceAtLeast(0.02f))) }, "${(brush.flow * 100).toInt()}%")
    }
}

/** Yang sama di bar bawah HP. */
@Composable
internal fun RowScope.RowSliders(brush: BrushSettings, onChange: (BrushSettings) -> Unit) {
    AppSlider(sizeToSlider(brush.size), { onChange(brush.copy(size = sliderToSize(it))) }, Modifier.weight(1f), label = tr("Ukuran"))
    Text("${brush.size.toInt()} px", color = TextSecondary, fontSize = 11.sp, maxLines = 1, modifier = Modifier.width(44.dp).padding(start = 4.dp))
    AppSlider(brush.flow, { onChange(brush.copy(flow = it.coerceAtLeast(0.02f))) }, Modifier.weight(1f), label = tr("Kekuatan"))
    Text("${(brush.flow * 100).toInt()}%", color = TextSecondary, fontSize = 11.sp, maxLines = 1, modifier = Modifier.width(38.dp).padding(start = 4.dp))
}

/** Kuas lukis: nama kuas, warna yang dipakai, dan warna lain yang siap dipakai. */
@Composable
internal fun PaintOptions(color: Int, colors: List<Int>, onColor: (Int) -> Unit, onPalette: () -> Unit, paletteOpen: Boolean) {
    if (color !in colors) ColorDot(color, true, size = 26.dp, footprint = 38.dp, onClick = onPalette)
    colors.forEach { c -> ColorDot(c, c == color, size = 26.dp, footprint = 38.dp) { onColor(c) } }
    IconAction("palette", tr("Warna lain"), selected = paletteOpen, onClick = onPalette)
}

@Composable
internal fun SelectOptions(shape: SelectShape, all: Boolean, hint: String, words: Boolean?, onWords: () -> Unit, onShape: (SelectShape) -> Unit) {
    val shown = if (all) SelectShape.entries else listOf(SelectShape.LASSO, SelectShape.RECT)
    shown.forEach { s -> MiniChoice(s.label, s == shape && words != true) { onShape(s) } }
    // Hanya di halaman yang berisi teks dokumen.
    if (words != null) MiniChoice(tr("Teks"), words, onClick = onWords)
    if (!all) { ToolDivider(false); OptionHint(hint) }
}

@Composable
internal fun LaserOptions(color: Int, onColor: (Int) -> Unit) {
    LASER_COLORS.forEach { c -> ColorDot(c, c == color, size = 26.dp, footprint = 40.dp) { onColor(c) } }
    ToolDivider(false)
    OptionHint(tr("Jejaknya hilang sendiri dan tidak tersimpan"))
}

@Composable
internal fun HandOptions(locked: Boolean, onFit: () -> Unit, onWidth: () -> Unit, onActual: () -> Unit, onLock: (Boolean) -> Unit) {
    IconAction("fit", tr("Halaman penuh"), onClick = onFit)
    IconAction("fit_width", tr("Selebar layar"), onClick = onWidth)
    MiniChoice("100%", false, onClick = onActual)
    ToolDivider(false)
    MiniChoice(tr("Kunci zoom"), locked, icon = "lock") { onLock(!locked) }
}

// ================================================================ ukuran

internal val TOP_BAR = 55.dp
internal val TOP_BAR_PHONE = 51.dp
internal val PHONE_BAR = 105.dp

/** Jarak dari keempat tepi layar. */
internal data class Edges(val start: Dp, val top: Dp, val end: Dp, val bottom: Dp) {
    companion object { val None = Edges(0.dp, 0.dp, 0.dp, 0.dp) }
}

internal fun Modifier.inside(e: Edges) = padding(e.start, e.top, e.end, e.bottom)

/** Waktu dari sentuhan sampai perintah gambar dikirim ke GPU; tidak termasuk waktu layar menampilkannya. */
@Composable
internal fun LatencyText(engine: PaintEngine?, modifier: Modifier) {
    val ms = engine?.latencyMs?.collectAsState()?.value ?: 0f
    Text(
        if (ms <= 0f) tr("Jeda input: -") else tr("Jeda input ke GPU: %1\$s ms", String.format(I18n.locale, "%.1f", ms)), color = TextSecondary, fontSize = 12.sp,
        modifier = modifier.floating(Radii.small).clip(Radii.small).padding(horizontal = 10.dp, vertical = 6.dp),
    )
}
