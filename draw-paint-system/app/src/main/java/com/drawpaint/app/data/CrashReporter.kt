package com.drawpaint.app.data

import com.drawpaint.app.tr
import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * QA-02: crash dicatat ke file lokal. Laporan baru dikirim setelah pengguna mengizinkan,
 * lewat share sheet (tidak ada server).
 */
object CrashReporter {
    private const val FILE = "crash/last.txt"

    fun install(context: Context) {
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try { write(appContext, thread, error) } catch (_: Throwable) { }
            previous?.uncaughtException(thread, error)
        }
    }

    fun pending(context: Context): String? {
        val f = File(context.filesDir, FILE)
        return if (f.exists()) f.readText() else null
    }

    fun clear(context: Context) { File(context.filesDir, FILE).delete() }

    private fun write(context: Context, thread: Thread, error: Throwable) {
        val sw = StringWriter()
        error.printStackTrace(PrintWriter(sw))
        val version = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull()
        val text = buildString {
            appendLine("Prima-Notes crash report")
            appendLine(tr("Waktu: %1\$s", SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())))
            appendLine(tr("Versi aplikasi: %1\$s", version))
            appendLine(tr("Perangkat: %1\$s %2\$s (%3\$s)", Build.MANUFACTURER, Build.MODEL, Build.DEVICE))
            appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Thread: ${thread.name}")
            appendLine()
            append(sw.toString())
        }
        val f = File(context.filesDir, FILE)
        f.parentFile?.mkdirs()
        f.writeText(text)
    }
}
