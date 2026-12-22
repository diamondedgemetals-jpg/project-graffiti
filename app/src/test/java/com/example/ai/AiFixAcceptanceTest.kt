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
import com.example.ui.NanoBananaUiState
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
        NanoBananaService.lastGenerationWasRealAi = false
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
    // Acceptance Point 1: NanoBananaService.buildStreetArtPrompt
    // =========================================================================

    @Test
    fun buildStreetArtPrompt_combinesTextStyleCharacterAndWallFraming() {
        val prompt = NanoBananaService.buildStreetArtPrompt(
            userText = "NEON KING",
            styleName = "NYC B-Boy Burner",
            stylePrompt = "Wildstyle chrome arrows on subway tile",
            characterName = "SPRAY_CAN"
        )
        assertTrue(prompt.contains("NEON KING"))
        assertTrue(prompt.contains("NYC B-Boy Burner"))
        assertTrue(prompt.contains("Wildstyle chrome arrows on subway tile"))
        assertTrue(prompt.contains("SPRAY_CAN"))
        assertTrue(prompt.contains("street graffiti piece", ignoreCase = true))
        assertTrue(prompt.contains("wall", ignoreCase = true))
        assertTrue(prompt.contains("high detail", ignoreCase = true))
    }

    @Test
    fun buildStreetArtPrompt_deduplicatesWhenUserTextEqualsStylePromptAndOmitsNoneCharacter() {
        val stylePrompt = "Brooklyn throwie chrome bubble piece"
        val dedupPrompt = NanoBananaService.buildStreetArtPrompt(
            userText = "  $stylePrompt  ",
            styleName = "Brooklyn King",
            stylePrompt = stylePrompt,
            characterName = "NONE"
        )
        val occurrences = Regex(Regex.escape(stylePrompt)).findAll(dedupPrompt).count()
        assertEquals("Style prompt should not be duplicated when userText == stylePrompt", 1, occurrences)
        assertFalse("NONE character should be omitted", dedupPrompt.contains("NONE"))
        assertTrue(dedupPrompt.contains("street graffiti piece", ignoreCase = true))
        assertTrue(dedupPrompt.contains("wall", ignoreCase = true))

        assertEquals("", NanoBananaService.buildStreetArtPrompt("   ", null, "  ", "NONE"))
    }

    // =========================================================================
    // Acceptance Point 2: Response parsers (Firebase AI + BYOK REST)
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
        val noImageRes = NanoBananaService.extractBitmapOrFailure(noImageResponse)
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
        val textOnlyRes = NanoBananaService.extractBitmapOrFailure(textOnlyResponse)
        assertTrue(textOnlyRes.isFailure)
        assertEquals("NO_IMAGE_PART", (textOnlyRes.exceptionOrNull() as AiServiceException).errorCode)

        // 3. Thought-only InlineDataPart -> skipped, fails with NO_IMAGE_PART
        val thoughtOnlyResponse = GenerateContentResponse(
            candidates = listOf(makeCandidate(listOf(makeThoughtInlineDataPart(pngBytes, "image/png")), FinishReason.STOP)),
            promptFeedback = null,
            usageMetadata = null
        )
        val thoughtRes = NanoBananaService.extractBitmapOrFailure(thoughtOnlyResponse)
        assertTrue(thoughtRes.isFailure)

        // 4. Valid InlineDataPart -> Result.success(Bitmap)
        val inlineResponse = GenerateContentResponse(
            candidates = listOf(makeCandidate(listOf(InlineDataPart(pngBytes, "image/png")), FinishReason.STOP)),
            promptFeedback = null,
            usageMetadata = null
        )
        val inlineRes = NanoBananaService.extractBitmapOrFailure(inlineResponse)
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
        val imagePartRes = NanoBananaService.extractBitmapOrFailure(imagePartResponse)
        assertTrue(imagePartRes.isSuccess)
        assertEquals(10, imagePartRes.getOrThrow().width)
    }

    @Test
    fun parseRestImageResponse_handlesBlockReasonNoImageMissingPartAndValidInlineData() {
        val b64 = Base64.encodeToString(encodeSamplePngBytes(24, 18), Base64.NO_WRAP)

        // 1. promptFeedback.blockReason with no candidates
        val blockedJson = """{"promptFeedback":{"blockReason":"SAFETY"}}"""
        val blockedRes = NanoBananaService.parseRestImageResponse(blockedJson)
        assertTrue(blockedRes.isFailure)
        val blockedEx = blockedRes.exceptionOrNull() as AiServiceException
        assertEquals("SAFETY", blockedEx.errorCode)
        assertEquals(AI_UNAVAILABLE_MESSAGE, blockedEx.message)

        // 2. finishReason = "NO_IMAGE"
        val noImageJson = """{"candidates":[{"finishReason":"NO_IMAGE","content":{"parts":[{"text":"blocked"}]}}]}"""
        val noImageRes = NanoBananaService.parseRestImageResponse(noImageJson)
        assertTrue(noImageRes.isFailure)
        assertEquals("NO_IMAGE", (noImageRes.exceptionOrNull() as AiServiceException).errorCode)

        // 3. Missing image part (text only)
        val missingPartJson = """{"candidates":[{"finishReason":"STOP","content":{"parts":[{"text":"hello"}]}}]}"""
        val missingRes = NanoBananaService.parseRestImageResponse(missingPartJson)
        assertTrue(missingRes.isFailure)
        assertEquals("NO_IMAGE_PART", (missingRes.exceptionOrNull() as AiServiceException).errorCode)

        // 4. Valid snake_case inline_data
        val validSnakeJson = """{"candidates":[{"finishReason":"STOP","content":{"parts":[{"text":"ok"},{"inline_data":{"mime_type":"image/png","data":"$b64"}}]}}]}"""
        val validSnakeRes = NanoBananaService.parseRestImageResponse(validSnakeJson)
        assertTrue(validSnakeRes.isSuccess)
        assertEquals(24, validSnakeRes.getOrThrow().width)
        assertEquals(18, validSnakeRes.getOrThrow().height)

        // 5. Valid camelCase inlineData
        val validCamelJson = """{"candidates":[{"finishReason":"STOP","content":{"parts":[{"inlineData":{"mimeType":"image/png","data":"$b64"}}]}}]}"""
        val validCamelRes = NanoBananaService.parseRestImageResponse(validCamelJson)
        assertTrue(validCamelRes.isSuccess)
        assertEquals(24, validCamelRes.getOrThrow().width)
    }

    // =========================================================================
    // Acceptance Point 3: Paid AI failures in GraffitiViewModel never deduct credits
    // =========================================================================

    @Test
    fun paidAiFailuresInViewModel_showUnavailableMessageAndNeverDeductCredits() {
        val vm = createPaidViewModel(credits = 5)
        assertEquals(5, vm.wallet.value.aiCredits)

        // Force offline/unavailable Firebase AI state deterministically so tests do not hit live network
        FirebaseApp.clearInstancesForTest()
        try {
            // 1. generateNanoBananaArt
            vm.generateNanoBananaArt("NEON KING", styleName = "NYC", stylePrompt = "Subway mural", characterName = "SPRAY_CAN")
            waitUntil { vm.nanoBananaUiState.value is NanoBananaUiState.Error && !vm.isAiBusy.value }
            assertEquals(NanoBananaUiState.Error(AI_UNAVAILABLE_MESSAGE), vm.nanoBananaUiState.value)
            assertEquals(5, vm.wallet.value.aiCredits)

            // 2. editNanoBananaArt
            val baseBmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
            vm.editNanoBananaArt(baseBmp, "Add gold crown and drips")
            waitUntil { vm.nanoBananaUiState.value is NanoBananaUiState.Error && !vm.isAiBusy.value }
            assertEquals(NanoBananaUiState.Error(AI_UNAVAILABLE_MESSAGE), vm.nanoBananaUiState.value)
            assertEquals(5, vm.wallet.value.aiCredits)

            // 3. generateCustomCharacterSticker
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
            assertEquals(NanoBananaUiState.Error(AI_UNAVAILABLE_MESSAGE), vm.nanoBananaUiState.value)
            assertEquals(5, vm.wallet.value.aiCredits)

            // 4. generateGeminiDesignWithCap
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

            // 5. suggestGeminiTagsWithCap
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
    // Acceptance Point 4: Blackbook save/load/delete for Nano Banana images
    // =========================================================================

    @Test
    fun blackbookSaveLoadDelete_persistsAndRestoresNanoBananaBitmapAndHandlesMissingFiles() = runBlocking {
        // Verify path-traversal sanitization on SavedGraffiti.extractAiImageFileName()
        val traversalItem = SavedGraffiti.forNanoBananaAi(
            title = "Traversal",
            prompt = "Prompt",
            imageFileName = "../../etc/passwd"
        )
        assertEquals("passwd", traversalItem.extractAiImageFileName())
        assertNull(traversalItem.copy(extraConfigJson = "").extractAiImageFileName())
        assertNull(traversalItem.copy(extraConfigJson = "{bad-json").extractAiImageFileName())

        val vm = createPaidViewModel(credits = 3)
        val sourceBmp = Bitmap.createBitmap(48, 36, Bitmap.Config.ARGB_8888).apply {
            eraseColor(AndroidColor.MAGENTA)
        }

        // 1. Save Nano Banana bitmap to Blackbook
        var saveDone = false
        var saveOk = false
        vm.saveNanoBananaToBlackbook(sourceBmp, "Neon Alley Piece") { ok, _ ->
            saveOk = ok
            saveDone = true
        }
        waitUntil { saveDone }
        assertTrue("saveNanoBananaToBlackbook must succeed for paid user", saveOk)

        val savedList = dao.getAllSaved().first()
        assertEquals(1, savedList.size)
        val aiItem = savedList.first()
        assertEquals(SavedGraffiti.FONT_STYLE_NANO_BANANA_AI, aiItem.fontStyleName)
        val fileName = aiItem.extractAiImageFileName()
        assertNotNull(fileName)

        val storedFile = File(File(context.filesDir, "ai_blackbook"), fileName!!)
        assertTrue("Saved PNG file must exist on disk", storedFile.exists())

        // 2. Load Nano Banana item -> restores Success state and customWallBitmap
        vm.resetNanoBananaState()
        vm.clearCustomWallBitmap()
        vm.loadSaved(aiItem)
        waitUntil { vm.nanoBananaUiState.value is NanoBananaUiState.Success }

        val successState = vm.nanoBananaUiState.value as NanoBananaUiState.Success
        assertEquals(48, successState.bitmap.width)
        assertEquals(36, successState.bitmap.height)
        assertEquals(aiItem.text, successState.prompt)
        assertNotNull("customWallBitmap must be populated after loading AI piece", vm.customWallBitmap.value)

        // 3. Loading a regular Blackbook piece clears customWallBitmap
        val regularItem = SavedGraffiti.fromConfig("Regular Piece", GraffitiConfig(text = "TAG"))
        vm.loadSaved(regularItem)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertNull("customWallBitmap must be cleared when loading a regular piece", vm.customWallBitmap.value)
        assertEquals("TAG", vm.config.value.text)

        // 4. Missing PNG file -> graceful Error state, no crash
        assertTrue(storedFile.delete())
        vm.loadSaved(aiItem)
        waitUntil { vm.nanoBananaUiState.value is NanoBananaUiState.Error }
        assertEquals(
            NanoBananaUiState.Error("Saved artwork image file is unavailable on this device."),
            vm.nanoBananaUiState.value
        )
        assertNull(vm.customWallBitmap.value)

        // 5. Re-create PNG and test deleteSaved deletes both DB row and PNG file
        storedFile.parentFile?.mkdirs()
        storedFile.writeBytes(encodeSamplePngBytes(12, 12))
        assertTrue(storedFile.exists())
        waitUntil { vm.savedCreations.value.any { it.id == aiItem.id } }

        vm.deleteSaved(aiItem.id)
        waitUntil { dao.getAllSaved().valueOrEmpty().isEmpty() && !storedFile.exists() }
        assertFalse("Deleting AI Blackbook item must delete its PNG file", storedFile.exists())
    }

    private fun kotlinx.coroutines.flow.Flow<List<SavedGraffiti>>.valueOrEmpty(): List<SavedGraffiti> =
        runBlocking { first() }
}
