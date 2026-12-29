package com.drawpaint.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.drawpaint.app.engine.BlendMode
import com.drawpaint.app.engine.DocMeta
import com.drawpaint.app.engine.InkId
import com.drawpaint.app.engine.InkOutline
import com.drawpaint.app.engine.LayerMeta
import com.drawpaint.app.engine.LayerType
import com.drawpaint.app.engine.ObjectArt
import com.drawpaint.app.engine.TextArt
import com.drawpaint.app.engine.VectorStroke
import com.drawpaint.app.engine.shrunkBy
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.multipdf.LayerUtility
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionURI
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDBorderStyleDictionary
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import com.tom_roush.pdfbox.util.Matrix as PdfMatrix
import java.io.File
import java.io.OutputStream
import java.nio.ByteBuffer
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import android.graphics.Color

/** Tinta sebagai garis, bukan gambar. */
object PdfInk {
    /** Gambar [strokes] sebagai bidang bertepi tajam. Semua harus lolos [InkOutline.solid]. */
    fun draw(c: Canvas, strokes: List<VectorStroke>) {
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        for (s in strokes) {
            val o = InkOutline.of(s) ?: continue
            val p = o.path; val n = o.count
            val paint = if (o.even && n > 1) line else fill
            paint.color = s.brush.color
            paint.alpha = ((s.brush.color ushr 24) * s.brush.opacity.coerceIn(0f, 1f)).roundToInt()
            paint.blendMode = if (s.erase) android.graphics.BlendMode.CLEAR else android.graphics.BlendMode.SRC_OVER
            c.save()
            c.rotate(o.angle); c.scale(1f, o.aspect)
            val path = Path()
            if (o.even && n > 1) {
                line.strokeWidth = p[2] * 2f
                path.moveTo(p[0], p[1])
                for (i in 1 until n) path.lineTo(p[i * 3], p[i * 3 + 1])
            } else for (i in 0 until n) {
                if (InkOutline.joint(p, i)) path.addCircle(p[i * 3], p[i * 3 + 1], p[i * 3 + 2], Path.Direction.CW)
                if (i > 0) InkOutline.link(p[i * 3 - 3], p[i * 3 - 2], p[i * 3 - 1], p[i * 3], p[i * 3 + 1], p[i * 3 + 2])?.let { q ->
                    path.moveTo(q[0], q[1]); path.lineTo(q[2], q[3]); path.lineTo(q[4], q[5]); path.lineTo(q[6], q[7]); path.close()
                }
            }
            c.drawPath(path, paint)
            c.restore()
        }
    }
}

/**
 * Halaman buku sebagai PDF (NT-07). Tulisan, bentuk, dan teks ketikan keluar sebagai garis dan huruf; hanya kuas bertekstur
 * dan foto yang jadi gambar. Halaman dari PDF yang diimpor memakai halaman aslinya, jadi tulisannya tetap tajam dan bisa dipilih.
 */
object PdfExport {
    /**
     * [book] melengkapi daftar isi dan tautan antarhalaman. [paper] false = tanpa gambar kertas (garis, kotak-kotak, warna).
     * [area] = hanya bagian ini (kiri, atas, kanan, bawah; piksel halaman) yang keluar.
     */
    class Options(val book: Notebook? = null, val paper: Boolean = true, val writing: Boolean = true, val size: PrintSize = PrintSize.ORIGINAL, val area: FloatArray? = null,
        /** Goresan dan benda papan tulis yang tidak ikut. */
        internal val hidden: Set<InkId> = emptySet()) {
        /** Bagian halaman yang keluar: [area], yang terisi di papan tulis, atau seluruhnya. */
        internal fun frame(store: ArtworkStore, id: String, m: DocMeta): Rect =
            (if (!OpenBoard.has(m)) null else if (area == null) OpenBoard.frame(store, id, m) else open(area)) ?: frame(area, m.width, m.height).let { Rect(it[0], it[1], it[2], it[3]) }
    }

    /** [area] papan tulis dibulatkan keluar; null = terlalu kecil. */
    private fun open(area: FloatArray) = Rect(floor(area[0]).toInt(), floor(area[1]).toInt(), ceil(area[2]).toInt(), ceil(area[3]).toInt()).takeIf { it.width() > 0 && it.height() > 0 }

    private fun Rect.whole(m: DocMeta) = left == 0 && top == 0 && right == m.width && bottom == m.height

    /** Bagian [area] yang ada di halaman [w] x [h], dibulatkan keluar; seluruh halaman bila null atau di luar halaman. */
    internal fun frame(area: FloatArray?, w: Int, h: Int): IntArray {
        val whole = intArrayOf(0, 0, w, h)
        if (area == null) return whole
        val l = floor(area[0]).toInt().coerceIn(0, w); val t = floor(area[1]).toInt().coerceIn(0, h)
        val r = ceil(area[2]).toInt().coerceIn(0, w); val b = ceil(area[3]).toInt().coerceIn(0, h)
        return if (r - l < 1 || b - t < 1) whole else intArrayOf(l, t, r, b)
    }

    /** Letak isi halaman di lembar PDF selebar [w] x [h] pt: piksel dokumen x [kx] + [dx]. */
    internal class Place(val w: Int, val h: Int, val kx: Float, val ky: Float, val dx: Float, val dy: Float)

    internal fun place(width: Int, height: Int, dpi: Int, size: PrintSize): Place {
        // Lembar PDF paling panjang 200 inci; papan yang lebih luas dari itu dikecilkan.
        val k = min(72f / dpi, MAX_SHEET / max(width, height))
        if (size == PrintSize.ORIGINAL) {
            val w = (width * k).roundToInt().coerceAtLeast(1); val h = (height * k).roundToInt().coerceAtLeast(1)
            return Place(w, h, w / width.toFloat(), h / height.toFloat(), 0f, 0f)
        }
        val short = size.wMm * 72f / 25.4f; val long = size.hMm * 72f / 25.4f
        val w = (if (width > height) long else short).roundToInt(); val h = (if (width > height) short else long).roundToInt()
        val s = min(w / width.toFloat(), h / height.toFloat())
        return Place(w, h, s, s, (w - width * s) / 2f, (h - height * s) / 2f)
    }

    /**
     * Tulis [pages] ke [out]. [dpi] menentukan ukuran halaman fisik: halaman catatan 200 dpi -> ukuran kertas sebenarnya
     * (A4 = 595 x 842 pt). [progress] 0..1 dipanggil di thread pemanggil dan boleh melempar untuk membatalkan.
     */
    fun write(context: Context, store: ArtworkStore, pages: List<String>, dpi: Int, out: OutputStream, options: Options = Options(), progress: (Float) -> Unit = {}) {
        val sources = HashMap<Int, PdfSource>()
        val places = ArrayList<Triple<Place, DocMeta, Rect>>()
        val tmp = File(context.cacheDir, "pdf_${java.util.UUID.randomUUID()}.pdf")
        try {
            val doc = PdfDocument()
            try {
                pages.forEachIndexed { i, id ->
                    progress(0.9f * i / pages.size)
                    val m = store.meta(id)
                    val f = options.frame(store, id, m)
                    val at = place(f.width(), f.height(), dpi, options.size).let { p -> Place(p.w, p.h, p.kx, p.ky, p.dx - f.left * p.kx, p.dy - f.top * p.ky) }
                    places.add(Triple(at, m, f))
                    val page = doc.startPage(PdfDocument.PageInfo.Builder(at.w, at.h, i + 1).create())
                    page.canvas.translate(at.dx, at.dy)
                    page.canvas.scale(at.kx, at.ky)
                    if (options.size != PrintSize.ORIGINAL || !f.whole(m)) page.canvas.clipRect(f)
                    val source = if (options.paper) untouched(store, id, m) else null
                    if (source != null) sources[i] = source
                    draw(page.canvas, store, id, m, options, f, 1f / OpenBoard.FINE, original = source != null)
                    doc.finishPage(page)
                }
                tmp.outputStream().buffered().use { doc.writeTo(it) }
            } finally {
                doc.close()
            }
            progress(0.92f)
            val index = pages.withIndex().associate { (i, id) -> id to i }
            val outline = options.book?.outline.orEmpty().filter { it.pageId in index }
            val links = options.book?.links.orEmpty().filter { it.pageId in index && it.target in index }
            val web = if (!options.writing) emptyMap() else pages.withIndex().associate { (i, id) -> i to addresses(store, id, places[i].second, places[i].third, options) }.filterValues { it.isNotEmpty() }
            if (sources.isEmpty() && outline.isEmpty() && links.isEmpty() && web.isEmpty()) tmp.inputStream().use { it.copyTo(out) }
            else finish(context, store, tmp, sources, outline, links, web, index, places, options, out)
            progress(1f)
        } finally {
            tmp.delete()
        }
    }

    /** Gambar mandiri (sketsa) di lembar PDF yang pas dengan ukurannya, atau di tengah kertas pilihan. */
    fun picture(bmp: Bitmap, dpi: Int, size: PrintSize, out: OutputStream) {
        val doc = PdfDocument()
        try {
            val at = place(bmp.width, bmp.height, dpi, size)
            val page = doc.startPage(PdfDocument.PageInfo.Builder(at.w, at.h, 1).create())
            page.canvas.translate(at.dx, at.dy)
            page.canvas.scale(at.kx, at.ky)
            page.canvas.drawBitmap(bmp, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
            doc.finishPage(page)
            doc.writeTo(out)
        } finally {
            doc.close()
        }
    }

    /** Halaman [id] sebagai gambar, [scale] kali ukuran aslinya. Tanpa kertas, latarnya tembus pandang. */
    fun image(store: ArtworkStore, id: String, scale: Float, options: Options): Bitmap {
        val m = store.meta(id)
        val f = options.frame(store, id, m)
        val most = sqrt(MAX_IMAGE / (f.width().toFloat() * f.height()))
        val whole = min(most, if (OpenBoard.has(m)) (scale * 2f).coerceIn(1f, OpenBoard.FINE) else 1f)
        if (scale < whole) {
            // Digambar seukuran aslinya dulu, lalu dikecilkan bertahap: kalau langsung kecil, garis tipisnya hilang sebagian.
            val full = render(store, id, m, f, whole, options)
            return full.shrunkBy(scale / whole).also { if (it !== full) full.recycle() }
        }
        return render(store, id, m, f, min(scale, most), options)
    }

    /** Perbesaran yang membuat gambar halaman [m] setajam halaman biasa. */
    internal fun natural(m: DocMeta) = if (OpenBoard.has(m)) OpenBoard.FINE else 1f

    private fun render(store: ArtworkStore, id: String, m: DocMeta, f: Rect, k: Float, options: Options): Bitmap {
        val out = Bitmap.createBitmap((f.width() * k).roundToInt().coerceAtLeast(1), (f.height() * k).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        // Kertas dari PDF digambar ulang dari dokumen aslinya, jadi hurufnya ikut tajam saat diperbesar.
        val original = k > 1.01f && options.paper && untouched(store, id, m)?.let { s -> runCatching { sheet(store, s, out, f) }.isSuccess } == true
        c.scale(out.width / f.width().toFloat(), out.height / f.height().toFloat())
        c.translate(-f.left.toFloat(), -f.top.toFloat())
        draw(c, store, id, m, options, f, 1f / k, original, search = false)
        return out
    }

    /** Bagian [f] halaman dokumen asli, memenuhi [into]. */
    private fun sheet(store: ArtworkStore, s: PdfSource, into: Bitmap, f: Rect) {
        ParcelFileDescriptor.open(PdfSource.file(store, s.key)!!, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { r -> r.openPage(s.index).use { p ->
                into.eraseColor(Color.WHITE)
                val kx = into.width / f.width().toFloat(); val ky = into.height / f.height().toFloat()
                val at = Matrix().apply { setScale(s.width.toFloat() / p.width, s.height.toFloat() / p.height); s.turned.after(this); postTranslate(-f.left.toFloat(), -f.top.toFloat()); postScale(kx, ky) }
                p.render(into, null, at, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
            } }
        }
    }

    /** Halaman PDF asli yang masih boleh dipakai: ukurannya sama dan layer kertasnya tidak pernah disunting atau disembunyikan. */
    private fun untouched(store: ArtworkStore, id: String, m: DocMeta): PdfSource? {
        val s = PdfSource.of(store.dir(id)) ?: return null
        val paper = m.layers.firstOrNull { it.name == NotebookStore.PAPER_LAYER } ?: return null
        if (!s.fits(m) || !paper.visible || paper.opacity < 1f || paper.hasMask || m.layers.first() !== paper) return null
        if (PdfSource.file(store, s.key)?.exists() != true) return null
        return s.takeIf { PdfSource.print(store, id, paper.id) == it.paper }
    }

    /** Layer yang ikut keluar, dari yang terbawah, dengan kepekatannya. [original] = kertasnya sudah diganti halaman dokumen aslinya. */
    internal fun shown(m: DocMeta, o: Options, original: Boolean): List<Pair<LayerMeta, Float>> {
        val groups = m.groups.associateBy { it.id }
        return m.layers.mapNotNull { l ->
            if (!l.visible || l.type == LayerType.ADJUST) return@mapNotNull null
            val sheet = l.name == NotebookStore.PAPER_LAYER
            if (sheet && (original || !o.paper) || !sheet && !o.writing) return@mapNotNull null
            val g = l.group?.let(groups::get)
            if (g != null && !g.visible) null else l to l.opacity * (g?.opacity ?: 1f)
        }
    }

    /** [f] = bagian yang keluar, [px] = satu piksel hasilnya dalam piksel halaman. */
    private fun draw(c: Canvas, store: ArtworkStore, id: String, m: DocMeta, o: Options, f: Rect, px: Float, original: Boolean, search: Boolean = true) {
        val board = OpenBoard.has(m)
        if (!original && o.paper) c.drawColor(m.background)
        for ((l, opacity) in shown(m, o, original)) {
            if (board && l.name == NotebookStore.PAPER_LAYER && PagePaper.of(store, id, o.book?.paper ?: PaperSpec(PaperSize.OPEN, dpi = PaperSize.OPEN_DPI))?.use { it.paint(c, px, f) } == true) continue
            layer(c, store, id, m, l, opacity, screenless = !o.paper, board, o.hidden)
        }
        if (!search) return
        // Teks tak terlihat supaya hasilnya bisa dicari: tulisan tangan yang sudah dikenali, dan teks PDF yang tampil sebagai gambar.
        val hidden = (if (original || !o.paper) emptyList() else PdfText.load(store.dir(id))) + if (o.writing) HandwritingIndex.fresh(store, id)?.lines.orEmpty() else emptyList()
        runCatching { PdfText.drawInvisible(c, hidden) }.onFailure { /* halamannya tetap tertulis */ }
    }

    private fun layer(c: Canvas, store: ArtworkStore, id: String, m: DocMeta, l: LayerMeta, opacity: Float, screenless: Boolean, board: Boolean, hidden: Set<InkId>) {
        val alpha = (opacity * 255).roundToInt().coerceIn(0, 255)
        // Stabilo di kertas gelap memakai SCREEN; tanpa kertasnya warna itu jadi pucat.
        val blend = if (screenless && l.blend == BlendMode.SCREEN) BlendMode.NORMAL else l.blend
        val plain = alpha == 255 && blend == BlendMode.NORMAL
        val strokes = if (l.hasMask && l.maskEnabled || !l.type.listed) null else store.vectors(id, l.id).let { all -> if (hidden.isEmpty()) all else all.filter { it.inkId !in hidden } }
        if (strokes != null && strokes.isEmpty()) return
        if (board && strokes != null && l.type != LayerType.OBJECT && strokes.all { it.obj == null }) {
            val apart = !plain || strokes.any { it.erase }
            if (apart) c.saveLayer(null, Paint().apply { this.alpha = alpha; blendMode = Flatten.run { blend.android() } })
            c.save()
            c.scale(1f / OpenBoard.FINE, 1f / OpenBoard.FINE)
            PdfInk.draw(c, strokes.map { OpenBoard.fine(it) })
            c.restore()
            if (apart) c.restore()
            return
        }
        if (strokes != null && (l.type == LayerType.OBJECT || strokes.all { !it.erase && it.obj == null && InkOutline.solid(it.brush) })) {
            if (!plain) c.saveLayer(if (board) null else RectF(0f, 0f, m.width.toFloat(), m.height.toFloat()), Paint().apply { this.alpha = alpha; blendMode = Flatten.run { blend.android() } })
            if (l.type == LayerType.OBJECT) strokes.forEach { ObjectArt.paint(c, it, if (board) PICTURE_SCALE * OpenBoard.FINE else PICTURE_SCALE) } else PdfInk.draw(c, strokes)
            if (!plain) c.restore()
            return
        }
        // Rekaman kanvas PDF memegang salinannya sendiri begitu halaman ditutup; potongannya dibersihkan sistem.
        val (cut, x, y) = cut(Flatten.pixels(store, id, l), m.width, m.height) ?: return
        c.drawBitmap(cut, x.toFloat(), y.toFloat(), Paint(Paint.FILTER_BITMAP_FLAG).apply { this.alpha = alpha; blendMode = Flatten.run { blend.android() } })
    }

    /** Alamat web di teks ketikan halaman [id] yang tampak di bagian [f], dengan kotaknya di halaman. */
    private fun addresses(store: ArtworkStore, id: String, m: DocMeta, f: Rect, o: Options): List<Pair<String, FloatArray>> = shown(m, o, original = false)
        .filter { (l, _) -> l.type == LayerType.OBJECT }
        .flatMap { (l, _) -> store.vectors(id, l.id).filter { it.inkId !in o.hidden }.flatMap(TextArt::links) }
        .filter { (_, r) -> r[2] > f.left && r[0] < f.right && r[3] > f.top && r[1] < f.bottom }

    /** Bagian yang berisi dari piksel layar seukuran halaman, dan letak kiri atasnya; null = kosong. */
    internal fun cut(px: ByteArray, w: Int, h: Int): Triple<Bitmap, Int, Int>? {
        val box = bounds(px, w, h) ?: return null
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { it.copyPixelsFromBuffer(ByteBuffer.wrap(px)) }
        val cut = Bitmap.createBitmap(bmp, box[0], box[1], box[2] - box[0], box[3] - box[1])
        if (cut !== bmp) bmp.recycle()
        return Triple(cut, box[0], box[1])
    }

    /** Kotak piksel yang berisi (kiri, atas, kanan, bawah), atau null bila layernya kosong. */
    internal fun bounds(px: ByteArray, w: Int, h: Int): IntArray? {
        var l = w; var t = h; var r = -1; var b = -1
        for (y in 0 until h) {
            val row = y * w * 4
            var a = 0
            while (a < w && px[row + a * 4 + 3].toInt() == 0) a++
            if (a == w) continue
            var z = w - 1
            while (px[row + z * 4 + 3].toInt() == 0) z--
            if (a < l) l = a
            if (z > r) r = z
            if (t == h) t = y
            b = y
        }
        return if (r < 0) null else intArrayOf(l, t, r + 1, b + 1)
    }

    /** Letakkan halaman PDF asli di bawah tulisan, lalu tambahkan daftar isi dan tautan. */
    private fun finish(
        context: Context, store: ArtworkStore, drawn: File, sources: Map<Int, PdfSource>, outline: List<OutlineEntry>, links: List<PageLink>,
        web: Map<Int, List<Pair<String, FloatArray>>>,
        index: Map<String, Int>, places: List<Triple<Place, DocMeta, Rect>>, options: Options, out: OutputStream,
    ) {
        val open = HashMap<String, PdfFile>()
        try {
            PdfFile.open(context, drawn).use { file ->
                val doc = file.doc
                val util = LayerUtility(doc)
                for ((i, s) in sources) {
                    val src = open.getOrPut(s.key) { PdfFile.open(context, PdfSource.file(store, s.key)!!) }.doc
                    val page = doc.getPage(i)
                    val (at, m, f) = places[i]
                    // Bidang isi di lembarnya, dalam pt dari kiri bawah.
                    val box = PDRectangle(at.dx, page.mediaBox.height - at.dy - m.height * at.ky, m.width * at.kx, m.height * at.ky)
                    val from = src.getPage(s.index); val crop = from.cropBox
                    val turn = Math.floorMod(from.rotation + s.turn, 360)
                    val up = upright(crop.lowerLeftX, crop.lowerLeftY, crop.width, crop.height, turn)
                    val lying = turn % 180 != 0
                    val w = if (lying) crop.height else crop.width; val h = if (lying) crop.width else crop.height
                    // Matriks dari PDFBox keliru untuk halaman yang disimpan berputar atau dipotong.
                    val form = util.importPageAsForm(src, s.index).apply { cosObject.setItem(COSName.MATRIX, PdfMatrix(up[0], up[1], up[2], up[3], up[4], up[5]).toCOSArray()) }
                    PDPageContentStream(doc, page, PDPageContentStream.AppendMode.PREPEND, true, true).use { cs ->
                        cs.saveGraphicsState()
                        if (!f.whole(m)) {
                            cs.addRect(at.dx + f.left * at.kx, page.mediaBox.height - at.dy - f.bottom * at.ky, f.width() * at.kx, f.height() * at.ky)
                            cs.clip()
                        }
                        cs.transform(PdfMatrix(box.width / w, 0f, 0f, box.height / h, box.lowerLeftX, box.lowerLeftY))
                        cs.drawForm(form)
                        cs.restoreGraphicsState()
                    }
                    // Tautan web di dokumennya tetap bisa diketuk.
                    quietly {
                        for (a in from.annotations) {
                            val uri = ((a as? PDAnnotationLink)?.action as? PDActionURI)?.uri ?: continue
                            val r = a.rectangle ?: continue
                            val (l, b, u, t) = moved(up, r.lowerLeftX, r.lowerLeftY, r.upperRightX, r.upperRightY)
                            page.annotations = page.annotations + link(PDRectangle(box.lowerLeftX + l * box.width / w, box.lowerLeftY + b * box.height / h, (u - l) * box.width / w, (t - b) * box.height / h))
                                .apply { action = PDActionURI().apply { this.uri = uri } }
                        }
                    }
                }
                for (l in links) {
                    val at = places[index.getValue(l.pageId)].first
                    val page = doc.getPage(index.getValue(l.pageId))
                    page.annotations = page.annotations + link(PDRectangle(at.dx + l.l * at.kx, page.mediaBox.height - at.dy - l.b * at.ky, (l.r - l.l) * at.kx, (l.b - l.t) * at.ky))
                        .apply { destination = PDPageFitDestination().apply { this.page = doc.getPage(index.getValue(l.target)) } }
                }
                for ((i, list) in web) {
                    val at = places[i].first
                    val page = doc.getPage(i)
                    page.annotations = page.annotations + list.map { (url, r) ->
                        link(PDRectangle(at.dx + r[0] * at.kx, page.mediaBox.height - at.dy - r[3] * at.ky, (r[2] - r[0]) * at.kx, (r[3] - r[1]) * at.ky)).apply { action = PDActionURI().apply { uri = url } }
                    }
                }
                if (outline.isNotEmpty()) doc.documentCatalog.documentOutline = PDDocumentOutline().also { root ->
                    var chapter: PDOutlineItem? = null
                    for (e in outline.sortedBy { index.getValue(it.pageId) }) {
                        val item = PDOutlineItem().apply { title = e.title; setDestination(doc.getPage(index.getValue(e.pageId))) }
                        val parent = chapter
                        if (e.level > 0 && parent != null) parent.addLast(item) else { root.addLast(item); chapter = item }
                    }
                }
                doc.save(out)
            }
        } finally {
            open.values.forEach { quietly { it.close() } }
        }
    }

    /**
     * Matriks (a, b, c, d, e, f) dari titik halaman PDF mentah ke halaman yang ditampilkan: hanya bidang selebar [w] x [h] mulai
     * dari ([l], [b]), diputar [rotation] derajat searah jarum jam.
     */
    internal fun upright(l: Float, b: Float, w: Float, h: Float, rotation: Int): FloatArray = when (rotation) {
        90 -> floatArrayOf(0f, -1f, 1f, 0f, -b, l + w)
        180 -> floatArrayOf(-1f, 0f, 0f, -1f, l + w, b + h)
        270 -> floatArrayOf(0f, 1f, -1f, 0f, b + h, -l)
        else -> floatArrayOf(1f, 0f, 0f, 1f, -l, -b)
    }

    /** Kotak kiri, bawah, kanan, atas setelah melewati matriks [m]. */
    internal fun moved(m: FloatArray, l: Float, b: Float, r: Float, t: Float): FloatArray {
        val x0 = m[0] * l + m[2] * b + m[4]; val y0 = m[1] * l + m[3] * b + m[5]
        val x1 = m[0] * r + m[2] * t + m[4]; val y1 = m[1] * r + m[3] * t + m[5]
        return floatArrayOf(min(x0, x1), min(y0, y1), max(x0, x1), max(y0, y1))
    }

    private fun link(r: PDRectangle) = PDAnnotationLink().apply { rectangle = r; borderStyle = PDBorderStyleDictionary().apply { width = 0f } }

    /** Foto disimpan lebih rapat daripada halaman supaya tetap tajam saat dicetak. */
    private const val PICTURE_SCALE = 1.5f
    /** Piksel terbanyak satu gambar ekspor (sekitar 160 MB saat disusun). */
    private const val MAX_IMAGE = 40_000_000f
    /** Sisi terpanjang lembar PDF (1/72 inci) yang bisa dibuka semua pembaca. */
    private const val MAX_SHEET = 14_400f
}
