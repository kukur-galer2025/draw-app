package com.drawpaint.app.cloud

import com.drawpaint.app.I18N_EN
import com.drawpaint.app.I18n
import com.drawpaint.app.data.cloud.ServerWords
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.Locale

class ServerWordsTest {
    @Before @After fun indonesian() { I18n.update(Locale.forLanguageTag("id")) }

    @Test fun ownSentencesAreShownInTheLanguageOfTheApp() {
        assertEquals("Link undangan sudah dicabut.", ServerWords.of(410, "Link undangan sudah dicabut."))
        I18n.update(Locale.ENGLISH)
        assertEquals("This invite link has been revoked.", ServerWords.of(410, "Link undangan sudah dicabut."))
        assertEquals(emptyList<String>(), ServerWords.SENTENCES.filter { it !in I18N_EN })
    }

    @Test fun technicalMessagesNeverReachPeople() {
        val broken = "Server sedang bermasalah. Coba lagi nanti."
        assertEquals(broken, ServerWords.of(500, "Attempted to lazy load [notebook] on model [App\\Models\\Invite]"))
        assertEquals(broken, ServerWords.of(502, ""))
        assertEquals("Server menolak permintaan ini.", ServerWords.of(422, "The color field format is invalid."))
        assertEquals("Berkasnya terlalu besar untuk server.", ServerWords.of(413, ""))
        assertEquals("Server sedang diperbarui. Coba lagi sebentar lagi.", ServerWords.of(503, "Service Unavailable"))
        assertEquals("Server menjawab 418", ServerWords.of(418, ""))
    }

    @Test fun sentencesAreExactlyWhatTheServerWrites() {
        val server = File("../../draw-paint-server/app")
        assumeTrue("folder server tidak ada", server.isDirectory)
        val code = server.walkTopDown().filter { it.extension == "php" }.joinToString("\n") { it.readText() }
        assertEquals(emptyList<String>(), ServerWords.SENTENCES.filter { "'$it'" !in code })
    }
}
