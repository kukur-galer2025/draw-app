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
import android.media.MediaMuxer
import java.io.File
import kotlin.math.min

enum class TimelapseRatio(val label: String, val w: Int, val h: Int) {
    SQUARE("1:1", 1080, 1080), PORTRAIT("4:5", 1080, 1350), STORY("9:16", 1080, 1920), WIDE("16:9", 1920, 1080),
}

/** UX-05: frame JPEG -> MP4 H.264 dengan durasi dan rasio pilihan. */
object TimelapseEncoder {
    private const val FPS = 30
    private const val HOLD_SECONDS = 2

    /**
     * [seconds] = 0 berarti semua frame diputar 30 fps. [progress] 0..1 dipanggil dari thread pemanggil.
     */
    fun encode(frames: List<File>, out: File, ratio: TimelapseRatio, seconds: Int, progress: (Float) -> Unit) {
        require(frames.isNotEmpty()) { "Belum ada frame timelapse" }
        val w = ratio.w; val h = ratio.h
        val mainFrames = if (seconds <= 0) frames.size else seconds * FPS
        val total = mainFrames + HOLD_SECONDS * FPS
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
                                cachedIndex = src
                            }
                            val image = codec.getInputImage(inIdx)!!
                            writeYuv(image, argb, w, h)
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

    /** ARGB -> YUV420 (BT.601) ke Image encoder dengan stride apa pun. */
    private fun writeYuv(image: android.media.Image, argb: IntArray, w: Int, h: Int) {
        val planes = image.planes
        val y = planes[0]; val u = planes[1]; val v = planes[2]
        val yb = y.buffer; val ub = u.buffer; val vb = v.buffer
        for (j in 0 until h) {
            for (i in 0 until w) {
                val c = argb[j * w + i]
                val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
                yb.put(j * y.rowStride + i * y.pixelStride, (((66 * r + 129 * g + 25 * b + 128) shr 8) + 16).toByte())
                if (j % 2 == 0 && i % 2 == 0) {
                    val uu = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
                    val vv = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
                    ub.put((j / 2) * u.rowStride + (i / 2) * u.pixelStride, uu.toByte())
                    vb.put((j / 2) * v.rowStride + (i / 2) * v.pixelStride, vv.toByte())
                }
            }
        }
    }
}
