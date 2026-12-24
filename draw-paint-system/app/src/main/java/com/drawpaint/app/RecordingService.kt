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

/**
 * NT-09: rekam suara (misalnya dosen) sambil mencatat. Berjalan sebagai foreground service supaya
 * rekaman tetap jalan saat layar terkunci. Format AAC ADTS dipakai karena file tetap bisa diputar
 * walau aplikasi tertutup mendadak di tengah rekaman.
 */
class RecordingService : Service() {

    data class Active(val notebookId: String, val recordingId: String, val file: String, val startedElapsed: Long, val startedAt: Long) {
        fun elapsedMs() = SystemClock.elapsedRealtime() - startedElapsed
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
        }
        return START_NOT_STICKY
    }

    private fun start(notebookId: String, recordingId: String, path: String) {
        if (recorder != null) return
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIFICATION_ID, notification())
        }
        val r = if (android.os.Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else @Suppress("DEPRECATION") MediaRecorder()
        val ok = runCatching {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.AAC_ADTS)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioChannels(1)
            r.setAudioSamplingRate(44_100)
            r.setAudioEncodingBitRate(96_000)
            File(path).parentFile?.mkdirs()
            r.setOutputFile(path)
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
        _active.value = Active(notebookId, recordingId, path, SystemClock.elapsedRealtime(), System.currentTimeMillis())
    }

    /** Tandai detik ini sebagai bagian penting (dari notifikasi, juga saat layar terkunci). */
    private fun star() {
        val a = _active.value ?: run { stopSelf(); return }
        DrawPaintApp.ioScope.launch {
            val n = markImportant(applicationContext, a).size
            // Rekaman bisa saja berhenti saat tanda ditulis: jangan munculkan notifikasinya lagi.
            withContext(Dispatchers.Main) {
                if (_active.value?.recordingId == a.recordingId) getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(n))
            }
        }
    }

    private fun stopRecording() {
        recorder?.let { r -> quietly { r.stop() }; r.release() }
        recorder = null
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

    private fun notification(important: Int = 0): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, tr("Rekaman catatan"), NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, RecordingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE)
        val star = PendingIntent.getService(this, 2, Intent(this, RecordingService::class.java).setAction(ACTION_STAR),
            PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(tr("Merekam suara"))
            .setContentText(if (important > 0) tr("★ %1\$s bagian penting ditandai", important) else tr("Rekaman tersambung dengan tulisan di catatan"))
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, tr("★ Penting"), star).build())
            .addAction(Notification.Action.Builder(null, tr("Berhenti"), stop).build())
            .build()
    }

    companion object {
        private const val ACTION_START = "start"
        private const val ACTION_STOP = "stop"
        private const val ACTION_STAR = "star"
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

        fun stop(context: Context) {
            context.startService(Intent(context, RecordingService::class.java).setAction(ACTION_STOP))
        }
    }
}
