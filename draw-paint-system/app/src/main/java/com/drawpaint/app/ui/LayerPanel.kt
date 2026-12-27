package com.drawpaint.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.engine.Adjustment
import com.drawpaint.app.engine.BlendMode
import com.drawpaint.app.engine.Command
import com.drawpaint.app.engine.DocState
import com.drawpaint.app.engine.FilterType
import com.drawpaint.app.engine.LayerGroup
import com.drawpaint.app.engine.LayerInfo
import com.drawpaint.app.engine.LayerOrder
import com.drawpaint.app.engine.LayerType
import com.drawpaint.app.engine.ObjectLayer
import com.drawpaint.app.engine.Placed
import com.drawpaint.app.tr
import kotlin.math.roundToInt

/** LY-01..LY-10. */
interface LayerActions {
    fun add(type: LayerType)
    fun addAdjust(type: FilterType)
    fun delete(ids: List<String>)
    fun duplicate(id: String)
    /** Urutan dan grup semua layer, dari yang teratas. */
    fun arrange(order: List<Placed>)
    fun select(id: String)
    fun rename(id: String, name: String)
    fun props(cmd: Command.SetLayerProps)
    fun clear(id: String)
    fun addMask(id: String)
    fun removeMask(id: String, apply: Boolean)
    fun editMask(on: Boolean)
    fun group(ids: List<String>, name: String)
    fun ungroup(groupId: String)
    fun groupProps(cmd: Command.SetGroupProps)
    fun mergeDown(id: String)
    fun merge(ids: List<String>)
    fun flatten()
}

private val ADJUST_TYPES = listOf(FilterType.HSL, FilterType.BRIGHTNESS_CONTRAST, FilterType.LEVELS, FilterType.COLOR_BALANCE, FilterType.CURVES)

/** Layer bawaan halaman buku. Namanya kunci sinkron, jadi hanya tampilannya yang diterjemahkan. */
private fun layerName(l: LayerInfo, keep: Set<String>): String = if (l.name !in keep) l.name else when (l.name) {
    NotebookStore.INK_LAYER -> tr("Tinta")
    NotebookStore.HIGHLIGHT_LAYER -> tr("Stabilo")
    ObjectLayer.BACK.label -> tr("Foto dan teks")
    ObjectLayer.FRONT.label -> tr("Foto dan teks di depan")
    else -> tr("Kertas")
}

/** Kertas selalu paling bawah dan terkunci. */
private fun isPaper(l: LayerInfo, keep: Set<String>) = l.name == NotebookStore.PAPER_LAYER && l.name in keep

private fun percent(v: Float) = "${(v * 100).roundToInt()}%"

/**
 * Daftar layer dari yang teratas. Layer aktif membawa menunya sendiri; urutannya diubah dengan menyeret pegangan, juga keluar
 * masuk grup, dan kepala grup membawa seluruh isinya.
 * [keep] = nama layer bawaan buku catatan, yang tidak boleh dihapus, digabung, atau diganti namanya.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LayerPanel(state: DocState, actions: LayerActions, keep: Set<String> = emptySet()) {
    var renaming by remember { mutableStateOf<LayerInfo?>(null) }
    var renamingGroup by remember { mutableStateOf<LayerGroup?>(null) }
    var clearing by remember { mutableStateOf<LayerInfo?>(null) }
    var flattening by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }
    var fading by remember { mutableStateOf<String?>(null) }
    var multi by remember { mutableStateOf(false) }
    val picked = remember { mutableStateListOf<String>() }
    val active = state.activeLayer

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (!multi) Row(verticalAlignment = Alignment.CenterVertically) {
            var adding by remember { mutableStateOf(false) }
            Box {
                AppButton(tr("Layer baru"), { adding = true }, kind = ButtonKind.SOFT, icon = "add", enabled = state.layers.size < state.maxLayers, height = 44.dp)
                IconMenu(adding, listOf(
                    ShelfOption("brush", tr("Layer lukis"), note = tr("Untuk kuas, isi warna, dan gambar")) { actions.add(LayerType.RASTER) },
                    ShelfOption("vector", tr("Layer garis"), note = tr("Tiap goresan bisa diubah lagi")) { actions.add(LayerType.VECTOR) },
                ) + ADJUST_TYPES.map { t -> ShelfOption("adjust", filterName(t), note = if (t == ADJUST_TYPES.first()) tr("Mengubah warna semua layer di bawahnya") else null) { actions.addAdjust(t) } }) { adding = false }
            }
            Text(tr("%1\$s dari %2\$s", state.layers.size, state.maxLayers), color = TextSecondary, fontSize = 12.sp, modifier = Modifier.weight(1f).padding(horizontal = 12.dp))
            if (state.layers.size > 1) IconBtn("select_many", tr("Pilih beberapa layer"), { picked.clear(); multi = true }, size = 44.dp, iconSize = 22.dp, tint = TextSecondary)
            if (keep.isEmpty() && state.layers.size > 1) IconBtn("group", tr("Gabungkan semua layer"), { flattening = true }, size = 44.dp, iconSize = 22.dp, tint = TextSecondary)
        } else {
            val ids = picked.toList()
            val free = ids.isNotEmpty() && state.layers.none { it.id in picked && it.name in keep }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (ids.isEmpty()) tr("Ketuk layer untuk memilih") else tr("%1\$s layer dipilih", ids.size), color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    AppButton(tr("Selesai"), { multi = false; picked.clear() }, kind = ButtonKind.TEXT, height = 40.dp)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val hidden = state.layers.filter { it.id in picked }.all { !it.visible }
                    AppButton(tr("Grupkan"), { naming = true }, kind = ButtonKind.OUTLINE, icon = "group", enabled = free, height = 40.dp)
                    AppButton(tr("Gabungkan"), { actions.merge(ids); picked.clear(); multi = false }, kind = ButtonKind.OUTLINE, icon = "layers", enabled = free && ids.size >= 2, height = 40.dp)
                    AppButton(if (hidden && ids.isNotEmpty()) tr("Tampilkan") else tr("Sembunyikan"), { ids.forEach { actions.props(Command.SetLayerProps(it, visible = hidden)) } }, kind = ButtonKind.OUTLINE,
                        icon = if (hidden && ids.isNotEmpty()) "eye" else "eye_off", enabled = ids.isNotEmpty(), height = 40.dp)
                    AppButton(tr("Hapus"), { actions.delete(ids); picked.clear(); multi = false }, kind = ButtonKind.OUTLINE, icon = "delete", enabled = free && ids.size < state.layers.size, height = 40.dp)
                }
            }
        }

        if (!multi && active != null) ActiveLayer(active, state.editingMask, actions)
        state.groups.firstOrNull { it.id == fading && !multi }?.let { g ->
            Row(Modifier.fillMaxWidth().clip(Radii.button).background(ChromeRaised).padding(start = 14.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { LabeledSlider(tr("Kepekatan \"%1\$s\"", g.name), percent(g.opacity), g.opacity, 0f..1f) { actions.groupProps(Command.SetGroupProps(g.id, opacity = it)) } }
                IconBtn("close", tr("Tutup"), { fading = null }, size = 40.dp, iconSize = 18.dp, tint = TextSecondary)
            }
        }

        val base = state.layers.filterNot { isPaper(it, keep) }
        val paper = state.layers.filter { isPaper(it, keep) }
        val groups = state.groups.associateBy { it.id }
        val order = base.map { l -> Placed(l.id, l.group?.takeIf { it in groups }) }
        // Susunan baru langsung ditampilkan; mesin gambar menyusul beberapa saat kemudian.
        var pending by remember(order) { mutableStateOf<List<Placed>?>(null) }
        val placed = pending ?: order
        val folded = state.groups.filter { it.collapsed }.mapTo(HashSet()) { it.id }
        val lines = LayerOrder.lines(placed, folded)
        val arrange = { next: List<Placed> -> if (next != placed) { pending = next; actions.arrange(next + paper.map { Placed(it.id) }) } }
        val drop = { from: Int, to: Int -> arrange(LayerOrder.dropped(placed, folded, from, to)) }

        val row: @Composable (LayerInfo, Modifier?) -> Unit = { l, handle ->
            LayerRow(
                l, layerName(l, keep), active = l.id == state.activeLayerId, editingMask = state.editingMask && l.id == state.activeLayerId, multi, l.id in picked, handle,
                onSelect = { if (!multi) actions.select(l.id) else if (l.id in picked) picked.remove(l.id) else picked.add(l.id) },
                onVisible = { actions.props(Command.SetLayerProps(l.id, visible = !l.visible)) },
                onMask = { actions.select(l.id); actions.editMask(!(state.editingMask && l.id == state.activeLayerId)) },
                menu = layerMenu(state, l, keep, actions, lines.indexOfFirst { !it.head && it.id == l.id }.let { at ->
                    listOfNotNull(
                        if (at > 0) ShelfOption("up", tr("Naikkan"), stay = true) { drop(at, at - 1) } else null,
                        if (at >= 0 && at < lines.lastIndex) ShelfOption("down", tr("Turunkan"), stay = true) { drop(at, at + 1) } else null,
                        if (l.group != null) ShelfOption("folder_open", tr("Keluarkan dari grup")) { arrange(LayerOrder.out(placed, l.id)) } else null,
                    )
                }, { renaming = l }, { clearing = l }),
            )
        }
        Column {
            ReorderColumn(lines, { if (it.head) "grup ${it.id}" else it.id }, ROW, drop, span = { LayerOrder.span(lines, it) }) { line, lifted, handle ->
                val float = if (lifted) Modifier.floating(Radii.button, 6.dp) else Modifier
                if (line.head) groups[line.id]?.let { g -> GroupHeader(float, g, if (multi) null else handle, fading == g.id, actions, { fading = if (fading == g.id) null else g.id }) { renamingGroup = g } }
                else base.firstOrNull { it.id == line.id }?.let { l -> Box(Modifier.padding(start = if (line.group != null) 16.dp else 0.dp).then(float)) { row(l, if (multi) null else handle) } }
            }
            paper.forEach { l -> Box(Modifier.fillMaxWidth().height(ROW)) { row(l, null) } }
        }
    }

    renaming?.let { l -> NameSheet(tr("Ganti nama layer"), l.name, tr("Simpan"), { renaming = null }) { actions.rename(l.id, it); renaming = null } }
    renamingGroup?.let { g -> NameSheet(tr("Ganti nama grup"), g.name, tr("Simpan"), { renamingGroup = null }) { actions.groupProps(Command.SetGroupProps(g.id, name = it)); renamingGroup = null } }
    if (naming) NameSheet(tr("Nama grup"), tr("Grup %1\$s", state.groups.size + 1), tr("Buat"), { naming = false }) {
        actions.group(picked.toList(), it); picked.clear(); naming = false; multi = false
    }
    clearing?.let { l ->
        ConfirmSheet(tr("Kosongkan \"%1\$s\"?", layerName(l, keep)), if (state.selectionActive) tr("Isi area yang terpilih di layer ini dihapus. Bisa dibatalkan dengan Urungkan.") else tr("Semua isi layer ini dihapus. Bisa dibatalkan dengan Urungkan."),
            tr("Kosongkan"), { clearing = null }) { actions.clear(l.id); clearing = null }
    }
    if (flattening) ConfirmSheet(tr("Gabungkan semua layer?"), tr("Semua layer yang terlihat menjadi satu. Goresannya tidak bisa diubah satu per satu lagi. Bisa dibatalkan dengan Urungkan."),
        tr("Gabungkan"), { flattening = false }, danger = false) { actions.flatten(); flattening = false }
}

private val ROW = 60.dp

@Composable
private fun layerMenu(state: DocState, l: LayerInfo, keep: Set<String>, actions: LayerActions, moves: List<ShelfOption>, onRename: () -> Unit, onClear: () -> Unit): List<ShelfOption> {
    if (isPaper(l, keep)) return emptyList()
    val fixed = l.name in keep
    val at = state.layers.indexOfFirst { it.id == l.id }
    val below = state.layers.getOrNull(at + 1)
    val paint = l.type != LayerType.ADJUST
    return listOfNotNull(
        if (!fixed) ShelfOption("rename", tr("Ganti nama"), onClick = onRename) else null,
        if (state.layers.size < state.maxLayers) ShelfOption("duplicate", tr("Duplikat")) { actions.duplicate(l.id) } else null,
    ) + moves + listOfNotNull(
        ShelfOption("lock", if (l.locked) tr("Buka kunci") else tr("Kunci"), selected = l.locked) { actions.props(Command.SetLayerProps(l.id, locked = !l.locked)) },
        if (paint && l.type != LayerType.OBJECT) ShelfOption("shield", tr("Kunci transparansi"), selected = l.alphaLock, note = tr("Hanya mewarnai yang sudah berisi")) { actions.props(Command.SetLayerProps(l.id, alphaLock = !l.alphaLock)) } else null,
        if (paint && below != null) ShelfOption("crop", tr("Jepit ke layer di bawah"), selected = l.clip, note = tr("Tampil hanya di atas isi layer itu")) { actions.props(Command.SetLayerProps(l.id, clip = !l.clip)) } else null,
        if (!l.hasMask) ShelfOption("eye_off", tr("Tambah mask"), note = tr("Menyembunyikan sebagian tanpa menghapus")) { actions.addMask(l.id) } else null,
        if (!fixed && paint && below != null && below.name !in keep) ShelfOption("layers", tr("Gabung ke bawah")) { actions.mergeDown(l.id) } else null,
        if (paint) ShelfOption("eraser", tr("Kosongkan…"), onClick = onClear) else null,
        if (!fixed && state.layers.size > 1) ShelfOption("delete", tr("Hapus layer"), danger = true) { actions.delete(listOf(l.id)) } else null,
    )
}

/** Yang paling sering diubah pada layer aktif: kepekatan, cara bercampur, mask, dan penyesuaian warnanya. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActiveLayer(l: LayerInfo, editingMask: Boolean, actions: LayerActions) {
    Column(Modifier.fillMaxWidth().clip(Radii.button).background(ChromeRaised).padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LabeledSlider(tr("Kepekatan"), percent(l.opacity), l.opacity, 0f..1f) { actions.props(Command.SetLayerProps(l.id, opacity = it)) }
        if (l.type != LayerType.ADJUST) DropPick(tr("Campuran"), BlendMode.entries.map { it to it.label }, l.blend) { actions.props(Command.SetLayerProps(l.id, blend = it)) }
        if (l.hasMask) {
            Text(tr("Mask"), color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                AppButton(if (editingMask) tr("Selesai mengedit") else tr("Edit mask"), { actions.editMask(!editingMask) }, kind = if (editingMask) ButtonKind.FILL else ButtonKind.OUTLINE, height = 40.dp)
                AppButton(if (l.maskEnabled) tr("Matikan") else tr("Nyalakan"), { actions.props(Command.SetLayerProps(l.id, maskEnabled = !l.maskEnabled)) }, kind = ButtonKind.OUTLINE, height = 40.dp)
                if (l.type != LayerType.ADJUST) AppButton(tr("Jadikan permanen"), { actions.removeMask(l.id, apply = true) }, kind = ButtonKind.OUTLINE, height = 40.dp)
                AppButton(tr("Hapus mask"), { actions.removeMask(l.id, apply = false) }, kind = ButtonKind.TEXT, height = 40.dp)
            }
            if (editingMask) PanelNote(tr("Warna terang menampilkan isi layer; warna gelap atau penghapus menyembunyikannya."))
        }
        l.adjust?.let { adj ->
            Text(filterName(adj.type), color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
            FilterControls(adj.type, adj.arr()) { p -> actions.props(Command.SetLayerProps(l.id, adjust = Adjustment(adj.type, p.toList()))) }
        }
    }
}

@Composable
private fun GroupHeader(modifier: Modifier, g: LayerGroup, handle: Modifier?, fading: Boolean, actions: LayerActions, onFade: () -> Unit, onRename: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(modifier.fillMaxSize().padding(vertical = 2.dp).clip(Radii.button).clickable(role = Role.Button) { actions.groupProps(Command.SetGroupProps(g.id, collapsed = !g.collapsed)) }.padding(start = 4.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (handle != null) Grip(handle) else Spacer(Modifier.width(8.dp))
        Icon(ToolIcons.of(if (g.collapsed) "next" else "down"), if (g.collapsed) tr("Buka grup") else tr("Lipat grup"), Modifier.size(18.dp), tint = TextSecondary)
        Icon(ToolIcons.of("folder"), null, Modifier.padding(start = 8.dp).size(20.dp), tint = TextSecondary)
        Text(g.name, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 8.dp))
        Box {
            IconBtn("dots", tr("Menu grup"), { menu = true }, size = 40.dp, iconSize = 20.dp, tint = TextSecondary)
            IconMenu(menu, listOf(
                ShelfOption("rename", tr("Ganti nama"), onClick = onRename),
                ShelfOption("adjust", tr("Kepekatan grup"), selected = fading, onClick = onFade),
                ShelfOption("group", tr("Bubarkan grup")) { actions.ungroup(g.id) },
            )) { menu = false }
        }
        Eye(g.visible) { actions.groupProps(Command.SetGroupProps(g.id, visible = !g.visible)) }
    }
}

/** Pegangan untuk menyeret satu baris. */
@Composable
private fun Grip(handle: Modifier) {
    val grab = tr("Seret untuk mengubah urutan")
    Box(handle.size(30.dp, 48.dp).semantics { contentDescription = grab }, contentAlignment = Alignment.Center) { Icon(ToolIcons.of("grip"), null, Modifier.size(18.dp), tint = TextSecondary) }
}

@Composable
private fun Eye(visible: Boolean, onClick: () -> Unit) =
    IconBtn(if (visible) "eye" else "eye_off", if (visible) tr("Sembunyikan") else tr("Tampilkan"), onClick, size = 40.dp, iconSize = 20.dp, tint = if (visible) TextSecondary else TextDisabled)

@Composable
private fun LayerRow(
    l: LayerInfo, name: String, active: Boolean, editingMask: Boolean, multi: Boolean, checked: Boolean, handle: Modifier?,
    onSelect: () -> Unit, onVisible: () -> Unit, onMask: () -> Unit, menu: List<ShelfOption>,
) {
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxSize().padding(vertical = 2.dp).choice(if (multi) checked else active, onSelect, Radii.button, idle = Color.Transparent).padding(start = 4.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when {
            multi -> Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                if (checked) CheckBadge(true, size = 22.dp) else Box(Modifier.size(20.dp).border(1.5.dp, ControlBorder, CircleShape))
            }
            handle != null -> Grip(handle)
            else -> Spacer(Modifier.width(30.dp))
        }
        if (l.clip) Icon(ToolIcons.of("down"), tr("Dijepit ke layer di bawah"), Modifier.padding(end = 4.dp).size(16.dp), tint = Accent)
        Box(Modifier.size(42.dp).clip(Radii.small).border(if (active && !editingMask) 1.5.dp else 1.dp, if (active && !editingMask) Accent else ChromeBorder, Radii.small).alpha(if (l.visible) 1f else 0.4f), contentAlignment = Alignment.Center) {
            if (l.type == LayerType.ADJUST) Icon(ToolIcons.of("adjust"), null, Modifier.size(22.dp), tint = TextSecondary)
            else { Checker(Modifier.fillMaxSize()); l.thumbnail?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) } }
        }
        if (l.hasMask) Box(
            Modifier.padding(start = 4.dp).size(26.dp, 42.dp).clip(Radii.small).background(if (editingMask) AccentSelected else ChromeRaised)
                .border(if (editingMask) 1.5.dp else 1.dp, if (editingMask) Accent else ChromeBorder, Radii.small).clickable(role = Role.Button, onClick = onMask),
            contentAlignment = Alignment.Center,
        ) { Icon(ToolIcons.of("eye_off"), tr("Edit mask"), Modifier.size(16.dp), tint = if (!l.maskEnabled) TextDisabled else if (editingMask) AccentStrong else TextSecondary) }
        Column(Modifier.weight(1f).padding(horizontal = 10.dp).alpha(if (l.visible) 1f else 0.6f)) {
            Text(name, color = if (active && !multi) AccentStrong else TextPrimary, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val about = listOfNotNull(
                when (l.type) {
                    LayerType.IMAGE -> tr("Gambar")
                    LayerType.ADJUST -> tr("Penyesuaian")
                    LayerType.VECTOR -> tr("%1\$s goresan", l.strokeCount)
                    LayerType.OBJECT -> tr("%1\$s benda", l.strokeCount)
                    LayerType.RASTER -> null
                },
                if (l.blend != BlendMode.NORMAL) l.blend.label else null, if (l.opacity < 0.995f) percent(l.opacity) else null,
            )
            if (about.isNotEmpty()) Text(about.joinToString(" · "), color = TextSecondary, fontSize = 11.sp, lineHeight = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (l.alphaLock) Icon(ToolIcons.of("shield"), tr("Transparansi dikunci"), Modifier.padding(end = 4.dp).size(15.dp), tint = TextSecondary)
        if (l.locked) Icon(ToolIcons.of("lock"), tr("Dikunci"), Modifier.padding(end = 4.dp).size(15.dp), tint = TextSecondary)
        if (active && !multi && menu.isNotEmpty()) Box {
            IconBtn("dots", tr("Menu layer"), { open = true }, size = 40.dp, iconSize = 20.dp, tint = TextSecondary)
            IconMenu(open, menu) { open = false }
        }
        if (!multi) Eye(l.visible, onVisible) else Spacer(Modifier.width(8.dp))
    }
}
