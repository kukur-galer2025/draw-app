package com.drawpaint.app.data

import android.content.Context
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognition
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModel
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModelIdentifier
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizer
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizerOptions
import com.google.mlkit.vision.digitalink.recognition.Ink
import com.google.mlkit.vision.digitalink.recognition.RecognitionContext
import com.google.mlkit.vision.digitalink.recognition.WritingArea
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.Closeable
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import kotlin.math.min
import com.drawpaint.app.engine.BrushPresets
import com.drawpaint.app.engine.LayerType
import com.drawpaint.app.engine.Stroke

suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { cont.resume(it) }
    addOnFailureListener { cont.resumeWithException(it) }
    addOnCanceledListener { cont.cancel() }
}

/** Bahasa pengenalan tulisan tangan. */
enum class InkLanguage(val tag: String, val label: String) {
    INDONESIAN("id", "Indonesia"), ENGLISH("en-US", "English");

    val identifier: DigitalInkRecognitionModelIdentifier
        get() = if (this == INDONESIAN) DigitalInkRecognitionModelIdentifier.ID else DigitalInkRecognitionModelIdentifier.EN_US

    companion object {
        fun of(tag: String?) = entries.firstOrNull { it.tag == tag } ?: INDONESIAN
        fun get(context: Context) = of(context.getSharedPreferences("handwriting", Context.MODE_PRIVATE).getString("lang", null))
        fun set(context: Context, l: InkLanguage) =
            context.getSharedPreferences("handwriting", Context.MODE_PRIVATE).edit().putString("lang", l.tag).apply()
    }
}

/**
 * Pengenal tulisan tangan di perangkat (ML Kit Digital Ink). Model bahasa sekitar 20 MB diunduh sekali,
 * setelah itu pengenalan berjalan tanpa internet.
 */
class HandwritingRecognizer private constructor(val language: InkLanguage, private val client: DigitalInkRecognizer) : Closeable {

    /** Kandidat teks untuk satu baris, terbaik dulu. */
    suspend fun recognize(line: InkLine, preContext: String): List<String> {
        val ink = Ink.builder()
        var t0 = 0L
        for (s in line.strokes) {
            val b = Ink.Stroke.builder()
            // Waktu antar goresan tidak tersimpan: beri jeda buatan supaya urutannya tetap terbaca.
            for (i in 0 until s.count) b.addPoint(Ink.Point.create(s.x(i), s.y(i), t0 + s.points[i * 5 + 4].toLong()))
            t0 += (s.points[(s.count - 1) * 5 + 4].toLong()) + 150L
            ink.addStroke(b.build())
        }
        if (ink.isEmpty) return emptyList()
        val bb = line.bounds
        val h = max(1f, bb[3] - bb[1])
        val ctx = RecognitionContext.builder()
            .setPreContext(preContext.takeLast(20))
            .setWritingArea(WritingArea(max(1f, bb[2] - bb[0]) + h, h * 1.5f))
            .build()
        val result = client.recognize(ink.build(), ctx).awaitTask()
        return result.candidates.map { it.text.trim() }.filter { it.isNotEmpty() }.distinct().take(MAX_CANDIDATES)
    }

    /** Kenali beberapa baris berurutan; mengembalikan baris yang berhasil dikenali. */
    suspend fun recognizeLines(lines: List<InkLine>): List<TextLine> {
        val out = ArrayList<TextLine>()
        var pre = ""
        for (l in lines) {
            currentCoroutineContext().ensureActive()
            val c = runCatching { recognize(l, pre) }.getOrDefault(emptyList())
            if (c.isNotEmpty()) { out.add(TextLine(c, l.bounds)); pre = c.first() }
        }
        return out
    }

    override fun close() = client.close()

    companion object {
        private const val MAX_CANDIDATES = 3

        private fun model(l: InkLanguage) = DigitalInkRecognitionModel.builder(l.identifier).build()

        suspend fun isDownloaded(l: InkLanguage): Boolean =
            RemoteModelManager.getInstance().isModelDownloaded(model(l)).awaitTask()

        /** Unduh model bila belum ada (butuh internet sekali). */
        suspend fun download(l: InkLanguage) {
            if (isDownloaded(l)) return
            RemoteModelManager.getInstance().download(model(l), DownloadConditions.Builder().build()).awaitTask()
        }

        suspend fun create(l: InkLanguage): HandwritingRecognizer {
            download(l)
            val options = DigitalInkRecognizerOptions.builder(model(l)).setMaxResultCount(MAX_CANDIDATES).build()
            return HandwritingRecognizer(l, DigitalInkRecognition.getClient(options))
        }
    }
}

/** Indeks teks tulisan tangan per halaman catatan (artworks/<page>/text.json). */
object HandwritingIndex {

    /** Asal teks yang ditemukan. */
    enum class Source { TEXT, PICTURE, INK, SPEECH }

    /** [exact] = false: hanya mirip, mungkin tulisan yang salah terbaca. */
    class Hit(val notebook: Notebook, val pageIndex: Int, val pageId: String, val line: TextLine, val source: Source, val exact: Boolean = true)

    /** Naik setiap cara membaca berubah, supaya halaman lama dibaca ulang saat dicari. */
    private const val READING = "#2"

    private fun signature(store: ArtworkStore, pageId: String, lang: InkLanguage): String {
        val log = File(store.dir(pageId), "strokes.bin").length()
        val updated = runCatching { store.meta(pageId).updatedAt }.getOrDefault(0L)
        return "${lang.tag}:$log:$updated$READING"
    }

    fun cached(store: ArtworkStore, pageId: String, lang: InkLanguage): PageText? =
        PageText.load(store.dir(pageId))?.takeIf { it.signature == signature(store, pageId, lang) }

    /** Hasil pengenalan yang masih sesuai isi halaman, dalam bahasa apa pun dan cara baca lama pun boleh (untuk ekspor PDF). */
    fun fresh(store: ArtworkStore, pageId: String): PageText? {
        val text = PageText.load(store.dir(pageId)) ?: return null
        val tail = signature(store, pageId, InkLanguage.entries.first()).substringAfter(':')
        return text.takeIf { it.signature.substringAfter(':').substringBefore('#') == tail.substringBefore('#') }
    }

    fun needsIndex(store: ArtworkStore, pageId: String, lang: InkLanguage) = cached(store, pageId, lang) == null

    /**
     * Goresan tinta yang masih terlihat di halaman. Tinta vektor: persis isi layernya. Halaman lama (piksel): log goresan
     * juga berisi goresan yang sudah dihapus atau di-undo, jadi tiap goresan dicek ke piksel layer Tinta: sebagian besar
     * titiknya harus masih bertinta. [worth] melihat goresannya lebih dulu; false = pikselnya tidak perlu dibaca.
     */
    fun visibleInk(store: ArtworkStore, pageId: String, region: ((Float, Float) -> Boolean)? = null, worth: (List<LoggedStroke>) -> Boolean = { true }): List<LoggedStroke> {
        val meta = store.meta(pageId)
        val ink = meta.layers.firstOrNull { it.name == NotebookStore.INK_LAYER } ?: return emptyList()
        if (ink.type == LayerType.VECTOR) return store.vectors(pageId, ink.id)
            .filter { !it.erase && it.obj == null && it.points.size >= Stroke.POINT_STRIDE && it.brush.id != BrushPresets.highlighter.id }
            .map { LoggedStroke(ink.id, it.brush.id, it.brush.color, it.brush.size, false, it.points, it.seed) }
            .filter { s -> region == null || (0 until s.count).count { region(s.x(it), s.y(it)) } * 2 >= s.count }
        val all = StrokeLogReader.read(File(store.dir(pageId), "strokes.bin"))
            .filter { it.layerId == ink.id && !it.erase && it.brushId != BrushPresets.highlighter.id }
        if (all.isEmpty() || !worth(all)) return emptyList()
        val px = store.layerPixels(pageId, ink.id)
        val w = meta.width; val h = meta.height
        fun inked(x: Float, y: Float, r: Int): Boolean {
            val cx = x.toInt(); val cy = y.toInt()
            for (dy in intArrayOf(0, -r, r)) for (dx in intArrayOf(0, -r, r)) {
                val xx = cx + dx; val yy = cy + dy
                if (xx in 0 until w && yy in 0 until h && px[(yy * w + xx) * 4 + 3].toInt() != 0) return true
            }
            return false
        }
        return all.filter { s ->
            if (region != null) {
                val inside = (0 until s.count).count { region(s.x(it), s.y(it)) }
                if (inside * 2 < s.count) return@filter false
            }
            val step = max(1, s.count / 12)
            val r = max(1, (s.size * 0.3f).toInt())
            var hit = 0; var n = 0
            var i = 0
            while (i < s.count) { n++; if (inked(s.x(i), s.y(i), r)) hit++; i += step }
            hit * 10 >= n * 6
        }
    }

    /** Indeks satu halaman (pakai cache bila masih berlaku). */
    suspend fun page(store: ArtworkStore, pageId: String, rec: HandwritingRecognizer): PageText {
        cached(store, pageId, rec.language)?.let { return it }
        val sig = signature(store, pageId, rec.language)
        val lines = InkLines.group(visibleInk(store, pageId))
        val text = PageText(sig, rec.recognizeLines(lines))
        runCatching { PageText.save(store.dir(pageId), text) }.onFailure { /* cache saja, boleh gagal */ }
        return text
    }

    /**
     * Cari [query] di [books]: teks ketikan, teks asli PDF, dan tulisan di dalam gambar selalu dicari; tulisan tangan hanya bila
     * [rec] ada. Yang belum pernah dibaca dibaca dulu; [onProgress] (selesai, total) untuk halaman yang perlu itu.
     */
    suspend fun search(
        store: ArtworkStore, books: List<Notebook>, query: String, rec: HandwritingRecognizer?, reader: PictureReader,
        onProgress: (Int, Int) -> Unit, onHit: (Hit) -> Unit,
    ) {
        val q = TextMatch.normalize(query)
        val lang = rec?.language
        val todo = books.flatMap { it.pages }.filterTo(HashSet()) { (lang != null && needsIndex(store, it, lang)) || PictureText.unread(store, it) }
        var done = 0
        for (nb in books) {
            nb.pages.forEachIndexed { i, pageId ->
                currentCoroutineContext().ensureActive()
                (TypedText.of(store, pageId) + PdfText.load(store.dir(pageId))).forEach { line ->
                    if (TextMatch.normalize(line.text).contains(q)) onHit(Hit(nb, i, pageId, line, Source.TEXT))
                }
                PictureText.of(store, pageId, nb.paper, reader).forEach { line ->
                    if (TextMatch.normalize(line.text).contains(q)) onHit(Hit(nb, i, pageId, line, Source.PICTURE))
                }
                val text = if (rec == null) null else runCatching { page(store, pageId, rec) }.getOrNull()
                text?.lines?.forEach { line ->
                    if (TextMatch.matches(line, q)) onHit(Hit(nb, i, pageId, line, Source.INK, TextMatch.exact(line, q)))
                }
                if (pageId in todo) onProgress(++done, todo.size)
            }
            transcriptHits(store, nb, query, onHit)
        }
    }

    /**
     * Ucapan di transkrip rekaman yang cocok; diarahkan ke tulisan yang dibuat pada detik itu
     * (ucapan tanpa tulisan di dekatnya tidak punya halaman, jadi dilewati).
     */
    private fun transcriptHits(store: ArtworkStore, nb: Notebook, query: String, onHit: (Hit) -> Unit) =
        speech(store, nb, { TranscriptSearch.matches(it, query) }) { index, id, line -> onHit(Hit(nb, index, id, line, Source.SPEECH)) }

    /** Semua ucapan di rekaman [nb], per halaman yang ditulis pada saat itu. */
    fun spoken(store: ArtworkStore, nb: Notebook): Map<String, List<TextLine>> = HashMap<String, ArrayList<TextLine>>().also { out ->
        speech(store, nb, { it.segments }) { _, id, line -> out.getOrPut(id) { ArrayList() }.add(line) }
    }

    private fun speech(store: ArtworkStore, nb: Notebook, pick: (Transcript) -> List<TranscriptSegment>, each: (Int, String, TextLine) -> Unit) {
        if (nb.recordings.isEmpty()) return
        val notebooks = NotebookStore(store)
        val marks = notebooks.marks(nb)
        for (rec in nb.recordings) {
            val t = Transcript.load(notebooks, nb, rec.id) ?: continue
            for (seg in pick(t)) {
                val mark = TranscriptSearch.nearestMark(marks, rec.id, seg.startMs) ?: continue
                val index = nb.pages.indexOf(mark.pageId)
                if (index < 0) continue
                each(index, mark.pageId, TextLine(listOf(seg.text), floatArrayOf(mark.l, mark.t, mark.r, mark.b)))
            }
        }
    }

    /** Teks dari goresan di area tertentu (atau seluruh halaman), baris demi baris. */
    suspend fun recognizeRegion(store: ArtworkStore, pageId: String, rec: HandwritingRecognizer, region: ((Float, Float) -> Boolean)?): Pair<String, FloatArray?> =
        regionLines(store, pageId, rec, region).let { (lines, box) -> lines.joinToString("\n") { it.text } to box }

    /** Seperti [recognizeRegion], dengan semua kemungkinan bacaan tiap barisnya. Kotaknya null kalau tidak ada tulisan. */
    suspend fun regionLines(store: ArtworkStore, pageId: String, rec: HandwritingRecognizer, region: ((Float, Float) -> Boolean)?): Pair<List<TextLine>, FloatArray?> {
        val lines = InkLines.group(visibleInk(store, pageId, region))
        if (lines.isEmpty()) return emptyList<TextLine>() to null
        val text = rec.recognizeLines(lines)
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        lines.forEach { ln -> l = min(l, ln.bounds[0]); t = min(t, ln.bounds[1]); r = max(r, ln.bounds[2]); b = max(b, ln.bounds[3]) }
        return text to floatArrayOf(l, t, r, b)
    }
}
