package com.drawpaint.app.data

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.drawpaint.app.tr
import java.time.YearMonth
import java.util.Locale

/** Alat gambar untuk menyusun template: isian, kotak, garis tulis, centang, dan tabel. Semua ukuran masuk dalam piksel halaman. */
class Sheet(val c: Canvas, val p: PaperTemplates.Pens, val w: Float, val h: Float, val mm: Float) {
    /** Tepi halaman. Kertas kecil (A6) memakai tepi yang lebih sempit. */
    val m = minOf(12f * mm, w * 0.07f)
    val l get() = m
    val r get() = w - m
    val b get() = h - m
    private val head = p.text(3f, bold = true)
    private val small = p.text(2.6f)

    /** Baris isian "Label ______"; mengembalikan y tepat di bawahnya. */
    fun fields(top: Float, vararg labels: String): Float {
        val base = top + 7f * mm; val gap = 5f * mm
        val each = (r - l - gap * (labels.size - 1)) / labels.size
        labels.forEachIndexed { i, s ->
            val x = l + i * (each + gap)
            c.drawText(s, x, base, small)
            c.drawLine(x + small.measureText(s) + 2f * mm, base + 0.8f * mm, x + each, base + 0.8f * mm, p.thin)
        }
        return base + 3f * mm
    }

    fun rule(y: Float) = c.drawLine(l, y, r, y, p.bold)

    fun title(x: Float, y: Float, text: String) = c.drawText(text, x, y, head)
    fun note(x: Float, y: Float, text: String, align: Paint.Align = Paint.Align.LEFT) = c.drawText(text, x, y, p.text(2.6f, align = align))

    /** Garis tulis mendatar di dalam kotak. */
    fun lines(l: Float, t: Float, r: Float, b: Float, gapMm: Float = 7.5f) {
        val g = gapMm * mm; var y = t + g
        while (y <= b - g * 0.2f) { c.drawLine(l, y, r, y, p.line); y += g }
    }

    /** Daftar centang. */
    fun checks(l: Float, t: Float, r: Float, b: Float, gapMm: Float = 8f) {
        val g = gapMm * mm; val s = 3.8f * mm; var y = t + g
        while (y <= b) {
            c.drawRoundRect(RectF(l, y - s - 0.8f * mm, l + s, y - 0.8f * mm), 0.8f * mm, 0.8f * mm, p.line)
            c.drawLine(l + s + 2.5f * mm, y, r, y, p.line); y += g
        }
    }

    /** Kotak berjudul. [body] = "lines", "checks", "dots", atau null untuk kosong. */
    fun box(l: Float, t: Float, r: Float, b: Float, title: String?, body: String? = "lines") {
        c.drawRoundRect(RectF(l, t, r, b), 2.5f * mm, 2.5f * mm, p.line)
        val pad = 3.5f * mm; var top = t + 1f * mm
        if (title != null) { title(l + pad, t + 6f * mm, title); top = t + 7.5f * mm }
        when (body) {
            "lines" -> lines(l + pad, top, r - pad, b - 2f * mm)
            "checks" -> checks(l + pad, top, r - pad, b - 2f * mm)
            "dots" -> dots(l + pad, top + 2f * mm, r - pad, b - pad)
        }
    }

    fun dots(l: Float, t: Float, r: Float, b: Float, gapMm: Float = 5f) {
        val g = gapMm * mm; var y = t
        while (y <= b) { var x = l; while (x <= r) { c.drawCircle(x, y, (0.32f * mm).coerceAtLeast(0.6f), p.fill); x += g }; y += g }
    }

    /** Tabel dengan kepala berlatar. [cols] = nama dan bobot lebar; kolom "☐" berisi kotak centang, "ooooo" berisi lima lingkaran nilai. */
    fun table(l: Float, t: Float, r: Float, b: Float, rowMm: Float, vararg cols: Pair<String, Float>) {
        val total = cols.sumOf { it.second.toDouble() }.toFloat(); val hh = 8f * mm
        val rows = ((b - t - hh) / (rowMm * mm)).toInt().coerceAtLeast(1); val row = (b - t - hh) / rows
        c.drawRect(l, t, r, t + hh, p.shade)
        for (i in 0..rows) c.drawLine(l, t + hh + i * row, r, t + hh + i * row, if (i == 0) p.bold else p.line)
        var x = l
        cols.forEachIndexed { i, (name, weight) ->
            val cw = (r - l) * weight / total
            if (i > 0) c.drawLine(x, t, x, b, p.line)
            when (name) {
                CHECK -> for (k in 0 until rows) {
                    val s = minOf(4f * mm, row * 0.6f); val cy = t + hh + (k + 0.5f) * row; val cx = x + cw / 2
                    c.drawRoundRect(RectF(cx - s / 2, cy - s / 2, cx + s / 2, cy + s / 2), 0.8f * mm, 0.8f * mm, p.line)
                }
                RATE -> {
                    clipText(tr("Nilai"), x + 2f * mm, t + 5.4f * mm, cw - 3f * mm)
                    for (k in 0 until rows) for (n in 0 until 5) c.drawCircle(x + cw * (n + 0.8f) / 5.6f, t + hh + (k + 0.5f) * row, minOf(1.3f * mm, cw / 14f), p.line)
                }
                else -> clipText(name, x + 2f * mm, t + 5.4f * mm, cw - 3f * mm)
            }
            x += cw
        }
        c.drawRect(l, t, r, b, p.line)
    }

    private fun clipText(text: String, x: Float, y: Float, max: Float) {
        val paint = p.text(2.6f, bold = true)
        val wide = paint.measureText(text)
        if (wide > max && max > 0) paint.textScaleX = (max / wide).coerceAtLeast(0.6f)
        c.save(); c.clipRect(x, 0f, x + max + 1f, h); c.drawText(text, x, y, paint); c.restore()
    }

    fun frame(l: Float, t: Float, r: Float, b: Float, corner: Float = 1.5f, bold: Boolean = false) = c.drawRoundRect(RectF(l, t, r, b), corner * mm, corner * mm, if (bold) p.bold else p.line)

    fun dashed(l: Float, t: Float, r: Float, b: Float) = c.drawRoundRect(RectF(l, t, r, b), 2f * mm, 2f * mm, Paint(p.line).apply { pathEffect = DashPathEffect(floatArrayOf(2f * mm, 1.6f * mm), 0f) })

    /** Rangka HP: badan, layar, dan titik kamera. */
    fun phone(l: Float, t: Float, r: Float, b: Float) {
        frame(l, t, r, b, 4.5f, bold = true)
        c.drawCircle((l + r) / 2, t + 3f * mm, 0.7f * mm, p.fill)
        c.drawLine((l + r) / 2 - 6f * mm, b - 2f * mm, (l + r) / 2 + 6f * mm, b - 2f * mm, p.bold)
        dots(l + 5f * mm, t + 9f * mm, r - 3f * mm, b - 6f * mm)
    }

    fun swatches(l: Float, y: Float, n: Int, radius: Float) { for (i in 0 until n) c.drawCircle(l + radius + i * radius * 2.6f, y, radius, p.line) }

    companion object { const val CHECK = "☐"; const val RATE = "ooooo" }
}

/** Isi tiap template selain yang sudah ada di [PaperTemplates]. */
object SheetTemplates {
    fun draw(pattern: PaperPattern, s: Sheet, month: YearMonth) = with(s) {
        val g = 4f * mm
        when (pattern) {
            PaperPattern.ENGINEERING -> {
                val top = m + 14f * mm; val cell = 5f * mm; val left = l + 12f * mm
                val cols = ((r - left) / cell).toInt(); val rows = ((b - top) / cell).toInt()
                for (i in 0..cols) c.drawLine(left + i * cell, top, left + i * cell, top + rows * cell, if (i % 5 == 0) p.line else p.thin)
                for (i in 0..rows) c.drawLine(left, top + i * cell, left + cols * cell, top + i * cell, if (i % 5 == 0) p.line else p.thin)
                c.drawRect(l, m, left + cols * cell, top + rows * cell, p.bold)
                c.drawLine(left, top, left, top + rows * cell, p.bold); c.drawLine(l, top, left + cols * cell, top, p.bold)
                val third = (left + cols * cell - l) / 4
                listOf(tr("Judul"), tr("Nama"), tr("Tanggal")).forEachIndexed { i, t ->
                    val x = l + third * (if (i == 0) 0f else i + 1f)
                    if (i > 0) c.drawLine(x, m, x, top, p.line)
                    note(x + 2f * mm, m + 4.5f * mm, t)
                }
            }
            PaperPattern.MATH -> {
                val top = fields(m, tr("Topik"), tr("Tanggal")) + g; val cell = 5f * mm; val left = l + 15f * mm
                val cols = ((r - left) / cell).toInt(); val rows = ((b - top) / cell).toInt()
                for (i in 0..cols) c.drawLine(left + i * cell, top, left + i * cell, top + rows * cell, p.thin)
                for (i in 0..rows) c.drawLine(left, top + i * cell, left + cols * cell, top + i * cell, p.thin)
                c.drawLine(left, top, left, top + rows * cell, p.bold)
                note(l, top + 4f * mm, tr("No."))
            }
            PaperPattern.FLOWCHART -> {
                val top = fields(m, tr("Judul"), tr("Tanggal")) + 2f * mm
                val y = top + 6f * mm; val step = (r - l) / 5; val hh = 4f * mm; val ww = minOf(9f * mm, step * 0.36f)
                listOf(tr("Mulai"), tr("Proses"), tr("Keputusan"), "Data", tr("Alur")).forEachIndexed { i, t ->
                    val x = l + step * (i + 0.5f)
                    when (i) {
                        0 -> c.drawRoundRect(RectF(x - ww, y - hh, x + ww, y + hh), hh, hh, p.line)
                        1 -> c.drawRect(x - ww, y - hh, x + ww, y + hh, p.line)
                        2 -> c.drawPath(Path().apply { moveTo(x, y - hh * 1.2f); lineTo(x + ww, y); lineTo(x, y + hh * 1.2f); lineTo(x - ww, y); close() }, p.line)
                        3 -> c.drawPath(Path().apply { moveTo(x - ww * 0.65f, y - hh); lineTo(x + ww, y - hh); lineTo(x + ww * 0.65f, y + hh); lineTo(x - ww, y + hh); close() }, p.line)
                        else -> { c.drawLine(x - ww, y, x + ww, y, p.bold); c.drawPath(Path().apply { moveTo(x + ww - 2f * mm, y - 1.6f * mm); lineTo(x + ww, y); lineTo(x + ww - 2f * mm, y + 1.6f * mm) }, p.bold) }
                    }
                    note(x, y + hh + 4.5f * mm, t, Paint.Align.CENTER)
                }
                rule(y + hh + 8f * mm); dots(l, y + hh + 13f * mm, r, b)
            }
            PaperPattern.ARCHITECTURE -> {
                val cell = 5f * mm; val e = m * 0.8f
                val cols = ((w - 2 * e) / cell).toInt(); val rows = ((h - 2 * e) / cell).toInt(); val x0 = (w - cols * cell) / 2; val y0 = (h - rows * cell) / 2
                for (i in 0..cols) c.drawLine(x0 + i * cell, y0, x0 + i * cell, y0 + rows * cell, if (i % 4 == 0) p.line else p.thin)
                for (i in 0..rows) c.drawLine(x0, y0 + i * cell, x0 + cols * cell, y0 + i * cell, if (i % 4 == 0) p.line else p.thin)
                val right = x0 + cols * cell; val bottom = y0 + rows * cell
                c.drawRect(x0, y0, right, bottom, p.bold)
                val bw = minOf(80f * mm, (right - x0) * 0.6f); val bh = 24f * mm
                c.drawRect(right - bw, bottom - bh, right, bottom, Paint(p.fill).apply { color = (p.shade.color and 0xFFFFFF) or (0xFF shl 24) })
                c.drawRect(right - bw, bottom - bh, right, bottom, p.bold)
                listOf(tr("Proyek"), tr("Skala"), tr("Tanggal")).forEachIndexed { i, t ->
                    val y = bottom - bh + bh / 3 * i
                    if (i > 0) c.drawLine(right - bw, y, right, y, p.bold)
                    note(right - bw + 2f * mm, y + 5f * mm, t)
                }
            }
            PaperPattern.LECTURE -> {
                val top = fields(m, tr("Topik"), tr("Tanggal")) + 2f * mm; val split = l + (r - l) * 0.68f; val foot = b - 34f * mm
                rule(top); title(l, top + 6f * mm, tr("Catatan")); lines(l, top + 7f * mm, split - g, foot - g, 8f)
                box(split, top + g, r, foot - g, tr("Poin penting"), "lines"); box(l, foot, r, b, tr("Daftar pertanyaan"), "lines")
            }
            PaperPattern.RESEARCH -> {
                val top = fields(fields(m, tr("Topik"), tr("Tanggal")), tr("Sumber")) + g; val hh = b - top; val mid = (l + r) / 2
                box(l, top, r, top + hh * 0.17f, tr("Pertanyaan riset"))
                box(l, top + hh * 0.17f + g, r, top + hh * 0.55f, tr("Temuan"))
                box(l, top + hh * 0.55f + g, mid - g / 2, top + hh * 0.8f, tr("Kutipan")); box(mid + g / 2, top + hh * 0.55f + g, r, top + hh * 0.8f, tr("Gagasan lanjutan"))
                box(l, top + hh * 0.8f + g, r, b, tr("Kesimpulan"))
            }
            PaperPattern.LITERATURE -> {
                val top = fields(fields(m, tr("Judul")), tr("Penulis"), tr("Tahun")) + g; val hh = b - top; val mid = (l + r) / 2
                box(l, top, r, top + hh * 0.3f, tr("Gagasan utama"))
                box(l, top + hh * 0.3f + g, mid - g / 2, top + hh * 0.62f, tr("Kelebihan")); box(mid + g / 2, top + hh * 0.3f + g, r, top + hh * 0.62f, tr("Kekurangan"))
                box(l, top + hh * 0.62f + g, r, b - 12f * mm, tr("Kutipan & halaman"))
                note(l, b - 3f * mm, tr("Nilai")); swatches(l + 14f * mm, b - 4f * mm, 5, 2.4f * mm)
            }
            PaperPattern.ASSIGNMENTS -> {
                val top = fields(m, tr("Bulan"), tr("Catatan")) + g
                table(l, top, r, b, 10f, Sheet.CHECK to 0.8f, tr("Tugas") to 4f, tr("Bagian") to 2.2f, tr("Tenggat") to 1.6f, tr("Prioritas") to 1.4f)
            }
            PaperPattern.THESIS -> {
                val top = fields(fields(m, tr("Judul")), tr("Tenggat"), tr("Target kata")) + g; val split = top + (b - top) * 0.68f
                table(l, top, r, split, 14f, tr("Bagian") to 2f, tr("Isi utama") to 4.4f, tr("Tenggat") to 1.4f, Sheet.CHECK to 0.7f)
                box(l, split + g, r, b, tr("Yang harus dicari"), "checks")
            }
            PaperPattern.STUDY_PLAN -> {
                val top = fields(m, tr("Minggu"), tr("Target")) + g; val hh = 8f * mm; val side = 14f * mm; val rows = 16
                val cw = (r - l - side) / 7; val row = (b - top - hh) / rows
                c.drawRect(l, top, r, top + hh, p.shade)
                PaperTemplates.DAYS.forEachIndexed { i, d -> note(l + side + cw * (i + 0.5f), top + 5.4f * mm, d, Paint.Align.CENTER) }
                for (i in 0..rows) c.drawLine(l, top + hh + i * row, r, top + hh + i * row, if (i == 0) p.bold else p.line)
                for (i in 0 until rows) note(l + 1.5f * mm, top + hh + i * row + minOf(row * 0.62f, 5f * mm), "%02d.00".format(Locale.US, 6 + i))
                for (i in 0..7) c.drawLine(l + side + cw * i, top, l + side + cw * i, b, p.line)
                c.drawRect(l, top, r, b, p.line)
            }
            PaperPattern.EXAM_PREP -> {
                val top = fields(m, tr("Ujian"), tr("Tanggal")) + g; val split = top + (b - top) * 0.62f; val mid = l + (r - l) * 0.55f
                table(l, top, mid - g / 2, split, 10f, Sheet.CHECK to 0.8f, tr("Materi") to 3.4f, Sheet.RATE to 1.8f)
                box(mid + g / 2, top, r, split, tr("Rumus & istilah"), "dots"); box(l, split + g, r, b, tr("Yang masih sulit"))
            }
            PaperPattern.TERM -> {
                val land = w > h; val top = fields(m, tr("Semester"), tr("Target")) + g; val cols = if (land) 3 else 2; val rows = 6 / cols
                val cw = (r - l + g) / cols; val ch = (b - top + g) / rows
                for (i in 0 until 6) {
                    val x = l + (i % cols) * cw; val y = top + (i / cols) * ch
                    box(x, y, x + cw - g, y + ch - g, PaperTemplates.MONTHS[month.plusMonths(i.toLong()).monthValue - 1], "checks")
                }
            }
            PaperPattern.TODO -> { val top = fields(m, tr("Judul"), tr("Tanggal")) + 1f * mm; rule(top); checks(l, top + 2f * mm, r, b, 9f) }
            PaperPattern.MEETING -> {
                val top = fields(fields(m, tr("Rapat"), tr("Tanggal")), tr("Peserta")) + g; val hh = b - top
                box(l, top, r, top + hh * 0.18f, "Agenda"); box(l, top + hh * 0.18f + g, r, top + hh * 0.55f, tr("Pembahasan")); box(l, top + hh * 0.55f + g, r, top + hh * 0.72f, tr("Keputusan"))
                table(l, top + hh * 0.72f + g, r, b, 9f, Sheet.CHECK to 0.7f, tr("Tindak lanjut") to 4.4f, tr("Penanggung jawab") to 2f, tr("Tenggat") to 1.4f)
            }
            PaperPattern.PROJECT -> {
                val top = fields(m, tr("Proyek"), tr("Mulai"), tr("Selesai")) + g; val hh = b - top; val mid = (l + r) / 2; val t1 = top + hh * 0.22f; val t2 = top + hh * 0.72f
                box(l, top, mid - g / 2, t1, tr("Tujuan")); box(mid + g / 2, top, r, t1, tr("Hasil akhir"))
                val weeks = Array(12) { i -> "${i + 1}" to 0.5f }
                table(l, t1 + g, r, t2, 9f, tr("Tahap") to 3f, *weeks)
                box(l, t2 + g, mid - g / 2, b, tr("Risiko")); box(mid + g / 2, t2 + g, r, b, tr("Langkah berikutnya"), "checks")
            }
            PaperPattern.TASKS -> {
                val top = fields(m, tr("Proyek"), tr("Tanggal")) + g; val cw = (r - l + g) / 3
                listOf(tr("Akan dikerjakan"), tr("Dikerjakan"), tr("Selesai")).forEachIndexed { i, t ->
                    val x = l + i * cw; val right = x + cw - g
                    box(x, top, right, b, t, null)
                    var y = top + 10f * mm
                    while (y + 24f * mm < b) { dashed(x + 3f * mm, y, right - 3f * mm, y + 21f * mm); y += 24f * mm }
                }
            }
            PaperPattern.HABITS -> {
                val top = fields(m, tr("Bulan"), tr("Target")) + g; val name = (r - l) * (if (w > h) 0.18f else 0.24f); val hh = 7f * mm
                val cw = (r - l - name) / 31; val foot = b - 26f * mm; val rows = ((foot - top - hh) / maxOf(8f * mm, cw)).toInt().coerceIn(6, 24); val row = (foot - top - hh) / rows
                c.drawRect(l, top, r, top + hh, p.shade); title(l + 2f * mm, top + 4.8f * mm, tr("Kebiasaan"))
                val num = p.text(minOf(2.2f, cw / mm * 0.55f), align = Paint.Align.CENTER)
                for (d in 0 until 31) c.drawText("${d + 1}", l + name + cw * (d + 0.5f), top + 4.6f * mm, num)
                for (i in 0..rows) c.drawLine(l, top + hh + i * row, r, top + hh + i * row, if (i == 0) p.bold else p.line)
                for (d in 0..31) c.drawLine(l + name + cw * d, top, l + name + cw * d, foot, if (d % 7 == 0) p.line else p.thin)
                c.drawRect(l, top, r, foot, p.line); box(l, foot + g, r, b, tr("Catatan"))
            }
            PaperPattern.GOALS -> {
                val top = fields(m, tr("Target"), tr("Tenggat")) + g; val hh = b - top; val mid = (l + r) / 2
                box(l, top, mid - g / 2, top + hh * 0.26f, tr("Kenapa penting")); box(mid + g / 2, top, r, top + hh * 0.26f, tr("Tanda berhasil"))
                box(l, top + hh * 0.26f + g, r, top + hh * 0.66f, tr("Langkah"), "checks")
                val y = top + hh * 0.66f + g + 5f * mm; title(l, y, tr("Kemajuan")); val cell = (r - l) / 10
                for (i in 0 until 10) { frame(l + i * cell + 0.8f * mm, y + 3f * mm, l + (i + 1) * cell - 0.8f * mm, y + 11f * mm); note(l + (i + 0.5f) * cell, y + 15.5f * mm, "${(i + 1) * 10}%", Paint.Align.CENTER) }
                box(l, y + 20f * mm, r, b, tr("Hambatan & jalan keluarnya"))
            }
            PaperPattern.STORYBOARD -> {
                val top = fields(m, tr("Judul"), tr("Halaman")) + g; val cols = if (w > h) 3 else 2; val rows = if (w > h) 2 else 3
                val cw = (r - l + g) / cols; val ch = (b - top + g) / rows
                for (i in 0 until cols * rows) {
                    val x = l + (i % cols) * cw; val y = top + (i / cols) * ch; val right = x + cw - g; val fh = minOf((cw - g) * 9f / 16f, (ch - g) * 0.7f)
                    frame(x, y, right, y + fh, bold = true); note(x + 2f * mm, y + 4.5f * mm, "${i + 1}"); lines(x, y + fh, right, y + ch - g, 6.5f)
                }
            }
            PaperPattern.COMIC -> {
                val k = 3f * mm; val rh = (b - m - 3 * k) / 4
                listOf(listOf(1f), listOf(0.62f, 0.38f), listOf(1f, 1f, 1f), listOf(0.4f, 0.6f)).forEachIndexed { i, parts ->
                    val y = m + i * (rh + k); val sum = parts.sum(); var x = l
                    parts.forEach { f -> val cw = (r - l - k * (parts.size - 1)) * f / sum; frame(x, y, x + cw, y + rh, 0.4f, bold = true); x += cw + k }
                }
            }
            PaperPattern.MOOD_BOARD -> {
                val top = fields(m, tr("Tema"), tr("Kata kunci")) + g; val hh = b - top; val ww = r - l; val foot = b - 26f * mm; val vh = foot - top
                frame(l, top, l + ww * 0.58f, top + vh * 0.55f); frame(l + ww * 0.58f + g, top, r, top + vh * 0.33f); frame(l + ww * 0.58f + g, top + vh * 0.33f + g, r, top + vh * 0.72f)
                frame(l, top + vh * 0.55f + g, l + ww * 0.28f, foot); frame(l + ww * 0.28f + g, top + vh * 0.55f + g, l + ww * 0.58f, foot); frame(l + ww * 0.58f + g, top + vh * 0.72f + g, r, foot)
                note(l, foot + 7f * mm, tr("Palet")); if (hh > 0) swatches(l, foot + 17f * mm, 6, minOf(6f * mm, ww / 18f))
            }
            PaperPattern.ILLUSTRATION -> {
                val top = fields(m, tr("Judul"), tr("Tanggal")) + g; val foot = b - 22f * mm
                frame(l, top, r, foot, bold = true); note(l, foot + 7f * mm, tr("Palet")); swatches(l, foot + 15f * mm, 7, minOf(4.6f * mm, (r - l) / 40f))
                lines(l + (r - l) * 0.55f, foot + 1f * mm, r, b, 7f)
            }
            PaperPattern.WIREFRAME -> {
                val top = fields(m, tr("Halaman"), tr("Versi")) + g; val split = top + (b - top) * 0.55f; val pw = minOf((b - split - g) * 0.52f, (r - l) * 0.28f)
                frame(l, top, r, split, 2f, bold = true); c.drawLine(l, top + 8f * mm, r, top + 8f * mm, p.line)
                for (i in 0..2) c.drawCircle(l + (4f + i * 4.5f) * mm, top + 4f * mm, 1.2f * mm, p.line)
                c.drawRoundRect(RectF(l + 20f * mm, top + 1.8f * mm, r - 6f * mm, top + 6.2f * mm), 2.2f * mm, 2.2f * mm, p.line)
                dots(l + 5f * mm, top + 13f * mm, r - 3f * mm, split - 3f * mm)
                phone(l, split + g, l + pw, b); phone(l + pw + g, split + g, l + pw * 2 + g, b); box(l + pw * 2 + g * 2, split + g, r, b, tr("Catatan"))
            }
            PaperPattern.UI_SKETCH -> {
                val top = fields(m, tr("Alur"), tr("Versi")) + g; val cols = if (w > h) 5 else 3; val rows = if (w > h) 1 else 2; val k = 8f * mm
                val cw = (r - l - k * (cols - 1)) / cols; val ch = (b - top - 9f * mm * (rows - 1)) / rows; val ph = minOf(ch, cw * 2.1f)
                for (i in 0 until cols * rows) { val x = l + (i % cols) * (cw + k); val y = top + (i / cols) * (ph + 9f * mm); phone(x, y, x + cw, y + ph) }
            }
            PaperPattern.JOURNAL -> {
                val top = fields(m, tr("Tanggal")) + 1f * mm
                note(l, top + 5f * mm, tr("Suasana hati")); for (i in 0 until 5) face(this, l + 27f * mm + i * 9f * mm, top + 4f * mm, 3f * mm, i)
                val foot = b - 40f * mm; rule(top + 11f * mm); lines(l, top + 12f * mm, r, foot - g, 8f); box(l, foot, r, b, tr("Yang kusyukuri hari ini"))
            }
            PaperPattern.DIARY -> {
                val base = m + 12f * mm; c.drawText(tr("Hari ini"), l, base, p.text(6f, bold = true))
                c.drawLine(r - 55f * mm, base, r, base, p.line); note(r - 55f * mm, base - 6f * mm, tr("Hari / tanggal")); rule(base + 5f * mm); lines(l, base + 7f * mm, r, b, 9f)
            }
            PaperPattern.TRAVEL -> {
                val top = fields(m, tr("Tujuan"), tr("Tanggal")) + g; val split = top + (b - top) * 0.6f; val mid = (l + r) / 2
                table(l, top, r, split, 12f, tr("Hari") to 1f, tr("Rencana") to 4f, tr("Tempat") to 2.4f, tr("Biaya") to 1.4f)
                box(l, split + g, mid - g / 2, b, tr("Barang bawaan"), "checks"); box(mid + g / 2, split + g, r, b, tr("Dokumen & pesanan"), "checks")
            }
            PaperPattern.BUDGET -> {
                val top = fields(m, tr("Bulan"), tr("Saldo awal")) + g; val foot = b - 12f * mm
                table(l, top, r, foot, 8.5f, tr("Tanggal") to 1.3f, tr("Keterangan") to 3.6f, tr("Masuk") to 1.6f, tr("Keluar") to 1.6f, tr("Saldo") to 1.6f)
                title(l, b - 2f * mm, "Total"); c.drawLine(l + 16f * mm, b - 1.4f * mm, r, b - 1.4f * mm, p.bold)
            }
            PaperPattern.READING -> {
                val top = fields(m, tr("Tahun"), tr("Target")) + g
                table(l, top, r, b, 11f, tr("Judul") to 3.8f, tr("Penulis") to 2.4f, tr("Mulai") to 1.2f, tr("Selesai") to 1.2f, Sheet.RATE to 1.8f)
            }
            else -> Unit
        }
    }

    /** Wajah kecil dari sedih (0) sampai senang (4). */
    private fun face(s: Sheet, x: Float, y: Float, r: Float, mood: Int) {
        s.c.drawCircle(x, y, r, s.p.line)
        s.c.drawCircle(x - r * 0.35f, y - r * 0.25f, r * 0.1f, s.p.fill); s.c.drawCircle(x + r * 0.35f, y - r * 0.25f, r * 0.1f, s.p.fill)
        val bend = (mood - 2) / 2f * r * 0.45f
        s.c.drawPath(Path().apply { moveTo(x - r * 0.45f, y + r * 0.35f - bend / 3); quadTo(x, y + r * 0.35f + bend, x + r * 0.45f, y + r * 0.35f - bend / 3) }, s.p.line)
    }
}
