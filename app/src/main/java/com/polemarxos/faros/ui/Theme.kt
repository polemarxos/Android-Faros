package com.polemarxos.faros.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.polemarxos.faros.data.ThemeMode

private val Light = lightColorScheme(
    primary = Color(0xFF0B5C8C),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCDE5FF),
    onPrimaryContainer = Color(0xFF001D31),
    secondary = Color(0xFF4F6077),
    secondaryContainer = Color(0xFFD3E4FF),
    onSecondaryContainer = Color(0xFF0B1D31),
    tertiary = Color(0xFFB26A00),
    background = Color(0xFFF8F9FF),
    surface = Color(0xFFF8F9FF),
    surfaceContainer = Color(0xFFECEEF5),
    surfaceContainerHigh = Color(0xFFE6E8F0),
    surfaceContainerLow = Color(0xFFF2F3FA),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF93CCFF),
    onPrimary = Color(0xFF003352),
    primaryContainer = Color(0xFF0B5C8C),
    onPrimaryContainer = Color(0xFFFFFFFF),
    secondary = Color(0xFFB7C8E1),
    secondaryContainer = Color(0xFF37485E),
    onSecondaryContainer = Color(0xFFD3E4FF),
    tertiary = Color(0xFFFFB95C),
    background = Color(0xFF10131A),
    surface = Color(0xFF10131A),
    surfaceContainer = Color(0xFF1C2027),
    surfaceContainerHigh = Color(0xFF262A31),
    surfaceContainerLow = Color(0xFF181C23),
)

@Composable
fun FarosTheme(mode: ThemeMode, dynamic: Boolean, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val context = LocalContext.current
    val scheme = when {
        dynamic && Build.VERSION.SDK_INT >= 31 ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> Dark
        else -> Light
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
