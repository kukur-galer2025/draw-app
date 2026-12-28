package com.drawpaint.app.data

import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import com.drawpaint.app.engine.InkOutline
import com.drawpaint.app.engine.Stroke
import com.drawpaint.app.engine.VectorStroke
import com.drawpaint.app.engine.shrunkBy
import com.drawpaint.app.tr
import kotlinx.coroutines.CancellationException
import java.io.BufferedOutputStream
import java.io.File
import java.io.Writer
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * [Story.Plan] menjadi berkas untuk pemutar di browser: "cerita" (kapan dan di jalur mana tiap goresan ditulis), gambar tiap
 * halaman sebelum ("0-awal") dan sesudah ("0-akhir") goresannya, serta "suara". Pemutarnya membuka gambar sesudah sepanjang
 * jalur pena, jadi kuas apa pun hasilnya sama dengan halamannya.
 */
object StoryMaker {
    const val SCRIPT = "cerita"
    const val VOICE = "suara"

    class Bundle(val files: List<File>, val pages: Int, val lengthMs: Long, val voice: Boolean) { val size get() = files.sumOf { it.length() } }

    /** Goresan pena yang terlihat di [page], menurut urutan ditulisnya. */
    fun strokes(store: ArtworkStore, page: String): List<VectorStroke> {
        val m = store.meta(page)
        return m.layers.filter { l -> l.type.listed && l.visible && !l.hasMask && l.group?.let { g -> m.groups.firstOrNull { it.id == g }?.visible } != false }
            .flatMap { store.vectors(page, it.id) }.filter { it.obj == null && !it.erase && it.points.isNotEmpty() }
    }

    /** Lama; panggil di luar thread utama. [voice] = berkas rekamannya, [progress] 0..1. */
    fun make(store: ArtworkStore, plan: Story.Plan, voice: File?, dir: File, progress: (Float) -> Unit, keepGoing: () -> Boolean): Bundle {
        dir.mkdirs()
        val files = ArrayList<File>()
        fun file(name: String) = File(dir, name).also { files.add(it) }
        file(SCRIPT).bufferedWriter().use { w ->
            w.write("""{"v":1,"length":${plan.length},"show":[${plan.show.joinToString(",") { (t, p) -> "[$t,$p]" }}],"pages":[""")
            plan.pages.forEachIndexed { i, page ->
                if (!keepGoing()) throw CancellationException()
                if (i > 0) w.write(",")
                page(store, page, plan.steps.filter { it.page == i }, file("$i-awal"), file("$i-akhir"), w)
                progress((i + 1f) / plan.pages.size)
            }
            w.write("]}")
        }
        if (voice != null) AudioClip.cut(voice, plan.from, plan.from + plan.length, file(VOICE), keepGoing)
        return Bundle(files, plan.pages.size, plan.length, voice != null)
    }

    private fun page(store: ArtworkStore, id: String, all: List<Story.Step>, before: File, after: File, w: Writer) {
        val meta = store.meta(id)
        val board = OpenBoard.frame(store, id, meta)
        val steps = if (board == null) all else all.map { Story.Step(it.page, OpenBoard.fine(it.stroke, board.left.toFloat(), board.top.toFloat()), it.start, it.end) }
        val pw = if (board == null) meta.width else (board.width() * OpenBoard.FINE).roundToInt(); val ph = if (board == null) meta.height else (board.height() * OpenBoard.FINE).roundToInt()
        val k = min(1f, SIDE / max(meta.width, meta.height))
        fun fit(b: Bitmap) = b.shrunkBy(k).also { if (it !== b) b.recycle() }
        val written = all.mapTo(HashSet()) { it.stroke.inkId }
        val end = if (board != null) OpenBoard.picture(store, id, SIDE.toInt(), board) else fit(Flatten.page(store, id))
        val start = if (board != null) OpenBoard.picture(store, id, SIDE.toInt(), board, written) else fit(Flatten.without(store, id, written))
        w.write("""{"w":$pw,"h":$ph,"strokes":[""")
        var first = true
        steps.forEachIndexed { n, step ->
            val o = InkOutline.of(step.stroke) ?: return@forEachIndexed
            if (!first) w.write(",")
            first = false
            val grow = if (InkOutline.solid(step.stroke.brush)) 0.8f else step.stroke.brush.size * 0.3f + 2f
            w.write("""{"t":${step.start},"d":${max(1, step.end - step.start)},"g":${tenth(grow)}""")
            if (o.angle != 0f || o.aspect != 1f) w.write(""","a":${tenth(o.angle)},"e":${(o.aspect * 1000).roundToInt() / 1000f}""")
            tint(step.stroke, steps.drop(n + 1), start, end, end.width / pw.toFloat())?.let { (color, multiply) -> w.write(""","c":"#%06x","m":%d""".format(color and 0xFFFFFF, if (multiply) 1 else 0)) }
            w.write(""","p":[""")
            for (i in o.path.indices) { if (i > 0) w.write(","); w.write(tenth(o.path[i])) }
            w.write("]}")
        }
        w.write("]}")
        save(start, before); save(end, after)
        start.recycle(); end.recycle()
    }

    /** Satu angka di belakang koma, tanpa nol yang tidak perlu. */
    internal fun tenth(v: Float): String {
        val n = (v * 10).roundToInt()
        return if (n % 10 == 0) (n / 10).toString() else "${if (n < 0) "-" else ""}${kotlin.math.abs(n) / 10}.${kotlin.math.abs(n) % 10}"
    }

    /**
     * Stabilo yang kemudian ditulisi: di gambar akhir tulisannya sudah ada di atasnya, jadi bidangnya diwarnai sendiri dulu.
     * [scale] = piksel gambar per piksel halaman. Hasilnya warna dan apakah warna itu dikalikan dengan yang di bawahnya. null = cukup dibuka dari gambar akhir.
     */
    private fun tint(s: VectorStroke, later: List<Story.Step>, before: Bitmap, after: Bitmap, scale: Float): Pair<Int, Boolean>? {
        val b = s.box ?: return null
        if (s.brush.size < WIDE) return null
        val over = later.mapNotNull { it.stroke.box }.filter { it[0] < b[2] && it[2] > b[0] && it[1] < b[3] && it[3] > b[1] }
        if (over.isEmpty()) return null
        val clear = ArrayList<IntArray>()
        // Tulisannya biasanya di tengah stabilonya, jadi warnanya juga dicari di dekat tepinya.
        for (i in s.points.indices step Stroke.POINT_STRIDE) for (side in SIDES) {
            val x = s.points[i]; val y = s.points[i + 1] + side * s.brush.size
            if (over.any { x >= it[0] && x <= it[2] && y >= it[1] && y <= it[3] }) continue
            val px = (x * scale).toInt(); val py = (y * scale).toInt()
            if (px !in 0 until after.width || py !in 0 until after.height) continue
            val pair = intArrayOf(before.getPixel(px, py), after.getPixel(px, py))
            // Sama dengan kertasnya berarti di luar bidang goresannya.
            if (intArrayOf(16, 8, 0).any { kotlin.math.abs((pair[0] shr it and 255) - (pair[1] shr it and 255)) > 3 }) clear.add(pair)
        }
        return if (clear.isEmpty()) null else mix(clear)
    }

    internal fun mix(samples: List<IntArray>): Pair<Int, Boolean> {
        fun middle(which: Int, shift: Int) = samples.map { it[which] shr shift and 255 }.sorted()[samples.size / 2]
        val paper = intArrayOf(16, 8, 0).map { middle(0, it) }; val ink = intArrayOf(16, 8, 0).map { middle(1, it) }
        val darker = paper.indices.all { ink[it] <= paper[it] + 2 } && paper.all { it > 0 }
        val c = if (darker) paper.indices.map { (ink[it] * 255f / paper[it]).roundToInt().coerceIn(0, 255) } else ink
        return (255 shl 24 or (c[0] shl 16) or (c[1] shl 8) or c[2]) to darker
    }

    @Suppress("DEPRECATION") // WEBP_LOSSY baru ada sejak Android 11; sebelumnya mutu di bawah 100 artinya sama.
    private fun save(b: Bitmap, to: File) = to.outputStream().use { b.compress(if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP, 90, it) }

    /** Sisi terpanjang gambarnya; halaman A4 utuh pada ukuran aslinya. */
    private const val SIDE = 2340f
    /** Mulai setebal ini goresannya dianggap stabilo (piksel halaman). */
    private const val WIDE = 16f
    private val SIDES = floatArrayOf(0f, -0.4f, 0.4f)
}

/** Potongan rekaman sebagai MP4, yang lamanya dan lompatannya tepat di semua browser. */
object AudioClip {
    fun cut(src: File, fromMs: Long, toMs: Long, out: File, keepGoing: () -> Boolean) {
        // MP3 tidak bisa masuk MP4 lewat Android, jadi diubah dulu ke AAC seperti rekaman sendiri.
        val aac = if (AudioImport.isMp3(src)) File(out.parentFile, out.name + ".aac").also { AudioImport.toAac(src, it, keepGoing) } else src
        val ex = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            ex.setDataSource(aac.path)
            val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: throw AudioImportException(tr("File ini tidak berisi suara"))
            ex.selectTrack(track)
            val m = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).also { muxer = it }
            val to = m.addTrack(ex.getTrackFormat(track))
            m.start()
            val buf = ByteBuffer.allocateDirect(64 * 1024)
            val info = MediaCodec.BufferInfo()
            var start = -1L
            while (true) {
                if (!keepGoing()) throw CancellationException()
                val n = ex.readSampleData(buf, 0)
                val at = ex.sampleTime
                if (n < 0 || at > toMs * 1000) break
                if (at >= fromMs * 1000) {
                    if (start < 0) start = at
                    info.set(0, n, at - start, MediaCodec.BUFFER_FLAG_KEY_FRAME)
                    m.writeSampleData(to, buf, info)
                }
                ex.advance()
            }
            if (start < 0) throw AudioImportException(tr("File ini tidak berisi suara"))
            m.stop()
        } finally {
            ex.release(); quietly { muxer?.release() }
            if (aac !== src) aac.delete()
        }
    }
}
