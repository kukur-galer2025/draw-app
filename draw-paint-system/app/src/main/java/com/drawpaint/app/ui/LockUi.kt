package com.drawpaint.app.ui

import com.drawpaint.app.tr
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.drawpaint.app.data.BookLock
import com.drawpaint.app.data.Notebook

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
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

    fun unlock() {
        BookLock.authenticate(context, tr("Buka \"%1\$s\"", nb.name)) { ok -> if (ok) hidden = false }
    }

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

    if (hidden) {
        Column(
            Modifier.fillMaxSize().background(ChromeColor)
                // Tangkap semua sentuhan supaya kanvas di bawahnya tidak tercoret.
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            androidx.compose.material3.Icon(ToolIcons.of("lock"), null, Modifier.size(48.dp), tint = Accent)
            Text(tr("\"%1\$s\" terkunci", nb.name), color = TextPrimary, fontSize = 24.sp, lineHeight = 30.sp, fontFamily = DisplayFont, textAlign = TextAlign.Center)
            Text(tr("Buka dengan sidik jari, wajah, atau kunci layar perangkat."), color = TextSecondary, textAlign = TextAlign.Center)
            Button(onClick = { unlock() }) { Text(tr("Buka kunci")) }
            TextButton(onClick = { leave() }) { Text(tr("Kembali ke galeri")) }
        }
    }
}
