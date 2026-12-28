package com.drawpaint.app.data.cloud

import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.PageTurn
import org.json.JSONObject

/** Beri tahu server bahwa halaman [local] menggantikan halaman yang diputar, supaya komentar dan tanda rekamannya ikut. */
internal fun JSONObject.turnedFrom(store: ArtworkStore, link: CloudLink, local: String): JSONObject = apply {
    val n = PageTurn.noted(store, local) ?: return@apply
    val from = link.pages[n.from] ?: return@apply
    put("turned", JSONObject().put("from", from).put("turn", n.degrees).put("width", n.w).put("height", n.h))
}

/** Halaman lokal dan putarannya. */
internal class Turned(val from: String, val degrees: Int)

/** Halaman di [pages] yang digantikan halaman server [rp]; null = halaman yang benar-benar baru. */
internal fun turnOf(rp: JSONObject, link: CloudLink, pages: List<String>): Turned? {
    val a = rp.optJSONArray("turned") ?: return null
    return (0 until a.length()).firstNotNullOfOrNull { i ->
        val o = a.optJSONObject(i) ?: return@firstNotNullOfOrNull null
        link.localPage(o.optString("from"))?.takeIf { it in pages }?.let { Turned(it, o.optInt("turn")) }
    }
}
