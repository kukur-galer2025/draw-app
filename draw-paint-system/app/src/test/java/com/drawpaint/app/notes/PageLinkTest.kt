package com.drawpaint.app.notes

import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.PageLinks
import com.drawpaint.app.data.PaperSpec
import com.drawpaint.app.data.linkFromJson
import com.drawpaint.app.data.linkJson
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PageLinkTest {
    private val nb = Notebook("nb", "Kalkulus", PaperSpec(), listOf("a", "b", "c"), 1, 1)

    @Test
    fun addedLinkIsFoundByTapAndBumpsOutlineTime() {
        val withLink = PageLinks.add(nb, "a", floatArrayOf(100f, 200f, 400f, 260f), "c")
        assertTrue(withLink.outlineUpdatedAt > 0)
        assertEquals("c", PageLinks.hit(withLink, "a", 150f, 230f, 0f)?.target)
        assertNull(PageLinks.hit(withLink, "a", 50f, 230f, 0f))
        assertNull(PageLinks.hit(withLink, "b", 150f, 230f, 0f))
        assertTrue(PageLinks.on(PageLinks.remove(withLink, withLink.links[0].id), "a").isEmpty())
    }

    @Test
    fun tinyAreaGrowsToTappableSizeAndSelfOrMissingTargetIsIgnored() {
        val l = PageLinks.add(nb, "a", floatArrayOf(10f, 10f, 12f, 12f), "b").links.single()
        assertEquals(48f, l.r - l.l, 0.01f)
        assertEquals(48f, l.b - l.t, 0.01f)
        assertSame(nb, PageLinks.add(nb, "a", floatArrayOf(0f, 0f, 60f, 60f), "a"))
        assertSame(nb, PageLinks.add(nb, "a", floatArrayOf(0f, 0f, 60f, 60f), "x"))
    }

    @Test
    fun selectionMaskGivesItsBoundingBox() {
        val w = 10; val h = 8
        val mask = ByteArray(w * h)
        mask[2 * w + 3] = 1; mask[5 * w + 7] = 1
        assertArrayEquals(floatArrayOf(3f, 2f, 8f, 6f), PageLinks.maskBounds(mask, w, h), 0f)
        assertNull(PageLinks.maskBounds(ByteArray(w * h), w, h))
    }

    @Test
    fun jsonUsesMappedPageIdsAndSkipsUnknownPages() {
        val l = PageLinks.add(nb, "a", floatArrayOf(1f, 2f, 300f, 400f), "b").links.single()
        val wire = linkJson(l, "srv_a", "srv_b")
        val toLocal = mapOf("srv_a" to "a", "srv_b" to "b")
        val back = linkFromJson(wire) { toLocal[it] }!!
        assertEquals(l, back)
        assertNull(linkFromJson(linkJson(l, "srv_a", "srv_gone")) { toLocal[it] })
    }

    @Test
    fun backlinksListEachSourcePageOnceInBookOrder() {
        val box = { t: Float -> floatArrayOf(0f, t, 100f, t + 60f) }
        var b = PageLinks.add(nb, "c", box(10f), "a")
        b = PageLinks.add(b, "b", box(500f), "a")
        b = PageLinks.add(b, "b", box(90f), "a")
        b = PageLinks.add(b, "a", box(0f), "b")
        assertEquals(listOf("b", "c"), PageLinks.to(b, "a").map { it.pageId })
        assertEquals(90f, PageLinks.to(b, "a").first().t, 0f)
        assertEquals(listOf("a"), PageLinks.to(b, "b").map { it.pageId })
        assertTrue(PageLinks.to(b, "c").isEmpty())
        // Halaman asalnya sudah dihapus dari buku.
        assertEquals(listOf("c"), PageLinks.to(b.copy(pages = listOf("a", "c")), "a").map { it.pageId })
    }
}
