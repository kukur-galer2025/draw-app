package com.drawpaint.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.net.Uri
import android.util.Xml
import com.drawpaint.app.engine.BlendMode
import com.drawpaint.app.engine.LayerGroup
import com.drawpaint.app.engine.LayerType
import com.drawpaint.app.engine.shrunkTo
import com.drawpaint.app.tr
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.util.Arrays
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.InflaterInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.math.min
import kotlin.math.roundToInt

/** Satu layer untuk ditulis ke PSD atau ORA. */
class LayerSource(
    val name: String,
    val opacity: Float = 1f,
    val visible: Boolean = true,
    val blend: BlendMode = BlendMode.NORMAL,
    val clip: Boolean = false,
    val group: String? = null,
    /** Piksel RGBA premultiplied seukuran dokumen, baris atas dulu. Diminta sekali, tepat sebelum layernya ditulis. */
    val pixels: () -> ByteArray,
)

/** Dokumen berlapis untuk ekspor, layer bawah -> atas. Hanya satu layer yang ada di memori pada satu waktu. */
class LayeredDoc(
    val width: Int,
    val height: Int,
    val layers: List<LayerSource>,
    val groups: List<LayerGroup>,
    /** Gambar seluruh dokumen, untuk aplikasi yang tidak membaca layer. */
    val merged: Bitmap?,
)

object LayeredExport {
    /**
     * Rakit [LayeredDoc] dari karya tersimpan. Mask dipanggang ke alpha; layer penyesuaian dilewati. [onLayer] dipanggil
     * sebelum tiap layer dibaca: nomornya dari 0, dan jumlahnya.
     */
    fun fromStore(store: ArtworkStore, id: String, merged: Bitmap?, onLayer: (Int, Int) -> Unit = { _, _ -> }): LayeredDoc {
        val meta = store.meta(id)
        val kept = meta.layers.filter { it.type != LayerType.ADJUST }
        val layers = kept.mapIndexed { i, l ->
            LayerSource(l.name, l.opacity, l.visible, l.blend, l.clip, l.group) {
                onLayer(i, kept.size)
                store.layerPixels(id, l.id).also { if (l.hasMask && l.maskEnabled) mask(it, store.layerPixels(id, l.id, mask = true)) }
            }
        }
        return LayeredDoc(meta.width, meta.height, layers, meta.groups, merged)
    }

    private fun mask(px: ByteArray, mask: ByteArray) {
        for (i in px.indices step 4) {
            val a = mask[i + 3].toInt() and 0xFF
            if (a < 255) for (c in i..i + 3) px[c] = ((px[c].toInt() and 0xFF) * a / 255).toByte()
        }
    }
}

object LayeredImport {
    /** Buat sketsa dari berkas PSD atau ORA di [uri], paling besar [limit] piksel per sisi. Hasilnya id dan jumlah layernya. */
    fun sketch(context: Context, store: ArtworkStore, uri: Uri, limit: Int): Pair<String, Int> {
        val name = PdfImport.displayName(context, uri)?.substringBeforeLast('.')?.ifBlank { null } ?: tr("Impor")
        val copy = File.createTempFile("layer", null, context.cacheDir)
        try {
            context.contentResolver.openInputStream(uri)!!.use { from -> copy.outputStream().use { from.copyTo(it) } }
            return sketch(store, copy, name, limit)
        } finally {
            copy.delete()
        }
    }

    internal fun sketch(store: ArtworkStore, file: File, name: String, limit: Int): Pair<String, Int> {
        var intake: ArtworkStore.Intake? = null
        try {
            val open = { w: Int, h: Int ->
                require(w > 0 && h > 0) { tr("Berkasnya rusak") }
                require(w <= limit && h <= limit) { tr("Ukuran %1\$sx%2\$s melebihi batas %3\$s px", w, h, limit) }
                val new = store.Intake(w, h)
                intake = new
                new::add
            }
            val head = file.inputStream().use { it.readNBytesUpTo(4) }
            val groups = if (String(head, Charsets.ISO_8859_1) == Psd.MARK) file.inputStream().use { Psd.read(it, open) } else Ora.read(file, open)
            val new = intake
            require(new != null && new.count > 0) { tr("File tidak berisi layer") }
            return new.finish(name, groups) to new.count
        } catch (e: Throwable) {
            intake?.drop()
            throw e
        }
    }

    private fun InputStream.readNBytesUpTo(n: Int): ByteArray {
        val out = ByteArray(n)
        var at = 0
        while (at < n) { val k = read(out, at, n - at); if (k < 0) break; at += k }
        return out.copyOf(at)
    }
}

/** Kebalikan [premul], tanpa rugi: bolak-balik menghasilkan piksel yang sama. */
private fun unpremul(px: ByteArray) {
    for (i in px.indices step 4) {
        val a = px[i + 3].toInt() and 0xFF
        if (a in 1..254) for (c in i..i + 2) px[c] = min(255, ((px[c].toInt() and 0xFF) * 255 + a / 2) / a).toByte()
    }
}

private fun premul(px: ByteArray) {
    for (i in px.indices step 4) {
        val a = px[i + 3].toInt() and 0xFF
        if (a < 255) for (c in i..i + 2) px[c] = (((px[c].toInt() and 0xFF) * a + 127) / 255).toByte()
    }
}

// ====================================================================== PSD (FL-05)

object Psd {
    const val MARK = "8BPS"
    private const val DIVIDER = "</Layer group>"

    /** Urutan channel di berkas: id-nya, lalu letaknya di RGBA. */
    private val CHANNELS = listOf(-1 to 3, 0 to 0, 1 to 1, 2 to 2)

    /** Satu catatan layer atau batas grup. [section]: 0 = layer, 1 = grup terbuka, 2 = grup tertutup, 3 = akhir grup. */
    private class Rec(
        name: String, val source: LayerSource?, val opacity: Float = 1f, val visible: Boolean = true,
        val clip: Boolean = false, val section: Int = 0,
    ) {
        val extra = extraData(name, section)
        val blend = when (section) { 0 -> source!!.blend.psdKey; 3 -> BlendMode.NORMAL.psdKey; else -> "pass" }

        /** Kiri, atas, kanan, bawah isinya. */
        var bounds = IntArray(4)

        /** Panjang data tiap channel; 2 = kosong. */
        val sizes = IntArray(CHANNELS.size) { 2 }
    }

    /** [scratch] = berkas sementara: panjang data semua layer harus ditulis sebelum datanya. */
    fun write(doc: LayeredDoc, out: OutputStream, scratch: File) {
        val w = doc.width; val h = doc.height
        val o = DataOutputStream(out.buffered(1 shl 16))
        o.writeBytes(MARK); o.writeShort(1); o.write(ByteArray(6))
        o.writeShort(3); o.writeInt(h); o.writeInt(w); o.writeShort(8); o.writeShort(3)
        o.writeInt(0) // color mode data
        o.writeInt(0) // image resources

        val recs = records(doc)
        DataOutputStream(scratch.outputStream().buffered(1 shl 16)).use { body ->
            for (r in recs) {
                val px = r.source?.pixels?.invoke()?.also(::unpremul)
                if (px != null) r.bounds = contentBounds(px, w, h)
                val (l, t, right, bottom) = r.bounds
                if (px == null || right <= l) { repeat(CHANNELS.size) { body.writeShort(0) }; continue }
                CHANNELS.forEachIndexed { i, (_, at) ->
                    r.sizes[i] = rleChannel(body, right - l, bottom - t) { y, row -> for (x in row.indices) row[x] = px[((t + y) * w + l + x) * 4 + at] }
                }
            }
        }
        val info = ByteArrayOutputStream()
        val io = DataOutputStream(info)
        io.writeShort(recs.size)
        for (r in recs) {
            io.writeInt(r.bounds[1]); io.writeInt(r.bounds[0]); io.writeInt(r.bounds[3]); io.writeInt(r.bounds[2])
            io.writeShort(CHANNELS.size)
            CHANNELS.forEachIndexed { i, (id, _) -> io.writeShort(id); io.writeInt(r.sizes[i]) }
            io.writeBytes("8BIM")
            io.writeBytes(r.blend)
            io.writeByte((r.opacity * 255).roundToInt().coerceIn(0, 255))
            io.writeByte(if (r.clip) 1 else 0)
            io.writeByte(if (r.visible) 0 else 0x02)
            io.writeByte(0)
            io.writeInt(r.extra.size)
            io.write(r.extra)
        }
        val size = info.size() + scratch.length()
        val pad = (size % 2).toInt()
        o.writeInt((4 + size + pad + 4).toInt())
        o.writeInt((size + pad).toInt())
        info.writeTo(o)
        scratch.inputStream().use { it.copyTo(o, 1 shl 16) }
        o.write(ByteArray(pad))
        o.writeInt(0) // global layer mask

        writeMerged(doc.merged, w, h, o, scratch)
        o.flush()
    }

    /** Catatan layer bawah -> atas, dengan pembatas grup (lsct). */
    private fun records(doc: LayeredDoc): List<Rec> {
        val recs = ArrayList<Rec>()
        val groups = doc.groups.associateBy { it.id }
        var open: LayerGroup? = null
        fun close() {
            open?.let { recs.add(Rec(it.name, null, it.opacity, it.visible, section = if (it.collapsed) 2 else 1)) }
            open = null
        }
        for (l in doc.layers) {
            val g = groups[l.group]
            if (g?.id != open?.id) {
                close()
                if (g != null) { recs.add(Rec(DIVIDER, null, section = 3)); open = g }
            }
            recs.add(Rec(l.name, l, l.opacity, l.visible, l.clip))
        }
        close()
        return recs
    }

    /** Gambar gabungan (RGB, RLE); putih bila tidak ada. */
    private fun writeMerged(merged: Bitmap?, w: Int, h: Int, o: DataOutputStream, scratch: File) {
        val counts = IntArray(h * 3)
        scratch.outputStream().buffered(1 shl 16).use { body ->
            val row = ByteArray(w) { -1 }
            val argb = IntArray(w)
            for (i in counts.indices) {
                if (merged != null) {
                    merged.getPixels(argb, 0, w, 0, i % h, w, 1)
                    for (x in row.indices) row[x] = (argb[x] shr (16 - 8 * (i / h))).toByte()
                }
                val packed = packBits(row)
                counts[i] = packed.size
                body.write(packed)
            }
        }
        o.writeShort(1)
        for (n in counts) o.writeShort(n)
        scratch.inputStream().use { it.copyTo(o, 1 shl 16) }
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
        return if (r < 0) IntArray(4) else intArrayOf(l, t, r + 1, b + 1)
    }

    /** Data channel: jenis kompresi, panjang tiap baris, lalu baris PackBits. [line] mengisi baris ke-y. Hasilnya panjangnya. */
    private inline fun rleChannel(out: DataOutputStream, w: Int, h: Int, line: (y: Int, row: ByteArray) -> Unit): Int {
        val row = ByteArray(w)
        val rows = Array(h) { y -> line(y, row); packBits(row) }
        out.writeShort(1)
        for (r in rows) out.writeShort(r.size)
        for (r in rows) out.write(r)
        return 2 + h * 2 + rows.sumOf { it.size }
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

    /** Buka satu baris PackBits sepanjang [len] byte ke [out]; sisanya diisi 0. */
    private fun unpackBits(d: DataInputStream, len: Int, out: ByteArray) {
        var read = 0
        var o = 0
        while (read < len && o < out.size) {
            val n = d.readByte().toInt(); read++
            if (n >= 0) {
                val k = min(n + 1, out.size - o)
                d.readFully(out, o, k); o += k; read += n + 1
                if (k < n + 1) d.skipBytes(n + 1 - k)
            } else if (n != -128) {
                val v = d.readByte(); read++
                val k = min(1 - n, out.size - o)
                Arrays.fill(out, o, o + k, v); o += k
            }
        }
        while (read < len) { d.readByte(); read++ }
        Arrays.fill(out, o, out.size, 0)
    }

    private class RecIn(
        val t: Int, val l: Int, val b: Int, val r: Int, val chans: List<Pair<Int, Int>>, val blend: String,
        val opacity: Int, val clip: Boolean, val visible: Boolean, val name: String, val section: Int,
    )

    /**
     * Baca PSD 8-bit RGB. [open] dipanggil sekali dengan ukuran dokumennya dan memberi penerima layer: layernya datang satu per
     * satu dari bawah ke atas. Hasilnya grup layernya. Melempar IllegalArgumentException untuk jenis yang tidak didukung.
     */
    fun read(input: InputStream, open: (width: Int, height: Int) -> (ImportedLayer) -> Unit): List<LayerGroup> {
        val d = DataInputStream(input.buffered(1 shl 16))
        require(d.ascii(4) == MARK) { tr("Bukan berkas PSD") }
        require(d.readShort().toInt() == 1) { tr("PSB, jenis PSD untuk dokumen besar, belum didukung") }
        d.skipBytes(6)
        val channels = d.readShort().toInt()
        val h = d.readInt(); val w = d.readInt()
        val depth = d.readShort().toInt(); val mode = d.readShort().toInt()
        require(depth == 8) { tr("Hanya PSD 8-bit yang didukung. Berkas ini %1\$s-bit.", depth) }
        require(mode == 3) { tr("Hanya PSD berwarna RGB yang didukung") }
        val keep = open(w, h)
        skipFully(d, d.readInt().toLong())
        skipFully(d, d.readInt().toLong())
        val groups = ArrayList<LayerGroup>()
        var kept = 0
        if (d.readInt() != 0 && d.readInt() != 0) {
            val count = d.readShort().toInt()
            val recs = List(if (count < 0) -count else count) { record(d) }
            var group: String? = null
            for (rec in recs) {
                val px = if (rec.section == 0) ByteArray(w * h * 4) else null
                val rw = rec.r - rec.l; val rh = rec.b - rec.t
                var clear = false
                for ((id, len) in rec.chans) {
                    if (len < 2) { skipFully(d, len.toLong()); continue }
                    val how = d.readShort().toInt()
                    val at = CHANNELS.firstOrNull { it.first == id }?.second
                    if (px == null || at == null || rw <= 0 || rh <= 0) { skipFully(d, len - 2L); continue }
                    if (at == 3) clear = true
                    plane(d, how, len - 2, rw, rh) { y, row -> put(px, w, h, rec.l, rec.t + y, row, at) }
                }
                when (rec.section) {
                    3 -> group = UUID.randomUUID().toString()
                    1, 2 -> {
                        groups.add(LayerGroup(group ?: UUID.randomUUID().toString(), rec.name, rec.visible, rec.opacity / 255f, rec.section == 2))
                        group = null
                    }
                    else -> {
                        // Tanpa channel alfa berarti seluruh bidangnya padat.
                        if (!clear && rw > 0) { val row = ByteArray(rw) { -1 }; for (y in rec.t until rec.b) put(px!!, w, h, rec.l, y, row, 3) }
                        premul(px!!)
                        keep(ImportedLayer(rec.name.ifBlank { "Layer" }, px, rec.opacity / 255f, rec.visible, BlendMode.fromPsd(rec.blend), rec.clip, group))
                        kept++
                    }
                }
            }
        }
        // PSD tanpa layer: pakai gambar gabungannya. Dengan layer, gambar itu tidak dibaca.
        if (kept == 0) keep(ImportedLayer(tr("Latar"), flat(d, w, h, channels)))
        return groups
    }

    private fun flat(d: DataInputStream, w: Int, h: Int, channels: Int): ByteArray {
        val px = ByteArray(w * h * 4)
        val row = ByteArray(w)
        val counts = when (d.readShort().toInt()) {
            0 -> null
            1 -> IntArray(h * channels) { d.readUnsignedShort() }
            else -> throw IllegalArgumentException(tr("Berkasnya rusak"))
        }
        for (c in 0 until min(channels, 4)) for (y in 0 until h) {
            if (counts != null) unpackBits(d, counts[c * h + y], row) else d.readFully(row)
            put(px, w, h, 0, y, row, c)
        }
        if (channels < 4) for (i in 3 until px.size step 4) px[i] = -1
        premul(px)
        return px
    }

    private fun record(d: DataInputStream): RecIn {
        val t = d.readInt(); val l = d.readInt(); val b = d.readInt(); val r = d.readInt()
        val chans = List(d.readUnsignedShort()) { d.readShort().toInt() to d.readInt() }
        d.skipBytes(4)
        val blend = d.ascii(4)
        val opacity = d.readUnsignedByte(); val clip = d.readUnsignedByte(); val flags = d.readUnsignedByte(); d.readUnsignedByte()
        val e = DataInputStream(ByteArray(d.readInt()).also { d.readFully(it) }.inputStream())
        skipFully(e, e.readInt().toLong())
        skipFully(e, e.readInt().toLong())
        val nl = e.readUnsignedByte()
        var name = String(ByteArray(nl).also { e.readFully(it) }, Charsets.ISO_8859_1)
        e.skipBytes((4 - (1 + nl) % 4) % 4)
        var section = 0
        try {
            while (true) {
                val mark = e.ascii(4)
                if (mark != "8BIM" && mark != "8B64") break
                val key = e.ascii(4)
                val data = DataInputStream(ByteArray(e.readInt()).also { e.readFully(it) }.inputStream())
                when (key) {
                    "luni" -> name = String(CharArray(data.readInt()) { data.readChar() }).trimEnd('\u0000')
                    "lsct", "lsdk" -> section = data.readInt()
                }
            }
        } catch (_: EOFException) {
        }
        return RecIn(t, l, b, r, chans, blend, opacity, clip != 0, flags and 0x02 == 0, name, section)
    }

    /** Baca satu channel sepanjang [len] byte dan berikan baris demi baris. */
    private inline fun plane(d: DataInputStream, how: Int, len: Int, w: Int, h: Int, line: (y: Int, row: ByteArray) -> Unit) {
        val row = ByteArray(w)
        when (how) {
            0 -> {
                for (y in 0 until h) { d.readFully(row); line(y, row) }
                skipFully(d, len - w.toLong() * h)
            }
            1 -> {
                val counts = IntArray(h) { d.readUnsignedShort() }
                for (y in 0 until h) { unpackBits(d, counts[y], row); line(y, row) }
                skipFully(d, len - h * 2L - counts.sum())
            }
            2, 3 -> {
                val z = DataInputStream(InflaterInputStream(ByteArray(len).also { d.readFully(it) }.inputStream()))
                for (y in 0 until h) {
                    z.readFully(row)
                    // Jenis 3 menyimpan selisih dengan piksel di kirinya.
                    if (how == 3) for (x in 1 until w) row[x] = (row[x] + row[x - 1]).toByte()
                    line(y, row)
                }
            }
            else -> throw IllegalArgumentException(tr("Berkasnya rusak"))
        }
    }

    /** Taruh [row] di channel [at], mulai dari ([l], [y]); bagian di luar dokumen dibuang. */
    private fun put(px: ByteArray, w: Int, h: Int, l: Int, y: Int, row: ByteArray, at: Int) {
        if (y !in 0 until h) return
        for (x in maxOf(0, -l) until min(row.size, w - l)) px[(y * w + l + x) * 4 + at] = row[x]
    }

    private fun DataInputStream.ascii(n: Int) = String(ByteArray(n).also { readFully(it) }, Charsets.US_ASCII)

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
            val bmp = Bitmap.createBitmap(doc.width, doc.height, Bitmap.Config.ARGB_8888)
            bmp.copyPixelsFromBuffer(ByteBuffer.wrap(l.pixels()))
            bmp.compress(Bitmap.CompressFormat.PNG, 100, zip)
            bmp.recycle()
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
            val thumb = m.shrunkTo(256)
            zip.putNextEntry(ZipEntry("Thumbnails/thumbnail.png")); thumb.compress(Bitmap.CompressFormat.PNG, 100, zip); zip.closeEntry()
            if (thumb !== m) thumb.recycle()
        }
        zip.finish()
        zip.flush()
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;")

    /** Baca [file]; [open] seperti di [Psd.read]. Hasilnya grup layernya. */
    fun read(file: File, open: (width: Int, height: Int) -> (ImportedLayer) -> Unit): List<LayerGroup> {
        val zip = runCatching { ZipFile(file) }.getOrNull() ?: throw IllegalArgumentException(tr("Bukan berkas PSD atau ORA"))
        return zip.use { read(it, open) }
    }

    private fun read(zip: ZipFile, open: (width: Int, height: Int) -> (ImportedLayer) -> Unit): List<LayerGroup> {
        val stack = zip.getEntry("stack.xml") ?: throw IllegalArgumentException(tr("Bukan berkas PSD atau ORA"))
        val p = Xml.newPullParser()
        p.setInput(zip.getInputStream(stack), "UTF-8")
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
        val keep = open(w, h)
        val rev = ops.entries.associate { it.value to it.key }
        for (l in found.asReversed()) {
            val bmp = zip.getEntry(l.src)?.let { e -> zip.getInputStream(e).use { BitmapFactory.decodeStream(it) } } ?: continue
            val full = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            Canvas(full).drawBitmap(bmp, l.x.toFloat(), l.y.toFloat(), null)
            bmp.recycle()
            val px = ByteArray(full.byteCount)
            full.copyPixelsToBuffer(ByteBuffer.wrap(px))
            full.recycle()
            keep(ImportedLayer(l.name, px, l.opacity, l.visible, rev[l.op] ?: BlendMode.NORMAL, l.clip, l.group))
        }
        return groups
    }
}
