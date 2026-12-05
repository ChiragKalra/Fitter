package com.bruhascended.fitapp.widget

import android.content.Context
import androidx.glance.unit.ColorProvider
import com.bruhascended.fitapp.R
import com.bruhascended.fitapp.ui.coach.ZONE_RAMP_DARK
import com.bruhascended.fitapp.ui.coach.ZONE_RAMP_LIGHT

/**
 * The widget's own colours, resolved once off the main thread into day/night pairs. Only onSurface
 * and primary come from [CoachWidgetTheme.colorProviders] via GlanceTheme, so the user's
 * APP_COLOR_THEME seed drives the accent as it drives the app.
 */
internal data class CoachWidgetColors(
    /**
     * The widget's background. Never `GlanceTheme.colors.surface`: glance-material fills that
     * from Material 2's `primarySurface`, which in light mode is the PRIMARY colour, so the face
     * would turn the theme accent and swallow the accent-coloured hypertrophy bar.
     */
    val surface: ColorProvider,
    /** onSurface at ~0.60: secondary text. */
    val dim: ColorProvider,
    /** onSurface at ~0.42: the faintest text and the minimum tick. */
    val faint: ColorProvider,
    /** An empty bar's track. */
    val track: ColorProvider,
    /** A met minimum. */
    val counted: ColorProvider,
    /** A hypertrophy bar past its minimum. */
    val countedSoft: ColorProvider,
    /** Where an even pace would have the bar by today. */
    val pace: ColorProvider,
    /** Cardio zones 0 → 5, the Coach tab's blue ramp. */
    val zones: List<ColorProvider>,
) {
    companion object {
        fun resolve(context: Context) = CoachWidgetColors(
            surface = CoachWidgetTheme.dayNight(context, R.color.coach_widget_surface),
            dim = CoachWidgetTheme.dayNight(context, R.color.coach_widget_on_surface_dim),
            faint = CoachWidgetTheme.dayNight(context, R.color.coach_widget_on_surface_faint),
            track = CoachWidgetTheme.dayNight(context, R.color.coach_widget_track),
            counted = CoachWidgetTheme.dayNight(context, R.color.coach_widget_counted),
            countedSoft = CoachWidgetTheme.dayNight(context, R.color.coach_widget_counted_soft),
            pace = CoachWidgetTheme.dayNight(context, R.color.coach_widget_pace),
            zones = ZONE_RAMP_LIGHT.zip(ZONE_RAMP_DARK) { day, night ->
                androidx.glance.color.ColorProvider(day = day, night = night)
            },
        )
    }
}
