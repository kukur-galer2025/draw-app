package com.drawpaint.app.notes

import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.SaveQueue
import com.drawpaint.app.data.cloud.PageArchive
import com.drawpaint.app.engine.BrushPresets
import com.drawpaint.app.engine.LayerMeta
import com.drawpaint.app.engine.LayerType
import com.drawpaint.app.engine.SaveData
import com.drawpaint.app.engine.VectorStroke
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/** Simpanan yang berdekatan tidak boleh tertukar atau tercampur: dari situ goresan bisa hilang. */
class SaveSafetyTest {
    private lateinit var base: File
    private lateinit var store: ArtworkStore

    @Before fun setUp() {
        base = File.createTempFile("save", "").also { it.delete(); it.mkdirs() }
        store = ArtworkStore(File(base, "artworks").apply { mkdirs() })
    }

    @After fun tearDown() { base.deleteRecursively() }

    @Test fun savesFinishInTheOrderTheyWereSent() = runBlocking {
        val queue = SaveQueue(CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, _ -> }))
        val done = Collections.synchronizedList(ArrayList<Int>())
        // Yang pertama paling lama, dan satu gagal: urutannya tetap, dan yang berikutnya tetap jalan.
        val jobs = (0 until 20).map { i -> queue.submit { delay((20 - i).toLong()); if (i == 7) error("disk penuh"); done.add(i) } }
        jobs.forEach { it.join() }
        assertEquals((0 until 20).filter { it != 7 }, done.toList())
    }

    @Test fun readersNeverSeeHalfASave() {
        val id = store.create("Halaman", 512, 512)
        val layers = listOf("a", "b", "c", "d").map { LayerMeta(it, it, true, 1f, false, LayerType.VECTOR) }
        fun save(n: Int) {
            val strokes = List(n) { VectorStroke(BrushPresets.notePen, FloatArray(100) { n.toFloat() }, n.toLong()) }
            store.save(id, SaveData(layers, "a", emptyList(), null, vectors = layers.associate { it.id to strokes }))
        }
        save(1)
        // Jumlah goresan di keempat layer selalu sama, siapa pun yang membaca dan kapan pun.
        val problem = AtomicReference<String?>(null)
        val running = AtomicBoolean(true)
        fun check(from: String, s: ArtworkStore, page: String) {
            val counts = s.load(page).vectors.values.map { it.size }.toSet()
            if (counts.size != 1) problem.compareAndSet(null, "$from: $counts")
        }
        val readers = listOf(
            thread { while (running.get()) runCatching { check("muat", ArtworkStore(store.root), id) }.onFailure { problem.compareAndSet(null, "muat: $it") } },
            thread {
                val zip = File(base, "salinan.zip")
                val copy = store.create("Salinan", 512, 512)
                while (running.get()) runCatching { PageArchive.zip(store, id, zip); PageArchive.restore(store, copy, zip); check("salin", store, copy) }
                    .onFailure { problem.compareAndSet(null, "salin: $it") }
            },
        )
        for (n in 2..80) save(n)
        running.set(false)
        readers.forEach { it.join() }
        assertEquals(null, problem.get())
        assertTrue(store.load(id).vectors.values.all { it.size == 80 })
    }
}
