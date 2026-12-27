package com.drawpaint.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import com.drawpaint.app.data.Covers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PaletteTest {
    @After fun reset() { AppTheme.dark = true; AppTheme.accent = AccentChoice.INDIGO }

    private fun contrast(a: Color, b: Color): Float {
        val x = a.luminance(); val y = b.luminance()
        return (maxOf(x, y) + 0.05f) / (minOf(x, y) + 0.05f)
    }

    private fun atLeast(min: Float, name: String, fg: Color, bg: Color) =
        contrast(fg, bg).let { assertTrue("$name ${if (AppTheme.dark) "gelap" else "terang"}: $it < $min", it >= min) }

    @Test fun `teks dan kontrol cukup kontras di kedua tema dan semua aksen`() {
        for (accent in AccentChoice.entries) for (dark in listOf(true, false)) {
            AppTheme.dark = dark; AppTheme.accent = accent
            for (bg in listOf(AppBackground, ChromeColor, ChromeRaised)) {
                mapOf("teks" to TextPrimary, "sekunder" to TextSecondary, "aksen $accent" to Accent, "danger" to Danger, "success" to Success, "warning" to Warning)
                    .forEach { (n, c) -> atLeast(4.5f, n, c, bg) }
                atLeast(3f, "garis kontrol", ControlBorder, bg)
                atLeast(4.5f, "terpilih $accent", AccentStrong, AccentSelected.compositeOver(bg))
            }
            atLeast(4.5f, "tombol utama $accent", OnAccent, AccentFill)
            atLeast(3f, "bintang", Favorite, ChromeColor)
        }
    }

    @Test fun `judul terbaca di semua warna sampul`() =
        Covers.COLORS.forEach { atLeast(3f, "sampul ${it.label}", onCover(it.argb), Color(it.argb)) }

    @Test fun `warna sampul sama dengan penampil web`() {
        assertEquals("Kalkulus 1".sumOf { it.code } % 10, Covers.autoIndex("Kalkulus 1"))
        // Emoji dihitung per code point, seperti [...title] di JavaScript.
        assertEquals(0x1F4D8 % 10, Covers.autoIndex("\uD83D\uDCD8"))
        val js = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "draw-paint-server/public/viewer.js") }.firstOrNull { it.exists() } ?: return
        val web = Regex("LEATHER\\s*=\\s*\\[([^]]+)]").find(js.readText())!!.groupValues[1]
        assertEquals(Regex("#([0-9a-fA-F]{6})").findAll(web).map { it.groupValues[1].lowercase() }.toList(),
            Covers.COLORS.take(Covers.AUTO_COLORS).map { "%06x".format(it.argb and 0xFFFFFF) })
    }

    @Test fun `setiap ikon yang dipakai tersedia`() {
        val src = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "app/src/main/java/com/drawpaint/app") }.first { it.exists() }
        val used = Regex("(?:ToolIcons\\.of|IconBtn|IconAction|ShelfOption|CardLine|RailItem|NavRow|InfoRow|InfoLine|TargetRow|QuickTile|EmptyState|MenuItem|StatusLine|Fact|Grip|Action)\\(\"([a-z_]+)\"(?!, \\w+\\([^)]*\\), icon =)|\\bicon = \"([a-z_]+)\"")
        val missing = src.walkTopDown().filter { it.extension == "kt" }.flatMap { f -> used.findAll(f.readText()).map { m -> m.groupValues[1].ifEmpty { m.groupValues[2] } to f.name } }
            .filter { it.first !in ToolIcons.ids }.toSet()
        assertTrue("Ikon tidak ada: $missing", missing.isEmpty())
    }
}
