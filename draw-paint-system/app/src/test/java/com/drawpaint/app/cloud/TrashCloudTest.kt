package com.drawpaint.app.cloud

import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.data.PageTransfer
import com.drawpaint.app.data.PaperSpec
import com.drawpaint.app.data.Trash
import com.drawpaint.app.data.TrashKind
import com.drawpaint.app.data.cloud.Cloud
import com.drawpaint.app.data.cloud.CloudLink
import com.drawpaint.app.data.cloud.CloudSync
import com.drawpaint.app.data.cloud.objects
import kotlinx.coroutines.runBlocking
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

/** Sampah dan salin halaman pada buku cloud, dengan penyimpanan asli dan server lokal. */
class TrashCloudTest {
    private val server = System.getenv("DRAWPAINT_SERVER")
    private lateinit var base: File
    private lateinit var store: ArtworkStore
    private lateinit var books: NotebookStore
    private lateinit var cloud: Cloud

    @Before fun setUp() {
        assumeTrue("DRAWPAINT_SERVER tidak diisi", !server.isNullOrBlank())
        base = File.createTempFile("trashcloud", "").also { it.delete(); it.mkdirs() }
        store = ArtworkStore(File(base, "artworks").apply { mkdirs() })
        books = NotebookStore(store)
        cloud = Cloud(MemoryAccount(server!!))
        runBlocking { cloud.registerPatiently("Rani", "rani-${UUID.randomUUID().toString().take(8)}@test.local", "rahasia-123456") }
    }

    @After fun tearDown() { if (::base.isInitialized) base.deleteRecursively() }

    private fun book(name: String, pages: Int): Notebook {
        val nb = books.createEmpty(name, PaperSpec())
        val ids = List(pages) { store.create("Hal", 64, 64).also { File(store.dir(it), ArtworkStore.PAGE_MARK).writeText(nb.id) } }
        return nb.copy(pages = ids).also(books::save)
    }

    private suspend fun remotePages(remoteId: String) = cloud.api.get("/api/v1/notebooks/$remoteId/pages").getJSONArray("data").objects()

    @Test fun bookDeletedEverywhereIsRestoredOnTheServerToo() = runBlocking<Unit> {
        val nb = book("Kalkulus", 2)
        val rid = CloudSync.publish(cloud, store, books, nb).remoteId
        cloud.deleteRemote(rid)
        cloud.account.ignored = setOf(rid)
        books.delete(nb, remoteDeleted = true)
        assertTrue(cloud.listRemote().none { it.id == rid })

        val r = CloudSync.restoreTrash(cloud, store, Trash(store).list().single()) as Trash.Restored.Book
        assertEquals(nb.id, r.notebook.id); assertEquals(rid, CloudLink.load(store, nb.id)?.remoteId)
        assertTrue(cloud.listRemote().any { it.id == rid }); assertTrue(cloud.account.ignored.isEmpty())
        assertEquals(2, remotePages(rid).size)
    }

    @Test fun bookGoneForGoodIsRestoredAsANewBookThatCanBeUploadedAgain() = runBlocking<Unit> {
        val nb = book("Fisika", 1)
        val rid = CloudSync.publish(cloud, store, books, nb).remoteId
        cloud.deleteRemote(rid)
        books.delete(nb, remoteDeleted = true)
        cloud.api.delete("/api/v1/notebooks-trash/$rid")

        val r = CloudSync.restoreTrash(cloud, store, Trash(store).list().single()) as Trash.Restored.Book
        assertNotEquals(nb.id, r.notebook.id); assertNull(CloudLink.load(store, r.notebook.id))
        val again = CloudSync.publish(cloud, store, books, r.notebook)
        assertNotEquals(rid, again.remoteId); assertEquals(1, remotePages(again.remoteId).size)
    }

    @Test fun deletingForGoodAlsoClearsTheServerTrash() = runBlocking<Unit> {
        val gone = book("Selesai", 1); val kept = book("Masih di cloud", 1)
        val rid = CloudSync.publish(cloud, store, books, gone).remoteId; val rid2 = CloudSync.publish(cloud, store, books, kept).remoteId
        cloud.deleteRemote(rid)
        books.delete(gone, remoteDeleted = true)
        books.delete(kept) // hanya dari perangkat ini
        suspend fun serverTrash() = cloud.api.get("/api/v1/notebooks-trash").getJSONArray("data").objects().map { it.getString("id") }
        assertEquals(listOf(rid), serverTrash())

        // Tanpa server: perangkat tetap bersih, dan pemanggilnya tahu salinan cloud masih ada.
        val items = Trash(store).list()
        assertFalse(CloudSync.removeTrash(null, store, items.filter { it.remoteDeleted }))
        assertEquals(1, Trash(store).list().size); assertEquals(listOf(rid), serverTrash())

        assertTrue(CloudSync.removeTrash(cloud, store, items))
        assertTrue(Trash(store).list().isEmpty()); assertTrue(serverTrash().isEmpty())
        assertTrue(cloud.listRemote().any { it.id == rid2 })
        assertTrue(CloudSync.removeTrash(cloud, store, items)) // sudah tidak ada di server
    }

    @Test fun signedOutRestoreDoesNotCollideWithTheServerTrashLater() = runBlocking<Unit> {
        val nb = book("Kimia", 1)
        val rid = CloudSync.publish(cloud, store, books, nb).remoteId
        cloud.deleteRemote(rid)
        books.delete(nb, remoteDeleted = true)
        val r = CloudSync.restoreTrash(null, store, Trash(store).list().single()) as Trash.Restored.Book
        // Buku lama masih ada di Sampah server; unggahan baru tidak boleh bentrok dengannya.
        assertNotEquals(rid, CloudSync.publish(cloud, store, books, r.notebook).remoteId)
    }

    @Test fun pagesAddedWhileTheBookIsClosedReachTheServer() = runBlocking<Unit> {
        val shared = book("Bersama", 3)
        val rid = CloudSync.publish(cloud, store, books, shared).remoteId
        val other = book("Lain", 2)
        // Disalin dari buku lain.
        val target = PageTransfer.copy(store, books, other, other.pages, books.load(shared.id))
        assertEquals(2, CloudSync.pushNewPages(cloud, store, books, shared.id))
        assertEquals(target.pages, remotePages(rid).map { it.optString("client_ref") })
        assertEquals(0, CloudSync.pushNewPages(cloud, store, books, shared.id))

        // Halaman kedua dihapus (di sini dan di server), lalu dipulihkan: kembali di posisi kedua dengan isinya.
        val gone = target.pages[1]
        val link = CloudLink.load(store, shared.id)!!
        books.deletePages(target, listOf(gone))
        cloud.api.delete("/api/v1/notebooks/$rid/pages/${link.pages.remove(gone)}")
        CloudLink.save(store, shared.id, link)
        val item = Trash(store).list().single { it.kind == TrashKind.PAGE }
        val back = CloudSync.restoreTrash(cloud, store, item) as Trash.Restored.Page
        assertNotEquals(gone, back.pageId)
        assertEquals(1, CloudSync.pushNewPages(cloud, store, books, shared.id))
        val remote = remotePages(rid)
        assertEquals(books.load(shared.id).pages, remote.map { it.optString("client_ref") })
        assertEquals(back.pageId, remote[1].optString("client_ref"))
        assertFalse(remote[1].isNull("snapshot"))
    }
}
