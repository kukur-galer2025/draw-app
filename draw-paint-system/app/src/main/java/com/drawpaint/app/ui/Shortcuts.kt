package com.drawpaint.app.ui

import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.KeyboardShortcutInfo
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.tr

/** Kelompok pintasan, sesuai urutannya di Pengaturan. */
enum class ShortcutGroup {
    EDIT, TOOL, PAGE, LIBRARY;

    val label get() = when (this) {
        EDIT -> tr("Menyunting")
        TOOL -> tr("Alat")
        PAGE -> tr("Halaman dan tampilan")
        LIBRARY -> tr("Rak buku")
    }
}

/** Pintasan keyboard fisik. [code] = KeyEvent.KEYCODE_*; huruf tanpa Ctrl hanya untuk memilih alat. */
enum class Shortcut(val group: ShortcutGroup, val code: Int, val ctrl: Boolean = false, val shift: Boolean = false) {
    UNDO(ShortcutGroup.EDIT, KeyEvent.KEYCODE_Z, ctrl = true),
    REDO(ShortcutGroup.EDIT, KeyEvent.KEYCODE_Y, ctrl = true),
    COPY(ShortcutGroup.EDIT, KeyEvent.KEYCODE_C, ctrl = true),
    CUT(ShortcutGroup.EDIT, KeyEvent.KEYCODE_X, ctrl = true),
    PASTE(ShortcutGroup.EDIT, KeyEvent.KEYCODE_V, ctrl = true),
    DUPLICATE(ShortcutGroup.EDIT, KeyEvent.KEYCODE_D, ctrl = true),
    SELECT_ALL(ShortcutGroup.EDIT, KeyEvent.KEYCODE_A, ctrl = true),
    DELETE(ShortcutGroup.EDIT, KeyEvent.KEYCODE_FORWARD_DEL),
    CANCEL(ShortcutGroup.EDIT, KeyEvent.KEYCODE_ESCAPE),
    SAVE(ShortcutGroup.EDIT, KeyEvent.KEYCODE_S, ctrl = true),
    FIND(ShortcutGroup.EDIT, KeyEvent.KEYCODE_F, ctrl = true),

    PEN(ShortcutGroup.TOOL, KeyEvent.KEYCODE_P),
    PENCIL(ShortcutGroup.TOOL, KeyEvent.KEYCODE_N),
    HIGHLIGHTER(ShortcutGroup.TOOL, KeyEvent.KEYCODE_H),
    ERASER(ShortcutGroup.TOOL, KeyEvent.KEYCODE_E),
    SELECT(ShortcutGroup.TOOL, KeyEvent.KEYCODE_L),
    SHAPE(ShortcutGroup.TOOL, KeyEvent.KEYCODE_S),
    TEXT(ShortcutGroup.TOOL, KeyEvent.KEYCODE_T),
    HAND(ShortcutGroup.TOOL, KeyEvent.KEYCODE_G),

    NEXT(ShortcutGroup.PAGE, KeyEvent.KEYCODE_PAGE_DOWN),
    PREVIOUS(ShortcutGroup.PAGE, KeyEvent.KEYCODE_PAGE_UP),
    FIRST(ShortcutGroup.PAGE, KeyEvent.KEYCODE_MOVE_HOME),
    LAST(ShortcutGroup.PAGE, KeyEvent.KEYCODE_MOVE_END),
    NEW_PAGE(ShortcutGroup.PAGE, KeyEvent.KEYCODE_ENTER, ctrl = true),
    ZOOM_IN(ShortcutGroup.PAGE, KeyEvent.KEYCODE_EQUALS, ctrl = true),
    ZOOM_OUT(ShortcutGroup.PAGE, KeyEvent.KEYCODE_MINUS, ctrl = true),
    FIT(ShortcutGroup.PAGE, KeyEvent.KEYCODE_0, ctrl = true),
    UP(ShortcutGroup.PAGE, KeyEvent.KEYCODE_DPAD_UP),
    DOWN(ShortcutGroup.PAGE, KeyEvent.KEYCODE_DPAD_DOWN),
    LEFT(ShortcutGroup.PAGE, KeyEvent.KEYCODE_DPAD_LEFT),
    RIGHT(ShortcutGroup.PAGE, KeyEvent.KEYCODE_DPAD_RIGHT),

    NEW_BOOK(ShortcutGroup.LIBRARY, KeyEvent.KEYCODE_N, ctrl = true),
    FIND_BOOK(ShortcutGroup.LIBRARY, KeyEvent.KEYCODE_F, ctrl = true);

    val arrow get() = this == UP || this == DOWN || this == LEFT || this == RIGHT
    /** Tetap berlaku saat mengetik; yang lain milik kolom teksnya. */
    val whileTyping get() = this == CANCEL || this == SAVE || this == FIND || this == NEW_BOOK || this == FIND_BOOK
    /** Tombol yang juga dipakai sistem untuk berpindah antar tombol di layar. */
    val moves get() = arrow || this == NEXT || this == PREVIOUS || this == FIRST || this == LAST

    val label get() = when (this) {
        UNDO -> tr("Urungkan")
        REDO -> tr("Ulangi")
        COPY -> tr("Salin yang terpilih")
        CUT -> tr("Potong yang terpilih")
        PASTE -> tr("Tempel")
        DUPLICATE -> tr("Duplikat")
        SELECT_ALL -> tr("Pilih semua")
        DELETE -> tr("Hapus yang terpilih")
        CANCEL -> tr("Batal atau tutup panel")
        SAVE -> tr("Simpan sekarang")
        FIND -> tr("Cari di buku ini")
        PEN -> tr("Pena")
        PENCIL -> tr("Pensil")
        HIGHLIGHTER -> tr("Stabilo")
        ERASER -> tr("Penghapus")
        SELECT -> tr("Pilih")
        SHAPE -> tr("Bentuk")
        TEXT -> tr("Teks")
        HAND -> tr("Geser")
        NEXT -> tr("Halaman berikutnya")
        PREVIOUS -> tr("Halaman sebelumnya")
        FIRST -> tr("Halaman pertama")
        LAST -> tr("Halaman terakhir")
        NEW_PAGE -> tr("Tambah halaman")
        ZOOM_IN -> tr("Perbesar")
        ZOOM_OUT -> tr("Perkecil")
        FIT -> tr("Pas di layar")
        UP, DOWN, LEFT, RIGHT -> tr("Gulir, atau geser yang terpilih")
        NEW_BOOK -> tr("Buku baru")
        FIND_BOOK -> tr("Cari buku")
    }

    /** Tombol-tombolnya seperti yang tertulis di keyboard. */
    val keys: List<String> get() = listOfNotNull("Ctrl".takeIf { ctrl }, "Shift".takeIf { shift }, when (code) {
        KeyEvent.KEYCODE_FORWARD_DEL -> "Delete"
        KeyEvent.KEYCODE_ESCAPE -> "Esc"
        KeyEvent.KEYCODE_ENTER -> "Enter"
        KeyEvent.KEYCODE_PAGE_DOWN -> "Page Down"
        KeyEvent.KEYCODE_PAGE_UP -> "Page Up"
        KeyEvent.KEYCODE_MOVE_HOME -> "Home"
        KeyEvent.KEYCODE_MOVE_END -> "End"
        KeyEvent.KEYCODE_EQUALS -> "+"
        KeyEvent.KEYCODE_MINUS -> "-"
        KeyEvent.KEYCODE_0 -> "0"
        KeyEvent.KEYCODE_DPAD_UP -> "↑"
        KeyEvent.KEYCODE_DPAD_DOWN -> "↓"
        KeyEvent.KEYCODE_DPAD_LEFT -> "←"
        KeyEvent.KEYCODE_DPAD_RIGHT -> "→"
        in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z -> ('A' + (code - KeyEvent.KEYCODE_A)).toString()
        else -> ""
    })

    companion object {
        /** Cara lain menekan pintasan yang sama. */
        private fun same(code: Int) = when (code) {
            KeyEvent.KEYCODE_DEL -> KeyEvent.KEYCODE_FORWARD_DEL
            KeyEvent.KEYCODE_PLUS, KeyEvent.KEYCODE_NUMPAD_ADD -> KeyEvent.KEYCODE_EQUALS
            KeyEvent.KEYCODE_NUMPAD_SUBTRACT -> KeyEvent.KEYCODE_MINUS
            KeyEvent.KEYCODE_NUMPAD_0 -> KeyEvent.KEYCODE_0
            KeyEvent.KEYCODE_NUMPAD_ENTER -> KeyEvent.KEYCODE_ENTER
            KeyEvent.KEYCODE_SPACE -> KeyEvent.KEYCODE_PAGE_DOWN
            else -> code
        }

        /** Pintasan untuk tombol [code], di rak buku ([library]) atau di lembar tulis. */
        fun of(code: Int, ctrl: Boolean, shift: Boolean, library: Boolean): Shortcut? {
            if (ctrl && shift) return REDO.takeIf { !library && code == KeyEvent.KEYCODE_Z }
            val key = same(code)
            // Ctrl dan + biasanya ditekan bersama Shift; huruf dengan Shift tetap memilih alat.
            return entries.firstOrNull { it.code == key && it.ctrl == ctrl && (it == CANCEL || (it.group == ShortcutGroup.LIBRARY) == library) }
        }
    }
}

/**
 * Meneruskan keyboard ke layar paling atas yang mendengarkan. Tombol yang sudah dipakai kolom teks atau tombol yang
 * sedang disorot tidak sampai ke sini, dan jendela dialog punya papan ketiknya sendiri.
 */
object ShortcutKeys {
    internal class Screen(val library: Boolean, val on: (Shortcut) -> Boolean)
    private val screens = ArrayList<Screen>()

    internal fun add(s: Screen) { screens.add(s) }
    internal fun remove(s: Screen) { screens.remove(s) }

    /** Tab ditekan sejak sentuhan terakhir: panah dan Page Down berpindah antar tombol, seperti biasa di Android. */
    private var tabbing = false
    fun touched() { tabbing = false }

    /** Panah dan Page Down menggulir halaman, jadi harus didahulukan dari perpindahan antar tombol. */
    fun early(e: KeyEvent, typing: Boolean): Boolean {
        if (e.keyCode == KeyEvent.KEYCODE_TAB) tabbing = true else if (e.keyCode == KeyEvent.KEYCODE_ESCAPE) tabbing = false
        val library = screens.lastOrNull()?.library ?: return false
        if (typing || tabbing || Shortcut.of(e.keyCode, e.isCtrlPressed, e.isShiftPressed, library)?.moves != true) return false
        return key(e)
    }

    fun key(e: KeyEvent, typing: Boolean = false): Boolean {
        if (e.action != KeyEvent.ACTION_DOWN || e.isAltPressed || e.isMetaPressed) return false
        val top = screens.lastOrNull() ?: return false
        val s = Shortcut.of(e.keyCode, e.isCtrlPressed, e.isShiftPressed, top.library) ?: return false
        if (typing && !s.whileTyping) return false
        // Ditahan: hanya menggulir dan memperbesar yang berulang.
        if (e.repeatCount > 0 && !s.arrow && s != Shortcut.ZOOM_IN && s != Shortcut.ZOOM_OUT && s != Shortcut.UNDO && s != Shortcut.REDO) return true
        return top.on(s)
    }

    /** Untuk daftar pintasan bawaan Android (Meta + /). */
    fun groups(): List<KeyboardShortcutGroup> = ShortcutGroup.entries.map { g ->
        KeyboardShortcutGroup(g.label, Shortcut.entries.filter { it.group == g }.distinctBy { it.label }.map {
            KeyboardShortcutInfo(it.label, it.code, if (it.ctrl) KeyEvent.META_CTRL_ON else 0)
        })
    }
}

/** Selama terpasang, pintasan keyboard dikirim ke [on] (true = dipakai). */
@Composable
internal fun ListenShortcuts(library: Boolean = false, on: (Shortcut) -> Boolean) {
    val now by rememberUpdatedState(on)
    DisposableEffect(library) {
        val s = ShortcutKeys.Screen(library) { now(it) }
        ShortcutKeys.add(s)
        onDispose { ShortcutKeys.remove(s) }
    }
}

/** Satu pintasan di Pengaturan: kegunaannya dan tombolnya. */
@Composable
internal fun ShortcutRow(label: String, keys: List<String>) {
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = TextPrimary, fontSize = 14.sp, lineHeight = 20.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            keys.forEach { k ->
                Text(k, Modifier.background(ChromeRaised, Radii.small).border(1.dp, ChromeBorder, Radii.small).padding(horizontal = 9.dp, vertical = 4.dp),
                    color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
