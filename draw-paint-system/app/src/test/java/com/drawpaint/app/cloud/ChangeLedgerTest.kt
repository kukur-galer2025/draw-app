package com.drawpaint.app.cloud

import com.drawpaint.app.data.cloud.ChangeLedger
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChangeLedgerTest {
    @Test fun strokesSentOneByOneNeedNoPageUpload() {
        val l = ChangeLedger()
        l.told("a"); assertFalse(l.changed("a", 1))
        l.told("a"); l.told("a"); assertFalse(l.changed("a", 1)); assertFalse("yang kedua menyusul", l.changed("a", 1))
        assertTrue("foto, teks, kertas, urungkan", l.changed("a", 1))
    }

    @Test fun aChangeAmongStrokesIsNoticed() {
        val l = ChangeLedger()
        l.told("a"); assertTrue(l.changed("a", 2))
        l.told("a"); assertFalse(l.changed("a", 1))
    }

    @Test fun pagesAreCountedSeparately() {
        val l = ChangeLedger()
        l.told("a")
        assertTrue("perubahan pertama di halaman yang baru dibuka", l.changed("b", 1))
        assertFalse(l.changed("a", 1))
        l.told("a"); l.opened("a"); assertTrue(l.changed("a", 1))
    }
}
