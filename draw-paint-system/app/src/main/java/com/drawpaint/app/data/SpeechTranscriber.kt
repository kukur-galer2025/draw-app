package com.drawpaint.app.data

import com.drawpaint.app.tr
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.io.BufferedOutputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.min
import kotlin.math.sqrt

class TranscribeException(message: String) : IOException(message)

/**
 * Transkrip rekaman memakai pengenal suara Android (Android 13+, karena audio diberikan dari file lewat
 * [RecognizerIntent.EXTRA_AUDIO_SOURCE]). Audio diubah ke PCM 16 kHz mono di file sementara, dibagi per
 * potongan ≤ 25 detik di titik hening ([TranscriptChunker]), lalu dikenali satu per satu.
 * Hasil disimpan setiap potongan, jadi transkrip yang terputus bisa dilanjutkan.
 */
object SpeechTranscriber {
    const val SAMPLE_RATE = 16_000
    private const val BYTES_PER_MS = SAMPLE_RATE * 2 / 1000

    sealed interface Support {
        /** Model bahasa sudah ada di perangkat: tidak butuh internet. */
        data object OnDevice : Support
        /** Model bisa diunduh dulu (sekali). */
        data object NeedsDownload : Support
        data object Downloading : Support
        /** Hanya lewat pengenal online (butuh internet). */
        data object Online : Support
        data class Unsupported(val message: String) : Support
    }

    val deviceSupported get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    private fun intent(language: String) = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
    }

    private fun matches(list: List<String>, language: String): Boolean {
        val want = language.lowercase().replace('_', '-')
        val base = want.substringBefore('-')
        return list.any { val l = it.lowercase().replace('_', '-'); l == want || l == base }
    }

    /** Cek apakah bahasa [language] bisa dikenali di perangkat ini. Dipanggil dari coroutine mana pun. */
    @SuppressLint("NewApi")
    suspend fun support(context: Context, language: String): Support = withContext(Dispatchers.Main) {
        if (!deviceSupported) return@withContext Support.Unsupported(tr("Transkrip butuh Android 13 atau lebih baru."))
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            return@withContext Support.Unsupported(tr("Pengenal suara tidak tersedia. Pasang atau aktifkan aplikasi Google / \"Speech Services by Google\"."))
        }
        if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) return@withContext Support.Online
        val recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        try {
            withTimeout(10_000) {
                suspendCancellableCoroutine<Support> { cont ->
                    recognizer.checkRecognitionSupport(intent(language), context.mainExecutor, object : RecognitionSupportCallback {
                        override fun onSupportResult(s: RecognitionSupport) {
                            val result: Support = when {
                                matches(s.installedOnDeviceLanguages, language) -> Support.OnDevice
                                matches(s.pendingOnDeviceLanguages, language) -> Support.Downloading
                                matches(s.supportedOnDeviceLanguages, language) -> Support.NeedsDownload
                                matches(s.onlineLanguages, language) -> Support.Online
                                else -> Support.Unsupported(tr("Bahasa ini belum didukung pengenal suara di perangkat ini."))
                            }
                            if (cont.isActive) cont.resume(result)
                        }

                        override fun onError(error: Int) {
                            if (cont.isActive) cont.resume(Support.Online)
                        }
                    })
                }
            }
        } catch (e: Exception) {
            Support.Online
        } finally {
            recognizer.destroy()
        }
    }

    /** Minta model bahasa [language] diunduh (berjalan di latar belakang oleh layanan pengenal suara). */
    @SuppressLint("NewApi")
    suspend fun download(context: Context, language: String) = withContext(Dispatchers.Main) {
        if (!deviceSupported) return@withContext
        val recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        try {
            recognizer.triggerModelDownload(intent(language))
        } finally {
            recognizer.destroy()
        }
    }

    /**
     * Buat atau lanjutkan transkrip [rec]. [onProgress] menerima 0..1 dan dipanggil di thread pemanggil.
     * [onDevice] false = pakai pengenal online.
     */
    suspend fun transcribe(
        context: Context, notebooks: NotebookStore, nb: Notebook, rec: Recording, language: String, onDevice: Boolean,
        onProgress: (Float) -> Unit,
    ): Transcript {
        val audio = notebooks.audioFile(nb, rec.id)
        if (!audio.exists() || audio.length() == 0L) throw TranscribeException(tr("File rekaman tidak ditemukan."))
        val previous = Transcript.load(notebooks, nb, rec.id)?.takeIf { it.language == language && !it.complete }
        val pcm = File(context.cacheDir, "transcribe_${rec.id}.pcm")
        try {
            val rms = withContext(Dispatchers.IO) { decode(audio, pcm) }
            val chunks = TranscriptChunker.split(rms)
            val segments = ArrayList(previous?.segments.orEmpty())
            var doneMs = previous?.doneMs ?: 0L
            val total = chunks.lastOrNull()?.endMs ?: 0L
            for (chunk in chunks) {
                currentCoroutineContext().ensureActive()
                if (chunk.endMs <= doneMs) continue
                if (!chunk.silent) {
                    val texts = recognize(context, pcm, chunk, language, onDevice)
                    segments.addAll(TranscriptChunker.spread(chunk, texts))
                }
                doneMs = chunk.endMs
                val partial = Transcript(language, System.currentTimeMillis(), segments.toList(), doneMs, complete = false)
                withContext(Dispatchers.IO) { Transcript.save(notebooks, nb, rec.id, partial) }
                onProgress(if (total > 0) doneMs.toFloat() / total else 1f)
            }
            val done = Transcript(language, System.currentTimeMillis(), segments.toList(), doneMs, complete = true)
            withContext(Dispatchers.IO) { Transcript.save(notebooks, nb, rec.id, done) }
            return done
        } finally {
            pcm.delete()
        }
    }

    // ---------------------------------------------------------------- audio -> PCM 16 kHz mono

    /**
     * Decode [audio] ke PCM 16-bit 16 kHz mono di [out] (null = tidak ditulis). Mengembalikan RMS per
     * [TranscriptChunker.FRAME_MS]. Berhenti dengan CancellationException begitu [keepGoing] bernilai false.
     */
    fun decode(audio: File, out: File?, keepGoing: () -> Boolean = { true }): FloatArray {
        val extractor = MediaExtractor()
        extractor.setDataSource(audio.path)
        val track = (0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        } ?: run { extractor.release(); throw TranscribeException(tr("Rekaman tidak berisi audio.")) }
        extractor.selectTrack(track)
        val format = extractor.getTrackFormat(track)
        val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        codec.configure(format, null, null, 0)
        codec.start()

        var inRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var floatPcm = false
        val frameSamples = SAMPLE_RATE * TranscriptChunker.FRAME_MS / 1000
        val rms = FloatArrayBuilder()
        var sumSq = 0.0; var inFrame = 0
        // Resampling linear: posisi sampel keluaran berikutnya, dalam satuan sampel masukan.
        var pos = 0.0; var prev = 0f; var index = 0L

        val sink = out?.let { BufferedOutputStream(it.outputStream(), 1 shl 16) }
        fun emit(v: Float) {
            val s = (v.coerceIn(-1f, 1f) * 32767f).toInt()
            if (sink != null) { sink.write(s and 0xFF); sink.write((s shr 8) and 0xFF) }
            sumSq += (v * v).toDouble(); inFrame++
            if (inFrame == frameSamples) { rms.add(sqrt(sumSq / inFrame).toFloat()); sumSq = 0.0; inFrame = 0 }
        }

        try {
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            while (true) {
                if (!keepGoing()) throw kotlinx.coroutines.CancellationException()
                if (!inputDone) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val buf = codec.getInputBuffer(i)!!
                        val n = extractor.readSampleData(buf, 0)
                        if (n < 0) {
                            codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(i, 0, n, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val f = codec.outputFormat
                        inRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        floatPcm = f.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                            f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                    }
                    o >= 0 -> {
                        val buf = codec.getOutputBuffer(o)!!.order(ByteOrder.LITTLE_ENDIAN)
                        buf.position(info.offset); buf.limit(info.offset + info.size)
                        val step = inRate.toDouble() / SAMPLE_RATE
                        while (buf.remaining() >= channels * (if (floatPcm) 4 else 2)) {
                            var mono = 0f
                            repeat(channels) { mono += if (floatPcm) buf.float else buf.short / 32768f }
                            mono /= channels
                            // Keluarkan semua sampel 16 kHz yang jatuh di antara sampel masukan sebelumnya dan ini.
                            while (pos <= index) {
                                val frac = (pos - (index - 1)).toFloat()
                                emit(prev + (mono - prev) * frac)
                                pos += step
                            }
                            prev = mono
                            index++
                        }
                        codec.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
            }
            if (inFrame > 0) rms.add(sqrt(sumSq / inFrame).toFloat())
        } finally {
            sink?.close()
            runCatching { codec.stop() }
            codec.release()
            extractor.release()
        }
        return rms.toArray()
    }

    private class FloatArrayBuilder {
        private var data = FloatArray(1024)
        private var size = 0
        fun add(v: Float) { if (size == data.size) data = data.copyOf(size * 2); data[size++] = v }
        fun toArray() = data.copyOf(size)
    }

    // ---------------------------------------------------------------- pengenalan per potongan

    @SuppressLint("NewApi")
    private suspend fun recognize(context: Context, pcm: File, chunk: AudioChunk, language: String, onDevice: Boolean): List<String> {
        // Pengenal tidak selalu lebih cepat dari waktu nyata: beri waktu 3x panjang potongan + 30 detik.
        val limit = (chunk.endMs - chunk.startMs) * 3 + 30_000
        return withTimeoutOrNull(limit) {
            withContext(Dispatchers.Main) {
                suspendCancellableCoroutine { cont ->
                    val pipe = ParcelFileDescriptor.createPipe()
                    val read = pipe[0]; val write = pipe[1]
                    val recognizer = if (onDevice) SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                    else SpeechRecognizer.createSpeechRecognizer(context)
                    val texts = ArrayList<String>()
                    val finished = AtomicBoolean(false)

                    fun close() {
                        runCatching { recognizer.destroy() }
                        runCatching { read.close() }
                    }
                    fun finish(error: Throwable?) {
                        if (!finished.compareAndSet(false, true)) return
                        close()
                        if (!cont.isActive) return
                        if (error == null) cont.resume(texts.toList()) else cont.resumeWithException(error)
                    }

                    // Penulis PCM di thread sendiri: pipa memblokir sampai pengenal membaca.
                    thread(name = "transcribe-writer") {
                        try {
                            ParcelFileDescriptor.AutoCloseOutputStream(write).use { sink ->
                                RandomAccessFile(pcm, "r").use { raf ->
                                    raf.seek(chunk.startMs * BYTES_PER_MS)
                                    var left = min((chunk.endMs - chunk.startMs) * BYTES_PER_MS, raf.length() - raf.filePointer)
                                    val buf = ByteArray(32 * 1024)
                                    while (left > 0) {
                                        val n = raf.read(buf, 0, min(buf.size.toLong(), left).toInt())
                                        if (n <= 0) break
                                        sink.write(buf, 0, n)
                                        left -= n
                                    }
                                }
                            }
                        } catch (e: IOException) {
                            // Pengenal berhenti membaca (selesai atau dibatalkan).
                        }
                    }

                    recognizer.setRecognitionListener(object : RecognitionListener {
                        override fun onSegmentResults(segmentResults: Bundle) {
                            segmentResults.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { texts.add(it) }
                        }
                        override fun onEndOfSegmentedSession() = finish(null)
                        override fun onResults(results: Bundle?) {
                            results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { texts.add(it) }
                            finish(null)
                        }
                        override fun onError(error: Int) = when (error) {
                            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> finish(null)
                            else -> finish(TranscribeException(errorMessage(error)))
                        }
                        override fun onReadyForSpeech(params: Bundle?) = Unit
                        override fun onBeginningOfSpeech() = Unit
                        override fun onRmsChanged(rmsdB: Float) = Unit
                        override fun onBufferReceived(buffer: ByteArray?) = Unit
                        override fun onEndOfSpeech() = Unit
                        override fun onPartialResults(partialResults: Bundle?) = Unit
                        override fun onEvent(eventType: Int, params: Bundle?) = Unit
                    })

                    recognizer.startListening(intent(language).apply {
                        putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, onDevice)
                        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, read)
                        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, SAMPLE_RATE)
                        // Sesi berakhir saat audio habis, bukan pada jeda bicara pertama.
                        putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE)
                    })
                    cont.invokeOnCancellation { if (finished.compareAndSet(false, true)) android.os.Handler(context.mainLooper).post { close() } }
                }
            }
        } ?: throw TranscribeException(tr("Pengenal suara tidak merespons. Coba lagi; bagian yang sudah selesai tetap tersimpan."))
    }

    fun errorMessage(code: Int): String = when (code) {
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER_DISCONNECTED ->
            tr("Tidak ada internet untuk pengenal suara online.")
        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
            tr("Bahasa ini belum tersedia. Unduh model bahasanya dulu.")
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> tr("Izin mikrofon dibutuhkan pengenal suara.")
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> tr("Pengenal suara sedang dipakai aplikasi lain. Coba lagi.")
        SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> tr("Terlalu banyak permintaan ke pengenal suara. Coba lagi nanti.")
        else -> tr("Pengenal suara gagal (kode %1\$s).", code)
    }
}
