package com.drawpaint.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.drawpaint.app.data.AppSettings
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.ClassSchedule
import com.drawpaint.app.data.Exams
import com.drawpaint.app.data.LastPage
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.data.Reminders
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/** Widget layar utama: catatan cepat, buku terakhir (ketuk = lanjut menulis), jadwal, dan tanggal penting hari ini. */
class TodayWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        DrawPaintApp.ioScope.launch {
            try { refresh(context) } finally { pending.finish() }
        }
    }

    companion object {
        private const val SOON_DAYS = 14L

        /** Perbarui semua widget yang terpasang. Aman dipanggil kapan saja (tidak melakukan apa-apa tanpa widget). */
        fun refresh(context: Context) {
            val app = context.applicationContext
            val manager = AppWidgetManager.getInstance(app) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(app, TodayWidget::class.java))
            if (ids.isEmpty()) return
            val notebooks = NotebookStore(ArtworkStore(app))
            val books = runCatching { notebooks.list() }.getOrDefault(emptyList())
            val last = LastPage.latest(books, AppSettings(app).lastPages)
            val names = books.associate { it.id to it.name }
            val now = ZonedDateTime.now()
            // Jadwal dan pengingat hari ini, urut jam: (menit, id buku, tulisannya).
            val agenda = (ClassSchedule.agenda(books.map { it.id to it.schedule }, now).map { (id, slot) -> Triple(slot.minute, id, "${slot.time}  ${names[id]}") } +
                books.flatMap { nb -> Reminders.open(Reminders.load(notebooks.remindersFile(nb.id))).filter { it.at.toLocalDate() == now.toLocalDate() }.map { r ->
                    val clock = r.at.format(DateTimeFormatter.ofPattern(I18n.clock, I18n.locale))
                    Triple(r.at.hour * 60 + r.at.minute, nb.id, "$clock  " + if (nb.locked) nb.name else r.text)
                } }).sortedBy { it.first }.take(5)

            val views = RemoteViews(app.packageName, R.layout.widget_today)
            val openApp = PendingIntent.getActivity(app, 0, Intent(app, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
            views.setOnClickPendingIntent(R.id.widget_root, openApp)
            views.setOnClickPendingIntent(R.id.widget_title, openApp)
            if (last != null) {
                views.setTextViewText(R.id.widget_last, context.getString(R.string.w_continue, names[last.id]))
                views.setOnClickPendingIntent(R.id.widget_last, ClassReminders.openIntent(app, last.id))
            } else {
                views.setTextViewText(R.id.widget_last, context.getString(R.string.w_first))
                views.setOnClickPendingIntent(R.id.widget_last, openApp)
            }
            views.setOnClickPendingIntent(R.id.widget_note, PendingIntent.getActivity(app, 0, QuickNoteEntry.intent(app), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            // Tanggal penting dalam 14 hari ke depan, terdekat dulu.
            val today = LocalDate.now()
            val dates = books.flatMap { nb -> Exams.upcoming(nb.exams, today).map { nb.id to it } }
                .filter { Exams.daysLeft(it.second, today) <= SOON_DAYS }.sortedBy { it.second.date }.take(3)
            val lines = agenda.map { it.third } + dates.map { (id, e) -> "${Exams.countdown(e, today)} · ${names[id]}" }
            views.setTextViewText(R.id.widget_schedule, if (lines.isEmpty()) context.getString(R.string.w_no_class) else lines.joinToString("\n"))
            // Ketuk = buka buku dengan jadwal terdekat hari ini, atau tanggal penting terdekat.
            val target = agenda.firstOrNull()?.second ?: dates.firstOrNull()?.first
            views.setOnClickPendingIntent(R.id.widget_day, if (target != null) ClassReminders.openIntent(app, target) else openApp)
            manager.updateAppWidget(ids, views)
        }
    }
}
