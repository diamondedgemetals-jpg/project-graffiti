package com.example.ui

import android.os.Looper
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import com.example.model.NanoBananaPresets
import com.example.ui.components.NanoBananaAiStudioPage
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-port-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NanoBananaWorkspaceTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @After
    fun tearDown() {
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        Snapshot.sendApplyNotifications()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun r2_idleEmptyPlaceholderIsShrunkAndCreationWorkspaceExpandsToFillReclaimedSpace() {
        composeTestRule.setContent {
            NanoBananaAiStudioPage(
                uiState = NanoBananaUiState.Idle,
                isProSubscribed = false,
                currentCanvasBitmap = null,
                onGenerateRequested = {},
                onEditRequested = { _, _ -> },
                onApplyWallBackground = {},
                onSaveToGallery = {},
                onShareArtwork = { _, _ -> },
                onRequirePro = {}
            )
        }

        // Empty placeholder in Idle state must be shrunk (<= 72.dp, no 260dp empty square)
        val placeholderBounds = composeTestRule
            .onNodeWithTag("nano_banana_empty_placeholder")
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        val placeholderHeight = placeholderBounds.bottom - placeholderBounds.top
        assertTrue(
            "nano_banana_empty_placeholder height ($placeholderHeight) must be <= 72.dp",
            placeholderHeight <= 72.dp
        )

        // Expanded drawing/creation workspace must fill reclaimed space (>= 320.dp on 412x915 viewport)
        val workspaceBounds = composeTestRule
            .onNodeWithTag("nano_banana_creation_workspace")
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        val workspaceHeight = workspaceBounds.bottom - workspaceBounds.top
        assertTrue(
            "nano_banana_creation_workspace height ($workspaceHeight) must be >= 320.dp",
            workspaceHeight >= 320.dp
        )

        val canvasBounds = composeTestRule
            .onNodeWithTag("nano_banana_drawing_canvas")
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        val canvasHeight = canvasBounds.bottom - canvasBounds.top
        assertTrue(
            "nano_banana_drawing_canvas height ($canvasHeight) must be >= 320.dp",
            canvasHeight >= 320.dp
        )
    }

    @Test
    fun r2_standaloneComposeRenderingSupportsTouchDrawingStyleSelectionPromptEditAndUndoRedoDelete() {
        // Standalone rendering without any ViewModel history/sketch callbacks
        composeTestRule.setContent {
            NanoBananaAiStudioPage(
                uiState = NanoBananaUiState.Idle,
                isProSubscribed = false,
                currentCanvasBitmap = null,
                onGenerateRequested = {},
                onEditRequested = { _, _ -> },
                onApplyWallBackground = {},
                onSaveToGallery = {},
                onShareArtwork = { _, _ -> },
                onRequirePro = {}
            )
        }

        composeTestRule.onNodeWithTag("nano_banana_empty_placeholder").assertIsDisplayed()

        // Touch drag on interactive canvas draws a sketch stroke and dismisses the idle strip
        composeTestRule.onNodeWithTag("nano_banana_drawing_canvas").performTouchInput {
            swipe(
                start = Offset(centerX - 80f, centerY - 40f),
                end = Offset(centerX + 80f, centerY + 40f),
                durationMillis = 120L
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onAllNodesWithTag("nano_banana_empty_placeholder").assertCountEquals(0)

        // Tap sketch also commits cleanly
        composeTestRule.onNodeWithTag("nano_banana_drawing_canvas").performTouchInput {
            click(Offset(centerX, centerY))
        }
        composeTestRule.waitForIdle()

        // Undo first (tap) stroke then second (drag) stroke -> empty placeholder returns
        composeTestRule.onNodeWithContentDescription("Go back (Undo)").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onAllNodesWithTag("nano_banana_empty_placeholder").assertCountEquals(0)

        composeTestRule.onNodeWithContentDescription("Go back (Undo)").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("nano_banana_empty_placeholder").assertIsDisplayed()

        // Redo restores the sketch stroke
        composeTestRule.onNodeWithContentDescription("Redo").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onAllNodesWithTag("nano_banana_empty_placeholder").assertCountEquals(0)

        // Select another free style & edit prompt standalone
        val secondFreeStyle = NanoBananaPresets.STYLES[1]
        composeTestRule.onNodeWithTag("style_card_${secondFreeStyle.id}")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("nano_banana_prompt_input")
            .performScrollTo()
            .performTextReplacement("Custom standalone neon piece")
        composeTestRule.waitForIdle()

        // Delete clears both sketch strokes and prompt
        composeTestRule.onNodeWithContentDescription("Delete")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("nano_banana_empty_placeholder").assertIsDisplayed()
    }
}
