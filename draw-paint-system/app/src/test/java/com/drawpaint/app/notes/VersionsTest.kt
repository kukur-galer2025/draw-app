package com.drawpaint.app.notes

import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.Backup
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.data.PaperSpec
import com.drawpaint.app.data.StorageUsage
import com.drawpaint.app.data.cloud.PageArchive
import com.drawpaint.app.engine.SaveData
import com.drawpaint.app.engine.TileData
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.random.Random

class VersionsTest {
    private lateinit var base: File
    private lateinit var store: ArtworkStore
    private lateinit var id: String

    @Before fun setUp() {
        base = File.createTempFile("versi", "").also { it.delete(); it.mkdirs() }
        store = ArtworkStore(File(base, "artworks").apply { mkdirs() })
        id = store.create("Sketsa", 100, 100)
    }

    @After fun tearDown() { base.deleteRecursively() }

    /** Isi satu-satunya tile dengan [value], seperti penyimpanan editor. */
    private fun paint(value: Int) {
        Thread.sleep(3)
        val meta = store.load(id).meta
        store.save(id, SaveData(meta.layers, meta.activeLayerId, listOf(TileData(meta.layers[0].id, 0, 0, ByteArray(100 * 100 * 4) { value.toByte() })), null))
    }

    private fun shade() = store.load(id).tiles.single().pixels!![0].toInt()
    private fun version(auto: Boolean): String? { Thread.sleep(3); return store.createVersion(id, auto = auto) }

    @Test fun openingWithoutAChangeAddsNoVersion() {
        assertNull("kanvas kosong", version(auto = true))
        paint(1)
        assertNotNull(version(auto = true))
        assertNull("dibuka lagi tanpa perubahan", version(auto = true))
        assertEquals(1, store.listVersions(id).size)
        paint(2)
        assertNotNull(version(auto = true))
        assertEquals(2, store.listVersions(id).size)
        assertTrue(store.listVersions(id).all { it.auto && it.label.isEmpty() })
    }

    @Test fun aVersionTheUserAskedForIsAlwaysSaved() {
        paint(1)
        assertNotNull(version(auto = false))
        assertNotNull(version(auto = false))
        assertNull("isinya sama dengan yang disimpan pengguna", version(auto = true))
        assertFalse(store.listVersions(id).any { it.auto })
    }

    @Test fun restoringKeepsWhatWasThereBeforeOnce() {
        paint(1)
        val first = version(auto = true)!!
        paint(2)
        Thread.sleep(3)
        store.restoreVersion(id, first)
        assertEquals(1, shade())
        val list = store.listVersions(id)
        assertEquals("keadaan sebelum dipulihkan disimpan sekali", listOf("Sebelum dipulihkan", ""), list.map { it.label })
        Thread.sleep(3)
        store.restoreVersion(id, list[0].id)
        assertEquals(2, shade())
    }

    @Test fun onlyTheNewestAutomaticVersionsAreKept() {
        paint(1)
        val mine = version(auto = false)!!
        repeat(23) { paint(it + 2); version(auto = true) }
        val list = store.listVersions(id)
        assertEquals(20, list.count { it.auto })
        assertTrue("yang disimpan pengguna tidak dihapus", list.any { it.id == mine })
    }

    @Test fun restoringKeepsTheNewNameAndFailsForAVersionThatIsGone() {
        paint(1)
        val first = version(auto = true)!!
        store.rename(id, "Nama baru")
        paint(2)
        store.restoreVersion(id, first)
        assertEquals("Nama baru", store.meta(id).name)
        assertThrows(IllegalStateException::class.java) { store.restoreVersion(id, "123") }
        assertEquals("isinya tidak berubah", 1, shade())
    }

    // ---------------------------------------------------------------- halaman buku

    /** Jadikan [id] halaman buku; kembalikan bukunya. */
    private fun asPage() = NotebookStore(store).let { books ->
        val nb = books.createEmpty("Buku", PaperSpec())
        File(store.dir(id), ArtworkStore.PAGE_MARK).writeText(nb.id)
        nb.copy(pages = listOf(id)).also(books::save).let { books.load(nb.id) }
    }

    /** Seolah-olah isinya terakhir diubah [days] hari yang lalu. */
    private fun age(days: Int): Long {
        val f = File(store.dir(id), "meta.json")
        val at = System.currentTimeMillis() - days * 24L * 3600 * 1000
        f.writeText(JSONObject(f.readText()).put("updatedAt", at).toString())
        return at
    }

    @Test fun aPageKeepsWhatItHeldOnAnEarlierDay() {
        asPage()
        age(1); paint(1)
        assertTrue("halaman yang masih kosong", store.listVersions(id).isEmpty())
        paint(2)
        assertTrue("diubah lagi di hari yang sama", store.listVersions(id).isEmpty())
        val yesterday = age(1)
        paint(3); paint(4)
        val kept = store.listVersions(id).single()
        assertTrue(kept.auto)
        assertEquals("waktu isinya terakhir diubah", yesterday, kept.at)
        store.restoreVersion(id, kept.id)
        assertEquals(2, shade())
        assertEquals("isi sebelum dipulihkan juga disimpan", listOf(false, true), store.listVersions(id).map { it.auto })
    }

    @Test fun aPageKeepsFewAutomaticVersionsAndABigOneOnlyOne() {
        asPage()
        paint(1)
        val mine = version(auto = false)!!
        for (day in 9 downTo 2) { age(day); paint(day) }
        assertEquals(3, store.listVersions(id).count { it.auto })
        File(store.dir(id), "layers/${store.meta(id).layers[0].id}/foto.img").writeBytes(Random(1).nextBytes(5 * 1024 * 1024))
        age(1); paint(20)
        assertEquals("halaman besar", 1, store.listVersions(id).count { it.auto })
        assertTrue(store.listVersions(id).any { it.id == mine })
    }

    @Test fun aFriendsChangeAlsoLeavesYesterdaysPageBehind() {
        asPage()
        paint(1)
        val friend = store.duplicate(id)
        store.save(friend, SaveData(store.meta(friend).layers, store.meta(friend).activeLayerId, listOf(TileData(store.meta(friend).layers[0].id, 0, 0, ByteArray(100 * 100 * 4) { 7 })), null))
        val zip = File(base, "kiriman.zip").also { PageArchive.zip(store, friend, it) }
        age(1)
        PageArchive.restore(store, id, zip)
        assertEquals(7, shade())
        store.restoreVersion(id, store.listVersions(id).single().id)
        assertEquals(1, shade())
    }

    @Test fun anOldPageOpensAsANewPageRightAfterIt() {
        val second = store.create("Halaman 2", 100, 100)
        val nb = asPage().let { b -> b.copy(pages = listOf(id, second)).also(NotebookStore(store)::save) }
        paint(1); age(1); paint(2)
        File(store.dir(id), "remote_ops.jsonl").writeText("{}")
        val (changed, copy) = NotebookStore(store).insertVersion(nb, id, store.listVersions(id).single().id)
        assertEquals(listOf(id, copy, second), changed.pages)
        assertEquals(1, store.load(copy).tiles.single().pixels!![0].toInt())
        assertEquals("aslinya tidak berubah", 2, shade())
        assertEquals("tetap halaman buku yang sama", nb.id, File(store.dir(copy), ArtworkStore.PAGE_MARK).readText())
        assertTrue(store.listVersions(copy).isEmpty())
        assertFalse("tulisan teman yang belum masuk bukan bagian dari isi lama", File(store.dir(copy), "remote_ops.jsonl").exists())
    }

    @Test fun automaticVersionsCanBeClearedAndAreLeftOutOfABackup() {
        paint(1)
        val mine = version(auto = false)!!
        paint(2)
        version(auto = true)
        val zip = ByteArrayOutputStream().also { Backup.write(store, it) }.toByteArray()
        val other = ArtworkStore(File(base, "lain").apply { mkdirs() })
        Backup.restore(other, ByteArrayInputStream(zip))
        assertEquals(listOf(mine), other.listVersions(other.list().single().id).map { it.id })

        val cache = File(base, "cache").apply { mkdirs() }
        assertTrue(StorageUsage.measure(store, cache).let { it.autoVersions > 0 && it.autoVersions < it[StorageUsage.Kind.VERSIONS] })
        store.clearAutoVersions()
        assertEquals(listOf(mine), store.listVersions(id).map { it.id })
        assertEquals(0, StorageUsage.measure(store, cache).autoVersions)
        assertEquals(2, shade())
    }

    /** Aplikasi mati atau penyimpanan penuh saat versinya disalin. */
    @Test fun aHalfCopiedVersionIsNeverOffered() {
        paint(1)
        File(store.dir(id), "versions/baru.tmp").mkdirs()
        File(store.dir(id), "meta.json").copyTo(File(store.dir(id), "versions/baru.tmp/meta.json"))
        assertTrue(store.listVersions(id).isEmpty())
        assertNotNull(version(auto = true))
        assertEquals(1, store.listVersions(id).size)
        assertFalse(File(store.dir(id), "versions/baru.tmp").exists())
    }
}
