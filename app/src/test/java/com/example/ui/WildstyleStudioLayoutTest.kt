package com.example.ui

import android.content.Context
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.MainActivity
import com.example.data.GraffitiRepository
import com.example.model.AppNavigationPage
import com.example.model.GraffitiConfig
import com.example.model.GraffitiFontStyle
import com.example.model.GraffitiPalettes
import com.example.model.WildstylePresets
import com.example.ui.components.AdMobBannerConfig
import com.example.ui.components.WildstyleStudioPage
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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
class WildstyleStudioLayoutTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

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
    }

    @After
    fun tearDown() {
        AdMobBannerConfig.bypassNativeAdViewForTest = false
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        Snapshot.sendApplyNotifications()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun r1_livePieceMonitorHeaderRemovedAndCanvasExpandsFullScreen() {
        var configState by mutableStateOf(GraffitiConfig())

        composeTestRule.setContent {
            WildstyleStudioPage(
                config = configState,
                isProSubscribed = false,
                presetTags = GraffitiPalettes.PRESET_TAGS,
                onUpdateConfig = { configState = it },
                onRandomize = {},
                onReshuffleSplats = {},
                onSaveRequested = {},
                onSavePdfRequested = {},
                onSaveBlackbookRequested = {},
                onShareRequested = {},
                onRequirePro = {}
            )
        }

        // "LIVE PIECE MONITOR" header must not appear anywhere on the Wildstyle page
        composeTestRule
            .onAllNodesWithText("LIVE PIECE MONITOR", substring = true, ignoreCase = true)
            .assertCountEquals(0)
        composeTestRule
            .onAllNodesWithText("Sister Spray", substring = true, ignoreCase = true)
            .assertCountEquals(1) // Only the selectable font option in the style picker/selector, zero top monitor header

        val pageBounds = composeTestRule.onNodeWithTag("wildstyle_studio_page").getUnclippedBoundsInRoot()
        val fullscreenBounds = composeTestRule.onNodeWithTag("wildstyle_fullscreen_canvas").getUnclippedBoundsInRoot()
        val canvasBounds = composeTestRule.onNodeWithTag("graffiti_canvas").getUnclippedBoundsInRoot()
        val bottomControlsBounds = composeTestRule.onNodeWithTag("wildstyle_bottom_controls").getUnclippedBoundsInRoot()

        val pageHeight = (pageBounds.bottom - pageBounds.top).value
        val unobstructedHeight = (bottomControlsBounds.top - canvasBounds.top).value
        val unobstructedRatio = unobstructedHeight / pageHeight

        assertEquals(
            "Wildstyle fullscreen canvas must start flush at top of page (0dp header space)",
            pageBounds.top.value,
            fullscreenBounds.top.value,
            1.5f
        )
        assertTrue(
            "Wildstyle canvas unobstructed height above collapsed bottom controls ($unobstructedHeight dp / $pageHeight dp = ${(unobstructedRatio * 100).toInt()}%) must be >= 75%",
            unobstructedRatio >= 0.75f
        )
    }

    @Test
    fun r1_tagInputDefaultsToGraffitiEditsCleanlyAndStyleSelectionPreservesEditedText() {
        var configState by mutableStateOf(GraffitiConfig())

        composeTestRule.setContent {
            WildstyleStudioPage(
                config = configState,
                isProSubscribed = false,
                presetTags = GraffitiPalettes.PRESET_TAGS,
                onUpdateConfig = { configState = it },
                onRandomize = {},
                onReshuffleSplats = {},
                onSaveRequested = {},
                onSavePdfRequested = {},
                onSaveBlackbookRequested = {},
                onShareRequested = {},
                onRequirePro = {}
            )
        }

        // Default text is "GRAFFITI" inside the editable piece name field
        composeTestRule.onNodeWithTag("wildstyle_tag_input")
            .assertIsDisplayed()
            .assertTextContains("GRAFFITI")

        // Edit the piece name cleanly to "KINGZ"
        composeTestRule.onNodeWithTag("wildstyle_tag_input")
            .performTextReplacement("KINGZ")
        composeTestRule.waitForIdle()
        assertEquals("KINGZ", configState.text)

        // Select a Wildstyle template from wildstyle_style_picker -> updates artwork config while preserving edited text
        val targetTemplate = WildstylePresets.TEMPLATES.first { !it.isPro && it.id == "brooklyn_bubble" }
        composeTestRule.onNodeWithTag("wildstyle_style_picker").assertIsDisplayed()
        composeTestRule.onNodeWithTag("wildstyle_template_${targetTemplate.id}")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        assertEquals(targetTemplate.id, configState.masterStyleId)
        assertEquals(targetTemplate.fontStyle, configState.fontStyle)
        assertEquals(targetTemplate.fillColorIndex, configState.fillColorIndex)
        assertEquals("KINGZ", configState.text)

        // Select a quick font style pill -> updates fontStyle while still preserving "KINGZ"
        composeTestRule.onNodeWithTag("wildstyle_quick_font_${GraffitiFontStyle.URBAN_JUNGLE.name}")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        assertEquals(GraffitiFontStyle.URBAN_JUNGLE, configState.fontStyle)
        assertEquals("KINGZ", configState.text)
    }

    @Test
    fun r1_performScrollToReachesWallChipsAndSaveButtonsInBottomControls() {
        var configState by mutableStateOf(GraffitiConfig())
        var saveClicks = 0
        var blackbookClicks = 0
        var pdfClicks = 0
        var shareClicks = 0

        composeTestRule.setContent {
            WildstyleStudioPage(
                config = configState,
                isProSubscribed = true,
                hasPaidAccess = true,
                presetTags = GraffitiPalettes.PRESET_TAGS,
                onUpdateConfig = { configState = it },
                onRandomize = {},
                onReshuffleSplats = {},
                onSaveRequested = { saveClicks++ },
                onSavePdfRequested = { pdfClicks++ },
                onSaveBlackbookRequested = { blackbookClicks++ },
                onShareRequested = { shareClicks++ },
                onRequirePro = {}
            )
        }

        val redBrickIdx = GraffitiPalettes.WALLS.indexOfFirst { it.name.contains("Red Brick", ignoreCase = true) }
        assertNotEquals(-1, redBrickIdx)

        composeTestRule.onNodeWithTag("wildstyle_wall_chip_RED_BRICK")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals(redBrickIdx, configState.wallIndex)

        composeTestRule.onNodeWithTag("btn_wildstyle_save_gallery")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeTestRule.onNodeWithTag("btn_wildstyle_save_blackbook")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeTestRule.onNodeWithTag("btn_wildstyle_pdf")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeTestRule.onNodeWithTag("btn_wildstyle_share")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()

        assertEquals(1, saveClicks)
        assertEquals(1, blackbookClicks)
        assertEquals(1, pdfClicks)
        assertEquals(1, shareClicks)
    }

    @Test
    fun r1_r5_fullGraffitiScreenWildstyleMaintainsNonOverlappingBannerAndFullHeightCanvas() {
        val dao = TestGraffitiDao()
        val repository = GraffitiRepository(dao, null)
        val viewModel = GraffitiViewModel(repository, context, null)
        viewModel.setNavigationPage(AppNavigationPage.WILDSTYLE_STUDIO)

        composeTestRule.setContent {
            GraffitiScreen(viewModel = viewModel)
        }
        composeTestRule.waitForIdle()

        composeTestRule
            .onAllNodesWithText("LIVE PIECE MONITOR", substring = true, ignoreCase = true)
            .assertCountEquals(0)

        val canvasBounds = composeTestRule.onNodeWithTag("graffiti_canvas").getUnclippedBoundsInRoot()
        val bottomControlsBounds = composeTestRule.onNodeWithTag("wildstyle_bottom_controls").getUnclippedBoundsInRoot()
        val bannerBounds = composeTestRule.onNodeWithTag("admob_banner_container").getUnclippedBoundsInRoot()

        assertTrue(
            "Banner top (${bannerBounds.top}) must not overlap Wildstyle bottom controls (${bottomControlsBounds.bottom})",
            bannerBounds.top >= bottomControlsBounds.bottom - 1.dp
        )
        assertTrue(
            "Unobstructed canvas height above bottom controls must remain spacious (>= 500dp on 915dp viewport)",
            (bottomControlsBounds.top - canvasBounds.top).value >= 500f
        )
    }
}
