package com.drawpaint.app.cloud

import com.drawpaint.app.data.TextLine
import com.drawpaint.app.data.cloud.PagePreview
import com.drawpaint.app.data.cloud.Viewing
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewingTest {
    private val local = mapOf("r1" to "p1", "r2" to "p2")

    @Test
    fun viewingTracksOtherMembersAndIgnoresMyself() {
        var map = Viewing.apply(emptyMap(), Viewing.payload(7, "r1"), me = 1) { local[it] }
        assertEquals(mapOf(7L to "p1"), map)
        map = Viewing.apply(map, Viewing.payload(7, "r2"), me = 1) { local[it] }
        assertEquals(mapOf(7L to "p2"), map)
        assertEquals(map, Viewing.apply(map, Viewing.payload(1, "r1"), me = 1) { local[it] })
        // Halaman tidak dikenal atau tidak di halaman mana pun: entrinya hilang.
        assertTrue(Viewing.apply(map, Viewing.payload(7, "rX"), me = 1) { local[it] }.isEmpty())
        assertTrue(Viewing.apply(map, Viewing.payload(7, null), me = 1) { local[it] }.isEmpty())
        assertEquals(map, Viewing.apply(map, JSONObject().put("page_id", "r1"), me = 1) { local[it] })
        assertEquals(map, Viewing.apply(map, null, me = 1) { local[it] })
    }

    @Test
    fun previewTextPutsPdfFirstAndSkipsBlankLines() {
        val a = PagePreview.textLines(
            listOf(TextLine(listOf("  Bab 1  "), floatArrayOf(1f, 2f, 3f, 4f))),
            listOf(TextLine(listOf(" "), floatArrayOf(0f, 0f, 1f, 1f)), TextLine(listOf("limit kiri", "limlt kiri"), floatArrayOf(5f, 6f, 7f, 8f))),
        )
        assertEquals(2, a.length())
        assertEquals("Bab 1", a.getJSONObject(0).getString("t"))
        assertEquals("limit kiri", a.getJSONObject(1).getString("t"))
        assertEquals(8.0, a.getJSONObject(1).getJSONArray("b").getDouble(3), 0.0)
        val many = PagePreview.textLines(List(PagePreview.MAX_TEXT_LINES + 5) { TextLine(listOf("x$it"), floatArrayOf(0f, 0f, 1f, 1f)) }, emptyList())
        assertEquals(PagePreview.MAX_TEXT_LINES, many.length())
    }
}
