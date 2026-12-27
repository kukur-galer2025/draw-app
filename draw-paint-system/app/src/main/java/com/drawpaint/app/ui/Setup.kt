package com.drawpaint.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.drawpaint.app.data.AppSettings
import com.drawpaint.app.data.Backup
import com.drawpaint.app.data.Dock
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.data.PaperSpec
import com.drawpaint.app.data.quietly
import com.drawpaint.app.engine.InputMode
import com.drawpaint.app.engine.PageFlow
import com.drawpaint.app.engine.PalmGuard
import com.drawpaint.app.engine.PenButtonAction
import com.drawpaint.app.engine.PenRouter
import com.drawpaint.app.engine.PressureProfile
import com.drawpaint.app.engine.Smoothing
import com.drawpaint.app.tr

/** Preferensi menulis dan menggambar. */
data class UiPrefs(
    val inputMode: InputMode,
    val palmGuard: PalmGuard,
    val hoverCursor: Boolean,
    val prediction: Boolean,
    val showLatency: Boolean,
    val penButton: PenButtonAction,
    val penButton2: PenButtonAction,
    val gestureUndo: Boolean,
    val gestureRedo: Boolean,
    val longPressPick: Boolean,
    val rotateCanvas: Boolean,
    val doubleTapZoom: Boolean,
    val pageFlow: PageFlow,
    val leftHanded: Boolean,
    val timelapse: Boolean,
    val timelapseNotes: Boolean,
    val drawTools: List<String>,
    val noteTools: List<String>,
    val toolDock: Dock,
    val scribbleErase: Boolean,
    val loopSelect: Boolean,
    val smoothing: Smoothing,
    val quickShape: Boolean,
    val eraseOnce: Boolean,
    val vectorInk: Boolean,
    val alignThings: Boolean,
) {
    fun save(s: AppSettings) {
        s.inputMode = inputMode; s.palmGuard = palmGuard; s.hoverCursor = hoverCursor; s.prediction = prediction; s.showLatency = showLatency; s.penButton = penButton; s.penButton2 = penButton2
        s.gestureUndo = gestureUndo; s.gestureRedo = gestureRedo; s.longPressPick = longPressPick; s.rotateCanvas = rotateCanvas; s.doubleTapZoom = doubleTapZoom; s.pageFlow = pageFlow
        s.leftHanded = leftHanded; s.timelapse = timelapse; s.timelapseNotes = timelapseNotes; s.drawTools = drawTools; s.noteTools = noteTools; s.toolDock = toolDock
        s.scribbleErase = scribbleErase; s.loopSelect = loopSelect; s.smoothing = smoothing
        s.quickShape = quickShape; s.eraseOnce = eraseOnce; s.vectorInk = vectorInk; s.alignThings = alignThings
        NotebookStore.defaultVectorInk = vectorInk
    }

    companion object {
        fun load(s: AppSettings) = UiPrefs(
            s.inputMode, s.palmGuard, s.hoverCursor, s.prediction, s.showLatency, s.penButton, s.penButton2, s.gestureUndo, s.gestureRedo, s.longPressPick,
            s.rotateCanvas, s.doubleTapZoom, s.pageFlow, s.leftHanded, s.timelapse, s.timelapseNotes, s.drawTools, s.noteTools, s.toolDock, s.scribbleErase, s.loopSelect, s.smoothing, s.quickShape, s.eraseOnce, s.vectorInk, s.alignThings,
        )
    }
}

/**
 * Pengaturan aplikasi sebagai state. Halaman Pengaturan, rak, dan editor memakai objek yang sama, jadi yang tertulis di
 * layar selalu sama dengan yang berlaku di kanvas.
 */
@Stable
class Setup(val context: Context, val store: AppSettings) {
    var prefs by mutableStateOf(UiPrefs.load(store))
        private set

    fun change(v: UiPrefs) { if (v == prefs) return; prefs = v; v.save(store) }
    fun edit(f: (UiPrefs) -> UiPrefs) = change(f(prefs))

    // ---------------------------------------------------------------- tekanan pena

    var profiles by mutableStateOf(store.pressureProfiles)
        private set
    var profileId by mutableStateOf(store.activeProfileId)
        private set
    val profile get() = profiles.firstOrNull { it.id == profileId } ?: PressureProfile.Default

    fun useProfile(id: String) { profileId = id; store.activeProfileId = id }
    fun addProfile(p: PressureProfile) { profiles = profiles + p; store.pressureProfiles = profiles; useProfile(p.id) }
    /** Ganti profil dengan id yang sama, atau tambahkan, lalu pakai. */
    fun putProfile(p: PressureProfile) {
        if (profiles.none { it.id == p.id }) { addProfile(p); return }
        profiles = profiles.map { if (it.id == p.id) p else it }; store.pressureProfiles = profiles; useProfile(p.id)
    }
    /** Nama untuk hasil kalibrasi berikutnya. */
    fun penName(): String { val used = profiles.mapTo(HashSet()) { it.name }; return generateSequence(1) { it + 1 }.map { tr("Pena %1\$s", it) }.first { it !in used } }
    fun removeProfile(id: String) {
        profiles = profiles.filter { it.id != id }; store.pressureProfiles = profiles
        if (profileId == id) useProfile(PressureProfile.Default.id)
    }

    // ---------------------------------------------------------------- tombol pena

    /** Tombol keyboard yang dikirim pena -> tombol pena 1 atau 2. */
    var penKeys by mutableStateOf(store.penKeys)
        private set

    init { PenRouter.keys = PenRouter.DEFAULT_KEYS + penKeys }

    fun teachKey(code: Int, which: Int) = keys(penKeys + (code to which))
    fun forgetKeys(which: Int) = keys(penKeys.filterValues { it != which })
    private fun keys(v: Map<Int, Int>) { penKeys = v; store.penKeys = v; PenRouter.keys = PenRouter.DEFAULT_KEYS + v }

    // ---------------------------------------------------------------- buku baru & privasi

    var defaultPaper by mutableStateOf(store.defaultPaper)
        private set
    fun paperFor(v: PaperSpec) { defaultPaper = v; store.defaultPaper = v }

    /** Seluruh aplikasi dikunci dengan kunci layar perangkat. */
    var appLock by mutableStateOf(store.appLock)
        private set
    fun lockApp(on: Boolean) { appLock = on; store.appLock = on }

    // ---------------------------------------------------------------- cadangan

    var backupFile by mutableStateOf(store.backupFile)
        private set
    var backupTree by mutableStateOf(store.backupTree)
        private set
    var autoBackup by mutableStateOf(store.autoBackup)
        private set
    var backupAt by mutableStateOf(store.backupAt)
        private set
    val hasBackupTarget get() = backupFile != null || backupTree != null

    fun backupTo(uri: Uri, folder: Boolean) {
        quietly { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
        if (folder) { backupTree = uri.toString(); store.backupTree = backupTree } else { backupFile = uri.toString(); store.backupFile = backupFile }
        Backup.schedule(context, autoBackup)
    }

    fun forgetBackup(folder: Boolean) {
        if (folder) { backupTree = null; store.backupTree = null } else { backupFile = null; store.backupFile = null }
        if (!hasBackupTarget) autoBackup(false)
    }

    fun autoBackup(on: Boolean) { autoBackup = on && hasBackupTarget; store.autoBackup = autoBackup; Backup.schedule(context, autoBackup) }
    fun backedUp() { backupAt = store.backupAt }
}
