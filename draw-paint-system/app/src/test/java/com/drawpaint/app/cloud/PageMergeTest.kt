package com.drawpaint.app.cloud

import com.drawpaint.app.data.cloud.PageMerge
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream

class PageMergeTest {
    private val n = 4 // piksel per tile di tes ini

    private fun px(vararg colors: Int): ByteArray {
        val out = ByteArray(n * 4)
        colors.forEachIndexed { i, c -> if (c != 0) { out[i * 4] = c.toByte(); out[i * 4 + 3] = 0xFF.toByte() } }
        return out
    }

    private fun deflate(b: ByteArray) = ByteArrayOutputStream().also { bos -> DeflaterOutputStream(bos).use { it.write(b) } }.toByteArray()
    private fun inflate(b: ByteArray?) = b?.let { InflaterInputStream(it.inputStream()).use { s -> s.readBytes() } }

    private fun layer(id: String, name: String = id, opacity: Double = 1.0) =
        JSONObject().put("id", id).put("name", name).put("opacity", opacity).put("visible", true)

    private fun page(layers: List<JSONObject>, tiles: Map<String, ByteArray>, strokes: ByteArray? = null): Map<String, ByteArray> {
        val m = LinkedHashMap<String, ByteArray>()
        m["meta.json"] = JSONObject().put("name", "Hal 1").put("width", 2).put("height", 2).put("layers", JSONArray(layers)).toString().toByteArray()
        tiles.forEach { (k, v) -> m[k] = deflate(v) }
        if (strokes != null) m["strokes.bin"] = strokes
        return m
    }

    private fun layerIds(merged: Map<String, ByteArray>): List<String> {
        val a = JSONObject(String(merged["meta.json"]!!)).getJSONArray("layers")
        return (0 until a.length()).map { a.getJSONObject(it).getString("id") }
    }

    @Test fun separateTilesFromBothSidesAreKept() {
        val base = page(listOf(layer("ink")), emptyMap())
        val mine = page(listOf(layer("ink")), mapOf("layers/ink/0_0.bin" to px(1, 1, 0, 0)))
        val theirs = page(listOf(layer("ink")), mapOf("layers/ink/1_0.bin" to px(0, 0, 2, 2)))
        val out = PageMerge.merge(base, mine, theirs)
        assertArrayEquals(px(1, 1, 0, 0), inflate(out["layers/ink/0_0.bin"]))
        assertArrayEquals(px(0, 0, 2, 2), inflate(out["layers/ink/1_0.bin"]))
    }

    @Test fun sameTileMergesPerPixelAndMineWinsConflicts() {
        val base = page(listOf(layer("ink")), mapOf("layers/ink/0_0.bin" to px(5, 5, 5, 5)))
        val mine = page(listOf(layer("ink")), mapOf("layers/ink/0_0.bin" to px(1, 5, 9, 5)))
        val theirs = page(listOf(layer("ink")), mapOf("layers/ink/0_0.bin" to px(5, 5, 7, 2)))
        val out = PageMerge.merge(base, mine, theirs)
        assertArrayEquals(px(1, 5, 9, 2), inflate(out["layers/ink/0_0.bin"]))
    }

    @Test fun erasedByThemStaysErasedWhenWeDidNotTouchIt() {
        val base = page(listOf(layer("ink")), mapOf("layers/ink/0_0.bin" to px(5, 5, 5, 5)))
        val mine = base
        val theirs = page(listOf(layer("ink")), emptyMap())
        assertNull(PageMerge.merge(base, mine, theirs)["layers/ink/0_0.bin"])
    }

    @Test fun layersAddedByEitherSideSurviveAndDeletedOnesGo() {
        val base = page(listOf(layer("paper"), layer("old"), layer("ink")), mapOf("layers/old/0_0.bin" to px(3, 3, 3, 3)))
        val mine = page(listOf(layer("paper"), layer("old"), layer("img"), layer("ink")),
            mapOf("layers/old/0_0.bin" to px(3, 3, 3, 3), "layers/img/0_0.bin" to px(4, 4, 4, 4)))
        val theirs = page(listOf(layer("paper"), layer("ink"), layer("note")), mapOf("layers/note/0_0.bin" to px(6, 0, 0, 0)))
        val out = PageMerge.merge(base, mine, theirs)
        assertEquals(listOf("paper", "img", "ink", "note"), layerIds(out))
        assertNull(out["layers/old/0_0.bin"])
        assertArrayEquals(px(4, 4, 4, 4), inflate(out["layers/img/0_0.bin"]))
        assertArrayEquals(px(6, 0, 0, 0), inflate(out["layers/note/0_0.bin"]))
    }

    @Test fun deletedLayerIsKeptWhenTheOtherSideDrewOnIt() {
        val base = page(listOf(layer("ink"), layer("img")), emptyMap())
        val mine = page(listOf(layer("ink"), layer("img")), mapOf("layers/img/0_0.bin" to px(8, 0, 0, 0)))
        val theirs = page(listOf(layer("ink")), emptyMap())
        val out = PageMerge.merge(base, mine, theirs)
        assertTrue("img" in layerIds(out))
    }

    @Test fun layerPropertiesFollowWhoeverChangedThem() {
        val base = page(listOf(layer("a"), layer("b")), emptyMap())
        val mine = page(listOf(layer("a", name = "Gambar"), layer("b")), emptyMap())
        val theirs = page(listOf(layer("a"), layer("b", opacity = 0.5)), emptyMap())
        val a = JSONObject(String(PageMerge.merge(base, mine, theirs)["meta.json"]!!)).getJSONArray("layers")
        assertEquals("Gambar", a.getJSONObject(0).getString("name"))
        assertEquals(0.5, a.getJSONObject(1).getDouble("opacity"), 1e-9)
    }

    @Test fun strokeLogKeepsTheirsPlusOurNewStrokes() {
        val base = page(listOf(layer("ink")), emptyMap(), byteArrayOf(1, 2))
        val mine = page(listOf(layer("ink")), emptyMap(), byteArrayOf(1, 2, 3))
        val theirs = page(listOf(layer("ink")), emptyMap(), byteArrayOf(1, 2, 9))
        assertArrayEquals(byteArrayOf(1, 2, 9, 3), PageMerge.merge(base, mine, theirs)["strokes.bin"])
    }

    @Test fun zipRoundTrip() {
        val entries = page(listOf(layer("ink")), mapOf("layers/ink/0_0.bin" to px(1, 2, 3, 4)))
        val f = File.createTempFile("merge", ".zip")
        try {
            PageMerge.writeZip(entries, f)
            val back = PageMerge.readZip(f)
            assertEquals(entries.keys, back.keys)
            entries.forEach { (k, v) -> assertArrayEquals(v, back[k]) }
        } finally {
            f.delete()
        }
    }

    @Test fun untouchedByUsMeansTheirsWins() {
        val base = page(listOf(layer("ink")), mapOf("layers/ink/0_0.bin" to px(5, 5, 5, 5)))
        val theirs = page(listOf(layer("ink")), mapOf("layers/ink/0_0.bin" to px(1, 1, 1, 1)))
        val out = PageMerge.merge(base, base, theirs)
        assertArrayEquals(px(1, 1, 1, 1), inflate(out["layers/ink/0_0.bin"]))
        assertFalse(out.containsKey("strokes.bin"))
    }

    @Test fun extendedBoardKeepsTheLargerSizeAndNewTiles() {
        fun sized(p: Map<String, ByteArray>, w: Int, h: Int) = p.toMutableMap().also {
            it["meta.json"] = JSONObject(String(p["meta.json"]!!)).put("width", w).put("height", h).toString().toByteArray()
        }
        val base = sized(page(listOf(layer("ink")), emptyMap()), 512, 512)
        // Kita memperluas ke kanan dan menulis di tile baru; mereka menulis di tile lama dengan ukuran lama.
        val mine = sized(page(listOf(layer("ink")), mapOf("layers/ink/1_0.bin" to px(2, 2, 2, 2))), 768, 512)
        val theirs = sized(page(listOf(layer("ink")), mapOf("layers/ink/0_0.bin" to px(1, 1, 1, 1))), 512, 512)
        val out = PageMerge.merge(base, mine, theirs)
        val meta = JSONObject(String(out["meta.json"]!!))
        assertEquals(768, meta.getInt("width")); assertEquals(512, meta.getInt("height"))
        assertArrayEquals(px(2, 2, 2, 2), inflate(out["layers/ink/1_0.bin"]))
        assertArrayEquals(px(1, 1, 1, 1), inflate(out["layers/ink/0_0.bin"]))
    }
}
