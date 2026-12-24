package com.drawpaint.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.ClassSchedule
import com.drawpaint.app.data.Exams
import com.drawpaint.app.data.NotebookStore
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZonedDateTime

/** Widget layar utama: buku catatan terakhir (ketuk = lanjut menulis) dan jadwal kuliah hari ini. */
class TodayWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        DrawPaintApp.ioScope.launch {
            try { refresh(context) } finally { pending.finish() }
        }
    }

    companion object {
        private const val EXAM_DAYS = 14L

        /** Perbarui semua widget yang terpasang. Aman dipanggil kapan saja (tidak melakukan apa-apa tanpa widget). */
        fun refresh(context: Context) {
            val app = context.applicationContext
            val manager = AppWidgetManager.getInstance(app) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(app, TodayWidget::class.java))
            if (ids.isEmpty()) return
            val books = runCatching { NotebookStore(ArtworkStore(app)).list() }.getOrDefault(emptyList())
            val last = books.maxByOrNull { it.updatedAt }
            val names = books.associate { it.id to (if (it.locked) "🔒 " else "") + it.name }
            val agenda = ClassSchedule.agenda(books.map { it.id to it.schedule }, ZonedDateTime.now())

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
            // Ujian dalam 14 hari ke depan, terdekat dulu.
            val today = LocalDate.now()
            val exams = books.flatMap { nb -> Exams.upcoming(nb.exams, today).map { nb.id to it } }
                .filter { Exams.daysLeft(it.second, today) <= EXAM_DAYS }.sortedBy { it.second.date }.take(3)
            val classes = if (agenda.isEmpty()) context.getString(R.string.w_no_class)
            else context.getString(R.string.w_today) + "\n" + agenda.joinToString("\n") { (id, slot) -> "${slot.time}  ${names[id]}" }
            views.setTextViewText(R.id.widget_schedule, (listOf(classes) + exams.map { (id, e) -> "🎯 ${Exams.countdown(e, today)} · ${names[id]}" }).joinToString("\n"))
            // Ketuk = buka buku kuliah terdekat hari ini, atau buku ujian terdekat.
            val target = agenda.firstOrNull()?.first ?: exams.firstOrNull()?.first
            views.setOnClickPendingIntent(R.id.widget_schedule, if (target != null) ClassReminders.openIntent(app, target) else openApp)
            manager.updateAppWidget(ids, views)
        }
    }
}
