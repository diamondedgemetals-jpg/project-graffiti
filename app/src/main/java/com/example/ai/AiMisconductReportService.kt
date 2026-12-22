package com.example.ai

import android.content.Context
import android.util.Log
import com.example.BuildConfig
import com.example.auth.AuthManager
import com.example.data.GraffitiRepository
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.util.UUID

enum class AiReportSurface(val wireId: String, val displayLabel: String) {
    AI_MURAL("ai_mural", "AI Mural Generator"),
    CUSTOM_CHARACTER_STICKER("custom_character_sticker", "Custom AI Character Sticker Generator"),
    AI_DESIGNER("ai_designer", "Gemini AI Graffiti Designer")
}

enum class AiReportCategory(val wireId: String, val displayLabel: String) {
    HATE_OR_HARASSMENT("hate_or_harassment", "Hate speech or harassment"),
    VIOLENCE_OR_GRAPHIC("violence_or_graphic", "Violence, weapons, or graphic content"),
    SEXUAL_OR_EXPLICIT("sexual_or_explicit", "Sexually explicit or NSFW content"),
    DANGEROUS_OR_ILLEGAL("dangerous_or_illegal", "Dangerous, illegal, or self-harm content"),
    IP_OR_IMPERSONATION("ip_or_impersonation", "Copyright, trademark, or impersonation"),
    OTHER("other", "Other offensive or inappropriate content")
}

data class AiMisconductReport(
    val reportId: String = UUID.randomUUID().toString(),
    val surface: AiReportSurface,
    val category: AiReportCategory,
    val details: String = "",
    val promptExcerpt: String = "",
    val modelName: String = "",
    val userId: String? = null,
    val appVersionCode: Int = BuildConfig.VERSION_CODE,
    val appVersionName: String = BuildConfig.VERSION_NAME,
    val createdAt: Long = System.currentTimeMillis()
)

object AiMisconductReportService {
    private const val TAG = "AiMisconductReport"
    const val COLLECTION_NAME = "ai_misconduct_reports"
    const val MAX_DETAILS_LENGTH = 500
    const val MAX_PROMPT_EXCERPT_LENGTH = 200
    const val OTHER_MIN_DETAILS_LENGTH = 5
    const val SUBMIT_TIMEOUT_MS = 15_000L

    private val API_KEY_PATTERN = Regex("AIza[0-9A-Za-z_-]{15,}")

    internal fun redactSensitiveKeys(input: String): String =
        input.replace(API_KEY_PATTERN, "[REDACTED_KEY]")

    suspend fun submitReport(
        context: Context,
        report: AiMisconductReport,
        firestore: FirebaseFirestore? = GraffitiRepository.getFirestore(context),
        transportOverride: (suspend (Map<String, Any>) -> Result<String>)? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanReportId = report.reportId.trim()
        if (cleanReportId.isBlank() || cleanReportId.length > 128) {
            return@withContext Result.failure(
                IllegalArgumentException("Invalid report identifier. Please reopen the report dialog and try again.")
            )
        }
        if (report.details.length > MAX_DETAILS_LENGTH) {
            return@withContext Result.failure(
                IllegalArgumentException("Report details must be $MAX_DETAILS_LENGTH characters or fewer.")
            )
        }

        val scrubbedDetails = redactSensitiveKeys(report.details).trim().take(MAX_DETAILS_LENGTH)
        if (report.category == AiReportCategory.OTHER && scrubbedDetails.length < OTHER_MIN_DETAILS_LENGTH) {
            return@withContext Result.failure(
                IllegalArgumentException("Please enter at least $OTHER_MIN_DETAILS_LENGTH characters explaining the issue.")
            )
        }

        val scrubbedPromptExcerpt = redactSensitiveKeys(report.promptExcerpt)
            .trim()
            .take(MAX_PROMPT_EXCERPT_LENGTH)
        val safeModelName = report.modelName.trim().take(120)
        val currentUid = runCatching { AuthManager.currentUser?.uid }.getOrNull()?.takeIf { it.isNotBlank() }
        val resolvedUserId = if (transportOverride == null) {
            currentUid ?: "anonymous"
        } else {
            currentUid ?: report.userId?.takeIf { it.isNotBlank() } ?: "anonymous"
        }
        val safeVersionCode = if (report.appVersionCode > 0) report.appVersionCode else 1
        val safeVersionName = report.appVersionName.trim().ifBlank { "unknown" }.take(32)
        val safeCreatedAt = if (report.createdAt > 0L) report.createdAt else System.currentTimeMillis()

        val payload: Map<String, Any> = linkedMapOf(
            "reportId" to cleanReportId,
            "surface" to report.surface.wireId,
            "category" to report.category.wireId,
            "details" to scrubbedDetails,
            "promptExcerpt" to scrubbedPromptExcerpt,
            "modelName" to safeModelName,
            "userId" to resolvedUserId,
            "appVersionCode" to safeVersionCode,
            "appVersionName" to safeVersionName,
            "platform" to "android",
            "status" to "OPEN",
            "createdAt" to safeCreatedAt
        )

        try {
            if (transportOverride != null) {
                return@withContext withTimeout(SUBMIT_TIMEOUT_MS) {
                    transportOverride(payload)
                }
            }
            val db = firestore
                ?: return@withContext Result.failure(
                    IllegalStateException("Reporting service is currently unavailable. Please check your internet connection and try again.")
                )
            withTimeout(SUBMIT_TIMEOUT_MS) {
                db.collection(COLLECTION_NAME)
                    .document(cleanReportId)
                    .set(payload)
                    .await()
            }
            Result.success(cleanReportId)
        } catch (e: TimeoutCancellationException) {
            Log.w(TAG, "AI misconduct report submission timed out", e)
            Result.failure(
                Exception("Report submission timed out. Please check your connection and try again.", e)
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseFirestoreException) {
            Log.w(TAG, "AI misconduct report Firestore error (${e.code}): ${e.message}")
            val message = when (e.code) {
                FirebaseFirestoreException.Code.UNAVAILABLE ->
                    "You appear to be offline or the reporting service is temporarily unavailable. Please try again."
                FirebaseFirestoreException.Code.PERMISSION_DENIED ->
                    "Report could not be accepted by the server. Please verify your details and try again."
                FirebaseFirestoreException.Code.DEADLINE_EXCEEDED ->
                    "Report submission timed out. Please try again."
                else -> e.localizedMessage ?: "Failed to submit report (${e.code}). Please try again."
            }
            Result.failure(Exception(message, e))
        } catch (e: Exception) {
            Log.e(TAG, "AI misconduct report submission failed", e)
            Result.failure(
                Exception(e.localizedMessage ?: "Failed to submit report. Please try again.", e)
            )
        }
    }
}
