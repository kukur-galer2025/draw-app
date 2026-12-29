package com.drawpaint.app.data

import com.drawpaint.app.tr
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import java.time.DayOfWeek
import java.time.YearMonth
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import java.util.Locale

/**
 * Template halaman (Cornell, planner, kalender, kertas grafik, paranada).
 * Semua ukuran dalam mm supaya sama di setiap dpi; garis minimal 1 px agar pratinjau kecil tetap terlihat.
 */
object PaperTemplates {
    /** Jarak garis pertama kertas bergaris dari tepi atas (mm). */
    const val FIRST_LINE = 22f
    /** Tebal garis tulis dan garis kotak, dan jari-jari titik (mm). */
    const val LINE = 0.25f
    const val GRID_LINE = 0.18f
    const val DOT = 0.35f
    val MONTHS = listOf(tr("Januari"), tr("Februari"), tr("Maret"), "April", tr("Mei"), tr("Juni"), tr("Juli"), tr("Agustus"), "September", tr("Oktober"), "November", tr("Desember"))
    /** Senin dulu, sesuai kebiasaan kalender Indonesia. */
    val DAYS = listOf(tr("Senin"), tr("Selasa"), tr("Rabu"), tr("Kamis"), tr("Jumat"), tr("Sabtu"), tr("Minggu"))

    /** Garis dan huruf untuk satu halaman. Kepekatan garis mengikuti [PaperSpec.lineStrength]. */
    class Pens(spec: PaperSpec, val mm: Float, val px: Float = 1f) {
        private val small = mm < SMALL * px
        /** Garis satu piksel di gambar mini mudah hilang di latar putih, jadi warnanya ditebalkan sedikit. */
        private val tone = strength(spec.color.line, spec.color.ink, spec.lineStrength * (if (small) 1.35f else 1f))
        val line = pen(LINE)
        val thin = pen(0.15f)
        val bold = pen(0.5f)
        /** Pratinjau kecil: garis yang seharusnya lebih tipis dari satu piksel dibuat lebih pucat, bukan menghitamkan halaman. */
        private fun pen(width: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            val wide = width * mm
            color = tone; style = Paint.Style.STROKE; strokeWidth = wide.coerceAtLeast(px)
            if (small && wide < px) alpha = (alpha * (wide / px).coerceAtLeast(0.5f)).toInt()
        }
        val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = (spec.color.line and 0x00FFFFFF) or 0x33000000 }
        val fill = Paint(line).apply { style = Paint.Style.FILL }
        private val ink = (spec.color.ink and 0x00FFFFFF) or 0x8C000000.toInt()
        fun text(sizeMm: Float, bold: Boolean = false, align: Paint.Align = Paint.Align.LEFT) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink; textSize = sizeMm * mm; textAlign = align
            typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
    }

    /** Warna garis [line] dengan kepekatan [s]: di bawah 1 makin tembus pandang, di atas 1 mendekati warna tinta. */
    fun strength(line: Int, ink: Int, s: Float): Int {
        if (s <= 1f) return (line and 0xFFFFFF) or ((255 * s.coerceAtLeast(0f)).toInt() shl 24)
        val t = ((s - 1f) * 0.7f).coerceAtMost(1f)
        fun mix(shift: Int) = ((line shr shift and 255) + ((ink shr shift and 255) - (line shr shift and 255)) * t).toInt() shl shift
        return (0xFF shl 24) or mix(16) or mix(8) or mix(0)
    }

    /** Di bawah ini (piksel per mm) yang digambar adalah pratinjau, bukan halaman. */
    private const val SMALL = 3f

    /** Jarak pola [gap] yang dilipatduakan, seperti di layar, sampai paling banyak [CELLS] petak di sisi [side]. */
    fun spread(gap: Float, side: Float): Float {
        var g = gap
        while (g > 0f && side / g > CELLS) g *= 2
        return g
    }

    private const val CELLS = 240

    /** [px] = satu piksel gambar dalam satuan [mm]; di bawah 1 bila halamannya digambar diperbesar. */
    fun draw(c: Canvas, spec: PaperSpec, w: Float, h: Float, month: YearMonth, mm: Float = spec.pxPerMm, px: Float = 1f, area: Rect? = null) {
        val p = Pens(spec, mm, px)
        // Papan tulis punya ratusan ribu titik; di luar bagian yang diminta tidak perlu dibuat.
        val l = area?.left?.toFloat() ?: 0f; val t = area?.top?.toFloat() ?: 0f; val r = area?.right?.toFloat() ?: w; val b = area?.bottom?.toFloat() ?: h
        // Papan tulis tidak bertepi: polanya memenuhi bagian yang diminta, di mana pun letaknya.
        val open = spec.size.open && area != null
        val gap = if (open) spread(spec.gapMm * mm, max(r - l, b - t)) else spec.gapMm * mm
        val endX = if (open) r else w; val endY = if (open) b else h
        fun first(from: Float, start: Float) = if (from <= start && !open) start else start + floor((from - start) / gap) * gap
        when (spec.pattern) {
            PaperPattern.BLANK -> Unit
            PaperPattern.LINED, PaperPattern.NARROW, PaperPattern.WIDE -> {
                var y = first(t, FIRST_LINE * mm)
                while ((open || y < h - 10f * mm) && y <= b) { c.drawLine(l, y, r, y, p.line); y += gap }
                if (spec.margin > 0f) c.drawLine(spec.margin * mm, 0f, spec.margin * mm, h, Paint(p.line).apply { color = strength(0xFFE89A9A.toInt(), 0xFFB03A3A.toInt(), spec.lineStrength) })
            }
            PaperPattern.DOT -> {
                val dot = (DOT * mm).coerceAtLeast(0.7f * px)
                var y = first(t, gap)
                while (y <= endY && y <= b) { var x = first(l, gap); while (x <= endX && x <= r) { c.drawCircle(x, y, dot, p.fill); x += gap }; y += gap }
            }
            PaperPattern.GRID -> {
                val pen = Paint(p.line).apply { strokeWidth = (GRID_LINE * mm).coerceAtLeast(px) }
                var x = first(l, gap); while (x <= endX && x <= r) { c.drawLine(x, t, x, b, pen); x += gap }
                var y = first(t, gap); while (y <= endY && y <= b) { c.drawLine(l, y, r, y, pen); y += gap }
            }
            PaperPattern.ISOMETRIC -> isometric(c, p, w, h, gap)
            PaperPattern.CORNELL -> cornell(c, p, w, h, mm)
            PaperPattern.PLANNER_DAY -> plannerDay(c, p, w, h, mm, spec.landscape)
            PaperPattern.PLANNER_WEEK -> plannerWeek(c, p, w, h, mm, spec.landscape)
            PaperPattern.CALENDAR -> calendar(c, p, w, h, mm, month)
            PaperPattern.GRAPH -> graph(c, p, w, h, mm)
            PaperPattern.MUSIC -> music(c, p, w, h, mm)
            else -> SheetTemplates.draw(spec.pattern, Sheet(c, p, w, h, mm), month)
        }
    }

    /** Kisi segitiga sama sisi: garis tegak dan dua arah miring 30 derajat. */
    private fun isometric(c: Canvas, p: Pens, w: Float, h: Float, gap: Float) {
        val pen = Paint(p.line).apply { strokeWidth = (0.16f * p.mm).coerceAtLeast(1f) }
        val dx = gap * 0.8660254f
        var x = 0f; while (x < w) { c.drawLine(x, 0f, x, h, pen); x += dx }
        val rise = w * 0.5773503f
        var y = -rise; while (y < h + rise) { c.drawLine(0f, y, w, y + rise, pen); c.drawLine(0f, y + rise, w, y, pen); y += gap }
    }

    private fun ruled(c: Canvas, p: Pens, l: Float, t: Float, r: Float, b: Float, gap: Float) {
        var y = t + gap
        while (y <= b - gap * 0.3f) { c.drawLine(l, y, r, y, p.line); y += gap }
    }

    /** Header "Judul ____ Tanggal ____" dengan garis tebal di bawahnya. Mengembalikan y bawah header. */
    private fun header(c: Canvas, p: Pens, w: Float, mm: Float, left: String, right: String?): Float {
        val m = 12f * mm; val base = 16f * mm
        val label = p.text(3.2f)
        c.drawText(left, m, base, label)
        if (right != null) {
            val rx = w - m - 60f * mm
            c.drawText(right, rx, base, label)
            c.drawLine(rx + label.measureText(right) + 2f * mm, base + 0.8f * mm, w - m, base + 0.8f * mm, p.thin)
            c.drawLine(m + label.measureText(left) + 2f * mm, base + 0.8f * mm, rx - 6f * mm, base + 0.8f * mm, p.thin)
        } else {
            c.drawLine(m + label.measureText(left) + 2f * mm, base + 0.8f * mm, w - m, base + 0.8f * mm, p.thin)
        }
        val bottom = 22f * mm
        c.drawLine(0f, bottom, w, bottom, p.bold)
        return bottom
    }

    /** Cornell: kolom kata kunci kiri (±30%), catatan bergaris kanan, ringkasan di bawah. */
    private fun cornell(c: Canvas, p: Pens, w: Float, h: Float, mm: Float) {
        val top = header(c, p, w, mm, tr("Topik"), tr("Tanggal"))
        val summaryTop = h - (h * 0.18f).coerceIn(35f * mm, 60f * mm)
        val cueX = (w * 0.3f).coerceIn(45f * mm, 70f * mm)
        val label = p.text(2.8f, bold = true)
        ruled(c, p, cueX, top + 4f * mm, w, summaryTop, 8f * mm)
        c.drawLine(cueX, top, cueX, summaryTop, p.bold)
        c.drawLine(0f, summaryTop, w, summaryTop, p.bold)
        c.drawText(tr("Kata kunci / pertanyaan"), 4f * mm, top + 6f * mm, label)
        c.drawText(tr("Catatan"), cueX + 4f * mm, top + 6f * mm, label)
        c.drawText(tr("Ringkasan"), 4f * mm, summaryTop + 6f * mm, label)
        ruled(c, p, 4f * mm, summaryTop + 6f * mm, w - 4f * mm, h - 4f * mm, 8f * mm)
    }

    private fun checkbox(c: Canvas, p: Pens, x: Float, y: Float, s: Float) = c.drawRoundRect(RectF(x, y - s, x + s, y), s * 0.15f, s * 0.15f, p.line)

    /** Planner harian: jadwal per jam di kiri, prioritas + to-do + catatan di kanan. */
    private fun plannerDay(c: Canvas, p: Pens, w: Float, h: Float, mm: Float, landscape: Boolean) {
        val top = header(c, p, w, mm, tr("Hari / tanggal"), null) + 4f * mm
        val m = 10f * mm
        val split = if (landscape) w * 0.45f else w * 0.52f
        val head = p.text(3f, bold = true)
        val small = p.text(2.6f)
        // Jadwal 06.00–22.00.
        c.drawText(tr("Jadwal"), m, top + 5f * mm, head)
        val rowsTop = top + 9f * mm
        val hours = 17
        val row = (h - 10f * mm - rowsTop) / hours
        val half = Paint(p.thin).apply { alpha = 90 }
        for (i in 0 until hours) {
            val y = rowsTop + i * row
            c.drawLine(m, y, split - 5f * mm, y, if (i == 0) p.bold else p.line)
            c.drawText(String.format(Locale.US, "%02d.00", 6 + i), m + 1f * mm, y + row * 0.62f, small)
            c.drawLine(m + 14f * mm, y + row * 0.5f, split - 5f * mm, y + row * 0.5f, half)
        }
        c.drawLine(m, rowsTop + hours * row, split - 5f * mm, rowsTop + hours * row, p.line)
        c.drawLine(m + 13f * mm, rowsTop, m + 13f * mm, rowsTop + hours * row, p.line)
        // Kolom kanan.
        val x = split + 3f * mm; val r = w - m
        var y = top + 5f * mm
        c.drawText(tr("3 prioritas"), x, y, head)
        repeat(3) { i ->
            y += 9f * mm
            c.drawText("${i + 1}", x, y - 1f * mm, small)
            c.drawLine(x + 5f * mm, y, r, y, p.line)
        }
        y += 11f * mm
        c.drawText("To-do", x, y, head)
        val todoEnd = top + (h - top) * 0.68f
        while (y + 8f * mm < todoEnd) {
            y += 8f * mm
            checkbox(c, p, x, y - 1f * mm, 3.6f * mm)
            c.drawLine(x + 6f * mm, y, r, y, p.line)
        }
        y += 11f * mm
        c.drawText(tr("Catatan"), x, y, head)
        ruled(c, p, x, y, r, h - 10f * mm, 8f * mm)
        c.drawLine(split, top, split, h - 10f * mm, p.thin)
    }

    /** Planner mingguan: 7 hari + kotak catatan, 2 kolom (portrait) atau 4 kolom (landscape). */
    private fun plannerWeek(c: Canvas, p: Pens, w: Float, h: Float, mm: Float, landscape: Boolean) {
        val top = header(c, p, w, mm, tr("Minggu"), tr("Bulan")) + 4f * mm
        val m = 8f * mm
        val cols = if (landscape) 4 else 2
        val rows = 8 / cols
        val cw = (w - 2 * m) / cols; val ch = (h - m - top) / rows
        val head = p.text(3f, bold = true)
        val names = DAYS + tr("Catatan")
        names.forEachIndexed { i, name ->
            val cx = m + (i % cols) * cw; val cy = top + (i / cols) * ch
            val box = RectF(cx + 1.5f * mm, cy + 1.5f * mm, cx + cw - 1.5f * mm, cy + ch - 1.5f * mm)
            if (i == 7) c.drawRoundRect(box, 2f * mm, 2f * mm, p.shade)
            c.drawRoundRect(box, 2f * mm, 2f * mm, p.line)
            c.drawText(name, box.left + 3f * mm, box.top + 6f * mm, head)
            if (i < 7) c.drawLine(box.right - 14f * mm, box.top + 6.5f * mm, box.right - 3f * mm, box.top + 6.5f * mm, p.thin)
            ruled(c, p, box.left + 3f * mm, box.top + 8f * mm, box.right - 3f * mm, box.bottom - 2f * mm, 7f * mm)
        }
    }

    /** Kolom tanggal 1 (0 = Senin) dan jumlah baris minggu untuk [month]. */
    fun monthGrid(month: YearMonth): Pair<Int, Int> {
        val offset = month.atDay(1).dayOfWeek.value - DayOfWeek.MONDAY.value
        return offset to (offset + month.lengthOfMonth() + 6) / 7
    }

    /** Kalender satu bulan, minggu mulai Senin. */
    private fun calendar(c: Canvas, p: Pens, w: Float, h: Float, mm: Float, month: YearMonth) {
        val m = 10f * mm
        val title = p.text(9f, bold = true)
        c.drawText("${MONTHS[month.monthValue - 1]} ${month.year}", m, 20f * mm, title)
        val notesH = (h * 0.16f).coerceIn(25f * mm, 50f * mm)
        val gridTop = 34f * mm
        val gridBottom = h - m - notesH - 4f * mm
        val (offset, weeks) = monthGrid(month)
        val cw = (w - 2 * m) / 7; val ch = (gridBottom - gridTop) / weeks
        val dayHead = p.text(2.8f, bold = true, align = Paint.Align.CENTER)
        DAYS.forEachIndexed { i, d -> c.drawText(d, m + cw * (i + 0.5f), gridTop - 2.5f * mm, dayHead) }
        // Sabtu-Minggu diberi warna latar tipis.
        c.drawRect(m + cw * 5, gridTop, m + cw * 7, gridBottom, p.shade)
        for (i in 0..7) c.drawLine(m + cw * i, gridTop, m + cw * i, gridBottom, p.line)
        for (j in 0..weeks) c.drawLine(m, gridTop + ch * j, w - m, gridTop + ch * j, if (j == 0 || j == weeks) p.bold else p.line)
        val num = p.text(4f, bold = true)
        for (d in 1..month.lengthOfMonth()) {
            val cell = offset + d - 1
            c.drawText("$d", m + cw * (cell % 7) + 2f * mm, gridTop + ch * (cell / 7) + 5.5f * mm, num)
        }
        val nTop = h - m - notesH
        c.drawText(tr("Catatan bulan ini"), m, nTop + 4f * mm, p.text(3f, bold = true))
        ruled(c, p, m, nTop + 4f * mm, w - m, h - m, 7f * mm)
    }

    /** Kertas grafik milimeter: garis 1 mm, 5 mm, dan 10 mm. */
    private fun graph(c: Canvas, p: Pens, w: Float, h: Float, mm: Float) {
        val minor = Paint(p.thin).apply { alpha = 110 }
        val mid = Paint(p.line).apply { alpha = 170 }
        val major = p.bold
        val m = 8f * mm
        val cols = ((w - 2 * m) / mm).toInt(); val rows = ((h - 2 * m) / mm).toInt()
        val right = m + cols * mm; val bottom = m + rows * mm
        // Pada dpi kecil (pratinjau) garis 1 mm dilewati agar tidak menutup kertas.
        val showMinor = mm >= SMALL
        for (i in 0..cols) {
            val pen = when { i % 10 == 0 -> major; i % 5 == 0 -> mid; showMinor -> minor; else -> null } ?: continue
            c.drawLine(m + i * mm, m, m + i * mm, bottom, pen)
        }
        for (j in 0..rows) {
            val pen = when { j % 10 == 0 -> major; j % 5 == 0 -> mid; showMinor -> minor; else -> null } ?: continue
            c.drawLine(m, m + j * mm, right, m + j * mm, pen)
        }
    }

    /** Paranada: 5 garis berjarak 2 mm per baris, jarak antar baris 12 mm. */
    private fun music(c: Canvas, p: Pens, w: Float, h: Float, mm: Float) {
        val header = header(c, p, w, mm, tr("Judul"), "Tempo")
        val l = 12f * mm; val r = w - 12f * mm
        val line = 2f * mm; val staff = 4 * line; val gap = 13f * mm
        var y = header + 12f * mm
        while (y + staff < h - 10f * mm) {
            for (k in 0..4) c.drawLine(l, y + k * line, r, y + k * line, p.line)
            c.drawLine(l, y, l, y + staff, p.line)
            c.drawLine(r, y, r, y + staff, p.line)
            y += staff + gap
        }
    }
}

/** Kanvas pratinjau: garis tegak dan datar digeser ke tengah piksel supaya semuanya tampak sama tebal. */
internal class SnapCanvas(b: Bitmap) : Canvas(b) {
    private fun snap(v: Float, width: Float) = if (width.roundToInt() % 2 == 1) floor(v) + 0.5f else v.roundToInt().toFloat()

    override fun drawLine(startX: Float, startY: Float, stopX: Float, stopY: Float, paint: Paint) = when {
        startY == stopY -> snap(startY, paint.strokeWidth).let { super.drawLine(startX, it, stopX, it, paint) }
        startX == stopX -> snap(startX, paint.strokeWidth).let { super.drawLine(it, startY, it, stopY, paint) }
        else -> super.drawLine(startX, startY, stopX, stopY, paint)
    }
}
