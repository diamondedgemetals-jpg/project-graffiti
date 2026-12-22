package com.example.ai

import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import com.example.model.NanoBananaPresets
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NanoBananaServiceTest {

    @Test
    fun testValidModelsAndConstants() {
        assertEquals("gemini-3.1-flash-image", NanoBananaService.MODEL_NAME)
        assertEquals("gemini-2.5-flash-image", NanoBananaService.MODEL_FALLBACK)
        assertEquals("gemini-2.0-flash-preview-image-generation", NanoBananaService.MODEL_CANDIDATE)
        assertTrue(NanoBananaService.VALID_MODELS.contains(NanoBananaService.MODEL_NAME))
        assertTrue(NanoBananaService.VALID_MODELS.contains(NanoBananaService.MODEL_FALLBACK))
        assertTrue(NanoBananaService.VALID_MODELS.contains(NanoBananaService.MODEL_CANDIDATE))
    }

    @Test
    fun testEffectiveApiKeyResolution() {
        val apiKey = NanoBananaService.getEffectiveApiKey()
        assertTrue("Effective API key must not be blank", apiKey.isNotBlank())
        assertTrue(
            "Effective API key should either be configured or start with AIza",
            apiKey.startsWith("AIza") || apiKey.startsWith("AQ.") || apiKey.length >= 20
        )
    }

    @Test
    fun testGenerateProceduralStreetArtDimensionsAndConfig() {
        val bitmap = NanoBananaService.generateProceduralStreetArt("NYC B-Boy subway burner")
        assertNotNull(bitmap)
        assertEquals(1440, bitmap.width)
        assertEquals(1080, bitmap.height)
        assertEquals(Bitmap.Config.ARGB_8888, bitmap.config)
    }

    @Test
    fun testGenerateProceduralStreetArtWithCustomPrompt() {
        val bitmap = NanoBananaService.generateProceduralStreetArt("Wildstyle graffiti neon cyber on brick wall")
        assertNotNull(bitmap)
        assertEquals(1440, bitmap.width)
        assertEquals(1080, bitmap.height)
    }

    @Test
    fun testGenerateProceduralStreetArtMatchesPresets() {
        for (preset in NanoBananaPresets.STYLES) {
            val bitmap = NanoBananaService.generateProceduralStreetArt(preset.prompt)
            assertNotNull("Preset ${preset.id} should generate a valid bitmap", bitmap)
            assertEquals(1440, bitmap.width)
            assertEquals(1080, bitmap.height)
        }
    }

    @Test
    fun testEditProceduralStreetArtDripsAndGlow() {
        val base = Bitmap.createBitmap(800, 600, Bitmap.Config.ARGB_8888)
        val editedDrips = NanoBananaService.editProceduralStreetArt(base, "Add vibrant cyan drips")
        assertNotNull(editedDrips)
        assertEquals(800, editedDrips.width)
        assertEquals(600, editedDrips.height)

        val editedCrown = NanoBananaService.editProceduralStreetArt(editedDrips, "Add 3-point street king gold crown")
        assertNotNull(editedCrown)
        assertEquals(800, editedCrown.width)
        assertEquals(600, editedCrown.height)
    }

    @Test
    fun testGenerateImageFailsWithoutSilentFallbackWhenUnavailable() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        com.google.firebase.FirebaseApp.clearInstancesForTest()
        try {
            NanoBananaService.lastGenerationWasRealAi = true
            val result = NanoBananaService.generateImage("Electric Cyan Throwie")
            assertTrue("generateImage must return Result.failure when AI is unavailable", result.isFailure)
            assertEquals(AI_UNAVAILABLE_MESSAGE, result.exceptionOrNull()?.message)
            assertFalse(NanoBananaService.lastGenerationWasRealAi)
        } finally {
            if (com.google.firebase.FirebaseApp.getApps(ctx).isEmpty()) {
                com.google.firebase.FirebaseApp.initializeApp(ctx)
            }
        }
    }

    @Test
    fun testEditImageFailsWithoutSilentFallbackWhenUnavailable() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        com.google.firebase.FirebaseApp.clearInstancesForTest()
        try {
            NanoBananaService.lastGenerationWasRealAi = true
            val base = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888)
            val result = NanoBananaService.editImage(base, "Add neon spray mist and stars")
            assertTrue("editImage must return Result.failure when AI is unavailable", result.isFailure)
            assertEquals(AI_UNAVAILABLE_MESSAGE, result.exceptionOrNull()?.message)
            assertFalse(NanoBananaService.lastGenerationWasRealAi)
        } finally {
            if (com.google.firebase.FirebaseApp.getApps(ctx).isEmpty()) {
                com.google.firebase.FirebaseApp.initializeApp(ctx)
            }
        }
    }
}
