package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FormatColorFill
import androidx.compose.material.icons.filled.FormatPaint
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Policy
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.engine.GraffitiBrushEngine
import com.example.engine.GraffitiRenderer
import com.example.model.AppNavigationPage
import com.example.model.BrushType
import com.example.model.DrawPoint
import com.example.model.DripDrop
import com.example.model.EffectStamp
import com.example.model.ExtrusionDirection
import com.example.model.FreehandStroke
import com.example.model.GraffitiPalettes
import com.example.model.Tag3dFillMode
import com.example.model.UserWalletState
import com.example.model.WallType
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.random.Random

private fun Modifier.consumeOverlayTouches(): Modifier =
    pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Main)
                event.changes.forEach { it.consume() }
            }
        }
    }

private fun brushAccentColor(brush: BrushType): Color = when (brush) {
    BrushType.SPRAY -> Color(0xFFFF50B4)
    BrushType.CHISEL -> Color(0xFF00DCFF)
    BrushType.TAG_3D -> Color(0xFF69F0AE)
    BrushType.DRIP -> Color(0xFF8CFF50)
    BrushType.FAT_CAP -> Color(0xFFFFDC00)
    BrushType.FLARE_CAP -> Color(0xFFFF8C28)
    BrushType.MOP -> Color(0xFFB464FF)
    BrushType.ERASER -> Color(0xFFCFD8DC)
    BrushType.NY_FAT -> Color(0xFFFF6E40)
    BrushType.ASTRO_FAT -> Color(0xFF40C4FF)
    BrushType.PINK_DOT -> Color(0xFFFF4081)
    BrushType.SKINNY_OUTLINE -> Color(0xFFE0E0E0)
    BrushType.BUBBLE_THROWUP -> Color(0xFFFF50B4)
    BrushType.CHROME_BURNER -> Color(0xFFCFD8DC)
    BrushType.WILDSTYLE_AUTO_3D -> Color(0xFF69F0AE)
    BrushType.NEON_LASER -> Color(0xFF00DCFF)
    BrushType.TWO_TONE_FADE -> Color(0xFFFFDC00)
    BrushType.SLAP_HANDSTYLE -> Color(0xFFFF8C28)
    BrushType.BUBBLE_TWIST_3D -> Color(0xFFFF2A85)
}

private fun brushIcon(brush: BrushType): ImageVector = when (brush) {
    BrushType.SPRAY,
    BrushType.NY_FAT,
    BrushType.ASTRO_FAT,
    BrushType.PINK_DOT,
    BrushType.TWO_TONE_FADE -> Icons.Default.FormatPaint
    BrushType.CHISEL,
    BrushType.TAG_3D,
    BrushType.SKINNY_OUTLINE -> Icons.Default.Brush
    BrushType.DRIP,
    BrushType.MOP,
    BrushType.SLAP_HANDSTYLE -> Icons.Default.WaterDrop
    BrushType.FAT_CAP,
    BrushType.BUBBLE_THROWUP -> Icons.Default.FormatColorFill
    BrushType.FLARE_CAP,
    BrushType.CHROME_BURNER,
    BrushType.WILDSTYLE_AUTO_3D,
    BrushType.NEON_LASER,
    BrushType.BUBBLE_TWIST_3D -> Icons.Default.AutoAwesome
    BrushType.ERASER -> Icons.Default.AutoFixHigh
}

@Composable
fun FreehandDrawingCanvas(
    isProSubscribed: Boolean,
    onSaveRequested: (Bitmap, WallType) -> Unit,
    onRequirePro: () -> Unit,
    hasPaidAccess: Boolean = isProSubscribed,
    onOpenStickerPrint: ((Bitmap, WallType) -> Unit)? = null,
    onSwitchPage: ((AppNavigationPage) -> Unit)? = null,
    onOpenBlackbook: (() -> Unit)? = null,
    onOpenCloudSync: (() -> Unit)? = null,
    onOpenTerms: (() -> Unit)? = null,
    onOpenPrivacy: (() -> Unit)? = null,
    onOpenReviewerAccess: (() -> Unit)? = null,
    onOpenRateApp: (() -> Unit)? = null,
    savedCount: Int = 0,
    wallet: UserWalletState = UserWalletState(),
    isBannerAdVisible: Boolean = false,
    accountLabel: String? = null,
    isSignedIn: Boolean = false,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val density = LocalDensity.current

    // Active brush settings
    var selectedBrush by remember { mutableStateOf(BrushType.SPRAY) }
    var selectedEffectStamp by remember { mutableStateOf<EffectStamp?>(null) }
    var stampSizeFraction by remember { mutableFloatStateOf(0.12f) } // 5%–40% of canvas width
    var selectedColor by remember { mutableStateOf(GraffitiPalettes.FILLS[0].color) }
    var secondaryColor by remember { mutableStateOf(GraffitiPalettes.FILLS[1].color) }
    var haloColor by remember { mutableStateOf(GraffitiPalettes.FILLS[0].color) }
    var strokeWidth by remember { mutableFloatStateOf(BrushType.SPRAY.defaultSize) }
    var dripLengthMultiplier by remember { mutableFloatStateOf(1f) }
    var selectedWallType by remember { mutableStateOf(WallType.RED_BRICK) }

    // 3D Tag brush settings (defaults: fill white, outline black, shadow black, depth 18, ↘)
    var tag3dDepth by remember { mutableFloatStateOf(18f) }
    var tag3dDirection by remember { mutableStateOf(ExtrusionDirection.DOWN_RIGHT) }
    var tag3dOutlineColor by remember { mutableStateOf(Color.Black) }
    var tag3dShadowColor by remember { mutableStateOf(Color.Black) }
    var tag3dFillMode by remember { mutableStateOf(Tag3dFillMode.SOLID) }
    var tag3dGradientColor by remember { mutableStateOf(Color(0xFF00DCFF)) }
    var tag3dColorPickerTarget by remember { mutableStateOf<String?>(null) } // null, "outline", "shadow"
    var hasInitializedTag3dFill by remember { mutableStateOf(false) }
    var tag3dDepthVipTriggered by remember { mutableStateOf(false) }

    // Overlay tray & menu state (starts expanded on Caps page 0 so chip_brush_tag_3d is visible immediately)
    var isTrayExpanded by remember { mutableStateOf(true) }
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 5 })
    var showFreehandMenu by remember { mutableStateOf(false) }

    // Canvas size & bitmaps (starts at Zero so we only allocate once real viewport dimensions arrive)
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var drawingBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var drawingCanvas by remember { mutableStateOf<Canvas?>(null) }

    // Stroke history for undo/redo
    val undoStack = remember { mutableStateListOf<FreehandStroke>() }
    val redoStack = remember { mutableStateListOf<FreehandStroke>() }

    // Temporary working state for active stroke being drawn
    val currentStrokePoints = remember { mutableStateListOf<DrawPoint>() }
    val currentStrokeDrips = remember { mutableStateListOf<DripDrop>() }
    var currentStrokeSeed by remember { mutableLongStateOf(1L) }
    var distSinceLastDripCheck by remember { mutableFloatStateOf(0f) }
    var nextDripTargetDistance by remember { mutableFloatStateOf(0f) }
    var distSinceLastDripPlaced by remember { mutableFloatStateOf(40f) }
    var lastEraserMid by remember { mutableStateOf<DrawPoint?>(null) }

    // Live preview overlay stroke (used for 3D Tag, solid brushes, and all 6 Auto-Styles)
    var previewStroke by remember { mutableStateOf<FreehandStroke?>(null) }
    var previewTrigger by remember { mutableIntStateOf(0) }

    // Redraw counter to trigger Compose recomposition when drawing on native bitmap
    var renderTrigger by remember { mutableIntStateOf(0) }
    var isDragMoveMode by remember { mutableStateOf(false) }
    var draggingStrokeIndex by remember { mutableIntStateOf(-1) }
    var isActivelyDrawing by remember { mutableStateOf(false) }
    val chromeAlpha by animateFloatAsState(
        targetValue = if (isActivelyDrawing) 0.18f else 1f,
        label = "freehandChromeAlpha"
    )
    var tagWordCounter by remember { mutableIntStateOf(0) }

    fun usesPreviewOverlay(brush: BrushType): Boolean =
        brush == BrushType.TAG_3D ||
            brush == BrushType.CHISEL ||
            brush == BrushType.DRIP ||
            brush == BrushType.MOP ||
            brush.isAutoStyle

    fun isSolidBrush(brush: BrushType): Boolean =
        brush == BrushType.CHISEL ||
            brush == BrushType.TAG_3D ||
            brush == BrushType.DRIP ||
            brush == BrushType.MOP ||
            brush == BrushType.ERASER ||
            brush.isAutoStyle

    fun buildActiveStroke(
        points: List<DrawPoint>,
        drips: List<DripDrop>,
        seed: Long = currentStrokeSeed
    ): FreehandStroke {
        return FreehandStroke(
            brushType = selectedBrush,
            color = selectedColor.toArgb(),
            strokeWidth = strokeWidth,
            points = points,
            drips = drips,
            effectSeed = seed,
            depth3d = tag3dDepth.toInt().coerceIn(0, 40),
            direction3d = tag3dDirection,
            outlineColor3d = tag3dOutlineColor.toArgb(),
            shadowColor3d = tag3dShadowColor.toArgb(),
            fillMode3d = tag3dFillMode,
            gradientColor3d = tag3dGradientColor.toArgb(),
            secondaryColor = secondaryColor.toArgb(),
            haloColor = haloColor.toArgb()
        )
    }

    fun stampEffectAt(point: DrawPoint, stamp: EffectStamp) {
        val cv = drawingCanvas ?: return
        val colorArgb = selectedColor.toArgb()
        val stampSizePx = (canvasSize.width * stampSizeFraction).coerceAtLeast(16f)
        val seed = System.nanoTime().let { if (it == 0L) 1L else it }
        val drips = if (stamp == EffectStamp.RUNS) {
            GraffitiBrushEngine.createRunsStampDrips(point.x, point.y, stampSizePx, colorArgb, seed)
        } else {
            emptyList()
        }
        val stroke = FreehandStroke(
            brushType = selectedBrush,
            color = colorArgb,
            strokeWidth = strokeWidth,
            points = listOf(point),
            drips = drips,
            effectStamp = stamp,
            stampSize = stampSizePx,
            effectSeed = seed
        )
        GraffitiBrushEngine.drawStroke(cv, stroke)
        renderTrigger++
        undoStack.add(stroke)
        redoStack.clear()
    }

    // Initialize or resize bitmap when canvasSize changes
    LaunchedEffect(canvasSize) {
        if (canvasSize.width > 0 && canvasSize.height > 0) {
            val oldBitmap = drawingBitmap
            if (oldBitmap != null && oldBitmap.width == canvasSize.width && oldBitmap.height == canvasSize.height) {
                return@LaunchedEffect
            }
            val newBmp = Bitmap.createBitmap(canvasSize.width, canvasSize.height, Bitmap.Config.ARGB_8888)
            val newCanvas = Canvas(newBmp)
            if (oldBitmap != null) {
                newCanvas.drawBitmap(oldBitmap, 0f, 0f, null)
            } else {
                for (stroke in undoStack) {
                    GraffitiBrushEngine.drawStroke(newCanvas, stroke)
                }
            }
            drawingBitmap = newBmp
            drawingCanvas = newCanvas
            renderTrigger++
        }
    }

    fun redrawAllStrokes() {
        val bmp = drawingBitmap ?: return
        bmp.eraseColor(android.graphics.Color.TRANSPARENT)
        val cv = drawingCanvas ?: Canvas(bmp)
        for (stroke in undoStack) {
            GraffitiBrushEngine.drawStroke(cv, stroke)
        }
        renderTrigger++
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF14141C))
            .testTag("freehand_drawing_canvas_page")
    ) {
        // ---- 1. Full-Screen Edge-to-Edge Wall & Drawing Layer ----
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { size ->
                    if (size.width > 0 && size.height > 0) {
                        canvasSize = size
                    }
                }
        ) {
            ComposeCanvas(modifier = Modifier.fillMaxSize()) {
                drawIntoCanvas { canvas ->
                    GraffitiRenderer.drawWall(
                        canvas = canvas.nativeCanvas,
                        vw = size.width,
                        vh = size.height,
                        wallType = selectedWallType,
                        isPreview = true,
                        context = context
                    )
                }

                renderTrigger.let { _ ->
                    drawingBitmap?.let { bmp ->
                        drawImage(bmp.asImageBitmap())
                    }
                }

                previewTrigger.let { _ ->
                    previewStroke?.let { active ->
                        drawIntoCanvas { canvas ->
                            GraffitiBrushEngine.drawStroke(canvas.nativeCanvas, active)
                        }
                    }
                }
            }

            // Touch & Drag surface: collapse detector FIRST (never keyed on isTrayExpanded so strokes never cancel mid-drag)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("freehand_draw_surface")
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            isTrayExpanded = false
                            showFreehandMenu = false
                        }
                    }
                    .pointerInput(
                        isDragMoveMode,
                        selectedBrush,
                        selectedEffectStamp,
                        stampSizeFraction,
                        selectedColor,
                        secondaryColor,
                        haloColor,
                        strokeWidth,
                        dripLengthMultiplier,
                        tag3dDepth,
                        tag3dDirection,
                        tag3dOutlineColor,
                        tag3dShadowColor,
                        tag3dFillMode,
                        tag3dGradientColor,
                        canvasSize
                    ) {
                        detectTapGestures { offset ->
                            if (isDragMoveMode) return@detectTapGestures
                            val point = DrawPoint(offset.x, offset.y)
                            val cv = drawingCanvas ?: return@detectTapGestures

                            val activeStamp = selectedEffectStamp
                            if (activeStamp != null) {
                                stampEffectAt(point, activeStamp)
                            } else {
                                val tapSeed = System.nanoTime().let { if (it == 0L) 1L else it }
                                currentStrokeSeed = tapSeed
                                val stroke = buildActiveStroke(listOf(point), emptyList(), seed = tapSeed)
                                GraffitiBrushEngine.drawStroke(cv, stroke)
                                renderTrigger++
                                undoStack.add(stroke)
                                redoStack.clear()
                            }
                        }
                    }
                    .pointerInput(
                        isDragMoveMode,
                        selectedBrush,
                        selectedEffectStamp,
                        stampSizeFraction,
                        selectedColor,
                        secondaryColor,
                        haloColor,
                        strokeWidth,
                        dripLengthMultiplier,
                        tag3dDepth,
                        tag3dDirection,
                        tag3dOutlineColor,
                        tag3dShadowColor,
                        tag3dFillMode,
                        tag3dGradientColor,
                        canvasSize
                    ) {
                        detectDragGestures(
                            onDragStart = { offset ->
                                if (isDragMoveMode) {
                                    var bestIdx = -1
                                    var bestDist = Float.MAX_VALUE
                                    for (i in undoStack.indices.reversed()) {
                                        val st = undoStack[i]
                                        for (pt in st.points) {
                                            val d = hypot(offset.x - pt.x, offset.y - pt.y)
                                            if (d < bestDist) {
                                                bestDist = d
                                                bestIdx = i
                                            }
                                        }
                                        if (bestDist < 140f) break
                                    }
                                    draggingStrokeIndex = if (bestIdx != -1) bestIdx else undoStack.lastIndex
                                    return@detectDragGestures
                                }

                                val startPoint = DrawPoint(offset.x, offset.y)
                                val activeStamp = selectedEffectStamp
                                if (activeStamp != null) {
                                    stampEffectAt(startPoint, activeStamp)
                                    return@detectDragGestures
                                }

                                currentStrokeSeed = System.nanoTime().let { if (it == 0L) 1L else it }
                                isActivelyDrawing = true
                                currentStrokePoints.clear()
                                currentStrokeDrips.clear()
                                distSinceLastDripCheck = 0f
                                distSinceLastDripPlaced = 40f
                                nextDripTargetDistance = strokeWidth * (3f + Random.nextFloat() * 5f)
                                lastEraserMid = startPoint
                                currentStrokePoints.add(startPoint)

                                if (usesPreviewOverlay(selectedBrush)) {
                                    previewStroke = buildActiveStroke(
                                        currentStrokePoints.toList(),
                                        emptyList(),
                                        seed = currentStrokeSeed
                                    )
                                    previewTrigger++
                                } else {
                                    val cv = drawingCanvas
                                    if (cv != null) {
                                        GraffitiBrushEngine.drawDot(
                                            cv,
                                            startPoint,
                                            selectedBrush,
                                            selectedColor.toArgb(),
                                            strokeWidth
                                        )
                                        renderTrigger++
                                    }
                                }
                            },
                            onDrag = { change, dragAmount ->
                                if (isDragMoveMode) {
                                    change.consume()
                                    val idx = draggingStrokeIndex
                                    if (idx in undoStack.indices) {
                                        val oldStroke = undoStack[idx]
                                        val movedPoints = oldStroke.points.map {
                                            DrawPoint(it.x + dragAmount.x, it.y + dragAmount.y)
                                        }
                                        val movedDrips = oldStroke.drips.map {
                                            it.copy(startX = it.startX + dragAmount.x, startY = it.startY + dragAmount.y)
                                        }
                                        undoStack[idx] = oldStroke.copy(
                                            points = movedPoints,
                                            drips = movedDrips
                                        )
                                        redrawAllStrokes()
                                    }
                                    return@detectDragGestures
                                }
                                if (selectedEffectStamp != null) {
                                    change.consume()
                                    return@detectDragGestures
                                }
                                change.consume()
                                val newPoint = DrawPoint(change.position.x, change.position.y)
                                val points = currentStrokePoints

                                if (points.isNotEmpty()) {
                                    val prevPoint = points.last()
                                    val segDist = hypot(newPoint.x - prevPoint.x, newPoint.y - prevPoint.y)

                                    if (isSolidBrush(selectedBrush) && segDist < 2f) {
                                        return@detectDragGestures
                                    }

                                    // Real wet drips for Drip, Mop, and Slap-Tag Handstyle
                                    if (selectedBrush == BrushType.DRIP ||
                                        selectedBrush == BrushType.MOP ||
                                        selectedBrush == BrushType.SLAP_HANDSTYLE
                                    ) {
                                        distSinceLastDripCheck += segDist
                                        distSinceLastDripPlaced += segDist
                                        if (distSinceLastDripCheck >= nextDripTargetDistance) {
                                            distSinceLastDripCheck = 0f
                                            nextDripTargetDistance = strokeWidth * (3f + Random.nextFloat() * 5f)
                                            val movingUpward = newPoint.y < prevPoint.y
                                            val isSlowSegment = segDist <= strokeWidth * 1.15f
                                            val shouldDrip = if (selectedBrush == BrushType.SLAP_HANDSTYLE) {
                                                (!movingUpward || isSlowSegment) &&
                                                    distSinceLastDripPlaced >= 36f &&
                                                    Random.nextFloat() < 0.45f
                                            } else {
                                                !movingUpward &&
                                                    distSinceLastDripPlaced >= 40f &&
                                                    Random.nextFloat() < 0.35f
                                            }
                                            if (shouldDrip) {
                                                val lineW = if (selectedBrush == BrushType.MOP) strokeWidth * 1.15f else strokeWidth
                                                val drip = GraffitiBrushEngine.createDripFromPoint(
                                                    x = newPoint.x,
                                                    y = newPoint.y,
                                                    strokeWidth = strokeWidth,
                                                    color = selectedColor.toArgb(),
                                                    dripMultiplier = dripLengthMultiplier,
                                                    lineWidth = lineW
                                                )
                                                currentStrokeDrips.add(drip)
                                                distSinceLastDripPlaced = 0f
                                            }
                                        }
                                    }

                                    currentStrokePoints.add(newPoint)

                                    if (usesPreviewOverlay(selectedBrush)) {
                                        previewStroke = buildActiveStroke(
                                            currentStrokePoints.toList(),
                                            currentStrokeDrips.toList(),
                                            seed = currentStrokeSeed
                                        )
                                        previewTrigger++
                                    } else {
                                        val cv = drawingCanvas
                                        if (cv != null) {
                                            if (selectedBrush == BrushType.ERASER) {
                                                val mid = DrawPoint(
                                                    (prevPoint.x + newPoint.x) * 0.5f,
                                                    (prevPoint.y + newPoint.y) * 0.5f
                                                )
                                                val fromMid = lastEraserMid ?: prevPoint
                                                GraffitiBrushEngine.drawEraserQuadSegment(
                                                    cv,
                                                    fromMid,
                                                    prevPoint,
                                                    mid,
                                                    strokeWidth
                                                )
                                                lastEraserMid = mid
                                            } else {
                                                GraffitiBrushEngine.drawSegment(
                                                    canvas = cv,
                                                    from = prevPoint,
                                                    to = newPoint,
                                                    brushType = selectedBrush,
                                                    color = selectedColor.toArgb(),
                                                    strokeWidth = strokeWidth
                                                )
                                            }
                                            renderTrigger++
                                        }
                                    }
                                }
                            },
                            onDragEnd = {
                                if (isDragMoveMode) {
                                    draggingStrokeIndex = -1
                                    return@detectDragGestures
                                }
                                if (selectedEffectStamp != null) {
                                    currentStrokePoints.clear()
                                    currentStrokeDrips.clear()
                                    previewStroke = null
                                    return@detectDragGestures
                                }
                                if (currentStrokePoints.isNotEmpty()) {
                                    val stroke = buildActiveStroke(
                                        currentStrokePoints.toList(),
                                        currentStrokeDrips.toList(),
                                        seed = currentStrokeSeed
                                    )
                                    val cv = drawingCanvas
                                    if (cv != null && usesPreviewOverlay(selectedBrush)) {
                                        GraffitiBrushEngine.drawStroke(cv, stroke)
                                        renderTrigger++
                                    } else if (cv != null && selectedBrush == BrushType.ERASER && currentStrokePoints.size >= 2) {
                                        val lastPt = currentStrokePoints.last()
                                        val fromMid = lastEraserMid ?: currentStrokePoints[currentStrokePoints.size - 2]
                                        GraffitiBrushEngine.drawSegment(
                                            cv,
                                            fromMid,
                                            lastPt,
                                            BrushType.ERASER,
                                            selectedColor.toArgb(),
                                            strokeWidth
                                        )
                                        renderTrigger++
                                    }
                                    undoStack.add(stroke)
                                    redoStack.clear()
                                }
                                isActivelyDrawing = false
                                previewStroke = null
                                previewTrigger++
                                currentStrokePoints.clear()
                                currentStrokeDrips.clear()
                                lastEraserMid = null
                            },
                            onDragCancel = {
                                isActivelyDrawing = false
                                previewStroke = null
                                previewTrigger++
                                currentStrokePoints.clear()
                                currentStrokeDrips.clear()
                                lastEraserMid = null
                            }
                        )
                    }
            )
        }

        // ---- 2. Top Floating Translucent Pills (320dp-Safe 2-Row Cluster) ----
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .graphicsLayer { alpha = chromeAlpha }
        ) {
            // Row 1: Left mode/menu pill + Account/Profile pill | Right Stickers/Print + Save pills
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                Box {
                    Surface(
                        color = Color(0xCC141724),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, Color(0xFF333B57)),
                        modifier = Modifier
                            .height(30.dp)
                            .consumeOverlayTouches()
                            .clickable { showFreehandMenu = true }
                            .testTag("btn_freehand_menu")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(if (wallet.hasPaidAccess) Color(0xFF00DCFF) else Color(0xFFFF50B4))
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "GRAFFITI ▾",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Black,
                                letterSpacing = 0.6.sp,
                                color = Color.White,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Clip
                            )
                        }
                    }

                    DropdownMenu(
                        expanded = showFreehandMenu,
                        onDismissRequest = { showFreehandMenu = false },
                        modifier = Modifier
                            .background(Color(0xFF1B1E2D))
                            .border(1.dp, Color(0xFF2B3145), RoundedCornerShape(8.dp))
                    ) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "Wildstyle Studio",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFFFF50B4)
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.AutoAwesome,
                                    contentDescription = null,
                                    tint = Color(0xFFFF50B4),
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            onClick = {
                                showFreehandMenu = false
                                onSwitchPage?.invoke(AppNavigationPage.WILDSTYLE_STUDIO)
                            },
                            modifier = Modifier.testTag("menu_switch_wildstyle")
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "Nano Banana AI",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFFFFDC00)
                                )
                            },
                            leadingIcon = {
                                Text("🍌", fontSize = 15.sp)
                            },
                            onClick = {
                                showFreehandMenu = false
                                onSwitchPage?.invoke(AppNavigationPage.NANO_BANANA_AI)
                            },
                            modifier = Modifier.testTag("menu_switch_nano_banana")
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "Blackbook ($savedCount)",
                                    fontSize = 13.sp,
                                    color = Color.White
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Collections,
                                    contentDescription = null,
                                    tint = Color(0xFF00DCFF),
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            onClick = {
                                showFreehandMenu = false
                                onOpenBlackbook?.invoke()
                            },
                            modifier = Modifier.testTag("menu_freehand_blackbook")
                        )
                        HorizontalDivider(color = Color(0xFF262B3D))
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = if (isProSubscribed) "VIP Pass Active 👑" else "VIP Store / Pass",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFFFFDC00)
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.AutoAwesome,
                                    contentDescription = null,
                                    tint = Color(0xFFFFDC00),
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            onClick = {
                                showFreehandMenu = false
                                onRequirePro()
                            },
                            modifier = Modifier.testTag("menu_pro_pass")
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = if (isSignedIn) "Artist Profile (${accountLabel?.take(14) ?: "Synced"})" else "Sign In / Artist Profile",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF00DCFF)
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.CloudSync,
                                    contentDescription = null,
                                    tint = if (isSignedIn) Color(0xFF8CFF50) else Color(0xFF00DCFF),
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            onClick = {
                                showFreehandMenu = false
                                onOpenCloudSync?.invoke()
                            },
                            modifier = Modifier.testTag("menu_cloud_sync")
                        )
                        HorizontalDivider(color = Color(0xFF262B3D))
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "Terms of Service",
                                    fontSize = 13.sp,
                                    color = Color.White
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Description,
                                    contentDescription = null,
                                    tint = Color(0xFF00DCFF),
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            onClick = {
                                showFreehandMenu = false
                                onOpenTerms?.invoke()
                            },
                            modifier = Modifier.testTag("menu_terms_of_service")
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "Privacy Policy",
                                    fontSize = 13.sp,
                                    color = Color.White
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Policy,
                                    contentDescription = null,
                                    tint = Color(0xFF00DCFF),
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            onClick = {
                                showFreehandMenu = false
                                onOpenPrivacy?.invoke()
                            },
                            modifier = Modifier.testTag("menu_privacy_policy")
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "Play Reviewer Access",
                                    fontSize = 13.sp,
                                    color = Color(0xFF38BDF8)
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Star,
                                    contentDescription = null,
                                    tint = Color(0xFF38BDF8),
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            onClick = {
                                showFreehandMenu = false
                                onOpenReviewerAccess?.invoke()
                            },
                            modifier = Modifier.testTag("menu_reviewer_access")
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "Rate App ⭐",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFFFFDC00)
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Star,
                                    contentDescription = null,
                                    tint = Color(0xFFFFDC00),
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            onClick = {
                                showFreehandMenu = false
                                onOpenRateApp?.invoke()
                            },
                            modifier = Modifier.testTag("menu_rate_app")
                        )
                    }
                }

                // Direct Account / Profile Pill (visible immediately on app launch)
                if (onOpenCloudSync != null) {
                    Surface(
                        color = Color(0xCC141724),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(
                            1.dp,
                            if (isSignedIn) Color(0xFF8CFF50).copy(alpha = 0.7f) else Color(0xFF00DCFF).copy(alpha = 0.65f)
                        ),
                        modifier = Modifier
                            .height(30.dp)
                            .consumeOverlayTouches()
                            .clickable { onOpenCloudSync() }
                            .testTag("btn_freehand_account")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.AccountCircle,
                                contentDescription = "Artist Profile & Sign In",
                                tint = if (isSignedIn) Color(0xFF8CFF50) else Color(0xFF00DCFF),
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (isSignedIn) {
                                    (accountLabel?.take(9) ?: "PROFILE")
                                } else {
                                    "SIGN IN"
                                },
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Black,
                                color = if (isSignedIn) Color.White else Color(0xFF00DCFF),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                }

                // Right pills: Stickers/Print icon pill + Save pill
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.consumeOverlayTouches()
                ) {
                    Surface(
                        color = Color(0xCC141724),
                        shape = RoundedCornerShape(15.dp),
                        border = BorderStroke(1.dp, Color(0xFFFACC15).copy(alpha = 0.7f)),
                        modifier = Modifier
                            .size(30.dp)
                            .clickable {
                                val bmp = drawingBitmap ?: return@clickable
                                if (onOpenStickerPrint != null) {
                                    onOpenStickerPrint(bmp, selectedWallType)
                                } else {
                                    onSaveRequested(bmp, selectedWallType)
                                }
                            }
                            .testTag("btn_draw_stickers_print")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.Style,
                                contentDescription = "Stickers & Print",
                                tint = Color(0xFFFACC15),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    Button(
                        onClick = {
                            val bmp = drawingBitmap ?: return@Button
                            onSaveRequested(bmp, selectedWallType)
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (hasPaidAccess) Color(0xFF00DCFF) else Color(0xFFFFDC00),
                            contentColor = Color.Black
                        ),
                        shape = RoundedCornerShape(15.dp),
                        contentPadding = PaddingValues(horizontal = 9.dp, vertical = 0.dp),
                        modifier = Modifier
                            .height(30.dp)
                            .testTag("btn_draw_save_art")
                    ) {
                        Icon(
                            imageVector = if (hasPaidAccess) Icons.Default.Save else Icons.Default.Lock,
                            contentDescription = null,
                            tint = Color.Black,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(
                            text = if (hasPaidAccess) "SAVE ART" else "SAVE / PRINT",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 0.3.sp,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            // Row 2: Shared Go Back (Undo), Redo, Delete + stroke count pill
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Start,
                modifier = Modifier.fillMaxWidth()
            ) {
                PageActionControls(
                    canUndo = undoStack.isNotEmpty(),
                    canRedo = redoStack.isNotEmpty(),
                    onUndo = {
                        if (undoStack.isNotEmpty()) {
                            val popped = undoStack.removeAt(undoStack.size - 1)
                            redoStack.add(popped)
                            redrawAllStrokes()
                        }
                    },
                    onRedo = {
                        if (redoStack.isNotEmpty()) {
                            val popped = redoStack.removeAt(redoStack.size - 1)
                            undoStack.add(popped)
                            val cv = drawingCanvas
                            if (cv != null) {
                                GraffitiBrushEngine.drawStroke(cv, popped)
                                renderTrigger++
                            } else {
                                redrawAllStrokes()
                            }
                        }
                    },
                    onDelete = {
                        undoStack.clear()
                        redoStack.clear()
                        previewStroke = null
                        previewTrigger++
                        drawingBitmap?.eraseColor(android.graphics.Color.TRANSPARENT)
                        renderTrigger++
                    },
                    undoTestTag = "btn_draw_undo",
                    redoTestTag = "btn_draw_redo",
                    deleteTestTag = "btn_draw_clear",
                    trailingContent = {
                        Text(
                            text = "${undoStack.size} tags",
                            fontSize = 10.sp,
                            color = Color(0xFFB4BBD0),
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(start = 2.dp, end = 8.dp)
                        )
                    },
                    modifier = Modifier.consumeOverlayTouches()
                )
            }
        }

        // ---- 3. Bottom Floating Dock + Swipeable HorizontalPager Overlay Tray ----
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .then(if (isBannerAdVisible) Modifier else Modifier.navigationBarsPadding())
                .padding(horizontal = 6.dp, vertical = 4.dp)
                .graphicsLayer { alpha = chromeAlpha }
        ) {
            // 3D Tag controls overlay (only when TAG_3D is active and no effect stamp is selected)
            val showTag3dControls = selectedBrush == BrushType.TAG_3D && selectedEffectStamp == null
            if (showTag3dControls) {
                val tag3dQuickColors = remember {
                    listOf(
                        Color.Black to "Black",
                        Color.White to "White",
                        Color(0xFFFF50B4) to "Pink",
                        Color(0xFF00DCFF) to "Cyan",
                        Color(0xFFFFDC00) to "Yellow",
                        Color(0xFF8CFF50) to "Lime",
                        Color(0xFFFF8C28) to "Orange",
                        Color(0xFFB464FF) to "Violet",
                        Color(0xFFFF2D55) to "Red",
                        Color(0xFFFFD166) to "Gold"
                    )
                }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 4.dp)
                        .consumeOverlayTouches()
                ) {
                    if (tag3dColorPickerTarget != null) {
                        val isShadowTarget = tag3dColorPickerTarget == "shadow"
                        Surface(
                            color = Color(0xF0141724),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, Color(0xFF00DCFF).copy(alpha = 0.6f)),
                            modifier = Modifier
                                .padding(bottom = 4.dp)
                                .testTag("panel_tag3d_color_picker")
                        ) {
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                item {
                                    Text(
                                        text = if (isShadowTarget) "SHADOW" else "OUTLINE",
                                        fontSize = 8.5.sp,
                                        fontWeight = FontWeight.Black,
                                        color = Color(0xFF00DCFF)
                                    )
                                }
                                items(tag3dQuickColors) { (swatchColor, swatchName) ->
                                    val activeTargetColor = if (isShadowTarget) tag3dShadowColor else tag3dOutlineColor
                                    val isSwatchSelected = activeTargetColor == swatchColor
                                    Box(
                                        modifier = Modifier
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .background(swatchColor)
                                            .border(
                                                width = if (isSwatchSelected) 2.dp else 1.dp,
                                                color = if (isSwatchSelected) Color(0xFF00DCFF) else Color(0xFF4A5168),
                                                shape = CircleShape
                                            )
                                            .clickable {
                                                if (isShadowTarget) {
                                                    tag3dShadowColor = swatchColor
                                                } else {
                                                    tag3dOutlineColor = swatchColor
                                                }
                                                tag3dColorPickerTarget = null
                                            }
                                            .testTag("tag3d_color_$swatchName")
                                    )
                                }
                            }
                        }
                    }

                    Surface(
                        color = Color(0xEB141724),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, Color(0xFF00DCFF).copy(alpha = 0.55f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("panel_tag3d_controls")
                    ) {
                        LazyRow(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            contentPadding = PaddingValues(horizontal = 7.dp, vertical = 3.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("list_tag3d_controls")
                        ) {
                            item {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = "3D ${tag3dDepth.toInt()}",
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Black,
                                        color = Color(0xFF00DCFF),
                                        modifier = Modifier.width(30.dp)
                                    )
                                    Slider(
                                        value = tag3dDepth,
                                        onValueChange = { newVal ->
                                            if (newVal > 20f && !isProSubscribed) {
                                                tag3dDepth = 20f
                                                if (!tag3dDepthVipTriggered) {
                                                    tag3dDepthVipTriggered = true
                                                    onRequirePro()
                                                }
                                            } else {
                                                tag3dDepth = newVal
                                            }
                                        },
                                        onValueChangeFinished = { tag3dDepthVipTriggered = false },
                                        valueRange = 0f..40f,
                                        colors = SliderDefaults.colors(
                                            thumbColor = Color(0xFF00DCFF),
                                            activeTrackColor = Color(0xFF00DCFF),
                                            inactiveTrackColor = Color(0xFF2A3046)
                                        ),
                                        modifier = Modifier
                                            .width(86.dp)
                                            .height(24.dp)
                                            .testTag("slider_tag3d_depth")
                                    )
                                    if (!isProSubscribed) {
                                        Icon(
                                            imageVector = Icons.Default.Lock,
                                            contentDescription = "VIP depth above 20",
                                            tint = Color(0xFFFFDC00),
                                            modifier = Modifier.size(10.dp)
                                        )
                                    }
                                }
                            }

                            item {
                                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                    ExtrusionDirection.values().forEach { dir ->
                                        val isDirSelected = tag3dDirection == dir
                                        Surface(
                                            color = if (isDirSelected) Color(0xFF00DCFF) else Color(0xFF1F2438),
                                            shape = RoundedCornerShape(5.dp),
                                            modifier = Modifier
                                                .clickable { tag3dDirection = dir }
                                                .testTag("chip_tag3d_dir_${dir.name}")
                                        ) {
                                            Text(
                                                text = dir.label,
                                                fontSize = 10.5.sp,
                                                fontWeight = FontWeight.Black,
                                                color = if (isDirSelected) Color.Black else Color.White,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            item {
                                val active = tag3dColorPickerTarget == "outline"
                                Surface(
                                    color = if (active) Color(0xFF00DCFF).copy(alpha = 0.22f) else Color(0xFF1B1F30),
                                    shape = RoundedCornerShape(5.dp),
                                    border = BorderStroke(
                                        1.dp,
                                        if (active) Color(0xFF00DCFF) else Color(0xFF2D334A)
                                    ),
                                    modifier = Modifier
                                        .clickable {
                                            tag3dColorPickerTarget = if (active) null else "outline"
                                        }
                                        .testTag("chip_tag3d_outline_color")
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(9.dp)
                                                .clip(CircleShape)
                                                .background(tag3dOutlineColor)
                                                .border(1.dp, Color.White, CircleShape)
                                        )
                                        Spacer(modifier = Modifier.width(3.dp))
                                        Text(
                                            text = "OUT",
                                            fontSize = 8.5.sp,
                                            fontWeight = FontWeight.Black,
                                            color = Color.White
                                        )
                                    }
                                }
                            }

                            item {
                                val active = tag3dColorPickerTarget == "shadow"
                                Surface(
                                    color = if (active) Color(0xFF00DCFF).copy(alpha = 0.22f) else Color(0xFF1B1F30),
                                    shape = RoundedCornerShape(5.dp),
                                    border = BorderStroke(
                                        1.dp,
                                        if (active) Color(0xFF00DCFF) else Color(0xFF2D334A)
                                    ),
                                    modifier = Modifier
                                        .clickable {
                                            tag3dColorPickerTarget = if (active) null else "shadow"
                                        }
                                        .testTag("chip_tag3d_shadow_color")
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(9.dp)
                                                .clip(CircleShape)
                                                .background(tag3dShadowColor)
                                                .border(1.dp, Color.White, CircleShape)
                                        )
                                        Spacer(modifier = Modifier.width(3.dp))
                                        Text(
                                            text = "SHD",
                                            fontSize = 8.5.sp,
                                            fontWeight = FontWeight.Black,
                                            color = Color.White
                                        )
                                    }
                                }
                            }

                            items(Tag3dFillMode.values()) { mode ->
                                val isModeSelected = tag3dFillMode == mode
                                val isLocked = mode.isPro && !isProSubscribed
                                Surface(
                                    color = if (isModeSelected) Color(0xFF69F0AE).copy(alpha = 0.22f) else Color(0xFF1B1F30),
                                    shape = RoundedCornerShape(5.dp),
                                    border = BorderStroke(
                                        1.dp,
                                        if (isModeSelected) Color(0xFF69F0AE) else if (isLocked) Color(0xFF635222) else Color(0xFF2D334A)
                                    ),
                                    modifier = Modifier
                                        .clickable {
                                            if (isLocked) {
                                                onRequirePro()
                                            } else {
                                                tag3dFillMode = mode
                                            }
                                        }
                                        .testTag("chip_tag3d_fill_${mode.name}")
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = mode.label,
                                            fontSize = 8.5.sp,
                                            fontWeight = FontWeight.Black,
                                            color = if (isModeSelected) Color(0xFF69F0AE) else Color(0xFFB0B7CD)
                                        )
                                        if (isLocked) {
                                            Spacer(modifier = Modifier.width(2.dp))
                                            Icon(
                                                imageVector = Icons.Default.Lock,
                                                contentDescription = "VIP",
                                                tint = Color(0xFFFFDC00),
                                                modifier = Modifier.size(8.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Collapsed Quick-Wall Strip: rendered ONLY when !isTrayExpanded || pagerState.currentPage != 4
            // Ensures strictly 1 node per draw_wall_* testTag on every frame!
            if (!isTrayExpanded || pagerState.currentPage != 4) {
                Surface(
                    color = Color(0xCC141724),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, Color(0xFF272C40)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(26.dp)
                        .consumeOverlayTouches()
                ) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(GraffitiPalettes.FREEHAND_WALLS) { wall ->
                            val isSelected = selectedWallType == wall.type
                            val isLocked = wall.isPro && !hasPaidAccess
                            Surface(
                                color = if (isSelected) Color(0xFF00DCFF).copy(alpha = 0.22f) else Color(0xFF1A1E2E),
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (isSelected) Color(0xFF00DCFF) else if (isLocked) Color(0xFF635222) else Color(0xFF2D334A)
                                ),
                                modifier = Modifier
                                    .height(20.dp)
                                    .clickable {
                                        if (isLocked) {
                                            onRequirePro()
                                        } else {
                                            selectedWallType = wall.type
                                        }
                                    }
                                    .testTag("draw_wall_${wall.type.name}")
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (wall.type == WallType.TRANSPARENT) Color(0xFF33394E)
                                                else wall.color
                                            )
                                            .border(0.75.dp, Color.White.copy(alpha = 0.6f), CircleShape)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = wall.name,
                                        fontSize = 8.5.sp,
                                        fontWeight = if (isSelected) FontWeight.Black else FontWeight.Medium,
                                        color = if (isSelected) Color(0xFF00DCFF) else Color(0xFFA8B0C6),
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                    if (isLocked) {
                                        Spacer(modifier = Modifier.width(3.dp))
                                        Icon(
                                            imageVector = Icons.Default.Lock,
                                            contentDescription = "Locked Pro Wall",
                                            tint = Color(0xFFFFDC00),
                                            modifier = Modifier
                                                .size(9.dp)
                                                .testTag("lock_badge_${wall.type.name}")
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Swipeable HorizontalPager Overlay Tray (ExitTransition.None prevents duplicate testTags on collapse)
            AnimatedVisibility(
                visible = isTrayExpanded,
                enter = fadeIn(tween(120)),
                exit = ExitTransition.None
            ) {
                Surface(
                    color = Color(0xEB141724),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, Color(0xFF2B3148)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp)
                        .consumeOverlayTouches()
                        .testTag("freehand_overlay_tray")
                ) {
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.fillMaxWidth()
                    ) { page ->
                        when (page) {
                            // Page 0: Caps (TAG_3D at index 2 so chip_brush_tag_3d is immediately displayed at 320dp)
                            0 -> {
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    items(BrushType.CAP_BRUSHES) { brush ->
                                        val isSelected = selectedBrush == brush && selectedEffectStamp == null && !isDragMoveMode
                                        val isLocked = brush.isPro && !hasPaidAccess
                                        val activeColor = brushAccentColor(brush)
                                        Surface(
                                            color = if (isSelected) activeColor.copy(alpha = 0.22f) else Color(0xFF1A1E2E),
                                            shape = RoundedCornerShape(9.dp),
                                            border = BorderStroke(
                                                1.dp,
                                                if (isSelected) activeColor else if (isLocked) Color(0xFF635222) else Color(0xFF2C3248)
                                            ),
                                            modifier = Modifier
                                                .height(30.dp)
                                                .clickable {
                                                    if (isLocked) {
                                                        onRequirePro()
                                                    } else {
                                                        isDragMoveMode = false
                                                        selectedBrush = brush
                                                        selectedEffectStamp = null
                                                        strokeWidth = brush.defaultSize
                                                        if (brush == BrushType.TAG_3D && !hasInitializedTag3dFill) {
                                                            hasInitializedTag3dFill = true
                                                            selectedColor = Color.White
                                                        }
                                                        if (brush != BrushType.TAG_3D) {
                                                            tag3dColorPickerTarget = null
                                                        }
                                                    }
                                                }
                                                .testTag("chip_brush_${brush.id}")
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.padding(horizontal = 7.dp)
                                            ) {
                                                Icon(
                                                    imageVector = brushIcon(brush),
                                                    contentDescription = null,
                                                    tint = if (isSelected) activeColor else Color(0xFF8E95AA),
                                                    modifier = Modifier.size(12.dp)
                                                )
                                                Spacer(modifier = Modifier.width(3.dp))
                                                Text(
                                                    text = brush.displayName,
                                                    fontSize = 9.5.sp,
                                                    fontWeight = if (isSelected) FontWeight.Black else FontWeight.Bold,
                                                    color = if (isSelected) activeColor else Color(0xFFC2C8DA),
                                                    maxLines = 1,
                                                    softWrap = false
                                                )
                                                if (isLocked) {
                                                    Spacer(modifier = Modifier.width(3.dp))
                                                    Icon(
                                                        imageVector = Icons.Default.Lock,
                                                        contentDescription = "Locked Pro Tool",
                                                        tint = Color(0xFFFFDC00),
                                                        modifier = Modifier
                                                            .size(10.dp)
                                                            .testTag("lock_badge_${brush.id}")
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            // Page 1: 6 Auto-Styles in a 2x3 grid (100% Free to draw, no HorizontalPager scroll conflict)
                            1 -> {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(5.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp, vertical = 6.dp)
                                ) {
                                    BrushType.AUTO_STYLE_BRUSHES.chunked(3).forEach { rowBrushes ->
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            rowBrushes.forEach { brush ->
                                                val isSelected = selectedBrush == brush && selectedEffectStamp == null && !isDragMoveMode
                                                val isLocked = brush.isPro && !hasPaidAccess
                                                val activeColor = brushAccentColor(brush)
                                                Surface(
                                                    color = if (isSelected) activeColor.copy(alpha = 0.22f) else Color(0xFF1A1E2E),
                                                    shape = RoundedCornerShape(9.dp),
                                                    border = BorderStroke(
                                                        1.dp,
                                                        if (isSelected) activeColor else if (isLocked) Color(0xFF635222) else Color(0xFF2C3248)
                                                    ),
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .clickable {
                                                            if (isLocked) {
                                                                onRequirePro()
                                                            } else {
                                                                isDragMoveMode = false
                                                                selectedBrush = brush
                                                                selectedEffectStamp = null
                                                                tag3dColorPickerTarget = null
                                                                strokeWidth = brush.defaultSize
                                                            }
                                                        }
                                                        .testTag("chip_brush_${brush.id}")
                                                ) {
                                                    Column(
                                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp)
                                                    ) {
                                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                                            Icon(
                                                                imageVector = brushIcon(brush),
                                                                contentDescription = null,
                                                                tint = activeColor,
                                                                modifier = Modifier.size(11.dp)
                                                            )
                                                            Spacer(modifier = Modifier.width(3.dp))
                                                            Text(
                                                                text = brush.displayName,
                                                                fontSize = 9.5.sp,
                                                                fontWeight = FontWeight.Black,
                                                                color = if (isSelected) activeColor else Color.White,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                                modifier = Modifier.weight(1f)
                                                            )
                                                            if (isLocked) {
                                                                Spacer(modifier = Modifier.width(2.dp))
                                                                Icon(
                                                                    imageVector = Icons.Default.Lock,
                                                                    contentDescription = "Locked Pro Style",
                                                                    tint = Color(0xFFFFDC00),
                                                                    modifier = Modifier
                                                                        .size(10.dp)
                                                                        .testTag("lock_badge_${brush.id}")
                                                                )
                                                            }
                                                        }
                                                        Text(
                                                            text = brush.iconDesc,
                                                            fontSize = 7.5.sp,
                                                            color = Color(0xFF94A3B8),
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            // Page 2: Colors (Primary + Secondary/Halo + Size/Drip sliders)
                            2 -> {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp, vertical = 5.dp)
                                ) {
                                    // Primary color swatches
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = "MAIN",
                                            fontSize = 8.5.sp,
                                            fontWeight = FontWeight.Black,
                                            color = Color(0xFF94A3B8),
                                            modifier = Modifier.width(34.dp)
                                        )
                                        LazyRow(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            items(GraffitiPalettes.FILLS) { colorOption ->
                                                val isSelected = selectedColor == colorOption.color
                                                Box(
                                                    contentAlignment = Alignment.Center,
                                                    modifier = Modifier
                                                        .size(24.dp)
                                                        .clip(CircleShape)
                                                        .background(colorOption.color)
                                                        .border(
                                                            width = if (isSelected) 2.5.dp else 1.dp,
                                                            color = if (isSelected) Color.White else Color(0xFF2C3247),
                                                            shape = CircleShape
                                                        )
                                                        .clickable { selectedColor = colorOption.color }
                                                        .testTag("draw_color_${colorOption.name}")
                                                ) {
                                                    if (isSelected) {
                                                        Box(
                                                            modifier = Modifier
                                                                .size(6.dp)
                                                                .clip(CircleShape)
                                                                .background(if (colorOption.color == Color.White) Color.Black else Color.White)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    Spacer(modifier = Modifier.height(4.dp))

                                    // Secondary / Fade / Halo color swatches
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = "2ND",
                                            fontSize = 8.5.sp,
                                            fontWeight = FontWeight.Black,
                                            color = Color(0xFF00DCFF),
                                            modifier = Modifier.width(34.dp)
                                        )
                                        LazyRow(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            items(GraffitiPalettes.FILLS) { colorOption ->
                                                val isSelected = secondaryColor == colorOption.color
                                                Box(
                                                    contentAlignment = Alignment.Center,
                                                    modifier = Modifier
                                                        .size(20.dp)
                                                        .clip(CircleShape)
                                                        .background(colorOption.color)
                                                        .border(
                                                            width = if (isSelected) 2.dp else 1.dp,
                                                            color = if (isSelected) Color(0xFF00DCFF) else Color(0xFF2C3247),
                                                            shape = CircleShape
                                                        )
                                                        .clickable {
                                                            secondaryColor = colorOption.color
                                                            haloColor = colorOption.color
                                                        }
                                                        .testTag("draw_secondary_color_${colorOption.name}")
                                                ) {
                                                    if (isSelected) {
                                                        Box(
                                                            modifier = Modifier
                                                                .size(5.dp)
                                                                .clip(CircleShape)
                                                                .background(if (colorOption.color == Color.White) Color.Black else Color.White)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    // Size & Drip sliders
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 2.dp)
                                    ) {
                                        Text(
                                            text = "SIZE",
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Black,
                                            color = Color(0xFF8E95AA),
                                            modifier = Modifier.width(30.dp)
                                        )
                                        Slider(
                                            value = strokeWidth,
                                            onValueChange = { strokeWidth = it },
                                            valueRange = 8f..68f,
                                            colors = SliderDefaults.colors(
                                                thumbColor = Color(0xFF00DCFF),
                                                activeTrackColor = Color(0xFF00DCFF),
                                                inactiveTrackColor = Color(0xFF262B3D)
                                            ),
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(24.dp)
                                                .testTag("slider_brush_size")
                                        )
                                        Box(
                                            modifier = Modifier
                                                .padding(start = 5.dp)
                                                .size((strokeWidth * 0.35f).coerceIn(8f, 20f).dp)
                                                .clip(CircleShape)
                                                .background(selectedColor)
                                                .border(1.dp, Color.White, CircleShape)
                                        )
                                        if (selectedBrush == BrushType.DRIP ||
                                            selectedBrush == BrushType.MOP ||
                                            selectedBrush == BrushType.SLAP_HANDSTYLE
                                        ) {
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = "DRIP",
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.Black,
                                                color = Color(0xFF8CFF50),
                                                modifier = Modifier.width(28.dp)
                                            )
                                            Slider(
                                                value = dripLengthMultiplier,
                                                onValueChange = { dripLengthMultiplier = it },
                                                valueRange = 0.5f..2.5f,
                                                colors = SliderDefaults.colors(
                                                    thumbColor = Color(0xFF8CFF50),
                                                    activeTrackColor = Color(0xFF8CFF50),
                                                    inactiveTrackColor = Color(0xFF262B3D)
                                                ),
                                                modifier = Modifier
                                                    .weight(0.75f)
                                                    .height(24.dp)
                                                    .testTag("slider_drip_multiplier")
                                            )
                                        }
                                    }
                                }
                            }

                            // Page 3: FX (Stamps, + TAG, Drag toggle, Stamp size)
                            3 -> {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp)
                                ) {
                                    LazyRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        items(EffectStamp.values()) { stamp ->
                                            val isSelected = selectedEffectStamp == stamp && !isDragMoveMode
                                            val stampColor = when (stamp) {
                                                EffectStamp.SHINE -> Color(0xFF00DCFF)
                                                EffectStamp.SPLATTER -> Color(0xFFFF50B4)
                                                EffectStamp.RUNS -> Color(0xFF8CFF50)
                                            }
                                            Surface(
                                                color = if (isSelected) stampColor.copy(alpha = 0.22f) else Color(0xFF1A1E2E),
                                                shape = RoundedCornerShape(9.dp),
                                                border = BorderStroke(
                                                    1.dp,
                                                    if (isSelected) stampColor else Color(0xFF2C3248)
                                                ),
                                                modifier = Modifier
                                                    .height(30.dp)
                                                    .clickable {
                                                        isDragMoveMode = false
                                                        selectedEffectStamp = if (isSelected) null else stamp
                                                        tag3dColorPickerTarget = null
                                                    }
                                                    .testTag("chip_stamp_${stamp.id}")
                                            ) {
                                                Box(
                                                    contentAlignment = Alignment.Center,
                                                    modifier = Modifier.padding(horizontal = 9.dp)
                                                ) {
                                                    Text(
                                                        text = "${stamp.iconEmoji} ${stamp.displayName}",
                                                        fontSize = 10.sp,
                                                        fontWeight = if (isSelected) FontWeight.Black else FontWeight.Bold,
                                                        color = if (isSelected) stampColor else Color(0xFFC2C8DA),
                                                        maxLines = 1,
                                                        softWrap = false
                                                    )
                                                }
                                            }
                                        }

                                        item {
                                            Surface(
                                                color = Color(0xFF1E2235),
                                                shape = RoundedCornerShape(9.dp),
                                                border = BorderStroke(1.dp, Color(0xFFFFDC00).copy(alpha = 0.7f)),
                                                modifier = Modifier
                                                    .height(30.dp)
                                                    .clickable {
                                                        val words = listOf("GRAFFITI", "KINGZ", "WILD", "FRESH", "CREW")
                                                        val word = words[tagWordCounter % words.size]
                                                        tagWordCounter++
                                                        val cx = canvasSize.width * 0.5f
                                                        val cy = canvasSize.height * 0.5f
                                                        val stroke = FreehandStroke(
                                                            brushType = selectedBrush,
                                                            color = selectedColor.toArgb(),
                                                            strokeWidth = strokeWidth.coerceAtLeast(28f),
                                                            points = listOf(DrawPoint(cx, cy)),
                                                            tagText = word
                                                        )
                                                        undoStack.add(stroke)
                                                        redoStack.clear()
                                                        redrawAllStrokes()
                                                        isDragMoveMode = true
                                                    }
                                                    .testTag("btn_add_draggable_lettering")
                                            ) {
                                                Box(
                                                    contentAlignment = Alignment.Center,
                                                    modifier = Modifier.padding(horizontal = 9.dp)
                                                ) {
                                                    Text(
                                                        text = "+ TAG",
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.Black,
                                                        color = Color(0xFFFFDC00),
                                                        maxLines = 1,
                                                        softWrap = false
                                                    )
                                                }
                                            }
                                        }

                                        item {
                                            Surface(
                                                color = if (isDragMoveMode) Color(0xFF00DCFF) else Color(0xFF1E2235),
                                                shape = RoundedCornerShape(9.dp),
                                                border = BorderStroke(
                                                    1.dp,
                                                    if (isDragMoveMode) Color(0xFF00DCFF) else Color(0xFF3E4560)
                                                ),
                                                modifier = Modifier
                                                    .height(30.dp)
                                                    .clickable { isDragMoveMode = !isDragMoveMode }
                                                    .testTag("btn_toggle_drag_items")
                                            ) {
                                                Box(
                                                    contentAlignment = Alignment.Center,
                                                    modifier = Modifier.padding(horizontal = 9.dp)
                                                ) {
                                                    Text(
                                                        text = if (isDragMoveMode) "✋ DRAG ON" else "✋ DRAG",
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.Black,
                                                        color = if (isDragMoveMode) Color.Black else Color(0xFF00DCFF),
                                                        maxLines = 1,
                                                        softWrap = false
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    if (selectedEffectStamp != null) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 10.dp)
                                        ) {
                                            Text(
                                                text = "STAMP",
                                                fontSize = 8.5.sp,
                                                fontWeight = FontWeight.Black,
                                                color = Color(0xFF8E95AA)
                                            )
                                            Slider(
                                                value = stampSizeFraction,
                                                onValueChange = { stampSizeFraction = it },
                                                valueRange = 0.05f..0.40f,
                                                colors = SliderDefaults.colors(
                                                    thumbColor = Color(0xFF00DCFF),
                                                    activeTrackColor = Color(0xFF00DCFF),
                                                    inactiveTrackColor = Color(0xFF262B3D)
                                                ),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(24.dp)
                                            )
                                            Text(
                                                text = "${(stampSizeFraction * 100).toInt()}%",
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.Black,
                                                color = Color(0xFF00DCFF)
                                            )
                                        }
                                    }
                                }
                            }

                            // Page 4: Wall (includes HELLO_SLAP_STICKER; testTag attached ONLY when expanded on page 4)
                            else -> {
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    items(GraffitiPalettes.FREEHAND_WALLS) { wall ->
                                        val isSelected = selectedWallType == wall.type
                                        val isLocked = wall.isPro && !hasPaidAccess
                                        val attachWallTag = isTrayExpanded && pagerState.currentPage == 4
                                        Surface(
                                            color = if (isSelected) Color(0xFF00DCFF).copy(alpha = 0.22f) else Color(0xFF1A1E2E),
                                            shape = RoundedCornerShape(9.dp),
                                            border = BorderStroke(
                                                1.dp,
                                                if (isSelected) Color(0xFF00DCFF) else if (isLocked) Color(0xFF635222) else Color(0xFF2C3248)
                                            ),
                                            modifier = Modifier
                                                .height(30.dp)
                                                .clickable {
                                                    if (isLocked) {
                                                        onRequirePro()
                                                    } else {
                                                        selectedWallType = wall.type
                                                    }
                                                }
                                                .then(
                                                    if (attachWallTag) Modifier.testTag("draw_wall_${wall.type.name}")
                                                    else Modifier
                                                )
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.padding(horizontal = 8.dp)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(10.dp)
                                                        .clip(CircleShape)
                                                        .background(
                                                            if (wall.type == WallType.TRANSPARENT) Color(0xFF33394E)
                                                            else wall.color
                                                        )
                                                        .border(1.dp, Color.White.copy(alpha = 0.6f), CircleShape)
                                                )
                                                Spacer(modifier = Modifier.width(5.dp))
                                                Text(
                                                    text = wall.name,
                                                    fontSize = 9.5.sp,
                                                    fontWeight = if (isSelected) FontWeight.Black else FontWeight.Bold,
                                                    color = if (isSelected) Color(0xFF00DCFF) else Color(0xFFC2C8DA),
                                                    maxLines = 1,
                                                    softWrap = false
                                                )
                                                if (isLocked) {
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Icon(
                                                        imageVector = Icons.Default.Lock,
                                                        contentDescription = "Locked Pro Wall",
                                                        tint = Color(0xFFFFDC00),
                                                        modifier = Modifier
                                                            .size(10.dp)
                                                            .then(
                                                                if (attachWallTag) Modifier.testTag("lock_badge_${wall.type.name}")
                                                                else Modifier
                                                            )
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            // Compact 5-Button Bottom Dock (Caps | Styles | Colors | FX | Wall + collapse chevron)
            val swipeThresholdPx = with(density) { 48.dp.toPx() }.coerceAtLeast(120f)
            var dockDragAccumPx by remember { mutableFloatStateOf(0f) }
            var dockSwipedInGesture by remember { mutableStateOf(false) }

            Surface(
                color = Color(0xE6141724),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, Color(0xFF2D344E)),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp)
                    .consumeOverlayTouches()
                    .pointerInput(Unit) {
                        detectHorizontalDragGestures(
                            onDragStart = {
                                dockDragAccumPx = 0f
                                dockSwipedInGesture = false
                            },
                            onDragEnd = {
                                dockDragAccumPx = 0f
                                dockSwipedInGesture = false
                            },
                            onDragCancel = {
                                dockDragAccumPx = 0f
                                dockSwipedInGesture = false
                            },
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                if (dockSwipedInGesture) return@detectHorizontalDragGestures
                                dockDragAccumPx += dragAmount
                                if (abs(dockDragAccumPx) >= swipeThresholdPx) {
                                    val delta = if (dockDragAccumPx < 0f) 1 else -1
                                    val nextPage = (pagerState.currentPage + delta).coerceIn(0, 4)
                                    dockSwipedInGesture = true
                                    isTrayExpanded = true
                                    coroutineScope.launch {
                                        pagerState.animateScrollToPage(nextPage)
                                    }
                                }
                            }
                        )
                    }
                    .testTag("freehand_bottom_dock")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 4.dp)
                ) {
                    val dockTabs = remember {
                        listOf(
                            Triple(0, "Caps", Icons.Default.Brush),
                            Triple(1, "Styles", Icons.Default.AutoAwesome),
                            Triple(2, "Colors", Icons.Default.Palette),
                            Triple(3, "FX", Icons.Default.AutoFixHigh),
                            Triple(4, "Wall", Icons.Default.Layers)
                        )
                    }
                    dockTabs.forEach { (idx, label, icon) ->
                        val isActive = isTrayExpanded && pagerState.currentPage == idx
                        val tint = if (isActive) Color(0xFF00DCFF) else Color(0xFFA8B0C6)
                        Surface(
                            color = if (isActive) Color(0xFF00DCFF).copy(alpha = 0.16f) else Color.Transparent,
                            shape = RoundedCornerShape(11.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(30.dp)
                                .clickable {
                                    if (!isTrayExpanded) {
                                        isTrayExpanded = true
                                        coroutineScope.launch { pagerState.animateScrollToPage(idx) }
                                    } else if (pagerState.currentPage == idx) {
                                        isTrayExpanded = false
                                    } else {
                                        coroutineScope.launch { pagerState.animateScrollToPage(idx) }
                                    }
                                }
                                .testTag("dock_tab_${label.lowercase()}")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                                modifier = Modifier.padding(horizontal = 2.dp)
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = label,
                                    tint = tint,
                                    modifier = Modifier.size(13.dp)
                                )
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    text = label,
                                    fontSize = 9.5.sp,
                                    fontWeight = if (isActive) FontWeight.Black else FontWeight.Bold,
                                    color = tint,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Clip
                                )
                            }
                        }
                    }

                    IconButton(
                        onClick = { isTrayExpanded = !isTrayExpanded },
                        modifier = Modifier
                            .size(30.dp)
                            .testTag("btn_dock_collapse")
                    ) {
                        Icon(
                            imageVector = if (isTrayExpanded) Icons.Default.KeyboardArrowDown else Icons.Default.KeyboardArrowUp,
                            contentDescription = if (isTrayExpanded) "Collapse tool tray" else "Expand tool tray",
                            tint = Color(0xFFCBD5E1),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}
