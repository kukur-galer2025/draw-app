package com.drawpaint.app.cloud

import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.PaperSpec
import com.drawpaint.app.data.Recording
import com.drawpaint.app.data.cloud.CloudLink
import com.drawpaint.app.data.cloud.CloudRole
import com.drawpaint.app.data.cloud.CloudSync
import com.drawpaint.app.data.cloud.SyncTurn
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections

class SyncTurnTest {
    private fun run(block: suspend kotlinx.coroutines.CoroutineScope.() -> Unit) = runBlocking { withTimeout(5_000) { block() } }

    @Test fun openingABookStopsWhatRunsInTheBackground() = run {
        val log = Collections.synchronizedList(ArrayList<String>())
        val started = CompletableDeferred<Unit>()
        val background = async(Dispatchers.Default) {
            SyncTurn.inBackground("a") { started.complete(Unit); try { awaitCancellation() } finally { log.add("latar berhenti") } }
        }
        started.await()
        assertFalse(SyncTurn.wanted("a"))
        SyncTurn.want("a")
        assertTrue("isi halaman tidak boleh diganti lagi dari latar", SyncTurn.wanted("a"))
        SyncTurn.take("a"); log.add("editor mulai")
        assertEquals(listOf("latar berhenti", "editor mulai"), log)
        assertTrue(background.await())
        assertFalse(SyncTurn.wanted("a"))
        SyncTurn.leave("a")
        var ran = false
        assertTrue("sesudah ditutup, latar boleh lagi", SyncTurn.inBackground("a") { ran = true })
        assertTrue(ran)
    }

    @Test fun nothingStartsInTheBackgroundOnceTheBookIsWanted() = run {
        SyncTurn.want("b")
        var ran = false
        assertFalse(SyncTurn.inBackground("b") { ran = true })
        SyncTurn.take("b")
        // Yang memegang giliran baru saja menutup bukunya, tetapi sudah ada yang membukanya lagi.
        SyncTurn.want("b")
        SyncTurn.yielding("b", 10_000) { ran = true }
        assertFalse(ran)
        SyncTurn.leave("b"); SyncTurn.take("b"); SyncTurn.leave("b")
    }

    @Test fun otherBooksAreNotHeldUpAndTimeIsLimited() = run {
        SyncTurn.want("c"); SyncTurn.take("c")
        assertTrue(SyncTurn.inBackground("d") {})
        SyncTurn.yielding("c", 50) { awaitCancellation() }
        SyncTurn.leave("c")
    }

    @Test fun aFailureInTheBackgroundGivesTheTurnBack() = run {
        val error = runCatching { SyncTurn.inBackground("e") { error("putus") } }.exceptionOrNull()
        assertEquals("putus", error?.message)
        assertTrue(SyncTurn.inBackground("e") {})
    }

    @Test fun theLinkRemembersWhatWasNotSentYet() {
        val link = CloudLink("remote", CloudRole.EDITOR, appliedSeq = 7).also {
            it.pages["p1"] = "r1"; it.unsent += listOf("p1", "p2"); it.sending("p1", "asset"); it.titles["rec"] = "Rapat"; it.previews["p1"] = 5L
            it.outbox.add(JSONObject().put("client_op_id", "x"))
        }
        val back = CloudLink.fromJson(JSONObject(link.toJson().toString()))
        assertEquals(setOf("p1", "p2"), back.unsent)
        assertTrue(back.isOurs("p1", "asset")); assertFalse(back.isOurs("p2", "asset"))
        assertEquals("Rapat", back.titles["rec"]); assertEquals(5L, back.previews["p1"]); assertEquals(7L, back.appliedSeq)
        assertEquals("r1", back.remotePage("p1")); assertEquals(1, back.outbox.size)
        assertTrue("sambungan dari versi lama", CloudLink.fromJson(JSONObject("""{"remoteId":"r"}""")).unsent.isEmpty())
    }

    @Test fun aBookIsBusyWhileItsEditorHasTheTurn() = run {
        assertFalse(SyncTurn.busy("sibuk"))
        SyncTurn.want("sibuk"); assertTrue(SyncTurn.busy("sibuk"))
        SyncTurn.take("sibuk"); assertTrue(SyncTurn.busy("sibuk"))
        SyncTurn.leave("sibuk"); assertFalse(SyncTurn.busy("sibuk"))
    }

    @Test fun onlyFinishedRecordingsMissingOnTheServerAreSent() {
        fun rec(id: String, ms: Long = 5_000) = Recording(id, "Rekaman $id", 0, ms)
        val nb = Notebook("nb", "Buku", PaperSpec(), listOf("p1"), 0, 0, listOf(rec("terkirim"), rec("baru"), rec("berjalan"), rec("sebagian"), rec("kosong", 0), rec("hilang")))
        val link = CloudLink("r1", CloudRole.OWNER).apply { recordings["terkirim"] = "s1"; recordings["sebagian"] = "s2"; live["sebagian"] = JSONObject() }
        fun waiting(l: CloudLink) = CloudSync.unsentSound(l, nb, running = "berjalan") { it.id != "hilang" }.map { it.id }
        assertEquals(listOf("baru", "sebagian"), waiting(link))
        assertEquals("yang hanya melihat tidak mengirim apa pun", emptyList<String>(), waiting(CloudLink("r1", CloudRole.VIEWER)))
    }
}
