package com.drawpaint.app.notes

import com.drawpaint.app.data.reasonOf
import com.drawpaint.app.data.storageFull
import com.drawpaint.app.engine.GpuFailure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.FileNotFoundException
import java.io.IOException

class FailureTest {
    @Test fun knownCausesAreExplainedAlsoWhenWrapped() {
        val full = IOException("write failed: ENOSPC (No space left on device)")
        assertTrue(storageFull(RuntimeException("salin", full)))
        assertFalse(storageFull(IOException("timeout")))
        assertEquals("Penyimpanan perangkat penuh. Kosongkan sedikit ruang, lalu coba lagi.", reasonOf(IllegalStateException("cadangan", full)))
        assertTrue(reasonOf(SecurityException("com.x has no access to content://media/1")).startsWith("Izin membuka berkas"))
        assertTrue(reasonOf(FileNotFoundException("/a/b (ENOENT)")).startsWith("Berkasnya tidak ditemukan"))
        assertTrue(reasonOf(OutOfMemoryError()).startsWith("Memori perangkat tidak cukup"))
        assertTrue(reasonOf(RuntimeException(GpuFailure(0x505))).startsWith("Memori grafis"))
    }

    @Test fun ownMessagesStayAndAnEmptyOneIsNeverShownAsNull() {
        assertEquals("Versi itu sudah tidak ada", reasonOf(IllegalStateException("Versi itu sudah tidak ada")))
        assertEquals("rusak", reasonOf(IllegalStateException(null, IOException("rusak"))))
        assertEquals("Sebabnya tidak diketahui.", reasonOf(IllegalStateException()))
    }
}
