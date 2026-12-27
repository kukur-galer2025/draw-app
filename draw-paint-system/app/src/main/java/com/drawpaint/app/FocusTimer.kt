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
import com.drawpaint.app.data.Focus
import com.drawpaint.app.data.FocusPhase
import com.drawpaint.app.data.FocusState
import com.drawpaint.app.data.StudyStats
import com.drawpaint.app.data.quietly
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import android.app.Notification

/**
 * Timer fokus: sisa waktunya tampil di notifikasi, dan menit yang selesai masuk ke statistik belajar. Akhir sesi
 * dijaga oleh alarm (aplikasi boleh ditutup) dan hitungan di dalam aplikasi (tepat waktu tanpa izin alarm).
 */
object FocusTimer {
    private const val PREFS = "focus_timer"
    private const val KEY = "state"
    private const val RUN_CHANNEL = "focus_running"
    private const val DONE_CHANNEL = "focus_done"
    private const val RUN_ID = 41
    private const val DONE_ID = 42
    const val ACTION_CHECK = "com.drawpaint.app.FOCUS_CHECK"
    const val ACTION_PAUSE = "com.drawpaint.app.FOCUS_PAUSE"
    const val ACTION_STOP = "com.drawpaint.app.FOCUS_STOP"
    const val ACTION_AGAIN = "com.drawpaint.app.FOCUS_AGAIN"
    const val EXTRA_MINUTES = "minutes"

    private val _state = MutableStateFlow<FocusState?>(null)
    val state: StateFlow<FocusState?> = _state
    private var ticker: Job? = null

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Lama sesi yang terakhir dipilih. */
    fun minutes(c: Context) = prefs(c).getInt(EXTRA_MINUTES, Focus.DEFAULT).takeIf { it in Focus.CHOICES } ?: Focus.DEFAULT

    @Synchronized
    fun start(c: Context, minutes: Int) {
        prefs(c).edit().putInt(EXTRA_MINUTES, minutes).apply()
        NotificationManagerCompat.from(c).cancel(DONE_ID)
        apply(c, Focus.start(minutes, System.currentTimeMillis()))
    }

    @Synchronized
    fun togglePause(c: Context) {
        check(c)
        val s = _state.value ?: return
        val now = System.currentTimeMillis()
        apply(c, if (s.paused) Focus.resume(s, now) else Focus.pause(s, now))
    }

    @Synchronized
    fun stop(c: Context) {
        check(c)
        val step = Focus.stop(_state.value ?: return, System.currentTimeMillis())
        credit(c, step.focusMinutes)
        apply(c, null)
    }

    /** Cocokkan dengan jam sekarang: dipanggil saat aplikasi dibuka, alarm berbunyi, dan hitungan di aplikasi habis. */
    @Synchronized
    fun check(c: Context) {
        val s = FocusState.parse(prefs(c).getString(KEY, null))
        if (s == null) { _state.value = null; return }
        val step = Focus.advance(s, System.currentTimeMillis())
        credit(c, step.focusMinutes)
        apply(c, step.state)
        step.finished?.let { announce(c, it, s, resting = step.state != null) }
    }

    private fun credit(c: Context, minutes: Int) {
        if (minutes > 0) quietly { StudyStats.of(c.applicationContext).recordFocus(minutes) }
    }

    private fun apply(c: Context, s: FocusState?) {
        val app = c.applicationContext
        prefs(app).edit().apply { if (s == null) remove(KEY) else putString(KEY, s.json()) }.commit()
        _state.value = s
        ticker?.cancel()
        val alarms = app.getSystemService(AlarmManager::class.java)
        val main = broadcast(app, ACTION_CHECK, 0)
        val near = broadcast(app, ACTION_CHECK, 4)
        alarms?.cancel(main); alarms?.cancel(near)
        if (s != null && !s.paused) {
            if (ClassReminders.exactAllowed(app)) alarms?.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, s.endsAt, main)
            else {
                // Tanpa izin alarm tepat, yang boleh berbunyi saat perangkat tidur bisa mundur 3/4 dari lama sesinya. Yang
                // kedua mundur paling lama 10 menit (batas terkecil Android), tapi ditunda kalau perangkat tidur.
                alarms?.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, s.endsAt, main)
                alarms?.setWindow(AlarmManager.RTC_WAKEUP, s.endsAt, 10 * Focus.MINUTE, near)
            }
            ticker = DrawPaintApp.ioScope.launch {
                delay((s.endsAt - System.currentTimeMillis()).coerceAtLeast(0L) + 50)
                check(app)
            }
        }
        if (s == null) NotificationManagerCompat.from(app).cancel(RUN_ID) else showRunning(app, s)
    }

    private fun broadcast(c: Context, action: String, code: Int, minutes: Int = 0): PendingIntent = PendingIntent.getBroadcast(c, code,
        Intent(c, FocusReceiver::class.java).setAction(action).putExtra(EXTRA_MINUTES, minutes), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun openApp(c: Context): PendingIntent = PendingIntent.getActivity(c, 0,
        Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)

    private fun showRunning(c: Context, s: FocusState) {
        channel(c, RUN_CHANNEL, tr("Timer fokus berjalan"), NotificationManager.IMPORTANCE_LOW)
        val b = NotificationCompat.Builder(c, RUN_CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(if (s.phase == FocusPhase.FOCUS) tr("Sesi fokus") else tr("Istirahat"))
            .setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
            .setContentIntent(openApp(c))
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
        if (s.paused) b.setContentText(tr("Dijeda, sisa %1\$s", Focus.clock(s.left(0)))).setShowWhen(false)
        else b.setWhen(s.endsAt).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true)
        b.addAction(0, if (s.paused) tr("Lanjut") else tr("Jeda"), broadcast(c, ACTION_PAUSE, 1))
        b.addAction(0, tr("Berhenti"), broadcast(c, ACTION_STOP, 2))
        post(c, RUN_ID, b.build())
    }

    private fun announce(c: Context, finished: FocusPhase, s: FocusState, resting: Boolean) {
        channel(c, DONE_CHANNEL, tr("Sesi fokus selesai"), NotificationManager.IMPORTANCE_HIGH)
        val minutes = (s.focusMs / Focus.MINUTE).toInt()
        val b = NotificationCompat.Builder(c, DONE_CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(if (finished == FocusPhase.FOCUS) tr("%1\$s menit fokus selesai", minutes) else tr("Istirahat selesai"))
            .setContentText(if (resting) tr("Istirahat dulu %1\$s menit.", s.breakMs / Focus.MINUTE) else tr("Siap mulai sesi berikutnya?"))
            .setCategory(NotificationCompat.CATEGORY_ALARM).setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true).setContentIntent(openApp(c))
        if (!resting) b.addAction(0, tr("Mulai lagi"), broadcast(c, ACTION_AGAIN, 3, minutes))
        post(c, DONE_ID, b.build())
    }

    private fun channel(c: Context, id: String, name: String, importance: Int) {
        val nm = c.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(id) == null) nm.createNotificationChannel(NotificationChannel(id, name, importance))
    }

    private fun post(c: Context, id: Int, n: Notification) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        try { NotificationManagerCompat.from(c).notify(id, n) } catch (_: SecurityException) { /* izin dicabut tepat saat ini */ }
    }
}

class FocusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        DrawPaintApp.ioScope.launch {
            try {
                when (intent.action) {
                    FocusTimer.ACTION_PAUSE -> FocusTimer.togglePause(context)
                    FocusTimer.ACTION_STOP -> FocusTimer.stop(context)
                    FocusTimer.ACTION_AGAIN -> FocusTimer.start(context, intent.getIntExtra(FocusTimer.EXTRA_MINUTES, Focus.DEFAULT).coerceIn(1, 180))
                    else -> FocusTimer.check(context) // alarm, perangkat dinyalakan ulang, aplikasi diperbarui
                }
            } finally {
                pending.finish()
            }
        }
    }
}
