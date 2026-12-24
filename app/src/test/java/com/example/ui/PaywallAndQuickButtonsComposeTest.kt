package com.example.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.example.model.SubscriptionTier
import com.example.model.UserWalletState
import com.example.ui.components.EditQuickButtonsDialog
import com.example.ui.components.PaywallTab
import com.example.ui.components.ProSubscriptionDialog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PaywallAndQuickButtonsComposeTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun testProSubscriptionDialogClearsLocalByokStatusOnRepeatedExternalMessageAndNullReset() {
        val externalStatus = mutableStateOf<String?>("Purchase cancelled.")
        val syncExternalOnSave = mutableStateOf(false)
        val walletState = mutableStateOf(UserWalletState(tier = SubscriptionTier.STREET_KING_ANNUAL))
        var purchaseClickCount = 0
        var rewardedAdClickCount = 0

        composeTestRule.setContent {
            ProSubscriptionDialog(
                onDismiss = {},
                wallet = walletState.value,
                onPurchaseSku = { purchaseClickCount++ },
                onWatchRewardedAd = { rewardedAdClickCount++ },
                onSaveApiKey = {
                    if (syncExternalOnSave.value) {
                        externalStatus.value = "Personal API Key saved! Unlimited AI enabled."
                    }
                },
                onRestore = {
                    externalStatus.value = "Purchase cancelled."
                },
                initialTab = PaywallTab.BYOK,
                externalStatusMessage = externalStatus.value
            )
        }

        // 1. Save BYOK without changing externalStatus -> local statusMessage shows aligned string
        composeTestRule.onNodeWithText("SAVE PERSONAL API KEY").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("banner_paywall_status").assertIsDisplayed()
        composeTestRule.onNodeWithText("Personal API Key saved! Unlimited AI enabled.").assertIsDisplayed()

        // 2. Tap Restore Purchases emitting IDENTICAL "Purchase cancelled." -> local status cleared immediately
        composeTestRule.onNodeWithText("Restore Purchases").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Purchase cancelled.").assertIsDisplayed()

        // 3. Save BYOK again with external sync (matching GraffitiScreen.kt:864), save 2nd time, then reset externalStatus = null
        syncExternalOnSave.value = true
        composeTestRule.onNodeWithText("SAVE PERSONAL API KEY").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("SAVE PERSONAL API KEY").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Personal API Key saved! Unlimited AI enabled.").assertIsDisplayed()

        externalStatus.value = null
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("banner_paywall_status").assertDoesNotExist()

        // 4. Verify onPurchaseSku & onWatchRewardedAd also clear local statusMessage immediately
        syncExternalOnSave.value = false
        composeTestRule.onNodeWithText("SAVE PERSONAL API KEY").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Personal API Key saved! Unlimited AI enabled.").assertIsDisplayed()

        composeTestRule.onNodeWithText("👑 PRO PLANS").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("btn_unlock_pro_pass").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, purchaseClickCount)
        composeTestRule.onNodeWithTag("banner_paywall_status").assertDoesNotExist()

        composeTestRule.onNodeWithText("🔑 UNLIMITED KEY").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("SAVE PERSONAL API KEY").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Personal API Key saved! Unlimited AI enabled.").assertIsDisplayed()

        // Ad-free subscriber hides rewarded ad card; switching to FREE ad-supported wallet shows FREE +1 AI
        composeTestRule.onNodeWithText("🎨 REFILLS (0)").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("btn_watch_rewarded_ad").assertDoesNotExist()

        walletState.value = UserWalletState(tier = SubscriptionTier.FREE)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("FREE +1 AI").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, rewardedAdClickCount)
        composeTestRule.onNodeWithTag("banner_paywall_status").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-port-xhdpi")
    fun testEditQuickButtonsDialogLongTagKeepsEditAndRemoveButtonsVisible() {
        val longTag = "ALL_CITY_VANDALS_CREW_LONGER_NAME_2026_ULTRA_WIDE_" + "X".repeat(200)
        composeTestRule.setContent {
            EditQuickButtonsDialog(
                initialTags = listOf(longTag),
                onDismiss = {},
                onSaveTags = {},
                onResetDefaults = {}
            )
        }
        composeTestRule.waitForIdle()

        val editButton = composeTestRule.onNodeWithContentDescription("Edit Tag")
        val removeButton = composeTestRule.onNodeWithContentDescription("Remove Tag")
        editButton.assertIsDisplayed()
        removeButton.assertIsDisplayed()

        val editBounds = editButton.getUnclippedBoundsInRoot()
        val removeBounds = removeButton.getUnclippedBoundsInRoot()
        val editWidth = editBounds.right - editBounds.left
        val removeWidth = removeBounds.right - removeBounds.left
        assertTrue("Edit Tag button width must be >= 24.dp (was $editWidth)", editWidth >= 24.dp)
        assertTrue("Remove Tag button width must be >= 24.dp (was $removeWidth)", removeWidth >= 24.dp)
    }
}
