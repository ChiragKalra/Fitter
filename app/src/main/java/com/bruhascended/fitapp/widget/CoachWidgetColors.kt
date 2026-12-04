package com.bruhascended.fitapp.widget

import android.content.Context
import androidx.glance.unit.ColorProvider
import com.bruhascended.fitapp.R

/**
 * The widget's non-Material colours, resolved once off the main thread into day/night pairs.
 * Material roles (surface, onSurface, primary) come from [CoachWidgetTheme.colorProviders] via
 * GlanceTheme, so the user's APP_COLOR_THEME seed drives them as it drives the app.
 */
internal data class CoachWidgetColors(
    /** onSurface at ~0.60: secondary text. */
    val dim: ColorProvider,
    /** onSurface at ~0.42: the faintest text and the minimum tick. */
    val faint: ColorProvider,
    /** An empty bar's track. */
    val track: ColorProvider,
    /** A met minimum. */
    val counted: ColorProvider,
) {
    companion object {
        fun resolve(context: Context) = CoachWidgetColors(
            dim = CoachWidgetTheme.dayNight(context, R.color.coach_widget_on_surface_dim),
            faint = CoachWidgetTheme.dayNight(context, R.color.coach_widget_on_surface_faint),
            track = CoachWidgetTheme.dayNight(context, R.color.coach_widget_track),
            counted = CoachWidgetTheme.dayNight(context, R.color.coach_widget_counted),
        )
    }
}
