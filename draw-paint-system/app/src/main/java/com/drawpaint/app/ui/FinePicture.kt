package com.drawpaint.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.toSize
import com.drawpaint.app.engine.shrunkBy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * [picture] di tempat yang jauh lebih kecil darinya, misalnya halaman di dalam daftar. Dikecilkan bertahap sampai pas dengan
 * tempatnya: kalau layar yang mengecilkan, garis tipis di kertas putus-putus.
 */
@Composable
internal fun FinePicture(picture: ImageBitmap, label: String?, modifier: Modifier = Modifier) {
    var place by remember { mutableStateOf(IntSize.Zero) }
    // Gambar baru langsung menggantikan yang lama, yang mungkin sudah dibuang pemiliknya.
    var shown by remember(picture) { mutableStateOf(picture) }
    LaunchedEffect(picture, place) {
        if (place.width == 0 || place.height == 0) return@LaunchedEffect
        val k = ContentScale.Fit.computeScaleFactor(Size(picture.width.toFloat(), picture.height.toFloat()), place.toSize()).scaleX
        // Beda tipis tidak kelihatan, jadi tidak perlu salinan.
        if (k < 0.75f) runCatching { withContext(Dispatchers.Default) { picture.asAndroidBitmap().shrunkBy(k).asImageBitmap() } }.onSuccess { shown = it }
    }
    Box(modifier.onSizeChanged { place = it }) { Image(shown, label, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
}
