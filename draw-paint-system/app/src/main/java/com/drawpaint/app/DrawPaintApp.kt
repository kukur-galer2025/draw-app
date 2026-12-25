package com.drawpaint.app

import android.app.Application
import com.drawpaint.app.data.CrashReporter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class DrawPaintApp : Application() {
    override fun onCreate() {
        super.onCreate()
        I18n.update(resources.configuration.locales[0])
        CrashReporter.install(this)
        // Pengingat jadwal kuliah: pastikan alarm berikutnya terpasang (mis. setelah aplikasi diperbarui).
        com.drawpaint.app.data.NotebookStore.defaultVectorInk = com.drawpaint.app.data.AppSettings(this).vectorInk
        ioScope.launch { runCatching { ClassReminders.rescheduleAll(this@DrawPaintApp) } }
        ioScope.launch { runCatching { FocusTimer.check(this@DrawPaintApp) } }
        ioScope.launch { runCatching { QuickNoteEntry.publish(this@DrawPaintApp) } }
        ioScope.launch { runCatching { CommentAlerts.schedule(this@DrawPaintApp, com.drawpaint.app.data.cloud.CloudAccount.get(this@DrawPaintApp).signedIn) } }
        // Isi Sampah yang lewat 30 hari dihapus permanen.
        ioScope.launch { runCatching { com.drawpaint.app.data.Trash(com.drawpaint.app.data.ArtworkStore(this@DrawPaintApp)).purge() } }
    }

    companion object {
        /** Simpan dan ekspor tetap berjalan walau layar editor sudah ditutup. */
        val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** Semua simpanan isi karya dan halaman lewat sini. */
        val saves = com.drawpaint.app.data.SaveQueue(ioScope)
    }
}
