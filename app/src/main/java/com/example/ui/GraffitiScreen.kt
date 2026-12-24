package com.example.ui

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.CloudDone
import com.example.MainActivity
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FormatPaint
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Policy
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ads.AdIds
import com.example.ai.AiReportSurface
import com.example.data.SavedGraffiti
import com.example.engage.EngageDeepLinkRouter
import com.example.engine.GraffitiRenderer
import com.example.engine.StickerFormat
import com.example.engine.StickerSheetLayout
import com.example.model.AppNavigationPage
import com.example.model.WallType
import com.example.ui.components.AdMobBannerBar
import com.example.ui.components.AiMisconductReportDialog
import com.example.ui.components.BlackbookBottomSheet
import com.example.ui.components.CloudSyncDialog
import com.example.ui.components.ExportBottomSheet
import com.example.ui.components.FreehandDrawingCanvas
import com.example.ui.components.LegalDocsDialog
import com.example.ui.components.LegalTab
import com.example.ui.components.NanoBananaAiStudioPage
import com.example.ui.components.NanoBananaMode
import com.example.ui.components.PaywallTab
import com.example.ui.components.ProSubscriptionDialog
import com.example.ui.components.RateUsDialog
import com.example.ui.components.WildstyleStudioPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal tailrec fun Context.findActivity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is ContextWrapper -> {
        val base = baseContext
        if (base == null || base === this) null else base.findActivity()
    }
    else -> null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GraffitiScreen(
    viewModel: GraffitiViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val config by viewModel.config.collectAsStateWithLifecycle()
    val savedCreations by viewModel.savedCreations.collectAsStateWithLifecycle()
    val wallet by viewModel.wallet.collectAsStateWithLifecycle()
    val hasPaidAccess by viewModel.hasPaidAccess.collectAsStateWithLifecycle()
    val isProSubscribed by viewModel.isProSubscribed.collectAsStateWithLifecycle()
    val isAdFree by viewModel.isAdFree.collectAsStateWithLifecycle()
    val freeSavesUsed by viewModel.freeSavesUsed.collectAsStateWithLifecycle()
    val presetTags by viewModel.presetTags.collectAsStateWithLifecycle()
    val currentUser by viewModel.currentUser.collectAsStateWithLifecycle()
    val userProfile by viewModel.userProfile.collectAsStateWithLifecycle()
    val isAuthenticating by viewModel.isAuthenticating.collectAsStateWithLifecycle()
    val authErrorMessage by viewModel.authErrorMessage.collectAsStateWithLifecycle()
    val authStatusMessage by viewModel.authStatusMessage.collectAsStateWithLifecycle()
    val isSyncing by viewModel.isSyncing.collectAsStateWithLifecycle()
    val lastSyncTime by viewModel.lastSyncTime.collectAsStateWithLifecycle()
    val activePage by viewModel.activePage.collectAsStateWithLifecycle()
    val showRateUsDialog by viewModel.showRateUsDialog.collectAsStateWithLifecycle()
    val showAdFreeDialog by viewModel.showAdFreeDialog.collectAsStateWithLifecycle()
    val nanoBananaUiState by viewModel.nanoBananaUiState.collectAsStateWithLifecycle()
    val customWallBitmap by viewModel.customWallBitmap.collectAsStateWithLifecycle()
    val isGeneratingCharacter by viewModel.isGeneratingCharacter.collectAsStateWithLifecycle()
    val canUndoWildstyle by viewModel.canUndoWildstyle.collectAsStateWithLifecycle()
    val canRedoWildstyle by viewModel.canRedoWildstyle.collectAsStateWithLifecycle()
    val nanoBananaSketchStrokes by viewModel.nanoBananaSketchStrokes.collectAsStateWithLifecycle()
    val canUndoNanoBanana by viewModel.canUndoNanoBanana.collectAsStateWithLifecycle()
    val canRedoNanoBanana by viewModel.canRedoNanoBanana.collectAsStateWithLifecycle()
    val nanoBananaPrompt by viewModel.nanoBananaPrompt.collectAsStateWithLifecycle()
    val nanoBananaSelectedStyleId by viewModel.nanoBananaSelectedStyleId.collectAsStateWithLifecycle()
    val nanoBananaMode by viewModel.nanoBananaMode.collectAsStateWithLifecycle()
    val nanoBananaAspectRatio by viewModel.nanoBananaAspectRatio.collectAsStateWithLifecycle()
    val nanoBananaTagText by viewModel.nanoBananaTagText.collectAsStateWithLifecycle()
    val pendingDeepLink by EngageDeepLinkRouter.pendingRoute.collectAsStateWithLifecycle()
    val pendingOpenCloudSync by viewModel.pendingOpenCloudSync.collectAsStateWithLifecycle()

    var showExportSheet by remember { mutableStateOf(false) }
    var freehandDrawingBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var freehandExportWallType by remember { mutableStateOf<WallType?>(null) }
    var showBlackbookSheet by remember { mutableStateOf(false) }
    var showProDialog by remember { mutableStateOf(false) }
    var isPurchasing by remember { mutableStateOf(false) }
    var initialPaywallTab by remember { mutableStateOf(PaywallTab.LIFETIME) }
    var initialShowReviewerCode by remember { mutableStateOf(false) }
    var showCloudSyncDialog by remember { mutableStateOf(false) }
    var showLegalDialog by remember { mutableStateOf(false) }
    var legalDialogInitialTab by remember { mutableStateOf(LegalTab.TERMS) }
    var showTopOverflowMenu by remember { mutableStateOf(false) }
    var pendingProAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var paywallStatusMessage by remember { mutableStateOf<String?>(null) }
    var activeAiReportRequest by remember { mutableStateOf<Triple<AiReportSurface, String, String>?>(null) }

    LaunchedEffect(pendingDeepLink) {
        val route = pendingDeepLink ?: return@LaunchedEffect
        EngageDeepLinkRouter.consume()
        viewModel.consumeDeepLinkRoute(route)
    }

    LaunchedEffect(pendingOpenCloudSync) {
        if (pendingOpenCloudSync) {
            showCloudSyncDialog = true
            viewModel.clearPendingOpenCloudSync()
        }
    }

    fun requirePaidAccess(
        note: String = "🔒 Make any purchase (VIP plan or AI Spray Can pack) to save, export, or print.",
        action: () -> Unit
    ) {
        if (hasPaidAccess) {
            action()
        } else {
            pendingProAction = action
            paywallStatusMessage = note
            initialPaywallTab = PaywallTab.LIFETIME
            showProDialog = true
        }
    }

    fun openAiPaywall(
        note: String = "🔒 AI Studio requires a paid plan or AI Spray Can pack."
    ) {
        paywallStatusMessage = note
        initialPaywallTab = if (wallet.hasPaidAccess) PaywallTab.REFILL else PaywallTab.LIFETIME
        showProDialog = true
    }

    val isFreehandPage = activePage == AppNavigationPage.FREEHAND_CANVAS
    val isWildstylePage = activePage == AppNavigationPage.WILDSTYLE_STUDIO
    val hideTopAppBar = isFreehandPage || isWildstylePage

    Column(modifier = modifier.fillMaxSize()) {
        Scaffold(
            topBar = {
                if (!hideTopAppBar) {
                    TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xFFFF50B4))
                        ) {
                            Icon(
                                imageVector = Icons.Default.FormatPaint,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "PROJECT GRAFFITI",
                            fontWeight = FontWeight.Black,
                            fontSize = 17.sp,
                            letterSpacing = 1.sp,
                            color = Color.White
                        )
                    }
                },
                actions = {
                    // Header Credit Pill (🔒 FREE • DRAW, 🎨 PAID • X AI, 👑 PRO • 110 AI, or 👑 PRO • ∞ AI)
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                if (wallet.hasPaidAccess) Color(0xFF1E293B) else Color(0xFFFACC15).copy(alpha = 0.15f)
                            )
                            .border(
                                1.dp,
                                if (wallet.hasPaidAccess) Color(0xFF00E5FF) else Color(0xFFFACC15),
                                RoundedCornerShape(16.dp)
                            )
                            .clickable { showProDialog = true }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                            .testTag("action_credit_pill")
                    ) {
                        val pillText = when {
                            !wallet.hasPaidAccess -> "🔒 FREE • DRAW"
                            wallet.canUseByok -> "👑 PRO • ∞ AI"
                            wallet.isProUnlocked -> "👑 PRO • ${wallet.aiCredits} AI"
                            else -> "🎨 PAID • ${wallet.aiCredits} AI"
                        }
                        Text(
                            text = pillText,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Black,
                            color = if (wallet.hasPaidAccess) Color(0xFF00E5FF) else Color(0xFFFACC15)
                        )
                    }

                    Spacer(modifier = Modifier.width(2.dp))

                    // Street Artist Pro Pass VIP Trigger
                    IconButton(
                        onClick = { showProDialog = true },
                        modifier = Modifier.testTag("action_pro_pass")
                    ) {
                        BadgedBox(
                            badge = {
                                if (!isProSubscribed) {
                                    Badge(
                                        containerColor = Color(0xFFFF50B4),
                                        contentColor = Color.White
                                    ) {
                                        Text(
                                            text = "VIP",
                                            fontSize = 7.5.sp,
                                            fontWeight = FontWeight.Black
                                        )
                                    }
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = "Unlock Street Pro Pass",
                                tint = if (isProSubscribed) Color(0xFF00DCFF) else Color(0xFFFFDC00)
                            )
                        }
                    }

                    // Direct Account / Profile IconButton in TopAppBar
                    IconButton(
                        onClick = {
                            viewModel.clearAuthMessages()
                            showCloudSyncDialog = true
                        },
                        modifier = Modifier.testTag("action_account_profile")
                    ) {
                        Icon(
                            imageVector = Icons.Default.AccountCircle,
                            contentDescription = "Artist Profile & Sign In",
                            tint = if (currentUser != null) Color(0xFF8CFF50) else Color(0xFF00DCFF)
                        )
                    }

                    // Blackbook gallery button with count badge
                    IconButton(
                        onClick = { showBlackbookSheet = true },
                        modifier = Modifier.testTag("action_blackbook")
                    ) {
                        BadgedBox(
                            badge = {
                                if (savedCreations.isNotEmpty()) {
                                    Badge(
                                        containerColor = Color(0xFF00DCFF),
                                        contentColor = Color.Black
                                    ) {
                                        Text(
                                            text = "${savedCreations.size}",
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Collections,
                                contentDescription = "Blackbook Gallery",
                                tint = Color(0xFFC7CBD8)
                            )
                        }
                    }

                    // Overflow Menu Button (Cloud Sync, Terms of Service, Privacy Policy, VIP Pass)
                    Box {
                        IconButton(
                            onClick = { showTopOverflowMenu = true },
                            modifier = Modifier.testTag("action_more_menu")
                        ) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = "More Options & Legal",
                                tint = Color(0xFFC7CBD8)
                            )
                        }

                        DropdownMenu(
                            expanded = showTopOverflowMenu,
                            onDismissRequest = { showTopOverflowMenu = false },
                            modifier = Modifier
                                .background(Color(0xFF1B1E2D))
                                .border(1.dp, Color(0xFF2B3145), RoundedCornerShape(8.dp))
                        ) {
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(
                                            text = "Artist Profile & Account",
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White
                                        )
                                        Text(
                                            text = if (currentUser != null) {
                                                val name = userProfile?.displayName ?: currentUser?.displayName ?: currentUser?.email ?: "Connected"
                                                "Signed in: ${name.take(22)}"
                                            } else {
                                                "Sign in • Save tokens & VIP"
                                            },
                                            fontSize = 10.sp,
                                            color = Color(0xFF8E95AA)
                                        )
                                    }
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (currentUser != null) Icons.Default.CloudDone else Icons.Default.CloudSync,
                                        contentDescription = null,
                                        tint = if (currentUser != null) Color(0xFF8CFF50) else Color(0xFF00DCFF),
                                        modifier = Modifier.size(20.dp)
                                    )
                                },
                                onClick = {
                                    showTopOverflowMenu = false
                                    showCloudSyncDialog = true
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
                                    showTopOverflowMenu = false
                                    legalDialogInitialTab = LegalTab.TERMS
                                    showLegalDialog = true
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
                                    showTopOverflowMenu = false
                                    legalDialogInitialTab = LegalTab.PRIVACY
                                    showLegalDialog = true
                                },
                                modifier = Modifier.testTag("menu_privacy_policy")
                            )

                            HorizontalDivider(color = Color(0xFF262B3D))

                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = if (isProSubscribed) "Street Artist VIP Active 👑" else "Street Artist VIP Pass (From $4.99/yr)",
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
                                    showTopOverflowMenu = false
                                    initialPaywallTab = PaywallTab.LIFETIME
                                    initialShowReviewerCode = false
                                    showProDialog = true
                                },
                                modifier = Modifier.testTag("menu_pro_pass")
                            )

                            HorizontalDivider(color = Color(0xFF262B3D))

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
                                    showTopOverflowMenu = false
                                    initialPaywallTab = PaywallTab.LIFETIME
                                    initialShowReviewerCode = true
                                    showProDialog = true
                                },
                                modifier = Modifier.testTag("menu_reviewer_access")
                            )

                            HorizontalDivider(color = Color(0xFF262B3D))

                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "Rate Project Graffiti ⭐",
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
                                    showTopOverflowMenu = false
                                    viewModel.openRateUsDialog()
                                },
                                modifier = Modifier.testTag("menu_rate_app")
                            )

                            val showPrivacyOptions = remember(showTopOverflowMenu) {
                                try {
                                    com.example.ads.AdsConsent.isPrivacyOptionsRequired(context)
                                } catch (_: Throwable) {
                                    false
                                }
                            }
                            if (showPrivacyOptions) {
                                HorizontalDivider(color = Color(0xFF262B3D))
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = "Privacy options",
                                            fontSize = 13.sp,
                                            color = Color.White
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.Policy,
                                            contentDescription = null,
                                            tint = Color(0xFF94A3B8),
                                            modifier = Modifier.size(18.dp)
                                        )
                                    },
                                    onClick = {
                                        showTopOverflowMenu = false
                                        (context.findActivity() ?: MainActivity.getInstance())?.let { act ->
                                            com.example.ads.AdsConsent.showPrivacyOptions(act)
                                        }
                                    },
                                    modifier = Modifier.testTag("menu_privacy_options")
                                )
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color(0xFF14141C)
                )
                )
            }
        },
        snackbarHost = {
            SnackbarHost(
                snackbarHostState,
                modifier = if (isFreehandPage && isAdFree) Modifier.navigationBarsPadding() else Modifier
            )
        },
        containerColor = Color(0xFF14141C),
        contentWindowInsets = when {
            isFreehandPage -> WindowInsets(0, 0, 0, 0)
            !isAdFree -> WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
            else -> WindowInsets.safeDrawing
        },
        modifier = Modifier
            .weight(1f)
            .fillMaxWidth()
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
        ) {
            val isTablet = maxWidth >= 600.dp
            Column(
                modifier = Modifier
                    .fillMaxSize()
            ) {
            // ---- Top Page Selector Navigation Tabs (hidden on full-screen Freehand Canvas) ----
            if (!isFreehandPage) {
                val currentTabIndex = when (activePage) {
                    AppNavigationPage.FREEHAND_CANVAS -> 0
                    AppNavigationPage.WILDSTYLE_STUDIO -> 1
                    AppNavigationPage.NANO_BANANA_AI -> 2
                }
                TabRow(
                    selectedTabIndex = currentTabIndex,
                    containerColor = Color(0xFF141724),
                    contentColor = Color(0xFF00DCFF),
                    indicator = { tabPositions ->
                        TabRowDefaults.SecondaryIndicator(
                            modifier = Modifier.tabIndicatorOffset(tabPositions[currentTabIndex]),
                            color = when (activePage) {
                                AppNavigationPage.FREEHAND_CANVAS -> Color(0xFF00DCFF)
                                AppNavigationPage.WILDSTYLE_STUDIO -> Color(0xFFFF50B4)
                                AppNavigationPage.NANO_BANANA_AI -> Color(0xFFFFDC00)
                            },
                            height = 3.dp
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(42.dp)
                        .border(1.dp, Color(0xFF222638))
                ) {
                    Tab(
                        selected = activePage == AppNavigationPage.FREEHAND_CANVAS,
                        onClick = { viewModel.setNavigationPage(AppNavigationPage.FREEHAND_CANVAS) },
                        modifier = Modifier
                            .height(42.dp)
                            .testTag("tab_freehand_canvas"),
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Brush,
                                    contentDescription = null,
                                    tint = if (activePage == AppNavigationPage.FREEHAND_CANVAS) Color(0xFF00DCFF) else Color(0xFF7E8498),
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "FREEHAND",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Black,
                                    color = if (activePage == AppNavigationPage.FREEHAND_CANVAS) Color(0xFF00DCFF) else Color(0xFF7E8498)
                                )
                            }
                        }
                    )

                    Tab(
                        selected = activePage == AppNavigationPage.WILDSTYLE_STUDIO,
                        onClick = { viewModel.setNavigationPage(AppNavigationPage.WILDSTYLE_STUDIO) },
                        modifier = Modifier
                            .height(42.dp)
                            .testTag("tab_wildstyle_studio"),
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.AutoAwesome,
                                    contentDescription = null,
                                    tint = if (activePage == AppNavigationPage.WILDSTYLE_STUDIO) Color(0xFFFF50B4) else Color(0xFF7E8498),
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "WILDSTYLE",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Black,
                                    color = if (activePage == AppNavigationPage.WILDSTYLE_STUDIO) Color(0xFFFF50B4) else Color(0xFF7E8498)
                                )
                            }
                        }
                    )

                    Tab(
                        selected = activePage == AppNavigationPage.NANO_BANANA_AI,
                        onClick = { viewModel.setNavigationPage(AppNavigationPage.NANO_BANANA_AI) },
                        modifier = Modifier
                            .height(42.dp)
                            .testTag("tab_nano_banana_ai"),
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("🍌", fontSize = 12.sp)
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "NANO BANANA",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Black,
                                    color = if (activePage == AppNavigationPage.NANO_BANANA_AI) Color(0xFFFFDC00) else Color(0xFF7E8498)
                                )
                            }
                        }
                    )
                }
            }

            // ---- Active Page Display ----
            when (activePage) {
                AppNavigationPage.FREEHAND_CANVAS -> {
                    FreehandDrawingCanvas(
                        isProSubscribed = isProSubscribed,
                        hasPaidAccess = hasPaidAccess,
                        onSaveRequested = { bitmap, wallType ->
                            requirePaidAccess {
                                viewModel.saveDrawnArtwork(context, bitmap, wallType) { success, msg ->
                                    scope.launch {
                                        snackbarHostState.showSnackbar(msg)
                                    }
                                    if (success) {
                                        (context.findActivity() ?: MainActivity.getInstance())?.let { act -> viewModel.requestInAppReview(act) }
                                    }
                                }
                            }
                        },
                        onRequirePro = {
                            paywallStatusMessage = "🔒 Make any purchase (VIP plan or AI Spray Can pack) to save, print, or unlock VIP tools."
                            initialPaywallTab = PaywallTab.LIFETIME
                            showProDialog = true
                        },
                        onOpenStickerPrint = { drawingBmp, wallType ->
                            requirePaidAccess {
                                freehandDrawingBitmap = drawingBmp
                                freehandExportWallType = wallType
                                showExportSheet = true
                            }
                        },
                        onSwitchPage = { targetPage ->
                            viewModel.setNavigationPage(targetPage)
                        },
                        onOpenBlackbook = { showBlackbookSheet = true },
                        onOpenCloudSync = { showCloudSyncDialog = true },
                        onOpenTerms = {
                            legalDialogInitialTab = LegalTab.TERMS
                            showLegalDialog = true
                        },
                        onOpenPrivacy = {
                            legalDialogInitialTab = LegalTab.PRIVACY
                            showLegalDialog = true
                        },
                        onOpenReviewerAccess = {
                            initialPaywallTab = PaywallTab.LIFETIME
                            initialShowReviewerCode = true
                            showProDialog = true
                        },
                        onOpenRateApp = { viewModel.openRateUsDialog() },
                        savedCount = savedCreations.size,
                        wallet = wallet,
                        isBannerAdVisible = !isAdFree,
                        accountLabel = userProfile?.displayName
                            ?: currentUser?.displayName
                            ?: currentUser?.email?.substringBefore('@'),
                        isSignedIn = currentUser != null,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                AppNavigationPage.WILDSTYLE_STUDIO -> {
                    WildstyleStudioPage(
                        config = config,
                        isProSubscribed = isProSubscribed,
                        hasPaidAccess = hasPaidAccess,
                        presetTags = presetTags,
                        onUpdateConfig = { newConfig ->
                            viewModel.updateConfig(newConfig)
                        },
                        onRandomize = { viewModel.randomize(recordHistory = false) },
                        onReshuffleSplats = { viewModel.reshuffleSplats(recordHistory = false) },
                        onSaveRequested = {
                            requirePaidAccess {
                                showExportSheet = true
                            }
                        },
                        onSavePdfRequested = {
                            requirePaidAccess {
                                viewModel.saveToPdf(context) { success, message, uri ->
                                    scope.launch {
                                        val result = snackbarHostState.showSnackbar(
                                            message = message,
                                            actionLabel = if (uri != null) "OPEN" else null
                                        )
                                        if (result == SnackbarResult.ActionPerformed && uri != null) {
                                            viewModel.openPdf(context, uri)
                                        }
                                    }
                                }
                            }
                        },
                        onSaveBlackbookRequested = {
                            requirePaidAccess {
                                viewModel.saveToBlackbook { _, msg ->
                                    scope.launch {
                                        snackbarHostState.showSnackbar(msg)
                                    }
                                }
                            }
                        },
                        onShareRequested = {
                            requirePaidAccess {
                                viewModel.shareGraffiti(context)
                            }
                        },
                        onRequirePro = {
                            paywallStatusMessage = "🔒 Make any purchase (VIP plan or AI Spray Can pack) to save, print, or unlock VIP tools."
                            initialPaywallTab = PaywallTab.LIFETIME
                            showProDialog = true
                        },
                        onSwitchToDrawingCanvas = {
                            viewModel.setNavigationPage(AppNavigationPage.FREEHAND_CANVAS)
                        },
                        wallet = wallet,
                        hasCustomWall = customWallBitmap != null,
                        isGeneratingCharacter = isGeneratingCharacter,
                        isExternalAiBusy = nanoBananaUiState is NanoBananaUiState.Loading,
                        onClearCustomWall = { viewModel.clearCustomWallBitmap() },
                        onGenerateGeminiDesign = { prompt, cb ->
                            viewModel.generateGeminiDesignWithCap(
                                prompt = prompt,
                                onOutOfCredits = { openAiPaywall() },
                                onError = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
                                onResult = cb
                            )
                        },
                        onSuggestGeminiTags = { theme, cb ->
                            viewModel.suggestGeminiTagsWithCap(
                                theme = theme,
                                onOutOfCredits = { openAiPaywall() },
                                onError = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
                                onResult = cb
                            )
                        },
                        onGenerateCustomCharacter = { prompt, onSprayCan, cb ->
                            viewModel.generateCustomCharacterSticker(
                                prompt = prompt,
                                onSprayCan = onSprayCan,
                                applyToPiece = true,
                                onOutOfCredits = { openAiPaywall() },
                                onComplete = { ok, msg ->
                                    scope.launch { snackbarHostState.showSnackbar(msg) }
                                    cb(ok, msg)
                                }
                            )
                        },
                        onRequireAiUpgrade = { note -> openAiPaywall(note) },
                        onReportAi = { surface, promptExcerpt, modelName ->
                            activeAiReportRequest = Triple(surface, promptExcerpt, modelName)
                        },
                        canUndo = canUndoWildstyle,
                        canRedo = canRedoWildstyle,
                        onUndo = { viewModel.undoWildstyle() },
                        onRedo = { viewModel.redoWildstyle() },
                        onDeletePiece = { viewModel.deleteWildstylePiece() },
                        onCommitSnapshot = { preCfg -> viewModel.commitWildstyleConfigSnapshot(preCfg) },
                        onSelectTemplate = { template -> viewModel.selectWildstyleTemplate(template) },
                        onOpenAccountProfile = {
                            viewModel.clearAuthMessages()
                            showCloudSyncDialog = true
                        },
                        isSignedIn = currentUser != null,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                AppNavigationPage.NANO_BANANA_AI -> {
                    var fallbackCanvasBitmap by remember { mutableStateOf<Bitmap?>(null) }
                    LaunchedEffect(nanoBananaMode, nanoBananaUiState, config) {
                        val hasEditableMural = (nanoBananaUiState as? NanoBananaUiState.Success)?.isCharacterSticker == false
                        if (nanoBananaMode == NanoBananaMode.EDIT_IMAGE && !hasEditableMural) {
                            fallbackCanvasBitmap = withContext(Dispatchers.Default) {
                                GraffitiRenderer.createBitmap(config, width = 1200, height = 900, context = context)
                            }
                        }
                    }
                    NanoBananaAiStudioPage(
                        uiState = nanoBananaUiState,
                        isProSubscribed = isProSubscribed,
                        hasPaidAccess = hasPaidAccess,
                        wallet = wallet,
                        currentCanvasBitmap = (nanoBananaUiState as? NanoBananaUiState.Success)
                            ?.takeIf { !it.isCharacterSticker }?.bitmap
                            ?: fallbackCanvasBitmap
                            ?: (nanoBananaUiState as? NanoBananaUiState.Success)?.bitmap,
                        onGenerateRequested = { prompt ->
                            viewModel.generateNanoBananaArt(
                                promptText = prompt,
                                tagText = nanoBananaTagText.ifBlank { null },
                                aspectRatio = nanoBananaAspectRatio
                            )
                        },
                        onEditRequested = { inputBitmap, instruction ->
                            viewModel.editNanoBananaArt(inputBitmap, instruction)
                        },
                        onApplyWallBackground = { bitmap ->
                            viewModel.applyCustomWallBitmap(bitmap)
                            scope.launch {
                                snackbarHostState.showSnackbar("Wall Background applied! Switched to Wildstyle Studio.")
                            }
                            viewModel.setNavigationPage(AppNavigationPage.WILDSTYLE_STUDIO)
                        },
                        onSaveToGallery = { bitmap ->
                            requirePaidAccess {
                                viewModel.saveNanoBananaToGallery(context, bitmap) { success, msg ->
                                    scope.launch { snackbarHostState.showSnackbar(msg) }
                                    if (success) {
                                        (context.findActivity() ?: MainActivity.getInstance())?.let { act -> viewModel.requestInAppReview(act) }
                                    }
                                }
                            }
                        },
                        onShareArtwork = { bitmap, prompt ->
                            requirePaidAccess {
                                viewModel.shareNanoBananaArtwork(context, bitmap, prompt)
                            }
                        },
                        onRequirePro = { openAiPaywall() },
                        onGenerateCharacterRequested = { prompt, onSprayCan ->
                            viewModel.generateCustomCharacterSticker(
                                prompt = prompt,
                                onSprayCan = onSprayCan,
                                applyToPiece = false,
                                onOutOfCredits = { openAiPaywall() }
                            )
                        },
                        onApplyCharacterSticker = { bitmap, prompt ->
                            viewModel.attachCharacterBitmapToPiece(bitmap, prompt)
                            viewModel.setNavigationPage(AppNavigationPage.WILDSTYLE_STUDIO)
                            scope.launch {
                                snackbarHostState.showSnackbar("Character sticker added to your piece! 🎭")
                            }
                        },
                        onReportAi = { surface, promptExcerpt, modelName ->
                            activeAiReportRequest = Triple(surface, promptExcerpt, modelName)
                        },
                        selectedMascot = config.mascot,
                        onSaveToBlackbook = { bitmap, prompt ->
                            requirePaidAccess {
                                viewModel.saveNanoBananaToBlackbook(bitmap, prompt) { success, msg ->
                                    scope.launch { snackbarHostState.showSnackbar(msg) }
                                    if (success) {
                                        (context.findActivity() ?: MainActivity.getInstance())?.let { act -> viewModel.requestInAppReview(act) }
                                    }
                                }
                            }
                        },
                        onGenerateStyledRequested = { prompt, style ->
                            viewModel.generateNanoBananaArt(
                                promptText = prompt,
                                styleName = style.name,
                                stylePrompt = style.prompt,
                                tagText = nanoBananaTagText.ifBlank { null },
                                aspectRatio = nanoBananaAspectRatio
                            )
                        },
                        onGenerateWithOptions = { prompt, style, tagWord, ratio, sketchBmp ->
                            viewModel.generateNanoBananaArt(
                                promptText = prompt,
                                styleName = style?.name,
                                stylePrompt = style?.prompt,
                                tagText = tagWord?.ifBlank { null },
                                aspectRatio = ratio,
                                sketchBitmap = sketchBmp
                            )
                        },
                        sketchStrokes = nanoBananaSketchStrokes,
                        canUndo = canUndoNanoBanana,
                        canRedo = canRedoNanoBanana,
                        onAddSketchStroke = { stroke -> viewModel.addNanoBananaSketchStroke(stroke) },
                        onUndo = { viewModel.undoNanoBanana() },
                        onRedo = { viewModel.redoNanoBanana() },
                        onDeleteWork = { viewModel.deleteNanoBananaWork() },
                        promptText = nanoBananaPrompt,
                        onPromptChange = { prompt -> viewModel.updateNanoBananaPrompt(prompt) },
                        selectedStyleId = nanoBananaSelectedStyleId,
                        onSelectStyle = { style -> viewModel.selectNanoBananaStyle(style) },
                        activeModeOverride = nanoBananaMode,
                        onModeChange = { mode -> viewModel.setNanoBananaMode(mode) },
                        aspectRatio = nanoBananaAspectRatio,
                        onAspectRatioChange = { ratio -> viewModel.setNanoBananaAspectRatio(ratio) },
                        tagText = nanoBananaTagText,
                        onTagTextChange = { tag -> viewModel.updateNanoBananaTagText(tag) },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }
    }

    if (!isAdFree) {
        AdMobBannerBar(
            adUnitId = AdIds.BANNER,
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .testTag("admob_banner_container")
        )
    }
}

    // Export Bottom Sheet (supports both Wildstyle Studio and Freehand Sticker & Print Studio)
    if (showExportSheet) {
        val activeFreehandBmp = freehandDrawingBitmap
        val activeFreehandWall = freehandExportWallType
        val isFreehandExport = activeFreehandBmp != null && activeFreehandWall != null
        val activityContext = context.findActivity() ?: MainActivity.getInstance() ?: context

        ExportBottomSheet(
            onDismiss = {
                showExportSheet = false
                freehandDrawingBitmap = null
                freehandExportWallType = null
            },
            isProSubscribed = isProSubscribed,
            hasPaidAccess = hasPaidAccess,
            enforceSecureFlag = !hasPaidAccess,
            wallet = wallet,
            freeSavesUsed = freeSavesUsed,
            isFreehandMode = isFreehandExport,
            onRequirePro = {
                showExportSheet = false
                freehandDrawingBitmap = null
                freehandExportWallType = null
                paywallStatusMessage = "🔒 Make any purchase (VIP plan or AI Spray Can pack) to save, export, or print."
                initialPaywallTab = PaywallTab.LIFETIME
                showProDialog = true
            },
            onSaveToGallery = { isTransparent ->
                requirePaidAccess {
                    if (isFreehandExport) {
                        val bmp = activeFreehandBmp!!
                        val wall = activeFreehandWall!!
                        viewModel.saveDrawnArtwork(
                            context,
                            bmp,
                            if (isTransparent) WallType.TRANSPARENT else wall
                        ) { success, message ->
                            scope.launch { snackbarHostState.showSnackbar(message) }
                            if (success) {
                                (context.findActivity() ?: MainActivity.getInstance())?.let { act -> viewModel.requestInAppReview(act) }
                            }
                        }
                    } else {
                        viewModel.saveToGallery(context, isTransparent) { success, message ->
                            scope.launch { snackbarHostState.showSnackbar(message) }
                            if (success) {
                                (context.findActivity() ?: MainActivity.getInstance())?.let { act -> viewModel.requestInAppReview(act) }
                            }
                        }
                    }
                }
            },
            onSaveDieCutSticker = {
                requirePaidAccess {
                    if (isFreehandExport) {
                        val bmp = activeFreehandBmp!!
                        val wall = activeFreehandWall!!
                        viewModel.saveFreehandStickerFormat(
                            context,
                            bmp,
                            StickerFormat.DIE_CUT_VINYL,
                            "",
                            wall
                        ) { success, message ->
                            scope.launch { snackbarHostState.showSnackbar(message) }
                            if (success) {
                                (context.findActivity() ?: MainActivity.getInstance())?.let { act -> viewModel.requestInAppReview(act) }
                            }
                        }
                    } else {
                        viewModel.saveDieCutSticker(context) { success, message ->
                            scope.launch { snackbarHostState.showSnackbar(message) }
                            if (success) {
                                (context.findActivity() ?: MainActivity.getInstance())?.let { act -> viewModel.requestInAppReview(act) }
                            }
                        }
                    }
                }
            },
            onSaveStickerFormat = { format ->
                requirePaidAccess {
                    if (isFreehandExport) {
                        val bmp = activeFreehandBmp!!
                        val wall = activeFreehandWall!!
                        viewModel.saveFreehandStickerFormat(context, bmp, format, "", wall) { success, message ->
                            scope.launch { snackbarHostState.showSnackbar(message) }
                            if (success) {
                                (context.findActivity() ?: MainActivity.getInstance())?.let { act -> viewModel.requestInAppReview(act) }
                            }
                        }
                    } else {
                        viewModel.saveStickerFormat(context, format) { success, message ->
                            scope.launch { snackbarHostState.showSnackbar(message) }
                            if (success) {
                                (context.findActivity() ?: MainActivity.getInstance())?.let { act -> viewModel.requestInAppReview(act) }
                            }
                        }
                    }
                }
            },
            onSaveStickerFormatWithLabel = { fmt, label ->
                requirePaidAccess {
                    if (isFreehandExport) {
                        val bmp = activeFreehandBmp!!
                        val wall = activeFreehandWall!!
                        viewModel.saveFreehandStickerFormat(context, bmp, fmt, label, wall) { success, message ->
                            scope.launch { snackbarHostState.showSnackbar(message) }
                            if (success) {
                                (context.findActivity() ?: MainActivity.getInstance())?.let { act -> viewModel.requestInAppReview(act) }
                            }
                        }
                    } else {
                        viewModel.saveStickerFormat(context, fmt, label) { success, message ->
                            scope.launch { snackbarHostState.showSnackbar(message) }
                            if (success) {
                                (context.findActivity() ?: MainActivity.getInstance())?.let { act -> viewModel.requestInAppReview(act) }
                            }
                        }
                    }
                }
            },
            onPrintStickerSheetPdf = { format ->
                requirePaidAccess {
                    if (isFreehandExport) {
                        val bmp = activeFreehandBmp!!
                        val wall = activeFreehandWall!!
                        viewModel.saveStickerSheetPdf(
                            context,
                            format,
                            StickerSheetLayout.UP_6,
                            "",
                            freehandBitmap = bmp,
                            freehandWallType = wall
                        ) { success, message, uri ->
                            scope.launch {
                                val result = snackbarHostState.showSnackbar(
                                    message = message,
                                    actionLabel = if (uri != null) "OPEN" else null
                                )
                                if (result == SnackbarResult.ActionPerformed && uri != null) {
                                    viewModel.openPdf(context, uri)
                                }
                            }
                            if (success) {
                                (context.findActivity() ?: MainActivity.getInstance())?.let { act -> viewModel.requestInAppReview(act) }
                            }
                        }
                    } else {
                        viewModel.saveStickerSheetPdf(context, format) { success, message, uri ->
                            scope.launch {
                                val result = snackbarHostState.showSnackbar(
                                    message = message,
                                    actionLabel = if (uri != null) "OPEN" else null
                                )
                                if (result == SnackbarResult.ActionPerformed && uri != null) {
                                    viewModel.openPdf(context, uri)
                                }
                            }
                            if (success) {
                                (context.findActivity() ?: MainActivity.getInstance())?.let { act -> viewModel.requestInAppReview(act) }
                            }
                        }
                    }
                }
            },
            onSaveStickerSheetLayoutPdf = { fmt, layout, label ->
                requirePaidAccess {
                    if (isFreehandExport) {
                        val bmp = activeFreehandBmp!!
                        val wall = activeFreehandWall!!
                        viewModel.saveStickerSheetPdf(
                            context,
                            fmt,
                            layout,
                            label,
                            freehandBitmap = bmp,
                            freehandWallType = wall
                        ) { success, message, uri ->
                            scope.launch {
                                val result = snackbarHostState.showSnackbar(
                                    message = message,
                                    actionLabel = if (uri != null) "OPEN" else null
                                )
                                if (result == SnackbarResult.ActionPerformed && uri != null) {
                                    viewModel.openPdf(context, uri)
                                }
                            }
                            if (success) {
                                (context.findActivity() ?: MainActivity.getInstance())?.let { act -> viewModel.requestInAppReview(act) }
                            }
                        }
                    } else {
                        viewModel.saveStickerSheetPdf(context, fmt, layout, label) { success, message, uri ->
                            scope.launch {
                                val result = snackbarHostState.showSnackbar(
                                    message = message,
                                    actionLabel = if (uri != null) "OPEN" else null
                                )
                                if (result == SnackbarResult.ActionPerformed && uri != null) {
                                    viewModel.openPdf(context, uri)
                                }
                            }
                            if (success) {
                                (context.findActivity() ?: MainActivity.getInstance())?.let { act -> viewModel.requestInAppReview(act) }
                            }
                        }
                    }
                }
            },
            onPrintDirect = { fmt, layout, label ->
                requirePaidAccess {
                    if (isFreehandExport) {
                        val bmp = activeFreehandBmp!!
                        val wall = activeFreehandWall!!
                        viewModel.printStickerSheetDirect(
                            activityContext,
                            fmt,
                            layout,
                            label,
                            freehandBitmap = bmp,
                            freehandWallType = wall
                        ) { success, message ->
                            scope.launch { snackbarHostState.showSnackbar(message) }
                            if (success) {
                                (context.findActivity() ?: MainActivity.getInstance())?.let { act -> viewModel.requestInAppReview(act) }
                            }
                        }
                    } else {
                        viewModel.printStickerSheetDirect(activityContext, fmt, layout, label) { success, message ->
                            scope.launch { snackbarHostState.showSnackbar(message) }
                            if (success) {
                                (context.findActivity() ?: MainActivity.getInstance())?.let { act -> viewModel.requestInAppReview(act) }
                            }
                        }
                    }
                }
            },
            onSaveToPdf = {
                requirePaidAccess {
                    if (isFreehandExport) {
                        val bmp = activeFreehandBmp!!
                        val wall = activeFreehandWall!!
                        viewModel.saveStickerSheetPdf(
                            context,
                            StickerFormat.DIE_CUT_VINYL,
                            StickerSheetLayout.UP_1,
                            "",
                            freehandBitmap = bmp,
                            freehandWallType = wall
                        ) { success, message, uri ->
                            scope.launch {
                                val result = snackbarHostState.showSnackbar(
                                    message = message,
                                    actionLabel = if (uri != null) "OPEN" else null
                                )
                                if (result == SnackbarResult.ActionPerformed && uri != null) {
                                    viewModel.openPdf(context, uri)
                                }
                            }
                            if (success) {
                                (context.findActivity() ?: MainActivity.getInstance())?.let { act -> viewModel.requestInAppReview(act) }
                            }
                        }
                    } else {
                        viewModel.saveToPdf(context) { success, message, uri ->
                            scope.launch {
                                val result = snackbarHostState.showSnackbar(
                                    message = message,
                                    actionLabel = if (uri != null) "OPEN" else null
                                )
                                if (result == SnackbarResult.ActionPerformed && uri != null) {
                                    viewModel.openPdf(context, uri)
                                }
                            }
                            if (success) {
                                (context.findActivity() ?: MainActivity.getInstance())?.let { act -> viewModel.requestInAppReview(act) }
                            }
                        }
                    }
                }
            },
            onShare = { isTransparent ->
                requirePaidAccess {
                    if (isFreehandExport) {
                        val bmp = activeFreehandBmp!!
                        val wall = activeFreehandWall!!
                        viewModel.shareFreehandArtwork(context, bmp, wall, isTransparent)
                    } else {
                        viewModel.shareGraffiti(context, isTransparent)
                    }
                }
            },
            onShareStickerFormat = { format ->
                requirePaidAccess {
                    if (isFreehandExport) {
                        val bmp = activeFreehandBmp!!
                        val wall = activeFreehandWall!!
                        viewModel.shareFreehandStickerFormat(context, bmp, format, "", wall)
                    } else {
                        viewModel.shareStickerFormat(context, format)
                    }
                }
            },
            onShareStickerFormatWithLabel = { fmt, label ->
                requirePaidAccess {
                    if (isFreehandExport) {
                        val bmp = activeFreehandBmp!!
                        val wall = activeFreehandWall!!
                        viewModel.shareFreehandStickerFormat(context, bmp, fmt, label, wall)
                    } else {
                        viewModel.shareStickerFormat(context, fmt, label)
                    }
                }
            },
            onShareStickerSheetPdf = { fmt, layout, label ->
                requirePaidAccess {
                    if (isFreehandExport) {
                        val bmp = activeFreehandBmp!!
                        val wall = activeFreehandWall!!
                        viewModel.shareStickerSheetPdf(
                            context,
                            fmt,
                            layout,
                            label,
                            freehandBitmap = bmp,
                            freehandWallType = wall
                        )
                    } else {
                        viewModel.shareStickerSheetPdf(context, fmt, layout, label)
                    }
                }
            },
            onSharePdf = {
                requirePaidAccess {
                    if (isFreehandExport) {
                        val bmp = activeFreehandBmp!!
                        val wall = activeFreehandWall!!
                        viewModel.shareStickerSheetPdf(
                            context,
                            StickerFormat.DIE_CUT_VINYL,
                            StickerSheetLayout.UP_1,
                            "",
                            freehandBitmap = bmp,
                            freehandWallType = wall
                        )
                    } else {
                        viewModel.sharePdf(context)
                    }
                }
            },
            onSaveToBlackbook = {
                requirePaidAccess {
                    if (isFreehandExport) {
                        val wall = activeFreehandWall!!
                        viewModel.saveDrawnToBlackbook("Freehand Piece", wall) { ok, msg ->
                            scope.launch {
                                snackbarHostState.showSnackbar(msg)
                            }
                            if (ok) {
                                (context.findActivity() ?: MainActivity.getInstance())?.let { act -> viewModel.requestInAppReview(act) }
                            }
                        }
                    } else {
                        viewModel.saveToBlackbook { ok, msg ->
                            scope.launch {
                                snackbarHostState.showSnackbar(msg)
                            }
                            if (ok) {
                                (context.findActivity() ?: MainActivity.getInstance())?.let { act -> viewModel.requestInAppReview(act) }
                            }
                        }
                    }
                }
            }
        )
    }

    // Blackbook Bottom Sheet
    if (showBlackbookSheet) {
        BlackbookBottomSheet(
            savedList = savedCreations,
            onDismiss = { showBlackbookSheet = false },
            onLoad = { item ->
                viewModel.loadSaved(item)
                val targetPage = if (item.fontStyleName == SavedGraffiti.FONT_STYLE_NANO_BANANA_AI) {
                    AppNavigationPage.NANO_BANANA_AI
                } else {
                    AppNavigationPage.WILDSTYLE_STUDIO
                }
                viewModel.setNavigationPage(targetPage)
                scope.launch {
                    snackbarHostState.showSnackbar("Loaded '${item.text}' from Blackbook")
                }
            },
            onDelete = { id ->
                viewModel.deleteSaved(id)
            },
            currentUser = currentUser,
            isSyncing = isSyncing,
            onOpenCloudSync = { showCloudSyncDialog = true },
            onOpenTerms = {
                legalDialogInitialTab = LegalTab.TERMS
                showLegalDialog = true
            },
            onOpenPrivacy = {
                legalDialogInitialTab = LegalTab.PRIVACY
                showLegalDialog = true
            },
            enforceSecureFlag = !hasPaidAccess,
            hasPaidAccess = hasPaidAccess,
            onShare = { item ->
                requirePaidAccess {
                    viewModel.shareSavedItem(context, item)
                }
            },
            onExport = { item ->
                requirePaidAccess {
                    viewModel.loadSaved(item)
                    showBlackbookSheet = false
                    showExportSheet = true
                }
            },
            onRequirePro = {
                showBlackbookSheet = false
                paywallStatusMessage = "🔒 Make any purchase (VIP plan or AI Spray Can pack) to export or share saved pieces."
                initialPaywallTab = PaywallTab.LIFETIME
                showProDialog = true
            }
        )
    }

    // Lifetime VIP Pass & AI Paint Store Dialog
    val storeCatalog by viewModel.storeCatalogState.collectAsStateWithLifecycle()
    LaunchedEffect(showProDialog) {
        if (showProDialog) {
            viewModel.refreshStoreCatalog()
        }
    }
    if (showProDialog) {
        val activity = context.findActivity() ?: MainActivity.getInstance()
        ProSubscriptionDialog(
            onDismiss = {
                showProDialog = false
                isPurchasing = false
                pendingProAction = null
                paywallStatusMessage = null
                initialPaywallTab = PaywallTab.LIFETIME
                initialShowReviewerCode = false
            },
            wallet = wallet,
            initialTab = initialPaywallTab,
            storeCatalog = storeCatalog,
            externalStatusMessage = paywallStatusMessage,
            enforceSecureFlag = !hasPaidAccess,
            isAdFree = isAdFree,
            initialShowReviewerCode = initialShowReviewerCode,
            isPurchasing = isPurchasing,
            accountDisplayName = userProfile?.displayName ?: currentUser?.displayName,
            accountEmail = currentUser?.email,
            onOpenAccountLogin = {
                showProDialog = false
                viewModel.clearAuthMessages()
                showCloudSyncDialog = true
            },
            onSubmitReviewerCode = { code ->
                val ok = viewModel.unlockPlayReviewerAccess(code)
                if (ok) {
                    showProDialog = false
                    isPurchasing = false
                    initialShowReviewerCode = false
                    paywallStatusMessage = null
                    val pending = pendingProAction
                    pendingProAction = null
                    pending?.invoke()
                    scope.launch {
                        snackbarHostState.showSnackbar("Review access unlocked: All-City Legend + 50 AI credits.")
                    }
                }
                ok
            },
            onPurchaseSku = { skuId ->
                if (isPurchasing) return@ProSubscriptionDialog
                if (activity != null) {
                    isPurchasing = true
                    viewModel.purchaseSku(
                        activity = activity,
                        skuId = skuId,
                        onSuccess = {
                            isPurchasing = false
                            showProDialog = false
                            paywallStatusMessage = null
                            val pending = pendingProAction
                            pendingProAction = null
                            pending?.invoke()
                            scope.launch {
                                snackbarHostState.showSnackbar("🎉 Purchase successful! Thank you for supporting Project Graffiti.")
                            }
                        },
                        onError = { message ->
                            isPurchasing = false
                            paywallStatusMessage = message
                            scope.launch {
                                snackbarHostState.showSnackbar(message)
                            }
                        }
                    )
                } else {
                    isPurchasing = false
                    val missingActMsg = "Unable to open Google Play checkout from this screen. Please try again from the main screen."
                    paywallStatusMessage = missingActMsg
                    scope.launch {
                        snackbarHostState.showSnackbar(missingActMsg)
                    }
                }
            },
            onWatchRewardedAd = {
                if (activity != null) {
                    viewModel.showRewardedAd(
                        activity = activity,
                        onRewardGranted = {
                            val earnedMsg = "🍌 +1 AI Paint Can earned!"
                            paywallStatusMessage = earnedMsg
                            scope.launch {
                                snackbarHostState.showSnackbar(earnedMsg)
                            }
                        },
                        onUnavailable = { message ->
                            paywallStatusMessage = message
                            scope.launch {
                                snackbarHostState.showSnackbar(message)
                            }
                        }
                    )
                } else {
                    val missingActMsg = "Unable to show rewarded video from this screen. Please try again."
                    paywallStatusMessage = missingActMsg
                    scope.launch {
                        snackbarHostState.showSnackbar(missingActMsg)
                    }
                }
            },
            onSaveApiKey = { apiKey ->
                viewModel.setCustomGeminiApiKey(apiKey)
                paywallStatusMessage = "Personal API Key saved! Unlimited AI enabled."
                scope.launch {
                    snackbarHostState.showSnackbar("Personal API Key saved! Unlimited AI enabled.")
                }
            },
            onRestore = {
                viewModel.restoreSubscription { message ->
                    paywallStatusMessage = message
                    scope.launch {
                        snackbarHostState.showSnackbar(message)
                    }
                }
            },
            onOpenTerms = {
                legalDialogInitialTab = LegalTab.TERMS
                showLegalDialog = true
            },
            onOpenPrivacy = {
                legalDialogInitialTab = LegalTab.PRIVACY
                showLegalDialog = true
            }
        )
    }

    // Terms of Service and Privacy Policy Dialog
    if (showLegalDialog) {
        LegalDocsDialog(
            initialTab = legalDialogInitialTab,
            onDismiss = { showLegalDialog = false },
            enforceSecureFlag = !hasPaidAccess
        )
    }

    // Firebase Artist Profile, Account & Cloud Sync Dialog
    if (showCloudSyncDialog) {
        CloudSyncDialog(
            currentUser = currentUser,
            isSyncing = isSyncing,
            lastSyncTime = lastSyncTime,
            userProfile = userProfile,
            wallet = wallet,
            isAuthenticating = isAuthenticating,
            authErrorMessage = authErrorMessage,
            authStatusMessage = authStatusMessage,
            onSignIn = {
                viewModel.signInWithGoogle(
                    context = context,
                    onSuccess = { user ->
                        scope.launch {
                            snackbarHostState.showSnackbar("Signed in as ${user.displayName ?: user.email ?: "Artist"}! Profile & tokens synced.")
                        }
                    },
                    onError = { err ->
                        scope.launch {
                            snackbarHostState.showSnackbar("Sign-in notice: $err")
                        }
                    }
                )
            },
            onSignUpWithEmail = { displayName, email, password ->
                viewModel.signUpWithEmail(
                    displayName = displayName,
                    email = email,
                    password = password,
                    onSuccess = {
                        scope.launch {
                            snackbarHostState.showSnackbar("Artist profile created for $displayName!")
                        }
                    },
                    onError = { err ->
                        scope.launch {
                            snackbarHostState.showSnackbar(err)
                        }
                    }
                )
            },
            onSignInWithEmail = { email, password ->
                viewModel.signInWithEmail(
                    email = email,
                    password = password,
                    onSuccess = { user ->
                        scope.launch {
                            snackbarHostState.showSnackbar("Welcome back, ${user.displayName ?: email}! Tokens & plan synced.")
                        }
                    },
                    onError = { err ->
                        scope.launch {
                            snackbarHostState.showSnackbar(err)
                        }
                    }
                )
            },
            onSendPasswordReset = { email ->
                viewModel.sendPasswordReset(email) { _, msg ->
                    scope.launch { snackbarHostState.showSnackbar(msg) }
                }
            },
            onUpdateDisplayName = { newName ->
                viewModel.updateArtistDisplayName(newName) { _, msg ->
                    scope.launch { snackbarHostState.showSnackbar(msg) }
                }
            },
            onOpenSubscriptionStore = {
                initialPaywallTab = PaywallTab.LIFETIME
                showProDialog = true
            },
            onSignOut = {
                viewModel.signOut(context) {
                    scope.launch {
                        snackbarHostState.showSnackbar("Signed out. Sign back in anytime to restore your profile, tokens & subscription.")
                    }
                }
            },
            onSyncNow = {
                viewModel.syncWithCloud { _, msg ->
                    scope.launch {
                        snackbarHostState.showSnackbar(msg)
                    }
                }
            },
            onOpenTerms = {
                legalDialogInitialTab = LegalTab.TERMS
                showLegalDialog = true
            },
            onOpenPrivacy = {
                legalDialogInitialTab = LegalTab.PRIVACY
                showLegalDialog = true
            },
            onDismiss = {
                viewModel.clearAuthMessages()
                showCloudSyncDialog = false
            },
            enforceSecureFlag = !hasPaidAccess
        )
    }

    // Rate Us Prompt (opens first thing on launch or on user request)
    if (showRateUsDialog) {
        RateUsDialog(
            onRateOnPlayStore = {
                viewModel.onUserRated()
                scope.launch {
                    snackbarHostState.showSnackbar("Thank you for your rating & review on Google Play! ⭐")
                }
            },
            onRemindLater = {
                viewModel.dismissRateUs(neverAskAgain = false)
            },
            onNoThanks = {
                viewModel.dismissRateUs(neverAskAgain = true)
            },
            onDismiss = {
                viewModel.dismissRateUs(neverAskAgain = false)
            },
            enforceSecureFlag = !hasPaidAccess
        )
    }

    // "Any subscription or purchase removes ads" pop-up, shown right after the Rate Us prompt closes
    if (showAdFreeDialog && !isAdFree) {
        com.example.ui.components.AdFreeInfoDialog(
            onGoAdFree = {
                viewModel.dismissAdFreeDialog()
                showProDialog = true
            },
            onDismiss = { viewModel.dismissAdFreeDialog() },
            enforceSecureFlag = !hasPaidAccess
        )
    }

    // AI Misconduct Report Dialog (always free, never gated by payment or sign-in)
    activeAiReportRequest?.let { (surface, promptExcerpt, modelName) ->
        AiMisconductReportDialog(
            surface = surface,
            promptExcerpt = promptExcerpt,
            modelName = modelName,
            enforceSecureFlag = !hasPaidAccess,
            onDismiss = { activeAiReportRequest = null },
            onReportSubmitted = { refId ->
                scope.launch {
                    snackbarHostState.showSnackbar("AI safety report submitted (Ref: ${refId.take(8)}). Thank you.")
                }
            }
        )
    }
}
