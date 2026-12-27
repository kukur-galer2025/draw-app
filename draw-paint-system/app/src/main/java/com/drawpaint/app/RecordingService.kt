package com.drawpaint.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaRecorder
import android.os.IBinder
import android.os.SystemClock
import com.drawpaint.app.data.cloud.CloudSync
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.Moments
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.data.quietly
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.os.Build

/**
 * NT-09: rekam suara sambil mencatat. Berjalan sebagai foreground service supaya
 * rekaman tetap jalan saat layar terkunci. Format AAC ADTS dipakai karena file tetap bisa diputar
 * walau aplikasi tertutup mendadak di tengah rekaman.
 */
class RecordingService : Service() {

    /** Waktu jeda tidak dihitung, jadi [elapsedMs] selalu sama dengan panjang audionya. */
    data class Active(
        val notebookId: String, val recordingId: String, val file: String, val startedElapsed: Long, val startedAt: Long,
        /** Jam saat dijeda; null = sedang merekam. */
        val pausedAt: Long? = null,
        val pausedMs: Long = 0,
    ) {
        val paused get() = pausedAt != null
        fun elapsedMs(now: Long = SystemClock.elapsedRealtime()) = (pausedAt ?: now) - startedElapsed - pausedMs
        fun pause(now: Long) = if (paused) this else copy(pausedAt = now)
        fun resume(now: Long) = pausedAt?.let { copy(pausedAt = null, pausedMs = pausedMs + now - it) } ?: this
    }

    private var recorder: MediaRecorder? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> start(
                intent.getStringExtra(EXTRA_NOTEBOOK) ?: return START_NOT_STICKY,
                intent.getStringExtra(EXTRA_RECORDING) ?: return START_NOT_STICKY,
                intent.getStringExtra(EXTRA_FILE) ?: return START_NOT_STICKY,
            )
            ACTION_STOP -> stopRecording()
            ACTION_STAR -> star()
            ACTION_PAUSE -> hold(true)
            ACTION_RESUME -> hold(false)
        }
        return START_NOT_STICKY
    }

    private fun start(notebookId: String, recordingId: String, path: String) {
        if (recorder != null) return
        if (Build.VERSION.SDK_INT >= 30) {
            startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIFICATION_ID, notification())
        }
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else @Suppress("DEPRECATION") MediaRecorder()
        val ok = runCatching {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.AAC_ADTS)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioChannels(1)
            r.setAudioSamplingRate(44_100)
            r.setAudioEncodingBitRate(96_000)
            File(path).parentFile?.mkdirs()
            r.setOutputFile(path)
            // Penyimpanan penuh atau mikrofon diambil alih: yang sudah terekam tetap disimpan.
            r.setOnErrorListener { _, _, _ -> _error.value = tr("Rekaman berhenti: mikrofon atau penyimpanan bermasalah"); stopRecording() }
            r.prepare()
            r.start()
        }.isSuccess
        if (!ok) {
            r.release()
            _error.value = tr("Mikrofon tidak bisa dipakai")
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        recorder = r
        stars = 0
        _active.value = Active(notebookId, recordingId, path, SystemClock.elapsedRealtime(), System.currentTimeMillis())
        refresh()
    }

    /** Jeda atau lanjutkan; audionya menyambung di file yang sama. */
    private fun hold(pause: Boolean) {
        val a = _active.value ?: run { stopSelf(); return }
        val r = recorder ?: return
        if (a.paused == pause) return
        if (!runCatching { if (pause) r.pause() else r.resume() }.isSuccess) { _error.value = tr("Rekaman tidak bisa dijeda di perangkat ini"); return }
        val now = SystemClock.elapsedRealtime()
        _active.value = if (pause) a.pause(now) else a.resume(now)
        refresh()
    }

    /** Tandai detik ini sebagai bagian penting (dari notifikasi, juga saat layar terkunci). */
    private fun star() {
        val a = _active.value ?: run { stopSelf(); return }
        DrawPaintApp.ioScope.launch {
            val n = markImportant(applicationContext, a).size
            // Rekaman bisa saja berhenti saat tanda ditulis: jangan munculkan notifikasinya lagi.
            withContext(Dispatchers.Main) { if (_active.value?.recordingId == a.recordingId) { stars = n; refresh() } }
        }
    }

    private var stars = 0
    private fun refresh() = getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification())

    private fun stopRecording() {
        recorder?.let { r -> quietly { r.stop() }; r.release() }
        recorder = null
        _active.value?.let { a -> DrawPaintApp.ioScope.launch { runCatching { CloudSync.recordingStopped(applicationContext, a.notebookId) } } }
        _active.value = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        recorder?.let { r -> quietly { r.stop() }; r.release() }
        recorder = null
        _active.value = null
        super.onDestroy()
    }

    private fun notification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, tr("Rekaman catatan"), NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE)
        fun action(code: Int, label: String, id: String) = Notification.Action.Builder(null, label,
            PendingIntent.getService(this, code, Intent(this, RecordingService::class.java).setAction(id), PendingIntent.FLAG_IMMUTABLE)).build()
        val a = _active.value
        val paused = a?.paused == true
        val b = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(if (paused) tr("Rekaman dijeda") else tr("Merekam suara"))
            .setContentText(if (stars > 0) tr("%1\$s bagian penting ditandai", stars) else tr("Rekaman tersambung dengan tulisan di catatan"))
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
        // Lama rekaman berjalan sendiri di notifikasi, dan berhenti saat dijeda.
        if (a != null && !paused) b.setUsesChronometer(true).setWhen(System.currentTimeMillis() - a.elapsedMs()).setShowWhen(true) else b.setShowWhen(false)
        return b.addAction(action(2, tr("Tandai penting"), ACTION_STAR))
            .addAction(if (paused) action(4, tr("Lanjutkan"), ACTION_RESUME) else action(3, tr("Jeda"), ACTION_PAUSE))
            .addAction(action(1, tr("Berhenti"), ACTION_STOP))
            .build()
    }

    companion object {
        private const val ACTION_START = "start"
        private const val ACTION_STOP = "stop"
        private const val ACTION_STAR = "star"
        private const val ACTION_PAUSE = "pause"
        private const val ACTION_RESUME = "resume"
        private const val EXTRA_NOTEBOOK = "nb"
        private const val EXTRA_RECORDING = "rec"
        private const val EXTRA_FILE = "file"
        private const val CHANNEL = "recording"
        private const val NOTIFICATION_ID = 7

        private val _active = MutableStateFlow<Active?>(null)
        val active: StateFlow<Active?> = _active
        private val _error = MutableStateFlow<String?>(null)
        val error: StateFlow<String?> = _error
        fun clearError() { _error.value = null }

        fun start(context: Context, notebookId: String, recordingId: String, file: File) {
            context.startForegroundService(Intent(context, RecordingService::class.java).setAction(ACTION_START)
                .putExtra(EXTRA_NOTEBOOK, notebookId).putExtra(EXTRA_RECORDING, recordingId).putExtra(EXTRA_FILE, file.path))
        }

        /** Tandai waktu sekarang di rekaman [a]. Memblokir. */
        fun markImportant(context: Context, a: Active): List<Long> {
            val at = a.elapsedMs()
            val file = NotebookStore(ArtworkStore(context)).momentsFile(a.notebookId, a.recordingId)
            return Moments.update(file) { Moments.add(it, at) }
        }

        fun pause(context: Context) = send(context, ACTION_PAUSE)
        fun resume(context: Context) = send(context, ACTION_RESUME)
        fun stop(context: Context) = send(context, ACTION_STOP)
        private fun send(context: Context, action: String) { context.startService(Intent(context, RecordingService::class.java).setAction(action)) }
    }
}
