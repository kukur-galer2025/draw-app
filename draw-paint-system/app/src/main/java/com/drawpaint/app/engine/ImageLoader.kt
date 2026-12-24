package com.drawpaint.app.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.net.Uri
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * IM-01 / IM-05: membaca PNG, JPG, WebP, HEIC dari Uri (galeri, "Buka dengan", share)
 * dan memperkecil otomatis bila sisi terpanjang melebihi [maxDim].
 * Jalankan di background thread.
 */
object ImageLoader {
    class Result(val bitmap: Bitmap, val downscaled: Boolean)

    fun decode(context: Context, uri: Uri, maxDim: Int = 4096): Result {
        var downscaled = false
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            // Bitmap software 8-bit sRGB supaya bisa diunggah ke tekstur GL.
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            val w = info.size.width
            val h = info.size.height
            val scale = min(1f, maxDim.toFloat() / max(w, h))
            if (scale < 1f) {
                downscaled = true
                decoder.setTargetSize(max(1, (w * scale).roundToInt()), max(1, (h * scale).roundToInt()))
            }
        }
        val argb = if (bitmap.config == Bitmap.Config.ARGB_8888) bitmap
        else bitmap.copy(Bitmap.Config.ARGB_8888, false).also { bitmap.recycle() }
        return Result(argb, downscaled)
    }
}
