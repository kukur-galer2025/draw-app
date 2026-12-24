package com.drawpaint.app.data

import com.drawpaint.app.tr
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Stiker dan elemen siap pakai untuk catatan (panah, kotak, tabel, stempel…). Digambar sebagai garis dan teks dalam
 * satuan milimeter supaya ukurannya sama di semua jenis kertas; [com.drawpaint.app.ui.renderSticker] mengubahnya jadi
 * gambar lalu ditempatkan seperti gambar biasa (bisa digeser, diubah ukuran, diputar).
 */
sealed interface StickerPart

/**
 * Garis berurutan [points] = x0, y0, x1, y1, … (mm). [closed] = bentuk tertutup. [fill] = warna isi ARGB (null =
 * tanpa isi). [ink] = garis memakai warna pena aktif; false = memakai [color].
 */
data class StickerLine(
    val points: List<Float>,
    val closed: Boolean = false,
    val fill: Int? = null,
    val ink: Boolean = true,
    val color: Int = 0,
    val width: Float = Stickers.STROKE_MM,
    val stroke: Boolean = true,
    /** Isi memakai warna pena aktif (titik bulat, misalnya). */
    val fillInk: Boolean = false,
) : StickerPart

/** Teks di titik ([x], [y]) = garis dasar; [center] = rata tengah pada x. Ukuran dalam mm. */
data class StickerText(
    val text: String,
    val x: Float,
    val y: Float,
    val size: Float,
    val bold: Boolean = false,
    val center: Boolean = true,
    val ink: Boolean = true,
    val color: Int = 0,
) : StickerPart

data class Sticker(val id: String, val name: String, val category: String, val width: Float, val height: Float, val parts: List<StickerPart>)

object Stickers {
    const val STROKE_MM = 0.5f
    private const val RED = 0xFFD32F2F.toInt()
    private const val NOTE_YELLOW = 0xFFFFF59D.toInt()
    private const val NOTE_FOLD = 0xFFFDD835.toInt()
    private const val HEADER_FILL = 0x22000000

    val CATEGORIES = listOf(tr("Panah"), tr("Bentuk"), tr("Tanda"), tr("Struktur"), tr("Stempel"))

    // ------------------------------------------------------------------ bantuan geometri

    private fun line(vararg p: Float, closed: Boolean = false, fill: Int? = null) = StickerLine(p.toList(), closed, fill)
    private fun rect(x: Float, y: Float, w: Float, h: Float, fill: Int? = null, ink: Boolean = true, color: Int = 0, width: Float = STROKE_MM, stroke: Boolean = true) =
        StickerLine(listOf(x, y, x + w, y, x + w, y + h, x, y + h), closed = true, fill = fill, ink = ink, color = color, width = width, stroke = stroke)

    /** Kepala panah di ujung (tx, ty) dari arah (fx, fy). */
    private fun head(fx: Float, fy: Float, tx: Float, ty: Float, len: Float = 3f): StickerLine {
        val dx = tx - fx; val dy = ty - fy
        val d = kotlin.math.sqrt(dx * dx + dy * dy).coerceAtLeast(0.001f)
        val ux = dx / d; val uy = dy / d
        val bx = tx - ux * len; val by = ty - uy * len
        val px = -uy * len * 0.55f; val py = ux * len * 0.55f
        return line(bx + px, by + py, tx, ty, bx - px, by - py)
    }

    /** Titik-titik kurva Bezier kuadrat. */
    private fun quad(x0: Float, y0: Float, cx: Float, cy: Float, x1: Float, y1: Float, n: Int = 24): List<Float> =
        (0..n).flatMap { i ->
            val t = i / n.toFloat(); val u = 1 - t
            listOf(u * u * x0 + 2 * u * t * cx + t * t * x1, u * u * y0 + 2 * u * t * cy + t * t * y1)
        }

    private fun circle(cx: Float, cy: Float, r: Float, n: Int = 40, fillInk: Boolean = false): StickerLine =
        StickerLine((0 until n).flatMap { i -> val a = 2 * PI * i / n; listOf(cx + r * cos(a).toFloat(), cy + r * sin(a).toFloat()) }, closed = true, fillInk = fillInk)

    /** Busur lingkaran dari sudut [a0] ke [a1] (radian) dengan kepala panah di ujungnya. */
    private fun arcArrow(cx: Float, cy: Float, r: Float, a0: Double, a1: Double): List<StickerPart> {
        val n = 32
        val pts = (0..n).flatMap { i -> val a = a0 + (a1 - a0) * i / n; listOf(cx + r * cos(a).toFloat(), cy + r * sin(a).toFloat()) }
        val ex = cx + r * cos(a1).toFloat(); val ey = cy + r * sin(a1).toFloat()
        val tx = -sin(a1).toFloat(); val ty = cos(a1).toFloat() // arah singgung (sudut bertambah)
        return listOf(StickerLine(pts), head(ex - tx * 3f, ey - ty * 3f, ex, ey))
    }

    private fun grid(cols: Int, rows: Int, cell: Float = 12f, rowH: Float = 7f, header: Boolean = true): List<StickerPart> {
        val w = cols * cell; val h = rows * rowH
        val parts = mutableListOf<StickerPart>()
        if (header) parts += rect(0f, 0f, w, rowH, fill = HEADER_FILL, stroke = false)
        parts += rect(0f, 0f, w, h)
        for (c in 1 until cols) parts += line(c * cell, 0f, c * cell, h)
        for (r in 1 until rows) parts += line(0f, r * rowH, w, r * rowH)
        return parts
    }

    /** Kotak bertajuk, misalnya "Definisi" atau "Rumus". */
    private fun titledBox(title: String, w: Float = 60f, h: Float = 30f): List<StickerPart> = listOf(
        rect(0f, 0f, w, 7f, fill = HEADER_FILL, stroke = false),
        rect(0f, 0f, w, h),
        line(0f, 7f, w, 7f),
        StickerText(title, 2.5f, 5f, 4f, bold = true, center = false),
    )

    private fun stamp(text: String, w: Float): List<StickerPart> = listOf(
        rect(0f, 0f, w, 13f, ink = false, color = RED, width = 0.8f),
        rect(1.5f, 1.5f, w - 3f, 10f, ink = false, color = RED, width = 0.4f),
        StickerText(text, w / 2, 9.2f, 6.5f, bold = true, ink = false, color = RED),
    )

    // ------------------------------------------------------------------ daftar stiker

    val ALL: List<Sticker> = listOf(
        // Panah
        Sticker("arrow", tr("Panah"), tr("Panah"), 30f, 8f, listOf(line(1f, 4f, 29f, 4f), head(1f, 4f, 29f, 4f))),
        Sticker("arrow_double", tr("Panah dua arah"), tr("Panah"), 30f, 8f,
            listOf(line(1f, 4f, 29f, 4f), head(1f, 4f, 29f, 4f), head(29f, 4f, 1f, 4f))),
        Sticker("arrow_curved", tr("Panah lengkung"), tr("Panah"), 30f, 14f,
            listOf(StickerLine(quad(1f, 12f, 15f, -4f, 29f, 12f)), head(15f, -4f, 29f, 12f))),
        Sticker("arrow_down", tr("Panah turun"), tr("Panah"), 8f, 24f, listOf(line(4f, 1f, 4f, 23f), head(4f, 1f, 4f, 23f))),
        Sticker("arrow_cycle", tr("Siklus"), tr("Panah"), 24f, 24f, arcArrow(12f, 12f, 10f, PI * 0.15, PI * 1.75)),

        // Bentuk
        Sticker("box", tr("Kotak kosong"), tr("Bentuk"), 40f, 24f, listOf(rect(0f, 0f, 40f, 24f))),
        Sticker("callout", tr("Balon kata"), tr("Bentuk"), 40f, 26f, listOf(
            line(0f, 0f, 40f, 0f, 40f, 18f, 16f, 18f, 8f, 26f, 9f, 18f, 0f, 18f, closed = true),
        )),
        Sticker("label", "Label", tr("Bentuk"), 36f, 12f, listOf(line(0f, 0f, 30f, 0f, 36f, 6f, 30f, 12f, 0f, 12f, closed = true), circle(30f, 6f, 1.2f))),
        Sticker("sticky", tr("Catatan tempel"), tr("Bentuk"), 36f, 36f, listOf(
            StickerLine(listOf(0f, 0f, 36f, 0f, 36f, 29f, 29f, 36f, 0f, 36f), closed = true, fill = NOTE_YELLOW, stroke = false),
            StickerLine(listOf(36f, 29f, 29f, 29f, 29f, 36f), closed = true, fill = NOTE_FOLD, stroke = false),
        )),
        Sticker("star", tr("Bintang"), tr("Bentuk"), 16f, 16f, listOf(
            StickerLine((0 until 10).flatMap { i ->
                val r = if (i % 2 == 0) 7.6f else 3.2f; val a = -PI / 2 + PI * i / 5
                listOf(8f + r * cos(a).toFloat(), 8.4f + r * sin(a).toFloat())
            }, closed = true),
        )),
        Sticker("divider", tr("Garis pemisah"), tr("Bentuk"), 60f, 6f, listOf(
            line(0f, 3f, 26f, 3f), line(34f, 3f, 60f, 3f), line(30f, 0.5f, 32.5f, 3f, 30f, 5.5f, 27.5f, 3f, closed = true),
        )),
        Sticker("brace", tr("Kurung kurawal"), tr("Bentuk"), 8f, 40f, listOf(
            StickerLine(quad(7f, 0.5f, 2f, 1f, 3.5f, 10f) + quad(3.5f, 10f, 4.5f, 19f, 0.5f, 20f).drop(2)),
            StickerLine(quad(0.5f, 20f, 4.5f, 21f, 3.5f, 30f) + quad(3.5f, 30f, 2f, 39f, 7f, 39.5f).drop(2)),
        )),

        // Tanda
        Sticker("check", tr("Centang"), tr("Tanda"), 12f, 10f, listOf(line(1f, 5.5f, 4.5f, 9f, 11f, 1f))),
        Sticker("cross", tr("Silang"), tr("Tanda"), 10f, 10f, listOf(line(1f, 1f, 9f, 9f), line(9f, 1f, 1f, 9f))),
        Sticker("question", tr("Tanya"), tr("Tanda"), 12f, 12f, listOf(circle(6f, 6f, 5.5f), StickerText("?", 6f, 8.8f, 7.5f, bold = true))),
        Sticker("exclaim", tr("Penting"), tr("Tanda"), 12f, 12f, listOf(circle(6f, 6f, 5.5f), StickerText("!", 6f, 8.8f, 7.5f, bold = true))),
        Sticker("number", tr("Nomor 1–3"), tr("Tanda"), 34f, 10f, listOf(
            circle(5f, 5f, 4.5f), StickerText("1", 5f, 7.1f, 5.5f, bold = true),
            circle(17f, 5f, 4.5f), StickerText("2", 17f, 7.1f, 5.5f, bold = true),
            circle(29f, 5f, 4.5f), StickerText("3", 29f, 7.1f, 5.5f, bold = true),
        )),

        // Struktur
        Sticker("table_3x3", tr("Tabel 3×3"), tr("Struktur"), 36f, 21f, grid(3, 3)),
        Sticker("table_4x3", tr("Tabel 4×3"), tr("Struktur"), 48f, 21f, grid(4, 3)),
        Sticker("table_2x5", tr("Tabel 2×5"), tr("Struktur"), 48f, 35f, grid(2, 5, cell = 24f)),
        Sticker("checklist", tr("Daftar centang"), tr("Struktur"), 50f, 40f, (0 until 5).flatMap { i ->
            val y = 1f + i * 8f
            listOf(rect(0.5f, y, 5f, 5f), line(9f, y + 5f, 50f, y + 5f))
        }),
        Sticker("timeline", tr("Garis waktu"), tr("Struktur"), 64f, 10f, listOf(line(0f, 5f, 64f, 5f), head(0f, 5f, 64f, 5f)) +
            (0 until 4).map { i -> circle(6f + i * 16f, 5f, 1.8f, fillInk = true) }),
        Sticker("definition", tr("Definisi"), tr("Struktur"), 60f, 30f, titledBox(tr("Definisi"))),
        Sticker("formula", tr("Rumus"), tr("Struktur"), 60f, 30f, titledBox(tr("Rumus"))),
        Sticker("example", tr("Contoh"), tr("Struktur"), 60f, 30f, titledBox(tr("Contoh"))),

        // Stempel
        Sticker("stamp_important", tr("PENTING!"), tr("Stempel"), 40f, 13f, stamp(tr("PENTING!"), 40f)),
        Sticker("stamp_exam", "UJIAN", tr("Stempel"), 30f, 13f, stamp("UJIAN", 30f)),
        Sticker("stamp_remember", tr("INGAT!"), tr("Stempel"), 32f, 13f, stamp(tr("INGAT!"), 32f)),
    )

    fun byId(id: String): Sticker? = ALL.firstOrNull { it.id == id }

    /** Kotak pembatas semua titik dan teks (mm): minX, minY, maxX, maxY. Teks dihitung kira-kira dari ukurannya. */
    fun bounds(s: Sticker): FloatArray {
        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        fun add(x: Float, y: Float) { minX = minOf(minX, x); minY = minOf(minY, y); maxX = maxOf(maxX, x); maxY = maxOf(maxY, y) }
        s.parts.forEach { p ->
            when (p) {
                is StickerLine -> p.points.chunked(2).forEach { (x, y) -> add(x, y) }
                is StickerText -> {
                    val w = p.size * 0.62f * p.text.length
                    val left = if (p.center) p.x - w / 2 else p.x
                    add(left, p.y - p.size * 0.75f); add(left + w, p.y)
                }
            }
        }
        return floatArrayOf(minX, minY, maxX, maxY)
    }
}
