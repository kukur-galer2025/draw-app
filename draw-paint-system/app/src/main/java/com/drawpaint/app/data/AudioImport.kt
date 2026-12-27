package com.drawpaint.app.data

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaPlayer
import android.net.Uri
import com.drawpaint.app.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

class AudioImportException(message: String) : IOException(message)

/** Durasi file rekaman (ms); 0 kalau tidak bisa dibaca. Memblokir. */
internal fun audioDurationMs(file: File): Long {
    if (file.length() == 0L) return 0L
    val mp = MediaPlayer()
    return try { mp.setDataSource(file.path); mp.prepare(); mp.duration.toLong() } catch (_: Exception) { 0L } finally { mp.release() }
}

/** Header AAC ADTS, format rekaman aplikasi: file tetap bisa diputar dan ditranskrip seperti rekaman sendiri. */
object Adts {
    private val RATES = intArrayOf(96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350)
    /** Panjang frame ditulis dalam 13 bit, termasuk 7 byte header. */
    const val MAX_PAYLOAD = 8191 - 7
    const val SAMPLES_PER_FRAME = 1024

    data class Config(val objectType: Int, val sampleRate: Int, val channels: Int)

    fun rateIndex(rate: Int): Int = RATES.indexOf(rate)

    /** Isi AudioSpecificConfig (csd-0) file AAC; null = tidak bisa ditulis sebagai ADTS. */
    fun parseConfig(csd: ByteArray): Config? {
        if (csd.size < 2) return null
        val bits = ((csd[0].toInt() and 0xFF) shl 8) or (csd[1].toInt() and 0xFF)
        val type = bits shr 11
        val rate = RATES.getOrNull((bits shr 7) and 0xF) ?: return null
        val channels = (bits shr 3) and 0xF
        return Config(type, rate, channels).takeIf { type in 1..4 && channels in 1..2 }
    }

    fun header(payload: Int, c: Config): ByteArray {
        val len = payload + 7
        val idx = rateIndex(c.sampleRate)
        return byteArrayOf(
            0xFF.toByte(), 0xF1.toByte(),
            (((c.objectType - 1) shl 6) or (idx shl 2) or (c.channels shr 2)).toByte(),
            (((c.channels and 3) shl 6) or (len shr 11)).toByte(),
            ((len shr 3) and 0xFF).toByte(),
            (((len and 7) shl 5) or 0x1F).toByte(),
            0xFC.toByte(),
        )
    }
}

/**
 * Audio dari luar (rekaman HP lain, WhatsApp, MP3) menjadi rekaman buku catatan: MP3 apa adanya, sisanya AAC ADTS
 * seperti rekaman sendiri, jadi pemutar, transkrip, sinkron, dan penampil web bekerja tanpa perbedaan.
 */
object AudioImport {
    val MIME = arrayOf("audio/*", "application/ogg")
    /** AAC dan MP3 yang lebih padat dari ini diubah ulang supaya tidak memenuhi penyimpanan dan server. */
    private const val MAX_COPY_BPS = 200_000L

    class Imported(val name: String, val durationMs: Long)

    /** Ubah [uri] menjadi file [out]. [onProgress] 0..1 di thread latar. Dibatalkan atau gagal = [out] tidak dibuat. */
    suspend fun import(context: Context, uri: Uri, out: File, onProgress: (Float) -> Unit): Imported = withContext(Dispatchers.IO) {
        val ctx = currentCoroutineContext()
        // Disalin dulu: izin membaca file kiriman aplikasi lain bisa berakhir, dan tidak semuanya bisa di-seek.
        val src = File(context.cacheDir, "audio_import_${UUID.randomUUID()}")
        val part = File(out.parentFile, out.name + ".part")
        try {
            val input = context.contentResolver.openInputStream(uri) ?: throw AudioImportException(tr("File audio tidak bisa dibuka"))
            input.use { i ->
                src.outputStream().use { o ->
                    val buf = ByteArray(256 * 1024)
                    while (true) { if (!ctx.isActive) throw CancellationException(); val n = i.read(buf); if (n < 0) break; o.write(buf, 0, n) }
                }
            }
            val ms = convert(src, part, onProgress) { ctx.isActive }
            if (ms < 500) throw AudioImportException(tr("File ini tidak berisi suara"))
            if (!part.renameTo(out)) throw AudioImportException(tr("Audio tidak bisa disimpan"))
            Imported(label(PdfImport.displayName(context, uri)), ms)
        } catch (e: IOException) {
            if (e !is AudioImportException && context.cacheDir.usableSpace < 32L * 1024 * 1024) throw AudioImportException(tr("Penyimpanan perangkat hampir penuh"))
            throw e
        } finally {
            src.delete(); part.delete()
        }
    }

    /** Nama rekaman dari nama file. */
    fun label(fileName: String?): String =
        fileName.orEmpty().substringAfterLast('/').replace(Regex("\\.[A-Za-z0-9]{1,5}$"), "").replace('_', ' ').trim().take(80).ifBlank { tr("Audio impor") }

    fun message(e: Throwable): String = when (e) {
        is AudioImportException -> e.message ?: tr("Gagal mengimpor audio")
        is CancellationException -> tr("Impor dibatalkan")
        else -> tr("Gagal mengimpor audio: %1\$s", reasonOf(e))
    }

    /** MP3 yang berdiri sendiri, bukan jalur MP3 di dalam MP4 atau AAC yang awalnya mirip. */
    fun isMp3(file: File): Boolean {
        val h = ByteArray(3)
        val n = file.inputStream().use { it.read(h) }
        return n == 3 && (String(h, Charsets.ISO_8859_1) == "ID3" || h[0] == 0xFF.toByte() && h[1].toInt() and 0xE6 == 0xE2)
    }

    /** Jenis file rekaman untuk server; namanya selalu .aac. */
    fun mime(file: File): String = if (isMp3(file)) "audio/mpeg" else "audio/aac"

    /** Durasi hasil dalam ms. Memblokir. */
    fun convert(src: File, out: File, onProgress: (Float) -> Unit, keepGoing: () -> Boolean): Long {
        val ex = MediaExtractor()
        try {
            try { ex.setDataSource(src.path) } catch (_: IOException) { throw AudioImportException(tr("Format audio ini tidak didukung")) }
            val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
                ?: throw AudioImportException(tr("File ini tidak berisi suara"))
            ex.selectTrack(track)
            val format = ex.getTrackFormat(track)
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L
            var told = -1L
            fun progress(us: Long) {
                val step = if (durationUs > 0) (us * 200 / durationUs).coerceIn(0L, 200L) else return
                if (step > told) { told = step; onProgress(step / 200f) }
            }

            val aac = if (format.getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_AUDIO_AAC)
                format.getByteBuffer("csd-0")?.let { b -> Adts.parseConfig(ByteArray(b.remaining()).also { b.duplicate().get(it) }) } else null
            val bps = if (durationUs > 0) src.length() * 8_000_000L / durationUs else Long.MAX_VALUE
            // Bisa diputar di semua perangkat dan browser, jadi disimpan apa adanya: langsung jadi, tanpa kehilangan mutu.
            if (format.getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_AUDIO_MPEG && isMp3(src) && bps <= MAX_COPY_BPS) {
                src.copyTo(out, overwrite = true)
                return durationUs / 1000
            }
            if (aac != null && bps <= MAX_COPY_BPS) {
                copyFrames(ex, format, aac, out, ::progress, keepGoing)?.let { return it }
                ex.seekTo(0, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            }
            return out.outputStream().let { BufferedOutputStream(it, 1 shl 16) }.use { transcode(ex, format, it, ::progress, keepGoing) }
        } finally {
            ex.release()
        }
    }

    /** Ubah [src] menjadi AAC ADTS apa pun jenisnya. Memblokir. */
    fun toAac(src: File, out: File, keepGoing: () -> Boolean) {
        val ex = MediaExtractor()
        try {
            ex.setDataSource(src.path)
            val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: throw AudioImportException(tr("File ini tidak berisi suara"))
            ex.selectTrack(track)
            BufferedOutputStream(out.outputStream(), 1 shl 16).use { transcode(ex, ex.getTrackFormat(track), it, {}, keepGoing) }
        } finally {
            ex.release()
        }
    }

    /** AAC sudah cocok: frame-nya disalin apa adanya, tanpa kehilangan mutu. Null = ada frame yang tidak muat di ADTS. */
    private fun copyFrames(ex: MediaExtractor, format: MediaFormat, c: Adts.Config, out: File, progress: (Long) -> Unit, keepGoing: () -> Boolean): Long? {
        val max = if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) else 0
        val buf = ByteBuffer.allocateDirect(maxOf(max, 64 * 1024))
        var frames = 0L
        BufferedOutputStream(out.outputStream(), 1 shl 16).use { o ->
            while (true) {
                if (!keepGoing()) throw CancellationException()
                val n = ex.readSampleData(buf, 0)
                if (n < 0) break
                if (n > Adts.MAX_PAYLOAD) return null
                val data = ByteArray(n).also { buf.position(0); buf.get(it) }
                o.write(Adts.header(n, c)); o.write(data)
                if (++frames % 200 == 0L) progress(ex.sampleTime)
                ex.advance()
            }
        }
        return frames * Adts.SAMPLES_PER_FRAME * 1000 / c.sampleRate
    }

    private fun transcode(ex: MediaExtractor, format: MediaFormat, out: OutputStream, progress: (Long) -> Unit, keepGoing: () -> Boolean): Long {
        var encoder: AacWriter? = null
        try {
            var rate = 0; var resampler: MonoResampler? = null
            AudioPcm.decode(ex, format, keepGoing, progress) { mono, n, inRate ->
                val enc = encoder ?: AacWriter(MonoResampler.outRate(inRate), out, keepGoing).also { encoder = it }
                // Laju keluaran tetap mengikuti encoder yang sudah dibuat bila formatnya berubah di tengah.
                val r = resampler?.takeIf { rate == inRate } ?: MonoResampler(inRate, enc.sampleRate, enc::add).also { resampler = it; rate = inRate }
                for (i in 0 until n) r.push(mono[i])
                enc.flush()
            }
            return (encoder ?: throw AudioImportException(tr("File ini tidak berisi suara"))).finish()
        } catch (e: IllegalStateException) { // termasuk MediaCodec.CodecException
            if (e is CancellationException) throw e
            throw AudioImportException(tr("File audio rusak atau formatnya tidak didukung"))
        } catch (_: IllegalArgumentException) { // tidak ada decoder untuk jenis ini
            throw AudioImportException(tr("Format audio ini tidak didukung"))
        } finally {
            encoder?.release()
        }
    }

    /** PCM mono menjadi AAC ADTS di [out]. */
    private class AacWriter(val sampleRate: Int, private val out: OutputStream, private val keepGoing: () -> Boolean) {
        private val config = Adts.Config(2, sampleRate, 1)
        private val codec = newEncoder(config)
        private val info = MediaCodec.BufferInfo()
        private var pcm = ShortArray(1 shl 14)
        private var filled = 0
        private var fed = 0L
        private var frames = 0L

        fun add(v: Float) {
            if (filled == pcm.size) pcm = pcm.copyOf(pcm.size * 2)
            pcm[filled++] = (v * 32767f).toInt().toShort()
        }

        /** Berikan semua frame yang sudah penuh ke encoder. */
        fun flush() { feed(Adts.SAMPLES_PER_FRAME); drain(0) }

        /** Durasi hasilnya dalam ms. */
        fun finish(): Long {
            feed(1)
            codec.queueInputBuffer(input(), 0, 0, timeUs(), MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            while (!drain(5_000)) if (!keepGoing()) throw CancellationException()
            return frames * Adts.SAMPLES_PER_FRAME * 1000 / sampleRate
        }

        fun release() { quietly { codec.stop() }; codec.release() }

        private fun timeUs() = fed * 1_000_000 / sampleRate

        /**
         * Tepat satu frame AAC per buffer: sebagian encoder menggabung beberapa frame jadi satu keluaran bila diberi lebih,
         * dan gabungan itu tidak bisa ditulis sebagai satu frame ADTS.
         */
        private fun feed(atLeast: Int) {
            var given = 0
            while (filled - given >= atLeast) {
                val n = minOf(Adts.SAMPLES_PER_FRAME, filled - given)
                val i = input()
                codec.getInputBuffer(i)!!.order(ByteOrder.LITTLE_ENDIAN).also { it.clear() }.asShortBuffer().put(pcm, given, n)
                codec.queueInputBuffer(i, 0, n * 2, timeUs(), 0)
                given += n; fed += n
            }
            System.arraycopy(pcm, given, pcm, 0, filled - given)
            filled -= given
        }

        /** Buffer masuk yang kosong; selama belum ada, hasil yang sudah jadi diambil dulu. */
        private fun input(): Int {
            while (true) {
                val i = codec.dequeueInputBuffer(0)
                if (i >= 0) return i
                if (!keepGoing()) throw CancellationException()
                drain(5_000)
            }
        }

        /** Tulis semua frame yang sudah jadi. true = encoder selesai. */
        private fun drain(waitUs: Long): Boolean {
            var wait = waitUs
            while (true) {
                val o = codec.dequeueOutputBuffer(info, wait)
                if (o == MediaCodec.INFO_TRY_AGAIN_LATER) return false
                wait = 0
                if (o < 0) continue
                if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                    val b = codec.getOutputBuffer(o)!!
                    b.position(info.offset); b.limit(info.offset + info.size)
                    out.write(Adts.header(info.size, config)); out.write(ByteArray(info.size).also { b.get(it) })
                    frames++
                }
                codec.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return true
            }
        }
    }

    private fun newEncoder(c: Adts.Config): MediaCodec {
        val f = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, c.sampleRate, c.channels)
        f.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
        f.setInteger(MediaFormat.KEY_BIT_RATE, (c.sampleRate * 2).coerceIn(32_000, 96_000))
        f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, Adts.SAMPLES_PER_FRAME * 2 * c.channels)
        val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        enc.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        enc.start()
        return enc
    }
}
