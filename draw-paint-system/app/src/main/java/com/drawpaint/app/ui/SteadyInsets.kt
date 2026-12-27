package com.drawpaint.app.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.mandatorySystemGestures
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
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
 * meloncat. Bilah yang menetap (layar terbagi) tetap diberi tempat, begitu juga lubang kamera. Keyboard tidak dihitung:
 * yang punya kolom isian memakai [keyboardPadding] sendiri, supaya kanvas di belakangnya diam.
 */
@Composable
internal fun Modifier.steadySafePadding(): Modifier {
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val bars = WindowInsets.systemBars
    val now = EdgeBars(bars.getLeft(density, direction), bars.getTop(density), bars.getRight(density, direction), bars.getBottom(density))
    var settled by remember { mutableStateOf(now) }
    val typing by keyboardOpen()
    LaunchedEffect(now, typing) {
        // Selama keyboard terbuka sistem ikut menampilkan bilah navigasinya, lalu menyembunyikannya lagi.
        if (now.smallest(settled) != now) { if (typing) return@LaunchedEffect; delay(SETTLE_MS) }
        settled = now
    }
    val used = now.smallest(settled) // menyusut langsung, membesar setelah menetap
    return windowInsetsPadding(WindowInsets(used.left, used.top, used.right, used.bottom).union(WindowInsets.displayCutout))
}

@Composable
internal fun keyboardOpen(): State<Boolean> {
    val ime = WindowInsets.ime
    val density = LocalDensity.current
    return remember(ime, density) { derivedStateOf { ime.getBottom(density) > 0 } }
}

/**
 * Tinggi daerah isyarat sistem di tepi bawah, di luar bilah navigasi. Selama keyboard terbuka sistem menukar isyarat
 * dengan bilah navigasi; nilai sebelumnya dipertahankan supaya halaman di kanvas tidak ikut dipaskan ulang.
 */
@Composable
internal fun steadyGestureStrip(): Dp {
    val density = LocalDensity.current
    val now = (WindowInsets.mandatorySystemGestures.getBottom(density) - WindowInsets.systemBars.getBottom(density)).coerceAtLeast(0)
    val typing by keyboardOpen()
    var kept by remember { mutableIntStateOf(now) }
    // Bilah navigasinya muncul sedikit sebelum keyboard dan hilang sedikit sesudahnya: yang mengecil baru dipercaya kalau menetap.
    LaunchedEffect(now, typing) {
        if (typing) return@LaunchedEffect
        if (now < kept) delay(SETTLE_MS)
        kept = now
    }
    return with(density) { kept.toDp() }
}

/**
 * Ruang untuk keyboard yang dibuka dari jendela ini. Keyboard milik dialog di atasnya diabaikan, supaya isi di belakang
 * dialog tidak ikut bergeser.
 */
@Composable
internal fun Modifier.keyboardPadding(): Modifier {
    val open by keyboardOpen()
    val focused = LocalWindowInfo.current.isWindowFocused
    var mine by remember { mutableStateOf(false) }
    LaunchedEffect(open) { mine = open && focused }
    return if (mine) imePadding() else this
}
