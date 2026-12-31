package com.drawpaint.app

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.drawpaint.app.engine.PenRouter
import com.drawpaint.app.data.AppSettings
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.CrashReporter
import com.drawpaint.app.data.Exporter
import com.drawpaint.app.ui.AccentChoice
import com.drawpaint.app.ui.AppShapes
import com.drawpaint.app.ui.AppTheme
import com.drawpaint.app.ui.DrawPaintColorScheme
import com.drawpaint.app.ui.DrawPaintTypography
import com.drawpaint.app.ui.Feel
import com.drawpaint.app.ui.LocalCalm
import com.drawpaint.app.ui.LocalThemeSetting
import com.drawpaint.app.ui.ThemeMode
import com.drawpaint.app.ui.ThemeSetting
import android.app.UiModeManager
import android.content.res.Configuration
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.data.PdfImport
import com.drawpaint.app.data.cloud.DocImport
import com.drawpaint.app.data.SampleBook
import com.drawpaint.app.data.SharedText
import com.drawpaint.app.ui.DrawPaintRoot
import com.drawpaint.app.ui.NoteRequest
import com.drawpaint.app.ui.Onboarding
import com.drawpaint.app.ui.ShortcutKeys
import com.drawpaint.app.ui.inviteTokenFrom
import com.drawpaint.app.ui.rememberCalm
import com.drawpaint.app.ui.steadySafePadding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.view.KeyboardShortcutGroup
import android.view.Menu

class MainActivity : ComponentActivity() {

    /** Gambar dari "Buka dengan" / share yang belum diimpor (IM-01). */
    private var incomingImage by mutableStateOf<Uri?>(null)
    private var crashReport by mutableStateOf<String?>(null)
    /** Token dari link undangan kolaborasi (drawpaint://invite/… atau https://draw.amania.id/i/…). */
    private var incomingInvite by mutableStateOf<String?>(null)
    /** PDF, PowerPoint, atau Word dari "Buka dengan" / share: diimpor jadi buku catatan. */
    private var incomingDoc by mutableStateOf<Uri?>(null)
    /** Audio dari share (mis. WhatsApp): masuk ke buku pilihan sebagai rekaman. */
    private var incomingAudio by mutableStateOf<Uri?>(null)
    /** Teks atau alamat web dari share (mis. Chrome): masuk ke buku pilihan. Pasangannya: berkas .txt yang belum dibaca. */
    private var incomingText by mutableStateOf<Pair<SharedText?, Uri?>?>(null)
    private var incomingNotebook by mutableStateOf<String?>(null)
    /** Tempat di sebuah buku dari notifikasi pengingat. */
    private var incomingPlace by mutableStateOf<NoteRequest.Place?>(null)
    /** Komentar dari notifikasi, dan catatan cepat dari ikon aplikasi atau Setelan Cepat. */
    private var incomingComment by mutableStateOf<CommentTarget?>(null)
    private var incomingQuickNote by mutableStateOf(false)
    private var themeMode by mutableStateOf(ThemeMode.SYSTEM)

    private fun isDark(c: Configuration) = when (themeMode) {
        ThemeMode.SYSTEM -> (c.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        else -> themeMode == ThemeMode.DARK
    }

    /** Layar pembuka (sebelum aplikasi siap) digambar sistem: beri tahu temanya supaya tidak berkilat. */
    private fun applySystemNightMode(mode: ThemeMode) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        getSystemService(UiModeManager::class.java).setApplicationNightMode(when (mode) {
            ThemeMode.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO
            ThemeMode.LIGHT -> UiModeManager.MODE_NIGHT_NO
            ThemeMode.DARK -> UiModeManager.MODE_NIGHT_YES
        })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Bahasa aplikasi berubah sejak proses mulai: teks yang dibuat sekali (enum, stiker) masih bahasa lama,
        // jadi mulai ulang proses supaya semuanya ikut bahasa baru.
        if (I18n.update(resources.configuration.locales[0])) {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            finish()
            Runtime.getRuntime().exit(0)
            return
        }
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        enterImmersive()
        if (savedInstanceState == null) {
            handle(intent)
            crashReport = CrashReporter.pending(this)
        }
        val store = ArtworkStore(this)
        val settings = AppSettings(this)
        // Pengguna lama (sudah punya karya/buku) tidak perlu panduan awal.
        if (!settings.onboarded && store.list().isNotEmpty()) settings.onboarded = true
        var onboarding by mutableStateOf(!settings.onboarded)

        themeMode = ThemeMode.entries.firstOrNull { it.name == settings.theme } ?: ThemeMode.SYSTEM
        AppTheme.dark = isDark(resources.configuration)
        AppTheme.accent = AccentChoice.entries.firstOrNull { it.name == settings.accent } ?: AccentChoice.INDIGO
        Feel.haptics = settings.haptics

        setContent {
            // Dibaca di sini supaya pergantian tema sistem (jadwal malam) langsung ikut berubah.
            val dark = when (themeMode) { ThemeMode.SYSTEM -> isSystemInDarkTheme(); else -> themeMode == ThemeMode.DARK }
            SideEffect {
                AppTheme.dark = dark
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark
                }
            }
            CompositionLocalProvider(LocalCalm provides rememberCalm(), LocalThemeSetting provides ThemeSetting(themeMode) { mode ->
                themeMode = mode; settings.theme = mode.name
                applySystemNightMode(mode)
            }) {
            MaterialTheme(colorScheme = DrawPaintColorScheme, typography = DrawPaintTypography, shapes = AppShapes) {
                Box(Modifier.fillMaxSize().steadySafePadding()) {
                    if (onboarding) {
                        var preparing by remember { mutableStateOf(false) }
                        Onboarding(busy = preparing) { sample ->
                            fun finish() { settings.onboarded = true; onboarding = false }
                            if (!sample) { finish(); return@Onboarding }
                            preparing = true
                            lifecycleScope.launch {
                                withContext(Dispatchers.IO) {
                                    runCatching { SampleBook.create(store, NotebookStore(store), getString(R.string.sample_book_name)) }.getOrNull()
                                }?.let { settings.openNotebookId = it.id; settings.openNotebookPage = 0 }
                                finish()
                            }
                        }
                        return@Box
                    }
                    DrawPaintRoot(
                        store = store,
                        settings = settings,
                        incomingImage = incomingImage,
                        onIncomingHandled = { incomingImage = null },
                        crashReport = crashReport,
                        onCrashHandled = { send ->
                            val report = crashReport
                            crashReport = null
                            CrashReporter.clear(this@MainActivity)
                            if (send && report != null) startActivity(Exporter.crashShareIntent(report))
                        },
                        incomingInvite = incomingInvite,
                        onInviteHandled = { incomingInvite = null },
                        incomingDoc = incomingDoc,
                        onDocHandled = { incomingDoc = null },
                        incomingAudio = incomingAudio,
                        onAudioHandled = { incomingAudio = null },
                        incomingText = incomingText,
                        onTextHandled = { incomingText = null },
                        incomingNotebook = incomingNotebook,
                        onNotebookHandled = { incomingNotebook = null },
                        incomingPlace = incomingPlace,
                        onPlaceHandled = { incomingPlace = null },
                        incomingComment = incomingComment,
                        onCommentHandled = { incomingComment = null },
                        incomingQuickNote = incomingQuickNote,
                        onQuickNoteHandled = { incomingQuickNote = false },
                    )
                }
            }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        if (intent?.action == ClassReminders.ACTION_OPEN) {
            incomingNotebook = intent.getStringExtra(ClassReminders.EXTRA_NOTEBOOK)
            return
        }
        if (intent?.action == NoteReminders.ACTION_OPEN) { incomingPlace = NoteReminders.placeFrom(intent); return }
        if (intent?.action == CommentAlerts.ACTION_OPEN) { incomingComment = CommentAlerts.targetFrom(intent); return }
        if (intent?.action == QuickNoteEntry.ACTION) { incomingQuickNote = true; return }
        val invite = inviteFrom(intent)
        if (invite != null) { incomingInvite = invite; return }
        val uri = imageFrom(intent)
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
            // Undangan yang dibagikan dari WhatsApp langsung dibuka, bukan dicatat.
            val token = text?.takeIf { it.length < 600 && "/i/" in it }?.let(::inviteTokenFrom)
            if (token != null) incomingInvite = token
            else incomingText = SharedText.of(text, intent.getStringExtra(Intent.EXTRA_SUBJECT)?.takeIf { !text.isNullOrBlank() || uri == null }) to uri
            return
        }
        if (uri == null) return
        val type = intent?.type?.takeIf { '*' !in it } ?: contentResolver.getType(uri)
        val name = PdfImport.displayName(this, uri)
        when {
            type?.startsWith("audio/") == true || type == "application/ogg" -> incomingAudio = uri
            type == "application/pdf" || name?.endsWith(".pdf", ignoreCase = true) == true || DocImport.extension(name, type) != null -> incomingDoc = uri
            else -> incomingImage = uri
        }
    }

    private fun inviteFrom(intent: Intent?): String? {
        if (intent?.action != Intent.ACTION_VIEW) return null
        val data = intent.data ?: return null
        val isInvite = (data.scheme == "drawpaint" && data.host == "invite") ||
            (data.scheme == "https" && data.path?.startsWith("/i/") == true)
        return if (isInvite) inviteTokenFrom(data.toString()) else null
    }

    /** Goresan pen langsung ke kanvas dan telapak disaring sebelum sampai ke tombol; lihat [PenRouter]. */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) ShortcutKeys.touched()
        return PenRouter.dispatch(ev) { super.dispatchTouchEvent(it) }
    }

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        val used = PenRouter.generic(ev)
        return super.dispatchGenericMotionEvent(ev) || used
    }

    /** Sebagian pena Bluetooth mengirim tombolnya sebagai tombol keyboard. Lint keliru: ini fungsi umum milik Activity. */
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val typing = currentFocus?.onCheckIsTextEditor() == true
        return PenRouter.key(event) || ShortcutKeys.early(event, typing) || super.dispatchKeyEvent(event) || ShortcutKeys.key(event, typing)
    }

    override fun onProvideKeyboardShortcuts(data: MutableList<KeyboardShortcutGroup>, menu: Menu?, deviceId: Int) {
        super.onProvideKeyboardShortcuts(data, menu, deviceId)
        data.addAll(ShortcutKeys.groups())
    }

    override fun onStart() { super.onStart(); CommentAlerts.foreground = true }
    override fun onStop() { CommentAlerts.foreground = false; super.onStop() }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enterImmersive()
    }

    /** Sembunyikan status bar dan navigasi supaya swipe dari tepi tidak mengganggu goresan. */
    private fun enterImmersive() {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    private fun imageFrom(intent: Intent?): Uri? = when (intent?.action) {
        Intent.ACTION_VIEW -> intent.data
        Intent.ACTION_SEND -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
        else -> null
    }
}
