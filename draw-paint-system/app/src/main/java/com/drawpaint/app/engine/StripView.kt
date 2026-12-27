package com.drawpaint.app.engine

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Halaman-halaman di sekitar halaman terbuka: letaknya, dan gambar mana yang perlu disiapkan. Hanya beberapa halaman di
 * dekat layar yang punya gambar; sisanya dilepas supaya buku ratusan halaman tidak memenuhi memori.
 */
internal class StripView(private val widest: Int, private val send: (Command) -> Unit) {
    var strip: PageStrip? = null
        private set
    /** Urutan halaman terbuka di [strip]; -1 = belum diketahui. */
    var open = -1
        private set
    var openId: String? = null
        private set
    /** Minta gambar halaman selebar sekian px (0 = yang tercepat saja). Jawabannya lewat [put]. */
    var source: ((id: String, width: Int) -> Unit)? = null

    /** Selotip tiap halaman (stride 8, lihat [PaintRenderer.overlayRects]). */
    var covers: Map<String, FloatArray> = emptyMap()

    /** Lebar gambar yang sudah ada, dan yang sudah diminta. */
    private val have = HashMap<String, Int>()
    private val asked = HashMap<String, Int>()

    fun use(s: PageStrip?) {
        strip = s
        open = s?.indexOf(openId) ?: -1
        val gone = have.keys.filter { s == null || s.indexOf(it) < 0 }
        if (gone.isNotEmpty()) { gone.forEach(have::remove); send(Command.SideDrop(gone)) }
        asked.keys.retainAll(have.keys)
    }

    /** Halaman terbuka berubah ukuran; susunannya langsung menyesuaikan, tanpa menunggu daftar halamannya dibaca ulang. */
    fun resized(w: Float, h: Float) { strip = strip?.resized(open, w, h) }

    /** Halaman [id] sekarang terbuka. Hasilnya letak halaman itu dilihat dari halaman sebelumnya, atau null bila keduanya tidak bersebelahan. */
    fun opened(id: String?, oldWidth: Int): FloatArray? {
        val s = strip
        val next = s?.indexOf(id) ?: -1
        val offset = if (s != null && next >= 0 && open >= 0) s.box(next, open) else null
        if (open >= 0) openId?.let { have[it] = oldWidth; asked.remove(it) }
        if (id != null) { have.remove(id); asked.remove(id) }
        openId = id
        open = next
        return offset
    }

    /** Halaman yang ditinggalkan dan gambarnya masih berguna. */
    fun leaving(id: String?) = openId?.takeIf { open >= 0 && it != id }

    /** Halaman tetangga yang masuk area [v]. */
    fun boxes(v: FloatArray): List<SideBox> {
        val s = strip ?: return emptyList()
        return s.visible(v, open)?.filter { it != open }?.map { i -> s.box(i, open).let { val p = s.pages[i]; SideBox(p.id, it[0], it[1], it[2], it[3], p.paper, covers[p.id] ?: NONE) } } ?: emptyList()
    }

    /** Siapkan gambar di sekitar area [v]. Gambar tajam baru diminta saat halaman diam ([calm]). */
    fun ask(v: FloatArray, scale: Float, calm: Boolean) {
        val s = strip ?: return
        val want = source ?: return
        val seen = s.visible(v, open) ?: (open..open)
        val reach = if (s.flow == PageFlow.SPREAD) 2 else 1
        val near = max(0, seen.first - reach)..min(s.pages.lastIndex, seen.last + reach)
        val far = have.keys.filter { id -> s.indexOf(id).let { it < near.first - 1 || it > near.last + 1 } }
        if (far.isNotEmpty()) { far.forEach { have.remove(it); asked.remove(it) }; send(Command.SideDrop(far)) }
        val mid = (seen.first + seen.last) / 2f
        for (i in near.sortedBy { abs(it - mid) }) {
            if (i == open) continue
            val p = s.pages[i]
            val got = have[p.id] ?: 0
            val need = min(p.w * min(scale, 1f), widest.toFloat()).toInt().coerceAtLeast(1)
            if (calm) { if (got < need * ENOUGH && (asked[p.id] ?: 0) < need * ENOUGH) { asked[p.id] = need; want(p.id, need) } }
            else if (got == 0 && p.id !in asked) { asked[p.id] = 0; want(p.id, 0) }
        }
    }

    fun put(id: String, bitmap: Bitmap) {
        if (id == openId || (strip?.indexOf(id) ?: -1) < 0 || (have[id] ?: 0) >= bitmap.width) { bitmap.recycle(); return }
        have[id] = bitmap.width
        send(Command.SideImage(id, bitmap))
    }

    /** Isi halaman [id] berubah: gambarnya diminta lagi. Yang lama tetap tampil sampai penggantinya datang. */
    fun stale(id: String) { if (have.containsKey(id)) have[id] = 0; asked.remove(id) }

    private companion object { const val ENOUGH = 0.85f; val NONE = FloatArray(0) }
}
