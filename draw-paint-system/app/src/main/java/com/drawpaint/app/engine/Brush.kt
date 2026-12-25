package com.drawpaint.app.engine

import com.drawpaint.app.tr
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

enum class Tool { BRUSH, ERASER, EYEDROPPER, SMUDGE, BLUR, SELECT, FILL, GRADIENT, SHAPE, TRANSFORM, LIQUIFY, VECTOR_EDIT }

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
) {
    fun radiusFor(p: Float): Float {
        val base = size * 0.5f
        return if (sizePressure) max(0.5f, base * (minSizeRatio + (1f - minSizeRatio) * p)) else max(0.5f, base)
    }

    fun alphaFor(p: Float): Float = if (pressureOpacity) flow * (0.1f + 0.9f * p) else flow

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
}

/** IN-05: profil kalibrasi tekanan per pen. */
data class PressureProfile(
    val id: String,
    val name: String,
    val min: Float = 0f,
    val max: Float = 1f,
    val gamma: Float = 1f,
) {
    fun map(raw: Float): Float {
        val range = (max - min).coerceAtLeast(0.01f)
        return ((raw - min) / range).coerceIn(0f, 1f).pow(gamma)
    }

    companion object {
        val Default = PressureProfile("default", tr("Standar"))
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
        BrushSettings("tech_pen", tr("Pen teknik"), size = 5f, flow = 1f, hardness = 0.95f, spacing = 0.05f, sizePressure = false),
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

    // NT-02: pen catatan. Ukuran awal untuk halaman 200 dpi (7,87 px = 1 mm).
    val notePen = BrushSettings("note_pen", tr("Pulpen"), size = 4.7f, flow = 1f, hardness = 0.95f, spacing = 0.06f,
        minSizeRatio = 0.7f, sizePressure = true)
    val notePencil = BrushSettings("note_pencil", tr("Pensil"), size = 4f, flow = 0.8f, hardness = 0.6f, spacing = 0.1f,
        minSizeRatio = 0.5f, pressureOpacity = true, grain = 0.65f, grainScale = 0.4f, grainPressure = 0.5f)
    val noteBrushPen = BrushSettings("note_brushpen", "Brush pen", size = 12f, flow = 1f, hardness = 0.92f, spacing = 0.05f,
        minSizeRatio = 0.12f, sizePressure = true)
    /** NT-05: stabilo dengan ujung pipih. Digambar di layer Stabilo (multiply) supaya warna lembut dan tulisan tetap tajam. */
    val highlighter = BrushSettings("highlighter", tr("Stabilo"), size = 40f, color = 0xFFFFF176.toInt(), flow = 1f, hardness = 0.9f,
        spacing = 0.04f, sizePressure = false, aspect = 0.3f, angle = 90f)
    val notePens = listOf(notePen, notePencil, noteBrushPen)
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

    private fun ensure(count: Int) {
        if (count * STRIDE > data.size) data = data.copyOf(max(count * STRIDE, data.size * 2))
    }

    companion object { const val STRIDE = 6 }
}

/**
 * Mengubah titik input menjadi stamp berjarak tetap (IN-04), dengan jitter dan sebaran
 * dari generator acak deterministik supaya hasil prediksi dan commit konsisten.
 */
class StrokeBuilder(private val brush: BrushSettings, seed: Long) {
    private var lastX = 0f
    private var lastY = 0f
    private var lastP = 0f
    private var hasLast = false
    private var distanceToNext = 0f
    private var rng = if (seed == 0L) 0x9E3779B97F4A7C15UL.toLong() else seed

    fun addPoint(x: Float, y: Float, pressure: Float, out: StampList) {
        if (!hasLast) {
            emit(x, y, pressure, out)
            lastX = x; lastY = y; lastP = pressure; hasLast = true
            distanceToNext = spacingFor(pressure)
            return
        }
        val dx = x - lastX
        val dy = y - lastY
        val dist = sqrt(dx * dx + dy * dy)
        if (dist < 1e-3f) { lastP = pressure; return }

        var d = distanceToNext
        while (d <= dist) {
            val t = d / dist
            val p = lastP + (pressure - lastP) * t
            emit(lastX + dx * t, lastY + dy * t, p, out)
            d += spacingFor(p)
        }
        distanceToNext = d - dist
        lastX = x; lastY = y; lastP = pressure
    }

    fun copy(): StrokeBuilder = StrokeBuilder(brush, rng).also {
        it.lastX = lastX; it.lastY = lastY; it.lastP = lastP
        it.hasLast = hasLast; it.distanceToNext = distanceToNext; it.rng = rng
    }

    private fun emit(x: Float, y: Float, p: Float, out: StampList) {
        var r = brush.radiusFor(p)
        if (brush.sizeJitter > 0f) r *= 1f - brush.sizeJitter * rand()
        var a = brush.alphaFor(p)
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
        out.add(sx, sy, max(0.5f, r), a, angle, p)
    }

    /** xorshift64*, hasil 0..1. */
    private fun rand(): Float {
        var s = rng
        s = s xor (s shl 13); s = s xor (s ushr 7); s = s xor (s shl 17)
        rng = s
        return ((s ushr 40).toFloat() / (1L shl 24).toFloat())
    }

    private fun spacingFor(p: Float) = max(0.5f, brush.radiusFor(p) * 2f * brush.spacing)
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
