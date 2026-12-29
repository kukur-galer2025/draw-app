package com.drawpaint.app.engine

import android.opengl.GLES20

/** Blend mode layer (LY-02). Nilai = indeks di shader dan kunci PSD. */
enum class BlendMode(val label: String, val psdKey: String) {
    NORMAL("Normal", "norm"), MULTIPLY("Multiply", "mul "), SCREEN("Screen", "scrn"),
    OVERLAY("Overlay", "over"), SOFT_LIGHT("Soft Light", "sLit"), HARD_LIGHT("Hard Light", "hLit"),
    DARKEN("Darken", "dark"), LIGHTEN("Lighten", "lite"), COLOR_DODGE("Color Dodge", "div "),
    COLOR_BURN("Color Burn", "idiv"), ADD("Add", "lddg"), DIFFERENCE("Difference", "diff"),
    HUE("Hue", "hue "), SATURATION("Saturation", "sat "), COLOR("Color", "colr"),
    LUMINOSITY("Luminosity", "lum "), EXCLUSION("Exclusion", "smud"), SUBTRACT("Subtract", "fsub");

    companion object {
        fun fromPsd(key: String) = entries.firstOrNull { it.psdKey == key } ?: NORMAL
        fun of(i: Int) = entries.getOrElse(i) { NORMAL }
    }
}

/** Jenis filter (v1: HSL, BC, blur; v2: levels, sharpen, noise, color balance, curves). */
enum class FilterType(val id: Int) {
    HSL(0), BRIGHTNESS_CONTRAST(1), BLUR(2), LEVELS(4), SHARPEN(5), NOISE(6), COLOR_BALANCE(7), CURVES(8),
}

/**
 * Shader quad umum: posisi di koordinat dokumen, uv mengikuti konvensi layer (baris atas dokumen di t = 1).
 * Tekstur bitmap (mask seleksi, mask isi) diambil dengan uv (x, 1 - y) di shader.
 */
open class QuadShader(fs: String) {
    private val program = GlUtil.program(VS, fs)
    private val aPos = GLES20.glGetAttribLocation(program, "a_pos")
    private val aUv = GLES20.glGetAttribLocation(program, "a_uv")
    private val locations = HashMap<String, Int>()
    private var buf = GlUtil.floatBuffer(6 * 4)
    private val stream = QuadStream()

    private fun loc(name: String) = locations.getOrPut(name) { GLES20.glGetUniformLocation(program, name) }

    fun use(mvp: FloatArray): QuadShader {
        GLES20.glUseProgram(program)
        GLES20.glUniformMatrix4fv(loc("u_mvp"), 1, false, mvp, 0)
        val ds = loc("u_doc_size")
        if (ds >= 0) GLES20.glUniform2f(ds, docW, docH)
        return this
    }

    fun tex(name: String, unit: Int, texture: Int): QuadShader {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
        GLES20.glUniform1i(loc(name), unit)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        return this
    }

    fun f(name: String, v: Float): QuadShader { GLES20.glUniform1f(loc(name), v); return this }
    fun f2(name: String, a: Float, b: Float): QuadShader { GLES20.glUniform2f(loc(name), a, b); return this }
    fun f4(name: String, a: Float, b: Float, c: Float, d: Float): QuadShader { GLES20.glUniform4f(loc(name), a, b, c, d); return this }

    /** corners & uvs: kiri-atas, kanan-atas, kanan-bawah, kiri-bawah. */
    fun draw(corners: FloatArray, uvs: FloatArray) {
        buf.clear()
        for (i in intArrayOf(0, 1, 2, 0, 2, 3)) {
            buf.put(corners[i * 2]).put(corners[i * 2 + 1]).put(uvs[i * 2]).put(uvs[i * 2 + 1])
        }
        stream.bind(buf, 6, aPos, aUv)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 6)
    }

    /** Segitiga bebas: [data] = x, y, u, v per verteks. */
    fun drawMesh(data: FloatArray, vertexCount: Int) {
        if (buf.capacity() < vertexCount * 4) buf = GlUtil.floatBuffer(vertexCount * 4)
        buf.clear()
        buf.put(data, 0, vertexCount * 4)
        stream.bind(buf, vertexCount, aPos, aUv)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, vertexCount)
    }

    /** Seluruh dokumen w x h dengan uv konvensi layer. */
    fun drawDoc(w: Int, h: Int) = draw(
        floatArrayOf(0f, 0f, w.toFloat(), 0f, w.toFloat(), h.toFloat(), 0f, h.toFloat()),
        floatArrayOf(0f, 1f, 1f, 1f, 1f, 0f, 0f, 0f),
    )

    companion object {
        /** Ukuran dokumen aktif, dipakai docUv() di shader. */
        var docW = 1f
        var docH = 1f

        private const val VS = """
            uniform mat4 u_mvp;
            attribute vec2 a_pos;
            attribute vec2 a_uv;
            varying vec2 v_uv;
            varying vec2 v_doc;
            void main() {
                v_uv = a_uv;
                v_doc = a_pos;
                gl_Position = u_mvp * vec4(a_pos, 0.0, 1.0);
            }
        """

        const val HEADER = """
            #ifdef GL_FRAGMENT_PRECISION_HIGH
            precision highp float;
            #else
            precision mediump float;
            #endif
            varying vec2 v_uv;
            varying vec2 v_doc;
            uniform vec2 u_doc_size;
            vec2 bmpUv(vec2 uv) { return vec2(uv.x, 1.0 - uv.y); }
            vec2 docUv() { return v_doc / u_doc_size; }
            vec3 unpremul(vec4 c) { return c.a > 0.0001 ? c.rgb / c.a : vec3(0.0); }
            float lum(vec3 c) { return dot(c, vec3(0.299, 0.587, 0.114)); }
        """
    }
}

/** Komposit satu layer ke backdrop dengan blend mode W3C + clipping mask. */
class CompositeShader : QuadShader(HEADER + """
    uniform sampler2D u_src;
    uniform sampler2D u_dst;
    uniform sampler2D u_clip;
    uniform float u_opacity;
    uniform float u_clip_opacity;
    uniform float u_use_clip;
    uniform sampler2D u_mask;
    uniform float u_use_mask;
    uniform float u_mode;

    vec3 clipColor(vec3 c) {
        float l = lum(c); float n = min(min(c.r, c.g), c.b); float x = max(max(c.r, c.g), c.b);
        if (n < 0.0) c = l + (c - l) * l / max(l - n, 0.0001);
        if (x > 1.0) c = l + (c - l) * (1.0 - l) / max(x - l, 0.0001);
        return c;
    }
    vec3 setLum(vec3 c, float l) { return clipColor(c + (l - lum(c))); }
    float sat(vec3 c) { return max(max(c.r, c.g), c.b) - min(min(c.r, c.g), c.b); }
    vec3 setSat(vec3 c, float s) {
        float mx = max(max(c.r, c.g), c.b); float mn = min(min(c.r, c.g), c.b);
        return mx > mn ? (c - mn) * s / (mx - mn) : vec3(0.0);
    }
    float softLight(float b, float s) {
        float d = b <= 0.25 ? ((16.0 * b - 12.0) * b + 4.0) * b : sqrt(b);
        return s <= 0.5 ? b - (1.0 - 2.0 * s) * b * (1.0 - b) : b + (2.0 * s - 1.0) * (d - b);
    }
    float hardLight(float b, float s) { return s <= 0.5 ? b * 2.0 * s : 1.0 - (1.0 - b) * (1.0 - (2.0 * s - 1.0)); }
    float dodge(float b, float s) { return b <= 0.0 ? 0.0 : (s >= 1.0 ? 1.0 : min(1.0, b / (1.0 - s))); }
    float burn(float b, float s) { return b >= 1.0 ? 1.0 : (s <= 0.0 ? 0.0 : 1.0 - min(1.0, (1.0 - b) / s)); }

    vec3 blendFn(vec3 b, vec3 s, float m) {
        if (m < 0.5) return s;
        if (m < 1.5) return b * s;
        if (m < 2.5) return b + s - b * s;
        if (m < 3.5) return vec3(hardLight(s.r, b.r), hardLight(s.g, b.g), hardLight(s.b, b.b));
        if (m < 4.5) return vec3(softLight(b.r, s.r), softLight(b.g, s.g), softLight(b.b, s.b));
        if (m < 5.5) return vec3(hardLight(b.r, s.r), hardLight(b.g, s.g), hardLight(b.b, s.b));
        if (m < 6.5) return min(b, s);
        if (m < 7.5) return max(b, s);
        if (m < 8.5) return vec3(dodge(b.r, s.r), dodge(b.g, s.g), dodge(b.b, s.b));
        if (m < 9.5) return vec3(burn(b.r, s.r), burn(b.g, s.g), burn(b.b, s.b));
        if (m < 10.5) return min(vec3(1.0), b + s);
        if (m < 11.5) return abs(b - s);
        if (m < 12.5) return setLum(setSat(s, sat(b)), lum(b));
        if (m < 13.5) return setLum(setSat(b, sat(s)), lum(b));
        if (m < 14.5) return setLum(s, lum(b));
        if (m < 15.5) return setLum(b, lum(s));
        if (m < 16.5) return b + s - 2.0 * b * s;
        return max(vec3(0.0), b - s);
    }

    void main() {
        vec4 src = texture2D(u_src, v_uv) * u_opacity;
        if (u_use_mask > 0.5) src *= texture2D(u_mask, v_uv).a;
        if (u_use_clip > 0.5) src *= texture2D(u_clip, v_uv).a * u_clip_opacity;
        vec4 dst = texture2D(u_dst, v_uv);
        vec3 cs = unpremul(src);
        vec3 cb = unpremul(dst);
        vec3 bl = clamp(blendFn(cb, cs, u_mode), 0.0, 1.0);
        vec3 co = src.rgb * (1.0 - dst.a) + dst.rgb * (1.0 - src.a) + src.a * dst.a * bl;
        gl_FragColor = vec4(co, src.a + dst.a * (1.0 - src.a));
    }
""")

/** Tekstur dikali mask seleksi (konvensi bitmap). */
class MaskedShader : QuadShader(HEADER + """
    uniform sampler2D u_src;
    uniform sampler2D u_mask;
    uniform float u_alpha;
    uniform float u_invert;
    void main() {
        float m = texture2D(u_mask, docUv()).a;
        if (u_invert > 0.5) m = 1.0 - m;
        gl_FragColor = texture2D(u_src, v_uv) * m * u_alpha;
    }
""")

/** Warna solid dikali mask isi dan mask seleksi (TL-01). */
class FillShader : QuadShader(HEADER + """
    uniform vec4 u_color;
    uniform sampler2D u_fill;
    uniform sampler2D u_sel;
    void main() {
        float a = u_color.a * texture2D(u_fill, bmpUv(v_uv)).a * texture2D(u_sel, docUv()).a;
        gl_FragColor = vec4(u_color.rgb * a, a);
    }
""")

/** Gradien linier/radial dari warna ke transparan (TL-02). */
class GradientShader : QuadShader(HEADER + """
    uniform vec2 u_p0;
    uniform vec2 u_p1;
    uniform float u_radial;
    uniform vec4 u_color;
    uniform sampler2D u_sel;
    void main() {
        vec2 d = u_p1 - u_p0;
        float t;
        if (u_radial > 0.5) t = length(v_doc - u_p0) / max(length(d), 0.001);
        else t = dot(v_doc - u_p0, d) / max(dot(d, d), 0.001);
        float a = u_color.a * (1.0 - clamp(t, 0.0, 1.0)) * texture2D(u_sel, docUv()).a;
        gl_FragColor = vec4(u_color.rgb * a, a);
    }
""")

/** Filter layer, hasil dicampur dengan aslinya sesuai mask seleksi. */
class FilterShader : QuadShader(HEADER + """
    uniform sampler2D u_src;
    uniform sampler2D u_orig;
    uniform sampler2D u_mask;
    uniform float u_type;
    uniform vec4 u_p;
    uniform vec2 u_dir;
    uniform float u_mask_layer;
    uniform float u_amount;

    vec3 rgb2hsl(vec3 c) {
        float mx = max(max(c.r, c.g), c.b); float mn = min(min(c.r, c.g), c.b);
        float l = (mx + mn) * 0.5; float h = 0.0; float s = 0.0;
        if (mx > mn) {
            float d = mx - mn;
            s = l > 0.5 ? d / (2.0 - mx - mn) : d / (mx + mn);
            if (mx == c.r) h = (c.g - c.b) / d + (c.g < c.b ? 6.0 : 0.0);
            else if (mx == c.g) h = (c.b - c.r) / d + 2.0;
            else h = (c.r - c.g) / d + 4.0;
            h /= 6.0;
        }
        return vec3(h, s, l);
    }
    float hue2rgb(float p, float q, float t) {
        t = fract(t);
        if (t < 1.0 / 6.0) return p + (q - p) * 6.0 * t;
        if (t < 0.5) return q;
        if (t < 2.0 / 3.0) return p + (q - p) * (2.0 / 3.0 - t) * 6.0;
        return p;
    }
    vec3 hsl2rgb(vec3 h) {
        if (h.y <= 0.0) return vec3(h.z);
        float q = h.z < 0.5 ? h.z * (1.0 + h.y) : h.z + h.y - h.z * h.y;
        float p = 2.0 * h.z - q;
        return vec3(hue2rgb(p, q, h.x + 1.0 / 3.0), hue2rgb(p, q, h.x), hue2rgb(p, q, h.x - 1.0 / 3.0));
    }
    float rand(vec2 co) { return fract(sin(dot(co, vec2(12.9898, 78.233)) + u_p.y) * 43758.5453); }

    void main() {
        vec4 orig = texture2D(u_orig, v_uv);
        vec4 res;
        if (u_type > 1.5 && u_type < 3.5) {
            // Gaussian 13 tap searah u_dir (sudah termasuk ukuran langkah).
            vec4 acc = vec4(0.0); float wsum = 0.0;
            for (int i = -6; i <= 6; i++) {
                float fi = float(i);
                float w = exp(-fi * fi / 18.0);
                acc += texture2D(u_src, v_uv + u_dir * fi) * w;
                wsum += w;
            }
            res = acc / wsum;
        } else {
            vec4 src = texture2D(u_src, v_uv);
            vec3 c = unpremul(src);
            if (u_type < 0.5) {
                vec3 h = rgb2hsl(c);
                h.x = fract(h.x + u_p.x);
                h.y = clamp(h.y * (1.0 + u_p.y), 0.0, 1.0);
                h.z = clamp(h.z + u_p.z * (u_p.z > 0.0 ? 1.0 - h.z : h.z), 0.0, 1.0);
                c = hsl2rgb(h);
            } else if (u_type < 1.5) {
                c = (c - 0.5) * (1.0 + u_p.y) + 0.5 + u_p.x;
            } else if (u_type < 4.5) {
                c = pow(clamp((c - u_p.x) / max(u_p.y - u_p.x, 0.001), 0.0, 1.0), vec3(1.0 / max(u_p.z, 0.01)));
            } else if (u_type < 5.5) {
                vec4 n = texture2D(u_src, v_uv + vec2(u_dir.x, 0.0)) + texture2D(u_src, v_uv - vec2(u_dir.x, 0.0))
                       + texture2D(u_src, v_uv + vec2(0.0, u_dir.y)) + texture2D(u_src, v_uv - vec2(0.0, u_dir.y));
                vec3 blur = unpremul(n * 0.25);
                c = c + (c - blur) * u_p.x * 3.0;
            } else if (u_type < 6.5) {
                float n = rand(v_doc) - 0.5;
                c = c + n * u_p.x;
            } else if (u_type < 7.5) {
                c = c + u_p.xyz * 0.5;
            } else {
                float l = lum(c);
                float wS = 1.0 - smoothstep(0.0, 0.5, l);
                float wH = smoothstep(0.5, 1.0, l);
                float wM = 1.0 - wS - wH;
                c = c + (u_p.x * wS + u_p.y * wM + u_p.z * wH) * 0.5;
            }
            c = clamp(c, 0.0, 1.0);
            res = vec4(c * src.a, src.a);
        }
        float m = u_mask_layer > 0.5 ? texture2D(u_mask, v_uv).a : texture2D(u_mask, docUv()).a;
        gl_FragColor = mix(orig, res, m * u_amount);
    }
""")

/** Dab smudge/blur (BR-04): salinan area canvas digambar ulang dengan mask bulat. */
class DabShader : QuadShader(HEADER + """
    uniform sampler2D u_dab;
    uniform sampler2D u_sel;
    uniform float u_uv_scale;
    uniform float u_strength;
    uniform float u_hardness;
    uniform float u_blur;
    uniform vec4 u_color;
    uniform float u_mix;
    void main() {
        vec2 c = (v_uv / u_uv_scale) * 2.0 - 1.0;
        float d = length(c);
        if (d > 1.0) discard;
        vec4 s;
        if (u_blur > 0.5) {
            float stp = u_uv_scale * 0.08;
            s = vec4(0.0);
            for (int i = -2; i <= 2; i++) for (int j = -2; j <= 2; j++) {
                s += texture2D(u_dab, v_uv + vec2(float(i), float(j)) * stp);
            }
            s /= 25.0;
        } else {
            s = texture2D(u_dab, v_uv);
        }
        if (u_mix > 0.0) s = mix(s, u_color, u_mix);
        float sel = texture2D(u_sel, docUv()).a;
        float a = (1.0 - smoothstep(u_hardness, 1.0, d)) * u_strength * sel;
        gl_FragColor = s * a;
    }
""")

/** Area di luar seleksi digelapkan supaya seleksi terlihat. */
class SelectionOverlayShader : QuadShader(HEADER + """
    uniform sampler2D u_mask;
    uniform vec4 u_tint;
    void main() {
        float m = texture2D(u_mask, docUv()).a;
        if (u_tint.a > 0.0) {
            // Buku catatan: bagian dalamnya yang diwarnai tipis, kertasnya tetap terbaca.
            gl_FragColor = vec4(u_tint.rgb, 1.0) * (u_tint.a * m);
        } else {
            float stripe = step(0.5, fract((gl_FragCoord.x + gl_FragCoord.y) / 14.0));
            gl_FragColor = vec4(0.0, 0.0, 0.0, (0.16 + 0.10 * stripe) * (1.0 - m));
        }
    }
""")

/**
 * Garis dengan tepi halus. v_uv.x = jarak sepanjang garis (px layar), v_uv.y = -1..1 melintang.
 * u_dash = panjang garis dan periodenya (px); periode 0 = garis utuh.
 */
class LineShader : QuadShader(HEADER + """
    uniform vec4 u_color;
    uniform float u_half;
    uniform vec2 u_dash;
    void main() {
        float a = clamp((1.0 - abs(v_uv.y)) * u_half, 0.0, 1.0);
        if (u_dash.y > 0.0) {
            float t = mod(v_uv.x, u_dash.y);
            a *= clamp(u_dash.x - t + 0.5, 0.0, 1.0);
        }
        gl_FragColor = vec4(u_color.rgb, 1.0) * (u_color.a * a);
    }
""")

/** Pegangan bulat: cincin berwarna dengan isi putih, atau penuh bila u_ring = 0. v_uv = -1..1, u_r = jari-jari kotaknya (px). */
class HandleShader : QuadShader(HEADER + """
    uniform vec4 u_color;
    uniform float u_r;
    uniform float u_ring;
    void main() {
        float d = length(v_uv) * u_r;
        float r = u_r - 3.0;
        float body = clamp(r - d + 0.5, 0.0, 1.0);
        float inner = u_ring > 0.0 ? clamp(r - u_ring - d + 0.5, 0.0, 1.0) : 0.0;
        float shade = 0.22 * (1.0 - body) * clamp((u_r - d) / 3.0, 0.0, 1.0);
        vec3 c = mix(u_color.rgb, vec3(1.0), inner);
        gl_FragColor = vec4(c * body, body + shade);
    }
""")

/** Sorotan lembut bersudut bulat. v_uv = jarak dari tengah kotak dalam piksel layar, u_half = setengah ukurannya. */
class SoftBoxShader : QuadShader(HEADER + """
    uniform vec4 u_color;
    uniform vec2 u_half;
    uniform float u_r;
    void main() {
        vec2 q = abs(v_uv) - u_half + u_r;
        float d = min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - u_r;
        float a = u_color.a * clamp(0.5 - d, 0.0, 1.0);
        gl_FragColor = vec4(u_color.rgb * a, a);
    }
""")

/** Titik, garis, atau kotak papan tulis; v_uv dalam petak, bilangan bulat = tepat di titik atau garisnya. [u_lines] = garis tegak, garis mendatar. */
class SheetShader : QuadShader(HEADER + """
    uniform vec4 u_color;
    uniform float u_cell;
    uniform float u_half;
    uniform float u_fade;
    uniform vec2 u_lines;
    void main() {
        vec2 c = floor(v_uv + 0.5);
        vec2 d = abs(v_uv - c) * u_cell;
        vec2 odd = step(0.5, mod(c, 2.0));
        float a;
        if (u_lines.x + u_lines.y > 0.5) {
            vec2 on = clamp(u_half + 0.5 - d, 0.0, 1.0) * mix(vec2(1.0), vec2(u_fade), odd) * u_lines;
            a = max(on.x, on.y);
        } else a = clamp(u_half + 0.5 - length(d), 0.0, 1.0) * mix(1.0, u_fade, max(odd.x, odd.y));
        a *= u_color.a;
        gl_FragColor = vec4(u_color.rgb * a, a);
    }
""")

/** Gelembung komentar: bulat dengan satu sudut lancip di kiri bawah, tepi putih, dan dua baris tulisan di dalamnya. */
class PinShader : QuadShader(HEADER + """
    uniform vec4 u_color;
    uniform vec4 u_ink;
    uniform float u_r;
    uniform float u_half;
    uniform float u_rim;
    uniform float u_clock;
    float box(vec2 p, vec2 b, float r) {
        vec2 q = abs(p) - b + r;
        return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
    }
    void main() {
        vec2 p = v_uv * u_r;
        float h = u_half;
        float round = p.x < 0.0 && p.y > 0.0 ? h * 0.14 : h;
        float d = box(p, vec2(h), round);
        float body = clamp(0.5 - d, 0.0, 1.0);
        float fill = clamp(0.5 - d - u_rim, 0.0, 1.0);
        float shade = 0.26 * (1.0 - body) * clamp(1.0 - d / (u_r - h), 0.0, 1.0);
        float t = h * 0.075;
        float g = min(box(p - vec2(0.0, -h * 0.17), vec2(h * 0.42, t), t), box(p - vec2(-h * 0.10, h * 0.17), vec2(h * 0.32, t), t));
        if (u_clock > 0.5) {
            float hands = min(box(p - vec2(0.0, -h * 0.13), vec2(t, h * 0.13 + t), t), box(p - vec2(h * 0.10, 0.0), vec2(h * 0.10 + t, t), t));
            g = min(abs(length(p) - h * 0.50) - t, hands);
        }
        vec3 c = mix(u_color.rgb, u_ink.rgb, clamp(0.5 - g, 0.0, 1.0));
        c = mix(vec3(1.0), c, fill);
        gl_FragColor = vec4(c * body, body + shade);
    }
""")

/** Tampilkan komposit ke layar, opsional pratinjau hitam putih (CL-05). */
class ScreenShader : QuadShader(HEADER + """
    uniform sampler2D u_src;
    uniform float u_gray;
    uniform float u_proof;
    uniform float u_alpha;
    void main() {
        vec4 c = texture2D(u_src, v_uv) * u_alpha;
        vec3 rgb = unpremul(c);
        if (u_proof > 0.5) {
            // Perkiraan cetak CMYK: total tinta dibatasi 300%, warna terang jenuh diredam.
            float k = 1.0 - max(max(rgb.r, rgb.g), rgb.b);
            vec3 cmy = (1.0 - rgb - k) / max(1.0 - k, 0.001);
            float total = cmy.r + cmy.g + cmy.b + k;
            if (total > 3.0) cmy *= (3.0 - k) / max(cmy.r + cmy.g + cmy.b, 0.001);
            cmy *= 0.92;
            rgb = (1.0 - cmy) * (1.0 - k) * 0.96 + 0.02;
        }
        if (u_gray > 0.5) rgb = vec3(lum(rgb));
        gl_FragColor = vec4(rgb * c.a, c.a);
    }
""")

/** Warna solid untuk garis bantu dan pegangan. */
class SolidShader : QuadShader(HEADER + """
    uniform vec4 u_color;
    void main() { gl_FragColor = vec4(u_color.rgb * u_color.a, u_color.a); }
""")

/**
 * Bayangan lembut di sekeliling kertas dalam satu gambar. v_uv = jarak dari tengah kertas dalam satuan lebar bayangan,
 * u_half = setengah ukuran kertas dalam satuan yang sama. Tepinya memudar sampai habis, sudutnya membulat.
 */
class PaperShadowShader : QuadShader(HEADER + """
    uniform vec2 u_half;
    uniform float u_near;
    uniform float u_alpha;
    void main() {
        float d = length(max(abs(v_uv) - u_half, 0.0));
        float far = 1.0 - clamp(d, 0.0, 1.0);
        // Garis tipis yang rapat dengan tepi kertas, lalu bayangan yang lebar dan tipis.
        float near = 1.0 - clamp(d / u_near, 0.0, 1.0);
        gl_FragColor = vec4(0.0, 0.0, 0.0, u_alpha * (0.55 * far * far * far + 0.45 * near));
    }
""")

/** Tekstur apa adanya dikali alpha (untuk mesh transform). */
class PlainShader : QuadShader(HEADER + """
    uniform sampler2D u_src;
    uniform float u_alpha;
    void main() { gl_FragColor = texture2D(u_src, v_uv) * u_alpha; }
""")

/** Grid mesh untuk transform, distort perspektif, dan liquify. [src] = l, t, r, b area sumber di dokumen. */
class Mesh(val cols: Int, val rows: Int, val src: FloatArray, val pts: FloatArray) {
    /**
     * Petakan titik dokumen (x, y) di kotak sumber ke posisi setelah transform (bilinear per sel). Titik di luar kotak
     * memakai sel tepi terdekat (ekstrapolasi), dipakai untuk menggeser goresan vektor bersama gambarnya.
     */
    fun map(x: Float, y: Float, out: FloatArray) {
        val u = (x - src[0]) / (src[2] - src[0]).coerceAtLeast(1e-3f) * cols
        val v = (y - src[1]) / (src[3] - src[1]).coerceAtLeast(1e-3f) * rows
        val i = kotlin.math.floor(u).toInt().coerceIn(0, cols - 1)
        val j = kotlin.math.floor(v).toInt().coerceIn(0, rows - 1)
        val fu = u - i; val fv = v - j
        fun px(a: Int, b: Int) = pts[(b * (cols + 1) + a) * 2]
        fun py(a: Int, b: Int) = pts[(b * (cols + 1) + a) * 2 + 1]
        val x0 = px(i, j) + (px(i + 1, j) - px(i, j)) * fu; val y0 = py(i, j) + (py(i + 1, j) - py(i, j)) * fu
        val x1 = px(i, j + 1) + (px(i + 1, j + 1) - px(i, j + 1)) * fu; val y1 = py(i, j + 1) + (py(i + 1, j + 1) - py(i, j + 1)) * fu
        out[0] = x0 + (x1 - x0) * fv; out[1] = y0 + (y1 - y0) * fv
    }

    /** Ubah arah [v] (x, y) seperti transform mengubahnya di tengah kotak sumber. */
    fun turn(v: FloatArray) {
        val x = (src[0] + src[2]) / 2; val y = (src[1] + src[3]) / 2
        val from = FloatArray(2); val to = FloatArray(2)
        map(x, y, from); map(x + v[0], y + v[1], to)
        v[0] = to[0] - from[0]; v[1] = to[1] - from[1]
    }

    /** Skala rata-rata transform (akar rasio luas), untuk ketebalan goresan vektor. Putaran tidak mengubahnya. */
    fun areaScale(): Float {
        val a0 = ((src[2] - src[0]) * (src[3] - src[1])).coerceAtLeast(1e-3f)
        var area = 0f
        for (j in 0 until rows) for (i in 0 until cols) {
            val a = (j * (cols + 1) + i) * 2; val b = a + 2; val d = a + (cols + 1) * 2; val c = d + 2
            // Luas segi empat a-b-c-d dari kedua diagonalnya.
            area += kotlin.math.abs((pts[c] - pts[a]) * (pts[d + 1] - pts[b + 1]) - (pts[d] - pts[b]) * (pts[c + 1] - pts[a + 1])) / 2f
        }
        return kotlin.math.sqrt(area / a0).coerceIn(0.05f, 20f)
    }

    fun bounds(out: FloatArray) {
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        var i = 0
        while (i < pts.size) {
            l = minOf(l, pts[i]); r = maxOf(r, pts[i]); t = minOf(t, pts[i + 1]); b = maxOf(b, pts[i + 1])
            i += 2
        }
        out[0] = l; out[1] = t; out[2] = r; out[3] = b
    }

    /** Data segitiga x, y, u, v (uv konvensi layer). */
    fun triangles(docW: Int, docH: Int): FloatArray {
        val out = FloatArray(cols * rows * 6 * 4)
        var k = 0
        fun put(i: Int, j: Int) {
            val idx = (j * (cols + 1) + i) * 2
            out[k++] = pts[idx]; out[k++] = pts[idx + 1]
            out[k++] = (src[0] + (src[2] - src[0]) * i / cols) / docW
            out[k++] = 1f - (src[1] + (src[3] - src[1]) * j / rows) / docH
        }
        for (j in 0 until rows) for (i in 0 until cols) {
            put(i, j); put(i + 1, j); put(i + 1, j + 1)
            put(i, j); put(i + 1, j + 1); put(i, j + 1)
        }
        return out
    }

    companion object {
        /** Grid dari 4 sudut (kiri-atas, kanan-atas, kanan-bawah, kiri-bawah) dengan homografi. */
        fun fromCorners(src: FloatArray, corners: FloatArray, n: Int): Mesh {
            val h = Homography.squareToQuad(corners)
            val pts = FloatArray((n + 1) * (n + 1) * 2)
            for (j in 0..n) for (i in 0..n) {
                val u = i.toFloat() / n; val v = j.toFloat() / n
                val w = h[6] * u + h[7] * v + 1f
                val idx = (j * (n + 1) + i) * 2
                pts[idx] = (h[0] * u + h[1] * v + h[2]) / w
                pts[idx + 1] = (h[3] * u + h[4] * v + h[5]) / w
            }
            return Mesh(n, n, src, pts)
        }

        fun identity(src: FloatArray, n: Int): Mesh {
            val pts = FloatArray((n + 1) * (n + 1) * 2)
            for (j in 0..n) for (i in 0..n) {
                val idx = (j * (n + 1) + i) * 2
                pts[idx] = src[0] + (src[2] - src[0]) * i / n
                pts[idx + 1] = src[1] + (src[3] - src[1]) * j / n
            }
            return Mesh(n, n, src, pts)
        }
    }
}

object Homography {
    /** Matriks 3x3 (h33 = 1) yang memetakan persegi satuan ke quad [c] (8 float). */
    fun squareToQuad(c: FloatArray): FloatArray {
        val x0 = c[0]; val y0 = c[1]; val x1 = c[2]; val y1 = c[3]
        val x2 = c[4]; val y2 = c[5]; val x3 = c[6]; val y3 = c[7]
        val dx1 = x1 - x2; val dx2 = x3 - x2; val dy1 = y1 - y2; val dy2 = y3 - y2
        val sx = x0 - x1 + x2 - x3; val sy = y0 - y1 + y2 - y3
        val den = dx1 * dy2 - dx2 * dy1
        val g = if (den == 0f) 0f else (sx * dy2 - dx2 * sy) / den
        val h = if (den == 0f) 0f else (dx1 * sy - sx * dy1) / den
        // u: (0,0)->c0, (1,0)->c1, (1,1)->c2, (0,1)->c3
        return floatArrayOf(
            x1 - x0 + g * x1, x3 - x0 + h * x3, x0,
            y1 - y0 + g * y1, y3 - y0 + h * y3, y0,
            g, h, 1f,
        )
    }
}
