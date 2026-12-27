package com.drawpaint.app.cloud

import com.drawpaint.app.data.cloud.ApiException
import com.drawpaint.app.data.cloud.LiveAudio
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException

class LiveAudioTest {
    /** Satu frame ADTS palsu sepanjang [len] byte (header 7 byte + isi). */
    private fun frame(len: Int, fill: Int): ByteArray {
        val f = ByteArray(len) { fill.toByte() }
        f[0] = 0xFF.toByte(); f[1] = 0xF1.toByte(); f[2] = 0x50; f[3] = ((len shr 11) and 0x03).toByte()
        f[4] = ((len shr 3) and 0xFF).toByte(); f[5] = (((len and 0x07) shl 5) or 0x1F).toByte(); f[6] = 0xFC.toByte()
        return f
    }

    private fun temp(bytes: ByteArray) = File.createTempFile("live", ".aac").apply { writeBytes(bytes); deleteOnExit() }

    @Test fun cutsAtTheLastCompleteFrame() {
        val a = frame(200, 1); val b = frame(310, 2); val c = frame(150, 3)
        val f = temp(a + b + c.copyOf(90)) // frame terakhir masih ditulis perekam
        assertEquals(510L, LiveAudio.safeEnd(f, 0))
        assertEquals(510L, LiveAudio.safeEnd(f, 200))
        f.writeBytes(a + b + c)
        assertEquals(660L, LiveAudio.safeEnd(f, 510))
    }

    @Test fun noProgressWithoutACompleteFrameOrOnGarbage() {
        assertEquals(0L, LiveAudio.safeEnd(temp(frame(300, 1).copyOf(100)), 0))
        assertEquals(0L, LiveAudio.safeEnd(temp(ByteArray(400) { 7 }), 0))
        assertEquals(5L, LiveAudio.safeEnd(temp(ByteArray(5)), 5))
    }

    @Test fun piecesJoinBackToTheSameFile() {
        val all = frame(200, 1) + frame(120, 2) + frame(330, 3)
        val f = temp(all)
        val out = File.createTempFile("piece", ".aac").apply { deleteOnExit() }
        val joined = ArrayList<Byte>()
        var from = 0L
        for (end in listOf(200L, 650L)) {
            LiveAudio.copyRange(f, from, end, out)
            joined.addAll(out.readBytes().toList())
            from = end
        }
        assertArrayEquals(all, joined.toByteArray())
    }

    /** Server buatan dengan aturan yang sama seperti RecordingController.appendSegment. */
    private inner class Server(val file: File) : LiveAudio.Receiver {
        val assets = HashMap<String, ByteArray>()
        val segments = ArrayList<String>()
        var saved = 0
        /** Potongan sampai ke server, tetapi jawabannya hilang di jalan. */
        var loseAnswer = false
        override suspend fun upload(from: Long, to: Long): String {
            val out = temp(ByteArray(0))
            LiveAudio.copyRange(file, from, to, out)
            return "aset${assets.size}".also { assets[it] = out.readBytes() }
        }
        override suspend fun append(asset: String, index: Int) {
            if (index > segments.size) throw ApiException(422, "Potongan sebelumnya belum terkirim.")
            if (index == segments.size) segments.add(asset)
            else if (segments[index] != asset) throw ApiException(409, "Potongan ini sudah berisi audio lain.")
            if (loseAnswer) { loseAnswer = false; throw IOException("timeout") }
        }
        override fun save() { saved++ }
        val joined get() = segments.flatMap { assets.getValue(it).toList() }.toByteArray()
    }

    @Test fun recordingArrivesWholeInPieces() = runBlocking {
        val a = frame(200, 1); val b = frame(310, 2); val c = frame(150, 3)
        val f = temp(a + b.copyOf(100))
        val server = Server(f)
        val state = LiveAudio.begin()
        LiveAudio.send(state, f, running = true, server)
        LiveAudio.send(state, f, running = true, server)
        assertEquals(1, server.segments.size)
        f.writeBytes(a + b + c)
        LiveAudio.send(state, f, running = false, server)
        assertArrayEquals(a + b + c, server.joined)
        assertFalse(LiveAudio.whole(state))
        LiveAudio.send(state, f, running = false, server)
        assertEquals(2, server.segments.size)
    }

    @Test fun lostAnswerResendsTheSamePiece() = runBlocking {
        val a = frame(200, 1); val b = frame(310, 2)
        val f = temp(a)
        val server = Server(f).apply { loseAnswer = true }
        var state = LiveAudio.begin()
        assertTrue(runCatching { LiveAudio.send(state, f, running = true, server) }.exceptionOrNull() is IOException)
        // Aplikasi ditutup di sini; keadaannya dibaca lagi dari file.
        state = JSONObject(state.toString())
        f.writeBytes(a + b)
        LiveAudio.send(state, f, running = false, server)
        assertArrayEquals(a + b, server.joined)
        assertEquals(2, server.segments.size)
        assertFalse(LiveAudio.whole(state))
    }

    @Test fun aPieceTheServerRefusesEndsWithTheWholeFile() = runBlocking {
        val f = temp(frame(200, 1))
        val server = Server(f)
        // Bekas versi lama: potongan pertama di server berasal dari proses lain.
        server.segments.add("aset-lama")
        val state = LiveAudio.begin()
        LiveAudio.send(state, f, running = true, server)
        assertTrue(LiveAudio.whole(state))
        val uploads = server.assets.size
        LiveAudio.send(state, f, running = false, server)
        assertEquals(uploads, server.assets.size)
        assertFalse(state.has("asset"))
    }
}
