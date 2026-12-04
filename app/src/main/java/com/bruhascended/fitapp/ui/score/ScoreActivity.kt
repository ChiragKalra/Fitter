package com.bruhascended.fitapp.ui.score

import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import com.bruhascended.fitapp.ui.theme.FitAppTheme
import com.bruhascended.fitapp.ui.theme.ThemeManager

class ScoreActivity : ComponentActivity() {

    private val viewModel: ScoreViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        val isDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        ThemeManager.applyTheme(this, isDark)

        super.onCreate(savedInstanceState)
        setContent {
            FitAppTheme {
                ScoreScreen(
                    viewModel = viewModel,
                    onLogScore = { dateMillis ->
                        startActivity(
                            Intent(this@ScoreActivity, LogScoreActivity::class.java).apply {
                                putExtra(LogScoreActivity.EXTRA_DATE_MILLIS, dateMillis)
                            },
                        )
                    },
                    onBack = { finish() },
                    showHistory = false,
                )
            }
        }
    }
}
