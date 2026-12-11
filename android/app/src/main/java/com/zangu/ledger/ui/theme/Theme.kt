package com.zangu.ledger.ui.theme

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

private val LightColors = lightColorScheme(
    primary = Palette.Primary,
    onPrimary = Palette.Card,
    primaryContainer = Palette.PrimarySoft,
    onPrimaryContainer = Palette.PrimaryDeep,
    secondary = Palette.Gold,
    onSecondary = Palette.Card,
    secondaryContainer = Palette.GoldSoft,
    onSecondaryContainer = Palette.Ink2,
    background = Palette.Bg,
    onBackground = Palette.Ink,
    surface = Palette.Card,
    onSurface = Palette.Ink,
    surfaceVariant = Palette.Panel,
    onSurfaceVariant = Palette.Sub,
    outline = Palette.Line2,
    outlineVariant = Palette.Line,
    error = Palette.Up
)

private val AppShapes = Shapes(
    small = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
    medium = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
    large = androidx.compose.foundation.shape.RoundedCornerShape(22.dp)
)

/** 固定浅色主题，与网页版保持一致。 */
@Composable
fun ZanguTheme(content: @Composable () -> Unit) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val w = (view.context as Activity).window
            w.statusBarColor = Palette.Bg.toArgb()
            w.navigationBarColor = Palette.Card.toArgb()
            WindowCompat.getInsetsController(w, view).apply {
                isAppearanceLightStatusBars = true
                isAppearanceLightNavigationBars = true
            }
        }
    }
    MaterialTheme(
        colorScheme = LightColors,
        typography = AppTypography,
        shapes = AppShapes,
        content = content
    )
}
