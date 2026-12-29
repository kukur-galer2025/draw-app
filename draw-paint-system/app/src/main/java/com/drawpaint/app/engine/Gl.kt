package com.drawpaint.app.engine

import android.graphics.Bitmap
import android.opengl.GLES20
import android.opengl.GLUtils
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private const val TAG = "DrawPaintGl"

/** Kode GL kompatibel GLES 2.0 supaya jalan di context default graphics-core. */
object GlUtil {
    fun compile(type: Int, src: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, src)
        GLES20.glCompileShader(shader)
        val ok = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, ok, 0)
        if (ok[0] == 0) {
            val log = GLES20.glGetShaderInfoLog(shader)
            GLES20.glDeleteShader(shader)
            throw IllegalStateException("Shader gagal dikompilasi: $log")
        }
        return shader
    }

    fun program(vs: String, fs: String): Int {
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, compile(GLES20.GL_VERTEX_SHADER, vs))
        GLES20.glAttachShader(p, compile(GLES20.GL_FRAGMENT_SHADER, fs))
        GLES20.glLinkProgram(p)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) throw IllegalStateException("Program gagal di-link: ${GLES20.glGetProgramInfoLog(p)}")
        return p
    }

    fun floatBuffer(floats: Int): FloatBuffer =
        ByteBuffer.allocateDirect(floats * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

    fun byteBuffer(bytes: Int): ByteBuffer = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder())

    fun checkError(where: String) {
        val e = GLES20.glGetError()
        if (e != GLES20.GL_NO_ERROR) Log.w(TAG, "GL error 0x${Integer.toHexString(e)} di $where")
    }

    /** Blend normal untuk warna premultiplied alpha. */
    fun normalBlend() {
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
    }

    /**
     * Blend layer langsung ke layar yang sudah buram (detail tajam): normal, multiply, atau screen untuk warna
     * premultiplied. Sama dengan hasil komposit karena latar halaman selalu buram.
     */
    fun screenBlend(mode: BlendMode) {
        GLES20.glEnable(GLES20.GL_BLEND)
        when (mode) {
            BlendMode.MULTIPLY -> GLES20.glBlendFunc(GLES20.GL_DST_COLOR, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            BlendMode.SCREEN -> GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_COLOR)
            else -> GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        }
    }

    /** Blend penghapus: alpha tujuan dikurangi sebesar alpha stamp. */
    fun eraseBlend() {
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_ZERO, GLES20.GL_ONE_MINUS_SRC_ALPHA)
    }

    private const val GL_MAX = 0x8008
    private var hasMax: Boolean? = null

    /**
     * Stamp yang bertumpuk memakai nilai terbesarnya, jadi goresan tembus pandang tidak menggelap di tempat yang dilewati dua
     * kali. Kembalikan dengan [addBlend]. GPU tanpa dukungan ini memakai blend biasa.
     */
    fun maxBlend() {
        normalBlend()
        val ok = hasMax ?: (GLES20.glGetString(GLES20.GL_VERSION).orEmpty().contains("OpenGL ES 3") ||
            GLES20.glGetString(GLES20.GL_EXTENSIONS).orEmpty().contains("GL_EXT_blend_minmax")).also { hasMax = it }
        if (ok) GLES20.glBlendEquation(GL_MAX)
    }

    fun addBlend() = GLES20.glBlendEquation(GLES20.GL_FUNC_ADD)

    fun maxTextureSize(): Int {
        val v = IntArray(1)
        GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, v, 0)
        return if (v[0] > 0) v[0] else 4096
    }

    fun setTextureParams(repeat: Boolean = false) {
        val wrap = if (repeat) GLES20.GL_REPEAT else GLES20.GL_CLAMP_TO_EDGE
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, wrap)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, wrap)
    }

    /** Tekstur 1x1 warna solid (premultiplied). */
    fun solidTexture(argb: Int): Int {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0])
        setTextureParams()
        val a = (argb ushr 24) and 0xFF
        val buf = byteBuffer(4)
        buf.put(((argb shr 16 and 0xFF) * a / 255).toByte())
        buf.put(((argb shr 8 and 0xFF) * a / 255).toByte())
        buf.put(((argb and 0xFF) * a / 255).toByte())
        buf.put(a.toByte())
        buf.position(0)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, 1, 1, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buf)
        return ids[0]
    }

    /**
     * Tekstur butiran kertas 256x256 yang bisa diulang tanpa sambungan (value noise beberapa oktaf).
     * [cells] = jumlah butir terbesar per sisi: 8 = serat kertas, 32 = grafit.
     */
    fun grainTexture(cells: Int = 8): Int = noise(grainPixels(cells), GRAIN_SIDE)

    /** Butirannya saja (256 × 256, 0..255), juga dipakai [StrokeSample]. */
    fun grainPixels(cells: Int = 8): ByteArray {
        val n = GRAIN_SIDE
        val octaves = if (cells > 8) 3 else 4
        val pixels = ByteArray(n * n)
        val lattice = Array(octaves) { o -> val side = cells shl o; FloatArray(side * side) { hash(it * 7919 + o * 104729) } }
        for (y in 0 until n) for (x in 0 until n) {
            var v = 0f; var amp = 0.5f; var total = 0f
            for (o in 0 until octaves) {
                val side = cells shl o
                val fx = x.toFloat() / n * side
                val fy = y.toFloat() / n * side
                val x0 = floor(fx).toInt(); val y0 = floor(fy).toInt()
                val tx = smooth(fx - x0); val ty = smooth(fy - y0)
                val g = lattice[o]
                fun at(ix: Int, iy: Int) = g[(iy.mod(side)) * side + ix.mod(side)]
                val a = at(x0, y0) + (at(x0 + 1, y0) - at(x0, y0)) * tx
                val b = at(x0, y0 + 1) + (at(x0 + 1, y0 + 1) - at(x0, y0 + 1)) * tx
                v += (a + (b - a) * ty) * amp
                total += amp
                amp *= 0.55f
            }
            val c = ((v / total - 0.5f) * 1.8f + 0.5f).coerceIn(0f, 1f)
            pixels[y * n + x] = (c * 255).toInt().toByte()
        }
        return pixels
    }

    /** Tekstur bulu kuas (garis-garis acak memanjang) untuk dual brush. */
    fun dualTexture(): Int = noise(dualPixels(), DUAL_SIDE)

    fun dualPixels(): ByteArray {
        val n = DUAL_SIDE
        val pixels = ByteArray(n * n)
        for (y in 0 until n) {
            val row = hash(y * 31 + 7)
            for (x in 0 until n) {
                val streak = hash(y * 977 + (x / 24) * 13)
                val v = if (row > 0.35f) (0.55f + 0.45f * streak) else 0.15f * streak
                pixels[y * n + x] = (v.coerceIn(0f, 1f) * 255).toInt().toByte()
            }
        }
        return pixels
    }

    const val GRAIN_SIDE = 256
    const val DUAL_SIDE = 128

    /** Tekstur abu-abu [n] × [n] yang berulang tanpa sambungan. */
    private fun noise(pixels: ByteArray, n: Int): Int {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0])
        setTextureParams(repeat = true)
        val buf = byteBuffer(pixels.size).put(pixels)
        buf.position(0)
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_LUMINANCE, n, n, 0, GLES20.GL_LUMINANCE, GLES20.GL_UNSIGNED_BYTE, buf)
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 4)
        return ids[0]
    }

    /** Tekstur GL_ALPHA dari array byte w x h (baris 0 = atas). */
    fun alphaTexture(data: ByteArray, w: Int, h: Int, existing: Int = 0): Int {
        val tex = if (existing != 0) existing else IntArray(1).also { GLES20.glGenTextures(1, it, 0) }[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
        setTextureParams()
        val buf = byteBuffer(data.size).put(data)
        buf.position(0)
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_ALPHA, w, h, 0, GLES20.GL_ALPHA, GLES20.GL_UNSIGNED_BYTE, buf)
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 4)
        return tex
    }

    fun deleteTexture(tex: Int) {
        if (tex != 0) GLES20.glDeleteTextures(1, intArrayOf(tex), 0)
    }

    private fun smooth(t: Float) = t * t * (3f - 2f * t)

    private fun hash(i: Int): Float {
        var h = i * 374761393 + 668265263
        h = (h xor (h ushr 13)) * 1274126177
        h = h xor (h ushr 16)
        return (h and 0xFFFF) / 65535f
    }
}

/**
 * Menggambar stamp sebagai quad yang bisa diputar dan dipipihkan.
 * Tepi lembut dari jarak ke pusat, tekstur butiran dari koordinat dokumen,
 * dibatasi mask seleksi ([selTexture], koordinat dokumen / ukuran dokumen).
 */
class StampProgram(private val grainTexture: Int, private val fineTexture: Int, private val dualTexture: Int, private val whiteTexture: Int) {
    private val program = GlUtil.program(VS, FS)
    private val aPos = GLES20.glGetAttribLocation(program, "a_pos")
    private val aUv = GLES20.glGetAttribLocation(program, "a_uv")
    private val aAlpha = GLES20.glGetAttribLocation(program, "a_alpha")
    private val aP = GLES20.glGetAttribLocation(program, "a_p")
    private val uMvp = GLES20.glGetUniformLocation(program, "u_mvp")
    private val uColor = GLES20.glGetUniformLocation(program, "u_color")
    private val uHardness = GLES20.glGetUniformLocation(program, "u_hardness")
    private val uGrain = GLES20.glGetUniformLocation(program, "u_grain")
    private val uGrainStrength = GLES20.glGetUniformLocation(program, "u_grain_strength")
    private val uGrainScale = GLES20.glGetUniformLocation(program, "u_grain_scale")
    private val uGrainPressure = GLES20.glGetUniformLocation(program, "u_grain_pressure")
    private val uDual = GLES20.glGetUniformLocation(program, "u_dual")
    private val uDualStrength = GLES20.glGetUniformLocation(program, "u_dual_strength")
    private val uDualScale = GLES20.glGetUniformLocation(program, "u_dual_scale")
    private val uSel = GLES20.glGetUniformLocation(program, "u_sel")
    private val uDocSize = GLES20.glGetUniformLocation(program, "u_doc_size")
    private val uTip = GLES20.glGetUniformLocation(program, "u_tip")
    private val uUseTip = GLES20.glGetUniformLocation(program, "u_use_tip")
    private val vertices = GlUtil.floatBuffer(CHUNK * FLOATS_PER_STAMP)
    /** Diisi dulu di sini lalu disalin sekaligus: menulis satu-satu ke [vertices] beberapa kali lebih lambat. */
    private val filled = FloatArray(CHUNK * FLOATS_PER_STAMP)
    /** Dua segitiga per stamp dari keempat sudutnya. */
    private val corners = GlUtil.byteBuffer(CHUNK * 6 * 2).asShortBuffer().apply {
        for (i in 0 until CHUNK) for (k in CORNERS) put((i * 4 + k).toShort())
        position(0)
    }

    /** Mask seleksi (GL_ALPHA, orientasi bitmap) atau tekstur putih 1x1. */
    var selTexture = whiteTexture
    var docW = 1f
    var docH = 1f
    /** Tekstur tip kustom berdasarkan id brush. */
    val tips = HashMap<String, Int>()

    /**
     * Gambar stamp [from, to). [alphaScale] mengalikan opacity (pratinjau layer transparan).
     * [clip] = (left, top, right, bottom) di koordinat dokumen untuk melewati stamp di luar area.
     */
    fun draw(
        stamps: StampList,
        from: Int,
        to: Int,
        mvp: FloatArray,
        brush: BrushSettings,
        alphaScale: Float = 1f,
        clip: FloatArray? = null,
        colorOverride: Int? = null,
        useSelection: Boolean = true,
    ) {
        if (to <= from) return
        begin(mvp, brush, alphaScale, clip, colorOverride, useSelection)
        put(stamps, from, to)
        end()
    }

    private var aspect = 1f
    private var least = 0f
    private var clip: FloatArray? = null
    private var count = 0

    /** Mulai deretan stamp dengan [brush] yang sama; isi dengan [put], tutup dengan [end]. Lihat [BrushSettings.drawsLike]. */
    fun begin(mvp: FloatArray, brush: BrushSettings, alphaScale: Float = 1f, clip: FloatArray? = null, colorOverride: Int? = null, useSelection: Boolean = true) {
        GLES20.glUseProgram(program)
        GLES20.glUniformMatrix4fv(uMvp, 1, false, mvp, 0)
        val color = colorOverride ?: brush.color
        GLES20.glUniform4f(
            uColor,
            ((color shr 16) and 0xFF) / 255f,
            ((color shr 8) and 0xFF) / 255f,
            (color and 0xFF) / 255f,
            ((color ushr 24) and 0xFF) / 255f * alphaScale,
        )
        GLES20.glUniform1f(uHardness, brush.hardness.coerceIn(0f, 0.99f))
        GLES20.glUniform1f(uGrainStrength, brush.grain)
        GLES20.glUniform1f(uGrainScale, 256f * brush.grainScale.coerceAtLeast(0.05f))
        GLES20.glUniform1f(uGrainPressure, brush.grainPressure)
        GLES20.glUniform1f(uDualStrength, brush.dual)
        GLES20.glUniform1f(uDualScale, 128f * brush.dualScale.coerceAtLeast(0.05f))
        GLES20.glUniform2f(uDocSize, docW, docH)
        bind(1, if (brush.fine) fineTexture else grainTexture, uGrain)
        bind(2, if (useSelection) selTexture else whiteTexture, uSel)
        bind(3, dualTexture, uDual)
        val tip = brush.tipId?.let { tips[it] }
        GLES20.glUniform1f(uUseTip, if (tip != null) 1f else 0f)
        bind(4, tip ?: whiteTexture, uTip)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)

        aspect = brush.aspect.coerceIn(0.05f, 1f)
        least = if (brush.px < 1f) 0.5f / pxOn(mvp) else 0f
        this.clip = clip
        count = 0
    }

    fun put(stamps: StampList, from: Int = 0, to: Int = stamps.size) {
        val clip = clip
        val boxes = stamps.boxes
        if (clip != null && boxes != null && from == 0 && to == stamps.size) {
            // Potongan yang seluruhnya di luar area dilewati sekaligus.
            for (k in 0 until boxes.size / 4) {
                val b = k * 4
                if (boxes[b + 2] + least < clip[0] || boxes[b] - least > clip[2] || boxes[b + 3] + least < clip[1] || boxes[b + 1] - least > clip[3]) continue
                putEach(stamps, k * StampList.PIECE, min(to, (k + 1) * StampList.PIECE), clip)
            }
        } else putEach(stamps, from, to, clip)
    }

    private fun putEach(stamps: StampList, from: Int, to: Int, clip: FloatArray?) {
        val d = stamps.data; val least = least; val aspect = aspect
        val l = clip?.get(0) ?: 0f; val t = clip?.get(1) ?: 0f; val right = clip?.get(2) ?: 0f; val b = clip?.get(3) ?: 0f
        for (i in from until to) {
            val k = i * StampList.STRIDE
            val x = d[k]; val y = d[k + 1]; val r = max(d[k + 2], least)
            if (clip != null && (x + r < l || x - r > right || y + r < t || y - r > b)) continue
            putQuad(x, y, r, max(r * aspect, least), d[k + 4], d[k + 3], d[k + 5])
            count++
            if (count == CHUNK) { flush(count); count = 0 }
        }
    }

    fun end() {
        if (count > 0) flush(count)
        count = 0; clip = null
    }

    private val viewport = IntArray(4)

    /** Piksel sasaran per piksel dokumen: goresan papan yang lebih tipis dari satu piksel layar tetap tergambar utuh, tidak putus-putus. */
    private fun pxOn(mvp: FloatArray): Float {
        GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, viewport, 0)
        return max(0.01f, kotlin.math.hypot(mvp[0] * viewport[2], mvp[1] * viewport[3]) / 2f)
    }

    private fun bind(unit: Int, tex: Int, loc: Int) {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
        GLES20.glUniform1i(loc, unit)
    }

    /** Keempat sudut satu stamp: (-1,-1), (1,-1), (1,1), (-1,1). */
    private fun putQuad(x: Float, y: Float, hx: Float, hy: Float, angle: Float, a: Float, p: Float) {
        val f = filled; val i = count * FLOATS_PER_STAMP
        // Setengah sumbu datar (ax, ay) dan tegak (bx, by).
        var ax = hx; var ay = 0f; var bx = 0f; var by = hy
        if (angle != 0f) { val c = cos(angle); val s = sin(angle); ax = c * hx; ay = s * hx; bx = -s * hy; by = c * hy }
        f[i] = x - ax - bx; f[i + 1] = y - ay - by; f[i + 2] = -1f; f[i + 3] = -1f; f[i + 4] = a; f[i + 5] = p
        f[i + 6] = x + ax - bx; f[i + 7] = y + ay - by; f[i + 8] = 1f; f[i + 9] = -1f; f[i + 10] = a; f[i + 11] = p
        f[i + 12] = x + ax + bx; f[i + 13] = y + ay + by; f[i + 14] = 1f; f[i + 15] = 1f; f[i + 16] = a; f[i + 17] = p
        f[i + 18] = x - ax + bx; f[i + 19] = y - ay + by; f[i + 20] = -1f; f[i + 21] = 1f; f[i + 22] = a; f[i + 23] = p
    }

    private fun flush(count: Int) {
        val stride = FLOATS_PER_VERTEX * 4
        vertices.clear()
        vertices.put(filled, 0, count * FLOATS_PER_STAMP)
        vertices.position(0)
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, stride, vertices)
        GLES20.glEnableVertexAttribArray(aPos)
        vertices.position(2)
        GLES20.glVertexAttribPointer(aUv, 2, GLES20.GL_FLOAT, false, stride, vertices)
        GLES20.glEnableVertexAttribArray(aUv)
        vertices.position(4)
        GLES20.glVertexAttribPointer(aAlpha, 1, GLES20.GL_FLOAT, false, stride, vertices)
        GLES20.glEnableVertexAttribArray(aAlpha)
        vertices.position(5)
        GLES20.glVertexAttribPointer(aP, 1, GLES20.GL_FLOAT, false, stride, vertices)
        GLES20.glEnableVertexAttribArray(aP)
        GLES20.glDrawElements(GLES20.GL_TRIANGLES, count * 6, GLES20.GL_UNSIGNED_SHORT, corners)
        GLES20.glDisableVertexAttribArray(aP)
        GLES20.glDisableVertexAttribArray(aAlpha)
        vertices.clear()
    }

    companion object {
        private const val CHUNK = 2048
        private const val FLOATS_PER_VERTEX = 6
        private const val FLOATS_PER_STAMP = 4 * FLOATS_PER_VERTEX
        private val CORNERS = intArrayOf(0, 1, 2, 0, 2, 3)

        private const val VS = """
            uniform mat4 u_mvp;
            attribute vec2 a_pos;
            attribute vec2 a_uv;
            attribute float a_alpha;
            attribute float a_p;
            varying vec2 v_uv;
            varying vec2 v_doc;
            varying float v_alpha;
            varying float v_p;
            void main() {
                v_uv = a_uv;
                v_doc = a_pos;
                v_alpha = a_alpha;
                v_p = a_p;
                gl_Position = u_mvp * vec4(a_pos, 0.0, 1.0);
            }
        """

        private const val FS = """
            #ifdef GL_FRAGMENT_PRECISION_HIGH
            precision highp float;
            #else
            precision mediump float;
            #endif
            uniform vec4 u_color;
            uniform float u_hardness;
            uniform sampler2D u_grain;
            uniform float u_grain_strength;
            uniform float u_grain_scale;
            uniform float u_grain_pressure;
            uniform sampler2D u_dual;
            uniform float u_dual_strength;
            uniform float u_dual_scale;
            uniform sampler2D u_sel;
            uniform vec2 u_doc_size;
            uniform sampler2D u_tip;
            uniform float u_use_tip;
            varying vec2 v_uv;
            varying vec2 v_doc;
            varying float v_alpha;
            varying float v_p;
            void main() {
                float a;
                if (u_use_tip > 0.5) {
                    if (abs(v_uv.x) > 1.0 || abs(v_uv.y) > 1.0) discard;
                    a = texture2D(u_tip, v_uv * 0.5 + 0.5).a;
                } else {
                    float d = length(v_uv);
                    if (d > 1.0) discard;
                    a = 1.0 - smoothstep(u_hardness, 1.0, d);
                }
                a *= v_alpha * u_color.a;
                if (u_grain_strength > 0.0) {
                    float g = texture2D(u_grain, v_doc / u_grain_scale).r;
                    if (u_grain_pressure > 0.0) {
                        float th = (1.0 - v_p) * 0.8 * u_grain_pressure;
                        a *= mix(1.0, smoothstep(th, th + 0.25, g), u_grain_strength);
                    } else {
                        a *= mix(1.0, g, u_grain_strength);
                    }
                }
                if (u_dual_strength > 0.0) {
                    float d2 = texture2D(u_dual, v_doc / u_dual_scale).r;
                    a *= mix(1.0, d2, u_dual_strength);
                }
                a *= texture2D(u_sel, v_doc / u_doc_size).a;
                gl_FragColor = vec4(u_color.rgb * a, a);
            }
        """
    }
}

/**
 * Titik x, y, u, v untuk menggambar halaman dan tekstur, dikirim lewat buffer GPU. Larik di memori aplikasi juga sah
 * di GLES 2.0, tapi ada driver yang kadang kehilangan segitiga pertamanya: halaman tampil terpotong miring.
 */
class QuadStream {
    private val id = IntArray(1)

    /** Kirim [vertices] titik dari awal [data], lalu pasang ke atribut posisi dan uv ([aUv] -1 = shader tanpa uv). */
    fun bind(data: FloatBuffer, vertices: Int, aPos: Int, aUv: Int) {
        if (id[0] == 0) GLES20.glGenBuffers(1, id, 0)
        data.position(0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, id[0])
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, vertices * STRIDE, data, GLES20.GL_STREAM_DRAW)
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, STRIDE, 0)
        GLES20.glEnableVertexAttribArray(aPos)
        if (aUv >= 0) {
            GLES20.glVertexAttribPointer(aUv, 2, GLES20.GL_FLOAT, false, STRIDE, 8)
            GLES20.glEnableVertexAttribArray(aUv)
        }
        // Stamp memakai larik memori: buffer tidak boleh tertinggal terpasang.
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
    }

    private companion object { const val STRIDE = 16 }
}

/** Menggambar tekstur premultiplied pada empat titik sudut bebas (bisa diputar). */
open class TextureProgram(fragment: String = FS) {
    protected val program = GlUtil.program(VS, fragment)
    private val aPos = GLES20.glGetAttribLocation(program, "a_pos")
    private val aUv = GLES20.glGetAttribLocation(program, "a_uv")
    private val uMvp = GLES20.glGetUniformLocation(program, "u_mvp")
    private val uTex = GLES20.glGetUniformLocation(program, "u_tex")
    private val uAlpha = GLES20.glGetUniformLocation(program, "u_alpha")
    private val vertices = GlUtil.floatBuffer(6 * 4)
    private val stream = QuadStream()

    fun drawRect(texture: Int, mvp: FloatArray, l: Float, t: Float, r: Float, b: Float, alpha: Float, flipV: Boolean) {
        draw(texture, mvp, floatArrayOf(l, t, r, t, r, b, l, b), alpha, flipV)
    }

    /**
     * [corners] = kiri-atas, kanan-atas, kanan-bawah, kiri-bawah (8 float).
     * [flipV] = true untuk tekstur layer/FBO (baris atas dokumen di t = 1),
     * false untuk bitmap (baris 0 di t = 0).
     */
    fun draw(texture: Int, mvp: FloatArray, corners: FloatArray, alpha: Float, flipV: Boolean) {
        val vTop = if (flipV) 1f else 0f
        val vBottom = if (flipV) 0f else 1f
        vertices.clear()
        vertices.put(corners[0]).put(corners[1]).put(0f).put(vTop)
        vertices.put(corners[2]).put(corners[3]).put(1f).put(vTop)
        vertices.put(corners[4]).put(corners[5]).put(1f).put(vBottom)
        vertices.put(corners[0]).put(corners[1]).put(0f).put(vTop)
        vertices.put(corners[4]).put(corners[5]).put(1f).put(vBottom)
        vertices.put(corners[6]).put(corners[7]).put(0f).put(vBottom)
        GLES20.glUseProgram(program)
        GLES20.glUniformMatrix4fv(uMvp, 1, false, mvp, 0)
        GLES20.glUniform1f(uAlpha, alpha)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
        GLES20.glUniform1i(uTex, 0)
        stream.bind(vertices, 6, aPos, aUv)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 6)
    }

    companion object {
        private const val VS = """
            uniform mat4 u_mvp;
            attribute vec2 a_pos;
            attribute vec2 a_uv;
            varying vec2 v_uv;
            void main() {
                v_uv = a_uv;
                gl_Position = u_mvp * vec4(a_pos, 0.0, 1.0);
            }
        """
        private const val FS = """
            precision mediump float;
            uniform sampler2D u_tex;
            uniform float u_alpha;
            varying vec2 v_uv;
            void main() {
                gl_FragColor = texture2D(u_tex, v_uv) * u_alpha;
            }
        """
    }
}

/**
 * Mengecilkan tekstur dengan merata-ratakan semua pikselnya. Pengambilan sampel biasa hanya melihat empat piksel terdekat,
 * jadi garis tipis hilang dari gambar mini.
 */
class ShrinkProgram : TextureProgram(FS) {
    private val uTaps = GLES20.glGetUniformLocation(program, "u_taps")
    private val uStep = GLES20.glGetUniformLocation(program, "u_step")

    /** Tekstur [w] × [h] (orientasi layer) digambar memenuhi target yang [ratio] kali lebih kecil. */
    fun draw(texture: Int, mvp: FloatArray, w: Float, h: Float, ratio: Float) {
        // Satu sampel sudah merata-ratakan 2 × 2 piksel.
        val taps = ceil(ratio / 2f).coerceIn(1f, MAX_TAPS.toFloat())
        GLES20.glUseProgram(program)
        GLES20.glUniform1f(uTaps, taps)
        GLES20.glUniform2f(uStep, ratio / taps / w, ratio / taps / h)
        drawRect(texture, mvp, 0f, 0f, w, h, 1f, flipV = true)
    }

    private companion object {
        const val MAX_TAPS = 24
        const val FS = """
            #ifdef GL_FRAGMENT_PRECISION_HIGH
            precision highp float;
            #else
            precision mediump float;
            #endif
            uniform sampler2D u_tex;
            uniform float u_alpha;
            uniform float u_taps;
            uniform vec2 u_step;
            varying vec2 v_uv;
            void main() {
                vec4 sum = vec4(0.0);
                float middle = (u_taps - 1.0) * 0.5;
                for (int y = 0; y < $MAX_TAPS; y++) {
                    if (float(y) >= u_taps) break;
                    for (int x = 0; x < $MAX_TAPS; x++) {
                        if (float(x) >= u_taps) break;
                        sum += texture2D(u_tex, v_uv + (vec2(float(x), float(y)) - middle) * u_step);
                    }
                }
                gl_FragColor = sum / (u_taps * u_taps) * u_alpha;
            }
        """
    }
}

/**
 * GPU gagal membaca gambar: memorinya habis atau konteksnya hilang. Hasil bacanya nol semua, dan kalau dianggap isi halaman,
 * simpanan berikutnya akan menghapus lukisan yang sebenarnya masih ada di berkas.
 */
class GpuFailure(code: Int) : RuntimeException("GL 0x${Integer.toHexString(code)}")

/**
 * Tekstur + framebuffer seukuran dokumen. Diproyeksikan dengan ortho(0, w, h, 0),
 * sehingga baris atas dokumen ada di baris GL paling atas (y GL = h - 1 - y dokumen).
 */
class GlLayer(val width: Int, val height: Int) {
    val texture: Int
    val framebuffer: Int

    init {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        texture = ids[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
        GlUtil.setTextureParams()
        GLES20.glTexImage2D(
            GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, width, height, 0,
            GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null,
        )
        GLES20.glGenFramebuffers(1, ids, 0)
        framebuffer = ids[0]
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, framebuffer)
        GLES20.glFramebufferTexture2D(
            GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, texture, 0,
        )
        clear()
    }

    fun clear() {
        bind()
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
        GLES20.glClearColor(0f, 0f, 0f, 0f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
    }

    fun bind() {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, framebuffer)
        GLES20.glViewport(0, 0, width, height)
    }

    /** Baca area di koordinat GL (origin kiri bawah). Melempar [GpuFailure] kalau hasilnya tidak bisa dipercaya. */
    fun read(x: Int, glY: Int, w: Int, h: Int, out: ByteBuffer) {
        // Galat lama milik perintah lain dibuang dulu; dibatasi, karena konteks yang hilang melaporkan galat tanpa henti.
        for (i in 0 until 8) if (GLES20.glGetError() == GLES20.GL_NO_ERROR) break
        bind()
        out.position(0)
        GLES20.glReadPixels(x, glY, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, out)
        out.position(0)
        val e = GLES20.glGetError()
        if (e != GLES20.GL_NO_ERROR) throw GpuFailure(e)
    }

    fun write(x: Int, glY: Int, w: Int, h: Int, data: ByteBuffer) {
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
        data.position(0)
        GLES20.glTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, x, glY, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, data)
        data.position(0)
    }

    fun release() {
        GLES20.glDeleteFramebuffers(1, intArrayOf(framebuffer), 0)
        GLES20.glDeleteTextures(1, intArrayOf(texture), 0)
    }
}

/** Gambar impor sebagai tekstur (IM-01). */
class GlImage(bitmap: Bitmap) {
    val texture: Int
    val width = bitmap.width
    val height = bitmap.height

    init {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        texture = ids[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
        GlUtil.setTextureParams()
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
    }

    /** Ganti isinya dengan [bitmap] yang seukuran. */
    fun update(bitmap: Bitmap) {
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
        GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, bitmap)
    }

    fun release() {
        GLES20.glDeleteTextures(1, intArrayOf(texture), 0)
    }
}
