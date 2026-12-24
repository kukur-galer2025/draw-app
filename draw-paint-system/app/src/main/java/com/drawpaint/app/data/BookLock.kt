package com.drawpaint.app.data

import com.drawpaint.app.tr
import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal

/**
 * Kunci buku memakai kunci layar perangkat (sidik jari, wajah, PIN, pola, atau sandi), lewat BiometricPrompt bawaan
 * Android, jadi aplikasi tidak menyimpan PIN sendiri. Tanpa kunci layar, buku tidak bisa dikunci.
 */
object BookLock {
    /** Sedang menampilkan permintaan buka kunci (layar PIN bisa membuat aktivitas berhenti sebentar). */
    @Volatile var inProgress = false
        private set

    /** Perangkat punya kunci layar (syarat untuk mengunci buku). */
    fun available(context: Context): Boolean =
        context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true

    /**
     * Minta pengguna membuka kunci. [onResult] (di thread utama): true = berhasil. Kalau kunci layar perangkat
     * sudah dihapus, buku tetap bisa dibuka (tidak ada lagi yang bisa dipakai untuk memeriksa) dan [noLock] dipanggil.
     */
    fun authenticate(context: Context, title: String, noLock: () -> Unit = {}, onResult: (Boolean) -> Unit) {
        if (!available(context)) { noLock(); onResult(true); return }
        val builder = BiometricPrompt.Builder(context)
            .setTitle(title)
            .setSubtitle(tr("Buku ini dikunci. Buka dengan sidik jari, wajah, atau kunci layar."))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setAllowedAuthenticators(Authenticators.BIOMETRIC_WEAK or Authenticators.DEVICE_CREDENTIAL)
        } else {
            @Suppress("DEPRECATION")
            builder.setDeviceCredentialAllowed(true)
        }
        var done = false
        inProgress = true
        val finish = { ok: Boolean -> if (!done) { done = true; inProgress = false; onResult(ok) } }
        runCatching {
            builder.build().authenticate(CancellationSignal(), context.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = finish(true)
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = finish(false)
            })
        }.onFailure { finish(false) }
    }
}
