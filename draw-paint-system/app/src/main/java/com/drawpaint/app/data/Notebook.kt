package com.drawpaint.app.data

import com.drawpaint.app.tr
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import com.drawpaint.app.engine.BlendMode
import com.drawpaint.app.engine.LayerType
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.OutputStream
import java.nio.ByteBuffer
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.util.UUID
import kotlin.math.roundToInt

// ================================================================ kertas (NT-01)

enum class PaperSize(val label: String, val wMm: Float, val hMm: Float) {
    A5("A5", 148f, 210f), A4("A4", 210f, 297f), A3("A3", 297f, 420f),
    /** Papan tulis: halaman persegi besar yang bisa diperluas ke kanan dan ke bawah. */
    BOARD(tr("Papan tulis"), 420f, 420f);

    val board get() = this == BOARD

    companion object {
        /** Resolusi papan tulis: lebih rendah dari kertas supaya area besar tetap muat di memori GPU. */
        const val BOARD_DPI = 150
        /** Batas sisi dan luas papan setelah diperluas (piksel). */
        const val BOARD_MAX_SIDE = 4800
        const val BOARD_MAX_AREA = 16_000_000L

        /** Ukuran baru papan setelah diperluas setengah ke kanan atau ke bawah; null = sudah maksimal. */
        fun extendBoard(w: Int, h: Int, right: Boolean): Pair<Int, Int>? {
            val nw = if (right) minOf(BOARD_MAX_SIDE, w + w / 2) else w
            val nh = if (right) h else minOf(BOARD_MAX_SIDE, h + h / 2)
            if (nw == w && nh == h) return null
            if (nw.toLong() * nh > BOARD_MAX_AREA) {
                // Perluas sebanyak yang masih muat.
                val fitW = if (right) (BOARD_MAX_AREA / h).toInt() else w
                val fitH = if (right) h else (BOARD_MAX_AREA / w).toInt()
                return if (fitW > w || fitH > h) fitW to fitH else null
            }
            return nw to nh
        }
    }
}

enum class PaperPattern(val label: String, val template: Boolean = false) {
    BLANK(tr("Polos")), LINED(tr("Garis")), DOT(tr("Titik")), GRID(tr("Kotak")),
    GRAPH(tr("Grafik mm"), true), CORNELL("Cornell", true), PLANNER_DAY(tr("Planner harian"), true),
    PLANNER_WEEK(tr("Planner mingguan"), true), CALENDAR(tr("Kalender"), true), MUSIC(tr("Paranada"), true),
}

enum class PaperColor(val label: String, val argb: Int, val line: Int, val ink: Int) {
    WHITE(tr("Putih"), 0xFFFFFFFF.toInt(), 0xFFC5D0DE.toInt(), 0xFF1B1B1F.toInt()),
    CREAM(tr("Krem"), 0xFFF7EFD9.toInt(), 0xFFD6C7A1.toInt(), 0xFF2B2118.toInt()),
    BLACK(tr("Hitam"), 0xFF1C1C1F.toInt(), 0xFF3C3C44.toInt(), 0xFFF2F2F2.toInt()),
}

data class PaperSpec(
    val size: PaperSize = PaperSize.A4,
    val landscape: Boolean = false,
    val pattern: PaperPattern = PaperPattern.LINED,
    val color: PaperColor = PaperColor.WHITE,
    /** Resolusi halaman. 200 dpi menjaga A3 di bawah 4096 px. */
    val dpi: Int = 200,
) {
    val pxPerMm get() = dpi / 25.4f
    val widthMm get() = if (landscape) size.hMm else size.wMm
    val heightMm get() = if (landscape) size.wMm else size.hMm
    val widthPx get() = (widthMm * pxPerMm).roundToInt()
    val heightPx get() = (heightMm * pxPerMm).roundToInt()

    /**
     * Gambar pola kertas atau template di atas transparan. Null bila polos.
     * [month] dipakai template kalender.
     */
    fun renderPattern(month: YearMonth = YearMonth.now()): Bitmap? {
        if (pattern == PaperPattern.BLANK) return null
        val w = widthPx; val h = heightPx; val mm = pxPerMm
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        if (pattern.template) {
            PaperTemplates.draw(c, this, w.toFloat(), h.toFloat(), month)
            return bmp
        }
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = this@PaperSpec.color.line; strokeWidth = (0.25f * mm).coerceAtLeast(1f) }
        when (pattern) {
            PaperPattern.LINED -> {
                val gap = 8f * mm
                var y = 22f * mm
                while (y < h - 10f * mm) { c.drawLine(0f, y, w.toFloat(), y, p); y += gap }
                // Garis margin kiri.
                val margin = Paint(p).apply { color = 0xFFE89A9A.toInt() }
                c.drawLine(25f * mm, 0f, 25f * mm, h.toFloat(), margin)
            }
            PaperPattern.DOT -> {
                val gap = 5f * mm
                p.strokeWidth = 0f
                var y = gap
                while (y < h) { var x = gap; while (x < w) { c.drawCircle(x, y, 0.35f * mm, p); x += gap }; y += gap }
            }
            PaperPattern.GRID -> {
                val gap = 5f * mm
                p.strokeWidth = (0.18f * mm).coerceAtLeast(1f)
                var x = gap; while (x < w) { c.drawLine(x, 0f, x, h.toFloat(), p); x += gap }
                var y = gap; while (y < h) { c.drawLine(0f, y, w.toFloat(), y, p); y += gap }
            }
            else -> Unit
        }
        return bmp
    }

    fun toJson(): JSONObject = JSONObject().put("size", size.name).put("landscape", landscape)
        .put("pattern", pattern.name).put("color", color.name).put("dpi", dpi)

    companion object {
        fun fromJson(o: JSONObject?) = PaperSpec(
            size = runCatching { PaperSize.valueOf(o!!.getString("size")) }.getOrDefault(PaperSize.A4),
            landscape = o?.optBoolean("landscape") ?: false,
            pattern = runCatching { PaperPattern.valueOf(o!!.getString("pattern")) }.getOrDefault(PaperPattern.LINED),
            color = runCatching { PaperColor.valueOf(o!!.getString("color")) }.getOrDefault(PaperColor.WHITE),
            dpi = o?.optInt("dpi", 200) ?: 200,
        )
    }
}

// ================================================================ buku catatan (NT-02)

data class Recording(val id: String, val label: String, val startedAt: Long, val durationMs: Long)

/** Satu goresan yang ditulis saat rekaman berjalan (NT-09): untuk memutar rekaman dari tulisan. */
data class AudioMark(val recordingId: String, val timeMs: Long, val pageId: String, val l: Float, val t: Float, val r: Float, val b: Float) {
    fun contains(x: Float, y: Float, pad: Float) = x >= l - pad && x <= r + pad && y >= t - pad && y <= b + pad
}

data class Notebook(
    val id: String,
    val name: String,
    val paper: PaperSpec,
    val pages: List<String>,
    val createdAt: Long,
    val updatedAt: Long,
    val recordings: List<Recording> = emptyList(),
    /** Rak buku milik pengguna ini; ikut sinkron ke perangkatnya yang lain lewat cloud. Kosong = tanpa folder. */
    val folder: String = "",
    val tags: List<String> = emptyList(),
    val favorite: Boolean = false,
    /** Daftar isi: halaman yang ditandai beserta judulnya. Di buku bersama, dipakai semua anggota. */
    val outline: List<OutlineEntry> = emptyList(),
    /** Tautan antarhalaman (ikut daftar isi saat sinkron). */
    val links: List<PageLink> = emptyList(),
    /** Waktu rak / daftar isi terakhir diubah (ms), untuk memilih versi terbaru saat sinkron. 0 = belum pernah. */
    val shelfUpdatedAt: Long = 0,
    val outlineUpdatedAt: Long = 0,
    /** Dikunci dengan kunci layar perangkat. Hanya di perangkat ini (tidak ikut sinkron). */
    val locked: Boolean = false,
    /** Jadwal kuliah untuk pengingat. Hanya di perangkat ini. */
    val schedule: List<ClassSlot> = emptyList(),
    /** Tanggal ujian untuk hitung mundur dan pengingat (ikut sinkron, lihat StudySync). */
    val exams: List<Exam> = emptyList(),
    /** Template kertas buatan sendiri untuk halaman baru ([PageTemplate.id]); kosong = pola kertas buku. */
    val template: String = "",
)

/** Disimpan di dalam folder karya (artworks/nb_<id>/) supaya ikut cadangan. */
class NotebookStore(private val store: ArtworkStore) {
    private fun dir(id: String) = File(store.root, id)
    private fun file(id: String) = File(dir(id), FILE)

    /** Selotip penutup buku ini (ikut sinkron ke perangkat lain di akun yang sama). */
    fun tapesFile(id: String) = File(dir(id), "tapes.json")

    /** Kartu hafalan buku ini beserta jadwal ulangnya (ikut sinkron, lihat StudySync). */
    fun cardsFile(id: String) = File(dir(id), "cards.json")

    fun list(): List<Notebook> = store.root.listFiles().orEmpty()
        .filter { File(it, FILE).exists() }
        .mapNotNull { runCatching { load(it.name) }.getOrNull() }
        .sortedByDescending { it.updatedAt }

    fun load(id: String): Notebook {
        val o = JSONObject(file(id).readText())
        val pages = o.getJSONArray("pages").let { a -> (0 until a.length()).map { a.getString(it) } }.filter { store.exists(it) }
        val recs = o.optJSONArray("recordings")?.let { a ->
            (0 until a.length()).map { i ->
                val r = a.getJSONObject(i)
                Recording(r.getString("id"), r.optString("label", tr("Rekaman")), r.optLong("startedAt"), r.optLong("durationMs"))
            }
        } ?: emptyList()
        val tags = o.optJSONArray("tags")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
        val outline = o.optJSONArray("outline")?.let { a ->
            (0 until a.length()).mapNotNull { i ->
                val e = a.optJSONObject(i) ?: return@mapNotNull null
                OutlineEntry(e.optString("page"), e.optString("title"), e.optInt("level", 0))
            }
        }.orEmpty().filter { it.pageId in pages }
        val links = o.optJSONArray("links")?.let { a ->
            (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { linkFromJson(it) } }
        }.orEmpty().filter { it.pageId in pages && it.target in pages }
        return Notebook(id, o.optString("name", tr("Catatan")), PaperSpec.fromJson(o.optJSONObject("paper")), pages,
            o.optLong("createdAt"), o.optLong("updatedAt"), recs,
            folder = o.optString("folder", ""), tags = tags, favorite = o.optBoolean("favorite"), outline = outline, links = links,
            shelfUpdatedAt = o.optLong("shelfUpdatedAt"), outlineUpdatedAt = o.optLong("outlineUpdatedAt"),
            locked = o.optBoolean("locked"), schedule = ClassSchedule.fromJson(o.optJSONArray("schedule")),
            exams = Exams.fromJson(o.optJSONArray("exams")), template = o.optString("template", ""))
    }

    /**
     * [touch] = false untuk perubahan rak (favorit, folder, tag) agar urutan "terbaru" tidak berubah.
     * Tanggal ujian hanya berubah lewat [updateLocal]: salinan [nb] yang sudah lama (editor) tidak menimpanya.
     */
    fun save(nb: Notebook, touch: Boolean = true) = write(nb, touch, keepExams = true)

    @Synchronized
    private fun write(nb: Notebook, touch: Boolean, keepExams: Boolean) {
        val exams = if (!keepExams || !file(nb.id).exists()) nb.exams
            else runCatching { Exams.fromJson(JSONObject(file(nb.id).readText()).optJSONArray("exams")) }.getOrDefault(nb.exams)
        val o = JSONObject().put("name", nb.name).put("paper", nb.paper.toJson())
            .put("pages", JSONArray(nb.pages)).put("createdAt", nb.createdAt)
            .put("updatedAt", if (touch) System.currentTimeMillis() else nb.updatedAt)
            .put("recordings", JSONArray().apply {
                nb.recordings.forEach { put(JSONObject().put("id", it.id).put("label", it.label).put("startedAt", it.startedAt).put("durationMs", it.durationMs)) }
            })
            .put("folder", nb.folder).put("tags", JSONArray(nb.tags)).put("favorite", nb.favorite)
            .put("shelfUpdatedAt", nb.shelfUpdatedAt).put("outlineUpdatedAt", nb.outlineUpdatedAt)
            .put("locked", nb.locked).put("schedule", ClassSchedule.toJson(nb.schedule))
            .put("exams", Exams.toJson(exams)).put("template", nb.template)
            .put("outline", JSONArray().apply {
                nb.outline.filter { it.pageId in nb.pages }.forEach { put(JSONObject().put("page", it.pageId).put("title", it.title).put("level", it.level)) }
            })
            .put("links", JSONArray().apply {
                nb.links.filter { it.pageId in nb.pages && it.target in nb.pages }.forEach { put(linkJson(it, it.pageId, it.target)) }
            })
        dir(nb.id).mkdirs()
        val tmp = File(dir(nb.id), "$FILE.tmp")
        tmp.writeText(o.toString())
        val target = file(nb.id)
        if (!tmp.renameTo(target)) { target.delete(); tmp.renameTo(target) }
    }

    /** Buku tanpa halaman dan belum disimpan; pemanggil mengisi halamannya lalu memanggil [save]. */
    fun createEmpty(name: String, paper: PaperSpec): Notebook {
        val id = "nb_" + UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        dir(id).mkdirs()
        return Notebook(id, name, paper, emptyList(), now, now)
    }

    /** [template] = id template buatan sendiri untuk halaman pertama dan halaman berikutnya (kosong = pola kertas). */
    fun create(name: String, paper: PaperSpec, template: String = ""): Notebook {
        val nb = createEmpty(name, paper).copy(template = template)
        val first = templatePage(nb, template, 1) ?: newPage(nb, paper, 1)
        return nb.copy(pages = listOf(first)).also(::save)
    }

    /** Halaman baru memakai template buatan sendiri; null kalau templatenya tidak ada lagi. */
    private fun templatePage(nb: Notebook, template: String, number: Int): String? {
        if (template.isEmpty()) return null
        val bmp = PageTemplates(store).render(template, nb.paper) ?: return null
        return try { PdfImport.pageFromBitmap(store, nb, bmp, number, nb.paper.color) } finally { bmp.recycle() }
    }

    /** Halaman = karya dengan layer Kertas (terkunci), Stabilo, dan Tinta. */
    fun newPage(nb: Notebook, paper: PaperSpec, number: Int): String {
        val w = paper.widthPx; val h = paper.heightPx
        val layers = ArrayList<ImportedLayer>()
        paper.renderPattern(calendarMonth(nb, paper, number))?.let { bmp ->
            layers.add(ImportedLayer(PAPER_LAYER, bitmapBytes(bmp), locked = true))
            bmp.recycle()
        }
        layers.addAll(writingLayers(w, h, blackPaper = paper.color == PaperColor.BLACK))
        val pageId = store.createFromLayers(tr("%1\$s – hal. %2\$s", nb.name, number), w, h, layers, background = paper.color.argb)
        File(store.dir(pageId), ArtworkStore.PAGE_MARK).writeText(nb.id)
        return pageId
    }

    /** Tanpa [paper] dan [template], halaman baru mengikuti bukunya (template buku, lalu pola kertasnya). */
    fun addPage(nb: Notebook, afterIndex: Int, paper: PaperSpec? = null, template: String? = null): Notebook {
        val number = nb.pages.size + 1
        val tpl = template ?: if (paper == null) nb.template else ""
        val pageId = templatePage(nb, tpl, number) ?: newPage(nb, paper ?: nb.paper, number)
        val pages = nb.pages.toMutableList().apply { add((afterIndex + 1).coerceIn(0, size), pageId) }
        return nb.copy(pages = pages).also(::save)
    }

    fun duplicatePage(nb: Notebook, index: Int): Notebook {
        val copy = store.duplicate(nb.pages[index])
        val pages = nb.pages.toMutableList().apply { add(index + 1, copy) }
        return nb.copy(pages = pages).also(::save)
    }

    fun deletePage(nb: Notebook, index: Int): Notebook = deletePages(nb, listOf(nb.pages[index]))

    /** Buang halaman [ids] ke Sampah. Buku tidak pernah dibiarkan tanpa halaman. */
    fun deletePages(nb: Notebook, ids: List<String>): Notebook {
        val gone = nb.pages.filter { it in ids.toSet() }
        if (gone.isEmpty() || gone.size >= nb.pages.size) return nb
        val trash = Trash(store)
        gone.forEach { trash.putPage(nb, it) }
        return nb.copy(pages = nb.pages.filter { it !in gone }).also(::save)
    }

    fun movePage(nb: Notebook, index: Int, delta: Int): Notebook {
        val to = index + delta
        if (to !in nb.pages.indices) return nb
        val pages = nb.pages.toMutableList().apply { add(to, removeAt(index)) }
        return nb.copy(pages = pages).also(::save)
    }

    fun rename(nb: Notebook, name: String) = nb.copy(name = name).also(::save)

    /** Ubah data pribadi yang bukan isi buku (kunci, jadwal kuliah, tanggal ujian): waktu "terakhir diubah" tetap. */
    @Synchronized
    fun updateLocal(nb: Notebook, change: (Notebook) -> Notebook): Notebook {
        val fresh = runCatching { load(nb.id) }.getOrDefault(nb)
        return change(fresh).also { write(it, touch = false, keepExams = false) }
    }

    /** Ubah data rak (favorit, folder, tag) tanpa mengubah waktu "terakhir diubah". */
    fun updateShelf(nb: Notebook, change: (Notebook) -> Notebook): Notebook {
        val fresh = runCatching { load(nb.id) }.getOrDefault(nb)
        return change(fresh).copy(shelfUpdatedAt = System.currentTimeMillis()).also { save(it, touch = false) }
    }

    /**
     * Bulan untuk halaman kalender: buku kalender = satu bulan per halaman mulai bulan buku dibuat;
     * halaman kalender yang disisipkan di buku lain memakai bulan sekarang.
     */
    private fun calendarMonth(nb: Notebook, paper: PaperSpec, number: Int): YearMonth {
        if (paper.pattern != PaperPattern.CALENDAR || nb.paper.pattern != PaperPattern.CALENDAR) return YearMonth.now()
        val start = YearMonth.from(Instant.ofEpochMilli(nb.createdAt.takeIf { it > 0 } ?: System.currentTimeMillis()).atZone(ZoneId.systemDefault()))
        val calendarPages = nb.pages.size.coerceAtLeast(number - 1)
        return start.plusMonths(calendarPages.toLong().coerceAtLeast(0))
    }

    /** Hapus permanen buku yang gagal dibuat. */
    fun discard(nb: Notebook) {
        nb.pages.forEach { store.delete(it) }
        dir(nb.id).deleteRecursively()
    }

    /** Buang buku ke Sampah. [remoteDeleted] = juga sudah dihapus di server. */
    fun delete(nb: Notebook, remoteDeleted: Boolean = false) { Trash(store).putBook(nb, remoteDeleted) }

    /** Tanda waktu rekaman di halaman [old] kini milik halaman [new] (halaman dipulihkan dengan id baru). */
    fun remapMarks(nbId: String, old: String, new: String) {
        File(dir(nbId), "audio").listFiles().orEmpty().filter { it.name.endsWith(".marks") }.forEach { f ->
            val text = f.readText()
            if (",$old," in text) f.writeText(text.replace(",$old,", ",$new,"))
        }
    }

    fun thumbnail(nb: Notebook): Bitmap? = nb.pages.firstOrNull()?.let { File(store.dir(it), "thumb.png") }
        ?.takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }

    // ------------------------------------------------------------ rekaman (NT-09)

    fun audioFile(nb: Notebook, recId: String) = File(dir(nb.id), "audio/$recId.aac").apply { parentFile?.mkdirs() }
    /** Waktu bagian penting di rekaman (lihat [Moments]). */
    fun momentsFile(nbId: String, recId: String) = File(dir(nbId), "audio/$recId.moments.json")
    private fun marksFile(nbId: String, recId: String) = File(dir(nbId), "audio/$recId.marks")

    fun appendMark(nbId: String, m: AudioMark) {
        val f = marksFile(nbId, m.recordingId)
        f.parentFile?.mkdirs()
        f.appendText("${m.timeMs},${m.pageId},${m.l},${m.t},${m.r},${m.b}\n")
    }

    /** Ganti seluruh tanda rekaman (rekaman kolaborator yang diunduh dari cloud). */
    fun writeMarks(nbId: String, recId: String, marks: List<AudioMark>) {
        val f = marksFile(nbId, recId)
        f.parentFile?.mkdirs()
        f.writeText(marks.joinToString("") { m -> "${m.timeMs},${m.pageId},${m.l},${m.t},${m.r},${m.b}\n" })
    }

    fun marks(nb: Notebook): List<AudioMark> = nb.recordings.flatMap { rec ->
        val f = marksFile(nb.id, rec.id)
        if (!f.exists()) emptyList() else f.readLines().mapNotNull { line ->
            val p = line.split(',')
            if (p.size != 6) null else runCatching {
                AudioMark(rec.id, p[0].toLong(), p[1], p[2].toFloat(), p[3].toFloat(), p[4].toFloat(), p[5].toFloat())
            }.getOrNull()
        }
    }

    fun deleteRecording(nb: Notebook, recId: String): Notebook {
        audioFile(nb, recId).delete(); marksFile(nb.id, recId).delete(); Transcript.file(this, nb, recId).delete()
        momentsFile(nb.id, recId).delete()
        return nb.copy(recordings = nb.recordings.filter { it.id != recId }).also(::save)
    }

    companion object {
        const val FILE = "notebook.json"
        /**
         * Layer Stabilo (di bawah, warna lembut) + Tinta halaman baru. Dengan tinta vektor keduanya menyimpan goresan
         * sebagai data: penghapus menghapus goresan utuh, warnanya bisa diganti, dan tetap tajam saat di-zoom.
         */
        fun writingLayers(w: Int, h: Int, blackPaper: Boolean, vector: Boolean = defaultVectorInk): List<ImportedLayer> {
            val empty = ByteArray(w * h * 4)
            val type = if (vector) com.drawpaint.app.engine.LayerType.VECTOR else com.drawpaint.app.engine.LayerType.RASTER
            return listOf(
                ImportedLayer(HIGHLIGHT_LAYER, empty, opacity = 0.85f, blend = if (blackPaper) BlendMode.SCREEN else BlendMode.MULTIPLY, type = type),
                ImportedLayer(INK_LAYER, empty, type = type),
            )
        }

        const val PAPER_LAYER = "Kertas"
        const val HIGHLIGHT_LAYER = "Stabilo"
        const val INK_LAYER = "Tinta"
        /** Halaman baru memakai tinta vektor (dari Pengaturan; disalin dari AppSettings saat aplikasi mulai dan saat diubah). */
        @Volatile var defaultVectorInk = true

        /** Bitmap ARGB_8888 -> RGBA premultiplied, baris atas dulu. */
        fun bitmapBytes(bmp: Bitmap): ByteArray {
            val buf = ByteBuffer.allocate(bmp.byteCount)
            bmp.copyPixelsToBuffer(buf)
            return buf.array()
        }
    }
}

// ================================================================ perata layer di CPU (untuk PDF / print)

object Flatten {
    /**
     * Gabungkan layer karya tersimpan menjadi satu bitmap. Blend mode, opacity, grup, dan mask dihitung;
     * clipping mask dan adjustment layer dilewati.
     */
    fun page(store: ArtworkStore, id: String): Bitmap {
        val m = store.meta(id)
        val out = Bitmap.createBitmap(m.width, m.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(m.background)
        val groups = m.groups.associateBy { it.id }
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        for (l in m.layers) {
            if (!l.visible || l.type == LayerType.ADJUST) continue
            val g = l.group?.let(groups::get)
            if (g != null && !g.visible) continue
            val px = store.layerPixels(id, l.id)
            if (l.hasMask && l.maskEnabled) {
                val mask = store.layerPixels(id, l.id, mask = true)
                var i = 0
                while (i < px.size) {
                    val k = (mask[i].toInt() and 0xFF)
                    if (k != 255) for (j in 0..3) px[i + j] = ((px[i + j].toInt() and 0xFF) * k / 255).toByte()
                    i += 4
                }
            }
            val bmp = Bitmap.createBitmap(m.width, m.height, Bitmap.Config.ARGB_8888)
            bmp.copyPixelsFromBuffer(ByteBuffer.wrap(px))
            paint.alpha = (l.opacity * (g?.opacity ?: 1f) * 255).roundToInt().coerceIn(0, 255)
            paint.blendMode = l.blend.android()
            c.drawBitmap(bmp, 0f, 0f, paint)
            bmp.recycle()
        }
        return out
    }

    private fun BlendMode.android(): android.graphics.BlendMode = when (this) {
        BlendMode.MULTIPLY -> android.graphics.BlendMode.MULTIPLY
        BlendMode.SCREEN -> android.graphics.BlendMode.SCREEN
        BlendMode.OVERLAY -> android.graphics.BlendMode.OVERLAY
        BlendMode.DARKEN -> android.graphics.BlendMode.DARKEN
        BlendMode.LIGHTEN -> android.graphics.BlendMode.LIGHTEN
        BlendMode.COLOR_DODGE -> android.graphics.BlendMode.COLOR_DODGE
        BlendMode.COLOR_BURN -> android.graphics.BlendMode.COLOR_BURN
        BlendMode.HARD_LIGHT -> android.graphics.BlendMode.HARD_LIGHT
        BlendMode.SOFT_LIGHT -> android.graphics.BlendMode.SOFT_LIGHT
        BlendMode.DIFFERENCE -> android.graphics.BlendMode.DIFFERENCE
        BlendMode.EXCLUSION -> android.graphics.BlendMode.EXCLUSION
        BlendMode.HUE -> android.graphics.BlendMode.HUE
        BlendMode.SATURATION -> android.graphics.BlendMode.SATURATION
        BlendMode.COLOR -> android.graphics.BlendMode.COLOR
        BlendMode.LUMINOSITY -> android.graphics.BlendMode.LUMINOSITY
        BlendMode.ADD -> android.graphics.BlendMode.PLUS
        else -> android.graphics.BlendMode.SRC_OVER
    }
}

// ================================================================ PDF (NT-07)

object PdfExport {
    /**
     * Tulis halaman sebagai PDF. [dpi] menentukan ukuran halaman fisik:
     * halaman catatan 200 dpi -> ukuran kertas sebenarnya (A4 = 595 x 842 pt).
     */
    fun write(store: ArtworkStore, pages: List<String>, dpi: Int, out: OutputStream, progress: (Float) -> Unit = {}) {
        val doc = PdfDocument()
        try {
            val paint = Paint(Paint.FILTER_BITMAP_FLAG)
            pages.forEachIndexed { i, id ->
                val bmp = Flatten.page(store, id)
                val wPt = (bmp.width * 72f / dpi).roundToInt().coerceAtLeast(1)
                val hPt = (bmp.height * 72f / dpi).roundToInt().coerceAtLeast(1)
                val page = doc.startPage(PdfDocument.PageInfo.Builder(wPt, hPt, i + 1).create())
                page.canvas.scale(wPt / bmp.width.toFloat(), hPt / bmp.height.toFloat())
                page.canvas.drawBitmap(bmp, 0f, 0f, paint)
                // Lapisan teks tak terlihat: teks asli PDF yang diimpor + tulisan tangan yang sudah dikenali.
                val dir = store.dir(id)
                val text = PdfText.load(dir) + HandwritingIndex.fresh(store, id)?.lines.orEmpty()
                runCatching { PdfText.drawInvisible(page.canvas, text) }.onFailure { /* gambar halaman tetap tertulis */ }
                doc.finishPage(page)
                bmp.recycle()
                progress((i + 1f) / pages.size)
            }
            doc.writeTo(out)
        } finally {
            doc.close()
        }
    }
}
