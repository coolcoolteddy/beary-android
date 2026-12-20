package com.teddyhn.beary.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// 暖纸底 + 橙色点缀，与 iOS 版方向一致；具体色值待设计定版后对齐。
private val Paper = Color(0xFFFBF6EE)
private val CardWhite = Color(0xFFFFFDF8)
private val SelectedPill = Color(0xFFF3E7D3)
private val Ink = Color(0xFF2B2118)
private val Accent = Color(0xFFE07B2A)

private val LightColors = lightColorScheme(
    primary = Accent,
    onPrimary = Color.White,
    background = Paper,
    surface = Paper,
    surfaceContainerLow = CardWhite,
    surfaceContainer = CardWhite,
    surfaceContainerHighest = SelectedPill,
    onBackground = Ink,
    onSurface = Ink,
    onSurfaceVariant = Ink.copy(alpha = 0.6f),
    outlineVariant = Ink.copy(alpha = 0.12f),
)

private val DarkColors = darkColorScheme(
    primary = Accent,
    onPrimary = Color.White,
)

@Composable
fun BearyTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content,
    )
}
