package com.drawpaint.app.ui

import android.os.Build
import android.view.WindowManager
import androidx.activity.ComponentDialog
import androidx.activity.addCallback
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCompositionContext
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import android.graphics.Color
import android.graphics.drawable.ColorDrawable

/**
 * Dialog yang menutupi seluruh layar. `Dialog` bawaan Compose mengecilkan jendelanya setinggi bar status dan
 * navigasi (walau keduanya disembunyikan), sehingga bar editor di belakangnya ikut terlihat.
 */
@Composable
internal fun FullScreenDialog(onDismissRequest: () -> Unit, content: @Composable () -> Unit) {
    val context = LocalView.current.context
    val parent = rememberCompositionContext()
    val current by rememberUpdatedState(content)
    val dismiss by rememberUpdatedState(onDismissRequest)
    DisposableEffect(Unit) {
        val dialog = ComponentDialog(context, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val view = ComposeView(context).apply {
            setParentCompositionContext(parent)
            setContent { current() }
        }
        dialog.setContentView(view)
        dialog.onBackPressedDispatcher.addCallback { dismiss() }
        dialog.window?.let { w ->
            WindowCompat.setDecorFitsSystemWindows(w, false)
            // Android 10 hanya melaporkan tinggi keyboard dalam mode ini; isinya sendiri yang bergeser (imePadding).
            @Suppress("DEPRECATION") w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            w.attributes = w.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                if (Build.VERSION.SDK_INT >= 30) fitInsetsTypes = 0
            }
            WindowCompat.getInsetsController(w, w.decorView).apply {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.systemBars())
            }
        }
        dialog.show()
        onDispose {
            dialog.dismiss()
            view.disposeComposition()
        }
    }
}
