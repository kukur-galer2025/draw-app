package com.drawpaint.app.notes

import android.view.KeyEvent
import com.drawpaint.app.ui.Shortcut
import com.drawpaint.app.ui.ShortcutGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShortcutTest {
    private fun edit(code: Int, ctrl: Boolean = false, shift: Boolean = false) = Shortcut.of(code, ctrl, shift, library = false)

    @Test
    fun lettersPickToolsAndCtrlEdits() {
        assertEquals(Shortcut.SHAPE, edit(KeyEvent.KEYCODE_S))
        assertEquals(Shortcut.SAVE, edit(KeyEvent.KEYCODE_S, ctrl = true))
        assertEquals(Shortcut.PENCIL, edit(KeyEvent.KEYCODE_N))
        assertNull(edit(KeyEvent.KEYCODE_N, ctrl = true))
        assertNull(edit(KeyEvent.KEYCODE_Q))
    }

    @Test
    fun redoHasTwoWays() {
        assertEquals(Shortcut.REDO, edit(KeyEvent.KEYCODE_Y, ctrl = true))
        assertEquals(Shortcut.REDO, edit(KeyEvent.KEYCODE_Z, ctrl = true, shift = true))
        assertEquals(Shortcut.UNDO, edit(KeyEvent.KEYCODE_Z, ctrl = true))
    }

    @Test
    fun otherKeysForTheSameThing() {
        assertEquals(Shortcut.DELETE, edit(KeyEvent.KEYCODE_DEL))
        assertEquals(Shortcut.NEXT, edit(KeyEvent.KEYCODE_SPACE))
        assertEquals(Shortcut.ZOOM_IN, edit(KeyEvent.KEYCODE_NUMPAD_ADD, ctrl = true))
    }

    @Test
    fun theShelfHasItsOwn() {
        assertEquals(Shortcut.NEW_BOOK, Shortcut.of(KeyEvent.KEYCODE_N, ctrl = true, shift = false, library = true))
        assertEquals(Shortcut.FIND_BOOK, Shortcut.of(KeyEvent.KEYCODE_F, ctrl = true, shift = false, library = true))
        assertNull(Shortcut.of(KeyEvent.KEYCODE_Z, ctrl = true, shift = true, library = true))
        assertNull(Shortcut.of(KeyEvent.KEYCODE_P, ctrl = false, shift = false, library = true))
    }

    @Test
    fun noTwoShortcutsShareAKey() {
        for ((library, all) in Shortcut.entries.groupBy { it.group == ShortcutGroup.LIBRARY })
            assertEquals("rak=$library", all.size, all.distinctBy { listOf(it.code, it.ctrl, it.shift) }.size)
        assertTrue(Shortcut.entries.all { s -> s.keys.none { it.isEmpty() } && s.label.isNotEmpty() })
    }
}
