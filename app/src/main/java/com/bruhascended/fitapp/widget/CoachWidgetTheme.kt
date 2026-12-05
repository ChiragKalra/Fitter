package com.bruhascended.fitapp.widget

import android.content.Context
import android.content.res.Configuration
import androidx.annotation.ColorInt
import androidx.annotation.ColorRes
import androidx.compose.material.Colors
import androidx.compose.material.darkColors
import androidx.compose.material.lightColors
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.glance.color.ColorProviders
import androidx.glance.material.ColorProviders
import androidx.glance.unit.ColorProvider
import com.bruhascended.fitapp.R
import com.bruhascended.fitapp.ui.theme.Black700
import com.bruhascended.fitapp.ui.theme.ThemeManager
import com.bruhascended.fitapp.ui.theme.White1000

/**
 * Bridges the app's Material 2 theme into Glance.
 *
 * Three constraints shape everything here.
 *
 * 1. The launcher inflates this widget in its own process and re-themes on a night-mode flip
 *    without waking us, so every colour must be supplied as a day/night PAIR up front rather
 *    than resolved once against whatever mode happened to be active at compose time.
 * 2. `ui/theme/Theme.kt` keeps its palettes private, and this stream must not edit that file, so
 *    the two palettes below are a deliberate mirror of `lightPalette`/`darkPalette` — including
 *    the 35%-toward-white seed lift that Theme.kt applies in dark mode. See [seedFor].
 * 3. `lightPalette` hardcodes `onPrimary = Black700`, which paints black on INDIGO/SAPPHIRE/
 *    VIOLET, and `surface = White1000`, against which LIME and AMBER seeds are ~1.6:1. Neither
 *    is survivable at widget size, so [readableAccent] and [contentOnAccent] fix both rather
 *    than inheriting the defect.
 *
 * Nothing here hardcodes a palette: the seed always comes from the user's APP_COLOR_THEME.
 */
internal object CoachWidgetTheme {

    /** Minimum contrast the accent must reach against the widget surface before it is used. */
    private const val MIN_ACCENT_CONTRAST = 3.0f

    /**
     * Resolves a colour twice — once in light mode, once in night mode — so the value declared in
     * `res/values/colors.xml` and `res/values-night/colors.xml` stays the single source of truth
     * while Glance still receives a proper day/night provider.
     */
    fun dayNight(context: Context, @ColorRes id: Int): ColorProvider =
        androidx.glance.color.ColorProvider(
            day = Color(resolve(context, id, night = false)),
            night = Color(resolve(context, id, night = true)),
        )

    @ColorInt
    private fun resolve(context: Context, @ColorRes id: Int, night: Boolean): Int {
        val config = Configuration(context.resources.configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                if (night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        }
        return context.createConfigurationContext(config).getColor(id)
    }

    /** The user's chosen seed. Reads DataStore, so callers must already be off the main thread. */
    fun seedFor(context: Context): Color = ThemeManager.getTheme(context).seed

    /** Theme.kt lifts the seed 35% toward white in dark mode; mirrored so the two never diverge. */
    private fun liftedForDark(seed: Color): Color = Color(
        red = seed.red + (1f - seed.red) * 0.35f,
        green = seed.green + (1f - seed.green) * 0.35f,
        blue = seed.blue + (1f - seed.blue) * 0.35f,
        alpha = 1f,
    )

    /**
     * The Material 2 palettes handed to glance-material, mirroring Theme.kt except that
     * `onPrimary` is computed from the seed instead of pinned to Black700.
     */
    fun colorProviders(context: Context): ColorProviders = colorProviders(context, seedFor(context))

    /** Same, for an explicit seed: lets a test draw any colour theme without touching DataStore. */
    fun colorProviders(context: Context, seed: Color): ColorProviders {
        val lightSurface = Color(resolve(context, R.color.coach_widget_surface, night = false))
        val darkSurface = Color(resolve(context, R.color.coach_widget_surface, night = true))
        val lightAccent = readableAccent(seed, lightSurface)
        val darkAccent = readableAccent(liftedForDark(seed), darkSurface)

        val light: Colors = lightColors(
            primary = lightAccent,
            primaryVariant = lightAccent,
            secondary = lightAccent,
            secondaryVariant = lightAccent,
            background = lightSurface,
            surface = lightSurface,
            onPrimary = contentOnAccent(lightAccent),
            onSecondary = contentOnAccent(lightAccent),
            onBackground = Black700,
            onSurface = Black700,
        )
        val dark: Colors = darkColors(
            primary = darkAccent,
            primaryVariant = darkAccent,
            secondary = darkAccent,
            secondaryVariant = darkAccent,
            background = darkSurface,
            surface = darkSurface,
            onPrimary = contentOnAccent(darkAccent),
            onSecondary = contentOnAccent(darkAccent),
            onBackground = White1000,
            onSurface = White1000,
        )
        return ColorProviders(light = light, dark = dark)
    }

    /**
     * Black or white, whichever survives on [accent].
     *
     * A filled DONE disc knocks its glyph out in this colour, so getting it wrong makes the most
     * important state on the widget the least readable one.
     */
    fun contentOnAccent(accent: Color): Color =
        if (accent.luminance() > 0.55f) Black700 else White1000

    /**
     * Blends [accent] toward the far end of [surface] until it clears [MIN_ACCENT_CONTRAST].
     *
     * Four of the thirteen seeds (LIME, AMBER, MINT, OCEAN) are pale enough to vanish on
     * White1000; without this the streak numeral is illegible on roughly a third of themes.
     */
    fun readableAccent(accent: Color, surface: Color): Color {
        val target = if (surface.luminance() > 0.5f) Black700 else White1000
        var candidate = accent
        var step = 0
        while (contrast(candidate, surface) < MIN_ACCENT_CONTRAST && step < 12) {
            candidate = blend(candidate, target, 0.08f)
            step++
        }
        return candidate
    }

    private fun blend(from: Color, to: Color, amount: Float) = Color(
        red = from.red + (to.red - from.red) * amount,
        green = from.green + (to.green - from.green) * amount,
        blue = from.blue + (to.blue - from.blue) * amount,
        alpha = 1f,
    )

    private fun contrast(a: Color, b: Color): Float {
        val la = a.luminance() + 0.05f
        val lb = b.luminance() + 0.05f
        return if (la > lb) la / lb else lb / la
    }
}
