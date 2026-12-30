package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.TipsAndUpdates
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush as ComposeBrush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ai.AI_UNAVAILABLE_MESSAGE
import com.example.ai.AiReportSurface
import com.example.ai.GeminiCharacterStickerService
import com.example.ai.GeminiGraffitiDesign
import com.example.ai.GeminiGraffitiService
import com.example.model.GraffitiConfig
import com.example.model.UserWalletState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun GeminiGraffitiAiCard(
    currentConfig: GraffitiConfig,
    onApplyDesign: (GraffitiConfig) -> Unit,
    onSwitchToDrawingCanvas: () -> Unit,
    wallet: UserWalletState = UserWalletState(),
    isGeneratingCharacter: Boolean = false,
    isGeneratingGraffiti4k: Boolean = false,
    lastGeneratedGraffiti4k: Bitmap? = null,
    isExternalAiBusy: Boolean = false,
    onGenerateDesign: ((String, (GeminiGraffitiDesign?) -> Unit) -> Unit)? = null,
    onSuggestTags: ((String, (List<String>) -> Unit) -> Unit)? = null,
    onGenerateCustomCharacter: ((String, Boolean, (Boolean, String) -> Unit) -> Unit)? = null,
    onGenerateGraffiti4k: ((String, String, (Boolean, String) -> Unit) -> Unit)? = null,
    onSaveGraffiti4kToBlackbook: ((Bitmap, String) -> Unit)? = null,
    onRequirePro: (String) -> Unit = {},
    onReportAi: (AiReportSurface, String, String) -> Unit = { _, _, _ -> },
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current

    var userPrompt by remember { mutableStateOf("") }
    var custom4kTagInput by remember(currentConfig.text) { mutableStateOf(currentConfig.text) }
    var isGenerating by remember { mutableStateOf(false) }
    var lastGeneratedDesign by remember { mutableStateOf<GeminiGraffitiDesign?>(null) }
    var suggestedTags by remember { mutableStateOf<List<String>>(emptyList()) }
    var isGeneratingTags by remember { mutableStateOf(false) }
    var onSprayCan by remember { mutableStateOf(false) }
    var isLocalGeneratingCharacter by remember { mutableStateOf(false) }
    var isLocalGenerating4k by remember { mutableStateOf(false) }
    var local4kBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var characterStatus by remember { mutableStateOf<String?>(null) }
    var aiErrorStatus by remember { mutableStateOf<String?>(null) }
    var isExpanded by remember { mutableStateOf(false) }

    val effectiveGeneratingCharacter = isGeneratingCharacter || isLocalGeneratingCharacter
    val effectiveGenerating4k = isGeneratingGraffiti4k || isLocalGenerating4k
    val displayed4kBitmap = lastGeneratedGraffiti4k ?: local4kBitmap
    val isAnyAiBusy = isGenerating || isGeneratingTags || effectiveGeneratingCharacter || effectiveGenerating4k || isExternalAiBusy
    val outOfCreditsMsg = if (!wallet.hasPaidAccess && wallet.freeTokens <= 0) {
        "🔒 AI Studio requires a paid plan, AI Spray Can pack, or rewarded token."
    } else {
        "🔒 Out of AI Paint spray cans. Top up or activate BYOK."
    }
    fun hasAiQuota(): Boolean = com.example.model.canGenerateAi(wallet).allowed

    val quickConcepts = listOf(
        "☣️ Toxic Acid Drip" to "Toxic lime green acid drip burner with neon magenta halo and radioactive mist",
        "🚇 NYC Subway Steel" to "NYC subway train wholecar burner with chrome steel reflections and white outline",
        "🤖 Cyber Steampunk Mech" to "Cyberpunk robot mech tag with electric cyan wires and burnt rust 3D block",
        "🌌 Cosmic Zero-G" to "Galactic nebula stardust letters with purple cosmic void and astronaut mascot",
        "👑 Street King Crown" to "Old school 90s hip hop gold crown lettering with heavy 3D drop shadow",
        "🧴 Aerosol Can Crew" to "Dynamic street wildstyle with animated spray can character companion"
    )

    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF141724)),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
            .fillMaxWidth()
            .border(
                width = 1.5.dp,
                brush = ComposeBrush.horizontalGradient(
                    colors = listOf(Color(0xFF00DCFF), Color(0xFFFF50B4), Color(0xFFFFDC00))
                ),
                shape = RoundedCornerShape(12.dp)
            )
            .testTag("gemini_graffiti_ai_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = if (isExpanded) 10.dp else 6.dp)
        ) {
            // Compact collapsible/expandable tab header (tap bar or toggle button to expand/collapse)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { isExpanded = !isExpanded }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 6.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(24.dp)
                            .background(
                                ComposeBrush.linearGradient(
                                    listOf(Color(0xFF00DCFF), Color(0xFFFF50B4))
                                ),
                                shape = RoundedCornerShape(6.dp)
                            )
                    ) {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = null,
                            tint = Color.Black,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "GEMINI AI DESIGNER",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 0.4.sp,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = when {
                                !wallet.hasPaidAccess -> Color(0xFF331B26)
                                wallet.canUseByok -> Color(0xFF192A22)
                                wallet.aiCredits > 0 -> Color(0xFF232638)
                                else -> Color(0xFF331B26)
                            }
                        ),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.testTag("gemini_ai_credits_badge")
                    ) {
                        Text(
                            text = when {
                                !wallet.hasPaidAccess -> "🔒 LOCKED"
                                wallet.canUseByok -> "🔑 ∞ AI"
                                wallet.aiCredits > 0 -> "✨ ${wallet.aiCredits} AI"
                                else -> "🔒 0"
                            },
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.Black,
                            color = when {
                                !wallet.hasPaidAccess -> Color(0xFFFF50B4)
                                wallet.canUseByok -> Color(0xFF8CFF50)
                                wallet.aiCredits > 0 -> Color(0xFFFFDC00)
                                else -> Color(0xFFFF50B4)
                            },
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            onReportAi(
                                AiReportSurface.AI_DESIGNER,
                                userPrompt,
                                GeminiGraffitiService.MODEL
                            )
                        },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFF6B8A)),
                        shape = RoundedCornerShape(6.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                        modifier = Modifier
                            .height(24.dp)
                            .testTag("btn_report_gemini_ai")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Flag,
                            contentDescription = "Report AI",
                            tint = Color(0xFFFF6B8A),
                            modifier = Modifier.size(11.dp)
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xFF23283D))
                            .clickable { isExpanded = !isExpanded }
                            .padding(horizontal = 6.dp, vertical = 3.dp)
                            .testTag("toggle_gemini_ai_card")
                    ) {
                        Text(
                            text = if (isExpanded) "HIDE" else "OPEN",
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.Black,
                            color = Color(0xFF00DCFF)
                        )
                        Icon(
                            imageVector = if (isExpanded) Icons.Default.KeyboardArrowDown else Icons.Default.KeyboardArrowUp,
                            contentDescription = if (isExpanded) "Collapse Gemini AI tab" else "Expand Gemini AI tab",
                            tint = Color(0xFF00DCFF),
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }

            AnimatedVisibility(visible = isExpanded) {
                Column(modifier = Modifier.padding(top = 8.dp)) {
                    Text(
                        text = if (wallet.hasPaidAccess) {
                            "Smart Custom Graffiti Graphic & Character Generator"
                        } else {
                            "Paid plan or refill unlocks AI • Report free"
                        },
                        fontSize = 9.sp,
                        color = Color(0xFF00DCFF),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                    // Prompt input
                    OutlinedTextField(
                        value = userPrompt,
                        onValueChange = { userPrompt = it },
                        placeholder = {
                            Text(
                                text = "Describe your graffiti style (e.g. 'Toxic dragon on subway' or '90s NYC block')...",
                                color = Color(0xFF72798F),
                                fontSize = 11.sp
                            )
                        },
                        trailingIcon = {
                            if (userPrompt.isNotBlank()) {
                                IconButton(onClick = { userPrompt = "" }) {
                                    Icon(
                                        imageVector = Icons.Default.Clear,
                                        contentDescription = "Clear",
                                        tint = Color(0xFF72798F),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                        singleLine = false,
                        maxLines = 2,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = Color(0xFF00DCFF),
                            unfocusedBorderColor = Color(0xFF282D42),
                            cursorColor = Color(0xFF00DCFF)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .testTag("gemini_prompt_input")
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    // Quick Concept Chips
                    Text(
                        text = "QUICK AI CONCEPTS:",
                        fontSize = 8.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF8E95AA),
                        letterSpacing = 0.5.sp
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(quickConcepts) { (label, promptText) ->
                            FilterChip(
                                selected = userPrompt == promptText,
                                enabled = !isAnyAiBusy,
                                onClick = {
                                    if (isAnyAiBusy) return@FilterChip
                                    if (!hasAiQuota()) {
                                        onRequirePro(outOfCreditsMsg)
                                        return@FilterChip
                                    }
                                    userPrompt = promptText
                                    aiErrorStatus = null
                                    characterStatus = null
                                    // Auto generate when tapped
                                    if (onGenerateDesign != null) {
                                        isGenerating = true
                                        onGenerateDesign(promptText) { design ->
                                            isGenerating = false
                                            if (design != null) {
                                                lastGeneratedDesign = design
                                                onApplyDesign(design.toGraffitiConfig(currentConfig))
                                            } else {
                                                aiErrorStatus = AI_UNAVAILABLE_MESSAGE
                                            }
                                        }
                                    } else {
                                        scope.launch {
                                            isGenerating = true
                                            try {
                                                val result = GeminiGraffitiService.generateCustomGraffiti(promptText, currentConfig)
                                                result.onSuccess { design ->
                                                    lastGeneratedDesign = design
                                                    onApplyDesign(design.toGraffitiConfig(currentConfig))
                                                }.onFailure {
                                                    aiErrorStatus = AI_UNAVAILABLE_MESSAGE
                                                }
                                            } catch (e: CancellationException) {
                                                throw e
                                            } catch (_: Exception) {
                                                aiErrorStatus = AI_UNAVAILABLE_MESSAGE
                                            } finally {
                                                isGenerating = false
                                            }
                                        }
                                    }
                                },
                                label = { Text(label, fontSize = 9.sp, fontWeight = FontWeight.Bold) },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = Color(0xFF1B1E2E),
                                    labelColor = Color(0xFFCCD2E3),
                                    selectedContainerColor = Color(0xFF00DCFF),
                                    selectedLabelColor = Color.Black
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = !isAnyAiBusy,
                                    selected = userPrompt == promptText,
                                    borderColor = Color(0xFF2A2E44),
                                    selectedBorderColor = Color(0xFF00DCFF)
                                )
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Action buttons: Generate & Suggest Tags
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Button(
                            onClick = {
                                if (isAnyAiBusy) return@Button
                                focusManager.clearFocus()
                                if (!hasAiQuota()) {
                                    onRequirePro(outOfCreditsMsg)
                                    return@Button
                                }
                                val prompt = userPrompt.ifBlank { "Dynamic colorful street wildstyle with aerosol spray mist and character" }
                                aiErrorStatus = null
                                characterStatus = null
                                if (onGenerateDesign != null) {
                                    isGenerating = true
                                    onGenerateDesign(prompt) { design ->
                                        isGenerating = false
                                        if (design != null) {
                                            lastGeneratedDesign = design
                                            onApplyDesign(design.toGraffitiConfig(currentConfig))
                                        } else {
                                            aiErrorStatus = AI_UNAVAILABLE_MESSAGE
                                        }
                                    }
                                } else {
                                    scope.launch {
                                        isGenerating = true
                                        try {
                                            val result = GeminiGraffitiService.generateCustomGraffiti(prompt, currentConfig)
                                            result.onSuccess { design ->
                                                lastGeneratedDesign = design
                                                onApplyDesign(design.toGraffitiConfig(currentConfig))
                                            }.onFailure {
                                                aiErrorStatus = AI_UNAVAILABLE_MESSAGE
                                            }
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (_: Exception) {
                                            aiErrorStatus = AI_UNAVAILABLE_MESSAGE
                                        } finally {
                                            isGenerating = false
                                        }
                                    }
                                }
                            },
                            enabled = !isAnyAiBusy,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF00DCFF),
                                contentColor = Color.Black
                            ),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .weight(1.3f)
                                .height(40.dp)
                                .testTag("btn_gemini_generate")
                        ) {
                            if (isGenerating) {
                                CircularProgressIndicator(
                                    color = Color.Black,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("DESIGNING...", fontSize = 10.sp, fontWeight = FontWeight.Black)
                            } else {
                                Icon(
                                    imageVector = Icons.Default.AutoAwesome,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("AI GENERATE", fontSize = 10.sp, fontWeight = FontWeight.Black)
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                if (isAnyAiBusy) return@OutlinedButton
                                focusManager.clearFocus()
                                if (!hasAiQuota()) {
                                    onRequirePro(outOfCreditsMsg)
                                    return@OutlinedButton
                                }
                                val theme = userPrompt.ifBlank { "legendary street aerosol wildstyle" }
                                aiErrorStatus = null
                                characterStatus = null
                                if (onSuggestTags != null) {
                                    isGeneratingTags = true
                                    onSuggestTags(theme) { tags ->
                                        isGeneratingTags = false
                                        suggestedTags = tags
                                        if (tags.isEmpty()) {
                                            aiErrorStatus = AI_UNAVAILABLE_MESSAGE
                                        }
                                    }
                                } else {
                                    scope.launch {
                                        isGeneratingTags = true
                                        try {
                                            val result = GeminiGraffitiService.suggestGraffitiTags(theme)
                                            result.onSuccess { tags ->
                                                suggestedTags = tags
                                                if (tags.isEmpty()) {
                                                    aiErrorStatus = AI_UNAVAILABLE_MESSAGE
                                                }
                                            }.onFailure {
                                                aiErrorStatus = AI_UNAVAILABLE_MESSAGE
                                            }
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (_: Exception) {
                                            aiErrorStatus = AI_UNAVAILABLE_MESSAGE
                                        } finally {
                                            isGeneratingTags = false
                                        }
                                    }
                                }
                            },
                            enabled = !isAnyAiBusy,
                            shape = RoundedCornerShape(8.dp),
                            border = ButtonDefaults.outlinedButtonBorder.copy(
                                brush = ComposeBrush.horizontalGradient(
                                    listOf(Color(0xFFFF50B4), Color(0xFFFFDC00))
                                )
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(40.dp)
                                .testTag("btn_gemini_suggest_tags")
                        ) {
                            if (isGeneratingTags) {
                                CircularProgressIndicator(
                                    color = Color(0xFFFF50B4),
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(14.dp)
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Lightbulb,
                                    contentDescription = null,
                                    tint = Color(0xFFFFDC00),
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "AI TAGS",
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    // Dedicated 4K Gemini Custom Graffiti Request CTA (subscription & credit aware)
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF191D2E)),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, Color(0xFFFFDC00).copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "👑 4K GEMINI + MAGNIFIC CUSTOM AI",
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Black,
                                    letterSpacing = 0.4.sp,
                                    color = Color(0xFFFFDC00)
                                )
                                Text(
                                    text = wallet.tier.displayName,
                                    fontSize = 8.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF00DCFF)
                                )
                            }

                            Spacer(modifier = Modifier.height(6.dp))

                            OutlinedTextField(
                                value = custom4kTagInput,
                                onValueChange = { custom4kTagInput = it.take(24) },
                                label = { Text("Word / Tag to Paint in 4K", fontSize = 10.sp) },
                                singleLine = true,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White,
                                    focusedBorderColor = Color(0xFFFFDC00),
                                    unfocusedBorderColor = Color(0xFF2C3247),
                                    focusedLabelColor = Color(0xFFFFDC00),
                                    unfocusedLabelColor = Color(0xFF8E95AA)
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("input_gemini_4k_tag")
                            )

                            Spacer(modifier = Modifier.height(6.dp))

                            val cta4kLabel = when {
                                wallet.canUseByok -> "✨ GENERATE 4K GRAFFITI ART (🔑 BYOK ∞)"
                                hasAiQuota() -> "✨ GENERATE 4K GRAFFITI ART (1 AI • ${wallet.aiCredits} LEFT)"
                                else -> "🔒 UNLOCK 4K GEMINI GRAFFITI ART"
                            }

                            Button(
                                onClick = {
                                    if (isAnyAiBusy) return@Button
                                    focusManager.clearFocus()
                                    if (!hasAiQuota()) {
                                        onRequirePro(outOfCreditsMsg)
                                        return@Button
                                    }
                                    val reqTag = custom4kTagInput.trim().ifBlank { currentConfig.text }
                                    val reqPrompt = userPrompt.trim().ifBlank {
                                        "Custom ultra-sharp 4K graffiti artwork with crisp outlines, rich color depth, and custom background"
                                    }
                                    aiErrorStatus = null
                                    characterStatus = null
                                    if (onGenerateGraffiti4k != null) {
                                        onGenerateGraffiti4k(reqPrompt, reqTag) { ok, msg ->
                                            characterStatus = if (ok) msg else AI_UNAVAILABLE_MESSAGE
                                        }
                                    } else {
                                        scope.launch {
                                            isLocalGenerating4k = true
                                            try {
                                                val res = GeminiCharacterStickerService.generateGraffitiArt4k(
                                                    prompt = reqPrompt,
                                                    tagText = reqTag
                                                )
                                                res.onSuccess { bmp ->
                                                    local4kBitmap = bmp
                                                    characterStatus = "🎨 4K Gemini Graffiti artwork generated!"
                                                }.onFailure {
                                                    aiErrorStatus = AI_UNAVAILABLE_MESSAGE
                                                }
                                            } catch (e: CancellationException) {
                                                throw e
                                            } catch (_: Exception) {
                                                aiErrorStatus = AI_UNAVAILABLE_MESSAGE
                                            } finally {
                                                isLocalGenerating4k = false
                                            }
                                        }
                                    }
                                },
                                enabled = !isAnyAiBusy,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFFFFDC00),
                                    contentColor = Color.Black
                                ),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(44.dp)
                                    .testTag("btn_gemini_generate_4k")
                            ) {
                                if (effectiveGenerating4k) {
                                    CircularProgressIndicator(
                                        color = Color.Black,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("GENERATING 4K ART...", fontSize = 10.sp, fontWeight = FontWeight.Black)
                                } else {
                                    Text(
                                        text = cta4kLabel,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Black,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            displayed4kBitmap?.let { bmp4k ->
                                Spacer(modifier = Modifier.height(8.dp))
                                Image(
                                    bitmap = bmp4k.asImageBitmap(),
                                    contentDescription = "4K Gemini Graffiti Output",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(16f / 9f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .border(1.dp, Color(0xFF00DCFF), RoundedCornerShape(8.dp))
                                        .testTag("img_gemini_4k_preview")
                                )
                                if (onSaveGraffiti4kToBlackbook != null) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    OutlinedButton(
                                        onClick = {
                                            onSaveGraffiti4kToBlackbook(
                                                bmp4k,
                                                custom4kTagInput.trim().ifBlank { currentConfig.text }
                                            )
                                        },
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF8CFF50)),
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(34.dp)
                                            .testTag("btn_save_4k_blackbook")
                                    ) {
                                        Text(
                                            text = "SAVE 4K ART TO BLACKBOOK",
                                            fontSize = 9.5.sp,
                                            fontWeight = FontWeight.Black
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    // Custom AI Character Sticker Generator row ("🧴 On Spray Can" + "🎭 CREATE CHARACTER STICKER")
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
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = Color(0xFFFFDC00).copy(alpha = 0.22f),
                                selectedLabelColor = Color(0xFFFFDC00),
                                containerColor = Color(0xFF1B1E2E),
                                labelColor = Color(0xFFCCD2E3)
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = onSprayCan,
                                borderColor = Color(0xFF2A2E44),
                                selectedBorderColor = Color(0xFFFFDC00)
                            ),
                            modifier = Modifier.testTag("toggle_gemini_on_spray_can")
                        )

                        Button(
                            onClick = {
                                if (isAnyAiBusy) return@Button
                                focusManager.clearFocus()
                                if (!hasAiQuota()) {
                                    onRequirePro(outOfCreditsMsg)
                                    return@Button
                                }
                                val charPrompt = userPrompt.ifBlank { "Cartoon graffiti rifle bullet character with legs wearing a red bandana" }
                                aiErrorStatus = null
                                characterStatus = null
                                if (onGenerateCustomCharacter != null) {
                                    onGenerateCustomCharacter(charPrompt, onSprayCan) { ok, msg ->
                                        characterStatus = if (ok) msg else AI_UNAVAILABLE_MESSAGE
                                    }
                                } else {
                                    scope.launch {
                                        isLocalGeneratingCharacter = true
                                        try {
                                            val res = GeminiCharacterStickerService.generateCharacterSticker(charPrompt, onSprayCan)
                                            res.onSuccess {
                                                characterStatus = "Character sticker generated!"
                                            }.onFailure {
                                                characterStatus = AI_UNAVAILABLE_MESSAGE
                                            }
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (_: Exception) {
                                            characterStatus = AI_UNAVAILABLE_MESSAGE
                                        } finally {
                                            isLocalGeneratingCharacter = false
                                        }
                                    }
                                }
                            },
                            enabled = !isAnyAiBusy,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFFFF50B4),
                                contentColor = Color.White
                            ),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(40.dp)
                                .testTag("btn_gemini_create_character")
                        ) {
                            if (effectiveGeneratingCharacter) {
                                CircularProgressIndicator(
                                    color = Color.White,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("CREATING...", fontSize = 9.5.sp, fontWeight = FontWeight.Black)
                            } else {
                                Text(
                                    text = "🎭 CREATE CHARACTER STICKER",
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Black,
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    if (!aiErrorStatus.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = aiErrorStatus.orEmpty(),
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFFF6B8A),
                            modifier = Modifier.testTag("gemini_ai_error_banner")
                        )
                    }

                    if (!characterStatus.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        val isError = characterStatus == AI_UNAVAILABLE_MESSAGE
                        Text(
                            text = characterStatus.orEmpty(),
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isError) Color(0xFFFF6B8A) else Color(0xFF00DCFF)
                        )
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    OutlinedButton(
                        onClick = {
                            onReportAi(
                                AiReportSurface.CUSTOM_CHARACTER_STICKER,
                                userPrompt,
                                GeminiCharacterStickerService.MODEL_NAME
                            )
                        },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFF6B8A)),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(32.dp)
                            .testTag("btn_report_character_sticker")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Flag,
                            contentDescription = "Report Character / AI",
                            tint = Color(0xFFFF6B8A),
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Report Character / AI",
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    // Suggested Tags Row
                    if (suggestedTags.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "AI SUGGESTED TAG ALIASES (TAP TO APPLY):",
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFFFDC00)
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            items(suggestedTags) { tag ->
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = Color(0xFF222638)),
                                    shape = RoundedCornerShape(6.dp),
                                    modifier = Modifier
                                        .clickable {
                                            onApplyDesign(currentConfig.copy(text = tag))
                                        }
                                        .border(1.dp, Color(0xFFFF50B4), RoundedCornerShape(6.dp))
                                ) {
                                    Text(
                                        text = tag,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Black,
                                        color = Color.White,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Generated Concept Feedback & Canvas Bridge
                    lastGeneratedDesign?.let { design ->
                        Spacer(modifier = Modifier.height(10.dp))
                        Card(
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF1E2235)),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, Color(0xFF333A52), RoundedCornerShape(8.dp))
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "🎨 ${design.styleTitle}",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Black,
                                        color = Color(0xFF00DCFF)
                                    )
                                    Text(
                                        text = "Tag: ${design.tagText}",
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFFFF50B4)
                                    )
                                }

                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = design.description,
                                    fontSize = 9.5.sp,
                                    color = Color(0xFFD6DBEC)
                                )

                                Spacer(modifier = Modifier.height(4.dp))
                                Row(verticalAlignment = Alignment.Top) {
                                    Icon(
                                        imageVector = Icons.Default.TipsAndUpdates,
                                        contentDescription = null,
                                        tint = Color(0xFFFFDC00),
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "Pro Tip: ${design.artistAdvice}",
                                        fontSize = 9.sp,
                                        color = Color(0xFFFFDC00)
                                    )
                                }

                                Spacer(modifier = Modifier.height(8.dp))

                                // Direct Bridge to Freehand Canvas with Spray/Chisel/Drip
                                Button(
                                    onClick = onSwitchToDrawingCanvas,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFFFF50B4),
                                        contentColor = Color.White
                                    ),
                                    shape = RoundedCornerShape(6.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(34.dp)
                                        .testTag("btn_bridge_to_freehand_canvas")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Brush,
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "PAINT OVER IN FREEHAND CANVAS (SPRAY / CHISEL / DRIP)",
                                        fontSize = 8.5.sp,
                                        fontWeight = FontWeight.Black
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
