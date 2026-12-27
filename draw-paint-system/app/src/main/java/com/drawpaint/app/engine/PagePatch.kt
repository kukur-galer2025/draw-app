package com.drawpaint.app.engine

/**
 * Yang diubah kolaborator di satu halaman sejak asal bersama, untuk diterapkan ke halaman yang sedang terbuka tanpa memuatnya
 * ulang: yang belum mereka punya, yang sedang ditulis, dan riwayat urungkan di sini tetap ada.
 */
class PagePatch(val layers: List<LayerPatch>)

class LayerPatch(
    val meta: LayerMeta,
    /** null = layer yang sudah ada di asal bersama; selain itu layer baru, dan ini layer-layer di bawahnya dari yang terdekat. */
    val below: List<String>? = null,
    val ink: InkDelta<VectorStroke>? = null,
    val tiles: List<TilePatch> = emptyList(),
)

/** Satu tile yang berubah. [read] = pikselnya di asal bersama dan di sana (null = kosong), dibaca saat diperlukan. */
class TilePatch(val tx: Int, val ty: Int, val read: () -> Pair<ByteArray?, ByteArray?>)
