package com.example.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Policy
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy

// Public legal pages hosted on Firebase Hosting (registered in Google Play Console).
const val TERMS_URL = "https://project-graffiti-c3b6d.web.app/terms.html"
const val PRIVACY_URL = "https://project-graffiti-c3b6d.web.app/privacy.html"
const val DELETION_URL = "https://project-graffiti-c3b6d.web.app/privacy.html#deletion"

enum class LegalTab(val title: String) {
    TERMS("Terms of Service"),
    PRIVACY("Privacy Policy")
}

@Composable
fun LegalDocsDialog(
    initialTab: LegalTab = LegalTab.TERMS,
    onDismiss: () -> Unit,
    enforceSecureFlag: Boolean = true
) {
    val context = LocalContext.current
    var selectedTab by remember { mutableIntStateOf(if (initialTab == LegalTab.TERMS) 0 else 1) }
    val scrollState = rememberScrollState()

    LaunchedEffect(selectedTab) {
        scrollState.scrollTo(0)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            securePolicy = if (enforceSecureFlag) SecureFlagPolicy.SecureOn else SecureFlagPolicy.SecureOff
        )
    ) {
        BoxWithConstraints(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
        ) {
            val isTabletOrWide = maxWidth >= 600.dp
            val dialogWidth = if (isTabletOrWide) 580.dp else maxWidth * 0.92f
            val dialogMaxHeight = (maxHeight * 0.88f).coerceAtLeast(360.dp)

            Surface(
                color = Color(0xFF141622),
                shape = RoundedCornerShape(16.dp),
                shadowElevation = 16.dp,
                modifier = Modifier
                    .width(dialogWidth)
                    .height(dialogMaxHeight)
                    .border(1.dp, Color(0xFF2C3247), RoundedCornerShape(16.dp))
                    .testTag("dialog_legal_docs")
            ) {
            Column(modifier = Modifier.padding(16.dp)) {
                // Header with title and close button
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xFF00DCFF).copy(alpha = 0.15f))
                        ) {
                            Icon(
                                imageVector = if (selectedTab == 0) Icons.Default.Description else Icons.Default.Policy,
                                contentDescription = null,
                                tint = Color(0xFF00DCFF),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "PROJECT GRAFFITI",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Black,
                                letterSpacing = 1.sp,
                                color = Color(0xFF8E95AA)
                            )
                            Text(
                                text = if (selectedTab == 0) "Terms of Service" else "Privacy Policy",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("btn_close_legal")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = Color(0xFF8E95AA)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Tab Selector (Terms vs Privacy)
                TabRow(
                    selectedTabIndex = selectedTab,
                    containerColor = Color(0xFF1B1E2D),
                    contentColor = Color(0xFF00DCFF),
                    indicator = { tabPositions ->
                        TabRowDefaults.SecondaryIndicator(
                            modifier = Modifier.tabIndicatorOffset(tabPositions[selectedTab]),
                            color = Color(0xFF00DCFF),
                            height = 2.5.dp
                        )
                    },
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .border(1.dp, Color(0xFF2B3145), RoundedCornerShape(8.dp))
                ) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = {
                            Text(
                                text = "TERMS OF USE",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Black,
                                color = if (selectedTab == 0) Color(0xFF00DCFF) else Color(0xFF8E95AA)
                            )
                        },
                        modifier = Modifier.testTag("tab_terms")
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = {
                            Text(
                                text = "PRIVACY POLICY",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Black,
                                color = if (selectedTab == 1) Color(0xFF00DCFF) else Color(0xFF8E95AA)
                            )
                        },
                        modifier = Modifier.testTag("tab_privacy")
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Scrollable Document Body
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF10121B)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .border(1.dp, Color(0xFF222636), RoundedCornerShape(10.dp))
                ) {
                    Column(
                        modifier = Modifier
                            .padding(12.dp)
                            .verticalScroll(scrollState)
                    ) {
                        if (selectedTab == 0) {
                            TermsOfServiceContent()
                        } else {
                            PrivacyPolicyContent()
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Bottom actions: Open in Browser + Done
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedButton(
                        onClick = {
                            openUrl(context, if (selectedTab == 0) TERMS_URL else PRIVACY_URL)
                        },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF00DCFF)),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("btn_open_legal_browser")
                    ) {
                        Icon(
                            imageVector = Icons.Default.OpenInBrowser,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Open in Browser",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Button(
                        onClick = onDismiss,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF00DCFF),
                            contentColor = Color.Black
                        ),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("btn_accept_legal")
                    ) {
                        Text(
                            text = "Done",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Black
                        )
                    }
                }
            }
        }
    }
}
}

@Composable
private fun TermsOfServiceContent() {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        LegalHeader("Last Updated: December 2026 (Version 3.18.11)")

        LegalSectionTitle("1. Agreement to Terms")
        LegalParagraph("By installing, accessing, or using Project Graffiti (\"the Application\"), you agree to be bound by these Terms of Service. If you do not agree to these Terms, do not install or use the Application.")

        LegalSectionTitle("2. Freehand Exploration, Paid Access & VIP Plans")
        LegalParagraph("Non-paying users can explore the Freehand Drawing Canvas and preview Wildstyle studio tools at no cost. Saving artwork, printing/exporting HD images, Clear Sticker (CLEAR_VINYL) transparent die-cuts, 6-up A4 sticker PDF sheets, Blackbook saving, watermark-free sharing, AI generation, and screenshot capture remain locked until any paid purchase (Subscription, Lifetime Pass, or AI Spray Can Refill Pack) is active on Google Play:\n• Street King Annual (annual_street_king_499 — $4.99 USD/year): Auto-renewing yearly plan granting full access to local studio caps, fonts, mascots, walls, 100% ad-free experience, watermark-free HD/Clear Sticker/PDF saving & printing, Blackbook saves, Bring-Your-Own-Key (BYOK) mode while active, lifted screenshot protection, and +25 Nano Banana 2.1 AI Paint Credits each billing year.\n• All-City Legend Annual (annual_all_city_legend_999 — $9.99 USD/year): Auto-renewing yearly plan granting everything in Street King plus Blueprint Mixer & concept walls, commercial print/merchandise rights, BYOK mode while active, and +55 AI Paint Credits each billing year.\n• All-City Legend Pass (lifetime_all_city_legend_2199 — $21.99 USD one-time): Perpetual lifetime access to all studio tools, saving/printing, 100% ad-free experience, Blueprint Mixer, commercial print/merchandise rights, BYOK mode, lifted screenshot protection, and +100 AI Paint Credits.\n• Consumable AI Spray Can Refills (credits_refill_15_299 — $2.99 USD for +15 credits; credits_refill_45_699 — $6.99 USD for +45 credits): One-time credit packs that remove ads and unlock saving, exporting, printing, sharing, Blackbook saves, and screenshot capture while adding non-expiring AI credits.\n• Legacy Play SKUs (lifetime_all_city_legend_1999, lifetime_street_king_999, graffiti_packout_pro, graffiti_pro_plus, credits_refill_50_299, credits_refill_180_699) remain honored for existing owners via Restore Purchases.")

        LegalSectionTitle("3. AI Generation Credits, Refills & Rewarded Ads")
        LegalParagraph("Nano Banana 2.1 AI Mural synthesis, AI image editing, Custom AI Character Sticker generation, and Gemini AI Designer / Tag suggestions are metered cloud services powered by Google Gemini models. AI generation requires an active paid purchase (Subscription, Lifetime Pass, or AI Spray Can Refill Pack) with available AI Paint Credits, eligible BYOK mode, or an earned free trial token. New non-paying installs start with 0 AI Paint Credits. Ad-supported free users may earn optional bonus trial credits via Rewarded video ads (where enabled, up to 1/day). Exactly 1 credit is deducted per standard 1K AI synthesis (or 2 credits when optional 2K HD output is selected); credits are never deducted on network failures, safety blocks, or offline procedural renders. Consumed digital credits are non-refundable once used.")

        LegalSectionTitle("4. AI Safety, Acceptable Use & In-App AI Misconduct Reporting")
        LegalParagraph("You agree not to use AI features to generate hate speech, harassment, graphic violence, sexually explicit/NSFW material, dangerous or illegal content, or infringing/impersonation material. Both the AI Mural generator and the Custom AI Character Sticker generator (as well as the Gemini AI Designer card) display a clearly labeled \"Report AI\" / \"Report\" button that is available to all users without requiring payment, credits, or sign-in. Tapping Report AI opens an in-app report dialog where you select a misconduct category, optionally enter details (up to 500 characters), and submit the report directly to our Firebase Cloud Firestore safety queue (ai_misconduct_reports) for moderation review and safety action.")

        LegalSectionTitle("5. Bring Your Own Key (BYOK) Mode")
        LegalParagraph("Active Annual Subscribers and Lifetime Pass holders may optionally enter their own Google AI Studio Gemini API Key for personal generations without deducting wallet credits. Your custom key is stored strictly on your local device in private application storage and communicates directly with Google's API endpoints. You are responsible for any usage costs or API quotas associated with your personal Gemini key.")

        LegalSectionTitle("6. Dynamic Screen Privacy & Anti-Capture Protection (FLAG_SECURE)")
        LegalParagraph("Project Graffiti enforces Android FLAG_SECURE across the main studio window and application dialogs for non-paying users, blocking OS screenshots, screen recording, and system Recents preview thumbnails until a paid purchase is made. Once any paid purchase (Subscription, Lifetime Pass, or Consumable AI Spray Can Refill) is active, FLAG_SECURE is automatically lifted so paying artists can capture their workspace.")

        LegalSectionTitle("7. Cloud Sync, App Integrity & Third-Party Services")
        LegalParagraph("Optional Google Sign-In (Firebase Authentication) and Cloud Firestore backup (users/{uid}/creations) allow you to sync saved Blackbook creations across devices. The Application also uses Google Play Billing & RevenueCat SDK for purchases, Google AdMob (App Open and optional Rewarded ads where enabled) for non-Legend monetization, Firebase App Check (Play Integrity) for backend security, Google Play In-App Review, Google Play Engage SDK, and Android AppFunctions. Use of these features is also governed by our Privacy Policy ($PRIVACY_URL).")

        LegalSectionTitle("8. User Content & Intellectual Property Ownership")
        LegalParagraph("You retain 100% full copyright and ownership of all graffiti artwork, lettering pieces, custom characters, customized tags, poster layouts, and sticker images that you create and export using Project Graffiti. Personal and artistic use is permitted on all plans; commercial print and merchandise rights are included with All-City Legend plans.")

        LegalSectionTitle("9. Responsible Use & Anti-Vandalism Disclaimer")
        LegalParagraph("Project Graffiti is designed as a digital art and creative design tool. We strictly condemn and do not encourage illegal defacement, unauthorized tagging, or vandalism of physical public or private property without legal permission. Please respect your community and create on digital walls or legal street-art spaces.")

        LegalSectionTitle("10. Auto-Renewal, Cancellation, Restore & Refund Policy")
        LegalParagraph("All subscriptions, lifetime passes, and consumable refills are billed through Google Play and verified via RevenueCat. Annual subscriptions automatically renew every 12 months unless canceled at least 24 hours before the end of the current billing period in Google Play → Payments & subscriptions → Subscriptions. Restore Purchases synchronizes existing Play entitlements and credit-pack purchases. Refund requests follow Google Play's standard refund policies.")

        LegalSectionTitle("11. Disclaimer of Warranties & Limitation of Liability")
        LegalParagraph("Project Graffiti is provided \"AS IS\" and \"AS AVAILABLE\" without warranties of any kind. We do not guarantee uninterrupted or error-free operation. In no event shall the developers be liable for indirect, incidental, or consequential damages.")

        LegalSectionTitle("12. Contact & Support")
        LegalParagraph("For questions, safety escalations, or support regarding these Terms, contact our team at diamondedgemetals@gmail.com or visit $TERMS_URL.")
    }
}

@Composable
private fun PrivacyPolicyContent() {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        LegalHeader("Last Updated: December 2026 (Version 3.18.11)")

        LegalSectionTitle("1. Privacy Overview & Local-First Default")
        LegalParagraph("Your privacy is essential. Project Graffiti operates locally on your device by default without requiring an account. Certain optional or platform features—including Google Sign-In Cloud Sync, AI image/character synthesis, in-app AI misconduct reporting, AdMob ads, Google Play Billing, and Firebase App Check—communicate with third-party services described below. We never sell or rent your personal data, and we do not access device contacts, precise GPS location, camera rolls, or microphone audio without explicit user action.")

        LegalSectionTitle("2. Local Storage, Dynamic Screen Privacy (FLAG_SECURE) & BYOK Keys")
        LegalParagraph("• Local Studio Data: Blackbook pieces, custom character sticker PNGs, customized quick-set buttons, wallet credit/purchase status, and personal palette preferences are stored locally in sandboxed application storage (Room SQLite, internal files, and SharedPreferences).\n• Dynamic Screen Privacy (FLAG_SECURE): For non-paying users, the Application enforces Android FLAG_SECURE across its window and dialogs so OS screenshots, screen recordings, and Recents thumbnails are blocked until a paid purchase is made; once any paid purchase is active, FLAG_SECURE is lifted. We never record or transmit your screen.\n• BYOK API Key Security: If you use Bring-Your-Own-Key (BYOK) mode, your personal Gemini API key is stored exclusively in private on-device storage and is never uploaded to our servers.")

        LegalSectionTitle("3. Optional Google Sign-In & Firebase Cloud Sync")
        LegalParagraph("If you choose to sign in via Cloud Sync, Project Graffiti uses Android Credential Manager (Google Sign-In) and Firebase Authentication (Firebase Auth) to verify your account and Cloud Firestore to back up and sync saved Blackbook creations (users/{uid}/creations). When signed in, Firebase Auth processes your User ID (UID), Google display name, and email address solely to authenticate and display your session, while Firestore Security Rules restrict access strictly to your authenticated UID (request.auth.uid == userId). You may use the Application locally without signing in.")

        LegalSectionTitle("4. Google Gemini AI, Nano Banana 2.1 & Android AppFunctions")
        LegalParagraph("When paid users invoke AI design suggestions, Nano Banana 2.1 street art synthesis, or Custom AI Character Sticker generation (using paid credits or BYOK), your text prompt, character description, and optional canvas sketch are transmitted securely over HTTPS to Google's Gemini API / Firebase AI Logic endpoints. Do not enter sensitive personal information in prompts. On Android 16 (API 36+), Android AppFunctions exposes studio and Blackbook actions locally to the OS/assistant without external sharing unless you invoke AI generation.")

        LegalSectionTitle("5. AI Misconduct Reporting Data Processing")
        LegalParagraph("When you tap \"Report AI\" or \"Report\" on an AI generator surface and submit the in-app report dialog, Project Graffiti transmits the selected misconduct category, your optional explanation (max 500 characters), a truncated context prompt excerpt (max 200 characters, with any API keys automatically redacted), AI surface and model metadata, app version, and your Firebase Auth UID if signed in (or \"anonymous\" if not signed in) to Cloud Firestore (ai_misconduct_reports). Reports are write-only from the client for safety moderation and cannot be read, altered, or deleted by other users.")

        LegalSectionTitle("6. Advertising (AdMob, App Open & AD_ID) & In-App Purchases")
        LegalParagraph("• Google AdMob & Advertising ID: Free-tier users on Google Play devices may see a Google AdMob App Open ad (at most once per launch) and may access optional Rewarded Video Ads (+1 AI trial credit, up to 1/day, where enabled). Project Graffiti declares com.google.android.gms.permission.AD_ID so Google Mobile Ads SDK can process your Android Advertising ID, IP address, and device/ad diagnostics for ad delivery, frequency capping, and fraud prevention. Authorized seller verification is published at https://project-graffiti-c3b6d.web.app/app-ads.txt (pub-4285355284769713). Any paid subscription, lifetime pass, or AI Spray Can refill pack removes all ads.\n• Google Play Billing & RevenueCat SDK: All 5 active SKUs (annual_street_king_499, annual_all_city_legend_999, lifetime_all_city_legend_2199, credits_refill_15_299, credits_refill_45_699) and legacy restorations are processed by Google Play Billing and RevenueCat using purchase tokens and app-scoped user IDs; we never see or store payment card details.")

        LegalSectionTitle("7. App Check, In-App Review, Play Engage & Storage Permissions")
        LegalParagraph("• Firebase App Check (Play Integrity): Verifies app and device integrity to protect backend, AI, and reporting endpoints.\n• Google Play In-App Review & Play Engage SDK: Used respectively to present an optional native Play rating prompt locally and publish featured/recommended/continuation studio clusters (graffiti://) via WorkManager.\n• Export & MediaStore Access: Saved PNG/JPEG renders, Clear Sticker (CLEAR_VINYL) transparent PNGs, and printable PDFs are written to Pictures or Downloads or shared via FileProvider only when a paid user taps to export.")

        LegalSectionTitle("8. Data & Account Deletion")
        LegalParagraph("• In-App Instant Deletion: Signed-in users can open Cloud Sync and tap \"Delete Cloud Data & Account\" to permanently delete all synced Firestore creations under users/{uid}/creations and delete their Firebase Auth account while keeping local artwork on this device.\n• Web / Email Deletion Request: Email diamondedgemetals@gmail.com or follow $DELETION_URL to request permanent cloud account and data deletion within 7 days (30 days maximum).\n• Local Data: Delete Blackbook entries in-app, clear app storage in Android Settings, or uninstall.")

        LegalSectionTitle("9. Children's Privacy (COPPA)")
        LegalParagraph("Project Graffiti complies with the Children's Online Privacy Protection Act (COPPA). We do not knowingly collect personal information from children under 13 years of age. If you believe a child under 13 has provided personal data through optional Cloud Sync or reporting, email diamondedgemetals@gmail.com for immediate deletion.")

        LegalSectionTitle("10. Contacting Us")
        LegalParagraph("If you have questions or concerns about this Privacy Policy, please email diamondedgemetals@gmail.com or visit $PRIVACY_URL.")
    }
}

@Composable
private fun LegalHeader(text: String) {
    Text(
        text = text,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        color = Color(0xFF00DCFF)
    )
}

@Composable
private fun LegalSectionTitle(title: String) {
    Text(
        text = title,
        fontSize = 12.sp,
        fontWeight = FontWeight.Black,
        color = Color.White,
        modifier = Modifier.padding(top = 4.dp)
    )
}

@Composable
private fun LegalParagraph(text: String) {
    Text(
        text = text,
        fontSize = 11.sp,
        color = Color(0xFF9EACB8),
        lineHeight = 15.sp
    )
}

fun openUrl(context: Context, url: String) {
    try {
        (context.applicationContext as? com.example.GraffitiApp)?.appOpenAdManager?.skipNextResume()
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        context.startActivity(intent)
    } catch (_: Exception) {}
}
