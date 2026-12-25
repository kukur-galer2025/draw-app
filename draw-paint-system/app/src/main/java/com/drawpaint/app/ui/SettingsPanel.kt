package com.drawpaint.app.ui

import com.drawpaint.app.tr
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.data.AppSettings
import com.drawpaint.app.data.Workspace
import com.drawpaint.app.engine.PenButtonAction
import com.drawpaint.app.engine.PressureProfile

/** Preferensi UI yang bisa berubah dari panel pengaturan. */
data class UiPrefs(
    val fingerDraws: Boolean,
    val prediction: Boolean,
    val showLatency: Boolean,
    val penButton: PenButtonAction,
    val gestureUndo: Boolean,
    val gestureRedo: Boolean,
    val longPressPick: Boolean,
    val rotateCanvas: Boolean,
    val leftHanded: Boolean,
    val timelapse: Boolean,
    val autoBackup: Boolean,
    val toolbar: List<String>,
    val noteToolbar: List<String>,
) {
    fun save(s: AppSettings) {
        s.fingerDraws = fingerDraws; s.prediction = prediction; s.showLatency = showLatency; s.penButton = penButton
        s.gestureUndo = gestureUndo; s.gestureRedo = gestureRedo; s.longPressPick = longPressPick; s.rotateCanvas = rotateCanvas
        s.leftHanded = leftHanded; s.timelapse = timelapse; s.autoBackup = autoBackup; s.toolbar = toolbar; s.noteToolbar = noteToolbar
    }

    companion object {
        fun load(s: AppSettings) = UiPrefs(
            s.fingerDraws, s.prediction, s.showLatency, s.penButton, s.gestureUndo, s.gestureRedo, s.longPressPick,
            s.rotateCanvas, s.leftHanded, s.timelapse, s.autoBackup, s.toolbar, s.noteToolbar,
        )
    }
}

val ACTION_LABELS = mapOf(
    "gallery" to tr("Rak"), "brush" to "Brush", "eraser" to tr("Penghapus"), "smudge" to "Smudge", "blur" to "Blur",
    "eyedropper" to tr("Pipet"), "color" to tr("Warna"), "layers" to "Layer", "select" to tr("Seleksi"), "transform" to "Transform",
    "fill" to tr("Isi"), "gradient" to tr("Gradien"), "shape" to tr("Bentuk"), "liquify" to "Liquify", "vector" to tr("Vektor"),
    "text" to tr("Teks"), "guides" to tr("Alat bantu"), "adjust" to "Filter", "import" to tr("Impor"), "export" to tr("Ekspor"),
    "reference" to tr("Referensi"), "undo" to tr("Urungkan"), "redo" to tr("Ulangi"), "settings" to tr("Pengaturan"),
    "pen" to tr("Pulpen"), "pencil" to tr("Pensil"), "brushpen" to "Brush pen", "highlighter" to tr("Stabilo"), "image" to tr("Gambar"),
    "zoombox" to tr("Zoom tulis"), "record" to tr("Rekam"), "pages" to tr("Semua halaman"),
    "search" to tr("Cari tulisan"), "totext" to tr("Ke teks"), "share" to tr("Bagikan"), "comments" to tr("Komentar"), "stickers" to tr("Stiker"), "tape" to tr("Selotip"),
    "cards" to tr("Kartu"), "split" to tr("Berdampingan"), "paste" to tr("Tempel tulisan"), "focus" to tr("Timer fokus"),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsPanel(
    prefs: UiPrefs,
    onPrefs: (UiPrefs) -> Unit,
    noteMode: Boolean,
    profiles: List<PressureProfile>,
    activeProfileId: String,
    onSelectProfile: (String) -> Unit,
    onDeleteProfile: (String) -> Unit,
    onCalibrate: () -> Unit,
    workspaces: List<Workspace>,
    onApplyWorkspace: (Workspace) -> Unit,
    onSaveWorkspace: (String) -> Unit,
    onDeleteWorkspace: (Workspace) -> Unit,
    backupFolder: String?,
    onPickBackupFolder: () -> Unit,
    backupFile: String? = null,
    onPickBackupFile: () -> Unit = {},
    onBackupNow: () -> Unit,
    onCanvasSize: () -> Unit,
    onVersions: () -> Unit,
    onTimelapse: () -> Unit,
) {
    var editToolbar by remember { mutableStateOf(false) }
    var namingWs by remember { mutableStateOf(false) }
    var advanced by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SectionTitle(tr("Pengaturan"))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ToolButton(tr("Ukuran canvas"), onClick = onCanvasSize)
            ToolButton(tr("Riwayat versi"), onClick = onVersions)
            ToolButton("Timelapse", onClick = onTimelapse)
        }
        SubTitle(tr("Tampilan"))
        ThemePicker()
        AppLanguageRow()
        SubTitle(tr("Pen & jari"))
        SwitchRow(tr("Jari ikut menggambar"), prefs.fingerDraws) { onPrefs(prefs.copy(fingerDraws = it)) }
        Text(tr("Tombol samping pen"), color = TextPrimary, fontSize = 13.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            PenButtonAction.entries.forEach { a ->
                ToolButton(a.label, selected = prefs.penButton == a) { onPrefs(prefs.copy(penButton = a)) }
            }
        }
        SubTitle(tr("Gestur"))
        SwitchRow(tr("Ketuk dua jari = undo"), prefs.gestureUndo) { onPrefs(prefs.copy(gestureUndo = it)) }
        SwitchRow(tr("Ketuk tiga jari = redo"), prefs.gestureRedo) { onPrefs(prefs.copy(gestureRedo = it)) }
        SwitchRow(tr("Tekan lama = pipet"), prefs.longPressPick) { onPrefs(prefs.copy(longPressPick = it)) }
        SwitchRow(tr("Putar canvas dengan dua jari"), prefs.rotateCanvas) { onPrefs(prefs.copy(rotateCanvas = it)) }

        SubTitle(tr("Tampilan"))
        SwitchRow(tr("Mode kidal (toolbar di kanan)"), prefs.leftHanded) { onPrefs(prefs.copy(leftHanded = it)) }
        ToolButton(if (editToolbar) tr("Selesai atur toolbar") else tr("Atur toolbar"), Modifier.fillMaxWidth(), selected = editToolbar) { editToolbar = !editToolbar }
        if (editToolbar) {
            if (noteMode) ToolbarEditor(prefs.noteToolbar, AppSettings.NOTE_ACTIONS) { onPrefs(prefs.copy(noteToolbar = it)) }
            else ToolbarEditor(prefs.toolbar, AppSettings.ALL_ACTIONS) { onPrefs(prefs.copy(toolbar = it)) }
        }

        // Jarang dipakai saat mencatat: dilipat supaya daftar setelan utamanya pendek.
        ToolButton(if (advanced) tr("Sembunyikan setelan lanjutan") else tr("Setelan lanjutan"), Modifier.fillMaxWidth(), selected = advanced) { advanced = !advanced }
        if (advanced) {
        SwitchRow(tr("Prediksi gerakan pen"), prefs.prediction) { onPrefs(prefs.copy(prediction = it)) }
        SwitchRow(tr("Tampilkan jeda input"), prefs.showLatency) { onPrefs(prefs.copy(showLatency = it)) }
        if (!noteMode) {
        SubTitle("Workspace")
        workspaces.forEach { ws ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(ws.name, color = TextPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = { onApplyWorkspace(ws) }) { Text(tr("Pakai")) }
                TextButton(onClick = { onDeleteWorkspace(ws) }) { Text(tr("Hapus")) }
            }
        }
        ToolButton(tr("Simpan workspace sekarang"), Modifier.fillMaxWidth()) { namingWs = true }
        }

        SubTitle(tr("Profil tekanan pen"))
        profiles.forEach { p ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = p.id == activeProfileId, onClick = { onSelectProfile(p.id) })
                Column(Modifier.weight(1f)) {
                    Text(p.name, color = TextPrimary, fontSize = 13.sp)
                    Text(String.format(java.util.Locale.US, tr("rentang %.2f–%.2f"), p.min, p.max), color = TextSecondary, fontSize = 11.sp)
                }
                if (p.id != PressureProfile.Default.id) TextButton(onClick = { onDeleteProfile(p.id) }) { Text(tr("Hapus")) }
            }
        }
        ToolButton(tr("Kalibrasi pen baru"), Modifier.fillMaxWidth(), onClick = onCalibrate)
        }

        if (noteMode) {
            SubTitle(tr("Tinta catatan"))
            var vectorInk by remember { mutableStateOf(com.drawpaint.app.data.NotebookStore.defaultVectorInk) }
            val ctx = androidx.compose.ui.platform.LocalContext.current
            SwitchRow(tr("Tinta vektor untuk halaman baru"), vectorInk) {
                vectorInk = it
                com.drawpaint.app.data.NotebookStore.defaultVectorInk = it
                com.drawpaint.app.data.AppSettings(ctx).vectorInk = it
            }
            Text(tr("Tinta vektor: penghapus menghapus goresan utuh, goresan terpilih bisa diwarnai ulang (Seleksi → Warnai goresan), ") +
                tr("dan geser/ubah ukuran tidak membuat tulisan buram. Halaman lama tetap seperti semula."), color = TextSecondary, fontSize = 11.sp)
        }

        SubTitle(tr("Timelapse & cadangan"))
        SwitchRow(tr("Rekam timelapse"), prefs.timelapse) { onPrefs(prefs.copy(timelapse = it)) }
        Text(if (backupFile == null) tr("Google Drive: belum dipilih.") else tr("Google Drive / file: %1\$s", backupFile), color = TextSecondary, fontSize = 11.sp)
        Text(if (backupFolder == null) tr("Folder di perangkat: belum dipilih.") else tr("Folder di perangkat: %1\$s", backupFolder), color = TextSecondary, fontSize = 11.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ToolButton(tr("Simpan ke Drive…"), Modifier.weight(1f), onClick = onPickBackupFile)
            ToolButton(tr("Pilih folder"), Modifier.weight(1f), onClick = onPickBackupFolder)
        }
        ToolButton(tr("Cadangkan sekarang"), Modifier.fillMaxWidth(), enabled = backupFolder != null || backupFile != null, onClick = onBackupNow)
        SwitchRow(tr("Cadangan otomatis harian"), prefs.autoBackup) { onPrefs(prefs.copy(autoBackup = it)) }
        Text(tr("Simpan ke Drive: pilih Google Drive di layar simpan. File itu ditimpa dengan cadangan terbaru setiap hari. ") +
            tr("Folder di perangkat menyimpan 7 cadangan terakhir."), color = TextSecondary, fontSize = 11.sp)

        HorizontalDivider(Modifier.padding(vertical = 8.dp), color = ChromeBorder)
        Text(
            tr("Gestur: dua jari geser/cubit/putar canvas, ketuk dua jari = undo, ketuk tiga jari = redo, tekan lama satu jari = pipet. ") +
                tr("Tahan pen di akhir goresan untuk QuickShape."),
            color = TextSecondary, fontSize = 12.sp,
        )
        Spacer(Modifier.height(4.dp))
    }
    if (namingWs) {
        TextInputDialog(tr("Nama workspace"), "Workspace ${workspaces.size + 1}", onDismiss = { namingWs = false }) { onSaveWorkspace(it); namingWs = false }
    }
}

@Composable
private fun ToolbarEditor(toolbar: List<String>, available: List<String>, onChange: (List<String>) -> Unit) {
    // Yang selalu ada di bar atas tidak ikut diatur; urutannya tetap dibiarkan di daftar tersimpan.
    val fixed = setOf("gallery", "undo", "redo", "settings", "pages")
    Column {
        Text(tr("Alat paling atas tampil di samping kanvas. Yang tidak muat atau tidak dicentang tetap ada di \"Lainnya\"."), color = TextSecondary, fontSize = 12.sp)
        toolbar.forEach { id ->
            if (id !in fixed) Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = true, onCheckedChange = { onChange(toolbar - id) })
                Icon(ToolIcons.of(id), null, Modifier.padding(end = 8.dp).size(20.dp), tint = TextPrimary)
                Text(ACTION_LABELS[id] ?: id, color = TextPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                listOf(-1 to "▲", 1 to "▼").forEach { (d, sign) ->
                    val moved = ToolLayout.move(toolbar, id, d, fixed)
                    TextButton(enabled = moved != toolbar, onClick = { onChange(moved) }) { Text(sign) }
                }
            }
        }
        available.filter { it !in toolbar && it !in fixed }.forEach { id ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = false, onCheckedChange = { onChange(toolbar + id) })
                Icon(ToolIcons.of(id), null, Modifier.padding(end = 8.dp).size(20.dp), tint = TextSecondary)
                Text(ACTION_LABELS[id] ?: id, color = TextSecondary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
            }
        }
    }
}


/** Bahasa per aplikasi (Android 13+). Versi lebih lama mengikuti bahasa sistem. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun AppLanguageRow() {
    if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) return
    val context = androidx.compose.ui.platform.LocalContext.current
    val manager = remember { context.getSystemService(android.app.LocaleManager::class.java) }
    var tag by remember { mutableStateOf(manager.applicationLocales.toLanguageTags()) }
    SubTitle(androidx.compose.ui.res.stringResource(com.drawpaint.app.R.string.language))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("" to androidx.compose.ui.res.stringResource(com.drawpaint.app.R.string.language_system), "id" to tr("Indonesia"), "en" to "English").forEach { (t, label) ->
            ToolButton(label, selected = tag.substringBefore('-') == t) {
                tag = t
                manager.applicationLocales = android.os.LocaleList.forLanguageTags(t)
            }
        }
    }
    Text(androidx.compose.ui.res.stringResource(com.drawpaint.app.R.string.language_note), color = TextSecondary, fontSize = 12.sp)
}
