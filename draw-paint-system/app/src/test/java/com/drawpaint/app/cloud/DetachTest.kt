package com.drawpaint.app.cloud

import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.Flashcards
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.data.PaperSpec
import com.drawpaint.app.data.cloud.Cloud
import com.drawpaint.app.data.cloud.CloudLink
import com.drawpaint.app.data.cloud.CloudRole
import com.drawpaint.app.data.cloud.CloudSync
import com.drawpaint.app.data.cloud.InkOps
import com.drawpaint.app.data.cloud.NotebookStudyFiles
import com.drawpaint.app.data.cloud.PendingOps
import com.drawpaint.app.data.cloud.StrokeCodec
import com.drawpaint.app.data.cloud.StudySync
import com.drawpaint.app.engine.BrushPresets
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.UUID

/** Melepas buku dari cloud (dihapus dari server, keluar, atau dikeluarkan), lalu mengunggahnya lagi. */
class DetachTest {
    private lateinit var base: File
    private lateinit var store: ArtworkStore
    private lateinit var books: NotebookStore

    @Before fun setUp() {
        base = File(System.getProperty("java.io.tmpdir"), "lepas_${System.nanoTime()}")
        store = ArtworkStore(File(base, "artworks").apply { mkdirs() })
        books = NotebookStore(store)
    }
    @After fun tearDown() { base.deleteRecursively() }

    private fun book(pages: Int = 1): Notebook {
        val nb = books.createEmpty("Kalkulus", PaperSpec())
        val ids = List(pages) { store.create("Hal", 64, 64).also { File(store.dir(it), ArtworkStore.PAGE_MARK).writeText(nb.id) } }
        return nb.copy(pages = ids).also(books::save)
    }

    private fun paintedStroke(layerId: String, layerName: String, seq: Long) = JSONObject().put("seq", seq).put("type", InkOps.ADD).put("payload",
        JSONObject(StrokeCodec.encode(layerId, layerName, BrushPresets.notePen, floatArrayOf(10f, 10f, .5f, 0f, 0f, 30f, 30f, .5f, 0f, 9f), false, 1L).toString()))

    @Test fun aSessionThatIsStillClosingDoesNotBringTheLinkBack() {
        val nb = book(); val account = MemoryAccount("http://tidak-dipakai")
        val old = CloudLink("lama", CloudRole.EDITOR)
        CloudLink.save(store, nb.id, old)
        CloudSync.detach(account, store, nb)
        CloudLink.update(store, nb.id, old)
        assertNull(CloudLink.load(store, nb.id))
        assertEquals(setOf("lama"), account.ignored)
        assertEquals("tidak diunggah lagi oleh sinkron otomatis", setOf(nb.id), account.localOnly)

        CloudLink.save(store, nb.id, CloudLink("baru", CloudRole.OWNER))
        CloudLink.update(store, nb.id, old)
        assertEquals("baru", CloudLink.load(store, nb.id)?.remoteId)
        CloudLink.update(store, nb.id, CloudLink("baru", CloudRole.OWNER, appliedSeq = 7))
        assertEquals(7L, CloudLink.load(store, nb.id)?.appliedSeq)
    }

    @Test fun strokesOnlyTheCanvasCanDrawStayAsOurOwn() {
        val nb = book()
        val page = nb.pages.single()
        val layer = JSONObject(File(store.dir(page), ArtworkStore.META).readText()).getJSONArray("layers").getJSONObject(0)
        CloudLink.save(store, nb.id, CloudLink("lama", CloudRole.EDITOR))
        PendingOps.append(store, page, listOf(paintedStroke(layer.getString("id"), layer.getString("name"), seq = 71)))
        CloudSync.detach(MemoryAccount("http://tidak-dipakai"), store, nb)
        val left = PendingOps.read(store, page).single()
        assertEquals(0L, PendingOps.ownOrder(left))
        assertEquals("urutan dari server lama tidak berlaku di server baru", 0L, left.getLong("seq"))
        PendingOps.dropUpTo(store, page, PendingOps.Drawn(0, 1))
        assertFalse(PendingOps.has(store, page))
    }

    @Test fun aBookTakenOffTheCloudCanBeUploadedAgainWithItsFlashcards() = runBlocking<Unit> {
        val server = System.getenv("DRAWPAINT_SERVER")
        assumeTrue("DRAWPAINT_SERVER tidak diisi", !server.isNullOrBlank())
        val cloud = Cloud(MemoryAccount(server!!)).also { it.registerPatiently("Rani", "rani-${UUID.randomUUID().toString().take(8)}@test.local", "rahasia-123456") }
        val nb = book(2)
        suspend fun study(link: CloudLink) = StudySync.sync(cloud.api, link, NotebookStudyFiles(books, nb.id), cloud.listRemote().first { it.id == link.remoteId }.studyVersion)

        val first = CloudSync.publish(cloud, store, books, nb)
        Flashcards.commit(books.cardsFile(nb.id), emptyList(), listOf(testCard("a", nb.pages[0], 1), testCard("b", nb.pages[1], 2)))
        study(first)

        cloud.deleteRemote(first.remoteId)
        CloudSync.detach(cloud.account, store, nb)
        val second = CloudSync.publish(cloud, store, books, nb)
        assertNotEquals(first.remoteId, second.remoteId)
        assertEquals(nb.pages.toSet(), second.pages.keys)
        assertTrue("diminta sendiri, jadi sinkron otomatis berlaku lagi", cloud.account.localOnly.isEmpty())

        study(second)
        assertEquals(listOf("a", "b"), Flashcards.load(books.cardsFile(nb.id)).map { it.id })
        assertEquals(listOf(second.remoteId), cloud.listRemote().map { it.id })
    }
}
