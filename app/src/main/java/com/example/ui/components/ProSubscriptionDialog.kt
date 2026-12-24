package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.example.billing.StoreCatalogState
import com.example.model.PlayStoreSkus
import com.example.model.SubscriptionTier
import com.example.model.UserWalletState

enum class PaywallTab {
    LIFETIME,
    REFILL,
    BYOK
}

@Composable
fun ProSubscriptionDialog(
    onDismiss: () -> Unit,
    wallet: UserWalletState = UserWalletState(),
    onPurchaseSku: (String) -> Unit = {},
    onWatchRewardedAd: () -> Unit = {},
    onSaveApiKey: (String) -> Unit = {},
    onRestore: () -> Unit = {},
    onOpenTerms: () -> Unit = {},
    onOpenPrivacy: () -> Unit = {},
    initialTab: PaywallTab = PaywallTab.LIFETIME,
    storeCatalog: StoreCatalogState = StoreCatalogState(),
    externalStatusMessage: String? = null,
    enforceSecureFlag: Boolean = !wallet.hasPaidAccess,
    isAdFree: Boolean = wallet.isAdFree,
    onSubmitReviewerCode: ((String) -> Boolean)? = null,
    initialShowReviewerCode: Boolean = false,
    isPurchasing: Boolean = false,
    accountDisplayName: String? = null,
    accountEmail: String? = null,
    onOpenAccountLogin: (() -> Unit)? = null
) {
    var selectedTab by remember(initialTab) { mutableStateOf(initialTab) }
    var apiKeyInput by remember(wallet.customGeminiApiKey) { mutableStateOf(wallet.customGeminiApiKey) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var showReviewerInput by remember(initialShowReviewerCode) { mutableStateOf(initialShowReviewerCode) }
    var reviewerCodeInput by remember { mutableStateOf("") }
    var reviewerError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(externalStatusMessage) {
        statusMessage = null
    }

    val displayedStatusMessage = statusMessage ?: externalStatusMessage

    val annualKingPrice = storeCatalog.priceOrFallback(
        PlayStoreSkus.ANNUAL_STREET_KING.skuId,
        PlayStoreSkus.ANNUAL_STREET_KING.priceDisplay
    )
    val annualLegendPrice = storeCatalog.priceOrFallback(
        PlayStoreSkus.ANNUAL_ALL_CITY_LEGEND.skuId,
        PlayStoreSkus.ANNUAL_ALL_CITY_LEGEND.priceDisplay
    )
    val lifetimeLegendPrice = storeCatalog.priceOrFallback(
        PlayStoreSkus.LIFETIME_ALL_CITY_LEGEND.skuId,
        PlayStoreSkus.LIFETIME_ALL_CITY_LEGEND.priceDisplay
    )
    val refill15Price = storeCatalog.priceOrFallback(
        PlayStoreSkus.REFILL_15.skuId,
        PlayStoreSkus.REFILL_15.priceDisplay
    )
    val refill45Price = storeCatalog.priceOrFallback(
        PlayStoreSkus.REFILL_45.skuId,
        PlayStoreSkus.REFILL_45.priceDisplay
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            securePolicy = if (enforceSecureFlag) {
                SecureFlagPolicy.SecureOn
            } else {
                SecureFlagPolicy.SecureOff
            }
        )
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF141724)),
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .heightIn(max = 680.dp)
                .border(2.dp, Color(0xFF00DCFF), RoundedCornerShape(20.dp))
                .testTag("dialog_pro_subscription")
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Header
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.horizontalGradient(
                                listOf(Color(0xFF1B1F36), Color(0xFF28183A))
                            )
                        )
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "PROJECT GRAFFITI VIP",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Black,
                                color = Color(0xFFFFDC00)
                            )
                            Text(
                                text = if (wallet.hasPaidAccess) {
                                    "VIP Active • ${wallet.aiCredits} AI Credits"
                                } else {
                                    "Unlock AI murals, saving, printing & screenshots"
                                },
                                fontSize = 11.sp,
                                color = Color(0xFFCBD5E1)
                            )
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("btn_close_paywall")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close",
                                tint = Color(0xFF94A3B8)
                            )
                        }
                    }
                }

                // Tabs
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF0E121E))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    PaywallTabChip(
                        label = "👑 PRO PLANS",
                        selected = selectedTab == PaywallTab.LIFETIME,
                        onClick = { selectedTab = PaywallTab.LIFETIME },
                        modifier = Modifier.weight(1f)
                    )
                    PaywallTabChip(
                        label = "🍌 REFILLS (${wallet.aiCredits})",
                        selected = selectedTab == PaywallTab.REFILL,
                        onClick = { selectedTab = PaywallTab.REFILL },
                        modifier = Modifier.weight(1f)
                    )
                    PaywallTabChip(
                        label = "🔑 UNLIMITED KEY",
                        selected = selectedTab == PaywallTab.BYOK,
                        onClick = { selectedTab = PaywallTab.BYOK },
                        modifier = Modifier.weight(1f)
                    )
                }

                // Account Status Banner (keeps purchases & tokens tied to Firebase account)
                if (onOpenAccountLogin != null) {
                    val isSignedIn = !accountDisplayName.isNullOrBlank() || !accountEmail.isNullOrBlank()
                    val accountSummary = accountDisplayName?.takeIf { it.isNotBlank() }
                        ?: accountEmail?.substringBefore('@')
                        ?: "Artist"
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (isSignedIn) Color(0xFF10242A) else Color(0xFF261E14))
                            .clickable { onOpenAccountLogin() }
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                            .testTag("banner_paywall_account")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.AccountCircle,
                                contentDescription = null,
                                tint = if (isSignedIn) Color(0xFF8CFF50) else Color(0xFFFACC15),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (isSignedIn) {
                                    "Signed in as $accountSummary • Plan & tokens saved to Firebase"
                                } else {
                                    "Sign in to keep your subscription & tokens across devices"
                                },
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isSignedIn) Color(0xFFD8F3DC) else Color(0xFFFDE68A),
                                lineHeight = 14.sp
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (isSignedIn) "PROFILE" else "SIGN IN",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Black,
                            color = if (isSignedIn) Color(0xFF00DCFF) else Color(0xFFFACC15),
                            modifier = Modifier.testTag("btn_paywall_sign_in")
                        )
                    }
                }

                // Pinned status & diagnostics banners above scroll area so errors/feedback are always visible
                val showStatusBanner = !displayedStatusMessage.isNullOrBlank()
                val showDiagnosticsBanner = !storeCatalog.isLoading && !storeCatalog.diagnosticMessage.isNullOrBlank()
                if (showStatusBanner || showDiagnosticsBanner) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                    ) {
                        if (showStatusBanner) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = if (showDiagnosticsBanner) 6.dp else 0.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFF1E293B))
                                    .border(1.dp, Color(0xFF00DCFF), RoundedCornerShape(10.dp))
                                    .padding(10.dp)
                                    .testTag("banner_paywall_status")
                            ) {
                                Text(
                                    text = displayedStatusMessage!!,
                                    fontSize = 11.5.sp,
                                    color = Color.White,
                                    lineHeight = 16.sp
                                )
                            }
                        }

                        if (showDiagnosticsBanner) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFF2B2111))
                                    .border(1.dp, Color(0xFFF59E0B).copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                                    .padding(10.dp)
                                    .testTag("banner_store_diagnostics")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Info,
                                    contentDescription = null,
                                    tint = Color(0xFFFCD34D),
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = storeCatalog.diagnosticMessage!!,
                                    fontSize = 11.sp,
                                    color = Color(0xFFFDE68A),
                                    lineHeight = 15.sp
                                )
                            }
                        }
                    }
                }

                // Scrollable Body
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {

                    if (showReviewerInput && onSubmitReviewerCode != null) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF111827)),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 12.dp)
                                .border(1.5.dp, Color(0xFF38BDF8), RoundedCornerShape(12.dp))
                                .testTag("card_reviewer_access")
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.VerifiedUser,
                                        contentDescription = null,
                                        tint = Color(0xFF38BDF8),
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "Google Play Review Access",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Black,
                                        color = Color.White
                                    )
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Enter the review access code from Play Console Sign-in details to unlock All-City Legend VIP and 50 AI credits for testing without billing info.",
                                    fontSize = 11.sp,
                                    color = Color(0xFFCBD5E1),
                                    lineHeight = 15.sp
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                OutlinedTextField(
                                    value = reviewerCodeInput,
                                    onValueChange = {
                                        reviewerCodeInput = it
                                        reviewerError = null
                                    },
                                    label = { Text("Review Access Code") },
                                    placeholder = { Text("Enter access code") },
                                    singleLine = true,
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = Color(0xFF38BDF8),
                                        unfocusedBorderColor = Color(0xFF334155),
                                        focusedTextColor = Color.White,
                                        unfocusedTextColor = Color.White,
                                        focusedContainerColor = Color(0xFF0B0F19),
                                        unfocusedContainerColor = Color(0xFF0B0F19)
                                    ),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("input_reviewer_code")
                                )
                                if (!reviewerError.isNullOrBlank()) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = reviewerError!!,
                                        fontSize = 11.sp,
                                        color = Color(0xFFF87171),
                                        modifier = Modifier.testTag("text_reviewer_error")
                                    )
                                }
                                Spacer(modifier = Modifier.height(10.dp))
                                Button(
                                    onClick = {
                                        statusMessage = null
                                        val unlocked = onSubmitReviewerCode(reviewerCodeInput)
                                        if (!unlocked) {
                                            reviewerError = "Invalid review access code. Check the Play Console Sign-in details."
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFF0284C7),
                                        contentColor = Color.White
                                    ),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(40.dp)
                                        .testTag("btn_submit_reviewer_code")
                                ) {
                                    Text(
                                        text = "UNLOCK REVIEW ACCESS",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Black
                                    )
                                }
                            }
                        }
                    }

                    when (selectedTab) {
                        PaywallTab.LIFETIME -> {
                            val isLifetimeActive = wallet.tier == SubscriptionTier.ALL_CITY_LEGEND_1999 || wallet.isPlayReviewerAccess
                            val isAnnualLegendActive = wallet.tier == SubscriptionTier.ALL_CITY_LEGEND_ANNUAL
                            val isAnnualKingActive = wallet.tier == SubscriptionTier.STREET_KING_ANNUAL

                            PlanOptionCard(
                                title = "All-City Legend Pass (Lifetime)",
                                badge = "ULTIMATE LIFETIME • PAY ONCE",
                                priceLabel = "$lifetimeLegendPrice once",
                                accentColor = Color(0xFFFFDC00),
                                features = listOf(
                                    "+100 Nano Banana 2.1 AI Paint Credits",
                                    "100% Ad-Free + Blueprint Mixer + Commercial Rights",
                                    "HD Save, Clear Sticker, 6-Up A4 PDF & Blackbook",
                                    "Lifts screenshot block + BYOK Unlimited Mode"
                                ),
                                buttonText = when {
                                    isLifetimeActive -> "ACTIVE PASS"
                                    isPurchasing -> "OPENING PLAY..."
                                    else -> "UNLOCK LIFETIME ($lifetimeLegendPrice)"
                                },
                                buttonTag = "btn_unlock_pro_pass",
                                enabled = !isLifetimeActive && !isPurchasing,
                                onClick = {
                                    statusMessage = null
                                    onPurchaseSku(PlayStoreSkus.LIFETIME_ALL_CITY_LEGEND.skuId)
                                }
                            )

                            Spacer(modifier = Modifier.height(12.dp))

                            PlanOptionCard(
                                title = "All-City Legend Annual",
                                badge = "MOST POPULAR • SAVE 55%",
                                priceLabel = "$annualLegendPrice/yr",
                                accentColor = Color(0xFF00DCFF),
                                features = listOf(
                                    "+55 Nano Banana 2.1 AI Paint Credits/yr",
                                    "100% Ad-Free + Blueprint Mixer + Commercial Rights",
                                    "HD Save, Clear Sticker, 6-Up A4 PDF & Blackbook",
                                    "Lifts screenshot block + BYOK Unlimited Mode"
                                ),
                                buttonText = when {
                                    isAnnualLegendActive -> "ACTIVE PLAN"
                                    isPurchasing -> "OPENING PLAY..."
                                    else -> "SUBSCRIBE LEGEND ($annualLegendPrice/yr)"
                                },
                                buttonTag = "btn_subscribe_legend_annual",
                                enabled = !isAnnualLegendActive && !isPurchasing,
                                onClick = {
                                    statusMessage = null
                                    onPurchaseSku(PlayStoreSkus.ANNUAL_ALL_CITY_LEGEND.skuId)
                                }
                            )

                            Spacer(modifier = Modifier.height(12.dp))

                            PlanOptionCard(
                                title = "Street King Annual",
                                badge = "STARTER VIP • YEARLY",
                                priceLabel = "$annualKingPrice/yr",
                                accentColor = Color(0xFFFF50B4),
                                features = listOf(
                                    "+25 Nano Banana 2.1 AI Paint Credits/yr",
                                    "100% Ad-Free + All Pro Spray Caps, Fonts, Mascots & Walls",
                                    "HD Save, Clear Sticker, 6-Up A4 PDF & Blackbook",
                                    "Lifts screenshot block + BYOK Unlimited Mode"
                                ),
                                buttonText = when {
                                    isAnnualKingActive -> "ACTIVE PLAN"
                                    isPurchasing -> "OPENING PLAY..."
                                    else -> "SUBSCRIBE STREET KING ($annualKingPrice/yr)"
                                },
                                buttonTag = "btn_subscribe_street_king_annual",
                                enabled = !isAnnualKingActive && !isPurchasing,
                                onClick = {
                                    statusMessage = null
                                    onPurchaseSku(PlayStoreSkus.ANNUAL_STREET_KING.skuId)
                                }
                            )
                        }

                        PaywallTab.REFILL -> {
                            Text(
                                text = "Top up Nano Banana 2.1 AI Paint Credits anytime. Any Spray Can pack also removes all ads, unlocks saving, exporting, printing, and lifts screenshot restrictions.",
                                fontSize = 11.5.sp,
                                color = Color(0xFFCBD5E1),
                                lineHeight = 16.sp
                            )

                            Spacer(modifier = Modifier.height(12.dp))

                            PlanOptionCard(
                                title = "Pro Crate AI Spray Cans",
                                badge = "BEST REFILL VALUE",
                                priceLabel = refill45Price,
                                accentColor = Color(0xFF00DCFF),
                                features = listOf(
                                    "+45 Instant Nano Banana 2.1 AI Credits",
                                    "Credits never expire + removes ads, unlocks save & screenshots"
                                ),
                                buttonText = if (isPurchasing) "OPENING PLAY..." else "BUY +45 CANS ($refill45Price)",
                                buttonTag = "btn_buy_refill_45",
                                enabled = !isPurchasing,
                                onClick = {
                                    statusMessage = null
                                    onPurchaseSku(PlayStoreSkus.REFILL_45.skuId)
                                }
                            )

                            Spacer(modifier = Modifier.height(12.dp))

                            PlanOptionCard(
                                title = "Starter AI Spray Pack",
                                badge = "INSTANT TOP-UP",
                                priceLabel = refill15Price,
                                accentColor = Color(0xFFFFDC00),
                                features = listOf(
                                    "+15 Instant Nano Banana 2.1 AI Credits",
                                    "Credits never expire + removes ads, unlocks save & screenshots"
                                ),
                                buttonText = if (isPurchasing) "OPENING PLAY..." else "BUY +15 CANS ($refill15Price)",
                                buttonTag = "btn_buy_refill_15",
                                enabled = !isPurchasing,
                                onClick = {
                                    statusMessage = null
                                    onPurchaseSku(PlayStoreSkus.REFILL_15.skuId)
                                }
                            )

                            if (!isAdFree) {
                                Spacer(modifier = Modifier.height(14.dp))

                                Card(
                                    colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1B4B)),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .border(1.dp, Color(0xFF818CF8).copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                                        .testTag("card_watch_rewarded_ad")
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(14.dp)
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(
                                                    imageVector = Icons.Default.OndemandVideo,
                                                    contentDescription = null,
                                                    tint = Color(0xFFA5B4FC),
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text(
                                                    text = "Watch Ad for Free Can",
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.Black,
                                                    color = Color.White
                                                )
                                            }
                                            Text(
                                                text = "+1 Nano Banana 2.1 Spray Can Token",
                                                fontSize = 11.sp,
                                                color = Color(0xFFC7D2FE)
                                            )
                                        }

                                        Button(
                                            onClick = {
                                                statusMessage = null
                                                onWatchRewardedAd()
                                            },
                                            enabled = !isPurchasing,
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = Color(0xFF6366F1),
                                                contentColor = Color.White
                                            ),
                                            shape = RoundedCornerShape(8.dp),
                                            modifier = Modifier
                                                .height(36.dp)
                                                .testTag("btn_watch_rewarded_ad")
                                        ) {
                                            Text(
                                                text = "FREE +1 🍌",
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.Black
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        PaywallTab.BYOK -> {
                            Text(
                                text = "Active Annual Plan ($annualKingPrice/yr or $annualLegendPrice/yr) and All-City Legend Lifetime Pass ($lifetimeLegendPrice) holders can connect a personal Google AI Studio API key for Unlimited Nano Banana 2.1 generations without spending app credits.",
                                fontSize = 11.5.sp,
                                color = Color(0xFFCBD5E1),
                                lineHeight = 16.sp
                            )

                            Spacer(modifier = Modifier.height(14.dp))

                            if (!wallet.isProUnlocked) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color(0xFFF59E0B).copy(alpha = 0.15f))
                                        .border(1.dp, Color(0xFFF59E0B).copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                                        .padding(14.dp)
                                ) {
                                    Text(
                                        text = "Unlock an Annual Plan ($annualKingPrice/yr or $annualLegendPrice/yr) or the Lifetime Pass ($lifetimeLegendPrice) first to enable Bring-Your-Own-Key Unlimited Mode.",
                                        fontSize = 11.5.sp,
                                        color = Color(0xFFFCD34D),
                                        lineHeight = 16.sp
                                    )
                                }
                            } else {
                                OutlinedTextField(
                                    value = apiKeyInput,
                                    onValueChange = { apiKeyInput = it },
                                    label = { Text("Gemini API Key (AIzaSy...)") },
                                    placeholder = { Text("Paste AIzaSy... key from Google AI Studio") },
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = Color(0xFFFF1F7A),
                                        unfocusedBorderColor = Color(0xFF334155),
                                        focusedTextColor = Color.White,
                                        unfocusedTextColor = Color.White,
                                        focusedContainerColor = Color(0xFF0B0F19),
                                        unfocusedContainerColor = Color(0xFF0B0F19)
                                    ),
                                    singleLine = true,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )

                                Spacer(modifier = Modifier.height(12.dp))

                                Button(
                                    onClick = {
                                        onSaveApiKey(apiKeyInput.trim())
                                        statusMessage = "Personal API Key saved! Unlimited AI enabled."
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFFFF1F7A),
                                        contentColor = Color.White
                                    ),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(42.dp)
                                ) {
                                    Text(
                                        text = "SAVE PERSONAL API KEY",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Black
                                    )
                                }

                                Spacer(modifier = Modifier.height(8.dp))

                                Text(
                                    text = "Your API key is stored encrypted on your device only and is never transmitted to our servers.",
                                    fontSize = 9.5.sp,
                                    color = Color(0xFF64748B),
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(color = Color(0xFF262B3D))

                // Footer Links (Fixed)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF0B0F19))
                        .padding(vertical = 4.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        TextButton(
                            onClick = {
                                statusMessage = null
                                onRestore()
                            }
                        ) {
                            Text("Restore Purchases", fontSize = 10.sp, color = Color(0xFF94A3B8))
                        }
                        Text("•", fontSize = 10.sp, color = Color(0xFF475569))
                        TextButton(onClick = onOpenTerms) {
                            Text("Terms of Service", fontSize = 10.sp, color = Color(0xFF94A3B8))
                        }
                        Text("•", fontSize = 10.sp, color = Color(0xFF475569))
                        TextButton(onClick = onOpenPrivacy) {
                            Text("Privacy Policy", fontSize = 10.sp, color = Color(0xFF94A3B8))
                        }
                    }

                    if (onSubmitReviewerCode != null) {
                        TextButton(
                            onClick = {
                                showReviewerInput = !showReviewerInput
                                reviewerError = null
                            },
                            modifier = Modifier
                                .height(30.dp)
                                .testTag("btn_open_reviewer_access")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Key,
                                contentDescription = null,
                                tint = Color(0xFF64748B),
                                modifier = Modifier.size(12.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (showReviewerInput) "Hide Review Access" else "Review / Demo Access",
                                fontSize = 10.sp,
                                color = Color(0xFF64748B)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PaywallTabChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) Color(0xFF1F2937) else Color.Transparent)
            .border(
                width = 1.dp,
                color = if (selected) Color(0xFF00DCFF) else Color(0xFF262B3D),
                shape = RoundedCornerShape(8.dp)
            )
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 4.dp)
    ) {
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = FontWeight.Black,
            color = if (selected) Color.White else Color(0xFF94A3B8),
            maxLines = 1
        )
    }
}

@Composable
private fun PlanOptionCard(
    title: String,
    badge: String,
    priceLabel: String,
    accentColor: Color,
    features: List<String>,
    buttonText: String,
    buttonTag: String,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1B1F33)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.5.dp, accentColor.copy(alpha = 0.65f), RoundedCornerShape(14.dp))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = badge,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Black,
                    color = accentColor
                )
                Text(
                    text = priceLabel,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Black,
                    color = Color.White
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = FontWeight.Black,
                color = Color.White
            )
            Spacer(modifier = Modifier.height(8.dp))
            features.forEach { feature ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(vertical = 2.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = feature,
                        fontSize = 11.5.sp,
                        color = Color(0xFFE2E8F0)
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            Button(
                onClick = onClick,
                enabled = enabled,
                colors = ButtonDefaults.buttonColors(
                    containerColor = accentColor,
                    contentColor = Color(0xFF0B0F19),
                    disabledContainerColor = accentColor.copy(alpha = 0.35f),
                    disabledContentColor = Color(0xFF0B0F19).copy(alpha = 0.7f)
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .testTag(buttonTag)
            ) {
                Text(
                    text = buttonText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Black
                )
            }
        }
    }
}
