package com.drawpaint.app.data

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import kotlinx.coroutines.CancellationException
import java.nio.ByteOrder

/** File audio apa pun menjadi PCM mono. Dipakai impor, transkrip, dan pencari bagian hening. */
object AudioPcm {
    private const val WAIT_US = 5_000L

    /**
     * Decode jalur [format] yang sudah dipilih di [ex]. [onPcm] menerima (sampel mono, jumlahnya, laju sampel) berurutan;
     * arraynya dipakai ulang. [onTime] = waktu media yang sedang dibaca, dalam mikrodetik.
     */
    fun decode(ex: MediaExtractor, format: MediaFormat, keepGoing: () -> Boolean, onTime: (Long) -> Unit = {}, onPcm: (FloatArray, Int, Int) -> Unit) {
        val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        try {
            codec.configure(format, null, null, 0)
            codec.start()
            var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var floatPcm = false
            var shorts = ShortArray(0); var floats = FloatArray(0); var mono = FloatArray(0)
            val info = MediaCodec.BufferInfo()
            var inputDone = false; var idle = false
            // Codec bekerja di proses lain: semua buffer yang kosong diisi dan semua hasil yang sudah jadi diambil, dan hanya
            // menunggu kalau tidak ada keduanya. Menunggu per frame membuat rekaman satu jam butuh bermenit-menit.
            while (true) {
                if (!keepGoing()) throw CancellationException()
                var wait = if (idle) WAIT_US else 0L
                idle = true
                while (!inputDone) {
                    val i = codec.dequeueInputBuffer(0)
                    if (i < 0) break
                    idle = false
                    val n = ex.readSampleData(codec.getInputBuffer(i)!!, 0)
                    if (n < 0) { codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true }
                    else { val t = ex.sampleTime; codec.queueInputBuffer(i, 0, n, t, 0); onTime(t); ex.advance() }
                }
                while (true) {
                    val o = codec.dequeueOutputBuffer(info, wait)
                    if (o == MediaCodec.INFO_TRY_AGAIN_LATER) break
                    wait = 0; idle = false
                    if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val f = codec.outputFormat
                        rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        floatPcm = f.containsKey(MediaFormat.KEY_PCM_ENCODING) && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                    }
                    if (o < 0) continue
                    val b = codec.getOutputBuffer(o)!!.order(ByteOrder.LITTLE_ENDIAN)
                    b.position(info.offset); b.limit(info.offset + info.size)
                    val count = b.remaining() / (if (floatPcm) 4 else 2) / channels
                    val all = count * channels
                    if (floatPcm) { if (floats.size < all) floats = FloatArray(all); b.asFloatBuffer().get(floats, 0, all) }
                    else { if (shorts.size < all) shorts = ShortArray(all); b.asShortBuffer().get(shorts, 0, all) }
                    codec.releaseOutputBuffer(o, false)
                    if (mono.size < count) mono = FloatArray(count)
                    var k = 0
                    for (i in 0 until count) {
                        var v = 0f
                        repeat(channels) { v += if (floatPcm) floats[k] else shorts[k] / 32768f; k++ }
                        mono[i] = v / channels
                    }
                    if (count > 0) onPcm(mono, count, rate)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
        } finally {
            quietly { codec.stop() }
            codec.release()
        }
    }
}

/** Ubah laju sampel (interpolasi linear, cukup untuk suara orang bicara). */
class MonoResampler(private val inRate: Int, private val outRate: Int, private val emit: (Float) -> Unit) {
    private var pos = 0.0
    private var prev = 0f
    private var index = 0L

    fun push(v: Float) {
        while (pos <= index) {
            emit((prev + (v - prev) * (pos - (index - 1)).toFloat()).coerceIn(-1f, 1f))
            pos += inRate.toDouble() / outRate
        }
        prev = v
        index++
    }

    companion object {
        private val OUT_RATES = intArrayOf(16000, 22050, 24000, 32000, 44100, 48000)

        /** Laju yang pasti didukung encoder AAC dan ADTS, sedekat mungkin dengan aslinya. */
        fun outRate(inRate: Int): Int = OUT_RATES.firstOrNull { it >= inRate } ?: if (inRate % 44100 == 0) 44100 else 48000
    }
}
