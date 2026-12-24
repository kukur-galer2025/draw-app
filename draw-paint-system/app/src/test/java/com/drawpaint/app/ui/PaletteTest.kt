package com.drawpaint.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PaletteTest {
    @After fun reset() { AppTheme.dark = true }

    private fun contrast(a: Color, b: Color): Float {
        val x = a.luminance(); val y = b.luminance()
        return (maxOf(x, y) + 0.05f) / (minOf(x, y) + 0.05f)
    }

    private fun atLeast(min: Float, name: String, fg: Color, bg: Color) =
        contrast(fg, bg).let { assertTrue("$name ${if (AppTheme.dark) "gelap" else "terang"}: $it < $min", it >= min) }

    @Test fun `teks dan kontrol cukup kontras di kedua tema`() {
        for (dark in listOf(true, false)) {
            AppTheme.dark = dark
            for (bg in listOf(AppBackground, ChromeColor, ChromeRaised)) {
                mapOf("teks" to TextPrimary, "sekunder" to TextSecondary, "aksen" to Accent, "danger" to Danger, "success" to Success, "warning" to Warning)
                    .forEach { (n, c) -> atLeast(4.5f, n, c, bg) }
                atLeast(3f, "garis kontrol", ControlBorder, bg)
                atLeast(4.5f, "terpilih", AccentStrong, AccentSelected.compositeOver(bg))
            }
            atLeast(4.5f, "tombol utama", OnAccent, AccentFill)
        }
    }

    @Test fun `judul foil terbaca di semua warna kulit`() =
        Palette.Leather.forEach { atLeast(4.5f, "foil", Palette.Brass200, it) }

    @Test fun `warna sampul sama dengan penampil web`() {
        assertEquals(("Kalkulus 1".sumOf { it.code }) % 5, leatherIndex("Kalkulus 1"))
        // Emoji dihitung per code point, seperti [...title] di JavaScript.
        assertEquals(0x1F4D8 % 5, leatherIndex("\uD83D\uDCD8"))
        val js = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "draw-paint-server/public/viewer.js") }.firstOrNull { it.exists() } ?: return
        val web = Regex("LEATHER\\s*=\\s*\\[([^]]+)]").find(js.readText())!!.groupValues[1]
        assertEquals(Regex("#([0-9a-fA-F]{6})").findAll(web).map { it.groupValues[1].lowercase() }.toList(),
            Palette.Leather.map { "%02x%02x%02x".format((it.red * 255 + .5f).toInt(), (it.green * 255 + .5f).toInt(), (it.blue * 255 + .5f).toInt()) })
    }
}
