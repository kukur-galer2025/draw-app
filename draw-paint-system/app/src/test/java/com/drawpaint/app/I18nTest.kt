package com.drawpaint.app

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.Locale

class I18nTest {
    /** Bahasa pertama yang diatur dianggap bahasa awal proses, jadi harus sama di semua urutan tes. */
    @Before fun indonesianFirst() { I18n.update(Locale.forLanguageTag("id")) }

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

    @Test fun everyPluralTextHasAnEnglishEntry() {
        val used = File("src/main/java").walkTopDown().filter { it.extension == "kt" }.flatMap { f -> Regex("""\btrMany\("([^"]+)"""").findAll(f.readText()).map { it.groupValues[1] } }.toSet()
        assertEquals(I18N_EN_MANY.keys, used)
    }

    /** Placeholder (%1$s, %.1f, %%) di terjemahan sama dengan teks aslinya, supaya format tidak crash. */
    @Test fun placeholdersMatch() {
        val ph = Regex("""%(\d+\$)?[-#+ 0,(]*\d*(\.\d+)?[a-zA-Z%]""")
        val bad = I18N_EN.filter { (k, v) -> ph.findAll(k).map { it.value }.sorted().toList() != ph.findAll(v).map { it.value }.sorted().toList() }
        assertTrue("Placeholder berbeda: ${bad.keys}", bad.isEmpty())
    }

    /** Tanda persen biasa di teks yang diisi nilai harus ditulis %%; kalau tidak, menampilkannya membuat aplikasi berhenti. */
    @Test fun formattedTextsAreValid() {
        val pattern = Regex("""\btr\("((?:[^"\\]|\\.)*)"\s*,""")
        val valid = Regex("""%(\d+\$)?(\.\d+)?[sdf]|%%""")
        val bad = File("src/main/java").walkTopDown().filter { it.extension == "kt" }.flatMap { f ->
            pattern.findAll(f.readText()).map { unescape(it.groupValues[1]) }.filter { '%' in valid.replace(it, "") }.map { "${f.name}: $it" }
        }.toList()
        assertTrue("Persen tanpa %%:\n" + bad.joinToString("\n"), bad.isEmpty())
    }

    @Test fun languageSwitchAndFormatting() {
        assertEquals("Batal", tr("Batal"))
        assertTrue(I18n.update(Locale.ENGLISH)) // berubah dari bahasa awal proses
        assertEquals("Cancel", tr("Batal"))
        assertEquals("Page 3 of 10", tr("Halaman %1\$s dari %2\$s", 3, 10))
        assertEquals("Teks tanpa terjemahan", tr("Teks tanpa terjemahan"))
        assertEquals("1 page selected", tr("%1\$s halaman dipilih", 1))
        assertEquals("2 pages selected", tr("%1\$s halaman dipilih", 2))
        assertEquals("11 pages selected", tr("%1\$s halaman dipilih", 11))
        assertEquals("1 page moved to \"1 pages\"", tr("%1\$s halaman dipindah ke \"%2\$s\"", 1, "1 pages"))
        assertEquals("Creating transcript, 40%", tr("Membuat transkrip, %1\$s%%", 40))
    }

    @Test fun onlyOneIsSingular() {
        I18n.update(Locale.ENGLISH)
        assertEquals("1 reply", tr("%1\$s balasan", 1))
        assertEquals("3 replies", tr("%1\$s balasan", 3))
        assertEquals("1 sketch", tr("%1\$s sketsa", 1))
        assertEquals("1 person online, 2 on this page", tr("%1\$s orang online, %2\$s di halaman ini", 1, 2))
        assertEquals("1 palm touch was ignored and 2 pen strokes stayed intact.", tr("%1\$s sentuhan telapak diabaikan dan %2\$s goresan pena tetap utuh.", 1, 2))
        assertEquals("2 palm touches were ignored and 1 pen stroke stayed intact.", tr("%1\$s sentuhan telapak diabaikan dan %2\$s goresan pena tetap utuh.", 2, 1))
        assertEquals("0 notebooks", tr("%1\$s buku", 0))
    }
}
