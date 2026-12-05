package com.bruhascended.fitapp.ui.coach

import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.bruhascended.fitapp.ui.theme.Black700
import com.bruhascended.fitapp.ui.theme.Green200
import com.bruhascended.fitapp.ui.theme.Green700
import com.bruhascended.fitapp.ui.theme.Red200
import com.bruhascended.fitapp.ui.theme.Red700
import com.bruhascended.fitapp.ui.theme.White1000

/**
 * The two verified defects in [com.bruhascended.fitapp.ui.theme.FitAppTheme], fixed once and
 * reused by every surface in this feature.
 *
 * 1. `darkPalette()` sets `background = Black700` AND `surface = Black700` — identical — so in
 *    dark mode a Card separates from the page only by Material 2's elevation overlay, which at
 *    2dp is roughly 7% white and effectively invisible. [darkHairline] is the minimal fix.
 * 2. `lightPalette()` hardcodes `onPrimary = Black700` regardless of the user's APP_COLOR_THEME
 *    seed, so a default Button paints near-black text on INDIGO / SAPPHIRE / VIOLET.
 *    [contentColorForAccent] is passed explicitly wherever the accent is used as a fill.
 *
 * Nothing here adds a token to `ui/theme/Color.kt`: every colour is an existing token or a
 * derivation of `MaterialTheme.colors`, so all thirteen seeds and both modes keep working.
 */

/** 1dp hairline border, dark mode only, so cards do not vanish into an identical background. */
@Composable
internal fun darkHairline(radius: Dp): Modifier =
    if (MaterialTheme.colors.isLight) {
        Modifier
    } else {
        Modifier.border(
            width = 1.dp,
            color = MaterialTheme.colors.onSurface.copy(alpha = 0.07f),
            shape = RoundedCornerShape(radius),
        )
    }

/**
 * The achievement/affordance colour: the user's own theme seed, blended until it is legible on
 * the card it sits on.
 *
 * `lightPalette` sets `surface = White1000`, and LIME (#CDDC39) is about 1.6:1 against white
 * while AMBER is about 2.2:1, so a raw primary-tinted 56sp numeral is unreadable on roughly four
 * of the thirteen themes. [active] = false returns the ash used at a zero streak.
 */
@Composable
internal fun coachAccent(active: Boolean = true): Color =
    if (!active) coachAsh()
    else accentFor(MaterialTheme.colors.primary, MaterialTheme.colors.surface)

/**
 * [coachAccent] is read by every glyph, row and chip on the screen — well over sixty call sites
 * per composition once the history ledger is on screen — and [readableOn] can walk up to twenty
 * Oklab blends before it settles. The inputs are the theme's two colours, which change only when
 * the theme does, so the answer is memoised here rather than recomputed per call site.
 *
 * A single-entry cache is enough: there is one theme on screen at a time. Colours are value
 * classes wrapping a Long, so the check is two Long comparisons. Reads and writes are confined to
 * the main (composition) thread; the holder object is swapped in one write so a torn read cannot
 * pair one theme's key with another's value.
 */
private class AccentMemo(val primary: Color, val surface: Color, val accent: Color)

private var accentMemo: AccentMemo? = null

private fun accentFor(primary: Color, surface: Color): Color {
    val memo = accentMemo
    if (memo != null && memo.primary == primary && memo.surface == surface) return memo.accent
    val accent = primary.readableOn(surface, 3.0f)
    accentMemo = AccentMemo(primary, surface, accent)
    return accent
}

/**
 * The miss colour.
 *
 * Red500 is deliberately unused as text: it does not clear 4.5:1 at 12–13sp on White1000, and
 * Red700 does not clear it on Black700, so the two are switched on the palette.
 */
@Composable
internal fun coachMiss(): Color = if (MaterialTheme.colors.isLight) Red700 else Red200

/** The "counted" colour. Green500 is avoided — it is already ScoreCategory.FITNESS's colour. */
@Composable
internal fun coachCounted(): Color = if (MaterialTheme.colors.isLight) Green700 else Green200

/** Un-decorated grey for a zero streak: a slot waiting, not a scoreboard of nothing. */
@Composable
internal fun coachAsh(): Color = MaterialTheme.colors.onSurface.copy(alpha = 0.55f)

/** Content colour for anything filled with [accent], instead of inheriting a hardcoded onPrimary. */
internal fun contentColorForAccent(accent: Color): Color =
    if (accent.luminance() > 0.55f) Black700 else White1000

/**
 * Blends this colour toward the palette's own extreme until it clears [minContrast] against
 * [bg] — the same manoeuvre `Theme.kt` already performs when it lightens the dark-mode seed,
 * applied in whichever direction the background requires.
 */
internal fun Color.readableOn(bg: Color, minContrast: Float): Color {
    if (contrastRatio(this, bg) >= minContrast) return this
    val target = if (bg.luminance() > 0.5f) Black700 else White1000
    var step = 0.05f
    while (step < 1f) {
        val blended = lerp(this, target, step)
        if (contrastRatio(blended, bg) >= minContrast) return blended
        step += 0.05f
    }
    return target
}

private fun contrastRatio(a: Color, b: Color): Float {
    val la = a.luminance() + 0.05f
    val lb = b.luminance() + 0.05f
    return if (la > lb) la / lb else lb / la
}

/**
 * Cardio zone colours, zone 0 → 5: one blue hue, light → dark, because the zones are ordered by
 * intensity. Validated as an ordinal ramp (monotone lightness, visible gaps, lightest step ≥ 2:1
 * against the surface) on White1000 and Black700. Dark mode flips the anchor so the low zones sit
 * nearest the dark surface. Deliberately not the theme accent: zones mean the same thing on every
 * colour theme. The home-screen widget pairs the two ramps as day/night colours.
 */
internal val ZONE_RAMP_LIGHT = listOf(
    Color(0xFF81B7FF), Color(0xFF5D9CF0), Color(0xFF4483D4),
    Color(0xFF2B6AB9), Color(0xFF0F519E), Color(0xFF013B7B),
)
internal val ZONE_RAMP_DARK = listOf(
    Color(0xFF1757AC), Color(0xFF2370CD), Color(0xFF338CED),
    Color(0xFF6AABF1), Color(0xFF9DC8F7), Color(0xFFCCE3FD),
)

@Composable
internal fun coachZoneColors(): List<Color> =
    if (MaterialTheme.colors.isLight) ZONE_RAMP_LIGHT else ZONE_RAMP_DARK
