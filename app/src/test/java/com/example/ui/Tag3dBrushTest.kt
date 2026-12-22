package com.example.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.core.app.ApplicationProvider
import com.example.data.SavedGraffiti
import com.example.engine.GraffitiBrushEngine
import com.example.engine.GraffitiRenderer
import com.example.model.BrushType
import com.example.model.DrawPoint
import com.example.model.ExtrusionDirection
import com.example.model.FreehandStroke
import com.example.model.GraffitiConfig
import com.example.model.Tag3dFillMode
import com.example.model.WallType
import com.example.ui.components.FreehandDrawingCanvas
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Tag3dBrushTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private fun countNonTransparentPixels(bmp: Bitmap): Int {
        var count = 0
        val pixels = IntArray(bmp.width * bmp.height)
        bmp.getPixels(pixels, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        for (p in pixels) {
            if (AndroidColor.alpha(p) > 0) count++
        }
        return count
    }

    @Test
    fun t1_enumPositionAndMetadata() {
        val values = BrushType.values().toList()
        val chiselIdx = values.indexOf(BrushType.CHISEL)
        val tag3dIdx = values.indexOf(BrushType.TAG_3D)
        assertEquals("TAG_3D must appear right after CHISEL", chiselIdx + 1, tag3dIdx)
        assertEquals("tag_3d", BrushType.TAG_3D.id)
        assertEquals("3D Tag", BrushType.TAG_3D.displayName)
        assertEquals("Fill, outline & 3D shadow in one stroke", BrushType.TAG_3D.iconDesc)
        assertEquals(18f, BrushType.TAG_3D.defaultSize, 0.001f)
    }

    @Test
    fun t2_t6_renderThreePassesDropClosePointsAndCacheShadow() {
        // Drop points closer than 2px apart
        val raw = listOf(
            DrawPoint(50f, 50f),
            DrawPoint(50.6f, 50.6f), // < 2px
            DrawPoint(51.1f, 51.0f), // < 2px from (50,50)
            DrawPoint(120f, 60f),
            DrawPoint(120.5f, 60.2f), // < 2px
            DrawPoint(180f, 120f)
        )
        assertEquals(3, GraffitiBrushEngine.filterClosePoints(raw, 2f).size)

        // Render Solid, Gradient, Chrome across all 4 directions
        for (mode in Tag3dFillMode.values()) {
            for (dir in ExtrusionDirection.values()) {
                val stroke = FreehandStroke(
                    brushType = BrushType.TAG_3D,
                    color = AndroidColor.WHITE,
                    strokeWidth = 18f,
                    points = raw,
                    depth3d = 18,
                    direction3d = dir,
                    outlineColor3d = AndroidColor.BLACK,
                    shadowColor3d = AndroidColor.RED,
                    fillMode3d = mode,
                    gradientColor3d = AndroidColor.CYAN
                )
                val bmp1 = Bitmap.createBitmap(320, 240, Bitmap.Config.ARGB_8888)
                val bmp2 = Bitmap.createBitmap(320, 240, Bitmap.Config.ARGB_8888)
                GraffitiBrushEngine.drawStroke(Canvas(bmp1), stroke)
                GraffitiBrushEngine.drawStroke(Canvas(bmp2), stroke) // exercises shadow bitmap cache
                assertTrue("TAG_3D ($mode, $dir) should draw pixels", countNonTransparentPixels(bmp1) > 1000)
                assertTrue("Cached replay must match pixel-for-pixel", bmp1.sameAs(bmp2))
                bmp1.recycle()
                bmp2.recycle()
            }
        }
    }

    @Test
    fun t3_t4_t5_t7_uiZeroLayoutShiftVipGatingAndThreeLetterTagUndoRedoWallSave() {
        var saveCalls = 0
        var savedBitmap: Bitmap? = null
        var savedWall: WallType? = null
        var proPrompts = 0

        composeTestRule.setContent {
            FreehandDrawingCanvas(
                isProSubscribed = false,
                hasPaidAccess = true,
                onSaveRequested = { bmp, wall ->
                    saveCalls++
                    savedBitmap = bmp
                    savedWall = wall
                },
                onRequirePro = { proPrompts++ }
            )
        }

        // Controls hidden before selecting 3D Tag
        composeTestRule.onNodeWithTag("chip_brush_tag_3d").assertIsDisplayed()
        composeTestRule.onNodeWithTag("panel_tag3d_controls").assertDoesNotExist()

        val boundsBefore = composeTestRule.onNodeWithTag("freehand_draw_surface")
            .fetchSemanticsNode().boundsInRoot

        // Select 3D Tag (free for everyone — no paywall prompt)
        composeTestRule.onNodeWithTag("chip_brush_tag_3d").performClick()
        assertEquals(0, proPrompts)
        composeTestRule.onNodeWithTag("panel_tag3d_controls").assertIsDisplayed()
        composeTestRule.onNodeWithTag("slider_tag3d_depth").assertIsDisplayed()

        // Zero layout shift
        val boundsAfter = composeTestRule.onNodeWithTag("freehand_draw_surface")
            .fetchSemanticsNode().boundsInRoot
        assertEquals(boundsBefore.height, boundsAfter.height, 0.5f)

        // VIP gating: Gradient & Chrome trigger paywall when not subscribed
        composeTestRule.onNodeWithTag("list_tag3d_controls")
            .performScrollToNode(hasTestTag("chip_tag3d_fill_GRADIENT"))
        composeTestRule.onNodeWithTag("chip_tag3d_fill_GRADIENT").performClick()
        assertEquals(1, proPrompts)
        composeTestRule.onNodeWithTag("list_tag3d_controls")
            .performScrollToNode(hasTestTag("chip_tag3d_fill_CHROME"))
        composeTestRule.onNodeWithTag("chip_tag3d_fill_CHROME").performClick()
        assertEquals(2, proPrompts)

        // Draw a 3-letter tag (3 strokes)
        composeTestRule.onNodeWithTag("freehand_draw_surface").performTouchInput {
            swipe(Offset(width * 0.15f, height * 0.25f), Offset(width * 0.25f, height * 0.55f), 80)
        }
        composeTestRule.onNodeWithTag("freehand_draw_surface").performTouchInput {
            swipe(Offset(width * 0.40f, height * 0.25f), Offset(width * 0.50f, height * 0.55f), 80)
        }
        composeTestRule.onNodeWithTag("freehand_draw_surface").performTouchInput {
            swipe(Offset(width * 0.65f, height * 0.25f), Offset(width * 0.75f, height * 0.55f), 80)
        }
        composeTestRule.onNodeWithText("3 tags").assertIsDisplayed()

        // Undo → Redo
        composeTestRule.onNodeWithTag("btn_draw_undo").performClick()
        composeTestRule.onNodeWithText("2 tags").assertIsDisplayed()
        composeTestRule.onNodeWithTag("btn_draw_redo").performClick()
        composeTestRule.onNodeWithText("3 tags").assertIsDisplayed()

        // Change wall & Save Art
        composeTestRule.onNodeWithTag("draw_wall_DARK_SLATE").performClick()
        composeTestRule.onNodeWithTag("btn_draw_save_art").performClick()
        assertEquals(1, saveCalls)
        assertNotNull(savedBitmap)
        assertEquals(WallType.DARK_SLATE, savedWall)
    }

    @Test
    fun t7_blackbookRoundTripAndPngExportMatchScreen() {
        val w = 640
        val h = 420
        val tagStrokes = listOf(
            // Letter 1 ("T")
            FreehandStroke(
                brushType = BrushType.TAG_3D,
                color = AndroidColor.WHITE,
                strokeWidth = 18f,
                points = listOf(DrawPoint(90f, 120f), DrawPoint(190f, 120f), DrawPoint(140f, 120f), DrawPoint(140f, 260f)),
                depth3d = 18,
                direction3d = ExtrusionDirection.DOWN_RIGHT,
                outlineColor3d = AndroidColor.BLACK,
                shadowColor3d = AndroidColor.BLACK
            ),
            // Letter 2 ("A")
            FreehandStroke(
                brushType = BrushType.TAG_3D,
                color = AndroidColor.WHITE,
                strokeWidth = 18f,
                points = listOf(DrawPoint(240f, 260f), DrawPoint(290f, 120f), DrawPoint(340f, 260f)),
                depth3d = 18,
                direction3d = ExtrusionDirection.DOWN_RIGHT,
                outlineColor3d = AndroidColor.BLACK,
                shadowColor3d = AndroidColor.BLACK
            ),
            // Letter 3 ("G")
            FreehandStroke(
                brushType = BrushType.TAG_3D,
                color = AndroidColor.WHITE,
                strokeWidth = 18f,
                points = listOf(DrawPoint(460f, 130f), DrawPoint(400f, 140f), DrawPoint(395f, 250f), DrawPoint(465f, 255f), DrawPoint(465f, 200f)),
                depth3d = 24,
                direction3d = ExtrusionDirection.DOWN_LEFT,
                outlineColor3d = AndroidColor.BLACK,
                shadowColor3d = AndroidColor.MAGENTA,
                fillMode3d = Tag3dFillMode.GRADIENT,
                gradientColor3d = AndroidColor.CYAN
            )
        )

        // Blackbook save & restore round-trip
        val config = GraffitiConfig(
            text = "TAG",
            freehandStrokes = tagStrokes
        )
        val saved = SavedGraffiti.fromConfig("3D Tag Piece", config)
        val restored = saved.toConfig()
        assertEquals(3, restored.freehandStrokes.size)
        assertEquals(BrushType.TAG_3D, restored.freehandStrokes[2].brushType)
        assertEquals(24, restored.freehandStrokes[2].depth3d)
        assertEquals(ExtrusionDirection.DOWN_LEFT, restored.freehandStrokes[2].direction3d)
        assertEquals(Tag3dFillMode.GRADIENT, restored.freehandStrokes[2].fillMode3d)

        // Render live bitmap vs restored Blackbook strokes
        val liveBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val restoredBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val liveCv = Canvas(liveBmp)
        val restoredCv = Canvas(restoredBmp)
        tagStrokes.forEach { GraffitiBrushEngine.drawStroke(liveCv, it) }
        restored.freehandStrokes.forEach { GraffitiBrushEngine.drawStroke(restoredCv, it) }

        assertTrue("3-letter 3D Tag should render substantial pixels", countNonTransparentPixels(liveBmp) > 6000)
        assertTrue("Blackbook restored strokes must match live render pixel-for-pixel", liveBmp.sameAs(restoredBmp))

        // Composite onto wall and export PNG
        val composited = GraffitiBrushEngine.compositeArtwork(w, h, WallType.DARK_SLATE, liveBmp, context)
        val out = ByteArrayOutputStream()
        assertTrue(composited.compress(Bitmap.CompressFormat.PNG, 100, out))
        assertTrue("Exported PNG should be non-empty", out.size() > 1000)

        // Also verify full GraffitiRenderer pipeline renders restored Blackbook config cleanly
        val fullBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        GraffitiRenderer.drawGraffiti(Canvas(fullBmp), w, h, restored, isPreview = false, context = context)
        assertTrue(countNonTransparentPixels(fullBmp) > 10_000)

        liveBmp.recycle()
        restoredBmp.recycle()
        composited.recycle()
        fullBmp.recycle()
    }
}
