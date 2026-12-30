package com.example.data

import android.util.Log
import com.example.BuildConfig
import com.example.auth.AuthManager
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class RenderHealthStatus(
    val ok: Boolean,
    val service: String,
    val firestoreConfigured: Boolean
)

class RenderApiException(
    val statusCode: Int,
    val errorCode: String,
    message: String
) : IOException("Render API HTTP $statusCode ($errorCode): $message")

/**
 * HTTP client connecting Project Graffiti's Android app to the Render backend API
 * (`https://project-graffiti-api-qolg.onrender.com`), authenticating requests with
 * Firebase ID tokens (`Authorization: Bearer <idToken>`).
 */
object RenderBackendClient {
    private const val TAG = "RenderBackendClient"
    private const val EPHEMERAL_APP_NAME = "graffiti_ephemeral_auth"
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    private val ephemeralAppLock = Any()

    private val AI_ROUTES: Set<String> = setOf(
        "aiSticker",
        "aiGraffitiArt",
        "aiDesign",
        "aiTags"
    )

    private val ROUTE_MAP: Map<String, String> = mapOf(
        "verifyPlayPurchase" to "/api/verify-play-purchase",
        "recordRewardedAdToken" to "/api/record-rewarded-ad-token",
        "consumeSprayCanToken" to "/api/consume-spray-can-token",
        "aiSticker" to "/api/ai/sticker",
        "aiGraffitiArt" to "/api/ai/graffiti-art",
        "aiDesign" to "/api/ai/design",
        "aiTags" to "/api/ai/tags"
    )

    private val defaultHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            // Generous timeouts to absorb Render cold starts, 4K Gemini generation, and Magnific sharpening.
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    @Volatile
    var baseUrlOverrideForTest: String? = null

    @Volatile
    var idTokenProviderOverrideForTest: (suspend (Boolean) -> String?)? = null

    @Volatile
    var httpClientOverrideForTest: OkHttpClient? = null

    fun resolveBaseUrl(): String {
        val raw = baseUrlOverrideForTest ?: BuildConfig.RENDER_API_BASE_URL
        return raw.trim().trimEnd('/')
    }

    fun resolveEndpointPath(functionName: String): String? = ROUTE_MAP[functionName]

    internal fun isAiRoute(functionName: String): Boolean = functionName in AI_ROUTES

    fun isConfigured(): Boolean = resolveBaseUrl().isNotBlank()

    private fun client(): OkHttpClient = httpClientOverrideForTest ?: defaultHttpClient

    private fun getOrCreateEphemeralAuthApp(): FirebaseApp? {
        val defaultApp = runCatching { FirebaseApp.getInstance() }.getOrNull() ?: return null
        val appContext = defaultApp.applicationContext
        return synchronized(ephemeralAppLock) {
            runCatching {
                FirebaseApp.getApps(appContext).firstOrNull { it.name == EPHEMERAL_APP_NAME }
                    ?: FirebaseApp.initializeApp(appContext, defaultApp.options, EPHEMERAL_APP_NAME)
            }.onFailure {
                Log.w(TAG, "Failed to initialize ephemeral FirebaseApp '$EPHEMERAL_APP_NAME': ${it.message}")
            }.getOrNull()
        }
    }

    private suspend fun fetchEphemeralAiIdToken(forceRefresh: Boolean): String? {
        val ephemeralApp = getOrCreateEphemeralAuthApp() ?: return null
        return try {
            val ephemeralAuth = FirebaseAuth.getInstance(ephemeralApp)
            val user = ephemeralAuth.currentUser ?: ephemeralAuth.signInAnonymously().await().user
            user?.getIdToken(forceRefresh)?.await()?.token?.takeIf { it.isNotBlank() }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to retrieve ephemeral AI Firebase ID token (forceRefresh=$forceRefresh): ${t.message}")
            null
        }
    }

    private suspend fun fetchFirebaseIdToken(functionName: String, forceRefresh: Boolean): String? {
        idTokenProviderOverrideForTest?.let { return it(forceRefresh) }
        val user = AuthManager.currentUser
        if (user != null) {
            return try {
                user.getIdToken(forceRefresh).await()?.token?.takeIf { it.isNotBlank() }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to retrieve Firebase ID token (forceRefresh=$forceRefresh): ${t.message}")
                null
            }
        }
        if (functionName !in AI_ROUTES) {
            return null
        }
        return fetchEphemeralAiIdToken(forceRefresh)
    }

    suspend fun checkHealth(): Result<RenderHealthStatus> = withContext(Dispatchers.IO) {
        val baseUrl = resolveBaseUrl()
        if (baseUrl.isBlank()) {
            return@withContext Result.failure(IllegalStateException("RENDER_API_BASE_URL is not configured"))
        }
        try {
            val request = Request.Builder()
                .url("$baseUrl/healthz")
                .get()
                .header("Accept", "application/json")
                .build()
            client().newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@withContext Result.failure(
                        parseApiError(response.code, rawBody)
                    )
                }
                val json = JSONObject(rawBody)
                Result.success(
                    RenderHealthStatus(
                        ok = json.optBoolean("ok", false),
                        service = json.optString("service", ""),
                        firestoreConfigured = json.optBoolean("firestoreConfigured", false)
                    )
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Render health check failed: ${e.message}")
            Result.failure(e)
        }
    }

    suspend fun call(
        functionName: String,
        payload: Map<String, Any>
    ): Result<Map<String, Any?>?> = withContext(Dispatchers.IO) {
        val baseUrl = resolveBaseUrl()
        if (baseUrl.isBlank()) {
            return@withContext Result.failure(IllegalStateException("RENDER_API_BASE_URL is not configured"))
        }
        val path = resolveEndpointPath(functionName)
            ?: return@withContext Result.failure(IllegalArgumentException("Unknown Render API endpoint '$functionName'"))

        val initialToken = fetchFirebaseIdToken(functionName = functionName, forceRefresh = false)
            ?: return@withContext Result.failure(IllegalStateException("User must be signed in to call '$functionName'"))

        val firstAttempt = executePost("$baseUrl$path", initialToken, payload)
        if (firstAttempt.isSuccess) return@withContext firstAttempt

        val err = firstAttempt.exceptionOrNull()
        if (err is RenderApiException && err.statusCode == 401) {
            val refreshedToken = fetchFirebaseIdToken(functionName = functionName, forceRefresh = true)
            if (!refreshedToken.isNullOrBlank() && refreshedToken != initialToken) {
                return@withContext executePost("$baseUrl$path", refreshedToken, payload)
            }
        }
        firstAttempt
    }

    private fun executePost(
        url: String,
        idToken: String,
        payload: Map<String, Any>
    ): Result<Map<String, Any?>?> {
        return try {
            val jsonBody = mapToJsonObject(payload).toString()
            val request = Request.Builder()
                .url(url)
                .post(jsonBody.toRequestBody(JSON_MEDIA_TYPE))
                .header("Authorization", "Bearer $idToken")
                .header("Accept", "application/json")
                .build()

            client().newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return Result.failure(parseApiError(response.code, rawBody))
                }
                if (rawBody.isBlank()) {
                    return Result.success(emptyMap())
                }
                val parsed = jsonObjectToMap(JSONObject(rawBody))
                Result.success(parsed)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Render API request to $url failed: ${e.message}")
            Result.failure(e)
        }
    }

    private fun parseApiError(statusCode: Int, rawBody: String): RenderApiException {
        val parsed = runCatching { JSONObject(rawBody) }.getOrNull()
        val code = parsed?.optString("code", "").orEmpty().ifBlank { "http-$statusCode" }
        val message = parsed?.optString("error", "").orEmpty()
            .ifBlank { parsed?.optString("message", "").orEmpty() }
            .ifBlank { rawBody.take(240).ifBlank { "HTTP $statusCode" } }
        return RenderApiException(statusCode = statusCode, errorCode = code, message = message)
    }

    internal fun mapToJsonObject(map: Map<String, Any?>): JSONObject {
        val obj = JSONObject()
        for ((key, value) in map) {
            obj.put(key, toJsonValue(value))
        }
        return obj
    }

    private fun toJsonValue(value: Any?): Any {
        return when (value) {
            null -> JSONObject.NULL
            is Map<*, *> -> {
                val nested = JSONObject()
                for ((k, v) in value) {
                    if (k is String) nested.put(k, toJsonValue(v))
                }
                nested
            }
            is Iterable<*> -> {
                val arr = JSONArray()
                for (item in value) arr.put(toJsonValue(item))
                arr
            }
            else -> value
        }
    }

    internal fun jsonObjectToMap(obj: JSONObject): Map<String, Any?> {
        val result = linkedMapOf<String, Any?>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            result[key] = fromJsonValue(obj.opt(key))
        }
        return result
    }

    private fun fromJsonValue(value: Any?): Any? {
        return when (value) {
            null, JSONObject.NULL -> null
            is JSONObject -> jsonObjectToMap(value)
            is JSONArray -> buildList {
                for (i in 0 until value.length()) {
                    add(fromJsonValue(value.opt(i)))
                }
            }
            else -> value
        }
    }

    fun resetForTest() {
        baseUrlOverrideForTest = null
        idTokenProviderOverrideForTest = null
        httpClientOverrideForTest = null
    }
}
