package com.drawpaint.app.cloud

import com.drawpaint.app.data.cloud.ApiException
import com.drawpaint.app.data.cloud.Cloud
import kotlinx.coroutines.delay

/** Server membatasi 30 pendaftaran/masuk per menit per IP. Tes yang mendaftar banyak akun menunggu, bukan gagal. */
private suspend fun <T> patiently(block: suspend () -> T): T {
    repeat(14) { try { return block() } catch (e: ApiException) { if (e.status != 429) throw e }; delay(5_000) }
    return block()
}

internal suspend fun Cloud.registerPatiently(name: String, email: String, password: String) = patiently { register(name, email, password) }
internal suspend fun Cloud.loginPatiently(email: String, password: String) = patiently { login(email, password) }
