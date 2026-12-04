package com.bruhascended.fitapp.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material.MaterialTheme
import androidx.compose.material.darkColors
import androidx.compose.material.lightColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private fun lightPalette(primary: Color, primaryVariant: Color) = lightColors(
    primary = primary,
    primaryVariant = primaryVariant,
    secondary = primary,
    secondaryVariant = primaryVariant,
    background = White700,
    surface = White1000,
    onPrimary = Black700,
    onSecondary = Black700,
    onBackground = Black700,
    onSurface = Black700,
)

private fun darkPalette(primary: Color, background: Color) = darkColors(
    primary = primary,
    primaryVariant = Black200,
    secondary = primary,
    secondaryVariant = primary,
    background = background,
    surface = Black700,
    onPrimary = White1000,
    onSecondary = White1000,
    onBackground = White1000,
    onSurface = White1000,
)

@Composable
fun FitAppTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val context = LocalContext.current
    val appTheme = remember(context) { ThemeManager.getTheme(context) }

    val colors = if (darkTheme) {
        // For dark mode use a lighter tint of the seed so it's readable on dark bg
        val darkPrimary = appTheme.seed.copy(
            red = (appTheme.seed.red + (1f - appTheme.seed.red) * 0.35f),
            green = (appTheme.seed.green + (1f - appTheme.seed.green) * 0.35f),
            blue = (appTheme.seed.blue + (1f - appTheme.seed.blue) * 0.35f),
        )
        darkPalette(primary = darkPrimary, background = Black700)
    } else {
        lightPalette(primary = appTheme.seed, primaryVariant = White700)
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                window.statusBarColor = colors.surface.toArgb()
                val decorView = window.decorView
                val wic = WindowCompat.getInsetsController(window, decorView)
                wic.isAppearanceLightStatusBars = !darkTheme
            }
        }
    }

    MaterialTheme(
        colors = colors,
        typography = Typography,
        shapes = Shapes,
        content = content,
    )
}