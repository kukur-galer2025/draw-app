package com.drawpaint.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.zIndex
import com.drawpaint.app.tr
import kotlin.math.roundToInt

/** Logika pindah urutan (tanpa UI) supaya bisa dites. */
internal object Order {
    /** Item [from] pindah menjadi item [to]. */
    fun <T> moved(list: List<T>, from: Int, to: Int): List<T> {
        val end = to.coerceIn(0, list.lastIndex)
        if (from !in list.indices || from == end) return list
        return list.toMutableList().apply { add(end, removeAt(from)) }
    }

    /** Berapa baris item [i] harus bergeser selama [n] item mulai dari [from] melayang di atas posisi [to]. */
    fun shift(i: Int, from: Int, to: Int, n: Int = 1) = when {
        i >= from + n && i < to + n -> -n
        i in to until from -> n
        else -> 0
    }
}

/**
 * Daftar pendek yang urutannya diubah dengan menyeret pegangan di tiap baris. Baris lain bergeser memberi tempat; pembaca
 * layar mendapat tindakan "Naikkan" dan "Turunkan". Pasang modifier yang diberikan ke [row] pada pegangannya. [onMove] menerima
 * letak asal dan letak barunya; [span] = berapa baris, mulai dari baris itu, yang bergerak bersama.
 */
@Composable
internal fun <T> ReorderColumn(
    items: List<T>, key: (T) -> Any, rowHeight: Dp, onMove: (from: Int, to: Int) -> Unit, modifier: Modifier = Modifier, span: (Int) -> Int = { 1 },
    row: @Composable (item: T, lifted: Boolean, handle: Modifier) -> Unit,
) {
    val step = with(LocalDensity.current) { rowHeight.toPx() }
    var from by remember { mutableStateOf(-1) }
    var offset by remember { mutableFloatStateOf(0f) }
    val move by rememberUpdatedState(onMove)
    val n = if (from < 0) 1 else span(from)
    val target by rememberUpdatedState { (from + (offset / step).roundToInt()).coerceIn(0, items.size - n) }
    val tick = rememberTick()
    val to = if (from < 0) -1 else target()
    Column(modifier) {
        items.forEachIndexed { i, item -> key(key(item)) {
            val lifted = from >= 0 && i >= from && i < from + n
            val index by rememberUpdatedState(i)
            // Baris lain meluncur ke tempatnya; begitu dilepas, urutannya sudah benar jadi langsung nol tanpa animasi.
            val gap by animateFloatAsState(if (from < 0 || lifted) 0f else Order.shift(i, from, to, n) * step, if (from < 0) snap() else soft(Motion.SELECT), label = "geser")
            val handle = Modifier.pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { from = index; offset = 0f; tick() },
                    onDragCancel = { from = -1; offset = 0f },
                    onDragEnd = {
                        val start = from; val end = target()
                        from = -1; offset = 0f
                        if (end != start) { tick(); move(start, end) }
                    },
                ) { change, drag -> change.consume(); offset += drag.y }
            }.semantics {
                customActions = listOfNotNull(
                    if (i > 0) CustomAccessibilityAction(tr("Naikkan")) { move(index, index - 1); true } else null,
                    if (i < items.lastIndex) CustomAccessibilityAction(tr("Turunkan")) { move(index, index + 1); true } else null,
                )
            }
            Box(Modifier.fillMaxWidth().height(rowHeight).zIndex(if (lifted) 1f else 0f).graphicsLayer { translationY = if (lifted) offset else gap }) { row(item, lifted, handle) }
        } }
    }
}
