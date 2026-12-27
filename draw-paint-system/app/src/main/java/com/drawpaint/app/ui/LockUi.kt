package com.drawpaint.app.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.os.SystemClock
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.drawpaint.app.data.BookLock
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.tr

internal tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

/** Penutup isi yang terkunci. Menahan semua sentuhan supaya yang di bawahnya tidak tercoret. */
@Composable
private fun LockCover(title: String, onUnlock: () -> Unit, leave: String? = null, onLeave: () -> Unit = {}) {
    Column(
        Modifier.fillMaxSize().background(AppBackground).pointerInput(Unit) { detectTapGestures { } }.padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(80.dp).background(AccentSelected, CircleShape), contentAlignment = Alignment.Center) { Icon(ToolIcons.of("lock"), null, Modifier.size(34.dp), tint = AccentStrong) }
        Text(title, color = TextPrimary, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp).widthIn(max = 460.dp))
        Text(tr("Buka dengan sidik jari, wajah, atau kunci layar perangkat."), color = TextSecondary, fontSize = 14.sp, lineHeight = 21.sp, textAlign = TextAlign.Center)
        AppButton(tr("Buka kunci"), onUnlock, Modifier.padding(top = 8.dp).widthIn(min = 220.dp), icon = "lock", height = 52.dp)
        if (leave != null) AppButton(leave, onLeave, kind = ButtonKind.TEXT)
    }
}

/**
 * Penjaga buku terkunci yang sedang terbuka:
 * - layar tidak bisa di-screenshot dan isinya tidak tampil di daftar aplikasi terbaru (FLAG_SECURE);
 * - setiap kali aplikasi ditinggalkan lalu dibuka lagi, isi buku ditutup sampai kunci dibuka lagi.
 */
@Composable
fun LockGuard(nb: Notebook, onLeave: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var hidden by remember { mutableStateOf(false) }
    val leave by rememberUpdatedState(onLeave)

    fun unlock() = BookLock.authenticate(context, tr("Buka \"%1\$s\"", nb.name)) { ok -> if (ok) hidden = false }

    DisposableEffect(Unit) {
        val window = context.activity()?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                // Layar PIN dari permintaan buka kunci juga menghentikan aktivitas: itu bukan "ditinggalkan".
                Lifecycle.Event.ON_STOP -> if (!BookLock.inProgress) hidden = true
                Lifecycle.Event.ON_START -> if (hidden && !BookLock.inProgress) unlock()
                else -> {}
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    if (hidden) LockCover(tr("\"%1\$s\" terkunci", nb.name), ::unlock, tr("Kembali ke rak")) { leave() }
}

/**
 * Kunci untuk seluruh aplikasi: diminta saat aplikasi dibuka dan setelah ditinggalkan lebih dari [GRACE_MS] (memilih
 * gambar atau berkas sebentar tidak meminta kunci lagi). Isinya juga tidak tampil di daftar aplikasi terbaru.
 */
@Composable
internal fun AppLockGuard(setup: Setup) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val on = setup.appLock
    var hidden by remember { mutableStateOf(on && BookLock.available(context)) }
    val current by rememberUpdatedState(on)

    fun unlock() { if (!BookLock.inProgress) BookLock.authenticate(context, tr("Buka Prima-Notes"), tr("Catatanmu dikunci dengan kunci layar perangkat.")) { ok -> if (ok) hidden = false } }

    LaunchedEffect(Unit) { if (hidden) unlock() }
    DisposableEffect(on) {
        val activity = context.activity()
        if (Build.VERSION.SDK_INT >= 33) activity?.setRecentsScreenshotEnabled(!on)
        onDispose { }
    }
    DisposableEffect(lifecycle) {
        var leftAt = 0L
        val secure = { v: Boolean ->
            // Android 12 ke bawah: isi disembunyikan dari daftar aplikasi terbaru selama aplikasi tidak di depan.
            if (Build.VERSION.SDK_INT < 33) context.activity()?.window?.apply {
                if (v) addFlags(WindowManager.LayoutParams.FLAG_SECURE) else clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
        val observer = LifecycleEventObserver { _, event ->
            if (!current) return@LifecycleEventObserver
            when (event) {
                Lifecycle.Event.ON_PAUSE -> secure(true)
                Lifecycle.Event.ON_RESUME -> secure(false)
                Lifecycle.Event.ON_STOP -> if (!BookLock.inProgress) leftAt = SystemClock.elapsedRealtime()
                Lifecycle.Event.ON_START -> {
                    if (leftAt > 0 && SystemClock.elapsedRealtime() - leftAt > GRACE_MS && BookLock.available(context)) hidden = true
                    leftAt = 0
                    if (hidden) unlock()
                }
                else -> {}
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    // Jendela sendiri: menutupi juga dialog yang tertinggal terbuka.
    if (hidden) FullScreenDialog({}) { LockCover(tr("Prima-Notes terkunci"), ::unlock, tr("Keluar")) { context.activity()?.moveTaskToBack(true) } }
}

private const val GRACE_MS = 60_000L
