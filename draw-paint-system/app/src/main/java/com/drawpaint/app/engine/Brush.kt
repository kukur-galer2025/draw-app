package com.drawpaint.app.engine

import com.drawpaint.app.tr
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** [HAND] = pen dan jari sama-sama menggeser halaman; [LASER] = menunjuk tanpa meninggalkan tinta. */
enum class Tool { BRUSH, ERASER, EYEDROPPER, SMUDGE, BLUR, SELECT, FILL, GRADIENT, SHAPE, TRANSFORM, LIQUIFY, VECTOR_EDIT, HAND, LASER, TEXT }

/** [BrushSettings.px] untuk halaman berkerapatan [pxPerMm]. Patokannya 200 dpi; yang di atas sepertiganya dianggap halaman biasa. */
fun finePx(pxPerMm: Float): Float = (pxPerMm / (200f / 25.4f)).let { if (it > 0f && it < 0.35f) it else 1f }

/** Jenis operasi langsung ke layer (tanpa front buffer). */
enum class DirectKind { ERASE, PAINT, SMUDGE, BLUR, WET }

/**
 * Pengaturan brush berbasis stamp (BR-01, BR-02, BR-07).
 * Semua ukuran dalam piksel dokumen. Tekanan yang masuk sudah dinormalisasi oleh [PressureProfile].
 */
data class BrushSettings(
    val id: String,
    val name: String,
    /** Diameter maksimum. */
    val size: Float,
    val color: Int = 0xFF1B1B1F.toInt(),
    /** Opacity per stamp, 0..1. */
    val flow: Float = 1f,
    /** 0 = sangat lembut, 1 = tepi keras. */
    val hardness: Float = 0.85f,
    /** Jarak antar stamp sebagai fraksi diameter. */
    val spacing: Float = 0.08f,
    /** Ukuran minimum saat tekanan nol, sebagai fraksi ukuran. */
    val minSizeRatio: Float = 0.08f,
    val sizePressure: Boolean = true,
    val pressureOpacity: Boolean = false,
    /** Kekuatan tekstur butiran kertas 0..1. */
    val grain: Float = 0f,
    /** Skala tekstur butiran, 1 = 256 px dokumen per ulangan. */
    val grainScale: Float = 1f,
    /** Butiran halus grafit, bukan serat kertas kasar: untuk garis setipis tulisan. */
    val fine: Boolean = false,
    /** Rasio tinggi/lebar tip: 1 = bulat, < 1 = pipih (marker, kaligrafi). */
    val aspect: Float = 1f,
    /** Sudut tip dalam derajat. */
    val angle: Float = 0f,
    val angleJitter: Float = 0f,
    val sizeJitter: Float = 0f,
    val opacityJitter: Float = 0f,
    /** Sebaran stamp sebagai fraksi ukuran. */
    val scatter: Float = 0f,
    /** BR-09: campur warna basah, 0 = cat biasa, 1 = hampir seluruhnya warna canvas. */
    val wet: Float = 0f,
    /** BR-08: tekstur kedua di dalam goresan (dual brush). */
    val dual: Float = 0f,
    val dualScale: Float = 1f,
    /** BR-10: tekstur kertas yang bereaksi pada tekanan (tekanan rendah = hanya puncak butiran). */
    val grainPressure: Float = 0f,
    /** Tip kustom dari gambar (BR-11). Null = tip bulat. */
    val tipId: String? = null,
    /** Preset buatan pengguna (BR-06). */
    val custom: Boolean = false,
    /** Titik dihubungkan dengan kurva. Mati untuk bentuk (kotak, panah) dan tulisan dari versi lama, supaya tidak berubah. */
    val curve: Boolean = false,
    /** Opacity saat tekanan nol, sebagai fraksi [flow]; berlaku bila [pressureOpacity]. */
    val minOpacity: Float = 0.1f,
    /** Kepekatan satu goresan utuh: tidak menumpuk di dalam goresan yang sama, hanya dengan goresan lain. */
    val opacity: Float = 1f,
    /** Pengaruh pen yang direbahkan (arsiran pensil): goresan melebar dan memudar. 0 = kemiringan diabaikan. */
    val tilt: Float = 0f,
    /**
     * Besar satu piksel halaman biasa dalam piksel dokumen ini. 1 = halaman biasa; di papan tulis satu piksel mewakili
     * hampir satu milimeter, jadi batas "setipis satu piksel" ikut mengecil dan tulisan tetap mulus saat diperbesar.
     */
    val px: Float = 1f,
) {
    /** Tepinya keras dan isinya rata, jadi stamp yang berimpit tidak menambah apa pun. */
    val solid get() = hardness >= 0.85f && grain == 0f && dual == 0f && wet == 0f && scatter == 0f && sizeJitter == 0f && angleJitter == 0f &&
        opacityJitter == 0f && tipId == null

    /** Stamp kedua kuas bisa digambar dalam satu perintah; ukuran dan kepekatannya sudah ada di stampnya. */
    fun drawsLike(o: BrushSettings) = this === o || color == o.color && hardness == o.hardness && grain == o.grain && grainScale == o.grainScale &&
        fine == o.fine && aspect == o.aspect && dual == o.dual && dualScale == o.dualScale && grainPressure == o.grainPressure &&
        tipId == o.tipId && px == o.px && opacity == o.opacity

    /** Kuas ini di halaman berkerapatan [pxPerMm]: garis dan teksturnya sama halusnya dengan di halaman biasa. */
    fun onPage(pxPerMm: Float): BrushSettings {
        val f = finePx(pxPerMm)
        if (px != 1f || f == 1f) return this
        return copy(px = f, grainScale = grainScale * f, dualScale = dualScale * f)
    }

    /** Kuas ini setelah goresannya dibesarkan [s] kali dan dipindah ke halaman berkerapatan [pxPerMm] (null = tidak diketahui). */
    fun movedTo(pxPerMm: Float?, s: Float): BrushSettings {
        val plain = if (px == 1f) this else copy(px = 1f, grainScale = grainScale / px, dualScale = dualScale / px)
        val here = if (pxPerMm == null) this else plain.onPage(pxPerMm)
        return here.copy(size = (size * s).coerceIn(0.5f * here.px, 2000f))
    }

    fun radiusFor(p: Float, lean: Float = 0f): Float {
        val base = size * 0.5f
        val r = if (sizePressure) base * (minSizeRatio + (1f - minSizeRatio) * p) else base
        return max(0.5f * px, r * (1f + TILT_WIDEN * leaning(lean)))
    }

    fun alphaFor(p: Float, lean: Float = 0f): Float =
        (if (pressureOpacity) flow * (minOpacity + (1f - minOpacity) * p) else flow) * (1f - TILT_FADE * leaning(lean))

    /** Alat tulis yang tipis dan tegas: ketukan singkat harus menjadi titik yang terbaca, bukan bekas samar seperti pada lukisan. */
    val dots: Boolean get() = size <= 26f * px && hardness >= 0.5f && scatter == 0f && wet == 0f

    /** 0 = pen dipegang biasa, 1 = rebah penuh. [lean] = AXIS_TILT dalam radian (0 = tegak lurus dengan layar). */
    private fun leaning(lean: Float) = if (tilt <= 0f) 0f else tilt * ((lean - TILT_FROM) / (TILT_TO - TILT_FROM)).coerceIn(0f, 1f)

    /**
     * Brush untuk goresan yang diputar atau dicerminkan: ujung pipihnya ikut, supaya stabilo dan kaligrafi tidak berubah
     * tebal. [map] mengubah sebuah arah (x, y) di dokumen seperti goresannya.
     */
    fun turned(map: (FloatArray) -> Unit): BrushSettings {
        if (aspect >= 1f && tipId == null) return this
        val a = Math.toRadians(angle.toDouble())
        val dir = floatArrayOf(cos(a).toFloat(), sin(a).toFloat())
        map(dir)
        // Ujung pipih sama saja setelah diputar 180°, gambar tip tidak.
        val turn = if (tipId == null) 180.0 else 360.0
        val deg = Math.toDegrees(atan2(dir[1], dir[0]).toDouble())
        return copy(angle = ((deg % turn + turn) % turn).toFloat())
    }

    private companion object {
        /** Posisi menulis biasa ada di bawah 50 derajat; arsiran penuh sekitar 72 derajat. */
        const val TILT_FROM = 0.87f
        const val TILT_TO = 1.25f
        const val TILT_WIDEN = 6f
        const val TILT_FADE = 0.55f
    }
}

/**
 * IN-05: cara tekanan pena menjadi ketebalan. [min] dan [max] = tekanan mentah yang dianggap paling pelan dan paling kuat;
 * [gamma] di bawah 1 membuat sentuhan ringan sudah tebal, di atas 1 perlu ditekan lebih kuat.
 */
data class PressureProfile(
    val id: String,
    val name: String,
    val min: Float = 0f,
    val max: Float = 1f,
    val gamma: Float = 1f,
    /** Tekanan diabaikan: ketebalan selalu sama. */
    val fixed: Boolean = false,
) {
    fun map(raw: Float): Float {
        val range = (max - min).coerceAtLeast(0.01f)
        return ((raw - min) / range).coerceIn(0f, 1f).pow(gamma)
    }

    companion object {
        val Soft = PressureProfile("soft", tr("Ringan"), gamma = 0.6f)
        val Default = PressureProfile("default", tr("Seimbang"))
        val Firm = PressureProfile("firm", tr("Kuat"), gamma = 1.7f)
        val Off = PressureProfile("off", tr("Mati"), fixed = true)
        val presets = listOf(Soft, Default, Firm, Off)
    }
}

/** 13 brush unggulan (BR-07). Nilai awal disetel untuk dokumen ukuran layar tablet. */
object BrushPresets {
    val all: List<BrushSettings> = listOf(
        BrushSettings("pencil", tr("Pensil"), size = 7f, flow = 0.85f, hardness = 0.55f, spacing = 0.12f,
            minSizeRatio = 0.35f, pressureOpacity = true, grain = 0.75f, grainScale = 0.5f),
        BrushSettings("color_pencil", tr("Pensil warna"), size = 12f, flow = 0.7f, hardness = 0.5f, spacing = 0.12f,
            minSizeRatio = 0.4f, pressureOpacity = true, grain = 0.6f, grainScale = 0.6f),
        BrushSettings("ink", tr("Tinta"), size = 12f, flow = 1f, hardness = 0.92f, spacing = 0.05f, minSizeRatio = 0.05f),
        BrushSettings("tech_pen", tr("Pena teknik"), size = 5f, flow = 1f, hardness = 0.95f, spacing = 0.05f, sizePressure = false),
        BrushSettings("marker", "Marker", size = 34f, flow = 0.35f, hardness = 0.9f, spacing = 0.06f,
            sizePressure = false, aspect = 0.35f, angle = 45f),
        BrushSettings("calligraphy", tr("Kaligrafi"), size = 26f, flow = 1f, hardness = 0.95f, spacing = 0.04f,
            minSizeRatio = 0.3f, aspect = 0.18f, angle = 35f),
        BrushSettings("watercolor", tr("Kuas air"), size = 60f, flow = 0.12f, hardness = 0.15f, spacing = 0.1f,
            minSizeRatio = 0.4f, pressureOpacity = true, grain = 0.3f, grainScale = 2f),
        BrushSettings("oil", tr("Cat minyak"), size = 40f, flow = 0.9f, hardness = 0.7f, spacing = 0.08f,
            minSizeRatio = 0.5f, grain = 0.55f, grainScale = 1.5f, aspect = 0.75f, angleJitter = 12f),
        BrushSettings("gouache", "Gouache", size = 36f, flow = 0.85f, hardness = 0.8f, spacing = 0.07f,
            minSizeRatio = 0.45f, grain = 0.35f, grainScale = 1.2f),
        BrushSettings("airbrush", "Airbrush", size = 140f, flow = 0.05f, hardness = 0f, spacing = 0.06f,
            sizePressure = false, pressureOpacity = true),
        BrushSettings("chalk", tr("Kapur"), size = 26f, flow = 0.8f, hardness = 0.6f, spacing = 0.1f,
            minSizeRatio = 0.5f, pressureOpacity = true, grain = 0.95f, grainScale = 0.9f, scatter = 0.05f),
        BrushSettings("charcoal", tr("Arang"), size = 22f, flow = 0.75f, hardness = 0.5f, spacing = 0.09f,
            minSizeRatio = 0.4f, pressureOpacity = true, grain = 0.85f, grainScale = 0.7f,
            aspect = 0.55f, angleJitter = 25f),
        BrushSettings("spray", tr("Tekstur semprot"), size = 50f, flow = 0.6f, hardness = 0.7f, spacing = 0.5f,
            minSizeRatio = 0.6f, sizeJitter = 0.8f, opacityJitter = 0.5f, scatter = 0.6f),
        BrushSettings("wet_oil", tr("Cat basah"), size = 44f, flow = 0.9f, hardness = 0.6f, spacing = 0.08f,
            minSizeRatio = 0.5f, wet = 0.55f, grain = 0.3f, grainScale = 1.2f),
        BrushSettings("dry_brush", tr("Kuas kering"), size = 38f, flow = 0.85f, hardness = 0.7f, spacing = 0.07f,
            minSizeRatio = 0.5f, dual = 0.85f, dualScale = 0.6f, angleJitter = 6f),
        BrushSettings("pastel", tr("Pastel kertas"), size = 28f, flow = 0.9f, hardness = 0.6f, spacing = 0.09f,
            minSizeRatio = 0.5f, grain = 0.9f, grainScale = 0.8f, grainPressure = 1f),
    )

    /** Smudge dan blur (BR-04): flow = kekuatan. */
    val smudge = BrushSettings("smudge", "Smudge", size = 40f, flow = 0.7f, hardness = 0.4f, spacing = 0.12f,
        sizePressure = false, pressureOpacity = true)
    val blur = BrushSettings("blur", "Blur", size = 50f, flow = 0.6f, hardness = 0.3f, spacing = 0.15f,
        sizePressure = false, pressureOpacity = true)

    val eraserSoft = BrushSettings("eraser_soft", tr("Penghapus lembut"), size = 60f, flow = 1f, hardness = 0.3f,
        spacing = 0.08f, sizePressure = false)
    val eraserHard = BrushSettings("eraser_hard", tr("Penghapus keras"), size = 24f, flow = 1f, hardness = 0.9f,
        spacing = 0.06f, sizePressure = false)

    val erasers = listOf(eraserHard, eraserSoft)

    // NT-02: pena buku catatan. Ukuran awal untuk halaman 200 dpi (7,87 px = 1 mm).
    /** Bolpoin: tebalnya hampir tetap, sedikit mengikuti tekanan. */
    val notePen = BrushSettings("note_pen", tr("Bolpoin"), size = 4.7f, flow = 1f, hardness = 0.95f, spacing = 0.06f,
        minSizeRatio = 0.7f, sizePressure = true)
    /** Pena tinta: tebal tipis mengikuti tekanan, dengan ujung sedikit pipih yang membuat garis menanjak lebih tipis. */
    val noteFountain = BrushSettings("note_fountain", tr("Pena tinta"), size = 6.7f, hardness = 0.94f, spacing = 0.05f,
        minSizeRatio = 0.22f, aspect = 0.7f, angle = 140f)
    /** Gel: pekat dan sama tebal, tekanan tidak berpengaruh. */
    val noteGel = BrushSettings("note_gel", "Gel", size = 4.3f, hardness = 0.97f, spacing = 0.05f, sizePressure = false)
    /** Fineliner: tipis dan sama tebal; tintanya tembus, jadi persilangannya terlihat. */
    val noteFineliner = BrushSettings("note_fineliner", "Fineliner", size = 3.1f, hardness = 0.97f, spacing = 0.05f, sizePressure = false,
        opacity = 0.82f)
    /** Kaligrafi: ujung pipih 40 derajat, tebalnya ditentukan arah goresan. */
    val noteCalligraphy = BrushSettings("note_calligraphy", tr("Kaligrafi"), size = 14f, hardness = 0.96f, spacing = 0.03f,
        minSizeRatio = 0.85f, aspect = 0.14f, angle = 140f)
    val noteBrushPen = BrushSettings("note_brushpen", tr("Pena kuas"), size = 12f, flow = 1f, hardness = 0.92f, spacing = 0.05f,
        minSizeRatio = 0.12f, sizePressure = true)
    /** Spidol: lebar dan tembus pandang, tidak menggelap di dalam satu goresan. */
    val noteMarker = BrushSettings("note_marker", tr("Spidol"), size = 22f, hardness = 0.93f, spacing = 0.04f, sizePressure = false, opacity = 0.7f)
    /** Pensil grafit: butiran kertas, dan arsiran lebar bila pena direbahkan. */
    val notePencil = BrushSettings("note_pencil", tr("Pensil"), size = 4.6f, flow = 0.55f, hardness = 0.5f, spacing = 0.1f,
        minSizeRatio = 0.6f, pressureOpacity = true, minOpacity = 0.2f, grain = 0.8f, grainScale = 0.4f, fine = true, grainPressure = 0.55f,
        tilt = 1f)
    /** Pensil mekanik: tipis dan sama tebal, hanya kepekatannya yang mengikuti tekanan. */
    val noteMechanical = BrushSettings("note_mechanical", tr("Pensil mekanik"), size = 3.2f, flow = 0.6f, hardness = 0.7f, spacing = 0.1f,
        sizePressure = false, pressureOpacity = true, minOpacity = 0.35f, grain = 0.6f, grainScale = 0.35f, fine = true, grainPressure = 0.35f)
    /** NT-05: stabilo dengan ujung pipih. Digambar di layer Stabilo (multiply) supaya warna lembut dan tulisan tetap tajam. */
    val highlighter = BrushSettings("highlighter", tr("Stabilo"), size = 40f, color = 0xFFFFF176.toInt(), flow = 1f, hardness = 0.9f,
        spacing = 0.04f, sizePressure = false, aspect = 0.3f, angle = 90f)
    /** Jenis untuk alat Pena dan alat Pensil. */
    val penTypes = listOf(notePen, noteFountain, noteGel, noteFineliner, noteBrushPen, noteCalligraphy, noteMarker)
    val pencilTypes = listOf(notePencil, noteMechanical)
    val notePens = penTypes + pencilTypes
    /** Warna stabilo yang lembut. */
    val highlightColors = listOf(0xFFFFF176, 0xFFB9F6CA, 0xFFF8BBD0, 0xFFB3E5FC, 0xFFFFCC80, 0xFFD1C4E9).map { it.toInt() }

    fun byId(id: String): BrushSettings? = (all + erasers + notePens + listOf(smudge, blur, highlighter)).firstOrNull { it.id == id }
}

/**
 * Daftar stamp ringkas: [x, y, radius, alpha, sudut, tekanan] per stamp.
 * Selalu disalin saat berpindah thread.
 */
class StampList(initialCapacity: Int = 256) {
    var data = FloatArray(max(1, initialCapacity) * STRIDE)
        private set
    var size = 0
        private set

    fun add(x: Float, y: Float, radius: Float, alpha: Float, angle: Float, pressure: Float = 1f) {
        ensure(size + 1)
        val i = size * STRIDE
        data[i] = x; data[i + 1] = y; data[i + 2] = radius; data[i + 3] = alpha; data[i + 4] = angle; data[i + 5] = pressure
        size++
    }

    /** Salin stamp ke-[i] dari [other] dengan posisi baru. */
    fun addFrom(other: StampList, i: Int, x: Float, y: Float, angle: Float) {
        add(x, y, other.r(i), other.a(i), angle, other.p(i))
    }

    fun addAll(other: StampList) {
        ensure(size + other.size)
        System.arraycopy(other.data, 0, data, size * STRIDE, other.size * STRIDE)
        size += other.size
    }

    fun clear() { size = 0 }

    fun x(i: Int) = data[i * STRIDE]
    fun y(i: Int) = data[i * STRIDE + 1]
    fun r(i: Int) = data[i * STRIDE + 2]
    fun a(i: Int) = data[i * STRIDE + 3]
    fun angle(i: Int) = data[i * STRIDE + 4]
    fun p(i: Int) = data[i * STRIDE + 5]

    /** Bounding box semua stamp ke [out] = [left, top, right, bottom]. False jika kosong. */
    fun bounds(out: FloatArray): Boolean {
        if (size == 0) return false
        var left = Float.MAX_VALUE; var top = Float.MAX_VALUE
        var right = -Float.MAX_VALUE; var bottom = -Float.MAX_VALUE
        for (i in 0 until size) {
            val rad = r(i) + 2f
            left = minOf(left, x(i) - rad); top = minOf(top, y(i) - rad)
            right = maxOf(right, x(i) + rad); bottom = maxOf(bottom, y(i) + rad)
        }
        out[0] = left; out[1] = top; out[2] = right; out[3] = bottom
        return true
    }

    /** Kotak tiap [PIECE] stamp berurutan (kiri, atas, kanan, bawah), supaya potongan di luar area dilewati sekaligus; diisi [pack]. */
    var boxes: FloatArray? = null
        private set

    /** Selesai diisi dan akan disimpan lama: lepas ruang kosong di ujungnya dan catat kotak tiap potongannya. */
    fun pack() {
        if (data.size > max(1, size) * STRIDE) data = data.copyOf(max(1, size) * STRIDE)
        if (size <= PIECE) return
        val out = FloatArray((size + PIECE - 1) / PIECE * 4)
        for (k in 0 until out.size / 4) {
            var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
            for (i in k * PIECE until minOf(size, (k + 1) * PIECE)) {
                val x = x(i); val y = y(i); val rad = r(i)
                l = minOf(l, x - rad); t = minOf(t, y - rad); r = maxOf(r, x + rad); b = maxOf(b, y + rad)
            }
            out[k * 4] = l; out[k * 4 + 1] = t; out[k * 4 + 2] = r; out[k * 4 + 3] = b
        }
        boxes = out
    }

    /**
     * Buang stamp yang jaraknya dari stamp sebelumnya tidak terlihat bila satu piksel dokumen = [scale] piksel layar. Hanya untuk
     * kuas yang [BrushSettings.solid]: garisnya sama saja karena stampnya pekat dan saling menutup. [aspect] = rasio ujungnya.
     */
    fun thin(scale: Float, aspect: Float) {
        if (size < 3) return
        for (i in 0 until size) if (a(i) < 0.99f) return
        var kept = 1
        for (i in 1 until size) {
            val j = kept - 1
            val r = max(minOf(r(i), r(j)) * aspect * scale, 0.5f)
            val gap = minOf(THIN_PX, r / 2) / scale
            val dx = x(i) - x(j); val dy = y(i) - y(j)
            if (i < size - 1 && dx * dx + dy * dy < gap * gap && kotlin.math.abs(r(i) - r(j)) * scale < SWELL_PX) continue
            if (kept != i) System.arraycopy(data, i * STRIDE, data, kept * STRIDE, STRIDE)
            kept++
        }
        size = kept
    }

    private fun ensure(count: Int) {
        if (count * STRIDE > data.size) data = data.copyOf(max(count * STRIDE, data.size * 2))
    }

    companion object {
        const val STRIDE = 6
        /** Banyaknya stamp per kotak di [boxes]. */
        const val PIECE = 64
        /** Jarak terjauh antar stamp dalam piksel layar; lekuk di tepi garisnya di bawah sepersepuluh piksel. */
        private const val THIN_PX = 1f
        /** Beda jari-jari yang masih boleh dilewati, dalam piksel layar. */
        private const val SWELL_PX = 0.2f
    }
}

/**
 * Mengubah titik input menjadi stamp berjarak tetap (IN-04), dengan jitter dan sebaran
 * dari generator acak deterministik supaya hasil prediksi dan commit konsisten.
 */
class StrokeBuilder(private val brush: BrushSettings, seed: Long) {
    private var lastX = 0f
    private var lastY = 0f
    private var lastP = 0f
    private var lastT = 0f
    private var hasLast = false
    private var distanceToNext = 0f
    private var rng = if (seed == 0L) 0x9E3779B97F4A7C15UL.toLong() else seed

    // Kurva: ruas b -> c baru digambar setelah titik sesudahnya diketahui, jadi titik terakhir selalu menunggu.
    private var knots = 0
    private var moved = false
    private val a = FloatArray(2)
    private val b = FloatArray(4)
    private val c = FloatArray(4)
    private val handles = FloatArray(4)

    /** [lean] = kemiringan pen dalam radian. Untuk brush [BrushSettings.curve], tutup goresan dengan [finish]. */
    fun addPoint(x: Float, y: Float, pressure: Float, out: StampList, lean: Float = 0f) {
        if (!brush.curve) { lineTo(x, y, pressure, lean, out); return }
        if (knots == 0) {
            lineTo(x, y, pressure, lean, out)
            set(b, x, y, pressure, lean)
            a[0] = x; a[1] = y
            knots = 1
            return
        }
        val last = if (knots == 1) b else c
        if (kotlin.math.hypot(x - last[0], y - last[1]) < MERGE * brush.px) {
            // Pen diam: tekanan yang naik menebalkan titiknya, supaya titik dan koma tidak setipis sentuhan pertamanya.
            if (pressure > last[2]) {
                if (knots == 1 && pressure > lastP + PRESS_STEP) { lastP = pressure; emit(lastX, lastY, pressure, lean, out) }
                last[2] = pressure
            }
            return
        }
        if (knots == 1) { set(c, x, y, pressure, lean); knots = 2; return }
        curveTo(x, y, out)
        a[0] = b[0]; a[1] = b[1]
        System.arraycopy(c, 0, b, 0, 4)
        set(c, x, y, pressure, lean)
    }

    /** Gambar ruas terakhir yang masih menunggu, atau tebalkan goresan yang hanya sebuah titik. */
    fun finish(out: StampList) {
        if (knots == 1 && !moved && brush.dots) {
            // Garis menumpuk beberapa stamp di setiap tempat; satu stamp saja membuat titik pensil nyaris tidak terlihat.
            repeat((1f / brush.spacing).toInt().coerceIn(1, 10)) { emit(lastX, lastY, max(lastP, DOT_PRESSURE), lastT, out) }
            moved = true
        }
        if (knots < 2) return
        curveTo(c[0], c[1], out)
        a[0] = b[0]; a[1] = b[1]
        System.arraycopy(c, 0, b, 0, 4)
        knots = 1
    }

    private fun set(k: FloatArray, x: Float, y: Float, p: Float, lean: Float) { k[0] = x; k[1] = y; k[2] = p; k[3] = lean }

    /** Ruas b -> c, dengan (nx, ny) titik sesudah c. */
    private fun curveTo(nx: Float, ny: Float, out: StampList) {
        moved = true
        InkCurve.controls(a[0], a[1], b[0], b[1], c[0], c[1], nx, ny, handles)
        val n = InkCurve.pieces(b[0], b[1], c[0], c[1], handles, brush.px)
        for (i in 1..n) {
            if (i == n) { lineTo(c[0], c[1], c[2], c[3], out); break }
            val t = i / n.toFloat(); val u = 1f - t
            val w0 = u * u * u; val w1 = 3f * u * u * t; val w2 = 3f * u * t * t; val w3 = t * t * t
            lineTo(
                w0 * b[0] + w1 * handles[0] + w2 * handles[2] + w3 * c[0],
                w0 * b[1] + w1 * handles[1] + w2 * handles[3] + w3 * c[1],
                b[2] + (c[2] - b[2]) * t, b[3] + (c[3] - b[3]) * t, out,
            )
        }
    }

    private fun lineTo(x: Float, y: Float, pressure: Float, lean: Float, out: StampList) {
        if (!hasLast) {
            emit(x, y, pressure, lean, out)
            lastX = x; lastY = y; lastP = pressure; lastT = lean; hasLast = true
            distanceToNext = spacingFor(pressure, lean)
            return
        }
        val dx = x - lastX
        val dy = y - lastY
        val dist = sqrt(dx * dx + dy * dy)
        if (dist < 1e-3f * brush.px) { lastP = pressure; lastT = lean; return }

        var d = distanceToNext
        while (d <= dist) {
            val t = d / dist
            val p = lastP + (pressure - lastP) * t
            val l = lastT + (lean - lastT) * t
            emit(lastX + dx * t, lastY + dy * t, p, l, out)
            d += spacingFor(p, l)
        }
        distanceToNext = d - dist
        lastX = x; lastY = y; lastP = pressure; lastT = lean
    }

    fun copy(): StrokeBuilder = StrokeBuilder(brush, rng).also {
        it.lastX = lastX; it.lastY = lastY; it.lastP = lastP; it.lastT = lastT
        it.hasLast = hasLast; it.distanceToNext = distanceToNext; it.rng = rng
        it.knots = knots; it.moved = moved
        a.copyInto(it.a); b.copyInto(it.b); c.copyInto(it.c)
    }

    private fun emit(x: Float, y: Float, p: Float, lean: Float, out: StampList) {
        var r = brush.radiusFor(p, lean)
        if (brush.sizeJitter > 0f) r *= 1f - brush.sizeJitter * rand()
        var a = brush.alphaFor(p, lean)
        if (brush.opacityJitter > 0f) a *= 1f - brush.opacityJitter * rand()
        var sx = x
        var sy = y
        if (brush.scatter > 0f) {
            val ang = rand() * 2f * PI.toFloat()
            val dist = rand() * brush.scatter * brush.size
            sx += cos(ang) * dist; sy += sin(ang) * dist
        }
        var angle = Math.toRadians(brush.angle.toDouble()).toFloat()
        if (brush.angleJitter > 0f) {
            angle += (rand() - 0.5f) * 2f * Math.toRadians(brush.angleJitter.toDouble()).toFloat()
        }
        out.add(sx, sy, max(0.5f * brush.px, r), a, angle, p)
    }

    /** xorshift64*, hasil 0..1. */
    private fun rand(): Float {
        var s = rng
        s = s xor (s shl 13); s = s xor (s ushr 7); s = s xor (s shl 17)
        rng = s
        return ((s ushr 40).toFloat() / (1L shl 24).toFloat())
    }

    private fun spacingFor(p: Float, lean: Float) = max(0.5f * brush.px, brush.radiusFor(p, lean) * 2f * brush.spacing)

    private companion object {
        /** Titik yang lebih rapat dari ini (piksel dokumen) dianggap pen yang diam. */
        const val MERGE = 0.3f
        const val PRESS_STEP = 0.03f
        /** Titik dan tanda baca biasanya disentuh ringan; tebalnya disamakan dengan garis yang ditulis biasa. */
        const val DOT_PRESSURE = 0.5f
    }
}

/**
 * Goresan yang selesai. [points] = data mentah (x, y, tekanan, tilt, waktu ms) untuk LY-06.
 */
class Stroke(
    val layerId: String,
    val brush: BrushSettings,
    val stamps: StampList,
    val points: FloatArray,
    val erase: Boolean,
    val seed: Long = 0L,
    /** Salinan simetri untuk layer vektor (titik sudah ditransformasi). */
    val mirrors: List<FloatArray> = emptyList(),
) {
    companion object { const val POINT_STRIDE = 5 }
}
