package com.example.ai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.util.Base64
import android.util.Log
import com.example.BuildConfig
import com.example.data.RenderApiException
import com.example.data.RenderBackendClient
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.AspectRatio
import com.google.firebase.ai.type.FinishReason
import com.google.firebase.ai.type.FirebaseAIException
import com.google.firebase.ai.type.GenerateContentResponse
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.ImagePart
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
import java.util.concurrent.TimeUnit

object GeminiCharacterStickerService {
    private const val TAG = "GeminiCharacterStickerService"

    // Valid Google AI multimodal image generation model identifiers
    const val MODEL_NAME = "gemini-3.1-flash-image"
    const val MODEL_PREVIEW = "gemini-3.1-flash-image-preview"
    const val MODEL_LITE = "gemini-3.1-flash-lite-image"
    const val MODEL_FALLBACK = "gemini-2.5-flash-image"
    const val MODEL_CANDIDATE = "gemini-2.0-flash-preview-image-generation"

    val VALID_MODELS = listOf(MODEL_NAME, MODEL_PREVIEW, MODEL_LITE, MODEL_FALLBACK, MODEL_CANDIDATE)
    private val FALLBACK_MODEL_CHAIN = listOf(MODEL_NAME, MODEL_PREVIEW, MODEL_LITE, MODEL_FALLBACK)

    private const val REST_BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models"
    private const val PER_MODEL_ATTEMPT_TIMEOUT_MS = 30_000L
    private const val RENDER_BACKEND_TIMEOUT_MS = 120_000L

    private const val STICKER_SYSTEM_INSTRUCTION =
        "You are an expert 2D cartoon graffiti character illustrator creating die-cut vinyl stickers. " +
            "Always output a single bold cel-shaded character with a continuous closed thick black ink outer outline, " +
            "generous empty margin on all four sides, isolated on a completely flat uniform pure #00FF00 chroma-green background " +
            "with zero wall texture, zero scenery, zero floor shadow, zero drop shadow, and zero text."

    private const val GRAFFITI_KING_4K_SYSTEM_INSTRUCTION =
        "You are Gemini Graffiti King AI, an elite custom graffiti and street-art illustrator. " +
            "Generate razor-sharp, ultra-high-resolution 4K custom graffiti artwork that faithfully follows the user's exact prompt, " +
            "including their custom background, custom environment or surface, custom color palette, custom artistic style, and custom composition. " +
            "NEVER force a default brick wall or fixed wildstyle burner style unless the user explicitly asks for one. " +
            "Render crisp clean outlines, rich depth, authentic highlights, and spell any requested word or tag cleanly, prominently, and legibly."

    // Flag indicating whether the last generation returned a real AI bitmap
    @Volatile
    var lastGenerationWasRealAi: Boolean = false

    // Tracks which model succeeded on the most recent real AI generation
    @Volatile
    var lastSuccessfulModel: String? = null

    // Tracks which upscaler sharpened the most recent generation (e.g., "magnific")
    @Volatile
    var lastGenerationUpscaledBy: String? = null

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

    private fun createFirebaseImageModel(
        modelName: String,
        aspectRatio: AspectRatio?
    ): GenerativeModel {
        val config = generationConfig {
            responseModalities = listOf(ResponseModality.TEXT, ResponseModality.IMAGE)
            if (aspectRatio != null) {
                imageConfig = imageConfig {
                    this.aspectRatio = aspectRatio
                }
            }
        }
        return Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = modelName,
            generationConfig = config,
            systemInstruction = content { text(STICKER_SYSTEM_INSTRUCTION) }
        )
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
            aspectRatio = AspectRatio.SQUARE_1x1,
            restCall = { modelName ->
                executeRestImageRequest(
                    promptText = stickerPrompt,
                    apiKey = explicitKey!!,
                    modelName = modelName
                )
            },
            firebaseCall = { model ->
                model.generateContent(stickerPrompt)
            }
        )

        val rawBitmap = rawResult.getOrElse { firstErr ->
            val errCode = (firstErr as? AiServiceException)?.errorCode ?: "UNKNOWN"
            if (explicitKey.isNullOrBlank() && !GeminiAiSupport.isSafetyBlockErrorCode(errCode)) {
                val serverResult = executeImageViaRenderBackend(
                    functionName = "aiSticker",
                    promptText = stickerPrompt,
                    systemInstruction = STICKER_SYSTEM_INSTRUCTION,
                    aspectRatio = "1:1",
                    imageSize = null
                )
                if (serverResult != null) {
                    val serverBmp = serverResult.getOrElse { serverErr ->
                        return@withContext Result.failure(serverErr)
                    }
                    val knocked = try {
                        knockoutSolidBackgroundToTransparent(serverBmp)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        Log.w(TAG, "Background knockout failed, returning raw AI sticker: ${t.message}")
                        serverBmp
                    }
                    lastGenerationWasRealAi = true
                    return@withContext Result.success(knocked)
                }
            }
            return@withContext Result.failure(firstErr)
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

    /**
     * Generates a 4K Gemini Graffiti King AI street-art piece (`gemini-3.1-flash-image`, `imageSize = "4K"`).
     * Uses BYOK REST when [customApiKey] is provided; otherwise tries Firebase AI Logic and falls back
     * seamlessly to the authenticated Render server (`/api/ai/graffiti-art`) when Firebase AI Logic
     * requires App Check enforcement (HTTP 403).
     */
    suspend fun generateGraffitiArt4k(
        prompt: String,
        tagText: String = "",
        aspectRatio: String = "16:9",
        imageSize: String = "4K",
        targetResolution: String = "4k_sharp",
        upscaleWithMagnific: Boolean = true,
        customApiKey: String? = null
    ): Result<Bitmap> = withContext(Dispatchers.IO) {
        lastGenerationWasRealAi = false
        lastSuccessfulModel = null
        lastGenerationUpscaledBy = null
        val cleaned = prompt.trim(' ', '"', '\'', '\t', '\n', '\r')
        val cleanedTag = tagText.trim(' ', '"', '\'', '\t', '\n', '\r').take(24)
        if (cleaned.isBlank() && cleanedTag.isBlank()) {
            return@withContext Result.failure(AiServiceException("BLANK_INPUT", AI_UNAVAILABLE_MESSAGE))
        }
        val tagClause = if (cleanedTag.isNotBlank()) {
            "Spell the graffiti text exactly as \"$cleanedTag\" cleanly, prominently, and legibly. "
        } else {
            ""
        }
        val customDescription = cleaned.ifBlank {
            "Custom high-detail graffiti artwork with crisp outlines and rich color depth"
        }
        val enrichedPrompt = "${tagClause}${customDescription}. " +
            "Ultra-sharp 4K output honoring the exact custom background, colors, style, and composition requested."
        val explicitKey = customApiKey?.trim()
        if (!explicitKey.isNullOrBlank() && explicitKey.length < 20) {
            return@withContext Result.failure(AiServiceException("INVALID_BYOK_KEY", AI_UNAVAILABLE_MESSAGE))
        }
        if (!explicitKey.isNullOrBlank()) {
            for (modelName in FALLBACK_MODEL_CHAIN) {
                val attempt = executeRestImageRequest(
                    promptText = enrichedPrompt,
                    apiKey = explicitKey,
                    modelName = modelName,
                    systemInstruction = GRAFFITI_KING_4K_SYSTEM_INSTRUCTION,
                    aspectRatio = aspectRatio,
                    imageSize = imageSize
                )
                if (attempt.isSuccess) {
                    lastSuccessfulModel = modelName
                    lastGenerationWasRealAi = true
                    return@withContext attempt
                }
            }
            return@withContext Result.failure(AiServiceException("AI_UNAVAILABLE", AI_UNAVAILABLE_MESSAGE))
        }
        val serverResult = executeImageViaRenderBackend(
            functionName = "aiGraffitiArt",
            promptText = enrichedPrompt,
            systemInstruction = GRAFFITI_KING_4K_SYSTEM_INSTRUCTION,
            aspectRatio = aspectRatio,
            imageSize = imageSize,
            extraParams = mapOf(
                "upscaleWithMagnific" to upscaleWithMagnific,
                "targetResolution" to targetResolution
            )
        )
        if (serverResult != null) {
            if (serverResult.isSuccess) {
                lastGenerationWasRealAi = true
            }
            return@withContext serverResult
        }
        Result.failure(AiServiceException("AI_UNAVAILABLE", AI_UNAVAILABLE_MESSAGE))
    }

    private suspend fun executeImageViaRenderBackend(
        functionName: String,
        promptText: String,
        systemInstruction: String,
        aspectRatio: String,
        imageSize: String?,
        extraParams: Map<String, Any> = emptyMap()
    ): Result<Bitmap>? {
        if (!RenderBackendClient.isConfigured()) return null
        val payload = linkedMapOf<String, Any>(
            "prompt" to promptText,
            "systemInstruction" to systemInstruction,
            "model" to MODEL_NAME,
            "aspectRatio" to aspectRatio
        )
        if (!imageSize.isNullOrBlank()) {
            payload["imageSize"] = imageSize
        }
        payload.putAll(extraParams)
        return try {
            withTimeout(RENDER_BACKEND_TIMEOUT_MS) {
                val res = RenderBackendClient.call(functionName, payload)
                val err = res.exceptionOrNull()
                if (err != null) {
                    if (err is RenderApiException) {
                        Log.e(
                            TAG,
                            "Render AI image failure [fn=$functionName, status=${err.statusCode}, code=${err.errorCode}]: ${err.message}",
                            err
                        )
                        return@withTimeout Result.failure(
                            AiServiceException(
                                err.errorCode,
                                GeminiAiSupport.userFacingMessageForErrorCode(err.errorCode),
                                err
                            )
                        )
                    }
                    Log.w(TAG, "Render AI image fallback unavailable [fn=$functionName]: ${err.message}")
                    return@withTimeout null
                }
                val data = res.getOrNull() ?: return@withTimeout null
                val b64 = (data["imageBase64"] as? String)?.trim().orEmpty()
                if (b64.isBlank()) {
                    Log.e(TAG, "AI failure [fn=$functionName, code=NO_IMAGE_PART]: empty imageBase64 from Render backend")
                    return@withTimeout Result.failure(AiServiceException("NO_IMAGE_PART", AI_UNAVAILABLE_MESSAGE))
                }
                val decoded = runCatching {
                    val bytes = Base64.decode(b64, Base64.DEFAULT)
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                }.getOrNull()
                if (decoded == null) {
                    Log.e(TAG, "AI failure [fn=$functionName, code=NO_IMAGE_PART]: undecodable imageBase64 from Render backend")
                    return@withTimeout Result.failure(AiServiceException("NO_IMAGE_PART", AI_UNAVAILABLE_MESSAGE))
                }
                lastSuccessfulModel = (data["model"] as? String)?.takeIf { it.isNotBlank() } ?: MODEL_NAME
                lastGenerationUpscaledBy = (data["upscaledBy"] as? String)?.takeIf { it.isNotBlank() }
                Result.success(decoded)
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "AI failure [fn=$functionName, code=TIMEOUT]: Render backend request timed out", e)
            Result.failure(AiServiceException("TIMEOUT", AI_UNAVAILABLE_MESSAGE, e))
        } catch (e: CancellationException) {
            throw e
        }
    }

    private suspend fun executeWithModelFallback(
        explicitKey: String?,
        aspectRatio: AspectRatio?,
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
                                aspectRatio = aspectRatio
                            )
                            firebaseCall(model)
                        }
                    }
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI failure [model=$modelName, code=TIMEOUT]: per-model attempt timed out", e)
                Result.failure(AiServiceException("TIMEOUT", AI_UNAVAILABLE_MESSAGE, e))
            }

            // If a model rejects imageConfig (aspectRatio) with HTTP_400 on Firebase AI Logic,
            // retry the same model with safe default imageConfig (responseModalities only) before falling back.
            val initialErrorCode = (attempt.exceptionOrNull() as? AiServiceException)?.errorCode ?: "UNKNOWN"
            if (attempt.isFailure &&
                explicitKey.isNullOrBlank() &&
                initialErrorCode == "HTTP_400" &&
                aspectRatio != null
            ) {
                Log.w(TAG, "Model $modelName returned HTTP_400 with imageConfig; retrying with safe default config")
                attempt = try {
                    withTimeout(PER_MODEL_ATTEMPT_TIMEOUT_MS) {
                        executeFirebaseImageRequest(modelName) {
                            val safeModel = createFirebaseImageModel(
                                modelName = modelName,
                                aspectRatio = null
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
            if (!GeminiAiSupport.isRetryableModelError(errorCode) || index == FALLBACK_MODEL_CHAIN.lastIndex) {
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
            val errorCode = GeminiAiSupport.classifyFirebaseErrorCode(e)
            Log.e(TAG, "AI failure [model=$modelName, code=$errorCode]: ${e.message}", e)
            Result.failure(AiServiceException(errorCode, AI_UNAVAILABLE_MESSAGE, e))
        } catch (t: Throwable) {
            val errorCode = GeminiAiSupport.classifyFirebaseErrorCode(t)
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

    private fun executeRestImageRequest(
        promptText: String,
        apiKey: String,
        modelName: String = MODEL_NAME,
        systemInstruction: String = STICKER_SYSTEM_INSTRUCTION,
        aspectRatio: String = "1:1",
        imageSize: String? = null
    ): Result<Bitmap> {
        return try {
            val requestJson = JSONObject().apply {
                put("systemInstruction", JSONObject().apply {
                    put("parts", JSONArray().apply {
                        put(JSONObject().apply {
                            put("text", systemInstruction)
                        })
                    })
                })
                val parts = JSONArray().apply {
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
                    put("imageConfig", JSONObject().apply {
                        put("aspectRatio", aspectRatio)
                        if (!imageSize.isNullOrBlank()) {
                            put("imageSize", imageSize)
                        }
                    })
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
            return out
        }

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

        if (isChromaGreenBg) {
            for (idx in pixels.indices) {
                if (!visited[idx] && AndroidColor.alpha(pixels[idx]) > 0 && isChromaGreenPixel(pixels[idx])) {
                    visited[idx] = true
                    pixels[idx] = AndroidColor.TRANSPARENT
                }
            }
        }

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
                    val r = AndroidColor.red(c)
                    var g = AndroidColor.green(c)
                    val b = AndroidColor.blue(c)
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
                        g = maxOf(r, b) + 12
                        pixels[idx] = AndroidColor.argb(a, r, g.coerceAtMost(255), b)
                    }
                }
            }
        }

        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return out
    }
}
