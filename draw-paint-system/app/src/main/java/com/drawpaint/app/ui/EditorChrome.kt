package com.drawpaint.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.data.Dock
import com.drawpaint.app.data.cloud.SyncState
import com.drawpaint.app.data.cloud.SyncStatus
import com.drawpaint.app.tr
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Satu tombol editor. Ikonnya diambil dari [ToolIcons] dengan [id]. */
internal class Action(
    val id: String,
    val label: String,
    val enabled: Boolean = true,
    val selected: Boolean = false,
    /** Titik warna sebagai pengganti ikon. */
    val colorDot: Int? = null,
    val tint: Color? = null,
    /** Warna tinta alat ini, tampil sebagai garis kecil di bawah ikonnya. */
    val ink: Int? = null,
    /** Tahan: langsung ke pengaturan lengkap alatnya. */
    val onLong: (() -> Unit)? = null,
    val icon: String = id,
    /** Panelnya sedang terbuka. Dibedakan dari [selected]: alat yang aktif tetap satu. */
    val open: Boolean = false,
    /** Pilihan yang muncul di bawah tombolnya, sebagai pengganti [onClick]. */
    val menu: (@Composable (close: () -> Unit) -> Unit)? = null,
    val onClick: () -> Unit,
)

/** Nama tombol editor; dipakai layar tulis dan halaman Bar alat di Pengaturan. */
internal fun toolName(id: String): String = when (id) {
    "gallery" -> tr("Kembali")
    "undo" -> tr("Urungkan")
    "redo" -> tr("Ulangi")
    "pen" -> tr("Pena")
    "pencil" -> tr("Pensil")
    "brushpen" -> tr("Pena kuas")
    "highlighter" -> tr("Stabilo")
    "brush" -> tr("Kuas")
    "eraser" -> tr("Penghapus")
    "smudge" -> tr("Gosok")
    "blur" -> tr("Haluskan")
    "eyedropper" -> tr("Pipet")
    "color" -> tr("Warna")
    "layers" -> tr("Layer")
    "select" -> tr("Pilih")
    "transform" -> tr("Pindahkan")
    "fill" -> tr("Isi warna")
    "gradient" -> tr("Gradien")
    "shape" -> tr("Bentuk")
    "liquify" -> tr("Liquify")
    "vector" -> tr("Edit goresan")
    "adjust" -> tr("Filter")
    "guides" -> tr("Alat bantu")
    "text" -> tr("Teks")
    "insert" -> tr("Sisipkan")
    "image" -> tr("Gambar")
    "stickers" -> tr("Stiker")
    "sticky" -> tr("Kertas tempel")
    "tape" -> tr("Selotip")
    "paste" -> tr("Tempel tulisan")
    "reference" -> tr("Referensi")
    "record" -> tr("Rekam")
    "cards" -> tr("Kartu")
    "totext" -> tr("Ke teks")
    "tidy" -> tr("Rapikan tulisan")
    "summary" -> tr("Ringkas dengan AI")
    "ask" -> tr("Tanya catatanku")
    "paper" -> tr("Ganti kertas")
    "turnpage" -> tr("Putar halaman")
    "focus" -> tr("Timer fokus")
    "pages" -> tr("Halaman")
    "zoombox" -> tr("Zoom tulis")
    "flow" -> tr("Arah halaman")
    "split" -> tr("Layar belah")
    "present" -> tr("Presentasi")
    "laser" -> tr("Laser")
    "hand" -> tr("Geser")
    "workspace" -> tr("Susunan alat")
    "bookmark" -> tr("Penanda")
    "questions" -> tr("Tanda tanya")
    "news" -> tr("Yang baru dari teman")
    "search" -> tr("Cari")
    "comments" -> tr("Komentar")
    "share" -> tr("Bagikan")
    "export" -> tr("Ekspor")
    "rename" -> tr("Ganti nama")
    "versions" -> tr("Riwayat versi")
    "canvas" -> tr("Ukuran kanvas")
    "settings" -> tr("Pengaturan")
    "more" -> tr("Lainnya")
    else -> id
}

internal fun toolIcon(id: String): String = when (id) {
    "insert" -> "image_add"
    "paper" -> "template"
    "turnpage" -> "rotate"
    "summary" -> "sparkle"
    "versions" -> "clock"
    "canvas" -> "crop"
    "workspace" -> "grid"
    "flow" -> "flow_down"
    "gallery" -> "back"
    "more" -> "dots"
    else -> id
}

/** Cara kerja layar editor. */
internal enum class WorkMode(val icon: String, val label: String, val note: String) {
    WRITE("pen", tr("Menulis"), tr("Pena, stabilo, bentuk, dan sisipan")),
    DRAW("palette", tr("Menggambar"), tr("Kuas lukis, isi warna, layer, dan filter")),
    READ("read", tr("Membaca"), tr("Pena dan jari hanya menggeser halaman")),
    FOCUS("expand", tr("Fokus"), tr("Semua bar disembunyikan, tinggal kertasnya")),
}

/**
 * Pembagian tombol editor (tanpa UI, supaya bisa dites): tombol tetap di bar atas, alat di bar alat sebanyak yang muat,
 * sisanya berkelompok di "Lainnya". Tidak ada tombol yang hilang atau muncul dua kali.
 */
internal object ToolLayout {
    /** [tools] bar alat, [more] kelompok (judul, id) di panel Lainnya. */
    data class Split(val tools: List<String>, val more: List<Pair<String, List<String>>>)

    /** Punya tempat sendiri di bar atas, jadi tidak ikut dalam daftar alat yang diatur pengguna. */
    val FIXED = setOf("gallery", "undo", "redo", "pages", "settings", "share", "search", "bookmark", "comments", "export")

    /** Alat yang mengubah cara pena bekerja; yang sedang dipakai selalu terlihat di bar alat. */
    val DRAW_TOOLS = setOf(
        "pen", "pencil", "brushpen", "highlighter", "brush", "eraser", "smudge", "blur", "eyedropper", "select", "transform",
        "fill", "gradient", "shape", "liquify", "vector", "laser", "hand",
    )

    /** Kelompok di bar alat; garis pemisah muncul di antara kelompok yang berbeda. */
    fun kind(id: String): Int = when (id) {
        "pen", "pencil", "brushpen", "highlighter", "brush", "eraser", "smudge", "blur" -> 0
        "select", "transform", "shape", "sticky", "text", "insert", "image", "stickers", "tape", "paste", "cards", "fill", "gradient", "liquify", "vector", "eyedropper", "totext", "tidy" -> 1
        "color", "layers", "adjust", "guides", "reference" -> 2
        else -> 3
    }

    fun groups(): List<Pair<String, List<String>>> = listOf(
        tr("Tulis & gambar") to listOf("pen", "pencil", "brushpen", "highlighter", "brush", "eraser", "color", "eyedropper", "smudge", "blur", "fill", "gradient", "liquify", "vector", "layers", "adjust", "guides"),
        tr("Pilih & sisipkan") to listOf("select", "transform", "shape", "sticky", "text", "insert", "image", "stickers", "tape", "paste", "reference"),
        tr("Olah catatan") to listOf("record", "summary", "ask", "totext", "tidy", "paper", "turnpage", "cards", "questions", "focus"),
        tr("Tampilan") to listOf("pages", "flow", "zoombox", "split", "present", "laser", "hand", "workspace"),
        tr("Berkas") to listOf("search", "bookmark", "news", "comments", "share", "export", "rename", "versions", "canvas", "settings"),
    )

    /** Tombol bar atas (setelah urungkan/ulangi) untuk layar selebar [widthDp]. */
    fun top(widthDp: Int, available: List<String>): List<String> = when {
        widthDp >= 1000 -> listOf("undo", "redo", "record", "search", "bookmark", "comments", "share")
        widthDp >= 600 -> listOf("undo", "redo", "record", "share")
        widthDp >= 390 -> listOf("undo", "redo", "share")
        else -> listOf("undo", "redo")
    }.map { if (it == "share" && it !in available) "export" else it }.filter { it in available }

    /** Alat yang tidak boleh tergusur saat ruangnya sempit. */
    private val KEEP = listOf("eraser", "insert")

    /** [toolbar] = urutan pilihan pengguna, [available] = semua aksi mode ini, [slots] = jumlah alat yang muat, [active] = alat yang sedang dipakai. */
    fun split(toolbar: List<String>, available: List<String>, top: List<String>, slots: Int, active: String?): Split {
        val wanted = toolbar.filter { it in available && it !in top && it !in FIXED }.distinct()
        val n = slots.coerceAtLeast(1)
        var tools = wanted.take(n)
        for (id in KEEP) if (id in wanted && id !in tools) {
            val out = tools.lastOrNull { it !in KEEP } ?: continue
            tools = (tools - out) + id
        }
        if (active != null && active in available && active in DRAW_TOOLS && active !in tools && active !in top) {
            val out = if (tools.size < n) null else tools.lastOrNull { it !in KEEP } ?: tools.last()
            tools = (if (out == null) tools else tools - out) + active
        }
        tools = tools.sortedBy { id -> wanted.indexOf(id).let { if (it < 0) Int.MAX_VALUE else it } }
        // Alat di luar susunan pengguna berdiri di dekat alat sejenisnya, bukan di ujung bar.
        if (active != null && active in tools && active !in wanted) {
            val rest = tools - active
            val at = rest.indexOfLast { kind(it) == kind(active) }
            if (at >= 0) tools = rest.take(at + 1) + active + rest.drop(at + 1)
        }
        val shown = top.toSet() + tools + "gallery"
        val more = groups().map { (name, ids) -> name to ids.filter { it in available && it !in shown } }.filter { it.second.isNotEmpty() }
        return Split(tools, more)
    }

    /** Garis pemisah digambar setelah alat di urutan ini. Susunan sendiri yang kelompoknya bercampur tidak diberi garis. */
    fun dividers(tools: List<String>): Set<Int> =
        (0 until tools.size - 1).filter { kind(tools[it]) != kind(tools[it + 1]) }.toSet().let { if (it.size > MAX_GAPS) emptySet() else it }

    /** Panjang bar berisi [tools] (dp), termasuk garis pemisahnya. */
    fun length(tools: List<String>): Float = PAD + tools.size * ITEM + dividers(tools).size * GAP

    /** Berapa alat yang pasti muat di bar sepanjang [space] dp, apa pun alatnya. */
    fun slots(space: Float): Int = ((space - PAD - MAX_GAPS * GAP) / ITEM).toInt().coerceAtLeast(1)

    private const val MAX_GAPS = 3
    private const val ITEM = 48f
    private const val GAP = 13f
    private const val PAD = 12f
}

/**
 * Letak bar alat dan pilihan alatnya di atas kanvas tablet (dp). Pilihan alat berada di sebelah bar alat kalau muat, kalau
 * tidak di bawahnya. [top], [bottom], dan [side] = tepi kanvas yang tertutup; halaman dipaskan di sisanya.
 */
internal data class BarPlan(val dock: Dock, val beside: Boolean, val slots: Int, val start: Float, val top: Float, val bottom: Float, val side: Float) {
    companion object {
        const val EDGE = 8f
        private const val PILL = 56f
        /** Ruang untuk pilihan alat yang paling panjang (pena: nama, favorit, tiga tebal, enam warna). */
        const val OPTIONS = 590f
        /** Layar yang lebih pendek dari ini (HP mendatar) memakai bar alat di samping. */
        const val SHORT = 480f

        /** [left] = pengguna kidal. */
        fun of(width: Float, height: Float, wish: Dock, left: Boolean, tools: List<String>): BarPlan {
            val dock = if (height < SHORT) (if (left) Dock.RIGHT else Dock.LEFT) else wish
            val one = EDGE + PILL + 10f
            if (dock.vertical) return BarPlan(dock, false, ToolLayout.slots(height - 2 * EDGE), 0f, one, 0f, EDGE + PILL + EDGE)
            val slots = ToolLayout.slots(width - 2 * EDGE)
            val pair = ToolLayout.length(tools) + EDGE + OPTIONS
            val beside = pair <= width - 2 * EDGE
            val used = if (beside) one else one + PILL + EDGE
            return BarPlan(dock, beside, slots, if (beside) (width - pair) / 2f else 0f, if (dock == Dock.TOP) used else 0f, if (dock == Dock.BOTTOM) used else 0f, 0f)
        }
    }
}

// ================================================================ tombol

/** Tombol ikon di bar yang sempit; lihat [IconBtn]. */
@Composable
internal fun IconAction(icon: String, label: String, enabled: Boolean = true, selected: Boolean = false, tint: Color? = null, onClick: () -> Unit) =
    IconBtn(icon, label, onClick, enabled = enabled, selected = selected, tint = tint, size = 44.dp)

/** Isi tombol alat: ikon (atau titik warna) dengan garis tinta di bawahnya. */
@Composable
private fun ToolGlyph(a: Action, fg: Color, size: Dp = 24.dp) {
    if (a.colorDot != null) { Box(Modifier.size(size).background(Color(a.colorDot), CircleShape).border(1.5.dp, ControlBorder, CircleShape)); return }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(ToolIcons.of(a.icon), null, Modifier.size(size), tint = a.tint ?: fg)
        if (a.ink != null) Box(Modifier.padding(top = 2.dp).size(18.dp, 4.dp).background(Color(a.ink or (0xFF shl 24)), CircleShape).border(0.5.dp, ControlBorder, CircleShape))
    }
}

/** Alat di bar alat. Yang aktif melebar menjadi ikon dan namanya bila [label]. */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun ToolItem(a: Action, modifier: Modifier = Modifier, label: Boolean = false, height: Dp = 44.dp) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val tick = rememberTick()
    val bg by animateColorAsState(if (a.selected || a.open) AccentSelected else if (hovered) ChromeRaised else AccentSelected.copy(alpha = 0f), soft(Motion.SELECT), label = "latar")
    val line by animateColorAsState(if (a.selected) Accent else Accent.copy(alpha = 0f), soft(Motion.SELECT), label = "garis")
    val tip = rememberTooltipState()
    // Tahan sudah dipakai untuk pengaturan alatnya; keterangannya muncul saat ditunjuk pena atau tetikus.
    if (a.onLong != null) LaunchedEffect(hovered) { if (hovered) { delay(450); tip.show() } else tip.dismiss() }
    TooltipBox(TooltipDefaults.rememberPlainTooltipPositionProvider(8.dp), { PlainTooltip(containerColor = TextPrimary, contentColor = ChromeColor) { Text(a.label, fontSize = 12.sp) } },
        tip, modifier, enableUserInput = a.onLong == null) {
        val fg = if (!a.enabled) TextDisabled else if (a.selected || a.open) AccentStrong else TextPrimary
        Row(
            Modifier.height(height).widthIn(min = 44.dp).pressScale(source, 0.94f).clip(Radii.button).background(bg).border(1.5.dp, line, Radii.button)
                .combinedClickable(source, LocalIndication.current, a.enabled, role = Role.Button, onLongClickLabel = if (a.onLong != null) tr("Pengaturan lengkap") else null,
                    onLongClick = a.onLong?.let { { tick(); it() } }, onClick = { if (!a.selected) tick(); a.onClick() })
                .semantics { contentDescription = a.label; selected = a.selected }.padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
        ) {
            ToolGlyph(a, fg)
            AnimatedVisibility(label && a.selected, enter = fadeIn(soft(Motion.TOOLBAR)) + expandHorizontally(soft(Motion.TOOLBAR)), exit = fadeOut(soft(Motion.PRESS)) + shrinkHorizontally(soft(Motion.TOOLBAR))) {
                Text(a.label, color = AccentStrong, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 7.dp, end = 2.dp))
            }
        }
    }
}

/** Tombol besar dengan nama di bawah ikon, untuk panel "Lainnya". */
@Composable
internal fun ToolTile(a: Action, modifier: Modifier = Modifier) {
    val source = remember { MutableInteractionSource() }
    Column(
        modifier.heightIn(min = 76.dp).pressScale(source, 0.96f).clip(Radii.button).background(if (a.selected || a.open) AccentSelected else ChromeRaised)
            .border(1.5.dp, if (a.selected) Accent else Color.Transparent, Radii.button)
            .clickable(source, LocalIndication.current, enabled = a.enabled, role = Role.Button, onClick = a.onClick)
            .semantics { selected = a.selected }.padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        val fg = if (!a.enabled) TextDisabled else if (a.selected || a.open) AccentStrong else TextPrimary
        ToolGlyph(a, fg)
        Text(a.label, color = fg, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            fontWeight = if (a.selected) FontWeight.Bold else FontWeight.Medium, modifier = Modifier.padding(top = 6.dp))
    }
}

/** Tombol dengan nama di samping ikon, dua sebaris, untuk panel "Lainnya". */
@Composable
private fun ToolRow(a: Action, modifier: Modifier = Modifier) {
    val source = remember { MutableInteractionSource() }
    Row(
        modifier.heightIn(min = 48.dp).pressScale(source, 0.97f).clip(Radii.button).background(if (a.selected || a.open) AccentSelected else ChromeRaised)
            .border(1.5.dp, if (a.selected) Accent else Color.Transparent, Radii.button)
            .clickable(source, LocalIndication.current, enabled = a.enabled, role = Role.Button, onClick = a.onClick)
            .semantics { selected = a.selected }.padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val fg = if (!a.enabled) TextDisabled else if (a.selected || a.open) AccentStrong else TextPrimary
        ToolGlyph(a, fg, 22.dp)
        Text(a.label, color = fg, fontSize = 13.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = if (a.selected) FontWeight.Bold else FontWeight.Medium)
    }
}

/** Tombol bar atas; yang punya [Action.menu] membuka pilihannya di bawah tombol. */
@Composable
internal fun TopAction(a: Action) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconAction(a.icon, a.label, a.enabled, a.selected || a.open || open, a.tint) { if (a.menu != null) open = true else a.onClick() }
        a.menu?.let { menu -> AppMenu(open, { open = false }) { menu { open = false } } }
    }
}

// ================================================================ bar atas

/** Keadaan simpanan di perangkat ini. */
internal enum class SaveState { SAVED, SAVING, FAILED }

/** Teks keadaan di bawah judul: simpanan perangkat dulu, lalu cloud. Tidak pernah menulis "Tersimpan" sebelum berkasnya selesai ditulis. */
internal fun statusText(save: SaveState, cloud: SyncStatus?, viewer: Boolean): String = when {
    save == SaveState.FAILED -> tr("Gagal menyimpan · Coba lagi")
    viewer -> tr("Hanya melihat")
    save == SaveState.SAVING -> tr("Menyimpan…")
    cloud == null -> tr("Tersimpan")
    cloud.state == SyncState.CONNECTING -> tr("Tersimpan · Menyambung")
    cloud.state == SyncState.SYNCING -> tr("Tersimpan · Menyinkronkan")
    cloud.state == SyncState.OFFLINE -> if (cloud.pending > 0) tr("Tersimpan · Offline, %1\$s menunggu", cloud.pending) else tr("Tersimpan · Offline")
    cloud.state == SyncState.ERROR -> cloud.message ?: tr("Gagal sinkron")
    cloud.pending > 0 -> tr("Tersimpan · Mengirim %1\$s", cloud.pending)
    else -> tr("Tersinkron")
}

@Composable
private fun StatusLine(save: SaveState, cloud: SyncStatus?, viewer: Boolean, onTrouble: () -> Unit) {
    val bad = save == SaveState.FAILED || (cloud?.state == SyncState.ERROR && save != SaveState.SAVING)
    Text(
        statusText(save, cloud, viewer), color = if (bad) Danger else TextSecondary, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        fontWeight = if (bad) FontWeight.SemiBold else FontWeight.Normal,
        modifier = Modifier.then(if (bad) Modifier.clickable(onClick = onTrouble) else Modifier).semantics { if (bad) liveRegion = LiveRegionMode.Polite },
    )
}

/** Keadaan simpanan sebagai ikon, untuk bar atas HP. Yang bermasalah tetap ditulis lengkap di petunjuknya. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StatusIcon(save: SaveState, cloud: SyncStatus?, viewer: Boolean, onTrouble: () -> Unit) {
    val text = statusText(save, cloud, viewer)
    val failed = save == SaveState.FAILED || (cloud?.state == SyncState.ERROR && save != SaveState.SAVING)
    val busy = !failed && !viewer && (save == SaveState.SAVING || cloud?.state == SyncState.CONNECTING || cloud?.state == SyncState.SYNCING)
    val icon = when { failed -> "warning"; viewer -> "read"; cloud == null -> "check"; cloud.state == SyncState.OFFLINE -> "cloud_off"; else -> "cloud_ok" }
    val tip = rememberTooltipState()
    val scope = rememberCoroutineScope()
    TooltipBox(TooltipDefaults.rememberPlainTooltipPositionProvider(8.dp), { PlainTooltip(containerColor = TextPrimary, contentColor = ChromeColor) { Text(text, fontSize = 12.sp) } }, tip) {
        Box(
            Modifier.size(36.dp).clip(CircleShape).clickable { if (failed) onTrouble() else scope.launch { tip.show() } }
                .semantics { contentDescription = text; if (failed) liveRegion = LiveRegionMode.Polite },
            contentAlignment = Alignment.Center,
        ) {
            if (busy) CircularProgressIndicator(Modifier.size(15.dp), color = TextSecondary, strokeWidth = 2.dp)
            else Icon(ToolIcons.of(icon), null, Modifier.size(18.dp), tint = if (failed) Danger else TextSecondary)
        }
    }
}

/**
 * Bar atas editor. Tablet: kembali, panel halaman, judul dan keadaan simpanan, nomor halaman, lalu tombol yang sering dipakai.
 * HP ([compact]): tanpa judul; nomor halaman dan keadaan simpanan di satu tempat.
 */
@Composable
internal fun EditorTopBar(
    title: String, save: SaveState, cloud: SyncStatus?, viewer: Boolean, compact: Boolean, backLabel: String,
    onBack: () -> Unit,
    /** Keadaan simpanannya diketuk saat bermasalah: simpan lagi, atau urus sambungan bukunya. */
    onTrouble: () -> Unit, onTitle: (() -> Unit)?,
    /** Buka/tutup panel halaman; null = karya tanpa halaman. */
    onSidebar: (() -> Unit)?, sidebarOpen: Boolean,
    pageNav: (@Composable () -> Unit)?, people: (@Composable () -> Unit)?, actions: @Composable RowScope.() -> Unit,
) {
    Column(Modifier.background(ChromeColor).solid()) {
        Row(Modifier.fillMaxWidth().height(if (compact) 50.dp else 54.dp).padding(horizontal = if (compact) 4.dp else 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 0.dp else 2.dp)) {
            IconAction("back", backLabel, onClick = onBack)
            if (onSidebar != null && !compact) IconAction("sidebar", tr("Panel halaman"), selected = sidebarOpen, onClick = onSidebar)
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 10.dp)) {
                if (!compact || pageNav == null) {
                    val rename = tr("Ganti nama")
                    Column(Modifier.weight(1f, fill = false).clip(Radii.small).then(if (onTitle != null) Modifier.clickable(onClickLabel = rename, onClick = onTitle) else Modifier).padding(horizontal = 6.dp, vertical = 3.dp)) {
                        Text(title, color = TextPrimary, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        StatusLine(save, cloud, viewer, onTrouble)
                    }
                }
                pageNav?.invoke()
                if (compact && pageNav != null) StatusIcon(save, cloud, viewer, onTrouble)
                people?.invoke()
            }
            actions()
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(ChromeBorder))
    }
}

/** ‹ 2 / 5 › +. [arrows] = dengan tombol pindah halaman; di HP halamannya cukup digulir. [down] = halamannya tersusun ke bawah; [onAdd] null = buku ini hanya bisa dilihat. */
@Composable
internal fun PageNav(index: Int, count: Int, arrows: Boolean, down: Boolean, onPrev: () -> Unit, onNext: () -> Unit, onAdd: ((below: Boolean) -> Unit)?, onAddLast: () -> Unit, onPaper: () -> Unit, board: Boolean, onOther: () -> Unit, onOpenPages: () -> Unit) {
    Row(Modifier.clip(Radii.button).background(ChromeRaised), verticalAlignment = Alignment.CenterVertically) {
        if (arrows) IconBtn("prev", tr("Halaman sebelumnya"), onPrev, enabled = index > 0, size = 40.dp, iconSize = 20.dp)
        val label = tr("Halaman %1\$s dari %2\$s. Ketuk untuk melihat semua halaman", index + 1, count)
        Box(Modifier.height(40.dp).widthIn(min = 44.dp).clickable(onClick = onOpenPages).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
            Text("${index + 1} / $count", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        if (arrows) IconBtn("next", tr("Halaman berikutnya"), onNext, enabled = index < count - 1, size = 40.dp, iconSize = 20.dp)
        if (onAdd != null) Box {
            var open by remember { mutableStateOf(false) }
            IconBtn("add", tr("Tambah halaman"), { open = true }, tint = Accent, size = 40.dp, iconSize = 20.dp)
            IconMenu(open, listOfNotNull(
                ShelfOption(if (down) "down" else "next", if (board) tr("Papan baru sesudah ini") else if (down) tr("Di bawah halaman ini") else tr("Sesudah halaman ini")) { onAdd(true) },
                ShelfOption(if (down) "up" else "prev", if (board) tr("Papan baru sebelum ini") else if (down) tr("Di atas halaman ini") else tr("Sebelum halaman ini")) { onAdd(false) },
                if (index < count - 1) ShelfOption("add", tr("Di akhir buku"), onClick = onAddLast) else null,
                if (board) ShelfOption("flow_single", tr("Halaman biasa"), onClick = onOther) else ShelfOption("whiteboard", tr("Papan tulis"), note = tr("Ruang bebas tanpa tepi halaman"), onClick = onOther),
                ShelfOption("pages", tr("Pilih kertas lain…"), onClick = onPaper),
            )) { open = false }
        }
    }
}

/** Mode yang sedang dipakai; membuka pilihan mode lain. [labeled] = dengan namanya (layar lebar). */
@Composable
internal fun ModeButton(mode: WorkMode, modes: List<WorkMode>, labeled: Boolean, onPick: (WorkMode) -> Unit, onPresent: (() -> Unit)?) {
    var open by remember { mutableStateOf(false) }
    Box {
        val source = remember { MutableInteractionSource() }
        val name = tr("Mode: %1\$s", mode.label)
        Row(Modifier.height(40.dp).pressScale(source).clip(Radii.button).background(ChromeRaised).clickable(source, LocalIndication.current) { open = true }
            .semantics { contentDescription = name }.padding(start = 10.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(ToolIcons.of(mode.icon), null, Modifier.size(20.dp), tint = Accent)
            if (labeled) Text(mode.label, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Icon(ToolIcons.of("down"), null, Modifier.size(16.dp), tint = TextSecondary)
        }
        IconMenu(open, modes.map { m -> ShelfOption(m.icon, m.label, selected = m == mode, note = m.note) { onPick(m) } } +
            listOfNotNull(onPresent?.let { ShelfOption("present", tr("Presentasi"), note = tr("Halaman penuh dengan laser"), onClick = it) })) { open = false }
    }
}

// ================================================================ bar alat

/** Bidang melayang untuk bar alat dan pilihannya. Menggulir hanya bila isinya tidak muat. */
@Composable
internal fun Pill(modifier: Modifier = Modifier, vertical: Boolean = false, content: @Composable () -> Unit) {
    val scroll = rememberScrollState()
    // Celah di antara tombol tidak boleh meneruskan sentuhan ke kanvas di bawahnya.
    if (vertical) Column(modifier.floating(Radii.card).clip(Radii.card).solid().verticalScroll(scroll, enabled = scroll.maxValue > 0).padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) { content() }
    else Row(modifier.heightIn(min = 56.dp).floating(Radii.card).clip(Radii.card).solid().horizontalScroll(scroll, enabled = scroll.maxValue > 0).padding(6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) { content() }
}

/** Alat-alat berurutan dengan pemisah antarkelompok. */
@Composable
internal fun ToolRun(tools: List<Action>, vertical: Boolean, labels: Boolean) {
    val lines = ToolLayout.dividers(tools.map { it.id })
    tools.forEachIndexed { i, a ->
        if (i - 1 in lines) ToolDivider(vertical, Modifier)
        ToolItem(a, label = labels && !vertical)
    }
}

/** Isi panel "Lainnya": semua tombol yang tidak muat, dikelompokkan. [head] = pilihan mode di HP. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MorePanel(groups: List<Pair<String, List<Action>>>, head: (@Composable () -> Unit)? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        head?.invoke()
        groups.forEach { (name, actions) ->
            Column {
                Text(name, color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), maxItemsInEachRow = 2) {
                    actions.forEach { ToolRow(it, Modifier.weight(1f)) }
                    // Baris terakhir tetap rata kiri dengan lebar tombol yang sama.
                    if (actions.size % 2 == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

/** Pilihan mode berupa kartu besar, untuk panel "Lainnya" di HP. */
@Composable
internal fun ModeCards(mode: WorkMode, modes: List<WorkMode>, onPick: (WorkMode) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        modes.forEach { m -> ToolTile(Action(m.name, m.label, selected = m == mode, icon = m.icon) { onPick(m) }, Modifier.weight(1f)) }
    }
}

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
