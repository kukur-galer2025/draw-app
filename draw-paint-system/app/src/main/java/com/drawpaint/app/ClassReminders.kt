package com.drawpaint.app

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.ClassSchedule
import com.drawpaint.app.data.Exams
import com.drawpaint.app.data.NotebookStore
import kotlinx.coroutines.launch
import java.time.ZonedDateTime
import android.app.Notification

/**
 * Pengingat jadwal mingguan dan tanggal penting ([NoteReminders] untuk yang dibuat dari tulisan): satu alarm per buku untuk jadwal terdekatnya. Saat alarm berbunyi, notifikasi muncul
 * (ketuk = buka bukunya) dan alarm berikutnya dipasang. Dipasang ulang saat aplikasi dibuka, perangkat dinyalakan,
 * aplikasi diperbarui, dan jam/zona waktu berubah.
 */
object ClassReminders {
    const val ACTION_REMIND = "com.drawpaint.app.CLASS_REMINDER"
    const val ACTION_EXAM = "com.drawpaint.app.EXAM_REMINDER"
    const val ACTION_OPEN = "com.drawpaint.app.OPEN_NOTEBOOK"
    const val EXTRA_NOTEBOOK = "notebook_id"
    private const val CHANNEL = "class_schedule"
    private const val PREFS = "class_reminders"
    private const val KEY_IDS = "scheduled"
    private const val EXAM_CHANNEL = "exams"
    private const val KEY_EXAMS_SHOWN = "exams_shown"

    /** Pasang ulang semua alarm sesuai jadwal di semua buku. Aman dipanggil berulang kali. */
    fun rescheduleAll(context: Context) {
        val app = context.applicationContext
        val notebooks = NotebookStore(ArtworkStore(app))
        val books = runCatching { notebooks.list() }.getOrDefault(emptyList())
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val before = prefs.getStringSet(KEY_IDS, emptySet()).orEmpty()
        val now = ZonedDateTime.now()
        val scheduled = HashSet<String>()
        for (nb in books) {
            val next = ClassSchedule.next(nb.schedule, now) ?: continue
            set(app, nb.id, next.third.toInstant().toEpochMilli())
            scheduled.add(nb.id)
        }
        (before - scheduled).forEach { cancel(app, it) }
        prefs.edit().putStringSet(KEY_IDS, scheduled).apply()
        // Tanggal penting: satu alarm untuk pengingat terdekat dari semua buku.
        val exam = Exams.nextReminder(books.flatMap { it.exams }, now)
        if (exam != null) setAlarm(app, examIntent(app), exam.toInstant().toEpochMilli())
        else app.getSystemService(AlarmManager::class.java)?.cancel(examIntent(app))
        runCatching { NoteReminders.refresh(app, notebooks, books) }
        // Jadwal hari ini di widget ikut diperbarui (juga setiap alarm berbunyi dan setelah boot).
        runCatching { TodayWidget.refresh(app) }
    }

    /** Alarm bisa tepat waktu. Hanya di Android 12 izin "Alarm & pengingat" bisa dimatikan pengguna. */
    fun exactAllowed(context: Context): Boolean =
        Build.VERSION.SDK_INT < 31 || context.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() == true

    private fun alarmIntent(context: Context, notebookId: String): PendingIntent =
        PendingIntent.getBroadcast(context, notebookId.hashCode(),
            Intent(context, ClassReminderReceiver::class.java).setAction(ACTION_REMIND).putExtra(EXTRA_NOTEBOOK, notebookId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun examIntent(context: Context): PendingIntent =
        PendingIntent.getBroadcast(context, 0, Intent(context, ClassReminderReceiver::class.java).setAction(ACTION_EXAM),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun set(context: Context, notebookId: String, at: Long) = setAlarm(context, alarmIntent(context, notebookId), at)

    internal fun setAlarm(context: Context, pi: PendingIntent, at: Long) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        if (exactAllowed(context)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        else am.setWindow(AlarmManager.RTC_WAKEUP, at, 10 * 60_000L, pi) // tanpa izin alarm tepat: Android paling cepat menjamin dalam 10 menit
    }

    private fun cancel(context: Context, notebookId: String) {
        context.getSystemService(AlarmManager::class.java)?.cancel(alarmIntent(context, notebookId))
    }

    /** Intent untuk membuka buku dari notifikasi. */
    fun openIntent(context: Context, notebookId: String): PendingIntent =
        PendingIntent.getActivity(context, notebookId.hashCode(),
            Intent(context, MainActivity::class.java).setAction(ACTION_OPEN).putExtra(EXTRA_NOTEBOOK, notebookId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    internal fun notify(context: Context, notebookId: String) {
        val nb = runCatching { NotebookStore(ArtworkStore(context)).load(notebookId) }.getOrNull() ?: return
        val slot = ClassSchedule.due(nb.schedule, ZonedDateTime.now()) ?: return
        val nm = context.getSystemService(NotificationManager::class.java)
        // Dibuat ulang tiap kali supaya namanya mengikuti bahasa aplikasi; pilihan pengguna untuk salurannya tidak berubah.
        nm.createNotificationChannel(NotificationChannel(CHANNEL, tr("Jadwal mingguan"), NotificationManager.IMPORTANCE_HIGH)
            .apply { description = tr("Pengingat sebelum jadwalnya mulai, langsung membuka bukunya") })
        // Buku terkunci: nama bukunya tetap terlihat (dipilih sendiri oleh pengguna), isinya tidak.
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(nb.name)
            .setContentText(ClassSchedule.message(slot) + tr(" · ketuk untuk membuka catatan"))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openIntent(context, nb.id))
            .build()
        show(context, nb.id.hashCode(), n)
    }

    internal fun show(context: Context, id: Int, n: Notification): Boolean {
        // Android 13+: tanpa izin notifikasi, pengingat tidak bisa tampil.
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        return try {
            NotificationManagerCompat.from(context).notify(id, n); true
        } catch (_: SecurityException) {
            false // Izin dicabut tepat saat ini: lewati saja.
        }
    }

    /**
     * Tampilkan pengingat tanggal penting H-7/H-1 hari ini yang belum pernah tampil. Dipanggil setiap alarm dan setelah
     * perangkat dinyalakan, jadi pengingat tidak hilang walau perangkat mati saat jamnya tiba.
     */
    @Synchronized
    internal fun notifyExams(context: Context) {
        val books = runCatching { NotebookStore(ArtworkStore(context)).list() }.getOrDefault(emptyList())
        val now = ZonedDateTime.now()
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // Hanya kunci hari ini yang disimpan, jadi daftarnya tidak menumpuk.
        val shown = prefs.getStringSet(KEY_EXAMS_SHOWN, emptySet()).orEmpty().filter { it.startsWith("${now.toLocalDate()}|") }.toMutableSet()
        for (nb in books) for ((exam, _) in Exams.due(nb.exams, now)) {
            val key = "${now.toLocalDate()}|${nb.id}|${exam.title}|${exam.date}"
            if (key in shown) continue
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(EXAM_CHANNEL, tr("Tanggal penting"), NotificationManager.IMPORTANCE_HIGH)
                .apply { description = tr("Pengingat 7 hari dan 1 hari sebelumnya") })
            val n = NotificationCompat.Builder(context, EXAM_CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(nb.name)
                .setContentText(Exams.countdown(exam, now.toLocalDate()) + tr(" · ketuk untuk membuka catatan"))
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(openIntent(context, nb.id))
                .build()
            if (show(context, key.hashCode(), n)) shown.add(key)
        }
        prefs.edit().putStringSet(KEY_EXAMS_SHOWN, shown).apply()
    }
}

class ClassReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        DrawPaintApp.ioScope.launch {
            try {
                if (intent.action == ClassReminders.ACTION_REMIND) {
                    intent.getStringExtra(ClassReminders.EXTRA_NOTEBOOK)?.let { ClassReminders.notify(context, it) }
                }
                if (intent.action == NoteReminders.ACTION_DONE || intent.action == NoteReminders.ACTION_LATER) NoteReminders.answer(context, intent)
                ClassReminders.notifyExams(context)
                NoteReminders.notifyDue(context)
                // Selalu pasang alarm berikutnya (juga setelah boot, update, atau jam berubah).
                ClassReminders.rescheduleAll(context)
            } finally {
                pending.finish()
            }
        }
    }
}
