package com.drawpaint.app.engine

import kotlin.math.roundToInt

/**
 * Penanda satu goresan atau benda yang sama di semua perangkat. Kedua ujungnya dibulatkan seperti saat dikirim, jadi goresan
 * yang diterima satu per satu dan yang datang bersama isi halamannya tetap dikenali sebagai goresan yang sama.
 */
data class InkId(val seed: Long, val points: Int, val x: Int, val y: Int, val endX: Int, val endY: Int) {
    companion object {
        /** Benda dikenali dari benihnya saja, karena tempat dan ukurannya bisa berubah. */
        fun thing(seed: Long) = InkId(seed, -1, 0, 0, 0, 0)

        fun ink(seed: Long, points: Int, x: Float, y: Float, endX: Float, endY: Float) =
            InkId(seed, points, tenth(x), tenth(y), tenth(endX), tenth(endY))

        private fun tenth(v: Float) = if (v.isNaN()) 0 else (v * 10f).roundToInt()
    }
}

/**
 * Yang diubah orang lain di satu daftar goresan: dari [base], asal bersama, menjadi [theirs]. [on] menerapkannya ke daftar
 * kita tanpa menyentuh yang kita tambahkan, hapus, atau ubah sendiri.
 */
class InkDelta<T>(base: List<T>, theirs: List<T>, private val id: (T) -> InkId, private val same: (T, T) -> Boolean) {
    private val old = base.associateBy(id)
    private val new = LinkedHashMap<InkId, T>().apply { theirs.forEach { putIfAbsent(id(it), it) } }
    private val gone = old.keys.filterTo(HashSet()) { it !in new }
    private val changed = new.filter { (k, t) -> old[k]?.let { !same(it, t) } == true }
    /** Susunan mereka, bila yang sudah ada sejak asal bersama mereka pindahkan (benda dibawa ke depan). */
    private val order: Map<InkId, Int>? =
        if (old.keys.filter { it in new } == new.keys.filter { it in old }) null else new.keys.withIndex().associate { (i, k) -> k to i }

    /** Mereka tidak mengubah apa-apa. */
    val empty get() = gone.isEmpty() && changed.isEmpty() && order == null && new.size == old.size

    /** [s] sesudah perubahan mereka; null = mereka hapus. Yang sudah kita ubah sendiri tetap milik kita. */
    fun after(s: T): T? {
        val k = id(s)
        if (k !in gone && k !in changed || !same(s, old.getValue(k))) return s
        return changed[k]
    }

    fun on(mine: List<T>): Step {
        val have = mine.mapTo(HashSet(), id)
        val touched = ArrayList<T>()
        val kept = ArrayList<T>(mine.size)
        for (s in mine) {
            val t = after(s)
            if (t !== s) { touched.add(s); if (t != null) touched.add(t) }
            if (t != null) kept.add(t)
        }
        val fresh = new.filterKeys { it !in old && it !in have }
        val list = if (fresh.isEmpty()) kept else place(kept, fresh)
        return Step(list, touched, fresh.values.toList(), arrange(list))
    }

    /** Yang baru disisipkan di bawah tetangga atasnya di susunan mereka; tanpa tetangga di atasnya, ditaruh paling atas. */
    private fun place(list: List<T>, fresh: Map<InkId, T>): ArrayList<T> {
        val here = list.mapTo(HashSet(), id)
        val under = HashMap<InkId, List<T>>()
        var waiting = ArrayList<T>()
        for ((k, t) in new) {
            if (k in fresh) waiting.add(t)
            else if (waiting.isNotEmpty() && k in here) { under[k] = waiting; waiting = ArrayList() }
        }
        val out = ArrayList<T>(list.size + fresh.size)
        for (s in list) { under.remove(id(s))?.let(out::addAll); out.add(s) }
        out.addAll(waiting)
        return out
    }

    /** Ikuti [order] tanpa menggeser yang hanya ada di sini. */
    private fun arrange(list: MutableList<T>): Boolean {
        val order = order ?: return false
        val slots = list.indices.filter { id(list[it]) in order }
        val sorted = slots.map { list[it] }.sortedBy { order.getValue(id(it)) }
        var moved = false
        slots.forEachIndexed { i, at -> if (list[at] !== sorted[i]) { list[at] = sorted[i]; moved = true } }
        return moved
    }

    /** Daftar kita sesudah perubahan mereka ([list]): [touched] = yang hilang atau berganti (lama dan baru), [added] = yang ditambahkan. */
    inner class Step internal constructor(val list: List<T>, val touched: List<T>, val added: List<T>, val reordered: Boolean) {
        private val hit = touched.mapTo(HashSet(), id)
        val nothing get() = touched.isEmpty() && added.isEmpty() && !reordered

        /** Perubahan yang sama di cuplikan [past] dari riwayat urungkan: mengurungkan langkah kita tidak boleh ikut mengurungkan langkah mereka. */
        fun on(past: List<T>): List<T> {
            val have = past.mapTo(HashSet(), id)
            return past.mapNotNull { if (id(it) in hit) after(it) else it } + added.filter { id(it) !in have }
        }
    }
}
