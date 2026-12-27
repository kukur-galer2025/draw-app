package com.drawpaint.app.data

import org.json.JSONObject

/**
 * Teks isian [key]. optString milik Android mengembalikan tulisan "null" untuk isian yang kosong (null), dan server
 * mengubah teks kosong menjadi null.
 */
internal fun JSONObject.text(key: String, default: String = ""): String = if (isNull(key)) default else optString(key, default)
