package com.drawpaint.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Selotip penutup: kotak berwarna yang menutupi bagian halaman (misalnya jawaban) untuk latihan mengingat. Ketuk dengan
 * jari untuk membuka/menutup. Hanya tampilan: tidak mengubah tulisan dan tidak ikut diekspor ke PDF/gambar.
 */
data class Tape(val id: String, val pageId: String, val l: Float, val t: Float, val r: Float, val b: Float, val color: Int) {
    fun contains(x: Float, y: Float) = x in l..r && y in t..b
}

/** Selotip satu buku + waktu perubahan terakhir dan waktu yang sudah terkirim ke cloud (ms). */
data class TapeState(val tapes: List<Tape>, val updatedAt: Long, val sentAt: Long)

object Tapes {
    val COLORS = listOf(0xFFFFB74D.toInt(), 0xFF81C784.toInt(), 0xFF64B5F6.toInt(), 0xFFF06292.toInt(), 0xFF9E9E9E.toInt())
    const val MAX_PER_NOTEBOOK = 2000

    fun create(pageId: String, b: FloatArray, color: Int) =
        Tape(UUID.randomUUID().toString(), pageId, minOf(b[0], b[2]), minOf(b[1], b[3]), maxOf(b[0], b[2]), maxOf(b[1], b[3]), color)

    fun on(all: List<Tape>, pageId: String) = all.filter { it.pageId == pageId }

    /** Kotak selotip di [pageId] dalam koordinat halaman 0..1, untuk halaman berukuran [w]×[h] piksel. */
    fun fractions(all: List<Tape>, pageId: String, w: Int, h: Int): List<Tape> = if (w <= 0 || h <= 0) emptyList() else
        on(all, pageId).map { it.copy(l = it.l / w, t = it.t / h, r = it.r / w, b = it.b / h) }

    /** Selotip teratas (yang terakhir dibuat) di titik ini. */
    fun hit(all: List<Tape>, pageId: String, x: Float, y: Float): Tape? = all.lastOrNull { it.pageId == pageId && it.contains(x, y) }

    fun tapeJson(t: Tape, page: String = t.pageId): JSONObject = JSONObject().put("id", t.id).put("page", page)
        .put("l", t.l.toDouble()).put("t", t.t.toDouble()).put("r", t.r.toDouble()).put("b", t.b.toDouble()).put("color", t.color)

    fun toJson(all: List<Tape>): String = JSONArray().apply { all.forEach { put(tapeJson(it)) } }.toString()

    fun stateJson(s: TapeState): String = JSONObject().put("updated_at", s.updatedAt).put("sent_at", s.sentAt)
        .put("tapes", JSONArray().apply { s.tapes.forEach { put(tapeJson(it)) } }).toString()

    /** Baca format baru ({updated_at, sent_at, tapes}) maupun lama (array). Format lama dianggap belum terkirim. */
    fun stateFromJson(text: String?, legacyTime: Long = 0L): TapeState {
        val raw = text?.trim().orEmpty()
        if (raw.startsWith("{")) {
            val o = runCatching { JSONObject(raw) }.getOrNull() ?: return TapeState(emptyList(), 0, 0)
            return TapeState(fromJson(o.optJSONArray("tapes")?.toString()), o.optLong("updated_at"), o.optLong("sent_at"))
        }
        val list = fromJson(raw.ifEmpty { null })
        return TapeState(list, if (list.isEmpty()) 0 else legacyTime, 0)
    }

    fun fromJson(text: String?): List<Tape> {
        val raw = text?.trim() ?: return emptyList()
        if (raw.startsWith("{")) return stateFromJson(raw).tapes
        val a = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return parse(a)
    }

    /** Selotip dari array JSON; [page] memetakan id halaman (misalnya server -> lokal), null = dilewati. */
    fun parse(a: JSONArray, page: (String) -> String? = { it }): List<Tape> {
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val pageId = page(o.optString("page")) ?: return@mapNotNull null
            val t = Tape(o.optString("id"), pageId, o.optDouble("l").toFloat(), o.optDouble("t").toFloat(),
                o.optDouble("r").toFloat(), o.optDouble("b").toFloat(), o.optInt("color", COLORS[0]))
            t.takeIf { it.id.isNotEmpty() && it.pageId.isNotEmpty() && it.r > it.l && it.b > it.t && listOf(it.l, it.t, it.r, it.b).none(Float::isNaN) }
        }.take(MAX_PER_NOTEBOOK)
    }

    fun load(file: File): List<Tape> = loadState(file).tapes

    fun loadState(file: File): TapeState =
        if (!file.exists()) TapeState(emptyList(), 0, 0)
        else stateFromJson(runCatching { file.readText() }.getOrNull(), file.lastModified())

    /** Simpan perubahan lokal: waktu perubahan = sekarang, status terkirim tetap. */
    fun save(file: File, all: List<Tape>, now: Long = System.currentTimeMillis()) {
        val prev = loadState(file)
        saveState(file, TapeState(all, maxOf(now, prev.updatedAt + 1), prev.sentAt))
    }

    fun saveState(file: File, state: TapeState) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(stateJson(state))
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }
}
