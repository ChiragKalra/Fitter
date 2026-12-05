package com.bruhascended.fitapp.ui.coach

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.lifecycleScope
import com.bruhascended.fitapp.R
import com.bruhascended.fitapp.coach.CoachBackgroundAccess
import com.bruhascended.fitapp.health.HealthConnectPermissions
import com.bruhascended.fitapp.ui.settings.SettingsActivity
import com.bruhascended.fitapp.ui.settings.fragments.MainFragment
import com.bruhascended.fitapp.ui.theme.FitAppTheme
import com.bruhascended.fitapp.widget.CoachWidgetUpdater
import kotlinx.coroutines.launch

/**
 * Hosts the Coach tab. The ComposeView + [FitAppTheme] wrapper matches the other Compose tabs so
 * the user's colour theme and dark mode apply unchanged.
 */
class CoachFragment : Fragment() {

    private val viewModel: CoachViewModel by viewModels()

    /** Heart rate is asked for on its own, never bundled into the main Health Connect sheet. */
    private val heartRateLauncher: ActivityResultLauncher<Set<String>> =
        registerForActivityResult(PermissionController.createRequestPermissionResultContract()) { granted ->
            if (HealthConnectPermissions.heartRatePermission in granted) {
                viewModel.refresh()
            } else {
                viewModel.onHeartRateDenied()
            }
        }

    /** Background reads keep the widget current; asked for on their own, like heart rate. */
    private val backgroundLauncher: ActivityResultLauncher<Set<String>> =
        registerForActivityResult(PermissionController.createRequestPermissionResultContract()) { granted ->
            if (HealthConnectPermissions.backgroundReadPermission !in granted) {
                context?.let {
                    Toast.makeText(it, R.string.coach_settings_background_denied, Toast.LENGTH_LONG).show()
                }
            }
            viewModel.checkWidgetPrompt()
        }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = ComposeView(requireContext()).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setContent {
            FitAppTheme {
                val state by viewModel.uiState.collectAsState()
                CoachScreen(
                    state = state,
                    onEvent = { event ->
                        when (event) {
                            CoachEvent.OpenSettings -> openSettings()
                            CoachEvent.AllowHeartRate -> askForHeartRate()
                            is CoachEvent.WidgetPromptAction -> when (event.prompt) {
                                WidgetPrompt.ADD -> pinWidget()
                                WidgetPrompt.BACKGROUND -> askForBackground()
                            }
                            else -> viewModel.onEvent(event)
                        }
                    },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Opening the tab is the one read guaranteed to be allowed; background reads are optional.
        viewModel.onResume()
    }

    private fun askForHeartRate() {
        runCatching { heartRateLauncher.launch(setOf(HealthConnectPermissions.heartRatePermission)) }
            .onFailure { Log.w("CoachFragment", "Could not open the Health Connect permission sheet", it) }
    }

    private fun pinWidget() {
        if (CoachWidgetUpdater.requestPin(requireContext())) viewModel.onPinRequested()
    }

    /** The feature is checked first: where it is missing, the permission request silently does nothing. */
    private fun askForBackground() {
        viewLifecycleOwner.lifecycleScope.launch {
            val ctx = context ?: return@launch
            if (CoachBackgroundAccess.status(ctx) == CoachBackgroundAccess.Status.UNAVAILABLE) {
                Toast.makeText(ctx, R.string.coach_settings_background_unavailable, Toast.LENGTH_LONG).show()
                return@launch
            }
            runCatching { backgroundLauncher.launch(setOf(HealthConnectPermissions.backgroundReadPermission)) }
                .onFailure { Log.w("CoachFragment", "Could not open the Health Connect permission sheet", it) }
        }
    }

    private fun openSettings() {
        startActivity(
            Intent(requireContext(), SettingsActivity::class.java)
                .putExtra(SettingsActivity.EXTRA_SCREEN, MainFragment.SettingsScreen.COACH.name)
        )
    }
}
