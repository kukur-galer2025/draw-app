package com.drawpaint.app.notes

import com.drawpaint.app.data.AskNotes
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.ObjectCodec
import com.drawpaint.app.data.PaperSpec
import com.drawpaint.app.data.PictureText
import com.drawpaint.app.data.TextLine
import com.drawpaint.app.data.cloud.NoteAi
import com.drawpaint.app.engine.Crop
import com.drawpaint.app.engine.ObjectMath
import com.drawpaint.app.engine.PageObject
import com.drawpaint.app.engine.VectorStroke
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AskNotesTest {
    private val book = Notebook("b", "Buku", PaperSpec(), emptyList(), 0L, 0L)
    private fun page(i: Int, vararg lines: String) = AskNotes.Page(book, i, "p$i", lines.map { TextLine(listOf(it), FloatArray(4)) })

    @Test fun questionWordsAreLeftOut() {
        assertEquals(listOf("rumus", "luas", "lingkaran"), AskNotes.words("Apa rumus luas lingkaran itu?"))
        assertEquals(listOf("rapat"), AskNotes.words("Kapan rapatnya?"))
        assertEquals(listOf("deadline", "project"), AskNotes.words("When is the deadline for the project?"))
        assertTrue(AskNotes.words("Apa itu?").isEmpty())
    }

    @Test fun shortWordsMustStandAlone() {
        assertEquals(1.0, AskNotes.count("ph air 7, graph", "ph"), 0.0)
        assertEquals(1.5, AskNotes.count("rapat besar, perapatan", "rapat"), 0.0)
    }

    @Test fun theBestPageComesFirstWithItsTellingLine() {
        val pages = listOf(page(0, "Belanja: susu dan telur"), page(1, "Judul", "Luas lingkaran = πr²"), page(2, "Lingkaran punya satu titik pusat"))
        val found = AskNotes.rank(pages, AskNotes.words("rumus luas lingkaran"))
        assertEquals(listOf("p1", "p2"), found.map { it.page.id })
        assertEquals("Luas lingkaran = πr²", found[0].line?.text)
        assertTrue("p1" in AskNotes.picked(found))
        assertTrue(AskNotes.rank(pages, emptyList()).isEmpty())
    }

    @Test fun aRareWordCountsMoreThanACommonOne() {
        val many = (0..8).map { page(it, "rapat rapat rapat") } + page(9, "anggaran")
        assertEquals("p9", AskNotes.rank(many, listOf("rapat", "anggaran")).first().page.id)
    }

    @Test fun otherReadingsOfHandwritingAreSearchedToo() {
        val p = AskNotes.Page(book, 0, "p0", listOf(TextLine(listOf("rapal", "rapat"), FloatArray(4))))
        assertEquals(1, AskNotes.rank(listOf(p), listOf("rapat")).size)
    }

    @Test fun onlySoManyPagesAreTickedByThemselves() {
        assertEquals(AskNotes.PICKED, AskNotes.picked(AskNotes.rank((0..20).map { page(it, "rapat") }, listOf("rapat"))).size)
    }

    private fun picture(crop: Crop, quad: FloatArray) = VectorStroke(ObjectCodec.holder, ObjectMath.points(quad), 1L, obj = PageObject(200f, 100f, image = "a", crop = crop))
    private val middle = listOf(TextLine(listOf("teks"), floatArrayOf(2500f, 2500f, 7500f, 5000f)))

    @Test fun writingInAPictureLandsWhereThePictureStands() {
        val s = picture(Crop.WHOLE, ObjectMath.upright(100f, 50f, 400f, 200f))
        assertArrayEquals(floatArrayOf(200f, 100f, 400f, 150f), PictureText.placed(middle, s).single().bounds, 0.01f)
    }

    @Test fun writingInATurnedPictureTurnsAlong() {
        // Diputar 90 derajat searah jarum jam: kiri atasnya menjadi kanan atas.
        val s = picture(Crop.WHOLE, floatArrayOf(200f, 0f, 200f, 400f, 0f, 400f, 0f, 0f))
        assertArrayEquals(floatArrayOf(100f, 100f, 150f, 300f), PictureText.placed(middle, s).single().bounds, 0.01f)
    }

    @Test fun writingThatWasCroppedAwayIsNotFound() {
        val at = ObjectMath.upright(0f, 0f, 100f, 100f)
        assertTrue(PictureText.placed(middle, picture(Crop(0f, 0.6f, 1f, 1f), at)).isEmpty())
        assertArrayEquals(floatArrayOf(25f, 50f, 75f, 100f), PictureText.placed(middle, picture(Crop(0f, 0f, 1f, 0.5f), at)).single().bounds, 0.01f)
    }

    @Test fun theServerSaysWhatItCanDo() {
        val old = NoteAi.Offer.from(JSONObject("""{"max_pages":10,"services":["A"],"diagram":true}"""))!!
        assertFalse(old.ask); assertTrue(old.translate.isEmpty())
        val now = NoteAi.Offer.from(JSONObject("""{"max_pages":10,"services":["A"],"ask":true,"translate":["id","en"]}"""))!!
        assertTrue(now.ask); assertEquals(listOf("id", "en"), now.translate)
        assertNull(NoteAi.Offer.from(null)); assertNull(NoteAi.Offer.from(JSONObject("""{"max_pages":10,"services":[]}""")))
    }

    @Test fun anAnswerOnlyPointsAtPagesThatWereSent() {
        val r = NoteAi.replyOf(JSONObject("""{"found":true,"answer":" Selasa ","pages":[1,5,1,-1,0],"by":"A"}"""), 2)
        assertTrue(r.found); assertEquals("Selasa", r.answer); assertEquals(listOf(1, 0), r.pages)
        assertFalse(NoteAi.replyOf(JSONObject("""{"found":true,"answer":"","pages":[]}"""), 2).found)
    }
}
