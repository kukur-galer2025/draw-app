package com.drawpaint.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.engine.BrushPresets
import com.drawpaint.app.tr
import kotlin.math.abs

/** Menu yang terbuka di dekat tombolnya. */
internal enum class MenuKind { IMPORT, EXPORT }

/** Satu tombol editor. Ikonnya diambil dari [ToolIcons] dengan [id]. */
internal class Action(
    val id: String,
    val label: String,
    val enabled: Boolean = true,
    val selected: Boolean = false,
    val colorDot: Int? = null,
    val menu: MenuKind? = null,
    val tint: Color? = null,
    val onClick: () -> Unit,
)

/**
 * Pembagian tombol editor (tanpa UI, supaya bisa dites): yang selalu dipakai di bar atas, alat tulis di rail sebanyak
 * yang muat, sisanya berkelompok di "Lainnya". Tidak ada tombol yang hilang dan rail tidak perlu digulir.
 */
internal object ToolLayout {
    /** [top] bar atas kanan, [tools] rail/bar bawah, [more] kelompok (judul, id) di panel Lainnya. */
    data class Split(val top: List<String>, val tools: List<String>, val more: List<Pair<String, List<String>>>)

    private val TOP_WIDE = listOf("undo", "redo", "record", "search", "comments", "import", "export", "share", "settings")
    private val TOP_NARROW = listOf("undo", "redo", "share")
    private val TOP_PHONE = listOf("undo", "redo", "record", "share")

    /** Alat yang mengubah cara pen bekerja; yang sedang dipakai selalu terlihat di rail. */
    val DRAW_TOOLS = setOf(
        "pen", "pencil", "brushpen", "highlighter", "brush", "eraser", "smudge", "blur", "eyedropper", "select", "transform",
        "fill", "gradient", "shape", "liquify", "vector",
    )

    fun groups(): List<Pair<String, List<String>>> = listOf(
        tr("Alat") to listOf("pen", "pencil", "brushpen", "highlighter", "brush", "eraser", "color", "select", "shape", "text", "transform",
            "eyedropper", "smudge", "blur", "fill", "gradient", "liquify", "vector", "guides", "adjust", "layers"),
        tr("Sisipkan") to listOf("paste", "image", "stickers", "import", "reference"),
        tr("Belajar") to listOf("record", "cards", "tape", "focus", "totext", "search"),
        tr("Tampilan halaman") to listOf("pages", "zoombox", "split"),
        tr("Bagikan & simpan") to listOf("share", "comments", "export", "settings"),
    )

    /**
     * [toolbar] = urutan pilihan pengguna, [available] = semua aksi mode ini, [slots] = jumlah alat yang muat (tanpa
     * tombol Lainnya), [active] = alat yang sedang dipakai, [roomy] = HP yang cukup lebar untuk tombol Rekam di atas.
     */
    fun split(toolbar: List<String>, available: List<String>, wide: Boolean, slots: Int, active: String?, roomy: Boolean = false): Split {
        val top = (if (wide) TOP_WIDE else if (roomy) TOP_PHONE else TOP_NARROW).filter { it in available }
        val fixed = top.toSet() + "gallery"
        val wanted = toolbar.filter { it in available && it !in fixed && it != "pages" }
        var tools = wanted.take(slots.coerceAtLeast(1))
        // Di HP kecil pun penghapus selalu tampil: alat paling belakang yang mengalah.
        if ("eraser" in wanted && "eraser" !in tools && tools.size > 1) tools = tools.dropLast(1) + "eraser"
        if (active != null && active in available && active in DRAW_TOOLS && active !in tools) {
            // Penghapus tidak pernah tergusur: alat lain yang paling belakang yang mengalah.
            val out = tools.lastOrNull { it != "eraser" }
            tools = if (tools.size == 1 || out == null) listOf(active) else (tools - out) + active
        }
        val shown = fixed + tools
        val more = groups().map { (name, ids) -> name to ids.filter { it in available && it !in shown } }.filter { it.second.isNotEmpty() }
        return Split(top, tools, more)
    }

    /** Geser [id] melewati satu tombol yang terlihat di daftar pengaturan ([hidden] dilompati). */
    fun move(toolbar: List<String>, id: String, delta: Int, hidden: Set<String>): List<String> {
        val i = toolbar.indexOf(id)
        var j = i + delta
        while (j in toolbar.indices && toolbar[j] in hidden) j += delta
        if (i < 0 || j !in toolbar.indices) return toolbar
        return toolbar.toMutableList().also { it.add(j, it.removeAt(i)) }
    }
}

/** Tombol ikon 44 dp tanpa teks (bar atas). [label] dibacakan pembaca layar. */
@Composable
internal fun IconAction(icon: String, label: String, enabled: Boolean = true, selected: Boolean = false, tint: Color? = null, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(if (selected) AccentSelected else Color.Transparent)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label; this.selected = selected },
        contentAlignment = Alignment.Center,
    ) {
        Icon(ToolIcons.of(icon), null, Modifier.size(24.dp), tint = if (!enabled) TextDisabled else tint ?: if (selected) Accent else TextPrimary)
    }
}

/** Tombol alat: ikon dengan nama di bawahnya. */
@Composable
internal fun ToolTile(a: Action, modifier: Modifier = Modifier, height: Dp = 56.dp, maxLines: Int = 1, raised: Boolean = false) {
    Column(
        modifier.height(height).clip(RoundedCornerShape(12.dp))
            .background(if (a.selected) AccentSelected else if (raised) ChromeRaised else Color.Transparent)
            .clickable(enabled = a.enabled, role = Role.Button, onClick = a.onClick)
            .semantics { selected = a.selected }.padding(horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        val fg = if (!a.enabled) TextDisabled else if (a.selected) AccentStrong else TextPrimary
        if (a.colorDot != null) Box(Modifier.size(24.dp).clip(CircleShape).background(Color(a.colorDot)).border(2.dp, TextPrimary, CircleShape))
        else Icon(ToolIcons.of(a.id), null, Modifier.size(24.dp), tint = a.tint ?: fg)
        // Ruangnya tetap (seperti bar navigasi Android): huruf sistem yang sangat besar dibatasi supaya nama alat tidak terpotong.
        // Ikonnya tetap jelas dan nama lengkapnya dibacakan pembaca layar.
        val cap = ((if (maxLines == 1) 1.04f else 1.15f) / LocalDensity.current.fontScale).coerceAtMost(1f)
        Text(a.label, color = fg, fontSize = (if ((if (maxLines == 1) a.label.length else a.label.split(' ').maxOf { it.length }) > 11) 10.sp else 11.sp) * cap, lineHeight = 13.sp * cap, letterSpacing = 0.sp, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center, fontWeight = if (a.selected) FontWeight.SemiBold else FontWeight.Normal, modifier = Modifier.padding(top = 3.dp))
    }
}

/** Bar atas editor: kembali, judul, navigasi halaman, lalu tombol yang sering dipakai. */
@Composable
internal fun EditorTopBar(
    title: String,
    backLabel: String,
    onBack: () -> Unit,
    wide: Boolean,
    pageNav: (@Composable () -> Unit)?,
    status: (@Composable () -> Unit)?,
    actions: @Composable RowScope.() -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().background(ChromeColor).height(52.dp).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        IconAction("back", backLabel, onClick = onBack)
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (wide || pageNav == null) Text(title, color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 4.dp).weight(1f, fill = false))
            pageNav?.invoke()
            if (wide) status?.invoke()
        }
        actions()
    }
}

/** ‹ 2 / 5 ›; di halaman terakhir panah kanan menjadi tombol tambah halaman. */
@Composable
internal fun PageNav(index: Int, count: Int, canAdd: Boolean, onPrev: () -> Unit, onNext: () -> Unit, onAdd: () -> Unit, onOpenPages: () -> Unit) {
    Row(Modifier.clip(RoundedCornerShape(12.dp)).background(ChromeRaised), verticalAlignment = Alignment.CenterVertically) {
        IconAction("prev", tr("Halaman sebelumnya"), enabled = index > 0, onClick = onPrev)
        val label = tr("Halaman %1\$s dari %2\$s. Ketuk untuk melihat semua halaman", index + 1, count)
        Box(Modifier.height(44.dp).widthIn(min = 48.dp).clickable(onClick = onOpenPages).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
            Text("${index + 1} / $count", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        }
        if (index < count - 1) IconAction("next", tr("Halaman berikutnya"), onClick = onNext)
        else IconAction("add", tr("Tambah halaman"), enabled = canAdd, tint = if (canAdd) Accent else null, onClick = onAdd)
    }
}

/** Isi panel "Lainnya": semua tombol yang tidak muat, dikelompokkan. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MorePanel(groups: List<Pair<String, List<Action>>>) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        groups.forEach { (name, actions) ->
            Column {
                Text(name, color = TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(bottom = 8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), maxItemsInEachRow = 4) {
                    actions.forEach { ToolTile(it, Modifier.weight(1f), height = 68.dp, maxLines = 2, raised = true) }
                    // Baris terakhir tetap rata kiri dengan lebar tombol yang sama.
                    repeat((4 - actions.size % 4) % 4) { Box(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** Pilihan cepat pen catatan: tiga tebal garis dan warna yang paling sering dipakai. */
internal object QuickPen {
    /** Tebal garis (mm) untuk tiap pen. */
    fun widths(brushId: String): List<Float> = when (brushId) {
        BrushPresets.highlighter.id -> listOf(3f, 5f, 8f)
        BrushPresets.noteBrushPen.id -> listOf(1f, 1.8f, 3f)
        BrushPresets.notePencil.id -> listOf(0.3f, 0.5f, 0.9f)
        else -> listOf(0.3f, 0.6f, 1f)
    }

    fun isQuick(brushId: String) = brushId == BrushPresets.highlighter.id || BrushPresets.notePens.any { it.id == brushId }

    /** Warna tombol: palet aktif pengguna, warna stabilo, atau warna tinta dasar yang terbaca di kertas [ink]. */
    fun colors(brushId: String, ink: Int, palette: List<Int>): List<Int> = when {
        brushId == BrushPresets.highlighter.id -> BrushPresets.highlightColors
        palette.isNotEmpty() -> palette.take(8)
        else -> (listOf(ink) + listOf(0xFF1E88E5, 0xFFE53935, 0xFF43A047, 0xFFFB8C00, 0xFF8E24AA).map { it.toInt() }).distinct()
    }

    fun selectedWidth(widths: List<Float>, mm: Float): Int = widths.indexOfFirst { abs(it - mm) <= it * 0.12f }
}

/** Yang bisa dilakukan pada area terpilih, langsung di atas kanvas (tanpa membuka panel). */
@Composable
internal fun SelectionBar(actions: List<Action>, modifier: Modifier = Modifier) {
    Row(
        modifier.clip(RoundedCornerShape(18.dp)).background(Overlay).horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { actions.forEach { ToolTile(it, Modifier.width(64.dp), height = 50.dp) } }
}

@Composable
internal fun QuickPenBar(
    brushId: String, sizeMm: Float, color: Int, ink: Int, palette: List<Int>,
    onWidth: (Float) -> Unit, onColor: (Int) -> Unit, onMoreColors: () -> Unit, onOptions: () -> Unit, modifier: Modifier = Modifier,
) {
    val widths = QuickPen.widths(brushId)
    val active = QuickPen.selectedWidth(widths, sizeMm)
    Row(
        modifier.clip(RoundedCornerShape(26.dp)).background(Overlay).horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        widths.forEachIndexed { i, w ->
            val label = tr("Tebal %1\$s mm", formatMm(w))
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(if (i == active) AccentSelected else Color.Transparent)
                    .clickable { onWidth(w) }.semantics { contentDescription = label; selected = i == active },
                contentAlignment = Alignment.Center,
            ) { Box(Modifier.width(22.dp).height((3 + i * 4).dp).clip(CircleShape).background(TextPrimary)) }
        }
        val sizeText = tr("%1\$s mm", formatMm(sizeMm))
        val more = tr("Atur pen")
        Box(Modifier.height(44.dp).widthIn(min = 52.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = onOptions).semantics { contentDescription = more },
            contentAlignment = Alignment.Center) {
            Text(sizeText, color = if (active < 0) Accent else TextSecondary, fontSize = 12.sp)
        }
        Box(Modifier.padding(horizontal = 4.dp).width(1.dp).height(28.dp).background(ControlBorder))
        QuickPen.colors(brushId, ink, palette).forEach { c ->
            val on = c == color
            Box(Modifier.size(40.dp).clip(CircleShape).clickable { onColor(c) }.semantics { selected = on; contentDescription = colorName(c) }, contentAlignment = Alignment.Center) {
                if (on) Box(Modifier.size(34.dp).border(2.5.dp, TextPrimary, CircleShape))
                Box(Modifier.size(if (on) 24.dp else 28.dp).clip(CircleShape).background(Color(c)).border(1.dp, ControlBorder, CircleShape))
            }
        }
        val pick = tr("Warna lain")
        Box(Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onMoreColors).semantics { contentDescription = pick }, contentAlignment = Alignment.Center) {
            Box(Modifier.size(28.dp).clip(CircleShape).background(Brush.sweepGradient(
                listOf(Color(0xFFE53935), Color(0xFFFDD835), Color(0xFF43A047), Color(0xFF1E88E5), Color(0xFF8E24AA), Color(0xFFE53935)))))
        }
    }
}

internal fun formatMm(v: Float): String =
    String.format(com.drawpaint.app.I18n.locale, if (v >= 9.95f) "%.0f" else "%.1f", v)

/** Nama warna untuk pembaca layar ("Biru"), dikira dari rona dan kecerahannya. */
internal fun colorName(c: Int): String {
    val r = (c shr 16 and 255) / 255f; val g = (c shr 8 and 255) / 255f; val b = (c and 255) / 255f
    val max = maxOf(r, g, b); val min = minOf(r, g, b); val d = max - min
    if (max < 0.2f) return tr("Hitam")
    if (d < 0.1f) return if (max > 0.92f) tr("Putih") else tr("Abu-abu")
    val hue = 60f * when (max) { r -> ((g - b) / d + 6f) % 6f; g -> (b - r) / d + 2f; else -> (r - g) / d + 4f }
    return when {
        hue < 15f || hue >= 340f -> tr("Merah")
        hue < 42f -> if (max < 0.65f) tr("Cokelat") else tr("Oranye")
        hue < 70f -> tr("Kuning")
        hue < 165f -> tr("Hijau")
        hue < 195f -> tr("Biru muda")
        hue < 255f -> tr("Biru")
        hue < 300f -> tr("Ungu")
        else -> tr("Merah muda")
    }
}
