package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import com.example.data.RenderBackendClient
import com.example.engine.GraffitiRenderer
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.ai.type.Candidate
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.FinishReason
import com.google.firebase.ai.type.GenerateContentResponse
import com.google.firebase.ai.type.ImagePart
import com.google.firebase.ai.type.InlineDataPart
import com.google.firebase.ai.type.Part
import com.google.firebase.ai.type.TextPart
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GeminiCharacterStickerServiceTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        if (FirebaseApp.getApps(context).isEmpty()) {
            val options = FirebaseOptions.Builder()
                .setApplicationId("1:612681731576:android:9895e0a7901a6daa675a0d")
                .setProjectId("project-graffiti-c3b6d")
                .setApiKey("AIzaSyDbD3mpUBE9GsAMgY6bjW9qIJfIixiiunY")
                .build()
            FirebaseApp.initializeApp(context, options)
        }
    }

    @After
    fun tearDown() {
        RenderBackendClient.resetForTest()
        GeminiCharacterStickerService.lastGenerationWasRealAi = false
        GeminiCharacterStickerService.lastSuccessfulModel = null
        if (FirebaseApp.getApps(context).isEmpty()) {
            setUp()
        }
    }

    @Test
    fun testValidModelsAndConstants() {
        assertEquals("gemini-3.1-flash-image", GeminiCharacterStickerService.MODEL_NAME)
        assertEquals("gemini-3.1-flash-image-preview", GeminiCharacterStickerService.MODEL_PREVIEW)
        assertEquals("gemini-3.1-flash-lite-image", GeminiCharacterStickerService.MODEL_LITE)
        assertEquals("gemini-2.5-flash-image", GeminiCharacterStickerService.MODEL_FALLBACK)
        assertEquals("gemini-2.0-flash-preview-image-generation", GeminiCharacterStickerService.MODEL_CANDIDATE)
        assertTrue(GeminiCharacterStickerService.VALID_MODELS.contains(GeminiCharacterStickerService.MODEL_NAME))
        assertTrue(GeminiCharacterStickerService.VALID_MODELS.contains(GeminiCharacterStickerService.MODEL_PREVIEW))
        assertTrue(GeminiCharacterStickerService.VALID_MODELS.contains(GeminiCharacterStickerService.MODEL_LITE))
        assertTrue(GeminiCharacterStickerService.VALID_MODELS.contains(GeminiCharacterStickerService.MODEL_FALLBACK))
        assertTrue(GeminiCharacterStickerService.VALID_MODELS.contains(GeminiCharacterStickerService.MODEL_CANDIDATE))
    }

    @Test
    fun testEffectiveApiKeyResolution() {
        val apiKey = GeminiCharacterStickerService.getEffectiveApiKey()
        assertTrue("Effective API key must not be blank", apiKey.isNotBlank())
        assertTrue(
            "Effective API key should either be configured or start with AIza",
            apiKey.startsWith("AIza") || apiKey.startsWith("AQ.") || apiKey.length >= 20
        )

        val custom = "AIzaSyCustomPersonalKey123456"
        assertEquals(custom, GeminiCharacterStickerService.getEffectiveApiKey("  $custom  "))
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

        val knocked = GeminiCharacterStickerService.knockoutSolidBackgroundToTransparent(src)
        assertEquals("Top-left white background must become transparent", 0, AndroidColor.alpha(knocked.getPixel(5, 5)))
        assertEquals("Bottom-left white background must become transparent", 0, AndroidColor.alpha(knocked.getPixel(5, 115)))
        assertEquals("Bottom-right white background must become transparent", 0, AndroidColor.alpha(knocked.getPixel(115, 115)))
        assertEquals("Character body touching bottom-center must remain opaque", 255, AndroidColor.alpha(knocked.getPixel(60, 118)))
        assertEquals("Enclosed white eye must remain opaque", 255, AndroidColor.alpha(knocked.getPixel(60, 55)))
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

        val knocked = GeminiCharacterStickerService.knockoutSolidBackgroundToTransparent(src)
        assertEquals("Exterior chroma-green must become transparent", 0, AndroidColor.alpha(knocked.getPixel(5, 5)))
        assertEquals("Trapped interior chroma-green pocket must become transparent", 0, AndroidColor.alpha(knocked.getPixel(60, 78)))
        assertEquals("White eye must stay completely opaque", 255, AndroidColor.alpha(knocked.getPixel(50, 40)))
        assertEquals("Character dark outline must stay opaque", 255, AndroidColor.alpha(knocked.getPixel(30, 50)))
    }

    @Test
    fun testGenerateCharacterStickerFailsWithoutSilentFallbackOnBlankInvalidKeyAndOffline() = runBlocking {
        FirebaseApp.clearInstancesForTest()

        val blankInputs = listOf("", "   \t\n ", "\"\"", "\"  \"", " '' ")
        for (blank in blankInputs) {
            GeminiCharacterStickerService.lastGenerationWasRealAi = true
            val res = GeminiCharacterStickerService.generateCharacterSticker(blank)
            assertTrue("Blank input '$blank' must fail cleanly", res.isFailure)
            val ex = res.exceptionOrNull() as AiServiceException
            assertEquals("BLANK_INPUT", ex.errorCode)
            assertEquals(AI_UNAVAILABLE_MESSAGE, ex.message)
            assertFalse(GeminiCharacterStickerService.lastGenerationWasRealAi)
        }

        GeminiCharacterStickerService.lastGenerationWasRealAi = true
        val badKeyRes = GeminiCharacterStickerService.generateCharacterSticker(
            characterPrompt = "Cartoon graffiti spray can mascot",
            onSprayCan = true,
            customApiKey = "short_key"
        )
        assertTrue(badKeyRes.isFailure)
        assertEquals("INVALID_BYOK_KEY", (badKeyRes.exceptionOrNull() as AiServiceException).errorCode)
        assertFalse(GeminiCharacterStickerService.lastGenerationWasRealAi)

        GeminiCharacterStickerService.lastGenerationWasRealAi = true
        val offlineRes = GeminiCharacterStickerService.generateCharacterSticker(
            characterPrompt = "Cartoon graffiti spray can mascot",
            onSprayCan = false
        )
        assertTrue(offlineRes.isFailure)
        assertEquals("FIREBASE_UNAVAILABLE", (offlineRes.exceptionOrNull() as AiServiceException).errorCode)
        assertFalse(GeminiCharacterStickerService.lastGenerationWasRealAi)
    }

    private fun encodeSamplePngBytes(width: Int = 16, height: Int = 12): ByteArray {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            eraseColor(AndroidColor.CYAN)
        }
        return ByteArrayOutputStream().use { out ->
            assertTrue(bmp.compress(Bitmap.CompressFormat.PNG, 100, out))
            out.toByteArray()
        }
    }

    private fun makeCandidate(parts: List<Part>, finishReason: FinishReason?): Candidate {
        val content = Content("model", parts)
        val ctor = Candidate::class.java.declaredConstructors.first { it.parameterCount == 7 }
        ctor.isAccessible = true
        return ctor.newInstance(content, emptyList<Any>(), null, finishReason, null, null, null) as Candidate
    }

    private fun makeThoughtInlineDataPart(bytes: ByteArray, mimeType: String): InlineDataPart {
        val ctor = InlineDataPart::class.java.declaredConstructors.first { it.parameterCount == 5 }
        ctor.isAccessible = true
        return ctor.newInstance(bytes, mimeType, null, true, null) as InlineDataPart
    }

    @Test
    fun extractBitmapOrFailure_handlesNoImageMissingImageThoughtAndValidInlineData() {
        val pngBytes = encodeSamplePngBytes(20, 14)

        val noImageResponse = GenerateContentResponse(
            candidates = listOf(makeCandidate(listOf(TextPart("Unable to generate image")), FinishReason.NO_IMAGE)),
            promptFeedback = null,
            usageMetadata = null
        )
        val noImageRes = GeminiCharacterStickerService.extractBitmapOrFailure(noImageResponse)
        assertTrue(noImageRes.isFailure)
        val noImageEx = noImageRes.exceptionOrNull() as AiServiceException
        assertEquals("NO_IMAGE", noImageEx.errorCode)
        assertEquals(AI_UNAVAILABLE_MESSAGE, noImageEx.message)

        val textOnlyResponse = GenerateContentResponse(
            candidates = listOf(makeCandidate(listOf(TextPart("Just text")), FinishReason.STOP)),
            promptFeedback = null,
            usageMetadata = null
        )
        val textOnlyRes = GeminiCharacterStickerService.extractBitmapOrFailure(textOnlyResponse)
        assertTrue(textOnlyRes.isFailure)
        assertEquals("NO_IMAGE_PART", (textOnlyRes.exceptionOrNull() as AiServiceException).errorCode)

        val thoughtOnlyResponse = GenerateContentResponse(
            candidates = listOf(makeCandidate(listOf(makeThoughtInlineDataPart(pngBytes, "image/png")), FinishReason.STOP)),
            promptFeedback = null,
            usageMetadata = null
        )
        assertTrue(GeminiCharacterStickerService.extractBitmapOrFailure(thoughtOnlyResponse).isFailure)

        val inlineResponse = GenerateContentResponse(
            candidates = listOf(makeCandidate(listOf(InlineDataPart(pngBytes, "image/png")), FinishReason.STOP)),
            promptFeedback = null,
            usageMetadata = null
        )
        val inlineRes = GeminiCharacterStickerService.extractBitmapOrFailure(inlineResponse)
        assertTrue(inlineRes.isSuccess)
        assertEquals(20, inlineRes.getOrThrow().width)
        assertEquals(14, inlineRes.getOrThrow().height)

        val directBmp = Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888)
        val imagePartResponse = GenerateContentResponse(
            candidates = listOf(makeCandidate(listOf(ImagePart(directBmp)), FinishReason.STOP)),
            promptFeedback = null,
            usageMetadata = null
        )
        val imagePartRes = GeminiCharacterStickerService.extractBitmapOrFailure(imagePartResponse)
        assertTrue(imagePartRes.isSuccess)
        assertEquals(10, imagePartRes.getOrThrow().width)
    }

    @Test
    fun parseRestImageResponse_handlesBlockReasonNoImageMissingPartAndValidInlineData() {
        val b64 = Base64.encodeToString(encodeSamplePngBytes(24, 18), Base64.NO_WRAP)

        val blockedJson = """{"promptFeedback":{"blockReason":"SAFETY"}}"""
        val blockedRes = GeminiCharacterStickerService.parseRestImageResponse(blockedJson)
        assertTrue(blockedRes.isFailure)
        val blockedEx = blockedRes.exceptionOrNull() as AiServiceException
        assertEquals("SAFETY", blockedEx.errorCode)
        assertEquals(AI_UNAVAILABLE_MESSAGE, blockedEx.message)

        val noImageJson = """{"candidates":[{"finishReason":"NO_IMAGE","content":{"parts":[{"text":"blocked"}]}}]}"""
        val noImageRes = GeminiCharacterStickerService.parseRestImageResponse(noImageJson)
        assertTrue(noImageRes.isFailure)
        assertEquals("NO_IMAGE", (noImageRes.exceptionOrNull() as AiServiceException).errorCode)

        val missingPartJson = """{"candidates":[{"finishReason":"STOP","content":{"parts":[{"text":"hello"}]}}]}"""
        val missingRes = GeminiCharacterStickerService.parseRestImageResponse(missingPartJson)
        assertTrue(missingRes.isFailure)
        assertEquals("NO_IMAGE_PART", (missingRes.exceptionOrNull() as AiServiceException).errorCode)

        val validSnakeJson = """{"candidates":[{"finishReason":"STOP","content":{"parts":[{"text":"ok"},{"inline_data":{"mime_type":"image/png","data":"$b64"}}]}}]}"""
        val validSnakeRes = GeminiCharacterStickerService.parseRestImageResponse(validSnakeJson)
        assertTrue(validSnakeRes.isSuccess)
        assertEquals(24, validSnakeRes.getOrThrow().width)
        assertEquals(18, validSnakeRes.getOrThrow().height)

        val validCamelJson = """{"candidates":[{"finishReason":"STOP","content":{"parts":[{"inlineData":{"mimeType":"image/png","data":"$b64"}}]}}]}"""
        val validCamelRes = GeminiCharacterStickerService.parseRestImageResponse(validCamelJson)
        assertTrue(validCamelRes.isSuccess)
        assertEquals(24, validCamelRes.getOrThrow().width)
    }

    @Test
    fun testCenterCropSrcRectPreservesAspectRatioWithoutStretching() {
        val srcRect = GraffitiRenderer.computeCenterCropSrcRect(1000, 1000, 1200f, 900f)
        assertEquals(0, srcRect.left)
        assertEquals(1000, srcRect.right)
        assertEquals(125, srcRect.top)
        assertEquals(875, srcRect.bottom)
    }

    @Test
    fun generateCharacterSticker_fallsBackToRenderAiStickerAndKnocksOutChromaGreen() = runBlocking {
        FirebaseApp.clearInstancesForTest()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            val green = AndroidColor.rgb(0, 255, 0)
            val src = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888).apply {
                eraseColor(green)
            }
            fillRectPixels(src, 12, 12, 28, 28, AndroidColor.rgb(25, 25, 30))
            val pngBytes = ByteArrayOutputStream().use { out ->
                assertTrue(src.compress(Bitmap.CompressFormat.PNG, 100, out))
                out.toByteArray()
            }
            val b64 = Base64.encodeToString(pngBytes, Base64.NO_WRAP)

            var capturedAuth: String? = null
            server.createContext("/api/ai/sticker") { exchange ->
                capturedAuth = exchange.requestHeaders.getFirst("Authorization")
                val body = """{"ok":true,"model":"gemini-3.1-flash-image","mimeType":"image/png","imageBase64":"$b64"}"""
                    .toByteArray(Charsets.UTF_8)
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
            server.start()
            RenderBackendClient.baseUrlOverrideForTest = "http://127.0.0.1:${server.address.port}"
            RenderBackendClient.idTokenProviderOverrideForTest = { "ephemeral-jwt-token" }

            val res = GeminiCharacterStickerService.generateCharacterSticker("Graffiti robot mascot")
            assertTrue("Expected Render fallback sticker success, got: ${res.exceptionOrNull()}", res.isSuccess)
            val bmp = res.getOrThrow()
            assertEquals("Bearer ephemeral-jwt-token", capturedAuth)
            assertTrue(GeminiCharacterStickerService.lastGenerationWasRealAi)
            assertEquals("gemini-3.1-flash-image", GeminiCharacterStickerService.lastSuccessfulModel)
            assertEquals("Corner chroma-green must be knocked out", 0, AndroidColor.alpha(bmp.getPixel(2, 2)))
            assertEquals("Center character must remain opaque", 255, AndroidColor.alpha(bmp.getPixel(20, 20)))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun generateCharacterSticker_and4k_preserveRenderSafetyBlockError422() = runBlocking {
        FirebaseApp.clearInstancesForTest()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            server.createContext("/api/ai/sticker") { exchange ->
                val body = """{"ok":false,"code":"SAFETY","error":"Prompt blocked by AI safety filter (SAFETY)."}"""
                    .toByteArray(Charsets.UTF_8)
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(422, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
            server.createContext("/api/ai/graffiti-art") { exchange ->
                val body = """{"ok":false,"code":"IMAGE_SAFETY","error":"Generation stopped by AI safety filter (IMAGE_SAFETY)."}"""
                    .toByteArray(Charsets.UTF_8)
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(422, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
            server.start()
            RenderBackendClient.baseUrlOverrideForTest = "http://127.0.0.1:${server.address.port}"
            RenderBackendClient.idTokenProviderOverrideForTest = { "ephemeral-jwt-token" }

            val stickerRes = GeminiCharacterStickerService.generateCharacterSticker("blocked prompt")
            assertTrue(stickerRes.isFailure)
            val stickerEx = stickerRes.exceptionOrNull() as? AiServiceException
            assertEquals("SAFETY", stickerEx?.errorCode)
            assertEquals(AI_SAFETY_BLOCKED_MESSAGE, stickerEx?.message)
            assertFalse(GeminiCharacterStickerService.lastGenerationWasRealAi)

            val artRes = GeminiCharacterStickerService.generateGraffitiArt4k("blocked art prompt")
            assertTrue(artRes.isFailure)
            val artEx = artRes.exceptionOrNull() as? AiServiceException
            assertEquals("IMAGE_SAFETY", artEx?.errorCode)
            assertEquals(AI_SAFETY_BLOCKED_MESSAGE, artEx?.message)
            assertFalse(GeminiCharacterStickerService.lastGenerationWasRealAi)
        } finally {
            server.stop(0)
        }
    }
}
