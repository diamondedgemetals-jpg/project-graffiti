package com.example

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.ai.configureAppCheck
import com.example.data.GraffitiDatabase
import com.example.data.GraffitiFontRepository
import com.example.data.GraffitiRepository
import com.example.ui.GraffitiScreen
import com.example.ui.GraffitiViewModel
import com.example.ui.GraffitiViewModelFactory
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

import com.revenuecat.purchases.LogHandler
import com.revenuecat.purchases.LogLevel
import com.revenuecat.purchases.Purchases
import com.revenuecat.purchases.PurchasesConfiguration
import com.revenuecat.purchases.getCustomerInfoWith

class MainActivity : ComponentActivity() {

    private val viewModel: GraffitiViewModel by viewModels {
        val database = GraffitiDatabase.getDatabase(applicationContext)
        val firestoreDbId = try {
            applicationContext.getString(R.string.firestore_database_id)
        } catch (_: Exception) {
            null
        }
        val firestore = if (!firestoreDbId.isNullOrBlank()) {
            try {
                com.google.firebase.firestore.FirebaseFirestore.getInstance(firestoreDbId)
            } catch (_: Exception) {
                null
            }
        } else null
        val repository = GraffitiRepository(database.graffitiDao(), firestore)
        val fontRepository = GraffitiFontRepository(database.graffitiFontDao())
        GraffitiViewModelFactory(repository, applicationContext, fontRepository)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Enforce FLAG_SECURE before initial render until paid access state is evaluated.
        window.setFlags(
            android.view.WindowManager.LayoutParams.FLAG_SECURE,
            android.view.WindowManager.LayoutParams.FLAG_SECURE
        )
        super.onCreate(savedInstanceState)

        activeInstance = java.lang.ref.WeakReference(this)

        // STEP 1: Configure App Check with launch intent BEFORE accessing ViewModel or any Firebase operations
        configureAppCheck(this, intent)
        com.example.engage.EngageDeepLinkRouter.dispatch(intent)

        com.example.data.FlagSecureRemoteConfig.initializeAndFetch()

        applyWindowSecure(
            com.example.data.FlagSecureRemoteConfig.resolveWindowSecure(
                mode = com.example.data.FlagSecureRemoteConfig.modeFlow.value,
                hasPaidAccess = viewModel.hasPaidAccess.value
            )
        )

        // Dynamically update FLAG_SECURE whenever paid access or Remote Config flag_secure_mode changes
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(
                    viewModel.hasPaidAccess,
                    com.example.data.FlagSecureRemoteConfig.modeFlow
                ) { hasPaid, mode ->
                    com.example.data.FlagSecureRemoteConfig.resolveWindowSecure(mode, hasPaid)
                }.collect { shouldSecure ->
                    applyWindowSecure(shouldSecure)
                }
            }
        }

        val hasGooglePlayStore = try {
            packageManager.getPackageInfo("com.android.vending", 0) != null
        } catch (_: Exception) {
            false
        }

        // Initialize RevenueCat Purchases SDK + Google Play Billing sync
        try {
            // Intercept and redirect internal BILLING_UNAVAILABLE errors from Log.e to Log.d on emulators
            Purchases.logHandler = object : LogHandler {
                override fun v(tag: String, msg: String) { android.util.Log.v(tag, msg) }
                override fun d(tag: String, msg: String) { android.util.Log.d(tag, msg) }
                override fun i(tag: String, msg: String) { android.util.Log.i(tag, msg) }
                override fun w(tag: String, msg: String) { android.util.Log.w(tag, msg) }
                override fun e(tag: String, msg: String, tr: Throwable?) {
                    if (msg.contains("BILLING_UNAVAILABLE", ignoreCase = true) ||
                        msg.contains("Billing service unavailable", ignoreCase = true) ||
                        msg.contains("PurchaseNotAllowedError", ignoreCase = true) ||
                        msg.contains("Billing is not available", ignoreCase = true)
                    ) {
                        android.util.Log.d("Purchases", "Notice: Google Play Billing service is not available on this device/emulator.")
                    } else {
                        android.util.Log.w("Purchases", msg, tr)
                    }
                }
            }
            Purchases.logLevel = LogLevel.WARN

            if (hasGooglePlayStore) {
                if (!Purchases.isConfigured) {
                    val rcBuilder = PurchasesConfiguration.Builder(
                        this,
                        com.example.billing.GraffitiBillingManager.REVENUECAT_PUBLIC_API_KEY
                    )
                    val signedInUid = runCatching { com.example.auth.AuthManager.currentUser?.uid }
                        .getOrNull()
                        ?.takeIf { it.isNotBlank() }
                    if (signedInUid != null) {
                        rcBuilder.appUserID(signedInUid)
                    }
                    Purchases.configure(rcBuilder.build())
                }
                if (Purchases.isConfigured) {
                    Purchases.sharedInstance.getCustomerInfoWith(
                        onError = { error ->
                            android.util.Log.d("MainActivity", "RevenueCat: Billing status info (${error.code})")
                            com.example.billing.GraffitiBillingManager.verifyActivePlayPurchasesResult(
                                context = applicationContext,
                                onResult = { result ->
                                    when (result) {
                                        is com.example.billing.PlayPurchaseVerificationResult.Verified -> {
                                            val verifiedTier = result.tier
                                            if (verifiedTier != null) {
                                                if (com.example.billing.GraffitiBillingManager.hasLocalPaidCreditPack(applicationContext)) {
                                                    viewModel.reloadWalletFromPrefs()
                                                }
                                                viewModel.setSubscriptionTier(verifiedTier)
                                            } else if (com.example.billing.GraffitiBillingManager.hasLocalPaidCreditPack(applicationContext)) {
                                                viewModel.reloadWalletFromPrefs()
                                            }
                                            viewModel.syncSignedInAccountWallet()
                                        }
                                        is com.example.billing.PlayPurchaseVerificationResult.Unavailable -> {
                                            android.util.Log.w("MainActivity", "Play Billing check unavailable (${result.reason}); keeping cached entitlement state")
                                        }
                                    }
                                }
                            )
                        },
                        onSuccess = { customerInfo ->
                            val hasRcActive = customerInfo.entitlements.all.values.any { it.isActive } ||
                                customerInfo.activeSubscriptions.isNotEmpty() ||
                                customerInfo.allPurchasedProductIds.any { com.example.billing.GraffitiBillingManager.isLifetimeSku(it) }
                            val hasPaidNonSub = com.example.billing.GraffitiBillingManager.hasPaidConsumableTransaction(customerInfo)
                            if (hasRcActive || hasPaidNonSub) {
                                viewModel.updateSubscriptionFromCustomerInfo(customerInfo)
                                viewModel.syncSignedInAccountWallet()
                            } else {
                                // Double-check Google Play BillingClient directly before revoking VIP so valid Play purchases are never lost
                                com.example.billing.GraffitiBillingManager.verifyActivePlayPurchasesResult(
                                    context = applicationContext,
                                    onResult = { result ->
                                        when (result) {
                                            is com.example.billing.PlayPurchaseVerificationResult.Verified -> {
                                                val verifiedTier = result.tier
                                                if (verifiedTier != null) {
                                                    if (com.example.billing.GraffitiBillingManager.hasLocalPaidCreditPack(applicationContext)) {
                                                        viewModel.reloadWalletFromPrefs()
                                                    }
                                                    viewModel.setSubscriptionTier(verifiedTier)
                                                } else {
                                                    if (com.example.auth.AuthManager.currentUser == null) {
                                                        viewModel.revokePro()
                                                    }
                                                    if (com.example.billing.GraffitiBillingManager.hasLocalPaidCreditPack(applicationContext)) {
                                                        viewModel.reloadWalletFromPrefs()
                                                    }
                                                }
                                                viewModel.syncSignedInAccountWallet(verifiedPlayTier = verifiedTier, allowRevokeIfCloudFree = true)
                                            }
                                            is com.example.billing.PlayPurchaseVerificationResult.Unavailable -> {
                                                android.util.Log.w("MainActivity", "Play Billing unavailable (${result.reason}); skipping revokePro to protect valid purchases")
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    )
                }
            } else {
                android.util.Log.d("MainActivity", "Running on environment without Google Play Store")
                viewModel.syncSignedInAccountWallet()
            }
        } catch (e: Exception) {
            android.util.Log.w("MainActivity", "RevenueCat initialization notice: ${e.message}")
        }

        val isEmulator = (android.os.Build.FINGERPRINT.startsWith("generic")
                || android.os.Build.FINGERPRINT.startsWith("unknown")
                || android.os.Build.MODEL.contains("google_sdk")
                || android.os.Build.MODEL.contains("Emulator")
                || android.os.Build.MODEL.contains("Android SDK built for x86")
                || android.os.Build.MANUFACTURER.contains("Genymotion")
                || (android.os.Build.BRAND.startsWith("generic") && android.os.Build.DEVICE.startsWith("generic"))
                || "google_sdk" == android.os.Build.PRODUCT
                || android.os.Build.HARDWARE.contains("goldfish")
                || android.os.Build.HARDWARE.contains("ranchu"))

        val appOpenAdManager = (application as? GraffitiApp)?.appOpenAdManager
        appOpenAdManager?.isAdFree = { viewModel.isAdFree.value || viewModel.wallet.value.isAdFree }

        // Initialize Google Mobile Ads (AdMob) only on real devices with Google Play Store
        if (hasGooglePlayStore && !isEmulator) {
            try {
                com.example.ads.AdsConsent.gather(this)
                com.example.ads.AdsConsent.whenReady {
                    appOpenAdManager?.loadAd()
                    com.example.ads.RewardedAdManager.loadAd(this)
                }
            } catch (e: Exception) {
                android.util.Log.w("MainActivity", "AdMob initialization notice: ${e.message}")
            }
        } else {
            android.util.Log.d("MainActivity", "AdMob initialization bypassed on emulator environment")
        }

        // Android 7–9 (API 24–28): saving to Pictures/Downloads needs WRITE_EXTERNAL_STORAGE at runtime.
        // Android 10+ uses scoped MediaStore writes and needs no permission.
        if (android.os.Build.VERSION.SDK_INT <= android.os.Build.VERSION_CODES.P &&
            androidx.core.content.ContextCompat.checkSelfPermission(
                this, android.Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            androidx.core.app.ActivityCompat.requestPermissions(
                this, arrayOf(android.Manifest.permission.WRITE_EXTERNAL_STORAGE), 1001
            )
        }

        // Initialize Google Play Engage SDK dynamic receiver and periodic background publishing
        try {
            com.example.engage.EngageBroadcastReceiver.register(this)
            com.example.engage.EngagePublisher.scheduleAllPeriodic(this)
        } catch (e: Throwable) {
            android.util.Log.w("MainActivity", "Engage SDK init notice: ${e.message}")
        }

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode =
                android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        setContent {
            MyApplicationTheme(darkTheme = true) {
                Surface(
                    color = Color(0xFF14141C),
                    modifier = Modifier.fillMaxSize()
                ) {
                    GraffitiScreen(viewModel = viewModel)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        com.example.engage.EngageDeepLinkRouter.dispatch(intent)
    }

    override fun onResume() {
        super.onResume()
        applyWindowSecure(!viewModel.hasPaidAccess.value)
    }

    /**
     * Dynamically applies or clears FLAG_SECURE on the window:
     * enforced for non-paying users (`enabled = true`), lifted once any paid purchase is active (`enabled = false`).
     */
    fun applyWindowSecure(enabled: Boolean = true) {
        runOnUiThread {
            try {
                if (enabled) {
                    window.setFlags(
                        android.view.WindowManager.LayoutParams.FLAG_SECURE,
                        android.view.WindowManager.LayoutParams.FLAG_SECURE
                    )
                } else {
                    window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                }
            } catch (e: Exception) {
                android.util.Log.w("MainActivity", "Failed to update FLAG_SECURE (enabled=$enabled): ${e.message}")
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (activeInstance?.get() == this) {
            activeInstance = null
        }
    }

    companion object {
        const val PREFS_NAME = "graffiti_prefs"
        const val PREF_KEY_SECURE_FLAG = "secure_flag_enabled"
        private var activeInstance: java.lang.ref.WeakReference<MainActivity>? = null

        fun getInstance(): MainActivity? = activeInstance?.get()

        /**
         * Persists and applies the FLAG_SECURE preference (defaults to true for non-paying users).
         */
        fun setSecureFlag(context: android.content.Context, enabled: Boolean) {
            val prefs = context.getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE)
            prefs.edit().putBoolean(PREF_KEY_SECURE_FLAG, enabled).apply()
            getInstance()?.applyWindowSecure(enabled)
        }

        fun isSecureFlagEnabled(context: android.content.Context): Boolean {
            val prefs = context.getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE)
            return prefs.getBoolean(PREF_KEY_SECURE_FLAG, true)
        }
    }
}
