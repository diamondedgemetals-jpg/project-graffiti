package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.positionChanged
import kotlin.math.abs
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.FormatPaint
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.engine.GraffitiBrushEngine
import com.example.engine.GraffitiRenderer
import com.example.model.BrushType
import com.example.model.CanvasItemType
import com.example.model.DrawPoint
import com.example.model.DraggableCanvasItem
import com.example.model.DripDrop
import com.example.model.FreehandStroke
import com.example.model.GraffitiConfig
import com.example.model.GraffitiPalettes
import com.example.model.MascotCharacter
import com.example.model.MascotPosition
import com.example.model.StreetStencil
import kotlin.math.hypot

private enum class CanvasInteractionMode {
    MOVE_DRAG,
    PAINT_DRAW
}

private enum class DragTargetType {
    NONE,
    LETTERING,
    MASCOT,
    CUSTOM_ITEM
}

private fun defaultMascotNormalizedCoords(cfg: GraffitiConfig): Pair<Float, Float> {
    val defaultMascotX = when (cfg.mascotPosition) {
        MascotPosition.RIGHT -> (cfg.letterNormX + 0.26f).coerceIn(0.15f, 0.88f)
        MascotPosition.LEFT -> (cfg.letterNormX - 0.26f).coerceIn(0.12f, 0.85f)
        MascotPosition.TOP -> 0.5f
    }
    val defaultMascotY = when (cfg.mascotPosition) {
        MascotPosition.TOP -> (cfg.letterNormY - 0.25f).coerceIn(0.15f, 0.85f)
        else -> cfg.letterNormY
    }
    return defaultMascotX to defaultMascotY
}

private fun hitTestStrictTarget(normX: Float, normY: Float, cfg: GraffitiConfig): Pair<DragTargetType, String?> {
    val hitItem = cfg.customItems.lastOrNull { item ->
        val radius = (0.14f * item.scale).coerceIn(0.10f, 0.26f)
        hypot(normX - item.normX, normY - item.normY) < radius
    }
    if (hitItem != null) {
        return DragTargetType.CUSTOM_ITEM to hitItem.id
    }
    if (cfg.mascot != MascotCharacter.NONE) {
        val (defX, defY) = defaultMascotNormalizedCoords(cfg)
        val mx = cfg.mascotNormX ?: defX
        val my = cfg.mascotNormY ?: defY
        val radius = (0.20f * cfg.mascotScale).coerceIn(0.12f, 0.30f)
        if (hypot(normX - mx, normY - my) < radius) {
            return DragTargetType.MASCOT to null
        }
    }
    val halfW = (0.28f * cfg.letterScale).coerceIn(0.16f, 0.45f)
    val halfH = (0.16f * cfg.letterScale).coerceIn(0.10f, 0.30f)
    if (abs(normX - cfg.letterNormX) < halfW && abs(normY - cfg.letterNormY) < halfH) {
        return DragTargetType.LETTERING to null
    }
    return DragTargetType.NONE to null
}

@Composable
fun GraffitiCanvas(
    config: GraffitiConfig,
    onRandomize: () -> Unit,
    onReshuffleSplats: () -> Unit,
    onUpdateConfig: ((GraffitiConfig) -> Unit)? = null,
    isFullscreen: Boolean = false,
    onToggleFullscreen: (() -> Unit)? = null,
    onCycleMascot: (() -> Unit)? = null,
    compactForIme: Boolean = false,
    fillMaxSpace: Boolean = false,
    topOverlayPadding: Dp = 0.dp,
    bottomOverlayPadding: Dp = 0.dp,
    onCommitSnapshot: ((GraffitiConfig) -> Unit)? = null,
    onCanvasTouchStart: (() -> Unit)? = null,
    onUndoStrokeOverride: (() -> Unit)? = null,
    onRedoStrokeOverride: (() -> Unit)? = null,
    canUndoOverride: Boolean? = null,
    canRedoOverride: Boolean? = null,
    modifier: Modifier = Modifier
) {
    val scaleAnim = remember { Animatable(1f) }
    val context = LocalContext.current
    val currentConfig by rememberUpdatedState(config)
    val currentOnUpdate by rememberUpdatedState(onUpdateConfig)
    val currentOnCommitSnapshot by rememberUpdatedState(onCommitSnapshot)
    val currentOnCanvasTouchStart by rememberUpdatedState(onCanvasTouchStart)

    // Mode: Move/Drag items vs Touch Paint Drawing
    var interactionMode by remember { mutableStateOf(CanvasInteractionMode.MOVE_DRAG) }

    // Brush state for Touch Paint mode
    var selectedBrush by remember { mutableStateOf(BrushType.SPRAY) }
    var brushSize by remember { mutableFloatStateOf(26f) }
    var selectedColorIdx by remember { mutableIntStateOf(0) }
    val activeBrushColor = GraffitiPalettes.FILLS.getOrElse(selectedColorIdx) { GraffitiPalettes.FILLS[0] }.color

    // Active stroke in progress during touch drawing
    val activeStrokePoints = remember { mutableStateListOf<DrawPoint>() }
    val activeStrokeDrips = remember { mutableStateListOf<DripDrop>() }
    val localUndoStack = remember { mutableStateListOf<FreehandStroke>() }
    val localRedoStack = remember { mutableStateListOf<FreehandStroke>() }
    var activeDragTarget by remember { mutableStateOf(DragTargetType.NONE) }
    var activeCustomItemId by remember { mutableStateOf<String?>(null) }
    var selectedTarget by remember { mutableStateOf(DragTargetType.NONE) }
    var selectedCustomItemId by remember { mutableStateOf<String?>(null) }
    var canvasSize by remember { mutableStateOf(IntSize(1000, 600)) }

    LaunchedEffect(config.customItems, config.mascot, interactionMode) {
        if (interactionMode == CanvasInteractionMode.PAINT_DRAW) {
            selectedTarget = DragTargetType.NONE
            selectedCustomItemId = null
        } else if (selectedTarget == DragTargetType.CUSTOM_ITEM &&
            config.customItems.none { it.id == selectedCustomItemId }
        ) {
            selectedTarget = DragTargetType.NONE
            selectedCustomItemId = null
        } else if (selectedTarget == DragTargetType.MASCOT && config.mascot == MascotCharacter.NONE) {
            selectedTarget = DragTargetType.NONE
        }
    }

    val effectiveStrokes = if (onUpdateConfig != null) config.freehandStrokes else localUndoStack
    val effectiveRedoStrokes = if (onUpdateConfig != null) config.redoFreehandStrokes else localRedoStack
    val canUndoStroke = canUndoOverride ?: effectiveStrokes.isNotEmpty()
    val canRedoStroke = canRedoOverride ?: effectiveRedoStrokes.isNotEmpty()

    val commitStroke: (FreehandStroke) -> Unit = { newStroke ->
        val updater = currentOnUpdate
        if (updater != null) {
            val cfg = currentConfig
            currentOnCommitSnapshot?.invoke(cfg)
            updater(
                cfg.copy(
                    freehandStrokes = cfg.freehandStrokes + newStroke,
                    redoFreehandStrokes = emptyList()
                )
            )
        } else {
            localUndoStack.add(newStroke)
            localRedoStack.clear()
        }
    }

    val performUndoStroke: () -> Unit = {
        if (onUndoStrokeOverride != null) {
            onUndoStrokeOverride.invoke()
        } else {
            val updater = currentOnUpdate
            if (updater != null) {
                val cfg = currentConfig
                if (cfg.freehandStrokes.isNotEmpty()) {
                    val popped = cfg.freehandStrokes.last()
                    updater(
                        cfg.copy(
                            freehandStrokes = cfg.freehandStrokes.dropLast(1),
                            redoFreehandStrokes = cfg.redoFreehandStrokes + popped
                        )
                    )
                }
            } else if (localUndoStack.isNotEmpty()) {
                val popped = localUndoStack.removeAt(localUndoStack.lastIndex)
                localRedoStack.add(popped)
            }
        }
    }

    val performRedoStroke: () -> Unit = {
        if (onRedoStrokeOverride != null) {
            onRedoStrokeOverride.invoke()
        } else {
            val updater = currentOnUpdate
            if (updater != null) {
                val cfg = currentConfig
                if (cfg.redoFreehandStrokes.isNotEmpty()) {
                    val restored = cfg.redoFreehandStrokes.last()
                    updater(
                        cfg.copy(
                            freehandStrokes = cfg.freehandStrokes + restored,
                            redoFreehandStrokes = cfg.redoFreehandStrokes.dropLast(1)
                        )
                    )
                }
            } else if (localRedoStack.isNotEmpty()) {
                val restored = localRedoStack.removeAt(localRedoStack.lastIndex)
                localUndoStack.add(restored)
            }
        }
    }

    val clearAllStrokes: () -> Unit = {
        val updater = currentOnUpdate
        if (updater != null) {
            val cfg = currentConfig
            currentOnCommitSnapshot?.invoke(cfg)
            updater(
                cfg.copy(
                    freehandStrokes = emptyList(),
                    redoFreehandStrokes = emptyList()
                )
            )
        } else {
            localUndoStack.clear()
            localRedoStack.clear()
        }
    }

    // Bounce animation when randomized
    LaunchedEffect(config.splatSeed) {
        scaleAnim.animateTo(
            targetValue = 1.02f,
            animationSpec = tween(durationMillis = 100, easing = FastOutSlowInEasing)
        )
        scaleAnim.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 150, easing = FastOutSlowInEasing)
        )
    }

    val canvasShape = if (fillMaxSpace) RoundedCornerShape(0.dp) else RoundedCornerShape(16.dp)
    Column(modifier = if (fillMaxSpace) modifier.fillMaxSize() else modifier.fillMaxWidth()) {
        Box(
            modifier = (if (fillMaxSpace) {
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
            } else {
                Modifier
                    .fillMaxWidth()
                    .height(
                        when {
                            compactForIme -> 130.dp
                            isFullscreen -> 420.dp
                            else -> 300.dp
                        }
                    )
            })
                .clip(canvasShape)
                .then(
                    if (fillMaxSpace) {
                        Modifier
                    } else {
                        Modifier
                            .border(
                                width = 2.dp,
                                color = if (interactionMode == CanvasInteractionMode.PAINT_DRAW) Color(0xFFFF50B4) else Color(0xFF2A2D3E),
                                shape = canvasShape
                            )
                            .shadow(12.dp, canvasShape)
                    }
                )
                .scale(scaleAnim.value)
                .onSizeChanged { if (it.width > 0 && it.height > 0) canvasSize = it }
                .testTag("graffiti_canvas_container")
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(interactionMode, selectedBrush, brushSize, selectedColorIdx) {
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)

                        if (interactionMode == CanvasInteractionMode.MOVE_DRAG) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = true)
                                currentOnCanvasTouchStart?.invoke()
                                val downPos = down.position
                                var hasMoved = false
                                var isMultiTouch = false

                                val initialCfg = currentConfig
                                val normX = (downPos.x / w).coerceIn(0.05f, 0.95f)
                                val normY = (downPos.y / h).coerceIn(0.08f, 0.92f)
                                val strictHit = hitTestStrictTarget(normX, normY, initialCfg)
                                val dragCandidate = if (strictHit.first != DragTargetType.NONE) {
                                    strictHit
                                } else {
                                    DragTargetType.LETTERING to null
                                }

                                do {
                                    val event = awaitPointerEvent()
                                    val pressed = event.changes.filter { it.pressed }
                                    if (pressed.size >= 2) {
                                        isMultiTouch = true
                                        if (selectedTarget == DragTargetType.NONE) {
                                            selectedTarget = dragCandidate.first
                                            selectedCustomItemId = dragCandidate.second
                                        }
                                        val zoom = event.calculateZoom()
                                        val updater = currentOnUpdate
                                        if (updater != null && abs(zoom - 1f) > 0.002f) {
                                            val cfg = currentConfig
                                            when (selectedTarget) {
                                                DragTargetType.CUSTOM_ITEM -> {
                                                    val targetId = selectedCustomItemId
                                                    val updated = cfg.customItems.map { item ->
                                                        if (item.id == targetId) {
                                                            item.copy(scale = (item.scale * zoom).coerceIn(0.4f, 3.0f))
                                                        } else item
                                                    }
                                                    updater(cfg.copy(customItems = updated))
                                                }
                                                DragTargetType.MASCOT -> {
                                                    updater(cfg.copy(mascotScale = (cfg.mascotScale * zoom).coerceIn(0.4f, 2.5f)))
                                                }
                                                DragTargetType.LETTERING, DragTargetType.NONE -> {
                                                    updater(cfg.copy(letterScale = (cfg.letterScale * zoom).coerceIn(0.4f, 2.5f)))
                                                }
                                            }
                                            event.changes.forEach { it.consume() }
                                        }
                                    } else if (pressed.size == 1 && !isMultiTouch) {
                                        val change = pressed.first()
                                        if (!hasMoved && (change.position - downPos).getDistance() > viewConfiguration.touchSlop) {
                                            hasMoved = true
                                            activeDragTarget = dragCandidate.first
                                            activeCustomItemId = dragCandidate.second
                                            selectedTarget = dragCandidate.first
                                            selectedCustomItemId = dragCandidate.second
                                        }
                                        if (hasMoved && change.positionChanged()) {
                                            val delta = change.positionChange()
                                            change.consume()
                                            val cfg = currentConfig
                                            val updater = currentOnUpdate
                                            if (updater != null) {
                                                val dx = delta.x / w
                                                val dy = delta.y / h
                                                when (activeDragTarget) {
                                                    DragTargetType.CUSTOM_ITEM -> {
                                                        val targetId = activeCustomItemId
                                                        val updated = cfg.customItems.map { item ->
                                                            if (item.id == targetId) {
                                                                item.copy(
                                                                    normX = (item.normX + dx).coerceIn(0.06f, 0.94f),
                                                                    normY = (item.normY + dy).coerceIn(0.08f, 0.92f)
                                                                )
                                                            } else item
                                                        }
                                                        updater(cfg.copy(customItems = updated))
                                                    }
                                                    DragTargetType.MASCOT -> {
                                                        val (defX, defY) = defaultMascotNormalizedCoords(cfg)
                                                        val curX = cfg.mascotNormX ?: defX
                                                        val curY = cfg.mascotNormY ?: defY
                                                        updater(
                                                            cfg.copy(
                                                                mascotNormX = (curX + dx).coerceIn(0.08f, 0.92f),
                                                                mascotNormY = (curY + dy).coerceIn(0.10f, 0.90f)
                                                            )
                                                        )
                                                    }
                                                    DragTargetType.LETTERING, DragTargetType.NONE -> {
                                                        updater(
                                                            cfg.copy(
                                                                letterNormX = (cfg.letterNormX + dx).coerceIn(0.10f, 0.90f),
                                                                letterNormY = (cfg.letterNormY + dy).coerceIn(0.15f, 0.85f)
                                                            )
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                } while (event.changes.any { it.pressed })

                                if (hasMoved || isMultiTouch) {
                                    currentOnCommitSnapshot?.invoke(initialCfg)
                                }
                                activeDragTarget = DragTargetType.NONE
                                activeCustomItemId = null
                                if (!hasMoved && !isMultiTouch) {
                                    selectedTarget = strictHit.first
                                    selectedCustomItemId = strictHit.second
                                }
                            }
                        } else {
                            // Touch-Based Drawing Mode
                            var dripDist = 0f
                            detectDragGestures(
                                onDragStart = { offset ->
                                    currentOnCanvasTouchStart?.invoke()
                                    activeStrokePoints.clear()
                                    activeStrokeDrips.clear()
                                    dripDist = 0f
                                    activeStrokePoints.add(DrawPoint(offset.x, offset.y))
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    val pt = DrawPoint(change.position.x, change.position.y)
                                    val prev = activeStrokePoints.lastOrNull()
                                    activeStrokePoints.add(pt)
                                    if (prev != null && (selectedBrush == BrushType.DRIP || selectedBrush == BrushType.MOP)) {
                                        dripDist += hypot(pt.x - prev.x, pt.y - prev.y)
                                        if (dripDist > brushSize * 2.5f) {
                                            dripDist = 0f
                                            activeStrokeDrips.add(
                                                GraffitiBrushEngine.createDripFromPoint(
                                                    x = pt.x,
                                                    y = pt.y,
                                                    strokeWidth = brushSize,
                                                    color = activeBrushColor.toArgb()
                                                )
                                            )
                                        }
                                    }
                                },
                                onDragEnd = {
                                    if (activeStrokePoints.isNotEmpty()) {
                                        val newStroke = FreehandStroke(
                                            brushType = selectedBrush,
                                            color = activeBrushColor.toArgb(),
                                            strokeWidth = brushSize,
                                            points = activeStrokePoints.toList(),
                                            drips = activeStrokeDrips.toList()
                                        )
                                        commitStroke(newStroke)
                                    }
                                    activeStrokePoints.clear()
                                    activeStrokeDrips.clear()
                                },
                                onDragCancel = {
                                    activeStrokePoints.clear()
                                    activeStrokeDrips.clear()
                                }
                            )
                        }
                    }
                    .pointerInput(interactionMode, selectedBrush, brushSize, selectedColorIdx) {
                        if (interactionMode == CanvasInteractionMode.PAINT_DRAW) {
                            detectTapGestures { offset ->
                                currentOnCanvasTouchStart?.invoke()
                                val tapStroke = FreehandStroke(
                                    brushType = selectedBrush,
                                    color = activeBrushColor.toArgb(),
                                    strokeWidth = brushSize,
                                    points = listOf(DrawPoint(offset.x, offset.y))
                                )
                                commitStroke(tapStroke)
                            }
                        }
                    }
                    .testTag("graffiti_canvas")
            ) {
                val canvasWidth = size.width.toInt()
                val canvasHeight = size.height.toInt()
                if (canvasWidth > 0 && canvasHeight > 0) {
                    val renderConfig = if (onUpdateConfig != null) {
                        config
                    } else {
                        config.copy(freehandStrokes = localUndoStack.toList())
                    }
                    GraffitiRenderer.drawGraffiti(
                        canvas = drawContext.canvas.nativeCanvas,
                        width = canvasWidth,
                        height = canvasHeight,
                        config = renderConfig,
                        isPreview = true,
                        context = context
                    )

                    // Render live stroke currently being drawn by finger
                    if (activeStrokePoints.isNotEmpty()) {
                        val inProgressStroke = FreehandStroke(
                            brushType = selectedBrush,
                            color = activeBrushColor.toArgb(),
                            strokeWidth = brushSize,
                            points = activeStrokePoints.toList(),
                            drips = activeStrokeDrips.toList()
                        )
                        GraffitiBrushEngine.drawStroke(drawContext.canvas.nativeCanvas, inProgressStroke)
                    }

                    // Persistent selection / active-drag dashed guide ring
                    val ringTarget = if (activeDragTarget != DragTargetType.NONE) activeDragTarget else selectedTarget
                    val ringItemId = if (activeDragTarget != DragTargetType.NONE) activeCustomItemId else selectedCustomItemId
                    if (ringTarget != DragTargetType.NONE) {
                        val dashStroke = Stroke(
                            width = 3f,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
                        )
                        val (targetOffset, ringScale) = when (ringTarget) {
                            DragTargetType.LETTERING -> Offset(size.width * config.letterNormX, size.height * config.letterNormY) to config.letterScale
                            DragTargetType.MASCOT -> {
                                val (defX, defY) = defaultMascotNormalizedCoords(config)
                                Offset(
                                    size.width * (config.mascotNormX ?: defX),
                                    size.height * (config.mascotNormY ?: defY)
                                ) to config.mascotScale
                            }
                            DragTargetType.CUSTOM_ITEM -> {
                                val itm = config.customItems.firstOrNull { it.id == ringItemId }
                                Offset(size.width * (itm?.normX ?: 0.5f), size.height * (itm?.normY ?: 0.5f)) to (itm?.scale ?: 1f)
                            }
                            DragTargetType.NONE -> Offset.Zero to 1f
                        }
                        drawCircle(
                            color = (if (activeDragTarget != DragTargetType.NONE) Color(0xFF00DCFF) else Color(0xFFFF50B4)).copy(alpha = 0.8f),
                            radius = (56f * ringScale).coerceIn(32f, 120f),
                            center = targetOffset,
                            style = dashStroke
                        )
                    }
                }
            }

            // Top-Left: Fullscreen Toggle & Mode Hint
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 10.dp, end = 10.dp, top = 10.dp + topOverlayPadding, bottom = 10.dp)
            ) {
                if (onToggleFullscreen != null) {
                    Surface(
                        color = Color(0xCC141724),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.border(1.dp, Color(0xFF00DCFF).copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clickable { onToggleFullscreen() }
                                .padding(horizontal = 8.dp, vertical = 5.dp)
                                .testTag("toggle_fullscreen_button")
                        ) {
                            Icon(
                                imageVector = if (isFullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                                contentDescription = "Toggle full view",
                                tint = Color(0xFF00DCFF),
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (isFullscreen) "COMPACT" else "EXPAND",
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                    }
                }

                // Subtle hint pill
                Surface(
                    color = Color(0xAA141724),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = if (interactionMode == CanvasInteractionMode.MOVE_DRAG)
                            "✋ Drag letters or character to move"
                        else
                            "🎨 Touch & drag to paint tags",
                        fontSize = 9.sp,
                        color = Color(0xFFD0D5E6),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            // Top-Right: Reshuffle Splats
            if (config.splats) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(start = 10.dp, end = 10.dp, top = 10.dp + topOverlayPadding, bottom = 10.dp)
                ) {
                    FilledIconButton(
                        onClick = onReshuffleSplats,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = Color(0xCC141724),
                            contentColor = Color(0xFF00DCFF)
                        ),
                        modifier = Modifier
                            .size(34.dp)
                            .border(1.dp, Color(0xFF00DCFF).copy(alpha = 0.5f), CircleShape)
                            .testTag("quick_splat_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.FormatPaint,
                            contentDescription = "Reshuffle Paint Splats",
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            // Floating Selection Pill Controls (Scale -, Scale +, Front, Delete, Dismiss)
            if (interactionMode == CanvasInteractionMode.MOVE_DRAG &&
                selectedTarget != DragTargetType.NONE &&
                onUpdateConfig != null
            ) {
                val selectedItem = if (selectedTarget == DragTargetType.CUSTOM_ITEM) {
                    config.customItems.firstOrNull { it.id == selectedCustomItemId }
                } else null
                val selectedLabel = when (selectedTarget) {
                    DragTargetType.LETTERING -> "Letters ${(config.letterScale * 100).toInt()}%"
                    DragTargetType.MASCOT -> "${config.mascot.displayName} ${(config.mascotScale * 100).toInt()}%"
                    DragTargetType.CUSTOM_ITEM -> {
                        val name = selectedItem?.stencil?.displayName
                            ?: selectedItem?.mascot?.displayName
                            ?: selectedItem?.tagText?.ifBlank { "Sticker" }
                            ?: "Sticker"
                        val pct = ((selectedItem?.scale ?: 1f) * 100).toInt()
                        "$name $pct%"
                    }
                    DragTargetType.NONE -> ""
                }
                fun adjustScale(delta: Float) {
                    when (selectedTarget) {
                        DragTargetType.LETTERING -> onUpdateConfig(
                            config.copy(letterScale = (config.letterScale + delta).coerceIn(0.4f, 2.5f))
                        )
                        DragTargetType.MASCOT -> onUpdateConfig(
                            config.copy(mascotScale = (config.mascotScale + delta).coerceIn(0.4f, 2.5f))
                        )
                        DragTargetType.CUSTOM_ITEM -> {
                            val targetId = selectedCustomItemId ?: return
                            val updated = config.customItems.map { item ->
                                if (item.id == targetId) {
                                    item.copy(scale = (item.scale + delta).coerceIn(0.4f, 3.0f))
                                } else item
                            }
                            onUpdateConfig(config.copy(customItems = updated))
                        }
                        DragTargetType.NONE -> Unit
                    }
                }

                Surface(
                    color = Color(0xEE141724),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 50.dp + bottomOverlayPadding, start = 10.dp, end = 10.dp)
                        .border(1.dp, Color(0xFFFF50B4).copy(alpha = 0.75f), RoundedCornerShape(18.dp))
                        .testTag("canvas_selection_pill")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = selectedLabel,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Black,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Text(
                            text = "−",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Black,
                            color = Color(0xFF00DCFF),
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0xFF1E2235))
                                .clickable { adjustScale(-0.15f) }
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                                .testTag("canvas_selected_scale_down")
                        )
                        Text(
                            text = "+",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Black,
                            color = Color(0xFF00DCFF),
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0xFF1E2235))
                                .clickable { adjustScale(0.15f) }
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                                .testTag("canvas_selected_scale_up")
                        )
                        if (selectedTarget == DragTargetType.CUSTOM_ITEM && selectedItem != null) {
                            Text(
                                text = "Front",
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFFFDC00),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color(0xFF1E2235))
                                    .clickable {
                                        val rest = config.customItems.filterNot { it.id == selectedItem.id }
                                        onUpdateConfig(config.copy(customItems = rest + selectedItem))
                                    }
                                    .padding(horizontal = 6.dp, vertical = 3.dp)
                                    .testTag("canvas_selected_bring_front")
                            )
                        }
                        if (selectedTarget == DragTargetType.CUSTOM_ITEM || selectedTarget == DragTargetType.MASCOT) {
                            Text(
                                text = "Delete",
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFFF50B4),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color(0xFF2B1826))
                                    .clickable {
                                        if (selectedTarget == DragTargetType.CUSTOM_ITEM) {
                                            val targetId = selectedCustomItemId
                                            onUpdateConfig(
                                                config.copy(customItems = config.customItems.filterNot { it.id == targetId })
                                            )
                                        } else {
                                            onUpdateConfig(
                                                config.copy(
                                                    mascot = MascotCharacter.NONE,
                                                    mascotNormX = null,
                                                    mascotNormY = null,
                                                    mascotScale = 1f
                                                )
                                            )
                                        }
                                        selectedTarget = DragTargetType.NONE
                                        selectedCustomItemId = null
                                    }
                                    .padding(horizontal = 6.dp, vertical = 3.dp)
                                    .testTag("canvas_selected_delete")
                            )
                        }
                        Text(
                            text = "×",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Black,
                            color = Color(0xFF9EA6BD),
                            modifier = Modifier
                                .clickable {
                                    selectedTarget = DragTargetType.NONE
                                    selectedCustomItemId = null
                                }
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                                .testTag("canvas_selected_dismiss")
                        )
                    }
                }
            }

            // Bottom Dock: Clean, Non-Cluttered Action Bar
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 8.dp + bottomOverlayPadding)
            ) {
                // Left: Mode Toggle (Move/Drag vs Paint Tag) + Add Sticker
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        color = if (interactionMode == CanvasInteractionMode.MOVE_DRAG) Color(0xFF00DCFF) else Color(0xDD141724),
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier
                            .clickable {
                                interactionMode = if (interactionMode == CanvasInteractionMode.MOVE_DRAG) {
                                    CanvasInteractionMode.PAINT_DRAW
                                } else {
                                    CanvasInteractionMode.MOVE_DRAG
                                }
                            }
                            .testTag("canvas_mode_toggle_button")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                imageVector = if (interactionMode == CanvasInteractionMode.MOVE_DRAG) Icons.Default.OpenWith else Icons.Default.Brush,
                                contentDescription = "Switch Canvas Mode",
                                tint = if (interactionMode == CanvasInteractionMode.MOVE_DRAG) Color.Black else Color(0xFFFF50B4),
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (interactionMode == CanvasInteractionMode.MOVE_DRAG) "DRAG ITEMS" else "PAINT TAG",
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Black,
                                color = if (interactionMode == CanvasInteractionMode.MOVE_DRAG) Color.Black else Color.White
                            )
                        }
                    }

                    // Quick "+ Sticker" button (adds a draggable street crown/bolt/boombox/star onto canvas)
                    if (onUpdateConfig != null) {
                        Surface(
                            color = Color(0xDD141724),
                            shape = RoundedCornerShape(20.dp),
                            modifier = Modifier
                                .border(1.dp, Color(0xFFFFDC00).copy(alpha = 0.6f), RoundedCornerShape(20.dp))
                                .clickable {
                                    val stencils = StreetStencil.values()
                                    val nextStencil = stencils[config.customItems.size % stencils.size]
                                    val newItem = DraggableCanvasItem(
                                        id = "item_${System.currentTimeMillis()}",
                                        type = CanvasItemType.STENCIL,
                                        normX = (0.25f + (config.customItems.size * 0.14f) % 0.5f),
                                        normY = 0.25f,
                                        scale = 1f,
                                        colorArgb = activeBrushColor.toArgb(),
                                        stencil = nextStencil
                                    )
                                    interactionMode = CanvasInteractionMode.MOVE_DRAG
                                    onUpdateConfig(config.copy(customItems = config.customItems + newItem))
                                }
                                .testTag("canvas_add_draggable_item_button")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = "Add Draggable Sticker",
                                    tint = Color(0xFFFFDC00),
                                    modifier = Modifier.size(13.dp)
                                )
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    text = "STICKER",
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFFFFDC00)
                                )
                            }
                        }
                    }

                    // Reset Layout button (only shown when user has moved/scaled items or painted strokes)
                    val isCustomized = config.letterNormX != 0.5f ||
                        config.letterNormY != 0.5f ||
                        config.mascotNormX != null ||
                        config.letterScale != 1f ||
                        config.mascotScale != 1f ||
                        config.customItems.isNotEmpty() ||
                        canUndoStroke ||
                        canRedoStroke

                    if (isCustomized && onUpdateConfig != null) {
                        Surface(
                            color = Color(0xDD141724),
                            shape = CircleShape,
                            modifier = Modifier
                                .size(28.dp)
                                .clickable {
                                    localUndoStack.clear()
                                    localRedoStack.clear()
                                    selectedTarget = DragTargetType.NONE
                                    selectedCustomItemId = null
                                    onUpdateConfig(
                                        config.copy(
                                            letterNormX = 0.5f,
                                            letterNormY = 0.5f,
                                            mascotNormX = null,
                                            mascotNormY = null,
                                            letterScale = 1f,
                                            mascotScale = 1f,
                                            customItems = emptyList(),
                                            freehandStrokes = emptyList(),
                                            redoFreehandStrokes = emptyList()
                                        )
                                    )
                                }
                                .testTag("canvas_reset_layout_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "Reset positions and strokes",
                                    tint = Color(0xFFC7CBD8),
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }

                // Right: Character Switcher & Randomize
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (onCycleMascot != null) {
                        Surface(
                            color = Color(0xDD141724),
                            shape = RoundedCornerShape(20.dp),
                            modifier = Modifier
                                .border(
                                    1.dp,
                                    if (config.mascot != MascotCharacter.NONE) Color(0xFFFF50B4).copy(alpha = 0.7f) else Color(0xFF454B64),
                                    RoundedCornerShape(20.dp)
                                )
                                .clickable { onCycleMascot() }
                                .testTag("canvas_character_addon_button")
                        ) {
                            val mascotEmoji = when (config.mascot) {
                                MascotCharacter.NONE -> "➕"
                                MascotCharacter.SPRAY_CAN -> "🧴"
                                MascotCharacter.ALLEY_RAT -> "🐀"
                                MascotCharacter.MECH_BOT -> "🤖"
                                MascotCharacter.ASTRO_CADET -> "👨‍🚀"
                                MascotCharacter.STREET_BULLDOG -> "🐶"
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                            ) {
                                Text(text = mascotEmoji, fontSize = 11.sp)
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = if (config.mascot == MascotCharacter.NONE) "CREW" else config.mascot.displayName.uppercase(),
                                    fontSize = 8.5.sp,
                                    fontWeight = FontWeight.Black,
                                    color = if (config.mascot != MascotCharacter.NONE) Color(0xFFFF50B4) else Color(0xFFC7CBD8)
                                )
                            }
                        }
                    }

                    FilledIconButton(
                        onClick = onRandomize,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = Color(0xFFFF50B4),
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .size(38.dp)
                            .testTag("quick_randomize_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Shuffle,
                            contentDescription = "Randomize Graffiti",
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }
        }

        // Compact, Uncluttered Paint Bar (Slides open ONLY when user switches to PAINT TAG mode)
        AnimatedVisibility(visible = interactionMode == CanvasInteractionMode.PAINT_DRAW) {
            Surface(
                color = Color(0xFF181B28),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        top = 6.dp,
                        bottom = if (fillMaxSpace) bottomOverlayPadding else 0.dp
                    )
                    .border(1.dp, Color(0xFF2D334A), RoundedCornerShape(12.dp))
                    .testTag("graffiti_canvas_paint_toolbar")
            ) {
                Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                    // Row 1: Brush Type pills + Size Slider + Undo/Clear
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            listOf(BrushType.SPRAY, BrushType.DRIP, BrushType.CHISEL).forEach { brush ->
                                val selected = selectedBrush == brush
                                Surface(
                                    color = if (selected) Color(0xFFFF50B4).copy(alpha = 0.22f) else Color(0xFF12141E),
                                    shape = RoundedCornerShape(6.dp),
                                    modifier = Modifier
                                        .border(
                                            1.dp,
                                            if (selected) Color(0xFFFF50B4) else Color(0xFF2B3045),
                                            RoundedCornerShape(6.dp)
                                        )
                                        .clickable { selectedBrush = brush }
                                ) {
                                    Text(
                                        text = brush.displayName.substringBefore(" ").uppercase(),
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (selected) Color(0xFFFF50B4) else Color(0xFF9EA6BD),
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }

                        // Compact Brush Size Slider
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 8.dp)
                        ) {
                            Text(
                                text = "${brushSize.toInt()}px",
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF00DCFF)
                            )
                            Slider(
                                value = brushSize,
                                onValueChange = { brushSize = it },
                                valueRange = 8f..60f,
                                colors = SliderDefaults.colors(
                                    thumbColor = Color(0xFF00DCFF),
                                    activeTrackColor = Color(0xFF00DCFF)
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(24.dp)
                                    .testTag("graffiti_canvas_brush_size_slider")
                            )
                        }

                        // Undo, Redo & Clear brush strokes
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            IconButton(
                                onClick = performUndoStroke,
                                enabled = canUndoStroke,
                                modifier = Modifier
                                    .size(28.dp)
                                    .testTag("canvas_undo_stroke_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Undo,
                                    contentDescription = "Undo brush stroke",
                                    tint = if (canUndoStroke) Color.White else Color(0xFF4E546A),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            IconButton(
                                onClick = performRedoStroke,
                                enabled = canRedoStroke,
                                modifier = Modifier
                                    .size(28.dp)
                                    .testTag("canvas_redo_stroke_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Redo,
                                    contentDescription = "Redo brush stroke",
                                    tint = if (canRedoStroke) Color(0xFF00DCFF) else Color(0xFF4E546A),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            IconButton(
                                onClick = clearAllStrokes,
                                enabled = canUndoStroke || canRedoStroke,
                                modifier = Modifier
                                    .size(28.dp)
                                    .testTag("canvas_clear_strokes_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Clear,
                                    contentDescription = "Clear brush strokes",
                                    tint = if (canUndoStroke) Color(0xFFFF50B4) else Color(0xFF4E546A),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    // Row 2: Color Swatches for Brush
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(horizontal = 2.dp)
                    ) {
                        itemsIndexed(GraffitiPalettes.FILLS) { index, colorOpt ->
                            val isSelected = selectedColorIdx == index
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .background(colorOpt.color)
                                    .border(
                                        width = if (isSelected) 2.5.dp else 1.dp,
                                        color = if (isSelected) Color.White else Color.Black.copy(alpha = 0.4f),
                                        shape = CircleShape
                                    )
                                    .clickable { selectedColorIdx = index }
                                    .testTag("canvas_brush_color_$index")
                            )
                        }
                    }
                }
            }
        }
    }
}
