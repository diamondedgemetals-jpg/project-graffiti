package com.example.ads

import android.app.Activity
import android.content.Context
import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import com.example.data.TokenEventType
import com.example.data.TokenKind
import com.example.data.TokenMonitoringService
import com.example.model.PlayStoreSkus
import com.example.model.UserWalletState
import com.example.model.applySkuPurchase
import com.example.model.grantRewardedCredit
import com.example.ui.components.AdMobBannerBar
import com.example.ui.components.AdMobBannerConfig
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BannerAndRewardedAdsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        TokenMonitoringService.resetForTest(context)
        RewardedAdManager.resetForTest()
        AdMobBannerConfig.bypassNativeAdViewForTest = false
    }

    @After
    fun tearDown() {
        AdMobBannerConfig.bypassNativeAdViewForTest = false
        RewardedAdManager.resetForTest()
        TokenMonitoringService.resetForTest(context)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        Snapshot.sendApplyNotifications()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun bannerAdBar_doesNotOverlapWorkspaceAndHasAdaptiveHeight() {
        AdMobBannerConfig.bypassNativeAdViewForTest = true
        composeRule.setContent {
            Column(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .testTag("mock_workspace")
                ) {
                    Text("Creation Workspace")
                }
                AdMobBannerBar(
                    adUnitId = AdIds.BANNER,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admob_banner_container")
                )
            }
        }

        val workspaceBounds = composeRule.onNodeWithTag("mock_workspace").getUnclippedBoundsInRoot()
        val bannerBounds = composeRule.onNodeWithTag("admob_banner_container").getUnclippedBoundsInRoot()
        composeRule.onNodeWithTag("admob_banner_view").assertIsDisplayed()

        assertTrue(
            "Banner top (${bannerBounds.top}) must be >= workspace bottom (${workspaceBounds.bottom}) to avoid overlap",
            bannerBounds.top >= workspaceBounds.bottom
        )
        assertTrue(
            "Banner height (${bannerBounds.bottom - bannerBounds.top}) must be at least 50dp",
            (bannerBounds.bottom - bannerBounds.top).value >= 50f
        )
    }

    @Test
    fun bannerAdBar_doesNotLoadBeforeAdsConsentIsReadyWhenBypassDisabled() {
        AdMobBannerConfig.bypassNativeAdViewForTest = false
        assertFalse("Unit test sandbox starts with AdsConsent.isMobileAdsReady == false", AdsConsent.isMobileAdsReady)

        composeRule.setContent {
            AdMobBannerBar(
                adUnitId = AdIds.BANNER,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("admob_banner_container")
            )
        }

        composeRule.onNodeWithTag("admob_banner_view").assertDoesNotExist()
    }

    @Test
    fun rewardedAdManager_testShowOverrideGrantsOneSprayCanTokenAndRecordsMonitoring() {
        val controller = Robolectric.buildActivity(Activity::class.java).create()
        val activity = controller.get()
        try {
            var wallet = UserWalletState()
            assertFalse("Free user must not be ad-free", wallet.isAdFree)

            RewardedAdManager.testShowOverride = { _, onRewardEarned, _, onAdClosed ->
                onRewardEarned()
                onAdClosed?.invoke()
            }

            var closed = false
            RewardedAdManager.showAd(
                activity = activity,
                onRewardEarned = {
                    wallet = grantRewardedCredit(wallet, 1)
                    TokenMonitoringService.recordRewardedAdToken(
                        context = context,
                        adUnitId = RewardedAdManager.getAdUnitId() ?: AdIds.TEST_REWARDED,
                        publisherId = AdIds.PUBLISHER_ID
                    )
                },
                onUnavailable = { error("Should not fail under testShowOverride") },
                onAdClosed = { closed = true }
            )

            assertTrue("onAdClosed should be invoked", closed)
            assertEquals("Rewarded ad must grant exactly 1 free token", 1, wallet.freeTokens)
            assertEquals("Rewarded ad must grant 1 spendable AI credit", 1, wallet.aiCredits)
            assertEquals("Rewarded ad must NEVER grant paidTopUpCredits", 0, wallet.paidTopUpCredits)
            assertFalse("Rewarded ad must NEVER unlock paid access", wallet.hasActivePaidAccess)

            val recorded = TokenMonitoringService.recordedEvents.value
            assertEquals(1, recorded.size)
            assertEquals(TokenEventType.REWARDED_AD_GRANT, recorded.first().eventType)
            assertEquals(TokenKind.FREE_TOKEN, recorded.first().tokenKind)
            assertEquals(1, recorded.first().delta)
            assertEquals(AdIds.PUBLISHER_ID, recorded.first().publisherId)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun appOpenAdManager_disablesAdsForAnyActiveSubscriptionOrPurchase() {
        val controller = Robolectric.buildActivity(Activity::class.java).create()
        val activity = controller.get()
        try {
            val manager = AppOpenAdManager(context)
            repeat(4) { manager.recordSession() }

            // Even after any purchase (including a consumable top-up), isAdFree disables App Open ads
            val purchasedWallet = applySkuPurchase(UserWalletState(), PlayStoreSkus.REFILL_50.skuId)
            assertTrue(purchasedWallet.isAdFree)

            manager.isAdFree = { purchasedWallet.isAdFree }
            manager.loadAd()
            manager.showAdIfAvailable(activity)
            assertFalse("App Open ad must never show when isAdFree is true", manager.isShowingAd)
        } finally {
            controller.pause().stop().destroy()
        }
    }
}
