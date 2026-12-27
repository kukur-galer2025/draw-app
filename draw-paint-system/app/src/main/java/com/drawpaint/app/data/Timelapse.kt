package com.drawpaint.app.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.Image
import android.media.MediaMuxer
import com.drawpaint.app.tr
import java.io.File
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.roundToInt

enum class TimelapseRatio(val label: String, val w: Int, val h: Int) {
    SQUARE("1:1", 1080, 1080), PORTRAIT("4:5", 1080, 1350), STORY("9:16", 1080, 1920), WIDE("16:9", 1920, 1080);

    companion object {
        /** Bentuk yang paling sedikit menyisakan tepi kosong untuk gambar [width] x [height]. */
        fun closest(width: Int, height: Int): TimelapseRatio = entries.minBy { abs(ln(it.w.toFloat() / it.h) - ln(width.toFloat() / height)) }
    }
}

/** UX-05: gambar proses -> MP4 H.264 dengan bentuk dan lama pilihan. */
object TimelapseEncoder {
    private const val FPS = 30

    /** Gambar terakhir diam sebentar. */
    private const val HOLD = 2 * FPS

    /** Satu gambar tampil paling lama sekian frame video: rekaman pendek menjadi video pendek, bukan gambar diam. */
    private const val LONGEST = 8

    /** Banyak frame video sebelum gambar terakhir diam. [seconds] 0 = satu frame untuk tiap gambar. */
    private fun moving(pictures: Int, seconds: Int) = if (seconds <= 0) pictures else min(seconds * FPS, pictures * LONGEST)

    /** Lama videonya dalam detik. */
    fun length(pictures: Int, seconds: Int): Int = ((moving(pictures, seconds) + HOLD) / FPS.toFloat()).roundToInt()

    /** [progress] 0..1 dipanggil di thread pemanggil; melempar dari sana menghentikan pekerjaannya. */
    fun encode(frames: List<File>, out: File, ratio: TimelapseRatio, seconds: Int, progress: (Float) -> Unit) {
        require(frames.isNotEmpty()) { tr("Belum ada yang terekam.") }
        val w = ratio.w; val h = ratio.h
        val mainFrames = moving(frames.size, seconds)
        val total = mainFrames + HOLD
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, 8_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        val muxer = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var track = -1
        var muxing = false
        val info = MediaCodec.BufferInfo()
        val canvasBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(canvasBmp)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        val argb = IntArray(w * h)
        val yuv = Yuv(w, h)
        var cachedIndex = -1
        var frameIndex = 0
        var inputDone = false
        var outputDone = false
        try {
            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        if (frameIndex >= total) {
                            codec.queueInputBuffer(inIdx, 0, 0, pts(frameIndex), MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val src = min(frames.size - 1, if (frameIndex >= mainFrames) frames.size - 1 else frameIndex * frames.size / mainFrames)
                            if (src != cachedIndex) {
                                drawFrame(frames[src], canvas, paint, w, h)
                                canvasBmp.getPixels(argb, 0, w, 0, 0, w, h)
                                yuv.set(argb)
                                cachedIndex = src
                            }
                            yuv.writeTo(codec.getInputImage(inIdx)!!)
                            codec.queueInputBuffer(inIdx, 0, w * h * 3 / 2, pts(frameIndex), 0)
                            frameIndex++
                            progress(frameIndex.toFloat() / total)
                        }
                    }
                }
                val outIdx = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        track = muxer.addTrack(codec.outputFormat)
                        muxer.start(); muxing = true
                    }
                    outIdx >= 0 -> {
                        val buf = codec.getOutputBuffer(outIdx)!!
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                        if (info.size > 0 && muxing) {
                            buf.position(info.offset); buf.limit(info.offset + info.size)
                            muxer.writeSampleData(track, buf, info)
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
            }
        } finally {
            quietly { codec.stop() }; codec.release()
            if (muxing) quietly { muxer.stop() }
            muxer.release()
            canvasBmp.recycle()
        }
    }

    private fun pts(i: Int) = i * 1_000_000L / FPS

    private fun drawFrame(f: File, canvas: Canvas, paint: Paint, w: Int, h: Int) {
        canvas.drawColor(Color.rgb(24, 24, 28))
        val bmp = BitmapFactory.decodeFile(f.path) ?: return
        val s = min(w.toFloat() / bmp.width, h.toFloat() / bmp.height)
        val dw = bmp.width * s; val dh = bmp.height * s
        canvas.drawBitmap(bmp, null, RectF((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2), paint)
        bmp.recycle()
    }

    /** Satu gambar dalam YUV 4:2:0 (BT.601), dihitung sekali untuk semua frame video yang menampilkannya. Sisinya genap. */
    internal class Yuv(private val w: Int, private val h: Int) {
        val y = ByteArray(w * h)
        val u = ByteArray(w / 2 * (h / 2))
        val v = ByteArray(u.size)

        fun set(argb: IntArray) {
            for (i in y.indices) {
                val c = argb[i]
                y[i] = (((66 * (c shr 16 and 0xFF) + 129 * (c shr 8 and 0xFF) + 25 * (c and 0xFF) + 128) shr 8) + 16).toByte()
            }
            for (j in 0 until h / 2) for (i in 0 until w / 2) {
                // Warna satu kotak 2 x 2 piksel dirata-rata, supaya garis tipis tidak kehilangan warnanya.
                val at = j * 2 * w + i * 2
                var r = 0; var g = 0; var b = 0
                for (k in intArrayOf(at, at + 1, at + w, at + w + 1)) { val c = argb[k]; r += c shr 16 and 0xFF; g += c shr 8 and 0xFF; b += c and 0xFF }
                u[j * (w / 2) + i] = (((-38 * r - 74 * g + 112 * b) / 4 + 128 shr 8) + 128).toByte()
                v[j * (w / 2) + i] = (((112 * r - 94 * g - 18 * b) / 4 + 128 shr 8) + 128).toByte()
            }
        }

        /** Salin ke [image] milik encoder, yang jarak baris dan pikselnya berbeda-beda tiap perangkat. */
        fun writeTo(image: Image) {
            plane(image.planes[0], y, w, h)
            plane(image.planes[1], u, w / 2, h / 2)
            plane(image.planes[2], v, w / 2, h / 2)
        }

        private fun plane(p: Image.Plane, from: ByteArray, w: Int, h: Int) {
            val b = p.buffer
            for (j in 0 until h) {
                val row = j * p.rowStride
                if (p.pixelStride == 1) { b.position(row); b.put(from, j * w, w) }
                else for (i in 0 until w) b.put(row + i * p.pixelStride, from[j * w + i])
            }
        }
    }
}
