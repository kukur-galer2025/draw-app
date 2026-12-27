package com.drawpaint.app.ui

import androidx.compose.runtime.compositionLocalOf

/** Tema yang dipilih dan cara mengubahnya; disediakan MainActivity. */
class ThemeSetting(val mode: ThemeMode, val set: (ThemeMode) -> Unit)

val LocalThemeSetting = compositionLocalOf { ThemeSetting(ThemeMode.SYSTEM) {} }
