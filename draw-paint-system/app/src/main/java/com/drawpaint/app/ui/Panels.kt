package com.drawpaint.app.ui

import com.drawpaint.app.tr
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import com.drawpaint.app.engine.Adjustment
import com.drawpaint.app.engine.BlendMode
import com.drawpaint.app.engine.BrushSettings
import com.drawpaint.app.engine.Command
import com.drawpaint.app.engine.DocState
import com.drawpaint.app.engine.FilterType
import com.drawpaint.app.engine.LayerGroup
import com.drawpaint.app.engine.LayerInfo
import com.drawpaint.app.engine.LayerType
import com.drawpaint.app.engine.PressureProfile
import java.util.UUID

// ================================================================ brush (BR-01..BR-11)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BrushPanel(
    title: String,
    current: BrushSettings,
    presets: List<BrushSettings>,
    tips: List<String>,
    onChange: (BrushSettings) -> Unit,
    onPick: (BrushSettings) -> Unit,
    onSavePreset: (BrushSettings) -> Unit,
    onDeletePreset: (BrushSettings) -> Unit,
    onImportTip: () -> Unit,
    /** Diisi pada halaman catatan: ketebalan ditampilkan dalam milimeter (0,1–10 mm). */
    pxPerMm: Float? = null,
) {
    var advanced by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SectionTitle(title)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            presets.forEach { p ->
                ToolButton(p.name + if (p.custom) " *" else "", selected = p.id == current.id, onClick = { onPick(p) })
            }
        }
        Spacer(Modifier.height(6.dp))
        if (pxPerMm != null) {
            val mm = current.size / pxPerMm
            LabeledSlider(tr("Ketebalan"), tr("%1\$s mm", formatMm(mm)), mm.coerceIn(0.1f, 10f), 0.1f..10f) {
                onChange(current.copy(size = (it * pxPerMm).coerceAtLeast(0.8f)))
            }
        } else LabeledSlider(tr("Ukuran"), "${current.size.toInt()} px", current.size, 1f..400f) { onChange(current.copy(size = it)) }
        LabeledSlider(tr("Opacity / kekuatan"), "${(current.flow * 100).toInt()}%", current.flow, 0.02f..1f) { onChange(current.copy(flow = it)) }
        LabeledSlider(tr("Kekerasan"), "${(current.hardness * 100).toInt()}%", current.hardness, 0f..1f) { onChange(current.copy(hardness = it)) }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ToolButton(if (advanced) tr("Sembunyikan detail") else tr("Atur detail brush"), Modifier.weight(1f), selected = advanced) { advanced = !advanced }
            ToolButton(tr("Simpan preset"), Modifier.weight(1f)) { saving = true }
        }
        if (current.custom) ToolButton(tr("Hapus preset ini"), Modifier.fillMaxWidth()) { onDeletePreset(current) }
        if (advanced) {
            SubTitle(tr("Jarak & tekanan"))
            LabeledSlider(tr("Jarak stamp"), "${(current.spacing * 100).toInt()}%", current.spacing, 0.02f..1f) { onChange(current.copy(spacing = it)) }
            SwitchRow(tr("Ukuran ikut tekanan"), current.sizePressure) { onChange(current.copy(sizePressure = it)) }
            if (current.sizePressure) LabeledSlider(tr("Ukuran minimum"), "${(current.minSizeRatio * 100).toInt()}%", current.minSizeRatio, 0f..1f) { onChange(current.copy(minSizeRatio = it)) }
            SwitchRow(tr("Opacity ikut tekanan"), current.pressureOpacity) { onChange(current.copy(pressureOpacity = it)) }
            SubTitle(tr("Bentuk tip"))
            LabeledSlider(tr("Rasio (bulat - pipih)"), "${(current.aspect * 100).toInt()}%", current.aspect, 0.05f..1f) { onChange(current.copy(aspect = it)) }
            LabeledSlider(tr("Sudut"), "${current.angle.toInt()}°", current.angle, 0f..180f) { onChange(current.copy(angle = it)) }
            LabeledSlider(tr("Acak sudut"), "${current.angleJitter.toInt()}°", current.angleJitter, 0f..180f) { onChange(current.copy(angleJitter = it)) }
            Text(tr("Tip gambar"), color = TextPrimary, fontSize = 13.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ToolButton(tr("Bulat"), selected = current.tipId == null) { onChange(current.copy(tipId = null)) }
                tips.forEachIndexed { i, t -> ToolButton("Tip ${i + 1}", selected = current.tipId == t) { onChange(current.copy(tipId = t)) } }
                ToolButton(tr("+ Dari gambar")) { onImportTip() }
            }
            SubTitle(tr("Tekstur kertas"))
            LabeledSlider(tr("Butiran"), "${(current.grain * 100).toInt()}%", current.grain, 0f..1f) { onChange(current.copy(grain = it)) }
            LabeledSlider(tr("Skala butiran"), String.format(java.util.Locale.US, "%.1fx", current.grainScale), current.grainScale, 0.2f..4f) { onChange(current.copy(grainScale = it)) }
            LabeledSlider(tr("Reaksi tekanan"), "${(current.grainPressure * 100).toInt()}%", current.grainPressure, 0f..1f) { onChange(current.copy(grainPressure = it)) }
            SubTitle("Dual brush")
            LabeledSlider(tr("Tekstur kedua"), "${(current.dual * 100).toInt()}%", current.dual, 0f..1f) { onChange(current.copy(dual = it)) }
            LabeledSlider(tr("Skala tekstur kedua"), String.format(java.util.Locale.US, "%.1fx", current.dualScale), current.dualScale, 0.2f..4f) { onChange(current.copy(dualScale = it)) }
            SubTitle(tr("Cat basah"))
            LabeledSlider(tr("Campur warna canvas"), "${(current.wet * 100).toInt()}%", current.wet, 0f..0.95f) { onChange(current.copy(wet = it)) }
            SubTitle(tr("Acak"))
            LabeledSlider(tr("Acak ukuran"), "${(current.sizeJitter * 100).toInt()}%", current.sizeJitter, 0f..1f) { onChange(current.copy(sizeJitter = it)) }
            LabeledSlider(tr("Acak opacity"), "${(current.opacityJitter * 100).toInt()}%", current.opacityJitter, 0f..1f) { onChange(current.copy(opacityJitter = it)) }
            LabeledSlider(tr("Sebaran"), "${(current.scatter * 100).toInt()}%", current.scatter, 0f..2f) { onChange(current.copy(scatter = it)) }
        }
    }
    if (saving) {
        TextInputDialog(tr("Nama preset brush"), current.name, onDismiss = { saving = false }) { name ->
            onSavePreset(current.copy(id = "custom_" + UUID.randomUUID().toString().take(8), name = name, custom = true))
            saving = false
        }
    }
}

@Composable
fun SubTitle(text: String) {
    Text(text, color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))
}

// ================================================================ layer (LY-01..LY-10)

interface LayerActions {
    fun add(type: LayerType)
    fun addAdjust(type: FilterType)
    fun delete(ids: List<String>)
    fun duplicate(id: String)
    fun move(ids: List<String>, delta: Int)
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LayerPanel(state: DocState, actions: LayerActions) {
    var renaming by remember { mutableStateOf<LayerInfo?>(null) }
    var renamingGroup by remember { mutableStateOf<LayerGroup?>(null) }
    var confirmClear by remember { mutableStateOf<LayerInfo?>(null) }
    var multi by remember { mutableStateOf(false) }
    val picked = remember { mutableStateListOf<String>() }
    var addMenu by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }
    val active = state.activeLayer
    val groups = state.groups.associateBy { it.id }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle("Layer")
            Spacer(Modifier.weight(1f))
            Text("${state.layers.size}/${state.maxLayers}", color = TextSecondary, fontSize = 12.sp, modifier = Modifier.padding(end = 40.dp))
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box {
                ToolButton(tr("+ Tambah")) { addMenu = true }
                DropdownMenu(expanded = addMenu, onDismissRequest = { addMenu = false }) {
                    DropdownMenuItem(text = { Text(tr("Layer raster")) }, onClick = { addMenu = false; actions.add(LayerType.RASTER) })
                    DropdownMenuItem(text = { Text(tr("Layer vektor (goresan bisa diedit)")) }, onClick = { addMenu = false; actions.add(LayerType.VECTOR) })
                    ADJUST_TYPES.forEach { t ->
                        DropdownMenuItem(text = { Text("Adjustment: ${t.label}") }, onClick = { addMenu = false; actions.addAdjust(t) })
                    }
                }
            }
            ToolButton(if (multi) tr("Selesai pilih") else tr("Pilih banyak"), selected = multi) { multi = !multi; picked.clear() }
            if (!multi) {
                ToolButton(tr("Duplikat"), enabled = active != null) { active?.let { actions.duplicate(it.id) } }
                ToolButton(tr("Gabung ke bawah"), enabled = active != null && state.layers.indexOf(active) < state.layers.size - 1) { active?.let { actions.mergeDown(it.id) } }
                ToolButton(tr("Ratakan semua")) { actions.flatten() }
                ToolButton(tr("Bersihkan"), enabled = active != null) { confirmClear = active }
                ToolButton(tr("Hapus"), enabled = active != null && state.layers.size > 1) { active?.let { actions.delete(listOf(it.id)) } }
            } else {
                val ids = picked.toList()
                ToolButton(tr("Grupkan"), enabled = ids.isNotEmpty()) { naming = true }
                ToolButton(tr("Gabungkan"), enabled = ids.size >= 2) { actions.merge(ids); picked.clear() }
                ToolButton(tr("Naik"), enabled = ids.isNotEmpty()) { actions.move(ids, +1) }
                ToolButton(tr("Turun"), enabled = ids.isNotEmpty()) { actions.move(ids, -1) }
                ToolButton(tr("Sembunyikan"), enabled = ids.isNotEmpty()) { ids.forEach { actions.props(Command.SetLayerProps(it, visible = false)) } }
                ToolButton(tr("Tampilkan"), enabled = ids.isNotEmpty()) { ids.forEach { actions.props(Command.SetLayerProps(it, visible = true)) } }
                ToolButton(tr("Hapus"), enabled = ids.isNotEmpty() && ids.size < state.layers.size) { actions.delete(ids); picked.clear() }
            }
        }
        if (!multi && active != null) ActiveLayerControls(active, state.editingMask, actions)
        HorizontalDivider(Modifier.padding(vertical = 4.dp), color = ChromeBorder)
        var lastGroup: String? = null
        state.layers.forEachIndexed { i, layer ->
            val g = layer.group?.let { groups[it] }
            if (g != null && g.id != lastGroup) {
                GroupHeader(g, onToggleCollapse = { actions.groupProps(Command.SetGroupProps(g.id, collapsed = !g.collapsed)) },
                    onVisible = { actions.groupProps(Command.SetGroupProps(g.id, visible = !g.visible)) },
                    onRename = { renamingGroup = g }, onUngroup = { actions.ungroup(g.id) },
                    onOpacity = { actions.groupProps(Command.SetGroupProps(g.id, opacity = it)) })
            }
            lastGroup = g?.id
            if (g?.collapsed == true) return@forEachIndexed
            val canMoveUp = i > 0
            LayerRow(
                layer = layer,
                active = layer.id == state.activeLayerId,
                editingMask = state.editingMask && layer.id == state.activeLayerId,
                indent = g != null,
                multi = multi,
                checked = layer.id in picked,
                onCheck = { if (layer.id in picked) picked.remove(layer.id) else picked.add(layer.id) },
                onSelect = { if (multi) { if (layer.id in picked) picked.remove(layer.id) else picked.add(layer.id) } else actions.select(layer.id) },
                onRename = { renaming = layer },
                onVisible = { actions.props(Command.SetLayerProps(layer.id, visible = !layer.visible)) },
                onLock = { actions.props(Command.SetLayerProps(layer.id, locked = !layer.locked)) },
                onMask = { actions.select(layer.id); actions.editMask(!(state.editingMask && layer.id == state.activeLayerId)) },
                onUp = if (canMoveUp && !multi) ({ actions.move(listOf(layer.id), +1) }) else null,
                onDown = if (i < state.layers.size - 1 && !multi) ({ actions.move(listOf(layer.id), -1) }) else null,
            )
        }
    }

    renaming?.let { layer ->
        TextInputDialog(tr("Ganti nama layer"), layer.name, onDismiss = { renaming = null }) { actions.rename(layer.id, it); renaming = null }
    }
    renamingGroup?.let { g ->
        TextInputDialog(tr("Ganti nama grup"), g.name, onDismiss = { renamingGroup = null }) {
            actions.groupProps(Command.SetGroupProps(g.id, name = it)); renamingGroup = null
        }
    }
    if (naming) {
        TextInputDialog(tr("Nama grup"), tr("Grup %1\$s", state.groups.size + 1), onDismiss = { naming = false }) {
            actions.group(picked.toList(), it); picked.clear(); naming = false; multi = false
        }
    }
    confirmClear?.let { layer ->
        AlertDialog(
            onDismissRequest = { confirmClear = null },
            title = { Text(tr("Bersihkan \"%1\$s\"?", layer.name)) },
            text = { Text(tr("Isi layer (atau area seleksi) dihapus. Langkah ini bisa di-undo.")) },
            confirmButton = { TextButton(onClick = { actions.clear(layer.id); confirmClear = null }) { Text(tr("Bersihkan")) } },
            dismissButton = { TextButton(onClick = { confirmClear = null }) { Text(tr("Batal")) } },
        )
    }
}

val ADJUST_TYPES = listOf(FilterType.HSL, FilterType.BRIGHTNESS_CONTRAST, FilterType.LEVELS, FilterType.COLOR_BALANCE, FilterType.CURVES)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActiveLayerControls(layer: LayerInfo, editingMask: Boolean, actions: LayerActions) {
    var blendMenu by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(ChromeRaised).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(layer.name, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        LabeledSlider("Opacity", "${(layer.opacity * 100).toInt()}%", layer.opacity, 0f..1f) {
            actions.props(Command.SetLayerProps(layer.id, opacity = it))
        }
        if (layer.type != LayerType.ADJUST) {
            Box {
                ToolButton("Blend: ${layer.blend.label}", Modifier.fillMaxWidth()) { blendMenu = true }
                DropdownMenu(expanded = blendMenu, onDismissRequest = { blendMenu = false }) {
                    BlendMode.entries.forEach { m ->
                        DropdownMenuItem(text = { Text(m.label) }, onClick = { blendMenu = false; actions.props(Command.SetLayerProps(layer.id, blend = m)) })
                    }
                }
            }
            SwitchRow(tr("Clipping mask ke layer bawah"), layer.clip) { actions.props(Command.SetLayerProps(layer.id, clip = it)) }
            SwitchRow(tr("Kunci transparansi"), layer.alphaLock) { actions.props(Command.SetLayerProps(layer.id, alphaLock = it)) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (!layer.hasMask) {
                ToolButton(tr("+ Layer mask")) { actions.addMask(layer.id) }
            } else {
                ToolButton(if (editingMask) tr("Sedang edit mask") else tr("Edit mask"), selected = editingMask) { actions.editMask(!editingMask) }
                ToolButton(if (layer.maskEnabled) tr("Matikan mask") else tr("Aktifkan mask")) {
                    actions.props(Command.SetLayerProps(layer.id, maskEnabled = !layer.maskEnabled))
                }
                if (layer.type != LayerType.ADJUST) ToolButton(tr("Terapkan mask")) { actions.removeMask(layer.id, apply = true) }
                ToolButton(tr("Hapus mask")) { actions.removeMask(layer.id, apply = false) }
            }
        }
        if (editingMask) Text(tr("Mask: warna terang = tampil, gelap/penghapus = sembunyi."), color = TextSecondary, fontSize = 11.sp)
        layer.adjust?.let { adj ->
            SubTitle(adj.type.label)
            FilterControls(adj.type, adj.arr()) { p ->
                actions.props(Command.SetLayerProps(layer.id, adjust = Adjustment(adj.type, p.toList())))
            }
        }
    }
}

@Composable
private fun GroupHeader(
    g: LayerGroup,
    onToggleCollapse: () -> Unit,
    onVisible: () -> Unit,
    onRename: () -> Unit,
    onUngroup: () -> Unit,
    onOpacity: (Float) -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(ChromeRaised).padding(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (g.collapsed) "▸" else "▾", color = TextPrimary, fontSize = 16.sp,
                modifier = Modifier.clickable(onClick = onToggleCollapse).padding(horizontal = 8.dp, vertical = 6.dp))
            Text(tr("Grup: %1\$s", g.name), color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f).clickable { menu = true }, maxLines = 1, overflow = TextOverflow.Ellipsis)
            SmallToggle(if (g.visible) tr("Lihat") else tr("Sembunyi"), g.visible, onVisible)
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text(tr("Ganti nama")) }, onClick = { menu = false; onRename() })
                DropdownMenuItem(text = { Text(tr("Bubarkan grup")) }, onClick = { menu = false; onUngroup() })
            }
        }
        if (!g.collapsed) LabeledSlider(tr("Opacity grup"), "${(g.opacity * 100).toInt()}%", g.opacity, 0f..1f, onOpacity)
    }
}

@Composable
private fun LayerRow(
    layer: LayerInfo,
    active: Boolean,
    editingMask: Boolean,
    indent: Boolean,
    multi: Boolean,
    checked: Boolean,
    onCheck: () -> Unit,
    onSelect: () -> Unit,
    onRename: () -> Unit,
    onVisible: () -> Unit,
    onLock: () -> Unit,
    onMask: () -> Unit,
    onUp: (() -> Unit)?,
    onDown: (() -> Unit)?,
) {
    val border = if (active) MaterialTheme.colorScheme.primary else ChromeBorder
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = (if (indent) 14.dp else 0.dp) + (if (layer.clip) 14.dp else 0.dp))
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) ChromeRaised else Color.Transparent)
            .border(1.dp, border, RoundedCornerShape(10.dp))
            .clickable(onClick = onSelect)
            .padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (multi) Checkbox(checked = checked, onCheckedChange = { onCheck() })
        if (layer.clip) Text("↳", color = TextSecondary, fontSize = 14.sp, modifier = Modifier.padding(end = 4.dp))
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(6.dp)).border(if (active && !editingMask) 2.dp else 0.dp, border, RoundedCornerShape(6.dp))) {
            if (layer.type == LayerType.ADJUST) {
                Box(Modifier.fillMaxSize().background(ChromeBorder), contentAlignment = Alignment.Center) {
                    Text("ADJ", color = TextPrimary, fontSize = 11.sp)
                }
            } else {
                Checker(Modifier.fillMaxSize())
                layer.thumbnail?.let {
                    Image(it.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                }
            }
        }
        if (layer.hasMask) {
            Box(
                Modifier.padding(start = 4.dp).size(width = 26.dp, height = 48.dp).clip(RoundedCornerShape(6.dp))
                    .background(if (layer.maskEnabled) TextPrimary else Palette.Neutral600)
                    .border(if (editingMask) 2.dp else 0.dp, border, RoundedCornerShape(6.dp))
                    .clickable(onClick = onMask),
                contentAlignment = Alignment.Center,
            ) { Text("M", color = ChromeColor, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
        }
        Column(Modifier.weight(1f).padding(horizontal = 8.dp).clickable(onClick = onRename)) {
            Text(layer.name, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val type = when (layer.type) {
                LayerType.IMAGE -> tr("Gambar")
                LayerType.ADJUST -> "Adjustment"
                LayerType.VECTOR -> tr("Vektor · %1\$s goresan", layer.strokeCount)
                LayerType.RASTER -> "Raster"
            }
            val extra = buildList {
                if (layer.blend != BlendMode.NORMAL) add(layer.blend.label)
                if (layer.alphaLock) add("α")
            }.joinToString(" · ")
            Text("$type · ${(layer.opacity * 100).toInt()}%" + if (extra.isNotEmpty()) " · $extra" else "", color = TextSecondary, fontSize = 11.sp, maxLines = 1)
        }
        if (!multi) {
            Column {
                SmallArrow("▲", onUp)
                SmallArrow("▼", onDown)
            }
        }
        SmallToggle(if (layer.visible) tr("Lihat") else tr("Sembunyi"), layer.visible, onVisible)
        Spacer(Modifier.width(4.dp))
        SmallToggle(if (layer.locked) tr("Kunci") else tr("Bebas"), layer.locked, onLock)
    }
}

@Composable
private fun SmallArrow(label: String, onClick: (() -> Unit)?) {
    Box(
        Modifier.size(width = 32.dp, height = 24.dp).clickable(enabled = onClick != null) { onClick?.invoke() },
        contentAlignment = Alignment.Center,
    ) { Text(label, color = if (onClick != null) TextPrimary else TextDisabled, fontSize = 11.sp) }
}

@Composable
private fun SmallToggle(label: String, on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(width = 58.dp, height = 40.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (on) MaterialTheme.colorScheme.primary.copy(alpha = 0.25f) else ChromeColor)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = TextPrimary, fontSize = 11.sp) }
}

@Composable
fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    // Seluruh baris bisa diketuk, bukan hanya tombolnya.
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, role = androidx.compose.ui.semantics.Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = TextPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f).padding(end = 12.dp))
        Switch(checked = checked, onCheckedChange = null)
    }
}

// ================================================================ dialog

@Composable
fun TextInputDialog(title: String, initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(value = text, onValueChange = { text = it.take(60) }, modifier = Modifier.fillMaxWidth(), singleLine = true) },
        confirmButton = { TextButton(enabled = text.isNotBlank(), onClick = { onConfirm(text.trim()) }) { Text(tr("Simpan")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Batal")) } },
    )
}

/**
 * IN-05: pengguna menggores ringan, lalu kuat. Rentang tekanan yang terbaca disimpan sebagai profil.
 */
@Composable
fun CalibrationDialog(profileCount: Int, onDismiss: () -> Unit, onSave: (PressureProfile) -> Unit) {
    var step by remember { mutableStateOf(0) }
    val light = remember { mutableStateListOf<Float>() }
    val hard = remember { mutableStateListOf<Float>() }
    var error by remember { mutableStateOf<String?>(null) }

    fun percentile(list: List<Float>, p: Float): Float {
        if (list.isEmpty()) return 0f
        val sorted = list.sorted()
        return sorted[((sorted.size - 1) * p).toInt().coerceIn(0, sorted.size - 1)]
    }

    AlertDialog(
        scrollable = false,
        onDismissRequest = onDismiss,
        title = { Text(tr("Kalibrasi tekanan pen")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    if (step == 0) tr("Langkah 1 dari 2: goreskan pen beberapa kali di kotak dengan tekanan paling ringan yang biasa Anda pakai.")
                    else tr("Langkah 2 dari 2: goreskan pen beberapa kali dengan tekanan paling kuat yang nyaman."),
                    fontSize = 13.sp,
                )
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(if (shortScreen()) 100.dp else 180.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Palette.Neutral50)
                        .pointerInput(step) {
                            awaitPointerEventScope {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    event.changes.forEach { c ->
                                        if (c.pressed && c.type == PointerType.Stylus) {
                                            if (step == 0) light.add(c.pressure) else hard.add(c.pressure)
                                        }
                                        c.consume()
                                    }
                                }
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    val n = if (step == 0) light.size else hard.size
                    Text(if (n == 0) tr("Goreskan pen di sini") else tr("%1\$s titik terekam", n), color = Palette.Neutral600)
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = (if (step == 0) light.size else hard.size) >= 20,
                onClick = {
                    if (step == 0) { step = 1; error = null; return@TextButton }
                    val min = percentile(light, 0.1f)
                    val max = percentile(hard, 0.9f)
                    if (max - min < 0.1f) {
                        error = tr("Perbedaan tekanan terlalu kecil. Ulangi dengan goresan ringan dan kuat yang lebih jelas.")
                        light.clear(); hard.clear(); step = 0
                    } else {
                        onSave(PressureProfile(UUID.randomUUID().toString(), "Pen ${profileCount}", min, max, 1f))
                    }
                },
            ) { Text(if (step == 0) tr("Lanjut") else tr("Simpan profil")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Batal")) } },
    )
}
