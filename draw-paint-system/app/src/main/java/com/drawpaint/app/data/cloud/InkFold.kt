package com.drawpaint.app.data.cloud

import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.VectorFile
import com.drawpaint.app.data.text
import com.drawpaint.app.engine.InkHit
import com.drawpaint.app.engine.LayerType
import com.drawpaint.app.engine.Stroke
import com.drawpaint.app.engine.VectorStroke
import org.json.JSONObject

/** Menerapkan goresan yang dikirim satu per satu ([InkOps]) ke isi halaman yang tidak sedang ada di kanvas. */
internal object InkFold {
    /** [page] = isi halaman sesudahnya. [painted] = ada goresan untuk layer piksel, yang hanya bisa digambar oleh kanvas. */
    class Folded(val page: Map<String, ByteArray>, val painted: Boolean)

    fun fold(page: Map<String, ByteArray>, ops: List<JSONObject>): Folded {
        if (ops.isEmpty()) return Folded(page, false)
        val layers = page[PageMerge.META]?.let { runCatching { ArtworkStore.parseMeta(String(it)).layers }.getOrNull() } ?: return Folded(page, false)
        // Aturan yang sama dengan di kanvas: idnya, atau nama yang sama paling atas.
        fun layer(id: String, name: String) = layers.firstOrNull { it.id == id } ?: layers.lastOrNull { it.name == name }
        val changed = HashMap<String, MutableList<VectorFile.Item>>()
        fun ink(id: String): MutableList<VectorFile.Item>? =
            changed[id] ?: page[path(id)].let { if (it == null) emptyList() else VectorFile.items(it) }?.toMutableList()?.also { changed[id] = it }
        var painted = false
        for (op in ops) {
            val payload = op.optJSONObject("payload") ?: continue
            val removal = if (op.text("type") == InkOps.REMOVE) StrokeCodec.decodeRemoval(payload) ?: continue else null
            val add = if (removal == null) StrokeCodec.decode(payload) ?: continue else null
            val on = (if (removal != null) layer(removal.layerId, removal.layerName) else layer(add!!.layerId, add.layerName)) ?: continue
            if (on.type == LayerType.OBJECT) continue
            if (on.type != LayerType.VECTOR) { painted = true; continue }
            val list = ink(on.id) ?: continue
            when {
                removal != null -> {
                    val seeds = removal.keys.groupBy { it.seed }
                    list.removeAll { i -> seeds[i.id.seed]?.any { it.matches(i.stroke) } == true }
                }
                add!!.erase -> list.removeAll { swept(it.stroke, add) }
                else -> VectorFile.item(VectorStroke(add.brush, add.full(), add.seed)).let { s -> if (list.none { it.id == s.id }) list.add(s) }
            }
        }
        if (changed.isEmpty()) return Folded(page, painted)
        return Folded(page + changed.map { (id, list) -> path(id) to VectorFile.file(list) }, painted)
    }

    private fun path(layerId: String) = "layers/$layerId/${ArtworkStore.VECTOR}"

    /** Penghapus versi lama dikirim sebagai goresan: goresan utuh yang dilewatinya hilang. */
    private fun swept(s: VectorStroke, eraser: StrokeCodec.Decoded): Boolean {
        val p = eraser.full(); val step = Stroke.POINT_STRIDE
        return (0 until p.size / step).any { i ->
            val a = i * step; val b = if (a + step < p.size) a + step else a
            InkHit.touches(s, p[a], p[a + 1], p[b], p[b + 1], eraser.brush.size * 0.5f)
        }
    }
}
