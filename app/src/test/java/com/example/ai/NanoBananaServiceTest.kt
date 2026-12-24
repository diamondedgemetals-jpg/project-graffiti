package com.example.ai

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import androidx.test.core.app.ApplicationProvider
import com.example.engine.GraffitiRenderer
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

    @Test
    fun testBuildStreetArtPromptDoesNotQuoteLongSceneDescriptionsAndQuotesExplicitTag() {
        val longScene = "Full-production street art mural featuring 3D chrome letters on a rain-soaked Tokyo brick wall"
        val prompt = NanoBananaService.buildStreetArtPrompt(
            userText = longScene,
            tagText = "KINGZ"
        )
        assertFalse(
            "Long scene description must NOT be wrapped in literal quotes",
            prompt.contains("\"$longScene\"")
        )
        assertTrue(prompt.contains("Scene: $longScene"))
        assertTrue(prompt.contains("clearly spells \"KINGZ\""))
    }

    private fun fillRectPixels(bmp: Bitmap, left: Int, top: Int, right: Int, bottom: Int, color: Int) {
        val x0 = left.coerceIn(0, bmp.width)
        val x1 = right.coerceIn(0, bmp.width)
        val y0 = top.coerceIn(0, bmp.height)
        val y1 = bottom.coerceIn(0, bmp.height)
        for (y in y0 until y1) {
            for (x in x0 until x1) {
                bmp.setPixel(x, y, color)
            }
        }
    }

    @Test
    fun testKnockoutHandlesCharacterTouchingBottomCenterEdge() {
        val src = Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888).apply {
            eraseColor(AndroidColor.WHITE)
        }
        // Draw a dark spray can / character touching the bottom-center edge (x=40..80, y=30..120)
        fillRectPixels(src, 40, 30, 80, 120, AndroidColor.rgb(20, 24, 30))
        // Enclosed white eye inside character
        fillRectPixels(src, 52, 47, 68, 63, AndroidColor.WHITE)

        val knocked = NanoBananaService.knockoutSolidBackgroundToTransparent(src)
        assertEquals("Top-left white background must become transparent", 0, AndroidColor.alpha(knocked.getPixel(5, 5)))
        assertEquals("Bottom-left white background must become transparent", 0, AndroidColor.alpha(knocked.getPixel(5, 115)))
        assertEquals("Bottom-right white background must become transparent", 0, AndroidColor.alpha(knocked.getPixel(115, 115)))
        assertEquals("Character body touching bottom-center must remain opaque", 255, AndroidColor.alpha(knocked.getPixel(60, 118)))
        assertEquals("Enclosed white eye must remain opaque", 255, AndroidColor.alpha(knocked.getPixel(60, 55)))
    }

    @Test
    fun testPrepareInputBitmapDownscalesOversizedImages() {
        val large = Bitmap.createBitmap(2400, 1200, Bitmap.Config.ARGB_8888)
        val scaled = NanoBananaService.prepareInputBitmapForApi(large, maxDim = 1536)
        assertEquals(1536, scaled.width)
        assertEquals(768, scaled.height)

        val normal = Bitmap.createBitmap(800, 600, Bitmap.Config.ARGB_8888)
        val unchanged = NanoBananaService.prepareInputBitmapForApi(normal, maxDim = 1536)
        assertEquals(800, unchanged.width)
        assertEquals(600, unchanged.height)
    }

    @Test
    fun testErrorClassificationAndRetryPolicy() {
        assertTrue(NanoBananaService.isSafetyBlockErrorCode("SAFETY"))
        assertTrue(NanoBananaService.isSafetyBlockErrorCode("IMAGE_SAFETY"))
        assertEquals(AI_SAFETY_BLOCKED_MESSAGE, NanoBananaService.userFacingMessageForErrorCode("SAFETY"))
        assertEquals(AI_UNAVAILABLE_MESSAGE, NanoBananaService.userFacingMessageForErrorCode("HTTP_503"))

        assertFalse(NanoBananaService.isRetryableModelError("SAFETY"))
        assertFalse(NanoBananaService.isRetryableModelError("FIREBASE_UNAVAILABLE"))
        assertFalse(NanoBananaService.isRetryableModelError("BLANK_INPUT"))
        assertFalse(NanoBananaService.isRetryableModelError("APP_CHECK_ERROR"))
        assertFalse(NanoBananaService.isRetryableModelError("HTTP_403"))
        assertTrue(NanoBananaService.isRetryableModelError("HTTP_400"))
        assertTrue(NanoBananaService.isRetryableModelError("HTTP_404"))
        assertTrue(NanoBananaService.isRetryableModelError("HTTP_503"))
        assertTrue(NanoBananaService.isRetryableModelError("NO_IMAGE"))
    }

    @Test
    fun testChromaGreenStickerKnockoutRemovesInteriorPocketsAndPreservesWhiteEyes() {
        val green = AndroidColor.rgb(0, 255, 0)
        val src = Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888).apply {
            eraseColor(green)
        }
        // Dark character body forming a closed ring with a trapped green pocket inside (between legs/arms)
        fillRectPixels(src, 25, 20, 95, 100, AndroidColor.rgb(20, 24, 30))
        // Trapped interior chroma-green background pocket (not border-connected!)
        fillRectPixels(src, 45, 65, 75, 90, green)
        // White eyes inside character must stay 100% opaque
        fillRectPixels(src, 42, 32, 58, 48, AndroidColor.WHITE)

        val knocked = NanoBananaService.knockoutSolidBackgroundToTransparent(src)
        assertEquals("Exterior chroma-green must become transparent", 0, AndroidColor.alpha(knocked.getPixel(5, 5)))
        assertEquals("Trapped interior chroma-green pocket must become transparent", 0, AndroidColor.alpha(knocked.getPixel(60, 78)))
        assertEquals("White eye must stay completely opaque", 255, AndroidColor.alpha(knocked.getPixel(50, 40)))
        assertEquals("Character dark outline must stay opaque", 255, AndroidColor.alpha(knocked.getPixel(30, 50)))
    }

    @Test
    fun testClassifyFirebaseErrorCodeAndFlattenAlphaInput() {
        assertEquals("APP_CHECK_ERROR", NanoBananaService.classifyFirebaseErrorCode(RuntimeException("App Check token invalid")))
        assertEquals("HTTP_403", NanoBananaService.classifyFirebaseErrorCode(RuntimeException("PERMISSION_DENIED")))
        assertEquals("HTTP_404", NanoBananaService.classifyFirebaseErrorCode(RuntimeException("404 NOT_FOUND")))
        assertEquals("HTTP_429", NanoBananaService.classifyFirebaseErrorCode(RuntimeException("RESOURCE_EXHAUSTED quota")))
        assertEquals("SAFETY", NanoBananaService.classifyFirebaseErrorCode(RuntimeException("Blocked by SAFETY filter")))

        val transparentBmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
            eraseColor(AndroidColor.TRANSPARENT)
        }
        val flattened = NanoBananaService.flattenAlphaForFirebaseInput(transparentBmp)
        val corner = flattened.getPixel(0, 0)
        assertEquals(255, AndroidColor.alpha(corner))
        assertTrue("Flattened transparent pixels should use light matte, not black", AndroidColor.red(corner) > 200)
    }

    @Test
    fun testRasterizeSketchRespectsSelectedAspectRatio() {
        val portrait = com.example.ui.components.rasterizeSketchToBitmap(
            underlay = null,
            strokes = emptyList(),
            canvasWidthPx = 400,
            canvasHeightPx = 600,
            aspectRatio = NanoBananaAspectRatio.PORTRAIT_9_16
        )
        assertEquals(720, portrait.width)
        assertEquals(1280, portrait.height)

        val wide = com.example.ui.components.rasterizeSketchToBitmap(
            underlay = null,
            strokes = emptyList(),
            canvasWidthPx = 800,
            canvasHeightPx = 400,
            aspectRatio = NanoBananaAspectRatio.WIDE_16_9
        )
        assertEquals(1280, wide.width)
        assertEquals(720, wide.height)
    }

    @Test
    fun testCenterCropSrcRectPreservesAspectRatioWithoutStretching() {
        // 1000x1000 square AI output applied to 1200x900 (4:3) wall should crop top/bottom symmetrically
        val srcRect = GraffitiRenderer.computeCenterCropSrcRect(1000, 1000, 1200f, 900f)
        assertEquals(0, srcRect.left)
        assertEquals(1000, srcRect.right)
        assertEquals(125, srcRect.top)
        assertEquals(875, srcRect.bottom)
    }

    @Test
    fun testGenerateImageFromSketchFailsCleanlyWhenOfflineOrRecycled() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        com.google.firebase.FirebaseApp.clearInstancesForTest()
        try {
            val recycled = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888).apply { recycle() }
            val recycledRes = NanoBananaService.generateImageFromSketch(recycled, "Neon mural")
            assertTrue(recycledRes.isFailure)
            assertEquals("RECYCLED_INPUT_BITMAP", (recycledRes.exceptionOrNull() as AiServiceException).errorCode)

            val sketch = Bitmap.createBitmap(200, 150, Bitmap.Config.ARGB_8888)
            val offlineRes = NanoBananaService.generateImageFromSketch(sketch, "Neon mural")
            assertTrue(offlineRes.isFailure)
            assertEquals("FIREBASE_UNAVAILABLE", (offlineRes.exceptionOrNull() as AiServiceException).errorCode)
        } finally {
            if (com.google.firebase.FirebaseApp.getApps(ctx).isEmpty()) {
                com.google.firebase.FirebaseApp.initializeApp(ctx)
            }
        }
    }

    @Test
    fun testPresetPromptsAvoidHighFrictionSafetyTerms() {
        for (preset in NanoBananaPresets.STYLES) {
            val lower = preset.prompt.lowercase()
            assertFalse("Preset ${preset.id} prompt should avoid 'gangster'", lower.contains("gangster"))
            assertFalse("Preset ${preset.id} prompt should avoid 'barbed wire'", lower.contains("barbed wire"))
        }
    }
}
