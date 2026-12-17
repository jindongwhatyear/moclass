package com.moning.kebiao.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val LightScheme = lightColorScheme(
    primary = Color(0xFF2F6BFF),
    secondary = Color(0xFF2FB57C),
    tertiary = Color(0xFFFF8A3E),
    background = Color(0xFFF6F7FB),
    surface = Color.White,
    surfaceVariant = Color(0xFFEDF0F7),
    onBackground = Color(0xFF14161A),
    outline = Color(0xFFBAC0CC),
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFF9DBBFF),
    secondary = Color(0xFF6FDCA9),
    tertiary = Color(0xFFFFB374),
    background = Color(0xFF101216),
    surface = Color(0xFF171A20),
    surfaceVariant = Color(0xFF22262E),
    onBackground = Color(0xFFE6E8EF),
    outline = Color(0xFF3A404C),
)

@Composable
fun KeBiaoTheme(
    dark: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !dark
        }
    }
    MaterialTheme(
        colorScheme = if (dark) DarkScheme else LightScheme,
        typography = KeBiaoTypography,
        content = content,
    )
}
