package com.bruhascended.fitapp.ui.coach

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.ActivityResultLauncher
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.health.connect.client.PermissionController
import com.bruhascended.fitapp.health.HealthConnectPermissions
import com.bruhascended.fitapp.ui.settings.SettingsActivity
import com.bruhascended.fitapp.ui.settings.fragments.MainFragment
import com.bruhascended.fitapp.ui.theme.FitAppTheme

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
                            else -> viewModel.onEvent(event)
                        }
                    },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // No background sync: opening the tab is the reliable moment to read Health Connect.
        viewModel.onResume()
    }

    private fun askForHeartRate() {
        runCatching { heartRateLauncher.launch(setOf(HealthConnectPermissions.heartRatePermission)) }
            .onFailure { Log.w("CoachFragment", "Could not open the Health Connect permission sheet", it) }
    }

    private fun openSettings() {
        startActivity(
            Intent(requireContext(), SettingsActivity::class.java)
                .putExtra(SettingsActivity.EXTRA_SCREEN, MainFragment.SettingsScreen.COACH.name)
        )
    }
}
