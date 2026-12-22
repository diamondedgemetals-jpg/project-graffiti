package com.example.ui

import android.content.Context
import android.graphics.Bitmap
import android.os.Looper
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.core.app.ApplicationProvider
import com.example.MainActivity
import com.example.data.GraffitiRepository
import com.example.model.AppNavigationPage
import com.example.model.GraffitiFontStyle
import com.example.model.MascotCharacter
import com.example.model.NanoBananaPresets
import com.example.model.WildstylePresets
import com.example.ui.components.AdMobBannerConfig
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
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-port-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PerPageUndoRedoDeleteTest {

    @get:Rule
    val composeTestRule = createComposeRule()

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
        AdMobBannerConfig.bypassNativeAdViewForTest = true
        dao = TestGraffitiDao()
        repository = GraffitiRepository(dao, null)
        viewModel = GraffitiViewModel(repository, context, null)
    }

    @After
    fun tearDown() {
        AdMobBannerConfig.bypassNativeAdViewForTest = false
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        Snapshot.sendApplyNotifications()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun r3_freehandPageRendersAndExecutesUndoRedoDelete() {
        viewModel.setNavigationPage(AppNavigationPage.FREEHAND_CANVAS)
        composeTestRule.setContent {
            GraffitiScreen(viewModel = viewModel)
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithContentDescription("Go back (Undo)")
            .assertIsDisplayed()
            .assertIsNotEnabled()
        composeTestRule.onNodeWithContentDescription("Redo")
            .assertIsDisplayed()
            .assertIsNotEnabled()
        composeTestRule.onNodeWithContentDescription("Delete")
            .assertIsDisplayed()
            .assertIsEnabled()

        // Draw a stroke on the freehand canvas
        composeTestRule.onNodeWithTag("freehand_draw_surface").performTouchInput {
            swipe(
                start = Offset(centerX - 100f, centerY),
                end = Offset(centerX + 100f, centerY),
                durationMillis = 120L
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("1 tags").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Go back (Undo)").assertIsEnabled()

        // Go back (Undo) undoes the stroke
        composeTestRule.onNodeWithContentDescription("Go back (Undo)").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("0 tags").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Redo").assertIsEnabled()

        // Redo reapplies the undone stroke
        composeTestRule.onNodeWithContentDescription("Redo").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("1 tags").assertIsDisplayed()

        // Delete clears the freehand work
        composeTestRule.onNodeWithContentDescription("Delete").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("0 tags").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Go back (Undo)").assertIsNotEnabled()
        composeTestRule.onNodeWithContentDescription("Redo").assertIsNotEnabled()
    }

    @Test
    fun r3_wildstylePageRendersAndExecutesUndoRedoDeleteWithoutFlooding() {
        viewModel.setNavigationPage(AppNavigationPage.WILDSTYLE_STUDIO)
        composeTestRule.setContent {
            GraffitiScreen(viewModel = viewModel)
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithContentDescription("Go back (Undo)")
            .assertIsDisplayed()
            .assertIsNotEnabled()
        composeTestRule.onNodeWithContentDescription("Redo")
            .assertIsDisplayed()
            .assertIsNotEnabled()
        composeTestRule.onNodeWithContentDescription("Delete")
            .assertIsDisplayed()
            .assertIsEnabled()

        val initialFont = viewModel.config.value.fontStyle
        val initialText = viewModel.config.value.text

        // Select a template -> commits discrete snapshot
        val template = WildstylePresets.TEMPLATES.first { !it.isPro && it.id == "times_square_neon" }
        composeTestRule.onNodeWithTag("wildstyle_template_${template.id}")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals(template.fontStyle, viewModel.config.value.fontStyle)
        assertTrue(viewModel.canUndoWildstyle.value)

        // Undo restores initial fontStyle
        composeTestRule.onNodeWithContentDescription("Go back (Undo)").performClick()
        composeTestRule.waitForIdle()
        assertEquals(initialFont, viewModel.config.value.fontStyle)
        assertTrue(viewModel.canRedoWildstyle.value)

        // Redo reapplies template fontStyle
        composeTestRule.onNodeWithContentDescription("Redo").performClick()
        composeTestRule.waitForIdle()
        assertEquals(template.fontStyle, viewModel.config.value.fontStyle)

        // Drag lettering continuously on Wildstyle canvas -> commits ONLY 1 discrete snapshot (no 60Hz flooding)
        val initialX = viewModel.config.value.letterNormX
        composeTestRule.onNodeWithTag("graffiti_canvas").performTouchInput {
            swipe(
                start = Offset(centerX, centerY),
                end = Offset(centerX + 90f, centerY - 30f),
                durationMillis = 150L
            )
        }
        composeTestRule.waitForIdle()
        val draggedX = viewModel.config.value.letterNormX
        assertTrue("Lettering drag must move letterNormX", draggedX != initialX)

        // One undo click must revert the entire drag back to initialX (proves no per-frame snapshot flooding)
        composeTestRule.onNodeWithContentDescription("Go back (Undo)").performClick()
        composeTestRule.waitForIdle()
        assertEquals(initialX, viewModel.config.value.letterNormX, 0.001f)

        // One more undo returns to initialFont, verifying no extra drag frames remain on stack
        composeTestRule.onNodeWithContentDescription("Go back (Undo)").performClick()
        composeTestRule.waitForIdle()
        assertEquals(initialFont, viewModel.config.value.fontStyle)
        assertFalse(viewModel.canUndoWildstyle.value)

        // Delete clears text, mascot, strokes, and custom items (and is undoable)
        viewModel.setFontStyle(GraffitiFontStyle.MOST_WASTED)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithContentDescription("Delete").performClick()
        composeTestRule.waitForIdle()
        assertEquals("", viewModel.config.value.text)
        assertEquals(MascotCharacter.NONE, viewModel.config.value.mascot)
        assertTrue(viewModel.config.value.freehandStrokes.isEmpty())
        assertTrue(viewModel.canUndoWildstyle.value)

        composeTestRule.onNodeWithContentDescription("Go back (Undo)").performClick()
        composeTestRule.waitForIdle()
        assertEquals(initialText, viewModel.config.value.text)

        // Bounded history cap check (MAX_HISTORY_SNAPSHOTS = 10) with custom wall bitmap never crashes or recycles
        val wallBmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        viewModel.applyCustomWallBitmap(wallBmp)
        repeat(15) { idx ->
            viewModel.setFillColor(idx % 5)
        }
        assertFalse("Bitmap referenced by history must not be recycled", wallBmp.isRecycled)
    }

    @Test
    fun r3_nanoBananaPageRendersAndExecutesUndoRedoDelete() {
        viewModel.setNavigationPage(AppNavigationPage.NANO_BANANA_AI)
        composeTestRule.setContent {
            GraffitiScreen(viewModel = viewModel)
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithContentDescription("Go back (Undo)")
            .assertIsDisplayed()
            .assertIsNotEnabled()
        composeTestRule.onNodeWithContentDescription("Redo")
            .assertIsDisplayed()
            .assertIsNotEnabled()
        composeTestRule.onNodeWithContentDescription("Delete")
            .assertIsDisplayed()
            .assertIsEnabled()

        // Sketch directly on Nano Banana workspace canvas
        composeTestRule.onNodeWithTag("nano_banana_drawing_canvas").performTouchInput {
            swipe(
                start = Offset(centerX - 80f, centerY - 20f),
                end = Offset(centerX + 80f, centerY + 20f),
                durationMillis = 120L
            )
        }
        composeTestRule.waitForIdle()
        assertEquals(1, viewModel.nanoBananaSketchStrokes.value.size)
        assertTrue(viewModel.canUndoNanoBanana.value)

        // Select another style as well
        val style2 = NanoBananaPresets.STYLES[2]
        composeTestRule.onNodeWithTag("style_card_${style2.id}")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals(style2.id, viewModel.nanoBananaSelectedStyleId.value)

        // Undo reverts style selection
        composeTestRule.onNodeWithContentDescription("Go back (Undo)")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals(NanoBananaPresets.STYLES[0].id, viewModel.nanoBananaSelectedStyleId.value)

        // Redo reapplies style selection
        composeTestRule.onNodeWithContentDescription("Redo")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals(style2.id, viewModel.nanoBananaSelectedStyleId.value)

        // Undo again removes sketch stroke
        composeTestRule.onNodeWithContentDescription("Go back (Undo)")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        assertTrue(viewModel.nanoBananaSketchStrokes.value.isEmpty())

        // Redo restores sketch stroke
        composeTestRule.onNodeWithContentDescription("Redo")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, viewModel.nanoBananaSketchStrokes.value.size)

        // Delete clears sketch strokes, prompt, and resets Nano Banana state to Idle
        composeTestRule.onNodeWithContentDescription("Delete")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        assertTrue(viewModel.nanoBananaSketchStrokes.value.isEmpty())
        assertEquals("", viewModel.nanoBananaPrompt.value)
        assertTrue(viewModel.nanoBananaUiState.value is NanoBananaUiState.Idle)
    }
}
