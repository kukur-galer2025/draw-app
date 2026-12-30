package com.drawpaint.app.data

import android.graphics.Bitmap
import com.drawpaint.app.engine.BoardFrame
import com.drawpaint.app.engine.LayerType
import com.drawpaint.app.engine.ObjectLayer
import com.drawpaint.app.engine.ObjectMath
import com.drawpaint.app.engine.PLAN_EDGE_MM
import com.drawpaint.app.engine.PageObject
import com.drawpaint.app.engine.Pictures
import com.drawpaint.app.engine.PlanSpot
import com.drawpaint.app.engine.RichText
import com.drawpaint.app.engine.ShapeKind
import com.drawpaint.app.engine.ShapeSpec
import com.drawpaint.app.engine.TextArt
import com.drawpaint.app.engine.TextSpec
import com.drawpaint.app.engine.VectorStroke
import com.drawpaint.app.engine.finePx
import com.drawpaint.app.engine.shrunkTo
import com.drawpaint.app.tr
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/** Mengisi halaman yang belum pernah dibuka. Memblokir; jangan dari thread utama. */
object BoardFill {
    fun plan(store: ArtworkStore, id: String, plan: BoardPlan, paper: PaperSpec) {
        val m = store.meta(id); val mm = paper.pxPerMm; val b = plan.bounds
        val w = m.width.toFloat(); val h = m.height.toFloat()
        val at = PlanSpot.onPage((b[2] - b[0]) * mm, (b[3] - b[1]) * mm, null, PLAN_EDGE_MM * mm, w, h) ?: return
        store.fill(id, mapOf(ObjectLayer.BACK.label to plan.things(at[0], if (paper.size.open) h / 2 else at[1], mm * at[2], paper.color.ink, paper.color.argb, px = finePx(mm), seed = ::seed)))
        Flatten.thumb(store, id)
    }

    internal fun seed(): Long = Random.nextLong().let { if (it == 0L) 1L else it }
}

/**
 * Buku menjadi papan tulis: semua halamannya berjajar di satu ruang, bukunya sendiri tidak berubah. Tulisan dan bendanya tetap
 * bisa disunting; kertas PDF, hasil pindai, dan lukisan menjadi gambar di bawahnya.
 */
object BookBoard {
    /** Halaman per papan; buku yang lebih tebal menjadi beberapa papan. */
    const val PER_BOARD = 24
    private const val GAP = 26f
    private const val EDGE = 60f
    /** Lebar layar mendatar dibanding tingginya. */
    private const val SCREEN = 1.6f
    private const val PICTURE_SIDE = 1800
    /** Jarak antarlembar (mm). */
    const val SPACE = GAP

    /** Letak satu halaman di papan (mm). */
    class Cell(val x: Float, val y: Float, val w: Float, val h: Float)

    /** Deretkan halaman berukuran [sizes] (mm) dengan urutan baca, di tengah papan bersisi [side]. Kedua: skalanya. */
    fun cells(sizes: List<FloatArray>, side: Float): Pair<List<Cell>, Float> {
        if (sizes.isEmpty()) return emptyList<Cell>() to 1f
        // Sebanyak kolom yang membuat halamannya tampil paling besar di layar mendatar.
        val widest = sizes.maxOf { it[0] }
        val out = (1..sizes.size).map { n -> rows(sizes, n * widest + (n - 1) * GAP) }
            .maxBy { l -> min(SCREEN / l.maxOf { it.x + it.w }, 1f / l.maxOf { it.y + it.h }) }
        val r = out.maxOf { it.x + it.w }; val b = out.maxOf { it.y + it.h }
        val k = min(1f, (side - 2 * EDGE) / max(r, b))
        val dx = (side - r * k) / 2; val dy = (side - b * k) / 2
        return out.map { Cell(dx + it.x * k, dy + it.y * k, it.w * k, it.h * k) } to k
    }

    /** Halaman berjajar mulai dari (0, 0), pindah baris sebelum melewati lebar [wide]. */
    private fun rows(sizes: List<FloatArray>, wide: Float): List<Cell> {
        val out = ArrayList<Cell>()
        var x = 0f; var y = 0f; var tall = 0f
        for ((w, h) in sizes) {
            if (x > 0f && x + w > wide + 1f) { x = 0f; y += tall + GAP; tall = 0f }
            out.add(Cell(x, y, w, h))
            x += w + GAP; tall = max(tall, h)
        }
        return out
    }

    /** [say] dipanggil dengan jumlah halaman yang sudah selesai. */
    fun make(store: ArtworkStore, notebooks: NotebookStore, book: Notebook, name: String, say: (Int) -> Unit): Notebook {
        val paper = PaperSpec.board(book.paper.color)
        val board = notebooks.createEmpty(name, paper).copy(folder = book.folder, locked = book.locked)
        val made = ArrayList<String>()
        try {
            book.pages.withIndex().chunked(PER_BOARD).forEachIndexed { i, part ->
                val id = notebooks.newPage(board, paper, i + 1).also(made::add)
                fill(store, id, paper, book, part, say)
            }
            return board.copy(pages = made).also { notebooks.save(it) }
        } catch (e: Throwable) {
            notebooks.discard(board.copy(pages = made)); throw e
        }
    }

    private fun fill(store: ArtworkStore, id: String, paper: PaperSpec, book: Notebook, part: List<IndexedValue<String>>, say: (Int) -> Unit) {
        val mm = paper.pxPerMm
        val sheets = part.map { (n, page) ->
            val m = store.meta(page); val open = OpenBoard.frame(store, page, m)
            val density = book.paper.forPage(open != null).pxPerMm
            Sheet(n, page, open?.left?.toFloat() ?: 0f, open?.top?.toFloat() ?: 0f, open?.width() ?: m.width, open?.height() ?: m.height, density, open != null)
        }
        val (cells, k) = cells(sheets.map { floatArrayOf(it.w / it.density, it.h / it.density) }, BoardFrame.SIDE / mm)
        val layers = LinkedHashMap<String, ArrayList<VectorStroke>>()
        fun into(layer: String) = layers.getOrPut(layer) { ArrayList() }
        val edge = if (paper.color.dark) 0xFF55565C.toInt() else 0xFFC9CBD2.toInt()
        // Semua lembarnya dulu, supaya benda yang menjorok keluar halamannya tidak tertutup lembar sebelahnya.
        sheets.forEachIndexed { i, s ->
            val c = cells[i]; val m = store.meta(s.page)
            fun thing(o: PageObject, x: Float, y: Float) = VectorStroke(ObjectCodec.holder, ObjectMath.points(ObjectMath.upright(x * mm, y * mm, o.width, o.height)), BoardFill.seed(), obj = o)
            val picture = if (s.open) null else Flatten.sheet(store, s.page, book.paper)?.let { b -> try { photo(b) } finally { b.recycle() } }
            if (picture != null) into(ObjectLayer.BACK.label).add(thing(PageObject(c.w * mm, c.h * mm, image = picture, locked = true), c.x, c.y))
            // Pembaca melihat batas halamannya; di atas gambar cukup garis tepinya.
            into(ObjectLayer.BACK.label).add(thing(PageObject(c.w * mm, c.h * mm, locked = true, shape = ShapeSpec(ShapeKind.RECT, edge, 0.4f * mm, fill = if (picture == null) m.background else 0, corner = 0f, px = finePx(mm))), c.x, c.y))
            val label = TextArt.fit(TextSpec(RichText.plain(tr("Halaman %1\$s", s.number + 1)), 6f * k * mm, edge, "", wrap = c.w * mm)).copy(locked = true)
            into(ObjectLayer.BACK.label).add(thing(label, c.x, c.y - label.height / mm - 1.5f * k))
        }
        sheets.forEachIndexed { i, s ->
            val c = cells[i]; val scale = k * mm / s.density
            val groups = HashMap<Long, Long>()
            for (l in store.meta(s.page).layers) {
                if (!l.visible || l.type != LayerType.VECTOR && l.type != LayerType.OBJECT) continue
                val name = when {
                    l.type == LayerType.OBJECT -> (ObjectLayer.of(l.id) ?: ObjectLayer.BACK).label
                    l.name == NotebookStore.HIGHLIGHT_LAYER -> l.name
                    else -> NotebookStore.INK_LAYER
                }
                for (v in store.vectors(s.page, l.id)) {
                    val at = v.mapPoints { p -> p[0] = c.x * mm + (p[0] - s.left) * scale; p[1] = c.y * mm + (p[1] - s.top) * scale }
                    // Halaman hasil gandaan memakai tanda yang sama, padahal di satu papan harus berbeda.
                    into(name).add(at.obj?.let { o -> at.copy(seed = BoardFill.seed(), obj = if (o.group == 0L) o else o.copy(group = groups.getOrPut(o.group) { BoardFill.seed() })) }
                        ?: at.copy(brush = at.brush.movedTo(mm, scale)))
                }
            }
            say(s.number + 1)
        }
        store.fill(id, layers)
        Flatten.thumb(store, id)
    }

    private class Sheet(val number: Int, val page: String, val left: Float, val top: Float, val w: Int, val h: Int, val density: Float, val open: Boolean)

    internal fun photo(b: Bitmap, side: Int = PICTURE_SIDE): String {
        val small = b.shrunkTo(side)
        val out = ByteArrayOutputStream()
        try { small.compress(Bitmap.CompressFormat.JPEG, 90, out) } finally { if (small !== b) small.recycle() }
        return Pictures.add(out.toByteArray())
    }
}
