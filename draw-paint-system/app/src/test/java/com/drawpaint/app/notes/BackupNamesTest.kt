package com.drawpaint.app.notes

import com.drawpaint.app.data.Backup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Cadangan dari sebelum aplikasi berganti nama tetap dikenali; file lain di folder yang sama tidak disentuh. */
class BackupNamesTest {
    @Test fun newestBackupsStayWhateverTheirName() {
        val files = listOf(
            "1" to "DrawPaint-backup-20261201-0900.zip", "2" to "DrawPaint-backup-20261224-0900.zip",
            "3" to "Prima-Notes-backup-20261225-0900.zip", "4" to "Prima-Notes-backup-20261226-0900.zip",
            "5" to "foto-liburan.zip", "6" to "DrawPaint-backup-catatan.txt",
        )
        assertEquals(listOf("1"), Backup.outdated(files, keep = 3).map { it.first })
        assertEquals(listOf("3", "2", "1"), Backup.outdated(files, keep = 1).map { it.first })
        assertTrue(Backup.outdated(files, keep = 7).isEmpty())
    }

    @Test fun ownFileNameIsRecognised() {
        assertEquals(1, Backup.outdated(listOf("a" to Backup.fileName()), keep = 0).size)
    }
}
