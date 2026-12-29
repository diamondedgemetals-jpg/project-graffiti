package com.example.ai

import android.util.Log
import com.example.BuildConfig
import com.example.data.RenderApiException
import com.example.data.RenderBackendClient
import com.example.model.GraffitiConfig
import com.example.model.GraffitiFontStyle
import com.example.model.GraffitiPalettes
import com.example.model.MascotCharacter
import com.example.model.MascotPosition
import com.example.model.WallType
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.FirebaseAIException
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.ResponseStoppedException
import com.google.firebase.ai.type.generationConfig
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

data class GeminiGraffitiDesign(
    val tagText: String,
    val styleTitle: String,
    val description: String,
    val artistAdvice: String,
    val fontStyle: GraffitiFontStyle,
    val fillColorIndex: Int,
    val isGradient: Boolean,
    val gradientColorIndex: Int,
    val outlineColorIndex: Int,
    val wallType: WallType,
    val mascot: MascotCharacter,
    val mascotPosition: MascotPosition = MascotPosition.RIGHT,
    val outlineThickness: Float = 16f,
    val shadowDepth: Float = 18f,
    val highlights: Boolean = true,
    val drips: Boolean = true,
    val splats: Boolean = true,
    val lean: Boolean = true,
    val splatDensity: Int = 18
) {
    fun toGraffitiConfig(baseConfig: GraffitiConfig = GraffitiConfig()): GraffitiConfig {
        val wallIdx = GraffitiPalettes.WALLS.indexOfFirst { it.type == wallType }.coerceAtLeast(0)
        return baseConfig.copy(
            text = tagText.uppercase(),
            fontStyle = fontStyle,
            fillColorIndex = fillColorIndex.coerceIn(0, GraffitiPalettes.FILLS.lastIndex),
            isGradient = isGradient,
            gradientColorIndex = gradientColorIndex.coerceIn(0, GraffitiPalettes.FILLS.lastIndex),
            outlineColorIndex = outlineColorIndex.coerceIn(0, GraffitiPalettes.OUTLINES.lastIndex),
            wallIndex = wallIdx,
            mascot = mascot,
            mascotPosition = mascotPosition,
            outlineThickness = outlineThickness.coerceIn(6f, 30f),
            shadowDepth = shadowDepth.coerceIn(6f, 36f),
            highlights = highlights,
            drips = drips,
            splats = splats,
            lean = lean,
            splatDensity = splatDensity.coerceIn(0, 60)
        )
    }
}

object GeminiGraffitiService {
    private const val TAG = "GeminiGraffitiService"
    const val MODEL = "gemini-3.5-flash-lite"
    const val MODEL_FALLBACK = "gemini-3.5-flash"
    const val MODEL_LITE_FALLBACK = "gemini-3.1-flash-lite"
    private val MODEL_CHAIN = listOf(MODEL, MODEL_FALLBACK, MODEL_LITE_FALLBACK)
    private const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models"
    private const val RENDER_BACKEND_TIMEOUT_MS = 70_000L

    private const val GRAFFITI_SYSTEM_INSTRUCTION =
        "You are an expert NYC and European wildstyle graffiti writer, lettering architect, and mural colorist. " +
            "Design high-contrast, authentic street-art compositions using bold complementary fill/gradient/outline color pairings " +
            "and matching wall textures. Always respond strictly with valid JSON matching the requested schema and no extra commentary."

    @Volatile
    var lastCallWasRealAi: Boolean = false

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    private fun isFirebaseAvailable(): Boolean {
        return try {
            com.google.firebase.FirebaseApp.getInstance() != null
        } catch (_: Throwable) {
            false
        }
    }

    // Initialize the Gemini Developer API backend service via Firebase AI Logic SDK
    private val firebaseDesignModel: GenerativeModel by lazy {
        createFirebaseModel(MODEL, 0.7f)
    }

    private val firebaseTagModel: GenerativeModel by lazy {
        createFirebaseModel(MODEL, 0.8f)
    }

    private fun createFirebaseModel(modelName: String, temp: Float): GenerativeModel {
        return Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                temperature = temp
                responseMimeType = "application/json"
            },
            systemInstruction = com.google.firebase.ai.type.content {
                text(GRAFFITI_SYSTEM_INSTRUCTION)
            }
        )
    }

    fun isApiKeyConfigured(): Boolean {
        return try {
            val key = BuildConfig.GEMINI_API_KEY
            !key.isNullOrBlank() && key != "MY_GEMINI_API_KEY"
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Generates custom wildstyle graffiti attributes using Firebase AI Logic SDK (gemini-3.5-flash-lite),
     * or Gemini REST API when an explicit BYOK [customApiKey] is supplied.
     * Never silently falls back to heuristic designs on failure.
     */
    suspend fun generateCustomGraffiti(
        userPrompt: String,
        currentConfig: GraffitiConfig,
        customApiKey: String? = null
    ): Result<GeminiGraffitiDesign> = withContext(Dispatchers.IO) {
        lastCallWasRealAi = false
        val cleanedPrompt = userPrompt.trim(' ', '"', '\'', '\t', '\n', '\r')
        if (cleanedPrompt.isBlank()) {
            Log.e(TAG, "AI failure [code=BLANK_INPUT]: userPrompt is blank")
            return@withContext Result.failure(AiServiceException("BLANK_INPUT", AI_UNAVAILABLE_MESSAGE))
        }

        val explicitKey = customApiKey?.trim()
        if (!explicitKey.isNullOrBlank() && explicitKey.length < 20) {
            Log.e(TAG, "AI failure [code=INVALID_BYOK_KEY]: customApiKey length < 20")
            return@withContext Result.failure(AiServiceException("INVALID_BYOK_KEY", AI_UNAVAILABLE_MESSAGE))
        }

        val fillPaletteGuide = GraffitiPalettes.FILLS.mapIndexed { idx, opt -> "$idx=${opt.name}" }.joinToString(", ")
        val outlinePaletteGuide = GraffitiPalettes.OUTLINES.mapIndexed { idx, opt -> "$idx=${opt.name}" }.joinToString(", ")
        val currentWall = GraffitiPalettes.WALLS.getOrNull(currentConfig.wallIndex)?.type?.name ?: "DARK_SLATE"

        val systemPrompt = """
            Design custom street graffiti graphics tailored to the user's request.
            Current studio context (keep tagText if the user didn't ask to change it): tag="${currentConfig.text}", font=${currentConfig.fontStyle.name}, wall=$currentWall.

            Available fill/gradient color indices:
            $fillPaletteGuide

            Available outline color indices:
            $outlinePaletteGuide

            Color pairing rules: pick high-contrast fill vs outline (e.g., bright fill with Black/Deep Purple/White keyline). Prefer rich gradients.
            Font guide: DON_GRAFFITI (sharp aggressive wildstyle), SISTER_SPRAY (puffy bubble throwie), MOST_WASTED (thick throw-up with drips), URBAN_JUNGLE (slanted marker/Chicano handstyle).

            Return ONLY valid JSON matching this schema:
            {
              "tagText": "1-8 uppercase characters max without spaces, e.g. BURNER, VIBE, PSYCHO, TOXIC",
              "styleTitle": "Creative graffiti name e.g. Toxic Subway Wholecar",
              "description": "Short 1-2 sentence description of the artwork style and aesthetic vibe",
              "artistAdvice": "One pro graffiti aerosol spray tip (cap choice, distance, cutback, or 3D block technique)",
              "fontStyle": "One of: DON_GRAFFITI, SISTER_SPRAY, MOST_WASTED, URBAN_JUNGLE",
              "fillColorIndex": integer 0 to ${GraffitiPalettes.FILLS.lastIndex},
              "isGradient": boolean,
              "gradientColorIndex": integer 0 to ${GraffitiPalettes.FILLS.lastIndex},
              "outlineColorIndex": integer 0 to ${GraffitiPalettes.OUTLINES.lastIndex},
              "wallType": "One of: DARK_SLATE, SUBWAY_PURPLE, RED_BRICK, CLEAN_WHITE, DARK_ALLEY, CYBER_NIGHT, PHOTOREAL_ALLEY, SUBWAY_CAR, ROLLUP_SHUTTER, FREIGHT_TUNNEL, AGED_BRICK, ROOFTOP_SKYLINE, HIGHWAY_OVERPASS, FREIGHT_YARD, BBOY_NYC_STREET, LA_ALLEY_PALMS, BROOKLYN_ROOFTOP, SUBWAY_STATION_MTA, VENICE_BEACH_WALL, COMPTON_STREET, CYBERPUNK_WAREHOUSE, BIOMECH_FLORA, ANAMORPHIC_PORTAL, LIQUID_CHROME_LAVA, GLITCH_VHS_WALL, STAINED_GLASS_WALL",
              "mascot": "One of: SPRAY_CAN, ALLEY_RAT, MECH_BOT, ASTRO_CADET, STREET_BULLDOG, NONE",
              "mascotPosition": "One of: RIGHT, LEFT, TOP",
              "outlineThickness": number between 12 and 22,
              "shadowDepth": number between 14 and 26,
              "highlights": boolean,
              "drips": boolean,
              "splats": boolean,
              "lean": boolean,
              "splatDensity": integer between 6 and 32
            }
        """.trimIndent()
        val fullPrompt = "$systemPrompt\n\nUser request: $userPrompt"

        if (!explicitKey.isNullOrBlank()) {
            return@withContext executeDesignViaRest(fullPrompt, explicitKey)
        }

        if (!isFirebaseAvailable()) {
            val serverFallback = executeDesignViaRenderBackend(fullPrompt)
            if (serverFallback != null) return@withContext serverFallback
            Log.e(TAG, "AI failure [code=FIREBASE_UNAVAILABLE]: FirebaseApp is not initialized")
            return@withContext Result.failure(AiServiceException("FIREBASE_UNAVAILABLE", AI_UNAVAILABLE_MESSAGE))
        }

        var lastFailure: Result<GeminiGraffitiDesign>? = null
        for ((idx, modelName) in MODEL_CHAIN.withIndex()) {
            val attempt = try {
                val model = if (modelName == MODEL) firebaseDesignModel else createFirebaseModel(modelName, 0.7f)
                val response = model.generateContent(fullPrompt)
                val text = response.text
                val parsed = if (!text.isNullOrBlank()) parseDesignObjectJson(text) else null
                if (parsed != null) {
                    lastCallWasRealAi = true
                    Result.success(parsed)
                } else {
                    Log.e(TAG, "AI failure [model=$modelName, code=INVALID_JSON_RESPONSE]: blank or unparseable Firebase AI design JSON")
                    Result.failure(AiServiceException("INVALID_JSON_RESPONSE", AI_UNAVAILABLE_MESSAGE))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ResponseStoppedException) {
                val finishReason = e.response.candidates.firstOrNull()?.finishReason
                val errorCode = finishReason?.name ?: "RESPONSE_STOPPED"
                Log.e(TAG, "AI failure [model=$modelName, code=$errorCode]: Firebase AI design response stopped", e)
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
            if (attempt.isSuccess) return@withContext attempt
            lastFailure = attempt
            val errorCode = (attempt.exceptionOrNull() as? AiServiceException)?.errorCode ?: "UNKNOWN"
            if (!GeminiAiSupport.isRetryableModelError(errorCode) || idx == MODEL_CHAIN.lastIndex) {
                if (!GeminiAiSupport.isSafetyBlockErrorCode(errorCode)) {
                    val serverFallback = executeDesignViaRenderBackend(fullPrompt)
                    if (serverFallback != null) return@withContext serverFallback
                }
                return@withContext attempt
            }
        }
        val serverFallback = executeDesignViaRenderBackend(fullPrompt)
        if (serverFallback != null) return@withContext serverFallback
        return@withContext lastFailure ?: Result.failure(AiServiceException("AI_UNAVAILABLE", AI_UNAVAILABLE_MESSAGE))
    }

    /**
     * Generates a curated list of creative graffiti tags and crew aliases via gemini-3.5-flash-lite.
     * Never silently falls back to static tag lists on failure.
     */
    suspend fun suggestGraffitiTags(
        theme: String,
        customApiKey: String? = null
    ): Result<List<String>> = withContext(Dispatchers.IO) {
        lastCallWasRealAi = false
        val cleanedTheme = theme.trim(' ', '"', '\'', '\t', '\n', '\r')
        if (cleanedTheme.isBlank()) {
            Log.e(TAG, "AI failure [code=BLANK_INPUT]: theme is blank")
            return@withContext Result.failure(AiServiceException("BLANK_INPUT", AI_UNAVAILABLE_MESSAGE))
        }

        val explicitKey = customApiKey?.trim()
        if (!explicitKey.isNullOrBlank() && explicitKey.length < 20) {
            Log.e(TAG, "AI failure [code=INVALID_BYOK_KEY]: customApiKey length < 20")
            return@withContext Result.failure(AiServiceException("INVALID_BYOK_KEY", AI_UNAVAILABLE_MESSAGE))
        }

        val prompt = "Generate 6 legendary, punchy graffiti artist tag names (3-6 letters each, uppercase, no numbers) matching the theme: $theme. Return as JSON array of strings: [\"TAG1\", \"TAG2\", ...]"

        if (!explicitKey.isNullOrBlank()) {
            return@withContext executeTagsViaRest(prompt, explicitKey)
        }

        if (!isFirebaseAvailable()) {
            val serverFallback = executeTagsViaRenderBackend(prompt)
            if (serverFallback != null) return@withContext serverFallback
            Log.e(TAG, "AI failure [code=FIREBASE_UNAVAILABLE]: FirebaseApp is not initialized")
            return@withContext Result.failure(AiServiceException("FIREBASE_UNAVAILABLE", AI_UNAVAILABLE_MESSAGE))
        }

        var lastFailure: Result<List<String>>? = null
        for ((idx, modelName) in MODEL_CHAIN.withIndex()) {
            val attempt = try {
                val model = if (modelName == MODEL) firebaseTagModel else createFirebaseModel(modelName, 0.8f)
                val response = model.generateContent(prompt)
                val text = response.text
                val parsed = if (!text.isNullOrBlank()) parseTagsArrayJson(text) else null
                if (!parsed.isNullOrEmpty()) {
                    lastCallWasRealAi = true
                    Result.success(parsed)
                } else {
                    Log.e(TAG, "AI failure [model=$modelName, code=INVALID_JSON_RESPONSE]: blank or unparseable Firebase AI tags JSON")
                    Result.failure(AiServiceException("INVALID_JSON_RESPONSE", AI_UNAVAILABLE_MESSAGE))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ResponseStoppedException) {
                val finishReason = e.response.candidates.firstOrNull()?.finishReason
                val errorCode = finishReason?.name ?: "RESPONSE_STOPPED"
                Log.e(TAG, "AI failure [model=$modelName, code=$errorCode]: Firebase AI tags response stopped", e)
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
            if (attempt.isSuccess) return@withContext attempt
            lastFailure = attempt
            val errorCode = (attempt.exceptionOrNull() as? AiServiceException)?.errorCode ?: "UNKNOWN"
            if (!GeminiAiSupport.isRetryableModelError(errorCode) || idx == MODEL_CHAIN.lastIndex) {
                if (!GeminiAiSupport.isSafetyBlockErrorCode(errorCode)) {
                    val serverFallback = executeTagsViaRenderBackend(prompt)
                    if (serverFallback != null) return@withContext serverFallback
                }
                return@withContext attempt
            }
        }
        val serverFallback = executeTagsViaRenderBackend(prompt)
        if (serverFallback != null) return@withContext serverFallback
        return@withContext lastFailure ?: Result.failure(AiServiceException("AI_UNAVAILABLE", AI_UNAVAILABLE_MESSAGE))
    }

    private suspend fun executeDesignViaRenderBackend(fullPrompt: String): Result<GeminiGraffitiDesign>? {
        if (!RenderBackendClient.isConfigured()) return null
        return try {
            withTimeout(RENDER_BACKEND_TIMEOUT_MS) {
                val res = RenderBackendClient.call(
                    functionName = "aiDesign",
                    payload = mapOf(
                        "prompt" to fullPrompt,
                        "systemInstruction" to GRAFFITI_SYSTEM_INSTRUCTION,
                        "model" to MODEL,
                        "temperature" to 0.7
                    )
                )
                val err = res.exceptionOrNull()
                if (err != null) {
                    if (err is RenderApiException) {
                        Log.e(TAG, "Render AI design failure [status=${err.statusCode}, code=${err.errorCode}]: ${err.message}", err)
                        return@withTimeout Result.failure(
                            AiServiceException(
                                err.errorCode,
                                GeminiAiSupport.userFacingMessageForErrorCode(err.errorCode),
                                err
                            )
                        )
                    }
                    Log.w(TAG, "Render AI design fallback unavailable: ${err.message}")
                    return@withTimeout null
                }
                val data = res.getOrNull() ?: return@withTimeout null
                val text = data["text"] as? String
                val parsed = if (!text.isNullOrBlank()) parseDesignObjectJson(text) else null
                if (parsed != null) {
                    lastCallWasRealAi = true
                    Result.success(parsed)
                } else {
                    Log.e(TAG, "AI failure [code=INVALID_JSON_RESPONSE]: blank or unparseable Render AI design JSON")
                    Result.failure(AiServiceException("INVALID_JSON_RESPONSE", AI_UNAVAILABLE_MESSAGE))
                }
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "AI failure [code=TIMEOUT]: Render AI design fallback timed out", e)
            Result.failure(AiServiceException("TIMEOUT", AI_UNAVAILABLE_MESSAGE, e))
        } catch (e: CancellationException) {
            throw e
        }
    }

    private suspend fun executeTagsViaRenderBackend(prompt: String): Result<List<String>>? {
        if (!RenderBackendClient.isConfigured()) return null
        return try {
            withTimeout(RENDER_BACKEND_TIMEOUT_MS) {
                val res = RenderBackendClient.call(
                    functionName = "aiTags",
                    payload = mapOf(
                        "prompt" to prompt,
                        "systemInstruction" to GRAFFITI_SYSTEM_INSTRUCTION,
                        "model" to MODEL,
                        "temperature" to 0.8
                    )
                )
                val err = res.exceptionOrNull()
                if (err != null) {
                    if (err is RenderApiException) {
                        Log.e(TAG, "Render AI tags failure [status=${err.statusCode}, code=${err.errorCode}]: ${err.message}", err)
                        return@withTimeout Result.failure(
                            AiServiceException(
                                err.errorCode,
                                GeminiAiSupport.userFacingMessageForErrorCode(err.errorCode),
                                err
                            )
                        )
                    }
                    Log.w(TAG, "Render AI tags fallback unavailable: ${err.message}")
                    return@withTimeout null
                }
                val data = res.getOrNull() ?: return@withTimeout null
                val text = data["text"] as? String
                val parsed = if (!text.isNullOrBlank()) parseTagsArrayJson(text) else null
                if (!parsed.isNullOrEmpty()) {
                    lastCallWasRealAi = true
                    Result.success(parsed)
                } else {
                    Log.e(TAG, "AI failure [code=INVALID_JSON_RESPONSE]: blank or unparseable Render AI tags JSON")
                    Result.failure(AiServiceException("INVALID_JSON_RESPONSE", AI_UNAVAILABLE_MESSAGE))
                }
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "AI failure [code=TIMEOUT]: Render AI tags fallback timed out", e)
            Result.failure(AiServiceException("TIMEOUT", AI_UNAVAILABLE_MESSAGE, e))
        } catch (e: CancellationException) {
            throw e
        }
    }

    private fun executeDesignViaRest(fullPrompt: String, apiKey: String): Result<GeminiGraffitiDesign> {
        var lastFailure: Result<GeminiGraffitiDesign>? = null
        for ((idx, modelName) in MODEL_CHAIN.withIndex()) {
            val attempt = try {
                val requestJson = JSONObject().apply {
                    put("systemInstruction", JSONObject().apply {
                        put("parts", JSONArray().apply {
                            put(JSONObject().apply {
                                put("text", GRAFFITI_SYSTEM_INSTRUCTION)
                            })
                        })
                    })
                    val contents = JSONArray().apply {
                        put(JSONObject().apply {
                            val parts = JSONArray().apply {
                                put(JSONObject().apply {
                                    put("text", fullPrompt)
                                })
                            }
                            put("parts", parts)
                        })
                    }
                    put("contents", contents)
                    put("generationConfig", JSONObject().apply {
                        put("temperature", 0.7)
                        put("responseMimeType", "application/json")
                    })
                }

                val url = "$BASE_URL/$modelName:generateContent?key=$apiKey"
                val body = requestJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
                val request = Request.Builder().url(url).post(body).build()

                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        val errBody = response.body?.string().orEmpty()
                        val errorCode = "HTTP_${response.code}"
                        Log.e(TAG, "AI failure [code=$errorCode] for $modelName: $errBody")
                        Result.failure(AiServiceException(errorCode, AI_UNAVAILABLE_MESSAGE))
                    } else {
                        val respBody = response.body?.string().orEmpty()
                        parseRestDesignResponse(respBody)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                val errorCode = t::class.simpleName ?: "REST_ERROR"
                Log.e(TAG, "AI failure [code=$errorCode]: ${t.message}", t)
                Result.failure(AiServiceException(errorCode, AI_UNAVAILABLE_MESSAGE, t))
            }
            if (attempt.isSuccess) return attempt
            lastFailure = attempt
            val errorCode = (attempt.exceptionOrNull() as? AiServiceException)?.errorCode ?: "UNKNOWN"
            if (!GeminiAiSupport.isRetryableModelError(errorCode) || idx == MODEL_CHAIN.lastIndex) {
                return attempt
            }
        }
        return lastFailure ?: Result.failure(AiServiceException("AI_UNAVAILABLE", AI_UNAVAILABLE_MESSAGE))
    }

    private fun executeTagsViaRest(prompt: String, apiKey: String): Result<List<String>> {
        var lastFailure: Result<List<String>>? = null
        for ((idx, modelName) in MODEL_CHAIN.withIndex()) {
            val attempt = try {
                val requestJson = JSONObject().apply {
                    put("contents", JSONArray().apply {
                        put(JSONObject().apply {
                            put("parts", JSONArray().apply {
                                put(JSONObject().apply { put("text", prompt) })
                            })
                        })
                    })
                    put("generationConfig", JSONObject().apply {
                        put("temperature", 0.8)
                        put("responseMimeType", "application/json")
                    })
                }

                val url = "$BASE_URL/$modelName:generateContent?key=$apiKey"
                val body = requestJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
                val request = Request.Builder().url(url).post(body).build()

                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        val errBody = response.body?.string().orEmpty()
                        val errorCode = "HTTP_${response.code}"
                        Log.e(TAG, "AI failure [code=$errorCode] for $modelName: $errBody")
                        Result.failure(AiServiceException(errorCode, AI_UNAVAILABLE_MESSAGE))
                    } else {
                        val respText = response.body?.string().orEmpty()
                        parseRestTagsResponse(respText)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                val errorCode = t::class.simpleName ?: "REST_ERROR"
                Log.e(TAG, "AI failure [code=$errorCode]: ${t.message}", t)
                Result.failure(AiServiceException(errorCode, AI_UNAVAILABLE_MESSAGE, t))
            }
            if (attempt.isSuccess) return attempt
            lastFailure = attempt
            val errorCode = (attempt.exceptionOrNull() as? AiServiceException)?.errorCode ?: "UNKNOWN"
            if (!GeminiAiSupport.isRetryableModelError(errorCode) || idx == MODEL_CHAIN.lastIndex) {
                return attempt
            }
        }
        return lastFailure ?: Result.failure(AiServiceException("AI_UNAVAILABLE", AI_UNAVAILABLE_MESSAGE))
    }

    internal fun parseRestDesignResponse(jsonString: String): Result<GeminiGraffitiDesign> {
        return try {
            val root = JSONObject(jsonString)
            val candidates = root.optJSONArray("candidates")
            if (candidates == null || candidates.length() == 0) {
                val blockReason = root.optJSONObject("promptFeedback")?.optString("blockReason").orEmpty().trim()
                val errorCode = if (blockReason.isNotBlank()) blockReason else "NO_CANDIDATES"
                Log.e(TAG, "AI failure [code=$errorCode]: no candidates in REST design response")
                return Result.failure(AiServiceException(errorCode, AI_UNAVAILABLE_MESSAGE))
            }

            val text = extractTextFromCandidate(candidates.optJSONObject(0))
            val parsed = if (!text.isNullOrBlank()) parseDesignObjectJson(text) else null
            if (parsed != null) {
                lastCallWasRealAi = true
                Result.success(parsed)
            } else {
                Log.e(TAG, "AI failure [code=INVALID_JSON_RESPONSE]: unable to parse REST design JSON")
                Result.failure(AiServiceException("INVALID_JSON_RESPONSE", AI_UNAVAILABLE_MESSAGE))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            val errorCode = t::class.simpleName ?: "REST_PARSE_ERROR"
            Log.e(TAG, "AI failure [code=$errorCode]: ${t.message}", t)
            Result.failure(AiServiceException(errorCode, AI_UNAVAILABLE_MESSAGE, t))
        }
    }

    internal fun parseRestTagsResponse(jsonString: String): Result<List<String>> {
        return try {
            val root = JSONObject(jsonString)
            val candidates = root.optJSONArray("candidates")
            if (candidates == null || candidates.length() == 0) {
                val blockReason = root.optJSONObject("promptFeedback")?.optString("blockReason").orEmpty().trim()
                val errorCode = if (blockReason.isNotBlank()) blockReason else "NO_CANDIDATES"
                Log.e(TAG, "AI failure [code=$errorCode]: no candidates in REST tags response")
                return Result.failure(AiServiceException(errorCode, AI_UNAVAILABLE_MESSAGE))
            }

            val text = extractTextFromCandidate(candidates.optJSONObject(0))
            val parsed = if (!text.isNullOrBlank()) parseTagsArrayJson(text) else null
            if (!parsed.isNullOrEmpty()) {
                lastCallWasRealAi = true
                Result.success(parsed)
            } else {
                Log.e(TAG, "AI failure [code=INVALID_JSON_RESPONSE]: unable to parse REST tags JSON")
                Result.failure(AiServiceException("INVALID_JSON_RESPONSE", AI_UNAVAILABLE_MESSAGE))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            val errorCode = t::class.simpleName ?: "REST_PARSE_ERROR"
            Log.e(TAG, "AI failure [code=$errorCode]: ${t.message}", t)
            Result.failure(AiServiceException(errorCode, AI_UNAVAILABLE_MESSAGE, t))
        }
    }

    private fun extractTextFromCandidate(candidate: JSONObject?): String? {
        val parts = candidate?.optJSONObject("content")?.optJSONArray("parts") ?: return null
        for (i in 0 until parts.length()) {
            val part = parts.optJSONObject(i) ?: continue
            if (part.optBoolean("thought", false)) continue
            val text = part.optString("text")
            if (text.isNotBlank()) return text
        }
        return null
    }

    internal fun stripMarkdownCodeFences(raw: String): String {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("```")) return trimmed
        val firstNewline = trimmed.indexOf('\n')
        val withoutOpening = if (firstNewline != -1) {
            trimmed.substring(firstNewline + 1)
        } else {
            trimmed.removePrefix("```json").removePrefix("```")
        }
        val closingIndex = withoutOpening.lastIndexOf("```")
        val stripped = if (closingIndex != -1) {
            withoutOpening.substring(0, closingIndex)
        } else {
            withoutOpening
        }
        return stripped.trim()
    }

    internal fun parseTagsArrayJson(text: String): List<String>? {
        return try {
            val cleaned = stripMarkdownCodeFences(text)
            val array = JSONArray(cleaned)
            val result = mutableListOf<String>()
            for (i in 0 until array.length()) {
                val tag = array.optString(i).trim().uppercase()
                if (tag.isNotBlank()) result.add(tag)
            }
            result.takeIf { it.isNotEmpty() }
        } catch (e: Exception) {
            Log.e(TAG, "Error parsing Gemini tags JSON", e)
            null
        }
    }

    internal fun parseDesignObjectJson(text: String): GeminiGraffitiDesign? {
        return try {
            val json = JSONObject(stripMarkdownCodeFences(text))
            val tag = json.optString("tagText", "WILD").trim().uppercase().take(8)
            val styleTitle = json.optString("styleTitle", "Gemini AI Wildstyle")
            val description = json.optString("description", "Custom graffiti crafted with Gemini AI design engine.")
            val artistAdvice = json.optString("artistAdvice", "Use thin chisel lines for tight negative space and fat caps for outer mists.")

            val fontStyleStr = json.optString("fontStyle", "DON_GRAFFITI")
            val fontStyle = GraffitiFontStyle.fromNameOrDefault(fontStyleStr)

            val wallStr = json.optString("wallType", "SUBWAY_CAR").trim().uppercase()
            val wallType = when (wallStr) {
                "CONCRETE_SLAB" -> WallType.DARK_ALLEY
                "BRICK_WAREHOUSE" -> WallType.AGED_BRICK
                else -> runCatching { WallType.valueOf(wallStr) }.getOrDefault(WallType.SUBWAY_CAR)
            }

            val mascotStr = json.optString("mascot", "SPRAY_CAN").trim().uppercase()
            val mascot = runCatching { MascotCharacter.valueOf(mascotStr) }.getOrDefault(MascotCharacter.SPRAY_CAN)

            val posStr = json.optString("mascotPosition", "RIGHT").trim().uppercase()
            val mascotPosition = when (posStr) {
                "TOP_LEFT", "BOTTOM_LEFT" -> MascotPosition.LEFT
                "TOP_RIGHT", "BOTTOM_RIGHT" -> MascotPosition.RIGHT
                else -> runCatching { MascotPosition.valueOf(posStr) }.getOrDefault(MascotPosition.RIGHT)
            }

            GeminiGraffitiDesign(
                tagText = if (tag.isNotBlank()) tag else "WILD",
                styleTitle = styleTitle,
                description = description,
                artistAdvice = artistAdvice,
                fontStyle = fontStyle,
                fillColorIndex = json.optInt("fillColorIndex", 1).coerceIn(0, GraffitiPalettes.FILLS.lastIndex),
                isGradient = json.optBoolean("isGradient", true),
                gradientColorIndex = json.optInt("gradientColorIndex", 0).coerceIn(0, GraffitiPalettes.FILLS.lastIndex),
                outlineColorIndex = json.optInt("outlineColorIndex", 0).coerceIn(0, GraffitiPalettes.OUTLINES.lastIndex),
                wallType = wallType,
                mascot = mascot,
                mascotPosition = mascotPosition,
                outlineThickness = json.optDouble("outlineThickness", 16.0).toFloat().coerceIn(6f, 30f),
                shadowDepth = json.optDouble("shadowDepth", 18.0).toFloat().coerceIn(6f, 36f),
                highlights = json.optBoolean("highlights", true),
                drips = json.optBoolean("drips", true),
                splats = json.optBoolean("splats", true),
                lean = json.optBoolean("lean", true),
                splatDensity = json.optInt("splatDensity", 18).coerceIn(0, 60)
            )
        } catch (e: Exception) {
            Log.e(TAG, "Error parsing Gemini response JSON", e)
            null
        }
    }

    fun generateHeuristicDesign(prompt: String, currentConfig: GraffitiConfig): GeminiGraffitiDesign {
        val lower = prompt.lowercase()
        val tagWords = prompt.trim().split(" ", "-", "_").filter { it.isNotBlank() }
        val extractedTag = tagWords.firstOrNull { it.length in 2..7 }?.uppercase() ?: currentConfig.text.ifBlank { "AERO" }

        return when {
            lower.contains("toxic") || lower.contains("acid") || lower.contains("bio") -> {
                GeminiGraffitiDesign(
                    tagText = extractedTag.ifBlank { "TOXIC" },
                    styleTitle = "Biohazard Toxic Interlock",
                    description = "Vibrant lime green interlocking lettering with neon magenta halo and radioactive drips.",
                    artistAdvice = "Spray acid mist from 30cm away to blend the toxic lime gradient into bright lemon yellow.",
                    fontStyle = GraffitiFontStyle.SISTER_SPRAY,
                    fillColorIndex = 3, // Toxic Lime
                    isGradient = true,
                    gradientColorIndex = 2, // Acid Yellow
                    outlineColorIndex = 0, // Neon Pink
                    wallType = WallType.DARK_ALLEY,
                    mascot = MascotCharacter.SPRAY_CAN,
                    mascotPosition = MascotPosition.RIGHT,
                    outlineThickness = 16f,
                    shadowDepth = 18f,
                    highlights = true,
                    drips = true,
                    splats = true
                )
            }
            lower.contains("cyber") || lower.contains("mech") || lower.contains("robot") || lower.contains("future") -> {
                GeminiGraffitiDesign(
                    tagText = extractedTag.ifBlank { "CYBER" },
                    styleTitle = "Cyberpunk Neo-Tokyo Mech",
                    description = "High-velocity electric cyan lettering with burnt rust 3D extrusions and robotic companion.",
                    artistAdvice = "Keep outlines razor sharp at 45° chisel cuts to emphasize the high-tech industrial armor plates.",
                    fontStyle = GraffitiFontStyle.URBAN_JUNGLE,
                    fillColorIndex = 1, // Cyan
                    isGradient = true,
                    gradientColorIndex = 11, // Magenta
                    outlineColorIndex = 1, // Black
                    wallType = WallType.FREIGHT_YARD,
                    mascot = MascotCharacter.MECH_BOT,
                    mascotPosition = MascotPosition.LEFT,
                    outlineThickness = 18f,
                    shadowDepth = 22f,
                    highlights = true,
                    drips = false,
                    splats = true
                )
            }
            lower.contains("subway") || lower.contains("train") || lower.contains("nyc") || lower.contains("burner") -> {
                GeminiGraffitiDesign(
                    tagText = extractedTag.ifBlank { "BURNER" },
                    styleTitle = "NYC Subway Car Wholecar",
                    description = "Classic authentic 80s NYC subway car steel burner with thick white keyline and chrome reflections.",
                    artistAdvice = "Layer chrome fills with fast sweeping horizontal passes before cutting in the crisp black 3D block.",
                    fontStyle = GraffitiFontStyle.DON_GRAFFITI,
                    fillColorIndex = 1, // Electric Cyan
                    isGradient = true,
                    gradientColorIndex = 0, // Neon Pink
                    outlineColorIndex = 0, // White
                    wallType = WallType.SUBWAY_CAR,
                    mascot = MascotCharacter.SPRAY_CAN,
                    mascotPosition = MascotPosition.TOP,
                    outlineThickness = 18f,
                    shadowDepth = 24f,
                    highlights = true,
                    drips = true,
                    splats = true
                )
            }
            lower.contains("cosmic") || lower.contains("space") || lower.contains("star") || lower.contains("astro") -> {
                GeminiGraffitiDesign(
                    tagText = extractedTag.ifBlank { "COSMIC" },
                    styleTitle = "Galactic Zero-G Nebula",
                    description = "Deep violet and electric purple wildstyle letters with stardust mist and space cadet mascot.",
                    artistAdvice = "Flick your wrist at the letter edges to create zero-gravity stardust splatter flecks.",
                    fontStyle = GraffitiFontStyle.MOST_WASTED,
                    fillColorIndex = 13, // Cosmic Void
                    isGradient = true,
                    gradientColorIndex = 11, // Magenta
                    outlineColorIndex = 4, // Cyan
                    wallType = WallType.ROOFTOP_SKYLINE,
                    mascot = MascotCharacter.ASTRO_CADET,
                    mascotPosition = MascotPosition.RIGHT,
                    outlineThickness = 15f,
                    shadowDepth = 20f,
                    highlights = true,
                    drips = true,
                    splats = true
                )
            }
            else -> {
                GeminiGraffitiDesign(
                    tagText = extractedTag.ifBlank { "VIBE" },
                    styleTitle = "Street Wildstyle Burner",
                    description = "Explosive dynamic wildstyle lettering with interlocking arrows, sharp 3D blocks and spray mist.",
                    artistAdvice = "Cut your bottom block shadows first to anchor the piece firmly against the brick texture.",
                    fontStyle = GraffitiFontStyle.DON_GRAFFITI,
                    fillColorIndex = 0, // Pink
                    isGradient = true,
                    gradientColorIndex = 2, // Yellow
                    outlineColorIndex = 1, // Black
                    wallType = WallType.DARK_ALLEY,
                    mascot = MascotCharacter.SPRAY_CAN,
                    mascotPosition = MascotPosition.RIGHT,
                    outlineThickness = 16f,
                    shadowDepth = 20f,
                    highlights = true,
                    drips = true,
                    splats = true
                )
            }
        }
    }

    fun generateFallbackTags(theme: String): List<String> {
        val lower = theme.lowercase()
        return when {
            lower.contains("cyber") || lower.contains("future") -> listOf("CYBER", "NEXUS", "GLITCH", "MECHA", "VOLT", "SYNTH")
            lower.contains("toxic") || lower.contains("acid") -> listOf("TOXIC", "ACID", "HAZARD", "VENOM", "MUTANT", "SLIME")
            lower.contains("subway") || lower.contains("nyc") -> listOf("BURNER", "SUBWAY", "METRO", "AEROSOL", "TRACKS", "KING")
            lower.contains("space") || lower.contains("cosmic") -> listOf("COSMIC", "ASTRO", "NEBULA", "ORBIT", "VOID", "LUNAR")
            else -> listOf("AERO", "KRYLON", "FLUX", "RUSH", "BLAST", "SHOCK")
        }
    }
}
