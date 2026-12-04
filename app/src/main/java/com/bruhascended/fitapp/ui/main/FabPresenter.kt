package com.bruhascended.fitapp.ui.main

import android.app.Activity
import android.content.Intent
import android.widget.TextView
import androidx.core.view.isVisible
import com.bruhascended.fitapp.databinding.ActivityMainBinding
import com.bruhascended.fitapp.ui.capturefood.CaptureFoodActivity
import com.bruhascended.fitapp.ui.logweight.LogWeightActivity
import com.bruhascended.fitapp.util.*
import com.google.android.material.floatingactionbutton.FloatingActionButton

class FabPresenter(
    private val mActivity: Activity,
    private val binding: ActivityMainBinding
) {

    data class FabInfo(
        val destination: Class<out Activity>?,
        val buttonView: FloatingActionButton,
        val descriptionView: TextView,
        val onClick: (() -> Unit)? = null,
    )

    var areMiniFabsVisible = false

    private var fabDetails: LinkedHashSet<FabInfo>

    init {
        binding.fabsLayout.apply {
            fabDetails = linkedSetOf(
                FabInfo(
                    destination = com.bruhascended.fitapp.ui.addworkout.AddWorkoutActivity::class.java,
                    buttonView = addWorkoutButton,
                    descriptionView = textWorkout,
                ),
                FabInfo(
                    destination = LogWeightActivity::class.java,
                    buttonView = addWeightButton,
                    descriptionView = textWeight,
                ),
                FabInfo(
                    destination = com.bruhascended.fitapp.ui.score.LogScoreActivity::class.java,
                    buttonView = addScoreButton,
                    descriptionView = textScore,
                ),
                FabInfo(
                    destination = CaptureFoodActivity::class.java,
                    buttonView = smartCaptureButton,
                    descriptionView = textSmartCapture,
                ),
            )
        }
    }

    fun setupFABs() {
        hideMiniFabs()
        setupIntents()
        setupEntryAndExit()
    }

    fun cancelMiniFabs() = binding.fabsLayout.cancelActionButton.callOnClick()

    private fun hideMiniFabs() {
        fabDetails.forEach {
            it.buttonView.isVisible = false
            it.buttonView.alpha = 0f
            it.descriptionView.isVisible = false
            it.descriptionView.alpha = 0f
        }
        binding.fabsLayout.backgroundView.also {
            it.isVisible = false
            it.alpha = 0f
        }
        binding.fabsLayout.cancelActionButton.also {
            it.isVisible = false
            it.alpha = 0f
        }
        binding.fabsLayout.root.isVisible = true
    }

    private fun setupIntents() {
        for (fabInfo in fabDetails) {
            fabInfo.buttonView.setOnClickListener {
                fabInfo.onClick?.invoke()
                    ?: run {
                        val dest = fabInfo.destination
                        if (dest != null) {
                            mActivity.startActivity(Intent(mActivity, dest))
                        }
                    }
                binding.fabsLayout.cancelActionButton.callOnClick()
            }
        }
    }

    private fun setupEntryAndExit() {
        binding.fabsLayout.apply {
            binding.addActionButton.setOnClickListener {
                areMiniFabsVisible = true
                binding.addActionButton.animateRotation(135f).animateFadeOut()
                cancelActionButton.animateRotation(135f).animateFadeIn(1f)
                backgroundView.animateFadeIn(0.975f)
                for (fabInfo in fabDetails) {
                    fabInfo.buttonView.animateFadeUpIn(mActivity.toPxFloat(12))
                    fabInfo.descriptionView.animateFadeUpIn(mActivity.toPxFloat(12))
                }
            }
            cancelActionButton.setOnClickListener {
                areMiniFabsVisible = false
                binding.addActionButton.animateRotation(0f).animateFadeIn(1f)
                cancelActionButton.animateRotation(0f).animateFadeOut()
                backgroundView.animateFadeOut()
                for (fabInfo in fabDetails) {
                    fabInfo.buttonView.animateFadeDownOut(mActivity.toPxFloat(12))
                    fabInfo.descriptionView.animateFadeDownOut(mActivity.toPxFloat(12))
                }
            }
            backgroundView.setOnClickListener {
                cancelMiniFabs()
            }
        }
    }
}
