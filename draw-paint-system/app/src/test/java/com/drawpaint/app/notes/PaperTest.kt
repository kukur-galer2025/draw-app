package com.drawpaint.app.notes

import com.drawpaint.app.data.Cover
import com.drawpaint.app.data.CoverPattern
import com.drawpaint.app.data.Covers
import com.drawpaint.app.data.PaperColor
import com.drawpaint.app.data.PaperGroup
import com.drawpaint.app.data.PaperPattern
import com.drawpaint.app.data.PaperSize
import com.drawpaint.app.data.PaperSpec
import com.drawpaint.app.data.PaperTexture
import com.drawpaint.app.data.PaperTextures
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PaperTest {
    private fun back(p: PaperSpec) = PaperSpec.fromJson(JSONObject(p.toJson().toString()))

    @Test fun bukuLamaTerbacaSamaPersis() {
        val old = JSONObject("""{"size":"A5","landscape":true,"pattern":"GRID","color":"CREAM","dpi":300}""")
        val p = PaperSpec.fromJson(old)
        assertEquals(PaperSpec(PaperSize.A5, true, PaperPattern.GRID, PaperColor.CREAM, 300), p)
        assertEquals(1654, PaperSpec().widthPx); assertEquals(2339, PaperSpec().heightPx)
        // Kertas biasa ditulis tanpa kunci baru, jadi aplikasi lama tetap membacanya.
        assertEquals(setOf("size", "landscape", "pattern", "color", "dpi"), p.toJson().keys().asSequence().toSet())
    }

    @Test fun setelanKertasTersimpan() {
        val p = PaperSpec(PaperSize.CUSTOM, false, PaperPattern.NARROW, PaperColor.custom(0x336699), 200, gap = 6.5f, margin = 0f, lineStrength = 1.3f,
            texture = PaperTexture.LINEN, customW = 180f, customH = 240f)
        assertEquals(p, back(p))
        assertEquals("180 × 240 mm", p.sizeLabel)
        assertEquals("240 × 180 mm", p.copy(landscape = true).sizeLabel)
        // Nilai rusak tidak membuat halaman raksasa atau garis berjarak nol.
        val bad = PaperSpec.fromJson(p.toJson().put("gap", 900).put("w", 99999).put("h", -4).put("lines", 50))
        assertTrue(bad.gapMm <= 20f && bad.widthMm <= PaperSize.MAX_MM && bad.heightMm >= PaperSize.MIN_MM && bad.lineStrength <= 1.6f)
    }

    @Test fun warnaSendiriTerbaca() {
        val navy = PaperColor.custom(0x14213D)
        assertTrue(navy.dark); assertEquals(0xFFF2F2F2.toInt(), navy.ink); assertEquals(navy, PaperColor.of(navy.name))
        assertFalse(PaperColor.custom(0xFFE8CC).dark)
        assertEquals(PaperColor.CREAM, PaperColor.custom(PaperColor.CREAM.argb))
        assertEquals(PaperColor.WHITE, PaperColor.of("WARNA_BARU")); assertEquals(PaperColor.WHITE, PaperColor.of("#zzzzzz"))
    }

    @Test fun setiapKelompokPunyaKertas() {
        PaperGroup.entries.forEach { g -> assertTrue("$g kosong", PaperPattern.entries.count { it.group == g } >= 3) }
        // Pola lama tetap ada dengan nama yang sama: tersimpan di buku pengguna dan di server.
        listOf("BLANK", "LINED", "DOT", "GRID", "CORNELL", "PLANNER_DAY", "PLANNER_WEEK", "CALENDAR", "TODO", "MUSIC").forEach { n -> assertTrue(n, PaperPattern.entries.any { it.name == n }) }
        assertTrue(PaperPattern.entries.filter { it.gapMm > 0f }.none { it.template })
    }

    @Test fun ukuranLayarMasukAkal() {
        val (w, h) = PaperSize.screenMm(1600, 2560)
        assertEquals(1.6f, h / w, 0.02f); assertEquals(210f * 297f, w * h, 900f)
        assertEquals(PaperSize.screenMm(1600, 2560), PaperSize.screenMm(2560, 1600))
    }

    @Test fun teksturMenyambungDanHalus() {
        PaperTexture.entries.filter { it != PaperTexture.SMOOTH }.forEach { t ->
            val tile = PaperTextures.tile(t)
            assertTrue("$t kosong", tile.any { it > 0 }); assertTrue("$t terlalu gelap", tile.max() <= 40)
        }
        assertTrue(PaperTextures.tile(PaperTexture.SMOOTH).all { it == 0 })
    }

    @Test fun sampulTersimpanDanTetap() {
        val c = Cover(0xFF4F4E9E.toInt(), CoverPattern.ARCS)
        assertEquals("4f4e9e:ARCS", c.code()); assertEquals(c, Covers.parse(c.code()))
        assertEquals(null, Covers.parse("")); assertEquals(null, Covers.parse("biru"))
        assertEquals(CoverPattern.PLAIN, Covers.parse("112233:MOTIF_BARU")!!.pattern)
        assertEquals(Covers.auto("Fisika"), Covers.auto("Fisika")); assertNotEquals(Covers.auto("Fisika"), Covers.auto("Kimia"))
    }
}
