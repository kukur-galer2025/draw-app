package com.drawpaint.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.drawpaint.app.engine.BlendMode
import com.drawpaint.app.engine.DocMeta
import com.drawpaint.app.engine.InkOutline
import com.drawpaint.app.engine.LayerMeta
import com.drawpaint.app.engine.LayerType
import com.drawpaint.app.engine.ObjectArt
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
    /** [book] melengkapi daftar isi dan tautan antarhalaman. [paper] false = tanpa gambar kertas (garis, kotak-kotak, warna). */
    class Options(val book: Notebook? = null, val paper: Boolean = true, val writing: Boolean = true, val size: PrintSize = PrintSize.ORIGINAL)

    /** Letak isi halaman di lembar PDF selebar [w] x [h] pt: piksel dokumen x [kx] + [dx]. */
    internal class Place(val w: Int, val h: Int, val kx: Float, val ky: Float, val dx: Float, val dy: Float)

    internal fun place(width: Int, height: Int, dpi: Int, size: PrintSize): Place {
        val k = 72f / dpi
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
        val places = ArrayList<Pair<Place, DocMeta>>()
        val tmp = File(context.cacheDir, "pdf_${java.util.UUID.randomUUID()}.pdf")
        try {
            val doc = PdfDocument()
            try {
                pages.forEachIndexed { i, id ->
                    progress(0.9f * i / pages.size)
                    val m = store.meta(id)
                    val at = place(m.width, m.height, dpi, options.size)
                    places.add(at to m)
                    val page = doc.startPage(PdfDocument.PageInfo.Builder(at.w, at.h, i + 1).create())
                    page.canvas.translate(at.dx, at.dy)
                    page.canvas.scale(at.kx, at.ky)
                    if (options.size != PrintSize.ORIGINAL) page.canvas.clipRect(0f, 0f, m.width.toFloat(), m.height.toFloat())
                    val source = if (options.paper) untouched(store, id, m) else null
                    if (source != null) sources[i] = source
                    draw(page.canvas, store, id, m, options, original = source != null)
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
            if (sources.isEmpty() && outline.isEmpty() && links.isEmpty()) tmp.inputStream().use { it.copyTo(out) }
            else finish(context, store, tmp, sources, outline, links, index, places, out)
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
        val whole = min(1f, sqrt(MAX_IMAGE / (m.width.toFloat() * m.height)))
        if (scale < whole) {
            // Digambar seukuran aslinya dulu, lalu dikecilkan bertahap: kalau langsung kecil, garis tipisnya hilang sebagian.
            val full = image(store, id, whole, options)
            return full.shrunkBy(scale / whole).also { if (it !== full) full.recycle() }
        }
        val k = min(scale, sqrt(MAX_IMAGE / (m.width.toFloat() * m.height)))
        val out = Bitmap.createBitmap((m.width * k).roundToInt().coerceAtLeast(1), (m.height * k).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        // Kertas dari PDF digambar ulang dari dokumen aslinya, jadi hurufnya ikut tajam saat diperbesar.
        val original = k > 1.01f && options.paper && untouched(store, id, m)?.let { s -> runCatching { sheet(store, s, out) }.isSuccess } == true
        c.scale(out.width / m.width.toFloat(), out.height / m.height.toFloat())
        draw(c, store, id, m, options, original, search = false)
        return out
    }

    private fun sheet(store: ArtworkStore, s: PdfSource, into: Bitmap) {
        ParcelFileDescriptor.open(PdfSource.file(store, s.key)!!, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { r -> r.openPage(s.index).use { p -> into.eraseColor(Color.WHITE); p.render(into, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT) } }
        }
    }

    /** Halaman PDF asli yang masih boleh dipakai: ukurannya sama dan layer kertasnya tidak pernah disunting atau disembunyikan. */
    private fun untouched(store: ArtworkStore, id: String, m: DocMeta): PdfSource? {
        val s = PdfSource.of(store.dir(id)) ?: return null
        val paper = m.layers.firstOrNull { it.name == NotebookStore.PAPER_LAYER } ?: return null
        if (s.width != m.width || s.height != m.height || !paper.visible || paper.opacity < 1f || paper.hasMask || m.layers.first() !== paper) return null
        if (PdfSource.file(store, s.key)?.exists() != true) return null
        return s.takeIf { PdfSource.print(store, id, paper.id) == it.paper }
    }

    private fun draw(c: Canvas, store: ArtworkStore, id: String, m: DocMeta, o: Options, original: Boolean, search: Boolean = true) {
        if (!original && o.paper) c.drawColor(m.background)
        val groups = m.groups.associateBy { it.id }
        for (l in m.layers) {
            if (!l.visible || l.type == LayerType.ADJUST) continue
            val sheet = l.name == NotebookStore.PAPER_LAYER
            if (sheet && (original || !o.paper) || !sheet && !o.writing) continue
            val g = l.group?.let(groups::get)
            if (g != null && !g.visible) continue
            layer(c, store, id, m, l, l.opacity * (g?.opacity ?: 1f), screenless = !o.paper)
        }
        if (!search) return
        // Teks tak terlihat supaya hasilnya bisa dicari: tulisan tangan yang sudah dikenali, dan teks PDF yang tampil sebagai gambar.
        val hidden = (if (original || !o.paper) emptyList() else PdfText.load(store.dir(id))) + if (o.writing) HandwritingIndex.fresh(store, id)?.lines.orEmpty() else emptyList()
        runCatching { PdfText.drawInvisible(c, hidden) }.onFailure { /* halamannya tetap tertulis */ }
    }

    private fun layer(c: Canvas, store: ArtworkStore, id: String, m: DocMeta, l: LayerMeta, opacity: Float, screenless: Boolean) {
        val alpha = (opacity * 255).roundToInt().coerceIn(0, 255)
        // Stabilo di kertas gelap memakai SCREEN; tanpa kertasnya warna itu jadi pucat.
        val blend = if (screenless && l.blend == BlendMode.SCREEN) BlendMode.NORMAL else l.blend
        val plain = alpha == 255 && blend == BlendMode.NORMAL
        val strokes = if (l.hasMask && l.maskEnabled || !l.type.listed) null else store.vectors(id, l.id)
        if (strokes != null && strokes.isEmpty()) return
        if (strokes != null && (l.type == LayerType.OBJECT || strokes.all { !it.erase && it.obj == null && InkOutline.solid(it.brush) })) {
            if (!plain) c.saveLayer(0f, 0f, m.width.toFloat(), m.height.toFloat(), Paint().apply { this.alpha = alpha; blendMode = Flatten.run { blend.android() } })
            if (l.type == LayerType.OBJECT) strokes.forEach { ObjectArt.paint(c, it, PICTURE_SCALE) } else PdfInk.draw(c, strokes)
            if (!plain) c.restore()
            return
        }
        val px = Flatten.pixels(store, id, l)
        val box = bounds(px, m.width, m.height) ?: return
        val bmp = Bitmap.createBitmap(m.width, m.height, Bitmap.Config.ARGB_8888).also { it.copyPixelsFromBuffer(ByteBuffer.wrap(px)) }
        val cut = Bitmap.createBitmap(bmp, box[0], box[1], box[2] - box[0], box[3] - box[1])
        c.drawBitmap(cut, box[0].toFloat(), box[1].toFloat(), Paint(Paint.FILTER_BITMAP_FLAG).apply { this.alpha = alpha; blendMode = Flatten.run { blend.android() } })
        // Rekaman kanvas PDF memegang salinannya sendiri begitu halaman ditutup; [cut] dibersihkan sistem.
        if (cut !== bmp) bmp.recycle()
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
        index: Map<String, Int>, places: List<Pair<Place, DocMeta>>, out: OutputStream,
    ) {
        val open = HashMap<String, PdfFile>()
        try {
            PdfFile.open(context, drawn).use { file ->
                val doc = file.doc
                val util = LayerUtility(doc)
                for ((i, s) in sources) {
                    val src = open.getOrPut(s.key) { PdfFile.open(context, PdfSource.file(store, s.key)!!) }.doc
                    val page = doc.getPage(i)
                    val (at, m) = places[i]
                    // Bidang isi di lembarnya, dalam pt dari kiri bawah.
                    val box = PDRectangle(at.dx, page.mediaBox.height - at.dy - m.height * at.ky, m.width * at.kx, m.height * at.ky)
                    val from = src.getPage(s.index); val crop = from.cropBox
                    val up = upright(crop.lowerLeftX, crop.lowerLeftY, crop.width, crop.height, from.rotation)
                    val lying = from.rotation % 180 != 0
                    val w = if (lying) crop.height else crop.width; val h = if (lying) crop.width else crop.height
                    // Matriks dari PDFBox keliru untuk halaman yang disimpan berputar atau dipotong.
                    val form = util.importPageAsForm(src, s.index).apply { cosObject.setItem(COSName.MATRIX, PdfMatrix(up[0], up[1], up[2], up[3], up[4], up[5]).toCOSArray()) }
                    PDPageContentStream(doc, page, PDPageContentStream.AppendMode.PREPEND, true, true).use { cs ->
                        cs.saveGraphicsState()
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
}
