package com.drawpaint.app.data

import com.drawpaint.app.engine.BrushSettings
import com.drawpaint.app.engine.InkId
import com.drawpaint.app.engine.PageObject
import com.drawpaint.app.engine.Stroke
import com.drawpaint.app.engine.VectorStroke
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream
import kotlin.math.abs

/** Isi berkas vector.bin: daftar goresan dan benda satu layer, dari bawah ke atas. */
object VectorFile {
    private const val MAGIC = 0x44505643 // "DPVC"
    private const val MAX_STROKES = 1_000_000
    /** Titik yang dikirim satu per satu dibulatkan 0,1 px. */
    private const val ROUNDED = 0.11f

    fun write(out: OutputStream, strokes: List<VectorStroke>) = DataOutputStream(DeflaterOutputStream(out).buffered()).use { o ->
        o.writeInt(MAGIC)
        o.writeInt(strokes.size)
        for (s in strokes) entry(o, s)
    }

    private fun entry(o: DataOutputStream, s: VectorStroke) {
        o.writeUTF(ObjectCodec.line(s))
        o.writeLong(s.seed)
        o.writeBoolean(s.erase)
        o.writeInt(s.points.size)
        for (v in s.points) o.writeFloat(v)
    }

    fun read(input: InputStream): List<VectorStroke> = DataInputStream(InflaterInputStream(input).buffered()).use { inp ->
        require(inp.readInt() == MAGIC) { "Bukan berkas goresan" }
        val n = inp.readInt()
        require(n in 0..MAX_STROKES) { "Berkas goresan rusak" }
        val heads = HashMap<String, Head>()
        List(n) { stroke(inp, heads) }
    }

    /** Kuas, atau isi bendanya. Halaman penuh tulisan biasanya hanya memakai satu dua kuas. */
    private class Head(text: String) {
        private val json = JSONObject(text)
        val brush: BrushSettings = ObjectCodec.brush(json)
        val obj: PageObject? = ObjectCodec.obj(json)
    }

    private fun stroke(inp: DataInputStream, heads: MutableMap<String, Head>): VectorStroke {
        val head = inp.readUTF().let { heads.getOrPut(it) { Head(it) } }
        val seed = inp.readLong()
        val erase = inp.readBoolean()
        val points = FloatArray(inp.readInt()) { inp.readFloat() }
        return VectorStroke(head.brush, points, seed, erase, head.obj?.takeIf { points.size == 4 * Stroke.POINT_STRIDE })
    }

    /**
     * Satu goresan atau benda sebagai byte apa adanya, dibaca hanya bila perlu. Isian dari versi aplikasi yang lebih baru
     * jadi tidak hilang saat isi halamannya digabung.
     */
    class Item internal constructor(internal val bytes: ByteArray, val id: InkId) {
        val stroke: VectorStroke by lazy(LazyThreadSafetyMode.NONE) { stroke(DataInputStream(bytes.inputStream()), HashMap()) }
    }

    fun item(s: VectorStroke): Item = Item(ByteArrayOutputStream().also { entry(DataOutputStream(it), s) }.toByteArray(), s.inkId)

    /** Isi berkas [file]; null = tidak ada atau rusak. */
    fun items(file: ByteArray?): List<Item>? {
        val raw = file?.let { runCatching { InflaterInputStream(it.inputStream()).use { s -> s.readBytes() } }.getOrNull() } ?: return null
        val b = ByteBuffer.wrap(raw)
        return runCatching {
            if (b.int != MAGIC) return null
            val n = b.int
            if (n !in 0..MAX_STROKES) return null
            List(n) {
                val start = b.position()
                val head = b.short.toInt() and 0xFFFF
                val thing = String(raw, start + 2, head).contains("\"id\":\"${ObjectCodec.holder.id}\"")
                b.position(start + 2 + head)
                val seed = b.long
                b.get() // penghapus
                val floats = b.int
                val at = b.position()
                b.position(at + floats * 4)
                val id = when {
                    thing -> InkId.thing(seed)
                    floats < Stroke.POINT_STRIDE -> InkId(seed, 0, 0, 0, 0, 0)
                    else -> (floats / Stroke.POINT_STRIDE).let { n ->
                        val end = at + (n - 1) * Stroke.POINT_STRIDE * 4
                        InkId.ink(seed, n, b.getFloat(at), b.getFloat(at + 4), b.getFloat(end), b.getFloat(end + 4))
                    }
                }
                Item(raw.copyOfRange(start, b.position()), id)
            }
        }.getOrNull()
    }

    fun file(items: List<Item>): ByteArray {
        val out = ByteArrayOutputStream()
        DataOutputStream(DeflaterOutputStream(out, Deflater(Deflater.BEST_SPEED)).buffered()).use { o ->
            o.writeInt(MAGIC)
            o.writeInt(items.size)
            for (i in items) o.write(i.bytes)
        }
        return out.toByteArray()
    }

    fun same(a: Item, b: Item) = a.bytes.contentEquals(b.bytes) || same(a.stroke, b.stroke)

    /** Isinya sama, selain pembulatan saat dikirim dan nama kuas yang mengikuti bahasa perangkat pembuatnya. */
    fun same(a: VectorStroke, b: VectorStroke): Boolean {
        if (a === b) return true
        if (a.erase != b.erase || a.points.size != b.points.size || (a.obj == null) != (b.obj == null)) return false
        if (a.obj != null) return a.points.contentEquals(b.points) && (a.obj == b.obj || ObjectCodec.line(a) == ObjectCodec.line(b))
        if (a.brush != b.brush && a.brush != b.brush.copy(name = a.brush.name)) return false
        for (i in a.points.indices step Stroke.POINT_STRIDE) {
            if (abs(a.points[i] - b.points[i]) > ROUNDED || abs(a.points[i + 1] - b.points[i + 1]) > ROUNDED) return false
        }
        return true
    }
}
