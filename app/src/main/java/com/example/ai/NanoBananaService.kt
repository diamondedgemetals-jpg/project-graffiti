package com.example.ai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.Base64
import android.util.Log
import com.example.BuildConfig
import com.example.engine.GraffitiRenderer
import com.example.model.GraffitiConfig
import com.example.model.GraffitiFontStyle
import com.example.model.GraffitiPalettes
import com.example.model.MascotCharacter
import com.example.model.MascotPosition
import com.example.model.NanoBananaPresets
import com.example.model.NanoBananaStyle
import com.example.model.WallType
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.AspectRatio
import com.google.firebase.ai.type.FinishReason
import com.google.firebase.ai.type.FirebaseAIException
import com.google.firebase.ai.type.GenerateContentResponse
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.ImagePart
import com.google.firebase.ai.type.ImageSize
import com.google.firebase.ai.type.InlineDataPart
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.ResponseStoppedException
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.imageConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.Random
import java.util.concurrent.TimeUnit
import kotlin.math.cos
import kotlin.math.sin

const val AI_UNAVAILABLE_MESSAGE = "AI is unavailable right now — your credit was not used."
const val AI_SAFETY_BLOCKED_MESSAGE =
    "That prompt was blocked by AI safety filters — try rewording without weapons or restricted terms. Your credit was not used."

enum class NanoBananaAspectRatio(
    val label: String,
    val restValue: String,
    val firebaseRatio: AspectRatio
) {
    LANDSCAPE_4_3("4:3 Wall", "4:3", AspectRatio.LANDSCAPE_4x3),
    SQUARE_1_1("1:1 Square", "1:1", AspectRatio.SQUARE_1x1),
    WIDE_16_9("16:9 Wholecar", "16:9", AspectRatio.LANDSCAPE_16x9),
    PORTRAIT_9_16("9:16 Poster", "9:16", AspectRatio.PORTRAIT_9x16)
}

class AiServiceException(
    val errorCode: String,
    message: String = AI_UNAVAILABLE_MESSAGE,
    cause: Throwable? = null
) : Exception(message, cause)

object NanoBananaService {
    private const val TAG = "NanoBananaService"

    // Valid Google AI multimodal image generation model identifiers
    const val MODEL_NAME = "gemini-3.1-flash-image"
    const val MODEL_PREVIEW = "gemini-3.1-flash-image-preview"
    const val MODEL_LITE = "gemini-3.1-flash-lite-image"
    const val MODEL_FALLBACK = "gemini-2.5-flash-image"
    const val MODEL_CANDIDATE = "gemini-2.0-flash-preview-image-generation"

    val VALID_MODELS = listOf(MODEL_NAME, MODEL_PREVIEW, MODEL_LITE, MODEL_FALLBACK, MODEL_CANDIDATE)
    private val FALLBACK_MODEL_CHAIN = listOf(MODEL_NAME, MODEL_PREVIEW, MODEL_LITE, MODEL_FALLBACK)

    private const val REST_BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models"
    private const val MAX_INPUT_BITMAP_DIM = 1536
    private const val PER_MODEL_ATTEMPT_TIMEOUT_MS = 30_000L

    private const val MURAL_SYSTEM_INSTRUCTION =
        "You are an expert street-art and graffiti muralist. Always output a single vivid, high-detail image. " +
            "Use authentic aerosol physics (wall grain visible through overspray, crisp 3D extrusion vanishing points, " +
            "clean highlights and organic paint drips). Only render readable graffiti letters when the prompt specifies " +
            "an explicit word or short tag to spell; never spray-paint descriptive instructions or camera directions as literal text on the wall."

    private const val EDIT_SYSTEM_INSTRUCTION =
        "You are an expert graffiti photo and mural editor. Preserve all unmentioned regions, lighting, wall texture, " +
            "and perspective of the input image faithfully, applying only the requested graffiti edits cleanly and naturally. " +
            "Always return a single edited image."

    private const val STICKER_SYSTEM_INSTRUCTION =
        "You are an expert 2D cartoon graffiti character illustrator creating die-cut vinyl stickers. " +
            "Always output a single bold cel-shaded character with a continuous closed thick black ink outer outline, " +
            "generous empty margin on all four sides, isolated on a completely flat uniform pure #00FF00 chroma-green background " +
            "with zero wall texture, zero scenery, zero floor shadow, zero drop shadow, and zero text."

    // Flag indicating whether the last generation returned a real AI bitmap
    @Volatile
    var lastGenerationWasRealAi: Boolean = false

    // Tracks which model succeeded on the most recent real AI generation
    @Volatile
    var lastSuccessfulModel: String? = null

    // Compatibility constant for getEffectiveApiKey() unit tests only (never used by paid AI calls)
    private const val GOOGLE_SERVICES_API_KEY = "AIzaSyDbD3mpUBE9GsAMgY6bjW9qIJfIixiiunY"

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(55, TimeUnit.SECONDS)
        .writeTimeout(45, TimeUnit.SECONDS)
        .build()

    private fun isFirebaseAvailable(): Boolean {
        return try {
            com.google.firebase.FirebaseApp.getInstance() != null
        } catch (_: Throwable) {
            false
        }
    }

    fun isSafetyBlockErrorCode(errorCode: String): Boolean {
        val upper = errorCode.uppercase()
        return upper == "SAFETY" ||
            upper == "IMAGE_SAFETY" ||
            upper == "PROHIBITED_CONTENT" ||
            upper == "BLOCKLIST" ||
            upper == "SPII" ||
            upper == "IMAGE_PROHIBITED_CONTENT"
    }

    fun userFacingMessageForErrorCode(errorCode: String): String {
        return if (isSafetyBlockErrorCode(errorCode)) {
            AI_SAFETY_BLOCKED_MESSAGE
        } else {
            AI_UNAVAILABLE_MESSAGE
        }
    }

    internal fun classifyFirebaseErrorCode(error: Throwable): String {
        val msg = error.message.orEmpty().uppercase()
        return when {
            error is TimeoutCancellationException -> "TIMEOUT"
            msg.contains("APP CHECK") || msg.contains("APPCHECK") -> "APP_CHECK_ERROR"
            msg.contains("PERMISSION_DENIED") || msg.contains("403") -> "HTTP_403"
            msg.contains("UNAUTHENTICATED") || msg.contains("API_KEY_INVALID") || msg.contains("401") -> "HTTP_401"
            msg.contains("RESOURCE_EXHAUSTED") || msg.contains("QUOTA") || msg.contains("429") -> "HTTP_429"
            msg.contains("NOT_FOUND") || msg.contains("404") -> "HTTP_404"
            msg.contains("INVALID_ARGUMENT") || msg.contains("400") -> "HTTP_400"
            msg.contains("UNAVAILABLE") || msg.contains("503") -> "HTTP_503"
            msg.contains("SAFETY") || msg.contains("PROHIBITED") -> "SAFETY"
            else -> error::class.simpleName?.takeIf { it.length > 2 } ?: "FIREBASE_AI_ERROR"
        }
    }

    internal fun isRetryableModelError(errorCode: String): Boolean {
        if (isSafetyBlockErrorCode(errorCode)) return false
        val upper = errorCode.uppercase()
        return when {
            upper == "BLANK_INPUT" -> false
            upper == "INVALID_BYOK_KEY" -> false
            upper == "FIREBASE_UNAVAILABLE" -> false
            upper == "RECYCLED_INPUT_BITMAP" -> false
            upper == "BITMAP_COMPRESS_FAILED" -> false
            upper == "APP_CHECK_ERROR" -> false
            upper == "HTTP_401" || upper == "HTTP_403" -> false
            else -> true
        }
    }

    private fun createFirebaseImageModel(
        modelName: String,
        aspectRatio: NanoBananaAspectRatio?,
        imageSize: ImageSize? = null,
        systemInstructionText: String = MURAL_SYSTEM_INSTRUCTION
    ): GenerativeModel {
        val supportsImageSize = modelName == MODEL_NAME || modelName == MODEL_PREVIEW
        val config = generationConfig {
            responseModalities = listOf(ResponseModality.TEXT, ResponseModality.IMAGE)
            if (aspectRatio != null || (imageSize != null && supportsImageSize)) {
                imageConfig = imageConfig {
                    if (aspectRatio != null) {
                        this.aspectRatio = aspectRatio.firebaseRatio
                    }
                    if (imageSize != null && supportsImageSize) {
                        this.imageSize = imageSize
                    }
                }
            }
        }
        return Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = modelName,
            generationConfig = config,
            systemInstruction = content { text(systemInstructionText) }
        )
    }

    internal fun prepareInputBitmapForApi(inputBitmap: Bitmap, maxDim: Int = MAX_INPUT_BITMAP_DIM): Bitmap {
        val w = inputBitmap.width
        val h = inputBitmap.height
        if (w <= maxDim && h <= maxDim) return inputBitmap
        val scale = maxDim.toFloat() / maxOf(w, h).toFloat()
        val targetW = (w * scale).toInt().coerceAtLeast(1)
        val targetH = (h * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(inputBitmap, targetW, targetH, true)
    }

    /**
     * Firebase AI Logic's `content { image(bitmap) }` JPEG-encodes Bitmaps, turning transparent
     * pixels harsh black. When an input bitmap has an alpha channel, flatten it onto a clean
     * neutral matte background so edges and transparent stickers remain clean for editing.
     */
    internal fun flattenAlphaForFirebaseInput(bitmap: Bitmap, matteColor: Int = AndroidColor.rgb(245, 245, 245)): Bitmap {
        if (bitmap.config == Bitmap.Config.RGB_565) return bitmap
        val out = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        out.eraseColor(matteColor)
        val canvas = Canvas(out)
        canvas.drawBitmap(bitmap, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        return out
    }

    /**
     * Compatibility helper retained for existing unit tests.
     * Paid AI requests no longer use GOOGLE_SERVICES_API_KEY / BuildConfig.GEMINI_API_KEY;
     * non-BYOK traffic routes exclusively through Firebase AI Logic with App Check.
     */
    fun getEffectiveApiKey(customApiKey: String? = null): String {
        if (!customApiKey.isNullOrBlank() && customApiKey.trim().length >= 20) {
            return customApiKey.trim()
        }
        val configuredKey = try { BuildConfig.GEMINI_API_KEY } catch (_: Exception) { "" }
        if (!configuredKey.isNullOrBlank() && configuredKey != "MY_GEMINI_API_KEY") {
            return configuredKey
        }
        return GOOGLE_SERVICES_API_KEY
    }

    private fun isShortTagPhrase(text: String): Boolean {
        if (text.length > 24) return false
        if (text.contains(',') || text.contains('.') || text.contains(':') || text.contains(';')) return false
        val words = text.split(Regex("\\s+")).filter { it.isNotBlank() }
        return words.size in 1..3
    }

    /**
     * Builds a street graffiti wall prompt from user text, optional style metadata,
     * optional explicit [tagText] to spell on the wall, and optional mascot character.
     * Deduplicates when [userText] matches [stylePrompt] or is blank, and avoids wrapping
     * long descriptive scene prompts in literal quotes (which causes image models to paint
     * the description sentence onto the wall as gibberish text).
     */
    fun buildStreetArtPrompt(
        userText: String,
        styleName: String? = null,
        stylePrompt: String? = null,
        characterName: String? = null,
        tagText: String? = null
    ): String {
        val trimmedText = userText.trim()
        val trimmedStyleName = styleName?.trim()?.takeIf { it.isNotBlank() }
        val trimmedStylePrompt = stylePrompt?.trim()?.takeIf { it.isNotBlank() }
        val cleanTag = tagText?.trim()?.trim('"', '\'')?.takeIf { it.isNotBlank() }
        val validCharacter = characterName?.trim()?.takeIf {
            it.isNotBlank() &&
                !it.equals("NONE", ignoreCase = true) &&
                !it.equals("No Mascot", ignoreCase = true)
        }

        if (trimmedText.isBlank() && trimmedStylePrompt == null && cleanTag == null) {
            return ""
        }

        if (trimmedStylePrompt != null && (trimmedText.isBlank() || trimmedText == trimmedStylePrompt)) {
            val tagClause = cleanTag?.let { " The central graffiti lettering clearly spells \"$it\"." } ?: ""
            val charClause = validCharacter?.let { ", featuring graffiti mascot character: $it" } ?: ""
            return "$trimmedStylePrompt$charClause.$tagClause High-detail street graffiti piece painted on a wall."
        }

        val parts = mutableListOf<String>()
        if (trimmedText.isNotBlank()) {
            if (isShortTagPhrase(trimmedText) && cleanTag == null) {
                parts.add("Street graffiti piece on a wall, high detail: \"$trimmedText\"")
            } else {
                parts.add("Street graffiti piece on a wall, high detail. Scene: $trimmedText")
            }
        } else {
            parts.add("Street graffiti piece on a wall, high detail")
        }
        if (cleanTag != null) {
            parts.add("The central graffiti lettering clearly spells \"$cleanTag\"")
        }
        if (trimmedStyleName != null) {
            parts.add("Style: $trimmedStyleName")
        }
        if (trimmedStylePrompt != null) {
            parts.add(trimmedStylePrompt)
        }
        if (validCharacter != null) {
            parts.add("Character mascot: $validCharacter")
        }
        return parts.joinToString(". ")
    }

    /**
     * Generates a wildstyle street art image via Nano Banana 2 (gemini-3.1-flash-image)
     * with automatic fallback to preview / gemini-2.5-flash-image on transient/model errors.
     * Routes default requests exclusively through Firebase AI Logic (with App Check),
     * or uses the Gemini REST API when an explicit BYOK [customApiKey] is provided.
     * Never silently falls back to procedural artwork on failure.
     */
    suspend fun generateImage(
        promptText: String,
        customApiKey: String? = null,
        aspectRatio: NanoBananaAspectRatio = NanoBananaAspectRatio.LANDSCAPE_4_3,
        imageSize: ImageSize? = null
    ): Result<Bitmap> = withContext(Dispatchers.IO) {
        lastGenerationWasRealAi = false
        lastSuccessfulModel = null
        val cleanedPrompt = promptText.trim(' ', '"', '\'', '\t', '\n', '\r')
        if (cleanedPrompt.isBlank()) {
            Log.e(TAG, "AI failure [code=BLANK_INPUT]: generateImage promptText is blank")
            return@withContext Result.failure(AiServiceException("BLANK_INPUT", AI_UNAVAILABLE_MESSAGE))
        }

        val explicitKey = customApiKey?.trim()
        if (!explicitKey.isNullOrBlank() && explicitKey.length < 20) {
            Log.e(TAG, "AI failure [code=INVALID_BYOK_KEY]: customApiKey length < 20")
            return@withContext Result.failure(AiServiceException("INVALID_BYOK_KEY", AI_UNAVAILABLE_MESSAGE))
        }

        val effectivePrompt = if (cleanedPrompt.contains("street graffiti piece", ignoreCase = true) &&
            cleanedPrompt.contains("wall", ignoreCase = true)
        ) {
            cleanedPrompt
        } else {
            buildStreetArtPrompt(cleanedPrompt)
        }

        val result = executeWithModelFallback(
            explicitKey = explicitKey,
            aspectRatio = aspectRatio,
            imageSize = imageSize,
            systemInstructionText = MURAL_SYSTEM_INSTRUCTION,
            restCall = { modelName ->
                executeRestImageRequest(
                    promptText = effectivePrompt,
                    inputBitmap = null,
                    apiKey = explicitKey!!,
                    modelName = modelName,
                    aspectRatio = aspectRatio,
                    imageSize = imageSize,
                    systemInstructionText = MURAL_SYSTEM_INSTRUCTION
                )
            },
            firebaseCall = { model ->
                model.generateContent(effectivePrompt)
            }
        )

        if (result.isSuccess) {
            lastGenerationWasRealAi = true
        }
        return@withContext result
    }

    /**
     * Generates a finished street-art mural guided by the user's rough freehand [sketchBitmap].
     * Preserves the sketch's composition, letter flow, and color energy while upgrading it into
     * a photorealistic graffiti wall piece.
     */
    suspend fun generateImageFromSketch(
        sketchBitmap: Bitmap,
        promptText: String,
        customApiKey: String? = null,
        aspectRatio: NanoBananaAspectRatio = NanoBananaAspectRatio.LANDSCAPE_4_3,
        imageSize: ImageSize? = null
    ): Result<Bitmap> = withContext(Dispatchers.IO) {
        lastGenerationWasRealAi = false
        lastSuccessfulModel = null
        if (sketchBitmap.isRecycled) {
            Log.e(TAG, "AI failure [code=RECYCLED_INPUT_BITMAP]: sketchBitmap is recycled")
            return@withContext Result.failure(AiServiceException("RECYCLED_INPUT_BITMAP", AI_UNAVAILABLE_MESSAGE))
        }
        val cleanedPrompt = promptText.trim(' ', '"', '\'', '\t', '\n', '\r')
        if (cleanedPrompt.isBlank()) {
            Log.e(TAG, "AI failure [code=BLANK_INPUT]: generateImageFromSketch promptText is blank")
            return@withContext Result.failure(AiServiceException("BLANK_INPUT", AI_UNAVAILABLE_MESSAGE))
        }
        val explicitKey = customApiKey?.trim()
        if (!explicitKey.isNullOrBlank() && explicitKey.length < 20) {
            Log.e(TAG, "AI failure [code=INVALID_BYOK_KEY]: customApiKey length < 20")
            return@withContext Result.failure(AiServiceException("INVALID_BYOK_KEY", AI_UNAVAILABLE_MESSAGE))
        }

        val preparedSketch = prepareInputBitmapForApi(sketchBitmap)
        val firebaseSketch = flattenAlphaForFirebaseInput(preparedSketch, AndroidColor.rgb(20, 23, 36))
        val conciseStyleDetail = cleanedPrompt
            .removePrefix("Street graffiti piece on a wall, high detail. Scene:")
            .removePrefix("Street graffiti piece on a wall, high detail:")
            .trim()
        val sketchInstruction = "Use the attached hand-drawn sketch as the exact layout, lettering placement, " +
            "and composition guide. Transform it into a high-detail photorealistic street graffiti wall mural: $conciseStyleDetail"

        val result = executeWithModelFallback(
            explicitKey = explicitKey,
            aspectRatio = aspectRatio,
            imageSize = imageSize,
            systemInstructionText = MURAL_SYSTEM_INSTRUCTION,
            restCall = { modelName ->
                executeRestImageRequest(
                    promptText = sketchInstruction,
                    inputBitmap = preparedSketch,
                    apiKey = explicitKey!!,
                    modelName = modelName,
                    aspectRatio = aspectRatio,
                    imageSize = imageSize,
                    systemInstructionText = MURAL_SYSTEM_INSTRUCTION
                )
            },
            firebaseCall = { model ->
                model.generateContent(
                    content {
                        image(firebaseSketch)
                        text(sketchInstruction)
                    }
                )
            }
        )

        if (result.isSuccess) {
            lastGenerationWasRealAi = true
        }
        return@withContext result
    }

    /**
     * Edits an existing bitmap image according to [editInstruction] via gemini-3.1-flash-image
     * with automatic fallback on transient/model errors.
     * Never silently falls back to procedural artwork on failure.
     */
    suspend fun editImage(
        inputBitmap: Bitmap,
        editInstruction: String,
        customApiKey: String? = null,
        aspectRatio: NanoBananaAspectRatio? = null
    ): Result<Bitmap> = withContext(Dispatchers.IO) {
        lastGenerationWasRealAi = false
        lastSuccessfulModel = null
        if (inputBitmap.isRecycled) {
            Log.e(TAG, "AI failure [code=RECYCLED_INPUT_BITMAP]: inputBitmap is recycled")
            return@withContext Result.failure(AiServiceException("RECYCLED_INPUT_BITMAP", AI_UNAVAILABLE_MESSAGE))
        }

        val cleanedInstruction = editInstruction.trim(' ', '"', '\'', '\t', '\n', '\r')
        if (cleanedInstruction.isBlank()) {
            Log.e(TAG, "AI failure [code=BLANK_INPUT]: editInstruction is blank")
            return@withContext Result.failure(AiServiceException("BLANK_INPUT", AI_UNAVAILABLE_MESSAGE))
        }

        val explicitKey = customApiKey?.trim()
        if (!explicitKey.isNullOrBlank() && explicitKey.length < 20) {
            Log.e(TAG, "AI failure [code=INVALID_BYOK_KEY]: customApiKey length < 20")
            return@withContext Result.failure(AiServiceException("INVALID_BYOK_KEY", AI_UNAVAILABLE_MESSAGE))
        }

        val preparedInput = prepareInputBitmapForApi(inputBitmap)
        val firebaseInput = flattenAlphaForFirebaseInput(preparedInput)
        val result = executeWithModelFallback(
            explicitKey = explicitKey,
            aspectRatio = aspectRatio,
            imageSize = null,
            systemInstructionText = EDIT_SYSTEM_INSTRUCTION,
            restCall = { modelName ->
                executeRestImageRequest(
                    promptText = cleanedInstruction,
                    inputBitmap = preparedInput,
                    apiKey = explicitKey!!,
                    modelName = modelName,
                    aspectRatio = aspectRatio,
                    imageSize = null,
                    systemInstructionText = EDIT_SYSTEM_INSTRUCTION
                )
            },
            firebaseCall = { model ->
                model.generateContent(
                    content {
                        image(firebaseInput)
                        text(cleanedInstruction)
                    }
                )
            }
        )

        if (result.isSuccess) {
            lastGenerationWasRealAi = true
        }
        return@withContext result
    }

    /**
     * Generates a transparent cartoon graffiti character sticker (die-cut style) via gemini-3.1-flash-image.
     * Sets [lastGenerationWasRealAi] = true ONLY when a real AI bitmap is decoded,
     * and knocks out the exterior solid background to full transparency while preserving interior details.
     * Never silently falls back to procedural artwork on failure.
     */
    suspend fun generateCharacterSticker(
        characterPrompt: String,
        onSprayCan: Boolean = true,
        customApiKey: String? = null
    ): Result<Bitmap> = withContext(Dispatchers.IO) {
        lastGenerationWasRealAi = false
        lastSuccessfulModel = null
        val cleanedPrompt = characterPrompt.trim(' ', '"', '\'', '\t', '\n', '\r')
        if (cleanedPrompt.isBlank()) {
            Log.e(TAG, "AI failure [code=BLANK_INPUT]: characterPrompt is blank")
            return@withContext Result.failure(AiServiceException("BLANK_INPUT", AI_UNAVAILABLE_MESSAGE))
        }

        val explicitKey = customApiKey?.trim()
        if (!explicitKey.isNullOrBlank() && explicitKey.length < 20) {
            Log.e(TAG, "AI failure [code=INVALID_BYOK_KEY]: customApiKey length < 20")
            return@withContext Result.failure(AiServiceException("INVALID_BYOK_KEY", AI_UNAVAILABLE_MESSAGE))
        }

        val sprayCanClause = if (onSprayCan) {
            " holding an aerosol spray paint can or perched dynamically on top of a graffiti spray can,"
        } else {
            ""
        }
        val stickerPrompt = "Die-cut cartoon graffiti mascot character sticker: $cleanedPrompt,$sprayCanClause " +
            "continuous bold thick closed black comic ink outer contour, vibrant street art cel-shading (avoid neon green on the character), " +
            "centered full-body character with generous empty margin from all four edges, " +
            "isolated on a completely flat uniform solid chroma-key green (#00FF00) background, " +
            "zero drop shadow, zero floor shadow, zero border frame, zero text, zero wall or background scenery."

        val rawResult = executeWithModelFallback(
            explicitKey = explicitKey,
            aspectRatio = NanoBananaAspectRatio.SQUARE_1_1,
            imageSize = null,
            systemInstructionText = STICKER_SYSTEM_INSTRUCTION,
            restCall = { modelName ->
                executeRestImageRequest(
                    promptText = stickerPrompt,
                    inputBitmap = null,
                    apiKey = explicitKey!!,
                    modelName = modelName,
                    aspectRatio = NanoBananaAspectRatio.SQUARE_1_1,
                    imageSize = null,
                    systemInstructionText = STICKER_SYSTEM_INSTRUCTION
                )
            },
            firebaseCall = { model ->
                model.generateContent(stickerPrompt)
            }
        )

        val rawBitmap = rawResult.getOrElse {
            return@withContext Result.failure(it)
        }

        val finalSticker = try {
            knockoutSolidBackgroundToTransparent(rawBitmap)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Log.w(TAG, "Background knockout failed, returning raw AI sticker: ${t.message}")
            rawBitmap
        }

        lastGenerationWasRealAi = true
        return@withContext Result.success(finalSticker)
    }

    private suspend fun executeWithModelFallback(
        explicitKey: String?,
        aspectRatio: NanoBananaAspectRatio?,
        imageSize: ImageSize?,
        systemInstructionText: String = MURAL_SYSTEM_INSTRUCTION,
        restCall: (String) -> Result<Bitmap>,
        firebaseCall: suspend (GenerativeModel) -> GenerateContentResponse
    ): Result<Bitmap> {
        if (explicitKey.isNullOrBlank() && !isFirebaseAvailable()) {
            Log.e(TAG, "AI failure [code=FIREBASE_UNAVAILABLE]: FirebaseApp is not initialized")
            return Result.failure(AiServiceException("FIREBASE_UNAVAILABLE", AI_UNAVAILABLE_MESSAGE))
        }

        var lastFailure: Result<Bitmap>? = null
        for ((index, modelName) in FALLBACK_MODEL_CHAIN.withIndex()) {
            var attempt = try {
                withTimeout(PER_MODEL_ATTEMPT_TIMEOUT_MS) {
                    if (!explicitKey.isNullOrBlank()) {
                        restCall(modelName)
                    } else {
                        executeFirebaseImageRequest(modelName) {
                            val model = createFirebaseImageModel(
                                modelName = modelName,
                                aspectRatio = aspectRatio,
                                imageSize = imageSize,
                                systemInstructionText = systemInstructionText
                            )
                            firebaseCall(model)
                        }
                    }
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI failure [model=$modelName, code=TIMEOUT]: per-model attempt timed out", e)
                Result.failure(AiServiceException("TIMEOUT", AI_UNAVAILABLE_MESSAGE, e))
            }

            // If a model rejects imageConfig (aspectRatio/imageSize) with HTTP_400 on Firebase AI Logic,
            // retry the same model with safe default imageConfig (responseModalities only) before falling back.
            val initialErrorCode = (attempt.exceptionOrNull() as? AiServiceException)?.errorCode ?: "UNKNOWN"
            if (attempt.isFailure &&
                explicitKey.isNullOrBlank() &&
                initialErrorCode == "HTTP_400" &&
                (aspectRatio != null || imageSize != null)
            ) {
                Log.w(TAG, "Model $modelName returned HTTP_400 with imageConfig; retrying with safe default config")
                attempt = try {
                    withTimeout(PER_MODEL_ATTEMPT_TIMEOUT_MS) {
                        executeFirebaseImageRequest(modelName) {
                            val safeModel = createFirebaseImageModel(
                                modelName = modelName,
                                aspectRatio = null,
                                imageSize = null,
                                systemInstructionText = systemInstructionText
                            )
                            firebaseCall(safeModel)
                        }
                    }
                } catch (e: TimeoutCancellationException) {
                    Log.e(TAG, "AI failure [model=$modelName, code=TIMEOUT]: safe-config retry timed out", e)
                    Result.failure(AiServiceException("TIMEOUT", AI_UNAVAILABLE_MESSAGE, e))
                }
            }

            if (attempt.isSuccess) {
                lastSuccessfulModel = modelName
                return attempt
            }

            lastFailure = attempt
            val errorCode = (attempt.exceptionOrNull() as? AiServiceException)?.errorCode ?: "UNKNOWN"
            if (!isRetryableModelError(errorCode) || index == FALLBACK_MODEL_CHAIN.lastIndex) {
                return attempt
            }
            Log.w(TAG, "Model $modelName failed [code=$errorCode], trying fallback model ${FALLBACK_MODEL_CHAIN[index + 1]}")
        }
        return lastFailure ?: Result.failure(AiServiceException("AI_UNAVAILABLE", AI_UNAVAILABLE_MESSAGE))
    }

    private suspend fun executeFirebaseImageRequest(
        modelName: String = MODEL_NAME,
        block: suspend () -> GenerateContentResponse
    ): Result<Bitmap> {
        if (!isFirebaseAvailable()) {
            Log.e(TAG, "AI failure [code=FIREBASE_UNAVAILABLE]: FirebaseApp is not initialized")
            return Result.failure(AiServiceException("FIREBASE_UNAVAILABLE", AI_UNAVAILABLE_MESSAGE))
        }
        return try {
            val response = block()
            extractBitmapOrFailure(response)
        } catch (e: CancellationException) {
            throw e
        } catch (e: ResponseStoppedException) {
            val finishReason = e.response.candidates.firstOrNull()?.finishReason
            val errorCode = finishReason?.name ?: "RESPONSE_STOPPED"
            Log.e(TAG, "AI failure [model=$modelName, code=$errorCode]: response stopped", e)
            Result.failure(AiServiceException(errorCode, AI_UNAVAILABLE_MESSAGE, e))
        } catch (e: FirebaseAIException) {
            val errorCode = classifyFirebaseErrorCode(e)
            Log.e(TAG, "AI failure [model=$modelName, code=$errorCode]: ${e.message}", e)
            Result.failure(AiServiceException(errorCode, AI_UNAVAILABLE_MESSAGE, e))
        } catch (t: Throwable) {
            val errorCode = classifyFirebaseErrorCode(t)
            Log.e(TAG, "AI failure [model=$modelName, code=$errorCode]: ${t.message}", t)
            Result.failure(AiServiceException(errorCode, AI_UNAVAILABLE_MESSAGE, t))
        }
    }

    internal fun extractBitmapOrFailure(response: GenerateContentResponse): Result<Bitmap> {
        val candidate = response.candidates.firstOrNull()
        if (candidate?.finishReason == FinishReason.NO_IMAGE) {
            Log.e(TAG, "AI failure [code=NO_IMAGE]: candidate finishReason is NO_IMAGE")
            return Result.failure(AiServiceException("NO_IMAGE", AI_UNAVAILABLE_MESSAGE))
        }

        val parts = candidate?.content?.parts.orEmpty()
        val imagePartBitmap = parts
            .filterIsInstance<ImagePart>()
            .mapNotNull { if (!it.isThought) it.image else null }
            .firstOrNull()

        val inlineBitmap = if (imagePartBitmap == null) {
            parts
                .filterIsInstance<InlineDataPart>()
                .firstOrNull { !it.isThought && it.mimeType.startsWith("image/") }
                ?.let { part ->
                    BitmapFactory.decodeByteArray(part.inlineData, 0, part.inlineData.size)
                }
        } else {
            null
        }

        val bitmap = imagePartBitmap ?: inlineBitmap
        if (bitmap == null) {
            val errorCode = candidate?.finishReason
                ?.takeIf { it != FinishReason.STOP }
                ?.name
                ?: "NO_IMAGE_PART"
            Log.e(TAG, "AI failure [code=$errorCode]: missing or undecodable image part")
            return Result.failure(AiServiceException(errorCode, AI_UNAVAILABLE_MESSAGE))
        }

        return Result.success(bitmap)
    }

    /**
     * Flood-fills only exterior border-connected solid background pixels to transparent (`alpha = 0`),
     * preserving enclosed interior whites (such as eyes, teeth, or inner highlight panels).
     *
     * Uses dominant-cluster sampling across the four extreme corners (immune to bottom-center
     * character/spray-can contact and single-pixel corner artifacts) plus 1-pixel soft edge
     * anti-alias feathering to eliminate white sticker halos around dark comic ink outlines.
     */
    fun knockoutSolidBackgroundToTransparent(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        if (w <= 0 || h <= 0) return src
        val out = src.copy(Bitmap.Config.ARGB_8888, true)

        val pixels = IntArray(w * h)
        out.getPixels(pixels, 0, w, 0, 0, w, h)

        // Sample the 4 extreme corners (plus 1px-inset neighbors when image is >= 8x8)
        // so a character touching bottom-center never poisons the background estimate.
        val sampleCoords = mutableListOf(
            0 to 0,
            (w - 1) to 0,
            0 to (h - 1),
            (w - 1) to (h - 1)
        )
        if (w >= 8 && h >= 8) {
            sampleCoords.add(1 to 0)
            sampleCoords.add(0 to 1)
            sampleCoords.add((w - 2) to 0)
            sampleCoords.add((w - 1) to 1)
            sampleCoords.add(1 to (h - 1))
            sampleCoords.add(0 to (h - 2))
            sampleCoords.add((w - 2) to (h - 1))
            sampleCoords.add((w - 1) to (h - 2))
        }

        val opaqueSamples = sampleCoords.mapNotNull { (sx, sy) ->
            val c = pixels[sy * w + sx]
            if (AndroidColor.alpha(c) >= 200) c else null
        }
        if (opaqueSamples.isEmpty()) {
            // Borders are already transparent
            return out
        }

        // Select the largest color cluster among corner samples (majority vote)
        val clusterTolSq = 28 * 28
        var bestCluster = emptyList<Int>()
        for (seed in opaqueSamples) {
            val sr = AndroidColor.red(seed)
            val sg = AndroidColor.green(seed)
            val sb = AndroidColor.blue(seed)
            val members = opaqueSamples.filter { c ->
                val dr = AndroidColor.red(c) - sr
                val dg = AndroidColor.green(c) - sg
                val db = AndroidColor.blue(c) - sb
                dr * dr + dg * dg + db * db <= clusterTolSq
            }
            if (members.size > bestCluster.size) {
                bestCluster = members
            }
        }

        val bgR = bestCluster.sumOf { AndroidColor.red(it) } / bestCluster.size
        val bgG = bestCluster.sumOf { AndroidColor.green(it) } / bestCluster.size
        val bgB = bestCluster.sumOf { AndroidColor.blue(it) } / bestCluster.size

        val isChromaGreenBg = bgG >= 165 && (bgG - maxOf(bgR, bgB)) >= 65

        // Euclidean distance threshold (more accurate than per-channel box tolerance)
        val solidTolSq = if (isChromaGreenBg) 72 * 72 else 46 * 46
        val softEdgeTolSq = if (isChromaGreenBg) 128 * 128 else 96 * 96

        fun colorDistSqToBg(c: Int): Int {
            val dr = AndroidColor.red(c) - bgR
            val dg = AndroidColor.green(c) - bgG
            val db = AndroidColor.blue(c) - bgB
            return dr * dr + dg * dg + db * db
        }

        fun isChromaGreenPixel(c: Int): Boolean {
            val r = AndroidColor.red(c)
            val g = AndroidColor.green(c)
            val b = AndroidColor.blue(c)
            return g >= 150 && (g - maxOf(r, b)) >= 60 && colorDistSqToBg(c) <= solidTolSq
        }

        fun isBackgroundColor(c: Int): Boolean {
            if (AndroidColor.alpha(c) == 0) return false
            return if (isChromaGreenBg) isChromaGreenPixel(c) else colorDistSqToBg(c) <= solidTolSq
        }

        val visited = BooleanArray(w * h)
        val queue = IntArray(w * h)
        var head = 0
        var tail = 0

        fun enqueueIfBg(idx: Int) {
            if (!visited[idx] && isBackgroundColor(pixels[idx])) {
                visited[idx] = true
                queue[tail++] = idx
            }
        }

        for (x in 0 until w) {
            enqueueIfBg(x)
            enqueueIfBg((h - 1) * w + x)
        }
        for (y in 0 until h) {
            enqueueIfBg(y * w)
            enqueueIfBg(y * w + (w - 1))
        }

        while (head < tail) {
            val curr = queue[head++]
            pixels[curr] = AndroidColor.TRANSPARENT
            val x = curr % w
            val y = curr / w
            if (x > 0) enqueueIfBg(curr - 1)
            if (x < w - 1) enqueueIfBg(curr + 1)
            if (y > 0) enqueueIfBg(curr - w)
            if (y < h - 1) enqueueIfBg(curr + w)
        }

        // For chroma-green backgrounds, also knock out trapped interior background pockets
        // (e.g., gaps between legs, arms on hips, or spray can loops) without ever touching white eyes/teeth.
        if (isChromaGreenBg) {
            for (idx in pixels.indices) {
                if (!visited[idx] && AndroidColor.alpha(pixels[idx]) > 0 && isChromaGreenPixel(pixels[idx])) {
                    visited[idx] = true
                    pixels[idx] = AndroidColor.TRANSPARENT
                }
            }
        }

        // 2-pass soft anti-alias halo feathering (+ green spill suppression for chroma-green cutouts)
        val minDist = kotlin.math.sqrt(solidTolSq.toDouble())
        val maxDist = kotlin.math.sqrt(softEdgeTolSq.toDouble())
        val span = (maxDist - minDist).coerceAtLeast(1.0)
        val edgeDistance = IntArray(w * h) { if (visited[it]) 0 else 99 }
        for (pass in 1..2) {
            val prevLevel = pass - 1
            for (y in 0 until h) {
                val rowOffset = y * w
                for (x in 0 until w) {
                    val idx = rowOffset + x
                    if (edgeDistance[idx] <= prevLevel) continue
                    val touchesPrev =
                        (x > 0 && edgeDistance[idx - 1] == prevLevel) ||
                            (x < w - 1 && edgeDistance[idx + 1] == prevLevel) ||
                            (y > 0 && edgeDistance[idx - w] == prevLevel) ||
                            (y < h - 1 && edgeDistance[idx + w] == prevLevel)
                    if (!touchesPrev) continue
                    edgeDistance[idx] = pass

                    val c = pixels[idx]
                    val a = AndroidColor.alpha(c)
                    if (a == 0) continue
                    var r = AndroidColor.red(c)
                    var g = AndroidColor.green(c)
                    var b = AndroidColor.blue(c)
                    val dSq = colorDistSqToBg(c)
                    if (dSq < softEdgeTolSq) {
                        val dist = kotlin.math.sqrt(dSq.toDouble())
                        val rawFactor = ((dist - minDist) / span).coerceIn(0.0, 1.0)
                        val factor = if (pass == 1) rawFactor else (0.5 + 0.5 * rawFactor)
                        val newAlpha = (a * factor).toInt().coerceIn(0, 255)
                        if (isChromaGreenBg && g > maxOf(r, b)) {
                            g = maxOf(r, b)
                        }
                        pixels[idx] = AndroidColor.argb(newAlpha, r, g, b)
                    } else if (isChromaGreenBg && pass == 1 && g > maxOf(r, b) + 24) {
                        // Despill green fringe on opaque 1px ink border
                        g = maxOf(r, b) + 12
                        pixels[idx] = AndroidColor.argb(a, r, g.coerceAtMost(255), b)
                    }
                }
            }
        }

        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return out
    }

    /**
     * Generates a clean transparent-background cartoon graffiti mascot character off-network
     * honoring user traits (e.g. bullet/missile shape, legs & sneakers, bandana, spray can).
     */
    private fun generateProceduralCharacterSticker(
        promptText: String,
        onSprayCan: Boolean
    ): Bitmap {
        val size = 512
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val lower = promptText.lowercase()
        val rng = Random(promptText.hashCode().toLong())

        val cx = size * 0.5f
        val cy = size * 0.46f

        val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.rgb(18, 18, 24)
            style = Paint.Style.STROKE
            strokeWidth = 10f
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }

        // Optional aerosol spray can base if onSprayCan is enabled
        if (onSprayCan) {
            val canBody = RectF(cx - 86f, cy + 70f, cx + 86f, size - 44f)
            val canPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    canBody.left, canBody.top, canBody.right, canBody.top,
                    intArrayOf(AndroidColor.rgb(0, 180, 220), AndroidColor.rgb(0, 229, 255), AndroidColor.rgb(0, 120, 170)),
                    null, Shader.TileMode.CLAMP
                )
                style = Paint.Style.FILL
            }
            canvas.drawRoundRect(canBody, 22f, 22f, canPaint)
            canvas.drawRoundRect(canBody, 22f, 22f, outlinePaint)

            // Chrome dome & nozzle on spray can
            val domePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = AndroidColor.rgb(210, 220, 230)
                style = Paint.Style.FILL
            }
            canvas.drawArc(RectF(cx - 78f, cy + 38f, cx + 78f, cy + 106f), 180f, 180f, true, domePaint)
            canvas.drawArc(RectF(cx - 78f, cy + 38f, cx + 78f, cy + 106f), 180f, 180f, true, outlinePaint)
            val nozzleRect = RectF(cx - 20f, cy + 18f, cx + 20f, cy + 44f)
            canvas.drawRoundRect(nozzleRect, 6f, 6f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.WHITE })
            canvas.drawRoundRect(nozzleRect, 6f, 6f, outlinePaint)
        }

        // Cartoon legs & graffiti kicks (drawn whenever legs requested or default mascot)
        val hasLegs = lower.contains("leg") || lower.contains("bullet") || !onSprayCan || lower.contains("character")
        if (hasLegs) {
            val legYTop = if (onSprayCan) cy + 28f else cy + 56f
            val legYBot = if (onSprayCan) cy + 88f else size - 64f
            // Legs
            canvas.drawLine(cx - 34f, legYTop, cx - 44f, legYBot, outlinePaint)
            canvas.drawLine(cx + 34f, legYTop, cx + 44f, legYBot, outlinePaint)
            // Chunky street sneakers
            val shoePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.rgb(255, 60, 120) }
            val leftShoe = RectF(cx - 78f, legYBot - 10f, cx - 22f, legYBot + 24f)
            val rightShoe = RectF(cx + 22f, legYBot - 10f, cx + 78f, legYBot + 24f)
            canvas.drawRoundRect(leftShoe, 14f, 14f, shoePaint)
            canvas.drawRoundRect(leftShoe, 14f, 14f, outlinePaint)
            canvas.drawRoundRect(rightShoe, 14f, 14f, shoePaint)
            canvas.drawRoundRect(rightShoe, 14f, 14f, outlinePaint)
        }

        // Character Body: pointed copper/gold bullet if prompt mentions bullet/ammo, else neon spray character
        val isBullet = lower.contains("bullet") || lower.contains("rifle") || lower.contains("ammo")
        val bodyTop = if (onSprayCan) cy - 135f else cy - 150f
        val bodyBot = if (onSprayCan) cy + 42f else cy + 68f
        val bodyRect = RectF(cx - 72f, bodyTop + 62f, cx + 72f, bodyBot)

        val bodyPath = Path().apply {
            if (isBullet) {
                // Pointed bullet warhead tip + brass casing body
                moveTo(cx - 70f, bodyTop + 78f)
                quadTo(cx - 64f, bodyTop + 12f, cx, bodyTop)
                quadTo(cx + 64f, bodyTop + 12f, cx + 70f, bodyTop + 78f)
                lineTo(cx + 70f, bodyBot)
                lineTo(cx - 70f, bodyBot)
                close()
            } else {
                addRoundRect(RectF(cx - 76f, bodyTop + 14f, cx + 76f, bodyBot), 42f, 42f, Path.Direction.CW)
            }
        }

        val bodyFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = if (isBullet) {
                LinearGradient(
                    cx - 70f, bodyTop, cx + 70f, bodyBot,
                    intArrayOf(AndroidColor.rgb(255, 168, 52), AndroidColor.rgb(255, 215, 70), AndroidColor.rgb(196, 128, 30)),
                    null, Shader.TileMode.CLAMP
                )
            } else {
                val hueColor = intArrayOf(
                    AndroidColor.rgb(255, 80, 180),
                    AndroidColor.rgb(0, 229, 255),
                    AndroidColor.rgb(160, 255, 80)
                )[rng.nextInt(3)]
                LinearGradient(cx, bodyTop, cx, bodyBot, hueColor, AndroidColor.rgb(120, 40, 200), Shader.TileMode.CLAMP)
            }
            style = Paint.Style.FILL
        }
        canvas.drawPath(bodyPath, bodyFill)
        canvas.drawPath(bodyPath, outlinePaint)

        // Eyes
        val eyeY = bodyTop + 100f
        val whiteFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.WHITE }
        val pupilFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.BLACK }
        canvas.drawOval(RectF(cx - 42f, eyeY - 22f, cx - 6f, eyeY + 18f), whiteFill)
        canvas.drawOval(RectF(cx - 42f, eyeY - 22f, cx - 6f, eyeY + 18f), outlinePaint)
        canvas.drawOval(RectF(cx + 6f, eyeY - 22f, cx + 42f, eyeY + 18f), whiteFill)
        canvas.drawOval(RectF(cx + 6f, eyeY - 22f, cx + 42f, eyeY + 18f), outlinePaint)
        canvas.drawCircle(cx - 22f, eyeY, 8f, pupilFill)
        canvas.drawCircle(cx + 22f, eyeY, 8f, pupilFill)

        // Bandana mask (drawn across brow / lower face when prompt mentions bandana or mask)
        if (lower.contains("bandana") || lower.contains("mask") || lower.contains("scarf") || lower.contains("gang")) {
            val bandanaColor = when {
                lower.contains("blue") -> AndroidColor.rgb(0, 140, 255)
                lower.contains("green") -> AndroidColor.rgb(34, 197, 94)
                lower.contains("purple") -> AndroidColor.rgb(168, 85, 247)
                else -> AndroidColor.rgb(225, 29, 72)
            }
            val bandanaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = bandanaColor
                style = Paint.Style.FILL
            }
            val bandanaPath = Path().apply {
                moveTo(cx - 72f, eyeY + 10f)
                quadTo(cx, eyeY + 28f, cx + 72f, eyeY + 10f)
                lineTo(cx + 70f, bodyBot - 8f)
                quadTo(cx, bodyBot + 14f, cx - 70f, bodyBot - 8f)
                close()
            }
            canvas.drawPath(bandanaPath, bandanaPaint)
            canvas.drawPath(bandanaPath, outlinePaint)

            // Trailing bandana knot tails
            val tailPath = Path().apply {
                moveTo(cx + 70f, eyeY + 18f)
                lineTo(cx + 122f, eyeY + 2f)
                lineTo(cx + 104f, eyeY + 34f)
                close()
            }
            canvas.drawPath(tailPath, bandanaPaint)
            canvas.drawPath(tailPath, outlinePaint)
        }

        // Gloved cartoon arms + mini spray nozzle prop
        val armY = eyeY + 32f
        canvas.drawLine(cx - 70f, armY, cx - 108f, armY + 22f, outlinePaint)
        canvas.drawLine(cx + 70f, armY, cx + 108f, armY - 12f, outlinePaint)
        canvas.drawCircle(cx - 112f, armY + 24f, 18f, whiteFill)
        canvas.drawCircle(cx - 112f, armY + 24f, 18f, outlinePaint)
        canvas.drawCircle(cx + 112f, armY - 14f, 18f, whiteFill)
        canvas.drawCircle(cx + 112f, armY - 14f, 18f, outlinePaint)

        return bmp
    }

    private fun executeRestImageRequest(
        promptText: String,
        inputBitmap: Bitmap?,
        apiKey: String,
        modelName: String = MODEL_NAME,
        aspectRatio: NanoBananaAspectRatio? = null,
        imageSize: ImageSize? = null,
        systemInstructionText: String = MURAL_SYSTEM_INSTRUCTION
    ): Result<Bitmap> {
        return try {
            val supportsImageSize = modelName == MODEL_NAME || modelName == MODEL_PREVIEW
            val requestJson = JSONObject().apply {
                put("systemInstruction", JSONObject().apply {
                    put("parts", JSONArray().apply {
                        put(JSONObject().apply {
                            put("text", systemInstructionText)
                        })
                    })
                })
                val parts = JSONArray().apply {
                    if (inputBitmap != null) {
                        if (inputBitmap.isRecycled) {
                            Log.e(TAG, "AI failure [code=RECYCLED_INPUT_BITMAP]: inputBitmap is recycled")
                            return Result.failure(AiServiceException("RECYCLED_INPUT_BITMAP", AI_UNAVAILABLE_MESSAGE))
                        }
                        val stream = ByteArrayOutputStream()
                        val usePng = inputBitmap.hasAlpha()
                        val compressed = if (usePng) {
                            inputBitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
                        } else {
                            inputBitmap.compress(Bitmap.CompressFormat.JPEG, 92, stream)
                        }
                        if (!compressed) {
                            Log.e(TAG, "AI failure [code=BITMAP_COMPRESS_FAILED]: failed to compress inputBitmap")
                            return Result.failure(AiServiceException("BITMAP_COMPRESS_FAILED", AI_UNAVAILABLE_MESSAGE))
                        }
                        val base64 = Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)
                        put(JSONObject().apply {
                            put("inline_data", JSONObject().apply {
                                put("mime_type", if (usePng) "image/png" else "image/jpeg")
                                put("data", base64)
                            })
                        })
                    }
                    put(JSONObject().apply {
                        put("text", promptText)
                    })
                }
                put("contents", JSONArray().apply {
                    put(JSONObject().apply {
                        put("parts", parts)
                    })
                })
                put("generationConfig", JSONObject().apply {
                    put("responseModalities", JSONArray().apply {
                        put("TEXT")
                        put("IMAGE")
                    })
                    if (aspectRatio != null || (imageSize != null && supportsImageSize)) {
                        put("imageConfig", JSONObject().apply {
                            if (aspectRatio != null) {
                                put("aspectRatio", aspectRatio.restValue)
                            }
                            if (imageSize != null && supportsImageSize) {
                                val sizeStr = when (imageSize) {
                                    ImageSize.SIZE_512 -> "512px"
                                    ImageSize.SIZE_1K -> "1K"
                                    ImageSize.SIZE_2K -> "2K"
                                    ImageSize.SIZE_4K -> "4K"
                                    else -> "1K"
                                }
                                put("imageSize", sizeStr)
                            }
                        })
                    }
                })
            }

            val url = "$REST_BASE_URL/$modelName:generateContent?key=${apiKey.trim()}"
            val body = requestJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
            val request = Request.Builder().url(url).post(body).build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val err = response.body?.string().orEmpty()
                    val errorCode = "HTTP_${response.code}"
                    Log.e(TAG, "AI failure [code=$errorCode] for $modelName: $err")
                    return Result.failure(AiServiceException(errorCode, AI_UNAVAILABLE_MESSAGE))
                }
                val respBody = response.body?.string().orEmpty()
                parseRestImageResponse(respBody)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            val errorCode = t::class.simpleName ?: "REST_ERROR"
            Log.e(TAG, "AI failure [model=$modelName, code=$errorCode]: ${t.message}", t)
            Result.failure(AiServiceException(errorCode, AI_UNAVAILABLE_MESSAGE, t))
        }
    }

    internal fun parseRestImageResponse(respBody: String): Result<Bitmap> {
        return try {
            val root = JSONObject(respBody)
            val candidates = root.optJSONArray("candidates")
            if (candidates == null || candidates.length() == 0) {
                val blockReason = root.optJSONObject("promptFeedback")?.optString("blockReason").orEmpty().trim()
                val errorCode = if (blockReason.isNotBlank()) blockReason else "NO_CANDIDATES"
                Log.e(TAG, "AI failure [code=$errorCode]: no candidates in REST response")
                return Result.failure(AiServiceException(errorCode, AI_UNAVAILABLE_MESSAGE))
            }

            val first = candidates.optJSONObject(0)
            val finishReason = first?.optString("finishReason").orEmpty().trim()
            if (finishReason == "NO_IMAGE") {
                Log.e(TAG, "AI failure [code=NO_IMAGE]: REST candidate finishReason is NO_IMAGE")
                return Result.failure(AiServiceException("NO_IMAGE", AI_UNAVAILABLE_MESSAGE))
            }

            val partsArray = first?.optJSONObject("content")?.optJSONArray("parts")
            if (partsArray != null) {
                for (i in 0 until partsArray.length()) {
                    val part = partsArray.optJSONObject(i) ?: continue
                    if (part.optBoolean("thought", false)) continue
                    val inlineData = part.optJSONObject("inline_data") ?: part.optJSONObject("inlineData") ?: continue
                    val mimeType = inlineData.optString("mime_type").ifBlank { inlineData.optString("mimeType") }
                    if (mimeType.isNotBlank() && !mimeType.startsWith("image/")) continue
                    val base64Data = inlineData.optString("data")
                    if (base64Data.isNotBlank()) {
                        val decoded = runCatching {
                            val bytes = Base64.decode(base64Data, Base64.DEFAULT)
                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        }.getOrNull()
                        if (decoded != null) {
                            return Result.success(decoded)
                        }
                    }
                }
            }

            val errorCode = finishReason.takeIf { it.isNotBlank() && it != "STOP" } ?: "NO_IMAGE_PART"
            Log.e(TAG, "AI failure [code=$errorCode]: missing or undecodable image part in REST response")
            Result.failure(AiServiceException(errorCode, AI_UNAVAILABLE_MESSAGE))
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            val errorCode = t::class.simpleName ?: "REST_PARSE_ERROR"
            Log.e(TAG, "AI failure [code=$errorCode]: ${t.message}", t)
            Result.failure(AiServiceException(errorCode, AI_UNAVAILABLE_MESSAGE, t))
        }
    }

    /**
     * Rich procedural high-resolution street-art mural generator.
     * Matches the prompt against NanoBananaPresets.STYLES or extracts keywords,
     * renders layered aerosol art (wall, lettering, 3D blocks, mists, drips, splatters, highlights, vignette).
     */
    fun generateProceduralStreetArt(prompt: String): Bitmap {
        val width = 1440
        val height = 1080
        val promptLower = prompt.lowercase()

        // 1. Match against the 10 NanoBananaPresets.STYLES or keyword mapping
        val matchedPreset: NanoBananaStyle? = NanoBananaPresets.STYLES.firstOrNull { preset ->
            promptLower.contains(preset.id) ||
            promptLower.contains(preset.name.lowercase()) ||
            promptLower.contains(preset.defaultText.lowercase())
        } ?: when {
            promptLower.contains("bboy") || promptLower.contains("subway") || promptLower.contains("mta") || promptLower.contains("wholecar") ->
                NanoBananaPresets.STYLES.find { it.id == "nyc_bboy_burner" }
            promptLower.contains("lowrider") || promptLower.contains("chicano") || promptLower.contains("hydraulic") || promptLower.contains("eastside") ->
                NanoBananaPresets.STYLES.find { it.id == "la_lowrider_chicano" }
            promptLower.contains("crown") || promptLower.contains("bubble") || promptLower.contains("throwie") || promptLower.contains("king") ->
                NanoBananaPresets.STYLES.find { it.id == "brooklyn_king_crown" }
            promptLower.contains("neon") || promptLower.contains("times square") || promptLower.contains("broadway") || promptLower.contains("cyber") ->
                NanoBananaPresets.STYLES.find { it.id == "times_square_neon" }
            promptLower.contains("asphalt") || promptLower.contains("queens") || promptLower.contains("barbed") || promptLower.contains("gritty") ->
                NanoBananaPresets.STYLES.find { it.id == "queensbridge_asphalt" }
            promptLower.contains("bronx") || promptLower.contains("sedgwick") || promptLower.contains("turntable") || promptLower.contains("park jam") ->
                NanoBananaPresets.STYLES.find { it.id == "bronx_sedgwick_jam" }
            promptLower.contains("venice") || promptLower.contains("boardwalk") || promptLower.contains("beach") || promptLower.contains("sunset") ->
                NanoBananaPresets.STYLES.find { it.id == "venice_boardwalk_vibe" }
            promptLower.contains("steel") || promptLower.contains("train yard") || promptLower.contains("silver") || promptLower.contains("chrome") ->
                NanoBananaPresets.STYLES.find { it.id == "subway_mta_steel" }
            promptLower.contains("harlem") || promptLower.contains("water tower") || promptLower.contains("rooftop") || promptLower.contains("parapet") ->
                NanoBananaPresets.STYLES.find { it.id == "harlem_rooftop_sunset" }
            promptLower.contains("compton") || promptLower.contains("south central") || promptLower.contains("candy") ->
                NanoBananaPresets.STYLES.find { it.id == "compton_south_central" }
            else -> null
        }

        // 2. Extract tag text from quotes or synthesized keywords
        val quoteRegex = Regex("\"([^\"]+)\"")
        val quotedMatch = quoteRegex.find(prompt)?.groupValues?.get(1)?.trim()?.uppercase()
        val rawTag = quotedMatch
            ?: matchedPreset?.defaultText
            ?: run {
                val candidateWords = prompt.split("\\s+".toRegex())
                    .map { it.filter { c -> c.isLetter() }.uppercase() }
                    .filter { it.length in 3..8 }
                candidateWords.firstOrNull() ?: "GRAFFITI"
            }
        val tagText = if (rawTag.length > 8) rawTag.take(8) else rawTag

        // 3. Configure graffiti parameters based on matched preset or keywords
        val config = when (matchedPreset?.id) {
            "nyc_bboy_burner" -> GraffitiConfig(
                text = tagText,
                fillColorIndex = 0, // Neon Pink
                isGradient = true,
                gradientColorIndex = 1, // Electric Cyan
                outlineColorIndex = 1, // Black
                wallIndex = GraffitiPalettes.WALLS.indexOfFirst { it.type == WallType.SUBWAY_CAR }.coerceAtLeast(0),
                fontStyle = GraffitiFontStyle.DON_GRAFFITI,
                mascot = MascotCharacter.SPRAY_CAN,
                mascotPosition = MascotPosition.RIGHT,
                drips = true,
                splats = true,
                highlights = true
            )
            "la_lowrider_chicano" -> GraffitiConfig(
                text = tagText,
                fillColorIndex = 8, // Pure Gold
                isGradient = true,
                gradientColorIndex = 5, // Grape Violet
                outlineColorIndex = 1, // Black
                wallIndex = GraffitiPalettes.WALLS.indexOfFirst { it.type == WallType.DARK_ALLEY }.coerceAtLeast(0),
                fontStyle = GraffitiFontStyle.DON_GRAFFITI,
                mascot = MascotCharacter.STREET_BULLDOG,
                mascotPosition = MascotPosition.LEFT,
                drips = true,
                splats = true,
                highlights = true
            )
            "brooklyn_king_crown" -> GraffitiConfig(
                text = tagText,
                fillColorIndex = 3, // Toxic Lime
                isGradient = true,
                gradientColorIndex = 2, // Acid Yellow
                outlineColorIndex = 1, // Black
                wallIndex = GraffitiPalettes.WALLS.indexOfFirst { it.type == WallType.RED_BRICK }.coerceAtLeast(0),
                fontStyle = GraffitiFontStyle.SISTER_SPRAY,
                mascot = MascotCharacter.NONE,
                drips = true,
                splats = true,
                highlights = true
            )
            "times_square_neon" -> GraffitiConfig(
                text = tagText,
                fillColorIndex = 1, // Electric Cyan
                isGradient = true,
                gradientColorIndex = 11, // Hot Magenta
                outlineColorIndex = 0, // White
                wallIndex = GraffitiPalettes.WALLS.indexOfFirst { it.type == WallType.DARK_SLATE }.coerceAtLeast(0),
                fontStyle = GraffitiFontStyle.URBAN_JUNGLE,
                mascot = MascotCharacter.MECH_BOT,
                mascotPosition = MascotPosition.RIGHT,
                drips = true,
                splats = true,
                highlights = true
            )
            "queensbridge_asphalt" -> GraffitiConfig(
                text = tagText,
                fillColorIndex = 4, // Flame Orange
                isGradient = true,
                gradientColorIndex = 10, // Chrome Silver
                outlineColorIndex = 1, // Black
                wallIndex = GraffitiPalettes.WALLS.indexOfFirst { it.type == WallType.DARK_ALLEY }.coerceAtLeast(0),
                fontStyle = GraffitiFontStyle.MOST_WASTED,
                mascot = MascotCharacter.ALLEY_RAT,
                mascotPosition = MascotPosition.RIGHT,
                drips = true,
                splats = true,
                highlights = true
            )
            "bronx_sedgwick_jam" -> GraffitiConfig(
                text = tagText,
                fillColorIndex = 8, // Pure Gold
                isGradient = true,
                gradientColorIndex = 4, // Flame Orange
                outlineColorIndex = 1, // Black
                wallIndex = GraffitiPalettes.WALLS.indexOfFirst { it.type == WallType.RED_BRICK }.coerceAtLeast(0),
                fontStyle = GraffitiFontStyle.DON_GRAFFITI,
                mascot = MascotCharacter.SPRAY_CAN,
                mascotPosition = MascotPosition.LEFT,
                drips = true,
                splats = true,
                highlights = true
            )
            "venice_boardwalk_vibe" -> GraffitiConfig(
                text = tagText,
                fillColorIndex = 1, // Electric Cyan
                isGradient = true,
                gradientColorIndex = 4, // Flame Orange
                outlineColorIndex = 0, // White
                wallIndex = GraffitiPalettes.WALLS.indexOfFirst { it.type == WallType.VENICE_BEACH_WALL }.let { if (it >= 0) it else 0 },
                fontStyle = GraffitiFontStyle.SISTER_SPRAY,
                mascot = MascotCharacter.ASTRO_CADET,
                mascotPosition = MascotPosition.RIGHT,
                drips = true,
                splats = true,
                highlights = true
            )
            "subway_mta_steel" -> GraffitiConfig(
                text = tagText,
                fillColorIndex = 10, // Chrome Silver
                isGradient = true,
                gradientColorIndex = 5, // Grape Violet
                outlineColorIndex = 1, // Black
                wallIndex = GraffitiPalettes.WALLS.indexOfFirst { it.type == WallType.FREIGHT_YARD }.coerceAtLeast(0),
                fontStyle = GraffitiFontStyle.DON_GRAFFITI,
                mascot = MascotCharacter.NONE,
                drips = true,
                splats = true,
                highlights = true
            )
            "harlem_rooftop_sunset" -> GraffitiConfig(
                text = tagText,
                fillColorIndex = 8, // Pure Gold
                isGradient = true,
                gradientColorIndex = 12, // Burnt Rust
                outlineColorIndex = 1, // Black
                wallIndex = GraffitiPalettes.WALLS.indexOfFirst { it.type == WallType.ROOFTOP_SKYLINE }.coerceAtLeast(0),
                fontStyle = GraffitiFontStyle.DON_GRAFFITI,
                mascot = MascotCharacter.NONE,
                drips = true,
                splats = true,
                highlights = true
            )
            "compton_south_central" -> GraffitiConfig(
                text = tagText,
                fillColorIndex = 6, // Fire Red
                isGradient = true,
                gradientColorIndex = 8, // Pure Gold
                outlineColorIndex = 1, // Black
                wallIndex = GraffitiPalettes.WALLS.indexOfFirst { it.type == WallType.COMPTON_STREET }.let { if (it >= 0) it else 0 },
                fontStyle = GraffitiFontStyle.MOST_WASTED,
                mascot = MascotCharacter.STREET_BULLDOG,
                mascotPosition = MascotPosition.LEFT,
                drips = true,
                splats = true,
                highlights = true
            )
            else -> {
                // Heuristic mapping from prompt keywords
                val isBrick = promptLower.contains("brick")
                val isSubway = promptLower.contains("subway") || promptLower.contains("train")
                val isSteel = promptLower.contains("steel") || promptLower.contains("freight")
                val isRoof = promptLower.contains("skyline") || promptLower.contains("rooftop")

                val wallIdx = when {
                    isSubway -> GraffitiPalettes.WALLS.indexOfFirst { it.type == WallType.SUBWAY_CAR }
                    isBrick -> GraffitiPalettes.WALLS.indexOfFirst { it.type == WallType.RED_BRICK }
                    isSteel -> GraffitiPalettes.WALLS.indexOfFirst { it.type == WallType.FREIGHT_YARD }
                    isRoof -> GraffitiPalettes.WALLS.indexOfFirst { it.type == WallType.ROOFTOP_SKYLINE }
                    else -> GraffitiPalettes.WALLS.indexOfFirst { it.type == WallType.DARK_ALLEY }
                }.coerceAtLeast(0)

                val font = when {
                    promptLower.contains("wildstyle") -> GraffitiFontStyle.DON_GRAFFITI
                    promptLower.contains("throw") || promptLower.contains("bubble") -> GraffitiFontStyle.SISTER_SPRAY
                    promptLower.contains("chicano") || promptLower.contains("handstyle") -> GraffitiFontStyle.DON_GRAFFITI
                    promptLower.contains("wasted") || promptLower.contains("gritty") -> GraffitiFontStyle.MOST_WASTED
                    promptLower.contains("cyber") || promptLower.contains("futuristic") -> GraffitiFontStyle.URBAN_JUNGLE
                    else -> GraffitiFontStyle.SISTER_SPRAY
                }

                val fillIdx = when {
                    promptLower.contains("pink") -> 0
                    promptLower.contains("cyan") || promptLower.contains("blue") -> 1
                    promptLower.contains("yellow") -> 2
                    promptLower.contains("lime") || promptLower.contains("green") -> 3
                    promptLower.contains("orange") -> 4
                    promptLower.contains("purple") || promptLower.contains("violet") -> 5
                    promptLower.contains("red") -> 6
                    promptLower.contains("gold") -> 8
                    promptLower.contains("chrome") || promptLower.contains("silver") -> 10
                    else -> 1 // Electric Cyan default
                }

                GraffitiConfig(
                    text = tagText,
                    fillColorIndex = fillIdx,
                    isGradient = true,
                    gradientColorIndex = if (fillIdx == 0) 1 else 0,
                    outlineColorIndex = 1,
                    wallIndex = wallIdx,
                    fontStyle = font,
                    mascot = if (promptLower.contains("robot") || promptLower.contains("mech")) MascotCharacter.MECH_BOT else MascotCharacter.SPRAY_CAN,
                    mascotPosition = MascotPosition.RIGHT,
                    drips = true,
                    splats = true,
                    highlights = true
                )
            }
        }

        // 4. Render base mural using GraffitiRenderer
        val baseBitmap = GraffitiRenderer.createBitmap(config, width = width, height = height)
        val mural = baseBitmap.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(mural)
        val rng = Random((prompt.hashCode().toLong() and 0xFFFFFFFFL))

        // 5. Layer 1: Neon Glow Underlay / Aerosol Halo
        val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 32f
            color = AndroidColor.argb(80, 0, 220, 255)
        }
        val haloRect = RectF(width * 0.12f, height * 0.28f, width * 0.88f, height * 0.72f)
        canvas.drawRoundRect(haloRect, 60f, 60f, haloPaint)

        // 6. Layer 2: Aerosol Overspray Mist & Paint Splatters
        val mistPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val mistColors = intArrayOf(
            AndroidColor.argb(55, 255, 80, 180),
            AndroidColor.argb(60, 0, 220, 255),
            AndroidColor.argb(50, 255, 220, 0),
            AndroidColor.argb(45, 140, 255, 80)
        )
        for (i in 0 until 120) {
            val cx = width * (0.08f + rng.nextFloat() * 0.84f)
            val cy = height * (0.20f + rng.nextFloat() * 0.65f)
            val radius = 2f + rng.nextFloat() * 14f
            mistPaint.color = mistColors[rng.nextInt(mistColors.size)]
            canvas.drawCircle(cx, cy, radius, mistPaint)
        }

        // Heavy splatter droplets with satellite clusters
        val splatterPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val splatterColors = intArrayOf(
            AndroidColor.rgb(255, 80, 180),
            AndroidColor.rgb(0, 220, 255),
            AndroidColor.rgb(255, 220, 0),
            AndroidColor.rgb(20, 20, 20)
        )
        for (cluster in 0 until 8) {
            val clusterX = width * (0.15f + rng.nextFloat() * 0.70f)
            val clusterY = height * (0.25f + rng.nextFloat() * 0.55f)
            val clusterColor = splatterColors[rng.nextInt(splatterColors.size)]
            splatterPaint.color = clusterColor
            // Center drop
            canvas.drawCircle(clusterX, clusterY, 8f + rng.nextFloat() * 10f, splatterPaint)
            // Satellites
            for (sat in 0 until 6) {
                val angle = rng.nextFloat() * 2f * Math.PI.toFloat()
                val dist = 14f + rng.nextFloat() * 45f
                val sx = clusterX + cos(angle) * dist
                val sy = clusterY + sin(angle) * dist
                canvas.drawCircle(sx, sy, 2f + rng.nextFloat() * 4f, splatterPaint)
            }
        }

        // 7. Layer 3: Organic Vertical Drips Flowing from Bottom of Letters
        val dripPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        val dripColors = intArrayOf(
            AndroidColor.rgb(255, 80, 180),
            AndroidColor.rgb(0, 220, 255),
            AndroidColor.rgb(255, 220, 0),
            AndroidColor.rgb(140, 255, 80)
        )
        val dripYStart = height * 0.65f
        for (d in 0 until 10) {
            val dripX = width * (0.18f + (d / 10f) * 0.64f) + (rng.nextFloat() * 24f - 12f)
            val dripLen = 45f + rng.nextFloat() * 120f
            dripPaint.color = dripColors[d % dripColors.size]

            val dripPath = Path().apply {
                moveTo(dripX - 5f, dripYStart)
                lineTo(dripX - 3f, dripYStart + dripLen - 12f)
                // Pooling drop at end
                arcTo(
                    RectF(dripX - 8f, dripYStart + dripLen - 16f, dripX + 8f, dripYStart + dripLen),
                    180f,
                    -180f,
                    false
                )
                lineTo(dripX + 3f, dripYStart + dripLen - 12f)
                lineTo(dripX + 5f, dripYStart)
                close()
            }
            canvas.drawPath(dripPath, dripPaint)
            // Drip highlight
            val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = AndroidColor.argb(160, 255, 255, 255)
            }
            canvas.drawCircle(dripX - 2f, dripYStart + dripLen - 8f, 2.5f, highlightPaint)
        }

        // 8. Layer 4: Star Highlights & 4-Point Glints on Upper Letter Edges
        val glintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.WHITE
            style = Paint.Style.FILL
        }
        for (s in 0 until 6) {
            val gx = width * (0.20f + rng.nextFloat() * 0.60f)
            val gy = height * (0.32f + rng.nextFloat() * 0.28f)
            drawStarGlint(canvas, gx, gy, 14f + rng.nextFloat() * 12f, glintPaint)
        }

        // 9. Layer 5: Stencils matching preset identity
        if (matchedPreset?.id == "brooklyn_king_crown" || promptLower.contains("crown") || promptLower.contains("king")) {
            // Draw 3-point street king gold crown above letters
            drawStreetKingCrown(canvas, width * 0.50f, height * 0.26f, 130f, 85f)
        } else if (matchedPreset?.id == "nyc_bboy_burner" || promptLower.contains("bboy") || promptLower.contains("boombox")) {
            // Draw boombox silhouette stencil in top corner
            drawBoomboxStencil(canvas, width * 0.86f, height * 0.20f, 120f, 75f)
        } else if (matchedPreset?.id == "la_lowrider_chicano" || matchedPreset?.id == "venice_boardwalk_vibe" || promptLower.contains("palm")) {
            // Draw palm tree silhouettes along bottom edge
            drawPalmSilhouette(canvas, width * 0.08f, height * 0.85f, 90f)
            drawPalmSilhouette(canvas, width * 0.92f, height * 0.88f, 75f)
        }

        // 10. Layer 6: Handstyle Street Tag Signature in Bottom Corner
        val signaturePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.argb(200, 255, 255, 255)
            textSize = 34f
            typeface = Typeface.DEFAULT_BOLD
            isFakeBoldText = true
        }
        val sigText = "~ $tagText ONE ~"
        canvas.drawText(sigText, width * 0.05f, height * 0.94f, signaturePaint)
        // Underline arrow
        val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.argb(180, 0, 220, 255)
            strokeWidth = 4f
            style = Paint.Style.STROKE
        }
        val sigLen = signaturePaint.measureText(sigText)
        val ax1 = width * 0.05f
        val ax2 = ax1 + sigLen + 20f
        val ay = height * 0.955f
        canvas.drawLine(ax1, ay, ax2, ay, arrowPaint)
        canvas.drawLine(ax2 - 12f, ay - 8f, ax2, ay, arrowPaint)
        canvas.drawLine(ax2 - 12f, ay + 8f, ax2, ay, arrowPaint)

        // 11. Layer 7: Gritty Photographic Vignette
        val vignettePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                width * 0.5f,
                height * 0.5f,
                width * 0.65f,
                intArrayOf(AndroidColor.TRANSPARENT, AndroidColor.argb(120, 0, 0, 0)),
                floatArrayOf(0.7f, 1.0f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), vignettePaint)

        return mural
    }

    /**
     * Procedural street-art image editing fallback.
     * Takes an input bitmap and composites dynamic aerosol drips, splatters, neon glow halos,
     * king crowns, star glints, and signature tags directly onto the canvas.
     */
    fun editProceduralStreetArt(inputBitmap: Bitmap, instruction: String): Bitmap {
        val edited = inputBitmap.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(edited)
        val width = edited.width.toFloat()
        val height = edited.height.toFloat()
        val instLower = instruction.lowercase()
        val rng = Random((instruction.hashCode().toLong() and 0xFFFFFFFFL))

        var effectApplied = false

        // Effect A: Vertical Aerosol Drips
        if (instLower.contains("drip") || instLower.contains("melt") || instLower.contains("paint")) {
            effectApplied = true
            val dripPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
            val dripColor = when {
                instLower.contains("cyan") || instLower.contains("blue") -> AndroidColor.rgb(0, 220, 255)
                instLower.contains("pink") || instLower.contains("magenta") -> AndroidColor.rgb(255, 80, 180)
                instLower.contains("yellow") -> AndroidColor.rgb(255, 220, 0)
                instLower.contains("lime") || instLower.contains("green") -> AndroidColor.rgb(140, 255, 80)
                else -> AndroidColor.rgb(0, 220, 255)
            }
            dripPaint.color = dripColor

            val dripCount = 14
            for (i in 0 until dripCount) {
                val dx = width * (0.08f + (i.toFloat() / dripCount) * 0.84f) + (rng.nextFloat() * 20f - 10f)
                val startY = height * (0.45f + rng.nextFloat() * 0.20f)
                val len = 60f + rng.nextFloat() * 160f
                val dripPath = Path().apply {
                    moveTo(dx - 6f, startY)
                    lineTo(dx - 4f, startY + len - 14f)
                    arcTo(RectF(dx - 10f, startY + len - 20f, dx + 10f, startY + len), 180f, -180f, false)
                    lineTo(dx + 4f, startY + len - 14f)
                    lineTo(dx + 6f, startY)
                    close()
                }
                canvas.drawPath(dripPath, dripPaint)
                // White glossy shine dot
                val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.argb(200, 255, 255, 255) }
                canvas.drawCircle(dx - 2f, startY + len - 10f, 3f, dotPaint)
            }
        }

        // Effect B: Aerosol Splatters and Mist Cloud
        if (instLower.contains("splat") || instLower.contains("spray") || instLower.contains("mist") || instLower.contains("dust")) {
            effectApplied = true
            val mistPaint = Paint(Paint.ANTI_ALIAS_FLAG)
            val colors = intArrayOf(
                AndroidColor.argb(70, 255, 80, 180),
                AndroidColor.argb(75, 0, 220, 255),
                AndroidColor.argb(60, 255, 220, 0)
            )
            for (i in 0 until 140) {
                val cx = width * (0.10f + rng.nextFloat() * 0.80f)
                val cy = height * (0.25f + rng.nextFloat() * 0.55f)
                mistPaint.color = colors[rng.nextInt(colors.size)]
                canvas.drawCircle(cx, cy, 2f + rng.nextFloat() * 16f, mistPaint)
            }
            // Burst splatters
            val blastPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = AndroidColor.rgb(255, 80, 180)
            }
            for (b in 0 until 6) {
                val bx = width * (0.20f + rng.nextFloat() * 0.60f)
                val by = height * (0.30f + rng.nextFloat() * 0.40f)
                canvas.drawCircle(bx, by, 10f + rng.nextFloat() * 12f, blastPaint)
                for (s in 0 until 8) {
                    val angle = rng.nextFloat() * 2f * Math.PI.toFloat()
                    val dist = 16f + rng.nextFloat() * 45f
                    canvas.drawCircle(bx + cos(angle) * dist, by + sin(angle) * dist, 3f + rng.nextFloat() * 4f, blastPaint)
                }
            }
        }

        // Effect C: Neon Glow Halo
        if (instLower.contains("glow") || instLower.contains("neon") || instLower.contains("halo") || instLower.contains("light")) {
            effectApplied = true
            val glowColor = when {
                instLower.contains("cyan") -> AndroidColor.rgb(0, 220, 255)
                instLower.contains("pink") -> AndroidColor.rgb(255, 80, 180)
                instLower.contains("yellow") -> AndroidColor.rgb(255, 220, 0)
                instLower.contains("lime") || instLower.contains("green") -> AndroidColor.rgb(140, 255, 80)
                else -> AndroidColor.rgb(0, 220, 255)
            }
            val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
            }
            // Multi-pass neon tube blur simulation
            val alphaSteps = intArrayOf(40, 70, 120, 220)
            val widthSteps = floatArrayOf(48f, 28f, 14f, 6f)
            val rect = RectF(width * 0.10f, height * 0.20f, width * 0.90f, height * 0.80f)
            for (step in alphaSteps.indices) {
                glowPaint.color = AndroidColor.argb(
                    alphaSteps[step],
                    AndroidColor.red(glowColor),
                    AndroidColor.green(glowColor),
                    AndroidColor.blue(glowColor)
                )
                glowPaint.strokeWidth = widthSteps[step]
                canvas.drawRoundRect(rect, 50f, 50f, glowPaint)
            }
        }

        // Effect D: 3-Point Street King Crown
        if (instLower.contains("crown") || instLower.contains("king") || instLower.contains("gold")) {
            effectApplied = true
            drawStreetKingCrown(canvas, width * 0.50f, height * 0.24f, 160f, 100f)
        }

        // Effect E: Handstyle Street Tag / Signature
        if (instLower.contains("tag") || instLower.contains("signature") || instLower.contains("text") || instLower.contains("handstyle")) {
            effectApplied = true
            val quoteRegex = Regex("\"([^\"]+)\"")
            val customText = quoteRegex.find(instruction)?.groupValues?.get(1)?.trim()?.uppercase() ?: "KINGS"
            val tagPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = AndroidColor.rgb(255, 220, 0)
                textSize = 42f
                typeface = Typeface.DEFAULT_BOLD
                isFakeBoldText = true
            }
            val tx = width * 0.08f
            val ty = height * 0.88f
            canvas.drawText("\"$customText\"", tx, ty, tagPaint)
            // Underline arrow
            val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = AndroidColor.rgb(255, 80, 180)
                strokeWidth = 5f
                style = Paint.Style.STROKE
            }
            val tagLen = tagPaint.measureText("\"$customText\"")
            canvas.drawLine(tx, ty + 12f, tx + tagLen + 18f, ty + 12f, arrowPaint)
            canvas.drawLine(tx + tagLen + 8f, ty + 4f, tx + tagLen + 18f, ty + 12f, arrowPaint)
            canvas.drawLine(tx + tagLen + 8f, ty + 20f, tx + tagLen + 18f, ty + 12f, arrowPaint)
        }

        // Effect F: Star Highlights & Glints
        if (instLower.contains("star") || instLower.contains("shine") || instLower.contains("sparkle") || instLower.contains("glint")) {
            effectApplied = true
            val starPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = AndroidColor.WHITE
                style = Paint.Style.FILL
            }
            for (s in 0 until 12) {
                val sx = width * (0.15f + rng.nextFloat() * 0.70f)
                val sy = height * (0.20f + rng.nextFloat() * 0.60f)
                drawStarGlint(canvas, sx, sy, 18f + rng.nextFloat() * 16f, starPaint)
            }
        }

        // Default: If no specific trigger word matched, apply vibrant aerosol mist and accent drips
        if (!effectApplied) {
            val mistPaint = Paint(Paint.ANTI_ALIAS_FLAG)
            val colors = intArrayOf(
                AndroidColor.argb(80, 0, 220, 255),
                AndroidColor.argb(80, 255, 80, 180),
                AndroidColor.argb(70, 255, 220, 0)
            )
            for (i in 0 until 80) {
                val cx = width * (0.12f + rng.nextFloat() * 0.76f)
                val cy = height * (0.25f + rng.nextFloat() * 0.50f)
                mistPaint.color = colors[rng.nextInt(colors.size)]
                canvas.drawCircle(cx, cy, 3f + rng.nextFloat() * 12f, mistPaint)
            }
            // Accent drips
            val dripPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = AndroidColor.rgb(0, 220, 255)
                style = Paint.Style.FILL
            }
            for (d in 0 until 8) {
                val dx = width * (0.15f + (d / 8f) * 0.70f)
                val sy = height * 0.65f
                val len = 50f + rng.nextFloat() * 80f
                canvas.drawRoundRect(RectF(dx - 4f, sy, dx + 4f, sy + len), 4f, 4f, dripPaint)
                canvas.drawCircle(dx, sy + len, 7f, dripPaint)
            }
            // Star glints
            val glintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.WHITE }
            for (g in 0 until 5) {
                val gx = width * (0.20f + rng.nextFloat() * 0.60f)
                val gy = height * (0.30f + rng.nextFloat() * 0.35f)
                drawStarGlint(canvas, gx, gy, 16f, glintPaint)
            }
        }

        return edited
    }

    private fun drawStarGlint(canvas: Canvas, cx: Float, cy: Float, radius: Float, paint: Paint) {
        val path = Path().apply {
            moveTo(cx, cy - radius)
            quadTo(cx, cy, cx + radius, cy)
            quadTo(cx, cy, cx, cy + radius)
            quadTo(cx, cy, cx - radius, cy)
            quadTo(cx, cy, cx, cy - radius)
            close()
        }
        canvas.drawPath(path, paint)
        // Center flare
        val flarePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.argb(200, 255, 255, 255)
        }
        canvas.drawCircle(cx, cy, radius * 0.28f, flarePaint)
    }

    private fun drawStreetKingCrown(canvas: Canvas, cx: Float, cy: Float, width: Float, height: Float) {
        val halfW = width / 2f
        val crownPath = Path().apply {
            moveTo(cx - halfW, cy + height / 2f) // Bottom left
            lineTo(cx - halfW, cy - height * 0.2f) // Left point
            lineTo(cx - halfW * 0.4f, cy + height * 0.1f) // Valley 1
            lineTo(cx, cy - height / 2f) // Center tallest point
            lineTo(cx + halfW * 0.4f, cy + height * 0.1f) // Valley 2
            lineTo(cx + halfW, cy - height * 0.2f) // Right point
            lineTo(cx + halfW, cy + height / 2f) // Bottom right
            close()
        }

        // Gold metallic gradient fill
        val goldGradient = LinearGradient(
            cx, cy - height / 2f,
            cx, cy + height / 2f,
            intArrayOf(AndroidColor.rgb(255, 235, 120), AndroidColor.rgb(255, 190, 0), AndroidColor.rgb(180, 120, 0)),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = goldGradient
            style = Paint.Style.FILL
        }
        canvas.drawPath(crownPath, fillPaint)

        // Bold black outline
        val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.rgb(20, 20, 20)
            strokeWidth = 6f
            style = Paint.Style.STROKE
        }
        canvas.drawPath(crownPath, outlinePaint)

        // Crown jewels
        val jewelColors = intArrayOf(
            AndroidColor.rgb(255, 45, 85),  // Ruby
            AndroidColor.rgb(0, 220, 255),  // Diamond
            AndroidColor.rgb(140, 255, 80)  // Emerald
        )
        val jewelRadius = height * 0.10f
        val jewelY = cy + height * 0.28f
        val jewelOffsets = floatArrayOf(cx - halfW * 0.55f, cx, cx + halfW * 0.55f)
        for (j in jewelOffsets.indices) {
            val jp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = jewelColors[j] }
            canvas.drawCircle(jewelOffsets[j], jewelY, jewelRadius, jp)
            val jo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = AndroidColor.rgb(20, 20, 20)
                strokeWidth = 3f
                style = Paint.Style.STROKE
            }
            canvas.drawCircle(jewelOffsets[j], jewelY, jewelRadius, jo)
        }

        // 4-point star glint on center point
        val starPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.WHITE }
        drawStarGlint(canvas, cx, cy - height / 2f, 14f, starPaint)
    }

    private fun drawBoomboxStencil(canvas: Canvas, cx: Float, cy: Float, width: Float, height: Float) {
        val rect = RectF(cx - width / 2f, cy - height / 2f, cx + width / 2f, cy + height / 2f)
        val stencilPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.argb(160, 20, 20, 20)
            style = Paint.Style.FILL
        }
        // Main boombox body
        canvas.drawRoundRect(rect, 10f, 10f, stencilPaint)
        // Handle
        val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.argb(160, 20, 20, 20)
            strokeWidth = 8f
            style = Paint.Style.STROKE
        }
        canvas.drawRoundRect(RectF(cx - width * 0.30f, cy - height * 0.80f, cx + width * 0.30f, cy - height * 0.40f), 6f, 6f, handlePaint)

        // Speakers
        val speakerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.argb(200, 255, 80, 180)
            style = Paint.Style.FILL
        }
        val spkRadius = height * 0.28f
        canvas.drawCircle(cx - width * 0.28f, cy, spkRadius, speakerPaint)
        canvas.drawCircle(cx + width * 0.28f, cy, spkRadius, speakerPaint)
        // Center cassette deck
        val deckPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.argb(180, 0, 220, 255)
            style = Paint.Style.FILL
        }
        canvas.drawRect(RectF(cx - width * 0.12f, cy - height * 0.20f, cx + width * 0.12f, cy + height * 0.25f), deckPaint)
    }

    private fun drawPalmSilhouette(canvas: Canvas, baseX: Float, baseY: Float, height: Float) {
        val trunkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.argb(190, 20, 15, 25)
            strokeWidth = 6f
            style = Paint.Style.STROKE
        }
        val trunkPath = Path().apply {
            moveTo(baseX, baseY)
            quadTo(baseX + 10f, baseY - height * 0.5f, baseX + 18f, baseY - height)
        }
        canvas.drawPath(trunkPath, trunkPaint)

        // Palm fronds
        val frondPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.argb(190, 20, 15, 25)
            strokeWidth = 4f
            style = Paint.Style.STROKE
        }
        val topX = baseX + 18f
        val topY = baseY - height
        val angles = floatArrayOf(-140f, -100f, -60f, -20f, 20f, 60f)
        for (a in angles) {
            val rad = Math.toRadians(a.toDouble())
            val fx = topX + (cos(rad) * height * 0.40).toFloat()
            val fy = topY + (sin(rad) * height * 0.40).toFloat() + 10f
            canvas.drawLine(topX, topY, fx, fy, frondPaint)
        }
    }
}
