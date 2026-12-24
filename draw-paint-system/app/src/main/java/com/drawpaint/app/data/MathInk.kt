package com.drawpaint.app.data

import kotlin.math.max
import kotlin.math.min

/**
 * Tulisan tangan rumus -> LaTeX. Pengenal tulisan ML Kit tidak punya mode matematika, jadi tata letak dianalisis dari
 * posisi goresan: garis pecahan (pembilang di atas, penyebut di bawah), pangkat (lebih kecil dan lebih tinggi dari
 * simbol sebelumnya), dan indeks bawah. Tiap potongan sebaris lalu dikenali sebagai teks biasa dan diubah ke LaTeX.
 */
object MathInk {
    sealed interface Node
    /** Potongan sebaris yang dikenali bersama (lebih akurat daripada per simbol). */
    class Run(val strokes: List<LoggedStroke>) : Node
    class Frac(val num: List<Node>, val den: List<Node>) : Node
    class Sup(val body: List<Node>) : Node
    class Sub(val body: List<Node>) : Node

    data class Result(val latex: String, val plain: String, val bounds: FloatArray?)

    private class Box(val strokes: List<LoggedStroke>) {
        val l = strokes.minOf { it.bounds[0] }; val t = strokes.minOf { it.bounds[1] }
        val r = strokes.maxOf { it.bounds[2] }; val b = strokes.maxOf { it.bounds[3] }
        val w get() = r - l
        val h get() = b - t
        val cy get() = (t + b) / 2
        /** Semua goresannya mendatar (minus, sama dengan): tidak dipakai sebagai acuan tinggi baris. */
        val flat get() = strokes.all { isFlat(it) }
    }

    private fun isFlat(s: LoggedStroke): Boolean {
        val w = s.bounds[2] - s.bounds[0]; val h = s.bounds[3] - s.bounds[1]
        return w > 0 && h <= w * 0.25f
    }

    // ------------------------------------------------------------------ tata letak

    fun parse(strokes: List<LoggedStroke>, depth: Int = 0): List<Node> {
        if (strokes.isEmpty()) return emptyList()
        if (depth > 12) return listOf(Run(strokes))
        // Garis pecahan: goresan mendatar dengan goresan tidak-mendatar di atas DAN di bawahnya dalam rentangnya.
        val bar = strokes.filter { isFlat(it) }.sortedByDescending { it.bounds[2] - it.bounds[0] }.firstOrNull { s ->
            val (l, _, r, _) = s.bounds.toList()
            val y = (s.bounds[1] + s.bounds[3]) / 2
            val inSpan = strokes.filter { o -> o !== s && !isFlat(o) && centerX(o) in l..r }
            inSpan.any { it.bounds[3] <= y + 1 } && inSpan.any { it.bounds[1] >= y - 1 }
        }
        if (bar != null) {
            val l = bar.bounds[0]; val r = bar.bounds[2]; val y = (bar.bounds[1] + bar.bounds[3]) / 2
            val rest = strokes.filter { it !== bar }
            val inside = rest.filter { centerX(it) in l..r }
            val num = inside.filter { centerY(it) < y }
            val den = inside.filter { centerY(it) >= y }
            val left = rest.filter { centerX(it) < l }
            val right = rest.filter { centerX(it) > r }
            return parse(left, depth + 1) + Frac(parse(num, depth + 1), parse(den, depth + 1)) + parse(right, depth + 1)
        }
        return scripts(symbols(strokes), depth)
    }

    private fun centerX(s: LoggedStroke) = (s.bounds[0] + s.bounds[2]) / 2
    private fun centerY(s: LoggedStroke) = (s.bounds[1] + s.bounds[3]) / 2

    /** Kelompokkan goresan jadi simbol: goresan yang rentang mendatarnya banyak bertumpuk (misal "+", "=", "x"). */
    private fun symbols(strokes: List<LoggedStroke>): List<Box> {
        val groups = ArrayList<MutableList<LoggedStroke>>()
        for (s in strokes.sortedBy { it.bounds[0] }) {
            val g = groups.lastOrNull()
            if (g != null) {
                val gl = g.minOf { it.bounds[0] }; val gr = g.maxOf { it.bounds[2] }
                val overlap = min(gr, s.bounds[2]) - max(gl, s.bounds[0])
                val narrower = min(gr - gl, s.bounds[2] - s.bounds[0]).coerceAtLeast(1f)
                if (overlap >= narrower * 0.5f) { g.add(s); continue }
            }
            groups.add(mutableListOf(s))
        }
        return groups.map { Box(it) }
    }

    /** Pangkat dan indeks bawah relatif ke simbol dasar terakhir. */
    private fun scripts(boxes: List<Box>, depth: Int): List<Node> {
        val out = ArrayList<Node>()
        var run = ArrayList<LoggedStroke>()
        var base: Box? = null
        var i = 0
        fun flush() { if (run.isNotEmpty()) { out.add(Run(run)); run = ArrayList() } }
        while (i < boxes.size) {
            val bx = boxes[i]
            val ref = base
            val kind = if (ref == null || bx.flat || bx.h >= ref.h * 0.8f) 0
            else if (bx.b < ref.t + ref.h * 0.45f) 1
            else if (bx.t > ref.t + ref.h * 0.55f) -1
            else 0
            if (kind == 0) {
                run.addAll(bx.strokes)
                if (!bx.flat && (ref == null || bx.h >= ref.h * 0.4f)) base = bx
                i++
                continue
            }
            // Kumpulkan simbol berurutan yang sama-sama pangkat (atau indeks).
            val group = ArrayList<LoggedStroke>()
            while (i < boxes.size) {
                val c = boxes[i]
                val same = if (kind == 1) c.cy < ref!!.t + ref.h * 0.4f && c.h < ref.h * 0.8f else c.cy > ref!!.t + ref.h * 0.6f && c.h < ref.h * 0.8f
                if (!same) break
                group.addAll(c.strokes); i++
            }
            flush()
            val body = parse(group, depth + 1)
            out.add(if (kind == 1) Sup(body) else Sub(body))
        }
        flush()
        return out
    }

    // ------------------------------------------------------------------ ke teks

    private val LATEX = linkedMapOf(
        "×" to "\\times ", "÷" to "\\div ", "·" to "\\cdot ", "≤" to "\\le ", "≥" to "\\ge ", "≠" to "\\neq ", "±" to "\\pm ",
        "π" to "\\pi ", "∞" to "\\infty ", "∫" to "\\int ", "Σ" to "\\sum ", "∑" to "\\sum ", "∆" to "\\Delta ", "Δ" to "\\Delta ",
        "α" to "\\alpha ", "β" to "\\beta ", "γ" to "\\gamma ", "θ" to "\\theta ", "λ" to "\\lambda ", "μ" to "\\mu ", "σ" to "\\sigma ",
        "→" to "\\to ", "≈" to "\\approx ",
    )

    /** Teks hasil pengenalan sebaris -> LaTeX (simbol khusus jadi perintah, akar jadi \sqrt{}). */
    fun runLatex(text: String): String {
        var s = text.trim().replace(Regex("\\s+"), " ")
        s = s.replace(Regex("√\\s*(\\([^()]*\\)|[A-Za-z0-9.]+)")) { m ->
            val v = m.groupValues[1]
            "\\sqrt{" + (if (v.startsWith("(") && v.endsWith(")")) v.substring(1, v.length - 1) else v) + "}"
        }
        s = s.replace("√", "\\sqrt{}")
        LATEX.forEach { (k, v) -> s = s.replace(k, v) }
        return s.replace(Regex(" +"), " ").replace(Regex(" (?=[}^_)])"), "").trim()
    }

    private fun group(latex: String) = if (latex.length == 1) latex else "{$latex}"

    suspend fun latex(nodes: List<Node>, recognize: suspend (List<LoggedStroke>) -> String): String {
        val sb = StringBuilder()
        for (n in nodes) {
            when (n) {
                is Run -> sb.append(runLatex(recognize(n.strokes)))
                is Frac -> sb.append("\\frac{").append(latex(n.num, recognize)).append("}{").append(latex(n.den, recognize)).append("}")
                is Sup -> sb.append("^").append(group(latex(n.body, recognize)))
                is Sub -> sb.append("_").append(group(latex(n.body, recognize)))
            }
        }
        return sb.toString().trim()
    }

    private const val SUPERS = "⁰¹²³⁴⁵⁶⁷⁸⁹⁺⁻⁼⁽⁾ⁿⁱ"
    private const val SUPER_SRC = "0123456789+-=()ni"
    private const val SUBS = "₀₁₂₃₄₅₆₇₈₉₊₋₌₍₎"
    private const val SUB_SRC = "0123456789+-=()"

    private fun mapAll(s: String, src: String, dst: String): String? =
        if (s.isNotEmpty() && s.all { it in src }) s.map { dst[src.indexOf(it)] }.joinToString("") else null

    /** Versi teks biasa untuk ditempel sebagai ketikan: x², a/b, √x. */
    suspend fun plain(nodes: List<Node>, recognize: suspend (List<LoggedStroke>) -> String): String {
        val sb = StringBuilder()
        for (n in nodes) {
            when (n) {
                is Run -> sb.append(recognize(n.strokes).trim())
                is Frac -> {
                    val a = plain(n.num, recognize); val b = plain(n.den, recognize)
                    fun wrap(x: String) = if (x.length <= 1 || x.all { it.isLetterOrDigit() }) x else "($x)"
                    sb.append(wrap(a)).append("/").append(wrap(b))
                }
                is Sup -> { val b = plain(n.body, recognize); sb.append(mapAll(b, SUPER_SRC, SUPERS) ?: "^($b)") }
                is Sub -> { val b = plain(n.body, recognize); sb.append(mapAll(b, SUB_SRC, SUBS) ?: "_($b)") }
            }
        }
        return sb.toString()
    }

    /** Kenali rumus dari [strokes]; [recognize] mengubah goresan sebaris jadi teks. Hasil tiap potongan diingat. */
    suspend fun recognize(strokes: List<LoggedStroke>, recognize: suspend (List<LoggedStroke>) -> String): Result {
        val ink = strokes.filter { !it.erase && it.count > 0 }
        if (ink.isEmpty()) return Result("", "", null)
        val nodes = parse(ink)
        val cache = HashMap<List<LoggedStroke>, String>()
        val cached: suspend (List<LoggedStroke>) -> String = { s -> cache[s] ?: recognize(s).also { cache[s] = it } }
        val b = floatArrayOf(ink.minOf { it.bounds[0] }, ink.minOf { it.bounds[1] }, ink.maxOf { it.bounds[2] }, ink.maxOf { it.bounds[3] })
        return Result(latex(nodes, cached), plain(nodes, cached), b)
    }
}
