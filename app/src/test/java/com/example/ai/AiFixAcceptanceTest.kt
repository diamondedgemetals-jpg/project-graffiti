package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.os.Looper
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import com.example.billing.EntitlementIntegrityVerifier
import com.example.data.GraffitiRepository
import com.example.data.SavedGraffiti
import com.example.engine.GraffitiRenderer
import com.example.model.GraffitiConfig
import com.example.model.SubscriptionTier
import com.example.model.UserWalletState
import com.example.ui.GraffitiViewModel
import com.example.ui.TestGraffitiDao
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AiFixAcceptanceTest {

    private lateinit var context: Context
    private lateinit var dao: TestGraffitiDao
    private lateinit var repository: GraffitiRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("graffiti_creator_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()

        if (FirebaseApp.getApps(context).isEmpty()) {
            val options = FirebaseOptions.Builder()
                .setApplicationId("1:612681731576:android:9895e0a7901a6daa675a0d")
                .setProjectId("project-graffiti-c3b6d")
                .setApiKey("AIzaSyDbD3mpUBE9GsAMgY6bjW9qIJfIixiiunY")
                .build()
            FirebaseApp.initializeApp(context, options)
        }

        dao = TestGraffitiDao()
        repository = GraffitiRepository(dao, null)
    }

    @After
    fun tearDown() {
        GraffitiRenderer.customBackgroundBitmap = null
        GeminiCharacterStickerService.lastGenerationWasRealAi = false
        GeminiGraffitiService.lastCallWasRealAi = false
        File(context.filesDir, "ai_blackbook").deleteRecursively()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    private fun waitUntil(timeoutMs: Long = 15_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition() && System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    private fun createPaidViewModel(credits: Int = 5): GraffitiViewModel {
        EntitlementIntegrityVerifier.sealWalletStateForTest(
            context,
            UserWalletState(
                tier = SubscriptionTier.FREE,
                aiCredits = credits,
                paidTopUpCredits = credits,
                hasPaidCreditPack = true
            )
        )
        return GraffitiViewModel(repository, context, null)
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

    // =========================================================================
    // Acceptance Point 1: Response parsers (Firebase AI + BYOK REST)
    // =========================================================================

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

        // 1. FinishReason.NO_IMAGE -> failure with errorCode = "NO_IMAGE"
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

        // 2. Missing image part (text only) -> failure with errorCode = "NO_IMAGE_PART"
        val textOnlyResponse = GenerateContentResponse(
            candidates = listOf(makeCandidate(listOf(TextPart("Just text")), FinishReason.STOP)),
            promptFeedback = null,
            usageMetadata = null
        )
        val textOnlyRes = GeminiCharacterStickerService.extractBitmapOrFailure(textOnlyResponse)
        assertTrue(textOnlyRes.isFailure)
        assertEquals("NO_IMAGE_PART", (textOnlyRes.exceptionOrNull() as AiServiceException).errorCode)

        // 3. Thought-only InlineDataPart -> skipped, fails with NO_IMAGE_PART
        val thoughtOnlyResponse = GenerateContentResponse(
            candidates = listOf(makeCandidate(listOf(makeThoughtInlineDataPart(pngBytes, "image/png")), FinishReason.STOP)),
            promptFeedback = null,
            usageMetadata = null
        )
        val thoughtRes = GeminiCharacterStickerService.extractBitmapOrFailure(thoughtOnlyResponse)
        assertTrue(thoughtRes.isFailure)

        // 4. Valid InlineDataPart -> Result.success(Bitmap)
        val inlineResponse = GenerateContentResponse(
            candidates = listOf(makeCandidate(listOf(InlineDataPart(pngBytes, "image/png")), FinishReason.STOP)),
            promptFeedback = null,
            usageMetadata = null
        )
        val inlineRes = GeminiCharacterStickerService.extractBitmapOrFailure(inlineResponse)
        assertTrue(inlineRes.isSuccess)
        assertEquals(20, inlineRes.getOrThrow().width)
        assertEquals(14, inlineRes.getOrThrow().height)

        // 5. Valid ImagePart -> Result.success(Bitmap)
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

        // 1. promptFeedback.blockReason with no candidates
        val blockedJson = """{"promptFeedback":{"blockReason":"SAFETY"}}"""
        val blockedRes = GeminiCharacterStickerService.parseRestImageResponse(blockedJson)
        assertTrue(blockedRes.isFailure)
        val blockedEx = blockedRes.exceptionOrNull() as AiServiceException
        assertEquals("SAFETY", blockedEx.errorCode)
        assertEquals(AI_UNAVAILABLE_MESSAGE, blockedEx.message)

        // 2. finishReason = "NO_IMAGE"
        val noImageJson = """{"candidates":[{"finishReason":"NO_IMAGE","content":{"parts":[{"text":"blocked"}]}}]}"""
        val noImageRes = GeminiCharacterStickerService.parseRestImageResponse(noImageJson)
        assertTrue(noImageRes.isFailure)
        assertEquals("NO_IMAGE", (noImageRes.exceptionOrNull() as AiServiceException).errorCode)

        // 3. Missing image part (text only)
        val missingPartJson = """{"candidates":[{"finishReason":"STOP","content":{"parts":[{"text":"hello"}]}}]}"""
        val missingRes = GeminiCharacterStickerService.parseRestImageResponse(missingPartJson)
        assertTrue(missingRes.isFailure)
        assertEquals("NO_IMAGE_PART", (missingRes.exceptionOrNull() as AiServiceException).errorCode)

        // 4. Valid snake_case inline_data
        val validSnakeJson = """{"candidates":[{"finishReason":"STOP","content":{"parts":[{"text":"ok"},{"inline_data":{"mime_type":"image/png","data":"$b64"}}]}}]}"""
        val validSnakeRes = GeminiCharacterStickerService.parseRestImageResponse(validSnakeJson)
        assertTrue(validSnakeRes.isSuccess)
        assertEquals(24, validSnakeRes.getOrThrow().width)
        assertEquals(18, validSnakeRes.getOrThrow().height)

        // 5. Valid camelCase inlineData
        val validCamelJson = """{"candidates":[{"finishReason":"STOP","content":{"parts":[{"inlineData":{"mimeType":"image/png","data":"$b64"}}]}}]}"""
        val validCamelRes = GeminiCharacterStickerService.parseRestImageResponse(validCamelJson)
        assertTrue(validCamelRes.isSuccess)
        assertEquals(24, validCamelRes.getOrThrow().width)
    }

    // =========================================================================
    // Acceptance Point 2: Paid AI failures in GraffitiViewModel never deduct credits
    // =========================================================================

    @Test
    fun paidAiFailuresInViewModel_showUnavailableMessageAndNeverDeductCredits() {
        val vm = createPaidViewModel(credits = 5)
        assertEquals(5, vm.wallet.value.aiCredits)

        // Force offline/unavailable Firebase AI state deterministically so tests do not hit live network
        FirebaseApp.clearInstancesForTest()
        try {
            // 1. generateCustomCharacterSticker
            var charDone = false
            var charOk = true
            var charMsg = ""
            vm.generateCustomCharacterSticker("cyber alley rat") { ok, msg ->
                charOk = ok
                charMsg = msg
                charDone = true
            }
            waitUntil { charDone }
            assertFalse(charOk)
            assertEquals(AI_UNAVAILABLE_MESSAGE, charMsg)
            assertEquals(5, vm.wallet.value.aiCredits)

            // 2. generateGeminiDesignWithCap
            var designDone = false
            var designOut: GeminiGraffitiDesign? = GeminiGraffitiService.generateHeuristicDesign("seed", GraffitiConfig())
            var designErr = ""
            vm.generateGeminiDesignWithCap("toxic neon wholecar", onError = { designErr = it }) { d ->
                designOut = d
                designDone = true
            }
            waitUntil { designDone }
            assertNull(designOut)
            assertEquals(AI_UNAVAILABLE_MESSAGE, designErr)
            assertEquals(5, vm.wallet.value.aiCredits)

            // 3. suggestGeminiTagsWithCap
            var tagsDone = false
            var tagsOut: List<String> = listOf("DUMMY")
            var tagsErr = ""
            vm.suggestGeminiTagsWithCap("subway", onError = { tagsErr = it }) { tags ->
                tagsOut = tags
                tagsDone = true
            }
            waitUntil { tagsDone }
            assertTrue(tagsOut.isEmpty())
            assertEquals(AI_UNAVAILABLE_MESSAGE, tagsErr)
            assertEquals(5, vm.wallet.value.aiCredits)
            assertEquals(0, vm.wallet.value.totalGenerationsUsed)
        } finally {
            setUp()
        }
    }

    // =========================================================================
    // Acceptance Point 3: Blackbook save/load/delete & legacy AI image sanitization
    // =========================================================================

    @Test
    fun blackbookSaveLoadDelete_persistsAndRestoresPiecesAndCleansUpLegacyAiFiles() = runBlocking {
        // Verify path-traversal sanitization on SavedGraffiti.extractAiImageFileName()
        val traversalItem = SavedGraffiti.fromConfig("Traversal", GraffitiConfig(text = "Prompt")).copy(
            extraConfigJson = """{"${SavedGraffiti.EXTRA_KEY_AI_IMAGE_FILE_NAME}":"../../etc/passwd"}"""
        )
        assertEquals("passwd", traversalItem.extractAiImageFileName())
        assertNull(traversalItem.copy(extraConfigJson = "").extractAiImageFileName())
        assertNull(traversalItem.copy(extraConfigJson = "{bad-json").extractAiImageFileName())

        val vm = createPaidViewModel(credits = 3)

        // 1. Seed a legacy saved AI artwork PNG on disk + DB row and verify load/delete cleanup
        val legacyDir = File(context.filesDir, "ai_blackbook").apply { mkdirs() }
        val legacyFile = File(legacyDir, "legacy_ai_art.png")
        legacyFile.writeBytes(encodeSamplePngBytes(48, 36))
        val legacyId = dao.insertGraffiti(
            SavedGraffiti.fromConfig("Legacy AI Piece", GraffitiConfig(text = "LEGACY")).copy(
                extraConfigJson = """{"${SavedGraffiti.EXTRA_KEY_AI_IMAGE_FILE_NAME}":"legacy_ai_art.png"}"""
            )
        )
        waitUntil { vm.savedCreations.value.any { it.id == legacyId } }
        val legacyItem = vm.savedCreations.value.first { it.id == legacyId }

        vm.clearCustomWallBitmap()
        vm.loadSaved(legacyItem)
        waitUntil { vm.customWallBitmap.value != null }
        assertEquals(48, vm.customWallBitmap.value!!.width)
        assertEquals(36, vm.customWallBitmap.value!!.height)

        // 2. Loading a regular Blackbook piece clears customWallBitmap
        val regularItem = SavedGraffiti.fromConfig("Regular Piece", GraffitiConfig(text = "TAG"))
        vm.loadSaved(regularItem)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertNull("customWallBitmap must be cleared when loading a regular piece", vm.customWallBitmap.value)
        assertEquals("TAG", vm.config.value.text)

        // 3. Missing PNG file -> clears customWallBitmap gracefully, no crash
        assertTrue(legacyFile.delete())
        vm.applyCustomWallBitmap(Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888))
        vm.loadSaved(legacyItem)
        waitUntil { vm.customWallBitmap.value == null }
        assertNull(vm.customWallBitmap.value)

        // 4. Re-create PNG and test deleteSaved deletes both DB row and PNG file
        legacyFile.writeBytes(encodeSamplePngBytes(12, 12))
        assertTrue(legacyFile.exists())
        vm.deleteSaved(legacyItem.id)
        waitUntil { dao.getAllSaved().valueOrEmpty().isEmpty() && !legacyFile.exists() }
        assertFalse("Deleting legacy AI Blackbook item must delete its PNG file", legacyFile.exists())
    }

    private fun kotlinx.coroutines.flow.Flow<List<SavedGraffiti>>.valueOrEmpty(): List<SavedGraffiti> =
        runBlocking { first() }
}
