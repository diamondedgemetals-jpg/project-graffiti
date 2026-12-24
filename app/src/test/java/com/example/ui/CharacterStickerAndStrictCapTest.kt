package com.example.ui

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.ads.RewardedAdManager
import com.example.ai.AI_UNAVAILABLE_MESSAGE
import com.example.ai.GeminiCharacterStickerService
import com.example.ai.GeminiGraffitiService
import com.example.billing.EntitlementIntegrityVerifier
import com.example.data.GraffitiDatabase
import com.example.data.GraffitiRepository
import com.example.data.SavedGraffiti
import com.example.data.TokenMonitoringService
import com.example.engine.CharacterBitmapStore
import com.example.engine.GraffitiRenderer
import com.example.engine.StickerFormat
import com.example.model.BrushType
import com.example.model.CanvasItemType
import com.example.model.DrawPoint
import com.example.model.DraggableCanvasItem
import com.example.model.DripDrop
import com.example.model.FreehandStroke
import com.example.model.GraffitiConfig
import com.example.model.GraffitiPalettes
import com.example.model.MascotCharacter
import com.example.model.MascotPosition
import com.example.model.PlayStoreSkus
import com.example.model.StreetStencil
import com.example.model.SubscriptionTier
import com.example.model.UserWalletState
import com.example.model.WallType
import com.example.model.applySkuPurchase
import com.example.ui.components.ExportBottomSheet
import com.example.ui.components.GeminiGraffitiAiCard
import com.example.ui.components.GraffitiCanvas
import com.example.ui.components.WildstyleStudioPage
import kotlinx.coroutines.runBlocking
import java.util.concurrent.atomic.AtomicInteger
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class CharacterStickerAndStrictCapTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var dao: TestGraffitiDao
    private lateinit var repository: GraffitiRepository
    private lateinit var viewModel: GraffitiViewModel

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("graffiti_creator_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        CharacterBitmapStore.clearMemory()

        if (com.google.firebase.FirebaseApp.getApps(context).isEmpty()) {
            val options = com.google.firebase.FirebaseOptions.Builder()
                .setApplicationId("1:612681731576:android:9895e0a7901a6daa675a0d")
                .setProjectId("project-graffiti-c3b6d")
                .setApiKey("AIzaSyDbD3mpUBE9GsAMgY6bjW9qIJfIixiiunY")
                .build()
            com.google.firebase.FirebaseApp.initializeApp(context, options)
        }

        dao = TestGraffitiDao()
        repository = GraffitiRepository(dao, null)
        viewModel = GraffitiViewModel(repository, context, null)
    }

    @After
    fun tearDown() {
        RewardedAdManager.resetForTest()
        TokenMonitoringService.resetForTest(context)
        GraffitiRenderer.customBackgroundBitmap = null
        CharacterBitmapStore.clearMemory()
        GeminiCharacterStickerService.lastGenerationWasRealAi = false
        GeminiGraffitiService.lastCallWasRealAi = false
        Snapshot.sendApplyNotifications()
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
    }

    private fun waitUntil(timeoutMs: Long = 45_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition() && System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(25)
        }
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
    }

    @Test
    fun testGenerateCharacterStickerFailsWithoutSilentFallbackAndResetsRealAiFlag() = runBlocking {
        GeminiCharacterStickerService.lastGenerationWasRealAi = true

        val res = GeminiCharacterStickerService.generateCharacterSticker(
            characterPrompt = "I want a rifle bullet with legs, cartoon-like, with a bandana on",
            onSprayCan = true,
            customApiKey = "short_key"
        )
        assertTrue("Offline/invalid character sticker call must fail rather than falling back", res.isFailure)
        assertEquals(AI_UNAVAILABLE_MESSAGE, res.exceptionOrNull()?.message)
        assertFalse(
            "Failed character sticker generation must reset lastGenerationWasRealAi = false",
            GeminiCharacterStickerService.lastGenerationWasRealAi
        )
    }

    @Test
    fun testKnockoutSolidBackgroundPreservesInteriorWhitesAndZeroesBorderWhite() {
        val src = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888).apply {
            eraseColor(AndroidColor.WHITE)
        }
        val c = Canvas(src)
        val blackPaint = Paint().apply {
            color = AndroidColor.BLACK
            style = Paint.Style.STROKE
            strokeWidth = 6f
        }
        c.drawRect(25f, 25f, 75f, 75f, blackPaint)

        val knocked = GeminiCharacterStickerService.knockoutSolidBackgroundToTransparent(src)
        assertEquals("Exterior corner (0,0) white must become transparent", 0, AndroidColor.alpha(knocked.getPixel(0, 0)))
        assertEquals("Exterior border (10,10) must become transparent", 0, AndroidColor.alpha(knocked.getPixel(10, 10)))
        assertEquals("Interior enclosed white (50,50) must remain opaque", 255, AndroidColor.alpha(knocked.getPixel(50, 50)))
        assertEquals("Black outline (25,50) must remain opaque", 255, AndroidColor.alpha(knocked.getPixel(25, 50)))
    }

    private fun createPaidViewModelWithCredits(credits: Int = 3): GraffitiViewModel {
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

    @Test
    fun testShowRewardedAdBlocksNonPayingUsersBeforeAnyPurchase() {
        RewardedAdManager.isDebugOverrideForTest = true
        RewardedAdManager.testShowOverride = { _, onRewardEarned, _, _ ->
            onRewardEarned()
        }
        val controller = Robolectric.buildActivity(Activity::class.java).create()
        val activity = controller.get()
        try {
            assertEquals(SubscriptionTier.FREE, viewModel.wallet.value.tier)
            assertEquals(0, viewModel.wallet.value.aiCredits)
            assertFalse(viewModel.hasPaidAccess.value)
            assertFalse(viewModel.isAdFree.value)

            var unavailableMsg: String? = null
            var granted = false
            viewModel.showRewardedAd(
                activity = activity,
                onRewardGranted = { granted = true },
                onUnavailable = { unavailableMsg = it }
            )
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

            assertTrue("R5: Free ad-supported user must earn +1 free spray can token", granted)
            assertNull(unavailableMsg)
            assertEquals(1, viewModel.wallet.value.freeTokens)
            assertEquals(1, viewModel.wallet.value.aiCredits)
            assertEquals(0, viewModel.wallet.value.paidTopUpCredits)
            assertFalse("Rewarded ad token must NOT grant hasPaidAccess", viewModel.hasPaidAccess.value)
            assertFalse("Rewarded ad token must NOT unlock Blackbook save", viewModel.canSaveToBlackbook())
            assertFalse("Rewarded ad token must NOT remove ads", viewModel.isAdFree.value)
        } finally {
            RewardedAdManager.resetForTest()
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun testNonPayingBlockedAndPaidCreditDeductionPlusByokAndRefill() {
        // Non-paying install starts at 0 credits and is blocked on all AI endpoints
        assertEquals(0, viewModel.wallet.value.aiCredits)
        assertFalse(viewModel.hasPaidAccess.value)

        var nonPayingBlockedChar = false
        var nonPayingCharOk = true
        viewModel.generateCustomCharacterSticker(
            prompt = "rifle bullet with legs",
            onOutOfCredits = { nonPayingBlockedChar = true },
            onComplete = { ok, _ -> nonPayingCharOk = ok }
        )
        assertTrue(nonPayingBlockedChar)
        assertFalse(nonPayingCharOk)

        var nonPayingBlockedDesign = false
        viewModel.generateGeminiDesignWithCap("Toxic neon", onOutOfCredits = { nonPayingBlockedDesign = true }) {}
        assertTrue(nonPayingBlockedDesign)

        var nonPayingBlockedTags = false
        viewModel.suggestGeminiTagsWithCap("NYC", onOutOfCredits = { nonPayingBlockedTags = true }) {}
        assertTrue(nonPayingBlockedTags)

        // Seed paid credit-pack access with 3 credits: offline AI failures MUST NOT deduct credits
        val paidVm = createPaidViewModelWithCredits(3)
        assertTrue(paidVm.hasPaidAccess.value)
        assertEquals(3, paidVm.wallet.value.aiCredits)

        com.google.firebase.FirebaseApp.clearInstancesForTest()
        try {
            // 1. Custom character sticker fails offline without deducting credit (remains 3)
            var charDone = false
            var charSuccess = true
            var charMsg = ""
            paidVm.generateCustomCharacterSticker(
                prompt = "rifle bullet with legs and bandana",
                onSprayCan = true,
                applyToPiece = true
            ) { ok, msg ->
                charSuccess = ok
                charMsg = msg
                charDone = true
            }
            waitUntil { charDone }
            assertFalse("Offline character sticker generation must fail", charSuccess)
            assertEquals(AI_UNAVAILABLE_MESSAGE, charMsg)
            assertEquals(3, paidVm.wallet.value.aiCredits)
            assertEquals(0, paidVm.wallet.value.totalGenerationsUsed)

            // 2. Gemini AI design fails offline without deducting credit (remains 3)
            var designDone = false
            var designApplied = true
            var designErr = ""
            paidVm.generateGeminiDesignWithCap(
                prompt = "Toxic neon street piece",
                onError = { designErr = it }
            ) { design ->
                designApplied = design != null
                designDone = true
            }
            waitUntil { designDone }
            assertFalse(designApplied)
            assertEquals(AI_UNAVAILABLE_MESSAGE, designErr)
            assertEquals(3, paidVm.wallet.value.aiCredits)

            // 3. Gemini AI tags fails offline without deducting credit (remains 3)
            var tagsDone = false
            var tagsCount = -1
            var tagsErr = ""
            paidVm.suggestGeminiTagsWithCap(
                theme = "NYC Subway",
                onError = { tagsErr = it }
            ) { tags ->
                tagsCount = tags.size
                tagsDone = true
            }
            waitUntil { tagsDone }
            assertEquals(0, tagsCount)
            assertEquals(AI_UNAVAILABLE_MESSAGE, tagsErr)
            assertEquals(3, paidVm.wallet.value.aiCredits)
        } finally {
            setUp()
        }

        // Simulate 3 successful generations deducting 3 -> 2 -> 1 -> 0
        paidVm.recordAiGenerationUsed()
        assertEquals(2, paidVm.wallet.value.aiCredits)
        paidVm.recordAiGenerationUsed()
        assertEquals(1, paidVm.wallet.value.aiCredits)
        paidVm.recordAiGenerationUsed()
        assertEquals(0, paidVm.wallet.value.aiCredits)

        // 4th attempt MUST be blocked across all AI paths
        var blockedChar = false
        var blockedCharOk = true
        paidVm.generateCustomCharacterSticker(
            prompt = "cyber skull",
            onOutOfCredits = { blockedChar = true },
            onComplete = { ok, _ -> blockedCharOk = ok }
        )
        assertTrue("4th character sticker must trigger out-of-credits callback", blockedChar)
        assertFalse(blockedCharOk)

        var blockedGemini = false
        paidVm.generateGeminiDesignWithCap(
            prompt = "cyber piece",
            onOutOfCredits = { blockedGemini = true }
        ) {}
        assertTrue("4th Gemini design must trigger out-of-credits callback", blockedGemini)

        var blockedTags = false
        paidVm.suggestGeminiTagsWithCap(
            theme = "cyber",
            onOutOfCredits = { blockedTags = true }
        ) {}
        assertTrue("4th Gemini tag call must trigger out-of-credits callback", blockedTags)

        // Paid refill restores synthesis
        val refilled = applySkuPurchase(paidVm.wallet.value, PlayStoreSkus.REFILL_50.skuId)
        assertEquals(50, refilled.aiCredits)

        // VIP + BYOK allows synthesis attempt with 0 remaining credits and never goes negative on failure
        paidVm.setSubscriptionTier(SubscriptionTier.ALL_CITY_LEGEND_ANNUAL)
        paidVm.setCustomGeminiApiKey("AIzaSyValidPersonalKeyLengthOver20Chars")
        assertTrue(paidVm.wallet.value.canUseByok)
        assertEquals(0, paidVm.wallet.value.aiCredits)

        var byokDone = false
        var byokDesignOk = true
        var byokErr = ""
        paidVm.generateGeminiDesignWithCap("Wildstyle crown", onError = { byokErr = it }) { d ->
            byokDesignOk = d != null
            byokDone = true
        }
        waitUntil { byokDone }
        assertFalse("Offline BYOK call fails cleanly with unavailable message", byokDesignOk)
        assertEquals(AI_UNAVAILABLE_MESSAGE, byokErr)
        assertEquals(0, paidVm.wallet.value.aiCredits)
    }

    @Test
    fun testCharacterBitmapStoreDiskPersistenceAndClearVinylExport() {
        val stickerBmp = Bitmap.createBitmap(80, 80, Bitmap.Config.ARGB_8888).apply {
            eraseColor(AndroidColor.MAGENTA)
        }
        CharacterBitmapStore.put(context, "disk_char_1", stickerBmp)
        CharacterBitmapStore.clearMemory()

        val reloaded = CharacterBitmapStore.get(context, "disk_char_1")
        assertNotNull("CharacterBitmapStore must reload PNG from filesDir", reloaded)
        assertEquals(80, reloaded!!.width)

        val cfg = GraffitiConfig(
            text = "CREW",
            customItems = listOf(
                DraggableCanvasItem(
                    id = "c1",
                    type = CanvasItemType.CUSTOM_CHARACTER,
                    normX = 0.65f,
                    normY = 0.55f,
                    scale = 1.4f,
                    customCharacterId = "disk_char_1"
                )
            )
        )
        val clearVinyl = GraffitiRenderer.createFormattedStickerBitmap(cfg, context, StickerFormat.CLEAR_VINYL)
        assertEquals(0, AndroidColor.alpha(clearVinyl.getPixel(0, 0)))
        val cx = (clearVinyl.width * 0.65f).toInt()
        val cy = (clearVinyl.height * 0.55f).toInt()
        assertTrue("CUSTOM_CHARACTER must render onto CLEAR_VINYL", AndroidColor.alpha(clearVinyl.getPixel(cx, cy)) > 0)
    }

    @Test
    fun testSavedGraffitiExtraConfigJsonRoundTripAndMalformedFallback() {
        val original = GraffitiConfig(
            text = "WILD",
            mascot = MascotCharacter.MECH_BOT,
            mascotPosition = MascotPosition.LEFT,
            masterStyleId = "subway_mta_steel",
            isVerticalLayout = true,
            letterNormX = 0.38f,
            letterNormY = 0.62f,
            mascotNormX = 0.77f,
            mascotNormY = 0.29f,
            letterScale = 1.55f,
            mascotScale = 1.35f,
            customItems = listOf(
                DraggableCanvasItem(
                    id = "char_item_9",
                    type = CanvasItemType.CUSTOM_CHARACTER,
                    normX = 0.72f,
                    normY = 0.54f,
                    scale = 1.25f,
                    tagText = "bullet bandana",
                    customCharacterId = "char_9"
                ),
                DraggableCanvasItem(
                    id = "stencil_1",
                    type = CanvasItemType.STENCIL,
                    normX = 0.2f,
                    normY = 0.25f,
                    scale = 1.1f,
                    stencil = StreetStencil.CROWN
                )
            ),
            freehandStrokes = listOf(
                FreehandStroke(
                    brushType = BrushType.DRIP,
                    color = AndroidColor.CYAN,
                    strokeWidth = 28f,
                    points = listOf(DrawPoint(10f, 20f), DrawPoint(50f, 80f)),
                    drips = listOf(DripDrop(50f, 80f, 35f, 4f, AndroidColor.CYAN))
                )
            )
        )

        val entity = SavedGraffiti.fromConfig("My Piece", original)
        assertTrue(entity.extraConfigJson.isNotBlank())
        val restored = entity.toConfig()

        assertEquals(original.mascot, restored.mascot)
        assertEquals(original.mascotPosition, restored.mascotPosition)
        assertEquals(original.masterStyleId, restored.masterStyleId)
        assertEquals(original.isVerticalLayout, restored.isVerticalLayout)
        assertEquals(original.letterNormX, restored.letterNormX, 0.001f)
        assertEquals(original.letterNormY, restored.letterNormY, 0.001f)
        assertEquals(original.mascotNormX!!, restored.mascotNormX!!, 0.001f)
        assertEquals(original.mascotNormY!!, restored.mascotNormY!!, 0.001f)
        assertEquals(original.letterScale, restored.letterScale, 0.001f)
        assertEquals(original.mascotScale, restored.mascotScale, 0.001f)
        assertEquals(2, restored.customItems.size)
        assertEquals(CanvasItemType.CUSTOM_CHARACTER, restored.customItems[0].type)
        assertEquals("char_9", restored.customItems[0].customCharacterId)
        assertEquals(1, restored.freehandStrokes.size)
        assertEquals(2, restored.freehandStrokes[0].points.size)

        val malformed = entity.copy(extraConfigJson = "{not-valid-json")
        val fallbackConfig = malformed.toConfig()
        assertEquals("WILD", fallbackConfig.text)
    }

    @Test
    fun testSetMascotPositionClearsCustomDragCoordsAndLetterScaleEnlargesRender() {
        viewModel.updateConfig(
            GraffitiConfig(
                text = "TAG",
                mascot = MascotCharacter.ALLEY_RAT,
                mascotPosition = MascotPosition.RIGHT,
                mascotNormX = 0.80f,
                mascotNormY = 0.25f
            )
        )
        viewModel.setMascotPosition(MascotPosition.LEFT)
        assertEquals(MascotPosition.LEFT, viewModel.config.value.mascotPosition)
        assertNull(viewModel.config.value.mascotNormX)
        assertNull(viewModel.config.value.mascotNormY)

        val transparentIdx = GraffitiPalettes.WALLS.indexOfFirst { it.type == WallType.TRANSPARENT }
        val baseCfg = GraffitiConfig(
            text = "TAG",
            wallIndex = transparentIdx,
            splats = false,
            drips = false,
            highlights = false,
            mascot = MascotCharacter.NONE,
            letterScale = 1.0f
        )
        val scaledCfg = baseCfg.copy(letterScale = 1.9f)

        val baseBmp = GraffitiRenderer.createBitmap(baseCfg, 600, 400, isTransparent = true, context = context)
        val scaledBmp = GraffitiRenderer.createBitmap(scaledCfg, 600, 400, isTransparent = true, context = context)

        fun opaqueSpanWidth(bmp: Bitmap): Int {
            var minX = bmp.width
            var maxX = -1
            for (y in 0 until bmp.height step 2) {
                for (x in 0 until bmp.width step 2) {
                    if (AndroidColor.alpha(bmp.getPixel(x, y)) > 20) {
                        if (x < minX) minX = x
                        if (x > maxX) maxX = x
                    }
                }
            }
            return (maxX - minX).coerceAtLeast(0)
        }

        val baseSpan = opaqueSpanWidth(baseBmp)
        val scaledSpan = opaqueSpanWidth(scaledBmp)
        assertTrue("Scaled lettering ($scaledSpan) must be wider than 1x ($baseSpan)", scaledSpan > baseSpan + 40)
    }

    @Test
    @Config(qualifiers = "w412dp-h915dp-port-xhdpi")
    fun testWildstyleStudioPageWallChipAndTagInputMinHeight() {
        var latestConfig = GraffitiConfig(text = "TEST")
        composeTestRule.setContent {
            WildstyleStudioPage(
                config = latestConfig,
                isProSubscribed = false,
                presetTags = listOf("TEST", "KING"),
                onUpdateConfig = { latestConfig = it },
                onRandomize = {},
                onReshuffleSplats = {},
                onSaveRequested = {},
                onSavePdfRequested = {},
                onSaveBlackbookRequested = {},
                onShareRequested = {},
                onRequirePro = {}
            )
        }

        composeTestRule.onNodeWithTag("wildstyle_tag_input")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(56.dp)

        composeTestRule.onNodeWithTag("btn_wildstyle_toggle_drawer").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("GRAFFITI FONTS & LETTER STYLES").performScrollTo()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("wildstyle_wall_chip_RED_BRICK")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()

        val expectedWallIdx = GraffitiPalettes.WALLS.indexOfFirst { it.type == WallType.RED_BRICK }
        assertEquals(expectedWallIdx, latestConfig.wallIndex)
    }

    @Test
    fun testExportBottomSheetShareClearStickerButton() {
        var sharedFormat: StickerFormat? = null
        composeTestRule.setContent {
            ExportBottomSheet(
                onDismiss = {},
                onSaveToGallery = {},
                onSaveToPdf = {},
                onShare = {},
                onSharePdf = {},
                onSaveToBlackbook = {},
                onShareStickerFormat = { sharedFormat = it },
                isProSubscribed = true
            )
        }

        composeTestRule.onNodeWithTag("export_share_sticker_format")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()

        composeTestRule.waitForIdle()
        assertEquals(StickerFormat.CLEAR_VINYL, sharedFormat)
    }

    @Test
    @Config(qualifiers = "w412dp-h915dp-port-xhdpi")
    fun testMascotScaleAndGraffitiCanvasSelectionPillControls() {
        // 1. Verify mascotScale > 1f enlarges rendered mascot without modifying MascotRenderer
        val transparentIdx = GraffitiPalettes.WALLS.indexOfFirst { it.type == WallType.TRANSPARENT }
        val baseMascotCfg = GraffitiConfig(
            text = "A",
            wallIndex = transparentIdx,
            splats = false,
            drips = false,
            highlights = false,
            mascot = MascotCharacter.ALLEY_RAT,
            mascotPosition = MascotPosition.RIGHT,
            mascotScale = 1.0f
        )
        val largeMascotCfg = baseMascotCfg.copy(mascotScale = 1.85f)
        val bmp1 = GraffitiRenderer.createBitmap(baseMascotCfg, 600, 400, isTransparent = true, context = context)
        val bmp2 = GraffitiRenderer.createBitmap(largeMascotCfg, 600, 400, isTransparent = true, context = context)

        fun countOpaquePixels(bmp: Bitmap): Int {
            var count = 0
            for (y in 0 until bmp.height step 3) {
                for (x in 0 until bmp.width step 3) {
                    if (AndroidColor.alpha(bmp.getPixel(x, y)) > 20) count++
                }
            }
            return count
        }
        assertTrue(
            "Scaled mascot (1.85x) must cover more opaque pixels than 1.0x",
            countOpaquePixels(bmp2) > countOpaquePixels(bmp1)
        )

        // 2. Verify GraffitiCanvas tap-to-select reveals floating pill + scale up + delete
        var latestConfig = GraffitiConfig(
            text = "TAG",
            customItems = listOf(
                DraggableCanvasItem(
                    id = "stencil_tap_1",
                    type = CanvasItemType.STENCIL,
                    normX = 0.5f,
                    normY = 0.5f,
                    scale = 1.0f,
                    stencil = StreetStencil.CROWN
                )
            )
        )
        composeTestRule.setContent {
            var cfgState by remember { mutableStateOf(latestConfig) }
            GraffitiCanvas(
                config = cfgState,
                onRandomize = {},
                onReshuffleSplats = {},
                onUpdateConfig = {
                    cfgState = it
                    latestConfig = it
                }
            )
        }

        // Tap center (0.5f, 0.5f) where stencil_tap_1 sits
        composeTestRule.onNodeWithTag("graffiti_canvas").performTouchInput {
            click(Offset(width * 0.5f, height * 0.5f))
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("canvas_selection_pill").assertIsDisplayed()
        composeTestRule.onNodeWithTag("canvas_selected_scale_up").performClick()
        composeTestRule.waitForIdle()
        assertEquals(1.15f, latestConfig.customItems.first().scale, 0.01f)

        composeTestRule.onNodeWithTag("canvas_selected_delete").performClick()
        composeTestRule.waitForIdle()
        assertTrue(latestConfig.customItems.isEmpty())
    }

    @Test
    fun testConcurrentRapidTapStrictCapToctouAllowsOnlyOneSuccess() {
        EntitlementIntegrityVerifier.sealWalletStateForTest(
            context,
            UserWalletState(
                tier = SubscriptionTier.FREE,
                aiCredits = 1,
                paidTopUpCredits = 1,
                hasPaidCreditPack = true
            )
        )

        val cappedVm = GraffitiViewModel(repository, context, null)
        assertEquals(SubscriptionTier.FREE, cappedVm.wallet.value.tier)
        assertTrue(cappedVm.hasPaidAccess.value)
        assertEquals(1, cappedVm.wallet.value.aiCredits)
        assertEquals(0, cappedVm.wallet.value.totalGenerationsUsed)
        assertFalse(cappedVm.wallet.value.canUseByok)

        val completedCount = AtomicInteger(0)
        val successCount = AtomicInteger(0)
        val blockedCount = AtomicInteger(0)

        com.google.firebase.FirebaseApp.clearInstancesForTest()
        try {
            // Fire all 3 AI endpoints back-to-back concurrently on 1 remaining credit
            cappedVm.generateCustomCharacterSticker(
                prompt = "rifle bullet with legs and bandana",
                onSprayCan = true,
                applyToPiece = true,
                onOutOfCredits = { blockedCount.incrementAndGet() },
                onComplete = { ok, _ ->
                    if (ok) successCount.incrementAndGet()
                    completedCount.incrementAndGet()
                }
            )
            cappedVm.generateGeminiDesignWithCap(
                prompt = "Neon subway wildstyle",
                onOutOfCredits = { blockedCount.incrementAndGet() },
                onResult = { design ->
                    if (design != null) successCount.incrementAndGet()
                    completedCount.incrementAndGet()
                }
            )
            cappedVm.suggestGeminiTagsWithCap(
                theme = "NYC subway burner",
                onOutOfCredits = { blockedCount.incrementAndGet() },
                onResult = { tags ->
                    if (tags.isNotEmpty()) successCount.incrementAndGet()
                    completedCount.incrementAndGet()
                }
            )

            waitUntil { completedCount.get() == 3 }
        } finally {
            if (com.google.firebase.FirebaseApp.getApps(context).isEmpty()) {
                val options = com.google.firebase.FirebaseOptions.Builder()
                    .setApplicationId("1:612681731576:android:9895e0a7901a6daa675a0d")
                    .setProjectId("project-graffiti-c3b6d")
                    .setApiKey("AIzaSyDbD3mpUBE9GsAMgY6bjW9qIJfIixiiunY")
                    .build()
                com.google.firebase.FirebaseApp.initializeApp(context, options)
            }
        }

        assertEquals("Offline concurrent call must not succeed via fallback", 0, successCount.get())
        assertEquals("Exactly 2 concurrent AI calls must be blocked via onOutOfCredits", 2, blockedCount.get())
        assertEquals("aiCredits must stay 1 when the in-flight AI call fails", 1, cappedVm.wallet.value.aiCredits)
        assertEquals("totalGenerationsUsed must stay 0 when the in-flight AI call fails", 0, cappedVm.wallet.value.totalGenerationsUsed)
    }

    @Test
    fun testKnockoutSolidBackgroundUsesCornerMajorityOverSingleWhiteArtifact() {
        val bgGray = AndroidColor.rgb(0xC0, 0xC0, 0xC0)
        val outlineNavy = AndroidColor.rgb(0x11, 0x22, 0x33)
        val src = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888).apply {
            eraseColor(bgGray)
        }
        val canvas = Canvas(src)
        val outlinePaint = Paint().apply {
            color = outlineNavy
            style = Paint.Style.STROKE
            strokeWidth = 6f
        }
        val eyePaint = Paint().apply {
            color = AndroidColor.WHITE
            style = Paint.Style.FILL
        }
        // Enclosed outline with #FFFFFF center eye
        canvas.drawRect(25f, 25f, 75f, 75f, outlinePaint)
        canvas.drawCircle(50f, 50f, 12f, eyePaint)
        // Single #FFFFFF corner artifact at (0, 0); other 3 corners remain #C0C0C0
        src.setPixel(0, 0, AndroidColor.WHITE)

        val knocked = GeminiCharacterStickerService.knockoutSolidBackgroundToTransparent(src)

        assertEquals("Exterior #C0C0C0 at (1, 0) must be knocked out", 0, AndroidColor.alpha(knocked.getPixel(1, 0)))
        assertEquals("Exterior #C0C0C0 at (99, 0) must be knocked out", 0, AndroidColor.alpha(knocked.getPixel(99, 0)))
        assertEquals("Exterior #C0C0C0 at (0, 99) must be knocked out", 0, AndroidColor.alpha(knocked.getPixel(0, 99)))
        assertEquals("Exterior #C0C0C0 at (99, 99) must be knocked out", 0, AndroidColor.alpha(knocked.getPixel(99, 99)))
        assertEquals("Exterior #C0C0C0 at (10, 10) must be knocked out", 0, AndroidColor.alpha(knocked.getPixel(10, 10)))
        assertEquals("Enclosed #112233 outline at (25, 50) must remain opaque", 255, AndroidColor.alpha(knocked.getPixel(25, 50)))
        assertEquals("Enclosed #FFFFFF center eye at (50, 50) must remain opaque", 255, AndroidColor.alpha(knocked.getPixel(50, 50)))
    }

    @Test
    fun testDynamicRoomMigration2To3AddsExtraConfigJsonAndPreservesV2Row() {
        val dbName = "migration_2_3_test_${System.nanoTime()}.db"
        val factory = FrameworkSQLiteOpenHelperFactory()
        val helper = factory.create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(2) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `saved_graffiti` (
                                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                `title` TEXT NOT NULL,
                                `text` TEXT NOT NULL,
                                `fillColorIndex` INTEGER NOT NULL,
                                `isGradient` INTEGER NOT NULL,
                                `gradientColorIndex` INTEGER NOT NULL,
                                `outlineColorIndex` INTEGER NOT NULL,
                                `wallIndex` INTEGER NOT NULL,
                                `lean` INTEGER NOT NULL,
                                `splats` INTEGER NOT NULL,
                                `drips` INTEGER NOT NULL,
                                `highlights` INTEGER NOT NULL,
                                `fontStyleName` TEXT NOT NULL,
                                `outlineThickness` REAL NOT NULL,
                                `shadowDepth` REAL NOT NULL,
                                `splatSeed` INTEGER NOT NULL,
                                `splatDensity` INTEGER NOT NULL,
                                `createdAt` INTEGER NOT NULL
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            INSERT INTO `saved_graffiti` (
                                `id`, `title`, `text`, `fillColorIndex`, `isGradient`,
                                `gradientColorIndex`, `outlineColorIndex`, `wallIndex`, `lean`,
                                `splats`, `drips`, `highlights`, `fontStyleName`,
                                `outlineThickness`, `shadowDepth`, `splatSeed`, `splatDensity`, `createdAt`
                            ) VALUES (
                                1, 'V2 Burner', 'KING', 2, 1,
                                4, 1, 0, 1,
                                1, 1, 1, 'SISTER_SPRAY',
                                14.0, 16.0, 42, 12, 1700000000000
                            )
                            """.trimIndent()
                        )
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )

        try {
            val db = helper.writableDatabase
            GraffitiDatabase.MIGRATION_2_3.migrate(db)

            var hasExtraConfigCol = false
            var extraNotNull = 0
            var extraDefault: String? = null
            db.query("PRAGMA table_info(`saved_graffiti`)").use { cursor ->
                val nameIdx = cursor.getColumnIndexOrThrow("name")
                val notNullIdx = cursor.getColumnIndexOrThrow("notnull")
                val dfltIdx = cursor.getColumnIndexOrThrow("dflt_value")
                while (cursor.moveToNext()) {
                    if (cursor.getString(nameIdx) == "extraConfigJson") {
                        hasExtraConfigCol = true
                        extraNotNull = cursor.getInt(notNullIdx)
                        extraDefault = cursor.getString(dfltIdx)
                    }
                }
            }
            assertTrue("extraConfigJson column must exist after MIGRATION_2_3", hasExtraConfigCol)
            assertEquals("extraConfigJson must be NOT NULL", 1, extraNotNull)
            assertTrue(
                "extraConfigJson default must be empty string (got $extraDefault)",
                extraDefault == "''" || extraDefault == ""
            )

            db.query("SELECT id, title, text, extraConfigJson FROM `saved_graffiti` WHERE id = 1").use { cursor ->
                assertTrue("Inserted v2 row must survive MIGRATION_2_3", cursor.moveToFirst())
                assertEquals(1L, cursor.getLong(0))
                assertEquals("V2 Burner", cursor.getString(1))
                assertEquals("KING", cursor.getString(2))
                assertEquals("", cursor.getString(3))
            }
        } finally {
            helper.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun testGeminiGraffitiAiCardHeaderToggleHasNonZeroBoundsAndExpandsOn320dpViewport() {
        composeTestRule.setContent {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                GeminiGraffitiAiCard(
                    currentConfig = GraffitiConfig(text = "CREW"),
                    onApplyDesign = {},
                    onSwitchToDrawingCanvas = {},
                    wallet = UserWalletState(tier = SubscriptionTier.FREE, aiCredits = 0),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                )
            }
        }

        composeTestRule.onNodeWithText("🔒 AI LOCKED").assertIsDisplayed()
        val badgeNode = composeTestRule.onNodeWithTag("gemini_ai_credits_badge")
        badgeNode.assertIsDisplayed()
        val badgeBounds = badgeNode.fetchSemanticsNode().boundsInRoot
        assertTrue("gemini_ai_credits_badge width must be > 0f (was ${badgeBounds.width})", badgeBounds.width > 0f)
        assertTrue("gemini_ai_credits_badge height must be > 0f (was ${badgeBounds.height})", badgeBounds.height > 0f)

        val toggleNode = composeTestRule.onNodeWithTag("toggle_gemini_ai_card")
        toggleNode.assertIsDisplayed()
        val toggleBounds = toggleNode.fetchSemanticsNode().boundsInRoot
        assertTrue("toggle_gemini_ai_card width must be > 0f (was ${toggleBounds.width})", toggleBounds.width > 0f)
        assertTrue("toggle_gemini_ai_card height must be > 0f (was ${toggleBounds.height})", toggleBounds.height > 0f)

        composeTestRule.onNodeWithTag("btn_report_gemini_ai").assertIsDisplayed()

        toggleNode.performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("btn_gemini_generate")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("btn_report_character_sticker")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun testQuoteOnlyPromptDoesNotConsumeAiCreditInGenerateCustomCharacterSticker() {
        // Non-paying user must be blocked even on quote-only prompt
        var nonPayingBlocked = false
        var nonPayingOk = true
        viewModel.generateCustomCharacterSticker(
            prompt = "\"\"",
            onSprayCan = false,
            applyToPiece = true,
            onOutOfCredits = { nonPayingBlocked = true },
            onComplete = { ok, _ -> nonPayingOk = ok }
        )
        assertTrue("Non-paying user must be blocked even on quote-only prompt", nonPayingBlocked)
        assertFalse(nonPayingOk)

        // Paid user with 3 credits gets AI_UNAVAILABLE_MESSAGE without credit consumption
        val paidVm = createPaidViewModelWithCredits(3)
        assertEquals(3, paidVm.wallet.value.aiCredits)
        assertEquals(0, paidVm.wallet.value.totalGenerationsUsed)

        var done = false
        var succeeded = true
        var errorMsg = ""
        paidVm.generateCustomCharacterSticker(
            prompt = "\"\"",
            onSprayCan = false,
            applyToPiece = true
        ) { ok, msg ->
            succeeded = ok
            errorMsg = msg
            done = true
        }
        waitUntil { done }

        assertFalse("Quote-only prompt must fail without silent fallback", succeeded)
        assertEquals(AI_UNAVAILABLE_MESSAGE, errorMsg)
        assertEquals("Quote-only prompt must NOT consume an AI credit", 3, paidVm.wallet.value.aiCredits)
        assertEquals("Quote-only prompt must NOT increment totalGenerationsUsed", 0, paidVm.wallet.value.totalGenerationsUsed)
    }

    @Test
    fun test01_quoteOnlyInputsDoNotInitializeFirebaseOrConsumeCreditsInViewModel() {
        val tagLazyField = GeminiGraffitiService::class.java
            .getDeclaredField("firebaseTagModel\$delegate")
            .apply { isAccessible = true }
        val designLazyField = GeminiGraffitiService::class.java
            .getDeclaredField("firebaseDesignModel\$delegate")
            .apply { isAccessible = true }
        val tagLazy = tagLazyField.get(GeminiGraffitiService) as Lazy<*>
        val designLazy = designLazyField.get(GeminiGraffitiService) as Lazy<*>

        assertFalse("Precondition: firebaseTagModel must start uninitialized", tagLazy.isInitialized())
        assertFalse("Precondition: firebaseDesignModel must start uninitialized", designLazy.isInitialized())

        // Non-paying user must be blocked even on quote-only prompt without initializing Firebase
        var blockedNonPayingTags = false
        viewModel.suggestGeminiTagsWithCap(theme = "\"\"", onOutOfCredits = { blockedNonPayingTags = true }) {}
        assertTrue("Non-paying user must be blocked on quote-only tags", blockedNonPayingTags)
        var blockedNonPayingDesign = false
        viewModel.generateGeminiDesignWithCap(prompt = "\"\"", onOutOfCredits = { blockedNonPayingDesign = true }) {}
        assertTrue("Non-paying user must be blocked on quote-only design", blockedNonPayingDesign)
        assertFalse(tagLazy.isInitialized())
        assertFalse(designLazy.isInitialized())

        // Paid user with 3 credits gets AI_UNAVAILABLE_MESSAGE without initializing Firebase or burning credits
        val paidVm = createPaidViewModelWithCredits(3)
        assertEquals(3, paidVm.wallet.value.aiCredits)
        assertEquals(0, paidVm.wallet.value.totalGenerationsUsed)

        var tagsDone = false
        var tagsOut: List<String> = emptyList()
        var tagsErr = ""
        paidVm.suggestGeminiTagsWithCap(theme = "\"\"", onError = { tagsErr = it }) { tags ->
            tagsOut = tags
            tagsDone = true
        }
        waitUntil { tagsDone }

        assertTrue("suggestGeminiTagsWithCap(\"\\\"\") must return empty list on failure", tagsOut.isEmpty())
        assertEquals(AI_UNAVAILABLE_MESSAGE, tagsErr)
        assertEquals("suggestGeminiTagsWithCap(\"\\\"\") must NOT consume an AI credit", 3, paidVm.wallet.value.aiCredits)
        assertEquals("suggestGeminiTagsWithCap(\"\\\"\") must NOT increment totalGenerationsUsed", 0, paidVm.wallet.value.totalGenerationsUsed)
        assertFalse("suggestGeminiTagsWithCap(\"\\\"\") must NOT initialize firebaseTagModel", tagLazy.isInitialized())

        var designDone = false
        var designOut: com.example.ai.GeminiGraffitiDesign? = null
        var designErr = ""
        paidVm.generateGeminiDesignWithCap(prompt = "\"\"", onError = { designErr = it }) { design ->
            designOut = design
            designDone = true
        }
        waitUntil { designDone }

        assertNull("generateGeminiDesignWithCap(\"\\\"\") must return null on failure", designOut)
        assertEquals(AI_UNAVAILABLE_MESSAGE, designErr)
        assertEquals("generateGeminiDesignWithCap(\"\\\"\") must NOT consume an AI credit", 3, paidVm.wallet.value.aiCredits)
        assertEquals("generateGeminiDesignWithCap(\"\\\"\") must NOT increment totalGenerationsUsed", 0, paidVm.wallet.value.totalGenerationsUsed)
        assertFalse("generateGeminiDesignWithCap(\"\\\"\") must NOT initialize firebaseDesignModel", designLazy.isInitialized())
    }

    @Test
    fun test02_quoteOnlyAndBlankInputsFailWithoutInitializingFirebaseInService() = runBlocking {
        val tagLazyField = GeminiGraffitiService::class.java
            .getDeclaredField("firebaseTagModel\$delegate")
            .apply { isAccessible = true }
        val designLazyField = GeminiGraffitiService::class.java
            .getDeclaredField("firebaseDesignModel\$delegate")
            .apply { isAccessible = true }
        val tagLazy = tagLazyField.get(GeminiGraffitiService) as Lazy<*>
        val designLazy = designLazyField.get(GeminiGraffitiService) as Lazy<*>

        assertFalse("Precondition: firebaseTagModel must start uninitialized", tagLazy.isInitialized())
        assertFalse("Precondition: firebaseDesignModel must start uninitialized", designLazy.isInitialized())

        val blankInputs = listOf("\"\"", " '' \t ", " \n\r\"' ", "")
        for (input in blankInputs) {
            GeminiGraffitiService.lastCallWasRealAi = true
            val tagsRes = GeminiGraffitiService.suggestGraffitiTags(input)
            assertTrue("suggestGraffitiTags('$input') must fail without silent fallback", tagsRes.isFailure)
            assertEquals(AI_UNAVAILABLE_MESSAGE, tagsRes.exceptionOrNull()?.message)
            assertFalse("suggestGraffitiTags('$input') must reset lastCallWasRealAi = false", GeminiGraffitiService.lastCallWasRealAi)
            assertFalse("suggestGraffitiTags('$input') must NOT initialize firebaseTagModel", tagLazy.isInitialized())

            GeminiGraffitiService.lastCallWasRealAi = true
            val designRes = GeminiGraffitiService.generateCustomGraffiti(input, GraffitiConfig(text = "TAG"))
            assertTrue("generateCustomGraffiti('$input') must fail without silent fallback", designRes.isFailure)
            assertEquals(AI_UNAVAILABLE_MESSAGE, designRes.exceptionOrNull()?.message)
            assertFalse("generateCustomGraffiti('$input') must reset lastCallWasRealAi = false", GeminiGraffitiService.lastCallWasRealAi)
            assertFalse("generateCustomGraffiti('$input') must NOT initialize firebaseDesignModel", designLazy.isInitialized())
        }
    }
}
