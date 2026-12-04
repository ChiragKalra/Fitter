package com.bruhascended.fitapp.ui.settings

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import com.bruhascended.fitapp.R
import com.bruhascended.fitapp.ui.settings.fragments.MainFragment
import com.bruhascended.fitapp.util.applyStatusBarPadding
import com.bruhascended.fitapp.util.setupToolbar
import com.bruhascended.fitapp.ui.theme.ThemeManager

class SettingsActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        val _isDark = resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES
        ThemeManager.applyTheme(this, _isDark)
        // Apply settings-specific preference overlay on top of the color theme
        theme.applyStyle(R.style.ThemeOverlay_Fitter_SettingsPrefs, true)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        val toolbar = findViewById<Toolbar>(R.id.toolbar_settings)
        toolbar.applyStatusBarPadding(consumesTopStatusBarInset = true)
        if (savedInstanceState == null) {
            // A caller may open one section directly (the Coach tab opens its own settings).
            val screen = intent?.getStringExtra(EXTRA_SCREEN)
                ?.let { name -> MainFragment.SettingsScreen.entries.firstOrNull { it.name == name } }
                ?: MainFragment.SettingsScreen.MAIN
            supportFragmentManager
                .beginTransaction()
                .replace(R.id.settings, MainFragment.newInstance(screen))
                .commit()
        }
        setupToolbar(toolbar)
    }

    companion object {
        /** A [MainFragment.SettingsScreen] name to open instead of the top-level list. */
        const val EXTRA_SCREEN = "com.bruhascended.fitapp.extra.SETTINGS_SCREEN"
    }

    override fun onSupportNavigateUp(): Boolean {
        return if (supportFragmentManager.backStackEntryCount > 0) {
            supportFragmentManager.popBackStack()
            true
        } else {
            finish()
            true
        }
    }
}
