package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Style
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.SecureFlagPolicy
import com.example.engine.StickerFormat
import com.example.engine.StickerSheetLayout

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportBottomSheet(
    onDismiss: () -> Unit,
    onSaveToGallery: (isTransparent: Boolean) -> Unit,
    onSaveDieCutSticker: () -> Unit = {},
    onSaveStickerFormat: (StickerFormat) -> Unit = { _ -> onSaveDieCutSticker() },
    onPrintStickerSheetPdf: (StickerFormat) -> Unit = {},
    onSaveToPdf: () -> Unit,
    onShare: (isTransparent: Boolean) -> Unit,
    onSharePdf: () -> Unit,
    onShareStickerFormat: (StickerFormat) -> Unit = { _ -> onShare(true) },
    onSaveToBlackbook: () -> Unit,
    onRequirePro: () -> Unit = {},
    isProSubscribed: Boolean = false,
    hasPaidAccess: Boolean = isProSubscribed,
    enforceSecureFlag: Boolean = !hasPaidAccess,
    wallet: com.example.model.UserWalletState? = null,
    freeSavesUsed: Int = 0,
    onSaveStickerSheetLayoutPdf: (StickerFormat, StickerSheetLayout, String) -> Unit = { fmt, _, _ -> onPrintStickerSheetPdf(fmt) },
    onPrintDirect: (StickerFormat, StickerSheetLayout, String) -> Unit = { fmt, _, _ -> onPrintStickerSheetPdf(fmt) },
    onSaveStickerFormatWithLabel: (StickerFormat, String) -> Unit = { fmt, _ -> onSaveStickerFormat(fmt) },
    onShareStickerFormatWithLabel: (StickerFormat, String) -> Unit = { fmt, _ -> onShareStickerFormat(fmt) },
    onShareStickerSheetPdf: (StickerFormat, StickerSheetLayout, String) -> Unit = { _, _, _ -> onSharePdf() },
    isFreehandMode: Boolean = false,
    modifier: Modifier = Modifier
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedStickerFormat by remember { mutableStateOf(StickerFormat.CLEAR_VINYL) }
    var selectedLayout by remember { mutableStateOf(StickerSheetLayout.UP_6) }
    var customLabel by remember { mutableStateOf("") }
    val effectivePaidAccess = hasPaidAccess && (wallet?.hasPaidAccess ?: true)
    val canExport = effectivePaidAccess
    val isSecureMode = enforceSecureFlag || !effectivePaidAccess
    val supportsCustomLabel = selectedStickerFormat == StickerFormat.HELLO_MY_NAME_IS ||
        selectedStickerFormat == StickerFormat.THERMAL_LABEL ||
        selectedStickerFormat == StickerFormat.BUMPER_SLAP ||
        selectedStickerFormat == StickerFormat.CIRCLE_BADGE

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFF161822),
        dragHandle = null,
        properties = ModalBottomSheetProperties(
            securePolicy = if (isSecureMode) SecureFlagPolicy.SecureOn else SecureFlagPolicy.SecureOff
        ),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(20.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp)
            ) {
                Text(
                    text = "EXPORT, STICKERS & PRINT",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.sp,
                    color = Color.White
                )

                if (canExport) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF00DCFF)),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = if (isProSubscribed) "PRO VIP • CLEAN HD" else "PAID ACCESS • CLEAN HD",
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Black,
                            color = Color.Black,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                } else {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0xFFFFDC00)),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = "PAID ACCESS TO SAVE / PRINT",
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.Black,
                            color = Color.Black,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            // Sticker Format Picker
            Text(
                text = "STICKER PRINT & CUT FORMATS (${StickerFormat.values().size} OPTIONS)",
                fontSize = 10.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 0.8.sp,
                color = Color(0xFFFACC15)
            )
            Spacer(modifier = Modifier.height(6.dp))
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 2.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(StickerFormat.values()) { format ->
                    val isSelected = selectedStickerFormat == format
                    FilterChip(
                        selected = isSelected,
                        onClick = { selectedStickerFormat = format },
                        label = {
                            Text(
                                text = format.displayName,
                                fontSize = 10.5.sp,
                                fontWeight = if (isSelected) FontWeight.Black else FontWeight.Bold
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Color(0xFFFACC15).copy(alpha = 0.22f),
                            selectedLabelColor = Color(0xFFFACC15),
                            containerColor = Color(0xFF1E212E),
                            labelColor = Color(0xFFCBD5E1)
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = isSelected,
                            borderColor = Color(0xFF2C3042),
                            selectedBorderColor = Color(0xFFFACC15)
                        ),
                        modifier = Modifier.testTag("sticker_format_${format.id}")
                    )
                }
            }
            Text(
                text = selectedStickerFormat.specLabel,
                fontSize = 10.sp,
                color = Color(0xFF94A3B8),
                modifier = Modifier.padding(top = 4.dp, bottom = 8.dp)
            )

            if (supportsCustomLabel) {
                OutlinedTextField(
                    value = customLabel,
                    onValueChange = { if (it.length <= 48) customLabel = it },
                    label = {
                        Text(
                            text = "Custom Label / Name",
                            fontSize = 11.sp
                        )
                    },
                    placeholder = {
                        Text(
                            text = "e.g. KINGZ 2026",
                            fontSize = 12.sp,
                            color = Color(0xFF64748B)
                        )
                    },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = Color(0xFFFACC15),
                        unfocusedBorderColor = Color(0xFF2C3042),
                        focusedLabelColor = Color(0xFFFACC15),
                        unfocusedLabelColor = Color(0xFF94A3B8),
                        cursorColor = Color(0xFFFACC15),
                        focusedContainerColor = Color(0xFF1E212E),
                        unfocusedContainerColor = Color(0xFF1E212E)
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp)
                        .testTag("input_sticker_custom_label")
                )
            }

            // Sticker Sheet Layout Picker (1-Up .. 12-Up)
            Text(
                text = "STICKER SHEET LAYOUT (${StickerSheetLayout.values().size} OPTIONS)",
                fontSize = 10.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 0.8.sp,
                color = Color(0xFF00FFB4)
            )
            Spacer(modifier = Modifier.height(6.dp))
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 2.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp)
            ) {
                items(StickerSheetLayout.values()) { layout ->
                    val isSelected = selectedLayout == layout
                    FilterChip(
                        selected = isSelected,
                        onClick = { selectedLayout = layout },
                        label = {
                            Text(
                                text = layout.label,
                                fontSize = 10.5.sp,
                                fontWeight = if (isSelected) FontWeight.Black else FontWeight.Bold
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Color(0xFF00FFB4).copy(alpha = 0.22f),
                            selectedLabelColor = Color(0xFF00FFB4),
                            containerColor = Color(0xFF1E212E),
                            labelColor = Color(0xFFCBD5E1)
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = isSelected,
                            borderColor = Color(0xFF2C3042),
                            selectedBorderColor = Color(0xFF00FFB4)
                        ),
                        modifier = Modifier.testTag("sheet_layout_${layout.name}")
                    )
                }
            }

            // Save Selected Sticker Format (Paid Access Gated)
            ExportOptionCard(
                title = "Save ${selectedStickerFormat.displayName} Sticker (PNG)",
                subtitle = if (canExport) {
                    "High-res transparent ${selectedStickerFormat.displayName} sticker saved to Gallery"
                } else {
                    "Requires any paid purchase (VIP plan or AI Spray Can pack) to save stickers"
                },
                icon = Icons.Default.Style,
                accentColor = Color(0xFFFACC15),
                badgeText = if (canExport) "CLEAN PRO" else "PAID ACCESS",
                badgeColor = if (canExport) Color(0xFF00DCFF) else Color(0xFFFFDC00),
                isLocked = !canExport,
                onClick = {
                    if (canExport) {
                        onSaveStickerFormatWithLabel(selectedStickerFormat, customLabel)
                    } else {
                        onRequirePro()
                    }
                    onDismiss()
                },
                testTag = "export_save_diecut_sticker"
            )

            Spacer(modifier = Modifier.height(10.dp))

            // Direct Android Print (Wi-Fi / Thermal Printer - Paid Access Gated)
            ExportOptionCard(
                title = "Print Directly (Wi-Fi / Thermal Printer)",
                subtitle = if (canExport) {
                    "Send ${selectedLayout.label} ${selectedStickerFormat.displayName} sheet straight to Android Print"
                } else {
                    "Requires any paid purchase (VIP plan or AI Spray Can pack) to print directly"
                },
                icon = Icons.Default.Print,
                accentColor = Color(0xFF00FFB4),
                badgeText = if (canExport) "DIRECT PRINT" else "PAID ACCESS",
                badgeColor = if (canExport) Color(0xFF00FFB4) else Color(0xFFFFDC00),
                isLocked = !canExport,
                onClick = {
                    if (canExport) {
                        onPrintDirect(selectedStickerFormat, selectedLayout, customLabel)
                    } else {
                        onRequirePro()
                    }
                    onDismiss()
                },
                testTag = "export_print_direct"
            )

            Spacer(modifier = Modifier.height(10.dp))

            // Save Multi-Layout Sticker Sheet PDF (Paid Access Gated)
            ExportOptionCard(
                title = "Print ${selectedLayout.label} Sticker Sheet (A4 PDF)",
                subtitle = if (canExport) {
                    "Printable A4 ${selectedLayout.label} (${selectedLayout.count} stickers) kiss-cut sheet with cut guides in Downloads"
                } else {
                    "Requires any paid purchase (VIP plan or AI Spray Can pack) to print sticker sheets"
                },
                icon = Icons.Default.PictureAsPdf,
                accentColor = Color(0xFFFF8C00),
                badgeText = if (canExport) "PRINT READY" else "PAID ACCESS",
                badgeColor = if (canExport) Color(0xFF00FFB4) else Color(0xFFFFDC00),
                isLocked = !canExport,
                onClick = {
                    if (canExport) {
                        onSaveStickerSheetLayoutPdf(selectedStickerFormat, selectedLayout, customLabel)
                    } else {
                        onRequirePro()
                    }
                    onDismiss()
                },
                testTag = "export_print_sticker_sheet"
            )

            Spacer(modifier = Modifier.height(10.dp))

            // Share Sticker Sheet PDF (Paid Access Gated)
            ExportOptionCard(
                title = "Share Sticker Sheet PDF",
                subtitle = if (canExport) {
                    "Share ${selectedLayout.label} A4 ${selectedStickerFormat.displayName} PDF via AirPrint, email, or files"
                } else {
                    "Requires any paid purchase (VIP plan or AI Spray Can pack) to share sticker sheet PDFs"
                },
                icon = Icons.Default.Share,
                accentColor = Color(0xFF38BDF8),
                badgeText = if (canExport) "PDF SHARE" else "PAID ACCESS",
                badgeColor = if (canExport) Color(0xFF00DCFF) else Color(0xFFFFDC00),
                isLocked = !canExport,
                onClick = {
                    if (canExport) {
                        onShareStickerSheetPdf(selectedStickerFormat, selectedLayout, customLabel)
                    } else {
                        onRequirePro()
                    }
                    onDismiss()
                },
                testTag = "export_share_sticker_sheet_pdf"
            )

            Spacer(modifier = Modifier.height(10.dp))

            // Share Selected Sticker Format PNG (Paid Access Gated)
            ExportOptionCard(
                title = "Share ${selectedStickerFormat.displayName} Sticker (PNG)",
                subtitle = if (canExport) {
                    "Share transparent ${selectedStickerFormat.displayName} PNG via native Share Sheet"
                } else {
                    "Requires any paid purchase (VIP plan or AI Spray Can pack) to share stickers"
                },
                icon = Icons.Default.Share,
                accentColor = Color(0xFF00E5FF),
                badgeText = if (canExport) "CLEAN PRO" else "PAID ACCESS",
                badgeColor = if (canExport) Color(0xFF00DCFF) else Color(0xFFFFDC00),
                isLocked = !canExport,
                onClick = {
                    if (canExport) {
                        onShareStickerFormatWithLabel(selectedStickerFormat, customLabel)
                    } else {
                        onRequirePro()
                    }
                    onDismiss()
                },
                testTag = "export_share_sticker_format"
            )

            Spacer(modifier = Modifier.height(10.dp))

            if (!isFreehandMode) {
                // PDF Option (Printable street art poster PDF - Paid Access Gated)
                ExportOptionCard(
                    title = "Print & Download PDF Poster",
                    subtitle = if (canExport) {
                        "A4 printable street art poster PDF with specs (Clean Pro • No Watermark)"
                    } else {
                        "Requires any paid purchase (VIP plan or AI Spray Can pack) to print A4 posters"
                    },
                    icon = Icons.Default.PictureAsPdf,
                    accentColor = Color(0xFFFFDC00),
                    badgeText = if (canExport) "CLEAN PRO" else "PAID ACCESS",
                    badgeColor = if (canExport) Color(0xFF00DCFF) else Color(0xFFFFDC00),
                    isLocked = !canExport,
                    onClick = {
                        if (canExport) {
                            onSaveToPdf()
                        } else {
                            onRequirePro()
                        }
                        onDismiss()
                    },
                    testTag = "export_save_pdf"
                )

                Spacer(modifier = Modifier.height(10.dp))
            }

            // Option 1: Save standard with wall background (Paid Access Gated)
            ExportOptionCard(
                title = "Save to Gallery (With Wall)",
                subtitle = if (canExport) {
                    "High-res PNG with wall background (Clean Pro • No Watermark)"
                } else {
                    "Requires any paid purchase (VIP plan or AI Spray Can pack) to save high-res artwork"
                },
                icon = Icons.Default.SaveAlt,
                accentColor = Color(0xFF00DCFF),
                badgeText = if (canExport) "CLEAN PRO" else "PAID ACCESS",
                badgeColor = if (canExport) Color(0xFF00DCFF) else Color(0xFFFFDC00),
                isLocked = !canExport,
                onClick = {
                    if (canExport) {
                        onSaveToGallery(false)
                    } else {
                        onRequirePro()
                    }
                    onDismiss()
                },
                testTag = "export_save_wall"
            )

            Spacer(modifier = Modifier.height(10.dp))

            // Option 2: Save transparent sticker PNG (Paid Access Gated)
            ExportOptionCard(
                title = "Save Transparent Cutout PNG",
                subtitle = if (canExport) {
                    "Cutout graffiti artwork with no background, perfect for custom printing (Clean Pro)"
                } else {
                    "Requires any paid purchase (VIP plan or AI Spray Can pack) to save transparent PNGs"
                },
                icon = Icons.Default.Image,
                accentColor = Color(0xFFFF50B4),
                badgeText = if (canExport) "CLEAN PRO" else "PAID ACCESS",
                badgeColor = if (canExport) Color(0xFF00DCFF) else Color(0xFFFFDC00),
                isLocked = !canExport,
                onClick = {
                    if (canExport) {
                        onSaveToGallery(true)
                    } else {
                        onRequirePro()
                    }
                    onDismiss()
                },
                testTag = "export_save_transparent"
            )

            Spacer(modifier = Modifier.height(10.dp))

            if (!isFreehandMode) {
                // Option 3: Share PDF Poster via native Share Sheet (Paid Access Gated)
                ExportOptionCard(
                    title = "Share / AirPrint PDF Poster",
                    subtitle = if (canExport) {
                        "Send printable PDF directly to printers, messages, or cloud"
                    } else {
                        "Requires any paid purchase (VIP plan or AI Spray Can pack) to share or print PDFs"
                    },
                    icon = Icons.Default.Share,
                    accentColor = Color(0xFF00FFB4),
                    badgeText = if (canExport) "CLEAN PRO" else "PAID ACCESS",
                    badgeColor = if (canExport) Color(0xFF00DCFF) else Color(0xFFFFDC00),
                    isLocked = !canExport,
                    onClick = {
                        if (canExport) {
                            onSharePdf()
                        } else {
                            onRequirePro()
                        }
                        onDismiss()
                    },
                    testTag = "export_share_pdf"
                )

                Spacer(modifier = Modifier.height(10.dp))
            }

            // Option 4: Share Image via native Share Sheet (Paid Access Gated)
            ExportOptionCard(
                title = "Share Image (Native Share Sheet)",
                subtitle = if (canExport) {
                    "Send high-res PNG to chat apps, socials, or photo printers"
                } else {
                    "Requires any paid purchase (VIP plan or AI Spray Can pack) to share HD images"
                },
                icon = Icons.Default.Share,
                accentColor = Color(0xFFCFD8DC),
                badgeText = if (canExport) "CLEAN PRO" else "PAID ACCESS",
                badgeColor = if (canExport) Color(0xFF00DCFF) else Color(0xFFFFDC00),
                isLocked = !canExport,
                onClick = {
                    if (canExport) {
                        onShare(false)
                    } else {
                        onRequirePro()
                    }
                    onDismiss()
                },
                testTag = "export_share"
            )

            Spacer(modifier = Modifier.height(10.dp))

            // Option 5: Save to Blackbook
            ExportOptionCard(
                title = "Save to Blackbook",
                subtitle = if (canExport) {
                    "Keep in your sketchbook to edit or remix anytime"
                } else {
                    "Requires any paid purchase (VIP plan or AI Spray Can pack) to save to Blackbook"
                },
                icon = Icons.Default.BookmarkBorder,
                accentColor = Color(0xFF8CFF50),
                badgeText = if (canExport) "UNLIMITED" else "PAID ACCESS",
                badgeColor = if (canExport) Color(0xFF8CFF50) else Color(0xFFFFDC00),
                isLocked = !canExport,
                onClick = {
                    if (canExport) {
                        onSaveToBlackbook()
                    } else {
                        onRequirePro()
                    }
                    onDismiss()
                },
                testTag = "export_blackbook"
            )

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun ExportOptionCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accentColor: Color,
    badgeText: String? = null,
    badgeColor: Color = Color(0xFFFFDC00),
    isLocked: Boolean = false,
    onClick: () -> Unit,
    testTag: String
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1E212E)),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = if (isLocked) Color(0xFF3B2F1F) else Color(0xFF2C3042),
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(14.dp)
        ) {
            Card(
                colors = CardDefaults.cardColors(containerColor = accentColor.copy(alpha = 0.15f)),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.size(44.dp)
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier.fillMaxWidth().height(44.dp)
                ) {
                    Icon(
                        imageVector = if (isLocked) Icons.Default.Lock else icon,
                        contentDescription = title,
                        tint = if (isLocked) Color(0xFFFFDC00) else accentColor,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = title,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = Color.White,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (badgeText != null || isLocked) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Card(
                            colors = CardDefaults.cardColors(containerColor = badgeColor),
                            shape = RoundedCornerShape(4.dp)
                        ) {
                            Text(
                                text = badgeText ?: "VIP LOCK",
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Black,
                                color = Color.Black,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    fontSize = 11.sp,
                    color = Color(0xFF8F95A8),
                    lineHeight = 15.sp
                )
            }
        }
    }
}
