package com.drawpaint.app.cloud

import com.drawpaint.app.data.TextLine
import com.drawpaint.app.data.cloud.NoteAi
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NoteAiTest {
    private fun offer(json: String) = NoteAi.Offer.from(JSONObject(json).optJSONObject("ai"))

    @Test fun theFeatureIsOnlyThereWhenTheServerOffersIt() {
        assertEquals(NoteAi.Offer(10, listOf("Google Gemini", "Groq")), offer("""{"ai":{"max_pages":10,"daily":30,"services":["Google Gemini","Groq"]}}"""))
        listOf("""{"ai":null}""", "{}", """{"ai":{"max_pages":10,"services":[]}}""", """{"ai":{"max_pages":0,"services":["Groq"]}}""", """{"ai":{"max_pages":10}}""").forEach { assertNull(it, offer(it)) }
    }

    @Test fun consentCoversOnePersonAndTheNamedServices() {
        val two = NoteAi.Offer(10, listOf("Google Gemini", "Groq"))
        assertEquals(two.consent(7), NoteAi.Offer(5, listOf("Groq", "Google Gemini")).consent(7))
        assertNotEquals(two.consent(7), two.consent(8))
        assertNotEquals(two.consent(7), NoteAi.Offer(10, two.services + "OpenRouter").consent(7))
    }

    @Test fun summaryBecomesPlainTextWithBullets() {
        assertEquals("Cara merawat monstera.\n\n\u2022 Siram seminggu sekali\n\u2022 Cahaya terang",
            NoteAi.summaryText(JSONObject("""{"overview":" Cara merawat monstera. ","points":["Siram seminggu sekali"," ","Cahaya terang"]}""")))
        assertEquals("", NoteAi.summaryText(JSONObject("""{"overview":"","points":[]}""")))
        assertEquals("Satu", NoteAi.summaryText(JSONObject("""{"overview":"Satu"}""")))
    }

    @Test fun cardsBelongToThePageTheyCameFrom() {
        val got = NoteAi.cardsOf(JSONObject("""{"cards":[{"page":1,"front":" Rumus? ","back":"L = πr²"},{"page":9,"front":"Jauh","back":"b"},{"page":0,"front":"Kosong","back":" "},3]}"""), listOf("a", "b"))
        assertEquals(listOf(NoteAi.Card("b", "Rumus?", "L = πr²"), NoteAi.Card("b", "Jauh", "b")), got)
        assertEquals(emptyList<Any>(), NoteAi.cardsOf(JSONObject("{}"), listOf("a")))
    }

    @Test fun pageTextIsJoinedAndCapped() {
        fun line(t: String) = TextLine(listOf(t), FloatArray(4))
        assertEquals("satu\ndua", NoteAi.pageText(listOf(line(" satu "), line("dua"))))
        assertEquals("", NoteAi.pageText(emptyList()))
        assertEquals(20_000, NoteAi.pageText(List(300) { line("x".repeat(100)) }).length)
    }
}
