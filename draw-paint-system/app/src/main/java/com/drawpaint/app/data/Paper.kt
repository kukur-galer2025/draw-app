package com.drawpaint.app.data

import com.drawpaint.app.engine.SheetLook
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import com.drawpaint.app.engine.InkFlip
import com.drawpaint.app.engine.BoardFrame
import com.drawpaint.app.engine.THUMB_SIDE
import com.drawpaint.app.engine.shrunkTo
import com.drawpaint.app.tr
import com.drawpaint.app.trMany
import org.json.JSONObject
import java.time.YearMonth
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt
import android.graphics.BitmapShader
import android.graphics.Shader
import java.util.Random

// ================================================================ ukuran

enum class PaperSize(val label: String, val wMm: Float, val hMm: Float) {
    A6("A6", 105f, 148f), A5("A5", 148f, 210f), A4("A4", 210f, 297f), A3("A3", 297f, 420f), LETTER("Letter", 215.9f, 279.4f),
    SQUARE(tr("Persegi"), 210f, 210f),
    /** Sebentuk layar perangkat ini; ukurannya dicatat di [PaperSpec.customW] dan [PaperSpec.customH]. */
    TABLET(tr("Pas layar"), 0f, 0f),
    CUSTOM(tr("Ukuran sendiri"), 0f, 0f),
    /** Papan lama (sampai versi 0.14): halaman persegi yang bisa diperluas ke kanan dan ke bawah. */
    BOARD(tr("Papan persegi"), 420f, 420f),
    /** Papan tulis: ruang tanpa tepi. Ukuran ini bagian tengahnya; isinya boleh jauh di luarnya, lihat [com.drawpaint.app.engine.BoardFrame.REACH]. */
    OPEN(tr("Papan tulis"), 2540f, 2540f);

    val board get() = this == BOARD
    val open get() = this == OPEN
    /** Ukurannya tetap, bukan dari [PaperSpec.customW]. */
    val fixed get() = wMm > 0f

    companion object {
        /** Resolusi papan tulis: lebih rendah dari kertas supaya area besar tetap muat di memori GPU. */
        const val BOARD_DPI = 150
        /** Piksel [OPEN] hanya dipakai saat dilihat dari jauh; selebihnya tulisan, foto, dan pola digambar tajam di layar. */
        const val OPEN_DPI = 32
        /** Batas sisi dan luas papan setelah diperluas (piksel). */
        const val BOARD_MAX_SIDE = 4800
        const val BOARD_MAX_AREA = 16_000_000L
        /** Batas sisi ukuran sendiri (mm). */
        const val MIN_MM = 50f
        const val MAX_MM = 420f

        /** Ukuran baru papan setelah diperluas setengah ke kanan atau ke bawah; null = sudah maksimal. */
        fun extendBoard(w: Int, h: Int, right: Boolean): Pair<Int, Int>? {
            val nw = if (right) minOf(BOARD_MAX_SIDE, w + w / 2) else w
            val nh = if (right) h else minOf(BOARD_MAX_SIDE, h + h / 2)
            if (nw == w && nh == h) return null
            if (nw.toLong() * nh > BOARD_MAX_AREA) {
                // Perluas sebanyak yang masih muat.
                val fitW = if (right) (BOARD_MAX_AREA / h).toInt() else w
                val fitH = if (right) h else (BOARD_MAX_AREA / w).toInt()
                return if (fitW > w || fitH > h) fitW to fitH else null
            }
            return nw to nh
        }

        /** Ukuran kertas (mm, tegak) sebentuk layar [w]×[h] piksel, seluas kira-kira A4. */
        fun screenMm(w: Int, h: Int): Pair<Float, Float> {
            val short = minOf(w, h).coerceAtLeast(1); val long = max(w, h).coerceAtLeast(1)
            val ratio = (long.toFloat() / short).coerceIn(1f, 2.1f)
            val side = kotlin.math.sqrt(210f * 297f / ratio)
            return side.roundToInt().toFloat() to (side * ratio).roundToInt().toFloat()
        }
    }
}

// ================================================================ warna & tekstur

/** Warna kertas: salah satu bawaan atau warna sendiri ("#rrggbb"). Garis dan tinta awalnya menyesuaikan. */
data class PaperColor(val name: String, val label: String, val argb: Int, val line: Int, val ink: Int) {
    val dark get() = isDark(argb)

    /** Penyesuaian warna tulisan kalau kertasnya diganti [next]; null = sama-sama terang atau sama-sama gelap. */
    fun flipTo(next: PaperColor): InkFlip? = if (dark == next.dark) null else InkFlip(argb, ink, next.argb, next.ink)

    companion object {
        val WHITE = PaperColor("WHITE", tr("Putih"), 0xFFFFFFFF.toInt(), 0xFFC5D0DE.toInt(), 0xFF1B1B1F.toInt())
        val SOFT = PaperColor("SOFT", tr("Putih lembut"), 0xFFFAFAF7.toInt(), 0xFFCBD1D8.toInt(), 0xFF1B1B1F.toInt())
        val IVORY = PaperColor("IVORY", tr("Gading"), 0xFFFCF8EA.toInt(), 0xFFDAD1B6.toInt(), 0xFF24201A.toInt())
        val CREAM = PaperColor("CREAM", tr("Krem"), 0xFFF7EFD9.toInt(), 0xFFD6C7A1.toInt(), 0xFF2B2118.toInt())
        val GREY = PaperColor("GREY", tr("Abu muda"), 0xFFEFF0F2.toInt(), 0xFFC2C6CE.toInt(), 0xFF1B1B1F.toInt())
        val BLUE = PaperColor("BLUE", tr("Biru pastel"), 0xFFEAF2FB.toInt(), 0xFFB6CBE3.toInt(), 0xFF18222E.toInt())
        val GREEN = PaperColor("GREEN", tr("Hijau pastel"), 0xFFEAF5EC.toInt(), 0xFFB4D2BB.toInt(), 0xFF172319.toInt())
        val PINK = PaperColor("PINK", tr("Merah muda pastel"), 0xFFFCEEF2.toInt(), 0xFFE3BECA.toInt(), 0xFF2B181E.toInt())
        val BLACK = PaperColor("BLACK", tr("Gelap"), 0xFF1C1C1F.toInt(), 0xFF3C3C44.toInt(), 0xFFF2F2F2.toInt())
        val entries = listOf(WHITE, SOFT, IVORY, CREAM, GREY, BLUE, GREEN, PINK, BLACK)

        private fun isDark(argb: Int) = (0.299f * (argb shr 16 and 255) + 0.587f * (argb shr 8 and 255) + 0.114f * (argb and 255)) < 110f

        fun custom(argb: Int): PaperColor {
            val c = argb or (0xFF shl 24)
            entries.firstOrNull { it.argb == c }?.let { return it }
            // Garis: 22% ke arah lawan terang-gelapnya, jadi tetap halus di warna apa pun.
            val to = if (isDark(c)) 255 else 0
            fun mix(shift: Int) = (c shr shift and 255).let { (it + (to - it) * 0.22f).roundToInt() } shl shift
            return PaperColor("#%06x".format(Locale.US, c and 0xFFFFFF), tr("Warna sendiri"), c, (0xFF shl 24) or mix(16) or mix(8) or mix(0),
                if (isDark(c)) 0xFFF2F2F2.toInt() else 0xFF1B1B1F.toInt())
        }

        fun of(name: String?): PaperColor = entries.firstOrNull { it.name == name }
            ?: name?.takeIf { it.length == 7 && it[0] == '#' }?.drop(1)?.toIntOrNull(16)?.let(::custom) ?: WHITE
    }
}

enum class PaperTexture(val label: String) { SMOOTH(tr("Halus")), GRAIN(tr("Kertas gambar")), COLD_PRESS(tr("Cat air")), LINEN(tr("Linen")) }

// ================================================================ pola

enum class PaperGroup(val label: String) {
    BASIC(tr("Dasar")), TECHNICAL(tr("Teknik")), STUDY(tr("Belajar")), PLAN(tr("Rencana & kerja")), CREATIVE(tr("Kreatif")), PERSONAL(tr("Pribadi")),
}

/**
 * Pola kertas. [template] = tata letak siap isi (judul, kolom, tabel); sisanya pola berulang yang jaraknya bisa diatur.
 * Namanya tersimpan di buku dan di server: jangan diganti. Aplikasi versi lama menampilkan pola yang belum dikenalnya sebagai garis.
 */
enum class PaperPattern(val label: String, val group: PaperGroup, val template: Boolean = false) {
    BLANK(tr("Polos"), PaperGroup.BASIC), LINED(tr("Bergaris"), PaperGroup.BASIC), NARROW(tr("Garis rapat"), PaperGroup.BASIC), WIDE(tr("Garis renggang"), PaperGroup.BASIC),
    DOT(tr("Titik"), PaperGroup.BASIC), GRID(trMany("Kotak"), PaperGroup.BASIC),
    GRAPH(tr("Grafik mm"), PaperGroup.TECHNICAL, true), ENGINEERING(tr("Teknik"), PaperGroup.TECHNICAL, true), MATH(tr("Matematika"), PaperGroup.TECHNICAL, true),
    ISOMETRIC(tr("Isometrik"), PaperGroup.TECHNICAL), FLOWCHART(tr("Diagram alur"), PaperGroup.TECHNICAL, true), ARCHITECTURE(tr("Denah"), PaperGroup.TECHNICAL, true),
    CORNELL("Cornell", PaperGroup.STUDY, true), LECTURE(tr("Catatan materi"), PaperGroup.STUDY, true), RESEARCH(tr("Catatan riset"), PaperGroup.STUDY, true),
    LITERATURE(tr("Ulasan bacaan"), PaperGroup.STUDY, true), ASSIGNMENTS(tr("Daftar tugas"), PaperGroup.STUDY, true), THESIS(tr("Rencana naskah"), PaperGroup.STUDY, true),
    STUDY_PLAN(tr("Jadwal belajar"), PaperGroup.STUDY, true), EXAM_PREP(tr("Persiapan ujian"), PaperGroup.STUDY, true),
    PLANNER_DAY(tr("Planner harian"), PaperGroup.PLAN, true), PLANNER_WEEK(tr("Planner mingguan"), PaperGroup.PLAN, true), CALENDAR(tr("Kalender"), PaperGroup.PLAN, true),
    TERM(tr("Planner semester"), PaperGroup.PLAN, true), TODO(tr("Daftar centang"), PaperGroup.PLAN, true), MEETING(tr("Notulen rapat"), PaperGroup.PLAN, true),
    PROJECT(tr("Rencana proyek"), PaperGroup.PLAN, true), TASKS(tr("Papan tugas"), PaperGroup.PLAN, true), HABITS(tr("Pelacak kebiasaan"), PaperGroup.PLAN, true), GOALS(tr("Target"), PaperGroup.PLAN, true),
    STORYBOARD("Storyboard", PaperGroup.CREATIVE, true), COMIC(tr("Komik"), PaperGroup.CREATIVE, true), MOOD_BOARD("Moodboard", PaperGroup.CREATIVE, true),
    ILLUSTRATION(tr("Ilustrasi"), PaperGroup.CREATIVE, true), WIREFRAME("Wireframe", PaperGroup.CREATIVE, true), UI_SKETCH(tr("Sketsa layar HP"), PaperGroup.CREATIVE, true), MUSIC(tr("Paranada"), PaperGroup.CREATIVE, true),
    JOURNAL(tr("Jurnal"), PaperGroup.PERSONAL, true), DIARY(tr("Buku harian"), PaperGroup.PERSONAL, true), TRAVEL(tr("Rencana perjalanan"), PaperGroup.PERSONAL, true),
    BUDGET(tr("Anggaran"), PaperGroup.PERSONAL, true), READING(tr("Daftar bacaan"), PaperGroup.PERSONAL, true);

    /** Garis tulis mendatar yang punya garis tepi kiri. */
    val ruled get() = this == LINED || this == NARROW || this == WIDE
    /** Jarak antargaris bawaan (mm); 0 = tidak punya jarak yang bisa diatur. */
    val gapMm get() = when (this) { LINED -> 8f; NARROW -> 6f; WIDE -> 10f; DOT, GRID -> 5f; ISOMETRIC -> 7f; else -> 0f }
}

// ================================================================ kertas (NT-01)

data class PaperSpec(
    val size: PaperSize = PaperSize.A4,
    val landscape: Boolean = false,
    val pattern: PaperPattern = PaperPattern.LINED,
    val color: PaperColor = PaperColor.WHITE,
    /** Resolusi halaman. 200 dpi menjaga A3 di bawah 4096 px. */
    val dpi: Int = 200,
    /** Jarak garis atau kotak (mm); 0 = bawaan polanya. */
    val gap: Float = 0f,
    /** Garis tepi kiri kertas bergaris (mm dari tepi); 0 = tanpa garis tepi. */
    val margin: Float = DEFAULT_MARGIN,
    /** Kepekatan garis, 0,3 (samar) sampai 1,6 (tegas). */
    val lineStrength: Float = 1f,
    val texture: PaperTexture = PaperTexture.SMOOTH,
    /** Ukuran tegak (mm) untuk [PaperSize.CUSTOM] dan [PaperSize.TABLET]. */
    val customW: Float = 0f,
    val customH: Float = 0f,
) {
    private val shortMm get() = if (size.fixed) size.wMm else customW.takeIf { it > 0f }?.coerceIn(PaperSize.MIN_MM, PaperSize.MAX_MM) ?: PaperSize.A4.wMm
    private val longMm get() = if (size.fixed) size.hMm else customH.takeIf { it > 0f }?.coerceIn(PaperSize.MIN_MM, PaperSize.MAX_MM) ?: PaperSize.A4.hMm
    val pxPerMm get() = dpi / 25.4f
    val widthMm get() = if (landscape) longMm else shortMm
    val heightMm get() = if (landscape) shortMm else longMm
    val widthPx get() = (widthMm * pxPerMm).roundToInt()
    val heightPx get() = (heightMm * pxPerMm).roundToInt()
    val gapMm get() = if (gap > 0f && pattern.gapMm > 0f) gap else pattern.gapMm
    /** "A4", "Letter", atau "180 × 240 mm". */
    val sizeLabel get() = if (size.fixed) size.label else "${widthMm.roundToInt()} × ${heightMm.roundToInt()} mm"

    /** Polos tanpa tekstur: tidak ada yang perlu digambar. */
    val plain get() = pattern == PaperPattern.BLANK && texture == PaperTexture.SMOOTH

    /**
     * Gambar pola kertas atau template di atas transparan. Null bila polos tanpa tekstur.
     * [month] dipakai template kalender; [w] dan [h] = ukuran halamannya kalau bukan lagi ukuran kertas ini (papan yang diperluas).
     */
    fun renderPattern(month: YearMonth = YearMonth.now(), w: Int = widthPx, h: Int = heightPx): Bitmap? {
        if (plain) return null
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        PaperTextures.draw(c, this)
        PaperTemplates.draw(c, this, w.toFloat(), h.toFloat(), month)
        return bmp
    }

    /**
     * Kertas buku ini untuk halaman yang jenisnya mungkin lain: papan tulis ([board]) di buku biasa, atau halaman biasa di buku
     * yang dimulai sebagai papan tulis.
     */
    fun forPage(board: Boolean): PaperSpec = when {
        board == size.open -> this
        board -> board(color, pattern.takeIf { it in BOARD_PATTERNS } ?: PaperPattern.DOT)
        else -> copy(size = PaperSize.A4, landscape = false, dpi = 200, gap = 0f, customW = 0f, customH = 0f)
    }

    /** Polanya untuk papan tulis yang tidak bertepi, sama letaknya dengan [renderPattern]; null = bukan pola papan. */
    val look: SheetLook? get() {
        if (!size.open || texture != PaperTexture.SMOOTH || pattern !in BOARD_PATTERNS) return null
        val kind = when (pattern) { PaperPattern.DOT -> SheetLook.Kind.DOT; PaperPattern.GRID -> SheetLook.Kind.GRID; PaperPattern.LINED -> SheetLook.Kind.LINED; else -> SheetLook.Kind.BLANK }
        val half = when (pattern) { PaperPattern.DOT -> PaperTemplates.DOT; PaperPattern.GRID -> PaperTemplates.GRID_LINE / 2; else -> PaperTemplates.LINE / 2 }
        return SheetLook(kind, gapMm * pxPerMm, if (pattern == PaperPattern.LINED) PaperTemplates.FIRST_LINE * pxPerMm else 0f, half * pxPerMm, PaperTemplates.strength(color.line, color.ink, lineStrength))
    }

    /** Pola, warna, dan setelan kertas ini di lembar seukuran [page]. */
    fun onSheet(page: PaperSpec) = copy(size = page.size, landscape = page.landscape, dpi = page.dpi, customW = page.customW, customH = page.customH)

    /** Kertas ini untuk halaman yang ukuran sebenarnya [w]×[h] piksel: papan yang diperluas, halaman PDF, hasil pindai. */
    fun covering(w: Int, h: Int): PaperSpec {
        if (widthPx == w && heightPx == h || size.open) return this
        for (s in PaperSize.entries) if (s.fixed && !s.board && !s.open) for (lying in listOf(false, true)) {
            val p = copy(size = s, landscape = lying, customW = 0f, customH = 0f)
            if (abs(p.widthPx - w) <= 2 && abs(p.heightPx - h) <= 2) return p
        }
        // Lebih rapat bila perlu, supaya sisi panjangnya tidak terpotong batas ukuran sendiri.
        val fine = max(dpi, ceil(max(w, h) * 25.4f / PaperSize.MAX_MM).toInt())
        return copy(size = PaperSize.CUSTOM, landscape = false, dpi = fine, customW = w * 25.4f / fine, customH = h * 25.4f / fine)
    }

    /** Pola yang sama selebar [width] piksel untuk pratinjau. Garisnya pas di piksel, jadi tebalnya rata sekecil apa pun. */
    fun renderPreview(width: Int, month: YearMonth = YearMonth.now()): Bitmap? {
        if (width <= 0 || plain) return null
        val height = (width * heightMm / widthMm).roundToInt().coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val c = SnapCanvas(bmp)
        PaperTextures.draw(c, this)
        PaperTemplates.draw(c, this, width.toFloat(), height.toFloat(), month, width / widthMm)
        return bmp
    }

    /** Gambar mini halaman kosong dengan pola [pattern] dari [renderPattern]. */
    fun thumbnail(pattern: Bitmap?): Bitmap {
        if (size.open) return BoardFrame.of(null).let { f ->
            Bitmap.createBitmap(f[2] - f[0], f[3] - f[1], Bitmap.Config.ARGB_8888).also { b ->
                Canvas(b).apply { drawColor(color.argb); pattern?.let { drawBitmap(it, -f[0].toFloat(), -f[1].toFloat(), null) } }
            }
        }
        val small = pattern?.shrunkTo(THUMB_SIDE)
        val scale = minOf(1f, THUMB_SIDE.toFloat() / maxOf(widthPx, heightPx))
        val bmp = Bitmap.createBitmap(small?.width ?: (widthPx * scale).roundToInt().coerceAtLeast(1), small?.height ?: (heightPx * scale).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(color.argb)
        small?.let { c.drawBitmap(it, 0f, 0f, null); if (it !== pattern) it.recycle() }
        return bmp
    }

    /** Kunci baru hanya ditulis kalau berbeda dari bawaannya, jadi buku biasa tetap persis seperti sebelumnya. */
    fun toJson(): JSONObject = JSONObject().put("size", size.name).put("landscape", landscape)
        .put("pattern", pattern.name).put("color", color.name).put("dpi", dpi).apply {
            if (gap > 0f) put("gap", gap.toDouble())
            if (margin != DEFAULT_MARGIN) put("margin", margin.toDouble())
            if (lineStrength != 1f) put("lines", lineStrength.toDouble())
            if (texture != PaperTexture.SMOOTH) put("texture", texture.name)
            if (!size.fixed) put("w", customW.toDouble()).put("h", customH.toDouble())
        }

    companion object {
        const val DEFAULT_MARGIN = 25f
        /** Latar papan tulis: pola berulang saja, dengan jarak yang nyaman dilihat dari jauh (mm). */
        val BOARD_PATTERNS = listOf(PaperPattern.DOT, PaperPattern.GRID, PaperPattern.LINED, PaperPattern.BLANK)
        private const val BOARD_GAP = 8f

        fun board(color: PaperColor = PaperColor.WHITE, pattern: PaperPattern = PaperPattern.DOT) =
            PaperSpec(PaperSize.OPEN, pattern = pattern, color = color, dpi = PaperSize.OPEN_DPI, gap = if (pattern == PaperPattern.BLANK) 0f else BOARD_GAP, margin = 0f)

        fun fromJson(o: JSONObject?): PaperSpec {
            fun num(key: String, default: Float) = o?.optDouble(key, default.toDouble())?.toFloat()?.takeIf { it.isFinite() } ?: default
            return PaperSpec(
                size = PaperSize.entries.firstOrNull { it.name == o?.optString("size") } ?: PaperSize.A4,
                landscape = o?.optBoolean("landscape") ?: false,
                pattern = PaperPattern.entries.firstOrNull { it.name == o?.optString("pattern") } ?: PaperPattern.LINED,
                color = PaperColor.of(o?.optString("color")),
                dpi = o?.optInt("dpi", 200) ?: 200,
                gap = num("gap", 0f).let { if (it > 0f) it.coerceIn(3f, 20f) else 0f },
                margin = num("margin", DEFAULT_MARGIN).coerceIn(0f, 60f),
                lineStrength = num("lines", 1f).coerceIn(0.3f, 1.6f),
                texture = PaperTexture.entries.firstOrNull { it.name == o?.optString("texture") } ?: PaperTexture.SMOOTH,
                customW = num("w", 0f), customH = num("h", 0f),
            )
        }
    }
}

/** Tekstur kertas: ubin kecil berulang, jadi ukuran berkas halaman nyaris tidak bertambah. */
object PaperTextures {
    private const val SIDE = 128

    /** Kepekatan 0..255 tiap titik ubin [texture]; mulus di sambungannya. */
    fun tile(texture: PaperTexture): IntArray {
        val rnd = Random(7)
        val noise = FloatArray(SIDE * SIDE) { rnd.nextFloat() }
        fun at(x: Int, y: Int) = noise[((y + SIDE) % SIDE) * SIDE + (x + SIDE) % SIDE]
        fun smooth(x: Int, y: Int, r: Int): Float { var s = 0f; for (dy in -r..r) for (dx in -r..r) s += at(x + dx, y + dy); return s / ((2 * r + 1) * (2 * r + 1)) }
        return IntArray(SIDE * SIDE) { i ->
            val x = i % SIDE; val y = i / SIDE
            val v = when (texture) {
                PaperTexture.SMOOTH -> 0f
                PaperTexture.GRAIN -> (smooth(x, y, 1) - 0.5f) * 1.5f
                PaperTexture.COLD_PRESS -> (smooth(x, y, 3) - 0.5f) * 5f
                PaperTexture.LINEN -> (if (x % 4 == 0) 0.35f else 0f) + (if (y % 4 == 0) 0.35f else 0f) + (at(x, y) - 0.5f) * 0.25f
            }
            // Beberapa tingkat saja: tetap terlihat berserat dan mudah dimampatkan.
            (v.coerceIn(0f, 1f) * 6f).roundToInt() * 5
        }
    }

    fun draw(c: Canvas, spec: PaperSpec) {
        if (spec.texture == PaperTexture.SMOOTH) return
        val shade = if (spec.color.dark) 0xFFFFFF else 0x000000
        val px = IntArray(SIDE * SIDE).also { out -> tile(spec.texture).forEachIndexed { i, a -> out[i] = (a shl 24) or shade } }
        val tile = Bitmap.createBitmap(px, SIDE, SIDE, Bitmap.Config.ARGB_8888)
        // Tersaring supaya tidak berkotak-kotak saat kertasnya digambar lebih besar.
        c.drawPaint(Paint(Paint.FILTER_BITMAP_FLAG).apply { shader = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT) })
    }
}
