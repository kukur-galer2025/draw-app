package com.drawpaint.app

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.data.Reminder
import com.drawpaint.app.data.Reminders
import com.drawpaint.app.ui.NoteRequest
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Notifikasi untuk pengingat yang dibuat dari tulisan: satu alarm untuk yang paling dekat dari semua buku. Dipasang ulang
 * bersama [ClassReminders.rescheduleAll]. Yang terlewat selama perangkat mati muncul begitu dinyalakan.
 */
object NoteReminders {
    const val ACTION_DUE = "com.drawpaint.app.NOTE_REMINDER"
    const val ACTION_DONE = "com.drawpaint.app.NOTE_REMINDER_DONE"
    const val ACTION_LATER = "com.drawpaint.app.NOTE_REMINDER_LATER"
    const val ACTION_OPEN = "com.drawpaint.app.OPEN_PLACE"
    private const val CHANNEL = "note_reminders"
    private const val PREFS = "note_reminders"
    private const val KEY_SHOWN = "shown"
    private const val LATER_MINUTES = 60L

    /** Pengingat dan jamnya: ditunda atau berulang berarti boleh tampil lagi. */
    private fun key(r: Reminder) = "${r.id}|${r.at}"
    private fun notificationId(id: String) = id.hashCode()

    private fun all(notebooks: NotebookStore, books: List<Notebook>) = books.flatMap { nb -> Reminders.load(notebooks.remindersFile(nb.id)).map { nb to it } }

    /** Pasang alarm berikutnya, dan tarik notifikasi yang pengingatnya sudah diselesaikan atau dihapus di aplikasi. */
    @Synchronized
    internal fun refresh(context: Context, notebooks: NotebookStore, books: List<Notebook>) {
        val list = all(notebooks, books).map { it.second }
        val now = LocalDateTime.now()
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val shown = prefs.getStringSet(KEY_SHOWN, emptySet()).orEmpty()
        val waiting = list.filter { !it.done }.mapTo(HashSet(), ::key)
        val stale = shown - waiting
        if (stale.isNotEmpty()) {
            stale.forEach { NotificationManagerCompat.from(context).cancel(notificationId(it.substringBefore('|'))) }
            prefs.edit().putStringSet(KEY_SHOWN, shown - stale).apply()
        }
        val alarm = PendingIntent.getBroadcast(context, 0, Intent(context, ClassReminderReceiver::class.java).setAction(ACTION_DUE), FLAGS)
        val next = Reminders.nextAlarm(list, now)
        if (next != null) ClassReminders.setAlarm(context, alarm, next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
        else context.getSystemService(AlarmManager::class.java)?.cancel(alarm)
    }

    /** Tampilkan yang jamnya sudah tiba dan belum pernah tampil. */
    @Synchronized
    internal fun notifyDue(context: Context) {
        val notebooks = NotebookStore(ArtworkStore(context))
        val books = runCatching { notebooks.list() }.getOrDefault(emptyList())
        val now = LocalDateTime.now()
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val shown = prefs.getStringSet(KEY_SHOWN, emptySet()).orEmpty().toMutableSet()
        val before = shown.size
        for (nb in books) for (r in Reminders.due(Reminders.load(notebooks.remindersFile(nb.id)), now)) {
            if (key(r) !in shown && ClassReminders.show(context, notificationId(r.id), build(context, nb, r, now))) shown.add(key(r))
        }
        if (shown.size != before) prefs.edit().putStringSet(KEY_SHOWN, shown).apply()
    }

    private fun build(context: Context, nb: Notebook, r: Reminder, now: LocalDateTime) = NotificationCompat.Builder(context, CHANNEL).apply {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL, tr("Pengingat dari catatan"), NotificationManager.IMPORTANCE_HIGH)
            .apply { description = tr("Pengingat yang kamu buat dari tulisanmu") })
        setSmallIcon(R.drawable.ic_notification)
        // Isi buku terkunci tidak boleh terbaca tanpa membuka kuncinya.
        setContentTitle(if (nb.locked) nb.name else r.text)
        setContentText(if (nb.locked) tr("Ada pengingat di buku ini") else "${Reminders.whenLabel(r.at, now.toLocalDate())} · ${nb.name}")
        setCategory(NotificationCompat.CATEGORY_REMINDER)
        setPriority(NotificationCompat.PRIORITY_HIGH)
        setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        setAutoCancel(true)
        setContentIntent(PendingIntent.getActivity(context, notificationId(r.id), Intent(context, MainActivity::class.java).setAction(ACTION_OPEN)
            .putExtra("notebook", nb.id).putExtra("page", r.pageId).putExtra("box", r.box())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP), FLAGS))
        fun answer(action: String) = PendingIntent.getBroadcast(context, notificationId(r.id),
            Intent(context, ClassReminderReceiver::class.java).setAction(action).putExtra("notebook", nb.id).putExtra("reminder", r.id), FLAGS)
        addAction(0, tr("Selesai"), answer(ACTION_DONE))
        addAction(0, tr("Tunda 1 jam"), answer(ACTION_LATER))
    }.build()

    /** Tombol di notifikasinya. */
    internal fun answer(context: Context, intent: Intent) {
        val book = intent.getStringExtra("notebook") ?: return
        val id = intent.getStringExtra("reminder") ?: return
        val now = LocalDateTime.now()
        NotificationManagerCompat.from(context).cancel(notificationId(id))
        val file = NotebookStore(ArtworkStore(context)).remindersFile(book)
        if (!file.exists()) return
        Reminders.update(file) { all -> all.map { r ->
            if (r.id != id || r.done) r else if (intent.action == ACTION_DONE) Reminders.finish(r, now) else Reminders.snooze(r, LATER_MINUTES, now)
        } }
    }

    internal fun placeFrom(intent: Intent): NoteRequest.Place? =
        intent.getStringExtra("notebook")?.let { NoteRequest.Place(it, intent.getStringExtra("page").orEmpty(), intent.getFloatArrayExtra("box")?.takeIf { b -> b.size == 4 }) }

    private const val FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
}
