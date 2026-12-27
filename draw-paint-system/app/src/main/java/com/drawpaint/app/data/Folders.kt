package com.drawpaint.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Satu folder di pohon rak. [direct] = buku langsung di dalamnya, [total] = termasuk isi subfoldernya. */
data class FolderNode(val path: String, val depth: Int, val direct: Int, val total: Int, val hasChildren: Boolean) {
    val name get() = Folders.name(path)
}

/**
 * Folder bertingkat ditulis sebagai jalur, mis. "Kerja / Klien A". Pemisahnya garis miring berspasi, jadi nama lama
 * seperti "Semester 3/4" tetap satu folder. Jalurnya tersimpan di tiap buku ([Notebook.folder]) dan ikut sinkron rak;
 * versi lama menampilkannya sebagai satu nama panjang.
 */
object Folders {
    const val SEP = " / "
    const val MAX_DEPTH = 5
    /** Batas panjang jalur di server. */
    const val MAX_PATH = 120

    /** Bagian yang hanya berisi garis miring bukan nama folder. */
    fun segments(path: String): List<String> =
        path.replace(Regex("\\s+"), " ").split(SEP).map(Shelf::cleanFolder).filter { s -> s.any { it != '/' && it != ' ' } }

    /** Rapikan jalur; tingkat yang melewati batas dibuang dari ujungnya. */
    fun normalize(path: String): String {
        var s = segments(path).take(MAX_DEPTH)
        while (s.size > 1 && s.joinToString(SEP).length > MAX_PATH) s = s.dropLast(1)
        return s.joinToString(SEP)
    }

    fun name(path: String) = path.substringAfterLast(SEP)
    fun parent(path: String) = path.substringBeforeLast(SEP, "")
    fun depth(path: String) = if (path.isEmpty()) 0 else path.split(SEP).size
    fun child(parent: String, name: String) = normalize(if (parent.isEmpty()) name else parent + SEP + name)

    /** [path] adalah [ancestor] sendiri atau berada di dalamnya. */
    fun isUnder(path: String, ancestor: String) = ancestor.isEmpty() || path == ancestor || path.startsWith(ancestor + SEP)

    /** Jalur dari folder teratas sampai [path], untuk remah roti. */
    fun trail(path: String): List<String> = path.split(SEP).filter { it.isNotEmpty() }.runningReduce { a, b -> a + SEP + b }

    /** Semua folder yang ada: yang dibuat pengguna, yang dipakai buku, dan induk-induknya. Urut seperti pohon. */
    fun all(created: Collection<String>, books: List<Notebook>): List<String> =
        (created + books.map { it.folder }).map(::normalize).filter { it.isNotEmpty() }.flatMap(::trail).toSortedSet(ORDER).toList()

    /** Urutan pohon: tiap folder langsung diikuti isinya, nama tanpa membedakan huruf besar. */
    private val ORDER = Comparator<String> { a, b ->
        val x = a.split(SEP); val y = b.split(SEP)
        for (i in 0 until minOf(x.size, y.size)) {
            val c = String.CASE_INSENSITIVE_ORDER.compare(x[i], y[i]).takeIf { it != 0 } ?: x[i].compareTo(y[i])
            if (c != 0) return@Comparator c
        }
        x.size - y.size
    }

    fun tree(created: Collection<String>, books: List<Notebook>): List<FolderNode> {
        val paths = all(created, books)
        val used = books.map { normalize(it.folder) }.filter { it.isNotEmpty() }
        return paths.map { p ->
            FolderNode(p, depth(p), used.count { it == p }, used.count { isUnder(it, p) }, paths.any { parent(it) == p })
        }
    }

    fun children(all: List<String>, parent: String) = all.filter { it != parent && Folders.parent(it) == parent }

    /** Jalur [path] setelah folder [from] menjadi [to]; "" sebagai [to] = isinya naik ke luar folder. */
    fun moved(path: String, from: String, to: String): String = when {
        from.isEmpty() || !isUnder(path, from) -> path
        else -> normalize(to + path.removePrefix(from).let { if (to.isEmpty()) it.removePrefix(SEP) else it })
    }

    /** Folder [from] boleh dijadikan [to]: bukan ke dalam dirinya sendiri, dan isinya masih muat di batas tingkat dan panjang. */
    fun canMove(all: List<String>, from: String, to: String): Boolean {
        if (to.isEmpty() || to == from || isUnder(to, from)) return false
        return all.filter { isUnder(it, from) }.all { p ->
            val next = to + p.removePrefix(from)
            depth(next) <= MAX_DEPTH && next.length <= MAX_PATH
        }
    }

    /** Folder yang sama tanpa membedakan huruf besar, supaya "kerja" dan "Kerja" tidak jadi dua folder. */
    fun existing(all: List<String>, path: String) = all.firstOrNull { it.equals(path, ignoreCase = true) }
}

/**
 * Folder yang dibuat pengguna, termasuk yang masih kosong (artworks/folders.json). Folder yang berisi buku selalu
 * terbaca dari bukunya, jadi berkas ini boleh hilang tanpa merusak susunan rak. Semua fungsi memblokir.
 */
class FolderStore(private val root: File) {
    constructor(store: ArtworkStore) : this(store.root)

    private val file get() = File(root, FILE)

    fun list(): List<String> = runCatching { parse(file.readText()) }.getOrDefault(emptyList())

    fun add(path: String) = save(list() + path)

    @Synchronized
    fun save(paths: List<String>) {
        val clean = paths.map(Folders::normalize).filter { it.isNotEmpty() }.distinct()
        val tmp = File(root, "$FILE.tmp")
        tmp.writeText(JSONObject().put("folders", JSONArray().apply { clean.forEach { put(JSONObject().put("path", it)) } }).toString())
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }

    /** Tambahkan folder dari berkas cadangan [text]. */
    fun merge(text: String) = save(list() + parse(text))

    fun text(): String? = file.takeIf { it.exists() }?.readText()

    /**
     * Ganti nama atau pindahkan folder [from] menjadi [to] ("" = bubarkan: isinya naik satu tingkat lewat [Folders.parent]).
     * Mengembalikan id buku yang berpindah, untuk dikirim ke perangkat lain.
     */
    fun move(notebooks: NotebookStore, from: String, to: String): List<String> {
        val moved = ArrayList<String>()
        for (nb in notebooks.list()) {
            val now = Folders.normalize(nb.folder)
            val next = Folders.moved(now, from, to)
            if (next == now) continue
            notebooks.updateShelf(nb) { it.copy(folder = next) }
            moved.add(nb.id)
        }
        val keep = list().map { Folders.moved(it, from, to) }
        save(if (to.isEmpty()) keep else keep + to)
        return moved
    }

    /** Hapus folder tanpa menghapus isinya: buku dan subfoldernya pindah ke folder di atasnya. */
    fun dissolve(notebooks: NotebookStore, path: String): List<String> {
        val up = Folders.parent(path)
        val moved = move(notebooks, path, up)
        save(list().filter { it != path } + listOfNotNull(up.takeIf { it.isNotEmpty() }))
        return moved
    }

    companion object {
        const val FILE = "folders.json"

        private fun parse(text: String): List<String> = JSONObject(text).optJSONArray("folders")
            ?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("path")?.takeIf(String::isNotBlank) } }.orEmpty()
    }
}
