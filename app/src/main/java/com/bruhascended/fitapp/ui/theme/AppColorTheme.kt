package com.bruhascended.fitapp.ui.theme

import android.app.Activity
import android.content.Context
import androidx.compose.ui.graphics.Color
import com.bruhascended.fitapp.R
import com.bruhascended.fitapp.repository.PreferencesKeys
import com.bruhascended.fitapp.repository.PreferencesRepository

/**
 * The 12 selectable color themes. Each entry carries:
 *  - [displayName]   shown in the picker
 *  - [lightStyleRes] XML style for light mode
 *  - [darkStyleRes]  XML style for dark mode
 *  - [seed]          representative color for the swatch in the picker UI
 */
enum class AppColorTheme(
    val displayName: String,
    val lightStyleRes: Int,
    val darkStyleRes: Int,
    val seed: Color,
) {
    OCEAN(
        "Ocean",
        R.style.AppTheme_LightTheme,
        R.style.AppTheme_DarkTheme,
        Color(0xFF00D5FF),
    ),
    EMERALD(
        "Emerald",
        R.style.AppTheme_EmeraldLight,
        R.style.AppTheme_EmeraldDark,
        Color(0xFF00C853),
    ),
    CRIMSON(
        "Crimson",
        R.style.AppTheme_CrimsonLight,
        R.style.AppTheme_CrimsonDark,
        Color(0xFFF44336),
    ),
    VIOLET(
        "Violet",
        R.style.AppTheme_VioletLight,
        R.style.AppTheme_VioletDark,
        Color(0xFF7C4DFF),
    ),
    AMBER(
        "Amber",
        R.style.AppTheme_AmberLight,
        R.style.AppTheme_AmberDark,
        Color(0xFFFF9800),
    ),
    ROSE(
        "Rose",
        R.style.AppTheme_RoseLight,
        R.style.AppTheme_RoseDark,
        Color(0xFFE91E63),
    ),
    TEAL(
        "Teal",
        R.style.AppTheme_TealLight,
        R.style.AppTheme_TealDark,
        Color(0xFF009688),
    ),
    INDIGO(
        "Indigo",
        R.style.AppTheme_IndigoLight,
        R.style.AppTheme_IndigoDark,
        Color(0xFF3F51B5),
    ),
    LIME(
        "Lime",
        R.style.AppTheme_LimeLight,
        R.style.AppTheme_LimeDark,
        Color(0xFFCDDC39),
    ),
    CORAL(
        "Coral",
        R.style.AppTheme_CoralLight,
        R.style.AppTheme_CoralDark,
        Color(0xFFFF5722),
    ),
    SAPPHIRE(
        "Sapphire",
        R.style.AppTheme_SapphireLight,
        R.style.AppTheme_SapphireDark,
        Color(0xFF1565C0),
    ),
    MINT(
        "Mint",
        R.style.AppTheme_MintLight,
        R.style.AppTheme_MintDark,
        Color(0xFF26C6DA),
    ),
    SUNSET(
        "Sunset",
        R.style.AppTheme_SunsetLight,
        R.style.AppTheme_SunsetDark,
        Color(0xFFFF4081),
    ),
    ;

    companion object {
        fun fromKey(key: String?): AppColorTheme =
            entries.firstOrNull { it.name == key } ?: OCEAN
    }
}

/** Thin wrapper so theme choice is read from the same DataStore as all other prefs. */
object ThemeManager {

    fun getTheme(context: Context): AppColorTheme {
        val repo = PreferencesRepository(context.applicationContext)
        val key = repo.getPreference(PreferencesKeys.APP_COLOR_THEME) as? String
        return AppColorTheme.fromKey(key)
    }

    fun setTheme(context: Context, theme: AppColorTheme) {
        val repo = PreferencesRepository(context.applicationContext)
        repo.updatePreference(PreferencesKeys.APP_COLOR_THEME, theme.name)
    }

    /**
     * Call this at the very top of [Activity.onCreate], before [super.onCreate].
     * Returns the style resource that was applied.
     */
    fun applyTheme(activity: Activity, darkTheme: Boolean): Int {
        val theme = getTheme(activity)
        val styleRes = if (darkTheme) theme.darkStyleRes else theme.lightStyleRes
        activity.setTheme(styleRes)
        return styleRes
    }
}
