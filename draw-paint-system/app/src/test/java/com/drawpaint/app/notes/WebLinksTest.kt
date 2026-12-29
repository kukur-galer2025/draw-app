package com.drawpaint.app.notes

import com.drawpaint.app.engine.WebLinks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WebLinksTest {
    private fun shown(text: String) = WebLinks.find(text).map { text.substring(it.from, it.to) }
    private fun urls(text: String) = WebLinks.find(text).map { it.url }

    @Test fun findsAddressesInsideSentences() {
        assertEquals(listOf("https://contoh.id/resep?x=1&y=2#atas"), shown("Lihat https://contoh.id/resep?x=1&y=2#atas, lalu coba."))
        assertEquals(listOf("http://a.co", "https://b.co/c"), shown("http://a.co\nhttps://b.co/c"))
        assertEquals(listOf("https://contoh.id/a"), shown("(https://contoh.id/a)."))
        assertEquals(listOf("https://id.wikipedia.org/wiki/Bumi_(planet)"), shown("https://id.wikipedia.org/wiki/Bumi_(planet)"))
    }

    @Test fun addressesWithoutProtocolOpenSecurely() {
        assertEquals(listOf("https://www.contoh.id/a"), urls("www.contoh.id/a"))
        assertEquals(listOf("https://Contoh.id/A"), urls("HTTPS://Contoh.id/A"))
    }

    @Test fun leavesOrdinaryTextAlone() {
        for (t in listOf("", "besok jam 9.30", "saya@contoh.id", "https://", "https://halo", "www.", "www.halo", "ftp://a.co", "javascript://a.co", "xhttps://a.co", "https://.co"))
            assertTrue(t, WebLinks.find(t).isEmpty())
    }

    @Test fun longTextWithoutAddressesIsQuick() {
        val t = "www.".repeat(20_000) + "://".repeat(5_000)
        val from = System.nanoTime()
        WebLinks.find(t)
        assertTrue((System.nanoTime() - from) / 1_000_000 < 2_000)
    }
}
