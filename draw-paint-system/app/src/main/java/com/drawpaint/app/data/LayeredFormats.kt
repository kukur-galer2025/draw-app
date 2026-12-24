package com.drawpaint.app.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.util.Xml
import com.drawpaint.app.engine.BlendMode
import com.drawpaint.app.engine.LayerGroup
import com.drawpaint.app.engine.LayerType
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Dokumen berlapis untuk ekspor/impor. Layer bawah -> atas, piksel RGBA premultiplied baris atas dulu. */
class LayeredDoc(
    val name: String,
    val width: Int,
    val height: Int,
    val layers: List<ImportedLayer>,
    val groups: List<LayerGroup>,
    /** Komposit akhir (opsional saat impor). */
    val merged: Bitmap?,
)

object LayeredExport {
    /** Rakit [LayeredDoc] dari karya tersimpan. Mask dipanggang ke alpha; adjustment layer dilewati. */
    fun fromStore(store: ArtworkStore, id: String, merged: Bitmap?): Pair<LayeredDoc, Int> {
        val meta = store.meta(id)
        var skipped = 0
        val layers = ArrayList<ImportedLayer>()
        for (l in meta.layers) {
            if (l.type == LayerType.ADJUST) { skipped++; continue }
            val px = store.layerPixels(id, l.id)
            if (l.hasMask && l.maskEnabled) {
                val m = store.layerPixels(id, l.id, mask = true)
                for (i in 0 until meta.width * meta.height) {
                    val ma = m[i * 4 + 3].toInt() and 0xFF
                    if (ma == 255) continue
                    for (c in 0 until 4) px[i * 4 + c] = ((px[i * 4 + c].toInt() and 0xFF) * ma / 255).toByte()
                }
            }
            layers.add(ImportedLayer(l.name, px, l.opacity, l.visible, l.blend, l.clip, l.group))
        }
        return LayeredDoc(meta.name, meta.width, meta.height, layers, meta.groups, merged) to skipped
    }
}

private fun unpremul(px: ByteArray): ByteArray {
    val out = px.copyOf()
    var i = 0
    while (i < out.size) {
        val a = out[i + 3].toInt() and 0xFF
        if (a in 1..254) for (c in 0 until 3) out[i + c] = min(255, (out[i + c].toInt() and 0xFF) * 255 / a).toByte()
        i += 4
    }
    return out
}

private fun premul(px: ByteArray) {
    var i = 0
    while (i < px.size) {
        val a = px[i + 3].toInt() and 0xFF
        if (a < 255) for (c in 0 until 3) px[i + c] = ((px[i + c].toInt() and 0xFF) * a / 255).toByte()
        i += 4
    }
}

private fun bitmapToPremulRgba(bmp: Bitmap): ByteArray {
    val b = if (bmp.config == Bitmap.Config.ARGB_8888) bmp else bmp.copy(Bitmap.Config.ARGB_8888, false)
    val buf = ByteBuffer.allocate(b.byteCount)
    b.copyPixelsToBuffer(buf)
    return buf.array()
}

private fun rgbaToBitmap(px: ByteArray, w: Int, h: Int): Bitmap =
    Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { it.copyPixelsFromBuffer(ByteBuffer.wrap(px)) }

// ====================================================================== PSD (FL-05)

object Psd {
    private const val DIVIDER = "</Layer group>"

    fun write(doc: LayeredDoc, out: OutputStream) {
        val w = doc.width; val h = doc.height
        val o = DataOutputStream(out.buffered(1 shl 16))
        o.writeBytes("8BPS"); o.writeShort(1); o.write(ByteArray(6))
        o.writeShort(3); o.writeInt(h); o.writeInt(w); o.writeShort(8); o.writeShort(3)
        o.writeInt(0) // color mode data
        o.writeInt(0) // image resources

        // Susun record: bawah -> atas, dengan pembatas grup (lsct).
        class Rec(val name: String, val px: ByteArray?, val opacity: Float, val visible: Boolean, val blend: BlendMode,
                  val clip: Boolean, val section: Int)
        val recs = ArrayList<Rec>()
        val groupsById = doc.groups.associateBy { it.id }
        var openGroup: String? = null
        fun close() {
            val g = groupsById[openGroup]
            if (openGroup != null) recs.add(Rec(g?.name ?: "Grup", null, g?.opacity ?: 1f, g?.visible ?: true, BlendMode.NORMAL, false,
                if (g?.collapsed == true) 2 else 1))
            openGroup = null
        }
        for (l in doc.layers) {
            val g = l.group?.takeIf { groupsById.containsKey(it) }
            if (g != openGroup) {
                close()
                if (g != null) { recs.add(Rec(DIVIDER, null, 1f, true, BlendMode.NORMAL, false, 3)); openGroup = g }
            }
            recs.add(Rec(l.name, unpremul(l.rgba), l.opacity, l.visible, l.blend, l.clip, 0))
        }
        close()

        // Data channel per record (dihitung dulu untuk panjang section).
        class Chan(val id: Int, val data: ByteArray)
        class Built(val rec: Rec, val bounds: IntArray, val chans: List<Chan>, val extra: ByteArray)
        val built = recs.map { r ->
            val b = r.px?.let { contentBounds(it, w, h) } ?: intArrayOf(0, 0, 0, 0)
            val chans = if (r.px == null || b[2] <= b[0]) listOf(-1, 0, 1, 2).map { Chan(it, byteArrayOf(0, 0)) }
            else listOf(-1, 0, 1, 2).map { id -> Chan(id, rleChannel(r.px, w, b, if (id == -1) 3 else id)) }
            Built(r, b, chans, extraData(r.name, r.section))
        }
        val info = ByteArrayOutputStream()
        val io = DataOutputStream(info)
        io.writeShort(built.size)
        for (b in built) {
            io.writeInt(b.bounds[1]); io.writeInt(b.bounds[0]); io.writeInt(b.bounds[3]); io.writeInt(b.bounds[2])
            io.writeShort(b.chans.size)
            for (c in b.chans) { io.writeShort(c.id); io.writeInt(c.data.size) }
            io.writeBytes("8BIM")
            io.writeBytes(if (b.rec.section != 0) "pass".takeIf { b.rec.section != 3 } ?: "norm" else b.rec.blend.psdKey)
            io.writeByte((b.rec.opacity * 255).roundToInt().coerceIn(0, 255))
            io.writeByte(if (b.rec.clip) 1 else 0)
            io.writeByte(if (b.rec.visible) 0 else 0x02)
            io.writeByte(0)
            io.writeInt(b.extra.size)
            io.write(b.extra)
        }
        for (b in built) for (c in b.chans) io.write(c.data)
        if (info.size() % 2 != 0) io.writeByte(0)
        val infoBytes = info.toByteArray()
        o.writeInt(4 + infoBytes.size + 4)
        o.writeInt(infoBytes.size)
        o.write(infoBytes)
        o.writeInt(0) // global layer mask

        // Gambar gabungan (RGB, RLE).
        val merged = doc.merged?.let { unpremul(bitmapToPremulRgba(it)) }
        o.writeShort(1)
        val rows = ArrayList<ByteArray>(h * 3)
        for (c in 0 until 3) for (y in 0 until h) {
            val row = ByteArray(w)
            if (merged != null) for (x in 0 until w) row[x] = merged[(y * w + x) * 4 + c] else java.util.Arrays.fill(row, (-1).toByte())
            rows.add(packBits(row))
        }
        for (r in rows) o.writeShort(r.size)
        for (r in rows) o.write(r)
        o.flush()
    }

    private fun extraData(name: String, section: Int): ByteArray {
        val bos = ByteArrayOutputStream()
        val d = DataOutputStream(bos)
        d.writeInt(0) // mask
        d.writeInt(0) // blending ranges
        val ascii = name.map { if (it.code in 32..126) it else '_' }.joinToString("").take(255).toByteArray(Charsets.US_ASCII)
        d.writeByte(ascii.size); d.write(ascii)
        var len = 1 + ascii.size
        while (len % 4 != 0) { d.writeByte(0); len++ }
        // Nama Unicode.
        val uni = ByteArrayOutputStream()
        DataOutputStream(uni).apply { writeInt(name.length); name.forEach { writeShort(it.code) } }
        var ub = uni.toByteArray()
        if (ub.size % 4 != 0) ub = ub.copyOf(ub.size + (4 - ub.size % 4))
        d.writeBytes("8BIM"); d.writeBytes("luni"); d.writeInt(ub.size); d.write(ub)
        if (section != 0) {
            d.writeBytes("8BIM"); d.writeBytes("lsct"); d.writeInt(4); d.writeInt(section)
        }
        return bos.toByteArray()
    }

    private fun contentBounds(px: ByteArray, w: Int, h: Int): IntArray {
        var l = w; var t = h; var r = -1; var b = -1
        for (y in 0 until h) for (x in 0 until w) if (px[(y * w + x) * 4 + 3].toInt() != 0) {
            if (x < l) l = x
            if (x > r) r = x
            if (y < t) t = y
            b = y
        }
        return if (r < 0) intArrayOf(0, 0, 0, 0) else intArrayOf(l, t, r + 1, b + 1)
    }

    /** Data channel: compression(2) + byte count per baris + baris PackBits. */
    private fun rleChannel(px: ByteArray, w: Int, b: IntArray, c: Int): ByteArray {
        val bw = b[2] - b[0]; val bh = b[3] - b[1]
        val rows = ArrayList<ByteArray>(bh)
        val row = ByteArray(bw)
        for (y in b[1] until b[3]) {
            for (x in 0 until bw) row[x] = px[(y * w + b[0] + x) * 4 + c]
            rows.add(packBits(row))
        }
        val bos = ByteArrayOutputStream()
        val d = DataOutputStream(bos)
        d.writeShort(1)
        for (r in rows) d.writeShort(r.size)
        for (r in rows) d.write(r)
        return bos.toByteArray()
    }

    fun packBits(src: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(src.size / 2 + 8)
        var i = 0
        val n = src.size
        while (i < n) {
            var run = 1
            while (i + run < n && run < 128 && src[i + run] == src[i]) run++
            if (run >= 2) {
                out.write(1 - run); out.write(src[i].toInt())
                i += run
            } else {
                var lit = 1
                while (i + lit < n && lit < 128 && !(i + lit + 1 < n && src[i + lit] == src[i + lit + 1])) lit++
                out.write(lit - 1)
                out.write(src, i, lit)
                i += lit
            }
        }
        return out.toByteArray()
    }

    private fun unpackBits(d: DataInputStream, len: Int, out: ByteArray, off: Int, count: Int) {
        var read = 0
        var o = off
        val end = off + count
        while (read < len && o < end) {
            val n = d.readByte().toInt(); read++
            if (n >= 0) {
                val k = min(n + 1, end - o)
                d.readFully(out, o, k); o += k; read += n + 1
                if (k < n + 1) d.skipBytes(n + 1 - k)
            } else if (n != -128) {
                val v = d.readByte(); read++
                val k = min(1 - n, end - o)
                java.util.Arrays.fill(out, o, o + k, v); o += k
            }
        }
        while (read < len) { d.readByte(); read++ }
    }

    /** Baca PSD 8-bit RGB. Melempar IllegalArgumentException untuk format yang tidak didukung. */
    fun read(input: InputStream, name: String): LayeredDoc {
        val d = DataInputStream(BufferedInputStream(input, 1 shl 16))
        val sig = ByteArray(4).also { d.readFully(it) }
        require(String(sig, Charsets.US_ASCII) == "8BPS") { "Bukan file PSD" }
        require(d.readShort().toInt() == 1) { "PSB (dokumen besar) belum didukung" }
        d.skipBytes(6)
        val channels = d.readShort().toInt()
        val h = d.readInt(); val w = d.readInt()
        val depth = d.readShort().toInt(); val mode = d.readShort().toInt()
        require(depth == 8) { "Hanya PSD 8-bit yang didukung (file ini $depth-bit)" }
        require(mode == 3) { "Hanya PSD mode RGB yang didukung" }
        require(w <= 8192 && h <= 8192) { "Ukuran PSD terlalu besar" }
        skipFully(d, d.readInt().toLong())
        skipFully(d, d.readInt().toLong())
        val lmLen = d.readInt().toLong() and 0xFFFFFFFFL
        val layers = ArrayList<ImportedLayer>()
        val groups = ArrayList<LayerGroup>()
        if (lmLen > 0) {
            val infoLen = d.readInt().toLong() and 0xFFFFFFFFL
            if (infoLen > 0) {
                var count = d.readShort().toInt()
                if (count < 0) count = -count
                class RecIn(val t: Int, val l: Int, val b: Int, val r: Int, val chans: List<Pair<Int, Int>>, val blend: String,
                            val opacity: Int, val clip: Boolean, val visible: Boolean, val name: String, val section: Int)
                val recs = ArrayList<RecIn>()
                repeat(count) {
                    val t = d.readInt(); val l = d.readInt(); val b = d.readInt(); val r = d.readInt()
                    val nc = d.readShort().toInt()
                    val chans = (0 until nc).map { d.readShort().toInt() to d.readInt() }
                    d.skipBytes(4)
                    val key = String(ByteArray(4).also { d.readFully(it) }, Charsets.US_ASCII)
                    val op = d.readUnsignedByte(); val clip = d.readUnsignedByte(); val flags = d.readUnsignedByte(); d.readUnsignedByte()
                    val extraLen = d.readInt()
                    val extra = ByteArray(extraLen).also { d.readFully(it) }
                    val ed = DataInputStream(extra.inputStream())
                    skipFully(ed, ed.readInt().toLong())
                    skipFully(ed, ed.readInt().toLong())
                    val nl = ed.readUnsignedByte()
                    var lname = String(ByteArray(nl).also { ed.readFully(it) }, Charsets.ISO_8859_1)
                    var padded = 1 + nl
                    while (padded % 4 != 0) { ed.readByte(); padded++ }
                    var section = 0
                    try {
                        while (true) {
                            val s = String(ByteArray(4).also { ed.readFully(it) }, Charsets.US_ASCII)
                            if (s != "8BIM" && s != "8B64") break
                            val k = String(ByteArray(4).also { ed.readFully(it) }, Charsets.US_ASCII)
                            val len = ed.readInt()
                            val data = ByteArray(len).also { ed.readFully(it) }
                            val dd = DataInputStream(data.inputStream())
                            when (k) {
                                "luni" -> { val n = dd.readInt(); lname = String(CharArray(n) { dd.readChar() }).trimEnd('\u0000') }
                                "lsct", "lsdk" -> section = dd.readInt()
                            }
                        }
                    } catch (_: EOFException) {
                    }
                    recs.add(RecIn(t, l, b, r, chans, key, op, clip != 0, flags and 0x02 == 0, lname, section))
                }
                // Data channel.
                var openGroup: String? = null
                for (rec in recs) {
                    val rw = rec.r - rec.l; val rh = rec.b - rec.t
                    val planes = HashMap<Int, ByteArray>()
                    for ((cid, len) in rec.chans) {
                        if (len < 2) { skipFully(d, len.toLong()); continue }
                        val comp = d.readShort().toInt()
                        val body = len - 2
                        if (rw <= 0 || rh <= 0) { skipFully(d, body.toLong()); continue }
                        val plane = ByteArray(rw * rh)
                        when (comp) {
                            0 -> { val k = min(body, plane.size); d.readFully(plane, 0, k); skipFully(d, (body - k).toLong()) }
                            1 -> {
                                val counts = IntArray(rh) { d.readUnsignedShort() }
                                for (y in 0 until rh) unpackBits(d, counts[y], plane, y * rw, rw)
                                skipFully(d, (body - rh * 2 - counts.sum()).toLong().coerceAtLeast(0))
                            }
                            else -> skipFully(d, body.toLong())
                        }
                        planes[cid] = plane
                    }
                    when (rec.section) {
                        3 -> { openGroup = UUID.randomUUID().toString(); continue }
                        1, 2 -> {
                            val gid = openGroup ?: UUID.randomUUID().toString()
                            groups.add(LayerGroup(gid, rec.name, rec.visible, rec.opacity / 255f, rec.section == 2))
                            openGroup = null
                            continue
                        }
                    }
                    val px = ByteArray(w * h * 4)
                    if (rw > 0 && rh > 0) {
                        for (y in 0 until rh) {
                            val dy = rec.t + y
                            if (dy !in 0 until h) continue
                            for (x in 0 until rw) {
                                val dx = rec.l + x
                                if (dx !in 0 until w) continue
                                val o = (dy * w + dx) * 4
                                val si = y * rw + x
                                px[o] = planes[0]?.get(si) ?: 0
                                px[o + 1] = planes[1]?.get(si) ?: 0
                                px[o + 2] = planes[2]?.get(si) ?: 0
                                px[o + 3] = planes[-1]?.get(si) ?: -1
                            }
                        }
                        premul(px)
                    }
                    layers.add(ImportedLayer(rec.name.ifBlank { "Layer" }, px, rec.opacity / 255f, rec.visible,
                        BlendMode.fromPsd(rec.blend), rec.clip, openGroup))
                }
            }
        }
        if (layers.isEmpty()) {
            // PSD tanpa layer: pakai gambar gabungan.
            val comp = d.readShort().toInt()
            val planes = Array(channels) { ByteArray(w * h) }
            if (comp == 1) {
                val counts = IntArray(h * channels) { d.readUnsignedShort() }
                for (c in 0 until channels) for (y in 0 until h) unpackBits(d, counts[c * h + y], planes[c], y * w, w)
            } else for (c in 0 until channels) d.readFully(planes[c])
            val px = ByteArray(w * h * 4)
            for (i in 0 until w * h) {
                px[i * 4] = planes[0][i]; px[i * 4 + 1] = planes.getOrNull(1)?.get(i) ?: 0
                px[i * 4 + 2] = planes.getOrNull(2)?.get(i) ?: 0
                px[i * 4 + 3] = if (channels >= 4) planes[3][i] else -1
            }
            premul(px)
            layers.add(ImportedLayer("Latar", px))
        }
        return LayeredDoc(name, w, h, layers, groups, null)
    }

    private fun skipFully(d: DataInputStream, n: Long) {
        var left = n
        while (left > 0) {
            val s = d.skip(left)
            if (s <= 0) { d.readByte(); left-- } else left -= s
        }
    }
}

// ====================================================================== OpenRaster (FL-04)

object Ora {
    private val ops = mapOf(
        BlendMode.NORMAL to "svg:src-over", BlendMode.MULTIPLY to "svg:multiply", BlendMode.SCREEN to "svg:screen",
        BlendMode.OVERLAY to "svg:overlay", BlendMode.DARKEN to "svg:darken", BlendMode.LIGHTEN to "svg:lighten",
        BlendMode.COLOR_DODGE to "svg:color-dodge", BlendMode.COLOR_BURN to "svg:color-burn",
        BlendMode.HARD_LIGHT to "svg:hard-light", BlendMode.SOFT_LIGHT to "svg:soft-light",
        BlendMode.DIFFERENCE to "svg:difference", BlendMode.COLOR to "svg:color", BlendMode.LUMINOSITY to "svg:luminosity",
        BlendMode.HUE to "svg:hue", BlendMode.SATURATION to "svg:saturation", BlendMode.ADD to "svg:plus",
        BlendMode.EXCLUSION to "svg:exclusion", BlendMode.SUBTRACT to "krita:subtract",
    )

    fun write(doc: LayeredDoc, out: OutputStream) {
        val zip = ZipOutputStream(out.buffered(1 shl 16))
        // mimetype harus pertama dan tidak dikompres.
        val mime = "image/openraster".toByteArray()
        val e = ZipEntry("mimetype").apply {
            method = ZipEntry.STORED; size = mime.size.toLong(); compressedSize = mime.size.toLong()
            crc = CRC32().apply { update(mime) }.value
        }
        zip.putNextEntry(e); zip.write(mime); zip.closeEntry()

        val xml = StringBuilder()
        xml.append("<?xml version='1.0' encoding='UTF-8'?>\n")
        xml.append("<image version=\"0.0.3\" w=\"${doc.width}\" h=\"${doc.height}\">\n<stack>\n")
        val groupsById = doc.groups.associateBy { it.id }
        // stack.xml: atas dulu.
        val top = doc.layers.withIndex().reversed()
        var openGroup: String? = null
        for ((i, l) in top) {
            val g = l.group?.takeIf { groupsById.containsKey(it) }
            if (g != openGroup) {
                if (openGroup != null) xml.append("</stack>\n")
                if (g != null) {
                    val gr = groupsById[g]!!
                    xml.append("<stack name=\"${esc(gr.name)}\" opacity=\"${gr.opacity}\" visibility=\"${if (gr.visible) "visible" else "hidden"}\" isolation=\"auto\">\n")
                }
                openGroup = g
            }
            val src = "data/layer$i.png"
            zip.putNextEntry(ZipEntry(src))
            rgbaToBitmap(l.rgba, doc.width, doc.height).also { it.compress(Bitmap.CompressFormat.PNG, 100, zip); it.recycle() }
            zip.closeEntry()
            xml.append("<layer name=\"${esc(l.name)}\" src=\"$src\" x=\"0\" y=\"0\" opacity=\"${l.opacity}\" ")
            xml.append("visibility=\"${if (l.visible) "visible" else "hidden"}\" composite-op=\"${ops[l.blend] ?: "svg:src-over"}\"")
            if (l.clip) xml.append(" krita:clipping=\"true\"")
            xml.append("/>\n")
        }
        if (openGroup != null) xml.append("</stack>\n")
        xml.append("</stack>\n</image>\n")
        zip.putNextEntry(ZipEntry("stack.xml")); zip.write(xml.toString().toByteArray()); zip.closeEntry()

        doc.merged?.let { m ->
            zip.putNextEntry(ZipEntry("mergedimage.png")); m.compress(Bitmap.CompressFormat.PNG, 100, zip); zip.closeEntry()
            val s = 256f / max(m.width, m.height)
            val thumb = Bitmap.createScaledBitmap(m, max(1, (m.width * s).roundToInt()), max(1, (m.height * s).roundToInt()), true)
            zip.putNextEntry(ZipEntry("Thumbnails/thumbnail.png")); thumb.compress(Bitmap.CompressFormat.PNG, 100, zip); zip.closeEntry()
            thumb.recycle()
        }
        zip.finish()
        zip.flush()
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;")

    fun read(input: InputStream, name: String): LayeredDoc {
        val files = HashMap<String, ByteArray>()
        ZipInputStream(input.buffered(1 shl 16)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (!e.isDirectory && (e.name == "stack.xml" || e.name.endsWith(".png"))) files[e.name] = z.readBytes()
            }
        }
        val stack = files["stack.xml"] ?: throw IllegalArgumentException("Bukan file ORA")
        val p = Xml.newPullParser()
        p.setInput(stack.inputStream(), "UTF-8")
        var w = 0; var h = 0
        class L(val name: String, val src: String, val x: Int, val y: Int, val opacity: Float, val visible: Boolean, val op: String, val group: String?, val clip: Boolean)
        val found = ArrayList<L>()
        val groups = ArrayList<LayerGroup>()
        val groupStack = ArrayList<String?>()
        var depth = 0
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            when (p.eventType) {
                XmlPullParser.START_TAG -> when (p.name) {
                    "image" -> { w = p.getAttributeValue(null, "w")?.toIntOrNull() ?: 0; h = p.getAttributeValue(null, "h")?.toIntOrNull() ?: 0 }
                    "stack" -> {
                        depth++
                        if (depth == 1) groupStack.add(null) else {
                            val gid = UUID.randomUUID().toString()
                            groups.add(LayerGroup(gid, p.getAttributeValue(null, "name") ?: "Grup",
                                p.getAttributeValue(null, "visibility") != "hidden",
                                p.getAttributeValue(null, "opacity")?.toFloatOrNull() ?: 1f))
                            groupStack.add(gid)
                        }
                    }
                    "layer" -> found.add(L(
                        p.getAttributeValue(null, "name") ?: "Layer",
                        p.getAttributeValue(null, "src") ?: "",
                        p.getAttributeValue(null, "x")?.toIntOrNull() ?: 0,
                        p.getAttributeValue(null, "y")?.toIntOrNull() ?: 0,
                        p.getAttributeValue(null, "opacity")?.toFloatOrNull() ?: 1f,
                        p.getAttributeValue(null, "visibility") != "hidden",
                        p.getAttributeValue(null, "composite-op") ?: "svg:src-over",
                        groupStack.lastOrNull(),
                        (0 until p.attributeCount).any { p.getAttributeName(it).endsWith("clipping") && p.getAttributeValue(it) == "true" },
                    ))
                }
                XmlPullParser.END_TAG -> if (p.name == "stack") { depth--; groupStack.removeLastOrNull() }
            }
        }
        require(w in 1..8192 && h in 1..8192) { "Ukuran ORA tidak valid" }
        val rev = ops.entries.associate { it.value to it.key }
        val layers = found.asReversed().mapNotNull { l ->
            val bytes = files[l.src] ?: return@mapNotNull null
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@mapNotNull null
            val full = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            Canvas(full).drawBitmap(bmp, l.x.toFloat(), l.y.toFloat(), null)
            bmp.recycle()
            val px = bitmapToPremulRgba(full)
            full.recycle()
            ImportedLayer(l.name, px, l.opacity, l.visible, rev[l.op] ?: BlendMode.NORMAL, l.clip, l.group)
        }
        return LayeredDoc(name, w, h, layers, groups, null)
    }
}
