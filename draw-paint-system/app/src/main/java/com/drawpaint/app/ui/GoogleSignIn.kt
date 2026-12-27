package com.drawpaint.app.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.ClearCredentialException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.GetCredentialProviderConfigurationException
import androidx.credentials.exceptions.GetCredentialUnsupportedException
import androidx.credentials.exceptions.NoCredentialException
import com.drawpaint.app.R
import com.drawpaint.app.tr
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException

/**
 * Pemilih akun Google milik Google Play services. Aplikasi hanya menerima token masuk yang ditujukan untuk server; kata sandi
 * Google tidak pernah lewat sini.
 */
internal object GoogleSignIn {
    /** Alasan gagal dalam kalimat yang siap ditampilkan. */
    class Failed(message: String) : Exception(message)

    /** Token dari akun yang dipilih, atau null kalau pemilihnya ditutup. */
    suspend fun ask(context: Context, clientId: String): String? {
        val screen = context.activity() ?: throw Failed(tr("Google tidak bisa dibuka. Coba lagi, atau masuk dengan email."))
        val request = GetCredentialRequest.Builder().addCredentialOption(GetSignInWithGoogleOption.Builder(clientId).build()).build()
        val answer = try {
            CredentialManager.create(screen).getCredential(screen, request).credential
        } catch (e: GetCredentialException) {
            throw Failed(whyNot(e) ?: return null)
        }
        if (answer !is CustomCredential || !answer.type.startsWith(GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL)) {
            throw Failed(tr("Google tidak bisa dibuka. Coba lagi, atau masuk dengan email."))
        }
        return try { GoogleIdTokenCredential.createFrom(answer.data).idToken } catch (_: GoogleIdTokenParsingException) {
            throw Failed(tr("Google tidak bisa dibuka. Coba lagi, atau masuk dengan email."))
        }
    }

    /** Kalimat untuk kegagalan [e], atau null kalau pengguna sendiri yang menutupnya. */
    fun whyNot(e: GetCredentialException): String? = when (e) {
        // Google memakai jenis yang sama untuk "ditutup" dan "aplikasi ini belum terdaftar"; bedanya hanya di pesannya.
        is GetCredentialCancellationException ->
            if (e.message?.contains("reauth", ignoreCase = true) == true) tr("Google belum mengenali aplikasi ini. Coba lagi nanti, atau masuk dengan email.") else null
        is NoCredentialException -> tr("Belum ada akun Google di perangkat ini. Tambahkan di setelan Android, atau masuk dengan email.")
        is GetCredentialProviderConfigurationException, is GetCredentialUnsupportedException ->
            tr("Masuk dengan Google butuh Google Play services versi terbaru.")
        else -> tr("Google tidak bisa dibuka. Coba lagi, atau masuk dengan email.")
    }

    /** Setelah keluar, pemilih akun tampil lagi dan tidak langsung memakai akun yang tadi. */
    suspend fun forget(context: Context) {
        try { CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest()) } catch (_: ClearCredentialException) { /* tidak ada yang perlu dilupakan */ }
    }

    private tailrec fun Context.activity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.activity()
        else -> null
    }
}

/** Tombol sesuai pedoman Google: logo berwarna asli di atas warna netral. */
@Composable
internal fun GoogleButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val dark = AppTheme.dark
    Row(
        modifier.pressScale(source).heightIn(min = 48.dp).clip(Radii.button).background(if (dark) Color(0xFF131314) else Color.White)
            .border(if (focused) 2.dp else 1.dp, if (focused) TextPrimary else if (dark) Color(0xFF8E918F) else Color(0xFF747775), Radii.button)
            .clickable(source, LocalIndication.current, enabled, role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
    ) {
        Image(painterResource(R.drawable.ic_google), null, Modifier.size(20.dp))
        Text(tr("Lanjutkan dengan Google"), color = if (dark) Color(0xFFE3E3E3) else Color(0xFF1F1F1F), fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    }
}
