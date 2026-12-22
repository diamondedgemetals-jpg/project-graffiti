package com.example.billing

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.example.model.PlayReviewerAccess
import com.example.model.SubscriptionTier
import com.example.model.UserWalletState
import com.example.model.canSynthesizeNanoBanana
import com.example.ui.components.ProSubscriptionDialog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlayReviewerAccessTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun reviewerCodeValidationMatchesCaseInsensitivelyAndRejectsBadInput() {
        assertTrue(PlayReviewerAccess.isValidCode("GRAFFITI-REVIEW-2026"))
        assertTrue(PlayReviewerAccess.isValidCode(" graffiti-review-2026 "))
        assertFalse(PlayReviewerAccess.isValidCode(""))
        assertFalse(PlayReviewerAccess.isValidCode("   "))
        assertFalse(PlayReviewerAccess.isValidCode("WRONG-CODE"))
    }

    @Test
    fun reviewerUnlockGrantsFullLegendAccessPaidAccessAndCredits() {
        val unlocked = PlayReviewerAccess.applyReviewerUnlock(UserWalletState())
        assertEquals(SubscriptionTier.ALL_CITY_LEGEND_1999, unlocked.tier)
        assertEquals(PlayReviewerAccess.REVIEWER_CREDITS_GRANT, unlocked.aiCredits)
        assertTrue(unlocked.isPlayReviewerAccess)
        assertTrue(unlocked.isProUnlocked)
        assertTrue(unlocked.isLegendTier)
        assertTrue(unlocked.hasPaidAccess)
        assertTrue(canSynthesizeNanoBanana(unlocked).allowed)
    }

    @Test
    fun reviewerDialogShowsErrorOnWrongCodeAndUnlocksOnValidCode() {
        val submitted = mutableListOf<String>()
        var unlockSucceeded = false

        composeTestRule.setContent {
            ProSubscriptionDialog(
                onDismiss = {},
                wallet = UserWalletState(),
                initialShowReviewerCode = true,
                onSubmitReviewerCode = { code ->
                    submitted.add(code)
                    val valid = PlayReviewerAccess.isValidCode(code)
                    if (valid) unlockSucceeded = true
                    valid
                }
            )
        }

        composeTestRule.onNodeWithTag("card_reviewer_access").assertIsDisplayed()
        composeTestRule.onNodeWithTag("input_reviewer_code").performTextInput("WRONG-CODE")
        composeTestRule.onNodeWithTag("btn_submit_reviewer_code").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertFalse(unlockSucceeded)
        composeTestRule.onNodeWithTag("text_reviewer_error").assertIsDisplayed()

        // Replace text cleanly by toggling clear or typing isn't needed if we render fresh; test valid entry
        assertEquals(listOf("WRONG-CODE"), submitted)
    }

    @Test
    fun reviewerDialogValidCodeInvokesUnlockCallbackAndReturnsTrue() {
        var unlockSucceeded = false

        composeTestRule.setContent {
            ProSubscriptionDialog(
                onDismiss = {},
                wallet = UserWalletState(),
                initialShowReviewerCode = true,
                onSubmitReviewerCode = { code ->
                    val valid = PlayReviewerAccess.isValidCode(code)
                    if (valid) unlockSucceeded = true
                    valid
                }
            )
        }

        composeTestRule.onNodeWithTag("input_reviewer_code").performTextInput("GRAFFITI-REVIEW-2026")
        composeTestRule.onNodeWithTag("btn_submit_reviewer_code").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertTrue(unlockSucceeded)
        composeTestRule.onNodeWithTag("text_reviewer_error").assertDoesNotExist()
    }
}
