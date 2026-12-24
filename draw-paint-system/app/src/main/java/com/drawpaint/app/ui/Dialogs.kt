package com.drawpaint.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.layout.fillMaxWidth

/** Layar setinggi ini atau kurang (dp) = HP mendatar: judul dan jarak harus hemat. */
internal const val SHORT_SCREEN_DP = 480

@Composable
internal fun shortScreen() = LocalConfiguration.current.screenHeightDp <= SHORT_SCREEN_DP

/**
 * Dialog standar aplikasi. Di HP mendatar: judul kecil dan lebih lebar, supaya isinya tetap terlihat.
 * Isinya bisa digulir bila tidak muat (HP mendatar, huruf besar); [scrollable] = false bila isinya sudah punya gulir sendiri.
 */
@Composable
internal fun AlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    scrollable: Boolean = true,
) {
    val short = shortScreen()
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = confirmButton,
        modifier = if (short) modifier.fillMaxWidth(0.92f) else modifier,
        dismissButton = dismissButton,
        title = title?.let { t -> { if (short) ProvideTextStyle(MaterialTheme.typography.titleMedium) { t() } else t() } },
        text = text?.let { t ->
            {
                val scroll = rememberScrollState()
                if (scrollable) Box(Modifier.verticalScroll(scroll, enabled = scroll.maxValue > 0)) { t() } else t()
            }
        },
        properties = DialogProperties(usePlatformDefaultWidth = !short),
    )
}
