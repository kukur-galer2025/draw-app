package com.drawpaint.app.engine

/** Letak satu layer: id dan grupnya. Layer satu grup selalu berurutan. */
data class Placed(val id: String, val group: String? = null)

/** Satu baris di daftar layer: kepala grup ([id] = id grupnya), atau sebuah layer. */
data class LayerLine(val id: String, val group: String?, val head: Boolean)

/** Susunan layer dan grup sebagai daftar baris dari yang teratas, seperti di panel. Grup di `folded` hanya tampil kepalanya. */
object LayerOrder {
    fun lines(all: List<Placed>, folded: Set<String> = emptySet()): List<LayerLine> = buildList {
        var last: String? = null
        for (p in all) {
            if (p.group != null && p.group != last) add(LayerLine(p.group, p.group, true))
            last = p.group
            if (p.group == null || p.group !in folded) add(LayerLine(p.id, p.group, false))
        }
    }

    /** Berapa baris yang bergerak bersama baris [i]: kepala grup membawa isinya yang tampil. */
    fun span(lines: List<LayerLine>, i: Int): Int {
        val head = lines.getOrNull(i)?.takeIf { it.head } ?: return 1
        return 1 + lines.drop(i + 1).takeWhile { !it.head && it.group == head.group }.size
    }

    /**
     * Susunan setelah baris [from] dilepas sebagai baris [to]. Layer yang dilepas di antara isi sebuah grup masuk ke grup itu;
     * di tepi bawah grup, hanya isinya sendiri yang tetap di dalam. Grup tidak masuk ke grup lain, jadi terus ke tepinya.
     */
    fun dropped(all: List<Placed>, folded: Set<String>, from: Int, to: Int): List<Placed> {
        val lines = lines(all, folded)
        if (from !in lines.indices) return all
        val n = span(lines, from)
        val block = lines.subList(from, from + n).toList()
        val rest = lines.filterIndexed { i, _ -> i < from || i >= from + n }
        var at = to.coerceIn(0, rest.size)
        val next = if (block[0].head) {
            while (inside(rest, folded, at) != null) at += if (to >= from) 1 else -1
            rest.toMutableList().apply { addAll(at, block) }
        } else {
            val own = block[0].group?.takeIf { rest.getOrNull(at - 1)?.group == it && it !in folded }
            rest.toMutableList().apply { add(at, block[0].copy(group = inside(rest, folded, at) ?: own)) }
        }
        return next.flatMap { l -> if (!l.head) listOf(Placed(l.id, l.group)) else if (l.id in folded) all.filter { it.group == l.id } else emptyList() }
    }

    /** Grup yang mengapit celah sebelum baris [at]; null = celahnya di luar grup. */
    private fun inside(lines: List<LayerLine>, folded: Set<String>, at: Int): String? {
        val above = lines.getOrNull(at - 1) ?: return null
        val g = above.group?.takeIf { it !in folded } ?: return null
        return g.takeIf { above.head || lines.getOrNull(at)?.let { !it.head && it.group == g } == true }
    }

    /** Keluarkan layer [id] dari grupnya: tepat di bawah grup bila ia yang terbawah, selain itu tepat di atasnya. */
    fun out(all: List<Placed>, id: String): List<Placed> {
        val at = all.indexOfFirst { it.id == id }
        val g = all.getOrNull(at)?.group ?: return all
        val next = all.toMutableList()
        next.removeAt(at)
        val last = all.indexOfLast { it.group == g } == at
        next.add(if (last) at else all.indexOfFirst { it.group == g }, Placed(id))
        return next
    }

    /** Setelah layer [moved] berpindah: yang diapit sebuah grup ikut grup itu, yang terlepas dari grupnya keluar. Arah urutannya bebas. */
    fun settle(all: List<Placed>, moved: Set<String>): List<Placed> = all.mapIndexed { i, p ->
        val near = listOf(all.getOrNull(i - 1)?.group, all.getOrNull(i + 1)?.group)
        when {
            p.id !in moved -> p
            near[0] != null && near[0] == near[1] -> p.copy(group = near[0])
            p.group != null && p.group !in near && all.any { it.id != p.id && it.group == p.group } -> p.copy(group = null)
            else -> p
        }
    }

    /** Satukan grup yang terpisah-pisah: isinya berkumpul di tempat yang pertama ditemukan. */
    fun gathered(all: List<Placed>): List<Placed> {
        val done = HashSet<String>()
        return all.flatMap { p -> if (p.group == null) listOf(p) else if (done.add(p.group)) all.filter { it.group == p.group } else emptyList() }
    }

    /** Grup untuk hasil gabungan layer [merged], yang ditaruh di tempat layer terbawahnya. [all] dari yang terbawah. */
    fun afterMerge(all: List<Placed>, merged: Set<String>): String? {
        val parts = all.filter { it.id in merged }
        if (parts.size == all.size) return null
        return parts.firstOrNull()?.group?.takeIf { g -> parts.all { it.group == g } || all.any { it.group == g && it.id !in merged } }
    }
}
