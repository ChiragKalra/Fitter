package com.bruhascended.fitapp.ui.capturefood

import android.content.Intent
import android.graphics.drawable.AnimatedVectorDrawable
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.view.Menu
import android.view.MenuItem
import android.widget.Toast
import com.bruhascended.fitapp.ui.addFood.FoodSearchActivity
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.TorchState
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.databinding.DataBindingUtil
import androidx.lifecycle.lifecycleScope
import com.bruhascended.fitapp.R
import com.bruhascended.fitapp.databinding.ActivityCaptureFoodBinding
import com.bruhascended.fitapp.util.applyStatusBarMarginTop
import androidx.activity.result.contract.ActivityResultContracts
import com.bruhascended.fitapp.util.setupToolbar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File


class CaptureFoodActivity : CameraActivity() {
    companion object {
        private const val TAG = "CaptureFoodActivity"
    }

    private lateinit var binding: ActivityCaptureFoodBinding
    private lateinit var predictionPresenter: PredictionPresenter

    override lateinit var imageAnalyzer: ImageAnalyzer

    override lateinit var cameraViewFinder: PreviewView

    private val pickImageLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            lifecycleScope.launch {
                val tempFile = withContext(Dispatchers.IO) { copyUriToTempFile(uri) }
                if (tempFile != null) {
                    startActivity(
                        Intent(this@CaptureFoodActivity, SmartCaptureAnalysisActivity::class.java)
                            .putExtra(SmartCaptureAnalysisActivity.EXTRA_IMAGE_PATH, tempFile.absolutePath)
                            .putExtra(SmartCaptureAnalysisActivity.EXTRA_CAPTURE_TYPE, "GALLERY")
                    )
                    overridePendingTransition(android.R.anim.fade_in, R.anim.smart_capture_activity_close)
                    finish()
                } else {
                    Toast.makeText(
                        this@CaptureFoodActivity,
                        R.string.gallery_pick_failed,
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    private fun setupFlashlightFab() {
        binding.flashlightFab.apply {
            liveFlashlightState.observe(this@CaptureFoodActivity) {
                setImageResource(
                    if (it == TorchState.ON)
                        R.drawable.anim_flashlight_to_off
                    else
                        R.drawable.anim_flashlight_to_on
                )
                val animatedDrawable = drawable as AnimatedVectorDrawable
                animatedDrawable.start()
            }
            setOnClickListener {
                toggleFlashlight()
            }
        }
    }

    override fun onCameraStarted() {
        setupFlashlightFab()
        binding.smartCaptureButton.setOnClickListener {
            takeSmartCapturePicture()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = DataBindingUtil.setContentView(this, R.layout.activity_capture_food)
        binding.appBarLayout.applyStatusBarMarginTop()
        setupToolbar(binding.toolbar, getString(R.string.smart_capture), home = true)

        cameraViewFinder = binding.viewFinder
        predictionPresenter = PredictionPresenter(this, binding.predictionRecyclerView)

        imageAnalyzer =  ImageAnalyzer (this) {
            predictionPresenter.populate(it)
        }

        binding.describeFoodButton.setOnClickListener {
            val dialogView = layoutInflater.inflate(R.layout.dialog_describe_food, null)
            val inputEditText = dialogView.findViewById<com.google.android.material.textfield.TextInputEditText>(R.id.descriptionInput)
            val dialog = androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle(R.string.describe_food_title)
                .setView(dialogView)
                .setPositiveButton(R.string.ok) { _, _ ->
                    val description = inputEditText.text.toString().trim()
                    if (description.isNotEmpty()) {
                        startActivity(
                            Intent(this, SmartCaptureAnalysisActivity::class.java)
                                .putExtra(SmartCaptureAnalysisActivity.EXTRA_TEXT_DESCRIPTION, description)
                                .putExtra(SmartCaptureAnalysisActivity.EXTRA_CAPTURE_TYPE, "DESCRIBE")
                        )
                        finish()
                    } else {
                        Toast.makeText(this, R.string.fill_details_dialog_text, Toast.LENGTH_SHORT).show()
                    }
                }
                .setNegativeButton(R.string.back, null)
                .create()

            dialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
            dialog.show()
            inputEditText.requestFocus()
        }

        binding.addManuallyButton.setOnClickListener {
            startActivity(Intent(this, FoodSearchActivity::class.java))
        }

        binding.galleryButton.setOnClickListener {
            pickImageLauncher.launch("image/*")
        }

        binding.historyButton.setOnClickListener {
            CaptureHistoryBottomSheet().show(supportFragmentManager, CaptureHistoryBottomSheet.TAG)
        }

        // Handle incoming shared images from other apps
        if (intent?.action == Intent.ACTION_SEND && intent.type?.startsWith("image/") == true) {
            handleSharedImage(intent)
        } else {
            requestCameraPermissionsAndStart()
        }
    }

    private fun handleSharedImage(intent: Intent) {
        val imageUri = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        if (imageUri == null) {
            Toast.makeText(this, R.string.share_image_failed, Toast.LENGTH_SHORT).show()
            requestCameraPermissionsAndStart()
            return
        }
        lifecycleScope.launch {
            val tempFile = withContext(Dispatchers.IO) { copyUriToTempFile(imageUri) }
            if (tempFile != null) {
                startActivity(
                    Intent(this@CaptureFoodActivity, SmartCaptureAnalysisActivity::class.java)
                        .putExtra(SmartCaptureAnalysisActivity.EXTRA_IMAGE_PATH, tempFile.absolutePath)
                        .putExtra(SmartCaptureAnalysisActivity.EXTRA_CAPTURE_TYPE, "SHARE")
                )
                overridePendingTransition(android.R.anim.fade_in, R.anim.smart_capture_activity_close)
                finish()
            } else {
                Toast.makeText(
                    this@CaptureFoodActivity,
                    R.string.share_image_failed,
                    Toast.LENGTH_SHORT
                ).show()
                requestCameraPermissionsAndStart()
            }
        }
    }

    /**
     * Copies the picked image into app storage. This is a full read-and-write of the source with
     * no size cap, and for cloud-backed URIs (Photos, Drive) [android.content.ContentResolver
     * .openInputStream] blocks on a network fetch — so it must never run on the main thread.
     */
    private fun copyUriToTempFile(uri: Uri): File? {
        return try {
            val capturesDir = File(filesDir, "captures")
            if (!capturesDir.exists()) capturesDir.mkdirs()
            val tempFile = File(capturesDir, "smart_capture_${System.currentTimeMillis()}.jpg")
            contentResolver.openInputStream(uri)?.use { inputStream ->
                tempFile.outputStream().use { outputStream ->
                    inputStream.copyTo(outputStream)
                }
            }
            tempFile
        } catch (e: Exception) {
            Log.e(TAG, "Failed to copy image from URI", e)
            null
        }
    }

    private fun takeSmartCapturePicture() {
        binding.smartCaptureButton.isEnabled = false
        binding.flashlightFab.isEnabled = false

        val capturesDir = File(filesDir, "captures")
        if (!capturesDir.exists()) capturesDir.mkdirs()
        val photoFile = File(capturesDir, "smart_capture_${System.currentTimeMillis()}.jpg")
        val outputOptions = ImageCapture.OutputFileOptions.Builder(photoFile).build()
        imageCapture.takePicture(
            outputOptions,
            ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    toggleFlashlight(false)
                    startActivity(
                        Intent(this@CaptureFoodActivity, SmartCaptureAnalysisActivity::class.java)
                            .putExtra(SmartCaptureAnalysisActivity.EXTRA_IMAGE_PATH, photoFile.absolutePath)
                            .putExtra(SmartCaptureAnalysisActivity.EXTRA_CAPTURE_TYPE, "CAMERA")
                    )
                    overridePendingTransition(android.R.anim.fade_in, R.anim.smart_capture_activity_close)
                    finish()
                }

                override fun onError(exception: ImageCaptureException) {
                    Log.e(TAG, "Smart Capture image capture failed", exception)
                    photoFile.delete()
                    Toast.makeText(
                        this@CaptureFoodActivity,
                        getString(R.string.smart_capture_failed, exception.message ?: ""),
                        Toast.LENGTH_SHORT
                    ).show()
                    binding.smartCaptureButton.isEnabled = true
                    binding.flashlightFab.isEnabled = true
                }
            }
        )
    }
}
