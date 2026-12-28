package com.drawpaint.app.data

import android.graphics.Bitmap
import com.drawpaint.app.engine.CharStyle
import com.drawpaint.app.engine.LayerType
import com.drawpaint.app.engine.ListKind
import com.drawpaint.app.engine.PageObject
import com.drawpaint.app.engine.RichText
import com.drawpaint.app.engine.Tables
import com.drawpaint.app.engine.TextSide
import com.drawpaint.app.engine.TextSpec
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.roundToInt
import com.drawpaint.app.engine.ObjectMath

/** Tulisan satu halaman yang bisa dibaca sebagai teks, urut dari atas ke bawah. */
class PageWords(val blocks: List<Block>) {
    sealed interface Block { val top: Float }
    /** Kotak teks yang diketik, dengan gayanya. [scale] = perbesaran kotaknya di halaman. */
    class Typed(override val top: Float, val spec: TextSpec, val scale: Float) : Block
    /** Tabel [table] dengan isi selnya. */
    class Grid(override val top: Float, val table: PageObject, val scale: Float) : Block {
        val rows get() = (0 until Tables.count(table)).map { Tables.text(table, it) }.chunked(table.shape!!.cols)
    }
    /** Paragraf biasa: tulisan tangan yang dikenali atau teks dokumen. */
    class Plain(override val top: Float, val text: String) : Block

    val isEmpty get() = blocks.isEmpty()

    fun plain(): String = blocks.joinToString("\n") { b -> when (b) { is Typed -> listed(b.spec.body); is Plain -> b.text
        is Grid -> b.rows.joinToString("\n") { r -> r.joinToString("\t") { it?.body?.let(::listed).orEmpty().replace('\n', ' ') } } } }

    companion object {
        /** [ink] = hasil pengenalan tulisan tangan halaman ini, bila ada. */
        fun of(store: ArtworkStore, pageId: String, ink: List<TextLine>): PageWords {
            val typed = runCatching {
                store.meta(pageId).layers.filter { it.type == LayerType.OBJECT && it.visible }.flatMap { store.vectors(pageId, it.id) }.mapNotNull { s ->
                    val o = s.obj ?: return@mapNotNull null
                    val top = minOf(s.quad[1], s.quad[3], s.quad[5], s.quad[7]); val scale = ObjectMath.scaleY(s.quad, o.height)
                    if (Tables.of(o)) return@mapNotNull if (o.cells.isEmpty()) null else Grid(top, o, scale)
                    Typed(top, o.text?.takeIf { it.body.text.isNotBlank() } ?: return@mapNotNull null, scale)
                }
            }.getOrDefault(emptyList())
            val doc = DocText(PdfText.load(store.dir(pageId)))
            // Teks dokumen tetap satu blok supaya urutan bacanya (misalnya dua kolom) tidak teracak.
            val printed = if (doc.isEmpty) emptyList() else listOf(Plain(doc.rows.minOf { it.box[1] }, doc.text(0, doc.length)))
            // Kurung, panah, dan gambar kecil terbaca sebagai tanda baca saja.
            val written = ink.filter { l -> l.text.any { it.isLetterOrDigit() } }.map { Plain(it.bounds[1], it.text) }
            return PageWords((typed + printed + written).sortedBy { it.top })
        }

        /** Daftar dan centang dengan tanda di depannya. */
        internal fun listed(t: RichText): String {
            val numbers = t.numbers()
            return t.paras.indices.joinToString("\n") { i ->
                val p = t.paras[i]
                "  ".repeat(p.level) + mark(p.list, numbers[i]) + clean(t.text.substring(t.paraStart(i), t.paraEnd(i)))
            }
        }

        internal fun mark(k: ListKind, n: Int) = when (k) { ListKind.NONE -> ""; ListKind.BULLET -> "\u2022 "; ListKind.NUMBER -> "$n. "; ListKind.CHECK -> "\u2610 "; ListKind.DONE -> "\u2611 " }
        internal fun clean(s: String) = s.replace(RichText.MARK.toString(), "")
    }
}

/** Dokumen Word (.docx) sederhana: judul, paragraf bergaya, daftar, dan gambar. */
class WordExport(out: OutputStream) {
    private val zip = ZipOutputStream(out.buffered(1 shl 16))
    private val body = StringBuilder()
    private var pictures = 0
    /** Tiap daftar bernomor mulai lagi dari 1. */
    private var numbered = 0

    /** [fresh] = mulai di halaman baru. */
    fun heading(text: String, fresh: Boolean) {
        body.append("<w:p><w:pPr><w:pStyle w:val=\"Heading1\"/>").append(if (fresh) "<w:pageBreakBefore/>" else "").append("</w:pPr>").append(run(text)).append("</w:p>")
    }

    fun paragraph(text: String) { body.append("<w:p>").append(run(text)).append("</w:p>") }

    /** [ptPerPx] = ukuran huruf Word untuk satu piksel dokumen. */
    fun rich(spec: TextSpec, ptPerPx: Float) {
        val t = spec.body
        val numbers = t.numbers()
        var counting = false
        for (i in t.paras.indices) {
            val p = t.paras[i]
            val a = t.paraStart(i); val b = t.paraEnd(i)
            if (p.list == ListKind.NUMBER) { if (!counting || numbers[i] == 1 && p.level == 0) numbered++; counting = true }
            else if (p.list == ListKind.NONE) counting = false
            body.append("<w:p><w:pPr>")
            when (p.list) {
                ListKind.BULLET -> body.append("<w:numPr><w:ilvl w:val=\"${p.level}\"/><w:numId w:val=\"1\"/></w:numPr>")
                ListKind.NUMBER -> body.append("<w:numPr><w:ilvl w:val=\"${p.level}\"/><w:numId w:val=\"${numbered + 1}\"/></w:numPr>")
                else -> if (p.level > 0) body.append("<w:ind w:left=\"${p.level * 420}\"/>")
            }
            if (p.side != TextSide.START) body.append("<w:jc w:val=\"${if (p.side == TextSide.CENTER) "center" else "right"}\"/>")
            body.append("</w:pPr>")
            if (p.list.checkable) body.append(run(PageWords.mark(p.list, 0), t.styleAt(a).copy(underline = false, strike = false, marker = null), spec, ptPerPx))
            var at = a
            while (at < b) {
                val style = t.styleAt(at); var end = at + 1
                while (end < b && t.styleAt(end) == style) end++
                body.append(run(PageWords.clean(t.text.substring(at, end)), style, spec, ptPerPx))
                at = end
            }
            body.append("</w:p>")
        }
    }

    /** Tabel [o] selebar halaman, dengan perbandingan kolom yang sama. */
    fun table(o: PageObject, ptPerPx: Float) {
        val s = o.shape!!; val x = Tables.xs(o)
        val wide = List(s.cols) { ((x[it + 1] - x[it]) / o.width * PAGE_DXA).roundToInt() }
        val ink = if (light(s.color)) "808080" else hex(s.color)
        val line = "w:val=\"single\" w:sz=\"${(s.line * ptPerPx * 8).roundToInt().coerceIn(4, 48)}\" w:space=\"0\" w:color=\"$ink\""
        body.append("<w:tbl><w:tblPr><w:tblW w:w=\"$PAGE_DXA\" w:type=\"dxa\"/><w:tblBorders>")
        for (side in listOf("top", "left", "bottom", "right", "insideH", "insideV")) body.append("<w:$side $line/>")
        body.append("</w:tblBorders><w:tblLayout w:type=\"fixed\"/></w:tblPr><w:tblGrid>")
        wide.forEach { body.append("<w:gridCol w:w=\"$it\"/>") }
        body.append("</w:tblGrid>")
        for (r in 0 until s.rows) {
            val head = s.head && r == 0
            body.append("<w:tr><w:trPr><w:cantSplit/>").append(if (head) "<w:tblHeader/>" else "").append("</w:trPr>")
            for (c in 0 until s.cols) {
                body.append("<w:tc><w:tcPr><w:tcW w:w=\"${wide[c]}\" w:type=\"dxa\"/>").append(if (head) "<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"E8E8EC\"/>" else "").append("<w:vAlign w:val=\"center\"/></w:tcPr>")
                Tables.text(o, r * s.cols + c)?.let { rich(it, ptPerPx) } ?: body.append("<w:p/>")
                body.append("</w:tc>")
            }
            body.append("</w:tr>")
        }
        // Tanpa paragraf di antaranya, dua tabel berurutan menyatu di Word.
        body.append("</w:tbl><w:p/>")
    }

    /** Gambar selebar [widthMm]. */
    fun picture(bmp: Bitmap, widthMm: Float) {
        val n = ++pictures
        val bytes = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray()
        put("word/media/image$n.jpg", bytes)
        val cx = (widthMm * EMU_MM).roundToInt(); val cy = (widthMm * EMU_MM * bmp.height / bmp.width).roundToInt()
        body.append("<w:p><w:r><w:drawing><wp:inline distT=\"0\" distB=\"0\" distL=\"0\" distR=\"0\"><wp:extent cx=\"$cx\" cy=\"$cy\"/><wp:docPr id=\"$n\" name=\"image$n\"/>" +
            "<a:graphic><a:graphicData uri=\"http://schemas.openxmlformats.org/drawingml/2006/picture\"><pic:pic><pic:nvPicPr><pic:cNvPr id=\"$n\" name=\"image$n.jpg\"/><pic:cNvPicPr/></pic:nvPicPr>" +
            "<pic:blipFill><a:blip r:embed=\"img$n\"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill><pic:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"$cx\" cy=\"$cy\"/></a:xfrm>" +
            "<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></pic:spPr></pic:pic></a:graphicData></a:graphic></wp:inline></w:drawing></w:r></w:p>")
    }

    fun finish() {
        put("word/document.xml", (HEAD + "<w:document $SPACES><w:body>$body<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/>" +
            "<w:pgMar w:top=\"1134\" w:right=\"1134\" w:bottom=\"1134\" w:left=\"1134\" w:header=\"567\" w:footer=\"567\" w:gutter=\"0\"/></w:sectPr></w:body></w:document>").toByteArray())
        put("word/_rels/document.xml.rels", (HEAD + "<Relationships xmlns=\"$REL_NS\"><Relationship Id=\"s\" Type=\"$REL/styles\" Target=\"styles.xml\"/>" +
            "<Relationship Id=\"n\" Type=\"$REL/numbering\" Target=\"numbering.xml\"/>" +
            (1..pictures).joinToString("") { "<Relationship Id=\"img$it\" Type=\"$REL/image\" Target=\"media/image$it.jpg\"/>" } + "</Relationships>").toByteArray())
        put("word/styles.xml", (HEAD + "<w:styles $SPACES><w:docDefaults><w:rPrDefault><w:rPr><w:rFonts w:ascii=\"Calibri\" w:hAnsi=\"Calibri\" w:cs=\"Calibri\"/><w:sz w:val=\"22\"/></w:rPr></w:rPrDefault>" +
            "<w:pPrDefault><w:pPr><w:spacing w:after=\"120\" w:line=\"276\" w:lineRule=\"auto\"/></w:pPr></w:pPrDefault></w:docDefaults><w:style w:type=\"paragraph\" w:default=\"1\" w:styleId=\"Normal\"><w:name w:val=\"Normal\"/></w:style>" +
            "<w:style w:type=\"paragraph\" w:styleId=\"Heading1\"><w:name w:val=\"heading 1\"/><w:basedOn w:val=\"Normal\"/><w:next w:val=\"Normal\"/><w:pPr><w:keepNext/><w:spacing w:before=\"240\" w:after=\"120\"/><w:outlineLvl w:val=\"0\"/></w:pPr>" +
            "<w:rPr><w:b/><w:sz w:val=\"30\"/></w:rPr></w:style></w:styles>").toByteArray())
        val levels = { format: (Int) -> String -> (0..RichText.MAX_LEVEL).joinToString("") { l -> "<w:lvl w:ilvl=\"$l\"><w:start w:val=\"1\"/>${format(l)}<w:lvlJc w:val=\"left\"/><w:pPr><w:ind w:left=\"${420 * (l + 1)}\" w:hanging=\"320\"/></w:pPr></w:lvl>" } }
        put("word/numbering.xml", (HEAD + "<w:numbering $SPACES><w:abstractNum w:abstractNumId=\"0\"><w:multiLevelType w:val=\"hybridMultilevel\"/>" + levels { "<w:numFmt w:val=\"bullet\"/><w:lvlText w:val=\"\u2022\"/>" } + "</w:abstractNum>" +
            "<w:abstractNum w:abstractNumId=\"1\"><w:multiLevelType w:val=\"hybridMultilevel\"/>" + levels { l -> "<w:numFmt w:val=\"decimal\"/><w:lvlText w:val=\"%${l + 1}.\"/>" } + "</w:abstractNum>" +
            "<w:num w:numId=\"1\"><w:abstractNumId w:val=\"0\"/></w:num>" +
            (1..numbered).joinToString("") { "<w:num w:numId=\"${it + 1}\"><w:abstractNumId w:val=\"1\"/><w:lvlOverride w:ilvl=\"0\"><w:startOverride w:val=\"1\"/></w:lvlOverride></w:num>" } + "</w:numbering>").toByteArray())
        put("_rels/.rels", (HEAD + "<Relationships xmlns=\"$REL_NS\"><Relationship Id=\"d\" Type=\"$REL/officeDocument\" Target=\"word/document.xml\"/></Relationships>").toByteArray())
        put("[Content_Types].xml", (HEAD + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
            "<Default Extension=\"xml\" ContentType=\"application/xml\"/><Default Extension=\"jpg\" ContentType=\"image/jpeg\"/>" +
            "<Override PartName=\"/word/document.xml\" ContentType=\"$WML.document.main+xml\"/><Override PartName=\"/word/styles.xml\" ContentType=\"$WML.styles+xml\"/>" +
            "<Override PartName=\"/word/numbering.xml\" ContentType=\"$WML.numbering+xml\"/></Types>").toByteArray())
        zip.finish(); zip.flush()
    }

    private fun put(name: String, bytes: ByteArray) { zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry() }

    private fun run(text: String, style: CharStyle? = null, spec: TextSpec? = null, ptPerPx: Float = 1f): String {
        val s = StringBuilder("<w:r>")
        if (spec != null) {
            s.append("<w:rPr>")
            fontName(style?.font ?: spec.font)?.let { s.append("<w:rFonts w:ascii=\"${esc(it)}\" w:hAnsi=\"${esc(it)}\" w:cs=\"${esc(it)}\"/>") }
            if (style?.bold == true) s.append("<w:b/>")
            if (style?.italic == true) s.append("<w:i/>")
            if (style?.strike == true) s.append("<w:strike/>")
            val color = style?.color ?: spec.color
            // Warna terang untuk kertas gelap tidak terbaca di halaman Word yang putih.
            if (!light(color)) s.append("<w:color w:val=\"${hex(color)}\"/>")
            s.append("<w:sz w:val=\"${((style?.size ?: spec.size) * ptPerPx * 2).roundToInt().coerceIn(12, 288)}\"/>")
            if (style?.underline == true) s.append("<w:u w:val=\"single\"/>")
            style?.marker?.let { s.append("<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"${hex(it)}\"/>") }
            s.append("</w:rPr>")
        }
        return s.append("<w:t xml:space=\"preserve\">").append(esc(text)).append("</w:t></w:r>").toString()
    }

    /** Nama huruf yang dikenal Word: huruf pengganti kembali ke huruf Microsoft yang lebarnya sama. */
    private fun fontName(id: String): String? = when {
        id.startsWith("google:") -> Fonts.GOOGLE.firstOrNull { it.id == id }?.note ?: id.substringAfter(':')
        id.startsWith("file:") -> id.substringAfter(':').substringBeforeLast('.')
        else -> null
    }
    private fun light(c: Int) = ((c shr 16 and 0xFF) * 299 + (c shr 8 and 0xFF) * 587 + (c and 0xFF) * 114) / 1000 > 215
    private fun hex(c: Int) = "%06X".format(c and 0xFFFFFF)

    companion object {
        private const val HEAD = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
        private const val REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
        private const val REL_NS = "http://schemas.openxmlformats.org/package/2006/relationships"
        private const val WML = "application/vnd.openxmlformats-officedocument.wordprocessingml"
        private const val SPACES = "xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\" xmlns:r=\"$REL\" xmlns:wp=\"http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing\" " +
            "xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" xmlns:pic=\"http://schemas.openxmlformats.org/drawingml/2006/picture\""
        private const val EMU_MM = 36000f
        /** Lebar isi halaman A4 dikurangi tepinya, dalam 1/20 poin. */
        private const val PAGE_DXA = 9638

        /** Karakter kendali tidak sah di XML dan membuat Word menolak berkasnya. */
        internal fun esc(s: String): String {
            val o = StringBuilder(s.length)
            for (c in s) when {
                c == '&' -> o.append("&amp;"); c == '<' -> o.append("&lt;"); c == '>' -> o.append("&gt;"); c == '"' -> o.append("&quot;")
                c < ' ' && c != '\t' -> o.append(' ')
                c == '\uFFFE' || c == '\uFFFF' -> Unit
                else -> o.append(c)
            }
            return o.toString()
        }
    }
}
