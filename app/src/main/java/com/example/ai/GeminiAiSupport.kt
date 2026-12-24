package com.example.ai

import kotlinx.coroutines.TimeoutCancellationException

const val AI_UNAVAILABLE_MESSAGE = "AI is unavailable right now — your credit was not used."
const val AI_SAFETY_BLOCKED_MESSAGE =
    "That prompt was blocked by AI safety filters — try rewording without weapons or restricted terms. Your credit was not used."

class AiServiceException(
    val errorCode: String,
    message: String = AI_UNAVAILABLE_MESSAGE,
    cause: Throwable? = null
) : Exception(message, cause)

object GeminiAiSupport {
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
}
