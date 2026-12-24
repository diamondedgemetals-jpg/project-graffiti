package com.example.ui

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.ads.AdIds
import com.example.ads.RewardedAdManager
import com.example.ai.AI_UNAVAILABLE_MESSAGE
import com.example.ai.AiServiceException
import com.example.ai.GeminiGraffitiDesign
import com.example.ai.GeminiGraffitiService
import com.example.ai.NanoBananaAspectRatio
import com.example.ai.NanoBananaService
import com.example.auth.AuthManager
import com.example.billing.EntitlementIntegrityVerifier
import com.example.data.GraffitiFontEntity
import com.example.data.GraffitiFontRepository
import com.example.data.GraffitiRepository
import com.example.data.SavedGraffiti
import com.example.data.TokenKind
import com.example.data.TokenMonitoringService
import com.example.data.UserAccountRepository
import com.example.data.UserProfile
import com.example.engage.EngageDeepLinkRoute
import com.example.engage.EngagePublisher
import com.example.engine.CharacterBitmapStore
import com.example.engine.GraffitiBrushEngine
import com.example.engine.GraffitiRenderer
import com.example.engine.StickerFormat
import com.example.engine.StickerSheetLayout
import com.example.model.AppNavigationPage
import com.example.model.CanvasItemType
import com.example.model.DraggableCanvasItem
import com.example.model.FreehandStroke
import com.example.model.GraffitiConfig
import com.example.model.GraffitiFontStyle
import com.example.model.GraffitiPalettes
import com.example.model.MascotCharacter
import com.example.model.MonetizationStore
import com.example.model.NanoBananaPresets
import com.example.model.NanoBananaStyle
import com.example.model.SubscriptionTier
import com.example.model.WallType
import com.example.model.WildstyleTemplate
import com.example.ui.components.NanoBananaMode
import com.google.firebase.ai.type.ImageSize
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.io.FileOutputStream
import java.util.Random

data class WildstyleSnapshot(
    val config: GraffitiConfig,
    val customWallBitmap: Bitmap?
)

data class NanoBananaSnapshot(
    val prompt: String,
    val selectedStyleId: String,
    val mode: NanoBananaMode,
    val sketchStrokes: List<FreehandStroke>,
    val uiState: NanoBananaUiState
)

sealed interface NanoBananaUiState {
    data object Idle : NanoBananaUiState
    data class Loading(val message: String) : NanoBananaUiState
    data class Success(
        val bitmap: Bitmap,
        val prompt: String,
        val isCharacterSticker: Boolean = false
    ) : NanoBananaUiState
    data class Error(val message: String) : NanoBananaUiState
}

class GraffitiViewModel(
    private val repository: GraffitiRepository,
    context: Context,
    private val fontRepository: GraffitiFontRepository? = null
) : ViewModel() {

    companion object {
        /** Max AI credits a user can earn from rewarded videos per calendar day (protects API margins). */
        const val MAX_REWARDED_CREDITS_PER_DAY = 1
        const val MAX_HISTORY_SNAPSHOTS = 10
        const val AI_UNAVAILABLE_MSG = AI_UNAVAILABLE_MESSAGE
        private const val AI_BLACKBOOK_DIR = "ai_blackbook"
    }

    private fun extractAiErrorCode(error: Throwable?): String {
        return when (error) {
            is AiServiceException -> error.errorCode
            is TimeoutCancellationException -> "TIMEOUT"
            else -> error?.javaClass?.simpleName ?: "UNKNOWN"
        }
    }

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("graffiti_creator_prefs", Context.MODE_PRIVATE)

    private val _config = MutableStateFlow(GraffitiConfig())
    val config: StateFlow<GraffitiConfig> = _config.asStateFlow()

    val savedCreations: StateFlow<List<SavedGraffiti>> = repository.allSaved
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = emptyList()
        )

    val customFonts: StateFlow<List<GraffitiFontEntity>> = (fontRepository?.allFonts ?: emptyFlow())
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = GraffitiFontRepository.defaultGraffitiFonts()
        )

    val selectedCustomFont: StateFlow<GraffitiFontEntity?> = (fontRepository?.selectedFont ?: emptyFlow())
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = null
        )

    init {
        TokenMonitoringService.initialize(appContext)
        com.example.billing.GraffitiBillingManager.onVerifiedPurchaseTokenRecorded = { skuId, purchaseToken ->
            val signedInUid = runCatching { AuthManager.currentUser?.uid }.getOrNull()?.takeIf { it.isNotBlank() }
            if (signedInUid != null) {
                viewModelScope.launch {
                    val synced = UserAccountRepository.syncVerifiedPlayPurchaseToCloud(
                        context = appContext,
                        skuId = skuId,
                        purchaseToken = purchaseToken,
                        uid = signedInUid
                    ).getOrNull()
                    if (synced != null) {
                        val merged = UserAccountRepository.mergeCloudWalletWithLocal(
                            cloud = synced,
                            localForSameUser = _wallet.value
                        )
                        persistWalletState(merged)
                        applyWalletAndSyncDerivedFlows(merged)
                    }
                }
            }
        }
        viewModelScope.launch {
            fontRepository?.ensureDefaultFontsSeeded()
        }
        runCatching { AuthManager.currentUser }
            .getOrNull()
            ?.let { user ->
                viewModelScope.launch {
                    TokenMonitoringService.flushPendingEventsForUser(appContext, user.uid)
                    syncAccountAfterAuth(user)
                }
            }
    }

    private val _freeSavesUsed = MutableStateFlow(prefs.getInt("free_saves_used", 0))
    val freeSavesUsed: StateFlow<Int> = _freeSavesUsed.asStateFlow()

    private fun loadWalletState(): com.example.model.UserWalletState {
        return MonetizationStore.loadVerifiedWalletState(appContext, prefs)
    }

    private fun persistWalletState(state: com.example.model.UserWalletState) {
        MonetizationStore.saveVerifiedWalletState(appContext, prefs, state)
        val activeUid = _currentUser.value?.uid ?: runCatching { AuthManager.currentUser?.uid }.getOrNull()
        if (!activeUid.isNullOrBlank()) {
            UserAccountRepository.saveUserScopedWalletCache(appContext, activeUid, state)
            UserAccountRepository.setLastActiveWalletUid(appContext, activeUid)
        }
    }

    private val _wallet = MutableStateFlow(loadWalletState())
    val wallet: StateFlow<com.example.model.UserWalletState> = _wallet.asStateFlow()

    private val _hasPaidAccess = MutableStateFlow(_wallet.value.hasActivePaidAccess)
    val hasPaidAccess: StateFlow<Boolean> = _hasPaidAccess.asStateFlow()

    private val _subscriptionTier = MutableStateFlow(_wallet.value.tier)
    val subscriptionTier: StateFlow<SubscriptionTier> = _subscriptionTier.asStateFlow()

    private val _isProSubscribed = MutableStateFlow(_wallet.value.isProUnlocked)
    val isProSubscribed: StateFlow<Boolean> = _isProSubscribed.asStateFlow()

    private val _isProPlus = MutableStateFlow(_wallet.value.isLegendTier)
    val isProPlus: StateFlow<Boolean> = _isProPlus.asStateFlow()

    private val _isPackoutPro = MutableStateFlow(
        _wallet.value.tier == SubscriptionTier.STREET_KING_999 ||
            _wallet.value.tier == SubscriptionTier.STREET_KING_ANNUAL ||
            _wallet.value.tier == SubscriptionTier.PACKOUT_PRO
    )
    val isPackoutPro: StateFlow<Boolean> = _isPackoutPro.asStateFlow()

    private val _isAdFree = MutableStateFlow(_wallet.value.isAdFree)
    val isAdFree: StateFlow<Boolean> = _isAdFree.asStateFlow()

    private fun applyWalletAndSyncDerivedFlows(updatedWallet: com.example.model.UserWalletState) {
        _wallet.value = updatedWallet
        _hasPaidAccess.value = updatedWallet.hasActivePaidAccess
        _subscriptionTier.value = updatedWallet.tier
        _isProSubscribed.value = updatedWallet.isProUnlocked
        _isProPlus.value = updatedWallet.isLegendTier
        _isPackoutPro.value = (
            updatedWallet.tier == SubscriptionTier.STREET_KING_999 ||
                updatedWallet.tier == SubscriptionTier.STREET_KING_ANNUAL ||
                updatedWallet.tier == SubscriptionTier.PACKOUT_PRO
            )
        _isAdFree.value = updatedWallet.isAdFree
        _nanoBananaGenerationsUsed.value = updatedWallet.totalGenerationsUsed
    }

    private val _storeCatalogState = MutableStateFlow(com.example.billing.StoreCatalogState())
    val storeCatalogState: StateFlow<com.example.billing.StoreCatalogState> = _storeCatalogState.asStateFlow()

    fun refreshStoreCatalog() {
        _storeCatalogState.update { it.copy(isLoading = true) }
        com.example.billing.GraffitiBillingManager.queryStoreCatalog(appContext) { catalog ->
            _storeCatalogState.value = catalog
        }
    }

    // ---- Nano Banana AI Quota State ----
    private val _nanoBananaGenerationsUsed = MutableStateFlow(_wallet.value.totalGenerationsUsed)
    val nanoBananaGenerationsUsed: StateFlow<Int> = _nanoBananaGenerationsUsed.asStateFlow()

    private val _currentUser = MutableStateFlow<FirebaseUser?>(runCatching { AuthManager.currentUser }.getOrNull())
    val currentUser: StateFlow<FirebaseUser?> = _currentUser.asStateFlow()

    private val _userProfile = MutableStateFlow<UserProfile?>(
        runCatching { AuthManager.currentUser?.uid }
            .getOrNull()
            ?.let { uid -> UserAccountRepository.loadCachedProfileLocally(appContext, uid) }
    )
    val userProfile: StateFlow<UserProfile?> = _userProfile.asStateFlow()

    private val _isAuthenticating = MutableStateFlow(false)
    val isAuthenticating: StateFlow<Boolean> = _isAuthenticating.asStateFlow()

    private val _authErrorMessage = MutableStateFlow<String?>(null)
    val authErrorMessage: StateFlow<String?> = _authErrorMessage.asStateFlow()

    private val _authStatusMessage = MutableStateFlow<String?>(null)
    val authStatusMessage: StateFlow<String?> = _authStatusMessage.asStateFlow()

    fun clearAuthMessages() {
        _authErrorMessage.value = null
        _authStatusMessage.value = null
    }

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _lastSyncTime = MutableStateFlow(prefs.getLong("last_cloud_sync_time", 0L))
    val lastSyncTime: StateFlow<Long> = _lastSyncTime.asStateFlow()

    private val _activePage = MutableStateFlow(AppNavigationPage.FREEHAND_CANVAS)
    val activePage: StateFlow<AppNavigationPage> = _activePage.asStateFlow()

    // ---- Gemini Nano Banana 2.1 State ----
    private val _nanoBananaUiState = MutableStateFlow<NanoBananaUiState>(NanoBananaUiState.Idle)
    val nanoBananaUiState: StateFlow<NanoBananaUiState> = _nanoBananaUiState.asStateFlow()

    private val _customWallBitmap = MutableStateFlow<Bitmap?>(null)
    val customWallBitmap: StateFlow<Bitmap?> = _customWallBitmap.asStateFlow()

    private val _isGeneratingCharacter = MutableStateFlow(false)
    val isGeneratingCharacter: StateFlow<Boolean> = _isGeneratingCharacter.asStateFlow()

    private val _pendingOpenCloudSync = MutableStateFlow(false)
    val pendingOpenCloudSync: StateFlow<Boolean> = _pendingOpenCloudSync.asStateFlow()

    // ---- Wildstyle Studio History (bounded to MAX_HISTORY_SNAPSHOTS, never recycles bitmaps) ----
    private val wildstyleUndoStack = ArrayDeque<WildstyleSnapshot>()
    private val wildstyleRedoStack = ArrayDeque<WildstyleSnapshot>()
    private val _canUndoWildstyle = MutableStateFlow(false)
    val canUndoWildstyle: StateFlow<Boolean> = _canUndoWildstyle.asStateFlow()
    private val _canRedoWildstyle = MutableStateFlow(false)
    val canRedoWildstyle: StateFlow<Boolean> = _canRedoWildstyle.asStateFlow()
    private var pendingWildstyleTextSnapshot: WildstyleSnapshot? = null
    private var wildstyleTextDebounceJob: Job? = null

    // ---- Nano Banana AI Studio State & History (bounded to MAX_HISTORY_SNAPSHOTS) ----
    private val _nanoBananaPrompt = MutableStateFlow(NanoBananaPresets.STYLES[0].prompt)
    val nanoBananaPrompt: StateFlow<String> = _nanoBananaPrompt.asStateFlow()

    private val _nanoBananaSelectedStyleId = MutableStateFlow(NanoBananaPresets.STYLES[0].id)
    val nanoBananaSelectedStyleId: StateFlow<String> = _nanoBananaSelectedStyleId.asStateFlow()

    private val _nanoBananaMode = MutableStateFlow(NanoBananaMode.CREATE_IMAGE)
    val nanoBananaMode: StateFlow<NanoBananaMode> = _nanoBananaMode.asStateFlow()

    private val _nanoBananaAspectRatio = MutableStateFlow(NanoBananaAspectRatio.LANDSCAPE_4_3)
    val nanoBananaAspectRatio: StateFlow<NanoBananaAspectRatio> = _nanoBananaAspectRatio.asStateFlow()

    private val _nanoBananaTagText = MutableStateFlow("")
    val nanoBananaTagText: StateFlow<String> = _nanoBananaTagText.asStateFlow()

    private val _nanoBananaSketchStrokes = MutableStateFlow<List<FreehandStroke>>(emptyList())
    val nanoBananaSketchStrokes: StateFlow<List<FreehandStroke>> = _nanoBananaSketchStrokes.asStateFlow()

    private val nanoBananaUndoStack = ArrayDeque<NanoBananaSnapshot>()
    private val nanoBananaRedoStack = ArrayDeque<NanoBananaSnapshot>()
    private val _canUndoNanoBanana = MutableStateFlow(false)
    val canUndoNanoBanana: StateFlow<Boolean> = _canUndoNanoBanana.asStateFlow()
    private val _canRedoNanoBanana = MutableStateFlow(false)
    val canRedoNanoBanana: StateFlow<Boolean> = _canRedoNanoBanana.asStateFlow()
    private var pendingNanoBananaPromptSnapshot: NanoBananaSnapshot? = null
    private var nanoBananaPromptDebounceJob: Job? = null

    private val aiQuotaLock = Any()
    private var inFlightAiReservations: Int = 0
    private var inFlightByokGenerations: Int = 0
    private val _isAiBusy = MutableStateFlow(false)
    val isAiBusy: StateFlow<Boolean> = _isAiBusy.asStateFlow()

    private data class AiSlotReservation(
        val allowed: Boolean,
        val usedByok: Boolean,
        val customKey: String?
    )

    private fun tryReserveAiSlot(): AiSlotReservation {
        synchronized(aiQuotaLock) {
            val wallet = _wallet.value
            val check = com.example.model.canSynthesizeNanoBanana(wallet)
            if (!check.allowed) {
                return AiSlotReservation(allowed = false, usedByok = false, customKey = null)
            }
            if (check.usingCustomKey) {
                inFlightByokGenerations++
                _isAiBusy.value = true
                return AiSlotReservation(
                    allowed = true,
                    usedByok = true,
                    customKey = wallet.customGeminiApiKey
                )
            }
            if ((wallet.aiCredits - inFlightAiReservations) <= 0) {
                return AiSlotReservation(allowed = false, usedByok = false, customKey = null)
            }
            inFlightAiReservations++
            _isAiBusy.value = true
            return AiSlotReservation(allowed = true, usedByok = false, customKey = null)
        }
    }

    private fun releaseAiSlot(deductCredit: Boolean, usedByok: Boolean = false) {
        synchronized(aiQuotaLock) {
            if (deductCredit) {
                recordNanoBananaGenerationUsed()
            }
            if (usedByok) {
                inFlightByokGenerations = (inFlightByokGenerations - 1).coerceAtLeast(0)
            } else {
                inFlightAiReservations = (inFlightAiReservations - 1).coerceAtLeast(0)
            }
            _isAiBusy.value = (inFlightAiReservations + inFlightByokGenerations) > 0
        }
    }

    // Rate Us prompt: shown after a successful save/export (not over active editing), once per session
    private val _showRateUsDialog = MutableStateFlow(false)
    private var rateUsPromptedThisSession = false

    private fun maybePromptRateUs() {
        if (rateUsPromptedThisSession) return
        if (prefs.getBoolean("has_rated_or_dismissed_rate_us", false)) return
        rateUsPromptedThisSession = true
        _showRateUsDialog.value = true
    }
    val showRateUsDialog: StateFlow<Boolean> = _showRateUsDialog.asStateFlow()

    fun openRateUsDialog() {
        _showRateUsDialog.value = true
    }

    fun dismissRateUs(neverAskAgain: Boolean = false) {
        _showRateUsDialog.value = false
        if (neverAskAgain) {
            prefs.edit().putBoolean("has_rated_or_dismissed_rate_us", true).apply()
        }
        maybeShowAdFreeInfo()
    }

    fun onUserRated() {
        _showRateUsDialog.value = false
        prefs.edit().putBoolean("has_rated_or_dismissed_rate_us", true).apply()
        maybeShowAdFreeInfo()
    }

    // "Paid unlock removes ads" pop-up: shown after Rate Us closes, free users only, once per launch
    private val _showAdFreeDialog = MutableStateFlow(false)
    val showAdFreeDialog: StateFlow<Boolean> = _showAdFreeDialog.asStateFlow()
    private var adFreeInfoShownThisLaunch = false

    private fun maybeShowAdFreeInfo() {
        if (!_isAdFree.value && !adFreeInfoShownThisLaunch) {
            adFreeInfoShownThisLaunch = true
            _showAdFreeDialog.value = true
        }
    }

    fun dismissAdFreeDialog() {
        _showAdFreeDialog.value = false
    }

    fun setNavigationPage(page: AppNavigationPage) {
        _activePage.value = page
    }

    fun updateConfig(newConfig: GraffitiConfig) {
        _config.value = newConfig
    }

    fun clearPendingOpenCloudSync() {
        _pendingOpenCloudSync.value = false
    }

    fun refreshAuthState() {
        val user = AuthManager.currentUser
        _currentUser.value = user
        if (user != null) {
            viewModelScope.launch {
                TokenMonitoringService.flushPendingEventsForUser(appContext, user.uid)
                syncAccountAfterAuth(user)
            }
        } else {
            _userProfile.value = null
        }
        runCatching { EngagePublisher.publishUserAccountManagement(appContext) }
    }

    /**
     * Syncs the currently signed-in user's profile (`users/{uid}/profile/info`) and server-authoritative
     * wallet (`users/{uid}/wallet/state`) from Firebase Firestore & Cloud Functions so tokens and
     * subscriptions always survive sign-out, reinstalls, and device switches.
     */
    fun syncSignedInAccountWallet(
        verifiedPlayTier: SubscriptionTier? = null,
        allowRevokeIfCloudFree: Boolean = false
    ) {
        val user = _currentUser.value ?: AuthManager.currentUser ?: return
        viewModelScope.launch {
            syncAccountWalletForUid(
                uid = user.uid,
                verifiedPlayTier = verifiedPlayTier,
                allowRevokeIfCloudFree = allowRevokeIfCloudFree
            )
        }
    }

    internal suspend fun syncAccountWalletForUid(
        uid: String,
        verifiedPlayTier: SubscriptionTier? = null,
        allowRevokeIfCloudFree: Boolean = false
    ) {
        if (uid.isBlank()) return
        // 1. Flush any queued Play purchases made while offline or signed out so they attach to this UID
        val flushedCloudWallet = UserAccountRepository.flushPendingPlayPurchases(appContext, uid)
        // 2. Fetch authoritative wallet from Firestore (`users/{uid}/wallet/state`)
        val fetchedCloudWallet = flushedCloudWallet
            ?: UserAccountRepository.fetchCloudWallet(appContext, uid).getOrNull()

        // 3. Determine local wallet baseline for THIS specific user (never leak another user's wallet)
        val lastUid = UserAccountRepository.getLastActiveWalletUid(appContext)
        val localForUser = when {
            lastUid == uid -> _wallet.value
            lastUid == null -> {
                // Guest session before sign-in: preserve any local unlinked wallet balance if higher than user cache
                val cachedForUser = UserAccountRepository.loadUserScopedWalletCache(appContext, uid)
                val guestWallet = _wallet.value
                if (guestWallet.aiCredits > cachedForUser.aiCredits ||
                    guestWallet.hasActivePaidAccess && !cachedForUser.hasActivePaidAccess
                ) {
                    guestWallet
                } else {
                    cachedForUser
                }
            }
            else -> UserAccountRepository.loadUserScopedWalletCache(appContext, uid)
        }

        val merged = UserAccountRepository.mergeCloudWalletWithLocal(
            cloud = fetchedCloudWallet,
            localForSameUser = localForUser,
            verifiedPlayTier = verifiedPlayTier
        )

        val finalWallet = if (allowRevokeIfCloudFree &&
            fetchedCloudWallet == null &&
            (verifiedPlayTier == null || !verifiedPlayTier.isProUnlocked) &&
            !com.example.BuildConfig.DEBUG &&
            !merged.isPlayReviewerAccess
        ) {
            merged.copy(tier = SubscriptionTier.FREE)
        } else {
            merged
        }

        UserAccountRepository.setLastActiveWalletUid(appContext, uid)
        persistWalletState(finalWallet)
        applyWalletAndSyncDerivedFlows(finalWallet)
    }

    private suspend fun syncAccountAfterAuth(
        user: FirebaseUser,
        preferredDisplayName: String? = null
    ) {
        // 1. Load or create artist profile in Firestore (`users/{uid}/profile/info`)
        val profile = UserAccountRepository.loadOrCreateProfile(
            context = appContext,
            user = user,
            preferredDisplayName = preferredDisplayName
        ).getOrNull()
        if (profile != null) {
            _userProfile.value = profile
        }

        // 2. Link RevenueCat customer identity to this Firebase UID
        com.example.billing.GraffitiBillingManager.loginRevenueCatUser(appContext, user.uid) { rcInfo ->
            if (rcInfo != null) {
                viewModelScope.launch {
                    val rcTier = com.example.billing.GraffitiBillingManager.resolveTierFromCustomerInfo(rcInfo)
                    if (rcTier.isProUnlocked) {
                        com.example.billing.GraffitiBillingManager.syncAnnualRenewalCreditsIfDue(appContext, rcInfo)
                        setSubscriptionTier(UserAccountRepository.selectHigherTier(_wallet.value.tier, rcTier))
                    }
                    if (com.example.billing.GraffitiBillingManager.hasPaidConsumableTransaction(rcInfo)) {
                        markPaidCreditPackRestored()
                    }
                }
            }
        }

        // 3. Reconcile cloud wallet (`users/{uid}/wallet/state`) + pending Play purchases
        syncAccountWalletForUid(uid = user.uid)
    }

    fun syncWithCloud(onComplete: (Boolean, String) -> Unit = { _, _ -> }) {
        viewModelScope.launch {
            _isSyncing.value = true
            val user = _currentUser.value ?: AuthManager.currentUser
            if (user != null) {
                TokenMonitoringService.flushPendingEventsForUser(appContext, user.uid)
                syncAccountAfterAuth(user)
            }
            val result = repository.syncAllWithCloud(savedCreations.value)
            _isSyncing.value = false
            result.fold(
                onSuccess = { count ->
                    val now = System.currentTimeMillis()
                    _lastSyncTime.value = now
                    prefs.edit().putLong("last_cloud_sync_time", now).apply()
                    _authStatusMessage.value = "Profile, tokens & $count creations synced to Firebase."
                    onComplete(true, "Cloud sync successful! Profile, tokens & $count creations in sync.")
                },
                onFailure = { err ->
                    val msg = err.localizedMessage ?: "Sync error"
                    _authErrorMessage.value = msg
                    onComplete(false, msg)
                }
            )
        }
    }

    fun signInWithGoogle(
        context: Context,
        onSuccess: (FirebaseUser) -> Unit,
        onError: (String) -> Unit
    ) {
        (context.applicationContext as? com.example.GraffitiApp)?.appOpenAdManager?.skipNextResume()
        _isAuthenticating.value = true
        _authErrorMessage.value = null
        _authStatusMessage.value = null
        val credentialManager = CredentialManager.create(context)
        AuthManager.signInWithGoogle(
            context = context,
            credentialManager = credentialManager,
            onSuccess = { user ->
                _currentUser.value = user
                viewModelScope.launch {
                    TokenMonitoringService.flushPendingEventsForUser(appContext, user.uid)
                    syncAccountAfterAuth(user)
                    _isAuthenticating.value = false
                    _authStatusMessage.value = "Signed in as ${_userProfile.value?.displayName ?: user.displayName ?: user.email ?: "Street Artist"}."
                    syncWithCloud()
                    runCatching { EngagePublisher.publishUserAccountManagement(appContext) }
                    onSuccess(user)
                }
            },
            onError = { err ->
                _isAuthenticating.value = false
                _authErrorMessage.value = err
                onError(err)
            },
            onCancelled = {
                _isAuthenticating.value = false
                _authErrorMessage.value = "Google Sign-In was cancelled."
            },
            scope = viewModelScope
        )
    }

    fun signUpWithEmail(
        displayName: String,
        email: String,
        password: String,
        onSuccess: (FirebaseUser) -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        _isAuthenticating.value = true
        _authErrorMessage.value = null
        _authStatusMessage.value = null
        AuthManager.signUpWithEmail(
            displayName = displayName,
            email = email,
            password = password,
            onSuccess = { user ->
                _currentUser.value = user
                viewModelScope.launch {
                    TokenMonitoringService.flushPendingEventsForUser(appContext, user.uid)
                    syncAccountAfterAuth(user, preferredDisplayName = displayName)
                    _isAuthenticating.value = false
                    val artistName = _userProfile.value?.displayName ?: AuthManager.normalizeDisplayName(displayName, email)
                    _authStatusMessage.value = "Welcome, $artistName! Your profile, tokens & subscription are now linked to Firebase."
                    syncWithCloud()
                    runCatching { EngagePublisher.publishUserAccountManagement(appContext) }
                    onSuccess(user)
                }
            },
            onError = { err ->
                _isAuthenticating.value = false
                _authErrorMessage.value = err
                onError(err)
            },
            scope = viewModelScope
        )
    }

    fun signInWithEmail(
        email: String,
        password: String,
        onSuccess: (FirebaseUser) -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        _isAuthenticating.value = true
        _authErrorMessage.value = null
        _authStatusMessage.value = null
        AuthManager.signInWithEmail(
            email = email,
            password = password,
            onSuccess = { user ->
                _currentUser.value = user
                viewModelScope.launch {
                    TokenMonitoringService.flushPendingEventsForUser(appContext, user.uid)
                    syncAccountAfterAuth(user)
                    _isAuthenticating.value = false
                    val artistName = _userProfile.value?.displayName ?: user.displayName ?: user.email ?: "Street Artist"
                    _authStatusMessage.value = "Welcome back, $artistName! Tokens & subscription synced."
                    syncWithCloud()
                    runCatching { EngagePublisher.publishUserAccountManagement(appContext) }
                    onSuccess(user)
                }
            },
            onError = { err ->
                _isAuthenticating.value = false
                _authErrorMessage.value = err
                onError(err)
            },
            scope = viewModelScope
        )
    }

    fun sendPasswordReset(
        email: String,
        onResult: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        _isAuthenticating.value = true
        _authErrorMessage.value = null
        _authStatusMessage.value = null
        AuthManager.sendPasswordResetEmail(
            email = email,
            onSuccess = { msg ->
                _isAuthenticating.value = false
                _authStatusMessage.value = msg
                onResult(true, msg)
            },
            onError = { err ->
                _isAuthenticating.value = false
                _authErrorMessage.value = err
                onResult(false, err)
            },
            scope = viewModelScope
        )
    }

    fun updateArtistDisplayName(
        newName: String,
        onResult: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        val user = _currentUser.value ?: AuthManager.currentUser
        if (user == null) {
            val msg = "Sign in first to save your artist profile."
            _authErrorMessage.value = msg
            onResult(false, msg)
            return
        }
        val cleanName = newName.trim().replace(Regex("\\s+"), " ").take(AuthManager.MAX_DISPLAY_NAME_LENGTH)
        if (cleanName.isEmpty()) {
            val msg = "Please enter an artist name."
            _authErrorMessage.value = msg
            onResult(false, msg)
            return
        }
        _isAuthenticating.value = true
        _authErrorMessage.value = null
        _authStatusMessage.value = null
        AuthManager.updateDisplayName(
            displayName = cleanName,
            onSuccess = { updatedName ->
                viewModelScope.launch {
                    val now = System.currentTimeMillis()
                    val current = _userProfile.value
                    val nextProfile = UserProfile(
                        uid = user.uid,
                        displayName = updatedName,
                        email = user.email ?: current?.email.orEmpty(),
                        authProvider = current?.authProvider ?: AuthManager.resolveAuthProvider(user),
                        createdAt = current?.createdAt ?: now,
                        updatedAt = maxOf(now, current?.createdAt ?: now)
                    )
                    UserAccountRepository.saveProfile(appContext, nextProfile)
                    _userProfile.value = nextProfile
                    _isAuthenticating.value = false
                    val msg = "Artist profile updated to \"$updatedName\"."
                    _authStatusMessage.value = msg
                    onResult(true, msg)
                }
            },
            onError = { err ->
                _isAuthenticating.value = false
                _authErrorMessage.value = err
                onResult(false, err)
            },
            scope = viewModelScope
        )
    }

    fun signOut(context: Context, onComplete: () -> Unit = {}) {
        val previousUid = _currentUser.value?.uid ?: runCatching { AuthManager.currentUser?.uid }.getOrNull()
        if (!previousUid.isNullOrBlank()) {
            // Preserve the signed-out user's wallet snapshot in their UID-scoped cache before clearing active session
            UserAccountRepository.saveUserScopedWalletCache(appContext, previousUid, _wallet.value)
        }
        val credentialManager = CredentialManager.create(context)
        com.example.billing.GraffitiBillingManager.logoutRevenueCatUser(appContext)
        AuthManager.signOut(
            context = context,
            credentialManager = credentialManager,
            onComplete = {
                _currentUser.value = null
                _userProfile.value = null
                _authErrorMessage.value = null
                _authStatusMessage.value = "Signed out. Sign back in anytime to restore your profile, tokens & subscription."
                UserAccountRepository.setLastActiveWalletUid(appContext, null)
                // Reset active device session wallet cleanly so a different account won't inherit previous user's balance
                val guestWallet = com.example.model.UserWalletState()
                MonetizationStore.saveVerifiedWalletState(appContext, prefs, guestWallet)
                applyWalletAndSyncDerivedFlows(guestWallet)
                runCatching { EngagePublisher.publishUserAccountManagement(appContext) }
                onComplete()
            },
            scope = viewModelScope
        )
    }

    fun setSubscriptionTier(tier: SubscriptionTier) {
        val updatedWallet = _wallet.value.copy(tier = tier)
        persistWalletState(updatedWallet)
        applyWalletAndSyncDerivedFlows(updatedWallet)
    }

    fun reloadWalletFromPrefs() {
        val reloaded = loadWalletState()
        applyWalletAndSyncDerivedFlows(reloaded)
    }

    fun subscribePro(tier: SubscriptionTier = SubscriptionTier.ALL_CITY_LEGEND_1999) {
        setSubscriptionTier(tier)
    }

    fun markPaidCreditPackRestored() {
        val reloaded = loadWalletState()
        val mergedTopUp = maxOf(_wallet.value.paidTopUpCredits, reloaded.paidTopUpCredits)
        val mergedCredits = maxOf(_wallet.value.aiCredits, reloaded.aiCredits)
        if (!_wallet.value.hasPaidCreditPack ||
            _wallet.value.paidTopUpCredits != mergedTopUp ||
            _wallet.value.aiCredits != mergedCredits
        ) {
            val updatedWallet = _wallet.value.copy(
                hasPaidCreditPack = true,
                paidTopUpCredits = mergedTopUp,
                aiCredits = mergedCredits
            )
            persistWalletState(updatedWallet)
            applyWalletAndSyncDerivedFlows(updatedWallet)
        }
    }

    /** Called when RevenueCat confirms there is no active subscription/lifetime entitlement. Preserves credit-pack history. */
    fun revokePro() {
        if (com.example.BuildConfig.DEBUG) return
        if (_wallet.value.isPlayReviewerAccess) return
        setSubscriptionTier(SubscriptionTier.FREE)
    }

    fun unlockPlayReviewerAccess(code: String): Boolean {
        if (!com.example.model.PlayReviewerAccess.isValidCode(code)) {
            return false
        }
        val updatedWallet = com.example.model.PlayReviewerAccess.applyReviewerUnlock(_wallet.value)
        persistWalletState(updatedWallet)
        applyWalletAndSyncDerivedFlows(updatedWallet)
        return true
    }

    fun parseSubscriptionTier(
        activeEntitlements: Set<String> = emptySet(),
        activeSubscriptions: Set<String> = emptySet(),
        allPurchasedProductIds: Set<String> = emptySet()
    ): SubscriptionTier {
        return com.example.billing.GraffitiBillingManager.resolveTierFromIds(
            activeEntitlements = activeEntitlements,
            activeSubscriptions = activeSubscriptions,
            allPurchasedProductIds = allPurchasedProductIds
        )
    }

    fun updateSubscriptionFromCustomerInfo(customerInfo: com.revenuecat.purchases.CustomerInfo) {
        val hasPaidConsumable = com.example.billing.GraffitiBillingManager.hasPaidConsumableTransaction(customerInfo)
        if (hasPaidConsumable) {
            markPaidCreditPackRestored()
        }
        val activeEntitlements = customerInfo.entitlements.all.filterValues { it.isActive }.keys
        val hasRcActive = activeEntitlements.isNotEmpty() ||
            customerInfo.activeSubscriptions.isNotEmpty() ||
            customerInfo.allPurchasedProductIds.any { com.example.billing.GraffitiBillingManager.isLifetimeSku(it) }
        val tier = parseSubscriptionTier(
            activeEntitlements = activeEntitlements,
            activeSubscriptions = customerInfo.activeSubscriptions,
            allPurchasedProductIds = customerInfo.allPurchasedProductIds
        )
        if (!hasRcActive || tier == SubscriptionTier.FREE) {
            com.example.billing.GraffitiBillingManager.verifyActivePlayPurchasesResult(appContext) { result ->
                viewModelScope.launch {
                    when (result) {
                        is com.example.billing.PlayPurchaseVerificationResult.Verified -> {
                            val verifiedTier = result.tier
                            if (verifiedTier != null && verifiedTier.isProUnlocked) {
                                if (com.example.billing.GraffitiBillingManager.hasLocalPaidCreditPack(appContext)) {
                                    reloadWalletFromPrefs()
                                }
                                setSubscriptionTier(verifiedTier)
                            } else {
                                revokePro()
                                if (com.example.billing.GraffitiBillingManager.hasLocalPaidCreditPack(appContext)) {
                                    reloadWalletFromPrefs()
                                }
                            }
                        }
                        is com.example.billing.PlayPurchaseVerificationResult.Unavailable -> {
                            Log.w(
                                "GraffitiViewModel",
                                "Skipping revokePro: Play Billing verification unavailable (${result.reason})"
                            )
                        }
                    }
                }
            }
            return
        }
        val renewalCredited = com.example.billing.GraffitiBillingManager.syncAnnualRenewalCreditsIfDue(
            appContext,
            customerInfo
        )
        if (renewalCredited) {
            val reloaded = loadWalletState()
            applyWalletAndSyncDerivedFlows(reloaded)
        }
        setSubscriptionTier(tier)
    }

    fun canSaveToBlackbook(): Boolean {
        val currentWallet = _wallet.value
        if (!currentWallet.hasPaidAccess) return false
        return when (_subscriptionTier.value) {
            SubscriptionTier.PACKOUT_PRO -> {
                val count = try {
                    val daoField = repository.javaClass.getDeclaredField("graffitiDao").apply { isAccessible = true }
                    val dao = daoField.get(repository) as? com.example.data.GraffitiDao
                    if (dao != null) {
                        kotlinx.coroutines.runBlocking { dao.getCount() }
                    } else {
                        savedCreations.value.size
                    }
                } catch (_: Throwable) {
                    savedCreations.value.size
                }
                count < SubscriptionTier.PACKOUT_PRO_MAX_BLACKBOOK_ITEMS
            }
            SubscriptionTier.ALL_CITY_LEGEND_1999,
            SubscriptionTier.ALL_CITY_LEGEND_ANNUAL,
            SubscriptionTier.PRO_PLUS,
            SubscriptionTier.STREET_KING_999,
            SubscriptionTier.STREET_KING_ANNUAL,
            SubscriptionTier.FREE -> true
        }
    }

    fun canGenerateNanoBanana(): Boolean {
        return when (_subscriptionTier.value) {
            SubscriptionTier.PRO_PLUS,
            SubscriptionTier.ALL_CITY_LEGEND_1999 -> true
            SubscriptionTier.PACKOUT_PRO -> _nanoBananaGenerationsUsed.value < SubscriptionTier.PACKOUT_PRO_MAX_NANO_BANANA_GENERATIONS
            SubscriptionTier.ALL_CITY_LEGEND_ANNUAL,
            SubscriptionTier.STREET_KING_999,
            SubscriptionTier.STREET_KING_ANNUAL,
            SubscriptionTier.FREE -> com.example.model.canSynthesizeNanoBanana(_wallet.value).allowed
        }
    }

    /**
     * Buys [skuId] through Google Play (RevenueCat). Credits/tier are granted only after Google Play
     * confirms the purchase; GraffitiBillingManager persists the wallet, and we reload it here so the
     * grant is applied exactly once.
     */
    fun purchaseSku(
        activity: android.app.Activity,
        skuId: String,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        (activity.applicationContext as? com.example.GraffitiApp)?.appOpenAdManager?.skipNextResume()
        com.example.billing.GraffitiBillingManager.purchaseSku(
            activity = activity,
            skuId = skuId,
            onSuccess = {
                viewModelScope.launch {
                    val reloaded = loadWalletState()
                    applyWalletAndSyncDerivedFlows(reloaded)
                    onSuccess()
                }
            },
            onError = { message ->
                viewModelScope.launch { onError(message) }
            }
        )
    }

    /**
     * Shows an AdMob rewarded video to ad-supported free users and grants +1 free spray can token
     * only when AdMob confirms the reward. Capped at [MAX_REWARDED_CREDITS_PER_DAY] per calendar day.
     * Any active subscription or purchase removes all ads per R5.
     */
    fun showRewardedAd(
        activity: android.app.Activity,
        onRewardGranted: () -> Unit = {},
        onUnavailable: (String) -> Unit = {}
    ) {
        if (_isAdFree.value) {
            onUnavailable("All ads are removed with your active subscription or purchase.")
            return
        }
        val today = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(java.util.Date())
        val usedToday = if (prefs.getString("rewarded_day", "") == today) prefs.getInt("rewarded_count_today", 0) else 0
        if (usedToday >= MAX_REWARDED_CREDITS_PER_DAY) {
            onUnavailable("Daily free paint limit reached ($MAX_REWARDED_CREDITS_PER_DAY/day). Come back tomorrow or grab a refill!")
            return
        }
        com.example.ads.RewardedAdManager.showAd(
            activity = activity,
            onRewardEarned = {
                viewModelScope.launch {
                    val nextWallet = com.example.model.grantRewardedCredit(_wallet.value, 1)
                    persistWalletState(nextWallet)
                    applyWalletAndSyncDerivedFlows(nextWallet)
                    prefs.edit()
                        .putString("rewarded_day", today)
                        .putInt("rewarded_count_today", usedToday + 1)
                        .apply()
                    val adUnitId = RewardedAdManager.getAdUnitId() ?: AdIds.TEST_REWARDED
                    val signedInUid = _currentUser.value?.uid
                    val event = TokenMonitoringService.recordRewardedAdToken(
                        context = appContext,
                        adUnitId = adUnitId,
                        uid = signedInUid
                    )
                    if (!signedInUid.isNullOrBlank()) {
                        UserAccountRepository.syncRewardedAdTokenToCloud(
                            uid = signedInUid,
                            eventId = event.eventId,
                            adUnitId = adUnitId
                        )
                    }
                    onRewardGranted()
                }
            },
            onUnavailable = { message -> viewModelScope.launch { onUnavailable(message) } }
        )
    }

    fun setCustomGeminiApiKey(apiKey: String) {
        synchronized(aiQuotaLock) {
            val nextWallet = _wallet.value.copy(customGeminiApiKey = apiKey.trim())
            persistWalletState(nextWallet)
            applyWalletAndSyncDerivedFlows(nextWallet)
        }
    }

    fun requestInAppReview(activity: android.app.Activity) {
        (activity.applicationContext as? com.example.GraffitiApp)?.appOpenAdManager?.skipNextResume()
        com.example.review.InAppReviewHelper.requestReview(activity)
    }

    fun recordNanoBananaGenerationUsed() {
        var consumedKind: TokenKind? = null
        synchronized(aiQuotaLock) {
            val prevWallet = _wallet.value
            val check = com.example.model.canSynthesizeNanoBanana(prevWallet)
            if (!check.usingCustomKey && check.allowed) {
                consumedKind = if (prevWallet.freeTokens > 0) {
                    TokenKind.FREE_TOKEN
                } else {
                    TokenKind.SPRAY_CAN
                }
            }
            val nextWallet = com.example.model.deductOneAiCredit(prevWallet)
            persistWalletState(nextWallet)
            applyWalletAndSyncDerivedFlows(nextWallet)
        }
        consumedKind?.let { kind ->
            val signedInUid = _currentUser.value?.uid
            val event = TokenMonitoringService.recordTokenConsumption(
                context = appContext,
                tokenKind = kind,
                source = "nano_banana_ai",
                uid = signedInUid
            )
            if (!signedInUid.isNullOrBlank()) {
                viewModelScope.launch {
                    UserAccountRepository.syncTokenConsumptionToCloud(
                        uid = signedInUid,
                        eventId = event.eventId,
                        source = "nano_banana_ai"
                    )
                }
            }
        }
    }

    fun setNanoBananaGenerationsUsed(count: Int) {
        val nextWallet = _wallet.value.copy(totalGenerationsUsed = count)
        persistWalletState(nextWallet)
        applyWalletAndSyncDerivedFlows(nextWallet)
    }

    fun resetNanoBananaGenerationsUsed() {
        val nextWallet = _wallet.value.copy(totalGenerationsUsed = 0)
        persistWalletState(nextWallet)
        applyWalletAndSyncDerivedFlows(nextWallet)
    }

    /**
     * Legacy entry point kept for older call sites: routes to the verified [purchaseSku] flow.
     * Never unlocks anything without a Google Play-confirmed purchase (debug builds excepted).
     */
    fun purchasePro(
        activity: android.app.Activity? = null,
        tier: SubscriptionTier = SubscriptionTier.PRO_PLUS,
        onComplete: () -> Unit = {}
    ) {
        if (activity == null) {
            if (com.example.BuildConfig.DEBUG) {
                subscribePro(tier)
            }
            onComplete()
            return
        }
        val skuId = when (tier) {
            SubscriptionTier.STREET_KING_ANNUAL -> com.example.model.PlayStoreSkus.ANNUAL_STREET_KING.skuId
            SubscriptionTier.ALL_CITY_LEGEND_ANNUAL -> com.example.model.PlayStoreSkus.ANNUAL_ALL_CITY_LEGEND.skuId
            else -> com.example.model.PlayStoreSkus.LIFETIME_ALL_CITY_LEGEND.skuId
        }
        purchaseSku(activity, skuId, onSuccess = onComplete, onError = { onComplete() })
    }

    /**
     * Restores lifetime passes and active annual subscriptions via RevenueCat and Google Play BillingClient.
     * Reports a user-facing message. Never grants VIP in release unless Google Play or RevenueCat confirms an active purchase.
     */
    fun restoreSubscription(onComplete: (String) -> Unit = {}) {
        (appContext.applicationContext as? com.example.GraffitiApp)?.appOpenAdManager?.skipNextResume()
        com.example.billing.GraffitiBillingManager.restorePurchasesWithResult(
            context = appContext,
            onRestored = { restoredTier, customerInfo ->
                viewModelScope.launch {
                    if (customerInfo != null) {
                        updateSubscriptionFromCustomerInfo(customerInfo)
                    } else {
                        val reloaded = loadWalletState()
                        applyWalletAndSyncDerivedFlows(reloaded.copy(tier = restoredTier))
                        persistWalletState(_wallet.value)
                    }
                    val statusName = if (_subscriptionTier.value == SubscriptionTier.FREE && _hasPaidAccess.value) {
                        "Paid AI Paint Pack"
                    } else {
                        _subscriptionTier.value.displayName
                    }
                    onComplete("✅ $statusName restored.")
                }
            },
            onNoPurchaseFound = {
                viewModelScope.launch {
                    revokePro()
                    onComplete("No active subscription or lifetime pass found for this Google account.")
                }
            },
            onError = { message ->
                viewModelScope.launch {
                    onComplete(message)
                }
            }
        )
    }

    fun recordSaveUsed() {
        if (!_isProSubscribed.value && _freeSavesUsed.value < 1) {
            val updated = _freeSavesUsed.value + 1
            _freeSavesUsed.value = updated
            prefs.edit().putInt("free_saves_used", updated).apply()
        }
    }

    private fun loadPresetTags(): List<String> {
        val jsonString = prefs.getString("custom_preset_tags", null) ?: return GraffitiPalettes.PRESET_TAGS
        return try {
            val array = org.json.JSONArray(jsonString)
            val list = mutableListOf<String>()
            for (i in 0 until array.length()) {
                val item = array.getString(i).trim()
                if (item.isNotEmpty()) list.add(item)
            }
            if (list.isNotEmpty()) list else GraffitiPalettes.PRESET_TAGS
        } catch (_: Exception) {
            GraffitiPalettes.PRESET_TAGS
        }
    }

    private val _presetTags = MutableStateFlow<List<String>>(loadPresetTags())
    val presetTags: StateFlow<List<String>> = _presetTags.asStateFlow()

    fun updatePresetTags(newTags: List<String>) {
        val cleanList = newTags.map { it.trim().uppercase() }.filter { it.isNotEmpty() }
        val finalList = if (cleanList.isNotEmpty()) cleanList else GraffitiPalettes.PRESET_TAGS
        _presetTags.value = finalList
        try {
            val array = org.json.JSONArray(finalList)
            prefs.edit().putString("custom_preset_tags", array.toString()).apply()
        } catch (_: Exception) {}
    }

    fun resetPresetTagsToDefault() {
        _presetTags.value = GraffitiPalettes.PRESET_TAGS
        prefs.edit().remove("custom_preset_tags").apply()
    }

    fun deleteTag(tag: String) {
        val updated = _presetTags.value.filter { !it.equals(tag, ignoreCase = true) }
        updatePresetTags(updated)
    }

    fun saveCurrentTextToQuickButtons(): Boolean {
        val current = _config.value.text.trim().uppercase()
        if (current.isEmpty()) return false
        if (!_presetTags.value.any { it.equals(current, ignoreCase = true) }) {
            val updated = listOf(current) + _presetTags.value
            updatePresetTags(updated)
            return true
        }
        return false
    }

    fun isCurrentTextInQuickButtons(): Boolean {
        val current = _config.value.text.trim().uppercase()
        return _presetTags.value.any { it.equals(current, ignoreCase = true) }
    }

    private fun hasFullLocalStudioUnlock(): Boolean = when (_subscriptionTier.value) {
        SubscriptionTier.PRO_PLUS,
        SubscriptionTier.ALL_CITY_LEGEND_1999,
        SubscriptionTier.ALL_CITY_LEGEND_ANNUAL,
        SubscriptionTier.STREET_KING_999,
        SubscriptionTier.STREET_KING_ANNUAL -> true
        SubscriptionTier.PACKOUT_PRO,
        SubscriptionTier.FREE -> false
    }

    fun isFontLocked(style: GraffitiFontStyle): Boolean {
        if (hasFullLocalStudioUnlock()) return false
        return style == GraffitiFontStyle.DON_GRAFFITI
    }

    fun isWallLocked(wallIndex: Int): Boolean {
        if (hasFullLocalStudioUnlock()) return false
        val wall = GraffitiPalettes.WALLS.getOrNull(wallIndex) ?: return false
        return wall.isPro
    }

    fun printSticker(
        context: Context,
        onResult: (Boolean, String, android.net.Uri?) -> Unit
    ) {
        if (!_wallet.value.hasPaidAccess) {
            onResult(false, "🔒 Make any purchase (VIP plan or AI Spray Can pack) to print stickers.", null)
            return
        }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                GraffitiRenderer.saveToGallery(context, _config.value, isTransparent = true)
            }
            result.fold(
                onSuccess = { uri ->
                    recordSaveUsed()
                    onResult(true, "Die-Cut Sticker Print ready! Saved to Pictures/GraffitiCreator 🏷️", uri)
                    maybePromptRateUs()
                },
                onFailure = { error ->
                    onResult(false, "Sticker export failed: ${error.localizedMessage ?: "Unknown error"}", null)
                }
            )
        }
    }

    fun printPoster(
        context: Context,
        onResult: (Boolean, String, android.net.Uri?) -> Unit
    ) {
        saveToPdf(context, onResult)
    }

    private val random = Random()

    private fun syncWildstyleHistoryFlags() {
        _canUndoWildstyle.value = wildstyleUndoStack.isNotEmpty() ||
            (pendingWildstyleTextSnapshot != null && pendingWildstyleTextSnapshot?.config?.text != _config.value.text)
        _canRedoWildstyle.value = wildstyleRedoStack.isNotEmpty()
    }

    private fun flushPendingWildstyleTextSnapshot() {
        wildstyleTextDebounceJob?.cancel()
        wildstyleTextDebounceJob = null
        val pending = pendingWildstyleTextSnapshot ?: return
        pendingWildstyleTextSnapshot = null
        if (pending.config.text != _config.value.text) {
            commitWildstyleSnapshot(pending)
        } else {
            syncWildstyleHistoryFlags()
        }
    }

    fun commitWildstyleSnapshot(preMutationSnapshot: WildstyleSnapshot? = null) {
        val snapshot = preMutationSnapshot ?: WildstyleSnapshot(_config.value, _customWallBitmap.value)
        if (wildstyleUndoStack.size >= MAX_HISTORY_SNAPSHOTS) {
            wildstyleUndoStack.removeFirst()
        }
        wildstyleUndoStack.addLast(snapshot)
        wildstyleRedoStack.clear()
        syncWildstyleHistoryFlags()
    }

    fun commitWildstyleConfigSnapshot(preMutationConfig: GraffitiConfig) {
        commitWildstyleSnapshot(WildstyleSnapshot(preMutationConfig, _customWallBitmap.value))
    }

    fun undoWildstyle() {
        flushPendingWildstyleTextSnapshot()
        if (wildstyleUndoStack.isEmpty()) return
        val prev = wildstyleUndoStack.removeLast()
        if (wildstyleRedoStack.size >= MAX_HISTORY_SNAPSHOTS) {
            wildstyleRedoStack.removeFirst()
        }
        wildstyleRedoStack.addLast(WildstyleSnapshot(_config.value, _customWallBitmap.value))
        _config.value = prev.config
        _customWallBitmap.value = prev.customWallBitmap
        GraffitiRenderer.customBackgroundBitmap = prev.customWallBitmap
        syncWildstyleHistoryFlags()
    }

    fun redoWildstyle() {
        flushPendingWildstyleTextSnapshot()
        if (wildstyleRedoStack.isEmpty()) return
        val next = wildstyleRedoStack.removeLast()
        if (wildstyleUndoStack.size >= MAX_HISTORY_SNAPSHOTS) {
            wildstyleUndoStack.removeFirst()
        }
        wildstyleUndoStack.addLast(WildstyleSnapshot(_config.value, _customWallBitmap.value))
        _config.value = next.config
        _customWallBitmap.value = next.customWallBitmap
        GraffitiRenderer.customBackgroundBitmap = next.customWallBitmap
        syncWildstyleHistoryFlags()
    }

    fun deleteWildstylePiece() {
        flushPendingWildstyleTextSnapshot()
        commitWildstyleSnapshot()
        _customWallBitmap.value = null
        GraffitiRenderer.customBackgroundBitmap = null
        _config.update { cur ->
            cur.copy(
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
        }
    }

    fun selectWildstyleTemplate(template: WildstyleTemplate) {
        flushPendingWildstyleTextSnapshot()
        commitWildstyleSnapshot()
        val wallIdx = GraffitiPalettes.WALLS.indexOfFirst { it.type == template.wallType }.coerceAtLeast(0)
        _customWallBitmap.value = null
        GraffitiRenderer.customBackgroundBitmap = null
        _config.update { cur ->
            cur.copy(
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
        }
    }

    fun updateText(newText: String) {
        if (pendingWildstyleTextSnapshot == null) {
            pendingWildstyleTextSnapshot = WildstyleSnapshot(_config.value, _customWallBitmap.value)
        }
        _config.update { it.copy(text = newText) }
        syncWildstyleHistoryFlags()
        wildstyleTextDebounceJob?.cancel()
        wildstyleTextDebounceJob = viewModelScope.launch {
            delay(300L)
            flushPendingWildstyleTextSnapshot()
        }
    }

    fun cycleFill() {
        flushPendingWildstyleTextSnapshot()
        commitWildstyleSnapshot()
        _config.update {
            it.copy(fillColorIndex = (it.fillColorIndex + 1) % GraffitiPalettes.FILLS.size)
        }
    }

    fun cycleOutline() {
        flushPendingWildstyleTextSnapshot()
        commitWildstyleSnapshot()
        _config.update {
            it.copy(outlineColorIndex = (it.outlineColorIndex + 1) % GraffitiPalettes.OUTLINES.size)
        }
    }

    fun cycleWall() {
        flushPendingWildstyleTextSnapshot()
        commitWildstyleSnapshot()
        _config.update { current ->
            var nextIndex = (current.wallIndex + 1) % GraffitiPalettes.WALLS.size
            if (!_isProSubscribed.value) {
                var attempts = 0
                while (GraffitiPalettes.WALLS[nextIndex].isPro && attempts < GraffitiPalettes.WALLS.size) {
                    nextIndex = (nextIndex + 1) % GraffitiPalettes.WALLS.size
                    attempts++
                }
            }
            current.copy(wallIndex = nextIndex)
        }
    }

    fun toggleLean() {
        flushPendingWildstyleTextSnapshot()
        commitWildstyleSnapshot()
        _config.update { it.copy(lean = !it.lean) }
    }

    fun toggleSplats() {
        flushPendingWildstyleTextSnapshot()
        commitWildstyleSnapshot()
        _config.update { it.copy(splats = !it.splats) }
    }

    fun toggleDrips() {
        flushPendingWildstyleTextSnapshot()
        commitWildstyleSnapshot()
        _config.update { it.copy(drips = !it.drips) }
    }

    fun toggleHighlights() {
        flushPendingWildstyleTextSnapshot()
        commitWildstyleSnapshot()
        _config.update { it.copy(highlights = !it.highlights) }
    }

    fun toggleGradient() {
        flushPendingWildstyleTextSnapshot()
        commitWildstyleSnapshot()
        _config.update { it.copy(isGradient = !it.isGradient) }
    }

    fun randomize(recordHistory: Boolean = true) {
        if (recordHistory) {
            flushPendingWildstyleTextSnapshot()
            commitWildstyleSnapshot()
        }
        val newFill = random.nextInt(GraffitiPalettes.FILLS.size)
        var newGrad = random.nextInt(GraffitiPalettes.FILLS.size)
        if (newGrad == newFill) {
            newGrad = (newGrad + 1) % GraffitiPalettes.FILLS.size
        }
        val newOutline = random.nextInt(GraffitiPalettes.OUTLINES.size)
        // Avoid transparent wall during randomize for best immediate street wall look
        val newWall = random.nextInt(GraffitiPalettes.WALLS.size - 1)
        val styles = GraffitiFontStyle.values()
        val newStyle = styles[random.nextInt(styles.size)]

        _config.update {
            it.copy(
                fillColorIndex = newFill,
                gradientColorIndex = newGrad,
                outlineColorIndex = newOutline,
                wallIndex = newWall,
                fontStyle = newStyle,
                lean = random.nextBoolean(),
                splats = true,
                drips = random.nextBoolean(),
                highlights = true,
                splatSeed = it.splatSeed + 1,
                outlineThickness = 10f + random.nextInt(12).toFloat(),
                shadowDepth = 12f + random.nextInt(16).toFloat()
            )
        }
    }

    fun setFillColor(index: Int) {
        flushPendingWildstyleTextSnapshot()
        commitWildstyleSnapshot()
        _config.update { it.copy(fillColorIndex = index) }
    }

    fun setGradientColor(index: Int) {
        flushPendingWildstyleTextSnapshot()
        commitWildstyleSnapshot()
        _config.update { it.copy(gradientColorIndex = index, isGradient = true) }
    }

    fun setOutlineColor(index: Int) {
        flushPendingWildstyleTextSnapshot()
        commitWildstyleSnapshot()
        _config.update { it.copy(outlineColorIndex = index) }
    }

    fun setWall(index: Int) {
        flushPendingWildstyleTextSnapshot()
        commitWildstyleSnapshot()
        _config.update { it.copy(wallIndex = index) }
    }

    fun setFontStyle(style: GraffitiFontStyle) {
        flushPendingWildstyleTextSnapshot()
        commitWildstyleSnapshot()
        _config.update { it.copy(fontStyle = style) }
    }

    fun applyMasterStyle(style: com.example.model.SignatureMasterStyle) {
        flushPendingWildstyleTextSnapshot()
        commitWildstyleSnapshot()
        val wallIdx = com.example.model.GraffitiPalettes.WALLS.indexOfFirst { it.type == style.wallType }
            .takeIf { it >= 0 } ?: _config.value.wallIndex
        _config.update {
            it.copy(
                masterStyleId = style.id,
                fontStyle = style.fontStyle,
                fillColorIndex = style.fillColorIndex,
                isGradient = style.isGradient,
                gradientColorIndex = style.gradientColorIndex,
                outlineColorIndex = style.outlineColorIndex,
                wallIndex = wallIdx,
                mascot = style.mascot,
                mascotNormX = null,
                mascotNormY = null,
                mascotScale = 1f,
                highlights = true,
                splats = true,
                drips = true
            )
        }
    }

    fun setMascot(mascot: com.example.model.MascotCharacter) {
        flushPendingWildstyleTextSnapshot()
        commitWildstyleSnapshot()
        _config.update { it.copy(mascot = mascot) }
    }

    fun setMascotPosition(pos: com.example.model.MascotPosition) {
        flushPendingWildstyleTextSnapshot()
        commitWildstyleSnapshot()
        _config.update {
            it.copy(
                mascotPosition = pos,
                mascotNormX = null,
                mascotNormY = null
            )
        }
    }

    fun toggleVerticalLayout() {
        flushPendingWildstyleTextSnapshot()
        commitWildstyleSnapshot()
        _config.update { it.copy(isVerticalLayout = !it.isVerticalLayout) }
    }

    fun isMasterStyleLocked(style: com.example.model.SignatureMasterStyle): Boolean {
        if (hasFullLocalStudioUnlock()) return false
        return style.isPro
    }

    fun isMascotLocked(mascot: com.example.model.MascotCharacter): Boolean {
        if (hasFullLocalStudioUnlock()) return false
        return mascot.isPro
    }

    fun applySignaturePreset(style: GraffitiFontStyle) {
        flushPendingWildstyleTextSnapshot()
        commitWildstyleSnapshot()
        _config.update {
            it.copy(
                fontStyle = style,
                fillColorIndex = style.defaultFillIndex,
                gradientColorIndex = style.defaultGradientIndex,
                outlineColorIndex = style.defaultOutlineIndex,
                lean = style.defaultLean,
                drips = style.defaultDrips,
                isGradient = true
            )
        }
    }

    fun setOutlineThickness(thickness: Float) {
        _config.update { it.copy(outlineThickness = thickness) }
    }

    fun setShadowDepth(depth: Float) {
        _config.update { it.copy(shadowDepth = depth) }
    }

    fun reshuffleSplats(recordHistory: Boolean = true) {
        if (recordHistory) {
            flushPendingWildstyleTextSnapshot()
            commitWildstyleSnapshot()
        }
        _config.update { it.copy(splatSeed = it.splatSeed + 1, splats = true) }
    }

    fun saveToGallery(
        context: Context,
        isTransparent: Boolean = false,
        isSticker: Boolean = false,
        onResult: (Boolean, String) -> Unit
    ) {
        if (!_wallet.value.hasPaidAccess) {
            onResult(false, "🔒 Make any purchase (VIP plan or AI Spray Can pack) to save artwork.")
            return
        }
        viewModelScope.launch {
            val addWatermark = !_wallet.value.hasPaidAccess
            val configSnapshot = _config.value
            val result = withContext(Dispatchers.IO) {
                GraffitiRenderer.saveToGallery(
                    context = context,
                    config = configSnapshot,
                    isTransparent = isTransparent,
                    addWatermark = addWatermark,
                    isSticker = isSticker
                )
            }
            result.fold(
                onSuccess = {
                    recordSaveUsed()
                    val notice = if (addWatermark) " (Watermarked • Upgrade to Pro for Clean HD)" else " (Clean HD)"
                    val itemType = if (isSticker) "Die-cut sticker" else "Artwork"
                    onResult(true, "$itemType saved to Pictures/GraffitiCreator ✔$notice")
                    maybePromptRateUs()
                },
                onFailure = { error ->
                    onResult(false, "Save failed: ${error.localizedMessage ?: "Unknown error"}")
                }
            )
        }
    }

    fun saveDieCutSticker(
        context: Context,
        onResult: (Boolean, String) -> Unit
    ) {
        saveStickerFormat(context, com.example.engine.StickerFormat.DIE_CUT_VINYL, onResult)
    }

    fun saveStickerFormat(
        context: Context,
        format: StickerFormat,
        onResult: (Boolean, String) -> Unit
    ) {
        saveStickerFormatInternal(context, format, "", onResult)
    }

    fun saveStickerFormat(
        context: Context,
        format: StickerFormat,
        customLabel: String,
        onResult: (Boolean, String) -> Unit
    ) {
        saveStickerFormatInternal(context, format, customLabel, onResult)
    }

    private fun saveStickerFormatInternal(
        context: Context,
        format: StickerFormat,
        customLabel: String,
        onResult: (Boolean, String) -> Unit
    ) {
        if (!_wallet.value.hasPaidAccess) {
            onResult(false, "🔒 Make any purchase (VIP plan or AI Spray Can pack) to save stickers.")
            return
        }
        viewModelScope.launch {
            val configSnapshot = _config.value
            val result = withContext(Dispatchers.IO) {
                GraffitiRenderer.saveStickerToGallery(context, configSnapshot, format, customLabel)
            }
            result.fold(
                onSuccess = {
                    recordSaveUsed()
                    onResult(true, "${format.displayName} sticker saved to Pictures/GraffitiCreator ✔")
                    maybePromptRateUs()
                },
                onFailure = { error ->
                    onResult(false, "Sticker save failed: ${error.localizedMessage ?: "Unknown error"}")
                }
            )
        }
    }

    private fun resolveFreehandStickerSource(
        context: Context,
        drawingBitmap: Bitmap,
        wallType: WallType?,
        format: StickerFormat
    ): Bitmap {
        return when (format) {
            StickerFormat.CLEAR_VINYL,
            StickerFormat.DIE_CUT_VINYL,
            StickerFormat.HOLOGRAPHIC_FOIL,
            StickerFormat.HELLO_MY_NAME_IS,
            StickerFormat.THERMAL_LABEL -> drawingBitmap

            StickerFormat.CIRCLE_BADGE,
            StickerFormat.BUMPER_SLAP -> {
                if (wallType != null && wallType != WallType.TRANSPARENT) {
                    GraffitiBrushEngine.compositeArtwork(
                        drawingBitmap.width,
                        drawingBitmap.height,
                        wallType,
                        drawingBitmap,
                        context
                    )
                } else {
                    drawingBitmap
                }
            }
        }
    }

    fun saveFreehandStickerFormat(
        context: Context,
        freehandBitmap: Bitmap,
        format: StickerFormat,
        customLabel: String = "",
        wallType: WallType? = null,
        onResult: (Boolean, String) -> Unit
    ) {
        if (!_wallet.value.hasPaidAccess) {
            onResult(false, "🔒 Make any purchase (VIP plan or AI Spray Can pack) to save stickers.")
            return
        }
        if (freehandBitmap.isRecycled) {
            onResult(false, "Cannot save recycled artwork image.")
            return
        }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                val source = resolveFreehandStickerSource(context, freehandBitmap, wallType, format)
                GraffitiRenderer.saveFreehandStickerToGallery(context, source, format, customLabel)
            }
            result.fold(
                onSuccess = {
                    recordSaveUsed()
                    onResult(true, "${format.displayName} sticker saved to Pictures/GraffitiCreator ✔")
                    maybePromptRateUs()
                },
                onFailure = { error ->
                    onResult(false, "Sticker save failed: ${error.localizedMessage ?: "Unknown error"}")
                }
            )
        }
    }

    fun saveStickerSheetPdf(
        context: Context,
        format: StickerFormat,
        onResult: (Boolean, String, Uri?) -> Unit
    ) {
        saveStickerSheetPdf(
            context = context,
            format = format,
            layout = StickerSheetLayout.UP_6,
            customLabel = "",
            freehandBitmap = null,
            freehandWallType = null,
            showCutGuides = true,
            onResult = onResult
        )
    }

    fun saveStickerSheetPdf(
        context: Context,
        format: StickerFormat,
        layout: StickerSheetLayout = StickerSheetLayout.UP_6,
        customLabel: String = "",
        freehandBitmap: Bitmap? = null,
        freehandWallType: WallType? = null,
        showCutGuides: Boolean = true,
        onResult: (Boolean, String, Uri?) -> Unit
    ) {
        if (!_wallet.value.hasPaidAccess) {
            onResult(false, "🔒 Make any purchase (VIP plan or AI Spray Can pack) to print sticker sheets.", null)
            return
        }
        if (freehandBitmap != null && freehandBitmap.isRecycled) {
            onResult(false, "Cannot export recycled artwork image.", null)
            return
        }
        viewModelScope.launch {
            val configSnapshot = _config.value
            val result = withContext(Dispatchers.IO) {
                val sourceBitmap = freehandBitmap?.let {
                    resolveFreehandStickerSource(context, it, freehandWallType, format)
                }
                GraffitiRenderer.saveStickerSheetPdf(
                    context = context,
                    config = configSnapshot,
                    format = format,
                    layout = layout,
                    customLabel = customLabel,
                    sourceBitmap = sourceBitmap,
                    showCutGuides = showCutGuides,
                    saveToCacheOnly = false
                )
            }
            result.fold(
                onSuccess = { uri ->
                    recordSaveUsed()
                    onResult(
                        true,
                        "${layout.label} ${format.displayName} Sticker Sheet PDF ready in Downloads/GraffitiCreator ✔",
                        uri
                    )
                    maybePromptRateUs()
                },
                onFailure = { error ->
                    onResult(false, "Sticker Sheet PDF failed: ${error.localizedMessage ?: "Unknown error"}", null)
                }
            )
        }
    }

    fun printStickerSheetDirect(
        context: Context,
        format: StickerFormat,
        layout: StickerSheetLayout = StickerSheetLayout.UP_6,
        customLabel: String = "",
        freehandBitmap: Bitmap? = null,
        freehandWallType: WallType? = null,
        showCutGuides: Boolean = true,
        onResult: (Boolean, String) -> Unit
    ) {
        if (!_wallet.value.hasPaidAccess) {
            onResult(false, "🔒 Make any purchase (VIP plan or AI Spray Can pack) to print sticker sheets.")
            return
        }
        if (freehandBitmap != null && freehandBitmap.isRecycled) {
            onResult(false, "Cannot print recycled artwork image.")
            return
        }
        viewModelScope.launch {
            val configSnapshot = _config.value
            val pdfResult = withContext(Dispatchers.IO) {
                val sourceBitmap = freehandBitmap?.let {
                    resolveFreehandStickerSource(context, it, freehandWallType, format)
                }
                GraffitiRenderer.saveStickerSheetPdf(
                    context = context,
                    config = configSnapshot,
                    format = format,
                    layout = layout,
                    customLabel = customLabel,
                    sourceBitmap = sourceBitmap,
                    showCutGuides = showCutGuides,
                    saveToCacheOnly = true
                )
            }
            pdfResult.fold(
                onSuccess = { uri ->
                    val printResult = GraffitiRenderer.printStickerSheet(
                        context = context,
                        pdfUri = uri,
                        jobName = "Project Graffiti ${layout.label} ${format.displayName}"
                    )
                    printResult.fold(
                        onSuccess = {
                            recordSaveUsed()
                            onResult(true, "Print dialog opened for ${layout.label} ${format.displayName} sheet 🖨️")
                            maybePromptRateUs()
                        },
                        onFailure = { err ->
                            onResult(false, "Direct print failed: ${err.localizedMessage ?: "Unknown error"}")
                        }
                    )
                },
                onFailure = { error ->
                    onResult(false, "Sticker Sheet PDF failed: ${error.localizedMessage ?: "Unknown error"}")
                }
            )
        }
    }

    fun shareGraffiti(context: Context, isTransparent: Boolean = false, isSticker: Boolean = false) {
        if (!_wallet.value.hasPaidAccess) return
        viewModelScope.launch {
            val addWatermark = !_wallet.value.hasPaidAccess
            val configSnapshot = _config.value
            val uri = withContext(Dispatchers.IO) {
                GraffitiRenderer.createShareUri(
                    context = context,
                    config = configSnapshot,
                    isTransparent = isTransparent,
                    addWatermark = addWatermark,
                    isSticker = isSticker
                )
            }
            if (uri != null) {
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "image/png"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, "My Graffiti Artwork: ${configSnapshot.text}")
                    putExtra(Intent.EXTRA_TEXT, "Check out my graffiti piece created with Project Graffiti!")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                (context.applicationContext as? com.example.GraffitiApp)?.appOpenAdManager?.skipNextResume()
                context.startActivity(Intent.createChooser(intent, "Share Graffiti Artwork"))
            }
        }
    }

    fun shareStickerFormat(context: Context, format: StickerFormat) {
        shareStickerFormatInternal(context, format, "")
    }

    fun shareStickerFormat(context: Context, format: StickerFormat, customLabel: String) {
        shareStickerFormatInternal(context, format, customLabel)
    }

    private fun shareStickerFormatInternal(
        context: Context,
        format: StickerFormat,
        customLabel: String
    ) {
        if (!_wallet.value.hasPaidAccess) return
        viewModelScope.launch {
            val configSnapshot = _config.value
            val uri = withContext(Dispatchers.IO) {
                GraffitiRenderer.createStickerShareUri(context, configSnapshot, format, customLabel)
            }
            if (uri != null) {
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "image/png"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, "My ${format.displayName} Sticker: ${configSnapshot.text}")
                    putExtra(Intent.EXTRA_TEXT, "Check out my ${format.displayName} graffiti sticker created with Project Graffiti!")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                val chooser = Intent.createChooser(intent, "Share ${format.displayName} Sticker")
                if (context !is android.app.Activity) {
                    chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                (context.applicationContext as? com.example.GraffitiApp)?.appOpenAdManager?.skipNextResume()
                context.startActivity(chooser)
            }
        }
    }

    fun shareFreehandStickerFormat(
        context: Context,
        freehandBitmap: Bitmap,
        format: StickerFormat,
        customLabel: String = "",
        wallType: WallType? = null
    ) {
        if (!_wallet.value.hasPaidAccess || freehandBitmap.isRecycled) return
        viewModelScope.launch {
            val uri = withContext(Dispatchers.IO) {
                val source = resolveFreehandStickerSource(context, freehandBitmap, wallType, format)
                GraffitiRenderer.createFreehandStickerShareUri(context, source, format, customLabel)
            }
            if (uri != null) {
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "image/png"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, "My ${format.displayName} Graffiti Sticker")
                    putExtra(Intent.EXTRA_TEXT, "Check out my ${format.displayName} graffiti sticker created with Project Graffiti!")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                val chooser = Intent.createChooser(intent, "Share ${format.displayName} Sticker")
                if (context !is android.app.Activity) {
                    chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                (context.applicationContext as? com.example.GraffitiApp)?.appOpenAdManager?.skipNextResume()
                context.startActivity(chooser)
            }
        }
    }

    fun shareFreehandArtwork(
        context: Context,
        drawingBitmap: Bitmap,
        wallType: WallType,
        isTransparent: Boolean = false
    ) {
        if (!_wallet.value.hasPaidAccess || drawingBitmap.isRecycled) return
        viewModelScope.launch {
            val uri = withContext(Dispatchers.IO) {
                try {
                    val finalBitmap = if (isTransparent || wallType == WallType.TRANSPARENT) {
                        drawingBitmap
                    } else {
                        GraffitiBrushEngine.compositeArtwork(
                            drawingBitmap.width,
                            drawingBitmap.height,
                            wallType,
                            drawingBitmap,
                            context
                        )
                    }
                    val cacheDir = File(context.cacheDir, "images").apply { mkdirs() }
                    val shareFile = File(cacheDir, "share_freehand.png")
                    FileOutputStream(shareFile).use { out ->
                        finalBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                    }
                    androidx.core.content.FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        shareFile
                    )
                } catch (e: Exception) {
                    Log.e("GraffitiViewModel", "Freehand share failed", e)
                    null
                }
            }
            if (uri != null) {
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "image/png"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, "My Freehand Graffiti Artwork")
                    putExtra(Intent.EXTRA_TEXT, "Check out my freehand graffiti piece created with Project Graffiti!")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                val chooser = Intent.createChooser(intent, "Share Freehand Artwork")
                if (context !is android.app.Activity) {
                    chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                (context.applicationContext as? com.example.GraffitiApp)?.appOpenAdManager?.skipNextResume()
                context.startActivity(chooser)
            }
        }
    }

    fun shareStickerSheetPdf(
        context: Context,
        format: StickerFormat,
        layout: StickerSheetLayout = StickerSheetLayout.UP_6,
        customLabel: String = "",
        freehandBitmap: Bitmap? = null,
        freehandWallType: WallType? = null,
        showCutGuides: Boolean = true
    ) {
        if (!_wallet.value.hasPaidAccess) return
        if (freehandBitmap != null && freehandBitmap.isRecycled) return
        viewModelScope.launch {
            val configSnapshot = _config.value
            val result = withContext(Dispatchers.IO) {
                val sourceBitmap = freehandBitmap?.let {
                    resolveFreehandStickerSource(context, it, freehandWallType, format)
                }
                GraffitiRenderer.saveStickerSheetPdf(
                    context = context,
                    config = configSnapshot,
                    format = format,
                    layout = layout,
                    customLabel = customLabel,
                    sourceBitmap = sourceBitmap,
                    showCutGuides = showCutGuides,
                    saveToCacheOnly = true
                )
            }
            result.onSuccess { uri ->
                launchPdfShareChooser(context, uri, "${layout.label} ${format.displayName} Sticker Sheet")
            }
        }
    }

    fun shareStickerSheetPdf(context: Context, uri: Uri) {
        if (!_wallet.value.hasPaidAccess) return
        launchPdfShareChooser(context, uri, "Project Graffiti Sticker Sheet")
    }

    private fun launchPdfShareChooser(
        context: Context,
        uri: Uri,
        title: String = "Project Graffiti Sticker Sheet"
    ) {
        try {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, title)
                putExtra(Intent.EXTRA_TEXT, "Here is my printable A4 sticker sheet PDF created with Project Graffiti!")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(intent, "Share Sticker Sheet PDF")
            if (context !is android.app.Activity) {
                chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            (context.applicationContext as? com.example.GraffitiApp)?.appOpenAdManager?.skipNextResume()
            context.startActivity(chooser)
        } catch (e: Exception) {
            Log.e("GraffitiViewModel", "Share sticker sheet PDF failed", e)
        }
    }

    fun saveToPdf(
        context: Context,
        onResult: (Boolean, String, android.net.Uri?) -> Unit
    ) {
        if (!_wallet.value.hasPaidAccess) {
            onResult(false, "🔒 Make any purchase (VIP plan or AI Spray Can pack) to print PDFs.", null)
            return
        }
        viewModelScope.launch {
            val addWatermark = !_wallet.value.hasPaidAccess
            val configSnapshot = _config.value
            val result = withContext(Dispatchers.IO) {
                GraffitiRenderer.saveToPdf(context, configSnapshot, addWatermark = addWatermark)
            }
            result.fold(
                onSuccess = { uri ->
                    recordSaveUsed()
                    val freeNotice = if (addWatermark) " (Watermarked • Upgrade to Pro for Clean HD)" else " (Clean Pro Poster)"
                    onResult(true, "PDF saved to Downloads/GraffitiCreator ✔$freeNotice", uri)
                    maybePromptRateUs()
                },
                onFailure = { error ->
                    onResult(false, "PDF generation failed: ${error.localizedMessage ?: "Unknown error"}", null)
                }
            )
        }
    }

    fun sharePdf(context: Context) {
        if (!_wallet.value.hasPaidAccess) return
        viewModelScope.launch {
            val addWatermark = !_wallet.value.hasPaidAccess
            val configSnapshot = _config.value
            val uri = withContext(Dispatchers.IO) {
                GraffitiRenderer.createPdfShareUri(context, configSnapshot, addWatermark = addWatermark)
            }
            if (uri != null) {
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "application/pdf"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, "Graffiti Poster: ${configSnapshot.text}")
                    putExtra(Intent.EXTRA_TEXT, "Here is the printable graffiti PDF poster for '${configSnapshot.text}'!")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                (context.applicationContext as? com.example.GraffitiApp)?.appOpenAdManager?.skipNextResume()
                context.startActivity(Intent.createChooser(intent, "Share Graffiti PDF"))
            }
        }
    }

    fun openPdf(context: Context, uri: android.net.Uri) {
        try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/pdf")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            (context.applicationContext as? com.example.GraffitiApp)?.appOpenAdManager?.skipNextResume()
            context.startActivity(intent)
        } catch (_: Exception) {
            sharePdf(context)
        }
    }

    fun saveToBlackbook(title: String = "", onResult: (Boolean, String) -> Unit = { _, _ -> }) {
        val tier = _subscriptionTier.value
        if (!canSaveToBlackbook()) {
            val msg = if (tier == SubscriptionTier.PACKOUT_PRO) {
                "Black Book limit reached (3/3 items). Upgrade to Pro Plus for unlimited saves!"
            } else {
                "Black Book saving requires a Pro subscription or paid credit pack."
            }
            onResult(false, msg)
            return
        }
        viewModelScope.launch {
            val cleanTitle = if (title.isBlank()) _config.value.text else title
            val entity = SavedGraffiti.fromConfig(cleanTitle, _config.value)
            repository.save(entity)
            recordSaveUsed()
            runCatching { EngagePublisher.publishContinuation(appContext) }
            onResult(true, "Wildstyle piece saved to Blackbook! 🎨")
        }
    }

    fun shareSavedItem(context: Context, saved: SavedGraffiti) {
        if (!_wallet.value.hasActivePaidAccess) return
        val aiImageFileName = saved.extractAiImageFileName()
        if (aiImageFileName != null || saved.fontStyleName == SavedGraffiti.FONT_STYLE_NANO_BANANA_AI) {
            val safeName = aiImageFileName?.let { File(it).name } ?: return
            viewModelScope.launch {
                val decoded = withContext(Dispatchers.IO) {
                    val file = File(File(appContext.filesDir, AI_BLACKBOOK_DIR), safeName)
                    if (file.exists()) BitmapFactory.decodeFile(file.absolutePath) else null
                } ?: return@launch
                shareNanoBananaArtwork(context, decoded, saved.text)
            }
        } else {
            viewModelScope.launch {
                val uri = withContext(Dispatchers.IO) {
                    GraffitiRenderer.createShareUri(
                        context = context,
                        config = saved.toConfig(),
                        isTransparent = false,
                        addWatermark = false,
                        isSticker = false
                    )
                }
                if (uri != null) {
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "image/png"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        putExtra(Intent.EXTRA_SUBJECT, "My Graffiti Artwork: ${saved.text}")
                        putExtra(Intent.EXTRA_TEXT, "Check out my graffiti piece created with Project Graffiti!")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    val chooser = Intent.createChooser(intent, "Share Graffiti Artwork")
                    if (context !is android.app.Activity) {
                        chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    (context.applicationContext as? com.example.GraffitiApp)?.appOpenAdManager?.skipNextResume()
                    context.startActivity(chooser)
                }
            }
        }
    }

    fun saveNanoBananaToBlackbook(
        bitmap: Bitmap,
        prompt: String,
        onResult: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        val tier = _subscriptionTier.value
        if (!canSaveToBlackbook()) {
            val msg = if (tier == SubscriptionTier.PACKOUT_PRO) {
                "Black Book limit reached (3/3 items). Upgrade to Pro Plus for unlimited saves!"
            } else {
                "Black Book saving requires a Pro subscription or paid credit pack."
            }
            onResult(false, msg)
            return
        }
        if (bitmap.isRecycled) {
            onResult(false, "Cannot save recycled artwork image.")
            return
        }
        viewModelScope.launch {
            var writtenFile: File? = null
            try {
                val fileName = "nb_${System.currentTimeMillis()}_${random.nextInt(100000)}.png"
                val savedFile = withContext(Dispatchers.IO) {
                    val dir = File(appContext.filesDir, AI_BLACKBOOK_DIR).apply { mkdirs() }
                    val outFile = File(dir, fileName)
                    val ok = FileOutputStream(outFile).use { out ->
                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                    }
                    if (!ok) {
                        outFile.delete()
                        throw IllegalStateException("Failed to encode PNG")
                    }
                    outFile
                }
                writtenFile = savedFile
                val cleanPrompt = prompt.trim().ifBlank { "Nano Banana AI Art" }.take(60)
                val entity = SavedGraffiti.forNanoBananaAi(
                    title = cleanPrompt,
                    prompt = cleanPrompt,
                    imageFileName = savedFile.name,
                    wallIndex = _config.value.wallIndex
                )
                repository.save(entity)
                recordSaveUsed()
                runCatching { EngagePublisher.publishContinuation(appContext) }
                onResult(true, "AI artwork saved to Blackbook! 🍌")
                maybePromptRateUs()
            } catch (e: CancellationException) {
                withContext(Dispatchers.IO + NonCancellable) {
                    writtenFile?.delete()
                }
                throw e
            } catch (e: Exception) {
                withContext(Dispatchers.IO + NonCancellable) {
                    writtenFile?.delete()
                }
                Log.e("GraffitiViewModel", "Failed to save Nano Banana artwork to Blackbook", e)
                onResult(false, "Failed to save AI artwork to Blackbook.")
            }
        }
    }

    fun loadSaved(saved: SavedGraffiti) {
        val aiImageFileName = saved.extractAiImageFileName()
        if (aiImageFileName != null || saved.fontStyleName == SavedGraffiti.FONT_STYLE_NANO_BANANA_AI) {
            if (aiImageFileName == null) {
                clearCustomWallBitmap()
                _nanoBananaUiState.value = NanoBananaUiState.Error(
                    "Saved artwork image file is unavailable on this device."
                )
                return
            }
            val safeName = File(aiImageFileName).name
            viewModelScope.launch {
                val decoded = withContext(Dispatchers.IO) {
                    val file = File(File(appContext.filesDir, AI_BLACKBOOK_DIR), safeName)
                    if (file.exists()) BitmapFactory.decodeFile(file.absolutePath) else null
                }
                if (decoded == null) {
                    clearCustomWallBitmap()
                    _nanoBananaUiState.value = NanoBananaUiState.Error(
                        "Saved artwork image file is unavailable on this device."
                    )
                } else {
                    _nanoBananaUiState.value = NanoBananaUiState.Success(decoded, saved.text)
                    applyCustomWallBitmap(decoded)
                }
            }
        } else {
            clearCustomWallBitmap()
            _config.value = saved.toConfig()
        }
    }

    fun deleteSaved(id: Long) {
        val aiImageFileName = savedCreations.value
            .firstOrNull { it.id == id }
            ?.extractAiImageFileName()
        viewModelScope.launch {
            repository.delete(id)
            if (!aiImageFileName.isNullOrBlank()) {
                val safeName = File(aiImageFileName).name
                withContext(Dispatchers.IO) {
                    File(File(appContext.filesDir, AI_BLACKBOOK_DIR), safeName).delete()
                }
            }
        }
    }

    fun saveDrawnArtwork(
        context: Context,
        bitmap: Bitmap,
        wallType: com.example.model.WallType,
        onResult: (Boolean, String) -> Unit
    ) {
        if (!_wallet.value.hasPaidAccess) {
            onResult(false, "🔒 Make any purchase (VIP plan or AI Spray Can pack) to save freehand artwork.")
            return
        }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                GraffitiBrushEngine.saveDrawnArtwork(context, bitmap, wallType)
            }
            result.fold(
                onSuccess = {
                    recordSaveUsed()
                    onResult(true, "Freehand tag saved to Pictures/GraffitiCreator ✔")
                    maybePromptRateUs()
                },
                onFailure = { err ->
                    onResult(false, "Save failed: ${err.localizedMessage ?: "Unknown error"}")
                }
            )
        }
    }

    fun saveDrawnToBlackbook(
        title: String,
        wallType: com.example.model.WallType,
        onResult: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        val tier = _subscriptionTier.value
        if (!canSaveToBlackbook()) {
            val msg = if (tier == SubscriptionTier.PACKOUT_PRO) {
                "Black Book limit reached (3/3 items). Upgrade to Pro Plus for unlimited saves!"
            } else {
                "Black Book saving requires a Pro subscription or paid credit pack."
            }
            onResult(false, msg)
            return
        }
        viewModelScope.launch {
            val wallIdx = com.example.model.GraffitiPalettes.WALLS.indexOfFirst { it.type == wallType }.coerceAtLeast(0)
            val cleanTitle = if (title.isBlank()) "Freehand Tag" else title
            val entity = SavedGraffiti(
                title = cleanTitle,
                text = cleanTitle,
                fillColorIndex = 0,
                isGradient = false,
                gradientColorIndex = 0,
                outlineColorIndex = 0,
                wallIndex = wallIdx,
                lean = false,
                splats = false,
                drips = true,
                highlights = false,
                fontStyleName = "FREEHAND",
                outlineThickness = 14f,
                shadowDepth = 14f,
                splatSeed = 42,
                splatDensity = 12
            )
            repository.save(entity)
            recordSaveUsed()
            runCatching { EngagePublisher.publishContinuation(appContext) }
            onResult(true, "Freehand tag saved to Blackbook! 🎨")
        }
    }

    // ---- Nano Banana AI Studio History & State ----
    private fun syncNanoBananaHistoryFlags() {
        _canUndoNanoBanana.value = nanoBananaUndoStack.isNotEmpty() ||
            (pendingNanoBananaPromptSnapshot != null &&
                pendingNanoBananaPromptSnapshot?.prompt != _nanoBananaPrompt.value)
        _canRedoNanoBanana.value = nanoBananaRedoStack.isNotEmpty()
    }

    private fun currentNanoBananaSnapshot(): NanoBananaSnapshot = NanoBananaSnapshot(
        prompt = _nanoBananaPrompt.value,
        selectedStyleId = _nanoBananaSelectedStyleId.value,
        mode = _nanoBananaMode.value,
        sketchStrokes = _nanoBananaSketchStrokes.value.toList(),
        uiState = _nanoBananaUiState.value
    )

    private fun pushNanoBananaSnapshot(snapshot: NanoBananaSnapshot = currentNanoBananaSnapshot()) {
        if (nanoBananaUndoStack.size >= MAX_HISTORY_SNAPSHOTS) {
            nanoBananaUndoStack.removeFirst()
        }
        nanoBananaUndoStack.addLast(snapshot)
        nanoBananaRedoStack.clear()
        syncNanoBananaHistoryFlags()
    }

    private fun flushPendingNanoBananaPromptSnapshot() {
        nanoBananaPromptDebounceJob?.cancel()
        nanoBananaPromptDebounceJob = null
        val pending = pendingNanoBananaPromptSnapshot ?: return
        pendingNanoBananaPromptSnapshot = null
        if (pending.prompt != _nanoBananaPrompt.value) {
            pushNanoBananaSnapshot(pending)
        } else {
            syncNanoBananaHistoryFlags()
        }
    }

    fun addNanoBananaSketchStroke(stroke: FreehandStroke) {
        flushPendingNanoBananaPromptSnapshot()
        pushNanoBananaSnapshot()
        _nanoBananaSketchStrokes.update { it + stroke }
    }

    fun updateNanoBananaPrompt(prompt: String) {
        if (pendingNanoBananaPromptSnapshot == null) {
            pendingNanoBananaPromptSnapshot = currentNanoBananaSnapshot()
        }
        _nanoBananaPrompt.value = prompt
        syncNanoBananaHistoryFlags()
        nanoBananaPromptDebounceJob?.cancel()
        nanoBananaPromptDebounceJob = viewModelScope.launch {
            delay(300L)
            flushPendingNanoBananaPromptSnapshot()
        }
    }

    fun selectNanoBananaStyle(style: NanoBananaStyle) {
        flushPendingNanoBananaPromptSnapshot()
        pushNanoBananaSnapshot()
        _nanoBananaSelectedStyleId.value = style.id
        _nanoBananaPrompt.value = style.prompt
    }

    fun setNanoBananaAspectRatio(aspectRatio: NanoBananaAspectRatio) {
        _nanoBananaAspectRatio.value = aspectRatio
    }

    fun updateNanoBananaTagText(tag: String) {
        _nanoBananaTagText.value = tag.take(18)
    }

    fun setNanoBananaMode(mode: NanoBananaMode) {
        flushPendingNanoBananaPromptSnapshot()
        pushNanoBananaSnapshot()
        val prevStyle = NanoBananaPresets.STYLES.firstOrNull { it.id == _nanoBananaSelectedStyleId.value }
        _nanoBananaMode.value = mode
        if ((mode == NanoBananaMode.CHARACTER_STICKER || mode == NanoBananaMode.EDIT_IMAGE) &&
            prevStyle != null &&
            _nanoBananaPrompt.value == prevStyle.prompt
        ) {
            _nanoBananaPrompt.value = ""
        }
    }

    fun undoNanoBanana() {
        flushPendingNanoBananaPromptSnapshot()
        if (nanoBananaUndoStack.isEmpty()) return
        val prev = nanoBananaUndoStack.removeLast()
        if (nanoBananaRedoStack.size >= MAX_HISTORY_SNAPSHOTS) {
            nanoBananaRedoStack.removeFirst()
        }
        nanoBananaRedoStack.addLast(currentNanoBananaSnapshot())
        _nanoBananaPrompt.value = prev.prompt
        _nanoBananaSelectedStyleId.value = prev.selectedStyleId
        _nanoBananaMode.value = prev.mode
        _nanoBananaSketchStrokes.value = prev.sketchStrokes
        _nanoBananaUiState.value = prev.uiState
        syncNanoBananaHistoryFlags()
    }

    fun redoNanoBanana() {
        flushPendingNanoBananaPromptSnapshot()
        if (nanoBananaRedoStack.isEmpty()) return
        val next = nanoBananaRedoStack.removeLast()
        if (nanoBananaUndoStack.size >= MAX_HISTORY_SNAPSHOTS) {
            nanoBananaUndoStack.removeFirst()
        }
        nanoBananaUndoStack.addLast(currentNanoBananaSnapshot())
        _nanoBananaPrompt.value = next.prompt
        _nanoBananaSelectedStyleId.value = next.selectedStyleId
        _nanoBananaMode.value = next.mode
        _nanoBananaSketchStrokes.value = next.sketchStrokes
        _nanoBananaUiState.value = next.uiState
        syncNanoBananaHistoryFlags()
    }

    fun deleteNanoBananaWork() {
        flushPendingNanoBananaPromptSnapshot()
        pushNanoBananaSnapshot()
        _nanoBananaSketchStrokes.value = emptyList()
        _nanoBananaPrompt.value = ""
        _nanoBananaUiState.value = NanoBananaUiState.Idle
    }

    fun consumeDeepLinkRoute(route: EngageDeepLinkRoute) {
        when (route) {
            is EngageDeepLinkRoute.StudioStyle -> {
                val nanoStyle = NanoBananaPresets.STYLES.firstOrNull {
                    it.id.equals(route.styleId, ignoreCase = true)
                }
                if (nanoStyle != null) {
                    selectNanoBananaStyle(nanoStyle)
                    _activePage.value = AppNavigationPage.NANO_BANANA_AI
                } else {
                    val wildTemplate = com.example.model.WildstylePresets.TEMPLATES.firstOrNull {
                        it.id.equals(route.styleId, ignoreCase = true)
                    }
                    if (wildTemplate != null) {
                        selectWildstyleTemplate(wildTemplate)
                    }
                    _activePage.value = AppNavigationPage.WILDSTYLE_STUDIO
                }
            }
            is EngageDeepLinkRoute.StudioPage -> {
                _activePage.value = route.page
                val tag = route.tagText?.trim()
                if (!tag.isNullOrEmpty()) {
                    flushPendingWildstyleTextSnapshot()
                    commitWildstyleSnapshot()
                    _config.update { it.copy(text = tag) }
                }
            }
            is EngageDeepLinkRoute.ViewSaved -> {
                val existing = savedCreations.value.firstOrNull { it.id == route.savedId }
                if (existing != null) {
                    loadSaved(existing)
                    _activePage.value = if (existing.fontStyleName == SavedGraffiti.FONT_STYLE_NANO_BANANA_AI) {
                        AppNavigationPage.NANO_BANANA_AI
                    } else {
                        AppNavigationPage.WILDSTYLE_STUDIO
                    }
                } else {
                    viewModelScope.launch {
                        val found = savedCreations.value.firstOrNull { it.id == route.savedId }
                            ?: repository.allSaved.first().firstOrNull { it.id == route.savedId }
                        if (found != null) {
                            loadSaved(found)
                            _activePage.value = if (found.fontStyleName == SavedGraffiti.FONT_STYLE_NANO_BANANA_AI) {
                                AppNavigationPage.NANO_BANANA_AI
                            } else {
                                AppNavigationPage.WILDSTYLE_STUDIO
                            }
                        } else {
                            _activePage.value = AppNavigationPage.WILDSTYLE_STUDIO
                        }
                    }
                }
            }
            EngageDeepLinkRoute.SignIn -> {
                _pendingOpenCloudSync.value = true
            }
        }
    }

    // ---- Gemini Nano Banana 2 Image Generation & Editing ----
    fun generateNanoBananaArt(
        promptText: String,
        styleName: String? = null,
        stylePrompt: String? = null,
        characterName: String? = null,
        tagText: String? = null,
        aspectRatio: NanoBananaAspectRatio = _nanoBananaAspectRatio.value,
        sketchBitmap: Bitmap? = null
    ) {
        val synthCheck = com.example.model.canSynthesizeNanoBanana(_wallet.value)
        if (!synthCheck.allowed) {
            val msg = if (synthCheck.reason == "OUT_OF_CREDITS") {
                "Out of AI Paint spray cans. Tap the 🍌 pill to top up or unlock a VIP Plan!"
            } else {
                "🔒 AI Studio requires a paid plan, AI Spray Can pack, or rewarded free token."
            }
            _nanoBananaUiState.value = NanoBananaUiState.Error(msg)
            return
        }
        val cleaned = promptText.trim(' ', '"', '\'', '\t', '\n', '\r')
        val cleanedStylePrompt = stylePrompt?.trim(' ', '"', '\'', '\t', '\n', '\r')
        val cleanedTag = tagText?.trim(' ', '"', '\'', '\t', '\n', '\r')
        if (cleaned.isBlank() && cleanedStylePrompt.isNullOrBlank() && cleanedTag.isNullOrBlank()) {
            Log.e("GraffitiViewModel", "Nano Banana generation failed [code=BLANK_INPUT]")
            _nanoBananaUiState.value = NanoBananaUiState.Error(AI_UNAVAILABLE_MSG)
            return
        }

        val effectivePrompt = NanoBananaService.buildStreetArtPrompt(
            userText = promptText,
            styleName = styleName,
            stylePrompt = stylePrompt,
            characterName = characterName,
            tagText = cleanedTag
        ).ifBlank {
            Log.e("GraffitiViewModel", "Nano Banana generation failed [code=BLANK_INPUT]")
            _nanoBananaUiState.value = NanoBananaUiState.Error(AI_UNAVAILABLE_MSG)
            return
        }

        val reservation = tryReserveAiSlot()
        if (!reservation.allowed) {
            _nanoBananaUiState.value = NanoBananaUiState.Error("Out of AI Paint spray cans. Tap the 🍌 pill to top up or unlock a VIP Plan!")
            return
        }

        val usableSketch = sketchBitmap?.takeIf { !it.isRecycled }
        val isFreeRewardedRender = !reservation.usedByok && _wallet.value.freeTokens > 0
        val resolvedImageSize = if (isFreeRewardedRender) ImageSize.SIZE_512 else ImageSize.SIZE_1K
        viewModelScope.launch {
            var deductCredit = false
            val loadingText = if (usableSketch != null) {
                "Turning your sketch into street art with Nano Banana (${aspectRatio.label})..."
            } else {
                "Synthesizing street art with Nano Banana (${aspectRatio.label}, 30-60s)..."
            }
            _nanoBananaUiState.value = NanoBananaUiState.Loading(loadingText)
            try {
                withTimeout(95_000L) {
                    val customKey = if (reservation.usedByok) reservation.customKey else null
                    val result = if (usableSketch != null) {
                        NanoBananaService.generateImageFromSketch(
                            sketchBitmap = usableSketch,
                            promptText = effectivePrompt,
                            customApiKey = customKey,
                            aspectRatio = aspectRatio,
                            imageSize = resolvedImageSize
                        )
                    } else {
                        NanoBananaService.generateImage(
                            promptText = effectivePrompt,
                            customApiKey = customKey,
                            aspectRatio = aspectRatio,
                            imageSize = resolvedImageSize
                        )
                    }
                    result.fold(
                        onSuccess = { bitmap ->
                            deductCredit = true
                            flushPendingNanoBananaPromptSnapshot()
                            pushNanoBananaSnapshot()
                            if (usableSketch != null) {
                                _nanoBananaSketchStrokes.value = emptyList()
                            }
                            _nanoBananaUiState.value = NanoBananaUiState.Success(bitmap, effectivePrompt)
                        },
                        onFailure = { error ->
                            deductCredit = false
                            val errorCode = extractAiErrorCode(error)
                            Log.e("GraffitiViewModel", "Nano Banana generation failed [code=$errorCode]", error)
                            _nanoBananaUiState.value = NanoBananaUiState.Error(
                                NanoBananaService.userFacingMessageForErrorCode(errorCode)
                            )
                        }
                    )
                }
            } catch (e: TimeoutCancellationException) {
                deductCredit = false
                Log.e("GraffitiViewModel", "Nano Banana generation failed [code=TIMEOUT]", e)
                _nanoBananaUiState.value = NanoBananaUiState.Error(AI_UNAVAILABLE_MSG)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                deductCredit = false
                val errorCode = extractAiErrorCode(e)
                Log.e("GraffitiViewModel", "Nano Banana generation exception [code=$errorCode]", e)
                _nanoBananaUiState.value = NanoBananaUiState.Error(
                    NanoBananaService.userFacingMessageForErrorCode(errorCode)
                )
            } finally {
                releaseAiSlot(
                    deductCredit = deductCredit && !reservation.usedByok,
                    usedByok = reservation.usedByok
                )
            }
        }
    }

    fun editNanoBananaArt(inputBitmap: Bitmap, instruction: String) {
        val synthCheck = com.example.model.canSynthesizeNanoBanana(_wallet.value)
        if (!synthCheck.allowed) {
            val msg = if (synthCheck.reason == "OUT_OF_CREDITS") {
                "Out of AI Paint spray cans. Tap the 🍌 pill to top up or unlock a VIP Plan!"
            } else {
                "🔒 AI Studio requires a paid plan, AI Spray Can pack, or rewarded free token."
            }
            _nanoBananaUiState.value = NanoBananaUiState.Error(msg)
            return
        }
        val cleaned = instruction.trim(' ', '"', '\'', '\t', '\n', '\r')
        if (cleaned.isBlank()) {
            Log.e("GraffitiViewModel", "Nano Banana edit failed [code=BLANK_INPUT]")
            _nanoBananaUiState.value = NanoBananaUiState.Error(AI_UNAVAILABLE_MSG)
            return
        }

        val reservation = tryReserveAiSlot()
        if (!reservation.allowed) {
            _nanoBananaUiState.value = NanoBananaUiState.Error("Out of AI Paint spray cans. Tap the 🍌 pill to top up or unlock a VIP Plan!")
            return
        }

        viewModelScope.launch {
            var deductCredit = false
            _nanoBananaUiState.value = NanoBananaUiState.Loading("Applying edits with Nano Banana 2 (30-60s)...")
            try {
                withTimeout(95_000L) {
                    val customKey = if (reservation.usedByok) reservation.customKey else null
                    val result = NanoBananaService.editImage(inputBitmap, instruction, customApiKey = customKey)
                    result.fold(
                        onSuccess = { bitmap ->
                            deductCredit = true
                            flushPendingNanoBananaPromptSnapshot()
                            pushNanoBananaSnapshot()
                            _nanoBananaSketchStrokes.value = emptyList()
                            _nanoBananaUiState.value = NanoBananaUiState.Success(bitmap, instruction)
                        },
                        onFailure = { error ->
                            deductCredit = false
                            val errorCode = extractAiErrorCode(error)
                            Log.e("GraffitiViewModel", "Nano Banana edit failed [code=$errorCode]", error)
                            _nanoBananaUiState.value = NanoBananaUiState.Error(
                                NanoBananaService.userFacingMessageForErrorCode(errorCode)
                            )
                        }
                    )
                }
            } catch (e: TimeoutCancellationException) {
                deductCredit = false
                Log.e("GraffitiViewModel", "Nano Banana edit failed [code=TIMEOUT]", e)
                _nanoBananaUiState.value = NanoBananaUiState.Error(AI_UNAVAILABLE_MSG)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                deductCredit = false
                val errorCode = extractAiErrorCode(e)
                Log.e("GraffitiViewModel", "Nano Banana edit exception [code=$errorCode]", e)
                _nanoBananaUiState.value = NanoBananaUiState.Error(
                    NanoBananaService.userFacingMessageForErrorCode(errorCode)
                )
            } finally {
                releaseAiSlot(
                    deductCredit = deductCredit && !reservation.usedByok,
                    usedByok = reservation.usedByok
                )
            }
        }
    }

    fun applyCustomWallBitmap(bitmap: Bitmap, recordHistory: Boolean = true) {
        if (recordHistory) {
            flushPendingWildstyleTextSnapshot()
            commitWildstyleSnapshot()
        }
        _customWallBitmap.value = bitmap
        GraffitiRenderer.customBackgroundBitmap = bitmap
    }

    fun clearCustomWallBitmap(recordHistory: Boolean = true) {
        if (recordHistory && _customWallBitmap.value != null) {
            flushPendingWildstyleTextSnapshot()
            commitWildstyleSnapshot()
        }
        _customWallBitmap.value = null
        GraffitiRenderer.customBackgroundBitmap = null
    }

    fun generateCustomCharacterSticker(
        prompt: String,
        onSprayCan: Boolean = false,
        applyToPiece: Boolean = true,
        onOutOfCredits: () -> Unit = {},
        onComplete: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        val synthCheck = com.example.model.canSynthesizeNanoBanana(_wallet.value)
        if (!synthCheck.allowed) {
            val msg = if (synthCheck.reason == "OUT_OF_CREDITS") {
                "🔒 Out of AI Paint spray cans. Top up or activate BYOK."
            } else {
                "🔒 AI Character Stickers require a paid plan, AI Spray Can pack, or rewarded free token."
            }
            _nanoBananaUiState.value = NanoBananaUiState.Error(msg)
            onOutOfCredits()
            onComplete(false, msg)
            return
        }
        val cleanedPrompt = prompt.trim(' ', '"', '\'', '\t', '\n', '\r')
        if (cleanedPrompt.isBlank()) {
            Log.e("GraffitiViewModel", "Custom character sticker failed [code=BLANK_INPUT]")
            _nanoBananaUiState.value = NanoBananaUiState.Error(AI_UNAVAILABLE_MSG)
            onComplete(false, AI_UNAVAILABLE_MSG)
            return
        }

        val reservation = tryReserveAiSlot()
        if (!reservation.allowed) {
            val msg = "🔒 Out of AI Paint spray cans. Top up or activate BYOK."
            _nanoBananaUiState.value = NanoBananaUiState.Error(msg)
            onOutOfCredits()
            onComplete(false, msg)
            return
        }

        viewModelScope.launch {
            var succeeded = false
            var completion: Pair<Boolean, String>? = null
            _isGeneratingCharacter.value = true
            _nanoBananaUiState.value = NanoBananaUiState.Loading("Synthesizing custom AI character sticker...")
            try {
                withTimeout(95_000L) {
                    val customKey = if (reservation.usedByok) reservation.customKey else null
                    val result = NanoBananaService.generateCharacterSticker(
                        characterPrompt = cleanedPrompt,
                        onSprayCan = onSprayCan,
                        customApiKey = customKey
                    )
                    result.fold(
                        onSuccess = { bitmap ->
                            succeeded = true
                            val charId = "char_${System.currentTimeMillis()}_${random.nextInt(10000)}"
                            withContext(Dispatchers.IO) {
                                CharacterBitmapStore.put(appContext, charId, bitmap)
                            }
                            flushPendingNanoBananaPromptSnapshot()
                            pushNanoBananaSnapshot()
                            _nanoBananaSketchStrokes.value = emptyList()
                            _nanoBananaUiState.value = NanoBananaUiState.Success(
                                bitmap = bitmap,
                                prompt = cleanedPrompt,
                                isCharacterSticker = true
                            )
                            if (applyToPiece) {
                                flushPendingWildstyleTextSnapshot()
                                commitWildstyleSnapshot()
                                val newItem = DraggableCanvasItem(
                                    id = charId,
                                    type = CanvasItemType.CUSTOM_CHARACTER,
                                    normX = 0.72f,
                                    normY = 0.54f,
                                    scale = 1.25f,
                                    tagText = cleanedPrompt.take(32),
                                    customCharacterId = charId
                                )
                                _config.update { cur ->
                                    cur.copy(customItems = cur.customItems + newItem)
                                }
                            }
                            completion = true to "🎭 Custom AI character sticker added!"
                        },
                        onFailure = { error ->
                            succeeded = false
                            val errorCode = extractAiErrorCode(error)
                            val userMsg = NanoBananaService.userFacingMessageForErrorCode(errorCode)
                            Log.e("GraffitiViewModel", "Custom character sticker failed [code=$errorCode]", error)
                            _nanoBananaUiState.value = NanoBananaUiState.Error(userMsg)
                            completion = false to userMsg
                        }
                    )
                }
            } catch (e: TimeoutCancellationException) {
                succeeded = false
                Log.e("GraffitiViewModel", "Custom character sticker failed [code=TIMEOUT]", e)
                _nanoBananaUiState.value = NanoBananaUiState.Error(AI_UNAVAILABLE_MSG)
                completion = false to AI_UNAVAILABLE_MSG
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                succeeded = false
                val errorCode = extractAiErrorCode(e)
                Log.e("GraffitiViewModel", "Custom character sticker exception [code=$errorCode]", e)
                _nanoBananaUiState.value = NanoBananaUiState.Error(AI_UNAVAILABLE_MSG)
                completion = false to AI_UNAVAILABLE_MSG
            } finally {
                releaseAiSlot(
                    deductCredit = succeeded && !reservation.usedByok,
                    usedByok = reservation.usedByok
                )
                _isGeneratingCharacter.value = false
            }
            completion?.let { (ok, msg) -> onComplete(ok, msg) }
        }
    }

    fun attachCharacterBitmapToPiece(bitmap: Bitmap, prompt: String) {
        flushPendingWildstyleTextSnapshot()
        commitWildstyleSnapshot()
        val charId = "char_${System.currentTimeMillis()}_${random.nextInt(10000)}"
        CharacterBitmapStore.put(null, charId, bitmap)
        viewModelScope.launch(Dispatchers.IO) {
            CharacterBitmapStore.put(appContext, charId, bitmap)
        }
        val newItem = DraggableCanvasItem(
            id = charId,
            type = CanvasItemType.CUSTOM_CHARACTER,
            normX = 0.72f,
            normY = 0.54f,
            scale = 1.25f,
            tagText = prompt.trim().take(32),
            customCharacterId = charId
        )
        _config.update { cur ->
            cur.copy(customItems = cur.customItems + newItem)
        }
    }

    fun generateGeminiDesignWithCap(
        prompt: String,
        onOutOfCredits: () -> Unit = {},
        onError: (String) -> Unit = {},
        onResult: (GeminiGraffitiDesign?) -> Unit
    ) {
        if (!com.example.model.canSynthesizeNanoBanana(_wallet.value).allowed) {
            onOutOfCredits()
            onResult(null)
            return
        }
        val cleaned = prompt.trim(' ', '"', '\'', '\t', '\n', '\r')
        if (cleaned.isBlank()) {
            Log.e("GraffitiViewModel", "Gemini design failed [code=BLANK_INPUT]")
            onError(AI_UNAVAILABLE_MSG)
            onResult(null)
            return
        }

        val reservation = tryReserveAiSlot()
        if (!reservation.allowed) {
            onOutOfCredits()
            onResult(null)
            return
        }

        viewModelScope.launch {
            var succeeded = false
            var designResult: GeminiGraffitiDesign? = null
            var errorMessage: String? = null
            try {
                val customKey = if (reservation.usedByok) reservation.customKey else null
                val res = GeminiGraffitiService.generateCustomGraffiti(cleaned, _config.value, customKey)
                res.onSuccess { design ->
                    succeeded = true
                    designResult = design
                }.onFailure { error ->
                    succeeded = false
                    val errorCode = extractAiErrorCode(error)
                    Log.e("GraffitiViewModel", "Gemini design failed [code=$errorCode]", error)
                    errorMessage = AI_UNAVAILABLE_MSG
                }
            } catch (e: TimeoutCancellationException) {
                succeeded = false
                Log.e("GraffitiViewModel", "Gemini design failed [code=TIMEOUT]", e)
                errorMessage = AI_UNAVAILABLE_MSG
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                succeeded = false
                val errorCode = extractAiErrorCode(e)
                Log.e("GraffitiViewModel", "Gemini design exception [code=$errorCode]", e)
                errorMessage = AI_UNAVAILABLE_MSG
            } finally {
                releaseAiSlot(
                    deductCredit = succeeded && !reservation.usedByok,
                    usedByok = reservation.usedByok
                )
            }
            errorMessage?.let(onError)
            onResult(designResult)
        }
    }

    fun suggestGeminiTagsWithCap(
        theme: String,
        onOutOfCredits: () -> Unit = {},
        onError: (String) -> Unit = {},
        onResult: (List<String>) -> Unit
    ) {
        if (!com.example.model.canSynthesizeNanoBanana(_wallet.value).allowed) {
            onOutOfCredits()
            onResult(emptyList())
            return
        }
        val cleaned = theme.trim(' ', '"', '\'', '\t', '\n', '\r')
        if (cleaned.isBlank()) {
            Log.e("GraffitiViewModel", "Gemini tag suggestion failed [code=BLANK_INPUT]")
            onError(AI_UNAVAILABLE_MSG)
            onResult(emptyList())
            return
        }

        val reservation = tryReserveAiSlot()
        if (!reservation.allowed) {
            onOutOfCredits()
            onResult(emptyList())
            return
        }

        viewModelScope.launch {
            var succeeded = false
            var tagsResult: List<String> = emptyList()
            var errorMessage: String? = null
            try {
                val customKey = if (reservation.usedByok) reservation.customKey else null
                val res = GeminiGraffitiService.suggestGraffitiTags(cleaned, customKey)
                res.onSuccess { tags ->
                    succeeded = true
                    tagsResult = tags
                }.onFailure { error ->
                    succeeded = false
                    val errorCode = extractAiErrorCode(error)
                    Log.e("GraffitiViewModel", "Gemini tag suggestion failed [code=$errorCode]", error)
                    errorMessage = AI_UNAVAILABLE_MSG
                }
            } catch (e: TimeoutCancellationException) {
                succeeded = false
                Log.e("GraffitiViewModel", "Gemini tag suggestion failed [code=TIMEOUT]", e)
                errorMessage = AI_UNAVAILABLE_MSG
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                succeeded = false
                val errorCode = extractAiErrorCode(e)
                Log.e("GraffitiViewModel", "Gemini tag suggestion exception [code=$errorCode]", e)
                errorMessage = AI_UNAVAILABLE_MSG
            } finally {
                releaseAiSlot(
                    deductCredit = succeeded && !reservation.usedByok,
                    usedByok = reservation.usedByok
                )
            }
            errorMessage?.let(onError)
            onResult(tagsResult)
        }
    }

    fun resetNanoBananaState() {
        _nanoBananaUiState.value = NanoBananaUiState.Idle
    }

    fun saveNanoBananaToGallery(
        context: Context,
        bitmap: Bitmap,
        onResult: (Boolean, String) -> Unit
    ) {
        if (!_wallet.value.hasPaidAccess) {
            onResult(false, "🔒 Make any purchase (VIP plan or AI Spray Can pack) to save AI artwork.")
            return
        }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val fileName = "nano_banana_graffiti_${System.currentTimeMillis()}.png"
                    val contentValues = ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/GraffitiCreator")
                            put(MediaStore.Images.Media.IS_PENDING, 1)
                        }
                    }
                    val resolver = context.contentResolver
                    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues)
                        ?: throw IllegalStateException("Could not create MediaStore entry")
                    resolver.openOutputStream(uri)?.use { out ->
                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        contentValues.clear()
                        contentValues.put(MediaStore.Images.Media.IS_PENDING, 0)
                        resolver.update(uri, contentValues, null, null)
                    }
                }
                recordSaveUsed()
                onResult(true, "Saved Nano Banana artwork to Pictures/GraffitiCreator ✔")
                maybePromptRateUs()
            } catch (e: Exception) {
                onResult(false, "Save failed: ${e.localizedMessage ?: "Unknown error"}")
            }
        }
    }

    fun shareNanoBananaArtwork(context: Context, bitmap: Bitmap, prompt: String) {
        if (!_wallet.value.hasPaidAccess) return
        viewModelScope.launch {
            try {
                val uri = withContext(Dispatchers.IO) {
                    val cacheDir = File(context.cacheDir, "images").apply { mkdirs() }
                    val shareFile = File(cacheDir, "nano_banana_art.png")
                    FileOutputStream(shareFile).use { out ->
                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                    }
                    androidx.core.content.FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        shareFile
                    )
                }
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "image/png"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, "Insane Street Art (Nano Banana 2)")
                    putExtra(Intent.EXTRA_TEXT, "Created with gemini-3.1-flash-image: \"$prompt\" via Project Graffiti!")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                (context.applicationContext as? com.example.GraffitiApp)?.appOpenAdManager?.skipNextResume()
                context.startActivity(Intent.createChooser(intent, "Share Street Art"))
            } catch (e: Exception) {
                Log.e("GraffitiViewModel", "Share failed", e)
            }
        }
    }

    // ---- Custom Graffiti Font Collection Actions ----
    fun selectCustomFont(font: GraffitiFontEntity) {
        flushPendingWildstyleTextSnapshot()
        commitWildstyleSnapshot()
        _config.update { current -> font.applyToConfig(current) }
        viewModelScope.launch {
            fontRepository?.selectFont(font.id)
        }
    }

    fun toggleFontFavorite(font: GraffitiFontEntity) {
        viewModelScope.launch {
            fontRepository?.toggleFavorite(font.id, !font.isFavorite)
        }
    }

    fun addCustomFont(font: GraffitiFontEntity) {
        viewModelScope.launch {
            fontRepository?.insertCustomFont(font)
        }
    }
}

class GraffitiViewModelFactory(
    private val repository: GraffitiRepository,
    private val context: Context,
    private val fontRepository: GraffitiFontRepository? = null
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(GraffitiViewModel::class.java)) {
            return GraffitiViewModel(repository, context, fontRepository) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
