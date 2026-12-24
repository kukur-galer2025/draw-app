package com.drawpaint.app

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale

class I18nTest {
    @After fun back() { I18n.update(Locale.forLanguageTag("id")) }

    private fun unescape(s: String) = s.replace("\\\"", "\"").replace("\\n", "\n").replace("\\t", "\t")
        .replace("\\$", "$").replace("\\\\", "\\")

    /** Semua teks tr("…") di kode punya terjemahan Inggris (gagal kalau teks baru belum diterjemahkan). */
    @Test fun everyTranslatableTextHasAnEnglishEntry() {
        val src = File("src/main/java")
        assertTrue("jalankan dari folder app/", src.isDirectory)
        val pattern = Regex("""\btr\("((?:[^"\\]|\\.)*)"""")
        val missing = src.walkTopDown().filter { it.extension == "kt" && it.name != "I18nEn.kt" }.flatMap { f ->
            pattern.findAll(f.readText()).map { unescape(it.groupValues[1]) }.filter { it !in I18N_EN }.map { "${f.name}: $it" }
        }.toList()
        assertTrue("Belum diterjemahkan:\n" + missing.joinToString("\n"), missing.isEmpty())
    }

    /** Placeholder (%1$s, %.1f, %%) di terjemahan sama dengan teks aslinya, supaya format tidak crash. */
    @Test fun placeholdersMatch() {
        val ph = Regex("""%(\d+\$)?[-#+ 0,(]*\d*(\.\d+)?[a-zA-Z%]""")
        val bad = I18N_EN.filter { (k, v) -> ph.findAll(k).map { it.value }.sorted().toList() != ph.findAll(v).map { it.value }.sorted().toList() }
        assertTrue("Placeholder berbeda: ${bad.keys}", bad.isEmpty())
    }

    @Test fun languageSwitchAndFormatting() {
        assertEquals("Batal", tr("Batal"))
        I18n.update(Locale.forLanguageTag("id"))
        assertTrue(I18n.update(Locale.ENGLISH)) // berubah dari bahasa awal proses
        assertEquals("Cancel", tr("Batal"))
        assertEquals("Page 3 of 10", tr("Halaman %1\$s dari %2\$s", 3, 10))
        assertEquals("Teks tanpa terjemahan", tr("Teks tanpa terjemahan"))
        assertEquals("1 page selected", tr("%1\$s halaman dipilih", 1))
        assertEquals("2 pages selected", tr("%1\$s halaman dipilih", 2))
        assertEquals("11 pages selected", tr("%1\$s halaman dipilih", 11))
        assertEquals("1 page moved to \"1 pages\"", tr("%1\$s halaman dipindah ke \"%2\$s\"", 1, "1 pages"))
        assertEquals("Transcribing 40%", tr("Mentranskrip %1\$s%%", 40))
    }
}
