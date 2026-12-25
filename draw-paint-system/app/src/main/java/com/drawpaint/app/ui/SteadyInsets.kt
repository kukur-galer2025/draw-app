package com.drawpaint.app.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import kotlinx.coroutines.delay

/** Tempat yang dipakai bilah sistem di tiap sisi (px). */
internal data class EdgeBars(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    fun smallest(o: EdgeBars) = EdgeBars(minOf(left, o.left), minOf(top, o.top), minOf(right, o.right), minOf(bottom, o.bottom))
}

/** Bilah yang muncul lebih singkat dari ini tidak menggeser isi aplikasi. */
private const val SETTLE_MS = 700L

/**
 * Seperti `safeDrawingPadding`, tapi bilah sistem yang hanya lewat sebentar (mis. tanda mikrofon beberapa detik setelah
 * mulai merekam) tidak menggeser isi: kanvas yang berubah ukuran berkedip hitam dan goresan yang sedang ditulis
 * meloncat. Bilah yang menetap (layar terbagi) tetap diberi tempat. Lubang kamera dan keyboard diikuti seperti biasa.
 */
@Composable
internal fun Modifier.steadySafePadding(): Modifier {
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val bars = WindowInsets.systemBars
    val now = EdgeBars(bars.getLeft(density, direction), bars.getTop(density), bars.getRight(density, direction), bars.getBottom(density))
    var settled by remember { mutableStateOf(now) }
    LaunchedEffect(now) {
        if (now.smallest(settled) != now) delay(SETTLE_MS)
        settled = now
    }
    val used = now.smallest(settled) // menyusut langsung, membesar setelah menetap
    return windowInsetsPadding(WindowInsets(used.left, used.top, used.right, used.bottom).union(WindowInsets.displayCutout).union(WindowInsets.ime))
}
