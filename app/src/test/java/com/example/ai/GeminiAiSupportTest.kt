package com.example.ai

import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiAiSupportTest {

    @Test
    fun testErrorClassificationAndUserFacingMessages() {
        assertTrue(GeminiAiSupport.isSafetyBlockErrorCode("SAFETY"))
        assertTrue(GeminiAiSupport.isSafetyBlockErrorCode("IMAGE_SAFETY"))
        assertTrue(GeminiAiSupport.isSafetyBlockErrorCode("prohibited_content"))
        assertTrue(GeminiAiSupport.isSafetyBlockErrorCode("BLOCKLIST"))
        assertTrue(GeminiAiSupport.isSafetyBlockErrorCode("SPII"))
        assertTrue(GeminiAiSupport.isSafetyBlockErrorCode("IMAGE_PROHIBITED_CONTENT"))
        assertFalse(GeminiAiSupport.isSafetyBlockErrorCode("HTTP_503"))

        assertEquals(AI_SAFETY_BLOCKED_MESSAGE, GeminiAiSupport.userFacingMessageForErrorCode("SAFETY"))
        assertEquals(AI_UNAVAILABLE_MESSAGE, GeminiAiSupport.userFacingMessageForErrorCode("HTTP_503"))
        assertEquals(AI_UNAVAILABLE_MESSAGE, AiServiceException("HTTP_503").message)
    }

    @Test
    fun testRetryPolicy() {
        assertFalse(GeminiAiSupport.isRetryableModelError("SAFETY"))
        assertFalse(GeminiAiSupport.isRetryableModelError("FIREBASE_UNAVAILABLE"))
        assertFalse(GeminiAiSupport.isRetryableModelError("BLANK_INPUT"))
        assertFalse(GeminiAiSupport.isRetryableModelError("INVALID_BYOK_KEY"))
        assertFalse(GeminiAiSupport.isRetryableModelError("RECYCLED_INPUT_BITMAP"))
        assertFalse(GeminiAiSupport.isRetryableModelError("BITMAP_COMPRESS_FAILED"))
        assertFalse(GeminiAiSupport.isRetryableModelError("APP_CHECK_ERROR"))
        assertFalse(GeminiAiSupport.isRetryableModelError("HTTP_401"))
        assertFalse(GeminiAiSupport.isRetryableModelError("HTTP_403"))

        assertTrue(GeminiAiSupport.isRetryableModelError("HTTP_400"))
        assertTrue(GeminiAiSupport.isRetryableModelError("HTTP_404"))
        assertTrue(GeminiAiSupport.isRetryableModelError("HTTP_429"))
        assertTrue(GeminiAiSupport.isRetryableModelError("HTTP_503"))
        assertTrue(GeminiAiSupport.isRetryableModelError("NO_IMAGE"))
    }

    @Test
    fun testClassifyFirebaseErrorCode() {
        assertEquals("APP_CHECK_ERROR", GeminiAiSupport.classifyFirebaseErrorCode(RuntimeException("App Check token invalid")))
        assertEquals("HTTP_401", GeminiAiSupport.classifyFirebaseErrorCode(RuntimeException("UNAUTHENTICATED request")))
        assertEquals("HTTP_403", GeminiAiSupport.classifyFirebaseErrorCode(RuntimeException("PERMISSION_DENIED")))
        assertEquals("HTTP_404", GeminiAiSupport.classifyFirebaseErrorCode(RuntimeException("404 NOT_FOUND")))
        assertEquals("HTTP_429", GeminiAiSupport.classifyFirebaseErrorCode(RuntimeException("RESOURCE_EXHAUSTED quota")))
        assertEquals("HTTP_503", GeminiAiSupport.classifyFirebaseErrorCode(RuntimeException("503 UNAVAILABLE")))
        assertEquals("SAFETY", GeminiAiSupport.classifyFirebaseErrorCode(RuntimeException("Blocked by SAFETY filter")))

        var timeoutEx: TimeoutCancellationException? = null
        try {
            runBlocking {
                withTimeout(1) {
                    kotlinx.coroutines.delay(100)
                }
            }
        } catch (e: TimeoutCancellationException) {
            timeoutEx = e
        }
        assertEquals("TIMEOUT", GeminiAiSupport.classifyFirebaseErrorCode(timeoutEx!!))
    }
}
