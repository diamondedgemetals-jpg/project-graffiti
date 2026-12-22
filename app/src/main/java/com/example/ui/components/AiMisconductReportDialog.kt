package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.example.ai.AiMisconductReport
import com.example.ai.AiMisconductReportService
import com.example.ai.AiReportCategory
import com.example.ai.AiReportSurface
import kotlinx.coroutines.launch
import java.util.UUID

@Composable
fun AiMisconductReportDialog(
    surface: AiReportSurface,
    promptExcerpt: String = "",
    modelName: String = "",
    enforceSecureFlag: Boolean = true,
    onSubmitOverride: (suspend (AiMisconductReport) -> Result<String>)? = null,
    onDismiss: () -> Unit,
    onReportSubmitted: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Per-session UUID reused across retries to guarantee idempotent Firestore writes
    val sessionReportId = remember { UUID.randomUUID().toString() }

    var selectedCategory by remember { mutableStateOf(AiReportCategory.HATE_OR_HARASSMENT) }
    var details by remember { mutableStateOf("") }
    var isSubmitting by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var submittedReportId by remember { mutableStateOf<String?>(null) }

    val cleanedPromptPreview = remember(promptExcerpt) {
        promptExcerpt.trim().take(AiMisconductReportService.MAX_PROMPT_EXCERPT_LENGTH)
    }

    Dialog(
        onDismissRequest = { if (!isSubmitting) onDismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            securePolicy = if (enforceSecureFlag) SecureFlagPolicy.SecureOn else SecureFlagPolicy.SecureOff,
            dismissOnBackPress = !isSubmitting,
            dismissOnClickOutside = !isSubmitting
        )
    ) {
        BoxWithConstraints(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .imePadding()
        ) {
            val dialogWidth = if (maxWidth >= 600.dp) 520.dp else maxWidth * 0.92f
            val maxDialogHeight = (maxHeight * 0.9f).coerceAtLeast(360.dp)

            Surface(
                color = Color(0xFF141724),
                shape = RoundedCornerShape(18.dp),
                shadowElevation = 16.dp,
                modifier = Modifier
                    .width(dialogWidth)
                    .heightIn(max = maxDialogHeight)
                    .border(1.5.dp, Color(0xFFFF50B4), RoundedCornerShape(18.dp))
                    .testTag("dialog_ai_misconduct_report")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                ) {
                    // Header
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xFFFF50B4).copy(alpha = 0.2f))
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Flag,
                                    contentDescription = null,
                                    tint = Color(0xFFFF50B4),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "REPORT AI CONTENT",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Black,
                                    letterSpacing = 0.6.sp,
                                    color = Color.White
                                )
                                Text(
                                    text = surface.displayLabel,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF00DCFF),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        IconButton(
                            onClick = onDismiss,
                            enabled = !isSubmitting,
                            modifier = Modifier
                                .size(30.dp)
                                .testTag("btn_close_ai_report")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close",
                                tint = Color(0xFF8E95AA)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Scrollable Body
                    Column(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                    ) {
                        Text(
                            text = "Report offensive, harmful, or inappropriate AI output or prompts directly to our safety review queue. Reporting is always free and requires no account.",
                            fontSize = 11.sp,
                            color = Color(0xFFB5BAC9),
                            lineHeight = 15.sp
                        )

                        if (cleanedPromptPreview.isNotBlank()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Card(
                                colors = CardDefaults.cardColors(containerColor = Color(0xFF10131E)),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.dp, Color(0xFF282E42), RoundedCornerShape(8.dp))
                            ) {
                                Column(modifier = Modifier.padding(8.dp)) {
                                    Text(
                                        text = "CONTEXT PROMPT EXCERPT",
                                        fontSize = 8.5.sp,
                                        fontWeight = FontWeight.Black,
                                        color = Color(0xFF8E95AA)
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = cleanedPromptPreview,
                                        fontSize = 10.sp,
                                        color = Color(0xFFD6DBEC),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        Text(
                            text = "REASON FOR REPORT",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 0.5.sp,
                            color = Color(0xFFFFDC00)
                        )
                        Spacer(modifier = Modifier.height(6.dp))

                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            AiReportCategory.entries.forEach { category ->
                                val isSelected = selectedCategory == category
                                val isInteractive = !isSubmitting && submittedReportId == null
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (isSelected) Color(0xFF22273D) else Color(0xFF10131E))
                                        .border(
                                            width = 1.dp,
                                            color = if (isSelected) Color(0xFFFF50B4) else Color(0xFF252A3D),
                                            shape = RoundedCornerShape(8.dp)
                                        )
                                        .clickable(enabled = isInteractive) {
                                            selectedCategory = category
                                            errorMessage = null
                                        }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                        .testTag("report_category_${category.wireId}")
                                ) {
                                    RadioButton(
                                        selected = isSelected,
                                        onClick = null,
                                        enabled = isInteractive,
                                        colors = RadioButtonDefaults.colors(
                                            selectedColor = Color(0xFFFF50B4),
                                            unselectedColor = Color(0xFF7E8498)
                                        ),
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = category.displayLabel,
                                        fontSize = 11.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                        color = if (isSelected) Color.White else Color(0xFFCCD2E3)
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (selectedCategory == AiReportCategory.OTHER) {
                                    "ADDITIONAL DETAILS (REQUIRED FOR OTHER)"
                                } else {
                                    "ADDITIONAL DETAILS (OPTIONAL)"
                                },
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Black,
                                color = Color(0xFF8E95AA)
                            )
                            Text(
                                text = "${details.length}/${AiMisconductReportService.MAX_DETAILS_LENGTH}",
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (details.length >= AiMisconductReportService.MAX_DETAILS_LENGTH) {
                                    Color(0xFFFFDC00)
                                } else {
                                    Color(0xFF8E95AA)
                                }
                            )
                        }

                        Spacer(modifier = Modifier.height(4.dp))

                        OutlinedTextField(
                            value = details,
                            onValueChange = { next ->
                                if (next.length <= AiMisconductReportService.MAX_DETAILS_LENGTH) {
                                    details = next
                                } else {
                                    details = next.take(AiMisconductReportService.MAX_DETAILS_LENGTH)
                                }
                                errorMessage = null
                            },
                            enabled = !isSubmitting && submittedReportId == null,
                            placeholder = {
                                Text(
                                    text = "Describe what was offensive or inappropriate (do not include personal info or API keys)...",
                                    fontSize = 11.sp,
                                    color = Color(0xFF6B7286)
                                )
                            },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color(0xFFE2E6F0),
                                disabledTextColor = Color(0xFF8E95AA),
                                focusedBorderColor = Color(0xFFFF50B4),
                                unfocusedBorderColor = Color(0xFF2E354B),
                                focusedContainerColor = Color(0xFF10131E),
                                unfocusedContainerColor = Color(0xFF10131E)
                            ),
                            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
                            minLines = 3,
                            maxLines = 5,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 64.dp)
                                .testTag("input_report_details")
                        )

                        errorMessage?.let { err ->
                            Spacer(modifier = Modifier.height(8.dp))
                            Card(
                                colors = CardDefaults.cardColors(containerColor = Color(0xFF2B1520)),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.dp, Color(0xFFFF6B8A), RoundedCornerShape(8.dp))
                                    .testTag("ai_report_error_banner")
                            ) {
                                Text(
                                    text = err,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFFFFB3C4),
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }

                        submittedReportId?.let { refId ->
                            Spacer(modifier = Modifier.height(8.dp))
                            Card(
                                colors = CardDefaults.cardColors(containerColor = Color(0xFF13261E)),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.dp, Color(0xFF8CFF50), RoundedCornerShape(8.dp))
                                    .testTag("ai_report_success_banner")
                            ) {
                                Text(
                                    text = "Thank you. Your AI safety report was submitted (Ref: ${refId.take(8)}). Our team will review this report.",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFFC8FFAD),
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // Action Buttons
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedButton(
                            onClick = onDismiss,
                            enabled = !isSubmitting,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFB0B7CD)),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .testTag("btn_cancel_ai_report")
                        ) {
                            Text(
                                text = if (submittedReportId != null) "Close" else "Cancel",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        if (submittedReportId == null) {
                            Button(
                                onClick = {
                                    if (isSubmitting) return@Button
                                    val trimmedDetails = details.trim()
                                    if (selectedCategory == AiReportCategory.OTHER &&
                                        trimmedDetails.length < AiMisconductReportService.OTHER_MIN_DETAILS_LENGTH
                                    ) {
                                        errorMessage = "Please enter at least ${AiMisconductReportService.OTHER_MIN_DETAILS_LENGTH} characters explaining the issue."
                                        return@Button
                                    }

                                    errorMessage = null
                                    isSubmitting = true
                                    val report = AiMisconductReport(
                                        reportId = sessionReportId,
                                        surface = surface,
                                        category = selectedCategory,
                                        details = trimmedDetails,
                                        promptExcerpt = cleanedPromptPreview,
                                        modelName = modelName
                                    )
                                    scope.launch {
                                        val result = if (onSubmitOverride != null) {
                                            onSubmitOverride(report)
                                        } else {
                                            AiMisconductReportService.submitReport(context, report)
                                        }
                                        isSubmitting = false
                                        result.fold(
                                            onSuccess = { refId ->
                                                submittedReportId = refId
                                                onReportSubmitted(refId)
                                            },
                                            onFailure = { err ->
                                                errorMessage = err.localizedMessage
                                                    ?: "Failed to submit report. Please try again."
                                            }
                                        )
                                    }
                                },
                                enabled = !isSubmitting,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFFFF50B4),
                                    contentColor = Color.White
                                ),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .weight(1.3f)
                                    .height(44.dp)
                                    .testTag("btn_submit_ai_report")
                            ) {
                                if (isSubmitting) {
                                    CircularProgressIndicator(
                                        color = Color.White,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "SUBMITTING...",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Black
                                    )
                                } else {
                                    Text(
                                        text = "SUBMIT REPORT",
                                        fontSize = 11.5.sp,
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
