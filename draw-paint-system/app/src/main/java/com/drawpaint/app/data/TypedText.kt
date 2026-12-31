package com.drawpaint.app.data

import com.drawpaint.app.engine.LayerType
import com.drawpaint.app.engine.ObjectMath
import com.drawpaint.app.engine.RichText
import com.drawpaint.app.engine.Tables
import com.drawpaint.app.engine.TextArt
import com.drawpaint.app.engine.VectorStroke

/** Teks yang diketik di halaman, untuk pencarian, pratinjau web, dan lapisan teks di PDF. */
object TypedText {
    /** Satu entri per paragraf; [rows] = satu entri per baris yang tampak, supaya letaknya di PDF tepat. */
    fun of(store: ArtworkStore, pageId: String, rows: Boolean = false): List<TextLine> = runCatching {
        store.meta(pageId).layers.filter { it.type == LayerType.OBJECT && it.visible }
            .flatMap { l -> store.vectors(pageId, l.id) }
            .sortedBy { it.quad[1] }
            .flatMap { lines(it, rows) }
    }.getOrDefault(emptyList())

    fun lines(s: VectorStroke, rows: Boolean): List<TextLine> = if (s.obj?.let(Tables::words).isNullOrEmpty()) emptyList() else TextArt.all(s).flatMap { box(it, rows) }

    private fun box(own: VectorStroke, rows: Boolean): List<TextLine> {
        val spec = own.obj!!.text!!
        val entry = entries(own)
        return if (rows) TextArt.layout(spec).let { laid -> (0 until laid.lineCount).mapNotNull { entry(laid.getLineStart(it), laid.getLineVisibleEnd(it).coerceAtLeast(laid.getLineStart(it))) } }
        else spec.body.paras.indices.mapNotNull { entry(spec.body.paraStart(it), spec.body.paraEnd(it)) }
    }

    /** Paragraf ke-[index] kotak teks [own]; null = kosong. */
    fun para(own: VectorStroke, index: Int): TextLine? = own.obj!!.text!!.body.let { entries(own)(it.paraStart(index), it.paraEnd(index)) }

    private fun entries(own: VectorStroke): (Int, Int) -> TextLine? {
        val o = own.obj!!; val spec = o.text!!
        val laid = TextArt.layout(spec)
        val m = ObjectMath.matrix(own.quad, o.width, o.height)
        fun entry(from: Int, to: Int): TextLine? {
            val words = spec.body.text.substring(from, to).replace(RichText.MARK.toString(), "").trim()
            if (words.isEmpty()) return null
            val a = laid.getLineForOffset(from); val b = laid.getLineForOffset(maxOf(from, to - 1))
            val l = (a..b).minOf { laid.getLineLeft(it) } + spec.pad; val r = (a..b).maxOf { laid.getLineRight(it) } + spec.pad
            val t = laid.getLineTop(a) + spec.pad; val d = laid.getLineBottom(b) + spec.pad
            val box = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
            for ((x, y) in listOf(l to t, r to t, r to d, l to d)) {
                val px = m[0] * x + m[2] * y + m[4]; val py = m[1] * x + m[3] * y + m[5]
                box[0] = minOf(box[0], px); box[1] = minOf(box[1], py); box[2] = maxOf(box[2], px); box[3] = maxOf(box[3], py)
            }
            return TextLine(listOf(words), box)
        }
        return ::entry
    }
}
