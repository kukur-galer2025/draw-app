package com.drawpaint.app.data

import com.drawpaint.app.engine.QuarterTurn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Memutar halaman. Hasilnya halaman pengganti di tempat yang sama: di buku bersama, tulisan teman yang masih di jalan tidak
 * sampai mendarat miring di halaman yang sudah diputar.
 */
object PageTurn {
    /** Halaman [to] adalah hasil putarannya. */
    class Move(val to: String, val turn: QuarterTurn)

    /**
     * Arahkan semua yang menempel di halaman lama ke penggantinya: selotip, kartu, pengingat, tanda rekaman, judul, tautan, dan
     * penanda. Hasilnya [nb] dengan daftar yang sudah diganti, belum disimpan. [sameUser] = diputar di perangkat lain milik
     * pengguna ini: selotipnya di sana sudah ikut, jadi yang di sini tidak boleh terhitung lebih baru.
     */
    fun follow(notebooks: NotebookStore, nb: Notebook, moves: Map<String, Move>, sameUser: Boolean = false): Notebook {
        if (moves.isEmpty()) return nb
        moves.forEach { (old, m) -> replaced[old] = m.to }
        fun page(id: String) = moves[id]?.to ?: id
        fun box(id: String, l: Float, t: Float, r: Float, b: Float) = moves[id]?.turn?.box(l, t, r, b) ?: floatArrayOf(l, t, r, b)

        val tapes = notebooks.tapesFile(nb.id)
        synchronized(Tapes) {
            val state = Tapes.loadState(tapes)
            if (state.tapes.any { it.pageId in moves }) {
                val all = state.tapes.map { s ->
                    val m = moves[s.pageId] ?: return@map s
                    val o = m.turn.box(s.l, s.t, s.r, s.b)
                    s.copy(id = next(s.id, m.turn), pageId = m.to, l = o[0], t = o[1], r = o[2], b = o[3])
                }
                if (sameUser) Tapes.saveState(tapes, state.copy(tapes = all)) else Tapes.save(tapes, all)
            }
        }
        val cards = notebooks.cardsFile(nb.id)
        Flashcards.load(cards).let { all ->
            fun side(s: CardSide): CardSide {
                val m = moves[s.pageId] ?: return s
                if (s.text != null) return s.copy(pageId = m.to)
                val o = m.turn.box(s.l, s.t, s.r, s.b)
                return s.copy(pageId = m.to, l = o[0], t = o[1], r = o[2], b = o[3])
            }
            val new = all.map { c -> (moves[c.front.pageId] ?: moves[c.back.pageId])?.let { c.copy(id = next(c.id, it.turn), front = side(c.front), back = side(c.back)) } ?: c }
            if (new != all) Flashcards.commit(cards, all, new)
        }
        val reminders = notebooks.remindersFile(nb.id)
        if (Reminders.load(reminders).any { it.pageId in moves }) Reminders.update(reminders) { all ->
            all.map { r -> if (r.pageId in moves) box(r.pageId, r.l, r.t, r.r, r.b).let { r.copy(pageId = page(r.pageId), l = it[0], t = it[1], r = it[2], b = it[3]) } else r }
        }
        notebooks.turnMarks(nb.id, moves)
        _version.value++

        return nb.copy(
            outline = nb.outline.map { it.copy(pageId = page(it.pageId)) },
            links = nb.links.map { l ->
                if (l.pageId !in moves && l.target !in moves) l
                else box(l.pageId, l.l, l.t, l.r, l.b).let { l.copy(id = next(l.id, (moves[l.pageId] ?: moves.getValue(l.target)).turn), pageId = page(l.pageId), l = it[0], t = it[1], r = it[2], b = it[3], target = page(l.target)) }
            },
            bookmarks = nb.bookmarks.map(::page),
        )
    }

    private val replaced = ConcurrentHashMap<String, String>()
    private val _version = MutableStateFlow(0)
    /** Naik setiap kali yang menempel di halaman dipindah, supaya layar yang terbuka membacanya lagi. */
    val version: StateFlow<Int> = _version

    /** Pengganti terakhir halaman [page] sejak aplikasi dibuka; null = belum pernah diputar. */
    fun replacement(page: String): String? {
        var at = replaced[page] ?: return null
        repeat(replaced.size) { at = replaced[at] ?: return at }
        return at
    }

    /** Id baru yang sama di semua perangkat, jadi yang menempel tidak menjadi dua setelah sinkron. */
    internal fun next(id: String, turn: QuarterTurn): String {
        var at = id
        repeat(turn.degrees / 90) { at = UUID.nameUUIDFromBytes("$at:90".toByteArray()).toString() }
        return at
    }

    // ---------------------------------------------------------------- catatan untuk server

    private const val FILE = "turned.json"

    /** Halaman ini pengganti halaman lokal [from] selebar [w] x [h] yang diputar [degrees], dan servernya belum diberi tahu. */
    class Note(val from: String, val degrees: Int, val w: Int, val h: Int)

    /** Diputar lagi sebelum sempat terkirim: kedua putarannya dijumlahkan. */
    internal fun note(store: ArtworkStore, old: String, new: String, turn: QuarterTurn) {
        val n = noted(store, old)?.let { Note(it.from, it.degrees + turn.degrees, it.w, it.h) } ?: Note(old, turn.degrees, turn.w, turn.h)
        File(store.dir(new), FILE).writeText(JSONObject().put("from", n.from).put("turn", Math.floorMod(n.degrees, 360)).put("w", n.w).put("h", n.h).toString())
    }

    fun noted(store: ArtworkStore, page: String): Note? = File(store.dir(page), FILE).takeIf { it.exists() }?.let { f ->
        runCatching { JSONObject(f.readText()).let { Note(it.getString("from"), it.getInt("turn"), it.getInt("w"), it.getInt("h")) } }.getOrNull()
    }

    fun told(store: ArtworkStore, page: String) { File(store.dir(page), FILE).delete() }

    /** Tidak ikut saat halaman disalin atau diputar lagi. */
    internal const val MARK = FILE
}
