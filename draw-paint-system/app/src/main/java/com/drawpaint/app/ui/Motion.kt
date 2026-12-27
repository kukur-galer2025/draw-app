package com.drawpaint.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer

/** Durasi transisi layar. Pendek supaya tidak terasa lambat saat sering berpindah. */
const val SCREEN_FADE_MS = 220
const val PAGE_FADE_MS = 160

/**
 * Lapisan warna latar yang memudar setiap [key] berubah. Kanvas memakai SurfaceView yang
 * tidak ikut alpha Compose, jadi transisi editor dibuat dengan menutupnya lalu memudarkan
 * penutupnya. Tidak menangkap sentuhan.
 */
@Composable
fun RevealScrim(key: Any?, durationMs: Int = SCREEN_FADE_MS) {
    val alpha = remember { Animatable(1f) }
    LaunchedEffect(key) {
        alpha.snapTo(1f)
        alpha.animateTo(0f, tween(durationMs, easing = FastOutSlowInEasing))
    }
    if (alpha.value > 0.01f) Box(Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha.value }.background(AppBackground))
}

/** Muncul dengan memudar dan sedikit membesar saat pertama tampil. */
fun Modifier.enterFade(durationMs: Int = SCREEN_FADE_MS): Modifier = composed {
    if (LocalCalm.current) return@composed this
    val p = remember { Animatable(0f) }
    LaunchedEffect(Unit) { p.animateTo(1f, tween(durationMs, easing = FastOutSlowInEasing)) }
    graphicsLayer {
        alpha = p.value
        val s = 0.98f + 0.02f * p.value
        scaleX = s; scaleY = s
    }
}
