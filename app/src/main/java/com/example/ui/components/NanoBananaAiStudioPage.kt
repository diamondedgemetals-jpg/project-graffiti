package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint as AndroidPaint
import android.graphics.Rect as AndroidRect
import android.graphics.RectF as AndroidRectF
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush as ComposeBrush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ai.AiReportSurface
import com.example.ai.NanoBananaAspectRatio
import com.example.ai.NanoBananaService
import com.example.engine.GraffitiBrushEngine
import com.example.model.BrushType
import com.example.model.DrawPoint
import com.example.model.DripDrop
import com.example.model.FreehandStroke
import com.example.model.GraffitiPalettes
import com.example.model.MascotCharacter
import com.example.model.NanoBananaPresets
import com.example.model.NanoBananaStyle
import com.example.model.UserWalletState
import com.example.model.canSynthesizeNanoBanana
import com.example.ui.NanoBananaUiState
import kotlinx.coroutines.delay
import kotlin.math.hypot

enum class NanoBananaMode {
    CREATE_IMAGE,
    EDIT_IMAGE,
    CHARACTER_STICKER
}

private data class NanoBananaLocalSnapshot(
    val prompt: String,
    val styleId: String,
    val mode: NanoBananaMode,
    val sketchStrokes: List<FreehandStroke>,
    val clearedLocally: Boolean
)

private const val NANO_BANANA_LOCAL_HISTORY_CAP = 10

internal fun rasterizeSketchToBitmap(
    underlay: Bitmap?,
    strokes: List<FreehandStroke>,
    canvasWidthPx: Int,
    canvasHeightPx: Int,
    aspectRatio: NanoBananaAspectRatio = NanoBananaAspectRatio.LANDSCAPE_4_3
): Bitmap {
    val safeCanvasW = canvasWidthPx.coerceAtLeast(1).toFloat()
    val safeCanvasH = canvasHeightPx.coerceAtLeast(1).toFloat()
    val (defaultW, defaultH) = when (aspectRatio) {
        NanoBananaAspectRatio.LANDSCAPE_4_3 -> 1024 to 768
        NanoBananaAspectRatio.SQUARE_1_1 -> 1024 to 1024
        NanoBananaAspectRatio.WIDE_16_9 -> 1280 to 720
        NanoBananaAspectRatio.PORTRAIT_9_16 -> 720 to 1280
    }
    val outW = underlay?.width?.coerceIn(320, 1440) ?: defaultW
    val outH = underlay?.height?.coerceIn(320, 1440) ?: defaultH
    val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(out)
    if (underlay != null && !underlay.isRecycled) {
        val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG or AndroidPaint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(
            underlay,
            AndroidRect(0, 0, underlay.width, underlay.height),
            AndroidRect(0, 0, outW, outH),
            paint
        )
    } else {
        canvas.drawColor(AndroidColor.rgb(20, 23, 36))
    }
    if (strokes.isNotEmpty()) {
        // Match ContentScale.Fit coordinate transform so on-screen strokes map 1:1 without skew/offset
        val fitScale = minOf(safeCanvasW / outW.toFloat(), safeCanvasH / outH.toFloat()).coerceAtLeast(0.0001f)
        val renderedW = outW * fitScale
        val renderedH = outH * fitScale
        val offsetX = (safeCanvasW - renderedW) / 2f
        val offsetY = (safeCanvasH - renderedH) / 2f
        canvas.save()
        canvas.scale(1f / fitScale, 1f / fitScale)
        canvas.translate(-offsetX, -offsetY)
        for (stroke in strokes) {
            GraffitiBrushEngine.drawStroke(canvas, stroke)
        }
        canvas.restore()
    }
    return out
}

private fun compositeOutputWithStrokes(
    baseBitmap: Bitmap,
    strokes: List<FreehandStroke>,
    canvasWidthPx: Int,
    canvasHeightPx: Int
): Bitmap {
    if (strokes.isEmpty() || baseBitmap.isRecycled) return baseBitmap
    val safeCanvasW = canvasWidthPx.coerceAtLeast(1).toFloat()
    val safeCanvasH = canvasHeightPx.coerceAtLeast(1).toFloat()
    val out = baseBitmap.copy(Bitmap.Config.ARGB_8888, true)
    val canvas = AndroidCanvas(out)
    val scale = minOf(safeCanvasW / out.width.toFloat(), safeCanvasH / out.height.toFloat()).coerceAtLeast(0.0001f)
    val renderedW = out.width * scale
    val renderedH = out.height * scale
    val offsetX = (safeCanvasW - renderedW) / 2f
    val offsetY = (safeCanvasH - renderedH) / 2f
    canvas.save()
    canvas.scale(1f / scale, 1f / scale)
    canvas.translate(-offsetX, -offsetY)
    for (stroke in strokes) {
        GraffitiBrushEngine.drawStroke(canvas, stroke)
    }
    canvas.restore()
    return out
}

@Composable
fun NanoBananaAiStudioPage(
    uiState: NanoBananaUiState,
    isProSubscribed: Boolean,
    hasPaidAccess: Boolean = isProSubscribed,
    wallet: UserWalletState = UserWalletState(),
    currentCanvasBitmap: Bitmap?,
    onGenerateRequested: (String) -> Unit,
    onEditRequested: (Bitmap, String) -> Unit,
    onApplyWallBackground: (Bitmap) -> Unit,
    onSaveToGallery: (Bitmap) -> Unit,
    onShareArtwork: (Bitmap, String) -> Unit,
    onRequirePro: () -> Unit,
    onGenerateCharacterRequested: (String, Boolean) -> Unit = { prompt, _ -> onGenerateRequested(prompt) },
    onApplyCharacterSticker: (Bitmap, String) -> Unit = { _, _ -> },
    onReportAi: (AiReportSurface, String, String) -> Unit = { _, _, _ -> },
    selectedMascot: MascotCharacter = MascotCharacter.NONE,
    onSaveToBlackbook: (Bitmap, String) -> Unit = { _, _ -> },
    onGenerateStyledRequested: ((String, NanoBananaStyle) -> Unit)? = null,
    onGenerateWithOptions: ((String, NanoBananaStyle?, String?, NanoBananaAspectRatio, Bitmap?) -> Unit)? = null,
    sketchStrokes: List<FreehandStroke>? = null,
    canUndo: Boolean? = null,
    canRedo: Boolean? = null,
    onAddSketchStroke: ((FreehandStroke) -> Unit)? = null,
    onUndo: (() -> Unit)? = null,
    onRedo: (() -> Unit)? = null,
    onDeleteWork: (() -> Unit)? = null,
    promptText: String? = null,
    onPromptChange: ((String) -> Unit)? = null,
    selectedStyleId: String? = null,
    onSelectStyle: ((NanoBananaStyle) -> Unit)? = null,
    activeModeOverride: NanoBananaMode? = null,
    onModeChange: ((NanoBananaMode) -> Unit)? = null,
    aspectRatio: NanoBananaAspectRatio = NanoBananaAspectRatio.LANDSCAPE_4_3,
    onAspectRatioChange: ((NanoBananaAspectRatio) -> Unit)? = null,
    tagText: String? = null,
    onTagTextChange: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current

    // Local fallback states for standalone Compose tests when ViewModel callbacks are omitted
    var localStyle by remember { mutableStateOf<NanoBananaStyle>(NanoBananaPresets.STYLES[0]) }
    var localPrompt by remember { mutableStateOf(localStyle.prompt) }
    var localMode by remember { mutableStateOf(NanoBananaMode.CREATE_IMAGE) }
    var localAspectRatio by remember { mutableStateOf(aspectRatio) }
    var localTagText by remember { mutableStateOf("") }
    var canvasWidthPx by remember { mutableIntStateOf(1024) }
    var canvasHeightPx by remember { mutableIntStateOf(768) }
    val localSketchStrokes = remember { mutableStateListOf<FreehandStroke>() }
    var localClearedOverride by remember { mutableStateOf(false) }

    val localUndoStack = remember { mutableStateListOf<NanoBananaLocalSnapshot>() }
    val localRedoStack = remember { mutableStateListOf<NanoBananaLocalSnapshot>() }
    var pendingPromptSnapshot by remember { mutableStateOf<NanoBananaLocalSnapshot?>(null) }

    LaunchedEffect(uiState) {
        if (uiState !is NanoBananaUiState.Idle) {
            localClearedOverride = false
        }
    }

    val selectedStyle = selectedStyleId?.let { id ->
        NanoBananaPresets.STYLES.firstOrNull { it.id == id }
    } ?: localStyle
    val userPrompt = promptText ?: localPrompt
    val activeMode = activeModeOverride ?: localMode
    val activeAspectRatio = if (onAspectRatioChange != null) aspectRatio else localAspectRatio
    val activeTagText = tagText ?: localTagText
    val activeSketchStrokes = sketchStrokes ?: localSketchStrokes
    val effectiveUiState = if (localClearedOverride && onDeleteWork == null) NanoBananaUiState.Idle else uiState

    val currentPromptState by rememberUpdatedState(userPrompt)
    val currentStyleState by rememberUpdatedState(selectedStyle)
    val currentModeState by rememberUpdatedState(activeMode)
    val currentStrokesState by rememberUpdatedState(activeSketchStrokes)
    val currentClearedState by rememberUpdatedState(localClearedOverride)

    var onSprayCan by remember { mutableStateOf(false) }
    var selectedCategory by remember { mutableStateOf("All") }

    // Interactive sketch brush state
    var sketchBrush by remember { mutableStateOf(BrushType.SPRAY) }
    var sketchBrushSize by remember { mutableFloatStateOf(24f) }
    var sketchColorIdx by remember { mutableIntStateOf(1) } // Electric Cyan default
    val sketchColor = GraffitiPalettes.FILLS.getOrElse(sketchColorIdx) { GraffitiPalettes.FILLS[0] }.color
    val activeSketchPoints = remember { mutableStateListOf<DrawPoint>() }
    val activeSketchDrips = remember { mutableStateListOf<DripDrop>() }

    fun captureLocalSnapshot(): NanoBananaLocalSnapshot = NanoBananaLocalSnapshot(
        prompt = currentPromptState,
        styleId = currentStyleState.id,
        mode = currentModeState,
        sketchStrokes = currentStrokesState.toList(),
        clearedLocally = currentClearedState
    )

    fun pushLocalSnapshot(snapshot: NanoBananaLocalSnapshot) {
        if (onUndo == null) {
            if (localUndoStack.size >= NANO_BANANA_LOCAL_HISTORY_CAP) {
                localUndoStack.removeAt(0)
            }
            localUndoStack.add(snapshot)
            localRedoStack.clear()
        }
    }

    fun applyPromptValue(next: String) {
        if (onPromptChange != null) {
            onPromptChange(next)
        } else {
            localPrompt = next
        }
    }

    fun applyStyleValue(style: NanoBananaStyle) {
        if (onSelectStyle != null) {
            onSelectStyle(style)
        } else {
            localStyle = style
            localPrompt = style.prompt
        }
    }

    fun applyModeValue(mode: NanoBananaMode) {
        if (onModeChange != null) {
            onModeChange(mode)
        } else {
            localMode = mode
        }
    }

    LaunchedEffect(userPrompt) {
        val pending = pendingPromptSnapshot ?: return@LaunchedEffect
        delay(300L)
        if (pendingPromptSnapshot === pending && pending.prompt != currentPromptState) {
            pushLocalSnapshot(pending)
            pendingPromptSnapshot = null
        } else if (pending.prompt == currentPromptState) {
            pendingPromptSnapshot = null
        }
    }

    fun flushPendingPromptSnapshot() {
        pendingPromptSnapshot?.let { pending ->
            if (pending.prompt != currentPromptState) {
                pushLocalSnapshot(pending)
            }
            pendingPromptSnapshot = null
        }
    }

    val effectiveCanUndo = (canUndo ?: localUndoStack.isNotEmpty()) ||
        (pendingPromptSnapshot != null && pendingPromptSnapshot?.prompt != userPrompt)
    val effectiveCanRedo = canRedo ?: localRedoStack.isNotEmpty()

    val performUndo: () -> Unit = {
        flushPendingPromptSnapshot()
        if (onUndo != null) {
            onUndo()
        } else if (localUndoStack.isNotEmpty()) {
            val prev = localUndoStack.removeAt(localUndoStack.lastIndex)
            if (localRedoStack.size >= NANO_BANANA_LOCAL_HISTORY_CAP) {
                localRedoStack.removeAt(0)
            }
            localRedoStack.add(captureLocalSnapshot())
            localPrompt = prev.prompt
            localStyle = NanoBananaPresets.STYLES.firstOrNull { it.id == prev.styleId } ?: localStyle
            localMode = prev.mode
            localSketchStrokes.clear()
            localSketchStrokes.addAll(prev.sketchStrokes)
            localClearedOverride = prev.clearedLocally
        }
    }

    val performRedo: () -> Unit = {
        flushPendingPromptSnapshot()
        if (onRedo != null) {
            onRedo()
        } else if (localRedoStack.isNotEmpty()) {
            val next = localRedoStack.removeAt(localRedoStack.lastIndex)
            if (localUndoStack.size >= NANO_BANANA_LOCAL_HISTORY_CAP) {
                localUndoStack.removeAt(0)
            }
            localUndoStack.add(captureLocalSnapshot())
            localPrompt = next.prompt
            localStyle = NanoBananaPresets.STYLES.firstOrNull { it.id == next.styleId } ?: localStyle
            localMode = next.mode
            localSketchStrokes.clear()
            localSketchStrokes.addAll(next.sketchStrokes)
            localClearedOverride = next.clearedLocally
        }
    }

    val performDelete: () -> Unit = {
        flushPendingPromptSnapshot()
        if (onDeleteWork != null) {
            onDeleteWork()
        } else {
            pushLocalSnapshot(captureLocalSnapshot())
            localSketchStrokes.clear()
            localPrompt = ""
            localClearedOverride = true
        }
    }

    val commitSketchStroke: (FreehandStroke) -> Unit = { stroke ->
        if (onAddSketchStroke != null) {
            onAddSketchStroke(stroke)
        } else {
            pushLocalSnapshot(captureLocalSnapshot())
            localSketchStrokes.add(stroke)
        }
    }

    val categories = listOf(
        "All", "NYC Street", "L.A. Vibe", "B-Boy Hip Hop", "Gangster Wildstyle",
        "Cyberpunk", "Biomech", "3D Portal", "Production", "Retro"
    )
    val filteredStyles = if (selectedCategory == "All") {
        NanoBananaPresets.STYLES
    } else {
        NanoBananaPresets.STYLES.filter { it.category == selectedCategory }
    }

    val vibeChips = listOf(
        "🗽 NYC B-Boy & Boombox" to " classic NYC b-boy breakdancer with boombox and fat laces on subway platform,",
        "🌴 L.A. Lowrider & Palms" to " East Los Angeles lowrider impala with wire wheels and tall California palm trees sunset,",
        "🧬 Biomech & Flora" to " organic biomechanical vines wrapping metallic 3D slab letters, aerosol phoenix rising with glowing emerald and ultraviolet spores,",
        "🌀 3D Cosmic Portal" to " anamorphic trompe-l'oeil 3D portal inside shattered concrete wall, cosmic vortex of ringed spray-can planets,",
        "🔥 Liquid Chrome & Lava" to " hyper-reflective liquid silver 3D letters melting into a river of glowing magma at the base of the wall,",
        "📺 Glitch VHS Shift" to " deliberate RGB channel-split cyan/red offsets and horizontal VHS scanline cuts,",
        "🧪 Alchemist's Lab" to " letters made of bubbling glass beakers, copper pipes, and glowing potions mixed by a mad scientist,",
        "🤖 Mech-Hangar" to " steel blast doors sliding open to reveal a giant rusted mecha robot tagging its own armor,",
        "🌊 Origami Wave" to " folded paper-craft 3D letters crashing through an Hokusai-style tidal wave made of aerosol splatters,"
    )

    val blueprintLetterStyles = listOf(
        "3D Dimension-X letters with pure light and shadow planes",
        "Razor Wildstyle letters with interlocking arrows and serifs",
        "Throw-Up Bubble Burner high-volume rounded letters",
        "Calligraffiti Gothic Fraktur flat-chisel flare strokes",
        "Isometric Blockbuster 45-degree architectural extruded blocks"
    )
    val blueprintTextures = listOf(
        "Liquid Chrome & Weathered Steel reflection horizon fill",
        "Translucent Glass & Ice fill",
        "Molten Magma & Cracked Obsidian glowing fill",
        "Biomechanical Flesh & Cables fill",
        "Holographic Iridescent rainbow gradient fill"
    )
    val blueprintCharacters = listOf(
        "a Hooded Aerosol Monk levitating spray cans",
        "a Cybernetic Samurai Ronin slicing through the letters",
        "a Classic B-Boy & DJ scratching on turntable planets",
        "a Mythological Aerosol Phoenix & Dragon centerpiece",
        "Surreal photorealistic grayscale floating hands holding fat-caps"
    )
    val blueprintBackgrounds = listOf(
        "a Shattered Brick Trompe-l'oeil broken wall illusion",
        "a Neon Rain-Soaked Alleyway with puddle reflections",
        "an Outer Space Nebula & Halftone Sunburst wall",
        "Overgrown Post-Apocalyptic Jungle Ruins",
        "an NYC Subway Tunnel & Train Yard with electrified third rail"
    )
    val blueprintEffects = listOf(
        "Astro-Fat Cap starburst glowing pinpoints",
        "High-Pressure Splatter & controlled raw drips",
        "Halftone Stencil pop-art comic dots",
        "RGB Glitch Shift offset cyan and magenta double-outlines",
        "Ghost Transparency overlapping color layers"
    )

    val isBusy = effectiveUiState is NanoBananaUiState.Loading
    val synthCheck = canSynthesizeNanoBanana(wallet)
    val canSynthesizeNow = synthCheck.allowed

    val dispatchSynthesis: () -> Unit = {
        if (!isBusy) {
            if (!canSynthesizeNow) {
                onRequirePro()
            } else {
                localClearedOverride = false
                val matchesPresetPrompt = userPrompt.isBlank() || userPrompt.trim() == selectedStyle.prompt.trim()
                val effectiveStyle: NanoBananaStyle? = if (matchesPresetPrompt) selectedStyle else null
                val promptToUse = userPrompt.ifBlank { selectedStyle.prompt }
                val effectiveTagWord = activeTagText.trim().ifBlank {
                    effectiveStyle?.defaultText
                }
                val sketchGuideBitmap = if (activeSketchStrokes.isNotEmpty()) {
                    rasterizeSketchToBitmap(
                        underlay = if (activeMode == NanoBananaMode.EDIT_IMAGE) currentCanvasBitmap else null,
                        strokes = activeSketchStrokes,
                        canvasWidthPx = canvasWidthPx,
                        canvasHeightPx = canvasHeightPx,
                        aspectRatio = activeAspectRatio
                    )
                } else {
                    null
                }
                when (activeMode) {
                    NanoBananaMode.CREATE_IMAGE -> {
                        if (onGenerateWithOptions != null) {
                            onGenerateWithOptions(
                                promptToUse,
                                effectiveStyle,
                                effectiveTagWord,
                                activeAspectRatio,
                                sketchGuideBitmap
                            )
                        } else if (effectiveStyle != null && onGenerateStyledRequested != null) {
                            onGenerateStyledRequested(promptToUse, effectiveStyle)
                        } else {
                            onGenerateRequested(promptToUse)
                        }
                    }
                    NanoBananaMode.EDIT_IMAGE -> {
                        val editSourceBitmap = sketchGuideBitmap ?: currentCanvasBitmap
                        if (editSourceBitmap != null) {
                            onEditRequested(
                                editSourceBitmap,
                                userPrompt.ifBlank { "Enhance with high-contrast wildstyle street graffiti details and aerosol highlights" }
                            )
                        } else if (onGenerateWithOptions != null) {
                            onGenerateWithOptions(
                                promptToUse,
                                effectiveStyle,
                                effectiveTagWord,
                                activeAspectRatio,
                                null
                            )
                        } else {
                            onGenerateRequested(promptToUse)
                        }
                    }
                    NanoBananaMode.CHARACTER_STICKER -> {
                        onGenerateCharacterRequested(
                            userPrompt.ifBlank { "Cartoon graffiti spray paint can mascot with sneakers wearing a red bandana" },
                            onSprayCan
                        )
                    }
                }
            }
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
    ) {
        val workspaceHeight = if (constraints.hasBoundedHeight) {
            (maxHeight - 360.dp).coerceAtLeast(320.dp)
        } else {
            360.dp
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 6.dp)
                .testTag("nano_banana_ai_studio_page")
        ) {
            // ---- Compact Hero Header (<= 52.dp) ----
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF141726)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 52.dp)
                    .border(
                        width = 1.dp,
                        brush = ComposeBrush.horizontalGradient(
                            colors = listOf(Color(0xFFFFDC00), Color(0xFFFF50B4), Color(0xFF00DCFF))
                        ),
                        shape = RoundedCornerShape(12.dp)
                    )
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(26.dp)
                                .background(
                                    ComposeBrush.linearGradient(
                                        listOf(Color(0xFFFFDC00), Color(0xFFFF8C28))
                                    ),
                                    shape = RoundedCornerShape(6.dp)
                                )
                        ) {
                            Text(text = "🍌", fontSize = 14.sp)
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = "NANO BANANA 2.1",
                                fontWeight = FontWeight.Black,
                                fontSize = 12.sp,
                                letterSpacing = 0.5.sp,
                                color = Color.White,
                                maxLines = 1
                            )
                            Text(
                                text = NanoBananaService.MODEL_NAME,
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF00DCFF),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            val reportSurface = if (activeMode == NanoBananaMode.CHARACTER_STICKER) {
                                AiReportSurface.CUSTOM_CHARACTER_STICKER
                            } else {
                                AiReportSurface.AI_MURAL
                            }
                            onReportAi(
                                reportSurface,
                                userPrompt.ifBlank { selectedStyle.prompt },
                                NanoBananaService.lastSuccessfulModel ?: NanoBananaService.MODEL_NAME
                            )
                        },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFF6B8A)),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier
                            .height(30.dp)
                            .testTag("btn_report_nano_banana_ai")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Flag,
                            contentDescription = "Report AI",
                            tint = Color(0xFFFF6B8A),
                            modifier = Modifier.size(12.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Report AI",
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Black,
                            maxLines = 1
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // ---- Mode Selector Tabs (Create vs Edit vs Character Sticker) ----
            val selectedTabIndex = when (activeMode) {
                NanoBananaMode.CREATE_IMAGE -> 0
                NanoBananaMode.EDIT_IMAGE -> 1
                NanoBananaMode.CHARACTER_STICKER -> 2
            }
            TabRow(
                selectedTabIndex = selectedTabIndex,
                containerColor = Color(0xFF171B2B),
                contentColor = Color(0xFFFFDC00),
                indicator = { tabPositions ->
                    TabRowDefaults.SecondaryIndicator(
                        modifier = Modifier.tabIndicatorOffset(tabPositions[selectedTabIndex]),
                        color = when (activeMode) {
                            NanoBananaMode.CREATE_IMAGE -> Color(0xFFFFDC00)
                            NanoBananaMode.EDIT_IMAGE -> Color(0xFF00DCFF)
                            NanoBananaMode.CHARACTER_STICKER -> Color(0xFFFF50B4)
                        },
                        height = 2.5.dp
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(36.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .border(1.dp, Color(0xFF2B3145), RoundedCornerShape(8.dp))
            ) {
                Tab(
                    selected = activeMode == NanoBananaMode.CREATE_IMAGE,
                    onClick = {
                        flushPendingPromptSnapshot()
                        pushLocalSnapshot(captureLocalSnapshot())
                        applyModeValue(NanoBananaMode.CREATE_IMAGE)
                    },
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = null,
                                tint = if (activeMode == NanoBananaMode.CREATE_IMAGE) Color(0xFFFFDC00) else Color(0xFF7E8498),
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = "CREATE ART",
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Black,
                                color = if (activeMode == NanoBananaMode.CREATE_IMAGE) Color(0xFFFFDC00) else Color(0xFF7E8498),
                                maxLines = 1
                            )
                        }
                    },
                    modifier = Modifier.testTag("tab_nano_banana_create")
                )

                Tab(
                    selected = activeMode == NanoBananaMode.EDIT_IMAGE,
                    onClick = {
                        flushPendingPromptSnapshot()
                        pushLocalSnapshot(captureLocalSnapshot())
                        applyModeValue(NanoBananaMode.EDIT_IMAGE)
                        if (userPrompt == selectedStyle.prompt) {
                            applyPromptValue("")
                        }
                    },
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Brush,
                                contentDescription = null,
                                tint = if (activeMode == NanoBananaMode.EDIT_IMAGE) Color(0xFF00DCFF) else Color(0xFF7E8498),
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = "EDIT CANVAS",
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Black,
                                color = if (activeMode == NanoBananaMode.EDIT_IMAGE) Color(0xFF00DCFF) else Color(0xFF7E8498),
                                maxLines = 1
                            )
                        }
                    },
                    modifier = Modifier.testTag("tab_nano_banana_edit")
                )

                Tab(
                    selected = activeMode == NanoBananaMode.CHARACTER_STICKER,
                    onClick = {
                        flushPendingPromptSnapshot()
                        pushLocalSnapshot(captureLocalSnapshot())
                        applyModeValue(NanoBananaMode.CHARACTER_STICKER)
                        if (userPrompt == selectedStyle.prompt) {
                            applyPromptValue("")
                        }
                    },
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("🎭", fontSize = 11.sp)
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = "CHARACTER",
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Black,
                                color = if (activeMode == NanoBananaMode.CHARACTER_STICKER) Color(0xFFFF50B4) else Color(0xFF7E8498),
                                maxLines = 1
                            )
                        }
                    },
                    modifier = Modifier.testTag("tab_nano_banana_character")
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            // ---- Action Controls (Undo, Redo, Delete) + Sketch Brush Toolbar ----
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                PageActionControls(
                    canUndo = effectiveCanUndo,
                    canRedo = effectiveCanRedo,
                    onUndo = performUndo,
                    onRedo = performRedo,
                    onDelete = performDelete,
                    undoTestTag = "btn_nano_banana_undo",
                    redoTestTag = "btn_nano_banana_redo",
                    deleteTestTag = "btn_nano_banana_delete"
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf(BrushType.SPRAY, BrushType.CHISEL, BrushType.DRIP).forEach { brush ->
                        val active = sketchBrush == brush
                        Surface(
                            color = if (active) Color(0xFFFF50B4).copy(alpha = 0.22f) else Color(0xFF171B2B),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, if (active) Color(0xFFFF50B4) else Color(0xFF2B3145)),
                            modifier = Modifier
                                .height(26.dp)
                                .clickable {
                                    sketchBrush = brush
                                    sketchBrushSize = brush.defaultSize * 0.75f
                                }
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 6.dp)
                            ) {
                                Text(
                                    text = brush.displayName.substringBefore(" ").uppercase(),
                                    fontSize = 8.sp,
                                    fontWeight = FontWeight.Black,
                                    color = if (active) Color(0xFFFF50B4) else Color(0xFF9EA6BD)
                                )
                            }
                        }
                    }

                    GraffitiPalettes.FILLS.take(4).forEachIndexed { idx, opt ->
                        val selected = sketchColorIdx == idx
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(opt.color)
                                .border(
                                    width = if (selected) 2.dp else 1.dp,
                                    color = if (selected) Color.White else Color(0xFF33394E),
                                    shape = CircleShape
                                )
                                .clickable { sketchColorIdx = idx }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // ---- Expanded Drawing & AI Creation Workspace (Reclaims empty 260dp square) ----
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(workspaceHeight)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF0C0E16))
                    .border(1.5.dp, Color(0xFF2B3145), RoundedCornerShape(12.dp))
                    .testTag("nano_banana_creation_workspace")
            ) {
                // Underlay: Generated AI artwork OR base canvas in Edit mode
                when {
                    effectiveUiState is NanoBananaUiState.Success -> {
                        Image(
                            bitmap = effectiveUiState.bitmap.asImageBitmap(),
                            contentDescription = "Generated Street Art",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    activeMode == NanoBananaMode.EDIT_IMAGE && currentCanvasBitmap != null -> {
                        Image(
                            bitmap = currentCanvasBitmap.asImageBitmap(),
                            contentDescription = "Base Canvas Reference",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .alpha(0.55f)
                        )
                    }
                }

                // Live Interactive Street-Art Sketch Canvas powered by GraffitiBrushEngine
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .onSizeChanged { size ->
                            if (size.width > 0 && size.height > 0) {
                                canvasWidthPx = size.width
                                canvasHeightPx = size.height
                            }
                        }
                        .pointerInput(sketchBrush, sketchBrushSize, sketchColorIdx) {
                            var dripDist = 0f
                            detectDragGestures(
                                onDragStart = { offset ->
                                    activeSketchPoints.clear()
                                    activeSketchDrips.clear()
                                    dripDist = 0f
                                    activeSketchPoints.add(DrawPoint(offset.x, offset.y))
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    val pt = DrawPoint(change.position.x, change.position.y)
                                    val prev = activeSketchPoints.lastOrNull()
                                    activeSketchPoints.add(pt)
                                    if (prev != null && sketchBrush == BrushType.DRIP) {
                                        dripDist += hypot(pt.x - prev.x, pt.y - prev.y)
                                        if (dripDist > sketchBrushSize * 2.5f) {
                                            dripDist = 0f
                                            activeSketchDrips.add(
                                                GraffitiBrushEngine.createDripFromPoint(
                                                    x = pt.x,
                                                    y = pt.y,
                                                    strokeWidth = sketchBrushSize,
                                                    color = sketchColor.toArgb()
                                                )
                                            )
                                        }
                                    }
                                },
                                onDragEnd = {
                                    if (activeSketchPoints.isNotEmpty()) {
                                        commitSketchStroke(
                                            FreehandStroke(
                                                brushType = sketchBrush,
                                                color = sketchColor.toArgb(),
                                                strokeWidth = sketchBrushSize,
                                                points = activeSketchPoints.toList(),
                                                drips = activeSketchDrips.toList()
                                            )
                                        )
                                    }
                                    activeSketchPoints.clear()
                                    activeSketchDrips.clear()
                                },
                                onDragCancel = {
                                    activeSketchPoints.clear()
                                    activeSketchDrips.clear()
                                }
                            )
                        }
                        .pointerInput(sketchBrush, sketchBrushSize, sketchColorIdx) {
                            detectTapGestures { offset ->
                                commitSketchStroke(
                                    FreehandStroke(
                                        brushType = sketchBrush,
                                        color = sketchColor.toArgb(),
                                        strokeWidth = sketchBrushSize,
                                        points = listOf(DrawPoint(offset.x, offset.y))
                                    )
                                )
                            }
                        }
                        .testTag("nano_banana_drawing_canvas")
                ) {
                    val nativeCanvas = drawContext.canvas.nativeCanvas
                    for (stroke in activeSketchStrokes) {
                        GraffitiBrushEngine.drawStroke(nativeCanvas, stroke)
                    }
                    if (activeSketchPoints.isNotEmpty()) {
                        val liveStroke = FreehandStroke(
                            brushType = sketchBrush,
                            color = sketchColor.toArgb(),
                            strokeWidth = sketchBrushSize,
                            points = activeSketchPoints.toList(),
                            drips = activeSketchDrips.toList()
                        )
                        GraffitiBrushEngine.drawStroke(nativeCanvas, liveStroke)
                    }
                }

                // Slim Idle Status Strip (<= 56.dp, shrunk from old 260dp empty square)
                if (effectiveUiState is NanoBananaUiState.Idle && activeSketchStrokes.isEmpty()) {
                    Surface(
                        color = Color(0xCC141724),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, Color(0xFF2B3145)),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .padding(8.dp)
                            .heightIn(max = 52.dp)
                            .testTag("nano_banana_empty_placeholder")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Text(text = "🎨", fontSize = 14.sp)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Sketch here or pick a style below & tap Synthesize",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFCBD5E1),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                } else if (activeSketchStrokes.isNotEmpty() && effectiveUiState !is NanoBananaUiState.Loading) {
                    Surface(
                        color = Color(0xCC141724),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, Color(0xFF00DCFF)),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .testTag("nano_banana_sketch_guide_badge")
                    ) {
                        Text(
                            text = if (activeMode == NanoBananaMode.EDIT_IMAGE) {
                                "✏️ Sketch edits active"
                            } else {
                                "✏️ Sketch guides AI"
                            },
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Black,
                            color = Color(0xFF00DCFF),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }

                // Loading Overlay
                if (effectiveUiState is NanoBananaUiState.Loading) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(0xBB0C0E16))
                            .padding(16.dp)
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(
                                color = Color(0xFFFFDC00),
                                strokeWidth = 3.dp,
                                modifier = Modifier.size(38.dp)
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = "Gemini Nano Banana 2.1 is creating your street art...",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFFFDC00),
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = effectiveUiState.message,
                                fontSize = 9.5.sp,
                                color = Color(0xFF9EA6BD),
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }

                // Error Overlay
                if (effectiveUiState is NanoBananaUiState.Error) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(0xCC0C0E16))
                            .padding(16.dp)
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(text = "⚠️", fontSize = 26.sp)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Synthesis Notice",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFFF50B4)
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = effectiveUiState.message,
                                fontSize = 10.sp,
                                color = Color(0xFFC7CAD6),
                                textAlign = TextAlign.Center,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = { dispatchSynthesis() },
                                enabled = !isBusy,
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFFDC00))
                            ) {
                                Text(
                                    text = if (!canSynthesizeNow) {
                                        if (synthCheck.reason == "OUT_OF_CREDITS") "REFILL AI PAINT CANS (0 LEFT)"
                                        else "🔒 Unlock AI Studio (Paid Plan or Refill)"
                                    } else {
                                        "Retry Generation"
                                    },
                                    fontSize = 10.sp
                                )
                            }
                        }
                    }
                }
            }

            // ---- Success Action Row ----
            if (effectiveUiState is NanoBananaUiState.Success) {
                val exportBitmap: () -> Bitmap = {
                    compositeOutputWithStrokes(
                        baseBitmap = effectiveUiState.bitmap,
                        strokes = activeSketchStrokes,
                        canvasWidthPx = canvasWidthPx,
                        canvasHeightPx = canvasHeightPx
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                if (effectiveUiState.isCharacterSticker || activeMode == NanoBananaMode.CHARACTER_STICKER) {
                    Button(
                        onClick = { onApplyCharacterSticker(exportBitmap(), effectiveUiState.prompt) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFFFF50B4),
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(40.dp)
                            .testTag("btn_apply_character_to_piece")
                    ) {
                        Text(
                            text = "🎯 ADD STICKER TO PIECE",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Black
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Button(
                        onClick = { onApplyWallBackground(exportBitmap()) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF00DCFF),
                            contentColor = Color.Black
                        ),
                        shape = RoundedCornerShape(6.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(36.dp)
                            .testTag("btn_apply_as_wall")
                    ) {
                        Icon(Icons.Default.Wallpaper, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Use as Wall",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    OutlinedButton(
                        onClick = { onSaveToGallery(exportBitmap()) },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF8CFF50)),
                        shape = RoundedCornerShape(6.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(36.dp)
                            .testTag("btn_export_nano_banana_gallery")
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Save HD",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedButton(
                        onClick = { onShareArtwork(exportBitmap(), effectiveUiState.prompt) },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                        shape = RoundedCornerShape(6.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(36.dp)
                            .testTag("btn_share_nano_banana")
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Share",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    OutlinedButton(
                        onClick = { onSaveToBlackbook(exportBitmap(), effectiveUiState.prompt) },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFFDC00)),
                        shape = RoundedCornerShape(6.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(36.dp)
                            .testTag("btn_save_nano_banana_blackbook")
                    ) {
                        Icon(Icons.Default.Collections, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Blackbook",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                OutlinedButton(
                    onClick = {
                        val reportSurface = if (effectiveUiState.isCharacterSticker || activeMode == NanoBananaMode.CHARACTER_STICKER) {
                            AiReportSurface.CUSTOM_CHARACTER_STICKER
                        } else {
                            AiReportSurface.AI_MURAL
                        }
                        onReportAi(
                            reportSurface,
                            effectiveUiState.prompt,
                            NanoBananaService.lastSuccessfulModel ?: NanoBananaService.MODEL_NAME
                        )
                    },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFF6B8A)),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp)
                        .testTag("btn_report_nano_banana_output")
                ) {
                    Icon(Icons.Default.Flag, contentDescription = "Report", modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Report", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // ---- Style Picker Row ----
            LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                items(categories) { cat ->
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = { selectedCategory = cat },
                        label = { Text(cat, fontSize = 9.sp, fontWeight = FontWeight.Bold) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Color(0xFFFFDC00),
                            selectedLabelColor = Color.Black,
                            containerColor = Color(0xFF1B1E2D),
                            labelColor = Color(0xFF8E95AA)
                        ),
                        modifier = Modifier.height(26.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 2.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(filteredStyles) { style ->
                    val isSelected = selectedStyle.id == style.id
                    val isLocked = style.isPro && !isProSubscribed

                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = if (isSelected) Color(0xFF22273D) else Color(0xFF161927)
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .width(168.dp)
                            .border(
                                width = if (isSelected) 2.dp else 1.dp,
                                color = if (isSelected) style.accentColor else Color(0xFF2B3145),
                                shape = RoundedCornerShape(10.dp)
                            )
                            .clickable {
                                if (isLocked) {
                                    onRequirePro()
                                } else {
                                    flushPendingPromptSnapshot()
                                    pushLocalSnapshot(captureLocalSnapshot())
                                    applyStyleValue(style)
                                }
                            }
                            .testTag("style_card_${style.id}")
                    ) {
                        Column(modifier = Modifier.padding(8.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Card(
                                    colors = CardDefaults.cardColors(
                                        containerColor = if (style.isPro) Color(0xFFFFD166) else Color(0xFF8CFF50)
                                    ),
                                    shape = RoundedCornerShape(4.dp)
                                ) {
                                    Text(
                                        text = style.badge,
                                        fontSize = 7.sp,
                                        fontWeight = FontWeight.Black,
                                        color = Color.Black,
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                    )
                                }

                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = "Selected",
                                        tint = style.accentColor,
                                        modifier = Modifier.size(14.dp)
                                    )
                                } else if (isLocked) {
                                    Icon(
                                        imageVector = Icons.Default.Lock,
                                        contentDescription = "Locked VIP",
                                        tint = Color(0xFFFFD166),
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(4.dp))

                            Text(
                                text = style.name,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Black,
                                color = if (isSelected) style.accentColor else Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = style.subtitle,
                                fontSize = 8.5.sp,
                                color = Color(0xFF8E95AA),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // ---- Prompt & Synthesize Card ----
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF171B2B)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, Color(0xFF282E42), RoundedCornerShape(12.dp))
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = when (activeMode) {
                                NanoBananaMode.CREATE_IMAGE -> "TEXT PROMPT (NANO BANANA 2.1)"
                                NanoBananaMode.EDIT_IMAGE -> "EDIT INSTRUCTION (IMAGE-TO-IMAGE)"
                                NanoBananaMode.CHARACTER_STICKER -> "CHARACTER STICKER PROMPT (DIE-CUT)"
                            },
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Black,
                            color = if (activeMode == NanoBananaMode.CHARACTER_STICKER) Color(0xFFFF50B4) else Color(0xFFFFDC00)
                        )

                        Row {
                            IconButton(
                                onClick = {
                                    flushPendingPromptSnapshot()
                                    pushLocalSnapshot(captureLocalSnapshot())
                                    applyPromptValue(selectedStyle.prompt)
                                },
                                modifier = Modifier.size(22.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "Reset Prompt",
                                    tint = Color(0xFF8E95AA),
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                            if (userPrompt.isNotEmpty()) {
                                IconButton(
                                    onClick = {
                                        flushPendingPromptSnapshot()
                                        pushLocalSnapshot(captureLocalSnapshot())
                                        applyPromptValue("")
                                    },
                                    modifier = Modifier.size(22.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Clear,
                                        contentDescription = "Clear",
                                        tint = Color(0xFF8E95AA),
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    OutlinedTextField(
                        value = userPrompt,
                        onValueChange = { next ->
                            if (pendingPromptSnapshot == null && onUndo == null) {
                                pendingPromptSnapshot = captureLocalSnapshot()
                            }
                            applyPromptValue(next)
                        },
                        placeholder = {
                            Text(
                                text = when (activeMode) {
                                    NanoBananaMode.CREATE_IMAGE ->
                                        "Describe your insane wildstyle street art piece, b-boy breakers, lowriders, subway train..."
                                    NanoBananaMode.EDIT_IMAGE ->
                                        "e.g. Add glowing electric cyan drips, spray a graffiti tag across the brick wall"
                                    NanoBananaMode.CHARACTER_STICKER ->
                                        "e.g. Cartoon graffiti spray can mascot with sneakers wearing a red bandana"
                                },
                                fontSize = 11.sp,
                                color = Color(0xFF6B7286)
                            )
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color(0xFFE2E6F0),
                            focusedBorderColor = Color(0xFFFFDC00),
                            unfocusedBorderColor = Color(0xFF2E354B),
                            focusedContainerColor = Color(0xFF10131E),
                            unfocusedContainerColor = Color(0xFF10131E)
                        ),
                        textStyle = androidx.compose.ui.text.TextStyle(fontSize = 11.5.sp, lineHeight = 15.sp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                flushPendingPromptSnapshot()
                                focusManager.clearFocus()
                            }
                        ),
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .testTag("nano_banana_prompt_input")
                    )

                    if (activeMode == NanoBananaMode.CREATE_IMAGE) {
                        Spacer(modifier = Modifier.height(6.dp))
                        OutlinedTextField(
                            value = activeTagText,
                            onValueChange = { next ->
                                val trimmed = next.take(18)
                                if (onTagTextChange != null) {
                                    onTagTextChange(trimmed)
                                } else {
                                    localTagText = trimmed
                                }
                            },
                            singleLine = true,
                            placeholder = {
                                Text(
                                    text = "Optional word/tag to paint on wall (e.g. KINGZ, BURNER)",
                                    fontSize = 10.5.sp,
                                    color = Color(0xFF6B7286)
                                )
                            },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = Color(0xFFFFDC00),
                                unfocusedTextColor = Color(0xFFFFDC00),
                                focusedBorderColor = Color(0xFF00DCFF),
                                unfocusedBorderColor = Color(0xFF2E354B),
                                focusedContainerColor = Color(0xFF10131E),
                                unfocusedContainerColor = Color(0xFF10131E)
                            ),
                            textStyle = androidx.compose.ui.text.TextStyle(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("nano_banana_tag_input")
                        )

                        Spacer(modifier = Modifier.height(6.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(NanoBananaAspectRatio.values().toList()) { ratio ->
                                val selected = activeAspectRatio == ratio
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        if (onAspectRatioChange != null) {
                                            onAspectRatioChange(ratio)
                                        } else {
                                            localAspectRatio = ratio
                                        }
                                    },
                                    label = {
                                        Text(
                                            text = ratio.label,
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = Color(0xFF00DCFF).copy(alpha = 0.22f),
                                        selectedLabelColor = Color(0xFF00DCFF),
                                        containerColor = Color(0xFF10131E),
                                        labelColor = Color(0xFF9EA6BD)
                                    ),
                                    border = FilterChipDefaults.filterChipBorder(
                                        enabled = true,
                                        selected = selected,
                                        borderColor = Color(0xFF2E354B),
                                        selectedBorderColor = Color(0xFF00DCFF)
                                    ),
                                    modifier = Modifier
                                        .height(26.dp)
                                        .testTag("aspect_ratio_${ratio.name}")
                                )
                            }
                        }
                    }

                    if (activeMode == NanoBananaMode.CHARACTER_STICKER) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            FilterChip(
                                selected = onSprayCan,
                                onClick = { onSprayCan = !onSprayCan },
                                label = {
                                    Text(
                                        text = "🧴 On Spray Can",
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = Color(0xFFFF50B4).copy(alpha = 0.22f),
                                    selectedLabelColor = Color(0xFFFF50B4),
                                    containerColor = Color(0xFF10131E),
                                    labelColor = Color(0xFFCCD2E3)
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = onSprayCan,
                                    borderColor = Color(0xFF2E354B),
                                    selectedBorderColor = Color(0xFFFF50B4)
                                ),
                                modifier = Modifier.testTag("toggle_character_on_spray_can")
                            )
                            Text(
                                text = "Transparent PNG die-cut sticker ready for your piece",
                                fontSize = 9.sp,
                                color = Color(0xFF8E95AA)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Concept Walls & Blueprint Mixer:",
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF8E95AA)
                        )
                        Card(
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF28203E)),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .border(1.dp, Color(0xFFFF50B4), RoundedCornerShape(10.dp))
                                .clickable {
                                    flushPendingPromptSnapshot()
                                    pushLocalSnapshot(captureLocalSnapshot())
                                    val l = blueprintLetterStyles.random()
                                    val t = blueprintTextures.random()
                                    val c = blueprintCharacters.random()
                                    val b = blueprintBackgrounds.random()
                                    val e = blueprintEffects.random()
                                    applyPromptValue(
                                        "Full-production street art mural featuring $l with $t, centered around $c, painted on $b, finished with $e, 8k photorealistic street photography"
                                    )
                                }
                                .testTag("btn_mix_production_blueprint")
                        ) {
                            Text(
                                text = "🎲 MIX BLUEPRINT",
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.Black,
                                color = Color(0xFFFF50B4),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(vibeChips) { (chipLabel, promptSuffix) ->
                            Card(
                                colors = CardDefaults.cardColors(containerColor = Color(0xFF22273A)),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .clickable {
                                        flushPendingPromptSnapshot()
                                        pushLocalSnapshot(captureLocalSnapshot())
                                        val isUntouchedPreset = NanoBananaPresets.STYLES.any {
                                            it.prompt.trim() == userPrompt.trim()
                                        }
                                        val nextPrompt = if (userPrompt.isBlank() || isUntouchedPreset) {
                                            promptSuffix.trim().trimEnd(',')
                                        } else {
                                            "$userPrompt $promptSuffix"
                                        }
                                        applyPromptValue(nextPrompt)
                                    }
                            ) {
                                Text(
                                    text = chipLabel,
                                    fontSize = 9.sp,
                                    color = Color(0xFF00DCFF),
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Button(
                        onClick = {
                            if (isBusy) return@Button
                            flushPendingPromptSnapshot()
                            focusManager.clearFocus()
                            dispatchSynthesis()
                        },
                        enabled = !isBusy,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (canSynthesizeNow) {
                                if (activeMode == NanoBananaMode.CHARACTER_STICKER) Color(0xFFFF50B4) else Color(0xFFFFDC00)
                            } else Color(0xFF00E5FF),
                            contentColor = if (activeMode == NanoBananaMode.CHARACTER_STICKER && canSynthesizeNow) Color.White else Color.Black
                        ),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .testTag("btn_synthesize_nano_banana")
                    ) {
                        if (isBusy) {
                            CircularProgressIndicator(
                                color = Color.Black,
                                strokeWidth = 2.5.dp,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "SYNTHESIZING ART WITH NANO BANANA (30-60s)...",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Black
                            )
                        } else {
                            val buttonText = when {
                                !canSynthesizeNow -> {
                                    if (synthCheck.reason == "OUT_OF_CREDITS") {
                                        "REFILL AI PAINT CANS (0 LEFT)"
                                    } else {
                                        "🔒 UNLOCK AI STUDIO (PAID PLAN OR REFILL)"
                                    }
                                }
                                activeMode == NanoBananaMode.CHARACTER_STICKER -> {
                                    if (synthCheck.usingCustomKey) "🎭 CREATE CHARACTER STICKER (BYOK ∞)"
                                    else "🎭 CREATE CHARACTER STICKER (1 🍌 CREDIT)"
                                }
                                activeMode == NanoBananaMode.EDIT_IMAGE -> {
                                    if (synthCheck.usingCustomKey) "✨ EDIT STREET ART (BYOK UNLIMITED)"
                                    else "✨ EDIT STREET ART (1 🍌 CREDIT)"
                                }
                                synthCheck.usingCustomKey -> "✨ SYNTHESIZE STREET ART (BYOK UNLIMITED)"
                                else -> "✨ SYNTHESIZE STREET ART (1 🍌 CREDIT)"
                            }
                            Text(
                                text = buttonText,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Black,
                                letterSpacing = 0.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}
