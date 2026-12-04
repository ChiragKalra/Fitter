package com.bruhascended.fitapp.ui.capturefood

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.os.Build
import android.os.Bundle
import android.text.Html
import android.text.Spanned
import android.text.TextUtils
import android.util.Log
import org.json.JSONObject
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.databinding.DataBindingUtil
import androidx.lifecycle.lifecycleScope
import com.bruhascended.api.BuildConfig
import com.bruhascended.api.brave.BraveSearchClient
import com.bruhascended.api.gemini.GeminiGroundingClient
import com.bruhascended.fitapp.R
import com.bruhascended.fitapp.databinding.ActivitySmartCaptureAnalysisBinding
import com.bruhascended.fitapp.ui.addFood.AddCustomFood
import com.bruhascended.fitapp.util.applyStatusBarMarginTop
import com.bruhascended.fitapp.util.setupToolbar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import com.bruhascended.db.food.entities.CaptureHistoryRecord
import com.bruhascended.fitapp.repository.FoodEntryRepository
import com.bruhascended.fitapp.ui.theme.ThemeManager
import com.bruhascended.fitapp.util.GeminiErrorSanitizer


class SmartCaptureAnalysisActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_IMAGE_PATH = "SMART_CAPTURE_IMAGE_PATH"
        const val EXTRA_TEXT_DESCRIPTION = "SMART_CAPTURE_TEXT_DESCRIPTION"
        const val EXTRA_CAPTURE_TYPE = "SMART_CAPTURE_TYPE"
        const val EXTRA_RETRY_HISTORY_ID = "SMART_CAPTURE_RETRY_HISTORY_ID"
        private const val TAG = "SmartCaptureAnalysis"

        /** Long-edge cap for a decoded capture. Ample for food recognition; ~1/7th the pixels. */
        private const val MAX_CAPTURE_EDGE_PX = 1536
    }

    private lateinit var binding: ActivitySmartCaptureAnalysisBinding
    private val processor = SmartCaptureProcessor()
    private val modelNotes = mutableListOf<String>()
    private val liveThoughtSummary = StringBuilder()
    private var stageJob: Job? = null
    private var imageFile: File? = null
    private val repository by lazy {
        val repo by FoodEntryRepository.Delegate(application)
        repo
    }
    private var captureHistoryId: Long? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        val _isDark = resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES
        ThemeManager.applyTheme(this, _isDark)

        super.onCreate(savedInstanceState)
        binding = DataBindingUtil.setContentView(this, R.layout.activity_smart_capture_analysis)
        binding.appBarLayout.applyStatusBarMarginTop()
        setupToolbar(binding.toolbar, getString(R.string.smart_capture), home = true)

        val imagePath = intent.getStringExtra(EXTRA_IMAGE_PATH)
        val description = intent.getStringExtra(EXTRA_TEXT_DESCRIPTION)
        val captureType = intent.getStringExtra(EXTRA_CAPTURE_TYPE) ?: "CAMERA"
        val retryHistoryId = intent.getLongExtra(EXTRA_RETRY_HISTORY_ID, -1L)

        // Record capture history
        lifecycleScope.launch(Dispatchers.IO) {
            if (retryHistoryId > 0) {
                captureHistoryId = retryHistoryId
                repository.updateCaptureHistoryStatus(retryHistoryId, "PENDING")
            } else {
                val record = CaptureHistoryRecord(
                    timestamp = System.currentTimeMillis(),
                    imagePath = imagePath,
                    textDescription = description,
                    captureType = captureType,
                    status = "PENDING"
                )
                captureHistoryId = repository.insertCaptureHistory(record)
            }
        }

        if (!description.isNullOrBlank()) {
            binding.capturedImage.visibility = android.view.View.GONE
            val params = binding.analysisCard.layoutParams as androidx.constraintlayout.widget.ConstraintLayout.LayoutParams
            params.topToBottom = binding.appBarLayout.id
            binding.analysisCard.layoutParams = params
            binding.analysisTitle.setText(R.string.smart_capture_analyzing_description)

            startTextAnalysis(description)
        } else if (!imagePath.isNullOrBlank()) {
            imageFile = File(imagePath)
            startAnalysis(imageFile!!)
        } else {
            Toast.makeText(this, R.string.smart_capture_decode_error, Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun startAnalysis(file: File) {
        // Don't delete the image file — keep it for capture history thumbnails and retry
        resetLiveThoughtSummary()
        pushModelNote(getString(R.string.smart_capture_notes_waiting))
        startStageTicker(isTextAnalysis = false)

        lifecycleScope.launch {
            val bitmap = withContext(Dispatchers.IO) { decodeScaledCapture(file) }

            if (bitmap == null) {
                Toast.makeText(
                    this@SmartCaptureAnalysisActivity,
                    R.string.smart_capture_decode_error,
                    Toast.LENGTH_SHORT
                ).show()
                stageJob?.cancel()
                finish()
                return@launch
            }

            binding.capturedImage.setImageBitmap(bitmap)

            withContext(Dispatchers.IO) {
                try {
                    val jpegBytes = ByteArrayOutputStream().use { out ->
                        bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
                        out.toByteArray()
                    }

                    updateStatus(getString(R.string.smart_capture_stage_grounding))
                    val responseText = generateSmartCaptureResponse(jpegBytes)

                    updateStatus(getString(R.string.smart_capture_stage_building))
                    val drafts = processor.parseGeminiResponse(responseText)
                    withContext(Dispatchers.Main) {
                        if (drafts != null) {
                            markCaptureSuccess()
                            handleDrafts(drafts)
                        } else {
                            markCaptureFailed("No food items detected")
                            Toast.makeText(
                                this@SmartCaptureAnalysisActivity,
                                R.string.smart_capture_no_food,
                                Toast.LENGTH_SHORT
                            ).show()
                            finish()
                        }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Smart Capture Gemini request failed", e)
                    markCaptureFailed(e.message)
                    withContext(Dispatchers.Main) {
                        Toast.makeText(
                            this@SmartCaptureAnalysisActivity,
                            GeminiErrorSanitizer.sanitize(e.message),
                            Toast.LENGTH_LONG
                        ).show()
                        finish()
                    }
                } finally {
                    stageJob?.cancel()
                }
            }
        }
    }

    /**
     * Decodes a capture downsampled to [MAX_CAPTURE_EDGE_PX], applying its EXIF rotation.
     *
     * Captures come off the camera at full sensor resolution — 4096x3072 is typical, which is
     * ~48MB once decoded to ARGB_8888. Nothing downstream needs that: the bitmap is shown in a
     * card-sized view and re-compressed to JPEG for the model, which downsamples server-side
     * anyway. Decoding at full size was both an OOM risk and several hundred ms of work.
     *
     * Must be called off the main thread.
     */
    private fun decodeScaledCapture(file: File): Bitmap? = try {
        val path = file.absolutePath

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)

        var sampleSize = 1
        while (
            bounds.outWidth / sampleSize > MAX_CAPTURE_EDGE_PX ||
            bounds.outHeight / sampleSize > MAX_CAPTURE_EDGE_PX
        ) {
            sampleSize *= 2
        }

        val raw = BitmapFactory.decodeFile(
            path,
            BitmapFactory.Options().apply { inSampleSize = sampleSize },
        )
        val rotationDegrees = exifRotationDegrees(path)
        if (raw != null && rotationDegrees != 0) {
            val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
            Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true).also { rotated ->
                if (rotated != raw) raw.recycle()
            }
        } else {
            raw
        }
    } catch (e: Exception) {
        Log.e(TAG, "Error decoding capture ${file.absolutePath}", e)
        null
    }

    /** Unreadable EXIF is not a decode failure — fall back to no rotation. */
    private fun exifRotationDegrees(path: String): Int = try {
        when (
            ExifInterface(path).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        ) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270 -> 270
            else -> 0
        }
    } catch (e: Exception) {
        Log.w(TAG, "Could not read EXIF orientation", e)
        0
    }

    private fun startTextAnalysis(description: String) {
        resetLiveThoughtSummary()
        pushModelNote(getString(R.string.smart_capture_notes_waiting_text))
        startStageTicker(isTextAnalysis = true)

        lifecycleScope.launch(Dispatchers.IO) {
            try {
                updateStatus(getString(R.string.smart_capture_stage_text_grounding))
                val responseText = generateSmartCaptureTextResponse(description)

                updateStatus(getString(R.string.smart_capture_stage_text_building))
                val drafts = processor.parseGeminiResponse(responseText)
                withContext(Dispatchers.Main) {
                    if (drafts != null) {
                        markCaptureSuccess()
                        handleDrafts(drafts)
                    } else {
                        markCaptureFailed("No food items detected")
                        Toast.makeText(
                            this@SmartCaptureAnalysisActivity,
                            R.string.smart_capture_no_food,
                            Toast.LENGTH_SHORT
                        ).show()
                        finish()
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Smart Capture Gemini request failed", e)
                markCaptureFailed(e.message)
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        this@SmartCaptureAnalysisActivity,
                        GeminiErrorSanitizer.sanitize(e.message),
                        Toast.LENGTH_LONG
                    ).show()
                    finish()
                }
            } finally {
                stageJob?.cancel()
            }
        }
    }

    private suspend fun generateSmartCaptureResponse(jpegBytes: ByteArray): String {
        return if (BuildConfig.BRAVE_SEARCH_API_KEY.isNotBlank()) {
            generateBraveGroundedResponse(jpegBytes)
        } else {
            updateStatus(getString(R.string.smart_capture_stage_estimating))
            pushModelNote(getString(R.string.smart_capture_notes_no_brave_key))
            recordGeminiCall("image_nutrition_estimation", isBraveSearchUsed = false) {
                GeminiGroundingClient.streamContentWithoutGoogleSearch(
                    apiKey = BuildConfig.GEMINI_API_KEY,
                    model = GeminiGroundingClient.DEFAULT_GROUNDING_MODEL,
                    textPrompt = finalFoodProfilePrompt(),
                    jpegBytes = jpegBytes,
                    onThoughtSummary = ::showGeminiThoughtSummary,
                    onTextChunk = { updateStatus(getString(R.string.smart_capture_stage_building)) },
                )
            }.text
        }
    }

    private suspend fun generateBraveGroundedResponse(jpegBytes: ByteArray): String {
        updateStatus(getString(R.string.smart_capture_stage_visual_query))
        val response = recordGeminiCall("image_search_query", isBraveSearchUsed = true) {
            GeminiGroundingClient.streamContentWithoutGoogleSearch(
                apiKey = BuildConfig.GEMINI_API_KEY,
                model = GeminiGroundingClient.DEFAULT_GROUNDING_MODEL,
                textPrompt = searchQueryPrompt(),
                jpegBytes = jpegBytes,
                includeThoughts = false,
            )
        }.text.trim()

        var cleanResponse = response
        if (cleanResponse.startsWith("```")) {
            val lines = cleanResponse.split("\n")
            val startIndex = if (lines.first().startsWith("```")) 1 else 0
            val endIndex = if (lines.last().startsWith("```")) lines.size - 1 else lines.size
            if (startIndex < endIndex) {
                cleanResponse = lines.subList(startIndex, endIndex).joinToString("\n").trim()
            }
        }

        val isJson = cleanResponse.startsWith("{") && cleanResponse.endsWith("}") && try {
            JSONObject(cleanResponse)
            true
        } catch (e: Exception) {
            false
        }

        if (isJson) {
            pushModelNote("Nutrition table/label detected directly in image. Skipping Brave Search and secondary analysis.")
            return cleanResponse
        }

        val searchQuery = cleanResponse.take(180)
        if (searchQuery.isBlank()) {
            throw IllegalStateException("Gemini returned an empty Brave Search query")
        }

        updateStatus(getString(R.string.smart_capture_stage_brave_search))
        pushModelNote(getString(R.string.smart_capture_notes_brave_query, searchQuery))
        val braveContext = fetchBraveContextWithRetries(searchQuery)

        updateStatus(getString(R.string.smart_capture_stage_building))
        pushModelNote(getString(R.string.smart_capture_notes_brave_context))
        return recordGeminiCall("image_nutrition_estimation", isBraveSearchUsed = true) {
            GeminiGroundingClient.streamContentWithoutGoogleSearch(
                apiKey = BuildConfig.GEMINI_API_KEY,
                model = GeminiGroundingClient.DEFAULT_GROUNDING_MODEL,
                textPrompt = finalFoodProfilePrompt(braveContext),
                jpegBytes = jpegBytes,
                onThoughtSummary = ::showGeminiThoughtSummary,
                onTextChunk = { updateStatus(getString(R.string.smart_capture_stage_building)) },
            )
        }.text
    }

    private suspend fun fetchBraveContextWithRetries(query: String): String {
        var attempts = 0
        val maxAttempts = 4 // 1 initial + 3 retries
        var lastException: Exception? = null
        while (attempts < maxAttempts) {
            try {
                return withContext(Dispatchers.IO) {
                    BraveSearchClient.fetchGroundingContext(
                        apiKey = BuildConfig.BRAVE_SEARCH_API_KEY,
                        query = query,
                    )
                }
            } catch (e: Exception) {
                attempts++
                lastException = e
                Log.w(TAG, "Brave search attempt $attempts failed", e)
                if (attempts < maxAttempts) {
                    delay(1000L * attempts)
                }
            }
        }
        throw lastException!!
    }

    private suspend fun generateSmartCaptureTextResponse(description: String): String {
        return if (BuildConfig.BRAVE_SEARCH_API_KEY.isNotBlank()) {
            generateBraveGroundedTextResponse(description)
        } else {
            updateStatus(getString(R.string.smart_capture_stage_text_estimating))
            pushModelNote(getString(R.string.smart_capture_notes_no_brave_key_text))
            recordGeminiCall("text_nutrition_estimation", isBraveSearchUsed = false) {
                GeminiGroundingClient.streamContentWithoutGoogleSearch(
                    apiKey = BuildConfig.GEMINI_API_KEY,
                    model = GeminiGroundingClient.DEFAULT_GROUNDING_MODEL,
                    textPrompt = finalFoodProfileTextPrompt(description),
                    jpegBytes = null,
                    onThoughtSummary = ::showGeminiThoughtSummary,
                    onTextChunk = { updateStatus(getString(R.string.smart_capture_stage_text_building)) },
                )
            }.text
        }
    }

    private suspend fun generateBraveGroundedTextResponse(description: String): String {
        updateStatus(getString(R.string.smart_capture_stage_text_query))
        val searchQuery = recordGeminiCall("text_search_query", isBraveSearchUsed = true) {
            GeminiGroundingClient.streamContentWithoutGoogleSearch(
                apiKey = BuildConfig.GEMINI_API_KEY,
                model = GeminiGroundingClient.DEFAULT_GROUNDING_MODEL,
                textPrompt = searchQueryTextPrompt(description),
                jpegBytes = null,
                includeThoughts = false,
            )
        }.text.trim().lineSequence().firstOrNull().orEmpty().take(180)

        if (searchQuery.isBlank()) {
            throw IllegalStateException("Gemini returned an empty Brave Search query")
        }

        updateStatus(getString(R.string.smart_capture_stage_text_brave_search))
        pushModelNote(getString(R.string.smart_capture_notes_brave_query_text, searchQuery))
        val braveContext = BraveSearchClient.fetchGroundingContext(
            apiKey = BuildConfig.BRAVE_SEARCH_API_KEY,
            query = searchQuery,
        )

        updateStatus(getString(R.string.smart_capture_stage_text_building))
        pushModelNote(getString(R.string.smart_capture_notes_brave_context_text))
        return recordGeminiCall("text_nutrition_estimation", isBraveSearchUsed = true) {
            GeminiGroundingClient.streamContentWithoutGoogleSearch(
                apiKey = BuildConfig.GEMINI_API_KEY,
                model = GeminiGroundingClient.DEFAULT_GROUNDING_MODEL,
                textPrompt = finalFoodProfileTextPrompt(description, braveContext),
                jpegBytes = null,
                onThoughtSummary = ::showGeminiThoughtSummary,
                onTextChunk = { updateStatus(getString(R.string.smart_capture_stage_text_building)) },
            )
        }.text
    }

    private fun searchQueryPrompt(): String {
        return "Look at this image and determine if a nutrition label, table, or nutrient breakdown (such as on the back of a food package) is clearly visible. " +
            "If there is enough context in the image itself to decide the nutritional facts: " +
            "  1. Extract the nutrition facts and serving details. " +
            "  2. Calculate the total nutrients for the ENTIRE packet/container, assuming the user finishes the entire packet. " +
            "  3. Respond with ONLY a JSON object containing an \"items\" array. Do not wrap it in markdown. " +
            "     Each item in the array must use this exact schema: " +
            "     {\"food_name\":\"string\",\"quantity\":number,\"quantity_type\":\"Serving|Whole|Slice|Cup|Can|Gram|Milliliter|Kilogram|Liter|Gallon|Tablespoon|Teaspoon|Pound|Pint\",\"calories_kcal\":number,\"carbs_g\":number,\"fat_g\":number,\"protein_g\":number,\"added_sugar_g\":number,\"saturated_fat_g\":number,\"sodium_mg\":number,\"thc_mg\":number,\"alcohol_ml\":number}. " +
            "     All nutrient values must be totals for the entire packet. If any nutrient/substance value is not present or 0, set it to 0.0. " +
            "If there is NOT a nutrition label/table or enough context to directly extract the nutrition profile: " +
            "  - Create one concise Brave Search query for grounding nutrition facts (including brand, product, restaurant, portion clues). " +
            "  - Return only the search query, no markdown."
    }

    private fun finalFoodProfilePrompt(braveContext: String? = null): String {
        val context = braveContext
            ?.takeIf { it.isNotBlank() }
            ?.let {
                "Use this Brave Search context as grounding evidence when it is relevant:\n$it\n\n"
            }
            .orEmpty()

        return context +
            "Identify the food and substance items in this image and estimate an editable nutrition/substance profile for the visible portions. " +
                "If the grounding context includes packaging, branding, restaurant context, or labels, prefer it over generic estimates. " +
                "Respond with ONLY a JSON object containing an \"items\" array. Do not wrap it in markdown. " +
                "Each item in the array must use this exact schema: " +
                "{\"food_name\":\"string\",\"quantity\":number,\"quantity_type\":\"Serving|Whole|Slice|Cup|Can|Gram|Milliliter|Kilogram|Liter|Gallon|Tablespoon|Teaspoon|Pound|Pint\",\"calories_kcal\":number,\"carbs_g\":number,\"fat_g\":number,\"protein_g\":number,\"added_sugar_g\":number,\"saturated_fat_g\":number,\"sodium_mg\":number,\"thc_mg\":number,\"alcohol_ml\":number}. " +
                "The values must be totals for the estimated quantity, not per 100g. If any nutrient/substance value is not present or 0, set it to 0.0."
    }

    private fun searchQueryTextPrompt(description: String): String {
        return "Given this description: \"$description\", create one concise Brave Search query to find nutrition facts, ingredients, or substance profiles (e.g. THC/alcohol content) for the mentioned items. " +
            "Include brands or restaurant names if mentioned. " +
            "Return only the search query, no markdown."
    }

    private fun finalFoodProfileTextPrompt(description: String, braveContext: String? = null): String {
        val context = braveContext
            ?.takeIf { it.isNotBlank() }
            ?.let {
                "Use this Brave Search context as grounding evidence when it is relevant:\n$it\n\n"
            }
            .orEmpty()

        return context +
            "Given this description: \"$description\", identify all food and substance items and estimate an editable nutrition/substance profile. " +
                "If the grounding context includes packaging, branding, restaurant context, or labels, prefer it over generic estimates. " +
                "Respond with ONLY a JSON object containing an \"items\" array. Do not wrap it in markdown. " +
                "Each item in the array must use this exact schema: " +
                "{\"food_name\":\"string\",\"quantity\":number,\"quantity_type\":\"Serving|Whole|Slice|Cup|Can|Gram|Milliliter|Kilogram|Liter|Gallon|Tablespoon|Teaspoon|Pound|Pint\",\"calories_kcal\":number,\"carbs_g\":number,\"fat_g\":number,\"protein_g\":number,\"added_sugar_g\":number,\"saturated_fat_g\":number,\"sodium_mg\":number,\"thc_mg\":number,\"alcohol_ml\":number}. " +
                "The values must be totals for the estimated quantity, not per 100g. If any nutrient/substance value is not present or 0, set it to 0.0."
    }

    private fun handleDrafts(drafts: List<SmartCaptureProcessor.FoodDraft>) {
        if (drafts.size == 1) {
            launchFoodDraft(drafts[0])
        } else {
            saveMultipleDrafts(drafts)
        }
    }

    private fun saveMultipleDrafts(drafts: List<SmartCaptureProcessor.FoodDraft>) {
        val db by com.bruhascended.fitapp.repository.FoodEntryRepository.Delegate(application)
        lifecycleScope.launch(Dispatchers.IO) {
            val millis = System.currentTimeMillis()

            for (draft in drafts) {
                val weightInfoMap = java.util.EnumMap<com.bruhascended.db.food.types.QuantityType, Double>(com.bruhascended.db.food.types.QuantityType::class.java)
                val nutrientInfoMap = java.util.EnumMap<com.bruhascended.db.food.types.NutrientType, Double>(com.bruhascended.db.food.types.NutrientType::class.java)

                weightInfoMap[draft.quantityType] = 1.0
                val quantity = draft.quantity.takeIf { it > 0.0 } ?: 1.0

                nutrientInfoMap[com.bruhascended.db.food.types.NutrientType.Carbs] = draft.carbs / quantity
                nutrientInfoMap[com.bruhascended.db.food.types.NutrientType.Fat] = draft.fat / quantity
                nutrientInfoMap[com.bruhascended.db.food.types.NutrientType.Protein] = draft.protein / quantity
                nutrientInfoMap[com.bruhascended.db.food.types.NutrientType.AddedSugar] = draft.addedSugar / quantity
                nutrientInfoMap[com.bruhascended.db.food.types.NutrientType.SaturatedFat] = draft.saturatedFat / quantity
                nutrientInfoMap[com.bruhascended.db.food.types.NutrientType.Sodium] = draft.sodium / quantity
                nutrientInfoMap[com.bruhascended.db.food.types.NutrientType.Thc] = draft.thc / quantity
                nutrientInfoMap[com.bruhascended.db.food.types.NutrientType.Alcohol] = draft.alcohol / quantity

                val food = com.bruhascended.db.food.entities.Food(
                    draft.foodName,
                    draft.calories / quantity,
                    weightInfoMap,
                    nutrientInfoMap
                )
                val entry = com.bruhascended.db.food.entities.Entry(
                    kotlin.math.round(draft.calories).toInt(),
                    quantity,
                    draft.quantityType,
                    millis
                )
                db.writeEntry(food, entry)
            }

            withContext(Dispatchers.Main) {
                Toast.makeText(
                    this@SmartCaptureAnalysisActivity,
                    "Saved ${drafts.size} items successfully",
                    Toast.LENGTH_SHORT
                ).show()
                finish()
            }
        }
    }

    private fun startStageTicker(isTextAnalysis: Boolean) {
        stageJob?.cancel()
        stageJob = lifecycleScope.launch {
            val stages = if (isTextAnalysis) {
                listOf(
                    R.string.smart_capture_stage_text_prepare,
                    R.string.smart_capture_stage_text_grounding,
                    R.string.smart_capture_stage_text_query,
                    R.string.smart_capture_stage_text_brave_search,
                    R.string.smart_capture_stage_text_building,
                )
            } else {
                listOf(
                    R.string.smart_capture_stage_prepare,
                    R.string.smart_capture_stage_grounding,
                    R.string.smart_capture_stage_visual_query,
                    R.string.smart_capture_stage_brave_search,
                    R.string.smart_capture_stage_building,
                )
            }
            for (stage in stages) {
                delay(2_200L)
                val message = getString(stage)
                updateStatus(message)
                pushModelNote(message)
            }
        }
    }

    private fun updateStatus(status: String) {
        runOnUiThread {
            binding.analysisStatus.text = status
        }
    }

    private fun showGeminiThoughtSummary(summary: String) {
        val trimmed = summary.trim()
        if (trimmed.isEmpty()) return
        appendLiveThoughtSummary(trimmed)
        pushModelNote(trimmed)
    }

    private fun resetLiveThoughtSummary() {
        liveThoughtSummary.clear()
        binding.analysisThoughtSummary.visibility = View.GONE
        binding.analysisThoughtSummary.text = ""
    }

    private fun appendLiveThoughtSummary(summary: String) {
        runOnUiThread {
            if (liveThoughtSummary.isNotEmpty()) {
                liveThoughtSummary.append('\n')
            }
            liveThoughtSummary.append(summary)
            val displayText = liveThoughtSummary
                .toString()
                .takeLast(900)
                .trimStart()
            binding.analysisThoughtSummary.visibility = View.VISIBLE
            binding.analysisThoughtSummary.text = renderMarkdown(displayText)
        }
    }

    private fun pushModelNote(note: String) {
        runOnUiThread {
            if (modelNotes.lastOrNull() == note) return@runOnUiThread
            modelNotes.add(note)
            while (modelNotes.size > 4) {
                modelNotes.removeAt(0)
            }
            binding.modelNotes.text = renderMarkdown(modelNotes.joinToString("\n\n"))
            binding.modelNotesScroll.post {
                binding.modelNotesScroll.fullScroll(android.view.View.FOCUS_DOWN)
            }
        }
    }

    private fun renderMarkdown(markdown: String): Spanned {
        val html = markdown
            .lineSequence()
            .joinToString("<br>") { line ->
                val trimmed = line.trim()
                when {
                    trimmed.startsWith("### ") -> "<b>${TextUtils.htmlEncode(trimmed.removePrefix("### "))}</b>"
                    trimmed.startsWith("## ") -> "<b>${TextUtils.htmlEncode(trimmed.removePrefix("## "))}</b>"
                    trimmed.startsWith("# ") -> "<b>${TextUtils.htmlEncode(trimmed.removePrefix("# "))}</b>"
                    trimmed.startsWith("- ") -> "&#8226; ${TextUtils.htmlEncode(trimmed.removePrefix("- "))}"
                    trimmed.startsWith("* ") -> "&#8226; ${TextUtils.htmlEncode(trimmed.removePrefix("* "))}"
                    else -> TextUtils.htmlEncode(trimmed)
                }
            }
            .replace(Regex("\\*\\*(.+?)\\*\\*")) { "<b>${it.groupValues[1]}</b>" }

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            Html.fromHtml(html, Html.FROM_HTML_MODE_COMPACT)
        } else {
            @Suppress("DEPRECATION")
            Html.fromHtml(html)
        }
    }

    private fun launchFoodDraft(draft: SmartCaptureProcessor.FoodDraft) {
        val intent = Intent(this, AddCustomFood::class.java).apply {
            putExtra(AddCustomFood.EXTRA_DRAFT_FOOD_NAME, draft.foodName)
            putExtra(AddCustomFood.EXTRA_DRAFT_QUANTITY, draft.quantity)
            putExtra(AddCustomFood.EXTRA_DRAFT_QUANTITY_TYPE, draft.quantityType.toString())
            putExtra(AddCustomFood.EXTRA_DRAFT_CALORIES, draft.calories)
            putExtra(AddCustomFood.EXTRA_DRAFT_CARBS, draft.carbs)
            putExtra(AddCustomFood.EXTRA_DRAFT_FAT, draft.fat)
            putExtra(AddCustomFood.EXTRA_DRAFT_PROTEIN, draft.protein)
            putExtra(AddCustomFood.EXTRA_DRAFT_ADDED_SUGAR, draft.addedSugar)
            putExtra(AddCustomFood.EXTRA_DRAFT_SATURATED_FAT, draft.saturatedFat)
            putExtra(AddCustomFood.EXTRA_DRAFT_SODIUM, draft.sodium)
            putExtra(AddCustomFood.EXTRA_DRAFT_THC, draft.thc)
            putExtra(AddCustomFood.EXTRA_DRAFT_ALCOHOL, draft.alcohol)
        }
        startActivity(intent)
        overridePendingTransition(android.R.anim.fade_in, R.anim.smart_capture_activity_close)
        finish()
    }

    private fun calculateCost(model: String, inputTokens: Int, outputTokens: Int): Double {
        val (inputPrice, outputPrice) = when {
            model.contains("3.5-flash") -> 1.50 to 9.00
            model.contains("1.5-pro") -> 1.25 to 5.00
            model.contains("1.5-flash") -> 0.075 to 0.30
            else -> 1.50 to 9.00
        }
        return (inputTokens * inputPrice + outputTokens * outputPrice) / 1_000_000.0
    }

    private suspend fun recordGeminiCall(
        promptType: String,
        isBraveSearchUsed: Boolean,
        block: () -> GeminiGroundingClient.GenerateContentResult
    ): GeminiGroundingClient.GenerateContentResult {
        val repository by com.bruhascended.fitapp.repository.FoodEntryRepository.Delegate(application)
        val timestamp = System.currentTimeMillis()
        val model = GeminiGroundingClient.DEFAULT_GROUNDING_MODEL
        try {
            val result = block()
            val inputTokens = result.inputTokens ?: 0
            val outputTokens = result.outputTokens ?: 0
            // Brave Search is tracked as usage metadata only; cost is Gemini tokens.
            val cost = calculateCost(model, inputTokens, outputTokens)

            val record = com.bruhascended.db.food.entities.GeminiCallRecord(
                timestamp = timestamp,
                promptType = promptType,
                model = model,
                inputTokens = result.inputTokens,
                outputTokens = result.outputTokens,
                costInUsd = cost,
                isFallbackTriggered = result.isFallbackTriggered,
                isBraveSearchUsed = isBraveSearchUsed,
                status = "SUCCESS"
            )
            repository.insertGeminiCallRecord(record)
            return result
        } catch (e: Exception) {
            val record = com.bruhascended.db.food.entities.GeminiCallRecord(
                timestamp = timestamp,
                promptType = promptType,
                model = model,
                inputTokens = null,
                outputTokens = null,
                costInUsd = 0.0,
                isFallbackTriggered = false,
                isBraveSearchUsed = isBraveSearchUsed,
                status = "FAILED",
                errorMessage = e.message
            )
            repository.insertGeminiCallRecord(record)
            throw e
        }
    }

    private fun markCaptureSuccess() {
        val id = captureHistoryId ?: return
        lifecycleScope.launch(Dispatchers.IO) {
            repository.updateCaptureHistoryStatus(id, "SUCCESS")
        }
    }

    private fun markCaptureFailed(errorMessage: String?) {
        val id = captureHistoryId ?: return
        lifecycleScope.launch(Dispatchers.IO) {
            repository.updateCaptureHistoryStatus(id, "FAILED", errorMessage)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        stageJob?.cancel()
        // Don't delete imageFile — it's needed for capture history retry
    }
}
