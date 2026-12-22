package com.example.ui

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Looper
import android.view.WindowManager
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import com.example.billing.EntitlementIntegrityVerifier
import com.example.billing.GraffitiBillingManager
import com.example.data.GraffitiRepository
import com.example.data.SavedGraffiti
import com.example.engine.GraffitiBrushEngine
import com.example.engine.GraffitiRenderer
import com.example.engine.StickerFormat
import com.example.engine.StickerSheetLayout
import com.example.model.BrushType
import com.example.model.DrawPoint
import com.example.model.DripDrop
import com.example.model.FreehandStroke
import com.example.model.GraffitiConfig
import com.example.model.GraffitiPalettes
import com.example.model.SubscriptionTier
import com.example.model.UserWalletState
import com.example.model.WallType
import com.example.ui.components.ExportBottomSheet
import com.example.ui.components.FreehandDrawingCanvas
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.io.OutputStream

@Implements(FileProvider::class)
class ShadowAndroidFileProvider {
    companion object {
        @JvmStatic
        @Implementation
        fun getUriForFile(context: Context, authority: String, file: File): Uri {
            return Uri.fromFile(file)
        }
    }
}

@Implements(PdfDocument::class)
class ShadowAndroidPdfDocument {
    private val pageInfos = mutableListOf<PdfDocument.PageInfo>()
    private val pageBitmaps = mutableListOf<Bitmap>()
    private var activePage: PdfDocument.Page? = null
    private var closed = false

    @Implementation
    fun __constructor__() {
        pageInfos.clear()
        pageBitmaps.clear()
        activePage = null
        closed = false
    }

    @Implementation
    fun startPage(pageInfo: PdfDocument.PageInfo): PdfDocument.Page {
        check(!closed) { "document is closed!" }
        check(activePage == null) { "Current page not closed!" }
        val bmp = Bitmap.createBitmap(
            pageInfo.pageWidth.coerceAtLeast(1),
            pageInfo.pageHeight.coerceAtLeast(1),
            Bitmap.Config.ARGB_8888
        )
        pageBitmaps.add(bmp)
        val canvas = Canvas(bmp)
        val ctor = PdfDocument.Page::class.java.getDeclaredConstructor(
            Canvas::class.java,
            PdfDocument.PageInfo::class.java
        ).apply { isAccessible = true }
        val page = ctor.newInstance(canvas, pageInfo)
        activePage = page
        return page
    }

    @Implementation
    fun finishPage(page: PdfDocument.Page) {
        check(!closed) { "document is closed!" }
        check(activePage === page) { "invalid page" }
        pageInfos.add(page.info)
        activePage = null
    }

    @Implementation
    fun getPages(): List<PdfDocument.PageInfo> = pageInfos.toList()

    @Implementation
    fun writeTo(out: OutputStream) {
        check(!closed) { "document is closed!" }
        check(activePage == null) { "Current page not closed!" }
        out.write("%PDF-1.4\n%%EOF\n".toByteArray(Charsets.US_ASCII))
        out.flush()
    }

    @Implementation
    fun close() {
        closed = true
        activePage = null
        pageBitmaps.forEach { if (!it.isRecycled) it.recycle() }
        pageBitmaps.clear()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FatCapAndStickerStudioTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var dao: TestGraffitiDao
    private lateinit var repository: GraffitiRepository

    private val fatCapNozzles = listOf(
        BrushType.NY_FAT,
        BrushType.ASTRO_FAT,
        BrushType.PINK_DOT,
        BrushType.SKINNY_OUTLINE
    )

    private val autoStyleBrushes = listOf(
        BrushType.BUBBLE_THROWUP,
        BrushType.CHROME_BURNER,
        BrushType.WILDSTYLE_AUTO_3D,
        BrushType.NEON_LASER,
        BrushType.TWO_TONE_FADE,
        BrushType.SLAP_HANDSTYLE,
        BrushType.BUBBLE_TWIST_3D
    )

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
    }

    @After
    fun tearDown() {
        GraffitiRenderer.customBackgroundBitmap = null
        Snapshot.sendApplyNotifications()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    private fun countNonTransparentPixels(bmp: Bitmap): Int {
        var count = 0
        val pixels = IntArray(bmp.width * bmp.height)
        bmp.getPixels(pixels, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        for (p in pixels) {
            if (AndroidColor.alpha(p) > 0) count++
        }
        return count
    }

    private fun createSampleArtworkBitmap(width: Int = 400, height: Int = 300): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.CYAN
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(40f, 50f, width - 40f, height - 50f, 24f, 24f, paint)
        paint.color = AndroidColor.MAGENTA
        canvas.drawCircle(width * 0.5f, height * 0.5f, 60f, paint)
        return bmp
    }

    private fun createPaidViewModel(): GraffitiViewModel {
        EntitlementIntegrityVerifier.sealWalletStateForTest(
            context,
            UserWalletState(
                tier = SubscriptionTier.STREET_KING_ANNUAL,
                aiCredits = 45,
                hasPaidCreditPack = true
            )
        )
        return GraffitiViewModel(repository, context, null)
    }

    private fun ensureTagVisibleInHorizontalList(targetTag: String, orderedTags: List<String>) {
        fun isDisplayed(): Boolean = try {
            composeTestRule.onNodeWithTag(targetTag).assertIsDisplayed()
            true
        } catch (_: AssertionError) {
            false
        }

        var attempts = 0
        while (!isDisplayed() && attempts < 12) {
            if (composeTestRule.onAllNodesWithTag(targetTag).fetchSemanticsNodes().isNotEmpty()) {
                runCatching { composeTestRule.onNodeWithTag(targetTag).performScrollTo() }
                composeTestRule.waitForIdle()
                if (isDisplayed()) break
            }
            val visibleAnchors = orderedTags.filter { tag ->
                try {
                    composeTestRule.onNodeWithTag(tag).assertIsDisplayed()
                    true
                } catch (_: AssertionError) {
                    false
                }
            }
            val anchorTag = visibleAnchors.firstOrNull()
                ?: orderedTags.firstOrNull {
                    composeTestRule.onAllNodesWithTag(it).fetchSemanticsNodes().isNotEmpty()
                }
                ?: break
            composeTestRule.onNodeWithTag(anchorTag).performTouchInput { swipeLeft() }
            composeTestRule.waitForIdle()
            attempts++
        }
        composeTestRule.onNodeWithTag(targetTag).assertIsDisplayed()
    }

    // =========================================================================
    // R1: Fat Cap Nozzles & 6 Auto-Style Digital Graffiti Brushes
    // =========================================================================

    @Test
    fun r1_brushEnumOrderingAndMetadata() {
        val values = BrushType.values().toList()
        val chiselIdx = values.indexOf(BrushType.CHISEL)
        val tag3dIdx = values.indexOf(BrushType.TAG_3D)
        assertEquals("BrushType.TAG_3D must remain immediately after CHISEL", chiselIdx + 1, tag3dIdx)

        assertEquals(fatCapNozzles.size, 4)
        assertEquals(autoStyleBrushes.size, 7)
        assertEquals(autoStyleBrushes, BrushType.AUTO_STYLE_BRUSHES)
        assertTrue(BrushType.BUBBLE_TWIST_3D.isPro)
        assertTrue(BrushType.TWO_TONE_FADE.isPro)
        assertTrue(BrushType.ASTRO_FAT.isPro)
        assertTrue(BrushType.FLARE_CAP.isPro)
        assertTrue(BrushType.MOP.isPro)
        assertEquals(BrushType.TAG_3D, BrushType.CAP_BRUSHES[2])
        assertTrue(BrushType.CAP_BRUSHES.containsAll(fatCapNozzles))

        for (cap in fatCapNozzles) {
            assertFalse("${cap.name} must not be marked isAutoStyle", cap.isAutoStyle)
            assertTrue("${cap.name} must be marked isCapNozzle", cap.isCapNozzle)
        }
        for (style in autoStyleBrushes) {
            assertTrue("${style.name} must be marked isAutoStyle", style.isAutoStyle)
            assertFalse("${style.name} must not be marked isCapNozzle", style.isCapNozzle)
        }
        assertFalse(BrushType.ERASER.isAutoStyle)
        assertFalse(BrushType.ERASER.isCapNozzle)
    }

    @Test
    fun r1_allFatCapsAndAutoStylesRenderTapDragUndoRedoAndSavedGraffitiRoundTrip() {
        val allNewBrushes = fatCapNozzles + autoStyleBrushes
        val customSecondary = AndroidColor.rgb(255, 220, 0)
        val customHalo = AndroidColor.rgb(0, 255, 180)

        val undoStack = mutableListOf<FreehandStroke>()
        val redoStack = mutableListOf<FreehandStroke>()

        for ((index, brush) in allNewBrushes.withIndex()) {
            // 1. Single-point tap
            val tapStroke = FreehandStroke(
                brushType = brush,
                color = AndroidColor.rgb(255, 80, 180),
                strokeWidth = brush.defaultSize,
                points = listOf(DrawPoint(160f, 120f)),
                effectSeed = 100L + index,
                secondaryColor = customSecondary,
                haloColor = customHalo
            )
            val tapBmp = Bitmap.createBitmap(320, 240, Bitmap.Config.ARGB_8888)
            GraffitiBrushEngine.drawStroke(Canvas(tapBmp), tapStroke)
            assertTrue(
                "${brush.name} 1-point tap must render non-empty pixels",
                countNonTransparentPixels(tapBmp) > 0
            )
            tapBmp.recycle()

            // 2. Multi-point drag (horizontal-only for CHROME_BURNER; empty drips for auto-dripping SLAP_HANDSTYLE)
            val dragPoints = when (brush) {
                BrushType.CHROME_BURNER -> listOf(
                    DrawPoint(30f, 120f),
                    DrawPoint(110f, 120f),
                    DrawPoint(190f, 120f),
                    DrawPoint(280f, 120f)
                )
                BrushType.SLAP_HANDSTYLE -> listOf(
                    DrawPoint(40f, 60f),
                    DrawPoint(100f, 70f),
                    DrawPoint(160f, 65f),
                    DrawPoint(220f, 72f),
                    DrawPoint(270f, 68f)
                )
                else -> listOf(
                    DrawPoint(40f, 70f),
                    DrawPoint(120f, 130f),
                    DrawPoint(200f, 90f),
                    DrawPoint(280f, 160f)
                )
            }

            val dragStroke = FreehandStroke(
                brushType = brush,
                color = AndroidColor.rgb(0, 220, 255),
                strokeWidth = brush.defaultSize,
                points = dragPoints,
                drips = emptyList(),
                effectSeed = 500L + index,
                secondaryColor = customSecondary,
                haloColor = customHalo
            )
            val dragBmp = Bitmap.createBitmap(320, 240, Bitmap.Config.ARGB_8888)
            GraffitiBrushEngine.drawStroke(Canvas(dragBmp), dragStroke)
            val nonTransparentCount = countNonTransparentPixels(dragBmp)
            assertTrue(
                "${brush.name} multi-point drag must render non-empty pixels (got $nonTransparentCount)",
                nonTransparentCount > 100
            )

            if (brush == BrushType.SLAP_HANDSTYLE) {
                // Verify auto-drips extend below the stroke baseline even when drips is empty
                var lowestPixelY = -1
                for (y in 0 until dragBmp.height) {
                    for (x in 0 until dragBmp.width) {
                        if (AndroidColor.alpha(dragBmp.getPixel(x, y)) > 0) {
                            lowestPixelY = maxOf(lowestPixelY, y)
                        }
                    }
                }
                assertTrue(
                    "SLAP_HANDSTYLE with empty drips must auto-generate gravity drips below stroke (lowestY=$lowestPixelY)",
                    lowestPixelY > 110
                )
            }

            undoStack.add(dragStroke)
            dragBmp.recycle()
        }

        // 3. In-memory Undo / Redo preserving secondaryColor & haloColor
        val beforeUndoBmp = Bitmap.createBitmap(320, 240, Bitmap.Config.ARGB_8888)
        val beforeCanvas = Canvas(beforeUndoBmp)
        undoStack.forEach { GraffitiBrushEngine.drawStroke(beforeCanvas, it) }

        val popped = undoStack.removeAt(undoStack.lastIndex)
        redoStack.add(popped)
        val redone = redoStack.removeAt(redoStack.lastIndex)
        assertEquals(customSecondary, redone.secondaryColor)
        assertEquals(customHalo, redone.haloColor)
        undoStack.add(redone)

        val afterRedoBmp = Bitmap.createBitmap(320, 240, Bitmap.Config.ARGB_8888)
        val afterCanvas = Canvas(afterRedoBmp)
        undoStack.forEach { GraffitiBrushEngine.drawStroke(afterCanvas, it) }

        // Auto-style strokes with deterministic seeds & non-random nozzles match cleanly;
        // verify full stack renders non-empty and last auto-style stroke matches pixel-for-pixel
        assertTrue(countNonTransparentPixels(afterRedoBmp) > 1000)
        val lastAuto = undoStack.last()
        val liveAutoBmp = Bitmap.createBitmap(320, 240, Bitmap.Config.ARGB_8888)
        val redoAutoBmp = Bitmap.createBitmap(320, 240, Bitmap.Config.ARGB_8888)
        GraffitiBrushEngine.drawStroke(Canvas(liveAutoBmp), popped)
        GraffitiBrushEngine.drawStroke(Canvas(redoAutoBmp), redone)
        assertTrue("Undo/redo of ${lastAuto.brushType.name} must replay deterministically", liveAutoBmp.sameAs(redoAutoBmp))
        beforeUndoBmp.recycle()
        afterRedoBmp.recycle()
        liveAutoBmp.recycle()
        redoAutoBmp.recycle()

        // 4. SavedGraffiti round-trip (untouched SavedGraffiti preserves brushType, color, strokeWidth, points, drips)
        val explicitDrip = DripDrop(startX = 120f, startY = 80f, length = 42f, tipRadius = 5f, color = AndroidColor.YELLOW)
        val roundTripStrokes = undoStack.map { stroke ->
            if (stroke.brushType == BrushType.SLAP_HANDSTYLE) {
                stroke.copy(drips = listOf(explicitDrip))
            } else {
                stroke
            }
        }
        val saved = SavedGraffiti.fromConfig(
            title = "FatCap & AutoStyle Piece",
            config = GraffitiConfig(text = "TEST", freehandStrokes = roundTripStrokes)
        )
        val restored = saved.toConfig()
        assertEquals(roundTripStrokes.size, restored.freehandStrokes.size)

        val restoredBmp = Bitmap.createBitmap(320, 240, Bitmap.Config.ARGB_8888)
        val restoredCanvas = Canvas(restoredBmp)
        for (i in roundTripStrokes.indices) {
            val orig = roundTripStrokes[i]
            val back = restored.freehandStrokes[i]
            assertEquals(orig.brushType, back.brushType)
            assertEquals(orig.color, back.color)
            assertEquals(orig.strokeWidth, back.strokeWidth, 0.01f)
            assertEquals(orig.points.size, back.points.size)
            assertEquals(orig.drips.size, back.drips.size)
            GraffitiBrushEngine.drawStroke(restoredCanvas, back)
        }
        assertTrue(countNonTransparentPixels(restoredBmp) > 1000)
        restoredBmp.recycle()
    }

    // =========================================================================
    // R3: Drawable "Hello My Name Is" Wall & Multi-Layout Sticker/Print Studio
    // =========================================================================

    @Test
    fun r3_helloSlapWallRendersCleanlyAndWallsCountIsPreserved() {
        assertEquals(27, GraffitiPalettes.WALLS.size)
        assertEquals(10, GraffitiPalettes.WALLS.count { !it.isPro })
        assertEquals(17, GraffitiPalettes.WALLS.count { it.isPro })
        assertFalse(GraffitiPalettes.WALLS[9].isPro)
        assertTrue(GraffitiPalettes.WALLS[10].isPro)
        assertTrue(GraffitiPalettes.WALLS[26].isPro)

        assertEquals(WallType.HELLO_SLAP_STICKER, GraffitiPalettes.HELLO_SLAP_WALL.type)
        assertFalse(GraffitiPalettes.HELLO_SLAP_WALL.isPro)
        assertEquals(WallType.DARK_SLATE, GraffitiPalettes.FREEHAND_WALLS.first().type)
        assertTrue(GraffitiPalettes.FREEHAND_WALLS.any { it.type == WallType.HELLO_SLAP_STICKER })

        val wallBmp = Bitmap.createBitmap(640, 420, Bitmap.Config.ARGB_8888)
        GraffitiRenderer.drawWall(Canvas(wallBmp), 640f, 420f, WallType.HELLO_SLAP_STICKER, isPreview = false, context = context)
        assertTrue("HELLO_SLAP_STICKER wall must render non-empty pixels", countNonTransparentPixels(wallBmp) > 50_000)

        val drawingLayer = Bitmap.createBitmap(640, 420, Bitmap.Config.ARGB_8888)
        val drawCanvas = Canvas(drawingLayer)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.BLUE }
        drawCanvas.drawCircle(320f, 240f, 36f, paint)

        val composited = GraffitiBrushEngine.compositeArtwork(640, 420, WallType.HELLO_SLAP_STICKER, drawingLayer, context)
        assertEquals(640, composited.width)
        assertEquals(420, composited.height)
        assertEquals(AndroidColor.BLUE, composited.getPixel(320, 240))

        wallBmp.recycle()
        drawingLayer.recycle()
        composited.recycle()
    }

    @Test
    fun r3_createFormattedStickerFromBitmapAll7FormatsAndLongLabelSafety() {
        val source = createSampleArtworkBitmap(400, 300)
        try {
            for (format in StickerFormat.values()) {
                val outBmp = GraffitiRenderer.createFormattedStickerFromBitmap(
                    sourceBitmap = source,
                    format = format,
                    customLabel = "KINGZ 2026"
                )
                assertFalse(outBmp.isRecycled)
                assertEquals("${format.name} width mismatch", format.width, outBmp.width)
                assertEquals("${format.name} height mismatch", format.height, outBmp.height)
                assertTrue(
                    "${format.name} must render non-empty pixels",
                    countNonTransparentPixels(outBmp) > 500
                )
                outBmp.recycle()
            }

            // Long custom label safety check (shrink-to-fit without crashing or clipping error)
            val longLabel = "ALL_CITY_GRAFFITI_KINGS_CREW_LONGER_THAN_SIXTY_CHARS_2026_SUBWAY"
            val longLabelBmp = GraffitiRenderer.createFormattedStickerFromBitmap(
                sourceBitmap = source,
                format = StickerFormat.HELLO_MY_NAME_IS,
                customLabel = longLabel
            )
            assertEquals(StickerFormat.HELLO_MY_NAME_IS.width, longLabelBmp.width)
            assertEquals(StickerFormat.HELLO_MY_NAME_IS.height, longLabelBmp.height)
            assertTrue(countNonTransparentPixels(longLabelBmp) > 1000)
            longLabelBmp.recycle()
        } finally {
            source.recycle()
        }
    }

    @Test
    fun r3_computeStickerSheetCellsAll8LayoutsNonOverlappingAndWithinPageBounds() {
        val pageW = 595f
        val pageH = 842f
        val marginX = 36f
        val startY = 82f
        val bottomMargin = 46f

        val layouts = StickerSheetLayout.values()
        assertEquals(8, layouts.size)

        for (layout in layouts) {
            val cells = GraffitiRenderer.computeStickerSheetCells(
                layout = layout,
                pageWidth = pageW,
                pageHeight = pageH,
                marginX = marginX,
                startY = startY,
                bottomMargin = bottomMargin
            )
            assertEquals("${layout.name} cell count must equal layout.count", layout.count, cells.size)

            for (i in cells.indices) {
                val c = cells[i]
                assertTrue("${layout.name} cell $i width must be > 0", c.width() > 0f)
                assertTrue("${layout.name} cell $i height must be > 0", c.height() > 0f)
                assertTrue("${layout.name} cell $i left out of bounds", c.left >= marginX - 0.01f)
                assertTrue("${layout.name} cell $i right out of bounds", c.right <= pageW - marginX + 0.01f)
                assertTrue("${layout.name} cell $i top out of bounds", c.top >= startY - 0.01f)
                assertTrue("${layout.name} cell $i bottom out of bounds", c.bottom <= pageH - bottomMargin + 0.01f)

                for (j in i + 1 until cells.size) {
                    assertFalse(
                        "${layout.name} cells $i (${cells[i]}) and $j (${cells[j]}) must not overlap",
                        RectF.intersects(cells[i], cells[j])
                    )
                }
            }
        }
    }

    @Test
    @Config(sdk = [34], shadows = [ShadowAndroidPdfDocument::class, ShadowAndroidFileProvider::class])
    fun r3_saveStickerSheetPdfRepresentativeLayoutsCacheOnlySucceeds() {
        val source = createSampleArtworkBitmap(320, 240)
        try {
            val representativeLayouts = listOf(
                StickerSheetLayout.UP_1,
                StickerSheetLayout.UP_5,
                StickerSheetLayout.UP_12
            )
            for (layout in representativeLayouts) {
                val result = GraffitiRenderer.saveStickerSheetPdf(
                    context = context,
                    config = GraffitiConfig(text = "KINGZ"),
                    format = StickerFormat.HELLO_MY_NAME_IS,
                    layout = layout,
                    customLabel = "KINGZ 2026",
                    sourceBitmap = source,
                    showCutGuides = true,
                    saveToCacheOnly = true
                )
                assertTrue(
                    "${layout.name} saveStickerSheetPdf must succeed: ${result.exceptionOrNull()?.stackTraceToString()}",
                    result.isSuccess
                )
                val uri = result.getOrNull()
                assertNotNull("${layout.name} PDF URI must not be null", uri)
                val docsDir = java.io.File(context.cacheDir, "documents")
                val matchingFiles = docsDir.listFiles()?.filter {
                    it.name.startsWith("sticker_sheet_") && it.name.contains(layout.name) && it.name.endsWith(".pdf")
                }.orEmpty()
                assertTrue("Expected cache PDF file for ${layout.name}", matchingFiles.isNotEmpty())
                val bytes = context.contentResolver.openInputStream(uri!!)?.use { it.readBytes() }
                assertNotNull("ContentResolver must open PDF stream for ${layout.name}", bytes)
                if (bytes!!.isNotEmpty()) {
                    assertEquals(
                        "Non-empty PDF for ${layout.name} must start with %PDF-",
                        "%PDF-",
                        String(bytes.take(5).toByteArray(), Charsets.US_ASCII)
                    )
                }
            }
        } finally {
            source.recycle()
        }
    }

    // =========================================================================
    // R2: Edge-to-Edge Freehand UI, Styles Tray & Auto-Collapse
    // =========================================================================

    @Test
    @Config(qualifiers = "w412dp-h915dp-port-xhdpi")
    fun r2_freehandCanvasEdgeToEdgeStylesTrayAndAutoCollapseWithZeroHeightShift() {
        var proPrompts = 0
        composeTestRule.setContent {
            FreehandDrawingCanvas(
                isProSubscribed = false,
                hasPaidAccess = false,
                onSaveRequested = { _, _ -> },
                onRequirePro = { proPrompts++ },
                onOpenStickerPrint = { _, _ -> }
            )
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("freehand_drawing_canvas_page").assertIsDisplayed()
        val surfaceNode = composeTestRule.onNodeWithTag("freehand_draw_surface")
        surfaceNode.assertIsDisplayed()
        val boundsBefore = surfaceNode.fetchSemanticsNode().boundsInRoot
        assertTrue("freehand_draw_surface must span full width", boundsBefore.width > 300f)
        assertTrue("freehand_draw_surface must span full height", boundsBefore.height > 600f)

        // All 5 bottom dock buttons are displayed
        composeTestRule.onNodeWithText("Caps").assertIsDisplayed()
        composeTestRule.onNodeWithText("Styles").assertIsDisplayed()
        composeTestRule.onNodeWithText("Colors").assertIsDisplayed()
        composeTestRule.onNodeWithText("FX").assertIsDisplayed()
        composeTestRule.onNodeWithText("Wall").assertIsDisplayed()

        // Switch to Styles tray -> shows all 6 Auto-Style brushes in 2x3 grid without paywall
        composeTestRule.onNodeWithText("Styles").performClick()
        composeTestRule.waitForIdle()

        for (brush in autoStyleBrushes) {
            composeTestRule.onNodeWithTag("chip_brush_${brush.id}").assertIsDisplayed()
        }
        assertEquals("Opening Styles tray must not trigger paywall", 0, proPrompts)

        val boundsWhileStylesOpen = composeTestRule.onNodeWithTag("freehand_draw_surface")
            .fetchSemanticsNode().boundsInRoot
        assertEquals(boundsBefore.height, boundsWhileStylesOpen.height, 0.5f)

        // Select BUBBLE_THROWUP, then touch/drag wall -> tray auto-collapses immediately with zero height shift
        composeTestRule.onNodeWithTag("chip_brush_bubble_throwup").performClick()
        composeTestRule.waitForIdle()
        assertEquals("Selecting Auto-Style brush must be free", 0, proPrompts)

        composeTestRule.onNodeWithTag("freehand_draw_surface").performTouchInput {
            swipe(Offset(width * 0.2f, height * 0.35f), Offset(width * 0.75f, height * 0.45f), 80)
        }
        composeTestRule.waitForIdle()

        assertTrue(
            "Overlay tray must auto-collapse when touching/dragging freehand_draw_surface",
            composeTestRule.onAllNodesWithTag("chip_brush_bubble_throwup").fetchSemanticsNodes().isEmpty()
        )
        val boundsAfterCollapse = composeTestRule.onNodeWithTag("freehand_draw_surface")
            .fetchSemanticsNode().boundsInRoot
        assertEquals(boundsBefore.height, boundsAfterCollapse.height, 0.5f)
        composeTestRule.onNodeWithText("1 tags").assertIsDisplayed()
    }

    // =========================================================================
    // R4: Monetization Gating, Recycled Bitmap Guards & FLAG_SECURE
    // =========================================================================

    @Test
    fun r4_nonPayingStrictlyBlocksAllFreehandStickerPrintPdfShareMethods() {
        val shadowApp = Shadows.shadowOf(ApplicationProvider.getApplicationContext<Application>())
        shadowApp.clearNextStartedActivities()

        val unpaidVm = GraffitiViewModel(repository, context, null)
        assertFalse(unpaidVm.hasPaidAccess.value)

        val bmp = createSampleArtworkBitmap(200, 150)
        try {
            // 1. saveStickerSheetPdf blocked across all 8 layouts
            for (layout in StickerSheetLayout.values()) {
                var okResult = true
                var uriResult: Uri? = Uri.parse("content://unexpected")
                unpaidVm.saveStickerSheetPdf(
                    context = context,
                    format = StickerFormat.HELLO_MY_NAME_IS,
                    layout = layout,
                    customLabel = "KINGZ",
                    freehandBitmap = bmp,
                    freehandWallType = WallType.HELLO_SLAP_STICKER
                ) { ok, _, uri ->
                    okResult = ok
                    uriResult = uri
                }
                assertFalse("Unpaid saveStickerSheetPdf (${layout.name}) must fail", okResult)
                assertNull("Unpaid saveStickerSheetPdf (${layout.name}) must return null URI", uriResult)
            }

            // 2. printStickerSheetDirect blocked
            var printOk = true
            unpaidVm.printStickerSheetDirect(
                context = context,
                format = StickerFormat.HELLO_MY_NAME_IS,
                layout = StickerSheetLayout.UP_4,
                customLabel = "KINGZ",
                freehandBitmap = bmp,
                freehandWallType = WallType.HELLO_SLAP_STICKER
            ) { ok, _ ->
                printOk = ok
            }
            assertFalse("Unpaid printStickerSheetDirect must fail", printOk)

            // 3. saveFreehandStickerFormat blocked
            var saveStickerOk = true
            unpaidVm.saveFreehandStickerFormat(
                context = context,
                freehandBitmap = bmp,
                format = StickerFormat.DIE_CUT_VINYL,
                customLabel = "KINGZ",
                wallType = WallType.HELLO_SLAP_STICKER
            ) { ok, _ ->
                saveStickerOk = ok
            }
            assertFalse("Unpaid saveFreehandStickerFormat must fail", saveStickerOk)

            // 4. Share methods no-op without launching chooser
            unpaidVm.shareFreehandStickerFormat(context, bmp, StickerFormat.CLEAR_VINYL, "KINGZ", WallType.HELLO_SLAP_STICKER)
            unpaidVm.shareFreehandArtwork(context, bmp, WallType.HELLO_SLAP_STICKER, isTransparent = false)
            unpaidVm.shareStickerSheetPdf(
                context = context,
                format = StickerFormat.HELLO_MY_NAME_IS,
                layout = StickerSheetLayout.UP_6,
                customLabel = "KINGZ",
                freehandBitmap = bmp,
                freehandWallType = WallType.HELLO_SLAP_STICKER
            )
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertNull("Unpaid share methods must not start any Activity", shadowApp.nextStartedActivity)
        } finally {
            bmp.recycle()
        }
    }

    @Test
    fun r4_recycledBitmapGuardsFailCleanlyOnPaidViewModel() {
        val shadowApp = Shadows.shadowOf(ApplicationProvider.getApplicationContext<Application>())
        shadowApp.clearNextStartedActivities()

        val paidVm = createPaidViewModel()
        assertTrue(paidVm.hasPaidAccess.value)

        val recycledBmp = createSampleArtworkBitmap(120, 90)
        recycledBmp.recycle()
        assertTrue(recycledBmp.isRecycled)

        var pdfOk = true
        var pdfUri: Uri? = Uri.parse("content://unexpected")
        paidVm.saveStickerSheetPdf(
            context = context,
            format = StickerFormat.HELLO_MY_NAME_IS,
            layout = StickerSheetLayout.UP_6,
            customLabel = "KINGZ",
            freehandBitmap = recycledBmp,
            freehandWallType = WallType.HELLO_SLAP_STICKER
        ) { ok, _, uri ->
            pdfOk = ok
            pdfUri = uri
        }
        assertFalse("Recycled bitmap must fail cleanly in saveStickerSheetPdf", pdfOk)
        assertNull(pdfUri)

        var printOk = true
        paidVm.printStickerSheetDirect(
            context = context,
            format = StickerFormat.HELLO_MY_NAME_IS,
            layout = StickerSheetLayout.UP_4,
            customLabel = "KINGZ",
            freehandBitmap = recycledBmp,
            freehandWallType = WallType.HELLO_SLAP_STICKER
        ) { ok, _ ->
            printOk = ok
        }
        assertFalse("Recycled bitmap must fail cleanly in printStickerSheetDirect", printOk)

        var saveOk = true
        paidVm.saveFreehandStickerFormat(
            context = context,
            freehandBitmap = recycledBmp,
            format = StickerFormat.DIE_CUT_VINYL,
            customLabel = "KINGZ",
            wallType = WallType.HELLO_SLAP_STICKER
        ) { ok, _ ->
            saveOk = ok
        }
        assertFalse("Recycled bitmap must fail cleanly in saveFreehandStickerFormat", saveOk)

        paidVm.shareFreehandStickerFormat(context, recycledBmp, StickerFormat.CLEAR_VINYL, "KINGZ", WallType.HELLO_SLAP_STICKER)
        paidVm.shareFreehandArtwork(context, recycledBmp, WallType.HELLO_SLAP_STICKER, isTransparent = false)
        paidVm.shareStickerSheetPdf(
            context = context,
            format = StickerFormat.HELLO_MY_NAME_IS,
            layout = StickerSheetLayout.UP_6,
            customLabel = "KINGZ",
            freehandBitmap = recycledBmp,
            freehandWallType = WallType.HELLO_SLAP_STICKER
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertNull("Recycled bitmap share methods must not launch Share chooser", shadowApp.nextStartedActivity)
    }

    @Test
    @Config(qualifiers = "w412dp-h915dp-port-xhdpi")
    fun r4_exportBottomSheetEnforcesFlagSecureAndExposesLayoutsLabelAndPrintDirect() {
        composeTestRule.setContent {
            ExportBottomSheet(
                onDismiss = {},
                onSaveToGallery = {},
                onSaveToPdf = {},
                onShare = {},
                onSharePdf = {},
                onSaveToBlackbook = {},
                isProSubscribed = false,
                hasPaidAccess = false,
                enforceSecureFlag = true,
                isFreehandMode = true
            )
        }
        composeTestRule.waitForIdle()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val dialog = ShadowDialog.getLatestDialog()
        assertNotNull("ExportBottomSheet must create a platform Dialog", dialog)
        val flags = dialog.window?.attributes?.flags ?: 0
        assertTrue(
            "ExportBottomSheet must enforce FLAG_SECURE when enforceSecureFlag = true",
            (flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
        )

        composeTestRule.onNodeWithText("PAID ACCESS TO SAVE / PRINT").assertIsDisplayed()

        // Verify all 8 StickerSheetLayout chips
        val layoutTags = StickerSheetLayout.values().map { "sheet_layout_${it.name}" }
        composeTestRule.onNodeWithTag(layoutTags.first()).performScrollTo().assertIsDisplayed()
        for (tag in layoutTags) {
            ensureTagVisibleInHorizontalList(tag, layoutTags)
        }

        // Select HELLO_MY_NAME_IS -> custom label field appears
        val formatTags = StickerFormat.values().map { "sticker_format_${it.id}" }
        composeTestRule.onNodeWithTag(formatTags.first()).performScrollTo()
        ensureTagVisibleInHorizontalList("sticker_format_${StickerFormat.HELLO_MY_NAME_IS.id}", formatTags)
        composeTestRule.onNodeWithTag("sticker_format_${StickerFormat.HELLO_MY_NAME_IS.id}").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("input_sticker_custom_label")
            .performScrollTo()
            .assertIsDisplayed()
            .performTextInput("KINGZ")

        // Direct Print card exposed
        composeTestRule.onNodeWithTag("export_print_direct")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w412dp-h915dp-port-xhdpi")
    fun r4_exportBottomSheetClearsFlagSecureWhenPaidAndDispatchesPrintDirectWithLayoutAndLabel() {
        var printedFormat: StickerFormat? = null
        var printedLayout: StickerSheetLayout? = null
        var printedLabel: String? = null

        composeTestRule.setContent {
            ExportBottomSheet(
                onDismiss = {},
                onSaveToGallery = {},
                onSaveToPdf = {},
                onShare = {},
                onSharePdf = {},
                onSaveToBlackbook = {},
                onPrintDirect = { fmt, layout, label ->
                    printedFormat = fmt
                    printedLayout = layout
                    printedLabel = label
                },
                isProSubscribed = true,
                hasPaidAccess = true,
                enforceSecureFlag = false,
                isFreehandMode = true
            )
        }
        composeTestRule.waitForIdle()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val dialog = ShadowDialog.getLatestDialog()
        assertNotNull("ExportBottomSheet must create a platform Dialog", dialog)
        val flags = dialog.window?.attributes?.flags ?: 0
        assertFalse(
            "ExportBottomSheet must clear FLAG_SECURE when enforceSecureFlag = false",
            (flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
        )

        val formatTags = StickerFormat.values().map { "sticker_format_${it.id}" }
        composeTestRule.onNodeWithTag(formatTags.first()).performScrollTo()
        ensureTagVisibleInHorizontalList("sticker_format_${StickerFormat.HELLO_MY_NAME_IS.id}", formatTags)
        composeTestRule.onNodeWithTag("sticker_format_${StickerFormat.HELLO_MY_NAME_IS.id}").performClick()
        composeTestRule.waitForIdle()

        val layoutTags = StickerSheetLayout.values().map { "sheet_layout_${it.name}" }
        composeTestRule.onNodeWithTag(layoutTags.first()).performScrollTo()
        ensureTagVisibleInHorizontalList("sheet_layout_${StickerSheetLayout.UP_5.name}", layoutTags)
        composeTestRule.onNodeWithTag("sheet_layout_${StickerSheetLayout.UP_5.name}").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("input_sticker_custom_label")
            .performScrollTo()
            .performTextInput("KINGZ 2026")

        composeTestRule.onNodeWithTag("export_print_direct")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        assertEquals(StickerFormat.HELLO_MY_NAME_IS, printedFormat)
        assertEquals(StickerSheetLayout.UP_5, printedLayout)
        assertEquals("KINGZ 2026", printedLabel)
    }

    // =========================================================================
    // Challenger Regression Tests
    // =========================================================================

    @Test
    @Config(qualifiers = "w412dp-h915dp-port-xhdpi")
    fun r2_bottomDockHorizontalSwipeAndHelloSlapWallSelection() {
        var savedWall: WallType? = null
        var proPrompts = 0

        composeTestRule.setContent {
            FreehandDrawingCanvas(
                isProSubscribed = false,
                hasPaidAccess = false,
                onSaveRequested = { _, wall -> savedWall = wall },
                onRequirePro = { proPrompts++ }
            )
        }
        composeTestRule.waitForIdle()

        // Swipe bottom dock horizontally from Page 0 (Caps) toward Styles, then open Wall tray
        composeTestRule.onNodeWithTag("freehand_bottom_dock").performTouchInput { swipeLeft() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("chip_brush_bubble_throwup").assertIsDisplayed()

        composeTestRule.onNodeWithTag("dock_tab_wall").performClick()
        composeTestRule.waitForIdle()

        val helloSlapTag = "draw_wall_${WallType.HELLO_SLAP_STICKER.name}"
        composeTestRule
            .onAllNodes(hasScrollAction() and hasAnyAncestor(hasTestTag("freehand_overlay_tray")))
            .onLast()
            .performScrollToNode(hasTestTag(helloSlapTag))
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(helloSlapTag).assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        assertEquals("Selecting HELLO_SLAP_STICKER wall must be free", 0, proPrompts)

        composeTestRule.onNodeWithTag("btn_draw_save_art").performClick()
        composeTestRule.waitForIdle()
        assertEquals(WallType.HELLO_SLAP_STICKER, savedWall)
    }

    @Test
    fun r3_emptyBitmapAndLongMultilineLabelSafety() {
        val emptyTransparentBmp = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888)
        val longMultilineLabel =
            "ALL_CITY_GRAFFITI_KINGS_CREW_LONGER_THAN_EIGHTY_CHARS\nLINE_TWO_NYC_SUBWAY_2026_ULTRA"
        assertTrue(longMultilineLabel.length >= 80)

        try {
            for (format in StickerFormat.values()) {
                val outBmp = GraffitiRenderer.createFormattedStickerFromBitmap(
                    sourceBitmap = emptyTransparentBmp,
                    format = format,
                    customLabel = longMultilineLabel
                )
                assertFalse("${format.name} bitmap must not be recycled", outBmp.isRecycled)
                assertEquals(format.width, outBmp.width)
                assertEquals(format.height, outBmp.height)
                outBmp.recycle()
            }
        } finally {
            emptyTransparentBmp.recycle()
        }
    }

    @Test
    @Config(qualifiers = "w412dp-h915dp-port-xhdpi")
    fun r4_freehandTapInDragMoveModeIsNoOp() {
        composeTestRule.setContent {
            FreehandDrawingCanvas(
                isProSubscribed = false,
                hasPaidAccess = false,
                onSaveRequested = { _, _ -> },
                onRequirePro = {}
            )
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("FX").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("btn_toggle_drag_items").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("freehand_draw_surface").performTouchInput {
            click(Offset(width * 0.5f, height * 0.4f))
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("0 tags").assertIsDisplayed()
    }
}
