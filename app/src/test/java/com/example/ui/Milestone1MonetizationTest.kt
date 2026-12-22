package com.example.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.ai.GeminiGraffitiService
import com.example.ai.NanoBananaService
import com.example.data.GraffitiRepository
import com.example.model.PlayStoreSkus
import com.example.model.SubscriptionTier
import com.example.model.UserWalletState
import com.example.model.applySkuPurchase
import com.example.model.canSynthesizeNanoBanana
import com.example.model.deductOneAiCredit
import com.example.model.grantRewardedCredit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Milestone1MonetizationTest {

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

    @Test
    fun testStarterCreditsDefaultToZeroAndNonPayingLocked() {
        val defaultWallet = UserWalletState()
        assertEquals(0, defaultWallet.aiCredits)
        assertEquals(SubscriptionTier.FREE, defaultWallet.tier)
        assertFalse(defaultWallet.isProUnlocked)
        assertFalse(defaultWallet.hasPaidAccess)
        assertFalse(defaultWallet.canUseByok)
    }

    @Test
    fun testStreetKingLifetimePassPurchase() {
        var wallet = UserWalletState(tier = SubscriptionTier.FREE, aiCredits = 0)
        wallet = applySkuPurchase(wallet, PlayStoreSkus.LIFETIME_STREET_KING.skuId)

        assertEquals(SubscriptionTier.STREET_KING_999, wallet.tier)
        assertTrue(wallet.isProUnlocked)
        assertTrue(wallet.hasPaidAccess)
        assertFalse(wallet.isLegendTier)
        assertEquals(75, wallet.aiCredits) // 0 starter + 75
    }

    @Test
    fun testAllCityLegendLifetimePassPurchase() {
        var wallet = UserWalletState(tier = SubscriptionTier.FREE, aiCredits = 0)
        wallet = applySkuPurchase(wallet, PlayStoreSkus.LIFETIME_ALL_CITY_LEGEND.skuId)

        assertEquals(SubscriptionTier.ALL_CITY_LEGEND_1999, wallet.tier)
        assertTrue(wallet.isProUnlocked)
        assertTrue(wallet.hasPaidAccess)
        assertTrue(wallet.isLegendTier)
        assertEquals(110, wallet.aiCredits) // 0 starter + 110
    }

    @Test
    fun testConsumableRefillsAccounting() {
        var wallet = UserWalletState(tier = SubscriptionTier.FREE, aiCredits = 0)
        assertFalse(wallet.hasPaidAccess)

        // 50 credits refill ($2.99)
        wallet = applySkuPurchase(wallet, PlayStoreSkus.REFILL_50.skuId)
        assertEquals(50, wallet.aiCredits)
        assertEquals(SubscriptionTier.FREE, wallet.tier) // Refills don't alter tier
        assertTrue(wallet.hasPaidCreditPack)
        assertTrue(wallet.hasPaidAccess)

        // 180 credits refill ($6.99)
        wallet = applySkuPurchase(wallet, PlayStoreSkus.REFILL_180.skuId)
        assertEquals(230, wallet.aiCredits) // 50 + 180
        assertTrue(wallet.hasPaidAccess)
    }

    @Test
    fun testRewardedAdAwardsOneCredit() {
        val wallet = UserWalletState(aiCredits = 2, freeTokens = 2)
        val rewardedWallet = grantRewardedCredit(wallet, 1)
        assertEquals(3, rewardedWallet.aiCredits)
        assertEquals(3, rewardedWallet.freeTokens)
        assertEquals(0, rewardedWallet.paidTopUpCredits)
        assertFalse(rewardedWallet.hasActivePaidAccess)
        assertFalse(rewardedWallet.isAdFree)
    }

    @Test
    fun testByokZeroCostSynthesisForLifetimeHolders() {
        // Free user with API key -> BYOK not unlocked
        val freeWithKey = UserWalletState(
            tier = SubscriptionTier.FREE,
            customGeminiApiKey = "AIzaSyFakePersonalKeyForTestingOnly12345"
        )
        assertFalse(freeWithKey.canUseByok)

        // Street King Lifetime Pass holder with valid key
        val streetKingWithKey = UserWalletState(
            tier = SubscriptionTier.STREET_KING_999,
            aiCredits = 10,
            customGeminiApiKey = "AIzaSyFakePersonalKeyForTestingOnly12345"
        )
        assertTrue(streetKingWithKey.canUseByok)

        val check = canSynthesizeNanoBanana(streetKingWithKey)
        assertTrue(check.allowed)
        assertTrue(check.usingCustomKey)

        // Deducting credit in BYOK mode must NOT decrease credit balance
        val afterDeduction = deductOneAiCredit(streetKingWithKey)
        assertEquals(10, afterDeduction.aiCredits)
        assertEquals(1, afterDeduction.totalGenerationsUsed)
    }

    @Test
    fun testAtomicCreditDeductionOnValidImageOnly() {
        // Non-paying install (even with legacy 3 credits) is locked with PAYMENT_REQUIRED
        val nonPayingLegacy = UserWalletState(tier = SubscriptionTier.FREE, aiCredits = 3)
        val nonPayingCheck = canSynthesizeNanoBanana(nonPayingLegacy)
        assertFalse(nonPayingCheck.allowed)
        assertEquals("PAYMENT_REQUIRED", nonPayingCheck.reason)

        // Paid credit-pack user with 3 top-up credits
        var wallet = UserWalletState(
            tier = SubscriptionTier.FREE,
            aiCredits = 3,
            hasPaidCreditPack = true,
            paidTopUpCredits = 3
        )
        assertTrue(wallet.hasActivePaidAccess)

        // 1. Regular synthesis with available credits
        wallet = deductOneAiCredit(wallet)
        assertEquals(2, wallet.aiCredits)
        assertEquals(2, wallet.paidTopUpCredits)
        assertEquals(1, wallet.totalGenerationsUsed)

        wallet = deductOneAiCredit(wallet)
        assertEquals(1, wallet.aiCredits)
        assertEquals(1, wallet.paidTopUpCredits)

        wallet = deductOneAiCredit(wallet)
        assertEquals(0, wallet.aiCredits)
        assertEquals(0, wallet.paidTopUpCredits)
        assertFalse(wallet.hasActivePaidAccess)
        assertTrue(wallet.isAdFree)

        // 2. When balance reaches 0 for a paid user, synthesis is disallowed with OUT_OF_CREDITS
        val check = canSynthesizeNanoBanana(wallet)
        assertFalse(check.allowed)
        assertEquals("OUT_OF_CREDITS", check.reason)
    }

    @Test
    fun testNanoBananaValidModelsIncludeRequiredVersions() {
        assertEquals("gemini-3.1-flash-image", NanoBananaService.MODEL_NAME)
        assertEquals("gemini-3.5-flash-lite", GeminiGraffitiService.MODEL)
        val models = NanoBananaService.VALID_MODELS
        assertTrue("Must include gemini-3.1-flash-image", models.contains("gemini-3.1-flash-image"))
        assertTrue("Must include gemini-3.1-flash-image-preview", models.contains("gemini-3.1-flash-image-preview"))
        assertTrue("Must include gemini-2.5-flash-image", models.contains("gemini-2.5-flash-image"))
    }

    @Test
    fun testAnnualSubscriptionsCreditsAndExpirationGating() {
        // 1. Street King Annual ($4.99/yr -> +45 AI credits, unlocks local studio + BYOK)
        var wallet = UserWalletState(tier = SubscriptionTier.FREE, aiCredits = 0)
        wallet = applySkuPurchase(wallet, PlayStoreSkus.ANNUAL_STREET_KING.skuId)
        assertEquals(SubscriptionTier.STREET_KING_ANNUAL, wallet.tier)
        assertTrue(wallet.isProUnlocked)
        assertTrue(wallet.hasPaidAccess)
        assertFalse(wallet.isLegendTier)
        assertEquals(45, wallet.aiCredits) // 0 starter + 45

        // 2. Upgrade to All-City Legend Annual ($9.99/yr -> +110 AI credits, Ad-Free)
        wallet = applySkuPurchase(wallet, PlayStoreSkus.ANNUAL_ALL_CITY_LEGEND.skuId)
        assertEquals(SubscriptionTier.ALL_CITY_LEGEND_ANNUAL, wallet.tier)
        assertTrue(wallet.isProUnlocked)
        assertTrue(wallet.isLegendTier)
        assertEquals(155, wallet.aiCredits) // 45 + 110

        // 3. Active annual subscription parses properly from activeSubscriptions
        assertEquals(
            SubscriptionTier.STREET_KING_ANNUAL,
            viewModel.parseSubscriptionTier(activeSubscriptions = setOf("annual_street_king_499:base-annual"))
        )
        assertEquals(
            SubscriptionTier.ALL_CITY_LEGEND_ANNUAL,
            viewModel.parseSubscriptionTier(activeSubscriptions = setOf("annual_all_city_legend_999:base-annual"))
        )

        // 4. Expired annual subscription (present ONLY in allPurchasedProductIds, NOT activeSubscriptions/entitlements)
        // MUST revert to FREE rather than unlocking forever!
        assertEquals(
            SubscriptionTier.FREE,
            viewModel.parseSubscriptionTier(
                activeEntitlements = emptySet(),
                activeSubscriptions = emptySet(),
                allPurchasedProductIds = setOf("annual_street_king_499", "annual_all_city_legend_999")
            )
        )
    }

    @Test
    fun testRateUsNotShownOnLaunchAndStickerFormatsAvailable() {
        assertFalse("Rate Us prompt must NOT pop over active canvas on launch", viewModel.showRateUsDialog.value)

        val formats = com.example.engine.StickerFormat.values()
        assertEquals(7, formats.size)
        formats.forEach { format ->
            assertTrue("Format width must be positive", format.width > 0)
            assertTrue("Format height must be positive", format.height > 0)
            val bmp = com.example.engine.GraffitiRenderer.createFormattedStickerBitmap(
                com.example.model.GraffitiConfig(text = "TAG"),
                context,
                format
            )
            assertEquals(format.width, bmp.width)
            assertEquals(format.height, bmp.height)
        }
    }
}
