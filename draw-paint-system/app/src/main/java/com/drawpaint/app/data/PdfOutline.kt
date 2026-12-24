package com.drawpaint.app.data

import java.io.ByteArrayOutputStream
import java.util.zip.Inflater

/**
 * Pembaca daftar isi (bookmark/outline) PDF, tanpa library tambahan. PdfRenderer bawaan Android tidak menyediakan
 * outline, jadi file PDF dipindai langsung: semua objek "N G obj" (termasuk di dalam object stream terkompresi), lalu
 * pohon halaman dan pohon outline dari katalog. PDF terenkripsi atau rusak menghasilkan daftar kosong.
 */
object PdfOutline {
    data class Item(val title: String, val pageIndex: Int, val level: Int)

    const val MAX_BYTES = 80L * 1024 * 1024
    private const val MAX_ITEMS = 2000

    fun read(bytes: ByteArray): List<Item> = runCatching { Doc(bytes).outline() }.getOrDefault(emptyList())

    // ------------------------------------------------------------------ nilai PDF

    private sealed interface V
    private data class Num(val v: Double) : V
    private class Str(val b: ByteArray) : V
    private data class Name(val v: String) : V
    private data class Arr(val v: List<V>) : V
    private data class Dict(val v: Map<String, V>) : V
    private data class Ref(val num: Int) : V
    private data object Null : V
    private data class Bool(val v: Boolean) : V
    private data class Kw(val v: String) : V

    private class Obj(val value: V, val stream: ByteArray?, val pos: Int)

    /** Pengurai nilai PDF dari teks Latin-1 (1 karakter = 1 byte). */
    private class Parser(val s: String, var i: Int) {
        private fun ws() {
            while (i < s.length) {
                val c = s[i]
                if (c == '%') { while (i < s.length && s[i] != '\n' && s[i] != '\r') i++ }
                else if (c == ' ' || c == '\n' || c == '\r' || c == '\t' || c == '\u000C' || c == '\u0000') i++
                else break
            }
        }

        private fun delim(c: Char) = c in " \t\r\n\u000C\u0000()<>[]{}/%"

        fun value(depth: Int = 0): V {
            if (depth > 64) throw IllegalStateException("terlalu dalam")
            ws()
            if (i >= s.length) return Null
            val c = s[i]
            return when {
                s.startsWith("<<", i) -> {
                    i += 2
                    val m = LinkedHashMap<String, V>()
                    while (true) {
                        ws()
                        if (i >= s.length) break
                        if (s.startsWith(">>", i)) { i += 2; break }
                        val k = value(depth + 1)
                        if (k !is Name) continue // kunci rusak: lewati
                        m[k.v] = value(depth + 1)
                    }
                    Dict(m)
                }
                c == '[' -> {
                    i++
                    val out = ArrayList<V>()
                    while (true) {
                        ws()
                        if (i >= s.length) break
                        if (s[i] == ']') { i++; break }
                        out.add(value(depth + 1))
                    }
                    Arr(out)
                }
                c == '/' -> {
                    i++
                    val sb = StringBuilder()
                    while (i < s.length && !delim(s[i])) {
                        if (s[i] == '#' && i + 2 < s.length) {
                            val h = s.substring(i + 1, i + 3).toIntOrNull(16)
                            if (h != null) { sb.append(h.toChar()); i += 3; continue }
                        }
                        sb.append(s[i]); i++
                    }
                    Name(sb.toString())
                }
                c == '(' -> literal()
                c == '<' -> hex()
                c == '+' || c == '-' || c == '.' || c.isDigit() -> number()
                else -> {
                    val st = i
                    while (i < s.length && !delim(s[i])) i++
                    if (i == st) { i++; return Kw(c.toString()) }
                    when (val w = s.substring(st, i)) {
                        "true" -> Bool(true); "false" -> Bool(false); "null" -> Null
                        else -> Kw(w)
                    }
                }
            }
        }

        private fun number(): V {
            val st = i
            i++
            while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
            val n = s.substring(st, i).toDoubleOrNull() ?: return Kw(s.substring(st, i))
            // "12 0 R" = referensi objek.
            val save = i
            if (n >= 0 && n == Math.floor(n)) {
                ws()
                val g0 = i
                while (i < s.length && s[i].isDigit()) i++
                if (i > g0) {
                    ws()
                    if (i < s.length && s[i] == 'R' && (i + 1 >= s.length || delim(s[i + 1]))) { i++; return Ref(n.toInt()) }
                }
            }
            i = save
            return Num(n)
        }

        private fun literal(): V {
            i++ // (
            val out = ByteArrayOutputStream()
            var depth = 1
            while (i < s.length) {
                val c = s[i++]
                when (c) {
                    '(' -> { depth++; out.write(c.code) }
                    ')' -> { depth--; if (depth == 0) break; out.write(c.code) }
                    '\\' -> {
                        if (i >= s.length) break
                        when (val e = s[i++]) {
                            'n' -> out.write('\n'.code); 'r' -> out.write('\r'.code); 't' -> out.write('\t'.code)
                            'b' -> out.write(8); 'f' -> out.write(12)
                            '\r' -> { if (i < s.length && s[i] == '\n') i++ }
                            '\n' -> {}
                            in '0'..'7' -> {
                                var v = e - '0'; var k = 0
                                while (k < 2 && i < s.length && s[i] in '0'..'7') { v = v * 8 + (s[i] - '0'); i++; k++ }
                                out.write(v and 0xFF)
                            }
                            else -> out.write(e.code and 0xFF)
                        }
                    }
                    else -> out.write(c.code and 0xFF)
                }
            }
            return Str(out.toByteArray())
        }

        private fun hex(): V {
            i++ // <
            val sb = StringBuilder()
            while (i < s.length && s[i] != '>') { if (s[i].isLetterOrDigit()) sb.append(s[i]); i++ }
            i++
            if (sb.length % 2 == 1) sb.append('0')
            return Str(ByteArray(sb.length / 2) { k -> sb.substring(k * 2, k * 2 + 2).toInt(16).toByte() })
        }
    }

    // ------------------------------------------------------------------ dokumen

    private class Doc(bytes: ByteArray) {
        val s = String(bytes, Charsets.ISO_8859_1)
        val objs = HashMap<Int, Obj>()
        val trailers = ArrayList<Dict>()

        init {
            val head = Regex("(?<![0-9])(\\d{1,9})\\s+(\\d{1,5})\\s+obj\\b")
            for (m in head.findAll(s)) {
                val num = m.groupValues[1].toIntOrNull() ?: continue
                val p = Parser(s, m.range.last + 1)
                val v = runCatching { p.value() }.getOrNull() ?: continue
                var stream: ByteArray? = null
                if (v is Dict) {
                    val after = Parser(s, p.i)
                    val save = after.i
                    val kw = runCatching { after.value() }.getOrNull()
                    if (kw is Kw && kw.v == "stream") {
                        var st = after.i
                        if (st < s.length && s[st] == '\r') st++
                        if (st < s.length && s[st] == '\n') st++
                        val len = (v.v["Length"] as? Num)?.v?.toInt()
                        val end = if (len != null && st + len <= s.length && s.startsWith("endstream", skipWs(st + len))) st + len
                        else s.indexOf("endstream", st).takeIf { it >= 0 } ?: s.length
                        stream = s.substring(st, end).toByteArray(Charsets.ISO_8859_1)
                    } else after.i = save
                    if (v.v["Root"] != null) trailers.add(v)
                }
                put(num, Obj(v, stream, m.range.first))
            }
            // Trailer klasik.
            Regex("trailer\\s*<<").findAll(s).forEach { m ->
                (runCatching { Parser(s, m.range.last - 1).value() }.getOrNull() as? Dict)?.let { trailers.add(it) }
            }
            // Objek di dalam object stream (PDF 1.5+).
            objs.values.filter { (it.value as? Dict)?.v?.get("Type") == Name("ObjStm") && it.stream != null }.toList().forEach { os ->
                val d = os.value as Dict
                val data = decode(d, os.stream!!) ?: return@forEach
                val text = String(data, Charsets.ISO_8859_1)
                val n = (d.v["N"] as? Num)?.v?.toInt() ?: return@forEach
                val first = (d.v["First"] as? Num)?.v?.toInt() ?: return@forEach
                val hp = Parser(text, 0)
                repeat(n.coerceAtMost(100_000)) {
                    val num = (hp.value() as? Num)?.v?.toInt() ?: return@forEach
                    val off = (hp.value() as? Num)?.v?.toInt() ?: return@forEach
                    val v = runCatching { Parser(text, first + off).value() }.getOrNull() ?: return@repeat
                    if (v is Dict && v.v["Root"] != null) trailers.add(v)
                    put(num, Obj(v, null, os.pos))
                }
            }
        }

        private fun skipWs(at: Int): Int { var k = at; while (k < s.length && s[k].isWhitespace()) k++; return k }

        /** Definisi yang muncul paling akhir di file menang (pembaruan bertahap). */
        private fun put(num: Int, o: Obj) {
            val old = objs[num]
            if (old == null || o.pos >= old.pos) objs[num] = o
        }

        fun decode(d: Dict, raw: ByteArray): ByteArray? {
            val f = d.v["Filter"]
            val name = (f as? Name)?.v ?: ((f as? Arr)?.v?.singleOrNull() as? Name)?.v
            if (f == null) return raw
            if (name != "FlateDecode") return null
            return runCatching {
                val inf = Inflater()
                inf.setInput(raw)
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16384)
                while (!inf.finished()) {
                    val k = inf.inflate(buf)
                    if (k == 0 && (inf.needsInput() || inf.needsDictionary())) break
                    out.write(buf, 0, k)
                    if (out.size() > 64 * 1024 * 1024) break
                }
                inf.end()
                out.toByteArray()
            }.getOrNull()
        }

        fun get(v: V?, hops: Int = 0): V? = if (v is Ref && hops < 32) get(objs[v.num]?.value, hops + 1) else v
        fun dict(v: V?) = get(v) as? Dict
        fun arr(v: V?) = get(v) as? Arr

        fun catalog(): Dict? {
            trailers.asReversed().forEach { t -> if (t.v["Encrypt"] != null) return null; dict(t.v["Root"])?.let { return it } }
            return objs.values.sortedByDescending { it.pos }.map { it.value }.filterIsInstance<Dict>().firstOrNull { it.v["Type"] == Name("Catalog") }
        }

        /** Nomor objek halaman -> indeks halaman (urutan pohon halaman). */
        fun pages(root: Dict): Map<Int, Int> {
            val out = LinkedHashMap<Int, Int>()
            val seen = HashSet<Int>()
            fun walk(ref: V?, depth: Int) {
                if (depth > 64) return
                val num = (ref as? Ref)?.num
                if (num != null && !seen.add(num)) return
                val d = dict(ref) ?: return
                val kids = arr(d.v["Kids"])
                if (kids != null && d.v["Type"] != Name("Page")) kids.v.forEach { walk(it, depth + 1) }
                else if (num != null) out[num] = out.size
            }
            walk(root.v["Pages"], 0)
            return out
        }

        fun text(v: V?): String {
            val b = (get(v) as? Str)?.b ?: return ""
            val t = when {
                b.size >= 2 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte() -> String(b, 2, b.size - 2, Charsets.UTF_16BE)
                b.size >= 3 && b[0] == 0xEF.toByte() && b[1] == 0xBB.toByte() && b[2] == 0xBF.toByte() -> String(b, 3, b.size - 3, Charsets.UTF_8)
                else -> String(b, Charsets.ISO_8859_1)
            }
            return t.replace(Regex("[\\u0000-\\u001F]"), " ").replace(Regex("\\s+"), " ").trim()
        }

        private fun nameKey(v: V?): String? = when (val x = get(v)) {
            is Name -> x.v
            is Str -> String(x.b, Charsets.ISO_8859_1)
            else -> null
        }

        /** Cari tujuan bernama di katalog (/Dests) atau pohon nama (/Names /Dests). */
        fun named(root: Dict, key: String): V? {
            dict(root.v["Dests"])?.v?.get(key)?.let { return it }
            val tree = dict(dict(root.v["Names"])?.v?.get("Dests")) ?: return null
            val seen = HashSet<Dict>()
            fun search(node: Dict, depth: Int): V? {
                if (depth > 32 || !seen.add(node)) return null
                arr(node.v["Names"])?.v?.let { a -> var k = 0; while (k + 1 < a.size) { if (nameKey(a[k]) == key) return a[k + 1]; k += 2 } }
                arr(node.v["Kids"])?.v?.forEach { kid -> dict(kid)?.let { search(it, depth + 1)?.let { r -> return r } } }
                return null
            }
            return search(tree, 0)
        }

        fun destPage(root: Dict, pages: Map<Int, Int>, item: Dict): Int? {
            var dest: V? = item.v["Dest"]
            if (dest == null) {
                val a = dict(item.v["A"])
                if (a != null && a.v["S"] == Name("GoTo")) dest = a.v["D"]
            }
            repeat(3) {
                val d = get(dest)
                when {
                    d is Arr -> {
                        val target = d.v.firstOrNull()
                        if (target is Ref) return pages[target.num]
                        if (target is Num) return target.v.toInt()
                        return null
                    }
                    d is Dict -> dest = d.v["D"]
                    d is Name || d is Str -> dest = named(root, nameKey(d) ?: return null)
                    else -> return null
                }
            }
            return null
        }

        fun outline(): List<Item> {
            val root = catalog() ?: return emptyList()
            val pages = pages(root)
            val out = ArrayList<Item>()
            val seen = HashSet<Int>()
            fun walk(first: V?, level: Int) {
                var cur = first
                var guard = 0
                while (cur != null && out.size < MAX_ITEMS && guard++ < 10_000) {
                    val num = (cur as? Ref)?.num
                    if (num != null && !seen.add(num)) return
                    val d = dict(cur) ?: return
                    val title = text(d.v["Title"])
                    val page = destPage(root, pages, d)
                    if (title.isNotEmpty() && page != null && page >= 0) out.add(Item(title, page, level))
                    if (level < 16) walk(d.v["First"], level + 1)
                    cur = d.v["Next"]
                }
            }
            walk(dict(root.v["Outlines"])?.v?.get("First"), 0)
            return out
        }
    }

    /**
     * Jadikan entri daftar isi buku: satu entri per halaman (bookmark pertama di halaman itu), tingkat 0–1,
     * judul paling panjang 80 karakter. [pageIds] = id halaman buku sesuai urutan halaman PDF.
     */
    fun toOutline(items: List<Item>, pageIds: List<String>): List<OutlineEntry> {
        val used = HashSet<String>()
        return items.mapNotNull { item ->
            val id = pageIds.getOrNull(item.pageIndex) ?: return@mapNotNull null
            if (!used.add(id)) return@mapNotNull null
            OutlineEntry(id, item.title.take(80), item.level.coerceIn(0, 1))
        }
    }
}
