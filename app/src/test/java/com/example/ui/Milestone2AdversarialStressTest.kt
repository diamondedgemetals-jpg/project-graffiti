package com.example.ui

import android.app.Activity
import android.content.Context
import android.os.Looper
import androidx.compose.runtime.snapshots.Snapshot
import androidx.test.core.app.ApplicationProvider
import com.example.MainActivity
import com.example.billing.EntitlementIntegrityVerifier
import com.example.billing.GraffitiBillingManager
import com.example.engage.Constants
import com.example.engage.EngagePublisher
import com.example.model.PlayStoreSkus
import com.example.model.SubscriptionTier
import com.example.model.UserWalletState
import com.example.model.applySkuPurchase
import com.example.review.InAppReviewHelper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Milestone2AdversarialStressTest {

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
    // 1. Credit Accounting & Tier Downgrade Prevention
    // =========================================================================

    @Test
    fun testSequentialPurchasesAccumulateCreditsExactlyWithoutDrift() {
        // Starts with default 0 credits
        var wallet = UserWalletState()
        assertEquals(0, wallet.aiCredits)
        assertEquals(SubscriptionTier.FREE, wallet.tier)
        assertFalse(wallet.hasPaidAccess)

        // 1. Purchase Street King Pass (+75)
        wallet = applySkuPurchase(wallet, PlayStoreSkus.LIFETIME_STREET_KING.skuId)
        assertEquals(75, wallet.aiCredits)
        assertEquals(SubscriptionTier.STREET_KING_999, wallet.tier)
        assertTrue(wallet.isProUnlocked)
        assertTrue(wallet.hasPaidAccess)
        assertFalse(wallet.isLegendTier)

        // 2. Upgrade to All-City Legend Pass (+110)
        wallet = applySkuPurchase(wallet, PlayStoreSkus.LIFETIME_ALL_CITY_LEGEND.skuId)
        assertEquals(185, wallet.aiCredits)
        assertEquals(SubscriptionTier.ALL_CITY_LEGEND_1999, wallet.tier)
        assertTrue(wallet.isLegendTier)

        // 3. Purchase Refill 50 (+50)
        wallet = applySkuPurchase(wallet, PlayStoreSkus.REFILL_50.skuId)
        assertEquals(235, wallet.aiCredits)
        assertEquals(SubscriptionTier.ALL_CITY_LEGEND_1999, wallet.tier)

        // 4. Purchase Refill 180 (+180)
        wallet = applySkuPurchase(wallet, PlayStoreSkus.REFILL_180.skuId)
        assertEquals(415, wallet.aiCredits)
        assertEquals(SubscriptionTier.ALL_CITY_LEGEND_1999, wallet.tier)

        // 5. Stress: purchase 10 consecutive 50-credit refills
        for (i in 1..10) {
            wallet = applySkuPurchase(wallet, PlayStoreSkus.REFILL_50.skuId)
        }
        assertEquals(415 + 500, wallet.aiCredits)
        assertEquals(14, wallet.purchasedHistory.size)
    }

    @Test
    fun testLegendTierDoesNotDowngradeWhenStreetKingRepurchased() {
        var wallet = UserWalletState()
        wallet = applySkuPurchase(wallet, PlayStoreSkus.LIFETIME_ALL_CITY_LEGEND.skuId)
        assertEquals(SubscriptionTier.ALL_CITY_LEGEND_1999, wallet.tier)
        assertTrue(wallet.isLegendTier)

        // Adversarial case: re-apply Street King on an account that already owns All-City Legend
        wallet = applySkuPurchase(wallet, PlayStoreSkus.LIFETIME_STREET_KING.skuId)
        // Tier must remain All-City Legend, credits still granted (+75)
        assertEquals(SubscriptionTier.ALL_CITY_LEGEND_1999, wallet.tier)
        assertTrue("Tier must not downgrade to STREET_KING", wallet.isLegendTier)
        assertEquals(110 + 75, wallet.aiCredits)
    }

    @Test
    fun testInvalidOrMalformedSkuDoesNotMutateWallet() {
        val originalWallet = UserWalletState(
            tier = SubscriptionTier.FREE,
            aiCredits = 10,
            purchasedHistory = listOf("test_sku")
        )

        val mutatedWallet = applySkuPurchase(originalWallet, "malicious_hacked_sku_999999")
        assertEquals(originalWallet, mutatedWallet)
        assertEquals(10, mutatedWallet.aiCredits)
        assertEquals(SubscriptionTier.FREE, mutatedWallet.tier)
        assertEquals(1, mutatedWallet.purchasedHistory.size)
    }

    @Test
    fun testPersistPurchaseLocallyWithCorruptedSharedPreferences() {
        val prefs = context.getSharedPreferences("graffiti_creator_prefs", Context.MODE_PRIVATE)
        // Inject corrupted data
        prefs.edit()
            .putString("subscription_tier", "CORRUPTED_NONEXISTENT_TIER_XYZ")
            .putInt("wallet_ai_credits", -99)
            .putString("wallet_purchased_history", "malformed,entry,,another")
            .commit()

        // Persist purchase of Street King (+75)
        val resultWallet = GraffitiBillingManager.persistPurchaseLocally(context, PlayStoreSkus.LIFETIME_STREET_KING.skuId)

        // Tamper-hardened loader must reject un-HMAC'd corrupted prefs (resetting -99 credits and malformed history)
        // before applying Street King (+75)
        assertEquals(SubscriptionTier.STREET_KING_999, resultWallet.tier)
        assertEquals(75, resultWallet.aiCredits)
        assertTrue(resultWallet.isProUnlocked)
    }

    // =========================================================================
    // 2. Offline / Sandbox Fallback & RevenueCat Unconfigured Safety
    // =========================================================================

    @Test
    fun testBillingFallbackWhenRevenueCatUnconfigured() {
        // In Robolectric tests, RevenueCat is unconfigured by default
        assertFalse(GraffitiBillingManager.isRevenueCatConfigured())

        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        try {
            val activity = controller.get()
            var successSku: String? = null
            var errorReported: String? = null

            GraffitiBillingManager.purchaseSku(
                activity = activity,
                skuId = PlayStoreSkus.LIFETIME_ALL_CITY_LEGEND.skuId,
                onSuccess = { sku -> successSku = sku },
                onError = { err -> errorReported = err }
            )

            assertEquals(PlayStoreSkus.LIFETIME_ALL_CITY_LEGEND.skuId, successSku)
            assertEquals(null, errorReported)

            val prefs = context.getSharedPreferences("graffiti_creator_prefs", Context.MODE_PRIVATE)
            assertEquals(SubscriptionTier.ALL_CITY_LEGEND_1999.name, prefs.getString("subscription_tier", null))
            assertTrue(prefs.getBoolean("is_pro_subscribed", false))
            assertEquals(110, prefs.getInt("wallet_ai_credits", 0))
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun testRestorePurchasesWhenRevenueCatUnconfigured() {
        assertFalse(GraffitiBillingManager.isRevenueCatConfigured())

        var restoredProStatus: Boolean? = null
        GraffitiBillingManager.restorePurchases(
            context = context,
            onSuccess = { hasPro -> restoredProStatus = hasPro }
        )
        // Initially false on fresh install
        assertEquals(false, restoredProStatus)

        // Un-HMAC'd raw privilege injection MUST be rejected
        context.getSharedPreferences("graffiti_creator_prefs", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("is_pro_subscribed", true)
            .commit()

        restoredProStatus = null
        GraffitiBillingManager.restorePurchases(
            context = context,
            onSuccess = { hasPro -> restoredProStatus = hasPro }
        )
        assertEquals(false, restoredProStatus)

        // Sealed legitimate Pro entitlement restores cleanly
        EntitlementIntegrityVerifier.sealWalletStateForTest(
            context,
            UserWalletState(tier = SubscriptionTier.ALL_CITY_LEGEND_1999, aiCredits = 110)
        )

        restoredProStatus = null
        GraffitiBillingManager.restorePurchases(
            context = context,
            onSuccess = { hasPro -> restoredProStatus = hasPro }
        )
        assertEquals(true, restoredProStatus)
    }

    // =========================================================================
    // 3. Dynamic FLAG_SECURE Lifecycle & Destroyed Activity Resilience
    // =========================================================================

    @Test
    fun testSetSecureFlagWithoutActiveActivityDoesNotCrash() {
        // Ensure no active activity exists
        val initialFlag = MainActivity.isSecureFlagEnabled(context)
        assertTrue("Default secure flag is true for non-paying users", initialFlag)

        // Passing false lifts preference for paid users without crashing
        MainActivity.setSecureFlag(context, false)
        assertFalse(
            "Dynamic FLAG_SECURE preference updates to false when lifted",
            MainActivity.isSecureFlagEnabled(context)
        )

        MainActivity.setSecureFlag(context, true)
        assertTrue(MainActivity.isSecureFlagEnabled(context))
    }

    @Test
    fun testSetSecureFlagAfterActivityDestroyedDoesNotCrash() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        try {
            assertNotNull(activity)

            // Destroy the activity
            controller.pause().stop().destroy()
            assertTrue(activity.isDestroyed)

            // Calling setSecureFlag after destroy updates preference safely without crashing
            MainActivity.setSecureFlag(context, false)
            assertFalse(
                "Dynamic FLAG_SECURE preference persists false after destroy",
                MainActivity.isSecureFlagEnabled(context)
            )

            // Directly invoking applyWindowSecure on destroyed activity must be caught safely by try-catch
            activity.applyWindowSecure(true)
            activity.applyWindowSecure(false)
        } finally {
            if (!activity.isDestroyed) {
                controller.pause().stop().destroy()
            }
        }
    }

    @Test
    fun testRapidAlternatingWindowSecureCallsDoNotThrow() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()

            for (i in 0..21) {
                val requested = i % 2 == 0
                activity.applyWindowSecure(requested)
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                val iterFlags = activity.window.attributes.flags
                val isSet = (iterFlags and android.view.WindowManager.LayoutParams.FLAG_SECURE) != 0
                assertEquals(
                    "FLAG_SECURE must match requested=$requested on iteration $i",
                    requested,
                    isSet
                )
            }
            val flags = activity.window.attributes.flags
            // Last call was i=21 (odd -> false), so FLAG_SECURE must be cleared
            assertFalse((flags and android.view.WindowManager.LayoutParams.FLAG_SECURE) != 0)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    // =========================================================================
    // 4. EngagePublisher Exception Handling & Robustness
    // =========================================================================

    @Test
    fun testEngagePublisherAllOneTimePublishingMethodsSafelyEnqueue() {
        // Test all one-time entry points
        EngagePublisher.publishFeatured(context)
        EngagePublisher.publishRecommendations(context)
        EngagePublisher.publishContinuation(context)

        // Test with arbitrary / unusual strings
        EngagePublisher.publishOneTime(context, "")
        EngagePublisher.publishOneTime(context, "custom_nonexistent_cluster_type")
        EngagePublisher.publishPeriodically(context, "custom_periodic_type")
    }

    // =========================================================================
    // 5. InAppReviewHelper Lifecycle Edge Cases
    // =========================================================================

    @Test
    fun testInAppReviewHelperNullCallbackSafety() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        try {
            val activity = controller.get()
            // Must not crash when onComplete callback is null
            InAppReviewHelper.requestReview(activity, null)
            InAppReviewHelper.launchReviewFlow(activity, null)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun testInAppReviewHelperDestroyedActivityImmediatelyCompletes() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        try {
            controller.pause().stop().destroy()
            assertTrue(activity.isDestroyed)

            var completed = false
            InAppReviewHelper.requestReview(activity) {
                completed = true
            }
            assertTrue("Must call onComplete even when activity is destroyed", completed)
        } finally {
            if (!activity.isDestroyed) {
                controller.pause().stop().destroy()
            }
        }
    }
}
