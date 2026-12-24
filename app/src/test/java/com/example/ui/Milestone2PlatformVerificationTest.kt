package com.example.ui

import android.app.Activity
import android.content.Context
import android.os.Looper
import androidx.compose.runtime.snapshots.Snapshot
import androidx.test.core.app.ApplicationProvider
import com.example.MainActivity
import com.example.billing.GraffitiBillingManager
import com.example.engage.Constants
import com.example.engage.EngagePublisher
import com.example.model.PlayStoreSkus
import com.example.model.SubscriptionTier
import com.example.review.InAppReviewHelper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Milestone2PlatformVerificationTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("graffiti_creator_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    @After
    fun tearDown() {
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        Snapshot.sendApplyNotifications()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    // =========================================================================
    // 1. Dual Billing Bridge & Local MonetizationStore Persistence
    // =========================================================================

    @Test
    fun testBillingBridgeSupportedSkusContainAllTestTiers() {
        val skus = GraffitiBillingManager.SUPPORTED_TEST_SKUS
        assertEquals("Exactly 5 active Play Store SKUs (2 Annual + 1 Lifetime $21.99 + 2 Refills)", 5, skus.size)
        assertTrue("Must support annual_street_king_499", skus.contains(PlayStoreSkus.ANNUAL_STREET_KING.skuId))
        assertTrue("Must support annual_all_city_legend_999", skus.contains(PlayStoreSkus.ANNUAL_ALL_CITY_LEGEND.skuId))
        assertTrue("Must support single lifetime tier lifetime_all_city_legend_2199", skus.contains(PlayStoreSkus.LIFETIME_ALL_CITY_LEGEND.skuId))
        assertFalse("Active SKU list must NOT expose second lifetime tier", skus.contains("lifetime_street_king_999"))
        assertTrue("Must support credits_refill_15_299", skus.contains(PlayStoreSkus.REFILL_15.skuId))
        assertTrue("Must support credits_refill_45_699", skus.contains(PlayStoreSkus.REFILL_45.skuId))

        assertEquals("lifetime_all_city_legend_2199", PlayStoreSkus.LIFETIME_ALL_CITY_LEGEND.skuId)
        assertEquals("$21.99", PlayStoreSkus.LIFETIME_ALL_CITY_LEGEND.priceDisplay)
        assertEquals(2199, PlayStoreSkus.LIFETIME_ALL_CITY_LEGEND.priceCents)

        assertTrue(GraffitiBillingManager.isTestSku("annual_street_king_499:annual-base"))
        assertTrue(GraffitiBillingManager.isTestSku("annual_all_city_legend_999:annual-base"))
        assertTrue(GraffitiBillingManager.isTestSku("lifetime_all_city_legend_2199"))
        assertTrue(GraffitiBillingManager.isTestSku("credits_refill_15_299"))
        assertTrue(GraffitiBillingManager.isTestSku("credits_refill_45_699"))
        // Backward compatibility for legacy restores
        assertTrue(GraffitiBillingManager.isTestSku("lifetime_street_king_999"))
        assertTrue(GraffitiBillingManager.isTestSku("lifetime_all_city_legend_1999"))
        assertTrue(GraffitiBillingManager.isTestSku("credits_refill_50_299"))
        assertTrue(GraffitiBillingManager.isTestSku("credits_refill_180_699"))
        assertFalse(GraffitiBillingManager.isTestSku("unknown_sku_999"))
    }

    @Test
    fun testAnnualSubscriptionPersistenceAndExpirySafety() {
        val annualKingWallet = GraffitiBillingManager.persistPurchaseLocally(
            context,
            "${PlayStoreSkus.ANNUAL_STREET_KING.skuId}:annual-base"
        )
        assertEquals(SubscriptionTier.STREET_KING_ANNUAL, annualKingWallet.tier)
        assertTrue(annualKingWallet.isProUnlocked)
        assertTrue(annualKingWallet.hasPaidAccess)
        assertFalse(annualKingWallet.isLegendTier)
        assertEquals(25, annualKingWallet.aiCredits)

        // Upgrade to Annual All-City Legend
        val annualLegendWallet = GraffitiBillingManager.persistPurchaseLocally(
            context,
            "${PlayStoreSkus.ANNUAL_ALL_CITY_LEGEND.skuId}:annual-base"
        )
        assertEquals(SubscriptionTier.ALL_CITY_LEGEND_ANNUAL, annualLegendWallet.tier)
        assertTrue(annualLegendWallet.isProUnlocked)
        assertTrue(annualLegendWallet.isLegendTier)
        assertEquals(25 + 55, annualLegendWallet.aiCredits)

        // Verify ViewModel expiry safety: expired annual in allPurchasedProductIds ONLY must revert to FREE
        if (com.google.firebase.FirebaseApp.getApps(context).isEmpty()) {
            val options = com.google.firebase.FirebaseOptions.Builder()
                .setApplicationId("1:612681731576:android:9895e0a7901a6daa675a0d")
                .setProjectId("project-graffiti-c3b6d")
                .setApiKey("AIzaSyDbD3mpUBE9GsAMgY6bjW9qIJfIixiiunY")
                .build()
            com.google.firebase.FirebaseApp.initializeApp(context, options)
        }
        val dao = TestGraffitiDao()
        val repo = com.example.data.GraffitiRepository(dao, null)
        val vm = GraffitiViewModel(repo, context)
        assertEquals(
            SubscriptionTier.ALL_CITY_LEGEND_ANNUAL,
            vm.parseSubscriptionTier(
                activeSubscriptions = setOf("annual_all_city_legend_999:annual-base"),
                allPurchasedProductIds = setOf("annual_all_city_legend_999")
            )
        )
        assertEquals(
            SubscriptionTier.FREE,
            vm.parseSubscriptionTier(
                activeEntitlements = emptySet(),
                activeSubscriptions = emptySet(),
                allPurchasedProductIds = setOf("annual_all_city_legend_999", "annual_street_king_499")
            )
        )
        // Verify studio unlock on active annual plans
        vm.setSubscriptionTier(SubscriptionTier.STREET_KING_ANNUAL)
        assertFalse(vm.isFontLocked(com.example.model.GraffitiFontStyle.DON_GRAFFITI))
        assertFalse(vm.isMascotLocked(com.example.model.MascotCharacter.SPRAY_CAN))
        assertTrue(vm.canSaveToBlackbook())
    }

    @Test
    fun testLocalMonetizationStorePersistenceOnStreetKingPurchase() {
        val nextWallet = GraffitiBillingManager.persistPurchaseLocally(context, PlayStoreSkus.LIFETIME_STREET_KING.skuId)
        assertEquals(SubscriptionTier.STREET_KING_999, nextWallet.tier)
        assertTrue(nextWallet.isProUnlocked)
        assertEquals(75, nextWallet.aiCredits)

        val prefs = context.getSharedPreferences("graffiti_creator_prefs", Context.MODE_PRIVATE)
        assertEquals(SubscriptionTier.STREET_KING_999.name, prefs.getString("subscription_tier", null))
        assertTrue(prefs.getBoolean("is_pro_subscribed", false))
        assertEquals(75, prefs.getInt("wallet_ai_credits", 0))
    }

    @Test
    fun testLocalMonetizationStorePersistenceOnAllCityLegendPurchase() {
        val nextWallet = GraffitiBillingManager.persistPurchaseLocally(context, PlayStoreSkus.LIFETIME_ALL_CITY_LEGEND.skuId)
        assertEquals(SubscriptionTier.ALL_CITY_LEGEND_1999, nextWallet.tier)
        assertTrue(nextWallet.isProUnlocked)
        assertTrue(nextWallet.isLegendTier)
        assertEquals(100, nextWallet.aiCredits)

        val prefs = context.getSharedPreferences("graffiti_creator_prefs", Context.MODE_PRIVATE)
        assertEquals(SubscriptionTier.ALL_CITY_LEGEND_1999.name, prefs.getString("subscription_tier", null))
        assertTrue(prefs.getBoolean("is_pro_subscribed", false))
        assertEquals(100, prefs.getInt("wallet_ai_credits", 0))
    }

    @Test
    fun testLocalMonetizationStorePersistenceOnConsumableRefills() {
        // First refill 15
        val wallet15 = GraffitiBillingManager.persistPurchaseLocally(context, PlayStoreSkus.REFILL_15.skuId)
        assertEquals(SubscriptionTier.FREE, wallet15.tier)
        assertEquals(15, wallet15.aiCredits)
        assertEquals(15, wallet15.paidTopUpCredits)
        assertTrue(wallet15.hasPaidCreditPack)
        assertTrue(wallet15.hasPaidAccess)
        assertTrue(wallet15.isAdFree)

        // Then refill 45
        val wallet45 = GraffitiBillingManager.persistPurchaseLocally(context, PlayStoreSkus.REFILL_45.skuId)
        assertEquals(SubscriptionTier.FREE, wallet45.tier)
        assertEquals(15 + 45, wallet45.aiCredits)
        assertEquals(15 + 45, wallet45.paidTopUpCredits)

        val prefs = context.getSharedPreferences("graffiti_creator_prefs", Context.MODE_PRIVATE)
        assertEquals(60, prefs.getInt("wallet_ai_credits", 0))
        assertTrue(prefs.getBoolean(GraffitiBillingManager.PREF_KEY_HAS_PAID_CREDIT_PACK, false))
    }

    @Test
    fun testPurchaseSkuFallbackExecutionOnEmulator() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        try {
            val activity = controller.get()
            var completedSku: String? = null

            GraffitiBillingManager.purchaseSku(
                activity = activity,
                skuId = PlayStoreSkus.LIFETIME_STREET_KING.skuId,
                onSuccess = { sku -> completedSku = sku },
                onError = {}
            )

            assertEquals(PlayStoreSkus.LIFETIME_STREET_KING.skuId, completedSku)
            val prefs = context.getSharedPreferences("graffiti_creator_prefs", Context.MODE_PRIVATE)
            assertTrue("Must be pro subscribed after fallback purchase", prefs.getBoolean("is_pro_subscribed", false))
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun testReleaseModeBlocksUnverifiedLocalUnlock() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val previousFlag = GraffitiBillingManager.allowLocalTestUnlock
        try {
            val activity = controller.get()
            GraffitiBillingManager.allowLocalTestUnlock = false
            var completedSku: String? = null
            var errorMessage: String? = null

            GraffitiBillingManager.purchaseSku(
                activity = activity,
                skuId = PlayStoreSkus.LIFETIME_ALL_CITY_LEGEND.skuId,
                onSuccess = { sku -> completedSku = sku },
                onError = { msg -> errorMessage = msg }
            )

            assertEquals("Release mode without Play Billing must NEVER grant free unlock", null, completedSku)
            assertTrue("Must surface billing unavailable error", !errorMessage.isNullOrBlank())
            val prefs = context.getSharedPreferences("graffiti_creator_prefs", Context.MODE_PRIVATE)
            assertFalse(prefs.getBoolean("is_pro_subscribed", false))
        } finally {
            GraffitiBillingManager.allowLocalTestUnlock = previousFlag
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun testRestorePurchasesFallback() {
        var restoreResult: Boolean? = null
        GraffitiBillingManager.restorePurchases(context, onSuccess = { hasPro -> restoreResult = hasPro })
        assertEquals(false, restoreResult)

        // Unlock locally and restore again
        GraffitiBillingManager.persistPurchaseLocally(context, PlayStoreSkus.LIFETIME_STREET_KING.skuId)
        GraffitiBillingManager.restorePurchases(context, onSuccess = { hasPro -> restoreResult = hasPro })
        assertEquals(true, restoreResult)
    }

    // =========================================================================
    // 2. Window Security (Dynamic FLAG_SECURE: Set for Non-Paying, Lifted for Paid)
    // =========================================================================

    @Test
    fun testSecureFlagPreferenceToggleAndPersistence() {
        // Defaults to true for non-paying users
        assertTrue(MainActivity.isSecureFlagEnabled(context))

        // Lifting for paying users persists false
        MainActivity.setSecureFlag(context, false)
        assertFalse(
            "FLAG_SECURE preference must update to false when lifted for paid users",
            MainActivity.isSecureFlagEnabled(context)
        )

        // Re-enforcing sets true
        MainActivity.setSecureFlag(context, true)
        assertTrue(MainActivity.isSecureFlagEnabled(context))
    }

    @Test
    fun testApplyWindowSecureSetsAndClearsFlags() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()

            // Non-paying default enforces FLAG_SECURE on launch
            val initialFlags = activity.window.attributes.flags
            assertTrue(
                "FLAG_SECURE must be enforced on fresh non-paying MainActivity",
                (initialFlags and android.view.WindowManager.LayoutParams.FLAG_SECURE) != 0
            )

            activity.applyWindowSecure(true)
            val flagsAfterEnable = activity.window.attributes.flags
            assertTrue(
                "FLAG_SECURE must be present when enabled",
                (flagsAfterEnable and android.view.WindowManager.LayoutParams.FLAG_SECURE) != 0
            )

            activity.applyWindowSecure(false)
            val flagsAfterDisable = activity.window.attributes.flags
            assertFalse(
                "FLAG_SECURE must be cleared when applyWindowSecure(false) is called for paid users",
                (flagsAfterDisable and android.view.WindowManager.LayoutParams.FLAG_SECURE) != 0
            )
        } finally {
            controller.pause().stop().destroy()
        }
    }

    // =========================================================================
    // 3. In-App Review SDK Safe Flow
    // =========================================================================

    @Test
    fun testInAppReviewHelperSafeExecution() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        try {
            val activity = controller.get()
            var completed = false

            InAppReviewHelper.requestReview(activity) {
                completed = true
            }
            assertTrue(completed)

            completed = false
            InAppReviewHelper.launchReviewFlow(activity) {
                completed = true
            }
            assertTrue(completed)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun testInAppReviewHelperFinishingActivitySafeBypass() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        try {
            val activity = controller.get()
            activity.finish()
            var completed = false
            InAppReviewHelper.requestReview(activity) {
                completed = true
            }
            assertTrue(completed)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    // =========================================================================
    // 4. Google Play Engage SDK Integration
    // =========================================================================

    @Test
    fun testEngagePublisherSafeMethodInvocations() {
        // Verify public API methods enqueue safely without exceptions
        EngagePublisher.publishFeatured(context)
        EngagePublisher.publishRecommendations(context)
        EngagePublisher.publishContinuation(context)
        EngagePublisher.publishPeriodically(context, Constants.PUBLISH_TYPE_RECOMMENDATIONS)
    }
}
