package com.drawpaint.app.data

/** Jalankan [block] dan abaikan kegagalannya (pembersihan, langkah opsional). */
inline fun quietly(block: () -> Unit) {
    try { block() } catch (_: Exception) { }
}
