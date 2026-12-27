package com.drawpaint.app.data.cloud

import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.PdfText
import com.drawpaint.app.data.VectorFile
import com.drawpaint.app.engine.InkDelta
import com.drawpaint.app.engine.LayerPatch
import com.drawpaint.app.engine.LayerType
import com.drawpaint.app.engine.PagePatch
import com.drawpaint.app.engine.TilePatch
import com.drawpaint.app.engine.VectorStroke

/** Menyusun [PagePatch] dari dua isi halaman (snapshot zip). */
internal object PagePlan {
    /** Lebih dari ini, memuat ulang halamannya lebih cepat. */
    private const val MAX_TILES = 200

    /** Dari [base] menjadi [theirs]; null = perubahannya (ukuran, kertas, susunan atau sifat layer) hanya bisa dimuat ulang. */
    fun of(base: Map<String, ByteArray>, theirs: Map<String, ByteArray>): PagePatch? {
        val b = base[PageMerge.META]?.let { runCatching { ArtworkStore.parseMeta(String(it)) }.getOrNull() } ?: return null
        val t = theirs[PageMerge.META]?.let { runCatching { ArtworkStore.parseMeta(String(it)) }.getOrNull() } ?: return null
        if (b.width != t.width || b.height != t.height || b.groups != t.groups || PageMerge.newPaper(theirs, base)) return null
        if (!PageMerge.bytesEqual(base[PdfText.FILE], theirs[PdfText.FILE])) return null
        val old = b.layers.associateBy { it.id }
        if (t.layers.map { it.id }.filter { it in old } != b.layers.map { it.id }) return null
        val tiles = tilesByLayer(base, theirs, t.layers.filter { it.type.listed }.mapTo(HashSet()) { it.id }) ?: return null

        val out = ArrayList<LayerPatch>()
        t.layers.forEachIndexed { i, layer ->
            val before = old[layer.id]
            if (before != null && before != layer) return null
            if (before == null && (layer.type == LayerType.ADJUST || layer.hasMask || layer.clip || layer.group != null)) return null
            val ink = if (layer.type.listed) (delta(base, theirs, layer.id) ?: return null) else null
            val changed = tiles[layer.id].orEmpty()
            if (before != null && (ink == null || ink.empty) && changed.isEmpty()) return@forEachIndexed
            out.add(LayerPatch(layer, if (before != null) null else t.layers.take(i).asReversed().map { it.id }, ink?.takeIf { !it.empty }, changed))
        }
        return PagePatch(out)
    }

    private fun delta(base: Map<String, ByteArray>, theirs: Map<String, ByteArray>, layerId: String): InkDelta<VectorStroke>? {
        val key = "layers/$layerId/${ArtworkStore.VECTOR}"
        val b = base[key]; val t = theirs[key]
        fun strokes(f: ByteArray?): List<VectorStroke>? = if (f == null) emptyList() else runCatching { VectorFile.read(f.inputStream()) }.getOrNull()
        val mine = strokes(b) ?: return null
        return InkDelta(mine, if (PageMerge.bytesEqual(b, t)) mine else strokes(t) ?: return null, { it.inkId }, VectorFile::same)
    }

    /** Tile yang berubah per layer, selain layer [listed] yang digambar dari daftarnya; null = terlalu banyak, atau ada masker yang berubah. */
    private fun tilesByLayer(base: Map<String, ByteArray>, theirs: Map<String, ByteArray>, listed: Set<String>): Map<String, List<TilePatch>>? {
        val out = HashMap<String, MutableList<TilePatch>>()
        var count = 0
        for (key in base.keys + theirs.keys) {
            val m = PageMerge.TILE.matchEntire(key) ?: continue
            val (layer, mask, tx, ty) = m.destructured
            if (mask.isEmpty() && layer in listed) continue
            val b = base[key]; val t = theirs[key]
            if (PageMerge.bytesEqual(b, t) || PageMerge.sameTile(PageMerge.inflate(b), PageMerge.inflate(t))) continue
            if (mask.isNotEmpty() || ++count > MAX_TILES) return null
            out.getOrPut(layer) { ArrayList() }.add(TilePatch(tx.toInt(), ty.toInt()) { PageMerge.inflate(b) to PageMerge.inflate(t) })
        }
        return out
    }
}
