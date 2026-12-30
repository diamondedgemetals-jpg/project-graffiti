package com.example.ui.components

import android.graphics.Bitmap

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ai.AiReportSurface
import com.example.ai.GeminiGraffitiDesign
import com.example.model.GraffitiConfig
import com.example.model.GraffitiFontStyle
import com.example.model.GraffitiPalettes
import com.example.model.MascotCharacter
import com.example.model.MascotPosition
import com.example.model.UserWalletState
import com.example.model.WallType
import com.example.model.WildstylePresets
import com.example.model.WildstyleTemplate
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val WILDSTYLE_LOCAL_HISTORY_CAP = 10

@Composable
fun WildstyleStudioPage(
    config: GraffitiConfig,
    isProSubscribed: Boolean,
    presetTags: List<String>,
    onUpdateConfig: (GraffitiConfig) -> Unit,
    onRandomize: () -> Unit,
    onReshuffleSplats: () -> Unit,
    onSaveRequested: () -> Unit,
    onSavePdfRequested: () -> Unit,
    onSaveBlackbookRequested: () -> Unit,
    onShareRequested: () -> Unit,
    onRequirePro: () -> Unit,
    onSwitchToDrawingCanvas: () -> Unit = {},
    hasPaidAccess: Boolean = isProSubscribed,
    wallet: UserWalletState = UserWalletState(),
    hasCustomWall: Boolean = false,
    isGeneratingCharacter: Boolean = false,
    isExternalAiBusy: Boolean = false,
    isGeneratingGraffiti4k: Boolean = false,
    lastGeneratedGraffiti4k: Bitmap? = null,
    onClearCustomWall: () -> Unit = {},
    onGenerateGeminiDesign: ((String, (GeminiGraffitiDesign?) -> Unit) -> Unit)? = null,
    onSuggestGeminiTags: ((String, (List<String>) -> Unit) -> Unit)? = null,
    onGenerateCustomCharacter: ((String, Boolean, (Boolean, String) -> Unit) -> Unit)? = null,
    onGenerateGraffiti4k: ((String, String, (Boolean, String) -> Unit) -> Unit)? = null,
    onSaveGraffiti4kToBlackbook: ((Bitmap, String) -> Unit)? = null,
    onRequireAiUpgrade: (String) -> Unit = { _ -> onRequirePro() },
    onReportAi: (AiReportSurface, String, String) -> Unit = { _, _, _ -> },
    canUndo: Boolean? = null,
    canRedo: Boolean? = null,
    onUndo: (() -> Unit)? = null,
    onRedo: (() -> Unit)? = null,
    onDeletePiece: (() -> Unit)? = null,
    onCommitSnapshot: ((GraffitiConfig) -> Unit)? = null,
    onSelectTemplate: ((WildstyleTemplate) -> Unit)? = null,
    onOpenAccountProfile: (() -> Unit)? = null,
    isSignedIn: Boolean = false,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current
    val coroutineScope = rememberCoroutineScope()
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val currentConfig by rememberUpdatedState(config)
    val currentOnUpdateConfig by rememberUpdatedState(onUpdateConfig)

    var isDrawerExpanded by remember { mutableStateOf(false) }
    var selectedTemplateId by remember { mutableStateOf(config.masterStyleId.ifBlank { WildstylePresets.TEMPLATES[0].id }) }
    val scrollState = rememberScrollState()

    // Local fallback history for standalone Compose tests when ViewModel history callbacks are omitted
    val localUndoStack = remember { mutableStateListOf<GraffitiConfig>() }
    val localRedoStack = remember { mutableStateListOf<GraffitiConfig>() }

    var pendingTextPreSnapshot by remember { mutableStateOf<GraffitiConfig?>(null) }
    var pendingSliderPreSnapshot by remember { mutableStateOf<GraffitiConfig?>(null) }

    val commitDiscreteSnapshot: (GraffitiConfig) -> Unit = { preMutation ->
        if (onCommitSnapshot != null) {
            onCommitSnapshot(preMutation)
        } else if (onUndo == null) {
            if (localUndoStack.size >= WILDSTYLE_LOCAL_HISTORY_CAP) {
                localUndoStack.removeAt(0)
            }
            localUndoStack.add(preMutation)
            localRedoStack.clear()
        }
    }

    // Debounce text-input snapshots (300ms) so typing a piece name records one undo point
    LaunchedEffect(config.text) {
        val pending = pendingTextPreSnapshot ?: return@LaunchedEffect
        delay(300L)
        if (pendingTextPreSnapshot === pending && pending.text != currentConfig.text) {
            commitDiscreteSnapshot(pending)
            pendingTextPreSnapshot = null
        } else if (pending.text == currentConfig.text) {
            pendingTextPreSnapshot = null
        }
    }

    // Debounce slider drag snapshots (250ms) so slider sweeps do not flood history
    LaunchedEffect(config.outlineThickness, config.shadowDepth) {
        val pending = pendingSliderPreSnapshot ?: return@LaunchedEffect
        delay(250L)
        if (pendingSliderPreSnapshot === pending) {
            if (pending.outlineThickness != currentConfig.outlineThickness ||
                pending.shadowDepth != currentConfig.shadowDepth
            ) {
                commitDiscreteSnapshot(pending)
            }
            pendingSliderPreSnapshot = null
        }
    }

    // Collapse scroll position back to top when drawer closes
    LaunchedEffect(isDrawerExpanded) {
        if (!isDrawerExpanded) {
            scrollState.scrollTo(0)
        }
    }

    val flushPendingDebouncedSnapshots: () -> Unit = {
        pendingTextPreSnapshot?.let { pending ->
            if (pending.text != currentConfig.text) {
                commitDiscreteSnapshot(pending)
            }
            pendingTextPreSnapshot = null
        }
        pendingSliderPreSnapshot?.let { pending ->
            if (pending.outlineThickness != currentConfig.outlineThickness ||
                pending.shadowDepth != currentConfig.shadowDepth
            ) {
                commitDiscreteSnapshot(pending)
            }
            pendingSliderPreSnapshot = null
        }
    }

    val effectiveCanUndo = (canUndo ?: localUndoStack.isNotEmpty()) ||
        (pendingTextPreSnapshot != null && pendingTextPreSnapshot?.text != config.text) ||
        (pendingSliderPreSnapshot != null)
    val effectiveCanRedo = canRedo ?: localRedoStack.isNotEmpty()

    val effectiveUndo: () -> Unit = {
        flushPendingDebouncedSnapshots()
        if (onUndo != null) {
            onUndo()
        } else if (localUndoStack.isNotEmpty()) {
            val prev = localUndoStack.removeAt(localUndoStack.lastIndex)
            if (localRedoStack.size >= WILDSTYLE_LOCAL_HISTORY_CAP) {
                localRedoStack.removeAt(0)
            }
            localRedoStack.add(currentConfig)
            currentOnUpdateConfig(prev)
        }
    }

    val effectiveRedo: () -> Unit = {
        flushPendingDebouncedSnapshots()
        if (onRedo != null) {
            onRedo()
        } else if (localRedoStack.isNotEmpty()) {
            val next = localRedoStack.removeAt(localRedoStack.lastIndex)
            if (localUndoStack.size >= WILDSTYLE_LOCAL_HISTORY_CAP) {
                localUndoStack.removeAt(0)
            }
            localUndoStack.add(currentConfig)
            currentOnUpdateConfig(next)
        }
    }

    val effectiveDelete: () -> Unit = {
        flushPendingDebouncedSnapshots()
        if (onDeletePiece != null) {
            onDeletePiece()
        } else {
            commitDiscreteSnapshot(currentConfig)
            onClearCustomWall()
            currentOnUpdateConfig(
                currentConfig.copy(
                    text = "",
                    freehandStrokes = emptyList(),
                    redoFreehandStrokes = emptyList(),
                    customItems = emptyList(),
                    mascot = MascotCharacter.NONE,
                    mascotNormX = null,
                    mascotNormY = null,
                    letterNormX = 0.5f,
                    letterNormY = 0.5f,
                    letterScale = 1f,
                    mascotScale = 1f,
                    splats = false
                )
            )
        }
    }

    val applyTemplateChoice: (WildstyleTemplate) -> Unit = { template ->
        selectedTemplateId = template.id
        if (onSelectTemplate != null) {
            onSelectTemplate(template)
        } else {
            flushPendingDebouncedSnapshots()
            commitDiscreteSnapshot(currentConfig)
            val wallIdx = GraffitiPalettes.WALLS.indexOfFirst { it.type == template.wallType }.coerceAtLeast(0)
            onClearCustomWall()
            onUpdateConfig(
                currentConfig.copy(
                    masterStyleId = template.id,
                    fontStyle = template.fontStyle,
                    fillColorIndex = template.fillColorIndex,
                    isGradient = template.isGradient,
                    gradientColorIndex = template.gradientColorIndex,
                    outlineColorIndex = template.outlineColorIndex,
                    wallIndex = wallIdx,
                    mascot = template.defaultMascot,
                    mascotNormX = null,
                    mascotNormY = null,
                    mascotScale = 1f,
                    outlineThickness = template.outlineThickness,
                    shadowDepth = template.shadowDepth,
                    highlights = true,
                    splats = true,
                    drips = true
                )
            )
        }
    }

    val bottomDockCollapsedHeight = 114.dp
    val bottomDockExpandedHeight = 380.dp

    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag("wildstyle_studio_page")
    ) {
        // =========================================================================
        // 1. FULL-SCREEN EDGE-TO-EDGE GRAFFITI CANVAS
        // =========================================================================
        GraffitiCanvas(
            config = config,
            onRandomize = {
                flushPendingDebouncedSnapshots()
                commitDiscreteSnapshot(currentConfig)
                onRandomize()
            },
            onReshuffleSplats = {
                flushPendingDebouncedSnapshots()
                commitDiscreteSnapshot(currentConfig)
                onReshuffleSplats()
            },
            onUpdateConfig = { newCfg -> onUpdateConfig(newCfg) },
            isFullscreen = true,
            onToggleFullscreen = null,
            onCycleMascot = {
                val mascots = MascotCharacter.values()
                val nextIdx = (mascots.indexOf(config.mascot) + 1) % mascots.size
                val nextMascot = mascots[nextIdx]
                if (nextMascot.isPro && !isProSubscribed) {
                    onRequirePro()
                } else {
                    flushPendingDebouncedSnapshots()
                    commitDiscreteSnapshot(currentConfig)
                    onUpdateConfig(config.copy(mascot = nextMascot))
                }
            },
            compactForIme = false,
            fillMaxSpace = true,
            topOverlayPadding = 44.dp,
            bottomOverlayPadding = if (isDrawerExpanded) bottomDockExpandedHeight + 4.dp else bottomDockCollapsedHeight + 4.dp,
            onCommitSnapshot = { preDragCfg -> commitDiscreteSnapshot(preDragCfg) },
            onCanvasTouchStart = {
                if (isDrawerExpanded) {
                    isDrawerExpanded = false
                }
                coroutineScope.launch {
                    scrollState.scrollTo(0)
                }
            },
            onUndoStrokeOverride = effectiveUndo,
            onRedoStrokeOverride = effectiveRedo,
            canUndoOverride = effectiveCanUndo,
            canRedoOverride = effectiveCanRedo,
            modifier = Modifier
                .fillMaxSize()
                .testTag("wildstyle_fullscreen_canvas")
        )

        // =========================================================================
        // 2. TRANSLUCENT FLOATING TOP ACTION BAR (Undo, Redo, Delete + VIP + Tools)
        // =========================================================================
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            PageActionControls(
                canUndo = effectiveCanUndo,
                canRedo = effectiveCanRedo,
                onUndo = effectiveUndo,
                onRedo = effectiveRedo,
                onDelete = effectiveDelete,
                undoTestTag = "btn_wildstyle_undo",
                redoTestTag = "btn_wildstyle_redo",
                deleteTestTag = "btn_wildstyle_delete"
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (onOpenAccountProfile != null) {
                    Surface(
                        color = Color(0xCC141724),
                        shape = CircleShape,
                        border = BorderStroke(
                            1.dp,
                            if (isSignedIn) Color(0xFF8CFF50).copy(alpha = 0.75f) else Color(0xFF00DCFF).copy(alpha = 0.7f)
                        ),
                        modifier = Modifier
                            .size(30.dp)
                            .clickable { onOpenAccountProfile() }
                            .testTag("btn_wildstyle_account")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.AccountCircle,
                                contentDescription = "Artist Profile & Sign In",
                                tint = if (isSignedIn) Color(0xFF8CFF50) else Color(0xFF00DCFF),
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                }

                Surface(
                    color = if (hasPaidAccess) Color(0xCC192A22) else Color(0xCC2A2012),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(
                        1.dp,
                        if (hasPaidAccess) Color(0xFF8CFF50) else Color(0xFFFFDC00)
                    ),
                    modifier = Modifier
                        .height(30.dp)
                        .clickable { if (!hasPaidAccess) onRequirePro() }
                        .testTag("banner_wildstyle_vip_tier")
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    ) {
                        Text(
                            text = when {
                                isProSubscribed -> "👑 VIP UNLOCKED"
                                hasPaidAccess -> "👑 PAID UNLOCKED"
                                else -> "🔒 SAVE/PRINT: PAID"
                            },
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.Black,
                            color = if (hasPaidAccess) Color(0xFF8CFF50) else Color(0xFFFFDC00),
                            maxLines = 1
                        )
                    }
                }

                Surface(
                    color = if (isDrawerExpanded) Color(0xEEFF50B4) else Color(0xCC141724),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(
                        1.dp,
                        if (isDrawerExpanded) Color(0xFFFF50B4) else Color(0xFF00DCFF).copy(alpha = 0.7f)
                    ),
                    modifier = Modifier
                        .height(30.dp)
                        .clickable { isDrawerExpanded = !isDrawerExpanded }
                        .testTag("btn_wildstyle_toggle_drawer")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Tune,
                            contentDescription = "Toggle Wild Style Tools",
                            tint = if (isDrawerExpanded) Color.White else Color(0xFF00DCFF),
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (isDrawerExpanded) "HIDE" else "TOOLS",
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Black,
                            color = Color.White,
                            maxLines = 1
                        )
                        Icon(
                            imageVector = if (isDrawerExpanded) Icons.Default.KeyboardArrowDown else Icons.Default.KeyboardArrowUp,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
        }

        // =========================================================================
        // 3. COMPACT TRANSLUCENT BOTTOM BAR (Editable Piece Name + Style Picker + Drawer)
        // =========================================================================
        Surface(
            color = Color(0xEC121521),
            shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
            border = BorderStroke(1.dp, Color(0xFF2B3148)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .imePadding()
                .animateContentSize()
                .heightIn(
                    min = 104.dp,
                    max = if (isDrawerExpanded && !imeVisible) bottomDockExpandedHeight else bottomDockCollapsedHeight
                )
                .testTag("wildstyle_bottom_controls")
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Pinned collapsible / expandable handle tab (always visible at top of bottom drawer)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF191D2E))
                        .clickable { isDrawerExpanded = !isDrawerExpanded }
                        .pointerInput(Unit) {
                            detectVerticalDragGestures { _, dragAmount ->
                                if (dragAmount < -14f && !isDrawerExpanded) {
                                    isDrawerExpanded = true
                                } else if (dragAmount > 14f && isDrawerExpanded) {
                                    isDrawerExpanded = false
                                }
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                        .testTag("wildstyle_drawer_handle_tab")
                ) {
                    Box(
                        modifier = Modifier
                            .width(28.dp)
                            .height(3.dp)
                            .background(Color(0xFF4A5373), RoundedCornerShape(2.dp))
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Icon(
                        imageVector = if (isDrawerExpanded) Icons.Default.KeyboardArrowDown else Icons.Default.KeyboardArrowUp,
                        contentDescription = if (isDrawerExpanded) "Collapse controls" else "Expand controls",
                        tint = Color(0xFF00DCFF),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (isDrawerExpanded) "COLLAPSE TOOLS" else "EXPAND TOOLS & BUTTONS",
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 0.6.sp,
                        color = Color(0xFF00DCFF)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Icon(
                        imageVector = if (isDrawerExpanded) Icons.Default.KeyboardArrowDown else Icons.Default.KeyboardArrowUp,
                        contentDescription = null,
                        tint = Color(0xFF00DCFF),
                        modifier = Modifier.size(16.dp)
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(scrollState)
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                // ---- Editable Piece Name / Text Control (replaces non-editable bottom "GRAFFITI") ----
                OutlinedTextField(
                    value = config.text,
                    onValueChange = { nextText ->
                        if (pendingTextPreSnapshot == null) {
                            pendingTextPreSnapshot = currentConfig
                        }
                        onUpdateConfig(config.copy(text = nextText))
                    },
                    placeholder = {
                        Text(
                            text = "Piece name (e.g. GRAFFITI)...",
                            color = Color(0xFF7E8498),
                            fontSize = 12.sp
                        )
                    },
                    trailingIcon = {
                        if (config.text.isNotEmpty()) {
                            IconButton(
                                onClick = {
                                    flushPendingDebouncedSnapshots()
                                    commitDiscreteSnapshot(currentConfig)
                                    onUpdateConfig(config.copy(text = ""))
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Clear,
                                    contentDescription = "Clear piece name",
                                    tint = Color(0xFF8E95AA),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            flushPendingDebouncedSnapshots()
                            focusManager.clearFocus()
                        }
                    ),
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = Color(0xFFFF50B4),
                        unfocusedBorderColor = Color(0xFF33374C),
                        cursorColor = Color(0xFFFF50B4),
                        focusedContainerColor = Color(0xFF1A1D2B),
                        unfocusedContainerColor = Color(0xFF171A26)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .testTag("wildstyle_tag_input")
                )

                Spacer(modifier = Modifier.height(4.dp))

                // ---- Horizontal Wild Style Picker (Templates + Quick Font Pills) ----
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(38.dp)
                        .testTag("wildstyle_style_picker")
                ) {
                    items(WildstylePresets.TEMPLATES) { template ->
                        val isSelected = selectedTemplateId == template.id
                        val isLocked = template.isPro && !isProSubscribed
                        Surface(
                            color = if (isSelected) template.accentColor.copy(alpha = 0.22f) else Color(0xFF1A1E2E),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = when {
                                    isSelected -> template.accentColor
                                    isLocked -> Color(0xFF6B5824)
                                    else -> Color(0xFF2B3045)
                                }
                            ),
                            modifier = Modifier
                                .height(34.dp)
                                .clickable {
                                    if (isLocked) {
                                        onRequirePro()
                                    } else {
                                        applyTemplateChoice(template)
                                    }
                                }
                                .testTag("wildstyle_template_${template.id}")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(template.accentColor)
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = template.name,
                                    fontSize = 10.sp,
                                    fontWeight = if (isSelected) FontWeight.Black else FontWeight.Bold,
                                    color = if (isSelected) template.accentColor else Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (isLocked) {
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Icon(
                                        imageVector = Icons.Default.Lock,
                                        contentDescription = "VIP",
                                        tint = Color(0xFFFFDC00),
                                        modifier = Modifier.size(10.dp)
                                    )
                                } else if (isSelected) {
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = "Active",
                                        tint = template.accentColor,
                                        modifier = Modifier.size(11.dp)
                                    )
                                }
                            }
                        }
                    }

                    items(GraffitiFontStyle.entries) { style ->
                        val isFontSelected = config.fontStyle == style
                        val isFontLocked = style == GraffitiFontStyle.DON_GRAFFITI && !isProSubscribed
                        Surface(
                            color = if (isFontSelected) Color(0xFF00DCFF).copy(alpha = 0.22f) else Color(0xFF151824),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(
                                1.dp,
                                when {
                                    isFontSelected -> Color(0xFF00DCFF)
                                    isFontLocked -> Color(0xFF6B5824)
                                    else -> Color(0xFF282E42)
                                }
                            ),
                            modifier = Modifier
                                .height(34.dp)
                                .clickable {
                                    if (isFontLocked) {
                                        onRequirePro()
                                    } else {
                                        flushPendingDebouncedSnapshots()
                                        commitDiscreteSnapshot(currentConfig)
                                        onUpdateConfig(config.copy(fontStyle = style))
                                    }
                                }
                                .testTag("wildstyle_quick_font_${style.name}")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 9.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Style,
                                    contentDescription = null,
                                    tint = if (isFontSelected) Color(0xFF00DCFF) else Color(0xFF94A3B8),
                                    modifier = Modifier.size(11.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = style.displayName,
                                    fontSize = 9.5.sp,
                                    fontWeight = if (isFontSelected) FontWeight.Black else FontWeight.Bold,
                                    color = if (isFontSelected) Color(0xFF00DCFF) else Color(0xFFD0D5E6),
                                    maxLines = 1
                                )
                                if (isFontLocked) {
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Icon(
                                        imageVector = Icons.Default.Lock,
                                        contentDescription = "VIP",
                                        tint = Color(0xFFFFDC00),
                                        modifier = Modifier.size(9.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // =========================================================================
                // 4. MOUNTED SCROLLABLE TOOLS DRAWER (Always mounted for scroll-to access)
                // =========================================================================
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .testTag("wildstyle_tools_drawer")
                ) {
                    // ---- A. Quick Tag Chips ----
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        contentPadding = PaddingValues(vertical = 2.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(presetTags) { tag ->
                            val isSelected = config.text.equals(tag, ignoreCase = true)
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    flushPendingDebouncedSnapshots()
                                    commitDiscreteSnapshot(currentConfig)
                                    onUpdateConfig(config.copy(text = tag))
                                },
                                label = { Text(tag, fontSize = 9.sp, fontWeight = FontWeight.Bold) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = Color(0xFFFF50B4),
                                    selectedLabelColor = Color.White,
                                    containerColor = Color(0xFF141620),
                                    labelColor = Color(0xFFB0B7CD)
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = isSelected,
                                    borderColor = Color(0xFF242738),
                                    selectedBorderColor = Color(0xFFFF50B4)
                                )
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    // ---- B. Quick Piece Builder Deck ----
                    QuickActionButtons(
                        onCycleColor = {
                            flushPendingDebouncedSnapshots()
                            commitDiscreteSnapshot(currentConfig)
                            val nextFill = (config.fillColorIndex + 1) % GraffitiPalettes.FILLS.size
                            val nextGrad = (config.gradientColorIndex + 1) % GraffitiPalettes.FILLS.size
                            onUpdateConfig(config.copy(fillColorIndex = nextFill, gradientColorIndex = nextGrad))
                        },
                        onCycleOutline = {
                            flushPendingDebouncedSnapshots()
                            commitDiscreteSnapshot(currentConfig)
                            val nextOut = (config.outlineColorIndex + 1) % GraffitiPalettes.OUTLINES.size
                            onUpdateConfig(config.copy(outlineColorIndex = nextOut))
                        },
                        onCycleWall = {
                            flushPendingDebouncedSnapshots()
                            commitDiscreteSnapshot(currentConfig)
                            var nextWall = (config.wallIndex + 1) % GraffitiPalettes.WALLS.size
                            if (!isProSubscribed) {
                                var tries = 0
                                while (GraffitiPalettes.WALLS[nextWall].isPro && tries < GraffitiPalettes.WALLS.size) {
                                    nextWall = (nextWall + 1) % GraffitiPalettes.WALLS.size
                                    tries++
                                }
                            }
                            onClearCustomWall()
                            onUpdateConfig(config.copy(wallIndex = nextWall))
                        },
                        onToggleLean = {
                            flushPendingDebouncedSnapshots()
                            commitDiscreteSnapshot(currentConfig)
                            onUpdateConfig(config.copy(lean = !config.lean))
                        },
                        onToggleSplats = {
                            flushPendingDebouncedSnapshots()
                            commitDiscreteSnapshot(currentConfig)
                            onUpdateConfig(config.copy(splats = !config.splats))
                        },
                        onRandomize = {
                            flushPendingDebouncedSnapshots()
                            commitDiscreteSnapshot(currentConfig)
                            onRandomize()
                        },
                        onSave = onSaveRequested,
                        isLean = config.lean,
                        hasSplats = config.splats
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    // ---- B2. Direct Horizontal WALL Quick-Picker Strip ----
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF161928)),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, Color(0xFF2B3145), RoundedCornerShape(10.dp))
                    ) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 3.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            item {
                                Column(modifier = Modifier.padding(end = 2.dp)) {
                                    Text(
                                        text = "WALL",
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Black,
                                        color = Color(0xFF00DCFF),
                                        letterSpacing = 0.5.sp
                                    )
                                    Text(
                                        text = "${config.wallIndex + 1}/${GraffitiPalettes.WALLS.size}",
                                        fontSize = 8.sp,
                                        color = Color(0xFF7E8498)
                                    )
                                }
                            }

                            if (hasCustomWall) {
                                item {
                                    FilterChip(
                                        selected = true,
                                        onClick = { onClearCustomWall() },
                                        label = {
                                            Text(
                                                text = "🎨 CLEAR AI WALL",
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.Black
                                            )
                                        },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = Color(0xFFFF50B4).copy(alpha = 0.22f),
                                            selectedLabelColor = Color(0xFFFF50B4)
                                        ),
                                        border = FilterChipDefaults.filterChipBorder(
                                            enabled = true,
                                            selected = true,
                                            selectedBorderColor = Color(0xFFFF50B4)
                                        ),
                                        modifier = Modifier.testTag("wildstyle_clear_custom_wall_chip")
                                    )
                                }
                            }

                            itemsIndexed(GraffitiPalettes.WALLS) { index, wall ->
                                val isSelected = !hasCustomWall && config.wallIndex == index
                                val isLocked = wall.isPro && !isProSubscribed
                                FilterChip(
                                    selected = isSelected,
                                    onClick = {
                                        if (isLocked) {
                                            onRequirePro()
                                        } else {
                                            flushPendingDebouncedSnapshots()
                                            commitDiscreteSnapshot(currentConfig)
                                            onClearCustomWall()
                                            onUpdateConfig(config.copy(wallIndex = index))
                                        }
                                    },
                                    label = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Box(
                                                modifier = Modifier
                                                    .size(10.dp)
                                                    .clip(CircleShape)
                                                    .background(
                                                        if (wall.type == WallType.TRANSPARENT) Color(0xFF282D3F) else wall.color
                                                    )
                                                    .border(
                                                        width = 1.dp,
                                                        color = if (wall.type == WallType.TRANSPARENT) Color(0xFF00DCFF) else Color.White.copy(alpha = 0.4f),
                                                        shape = CircleShape
                                                    )
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = wall.name,
                                                fontSize = 9.5.sp,
                                                fontWeight = if (isSelected) FontWeight.Black else FontWeight.Normal
                                            )
                                            if (isLocked) {
                                                Spacer(modifier = Modifier.width(3.dp))
                                                Icon(
                                                    imageVector = Icons.Default.Lock,
                                                    contentDescription = "VIP Locked",
                                                    tint = Color(0xFFFFDC00),
                                                    modifier = Modifier.size(9.dp)
                                                )
                                            }
                                        }
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = Color(0xFF00DCFF).copy(alpha = 0.22f),
                                        selectedLabelColor = Color(0xFF00DCFF),
                                        containerColor = Color(0xFF141622),
                                        labelColor = Color(0xFFB0B7CD)
                                    ),
                                    border = FilterChipDefaults.filterChipBorder(
                                        enabled = true,
                                        selected = isSelected,
                                        borderColor = if (isLocked) Color(0xFF5A481B) else Color(0xFF25293B),
                                        selectedBorderColor = Color(0xFF00DCFF)
                                    ),
                                    modifier = Modifier.testTag("wildstyle_wall_chip_${wall.type.name}")
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    // ---- C. Graffiti Character Add-On ----
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF161928)),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                width = 1.dp,
                                color = if (config.mascot != MascotCharacter.NONE) Color(0xFFFF50B4).copy(alpha = 0.7f) else Color(0xFF2B3145),
                                shape = RoundedCornerShape(10.dp)
                            )
                    ) {
                        Column {
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 3.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                item {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = Icons.Default.AutoAwesome,
                                            contentDescription = null,
                                            tint = Color(0xFFFF50B4),
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Spacer(modifier = Modifier.width(3.dp))
                                        Text(
                                            text = "CHARACTER",
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Black,
                                            color = Color(0xFFFF50B4),
                                            letterSpacing = 0.5.sp,
                                            modifier = Modifier.padding(end = 2.dp)
                                        )
                                    }
                                }

                                items(MascotCharacter.values()) { mascot ->
                                    val isSelected = config.mascot == mascot
                                    val isLocked = mascot.isPro && !isProSubscribed
                                    val mascotEmoji = when (mascot) {
                                        MascotCharacter.NONE -> "🚫"
                                        MascotCharacter.SPRAY_CAN -> "🧴"
                                        MascotCharacter.ALLEY_RAT -> "🐀"
                                        MascotCharacter.MECH_BOT -> "🤖"
                                        MascotCharacter.ASTRO_CADET -> "👨‍🚀"
                                        MascotCharacter.STREET_BULLDOG -> "🐶"
                                    }

                                    FilterChip(
                                        selected = isSelected,
                                        onClick = {
                                            if (isLocked) {
                                                onRequirePro()
                                            } else {
                                                flushPendingDebouncedSnapshots()
                                                commitDiscreteSnapshot(currentConfig)
                                                onUpdateConfig(config.copy(mascot = mascot))
                                            }
                                        },
                                        label = {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text(
                                                    text = "$mascotEmoji ${mascot.displayName}",
                                                    fontSize = 9.5.sp,
                                                    fontWeight = if (isSelected) FontWeight.Black else FontWeight.Normal
                                                )
                                                if (isLocked) {
                                                    Spacer(modifier = Modifier.width(3.dp))
                                                    Icon(
                                                        imageVector = Icons.Default.Lock,
                                                        contentDescription = "VIP Locked",
                                                        tint = Color(0xFFFFDC00),
                                                        modifier = Modifier.size(9.dp)
                                                    )
                                                }
                                            }
                                        },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = Color(0xFFFF50B4).copy(alpha = 0.22f),
                                            selectedLabelColor = Color(0xFFFF50B4),
                                            containerColor = Color(0xFF141622),
                                            labelColor = Color(0xFFB0B7CD)
                                        ),
                                        border = FilterChipDefaults.filterChipBorder(
                                            enabled = true,
                                            selected = isSelected,
                                            borderColor = if (isLocked) Color(0xFF5A481B) else Color(0xFF25293B),
                                            selectedBorderColor = Color(0xFFFF50B4)
                                        ),
                                        modifier = Modifier.testTag("mascot_select_${mascot.id}")
                                    )
                                }
                            }

                            if (config.mascot != MascotCharacter.NONE) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(start = 10.dp, end = 10.dp, bottom = 4.dp)
                                ) {
                                    Text(
                                        text = "POSITION",
                                        fontSize = 8.5.sp,
                                        fontWeight = FontWeight.Black,
                                        color = Color(0xFF7E8498)
                                    )
                                    MascotPosition.values().forEach { pos ->
                                        val isPosSelected = config.mascotPosition == pos && config.mascotNormX == null
                                        Text(
                                            text = pos.displayName,
                                            fontSize = 9.sp,
                                            fontWeight = if (isPosSelected) FontWeight.Black else FontWeight.Bold,
                                            color = if (isPosSelected) Color(0xFF00DCFF) else Color(0xFF7E8498),
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(if (isPosSelected) Color(0xFF00DCFF).copy(alpha = 0.15f) else Color.Transparent)
                                                .clickable {
                                                    flushPendingDebouncedSnapshots()
                                                    commitDiscreteSnapshot(currentConfig)
                                                    onUpdateConfig(
                                                        config.copy(
                                                            mascotPosition = pos,
                                                            mascotNormX = null,
                                                            mascotNormY = null
                                                        )
                                                    )
                                                }
                                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                                .testTag("mascot_pos_${pos.name}")
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    // ---- D. Graffiti Letter Styles & Fonts ----
                    FontStyleSelector(
                        selectedStyle = config.fontStyle,
                        onStyleSelected = { chosenFont ->
                            if (chosenFont == GraffitiFontStyle.DON_GRAFFITI && !isProSubscribed) {
                                onRequirePro()
                            } else {
                                flushPendingDebouncedSnapshots()
                                commitDiscreteSnapshot(currentConfig)
                                onUpdateConfig(config.copy(fontStyle = chosenFont))
                            }
                        }
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    // ---- E. Outline, 3D Block Depth, Drips, Shine & Gradient ----
                    SlidersAndEffects(
                        config = config,
                        onOutlineThicknessChange = {
                            if (pendingSliderPreSnapshot == null) {
                                pendingSliderPreSnapshot = currentConfig
                            }
                            onUpdateConfig(config.copy(outlineThickness = it))
                        },
                        onShadowDepthChange = {
                            if (pendingSliderPreSnapshot == null) {
                                pendingSliderPreSnapshot = currentConfig
                            }
                            onUpdateConfig(config.copy(shadowDepth = it))
                        },
                        onToggleDrips = {
                            flushPendingDebouncedSnapshots()
                            commitDiscreteSnapshot(currentConfig)
                            onUpdateConfig(config.copy(drips = !config.drips))
                        },
                        onToggleHighlights = {
                            flushPendingDebouncedSnapshots()
                            commitDiscreteSnapshot(currentConfig)
                            onUpdateConfig(config.copy(highlights = !config.highlights))
                        },
                        onToggleGradient = {
                            flushPendingDebouncedSnapshots()
                            commitDiscreteSnapshot(currentConfig)
                            onUpdateConfig(config.copy(isGradient = !config.isGradient))
                        }
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    // ---- F. Gemini AI Custom Graffiti Designer ----
                    GeminiGraffitiAiCard(
                        currentConfig = config,
                        onApplyDesign = { newConfig ->
                            flushPendingDebouncedSnapshots()
                            commitDiscreteSnapshot(currentConfig)
                            onUpdateConfig(newConfig)
                        },
                        onSwitchToDrawingCanvas = onSwitchToDrawingCanvas,
                        wallet = wallet,
                        isGeneratingCharacter = isGeneratingCharacter,
                        isGeneratingGraffiti4k = isGeneratingGraffiti4k,
                        lastGeneratedGraffiti4k = lastGeneratedGraffiti4k,
                        isExternalAiBusy = isExternalAiBusy,
                        onGenerateDesign = onGenerateGeminiDesign,
                        onSuggestTags = onSuggestGeminiTags,
                        onGenerateCustomCharacter = onGenerateCustomCharacter,
                        onGenerateGraffiti4k = onGenerateGraffiti4k,
                        onSaveGraffiti4kToBlackbook = onSaveGraffiti4kToBlackbook,
                        onRequirePro = onRequireAiUpgrade,
                        onReportAi = onReportAi,
                        modifier = Modifier.padding(vertical = 4.dp)
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    // ---- G. Save, Stickers & Print Controls Bar ----
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF191D2C)),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                width = 1.dp,
                                color = if (hasPaidAccess) Color(0xFF00DCFF) else Color(0xFFFFDC00),
                                shape = RoundedCornerShape(14.dp)
                            )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "STICKERS, PRINT & EXPORT",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Black,
                                    letterSpacing = 0.5.sp,
                                    color = Color.White
                                )

                                if (!hasPaidAccess) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = Icons.Default.Lock,
                                            contentDescription = "Locked",
                                            tint = Color(0xFFFFDC00),
                                            modifier = Modifier.size(12.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = "PAID ACCESS TO SAVE / PRINT",
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Black,
                                            color = Color(0xFFFFDC00)
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Button(
                                    onClick = onSaveRequested,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (hasPaidAccess) Color(0xFF00DCFF) else Color(0xFFFFDC00),
                                        contentColor = Color.Black
                                    ),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(44.dp)
                                        .testTag("btn_wildstyle_save_gallery")
                                ) {
                                    Icon(
                                        imageVector = if (hasPaidAccess) Icons.Default.Save else Icons.Default.Lock,
                                        contentDescription = null,
                                        tint = Color.Black,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (hasPaidAccess) "SAVE / STICKERS" else "SAVE / PRINT",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Black
                                    )
                                }

                                Button(
                                    onClick = onSaveBlackbookRequested,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFFFF50B4),
                                        contentColor = Color.White
                                    ),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(44.dp)
                                        .testTag("btn_wildstyle_save_blackbook")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Collections,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "BLACKBOOK",
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Black
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(8.dp))

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                OutlinedButton(
                                    onClick = onSavePdfRequested,
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFFDC00)),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("btn_wildstyle_pdf")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.PictureAsPdf,
                                        contentDescription = null,
                                        tint = Color(0xFFFFDC00),
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "PRINT POSTER PDF",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                OutlinedButton(
                                    onClick = onShareRequested,
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF00DCFF)),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("btn_wildstyle_share")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Share,
                                        contentDescription = null,
                                        tint = Color(0xFF00DCFF),
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "SHARE PIECE",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                }
                }
            }
        }
    }
}
