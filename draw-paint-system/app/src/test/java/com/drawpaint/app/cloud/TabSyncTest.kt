package com.drawpaint.app.cloud

import com.drawpaint.app.data.cloud.TabPrefs
import com.drawpaint.app.data.cloud.TabSync
import org.junit.Assert.assertEquals
import org.junit.Test

class MemoryTabs(override var openTabs: List<String> = emptyList()) : TabPrefs {
    override var openTabsUpdatedAt = 0L
    override var openTabsSentAt = 0L
}

class TabSyncTest {
    private val links = mapOf("r1" to "l1", "r2" to "l2", "r3" to "l3")

    @Test fun remoteTabsMapToLocalAndKeepLocalOnlyBooks() {
        // l9 = buku yang hanya ada di perangkat ini: tetap jadi tab; l1 yang ditutup di perangkat lain hilang.
        val got = TabSync.fromRemote(listOf("r3", "rX", "r2"), local = listOf("l1", "l9"), remoteToLocal = links)
        assertEquals(listOf("l3", "l2", "l9"), got)
    }

    @Test fun onlyCloudBooksAreSentAndListIsCapped() {
        assertEquals(listOf("r2", "r1"), TabSync.toRemote(listOf("l2", "l9", "l1"), links))
        val many = (1..12).associate { "r$it" to "l$it" }
        assertEquals(TabSync.MAX, TabSync.fromRemote(many.keys.toList(), emptyList(), many).size)
    }
}
