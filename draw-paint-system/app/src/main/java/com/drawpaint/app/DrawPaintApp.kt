package com.drawpaint.app

import android.app.Application
import com.drawpaint.app.data.CrashReporter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import com.drawpaint.app.data.AppSettings
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.Fonts
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.data.PdfSource
import com.drawpaint.app.data.Reminders
import com.drawpaint.app.data.SaveQueue
import com.drawpaint.app.data.Trash
import com.drawpaint.app.data.cloud.CloudAccount
import com.drawpaint.app.engine.TextArt

class DrawPaintApp : Application() {
    override fun onCreate() {
        super.onCreate()
        I18n.update(resources.configuration.locales[0])
        CrashReporter.install(this)
        TextArt.fonts = Fonts.get(this)::resolve
        // Pengingat jadwal: pastikan alarm berikutnya terpasang (mis. setelah aplikasi diperbarui).
        NotebookStore.defaultVectorInk = AppSettings(this).vectorInk
        ioScope.launch { runCatching { ClassReminders.rescheduleAll(this@DrawPaintApp) } }
        // Pengingat berubah dari mana pun (editor, Hari ini, notifikasi, perangkat lain): alarmnya mengikuti.
        ioScope.launch { Reminders.version.drop(1).collectLatest { delay(400); runCatching { ClassReminders.rescheduleAll(this@DrawPaintApp) } } }
        ioScope.launch { runCatching { FocusTimer.check(this@DrawPaintApp) } }
        ioScope.launch { runCatching { QuickNoteEntry.publish(this@DrawPaintApp) } }
        ioScope.launch { runCatching { CommentAlerts.schedule(this@DrawPaintApp, CloudAccount.get(this@DrawPaintApp).signedIn) } }
        // Isi Sampah yang lewat 30 hari dihapus permanen.
        ioScope.launch { runCatching { ArtworkStore(this@DrawPaintApp).let { Trash(it).purge(); PdfSource.sweep(it) } } }
    }

    companion object {
        /** Simpan dan ekspor tetap berjalan walau layar editor sudah ditutup. */
        val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** Semua simpanan isi karya dan halaman lewat sini. */
        val saves = SaveQueue(ioScope)
    }
}
