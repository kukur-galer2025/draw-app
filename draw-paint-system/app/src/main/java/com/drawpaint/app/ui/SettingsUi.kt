package com.drawpaint.app.ui

import android.app.LocaleManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.LocaleList
import android.text.format.DateUtils
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.DrawPaintApp
import com.drawpaint.app.R
import com.drawpaint.app.data.AppSettings
import com.drawpaint.app.data.AppUpdate
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.Backup
import com.drawpaint.app.data.BookLock
import com.drawpaint.app.data.Dock
import com.drawpaint.app.data.StorageUsage
import com.drawpaint.app.data.Tools
import com.drawpaint.app.data.cloud.Cloud
import com.drawpaint.app.data.reasonOf
import com.drawpaint.app.engine.InputMode
import com.drawpaint.app.engine.PalmGuard
import com.drawpaint.app.engine.PenButtonAction
import com.drawpaint.app.engine.PenRouter
import com.drawpaint.app.engine.PressureProfile
import com.drawpaint.app.engine.Smoothing
import com.drawpaint.app.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.log2
import kotlin.math.pow
import android.view.MotionEvent

/** Halaman di Pengaturan. [ALL] = daftar semua halaman (di layar lebar daftarnya selalu tampil di kiri). */
enum class SettingsPage(val label: String, val icon: String, val note: String) {
    ALL(tr("Pengaturan"), "settings", ""),
    GENERAL(tr("Umum"), "settings", tr("Bahasa dan kertas untuk buku baru")),
    LOOK(tr("Tampilan"), "palette", tr("Terang, gelap, warna aksen, dan tangan kiri")),
    PEN(tr("Pena & telapak"), "stylus", tr("Tekanan, telapak tangan, dan tombol pena")),
    WRITE(tr("Menulis"), "pen", tr("Rapikan bentuk, coret untuk menghapus, dan toolbar")),
    GESTURES(tr("Gestur dan pintasan"), "gesture", tr("Ketukan jari, arah halaman, dan keyboard")),
    DATA(tr("Data & cadangan"), "storage", tr("Cadangan, pemulihan, dan ruang penyimpanan")),
    PRIVACY(tr("Akun & privasi"), "shield", tr("Akun, kunci aplikasi, dan sinkronisasi")),
    ABOUT(tr("Tentang"), "info", tr("Versi, panduan awal, dan lisensi")),
    PEN_TEST(tr("Uji pena"), "stylus", ""),
    TOOLBAR(tr("Atur toolbar"), "sort", "");

    /** Halaman tempat kembali; null = ada di daftar utama. */
    val parent: SettingsPage? get() = when (this) { PEN_TEST -> PEN; TOOLBAR -> WRITE; else -> null }

    companion object { val menu = listOf(GENERAL, LOOK, PEN, WRITE, GESTURES, DATA, PRIVACY, ABOUT) }
}

/** Yang dibutuhkan Pengaturan dari aplikasi; sama untuk rak dan editor. */
class SettingsHost(
    val setup: Setup, val store: ArtworkStore, val cloud: Cloud,
    val account: () -> Unit, val intro: () -> Unit, val trash: () -> Unit,
    /** Isi rak berubah (mis. cadangan dipulihkan). */
    val changed: () -> Unit,
)

/** Pengaturan di atas buku yang sedang terbuka. */
@Composable
internal fun SettingsOverlay(host: SettingsHost, page: SettingsPage, onClose: () -> Unit) {
    // Kursor dan tombol pena tidak boleh sampai ke kanvas yang tertutup.
    DisposableEffect(Unit) { PenRouter.covered = true; onDispose { PenRouter.covered = false } }
    ListenShortcuts { k -> if (k == Shortcut.CANCEL) onClose(); true }
    Box(Modifier.fillMaxSize().background(AppBackground).pointerInput(Unit) { detectTapGestures { } }.enterFade()) { SettingsPane(host, Modifier.fillMaxSize(), page, onClose) }
}

/** Isi Pengaturan: dua kolom di layar lebar, satu halaman bergantian di HP. */
@Composable
internal fun SettingsPane(host: SettingsHost, modifier: Modifier = Modifier, start: SettingsPage = SettingsPage.ALL, onClose: (() -> Unit)? = null) {
    BoxWithConstraints(modifier) {
        val wide = maxWidth >= 720.dp
        var page by rememberSaveable { mutableStateOf(start) }
        val shown = if (wide && page == SettingsPage.ALL) SettingsPage.GENERAL else page
        val inner: (() -> Unit)? = shown.parent?.let { p -> { page = p } } ?: if (!wide && page != SettingsPage.ALL) ({ page = SettingsPage.ALL }) else null
        val up = inner ?: onClose
        BackHandler(up != null) { up?.invoke() }
        Row(Modifier.fillMaxSize()) {
            if (wide) {
                Column(Modifier.width(272.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(Modifier.padding(bottom = 12.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (onClose != null) IconBtn("back", tr("Kembali"), onClose)
                        Text(SettingsPage.ALL.label, color = TextPrimary, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = if (onClose != null) 4.dp else 12.dp))
                    }
                    SettingsPage.menu.forEach { p -> PickRow(p.label, p == shown || p == shown.parent, { page = p }, icon = p.icon) }
                }
                Box(Modifier.width(1.dp).fillMaxHeight().background(ChromeBorder))
            }
            key(shown) {
                Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(horizontal = if (wide) 32.dp else 16.dp, vertical = 16.dp).widthIn(max = 700.dp).enterFade(Motion.SELECT),
                    verticalArrangement = Arrangement.spacedBy(22.dp)) {
                    Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        val back = if (wide) inner else up
                        if (back != null) IconBtn("back", tr("Kembali"), back, Modifier.offset(x = (-8).dp))
                        Text(shown.label, color = TextPrimary, style = MaterialTheme.typography.headlineSmall)
                    }
                    when (shown) {
                        SettingsPage.ALL -> SettingGroup(null) {
                            SettingsPage.menu.forEachIndexed { i, p -> if (i > 0) RowDivider(); LinkRow(p.label, { page = p }, note = p.note, icon = p.icon) }
                        }
                        SettingsPage.GENERAL -> GeneralPage(host)
                        SettingsPage.LOOK -> LookPage(host.setup)
                        SettingsPage.PEN -> PenPage(host.setup) { page = SettingsPage.PEN_TEST }
                        SettingsPage.WRITE -> WritePage(host.setup) { page = SettingsPage.TOOLBAR }
                        SettingsPage.GESTURES -> GesturesPage(host.setup)
                        SettingsPage.DATA -> DataPage(host, inEditor = onClose != null)
                        SettingsPage.PRIVACY -> PrivacyPage(host)
                        SettingsPage.ABOUT -> AboutPage(host)
                        SettingsPage.PEN_TEST -> PenTestPage(host.setup)
                        SettingsPage.TOOLBAR -> ToolbarPage(host.setup)
                    }
                }
            }
        }
    }
}

// ================================================================ umum

@Composable
private fun GeneralPage(host: SettingsHost) {
    val setup = host.setup
    var picking by remember { mutableStateOf(false) }
    val paper = setup.defaultPaper
    SettingGroup(tr("Buku baru"), note = tr("Dipakai sebagai pilihan awal saat membuat buku. Buku yang sudah ada tidak berubah.")) {
        LinkRow(tr("Kertas awal"), { picking = true }, note = listOf(paper.pattern.label, paper.sizeLabel, paper.color.label).joinToString(" · "), icon = "template")
    }
    if (Build.VERSION.SDK_INT >= 33) {
        val context = LocalContext.current
        val manager = remember { context.getSystemService(LocaleManager::class.java) }
        var tag by remember { mutableStateOf(manager.applicationLocales.toLanguageTags().substringBefore('-')) }
        SettingGroup(stringResource(R.string.language), note = stringResource(R.string.language_note)) {
            Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                listOf("" to stringResource(R.string.language_system), "id" to "Bahasa Indonesia", "en" to "English").forEach { (t, label) ->
                    PickRow(label, tag == t, { if (tag != t) { tag = t; manager.applicationLocales = LocaleList.forLanguageTags(t) } })
                }
            }
        }
    }
    if (picking) NewBookScreen(BookDraft("", paper), host.store, emptyList(), { picking = false }, paperOnly = true) { picking = false; setup.paperFor(it.paper) }
}

// ================================================================ tampilan

@Composable
private fun LookPage(setup: Setup) {
    val theme = LocalThemeSetting.current
    SettingGroup(tr("Tema"), note = tr("Tema hanya mengubah aplikasi. Warna kertas dan tulisanmu tetap sama.")) {
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(ThemeMode.SYSTEM to tr("Ikuti sistem"), ThemeMode.LIGHT to tr("Terang"), ThemeMode.DARK to tr("Gelap")).forEach { (mode, label) ->
                val on = theme.mode == mode
                SelectCard(on, { theme.set(mode) }, Modifier.weight(1f).widthIn(max = 180.dp), label = label) {
                    Column(Modifier.fillMaxWidth().padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemeSketch(mode, Modifier.fillMaxWidth().height(72.dp))
                        Text(label, color = if (on) AccentStrong else TextPrimary, fontSize = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
                    }
                }
            }
        }
    }
    SettingGroup(tr("Warna aksen")) {
        FieldRow(tr("Pilihan aktif dan tombol utama"), value = AppTheme.accent.label) {
            Row(Modifier.offset(x = (-6).dp)) {
                AccentChoice.entries.forEach { c ->
                    ColorDot((if (AppTheme.dark) c.dark else c.light).main.toArgb(), AppTheme.accent == c, label = c.label) { AppTheme.accent = c; setup.store.accent = c.name }
                }
            }
        }
    }
    SettingGroup(tr("Sentuhan")) {
        var haptics by remember { mutableStateOf(Feel.haptics) }
        ToggleRow(tr("Getaran ringan"), haptics, { haptics = it; Feel.haptics = it; setup.store.haptics = it }, tr("Terasa saat memilih warna, kertas, atau alat"))
        RowDivider()
        ToggleRow(tr("Tangan kiri"), setup.prefs.leftHanded, { v -> setup.edit { it.copy(leftHanded = v) } }, tr("Alat dan panel pindah ke sisi kanan, jauh dari tangan yang menulis"))
    }
}

/** Gambar kecil layar aplikasi dalam tema [mode]. */
@Composable
private fun ThemeSketch(mode: ThemeMode, modifier: Modifier) {
    val accent = AppTheme.accent
    Canvas(modifier.clip(Radii.small)) {
        fun part(dark: Boolean) {
            val bg = if (dark) Palette.Neutral950 else Palette.Neutral50; val card = if (dark) Palette.Neutral800 else Color.White
            val text = if (dark) Palette.Neutral300 else Palette.Neutral400; val main = (if (dark) accent.dark else accent.light).main
            val u = size.height / 12
            drawRect(bg)
            drawRect(card, size = Size(size.width * 0.24f, size.height))
            drawRoundRect(main, Offset(size.width * 0.05f, u * 2), Size(size.width * 0.14f, u * 1.2f), CornerRadius(u))
            for (i in 1..2) drawRoundRect(text, Offset(size.width * 0.05f, u * (2 + i * 2.4f)), Size(size.width * 0.12f, u * 0.9f), CornerRadius(u))
            for (i in 0..1) drawRoundRect(card, Offset(size.width * (0.32f + i * 0.33f), u * 2), Size(size.width * 0.27f, u * 8), CornerRadius(u))
            drawRoundRect(main, Offset(size.width * 0.36f, u * 3.2f), Size(size.width * 0.12f, u * 0.9f), CornerRadius(u))
        }
        when (mode) {
            ThemeMode.LIGHT -> part(false)
            ThemeMode.DARK -> part(true)
            ThemeMode.SYSTEM -> { part(false); clipRect(left = size.width / 2) { part(true) } }
        }
    }
}

// ================================================================ pena

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PenPage(setup: Setup, onTest: () -> Unit) {
    val p = setup.prefs
    val pad = remember { PenPadState() }
    var action by remember { mutableIntStateOf(0) }
    var teaching by remember { mutableIntStateOf(0) }
    var calibrating by remember { mutableStateOf(false) }

    PenPad(pad, setup, tr("Coba menulis di sini sambil mengubah pengaturan di bawah"), Modifier.fillMaxWidth().height(if (shortScreen()) 130.dp else 170.dp))
    SettingGroup(null) {
        LinkRow(tr("Uji pena"), onTest, note = tr("Periksa tekanan, telapak, kecepatan, dan tombol pena"), icon = "stylus")
        RowDivider()
        LinkRow(tr("Bersihkan kotak"), { pad.view?.clear() }, icon = "eraser", trailing = null)
    }

    SettingGroup(tr("Yang menulis")) {
        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            InputMode.entries.forEach { m -> PickRow(m.label, p.inputMode == m, { setup.edit { it.copy(inputMode = m) } }, note = m.note) }
        }
    }

    SettingGroup(tr("Telapak tangan")) {
        FieldRow(tr("Kepekaan"), note = when (p.palmGuard) {
            PalmGuard.LIGHT -> tr("Jari paling cepat bereaksi. Pilih ini kalau telapakmu jarang menempel.")
            PalmGuard.NORMAL -> tr("Sentuhan di dekat pena diabaikan sebentar setelah pena diangkat.")
            PalmGuard.STRONG -> tr("Sentuhan di dekat pena diabaikan lebih lama. Pilih ini kalau halaman masih ikut bergeser.")
        }) { Segmented(PalmGuard.entries.map { it to it.label }, p.palmGuard, { g -> setup.edit { it.copy(palmGuard = g) } }, Modifier.fillMaxWidth()) }
    }

    val profile = setup.profile
    SettingGroup(tr("Tekanan"), note = tr("Berlaku untuk pena dan kuas yang mengikuti tekanan. Gel, fineliner, dan spidol selalu sama tebal.")) {
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            PressureGraph(profile, Modifier.weight(1f).height(150.dp), pad.live.pressure.takeIf { pad.live.touching })
            FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                setup.profiles.forEach { x -> Choice(x.name, x.id == profile.id, { setup.useProfile(x.id) }) }
            }
        }
        if (!profile.fixed) {
            RowDivider()
            FieldRow(tr("Rasa tekanan")) {
                AppSlider(gammaToSlider(profile.gamma), { t ->
                    val g = sliderToGamma(t)
                    // Pilihan bawaan tidak diubah; geseran pertama membuat profil "Kustom".
                    if (PressureProfile.presets.any { it.id == profile.id }) setup.putProfile(PressureProfile(CUSTOM, tr("Kustom"), profile.min, profile.max, g)) else setup.putProfile(profile.copy(gamma = g))
                }, label = tr("Rasa tekanan"))
                Row { Text(tr("Ringan"), color = TextSecondary, fontSize = 12.sp, modifier = Modifier.weight(1f)); Text(tr("Kuat"), color = TextSecondary, fontSize = 12.sp) }
            }
        }
        RowDivider()
        LinkRow(tr("Kalibrasi dengan penamu"), { calibrating = true }, note = tr("Dua goresan: satu ringan, satu kuat"), icon = "target")
        if (PressureProfile.presets.none { it.id == profile.id }) { RowDivider(); LinkRow(tr("Hapus profil \"%1\$s\"", profile.name), { setup.removeProfile(profile.id) }, icon = "delete", danger = true, trailing = null) }
    }

    SettingGroup(tr("Garis")) {
        FieldRow(tr("Penghalus"), note = when (p.smoothing) {
            Smoothing.OFF -> tr("Garis persis seperti gerakan pena, termasuk getarannya.")
            Smoothing.LOW -> tr("Getaran kecil hilang dan tulisan kecil tetap tajam. Cocok untuk mencatat.")
            Smoothing.MEDIUM -> tr("Garis lebih tenang. Cocok untuk judul dan gambar.")
            Smoothing.HIGH -> tr("Paling halus, tapi tikungan tajam ikut membulat.")
        }) { Segmented(Smoothing.entries.map { it to it.label }, p.smoothing, { v -> setup.edit { it.copy(smoothing = v) } }, Modifier.fillMaxWidth()) }
        RowDivider()
        ToggleRow(tr("Prediksi gerakan"), p.prediction, { v -> setup.edit { it.copy(prediction = v) } }, tr("Tinta terasa lebih dekat dengan ujung pena. Hanya di layar, tidak ikut tersimpan."))
        RowDivider()
        ToggleRow(tr("Lingkaran ujung pena"), p.hoverCursor, { v -> setup.edit { it.copy(hoverCursor = v) } }, tr("Tampil saat pena melayang di atas layar, kalau penanya mendukung"))
    }

    SettingGroup(tr("Tombol pena"), note = tr("Tombol yang dipakai sistem (mis. untuk tangkapan layar) tidak sampai ke aplikasi.")) {
        LinkRow(tr("Tombol 1"), { action = 1 }, note = tr("Yang paling dekat dengan ujung pena"), value = p.penButton.label)
        RowDivider()
        LinkRow(tr("Tombol 2"), { action = 2 }, value = p.penButton2.label)
        RowDivider()
        if (teaching == 0) LinkRow(tr("Ajari tombol"), { teaching = 1 }, note = tr("Untuk pena Bluetooth yang tombolnya belum bereaksi"), icon = "keyboard") else TeachRow(setup, teaching, { teaching = it })
    }

    SettingGroup(tr("Lanjutan")) {
        ToggleRow(tr("Tampilkan jeda input"), p.showLatency, { v -> setup.edit { it.copy(showLatency = v) } }, tr("Angka milidetik di sudut kanvas, dari sentuhan sampai digambar aplikasi"))
    }

    if (action != 0) AppSheet(tr("Tombol pena %1\$s", action), { action = 0 }, width = 440.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val now = if (action == 1) p.penButton else p.penButton2
            PenButtonAction.entries.forEach { a ->
                PickRow(a.label, now == a, { setup.edit { if (action == 1) it.copy(penButton = a) else it.copy(penButton2 = a) }; action = 0 }, note = if (a.hold) tr("Selama tombolnya ditahan") else null)
            }
        }
    }
    if (calibrating) CalibrationSheet(setup) { calibrating = false }
}

private const val CUSTOM = "custom"
/** Penggeser 0..1 ke pangkat kurva 0,4..2,5; tengahnya garis lurus. */
internal fun sliderToGamma(t: Float) = 2f.pow((t - 0.5f) * 2.64f)
internal fun gammaToSlider(g: Float) = (log2(g) / 2.64f + 0.5f).coerceIn(0f, 1f)

/** Tombol yang tidak boleh dipelajari sebagai tombol pena. */
private val RESERVED = setOf(KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_POWER, KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE, KeyEvent.KEYCODE_UNKNOWN)

/** Menunggu pengguna menekan tombol penanya, lalu mengingat kodenya. */
@Composable
private fun TeachRow(setup: Setup, which: Int, onWhich: (Int) -> Unit) {
    var done by remember(which) { mutableStateOf<String?>(null) }
    DisposableEffect(which) {
        val before = PenRouter.probe
        val probe = object : PenRouter.Probe {
            override fun key(e: KeyEvent): Boolean {
                if (e.keyCode in RESERVED) return false
                if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) {
                    if (e.keyCode !in PenRouter.DEFAULT_KEYS) setup.teachKey(e.keyCode, which)
                    done = KeyEvent.keyCodeToString(e.keyCode).removePrefix("KEYCODE_")
                }
                return true
            }
            override fun pen(e: MotionEvent) { if (e.actionMasked == MotionEvent.ACTION_BUTTON_PRESS) done = "" }
        }
        PenRouter.probe = probe
        onDispose { if (PenRouter.probe === probe) PenRouter.probe = before }
    }
    val known = setup.penKeys.filterValues { it == which }.keys
    Column(Modifier.fillMaxWidth().background(AccentSelected).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Segmented(listOf(1 to tr("Tombol 1"), 2 to tr("Tombol 2")), which, onWhich, Modifier.fillMaxWidth())
        val d = done
        Text(when { d == null -> tr("Tekan tombol %1\$s di penamu sekarang…", which); d.isEmpty() -> tr("Tombol ini sudah dikenali langsung oleh Android, tidak perlu diajari."); else -> tr("Tersimpan: tombol %1\$s (%2\$s)", which, d) },
            color = AccentStrong, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppButton(tr("Selesai"), { onWhich(0) }, height = 44.dp)
            if (known.isNotEmpty()) AppButton(tr("Lupakan"), { setup.forgetKeys(which); done = null }, kind = ButtonKind.TEXT, height = 44.dp)
        }
    }
}

// ================================================================ menulis

@Composable
private fun WritePage(setup: Setup, onToolbar: () -> Unit) {
    val p = setup.prefs
    SettingGroup(null) { LinkRow(tr("Atur toolbar"), onToolbar, note = tr("Pilih alat yang tampil dan urutannya"), icon = "sort") }
    SettingGroup(tr("Bantuan menulis")) {
        ToggleRow(tr("Rapikan bentuk"), p.quickShape, { v -> setup.edit { it.copy(quickShape = v) } }, tr("Tahan pena di akhir goresan: garis, kotak, segitiga, lingkaran, dan panah jadi rapi. Urungkan sekali untuk kembali ke goresan aslinya."))
        RowDivider()
        ToggleRow(tr("Garis perataan"), p.alignThings, { v -> setup.edit { it.copy(alignThings = v) } }, tr("Foto, teks, dan bentuk yang digeser menempel rata ke benda lain dan ke tengah halaman"))
        RowDivider()
        ToggleRow(tr("Coret untuk menghapus"), p.scribbleErase, { v -> setup.edit { it.copy(scribbleErase = v) } }, tr("Coret bolak-balik di atas tulisan, lalu angkat penanya"))
        RowDivider()
        ToggleRow(tr("Lingkari untuk memilih"), p.loopSelect, { v -> setup.edit { it.copy(loopSelect = v) } }, tr("Lingkari tulisan, lalu ketuk di dalamnya. Tidak perlu ganti alat."))
        RowDivider()
        ToggleRow(tr("Kembali ke pena setelah menghapus"), p.eraseOnce, { v -> setup.edit { it.copy(eraseOnce = v) } }, tr("Penghapus dipakai sekali usap, lalu alat sebelumnya kembali"))
    }
    SettingGroup(tr("Tinta")) {
        ToggleRow(tr("Tinta vektor untuk halaman baru"), p.vectorInk, { v -> setup.edit { it.copy(vectorInk = v) } }, tr("Tulisan tetap tajam saat dipindah dan diperbesar, bisa diwarnai ulang, dan dihapus per goresan. Halaman lama tidak berubah."))
    }
    SettingGroup(tr("Timelapse"), note = tr("Rekaman proses menggambar yang bisa disimpan sebagai video. Tersimpan di perangkat dan memakai ruang penyimpanan.")) {
        ToggleRow(tr("Rekam saat membuat sketsa"), p.timelapse, { v -> setup.edit { it.copy(timelapse = v) } })
        RowDivider()
        ToggleRow(tr("Rekam juga di buku catatan"), p.timelapse && p.timelapseNotes, { v -> setup.edit { it.copy(timelapseNotes = v) } }, enabled = p.timelapse)
    }
}

@Composable
private fun ToolbarPage(setup: Setup) {
    var note by rememberSaveable { mutableStateOf(true) }
    val p = setup.prefs
    val shown = if (note) p.noteTools else p.drawTools
    val hidden = Tools.all(note).filter { it !in shown }
    fun save(v: List<String>) { setup.edit { if (note) it.copy(noteTools = v) else it.copy(drawTools = v) } }

    if (LocalConfiguration.current.screenWidthDp >= 600) SettingGroup(tr("Letak di layar"), note = tr("Di layar yang pendek, bar alat selalu di samping supaya halamannya tetap luas.")) {
        Segmented(Dock.entries.map { it to it.label }, p.toolDock, { d -> setup.edit { it.copy(toolDock = d) } }, Modifier.padding(16.dp).fillMaxWidth())
    }
    Segmented(listOf(true to tr("Menulis"), false to tr("Menggambar")), note, { note = it }, Modifier.widthIn(max = 420.dp).fillMaxWidth())
    SettingGroup(tr("Di bar alat"), note = tr("Seret untuk mengubah urutan. Alat yang tidak muat di layar tetap ada di \"Lainnya\".")) {
        ReorderColumn(shown, { it }, 56.dp, { from, to -> save(Order.moved(shown, from, to)) }) { id, lifted, handle ->
            Row(Modifier.fillMaxSize().then(if (lifted) Modifier.floating(Radii.button, 12.dp) else Modifier).padding(start = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(handle.size(48.dp), contentAlignment = Alignment.Center) { Icon(ToolIcons.of("grip"), tr("Seret untuk mengubah urutan"), Modifier.size(22.dp), tint = TextSecondary) }
                Icon(ToolIcons.of(toolIcon(id)), null, Modifier.size(22.dp), tint = TextPrimary)
                Text(toolName(id), color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f).padding(start = 14.dp))
                IconBtn("minus", tr("Sembunyikan %1\$s", toolName(id)), { save(shown - id) }, enabled = shown.size > 1, tint = TextSecondary)
            }
        }
    }
    if (hidden.isNotEmpty()) SettingGroup(tr("Hanya di \"Lainnya\"")) {
        hidden.forEachIndexed { i, id ->
            if (i > 0) RowDivider()
            LinkRow(toolName(id), { save(shown + id) }, icon = toolIcon(id), trailing = "add")
        }
    }
    AppButton(tr("Kembalikan susunan awal"), { save(Tools.default(note)) }, kind = ButtonKind.OUTLINE, icon = "undo", enabled = shown != Tools.default(note))
}

// ================================================================ gestur

@Composable
private fun GesturesPage(setup: Setup) {
    val p = setup.prefs
    SettingGroup(tr("Ketukan jari")) {
        ToggleRow(tr("Dua jari untuk mengurungkan"), p.gestureUndo, { v -> setup.edit { it.copy(gestureUndo = v) } }, icon = "undo")
        RowDivider()
        ToggleRow(tr("Tiga jari untuk mengulangi"), p.gestureRedo, { v -> setup.edit { it.copy(gestureRedo = v) } }, icon = "redo")
        RowDivider()
        ToggleRow(tr("Tahan satu jari untuk mengambil warna"), p.longPressPick, { v -> setup.edit { it.copy(longPressPick = v) } }, icon = "eyedropper")
    }
    SettingGroup(tr("Halaman")) {
        Box(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) { PageFlowPanel(p.pageFlow) { v -> setup.edit { it.copy(pageFlow = v) } } }
        RowDivider()
        ToggleRow(tr("Putar dengan dua jari"), p.rotateCanvas, { v -> setup.edit { it.copy(rotateCanvas = v) } }, tr("Untuk kanvas lukis dan tampilan satu halaman"), icon = "rotate")
        RowDivider()
        ToggleRow(tr("Ketuk dua kali untuk zoom"), p.doubleTapZoom, { v -> setup.edit { it.copy(doubleTapZoom = v) } }, tr("Bergantian antara selebar layar dan halaman penuh"), icon = "fit_width")
    }
    SettingGroup(tr("Selalu aktif"), note = tr("Selama pena menempel di layar, gestur jari berhenti supaya telapak tidak menggeser halaman.")) {
        InfoLine("hand", tr("Geser satu atau dua jari"), tr("Menggeser halaman; satu jari berlaku saat pena yang menulis"))
        RowDivider()
        InfoLine("fit", tr("Cubit dua jari"), tr("Memperbesar dan memperkecil"))
    }
    ShortcutGroup.entries.forEachIndexed { i, g ->
        SettingGroup(if (i == 0) tr("Keyboard fisik") + " · " + g.label else g.label,
            note = tr("Berlaku saat keyboard terhubung ke perangkat ini.").takeIf { i == ShortcutGroup.entries.lastIndex }) {
            Shortcut.entries.filter { it.group == g }.groupBy { it.label }.entries.forEachIndexed { n, (label, all) ->
                if (n > 0) RowDivider()
                ShortcutRow(label, if (all.size > 1) all.flatMap { it.keys } else all.single().keys)
            }
        }
    }
}

@Composable
internal fun InfoLine(icon: String, title: String, note: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Icon(ToolIcons.of(icon), null, Modifier.size(22.dp), tint = TextSecondary)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = TextPrimary, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
            Text(note, color = TextSecondary, fontSize = 12.sp, lineHeight = 17.sp)
        }
    }
}

// ================================================================ data

@Composable
private fun DataPage(host: SettingsHost, inEditor: Boolean) {
    val setup = host.setup
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var working by remember { mutableStateOf<String?>(null) }
    var version by remember { mutableIntStateOf(0) }
    var clearing by remember { mutableStateOf(false) }
    var dropping by remember { mutableStateOf(false) }
    var restoring by remember { mutableStateOf<Uri?>(null) }
    val usage by produceState<StorageUsage?>(null, version) { value = withContext(Dispatchers.IO) { runCatching { StorageUsage.measure(host.store, context.cacheDir) }.getOrNull() } }
    val names by produceState<Pair<String?, String?>>(null to null, setup.backupFile, setup.backupTree) {
        value = withContext(Dispatchers.IO) { setup.backupFile?.let { Backup.label(context, Uri.parse(it)) } to setup.backupTree?.let { Backup.label(context, Uri.parse(it)) } }
    }
    fun toast(t: String) = Toast.makeText(context, t, Toast.LENGTH_LONG).show()
    val file = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { it?.let { uri -> setup.backupTo(uri, folder = false); toast(tr("Tujuan dipilih. Ketuk \"Cadangkan sekarang\" untuk mengisinya.")) } }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let { uri -> setup.backupTo(uri, folder = true) } }
    val zip = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { uri -> restoring = uri } }

    fun backup() {
        working = "backup"
        // ioScope: cadangan tetap selesai walau halaman ini ditutup.
        DrawPaintApp.ioScope.launch {
            val r = runCatching { Backup.writeAll(context) }
            withContext(Dispatchers.Main) { working = null; setup.backedUp(); toast(if (r.isSuccess) tr("Cadangan selesai") else tr("Cadangan gagal: %1\$s", r.exceptionOrNull()?.message)) }
        }
    }
    fun restore(uri: Uri) {
        working = "restore"
        DrawPaintApp.ioScope.launch {
            val r = runCatching { context.contentResolver.openInputStream(uri)?.use { Backup.restore(host.store, it) } ?: error(tr("Berkas tidak bisa dibuka")) }
            withContext(Dispatchers.Main) {
                working = null; version++; host.changed()
                r.onSuccess { toast(if (it == 0) tr("Tidak ada catatan di berkas itu") else tr("Cadangan dipulihkan. Catatannya sudah ada di rak.")) }.onFailure { toast(tr("Gagal memulihkan: %1\$s", reasonOf(it))) }
            }
        }
    }

    SettingGroup(tr("Cadangan"), note = tr("Berkas di Google Drive ditimpa dengan cadangan terbaru. Folder di perangkat menyimpan 7 cadangan terakhir. Timelapse dan versi otomatis tidak ikut.")) {
        val at = setup.backupAt
        InfoLine(if (at > 0) "cloud_ok" else "warning", if (at > 0) tr("Terakhir berhasil %1\$s", DateUtils.getRelativeDateTimeString(context, at, DateUtils.MINUTE_IN_MILLIS, DateUtils.WEEK_IN_MILLIS, 0)) else tr("Belum pernah dicadangkan"),
            if (setup.hasBackupTarget) tr("Isinya semua buku, sketsa, dan rekaman") else tr("Pilih tujuannya dulu di bawah"))
        RowDivider()
        TargetRow("cloud", tr("Google Drive atau berkas"), names.first, tr("Pilih Google Drive di layar simpan"), { runCatching { file.launch(Backup.fileName()) }.onFailure { toast(tr("Tidak ada aplikasi berkas di perangkat ini")) } }) { setup.forgetBackup(false) }
        RowDivider()
        TargetRow("folder", tr("Folder di perangkat"), names.second, tr("Mis. kartu memori atau folder yang disinkronkan"), { runCatching { folder.launch(null) }.onFailure { toast(tr("Tidak ada aplikasi berkas di perangkat ini")) } }) { setup.forgetBackup(true) }
        RowDivider()
        ToggleRow(tr("Cadangkan otomatis setiap hari"), setup.autoBackup, { setup.autoBackup(it) }, enabled = setup.hasBackupTarget)
        Box(Modifier.padding(16.dp)) { AppButton(tr("Cadangkan sekarang"), ::backup, Modifier.fillMaxWidth(), icon = "export", enabled = setup.hasBackupTarget && working == null, loading = working == "backup") }
    }
    SettingGroup(tr("Pulihkan")) {
        LinkRow(tr("Pulihkan dari cadangan"), { runCatching { zip.launch(arrayOf("application/zip", "application/octet-stream")) }.onFailure { toast(tr("Tidak ada aplikasi berkas di perangkat ini")) } },
            note = if (working == "restore") tr("Sedang memulihkan…") else tr("Catatan yang sekarang tidak ditimpa"), icon = "restore", enabled = working == null)
    }

    val u = usage
    SettingGroup(tr("Ruang penyimpanan"), note = u?.let { tr("Sisa ruang di perangkat: %1\$s", formatBytes(it.free)) }) {
        FieldRow(tr("Dipakai Prima-Notes"), value = u?.let { formatBytes(it.total) } ?: tr("Menghitung…")) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                StorageUsage.Kind.entries.filter { (u?.get(it) ?: 0L) > 0 }.forEach { k -> UsageBar(k.label, u!![k], u.total) }
            }
        }
        if (!inEditor) { RowDivider(); LinkRow(tr("Buka Sampah"), host.trash, value = u?.let { formatBytes(it[StorageUsage.Kind.TRASH]) }, icon = "delete") }
        RowDivider()
        LinkRow(tr("Hapus berkas sementara"), { scope.launch { withContext(Dispatchers.IO) { StorageUsage.clearTemporary(context.cacheDir) }; version++ } },
            note = tr("Sisa ekspor dan impor. Aman dihapus."), value = u?.let { formatBytes(it[StorageUsage.Kind.TEMPORARY]) }, enabled = (u?.get(StorageUsage.Kind.TEMPORARY) ?: 0L) > 0, trailing = null)
        RowDivider()
        LinkRow(tr("Hapus versi otomatis"), { dropping = true }, note = tr("Versi yang kamu simpan sendiri tetap ada"), value = u?.let { formatBytes(it.autoVersions) }, danger = true, enabled = (u?.autoVersions ?: 0L) > 0, trailing = null)
        RowDivider()
        LinkRow(tr("Hapus semua timelapse"), { clearing = true }, note = tr("Gambar dan catatanmu tetap ada"), value = u?.let { formatBytes(it[StorageUsage.Kind.TIMELAPSE]) }, danger = true, enabled = (u?.get(StorageUsage.Kind.TIMELAPSE) ?: 0L) > 0, trailing = null)
    }

    if (dropping) ConfirmSheet(tr("Hapus versi otomatis?"), tr("Isi lama halaman dan sketsa yang tersimpan sendiri tidak bisa dipulihkan lagi. Catatanmu yang sekarang tidak berubah."), tr("Hapus"), { dropping = false }) {
        dropping = false
        scope.launch { withContext(Dispatchers.IO) { host.store.clearAutoVersions() }; version++ }
    }
    if (clearing) ConfirmSheet(tr("Hapus semua timelapse?"), tr("Video proses menggambar tidak bisa dibuat lagi dari rekaman lama. Gambar dan catatanmu tidak berubah."), tr("Hapus"), { clearing = false }) {
        clearing = false
        scope.launch { withContext(Dispatchers.IO) { StorageUsage.clearTimelapse(host.store, setOfNotNull(setup.store.openArtworkId)) }; version++ }
    }
    restoring?.let { uri ->
        ConfirmSheet(tr("Pulihkan cadangan ini?"), tr("Semua buku dan sketsa di berkas itu ditambahkan ke rak. Yang sudah ada tetap ada, jadi buku yang sama bisa muncul dua kali."), tr("Pulihkan"), { restoring = null }, danger = false) { restoring = null; restore(uri) }
    }
}

@Composable
private fun TargetRow(icon: String, title: String, name: String?, hint: String, onPick: () -> Unit, onForget: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { LinkRow(title, onPick, note = name ?: hint, icon = icon, trailing = if (name == null) "next" else null) }
        if (name != null) IconBtn("close", tr("Berhenti mencadangkan ke sini"), onForget, tint = TextSecondary)
    }
}

@Composable
private fun UsageBar(label: String, bytes: Long, total: Long) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row { Text(label, color = TextPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f)); Text(formatBytes(bytes), color = TextSecondary, fontSize = 13.sp) }
        Box(Modifier.fillMaxWidth().height(6.dp).background(ChromeRaised, CircleShape)) {
            Box(Modifier.fillMaxWidth((bytes.toFloat() / maxOf(1L, total)).coerceIn(0.01f, 1f)).fillMaxHeight().background(Accent, CircleShape))
        }
    }
}

// ================================================================ akun & privasi

@Composable
private fun PrivacyPage(host: SettingsHost) {
    val setup = host.setup
    val context = LocalContext.current
    val user by host.cloud.account.user.collectAsState()
    var auto by remember { mutableStateOf(host.cloud.account.autoSync) }
    val settings = remember { AppSettings(context) }
    var ai by remember { mutableStateOf(settings.aiConsent.isNotEmpty()) }
    fun toast(t: String) = Toast.makeText(context, t, Toast.LENGTH_LONG).show()
    SettingGroup(tr("Akun"), note = if (user == null) tr("Prima-Notes berfungsi penuh tanpa akun. Akun dibutuhkan untuk berbagi dan memakai lebih dari satu perangkat.") else null) {
        LinkRow(user?.name ?: tr("Masuk atau daftar"), host.account, note = user?.email ?: tr("Sinkronkan dan bagikan buku"), icon = "person")
        if (user != null) { RowDivider(); ToggleRow(tr("Sinkronkan semua buku otomatis"), auto, { auto = it; host.cloud.account.autoSync = it }, tr("Kalau mati, hanya buku yang kamu bagikan yang diunggah"), icon = "cloud") }
    }
    SettingGroup(tr("Kunci")) {
        val can = remember { BookLock.available(context) }
        ToggleRow(tr("Kunci aplikasi"), setup.appLock, { on ->
            // Diminta dua arah: supaya orang lain tidak bisa mematikannya.
            BookLock.authenticate(context, if (on) tr("Aktifkan kunci aplikasi") else tr("Matikan kunci aplikasi"), tr("Konfirmasi dengan kunci layar perangkat.")) { ok -> if (ok) setup.lockApp(on) }
        }, if (can) tr("Minta sidik jari, wajah, atau PIN perangkat saat Prima-Notes dibuka") else tr("Pasang kunci layar di pengaturan perangkat dulu"), icon = "lock", enabled = can || setup.appLock)
    }
    SettingGroup(tr("Ke mana datamu pergi")) {
        InfoLine("pen", tr("Tulisan, rekaman, dan gambar"), tr("Disimpan di perangkat ini. Hanya buku yang disinkronkan atau dibagikan yang dikirim ke server Prima-Notes."))
        RowDivider()
        InfoLine("totext", tr("Pengenalan tulisan tangan"), tr("Berjalan di perangkat. Internet hanya dipakai sekali untuk mengunduh model bahasanya."))
        RowDivider()
        InfoLine("record", tr("Transkrip rekaman"), tr("Diproses di perangkat kalau didukung. Kalau tidak, kamu diberi tahu dulu bahwa suaranya dikirim ke pengenal suara Google."))
        RowDivider()
        InfoLine("sparkle", tr("Fitur AI"), tr("Halaman yang kamu pilih dikirim ke layanan AI dari luar, hanya saat kamu menekan tombolnya dan sesudah kamu setuju."))
        if (ai) LinkRow(tr("Tarik persetujuan AI"), { settings.aiConsent = ""; ai = false; toast(tr("Persetujuan ditarik. Kamu akan ditanya lagi sebelum AI dipakai.")) }, icon = "close", trailing = null)
        RowDivider()
        InfoLine("text", tr("Huruf"), tr("Huruf yang kamu pilih diunduh sekali dari Google Fonts. Tulisanmu tidak ikut dikirim."))
        RowDivider()
        InfoLine("person", tr("Masuk dengan Google"), tr("Hanya kalau kamu memilihnya. Google memberi server kami nama, email, dan alamat foto profilmu, bukan kata sandimu."))
        RowDivider()
        InfoLine("stylus", tr("Uji pena"), tr("Angkanya hanya ada di layar dan hilang saat halamannya ditutup."))
        RowDivider()
        LinkRow(tr("Kebijakan privasi"), { openPrivacy(context, host.cloud) }, icon = "shield")
    }
}

// ================================================================ tentang

@Composable
private fun AboutPage(host: SettingsHost) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<String?>(null) }
    var url by remember { mutableStateOf<String?>(null) }
    var licenses by remember { mutableStateOf(false) }
    val version = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty() }
    fun check() {
        checking = true
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { AppUpdate(context).check(host.cloud.api, force = true) } }
            checking = false
            r.onSuccess { url = it?.url; found = if (it == null) tr("Ini versi terbaru") else tr("Versi %1\$s tersedia. Ketuk untuk mengunduh.", it.name) }.onFailure { found = cloudError(it) }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        BrandMark(size = 64.dp)
        Column {
            Text("Prima-Notes", color = TextPrimary, style = MaterialTheme.typography.headlineSmall)
            Text(tr("Versi %1\$s", version), color = TextSecondary, fontSize = 14.sp)
        }
    }
    SettingGroup(null) {
        LinkRow(tr("Periksa pembaruan"), { val u = url; if (u != null) runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) } else check() },
            note = if (checking) tr("Memeriksa…") else found, icon = "import", enabled = !checking)
        RowDivider()
        LinkRow(tr("Lihat panduan awal lagi"), host.intro, icon = "play")
        RowDivider()
        LinkRow(tr("Lisensi"), { licenses = true }, note = tr("Komponen sumber terbuka yang dipakai"), icon = "book")
    }
    if (licenses) AppSheet(tr("Lisensi"), { licenses = false }) {
        LICENSES.forEach { (name, by) -> Column { Text(name, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold); Text(by, color = TextSecondary, fontSize = 13.sp, lineHeight = 18.sp) } }
        val font by produceState("") { value = withContext(Dispatchers.IO) { runCatching { context.assets.open("licenses/Manrope-OFL.txt").bufferedReader().use { it.readText() } }.getOrDefault("") } }
        if (font.isNotEmpty()) Text(font, color = TextSecondary, fontSize = 11.sp, lineHeight = 16.sp)
    }
}

private val LICENSES = listOf(
    "AndroidX, Jetpack Compose, WorkManager" to "The Android Open Source Project · Apache License 2.0",
    "Kotlin, kotlinx.coroutines" to "JetBrains · Apache License 2.0",
    "OkHttp" to "Square · Apache License 2.0",
    "PDFBox-Android" to "Tom Roush, The Apache Software Foundation · Apache License 2.0",
    "ML Kit" to "Google · ML Kit Terms of Service",
    "Manrope" to "The Manrope Project Authors · SIL Open Font License 1.1",
)
