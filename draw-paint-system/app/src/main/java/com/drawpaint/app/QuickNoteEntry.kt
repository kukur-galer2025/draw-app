package com.drawpaint.app

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.TileService
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat

/** Jalan pintas ke catatan cepat: tahan ikon aplikasi, atau tombol di panel Setelan Cepat. */
object QuickNoteEntry {
    const val ACTION = "com.drawpaint.app.QUICK_NOTE"

    fun intent(context: Context): Intent = Intent(context, MainActivity::class.java).setAction(ACTION)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    /** Dipasang dari kode supaya namanya mengikuti bahasa aplikasi. */
    fun publish(context: Context) {
        ShortcutManagerCompat.setDynamicShortcuts(context, listOf(
            ShortcutInfoCompat.Builder(context, "quick_note").setShortLabel(tr("Catatan cepat")).setLongLabel(tr("Tulis catatan cepat"))
                .setIcon(IconCompat.createWithResource(context, R.drawable.ic_shortcut_note)).setIntent(intent(context)).build(),
        ))
    }
}

class QuickNoteTile : TileService() {
    override fun onClick() {
        super.onClick()
        unlockAndRun {
            val i = QuickNoteEntry.intent(this)
            if (Build.VERSION.SDK_INT >= 34) {
                startActivityAndCollapse(PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            } else {
                @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
                startActivityAndCollapse(i)
            }
        }
    }
}
