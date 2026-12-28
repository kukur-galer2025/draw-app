package com.drawpaint.app.data

import android.graphics.Bitmap
import android.graphics.Rect
import com.drawpaint.app.engine.BoardFrame
import com.drawpaint.app.engine.DocMeta
import com.drawpaint.app.engine.InkId
import com.drawpaint.app.engine.InkOutline
import com.drawpaint.app.engine.LayerType
import com.drawpaint.app.engine.VectorStroke
import kotlin.math.max
import kotlin.math.min

/**
 * Halaman papan tulis ([PaperSize.OPEN]) di luar kanvasnya: hanya bagian yang terisi, digambar ulang dari goresannya. Piksel
 * papannya sendiri terlalu jarang untuk dibaca.
 */
object OpenBoard {
    private const val PAGE_DPI = 200f
    /** Sekian piksel halaman biasa untuk satu piksel papan. */
    const val FINE = PAGE_DPI / PaperSize.OPEN_DPI
    /** Kuas bertekstur keluar sebagai bidang rata, sedikit lebih muda supaya tidak lebih tebal daripada aslinya. */
    private const val GRAINY = 0.8f

    fun has(m: DocMeta): Boolean = m.width == BoardFrame.SIDE && m.height == BoardFrame.SIDE &&
        m.layers.any { it.name == NotebookStore.PAPER_LAYER || NotebookStore.holdsInk(it.name, it.type) }

    /** Bagian papan [id] yang terisi; null = bukan papan tulis. */
    fun frame(store: ArtworkStore, id: String, m: DocMeta = store.meta(id)): Rect? {
        if (!has(m)) return null
        var content: FloatArray? = null
        for (l in m.layers) {
            if (!l.visible || l.name == NotebookStore.PAPER_LAYER || l.type == LayerType.ADJUST) continue
            if (l.type.listed) store.vectors(id, l.id).forEach { s -> if (!s.erase) s.box?.let { content = BoardFrame.join(content, it) } }
            else PdfExport.bounds(Flatten.pixels(store, id, l), m.width, m.height)?.let { b -> content = BoardFrame.join(content, FloatArray(4) { b[it].toFloat() }) }
        }
        return BoardFrame.of(content).let { Rect(it[0], it[1], it[2], it[3]) }
    }

    /** Bagian yang terisi sebagai gambar bersisi terpanjang [side], tanpa goresan dan benda [hidden]. */
    fun picture(store: ArtworkStore, id: String, side: Int, frame: Rect = frame(store, id)!!, hidden: Set<InkId> = emptySet()): Bitmap =
        PdfExport.image(store, id, min(FINE * 1.5f, side / max(frame.width(), frame.height()).toFloat()),
            PdfExport.Options(area = floatArrayOf(frame.left.toFloat(), frame.top.toFloat(), frame.right.toFloat(), frame.bottom.toFloat()), hidden = hidden))

    /** Goresan papan seolah-olah ditulis di halaman biasa yang mulai dari ([l], [t]) papannya. */
    fun fine(s: VectorStroke, l: Float = 0f, t: Float = 0f): VectorStroke =
        s.mapPoints { p -> p[0] = (p[0] - l) * FINE; p[1] = (p[1] - t) * FINE }.let { v ->
            if (v.obj != null) v
            else v.copy(brush = v.brush.movedTo(PAGE_DPI / 25.4f, FINE).let { if (InkOutline.solid(it)) it else it.copy(opacity = it.opacity * GRAINY) })
        }
}
