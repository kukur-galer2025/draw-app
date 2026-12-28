package com.drawpaint.app.cloud

import org.junit.Assert.assertNull
import com.drawpaint.app.engine.QuarterTurn
import com.drawpaint.app.data.cloud.turnedFrom
import com.drawpaint.app.data.cloud.turnOf
import com.drawpaint.app.data.Tapes
import com.drawpaint.app.data.Tape
import com.drawpaint.app.data.PageTurn
import com.drawpaint.app.data.OutlineEntry
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.StudyDay
import com.drawpaint.app.data.StudyStats
import com.drawpaint.app.data.cloud.AlertKind
import com.drawpaint.app.data.cloud.Alerts
import com.drawpaint.app.data.Exam
import com.drawpaint.app.data.Flashcards
import com.drawpaint.app.data.Grade
import com.drawpaint.app.data.PageTemplates
import com.drawpaint.app.data.PaperSpec
import com.drawpaint.app.data.cloud.StudyData
import com.drawpaint.app.data.cloud.StudySync
import com.drawpaint.app.data.cloud.TemplateSync
import java.time.LocalDate
import com.drawpaint.app.data.Transcript
import com.drawpaint.app.data.TranscriptSegment
import com.drawpaint.app.data.TextLine
import com.drawpaint.app.data.cloud.PagePreview
import com.drawpaint.app.data.cloud.Viewing
import com.drawpaint.app.data.cloud.AccountStore
import com.drawpaint.app.data.cloud.ApiException
import com.drawpaint.app.data.cloud.Cloud
import com.drawpaint.app.data.cloud.CloudRole
import com.drawpaint.app.data.cloud.CloudLink
import com.drawpaint.app.data.cloud.ShelfSync
import com.drawpaint.app.data.cloud.TabSync
import com.drawpaint.app.data.cloud.CloudSync
import com.drawpaint.app.data.cloud.CloudUser
import com.drawpaint.app.data.cloud.Comments
import com.drawpaint.app.data.cloud.DocImport
import com.drawpaint.app.data.cloud.DocImportException
import com.drawpaint.app.data.cloud.InkOps
import com.drawpaint.app.data.cloud.NoteComment
import com.drawpaint.app.data.cloud.RealtimeClient
import com.drawpaint.app.data.cloud.StrokeCodec
import com.drawpaint.app.data.cloud.objects
import com.drawpaint.app.engine.BrushPresets
import com.drawpaint.app.engine.InkChange
import com.drawpaint.app.engine.InkCut
import com.drawpaint.app.engine.InkHit
import com.drawpaint.app.engine.StampList
import com.drawpaint.app.engine.Stroke
import com.drawpaint.app.engine.StrokeBuilder
import com.drawpaint.app.engine.StrokeKey
import com.drawpaint.app.engine.VectorStroke
import com.drawpaint.app.ui.inviteTokenFrom
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Akun di memori untuk test. */
class MemoryAccount(override var server: String) : AccountStore {
    private val _user = MutableStateFlow<CloudUser?>(null)
    override val user: StateFlow<CloudUser?> = _user
    override var token: String? = null
    override var autoSync = true
    override var ignored: Set<String> = emptySet()
    override var localOnly: Set<String> = emptySet()
    override fun signIn(token: String, user: CloudUser) { this.token = token; _user.value = user }
    override fun update(user: CloudUser) { _user.value = user }
    override fun signOut() { token = null; _user.value = null }
}

/**
 * Klien Android (Cloud, CloudApi, RealtimeClient, StrokeCodec, CloudSync.forEachOp) melawan server Laravel + Reverb asli.
 * Jalan hanya bila DRAWPAINT_SERVER diisi, mis. http://127.0.0.1:8000.
 */
class ServerIntegrationTest {
    private val server = System.getenv("DRAWPAINT_SERVER")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val clients = ArrayList<RealtimeClient>()

    @Before fun needsServer() = assumeTrue("DRAWPAINT_SERVER tidak diisi", !server.isNullOrBlank())

    @After fun cleanup() {
        clients.forEach { it.disconnect() }
        scope.cancel()
    }

    private suspend fun newUser(name: String): Cloud {
        val c = Cloud(MemoryAccount(server!!))
        val email = "${name.lowercase().replace(" ", "")}-${UUID.randomUUID().toString().take(8)}@test.local"
        val u = c.registerPatiently(name, email, "rahasia-123456")
        assertEquals(name, u.name)
        assertNotNull(c.account.token)
        return c
    }

    private fun stroke(): Stroke {
        val brush = BrushPresets.notePen
        val b = StrokeBuilder(brush, 42L)
        val stamps = StampList()
        val n = 80
        val pts = FloatArray(n * Stroke.POINT_STRIDE)
        for (i in 0 until n) {
            val x = 50f + i * 4f; val y = 200f + (i % 7) * 2f; val p = 0.5f
            pts[i * 5] = x; pts[i * 5 + 1] = y; pts[i * 5 + 2] = p
            b.addPoint(x, y, p, stamps)
        }
        b.finish(stamps)
        return Stroke("ink", brush, stamps, pts, false, 42L)
    }

    /** Sambungkan websocket dan kumpulkan event dari satu channel. */
    private suspend fun listen(c: Cloud, channel: String): Pair<RealtimeClient, Channel<Pair<String, JSONObject?>>> {
        val rt = RealtimeClient(c.api, c.realtime(), scope)
        clients.add(rt)
        val events = Channel<Pair<String, JSONObject?>>(Channel.UNLIMITED)
        rt.subscribe(channel) { e, d -> events.trySend(e to d) }
        rt.connect()
        withTimeout(10_000) { rt.connected.first { it } }
        return rt to events
    }

    private suspend fun Channel<Pair<String, JSONObject?>>.await(event: String, match: (JSONObject?) -> Boolean = { true }): JSONObject? =
        withTimeout(10_000) {
            while (true) {
                val (e, d) = receive()
                if (e == event && match(d)) return@withTimeout d
                if (e == "drawpaint:subscription_error") fail("Gagal berlangganan: $d")
            }
            @Suppress("UNREACHABLE_CODE") null
        }

    @Test fun collaborationRoundTrip() = runBlocking {
        val a = newUser("Alya")
        val b = newUser("Bima")

        // 1. A menerbitkan buku + satu halaman (seperti CloudSync.publish).
        val nb = a.api.post("/api/v1/notebooks", JSONObject().put("title", "Kalkulus").put("client_ref", "nb_local_1")
            .put("paper", JSONObject().put("size", "A4")).put("pages", 0)).getJSONObject("data")
        val nbId = nb.getString("id")
        assertEquals("owner", nb.getString("role"))
        // Idempoten lewat client_ref.
        val again = a.api.post("/api/v1/notebooks", JSONObject().put("title", "Kalkulus").put("client_ref", "nb_local_1").put("pages", 0))
        assertEquals(nbId, again.getJSONObject("data").getString("id"))
        val page = a.api.post("/api/v1/notebooks/$nbId/pages", JSONObject().put("client_ref", "page_local_1").put("position", 0))
            .getJSONObject("data").getString("id")

        // 2. Undangan: buat, pratinjau, terima.
        val inv = a.createInvite(nbId, CloudRole.EDITOR, 7, null)
        val token = inviteTokenFrom(inv.url)
        assertNotNull("url undangan: ${inv.url}", token)
        val preview = b.previewInvite(token!!)
        assertEquals("active", preview.status)
        assertEquals("Kalkulus", preview.title)
        assertEquals("Alya", preview.ownerName)
        assertEquals(CloudRole.EDITOR, preview.role)
        assertEquals(nbId, b.acceptInvite(token))
        assertEquals(1, a.invites(nbId).size)

        // 3. Daftar buku & anggota.
        val remote = b.listRemote().first { it.id == nbId }
        assertEquals(CloudRole.EDITOR, remote.role)
        assertEquals(2, remote.membersCount)
        assertEquals(setOf("Alya", "Bima"), a.members(nbId).map { it.name }.toSet())

        // 4. Realtime: kedua perangkat bergabung di presence channel buku.
        val channel = "presence-notebook.$nbId"
        val (rtB, evB) = listen(b, channel)
        val sub = evB.await("pusher_internal:subscription_succeeded")
        assertTrue("presence: $sub", sub!!.getJSONObject("presence").getInt("count") >= 1)
        val (rtA, _) = listen(a, channel)
        val joined = evB.await("pusher_internal:member_added")
        assertEquals("Alya", joined!!.getJSONObject("user_info").getString("name"))

        // 5. A mengirim goresan -> B menerima op inline yang bisa didekode.
        val s = stroke()
        val opId = UUID.randomUUID().toString()
        val res = a.api.post("/api/v1/notebooks/$nbId/ops", JSONObject().put("ops", JSONArray().put(JSONObject()
            .put("client_op_id", opId).put("type", "stroke.add").put("page_id", page)
            .put("payload", StrokeCodec.encode(s, "Tinta")))), rtA.socketId.value)
        val seq = res.getJSONArray("results").getJSONObject(0).getLong("seq")
        assertEquals(1L, seq)
        val ev = evB.await("ops.appended")!!
        assertEquals(1L, ev.getLong("from_seq"))
        val op = ev.getJSONArray("ops").getJSONObject(0)
        assertEquals(page, op.getString("page_id"))
        assertEquals(opId, op.getString("client_op_id"))
        val decoded = StrokeCodec.decode(op.getJSONObject("payload"))!!
        assertEquals(s.brush, decoded.brush)
        assertEquals(80 * 3, decoded.points.size)

        // Kirim ulang op yang sama: idempoten, tidak menambah seq.
        val dup = a.api.post("/api/v1/notebooks/$nbId/ops", JSONObject().put("ops", JSONArray().put(JSONObject()
            .put("client_op_id", opId).put("type", "stroke.add").put("page_id", page)
            .put("payload", StrokeCodec.encode(s, "Tinta")))))
        assertTrue(dup.getJSONArray("results").getJSONObject(0).optBoolean("duplicate"))

        // 6. B mengejar op lewat HTTP (dipakai saat offline lalu online lagi).
        val pulled = ArrayList<JSONObject>()
        CloudSync.forEachOp(b, nbId, 0, 10, null) { pulled.add(it) }
        assertEquals(listOf(1L), pulled.map { it.getLong("seq") })
        val list = b.api.get("/api/v1/notebooks/$nbId/ops", mapOf("after" to 0, "limit" to 500))
        assertEquals(1, list.getJSONArray("ops").length())

        // 7. Snapshot halaman: unggah zip, kolaborator diberi tahu.
        val zip = File.createTempFile("snap", ".zip")
        ZipOutputStream(zip.outputStream()).use { z ->
            z.putNextEntry(ZipEntry("meta.json")); z.write("""{"name":"hal 1"}""".toByteArray()); z.closeEntry()
        }
        val asset = a.api.uploadAsset(nbId, zip, "snapshot", "application/zip", rtA.socketId.value)
        a.api.post("/api/v1/notebooks/$nbId/pages/$page/snapshots", JSONObject().put("asset_id", asset.getString("id")).put("seq", 1),
            rtA.socketId.value)
        val snapEv = evB.await("notebook.changed") { it?.optString("kind") == "snapshot.created" }!!
        assertEquals(page, snapEv.getJSONObject("data").getString("page_id"))
        val pages = b.api.get("/api/v1/notebooks/$nbId/pages").getJSONArray("data").objects()
        assertEquals(asset.getString("id"), pages.first().getJSONObject("snapshot").getString("asset_id"))
        val down = File.createTempFile("down", ".zip")
        b.api.download("/api/v1/notebooks/$nbId/assets/${asset.getString("id")}/download", down)
        assertTrue(zip.readBytes().contentEquals(down.readBytes()))
        zip.delete(); down.delete()

        // 8. Ganti judul (dengan versi) -> kolaborator diberi tahu.
        a.renameRemote(nbId, "Kalkulus II")
        evB.await("notebook.changed") { it?.optString("kind") == "notebook.updated" }
        assertEquals("Kalkulus II", b.listRemote().first { it.id == nbId }.title)

        // 9. B dijadikan pelihat: tidak boleh mengirim goresan lagi.
        val bId = b.account.user.value!!.id
        a.setRole(nbId, bId, CloudRole.VIEWER)
        try {
            b.api.post("/api/v1/notebooks/$nbId/ops", JSONObject().put("ops", JSONArray().put(JSONObject()
                .put("client_op_id", UUID.randomUUID().toString()).put("type", "stroke.add").put("page_id", page)
                .put("payload", StrokeCodec.encode(s, "Tinta")))))
            fail("Pelihat seharusnya ditolak")
        } catch (e: ApiException) {
            assertEquals(403, e.status)
        }

        // 10. B keluar, A menghapus buku.
        b.leave(nbId)
        assertTrue(b.listRemote().none { it.id == nbId })
        a.deleteRemote(nbId)
        try { a.api.get("/api/v1/notebooks/$nbId"); fail("Buku seharusnya sudah dihapus") } catch (e: ApiException) {
            assertTrue(e.status == 404 || e.status == 410)
        }
        rtB.disconnect(); rtA.disconnect()
    }

    private suspend fun sharedNotebook(a: Cloud, b: Cloud): Pair<String, String> {
        val nbId = a.api.post("/api/v1/notebooks", JSONObject().put("title", "Biologi").put("pages", 0))
            .getJSONObject("data").getString("id")
        val page = a.api.post("/api/v1/notebooks/$nbId/pages", JSONObject().put("position", 0)).getJSONObject("data").getString("id")
        b.acceptInvite(inviteTokenFrom(a.createInvite(nbId, CloudRole.EDITOR, 7, null).url)!!)
        return nbId to page
    }

    private fun zipFile(tag: String): File {
        val f = File.createTempFile("snap_$tag", ".zip")
        ZipOutputStream(f.outputStream()).use { z ->
            z.putNextEntry(ZipEntry("meta.json")); z.write("""{"tag":"$tag"}""".toByteArray()); z.closeEntry()
        }
        return f
    }

    @Test fun erasingPartOfAStrokeReachesTheCollaborator() = runBlocking<Unit> {
        val a = newUser("Alya"); val b = newUser("Bima")
        val (nbId, page) = sharedNotebook(a, b)
        val (_, events) = listen(b, "presence-notebook.$nbId")
        events.await("pusher_internal:subscription_succeeded")

        /** Yang dilakukan perangkat penerima: tambah atau buang goresan sesuai op-nya. */
        fun apply(ink: MutableList<VectorStroke>, op: JSONObject) {
            val payload = op.getJSONObject("payload")
            when (op.getString("type")) {
                InkOps.ADD -> StrokeCodec.decode(payload)!!.let { d ->
                    ink.add(VectorStroke(d.brush, FloatArray(d.points.size / 3 * Stroke.POINT_STRIDE) { i ->
                        if (i % Stroke.POINT_STRIDE < 3) d.points[i / Stroke.POINT_STRIDE * 3 + i % Stroke.POINT_STRIDE] else 0f
                    }, d.seed, false))
                }
                InkOps.REMOVE -> StrokeCodec.decodeRemoval(payload)!!.let { r -> ink.removeAll { s -> r.keys.any { it.matches(s) } } }
            }
        }
        suspend fun send(change: InkChange) = a.api.post("/api/v1/notebooks/$nbId/ops", JSONObject().put("ops", JSONArray().apply {
            InkOps.encode(change).forEach { (type, payload) ->
                put(JSONObject().put("client_op_id", UUID.randomUUID().toString()).put("type", type).put("page_id", page).put("payload", payload))
            }
        }))
        fun row(y: Float, seed: Long) = VectorStroke(BrushPresets.notePen, FloatArray(60 * Stroke.POINT_STRIDE) { i ->
            when (i % Stroke.POINT_STRIDE) { 0 -> 50f + i / Stroke.POINT_STRIDE * 5f; 1 -> y; 2 -> 0.5f; else -> 0f }
        }, seed, false)

        val top = row(100f, 1L); val bottom = row(200f, 2L)
        send(InkChange("tinta-a", "Tinta", emptyList(), listOf(top, bottom)))
        val parts = InkCut.cut(bottom, 200f, 200f, 200f, 200f, 12f)!!
        assertEquals(2, parts.size)
        send(InkChange("tinta-a", "Tinta", listOf(bottom), parts))

        // Lewat realtime: goresan atas utuh, goresan bawah tinggal dua potong.
        val live = ArrayList<VectorStroke>()
        withTimeout(10_000) { while (live.size != 3) events.await("ops.appended")!!.getJSONArray("ops").objects().forEach { apply(live, it) } }
        // Lewat HTTP, untuk perangkat yang tadinya offline.
        val late = ArrayList<VectorStroke>()
        CloudSync.forEachOp(b, nbId, 0, 100, page) { apply(late, it) }
        for (ink in listOf(live, late)) {
            assertEquals(listOf(1L, 2L, 2L), ink.map { it.seed })
            assertTrue(StrokeKey.of(top)!!.matches(ink[0]))
            assertEquals(parts.map { it.points.size }, ink.drop(1).map { it.points.size })
            assertTrue(ink.drop(1).none { InkHit.touches(it, 200f, 200f, 200f, 200f, 8f) })
        }
    }

    @Test fun longRecordingSyncsToCollaborator() = runBlocking<Unit> {
        val a = newUser("Citra")
        val b = newUser("Dodi")
        val (nbId, page) = sharedNotebook(a, b)

        // Rekaman > batas upload langsung (19 MB): harus lewat upload per potongan.
        val audio = File.createTempFile("kuliah", ".aac")
        val dest = File.createTempFile("unduh", ".aac")
        try {
            val rnd = java.util.Random(7)
            audio.outputStream().buffered().use { out ->
                val buf = ByteArray(1024 * 1024)
                repeat(21) { rnd.nextBytes(buf); out.write(buf) }
            }
            val asset = a.api.uploadFile(nbId, audio, "audio", "audio/aac")
            assertEquals(audio.length(), asset.getLong("size"))

            val marks = JSONArray().put(JSONObject().put("page_id", page).put("t", 1500).put("bounds", JSONArray(listOf(10, 20, 110, 60))))
            val rec = a.api.post("/api/v1/notebooks/$nbId/recordings", JSONObject().put("title", "Kuliah 1")
                .put("client_ref", "1734900000000").put("duration_ms", 3_600_000).put("asset_id", asset.getString("id"))
                .put("marks", marks)).getJSONObject("data")

            // Kolaborator melihat rekaman, mengunduh audionya utuh, dan mendapat tanda waktunya.
            val list = b.api.get("/api/v1/notebooks/$nbId/recordings").getJSONArray("data").objects()
            assertEquals(listOf(rec.getString("id")), list.map { it.getString("id") })
            b.api.download("/api/v1/notebooks/$nbId/assets/${list[0].getString("asset_id")}/download", dest)
            assertTrue(audio.readBytes().contentEquals(dest.readBytes()))
            val shown = b.api.get("/api/v1/notebooks/$nbId/recordings/${rec.getString("id")}").getJSONObject("data")
            assertEquals(1500, shown.getJSONArray("marks").getJSONObject(0).getInt("t"))
        } finally {
            audio.delete(); dest.delete()
        }
    }

    @Test fun snapshotFromOutdatedBaseIsRejectedForMerge() = runBlocking<Unit> {
        val a = newUser("Eka")
        val b = newUser("Fajar")
        val (nbId, page) = sharedNotebook(a, b)
        val url = "/api/v1/notebooks/$nbId/pages/$page/snapshots"
        val files = listOf(zipFile("base"), zipFile("b"), zipFile("a"))
        try {
            val (base, theirs, mine) = files.mapIndexed { i, f -> (if (i == 1) b else a).api.uploadAsset(nbId, f, "snapshot", "application/zip").getString("id") }
            a.api.post(url, JSONObject().put("asset_id", base).put("seq", 0))
            b.api.post(url, JSONObject().put("asset_id", theirs).put("seq", 0).put("base_asset_id", base))
            try {
                a.api.post(url, JSONObject().put("asset_id", mine).put("seq", 0).put("base_asset_id", base))
                fail("Snapshot dari asal lama seharusnya ditolak")
            } catch (e: ApiException) {
                assertEquals(409, e.status)
                assertEquals("snapshot_conflict", e.code)
                assertEquals(theirs, e.body?.getJSONObject("snapshot")?.getString("asset_id"))
            }
            // Setelah digabung, snapshot dikirim dengan asal yang baru.
            a.api.post(url, JSONObject().put("asset_id", mine).put("seq", 0).put("base_asset_id", theirs))
        } finally {
            files.forEach { it.delete() }
        }
    }

    @Test fun shelfIsPersonalButOutlineIsShared() = runBlocking<Unit> {
        val a = newUser("Gita")
        val b = newUser("Hadi")
        val (nbId, page) = sharedNotebook(a, b)

        a.api.put("/api/v1/notebooks/$nbId/shelf", JSONObject().put("favorite", true).put("folder", "Semester 3")
            .put("tags", JSONArray(listOf("ujian", "bio"))).put("updated_at", 2_000))
        // Perubahan yang lebih lama dari perangkat lain diabaikan.
        val stale = a.api.put("/api/v1/notebooks/$nbId/shelf", JSONObject().put("favorite", false).put("folder", JSONObject.NULL)
            .put("tags", JSONArray()).put("updated_at", 1_000)).getJSONObject("shelf")
        assertEquals("Semester 3", stale.getString("folder"))

        val mine = a.api.get("/api/v1/notebooks").getJSONArray("data").objects().first { it.getString("id") == nbId }
        assertTrue(mine.getJSONObject("shelf").getBoolean("favorite"))
        val theirs = b.api.get("/api/v1/notebooks").getJSONArray("data").objects().first { it.getString("id") == nbId }
        assertTrue(theirs.isNull("shelf"))

        // Daftar isi ikut buku: tersimpan di settings dan terlihat oleh anggota lain.
        val nb = a.api.get("/api/v1/notebooks/$nbId").getJSONObject("data")
        val outline = JSONArray().put(JSONObject().put("page_id", page).put("title", "Sel"))
        a.api.patch("/api/v1/notebooks/$nbId", JSONObject().put("version", nb.getInt("version"))
            .put("settings", JSONObject().put("outline", outline).put("outline_updated_at", 3_000)))
        val seen = b.api.get("/api/v1/notebooks/$nbId").getJSONObject("data").getJSONObject("settings")
        assertEquals("Sel", seen.getJSONArray("outline").getJSONObject(0).getString("title"))
    }

    @Test fun liveRecordingSegmentsReachCollaborator() = runBlocking<Unit> {
        val a = newUser("Indah")
        val b = newUser("Joko")
        val (nbId, page) = sharedNotebook(a, b)
        val parts = (0 until 2).map { i ->
            File.createTempFile("live$i", ".aac").apply { writeBytes(ByteArray(4096).also { java.util.Random(i.toLong()).nextBytes(it) }) }
        }
        try {
            val rec = a.api.post("/api/v1/notebooks/$nbId/recordings", JSONObject().put("title", "Kuliah langsung")
                .put("client_ref", "live-1").put("duration_ms", 0).put("marks", JSONArray())).getJSONObject("data")
            val id = rec.getString("id")
            parts.forEachIndexed { i, f ->
                val asset = a.api.uploadFile(nbId, f, "audio", "audio/aac").getString("id")
                a.api.post("/api/v1/notebooks/$nbId/recordings/$id/segments",
                    JSONObject().put("asset_id", asset).put("index", i).put("duration_ms", (i + 1) * 20_000))
            }
            a.api.post("/api/v1/notebooks/$nbId/recordings/$id/marks", JSONObject().put("marks",
                JSONArray().put(JSONObject().put("page_id", page).put("t", 25_000).put("bounds", JSONArray(listOf(1, 2, 3, 4))))))

            // Potongan yang dilewati ditolak supaya audio tetap berurutan.
            try {
                val gap = a.api.uploadFile(nbId, parts[0], "audio", "audio/aac").getString("id")
                a.api.post("/api/v1/notebooks/$nbId/recordings/$id/segments", JSONObject().put("asset_id", gap).put("index", 5))
                fail("Potongan dengan indeks loncat seharusnya ditolak")
            } catch (e: ApiException) {
                assertEquals(422, e.status)
            }

            val shown = b.api.get("/api/v1/notebooks/$nbId/recordings/$id").getJSONObject("data")
            assertEquals(2, shown.getJSONArray("segments").length())
            assertEquals(40_000, shown.getInt("duration_ms"))
            assertEquals(25_000, shown.getJSONArray("marks").getJSONObject(0).getInt("t"))
        } finally {
            parts.forEach { it.delete() }
        }
    }

    @Test fun pagePreviewAndLinksReachTheWebViewer() = runBlocking<Unit> {
        val a = newUser("Kiki")
        val b = newUser("Lala")
        val (nbId, page) = sharedNotebook(a, b)
        val page2 = a.api.post("/api/v1/notebooks/$nbId/pages", JSONObject().put("position", 1)).getJSONObject("data").getString("id")

        // PNG 1x1 putih: pratinjau yang dikirim aplikasi setelah halaman berubah.
        val png = File.createTempFile("preview", ".png")
        try {
            png.writeBytes(java.util.Base64.getDecoder().decode(
                "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4nGP4//8/AAX+Av4N70a4AAAAAElFTkSuQmCC"))
            val asset = a.api.uploadFile(nbId, png, "thumbnail", "image/png").getString("id")
            a.api.put("/api/v1/notebooks/$nbId/pages/$page/preview",
                JSONObject().put("asset_id", asset).put("width", 1654).put("height", 2339).put("updated_at", 5_000))
        } finally {
            png.delete()
        }

        // Tautan ikut daftar isi di settings buku.
        val nb = a.api.get("/api/v1/notebooks/$nbId").getJSONObject("data")
        val links = JSONArray().put(JSONObject().put("id", "ln_1").put("page", page).put("target", page2)
            .put("b", JSONArray(listOf(100, 200, 400, 260))))
        a.api.patch("/api/v1/notebooks/$nbId", JSONObject().put("version", nb.getInt("version"))
            .put("settings", JSONObject().put("outline", JSONArray()).put("links", links).put("outline_updated_at", 6_000)))

        val pages = b.api.get("/api/v1/notebooks/$nbId/pages").getJSONArray("data").objects()
        val preview = pages.first { it.getString("id") == page }.getJSONObject("preview")
        assertEquals(1654, preview.getInt("width"))
        val bytes = File.createTempFile("unduh_preview", ".png")
        try {
            b.api.download("/api/v1/notebooks/$nbId/assets/${preview.getString("asset_id")}/download", bytes)
            assertTrue(bytes.length() > 0)
        } finally {
            bytes.delete()
        }
        val seen = b.api.get("/api/v1/notebooks/$nbId").getJSONObject("data").getJSONObject("settings").getJSONArray("links")
        assertEquals(page2, seen.getJSONObject(0).getString("target"))
    }

    /** Sebut nama → pemberitahuan; statistik dua perangkat dijumlahkan; ganti kata sandi tidak mengeluarkan perangkat ini. */
    @Test fun alertsStudyDaysAndPasswordChange() = runBlocking<Unit> {
        val a = newUser("Sinta Dewi"); val b = newUser("Rizky Pratama")
        val (nbId, page) = sharedNotebook(a, b)
        val root = b.api.post("/api/v1/notebooks/$nbId/comments", JSONObject().put("page_id", page).put("x", 5).put("y", 5)
            .put("body", "Tolong cek @Sinta Dewi")).getJSONObject("data").getString("id")
        val got = Alerts.load(a.api, unreadOnly = true)
        assertEquals(1, got.unread)
        assertEquals(AlertKind.MENTION, got.alerts[0].kind); assertEquals(root, got.alerts[0].threadId)
        assertEquals(nbId, got.alerts[0].notebookId); assertEquals(page, got.alerts[0].pageId); assertEquals("Rizky Pratama", got.alerts[0].userName)
        assertEquals(0, Alerts.load(a.api, after = got.alerts[0].id, unreadOnly = true).alerts.size)
        val c = NoteComment.from(a.api.get("/api/v1/notebooks/$nbId/comments").getJSONArray("data").getJSONObject(0)) { it }!!
        assertEquals(listOf("Sinta Dewi"), c.mentions)
        Alerts.readThread(a.api, root)
        assertEquals(0, Alerts.load(a.api).unread)

        val hp = File.createTempFile("study-hp", ".json"); val tablet = File.createTempFile("study-tab", ".json")
        val uid = a.account.user.value!!.id
        StudyStats(hp).record(true); StudyStats(tablet).record(false); StudyStats(tablet).record(true)
        StudyStats(hp).sync(a.api, uid); StudyStats(tablet).sync(a.api, uid); StudyStats(hp).sync(a.api, uid)
        assertEquals(StudyDay(3, 2), StudyStats(hp).summary().today); assertEquals(StudyDay(3, 2), StudyStats(tablet).summary().today)
        StudyStats(hp).sync(a.api, uid)
        assertEquals("sinkron ulang tidak menggandakan", 3, StudyStats(hp).summary().total)
        StudyStats(hp).recordFocus(25); StudyStats(tablet).recordFocus(15)
        StudyStats(hp).sync(a.api, uid); StudyStats(tablet).sync(a.api, uid); StudyStats(hp).sync(a.api, uid)
        assertEquals("menit fokus ikut tersinkron", StudyDay(3, 2, 40), StudyStats(hp).summary().today)
        StudyStats(hp).forgetOthers(uid + 1); assertEquals(1, StudyStats(hp).summary().total)
        hp.delete(); tablet.delete()

        val other = Cloud(MemoryAccount(a.account.server)).also { it.login(a.account.user.value!!.email, "rahasia-123456") }
        try { a.changePassword("bukan-sandinya", "sandi-baru-123"); fail("harus ditolak") } catch (e: ApiException) { assertEquals("Kata sandi sekarang salah.", e.message) }
        a.changePassword("rahasia-123456", "sandi-baru-123")
        a.api.get("/api/v1/me")
        try { other.api.get("/api/v1/me"); fail("perangkat lain harus keluar") } catch (e: ApiException) { assertEquals(401, e.status) }
    }

    @Test fun commentsThreadsAndTranscriptReachMembers() = runBlocking<Unit> {
        val a = newUser("Mira")
        val b = newUser("Nando")
        val c = newUser("Oki")
        val (nbId, page) = sharedNotebook(a, b)
        c.acceptInvite(inviteTokenFrom(a.createInvite(nbId, CloudRole.VIEWER, 7, null).url)!!)
        val base = "/api/v1/notebooks/$nbId/comments"

        // Anggota yang hanya melihat boleh berkomentar; balasan menempel ke komentar utama.
        val root = c.api.post(base, JSONObject().put("page_id", page).put("x", 120.5).put("y", 340).put("body", "Ini rumus apa?"))
            .getJSONObject("data").getString("id")
        b.api.post(base, JSONObject().put("parent_id", root).put("body", "Rumus abc"))
        b.api.patch("$base/$root", JSONObject().put("resolved", true))
        val parsed = a.api.get(base).getJSONArray("data").objects().mapNotNull { o -> NoteComment.from(o) { if (it == page) "lokal" else null } }
        val thread = Comments.threads(parsed).single()
        assertEquals("Ini rumus apa?", thread.root.body)
        assertEquals(120.5f, thread.root.x, 0.01f)
        assertTrue(thread.root.resolved)
        assertEquals(listOf("Rumus abc"), thread.replies.map { it.body })
        assertEquals("lokal", thread.replies[0].pageId)
        // Komentar orang lain tidak bisa diubah.
        try {
            a.api.patch("$base/$root", JSONObject().put("body", "diubah"))
            fail("Mengubah komentar orang lain seharusnya ditolak")
        } catch (e: ApiException) {
            assertEquals(403, e.status)
        }

        // Transkrip: yang terbaru menang dan hanya ikut di detail rekaman.
        val rec = a.api.post("/api/v1/notebooks/$nbId/recordings", JSONObject().put("title", "Kuliah 2")
            .put("client_ref", "tr-1").put("duration_ms", 60_000).put("marks", JSONArray())).getJSONObject("data").getString("id")
        val segs = Transcript.segmentsJson(listOf(TranscriptSegment(0, 4_000, "Selamat pagi"), TranscriptSegment(4_000, 9_000, "hari ini integral")))
        a.api.put("/api/v1/notebooks/$nbId/recordings/$rec/transcript", JSONObject().put("updated_at", 9_000).put("language", "id-ID").put("segments", segs))
        a.api.put("/api/v1/notebooks/$nbId/recordings/$rec/transcript", JSONObject().put("updated_at", 1_000).put("language", "id-ID")
            .put("segments", JSONArray()))
        val listed = b.api.get("/api/v1/notebooks/$nbId/recordings").getJSONArray("data").objects().single()
        assertEquals(9_000L, listed.getLong("transcript_updated_at"))
        assertTrue(!listed.has("transcript"))
        val shown = b.api.get("/api/v1/notebooks/$nbId/recordings/$rec").getJSONObject("data")
        val t = Transcript.fromServer(shown.getJSONObject("transcript"))!!
        assertEquals(listOf("Selamat pagi", "hari ini integral"), t.segments.map { it.text })
        assertEquals("hari ini integral", t.at(5_000)?.text)
    }

    @Test fun pageTextIsSearchableAndMembersSeeWhichPageOthersAreOn() = runBlocking<Unit> {
        val a = newUser("Putri")
        val b = newUser("Raka")
        val (nbId, page) = sharedNotebook(a, b)

        // Pratinjau membawa teks halaman (teks PDF + tulisan yang dikenali) untuk pencarian di web.
        val png = File.createTempFile("preview_text", ".png")
        try {
            png.writeBytes(java.util.Base64.getDecoder().decode(
                "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4nGP4//8/AAX+Av4N70a4AAAAAElFTkSuQmCC"))
            val asset = a.api.uploadFile(nbId, png, "thumbnail", "image/png").getString("id")
            val text = PagePreview.textLines(listOf(TextLine(listOf("Teorema limit kiri"), floatArrayOf(10f, 20f, 300f, 60f))), emptyList())
            a.api.put("/api/v1/notebooks/$nbId/pages/$page/preview", JSONObject().put("asset_id", asset).put("width", 800)
                .put("height", 1100).put("updated_at", 7_000).put("text", text))
        } finally {
            png.delete()
        }
        val hits = b.api.get("/api/v1/notebooks/$nbId/search?q=LIMIT%20kiri").getJSONArray("data").objects()
        assertEquals(listOf("page"), hits.map { it.getString("type") })
        assertEquals(page, hits[0].getString("page_id"))

        // Halaman yang sedang dibuka diumumkan lewat client event di channel presence.
        val channel = "presence-notebook.$nbId"
        val (_, bEvents) = listen(b, channel)
        bEvents.await("pusher_internal:subscription_succeeded")
        val (aRt, aEvents) = listen(a, channel)
        aEvents.await("pusher_internal:subscription_succeeded")
        val aId = a.account.user.value!!.id
        aRt.whisper(channel, Viewing.EVENT, Viewing.payload(aId, page))
        val got = bEvents.await("client-${Viewing.EVENT}")
        val seen = Viewing.apply(emptyMap(), got, me = b.account.user.value!!.id) { if (it == page) "lokal" else null }
        assertEquals(mapOf(aId to "lokal"), seen)
    }

    @Test fun tapesFollowTheSameUserButNotCollaborators() = runBlocking<Unit> {
        val email = "tari-${UUID.randomUUID().toString().take(8)}@test.local"
        val tablet = Cloud(MemoryAccount(server!!)).also { it.registerPatiently("Tari", email, "rahasia-123456") }
        val phone = Cloud(MemoryAccount(server)).also { it.loginPatiently(email, "rahasia-123456") }
        val friend = newUser("Umar")
        val (nbId, page) = sharedNotebook(tablet, friend)

        // Tablet: halaman lokal "p1" = halaman server; selotip di halaman yang belum terunggah tidak dikirim.
        val tabletLink = CloudLink(nbId, CloudRole.OWNER).also { it.pages["p1"] = page }
        val tabletFile = File.createTempFile("tapes_tablet", ".json").also { it.delete() }
        com.drawpaint.app.data.Tapes.save(tabletFile, listOf(
            com.drawpaint.app.data.Tape("t1", "p1", 10f, 20f, 110f, 60f, -1),
            com.drawpaint.app.data.Tape("t2", "lokal-saja", 1f, 1f, 5f, 5f, -1)))
        ShelfSync.syncTapes(tablet.api, tabletLink, tabletFile, 0)
        val sent = com.drawpaint.app.data.Tapes.loadState(tabletFile)
        assertEquals(sent.updatedAt, sent.sentAt)

        // HP milik pengguna yang sama menarik selotip lewat tapes_updated_at di daftar buku.
        val remoteAt = phone.listRemote().first { it.id == nbId }.tapesUpdatedAt
        assertEquals(sent.updatedAt, remoteAt)
        val phoneLink = CloudLink(nbId, CloudRole.OWNER).also { it.pages["q1"] = page }
        val phoneFile = File.createTempFile("tapes_phone", ".json").also { it.delete() }
        ShelfSync.syncTapes(phone.api, phoneLink, phoneFile, remoteAt)
        val got = com.drawpaint.app.data.Tapes.load(phoneFile)
        assertEquals(listOf("t1"), got.map { it.id })
        assertEquals("q1", got[0].pageId)
        assertEquals(110f, got[0].r, 0.001f)

        // Kolaborator tidak melihat selotip orang lain.
        assertEquals(0L, friend.listRemote().first { it.id == nbId }.tapesUpdatedAt)
        assertEquals(0, friend.api.get("/api/v1/notebooks/$nbId/tapes").getJSONArray("tapes").length())
    }

    /** Halaman yang diputar dikirim sebagai halaman pengganti; komentar, selotip teman, dan judulnya ikut pindah. */
    @Test fun aTurnedPageIsFollowedByTheFriendsDevice() = runBlocking<Unit> {
        val a = newUser("Sari"); val b = newUser("Tono")
        val (nbId, page) = sharedNotebook(a, b)
        val base = "/api/v1/notebooks/$nbId"
        val root = b.api.post("$base/comments", JSONObject().put("page_id", page).put("x", 10).put("y", 20).put("body", "Cek")).getJSONObject("data").getString("id")
        val dir = File.createTempFile("putar", "").also { it.delete(); it.mkdirs() }
        try {
            fun device(name: String, link: CloudLink): Triple<ArtworkStore, NotebookStore, Notebook> {
                val store = ArtworkStore(File(dir, name).apply { mkdirs() }); val books = NotebookStore(store)
                val local = store.create("Halaman", 600, 300)
                val nb = books.createEmpty("Resep", PaperSpec()).copy(pages = listOf(local), outline = listOf(OutlineEntry(local, "Kue"))).also(books::save)
                link.pages[local] = page
                return Triple(store, books, books.load(nb.id))
            }
            val la = CloudLink(nbId, CloudRole.OWNER); val lb = CloudLink(nbId, CloudRole.EDITOR)
            val (sa, ba, na) = device("a", la)
            val (sb, bb, nb) = device("b", lb)
            Tapes.save(bb.tapesFile(nb.id), listOf(Tape("t1", nb.pages[0], 10f, 20f, 50f, 40f, -1)))

            val (_, new) = ba.turnPages(na, na.pages, 90)
            val local = new.getValue(na.pages[0])
            val sent = JSONObject().put("client_ref", local).turnedFrom(sa, la, local)
            assertEquals(page, sent.getJSONObject("turned").getString("from"))
            val rid = a.api.post("$base/pages", sent).getJSONObject("data").getString("id")

            val comment = b.api.get("$base/comments").getJSONArray("data").objects().single { it.getString("id") == root }
            assertEquals(rid, comment.getString("page_id")); assertEquals(280.0, comment.getDouble("x"), .01); assertEquals(10.0, comment.getDouble("y"), .01)

            val rp = b.api.get("$base/pages").getJSONArray("data").objects().single { it.getString("id") == rid }
            val old = turnOf(rp, lb, nb.pages)!!
            assertEquals(nb.pages[0], old.from); assertEquals(90, old.degrees)
            assertNull("halaman biasa bukan pengganti", turnOf(b.api.get("$base/pages").getJSONArray("data").objects().single { it.getString("id") == page }, lb, nb.pages))
            val theirs = sb.create("Halaman", 300, 600)
            val next = PageTurn.follow(bb, nb, mapOf(old.from to PageTurn.Move(theirs, sb.meta(old.from).let { QuarterTurn(old.degrees, it.width, it.height) })))
            assertEquals(theirs, next.outline.single().pageId)
            Tapes.load(bb.tapesFile(nb.id)).single().let { assertEquals(theirs, it.pageId); assertEquals(listOf(260f, 10f, 280f, 50f), listOf(it.l, it.t, it.r, it.b)) }
            assertEquals(theirs, PageTurn.replacement(nb.pages[0]))
        } finally {
            dir.deleteRecursively()
        }
    }

    /** Judul dan selotip di halaman yang belum terunduh dibaca lagi begitu halamannya ada. */
    @Test fun thingsOnAPageNotDownloadedYetAreReadAgain() = runBlocking<Unit> {
        val email = "vina-${UUID.randomUUID().toString().take(8)}@test.local"
        val tablet = Cloud(MemoryAccount(server!!)).also { it.registerPatiently("Vina", email, "rahasia-123456") }
        val phone = Cloud(MemoryAccount(server)).also { it.loginPatiently(email, "rahasia-123456") }
        val (nbId, page) = sharedNotebook(tablet, newUser("Wawan"))
        val f = File.createTempFile("tapes_a", ".json").also { it.delete() }; val g = File.createTempFile("tapes_b", ".json").also { it.delete() }
        Tapes.save(f, listOf(Tape("t1", "p1", 1f, 2f, 3f, 4f, -1)))
        ShelfSync.syncTapes(tablet.api, CloudLink(nbId, CloudRole.OWNER).also { it.pages["p1"] = page }, f, 0)
        val at = phone.listRemote().first { it.id == nbId }.tapesUpdatedAt
        val link = CloudLink(nbId, CloudRole.OWNER)
        ShelfSync.syncTapes(phone.api, link, g, at)
        assertEquals(0, Tapes.load(g).size)
        link.pages["q1"] = page
        ShelfSync.syncTapes(phone.api, link, g, at)
        assertEquals(listOf("q1"), Tapes.load(g).map { it.pageId })
        assertEquals(at, Tapes.loadState(g).updatedAt)

        val nb = Notebook("nb_1", "Resep", PaperSpec(), listOf("q1"), 0, 0)
        val settings = JSONObject().put("outline_updated_at", 500L).put("outline", JSONArray().put(JSONObject().put("page", page).put("title", "Kue")))
        val early = ShelfSync.applyOutline(nb, settings, CloudLink(nbId, CloudRole.OWNER))!!
        assertEquals(0, early.outline.size); assertEquals(499L, early.outlineUpdatedAt)
        val later = ShelfSync.applyOutline(early, settings, link)!!
        assertEquals("Kue", later.outline.single().title); assertEquals(500L, later.outlineUpdatedAt)
    }

    @Test fun studyDataMergesAcrossTheUsersDevices() = runBlocking<Unit> {
        val email = "wulan-${UUID.randomUUID().toString().take(8)}@test.local"
        val tablet = Cloud(MemoryAccount(server!!)).also { it.registerPatiently("Wulan", email, "rahasia-123456") }
        val phone = Cloud(MemoryAccount(server)).also { it.loginPatiently(email, "rahasia-123456") }
        val friend = newUser("Yudi")
        val (nbId, page) = sharedNotebook(tablet, friend)
        val uts = Exam("UTS", LocalDate.of(2027, 1, 10))
        val uas = Exam("UAS", LocalDate.of(2027, 3, 1))
        suspend fun version(c: Cloud) = c.listRemote().first { it.id == nbId }.studyVersion

        val tLink = CloudLink(nbId, CloudRole.OWNER).also { it.pages["p1"] = page; it.recordings["recT"] = "rec-server" }
        val t = MemoryStudy(StudyData(listOf(testCard("a", "p1", 1), testCard("lokal", "belum-terunggah", 2)), listOf(uts), mapOf("recT" to listOf(1500L))))
        StudySync.sync(tablet.api, tLink, t, version(tablet))
        assertEquals(1L, version(tablet))
        assertEquals(2, t.data.cards.size)

        // HP: halaman sudah ada, rekamannya belum diterima, dan HP punya kartu sendiri.
        val pLink = CloudLink(nbId, CloudRole.OWNER).also { it.pages["q1"] = page }
        val p = MemoryStudy(StudyData(listOf(testCard("b", "q1", 3))))
        assertTrue(StudySync.sync(phone.api, pLink, p, version(phone)).alarmsChanged)
        assertEquals(listOf("a", "b"), p.data.cards.map { it.id })
        assertEquals("q1", p.data.cards[0].front.pageId)
        assertEquals(listOf(uts), p.data.exams)
        assertTrue(p.data.moments.isEmpty())

        // Tablet memakai versi lama dan sudah berubah: server menolak, lalu digabung ulang.
        t.data = t.data.copy(cards = t.data.cards.map { if (it.id == "a") Flashcards.review(it, Grade.GOOD, 90_000) else it }, exams = listOf(uts, uas))
        StudySync.sync(tablet.api, tLink, t, 1L)
        assertEquals(setOf("a", "b", "lokal"), t.data.cards.map { it.id }.toSet())

        // Rekaman sampai di HP: tandanya dipasang, bukan dianggap terhapus.
        pLink.recordings["recP"] = "rec-server"
        StudySync.sync(phone.api, pLink, p, version(phone))
        assertEquals(mapOf("recP" to listOf(1500L)), p.data.moments)
        assertEquals(1, p.data.cards.first { it.id == "a" }.reps)
        assertEquals(listOf(uts, uas), p.data.exams)

        // Kartu yang dihapus di HP ikut terhapus di tablet; setelah itu tidak ada lagi yang perlu dikirim.
        p.data = p.data.copy(cards = p.data.cards.filter { it.id != "b" })
        StudySync.sync(phone.api, pLink, p, version(phone))
        StudySync.sync(tablet.api, tLink, t, version(tablet))
        assertEquals(setOf("a", "lokal"), t.data.cards.map { it.id }.toSet())
        assertEquals(mapOf("recT" to listOf(1500L)), t.data.moments)
        val v = version(tablet)
        StudySync.sync(tablet.api, tLink, t, v)
        StudySync.sync(phone.api, pLink, p, v)
        assertEquals(v, version(tablet))

        // Teman di buku yang sama tidak melihat apa pun.
        assertEquals(0L, version(friend))
    }

    @Test fun paperTemplatesFollowTheUserAndDeletionsToo() = runBlocking<Unit> {
        val email = "zaki-${UUID.randomUUID().toString().take(8)}@test.local"
        val tablet = Cloud(MemoryAccount(server!!)).also { it.registerPatiently("Zaki", email, "rahasia-123456") }
        val phone = Cloud(MemoryAccount(server)).also { it.loginPatiently(email, "rahasia-123456") }
        val onTablet = PageTemplates(java.nio.file.Files.createTempDirectory("tplT").toFile())
        val onPhone = PageTemplates(java.nio.file.Files.createTempDirectory("tplP").toFile())
        val png = File.createTempFile("tpl", ".png").apply {
            writeBytes(java.util.Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg=="))
        }
        val id = "tpl_" + UUID.randomUUID()
        onTablet.import(id, "Laporan", PaperSpec(), 1234, png)

        assertEquals(0, TemplateSync.sync(tablet.api, onTablet))
        assertEquals(0, TemplateSync.sync(phone.api, onPhone))
        val got = onPhone.list().single()
        assertEquals("Laporan", got.name); assertEquals(1234L, got.createdAt); assertEquals(PaperSpec(), got.paper)
        assertTrue(png.readBytes().contentEquals(onPhone.imageFile(id).readBytes()))

        onPhone.delete(id)
        assertEquals(0, TemplateSync.sync(phone.api, onPhone))
        assertTrue(onPhone.deletedIds().isEmpty())
        assertEquals(0, TemplateSync.sync(tablet.api, onTablet))
        assertTrue(onTablet.list().isEmpty())
    }

    @Test fun openTabsFollowTheUserToAnotherDevice() = runBlocking<Unit> {
        val email = "vina-${UUID.randomUUID().toString().take(8)}@test.local"
        val tablet = Cloud(MemoryAccount(server!!)).also { it.registerPatiently("Vina", email, "rahasia-123456") }
        val phone = Cloud(MemoryAccount(server)).also { it.loginPatiently(email, "rahasia-123456") }

        val tabletTabs = MemoryTabs(listOf("a-lokal", "b-lokal", "hanya-tablet")).also { it.openTabsUpdatedAt = 5_000 }
        TabSync.sync(tablet.api, tabletTabs, mapOf("nb-A" to "a-lokal", "nb-B" to "b-lokal"))
        assertEquals(5_000L, tabletTabs.openTabsSentAt)

        // HP punya id lokal berbeda untuk buku yang sama, dan satu tab buku lokal miliknya sendiri.
        val phoneTabs = MemoryTabs(listOf("hp-saja"))
        val changed = TabSync.sync(phone.api, phoneTabs, mapOf("nb-A" to "a-hp", "nb-B" to "b-hp"))
        assertTrue(changed)
        assertEquals(listOf("a-hp", "b-hp", "hp-saja"), phoneTabs.openTabs)
        assertEquals(5_000L, phoneTabs.openTabsUpdatedAt)

        // Perubahan lama dari tablet tidak menimpa yang lebih baru di server.
        phoneTabs.openTabs = listOf("b-hp"); phoneTabs.openTabsUpdatedAt = 9_000
        TabSync.sync(phone.api, phoneTabs, mapOf("nb-A" to "a-hp", "nb-B" to "b-hp"))
        tabletTabs.openTabsUpdatedAt = 6_000
        assertTrue(TabSync.sync(tablet.api, tabletTabs, mapOf("nb-A" to "a-lokal", "nb-B" to "b-lokal")))
        assertEquals(listOf("b-lokal", "hanya-tablet"), tabletTabs.openTabs)
    }

    @Test fun deletingAccountRemovesOwnedBooksForMembers() = runBlocking<Unit> {
        val a = newUser("Ira")
        val b = newUser("Joko")
        val (nbId, _) = sharedNotebook(a, b)

        // Sandi salah: akun tetap ada dan tetap masuk.
        assertTrue(runCatching { a.deleteAccount("salah-sandi") }.isFailure)
        assertNotNull(a.account.token)

        var unlinked = false
        a.deleteAccount("rahasia-123456") { unlinked = true }
        assertTrue(unlinked)
        assertEquals(null, a.account.token)
        // Buku milik akun yang dihapus hilang juga dari daftar anggota.
        val left = b.api.get("/api/v1/notebooks").getJSONArray("data").objects().map { it.getString("id") }
        assertTrue(nbId !in left)
    }

    /** Dokumen Word → server (LibreOffice sungguhan) → PDF, lalu tidak ada yang tersisa. Dilewati bila konversi tidak aktif. */
    @Test fun officeDocumentBecomesPdf() = runBlocking<Unit> {
        val a = newUser("Dokumen Sinta")
        assumeTrue(a.api.get("/api/v1/config").optJSONObject("convert") != null)
        val doc = File.createTempFile("laporan", ".docx"); val pdf = File.createTempFile("laporan", ".pdf")
        try {
            ZipOutputStream(doc.outputStream()).use { z ->
                fun add(name: String, text: String) { z.putNextEntry(ZipEntry(name)); z.write(text.toByteArray()); z.closeEntry() }
                add("[Content_Types].xml", """<?xml version="1.0" encoding="UTF-8"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>""")
                add("_rels/.rels", """<?xml version="1.0" encoding="UTF-8"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="r1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>""")
                add("word/document.xml", """<?xml version="1.0" encoding="UTF-8"?><w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body><w:p><w:r><w:t>Halo dari tes</w:t></w:r></w:p></w:body></w:document>""")
                // Lebih besar dari satu potongan unggahan.
                z.putNextEntry(ZipEntry("customXml/isi.bin")); z.write(java.util.Random(1).let { r -> ByteArray(5 * 1024 * 1024).also(r::nextBytes) }); z.closeEntry()
            }
            val said = ArrayList<String>()
            DocImport.convert(a.api, doc, "docx", pdf) { said += it }
            assertTrue(pdf.readBytes().let { String(it, 0, 5) == "%PDF-" && it.size > 1000 })
            assertTrue(said.toString(), said.count { it.startsWith("Mengirim") } == 2)

            doc.writeText("ini bukan dokumen Word")
            try { DocImport.convert(a.api, doc, "docx", pdf) {}; fail("harus ditolak") } catch (e: DocImportException) { assertTrue(e.message!!, e.message!!.contains("bukan dokumen")) }
            // Batas 3 dokumen sekaligus tidak tercapai karena yang selesai dan gagal langsung dihapus.
            repeat(4) { a.api.delete("/api/v1/conversions/" + a.api.post("/api/v1/conversions", JSONObject().put("extension", "pptx").put("size", 10)).getString("id")) }
        } finally { doc.delete(); pdf.delete() }
    }

    @Test fun badLoginAndExpiredSession() = runBlocking {
        val c = Cloud(MemoryAccount(server!!))
        try { c.login("tidak-ada@test.local", "salah-sandi-123"); fail("Login salah seharusnya ditolak") } catch (e: ApiException) {
            assertEquals(422, e.status)
        }
        // Token tidak berlaku -> 401 -> akun otomatis keluar.
        c.account.signIn("1|tokenpalsu", CloudUser(1, "X", "x@test.local", "#000000"))
        try { c.listRemote(); fail() } catch (e: ApiException) { assertEquals(401, e.status) }
        assertEquals(null, c.account.token)
    }
}
