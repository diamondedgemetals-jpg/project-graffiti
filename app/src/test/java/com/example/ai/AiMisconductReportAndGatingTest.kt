package com.example.ai

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.os.Looper
import android.view.WindowManager
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import com.example.MainActivity
import com.example.ads.RewardedAdManager
import com.example.billing.EntitlementIntegrityVerifier
import com.example.billing.GraffitiBillingManager
import com.example.data.GraffitiRepository
import com.example.data.TokenMonitoringService
import com.example.engine.StickerFormat
import com.example.model.GraffitiConfig
import com.example.model.PlayStoreSkus
import com.example.model.SubscriptionTier
import com.example.model.UserWalletState
import com.example.model.WallType
import com.example.model.canSynthesizeNanoBanana
import com.example.ui.GraffitiViewModel
import com.example.ui.NanoBananaUiState
import com.example.ui.TestGraffitiDao
import com.example.ui.components.AiMisconductReportDialog
import com.example.ui.components.CloudSyncDialog
import com.example.ui.components.ExportBottomSheet
import com.example.ui.components.FreehandDrawingCanvas
import com.example.ui.components.GeminiGraffitiAiCard
import com.example.ui.components.LegalDocsDialog
import com.example.ui.components.LegalTab
import com.example.ui.components.NanoBananaAiStudioPage
import com.example.ui.components.ProSubscriptionDialog
import com.example.ui.components.WildstyleStudioPage
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AiMisconductReportAndGatingTest {

    @get:Rule
    val composeTestRule = createComposeRule()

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
        context.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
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
        RewardedAdManager.resetForTest()
        TokenMonitoringService.resetForTest(context)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        Snapshot.sendApplyNotifications()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    private fun waitUntil(timeoutMs: Long = 10_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition() && System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(15)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    private fun resolveProjectRoot(): File {
        var current: File? = File(".").canonicalFile
        while (current != null) {
            if (File(current, "settings.gradle.kts").exists() && File(current, "app").exists()) {
                return current
            }
            current = current.parentFile
        }
        return File(".").canonicalFile
    }

    // =========================================================================
    // R1: AiMisconductReportService Backend Validation, Redaction & Error Handling
    // =========================================================================

    @Test
    fun r1_submitReport_validatesReportIdAndOtherDetails() = runBlocking {
        var transportCalled = false

        val emptyIdResult = AiMisconductReportService.submitReport(
            context = context,
            report = AiMisconductReport(
                reportId = "   ",
                surface = AiReportSurface.AI_MURAL,
                category = AiReportCategory.HATE_OR_HARASSMENT
            ),
            firestore = null,
            transportOverride = {
                transportCalled = true
                Result.success("should-not-run")
            }
        )
        assertTrue("Blank reportId must fail validation", emptyIdResult.isFailure)
        assertFalse("Transport must not run on invalid reportId", transportCalled)

        val shortOtherResult = AiMisconductReportService.submitReport(
            context = context,
            report = AiMisconductReport(
                reportId = "rep-other-short",
                surface = AiReportSurface.CUSTOM_CHARACTER_STICKER,
                category = AiReportCategory.OTHER,
                details = " bad "
            ),
            firestore = null,
            transportOverride = {
                transportCalled = true
                Result.success("should-not-run")
            }
        )
        assertTrue("OTHER category with < 5 trimmed chars must fail", shortOtherResult.isFailure)
        assertFalse("Transport must not run on short OTHER details", transportCalled)

        val overLimitResult = AiMisconductReportService.submitReport(
            context = context,
            report = AiMisconductReport(
                reportId = "rep-too-long",
                surface = AiReportSurface.AI_MURAL,
                category = AiReportCategory.VIOLENCE_OR_GRAPHIC,
                details = "x".repeat(501)
            ),
            firestore = null,
            transportOverride = {
                transportCalled = true
                Result.success("should-not-run")
            }
        )
        assertTrue("Details > 500 chars must fail validation", overLimitResult.isFailure)
        assertFalse("Transport must not run on over-limit details", transportCalled)
    }

    @Test
    fun r1_submitReport_redactsApiKeysAndBuildsValidFirestorePayload() = runBlocking {
        var capturedPayload: Map<String, Any>? = null
        val reportId = "report-1234-abcd"
        val secretKey = "AIzaSyTestPersonalKeySecret123456"

        val result = AiMisconductReportService.submitReport(
            context = context,
            report = AiMisconductReport(
                reportId = reportId,
                surface = AiReportSurface.CUSTOM_CHARACTER_STICKER,
                category = AiReportCategory.SEXUAL_OR_EXPLICIT,
                details = "  Generated offensive sticker using key $secretKey  ",
                promptExcerpt = "  Prompt with $secretKey and ${"z".repeat(250)}  ",
                modelName = "gemini-3.1-flash-image-preview"
            ),
            firestore = null,
            transportOverride = { payload ->
                capturedPayload = payload
                Result.success(reportId)
            }
        )

        assertTrue("Valid report must succeed via transport", result.isSuccess)
        assertEquals(reportId, result.getOrNull())
        assertNotNull(capturedPayload)
        val payload = capturedPayload!!
        assertEquals(reportId, payload["reportId"])
        assertEquals("custom_character_sticker", payload["surface"])
        assertEquals("sexual_or_explicit", payload["category"])
        assertEquals("OPEN", payload["status"])
        assertEquals("android", payload["platform"])
        assertEquals("anonymous", payload["userId"])
        assertEquals("gemini-3.1-flash-image-preview", payload["modelName"])
        assertTrue((payload["appVersionCode"] as Int) > 0)
        assertTrue((payload["appVersionName"] as String).isNotBlank())
        assertTrue((payload["createdAt"] as Long) > 0L)

        val detailsOnWire = payload["details"] as String
        val promptOnWire = payload["promptExcerpt"] as String
        assertFalse("details must redact AIza key", detailsOnWire.contains("AIzaSy"))
        assertTrue("details must contain [REDACTED_KEY]", detailsOnWire.contains("[REDACTED_KEY]"))
        assertFalse("promptExcerpt must redact AIza key", promptOnWire.contains("AIzaSy"))
        assertTrue("promptExcerpt must contain [REDACTED_KEY]", promptOnWire.contains("[REDACTED_KEY]"))
        assertTrue("promptExcerpt must clamp to <= 200 chars", promptOnWire.length <= 200)
    }

    @Test
    fun r1_submitReport_propagatesNullFirestoreAndTransportFailuresWithoutModifyingCredits() = runBlocking {
        val vm = GraffitiViewModel(repository, context, null)
        assertEquals(0, vm.wallet.value.aiCredits)
        assertFalse(vm.hasPaidAccess.value)

        // Null firestore without transportOverride must return Result.failure (never fake success)
        val nullDbResult = AiMisconductReportService.submitReport(
            context = context,
            report = AiMisconductReport(
                reportId = "rep-null-db",
                surface = AiReportSurface.AI_MURAL,
                category = AiReportCategory.DANGEROUS_OR_ILLEGAL,
                details = "Harmful output"
            ),
            firestore = null,
            transportOverride = null
        )
        assertTrue("Null Firestore must return Result.failure", nullDbResult.isFailure)
        assertTrue(nullDbResult.exceptionOrNull()?.message?.isNotBlank() == true)

        // Explicit transport failure must propagate
        val transportFailResult = AiMisconductReportService.submitReport(
            context = context,
            report = AiMisconductReport(
                reportId = "rep-fail",
                surface = AiReportSurface.AI_DESIGNER,
                category = AiReportCategory.IP_OR_IMPERSONATION,
                details = "Trademarked output"
            ),
            firestore = null,
            transportOverride = { Result.failure(IllegalStateException("Network unavailable")) }
        )
        assertTrue("Transport failure must propagate", transportFailResult.isFailure)
        assertEquals("Network unavailable", transportFailResult.exceptionOrNull()?.message)

        // Zero credit modification after reporting
        assertEquals(0, vm.wallet.value.aiCredits)
        assertEquals(0, vm.wallet.value.totalGenerationsUsed)
        assertFalse(vm.hasPaidAccess.value)
    }

    @Test
    fun r1_firestoreRules_andBlueprint_defineAiMisconductReportsContract() {
        val root = resolveProjectRoot()
        val rules = File(root, "firestore.rules").readText()
        val blueprint = File(root, "firebase-blueprint.json").readText()

        assertTrue("firestore.rules must match /ai_misconduct_reports/{reportId}", rules.contains("match /ai_misconduct_reports/{reportId}"))
        assertTrue("firestore.rules must deny read/update/delete", rules.contains("allow read, update, delete: if false;"))
        assertTrue("firestore.rules must validate status == 'OPEN'", rules.contains("status == 'OPEN'"))
        assertTrue("firestore.rules must validate platform == 'android'", rules.contains("platform == 'android'"))
        assertTrue("firebase-blueprint.json must define ai_misconduct_reports", blueprint.contains("ai_misconduct_reports"))
    }

    // =========================================================================
    // R1: Compose UI Entry Points & AiMisconductReportDialog Behavior
    // =========================================================================

    @Test
    fun r1_nanoBananaStudioPage_exposesReportAiForNonPayingUsersInMuralAndCharacterModesAndOutput() {
        val reportedEvents = mutableListOf<Triple<AiReportSurface, String, String>>()
        val sampleBmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        val uiState = mutableStateOf<NanoBananaUiState>(NanoBananaUiState.Idle)

        composeTestRule.setContent {
            NanoBananaAiStudioPage(
                uiState = uiState.value,
                isProSubscribed = false,
                hasPaidAccess = false,
                wallet = UserWalletState(tier = SubscriptionTier.FREE, aiCredits = 0),
                currentCanvasBitmap = null,
                onGenerateRequested = {},
                onEditRequested = { _, _ -> },
                onApplyWallBackground = {},
                onSaveToGallery = {},
                onShareArtwork = { _, _ -> },
                onRequirePro = {},
                onReportAi = { surface, prompt, model ->
                    reportedEvents.add(Triple(surface, prompt, model))
                }
            )
        }

        // Non-paying user sees locked AI studio CTA, yet Report AI button is visible and enabled
        composeTestRule.onNodeWithTag("btn_synthesize_nano_banana")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("LOCK", substring = true, ignoreCase = true)

        composeTestRule.onNodeWithTag("btn_report_nano_banana_ai")
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsEnabled()
            .performClick()
        assertEquals(AiReportSurface.AI_MURAL, reportedEvents.last().first)

        // Switch to Character Sticker tab -> Report AI maps to CUSTOM_CHARACTER_STICKER
        composeTestRule.onNodeWithTag("tab_nano_banana_character")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("btn_report_nano_banana_ai")
            .performScrollTo()
            .performClick()
        assertEquals(AiReportSurface.CUSTOM_CHARACTER_STICKER, reportedEvents.last().first)

        // When Success artwork is displayed, output Report button is visible and forwards prompt
        uiState.value = NanoBananaUiState.Success(
            bitmap = sampleBmp,
            prompt = "Offensive test sticker prompt",
            isCharacterSticker = true
        )
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("btn_report_nano_banana_output")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        assertEquals(AiReportSurface.CUSTOM_CHARACTER_STICKER, reportedEvents.last().first)
        assertEquals("Offensive test sticker prompt", reportedEvents.last().second)
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-port-xhdpi")
    fun r1_geminiGraffitiAiCard_320dpViewport_exposesReportButtonsForNonPayingUsers() {
        val reportedSurfaces = mutableListOf<AiReportSurface>()
        composeTestRule.setContent {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                GeminiGraffitiAiCard(
                    currentConfig = GraffitiConfig(text = "TAG"),
                    onApplyDesign = {},
                    onSwitchToDrawingCanvas = {},
                    wallet = UserWalletState(tier = SubscriptionTier.FREE, aiCredits = 0),
                    onReportAi = { surface, _, _ -> reportedSurfaces.add(surface) }
                )
            }
        }

        // Badge, toggle, and Report AI must all have non-zero bounds on 320dp viewport
        val badgeBounds = composeTestRule.onNodeWithTag("gemini_ai_credits_badge")
            .assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot
        assertTrue(badgeBounds.width > 0f && badgeBounds.height > 0f)

        val reportBtn = composeTestRule.onNodeWithTag("btn_report_gemini_ai")
            .assertIsDisplayed()
        val reportBounds = reportBtn.fetchSemanticsNode().boundsInRoot
        assertTrue(reportBounds.width > 0f && reportBounds.height > 0f)

        reportBtn.performClick()
        assertEquals(AiReportSurface.AI_DESIGNER, reportedSurfaces.last())

        // Expand and tap Report Character / AI
        composeTestRule.onNodeWithTag("toggle_gemini_ai_card").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("btn_report_character_sticker")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        assertEquals(AiReportSurface.CUSTOM_CHARACTER_STICKER, reportedSurfaces.last())
    }

    @Test
    fun r1_aiMisconductReportDialog_enforcesSecureFlagClampOtherValidationAndIdempotentRetry() {
        val enforceSecure = mutableStateOf(true)
        val submittedReports = mutableListOf<AiMisconductReport>()
        var failNext = true
        val submittedCallbackIds = mutableListOf<String>()

        composeTestRule.setContent {
            AiMisconductReportDialog(
                surface = AiReportSurface.AI_MURAL,
                promptExcerpt = "sample prompt",
                modelName = "gemini-3.1-flash-image-preview",
                enforceSecureFlag = enforceSecure.value,
                onSubmitOverride = { report ->
                    submittedReports.add(report)
                    if (failNext) {
                        Result.failure(IllegalStateException("Temporary network error"))
                    } else {
                        Result.success(report.reportId)
                    }
                },
                onDismiss = {},
                onReportSubmitted = { submittedCallbackIds.add(it) }
            )
        }
        composeTestRule.waitForIdle()

        // Non-paying -> SecureFlagPolicy.SecureOn
        val secureDialog = ShadowDialog.getLatestDialog()
        assertNotNull(secureDialog)
        val secureFlags = secureDialog.window?.attributes?.flags ?: 0
        assertTrue(
            "AiMisconductReportDialog must set FLAG_SECURE when enforceSecureFlag=true",
            (secureFlags and WindowManager.LayoutParams.FLAG_SECURE) != 0
        )

        // Flip to paying -> SecureFlagPolicy.SecureOff
        enforceSecure.value = false
        composeTestRule.waitForIdle()
        val unlockedDialog = ShadowDialog.getLatestDialog()
        val unlockedFlags = unlockedDialog.window?.attributes?.flags ?: 0
        assertFalse(
            "AiMisconductReportDialog must clear FLAG_SECURE when enforceSecureFlag=false",
            (unlockedFlags and WindowManager.LayoutParams.FLAG_SECURE) != 0
        )

        // Select OTHER without >=5 chars -> inline validation error banner, no submission
        composeTestRule.onNodeWithTag("report_category_other")
            .performScrollTo()
            .performClick()
        composeTestRule.onNodeWithTag("btn_submit_ai_report").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("ai_report_error_banner").performScrollTo().assertIsDisplayed()
        assertTrue("Short OTHER must not invoke submit", submittedReports.isEmpty())

        // 550 chars input must clamp to 500 chars ("500/500")
        composeTestRule.onNodeWithTag("input_report_details")
            .performScrollTo()
            .performTextInput("A".repeat(550))
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("500/500").assertIsDisplayed()

        // First submit fails -> inline error banner
        composeTestRule.onNodeWithTag("btn_submit_ai_report").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("ai_report_error_banner").performScrollTo().assertIsDisplayed()
        assertEquals(1, submittedReports.size)
        val firstReportId = submittedReports[0].reportId
        assertEquals(500, submittedReports[0].details.length)

        // Retry -> succeeds and preserves exact same reportId for idempotency
        failNext = false
        composeTestRule.onNodeWithTag("btn_submit_ai_report").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("ai_report_success_banner").performScrollTo().assertIsDisplayed()
        assertEquals(2, submittedReports.size)
        assertEquals("Retry must preserve session reportId", firstReportId, submittedReports[1].reportId)
        assertEquals(listOf(firstReportId), submittedCallbackIds)
    }

    // =========================================================================
    // R4: Non-Paying Lock (Fresh & Upgraded v3.18.8 Installs) vs Paid Unlock
    // =========================================================================

    @Test
    fun r4_nonPayingUser_freshAndUpgradedV3188_blocksAiExportAdsAndEnforcesFlagSecureWhileFreehandWorks() {
        // 1. Fresh install: 0 starter credits, !hasPaidAccess
        val freshVm = GraffitiViewModel(repository, context, null)
        assertEquals(0, freshVm.wallet.value.aiCredits)
        assertFalse(freshVm.hasPaidAccess.value)
        assertFalse(freshVm.canSaveToBlackbook())
        assertFalse(freshVm.canGenerateNanoBanana())

        // 2. Upgraded v3.18.8 install: legacy wallet_ai_credits = 3 persisted on disk WITHOUT any paid purchase!
        // EntitlementIntegrityVerifier migrates <= 3 non-privileged legacy credits to freeTokens (never paidTopUpCredits).
        context.getSharedPreferences("graffiti_creator_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .putString("subscription_tier", SubscriptionTier.FREE.name)
            .putInt("wallet_ai_credits", 3)
            .commit()

        val upgradedVm = GraffitiViewModel(repository, context, null)
        assertEquals(3, upgradedVm.wallet.value.aiCredits)
        assertEquals(3, upgradedVm.wallet.value.freeTokens)
        assertEquals(0, upgradedVm.wallet.value.paidTopUpCredits)
        assertFalse("Legacy 3 credits without purchase must NOT grant hasPaidAccess", upgradedVm.hasPaidAccess.value)
        assertFalse("Legacy 3 credits without purchase must NOT set isAdFree", upgradedVm.isAdFree.value)

        // Fresh install blocks all AI endpoints with PAYMENT_REQUIRED
        assertFalse(freshVm.canGenerateNanoBanana())
        assertEquals("PAYMENT_REQUIRED", canSynthesizeNanoBanana(freshVm.wallet.value).reason)

        freshVm.generateNanoBananaArt("Neon subway mural")
        assertTrue(freshVm.nanoBananaUiState.value is NanoBananaUiState.Error)

        freshVm.generateNanoBananaArt("")
        assertTrue(freshVm.nanoBananaUiState.value is NanoBananaUiState.Error)

        val testBmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        freshVm.editNanoBananaArt(testBmp, "")
        assertTrue(freshVm.nanoBananaUiState.value is NanoBananaUiState.Error)

        var charBlocked = false
        freshVm.generateCustomCharacterSticker(prompt = "\"\"", onOutOfCredits = { charBlocked = true })
        assertTrue(charBlocked)

        var designBlocked = false
        freshVm.generateGeminiDesignWithCap(prompt = "\"\"", onOutOfCredits = { designBlocked = true }) {}
        assertTrue(designBlocked)

        var tagsBlocked = false
        freshVm.suggestGeminiTagsWithCap(theme = "\"\"", onOutOfCredits = { tagsBlocked = true }) {}
        assertTrue(tagsBlocked)

        // ALL Save / Print / Export / Blackbook methods remain blocked even with migrated freeTokens
        assertFalse(upgradedVm.canSaveToBlackbook())
        var saveBlackbookOk: Boolean? = null
        upgradedVm.saveToBlackbook("Tag") { ok, _ -> saveBlackbookOk = ok }
        assertEquals(false, saveBlackbookOk)

        var saveGalleryOk: Boolean? = null
        upgradedVm.saveToGallery(context) { ok, _ -> saveGalleryOk = ok }
        assertEquals(false, saveGalleryOk)

        var saveStickerOk: Boolean? = null
        upgradedVm.saveStickerFormat(context, StickerFormat.CLEAR_VINYL) { ok, _ -> saveStickerOk = ok }
        assertEquals(false, saveStickerOk)

        var saveStickerPdfOk: Boolean? = null
        upgradedVm.saveStickerSheetPdf(context, StickerFormat.DIE_CUT_VINYL) { ok, _, _ -> saveStickerPdfOk = ok }
        assertEquals(false, saveStickerPdfOk)

        var savePdfOk: Boolean? = null
        upgradedVm.saveToPdf(context) { ok, _, _ -> savePdfOk = ok }
        assertEquals(false, savePdfOk)

        var printStickerOk: Boolean? = null
        upgradedVm.printSticker(context) { ok, _, _ -> printStickerOk = ok }
        assertEquals(false, printStickerOk)

        var saveDrawnOk: Boolean? = null
        upgradedVm.saveDrawnArtwork(context, testBmp, WallType.RED_BRICK) { ok, _ -> saveDrawnOk = ok }
        assertEquals(false, saveDrawnOk)

        var saveDrawnBlackbookOk: Boolean? = null
        upgradedVm.saveDrawnToBlackbook("Sketch", WallType.RED_BRICK) { ok, _ -> saveDrawnBlackbookOk = ok }
        assertEquals(false, saveDrawnBlackbookOk)

        var saveAiGalleryOk: Boolean? = null
        upgradedVm.saveNanoBananaToGallery(context, testBmp) { ok, _ -> saveAiGalleryOk = ok }
        assertEquals(false, saveAiGalleryOk)

        // R5: Rewarded ad grants +1 free spray can token to non-paying user, NEVER unlocks save/export/FLAG_SECURE
        RewardedAdManager.isDebugOverrideForTest = true
        RewardedAdManager.testShowOverride = { _, onRewardEarned, _, _ ->
            onRewardEarned()
        }
        val hostController = Robolectric.buildActivity(Activity::class.java).create()
        try {
            var rewardGranted = false
            freshVm.showRewardedAd(
                activity = hostController.get(),
                onRewardGranted = { rewardGranted = true },
                onUnavailable = {}
            )
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertTrue("Rewarded ad must grant +1 free token to ad-supported free user", rewardGranted)
            assertEquals(1, freshVm.wallet.value.freeTokens)
            assertEquals(1, freshVm.wallet.value.aiCredits)
            assertEquals(0, freshVm.wallet.value.paidTopUpCredits)
            assertFalse("Free rewarded token must NEVER unlock hasPaidAccess", freshVm.hasPaidAccess.value)
            assertFalse("Free rewarded token must NEVER remove ads", freshVm.isAdFree.value)
            assertFalse("Free rewarded token must NEVER unlock Blackbook save", freshVm.canSaveToBlackbook())
        } finally {
            RewardedAdManager.resetForTest()
            hostController.pause().stop().destroy()
        }

        // MainActivity enforces FLAG_SECURE for non-paying user
        val mainController = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val mainFlags = mainController.get().window.attributes.flags
            assertTrue(
                "MainActivity must enforce FLAG_SECURE for non-paying user",
                (mainFlags and WindowManager.LayoutParams.FLAG_SECURE) != 0
            )
        } finally {
            mainController.pause().stop().destroy()
        }

        // Freehand drawing canvas works freely for non-paying users
        var requireProClicks = 0
        composeTestRule.setContent {
            FreehandDrawingCanvas(
                isProSubscribed = false,
                hasPaidAccess = false,
                onSaveRequested = { _, _ -> requireProClicks++ },
                onRequirePro = { requireProClicks++ }
            )
        }
        composeTestRule.onNodeWithTag("freehand_drawing_canvas_page").assertIsDisplayed()
        composeTestRule.onNodeWithTag("btn_draw_undo").assertIsDisplayed()
        composeTestRule.onNodeWithTag("btn_draw_clear").assertIsDisplayed()
        composeTestRule.onNodeWithTag("btn_draw_save_art").assertIsDisplayed()
        composeTestRule.onNodeWithText("SAVE / PRINT").assertIsDisplayed()
    }

    @Test
    fun r4_paidPurchases_allThreePathsUnlockAccessLiftFlagSecureAndRespectExpiry() {
        val paidSkus = listOf(
            PlayStoreSkus.REFILL_50.skuId to 50,
            PlayStoreSkus.ANNUAL_STREET_KING.skuId to 45,
            PlayStoreSkus.LIFETIME_ALL_CITY_LEGEND.skuId to 110
        )

        for ((skuId, expectedCredits) in paidSkus) {
            context.getSharedPreferences("graffiti_creator_prefs", Context.MODE_PRIVATE)
                .edit()
                .clear()
                .commit()

            val vm = GraffitiViewModel(repository, context, null)
            assertFalse("Precondition: $skuId starts locked", vm.hasPaidAccess.value)

            val actController = Robolectric.buildActivity(Activity::class.java).setup()
            try {
                var purchaseOk = false
                vm.purchaseSku(
                    activity = actController.get(),
                    skuId = skuId,
                    onSuccess = { purchaseOk = true }
                )
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                assertTrue("$skuId purchase must succeed", purchaseOk)
            } finally {
                actController.pause().stop().destroy()
            }

            assertTrue("$skuId must unlock hasPaidAccess synchronously", vm.hasPaidAccess.value)
            assertEquals("$skuId must grant $expectedCredits credits", expectedCredits, vm.wallet.value.aiCredits)
            assertTrue("$skuId must allow AI synthesis", canSynthesizeNanoBanana(vm.wallet.value).allowed)
            assertTrue("$skuId must unlock Blackbook saving", vm.canSaveToBlackbook())

            var blackbookSaved = false
            vm.saveToBlackbook("Piece $skuId") { ok, _ -> blackbookSaved = ok }
            waitUntil { blackbookSaved }
            assertTrue("$skuId must save to Blackbook", blackbookSaved)

            // MainActivity clears FLAG_SECURE when paid purchase is active
            val mainController = Robolectric.buildActivity(MainActivity::class.java).setup()
            try {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                val flags = mainController.get().window.attributes.flags
                assertFalse(
                    "MainActivity must clear FLAG_SECURE for $skuId",
                    (flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
                )
            } finally {
                mainController.pause().stop().destroy()
            }
        }

        // Dynamic FLAG_SECURE lift on live MainActivity when transitioning free -> paid -> expired
        context.getSharedPreferences("graffiti_creator_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        val liveController = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = liveController.get()
            val liveVm = ViewModelProvider(activity)[GraffitiViewModel::class.java]
            assertFalse(liveVm.hasPaidAccess.value)
            assertTrue(
                "Fresh MainActivity must start with FLAG_SECURE",
                (activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
            )

            // Annual subscription unlocks and lifts FLAG_SECURE dynamically
            liveVm.setSubscriptionTier(SubscriptionTier.STREET_KING_ANNUAL)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertTrue(liveVm.hasPaidAccess.value)
            assertFalse(
                "Annual purchase must dynamically clear FLAG_SECURE without restart",
                (activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
            )

            // Subscription expiry (tier -> FREE) re-locks subscription-only user & re-enables FLAG_SECURE
            liveVm.setSubscriptionTier(SubscriptionTier.FREE)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertFalse(liveVm.hasPaidAccess.value)
            assertTrue(
                "Expired subscription-only user must re-enable FLAG_SECURE",
                (activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
            )

            // Credit-pack buyer with remaining paidTopUpCredits survives subscription expiry;
            // the moment paidTopUpCredits hits 0, FLAG_SECURE immediately re-engages while isAdFree stays true
            GraffitiBillingManager.persistPurchaseLocally(context, PlayStoreSkus.REFILL_50.skuId)
            liveVm.markPaidCreditPackRestored()
            liveVm.setSubscriptionTier(SubscriptionTier.STREET_KING_ANNUAL)
            liveVm.setSubscriptionTier(SubscriptionTier.FREE)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertTrue("Credit-pack buyer with remaining top-up credits must retain hasPaidAccess after subscription expiry", liveVm.hasPaidAccess.value)
            assertFalse(
                "Credit-pack buyer keeps FLAG_SECURE lifted while paidTopUpCredits > 0",
                (activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
            )

            repeat(50) {
                liveVm.recordNanoBananaGenerationUsed()
            }
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals(0, liveVm.wallet.value.paidTopUpCredits)
            assertFalse("hasPaidAccess must re-lock immediately when paidTopUpCredits reaches 0", liveVm.hasPaidAccess.value)
            assertTrue(
                "FLAG_SECURE must auto-re-engage immediately when paidTopUpCredits hits 0",
                (activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
            )
            assertTrue("isAdFree stays true after past purchase even when top-up credits are 0", liveVm.isAdFree.value)

            val restoredAfterSubExpiry = GraffitiBillingManager.persistRestoredTierLocally(context, SubscriptionTier.FREE)
            assertTrue("persistRestoredTierLocally(FREE) must preserve wallet_has_paid_credit_pack", restoredAfterSubExpiry.hasPaidCreditPack)
            assertTrue("persistRestoredTierLocally(FREE) must preserve isAdFree for credit-pack buyer", restoredAfterSubExpiry.isAdFree)
        } finally {
            liveController.pause().stop().destroy()
        }
    }

    @Test
    fun r4_hasLocalPaidCreditPackAndReloadWalletFromPrefs_syncPrefChangesIntoHasPaidAccess() {
        // Fresh prefs -> false
        assertFalse(GraffitiBillingManager.hasLocalPaidCreditPack(context))

        val vm = GraffitiViewModel(repository, context, null)
        assertFalse(vm.hasPaidAccess.value)
        assertEquals(0, vm.wallet.value.aiCredits)

        // Sealed legacy/history-only refill record without boolean flag still resolves true
        EntitlementIntegrityVerifier.sealWalletStateForTest(
            context,
            UserWalletState(
                tier = SubscriptionTier.FREE,
                purchasedHistory = listOf("${PlayStoreSkus.REFILL_180.skuId}:1700000000000"),
                hasPaidCreditPack = false
            )
        )
        assertTrue(
            "hasLocalPaidCreditPack must detect refill SKU in wallet_purchased_history",
            GraffitiBillingManager.hasLocalPaidCreditPack(context)
        )

        // Clear and test full persistPurchaseLocally + reloadWalletFromPrefs flow
        context.getSharedPreferences(GraffitiBillingManager.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        assertFalse(GraffitiBillingManager.hasLocalPaidCreditPack(context))

        GraffitiBillingManager.persistPurchaseLocally(context, PlayStoreSkus.REFILL_50.skuId)
        assertTrue(GraffitiBillingManager.hasLocalPaidCreditPack(context))

        // Before reloadWalletFromPrefs, VM still holds initial snapshot
        assertFalse(vm.hasPaidAccess.value)
        vm.reloadWalletFromPrefs()
        assertTrue("reloadWalletFromPrefs must sync hasPaidAccess=true", vm.hasPaidAccess.value)
        assertEquals("reloadWalletFromPrefs must sync aiCredits=50", 50, vm.wallet.value.aiCredits)
        assertTrue(vm.wallet.value.hasPaidCreditPack)
    }

    @Test
    fun r4_creditPackBuyer_unlocksSaveControlsInWildstyleEvenWhenNotProSubscribed() {
        var wildstyleSaveClicks = 0
        composeTestRule.setContent {
            WildstyleStudioPage(
                config = GraffitiConfig(text = "PAID"),
                isProSubscribed = false,
                hasPaidAccess = true,
                presetTags = listOf("PAID"),
                onUpdateConfig = {},
                onRandomize = {},
                onReshuffleSplats = {},
                onSaveRequested = { wildstyleSaveClicks++ },
                onSavePdfRequested = {},
                onSaveBlackbookRequested = {},
                onShareRequested = {},
                onRequirePro = {}
            )
        }
        composeTestRule.onNodeWithTag("banner_wildstyle_vip_tier").assertTextContains("PAID UNLOCKED", substring = true)
        composeTestRule.onNodeWithTag("btn_wildstyle_save_gallery")
            .performScrollTo()
            .assertTextContains("SAVE / STICKERS", substring = true)
            .performClick()
        assertEquals(1, wildstyleSaveClicks)
    }

    @Test
    fun r4_creditPackBuyer_unlocksSaveControlsInFreehandEvenWhenNotProSubscribed() {
        composeTestRule.setContent {
            FreehandDrawingCanvas(
                isProSubscribed = false,
                hasPaidAccess = true,
                onSaveRequested = { _, _ -> },
                onRequirePro = {}
            )
        }
        composeTestRule.onNodeWithTag("btn_draw_save_art")
            .assertTextContains("SAVE ART", substring = true)
    }

    @Test
    fun r4_dialogsAndExportSheet_switchSecureFlagPolicyAndCleanHdLabelOnPaidAccess() {
        val enforceSecure = mutableStateOf(true)
        val hasPaid = mutableStateOf(false)

        composeTestRule.setContent {
            ExportBottomSheet(
                onDismiss = {},
                onSaveToGallery = {},
                onSaveToPdf = {},
                onShare = {},
                onSharePdf = {},
                onSaveToBlackbook = {},
                isProSubscribed = false,
                hasPaidAccess = hasPaid.value,
                enforceSecureFlag = enforceSecure.value
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("PAID ACCESS TO SAVE / PRINT").assertIsDisplayed()
        val lockedFlags = ShadowDialog.getLatestDialog().window?.attributes?.flags ?: 0
        assertTrue(
            "ExportBottomSheet must enforce FLAG_SECURE when enforceSecureFlag=true",
            (lockedFlags and WindowManager.LayoutParams.FLAG_SECURE) != 0
        )

        hasPaid.value = true
        enforceSecure.value = false
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("PAID ACCESS • CLEAN HD").assertIsDisplayed()
        val unlockedFlags = ShadowDialog.getLatestDialog().window?.attributes?.flags ?: 0
        assertFalse(
            "ExportBottomSheet must clear FLAG_SECURE when enforceSecureFlag=false",
            (unlockedFlags and WindowManager.LayoutParams.FLAG_SECURE) != 0
        )
    }

    @Test
    fun r4_legalDocsDialog_honorsEnforceSecureFlagFalse() {
        composeTestRule.setContent {
            LegalDocsDialog(
                initialTab = LegalTab.TERMS,
                onDismiss = {},
                enforceSecureFlag = false
            )
        }
        composeTestRule.waitForIdle()
        val legalFlags = ShadowDialog.getLatestDialog().window?.attributes?.flags ?: 0
        assertFalse(
            "LegalDocsDialog must clear FLAG_SECURE when enforceSecureFlag=false",
            (legalFlags and WindowManager.LayoutParams.FLAG_SECURE) != 0
        )
    }

    @Test
    fun r4_proSubscriptionDialog_honorsEnforceSecureFlagFalse() {
        composeTestRule.setContent {
            ProSubscriptionDialog(
                onDismiss = {},
                wallet = UserWalletState(tier = SubscriptionTier.FREE, aiCredits = 50, hasPaidCreditPack = true),
                onPurchaseSku = {},
                enforceSecureFlag = false
            )
        }
        composeTestRule.waitForIdle()
        val paywallFlags = ShadowDialog.getLatestDialog().window?.attributes?.flags ?: 0
        assertFalse(
            "ProSubscriptionDialog must clear FLAG_SECURE when enforceSecureFlag=false",
            (paywallFlags and WindowManager.LayoutParams.FLAG_SECURE) != 0
        )
    }

    @Test
    fun r4_cloudSyncDialog_honorsEnforceSecureFlagFalse() {
        composeTestRule.setContent {
            CloudSyncDialog(
                currentUser = null,
                isSyncing = false,
                lastSyncTime = 0L,
                onSignIn = {},
                onSignOut = {},
                onSyncNow = {},
                onOpenTerms = {},
                onOpenPrivacy = {},
                onDismiss = {},
                enforceSecureFlag = false
            )
        }
        composeTestRule.waitForIdle()
        val cloudFlags = ShadowDialog.getLatestDialog().window?.attributes?.flags ?: 0
        assertFalse(
            "CloudSyncDialog must clear FLAG_SECURE when enforceSecureFlag=false",
            (cloudFlags and WindowManager.LayoutParams.FLAG_SECURE) != 0
        )
    }
}
