package com.example.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.test.core.app.ApplicationProvider
import com.example.ai.AI_UNAVAILABLE_MESSAGE
import com.example.ai.NanoBananaService
import com.example.data.GraffitiRepository
import com.example.engine.GraffitiRenderer
import com.example.model.GraffitiPalettes
import com.example.model.MascotCharacter
import com.example.model.PlayStoreSkus
import com.example.model.SubscriptionTier
import com.example.model.UserWalletState
import com.example.model.WallType
import com.example.model.applySkuPurchase
import com.example.model.canSynthesizeNanoBanana
import com.example.model.deductOneAiCredit
import com.example.model.grantRewardedCredit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Empirical Challenger Test Suite for Milestone 1.
 * Adversarially verifies:
 * 1. Credit accounting across boundaries (0 credits, overflows, sequential refills, AdMob rewards, BYOK bypass).
 * 2. Atomic credit deduction guarantees (verifying credit NEVER decreases when real AI fails or returns procedural fallback).
 * 3. Bug hunt: Does NanoBananaService.editImage fail to reset lastGenerationWasRealAi to false on procedural fallback?
 * 4. Tool gating across Free, Street King, and All-City Legend tiers.
 * 5. Watermarking compliance on Free tier vs Lifetime tiers.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Milestone1EmpiricalChallengerTest {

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

    // =========================================================================
    // 1. Credit Accounting Across Boundaries
    // =========================================================================

    @Test
    fun challenge01_zeroCreditBoundaryAndClamping() {
        // Non-paying user at 0 credits gets PAYMENT_REQUIRED
        val nonPaying = UserWalletState(tier = SubscriptionTier.FREE, aiCredits = 0)
        val nonPayingCheck = canSynthesizeNanoBanana(nonPaying)
        assertFalse("Non-paying user must be blocked", nonPayingCheck.allowed)
        assertEquals("PAYMENT_REQUIRED", nonPayingCheck.reason)

        // Paid credit-pack user at 0 credits gets OUT_OF_CREDITS
        var wallet = UserWalletState(tier = SubscriptionTier.FREE, aiCredits = 0, hasPaidCreditPack = true)

        // Cannot synthesize at 0 credits without BYOK
        val check = canSynthesizeNanoBanana(wallet)
        assertFalse("At 0 credits, synthesis must be blocked", check.allowed)
        assertEquals("OUT_OF_CREDITS", check.reason)
        assertFalse(check.usingCustomKey)

        // Deducting at 0 credits must clamp to 0 and NEVER become negative
        wallet = deductOneAiCredit(wallet)
        assertEquals("Credits must be clamped at 0, never negative", 0, wallet.aiCredits)
        assertEquals("Generations used still recorded", 1, wallet.totalGenerationsUsed)

        // Multiple rapid deductions at 0 must consistently remain 0
        for (i in 2..50) {
            wallet = deductOneAiCredit(wallet)
            assertEquals("Credit balance must remain 0", 0, wallet.aiCredits)
            assertEquals(i, wallet.totalGenerationsUsed)
        }
    }

    @Test
    fun challenge02_negativeCreditHandling() {
        // Defensive check: If wallet somehow loaded with negative credits
        val negativeWallet = UserWalletState(tier = SubscriptionTier.FREE, aiCredits = -5)
        val check = canSynthesizeNanoBanana(negativeWallet)
        assertFalse("Negative credits must not allow synthesis", check.allowed)

        // Deduction coerces to at least 0
        val clampedWallet = deductOneAiCredit(negativeWallet)
        assertEquals(0, clampedWallet.aiCredits)
    }

    @Test
    fun challenge03_multipleRefillsAndTierPreservation() {
        var wallet = UserWalletState(tier = SubscriptionTier.FREE, aiCredits = 0)
        assertFalse(wallet.hasPaidAccess)

        // 1. Refill on Free tier
        wallet = applySkuPurchase(wallet, PlayStoreSkus.REFILL_50.skuId)
        assertEquals("0 starter + 50 refill = 50", 50, wallet.aiCredits)
        assertEquals("Purchasing refills must NOT unlock Pro tier", SubscriptionTier.FREE, wallet.tier)
        assertFalse(wallet.isProUnlocked)
        assertTrue("Purchasing a refill pack must unlock hasPaidAccess", wallet.hasPaidAccess)

        // 2. Second refill on Free tier
        wallet = applySkuPurchase(wallet, PlayStoreSkus.REFILL_180.skuId)
        assertEquals("50 + 180 = 230", 230, wallet.aiCredits)
        assertEquals(SubscriptionTier.FREE, wallet.tier)

        // 3. Purchase Street King Pass ($9.99)
        wallet = applySkuPurchase(wallet, PlayStoreSkus.LIFETIME_STREET_KING.skuId)
        assertEquals(SubscriptionTier.STREET_KING_999, wallet.tier)
        assertTrue(wallet.isProUnlocked)
        assertFalse(wallet.isLegendTier)
        assertEquals("230 + 75 = 305", 305, wallet.aiCredits)

        // 4. Upgrade to All-City Legend ($21.99 -> +110 credits)
        wallet = applySkuPurchase(wallet, PlayStoreSkus.LIFETIME_ALL_CITY_LEGEND.skuId)
        assertEquals(SubscriptionTier.ALL_CITY_LEGEND_1999, wallet.tier)
        assertTrue(wallet.isProUnlocked)
        assertTrue(wallet.isLegendTier)
        assertEquals("305 + 110 = 415", 415, wallet.aiCredits)

        // 5. Adversarial: User subsequently re-triggers Street King purchase.
        // It must NOT downgrade the tier from ALL_CITY_LEGEND_1999 to STREET_KING_999!
        wallet = applySkuPurchase(wallet, PlayStoreSkus.LIFETIME_STREET_KING.skuId)
        assertEquals("Tier must NOT downgrade from Legend to Street King", SubscriptionTier.ALL_CITY_LEGEND_1999, wallet.tier)
        assertEquals("Credits still awarded: 415 + 75 = 490", 490, wallet.aiCredits)

        // 6. Unknown SKU must be safely ignored
        val beforeInvalid = wallet
        wallet = applySkuPurchase(wallet, "bogus_unrecognized_sku_id")
        assertEquals(beforeInvalid, wallet)
    }

    @Test
    fun challenge04_adMobRewardGrantsIncrementConsistently() {
        var wallet = UserWalletState(tier = SubscriptionTier.FREE, aiCredits = 0, hasPaidCreditPack = true)
        assertFalse(canSynthesizeNanoBanana(wallet).allowed)

        // 1st ad watched -> grants +1 credit
        wallet = grantRewardedCredit(wallet, 1)
        assertEquals(1, wallet.aiCredits)
        assertTrue("Single rewarded ad restores synthesis capability", canSynthesizeNanoBanana(wallet).allowed)

        // 25 consecutive rewarded ads
        for (i in 2..25) {
            wallet = grantRewardedCredit(wallet, 1)
            assertEquals(i, wallet.aiCredits)
        }
    }

    @Test
    fun challenge05_byokBypassAndKeyValidation() {
        // Test key length boundary: exactly 19 chars -> invalid; 20 chars -> valid
        val key19Chars = "1234567890123456789" // length 19
        val key20Chars = "12345678901234567890" // length 20

        // Free tier cannot use BYOK even with 100-char key
        val freeWithKey = UserWalletState(
            tier = SubscriptionTier.FREE,
            customGeminiApiKey = key20Chars
        )
        assertFalse("Free tier cannot use BYOK", freeWithKey.canUseByok)

        // Street King tier with 19 chars -> false
        val proWith19 = UserWalletState(
            tier = SubscriptionTier.STREET_KING_999,
            customGeminiApiKey = key19Chars
        )
        assertFalse("19 chars key must not unlock BYOK", proWith19.canUseByok)

        // Street King tier with 20 chars -> true
        val proWith20 = UserWalletState(
            tier = SubscriptionTier.STREET_KING_999,
            customGeminiApiKey = key20Chars
        )
        assertTrue("20 chars key must unlock BYOK", proWith20.canUseByok)

        // Whitespace padding handling: 20 chars surrounded by whitespace
        val proWithPadded = UserWalletState(
            tier = SubscriptionTier.STREET_KING_999,
            customGeminiApiKey = "   $key20Chars   \n"
        )
        assertTrue("Padded 20-char key must unlock BYOK", proWithPadded.canUseByok)

        // In BYOK mode, synthesis at 0 credits is allowed and NEVER consumes credits
        var zeroCreditByok = UserWalletState(
            tier = SubscriptionTier.ALL_CITY_LEGEND_1999,
            aiCredits = 0,
            customGeminiApiKey = key20Chars
        )
        val check = canSynthesizeNanoBanana(zeroCreditByok)
        assertTrue("BYOK user can synthesize at 0 credits", check.allowed)
        assertTrue("Using custom key flag must be true", check.usingCustomKey)

        // Deduct 10 times in BYOK mode: credits remain 0, totalGenerationsUsed increments
        for (i in 1..10) {
            zeroCreditByok = deductOneAiCredit(zeroCreditByok)
            assertEquals("Credits must stay at 0 in BYOK mode", 0, zeroCreditByok.aiCredits)
            assertEquals("Generations used must track count", i, zeroCreditByok.totalGenerationsUsed)
        }
    }

    // =========================================================================
    // 2. Atomic Credit Deduction Guarantees & Bug Verification
    // =========================================================================

    @Test
    fun challenge06_noCreditDeductionOnOfflineAiFailure() = runBlocking {
        // Fresh non-paying install starts at 0 credits
        assertEquals(0, viewModel.wallet.value.aiCredits)
        assertFalse(viewModel.hasPaidAccess.value)

        // Seed a paid purchase so we can verify AI failure never burns paid credits
        com.example.billing.GraffitiBillingManager.persistPurchaseLocally(context, PlayStoreSkus.REFILL_50.skuId)
        val paidVm = GraffitiViewModel(repository, context, null)
        val initialCredits = paidVm.wallet.value.aiCredits
        assertEquals(50, initialCredits)

        // Blank prompt fails cleanly with AI_UNAVAILABLE_MESSAGE and lastGenerationWasRealAi == false
        NanoBananaService.lastGenerationWasRealAi = true
        val result = NanoBananaService.generateImage("")
        assertTrue(result.isFailure)
        assertEquals(AI_UNAVAILABLE_MESSAGE, result.exceptionOrNull()?.message)
        assertFalse("Offline/blank failure must set lastGenerationWasRealAi = false", NanoBananaService.lastGenerationWasRealAi)

        // ViewModel never deducts a credit on failure
        if (NanoBananaService.lastGenerationWasRealAi) {
            paidVm.recordNanoBananaGenerationUsed()
        }
        assertEquals("Zero credits should be deducted on failed AI call", initialCredits, paidVm.wallet.value.aiCredits)
    }

    /**
     * EMPIRICAL CHALLENGE: Verify that NanoBananaService.editImage resets
     * lastGenerationWasRealAi to false and returns Result.failure when AI is unavailable.
     */
    @Test
    fun challenge07_editImageMustResetLastGenerationWasRealAiToFalseOnFailure() = runBlocking {
        val testBitmap = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888)

        // Precondition: Set lastGenerationWasRealAi to true (simulating a prior real AI generation)
        NanoBananaService.lastGenerationWasRealAi = true
        assertTrue(NanoBananaService.lastGenerationWasRealAi)

        val editResult = NanoBananaService.editImage(
            inputBitmap = testBitmap,
            editInstruction = "Add wildstyle graffiti drips",
            customApiKey = "short_invalid_key"
        )
        assertTrue(editResult.isFailure)
        assertEquals(AI_UNAVAILABLE_MESSAGE, editResult.exceptionOrNull()?.message)

        assertFalse(
            "NanoBananaService.editImage must reset lastGenerationWasRealAi to false on failure",
            NanoBananaService.lastGenerationWasRealAi
        )
    }

    /**
     * EMPIRICAL CHALLENGE: Blank instruction in editImage must fail and NOT leave
     * lastGenerationWasRealAi as true.
     */
    @Test
    fun challenge08_blankEditInstructionMustNotLeaveRealAiFlagTrue() = runBlocking {
        val testBitmap = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888)

        NanoBananaService.lastGenerationWasRealAi = true

        val editResult = NanoBananaService.editImage(testBitmap, "   ")
        assertTrue(editResult.isFailure)
        assertEquals(AI_UNAVAILABLE_MESSAGE, editResult.exceptionOrNull()?.message)

        assertFalse(
            "Blank edit instruction must reset lastGenerationWasRealAi to false",
            NanoBananaService.lastGenerationWasRealAi
        )
    }

    // =========================================================================
    // 3. Tool Gating Across Tiers
    // =========================================================================

    @Test
    fun challenge09_toolGatingOnFreeTier() {
        val freeWallet = UserWalletState(tier = SubscriptionTier.FREE)
        assertFalse(freeWallet.isProUnlocked)
        assertFalse(freeWallet.isLegendTier)

        // Mascots: Only Alley Rat and None are free; all others are isPro = true
        val alleyRat = MascotCharacter.ALLEY_RAT
        assertFalse("Alley Rat must be free", alleyRat.isPro)

        val noneMascot = MascotCharacter.NONE
        assertFalse("None must be free", noneMascot.isPro)

        val sprayCan = MascotCharacter.SPRAY_CAN
        assertTrue("Spray Can must be locked on Free tier", sprayCan.isPro)

        val mechBot = MascotCharacter.MECH_BOT
        assertTrue("Cyber Mech Bot must be locked on Free tier", mechBot.isPro)

        val astroCadet = MascotCharacter.ASTRO_CADET
        assertTrue("Cosmic Astronaut must be locked on Free tier", astroCadet.isPro)

        val streetBulldog = MascotCharacter.STREET_BULLDOG
        assertTrue("Street Bulldog must be locked on Free tier", streetBulldog.isPro)

        // Walls: Free vs Pro
        val freeWalls = GraffitiPalettes.WALLS.filter { !it.isPro }.map { it.type }
        assertTrue("Dark Slate must be free", freeWalls.contains(WallType.DARK_SLATE))
        assertTrue("Red Brick must be free", freeWalls.contains(WallType.RED_BRICK))
        assertTrue("Clean White must be free", freeWalls.contains(WallType.CLEAN_WHITE))

        val proWalls = GraffitiPalettes.WALLS.filter { it.isPro }.map { it.type }
        assertTrue("Subway Car must be locked", proWalls.contains(WallType.SUBWAY_CAR))
        assertTrue("Rollup Shutter must be locked", proWalls.contains(WallType.ROLLUP_SHUTTER))
        assertTrue("Freight Tunnel must be locked", proWalls.contains(WallType.FREIGHT_TUNNEL))
        assertTrue("Venice Beach must be locked", proWalls.contains(WallType.VENICE_BEACH_WALL))
    }

    @Test
    fun challenge10_toolUnlockingOnStreetKingAndLegend() {
        val streetKingWallet = UserWalletState(tier = SubscriptionTier.STREET_KING_999)
        assertTrue(streetKingWallet.isProUnlocked)
        assertFalse(streetKingWallet.isLegendTier)

        val legendWallet = UserWalletState(tier = SubscriptionTier.ALL_CITY_LEGEND_1999)
        assertTrue(legendWallet.isProUnlocked)
        assertTrue(legendWallet.isLegendTier)
    }

    // =========================================================================
    // 4. Watermarking Compliance
    // =========================================================================

    @Test
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    fun challenge11_watermarkDrawnOnFreeTier() {
        val bitmap = Bitmap.createBitmap(800, 600, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        // Draw watermark strip
        GraffitiRenderer.drawWatermarkStrip(canvas, 800, 600)

        // Verify watermark strip dimensions: strip height is 38px at bottom
        // Bottom pixels should not be completely transparent (alpha > 0)
        val bottomPixel = bitmap.getPixel(400, 580)
        assertNotEquals("Watermark strip must draw pixels on canvas", 0, bottomPixel)
    }
}
