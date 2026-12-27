package com.drawpaint.app

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.data.cloud.AlertKind
import com.drawpaint.app.data.cloud.AlertPage
import com.drawpaint.app.data.cloud.Alerts
import com.drawpaint.app.data.cloud.ApiException
import com.drawpaint.app.data.cloud.Cloud
import com.drawpaint.app.data.cloud.CloudLink
import com.drawpaint.app.data.cloud.CommentAlert
import java.util.concurrent.TimeUnit
import java.io.IOException

/** Komentar yang dibuka dari notifikasi atau daftar pemberitahuan (id server). */
data class CommentTarget(val notebookId: String, val pageId: String, val threadId: String)

/**
 * Notifikasi komentar. Tanpa layanan push: aplikasi memeriksa server kira-kira tiap 15 menit, dan Android bisa
 * menundanya saat perangkat menghemat baterai. Selama aplikasi terbuka, loncengnya yang diperbarui.
 */
object CommentAlerts {
    const val ACTION_OPEN = "com.drawpaint.app.OPEN_COMMENT"
    private const val CHANNEL = "comments"
    private const val WORK = "comment_alerts"
    private const val MAX_SHOWN = 5

    /** Aplikasi sedang terlihat: tidak perlu notifikasi sistem. */
    @Volatile var foreground = false

    private fun prefs(context: Context) = context.getSharedPreferences("comment_alerts", Context.MODE_PRIVATE)

    fun schedule(context: Context, signedIn: Boolean) {
        val wm = WorkManager.getInstance(context)
        if (!signedIn) { wm.cancelUniqueWork(WORK); return }
        wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<CommentAlertWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build())
    }

    /** Yang sudah terlihat di lonceng tidak perlu jadi notifikasi lagi. */
    fun seen(context: Context, userId: Long, page: AlertPage) {
        val newest = page.alerts.maxOfOrNull { it.id } ?: ""
        val key = "last_$userId"
        val p = prefs(context)
        if (!p.contains(key) || newest > p.getString(key, "").orEmpty()) p.edit().putString(key, newest).apply()
    }

    suspend fun check(context: Context) {
        val account = Cloud.get(context).account
        val user = account.user.value ?: return
        if (!account.signedIn) return
        val key = "last_${user.id}"
        val last = prefs(context).getString(key, null)
        val page = Alerts.load(Cloud.get(context).api, last?.ifEmpty { null }, unreadOnly = last != null)
        // Pertama kali masuk: komentar lama cukup ada di lonceng.
        if (last != null && !foreground) {
            val store = ArtworkStore(context)
            val locked = NotebookStore(store).list().filter { it.locked }.mapNotNull { CloudLink.load(store, it.id)?.remoteId }.toSet()
            page.alerts.take(MAX_SHOWN).reversed().forEach { show(context, it, it.notebookId in locked) }
        }
        seen(context, user.id, page)
    }

    fun title(a: CommentAlert): String = when (a.kind) {
        AlertKind.MENTION -> tr("%1\$s menyebutmu", a.userName.ifEmpty { tr("Seseorang") })
        AlertKind.REPLY -> tr("%1\$s membalas komentar", a.userName.ifEmpty { tr("Seseorang") })
        AlertKind.COMMENT -> tr("%1\$s berkomentar", a.userName.ifEmpty { tr("Seseorang") })
    }

    fun permitted(context: Context) = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun show(context: Context, a: CommentAlert, locked: Boolean) {
        if (!permitted(context)) return
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, tr("Komentar"), NotificationManager.IMPORTANCE_DEFAULT)
                .apply { description = tr("Komentar baru, balasan, dan saat namamu disebut") })
        }
        val open = PendingIntent.getActivity(context, a.threadId.hashCode(),
            Intent(context, MainActivity::class.java).setAction(ACTION_OPEN)
                .putExtra("notebook", a.notebookId).putExtra("page", a.pageId).putExtra("thread", a.threadId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title(a))
            // Isi buku terkunci tidak boleh terbaca tanpa membuka kuncinya.
            .setContentText(if (locked) a.notebookTitle else a.body)
            .setSubText(a.notebookTitle)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setContentIntent(open)
        if (!locked) n.setStyle(NotificationCompat.BigTextStyle().bigText(a.body))
        try { NotificationManagerCompat.from(context).notify(a.threadId.hashCode(), n.build()) } catch (_: SecurityException) { /* izin baru saja dicabut */ }
    }

    /** Utas sudah dibuka: notifikasinya tidak perlu lagi. */
    fun dismiss(context: Context, threadId: String) = NotificationManagerCompat.from(context).cancel(threadId.hashCode())

    fun targetFrom(intent: Intent): CommentTarget? {
        val nb = intent.getStringExtra("notebook") ?: return null
        return CommentTarget(nb, intent.getStringExtra("page").orEmpty(), intent.getStringExtra("thread") ?: return null)
    }
}

class CommentAlertWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        CommentAlerts.check(applicationContext)
        Result.success()
    } catch (e: ApiException) {
        if (e.status >= 500) Result.retry() else Result.success() // sesi berakhir: tidak ada gunanya mengulang
    } catch (_: IOException) {
        Result.retry()
    }
}
