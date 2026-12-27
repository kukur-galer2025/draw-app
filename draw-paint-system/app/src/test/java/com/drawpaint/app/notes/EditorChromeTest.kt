package com.drawpaint.app.notes

import com.drawpaint.app.data.Dock
import com.drawpaint.app.data.Tools
import com.drawpaint.app.ui.BarPlan
import com.drawpaint.app.ui.ToolIcons
import com.drawpaint.app.ui.ToolLayout
import com.drawpaint.app.ui.colorName
import com.drawpaint.app.ui.formatMm
import com.drawpaint.app.ui.sizeToSlider
import com.drawpaint.app.ui.sliderToSize
import com.drawpaint.app.ui.toolIcon
import com.drawpaint.app.ui.toolName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorChromeTest {
    private val grouped = ToolLayout.groups().flatMap { it.second }
    private val all = (grouped + listOf("undo", "redo")).distinct()

    @Test fun everyToolBelongsToExactlyOneGroup() {
        assertEquals("dobel di kelompok", grouped.size, grouped.toSet().size)
        assertEquals(emptyList<String>(), (Tools.NOTE + Tools.DRAW).distinct() - grouped.toSet())
        // Bawaannya bagian dari daftar lengkapnya, dan tidak ada yang dobel.
        for (note in listOf(true, false)) {
            assertTrue(Tools.all(note).containsAll(Tools.default(note)))
            assertEquals(Tools.all(note).size, Tools.all(note).toSet().size)
        }
    }

    /** Apa pun lebar layarnya, setiap tombol yang tersedia muncul tepat satu kali. */
    @Test fun noToolIsLostOrShownTwice() {
        for (note in listOf(true, false)) for (width in listOf(320, 360, 411, 600, 800, 1000, 1280)) for (slots in 1..14) for (active in listOf(null, "pen", "select", "liquify", "laser")) {
            val top = ToolLayout.top(width, all)
            val s = ToolLayout.split(Tools.default(note), all, top, slots, active)
            val shown = top + s.tools + s.more.flatMap { it.second }
            val where = "buku=$note lebar=$width slot=$slots aktif=$active"
            assertEquals(where, all.toSet(), shown.toSet())
            assertEquals("dobel: $where", shown.size, shown.toSet().size)
            assertTrue(where, s.tools.size <= slots)
        }
    }

    @Test fun activeToolIsVisibleAndNeverPushesOutTheEraser() {
        assertEquals(listOf("pen", "pencil", "eraser", "select", "insert"), ToolLayout.split(Tools.NOTE_DEFAULT, all, emptyList(), 5, "select").tools)
        // Alat sekali tekan (bukan alat gambar) tidak perlu tampil di bar.
        assertEquals(listOf("pen", "pencil", "highlighter", "eraser", "insert"), ToolLayout.split(Tools.NOTE_DEFAULT, all, emptyList(), 5, "text").tools)
        // Alat di luar pilihan pengguna tetap terlihat selama dipakai.
        assertTrue("vector" in ToolLayout.split(Tools.NOTE_DEFAULT, all, emptyList(), 8, "vector").tools)
    }

    @Test fun eraserIsVisibleOnTheSmallestPhone() {
        for (slots in 2..4) for (active in listOf("pen", "highlighter", "select"))
            assertTrue("$slots $active", "eraser" in ToolLayout.split(Tools.NOTE_DEFAULT, all, emptyList(), slots, active).tools)
    }

    @Test fun recordAndShareLeaveTheToolbarWhenTheTopBarShowsThem() {
        val s = ToolLayout.split(listOf("pen", "record", "eraser"), all, ToolLayout.top(1280, all), 8, "pen")
        assertEquals(listOf("pen", "eraser"), s.tools)
        // Di HP bar atasnya tidak punya tempat untuk rekam, jadi tetap di bar alat.
        assertTrue("record" in ToolLayout.split(listOf("pen", "record", "eraser"), all, ToolLayout.top(360, all), 8, "pen").tools)
    }

    /** Susunan bawaan muat di bar tanpa digulir, alat mana pun yang sedang aktif. */
    @Test fun toolbarNeverRunsPastTheScreen() {
        for (note in listOf(true, false)) for (dock in Dock.entries) for (width in 600..1400 step 7) for (active in ToolLayout.DRAW_TOOLS.filter { it in Tools.all(note) }) {
            val plan = BarPlan.of(width.toFloat(), 700f, dock, false, Tools.default(note))
            val tools = ToolLayout.split(Tools.default(note), Tools.all(note), ToolLayout.top(width, all), plan.slots, active).tools
            val room = (if (dock.vertical) 700f else width.toFloat()) - 2 * BarPlan.EDGE
            assertTrue("buku=$note $dock lebar=$width aktif=$active: ${ToolLayout.length(tools)} > $room", ToolLayout.length(tools) <= room)
        }
    }

    @Test fun slotsLeaveRoomForAnyMixOfTools() {
        val mixed = listOf("pen", "select", "color", "record", "eraser", "text", "layers", "hand", "pencil", "shape")
        for (space in 120..1400 step 11) {
            val n = ToolLayout.slots(space.toFloat())
            for (tools in listOf(Tools.NOTE, Tools.DRAW, mixed, mixed.sortedBy { ToolLayout.kind(it) }))
                assertTrue("$space dp", ToolLayout.length(tools.take(n)) <= space)
        }
        // Susunan yang kelompoknya berselang-seling tidak dipenuhi garis pemisah.
        assertEquals(emptySet<Int>(), ToolLayout.dividers(mixed))
        assertEquals(setOf(1, 3), ToolLayout.dividers(listOf("pen", "eraser", "select", "text", "laser")))
    }

    @Test fun borrowedToolStandsNextToItsKind() {
        val s = ToolLayout.split(Tools.DRAW_DEFAULT, Tools.DRAW, emptyList(), 14, "blur")
        assertEquals(s.tools.indexOf("smudge") + 1, s.tools.indexOf("blur"))
        assertEquals("susunan pengguna tidak berubah", Tools.DRAW_DEFAULT, s.tools - "blur")
    }

    @Test fun barsNeverCoverMoreThanTheyReport() {
        val wide = BarPlan.of(1280f, 700f, Dock.TOP, false, Tools.NOTE_DEFAULT)
        assertTrue(wide.beside); assertEquals(0f, wide.side); assertEquals(0f, wide.bottom); assertTrue(wide.top > 0f)
        // Berdampingan: keduanya di tengah dan tidak melewati tepi.
        assertTrue(wide.start * 2 + ToolLayout.length(Tools.NOTE_DEFAULT) + BarPlan.EDGE + BarPlan.OPTIONS <= 1280f + 0.01f)

        val narrow = BarPlan.of(800f, 1100f, Dock.TOP, false, Tools.NOTE_DEFAULT)
        assertFalse(narrow.beside); assertTrue("dua baris menutup lebih banyak", narrow.top > wide.top)

        val bottom = BarPlan.of(1280f, 700f, Dock.BOTTOM, false, Tools.NOTE_DEFAULT)
        assertEquals(0f, bottom.top); assertEquals(wide.top, bottom.bottom)

        val side = BarPlan.of(1280f, 700f, Dock.LEFT, false, Tools.NOTE_DEFAULT)
        assertTrue(side.side > 0f); assertTrue(side.dock.vertical)
    }

    @Test fun shortScreensPutTheToolbarBesideThePage() {
        assertEquals(Dock.LEFT, BarPlan.of(860f, 340f, Dock.TOP, false, Tools.NOTE_DEFAULT).dock)
        assertEquals("kidal: jauh dari tangan yang menulis", Dock.RIGHT, BarPlan.of(860f, 340f, Dock.BOTTOM, true, Tools.NOTE_DEFAULT).dock)
    }

    @Test fun everyToolHasANameAndAnIcon() {
        val ids = all + "gallery" + "more"
        assertEquals(emptyList<String>(), ids.filter { toolIcon(it) !in ToolIcons.ids })
        assertEquals(emptyList<String>(), ids.filter { toolName(it) == it })
    }

    @Test fun colorsAndSizesAreReadable() {
        assertEquals(listOf("Hitam", "Biru", "Merah", "Hijau", "Oranye", "Ungu"),
            listOf(0xFF1B1B1F, 0xFF1E88E5, 0xFFE53935, 0xFF43A047, 0xFFFB8C00, 0xFF8E24AA).map { colorName(it.toInt()) })
        assertEquals("Putih", colorName(-1)); assertEquals("Abu-abu", colorName(0xFF808080.toInt()))
        assertEquals("0,6", formatMm(0.6f)); assertEquals("10", formatMm(10f))
        for (px in listOf(1f, 7f, 40f, 400f)) assertEquals(px, sliderToSize(sizeToSlider(px)), px * 0.001f)
    }
}
