package com.example.ui

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.os.Looper
import android.view.WindowManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import com.example.MainActivity
import com.example.ads.RewardedAdManager
import com.example.ai.AiReportSurface
import com.example.data.GraffitiRepository
import com.example.data.SavedGraffiti
import com.example.data.TokenMonitoringService
import com.example.model.BrushType
import com.example.model.GraffitiPalettes
import com.example.model.PlayStoreSkus
import com.example.model.WallType
import com.example.ui.components.AdFreeInfoDialog
import com.example.ui.components.AiMisconductReportDialog
import com.example.ui.components.BlackbookBottomSheet
import com.example.ui.components.CloudSyncDialog
import com.example.ui.components.EditQuickButtonsDialog
import com.example.ui.components.ExportBottomSheet
import com.example.ui.components.FreehandDrawingCanvas
import com.example.ui.components.LegalDocsDialog
import com.example.ui.components.ProSubscriptionDialog
import com.example.ui.components.RateUsDialog
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-port-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FreehandLockAndSecurityTest {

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
            FirebaseApp.initializeApp(
                context,
                FirebaseOptions.Builder()
                    .setApplicationId("1:612681731576:android:9895e0a7901a6daa675a0d")
                    .setProjectId("project-graffiti-c3b6d")
                    .setApiKey("AIzaSyDbD3mpUBE9GsAMgY6bjW9qIJfIixiiunY")
                    .build()
            )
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

    @Test
    fun followUp_freehandRendersVisibleLockBadgesAndTriggersPaywallWithoutSelectingWhenLocked() {
        var hasPaid by mutableStateOf(false)
        var requireProCount = 0

        composeTestRule.setContent {
            FreehandDrawingCanvas(
                isProSubscribed = hasPaid,
                hasPaidAccess = hasPaid,
                onSaveRequested = { _, _ -> },
                onRequirePro = { requireProCount++ }
            )
        }
        composeTestRule.waitForIdle()

        // 1. Locked Caps (ASTRO_FAT, FLARE_CAP, MOP) show lock_badge_* and trigger paywall on tap
        val lockedCaps = listOf(BrushType.ASTRO_FAT, BrushType.FLARE_CAP, BrushType.MOP)
        for (cap in lockedCaps) {
            composeTestRule.onNodeWithTag("chip_brush_${cap.id}")
                .performScrollTo()
                .assertIsDisplayed()
            composeTestRule.onNodeWithTag("lock_badge_${cap.id}", useUnmergedTree = true)
                .assertIsDisplayed()
            composeTestRule.onNodeWithTag("chip_brush_${cap.id}").performClick()
            composeTestRule.waitForIdle()
        }
        assertEquals(lockedCaps.size, requireProCount)

        // 2. Locked Auto-Styles (BUBBLE_TWIST_3D, TWO_TONE_FADE) show lock_badge_* and trigger paywall on tap
        composeTestRule.onNodeWithTag("dock_tab_styles").performClick()
        composeTestRule.waitForIdle()

        val lockedStyles = listOf(BrushType.BUBBLE_TWIST_3D, BrushType.TWO_TONE_FADE)
        for (style in lockedStyles) {
            composeTestRule.onNodeWithTag("chip_brush_${style.id}").assertIsDisplayed()
            composeTestRule.onNodeWithTag("lock_badge_${style.id}", useUnmergedTree = true)
                .assertIsDisplayed()
            composeTestRule.onNodeWithTag("chip_brush_${style.id}").performClick()
            composeTestRule.waitForIdle()
        }
        assertEquals(lockedCaps.size + lockedStyles.size, requireProCount)

        // 3. Locked isPro Walls in FREEHAND_WALLS stay visible with lock_badge_* and trigger paywall on tap
        composeTestRule.onNodeWithTag("dock_tab_wall").performClick()
        composeTestRule.waitForIdle()

        val lockedWallTypes = listOf(
            WallType.ANAMORPHIC_PORTAL,
            WallType.LIQUID_CHROME_LAVA,
            WallType.SUBWAY_CAR
        )
        assertTrue(
            "FREEHAND_WALLS must retain isPro walls as upgrade teasers",
            GraffitiPalettes.FREEHAND_WALLS.any { it.isPro }
        )
        for (wallType in lockedWallTypes) {
            composeTestRule.onNodeWithTag("draw_wall_${wallType.name}")
                .performScrollTo()
                .assertIsDisplayed()
            composeTestRule.onNodeWithTag("lock_badge_${wallType.name}", useUnmergedTree = true)
                .assertIsDisplayed()
            composeTestRule.onNodeWithTag("draw_wall_${wallType.name}").performClick()
            composeTestRule.waitForIdle()
        }
        assertEquals(lockedCaps.size + lockedStyles.size + lockedWallTypes.size, requireProCount)

        // 4. Once hasPaidAccess becomes true, lock badges vanish and items select without triggering paywall
        val countBeforeUnlock = requireProCount
        hasPaid = true
        composeTestRule.waitForIdle()
        for (wallType in lockedWallTypes) {
            composeTestRule.onAllNodesWithTag("lock_badge_${wallType.name}", useUnmergedTree = true)
                .assertCountEquals(0)
            composeTestRule.onNodeWithTag("draw_wall_${wallType.name}")
                .performScrollTo()
                .performClick()
            composeTestRule.waitForIdle()
        }
        assertEquals(countBeforeUnlock, requireProCount)
    }

    @Test
    fun followUp_flagSecureAutoReEngagesWhenPaidTopUpCreditsHitZeroWhileAdFreeRemainsTrue() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            val vm = ViewModelProvider(activity)[GraffitiViewModel::class.java]

            // Starts locked with FLAG_SECURE
            assertFalse(vm.hasPaidAccess.value)
            assertFalse(vm.isAdFree.value)
            assertTrue(
                "Non-paying user must start with FLAG_SECURE enabled",
                (activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
            )

            // Purchase 50-pack consumable refill -> paidTopUpCredits = 50 -> lifts FLAG_SECURE
            val dummyAct = Robolectric.buildActivity(Activity::class.java).create().get()
            var purchaseOk = false
            vm.purchaseSku(dummyAct, PlayStoreSkus.REFILL_50.skuId, onSuccess = { purchaseOk = true })
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            assertTrue(purchaseOk)
            assertEquals(50, vm.wallet.value.paidTopUpCredits)
            assertTrue(vm.hasPaidAccess.value)
            assertTrue(vm.isAdFree.value)
            assertFalse(
                "FLAG_SECURE must clear while paidTopUpCredits > 0",
                (activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
            )

            // Spend 49 credits -> paidTopUpCredits == 1 -> FLAG_SECURE remains cleared
            repeat(49) { vm.recordNanoBananaGenerationUsed() }
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals(1, vm.wallet.value.paidTopUpCredits)
            assertTrue(vm.hasPaidAccess.value)
            assertFalse(
                "FLAG_SECURE must stay cleared at paidTopUpCredits == 1",
                (activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
            )

            // Spend last paid top-up credit -> paidTopUpCredits == 0 -> FLAG_SECURE auto-re-engages immediately
            vm.recordNanoBananaGenerationUsed()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals(0, vm.wallet.value.paidTopUpCredits)
            assertFalse(vm.hasPaidAccess.value)
            assertTrue(
                "FLAG_SECURE must immediately re-engage the moment paidTopUpCredits hits 0",
                (activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
            )
            assertTrue(
                "isAdFree must stay true after purchase even when paidTopUpCredits reaches 0",
                vm.isAdFree.value
            )
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun followUp_rewardedFreeTokensNeverLiftFlagSecureOrUnlockSaveExportBlackbookOrShare() {
        RewardedAdManager.isDebugOverrideForTest = true
        RewardedAdManager.testShowOverride = { _, onRewardEarned, _, _ -> onRewardEarned() }

        val mainController = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = mainController.get()
            val vm = ViewModelProvider(activity)[GraffitiViewModel::class.java]

            // Earn up to MAX_REWARDED_CREDITS_PER_DAY rewarded ad tokens
            repeat(GraffitiViewModel.MAX_REWARDED_CREDITS_PER_DAY) {
                var granted = false
                vm.showRewardedAd(activity, onRewardGranted = { granted = true })
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                assertTrue(granted)
            }

            assertEquals(GraffitiViewModel.MAX_REWARDED_CREDITS_PER_DAY, vm.wallet.value.freeTokens)
            assertEquals(0, vm.wallet.value.paidTopUpCredits)
            assertFalse("Rewarded free tokens must NEVER unlock hasPaidAccess", vm.hasPaidAccess.value)
            assertFalse("Rewarded free tokens must NEVER set isAdFree", vm.isAdFree.value)
            assertTrue(
                "FLAG_SECURE must remain enforced even with rewarded freeTokens > 0",
                (activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
            )

            // Save, Blackbook save, and share methods remain blocked
            assertFalse(vm.canSaveToBlackbook())
            var saveOk: Boolean? = null
            vm.saveToGallery(context) { ok, _ -> saveOk = ok }
            assertEquals(false, saveOk)

            var blackbookOk: Boolean? = null
            vm.saveToBlackbook("FreeTokenTest") { ok, _ -> blackbookOk = ok }
            assertEquals(false, blackbookOk)

            val bmp = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
            var aiSaveOk: Boolean? = null
            vm.saveNanoBananaToGallery(context, bmp) { ok, _ -> aiSaveOk = ok }
            assertEquals(false, aiSaveOk)

            // Share methods must not launch chooser when !hasPaidAccess
            val shadowAct = Shadows.shadowOf(activity)
            vm.shareGraffiti(activity)
            vm.sharePdf(activity)
            vm.shareNanoBananaArtwork(activity, bmp, "test")
            vm.shareSavedItem(activity, SavedGraffiti(id = 1L, title = "T", text = "T", fillColorIndex = 0, isGradient = false, gradientColorIndex = 0, outlineColorIndex = 0, wallIndex = 0, lean = false, splats = false, drips = false, highlights = false, fontStyleName = "SISTER_SPRAY", outlineThickness = 10f, shadowDepth = 10f, splatSeed = 1, splatDensity = 1))
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals(null, shadowAct.peekNextStartedActivity())

            // ExportBottomSheet and BlackbookBottomSheet route save/export/share to onRequirePro when only freeTokens exist
            var exportProTriggered = 0
            var exportSavedCalled = false
            var exportSharedCalled = false
            composeTestRule.setContent {
                ExportBottomSheet(
                    onDismiss = {},
                    onSaveToGallery = { exportSavedCalled = true },
                    onSaveToPdf = { exportSavedCalled = true },
                    onShare = { exportSharedCalled = true },
                    onSharePdf = { exportSharedCalled = true },
                    onSaveToBlackbook = { exportSavedCalled = true },
                    onRequirePro = { exportProTriggered++ },
                    isProSubscribed = false,
                    hasPaidAccess = vm.hasPaidAccess.value,
                    enforceSecureFlag = !vm.hasPaidAccess.value,
                    wallet = vm.wallet.value
                )
            }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("export_save_wall").performScrollTo().performClick()
            composeTestRule.onNodeWithTag("export_share").performScrollTo().performClick()
            assertEquals(2, exportProTriggered)
            assertFalse(exportSavedCalled)
            assertFalse(exportSharedCalled)

            // BlackbookBottomSheet re-share & export trigger onRequirePro when !hasPaidAccess
            var bbProTriggered = 0
            var bbShared = false
            val savedItem = SavedGraffiti(
                id = 77L,
                title = "SavedPiece",
                text = "TAG",
                fillColorIndex = 0,
                isGradient = false,
                gradientColorIndex = 0,
                outlineColorIndex = 0,
                wallIndex = 0,
                lean = false,
                splats = false,
                drips = false,
                highlights = false,
                fontStyleName = "SISTER_SPRAY",
                outlineThickness = 10f,
                shadowDepth = 10f,
                splatSeed = 1,
                splatDensity = 1
            )
            composeTestRule.setContent {
                BlackbookBottomSheet(
                    savedList = listOf(savedItem),
                    onDismiss = {},
                    onLoad = {},
                    onDelete = {},
                    enforceSecureFlag = !vm.hasPaidAccess.value,
                    hasPaidAccess = vm.hasPaidAccess.value,
                    onShare = { bbShared = true },
                    onExport = { bbShared = true },
                    onRequirePro = { bbProTriggered++ }
                )
            }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("share_saved_77").performClick()
            composeTestRule.onNodeWithTag("export_saved_77").performClick()
            assertEquals(2, bbProTriggered)
            assertFalse(bbShared)
        } finally {
            mainController.pause().stop().destroy()
        }
    }

    @Test
    fun followUp_allComposeDialogsAndSheetsEnforceSecureFlagPolicyWhenLocked() {
        val cases = listOf<Pair<String, @androidx.compose.runtime.Composable () -> Unit>>(
            "ExportBottomSheet" to {
                ExportBottomSheet(
                    onDismiss = {},
                    onSaveToGallery = {},
                    onSaveToPdf = {},
                    onShare = {},
                    onSharePdf = {},
                    onSaveToBlackbook = {},
                    isProSubscribed = false,
                    hasPaidAccess = false,
                    enforceSecureFlag = true
                )
            },
            "BlackbookBottomSheet" to {
                BlackbookBottomSheet(
                    savedList = emptyList(),
                    onDismiss = {},
                    onLoad = {},
                    onDelete = {},
                    enforceSecureFlag = true,
                    hasPaidAccess = false
                )
            },
            "ProSubscriptionDialog" to {
                ProSubscriptionDialog(
                    onDismiss = {},
                    enforceSecureFlag = true
                )
            },
            "LegalDocsDialog" to {
                LegalDocsDialog(
                    onDismiss = {},
                    enforceSecureFlag = true
                )
            },
            "CloudSyncDialog" to {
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
                    enforceSecureFlag = true
                )
            },
            "RateUsDialog" to {
                RateUsDialog(
                    onRateOnPlayStore = {},
                    onRemindLater = {},
                    onNoThanks = {},
                    onDismiss = {},
                    enforceSecureFlag = true
                )
            },
            "AdFreeInfoDialog" to {
                AdFreeInfoDialog(
                    onGoAdFree = {},
                    onDismiss = {},
                    enforceSecureFlag = true
                )
            },
            "AiMisconductReportDialog" to {
                AiMisconductReportDialog(
                    surface = AiReportSurface.AI_MURAL,
                    enforceSecureFlag = true,
                    onDismiss = {}
                )
            },
            "EditQuickButtonsDialog" to {
                EditQuickButtonsDialog(
                    initialTags = listOf("GRAFFITI"),
                    onDismiss = {},
                    onSaveTags = {},
                    onResetDefaults = {},
                    enforceSecureFlag = true
                )
            }
        )

        for ((name, content) in cases) {
            composeTestRule.setContent(content)
            composeTestRule.waitForIdle()
            val dialogFlags = ShadowDialog.getLatestDialog()?.window?.attributes?.flags ?: 0
            assertTrue(
                "$name must enforce SecureFlagPolicy.SecureOn (FLAG_SECURE) when !hasPaidAccess",
                (dialogFlags and WindowManager.LayoutParams.FLAG_SECURE) != 0
            )
        }
    }
}
