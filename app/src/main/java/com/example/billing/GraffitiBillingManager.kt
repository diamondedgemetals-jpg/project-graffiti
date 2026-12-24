package com.example.billing

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.ConsumeParams
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryProductDetailsResult
import com.android.billingclient.api.QueryPurchasesParams
import com.example.BuildConfig
import com.example.auth.AuthManager
import com.example.data.TokenMonitoringService
import com.example.data.UserAccountRepository
import com.example.model.MonetizationStore
import com.example.model.PlayStoreSkus
import com.example.model.SubscriptionTier
import com.example.model.UserWalletState
import com.example.model.applySkuPurchase
import com.revenuecat.purchases.CustomerInfo
import com.revenuecat.purchases.Offerings
import com.revenuecat.purchases.Package
import com.revenuecat.purchases.ProductType
import com.revenuecat.purchases.PurchaseParams
import com.revenuecat.purchases.Purchases
import com.revenuecat.purchases.PurchasesConfiguration
import com.revenuecat.purchases.PurchasesError
import com.revenuecat.purchases.PurchasesErrorCode
import com.revenuecat.purchases.getCustomerInfoWith
import com.revenuecat.purchases.getOfferingsWith
import com.revenuecat.purchases.interfaces.GetStoreProductsCallback
import com.revenuecat.purchases.interfaces.LogInCallback
import com.revenuecat.purchases.interfaces.PurchaseCallback
import com.revenuecat.purchases.interfaces.ReceiveCustomerInfoCallback
import com.revenuecat.purchases.models.GoogleSubscriptionOption
import com.revenuecat.purchases.models.StoreProduct
import com.revenuecat.purchases.models.StoreReplacementMode
import com.revenuecat.purchases.models.StoreTransaction
import com.revenuecat.purchases.models.SubscriptionOption
import com.revenuecat.purchases.syncPurchasesWith
import java.util.concurrent.atomic.AtomicInteger

enum class StoreCatalogSource {
    REVENUECAT_OFFERING,
    REVENUECAT_PRODUCTS,
    GOOGLE_PLAY_BILLING,
    LEGACY_ALIAS_FALLBACK,
    UNAVAILABLE
}

data class StoreSkuInfo(
    val skuId: String,
    val resolvedStoreSkuId: String = skuId,
    val formattedPrice: String,
    val isAvailableOnStore: Boolean,
    val source: StoreCatalogSource = StoreCatalogSource.UNAVAILABLE,
    val diagnosticDetail: String? = null
)

data class StoreCatalogState(
    val isLoading: Boolean = false,
    val isPlayStoreInstalled: Boolean = false,
    val skus: Map<String, StoreSkuInfo> = emptyMap(),
    val missingSkuIds: List<String> = emptyList(),
    val diagnosticMessage: String? = null,
    val lastUpdatedAtMs: Long = 0L
) {
    fun priceOrFallback(skuId: String, fallback: String): String {
        val info = skus[skuId]
        return if (info != null && info.isAvailableOnStore && info.formattedPrice.isNotBlank()) {
            info.formattedPrice
        } else {
            fallback
        }
    }
}

/**
 * Distinguishes an authoritative Google Play query result (`Verified`, where BOTH `SUBS` and
 * `INAPP` queries returned `BillingResponseCode.OK`) from a transient connection/query failure
 * (`Unavailable`) so callers NEVER revoke paid entitlements when offline or disconnected.
 */
sealed class PlayPurchaseVerificationResult {
    data class Verified(val tier: SubscriptionTier?) : PlayPurchaseVerificationResult()
    data class Unavailable(val reason: String) : PlayPurchaseVerificationResult()
}

/**
 * Dual-Engine Google Play Billing bridge for Project Graffiti (RevenueCat + Direct Google Play BillingClient v9).
 *
 * Supports Hybrid Monetization:
 * - Auto-renewing Annual Subscriptions (`SUBS`): `annual_street_king_499`, `annual_all_city_legend_999`
 * - Single One-Time Lifetime Pass (`INAPP`): `lifetime_all_city_legend_2199` ($21.99)
 * - Consumable AI Paint Refills (`INAPP`): `credits_refill_15_299`, `credits_refill_45_699` (legacy aliases: `credits_refill_50_299`, `credits_refill_180_699`)
 *
 * Entitlements and credits are granted ONLY after Google Play confirms a completed purchase
 * (`PurchaseState.PURCHASED` / RevenueCat `onCompleted`). If RevenueCat's backend or Offerings are not yet
 * synced with Play Console, purchases seamlessly execute directly via Google's official `BillingClient`
 * with proper acknowledgment (`acknowledgePurchase`) and consumable consumption (`consumeAsync`).
 */
object GraffitiBillingManager {
    private const val TAG = "GraffitiBilling"
    const val REVENUECAT_PUBLIC_API_KEY = "goog_HxWDJmqOznArjjBodojfjrlwHVk"
    /** Same SharedPreferences file GraffitiViewModel uses for the wallet (single source of truth). */
    const val PREFS_NAME = "graffiti_creator_prefs"
    const val PREF_KEY_HAS_PAID_CREDIT_PACK = "wallet_has_paid_credit_pack"
    const val PREF_KEY_CREDITED_PURCHASE_TOKENS = "wallet_credited_purchase_tokens"
    private const val MAX_CREDITED_PURCHASE_TOKENS = 100
    internal const val PREFERRED_ANNUAL_BASE_PLAN_ID = "annual-base"
    private const val MIN_ANNUAL_RENEWAL_INTERVAL_MS = 30L * 24L * 60L * 60L * 1000L

    private val mainHandler = Handler(Looper.getMainLooper())
    private val tokenDedupeLock = Any()

    /**
     * Optional hook notified whenever a verified Google Play purchase token is recorded so
     * callers (e.g., GraffitiViewModel) can immediately push it to Firebase Cloud Functions.
     */
    @Volatile
    var onVerifiedPurchaseTokenRecorded: ((skuId: String, purchaseToken: String) -> Unit)? = null

    /**
     * When true, purchases on devices without Google Play / RevenueCat are simulated locally.
     * Defaults to debug builds only. NEVER true in a release build.
     */
    @Volatile
    var allowLocalTestUnlock: Boolean = BuildConfig.DEBUG

    private data class ActivePlayBillingSession(
        val appContext: Context,
        val requestedSkuId: String,
        val resolvedSkuId: String = requestedSkuId,
        val acceptedSkuIds: Set<String> = setOf(requestedSkuId),
        val isSubscription: Boolean,
        val isConsumable: Boolean,
        val onSuccess: (String) -> Unit,
        val onError: (String) -> Unit
    )

    @Volatile
    private var activeSession: ActivePlayBillingSession? = null

    @Volatile
    private var directBillingClient: BillingClient? = null

    val SUPPORTED_TEST_SKUS = listOf(
        PlayStoreSkus.ANNUAL_STREET_KING.skuId,         // "annual_street_king_499"
        PlayStoreSkus.ANNUAL_ALL_CITY_LEGEND.skuId,     // "annual_all_city_legend_999"
        PlayStoreSkus.LIFETIME_ALL_CITY_LEGEND.skuId,   // "lifetime_all_city_legend_2199"
        PlayStoreSkus.REFILL_15.skuId,                  // "credits_refill_15_299"
        PlayStoreSkus.REFILL_45.skuId                   // "credits_refill_45_699"
    )

    internal val LEGACY_SKU_ALIASES: Map<String, List<String>> = mapOf(
        PlayStoreSkus.ANNUAL_STREET_KING.skuId to listOf("lifetime_street_king_999", "graffiti_packout_pro"),
        PlayStoreSkus.ANNUAL_ALL_CITY_LEGEND.skuId to listOf("graffiti_pro_plus"),
        PlayStoreSkus.LIFETIME_ALL_CITY_LEGEND.skuId to listOf("lifetime_all_city_legend_1999", "graffiti_pro_plus"),
        PlayStoreSkus.REFILL_15.skuId to emptyList(),
        PlayStoreSkus.REFILL_45.skuId to emptyList()
    )

    fun resolveSkuCandidates(skuId: String): List<String> {
        val clean = skuId.substringBefore(':').trim()
        if (clean.isEmpty()) return emptyList()
        return (listOf(clean) + (LEGACY_SKU_ALIASES[clean] ?: emptyList())).distinct()
    }

    internal fun resolveMatchingPurchase(
        purchases: List<Purchase>?,
        acceptedSkuIds: Set<String>
    ): Purchase? {
        return purchases?.firstOrNull { p ->
            p.products.any { prod -> prod.substringBefore(':') in acceptedSkuIds }
        }
    }

    internal fun shouldPersistConsumablePurchase(responseCode: Int): Boolean {
        return responseCode == BillingClient.BillingResponseCode.OK
    }

    /**
     * When a consumable purchase was just delivered with `PurchaseState.PURCHASED` in the active
     * checkout session, RevenueCat's shared `LOCAL_BROADCAST_PURCHASES_UPDATED` listener may
     * consume the token before our direct `BillingClient.consumeAsync()` runs, causing Play to
     * return `ITEM_NOT_OWNED`. Allowing `ITEM_NOT_OWNED` ONLY for fresh active-session purchases
     * (paired with [recordAndPersistPurchaseOnce] token deduplication) prevents paid credit loss.
     */
    internal fun shouldPersistConsumablePurchase(
        responseCode: Int,
        isFreshActiveSessionPurchase: Boolean
    ): Boolean {
        return responseCode == BillingClient.BillingResponseCode.OK ||
            (isFreshActiveSessionPurchase && responseCode == BillingClient.BillingResponseCode.ITEM_NOT_OWNED)
    }

    internal fun isPurchaseTokenAlreadyCredited(context: Context, purchaseToken: String?): Boolean {
        val cleanToken = purchaseToken?.trim().orEmpty()
        if (cleanToken.isEmpty()) return false
        return synchronized(tokenDedupeLock) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val raw = prefs.getString(PREF_KEY_CREDITED_PURCHASE_TOKENS, "") ?: ""
                raw.split(",").any { it == cleanToken }
            } catch (_: Exception) {
                false
            }
        }
    }

    /**
     * Persists a verified purchase at most once per unique [purchaseToken] (capped to the latest
     * [MAX_CREDITED_PURCHASE_TOKENS] tokens) so dual-engine callbacks or retries never double-credit.
     * Returns `true` if credits/purchase were applied, `false` if this token was already credited.
     */
    /**
     * Pure validation helper for a Google Play [Purchase] envelope (PBL 9.2.1):
     * - Must be in `PURCHASED` state
     * - Must NOT be a suspended subscription (`!purchase.isSuspended`, PBL 8.1+)
     * - Must match [expectedPackageName]
     * - Must have a non-blank `purchaseToken` and only known hard-coded catalog SKUs
     * - When [requireSignature] is true, must have non-blank `signature` and `originalJson`
     */
    fun verifyPlayPurchaseEnvelope(
        purchase: Purchase,
        expectedPackageName: String,
        requireSignature: Boolean = true
    ): Boolean {
        if (purchase.purchaseState != Purchase.PurchaseState.PURCHASED) return false
        if (purchase.isSuspended) return false
        if (expectedPackageName.isBlank() || purchase.packageName != expectedPackageName) return false
        if (purchase.purchaseToken.isBlank()) return false
        val products = purchase.products
        if (products.isEmpty() || products.any { !PlayStoreSkus.isKnownSku(it) }) return false
        if (requireSignature && (purchase.signature.isBlank() || purchase.originalJson.isBlank())) {
            return false
        }
        return true
    }

    private fun recordPurchaseTokenMonitoringEvent(
        context: Context,
        skuId: String,
        purchaseToken: String?
    ) {
        val cleanSku = skuId.substringBefore(':').trim()
        val skuConfig = PlayStoreSkus.ALL_SKUS[cleanSku] ?: return
        if (isConsumableSku(cleanSku)) {
            TokenMonitoringService.recordPurchasedSprayCans(
                context = context,
                skuId = cleanSku,
                creditsGranted = skuConfig.creditsGranted,
                purchaseToken = purchaseToken
            )
        } else {
            TokenMonitoringService.recordSubscriptionGrant(
                context = context,
                skuId = cleanSku,
                creditsGranted = skuConfig.creditsGranted,
                purchaseToken = purchaseToken
            )
        }
    }

    internal fun recordAndPersistPurchaseOnce(
        context: Context,
        skuId: String,
        purchaseToken: String?
    ): Boolean {
        if (!PlayStoreSkus.isKnownSku(skuId)) {
            Log.w(TAG, "Ignoring unrecognized SKU '$skuId'")
            return false
        }
        val cleanToken = purchaseToken?.trim().orEmpty()
        if (cleanToken.isEmpty()) {
            persistPurchaseLocally(context, skuId)
            recordPurchaseTokenMonitoringEvent(context, skuId, null)
            return true
        }
        return synchronized(tokenDedupeLock) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val raw = prefs.getString(PREF_KEY_CREDITED_PURCHASE_TOKENS, "") ?: ""
                val existing = raw.split(",").filter { it.isNotBlank() }
                if (cleanToken in existing) {
                    Log.d(TAG, "Skipping duplicate credit persistence for already-credited token of $skuId")
                    return@synchronized false
                }
                persistPurchaseLocally(context, skuId)
                val updated = (existing + cleanToken).takeLast(MAX_CREDITED_PURCHASE_TOKENS)
                prefs.edit()
                    .putString(PREF_KEY_CREDITED_PURCHASE_TOKENS, updated.joinToString(","))
                    .apply()
                recordPurchaseTokenMonitoringEvent(context, skuId, cleanToken)
                UserAccountRepository.queuePendingPlayPurchase(context, skuId, cleanToken)
                onVerifiedPurchaseTokenRecorded?.invoke(skuId.substringBefore(':').trim(), cleanToken)
                true
            } catch (e: Exception) {
                Log.w(TAG, "Token dedupe persistence notice: ${e.message}")
                persistPurchaseLocally(context, skuId)
                recordPurchaseTokenMonitoringEvent(context, skuId, cleanToken)
                UserAccountRepository.queuePendingPlayPurchase(context, skuId, cleanToken)
                onVerifiedPurchaseTokenRecorded?.invoke(skuId.substringBefore(':').trim(), cleanToken)
                true
            }
        }
    }

    internal fun <T> selectPreferredBasePlanOffer(
        offers: List<T>?,
        basePlanIdOf: (T) -> String?,
        offerIdOf: (T) -> String?,
        preferredBasePlanId: String = PREFERRED_ANNUAL_BASE_PLAN_ID
    ): T? {
        if (offers.isNullOrEmpty()) return null
        return offers.firstOrNull { basePlanIdOf(it) == preferredBasePlanId && offerIdOf(it).isNullOrBlank() }
            ?: offers.firstOrNull { basePlanIdOf(it) == preferredBasePlanId }
            ?: offers.firstOrNull { offerIdOf(it).isNullOrBlank() }
            ?: offers.firstOrNull()
    }

    internal fun selectPreferredSubscriptionOffer(
        offers: List<ProductDetails.SubscriptionOfferDetails>?,
        preferredBasePlanId: String = PREFERRED_ANNUAL_BASE_PLAN_ID
    ): ProductDetails.SubscriptionOfferDetails? {
        return selectPreferredBasePlanOffer(
            offers = offers,
            basePlanIdOf = { it.basePlanId },
            offerIdOf = { it.offerId },
            preferredBasePlanId = preferredBasePlanId
        )
    }

    internal fun selectPreferredRcSubscriptionOption(
        product: StoreProduct,
        preferredBasePlanId: String = PREFERRED_ANNUAL_BASE_PLAN_ID
    ): SubscriptionOption? {
        return selectPreferredBasePlanOffer(
            offers = product.subscriptionOptions,
            basePlanIdOf = { opt ->
                (opt as? GoogleSubscriptionOption)?.basePlanId ?: opt.id.substringBefore(':')
            },
            offerIdOf = { opt ->
                (opt as? GoogleSubscriptionOption)?.offerId
                    ?: opt.id.substringAfter(':', "").ifBlank { null }
            },
            preferredBasePlanId = preferredBasePlanId
        ) ?: product.defaultOption ?: product.subscriptionOptions?.firstOrNull()
    }

    /**
     * Picks a valid Google Play replacement mode when switching between annual plans:
     * `CHARGE_PRORATED_PRICE` for upgrades (higher price) and `DEFERRED` for downgrades
     * (Google Play rejects `CHARGE_PRORATED_PRICE` on downgrades with `DEVELOPER_ERROR`).
     */
    internal fun selectSubscriptionReplacementMode(
        oldSkuId: String,
        newSkuId: String
    ): Pair<StoreReplacementMode, Int> {
        val oldPrice = PlayStoreSkus.ALL_SKUS[oldSkuId.substringBefore(':').trim()]?.priceCents ?: 0
        val newPrice = PlayStoreSkus.ALL_SKUS[newSkuId.substringBefore(':').trim()]?.priceCents ?: 0
        return if (newPrice > oldPrice) {
            StoreReplacementMode.CHARGE_PRORATED_PRICE to
                BillingFlowParams.ProductDetailsParams.SubscriptionProductReplacementParams.ReplacementMode.CHARGE_PRORATED_PRICE
        } else {
            StoreReplacementMode.DEFERRED to
                BillingFlowParams.ProductDetailsParams.SubscriptionProductReplacementParams.ReplacementMode.DEFERRED
        }
    }

    fun resolveTierFromIds(
        activeEntitlements: Set<String> = emptySet(),
        activeSubscriptions: Set<String> = emptySet(),
        allPurchasedProductIds: Set<String> = emptySet()
    ): SubscriptionTier {
        val cleanEntitlements = activeEntitlements.map { it.substringBefore(':').trim() }.filter { it.isNotEmpty() }.toSet()
        val cleanActiveSubs = activeSubscriptions.map { it.substringBefore(':').trim() }.filter { it.isNotEmpty() }.toSet()
        val cleanPurchasedIds = allPurchasedProductIds.map { it.substringBefore(':').trim() }.filter { it.isNotEmpty() }.toSet()

        val hasProPlus = cleanEntitlements.contains("graffiti_pro_plus") ||
            cleanEntitlements.contains("pro_plus") ||
            cleanActiveSubs.contains("graffiti_pro_plus") ||
            cleanPurchasedIds.contains("graffiti_pro_plus")

        val hasLifetimeLegend = cleanEntitlements.contains("lifetime_all_city_legend_2199") ||
            cleanEntitlements.contains("all_city_legend_2199") ||
            cleanActiveSubs.contains("lifetime_all_city_legend_2199") ||
            cleanPurchasedIds.contains("lifetime_all_city_legend_2199") ||
            cleanEntitlements.contains("lifetime_all_city_legend_1999") ||
            cleanEntitlements.contains("all_city_legend_1999") ||
            cleanActiveSubs.contains("lifetime_all_city_legend_1999") ||
            cleanPurchasedIds.contains("lifetime_all_city_legend_1999")

        // Annual subscriptions unlock ONLY while active in entitlements or activeSubscriptions
        // (expired annual subscriptions remain in allPurchasedProductIds and must NOT grant access).
        val hasAnnualLegend = cleanEntitlements.contains("annual_all_city_legend_999") ||
            cleanEntitlements.contains("all_city_legend_annual") ||
            cleanActiveSubs.contains("annual_all_city_legend_999")

        val hasPackout = cleanEntitlements.contains("graffiti_packout_pro") ||
            cleanEntitlements.contains("packout_pro") ||
            cleanActiveSubs.contains("graffiti_packout_pro") ||
            cleanPurchasedIds.contains("graffiti_packout_pro")

        val hasLifetimeStreetKing = cleanEntitlements.contains("lifetime_street_king_999") ||
            cleanEntitlements.contains("street_king_999") ||
            cleanActiveSubs.contains("lifetime_street_king_999") ||
            cleanPurchasedIds.contains("lifetime_street_king_999")

        val hasAnnualStreetKing = cleanEntitlements.contains("annual_street_king_499") ||
            cleanEntitlements.contains("street_king_annual") ||
            cleanActiveSubs.contains("annual_street_king_499")

        return when {
            hasProPlus -> SubscriptionTier.PRO_PLUS
            hasLifetimeLegend -> SubscriptionTier.ALL_CITY_LEGEND_1999
            hasAnnualLegend -> SubscriptionTier.ALL_CITY_LEGEND_ANNUAL
            hasPackout -> SubscriptionTier.PACKOUT_PRO
            hasLifetimeStreetKing -> SubscriptionTier.STREET_KING_999
            hasAnnualStreetKing -> SubscriptionTier.STREET_KING_ANNUAL
            cleanEntitlements.isNotEmpty() -> SubscriptionTier.PRO_PLUS
            else -> SubscriptionTier.FREE
        }
    }

    fun resolveTierFromCustomerInfo(customerInfo: CustomerInfo): SubscriptionTier {
        val activeEntitlements = customerInfo.entitlements.all.filterValues { it.isActive }.keys
        return resolveTierFromIds(
            activeEntitlements = activeEntitlements,
            activeSubscriptions = customerInfo.activeSubscriptions,
            allPurchasedProductIds = customerInfo.allPurchasedProductIds
        )
    }

    fun isTestSku(skuId: String): Boolean {
        val clean = skuId.substringBefore(':')
        return SUPPORTED_TEST_SKUS.any { it.equals(clean, ignoreCase = true) } ||
            clean == "lifetime_all_city_legend_1999" ||
            clean == "lifetime_street_king_999" ||
            clean == "graffiti_packout_pro" ||
            clean == "graffiti_pro_plus" ||
            clean == PlayStoreSkus.REFILL_50.skuId ||
            clean == PlayStoreSkus.REFILL_180.skuId
    }

    fun isLifetimeSku(skuId: String): Boolean {
        val clean = skuId.substringBefore(':')
        return clean == PlayStoreSkus.LIFETIME_ALL_CITY_LEGEND.skuId ||
            clean == "lifetime_all_city_legend_1999" ||
            clean == "lifetime_street_king_999" ||
            clean == "graffiti_packout_pro" ||
            clean == "graffiti_pro_plus"
    }

    fun isConsumableSku(skuId: String): Boolean {
        val clean = skuId.substringBefore(':')
        return clean == PlayStoreSkus.REFILL_15.skuId ||
            clean == PlayStoreSkus.REFILL_45.skuId ||
            clean == PlayStoreSkus.REFILL_50.skuId ||
            clean == PlayStoreSkus.REFILL_180.skuId
    }

    fun hasPaidConsumableTransaction(customerInfo: CustomerInfo): Boolean {
        return customerInfo.nonSubscriptionTransactions.any {
            isConsumableSku(it.productIdentifier.substringBefore(':'))
        }
    }

    fun hasLocalPaidCreditPack(context: Context): Boolean {
        return try {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val verified = MonetizationStore.loadVerifiedWalletState(context, prefs)
            verified.hasPaidCreditPack || verified.purchasedHistory.any { isConsumableSku(it.substringBefore(':')) }
        } catch (_: Exception) {
            false
        }
    }

    private fun syncWithRevenueCatAsync(appContext: Context) {
        if (!ensureRevenueCatConfigured(appContext)) return
        try {
            Purchases.sharedInstance.syncPurchasesWith(
                onError = { error ->
                    Log.w(TAG, "Async RevenueCat syncPurchasesWith notice (${error.code})")
                },
                onSuccess = {
                    Log.d(TAG, "Async RevenueCat syncPurchasesWith succeeded")
                }
            )
        } catch (t: Throwable) {
            Log.w(TAG, "Async RevenueCat syncPurchasesWith exception (${t.message})")
        }
    }

    private fun findActiveOtherSubscriptionProductId(
        targetSkuId: String,
        onResult: (String?) -> Unit
    ) {
        val cleanTarget = targetSkuId.substringBefore(':').trim()
        if (!isRevenueCatConfigured()) {
            onResult(null)
            return
        }
        try {
            Purchases.sharedInstance.getCustomerInfoWith(
                onError = { onResult(null) },
                onSuccess = { info ->
                    val otherSub = info.activeSubscriptions
                        .map { it.substringBefore(':').trim() }
                        .firstOrNull { subId ->
                            subId.isNotEmpty() &&
                                subId != cleanTarget &&
                                PlayStoreSkus.ALL_SKUS[subId]?.isSubscription == true
                        }
                    onResult(otherSub)
                }
            )
        } catch (_: Throwable) {
            onResult(null)
        }
    }

    private fun acknowledgePurchaseWithRetry(
        client: BillingClient,
        purchaseToken: String,
        skuId: String,
        retriesRemaining: Int = 1,
        onComplete: (Boolean) -> Unit
    ) {
        val ackParams = AcknowledgePurchaseParams.newBuilder()
            .setPurchaseToken(purchaseToken)
            .build()
        client.acknowledgePurchase(ackParams) { result ->
            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                Log.d(TAG, "Purchase $skuId acknowledged (OK)")
                onComplete(true)
            } else {
                Log.w(
                    TAG,
                    "Purchase $skuId acknowledge failed (code=${result.responseCode}, msg=${result.debugMessage}, retriesRemaining=$retriesRemaining)"
                )
                if (retriesRemaining > 0) {
                    mainHandler.postDelayed({
                        acknowledgePurchaseWithRetry(
                            client = client,
                            purchaseToken = purchaseToken,
                            skuId = skuId,
                            retriesRemaining = retriesRemaining - 1,
                            onComplete = onComplete
                        )
                    }, 400L)
                } else {
                    onComplete(false)
                }
            }
        }
    }

    fun isPlayStoreAvailable(context: Context): Boolean {
        return try {
            context.packageManager.getPackageInfo("com.android.vending", 0) != null
        } catch (_: Exception) {
            false
        }
    }

    fun isRevenueCatConfigured(): Boolean {
        return try {
            Purchases.isConfigured
        } catch (_: Throwable) {
            false
        }
    }

    private fun ensureRevenueCatConfigured(context: Context): Boolean {
        if (isRevenueCatConfigured()) return true
        if (!isPlayStoreAvailable(context)) return false
        return try {
            val builder = PurchasesConfiguration.Builder(context.applicationContext, REVENUECAT_PUBLIC_API_KEY)
            val signedInUid = runCatching { AuthManager.currentUser?.uid }.getOrNull()?.takeIf { it.isNotBlank() }
            if (signedInUid != null) {
                builder.appUserID(signedInUid)
            }
            Purchases.configure(builder.build())
            Purchases.isConfigured
        } catch (t: Throwable) {
            Log.w(TAG, "Lazy RevenueCat configure notice: ${t.message}")
            false
        }
    }

    /**
     * Links the RevenueCat SDK customer identity to the authenticated Firebase [firebaseUid]
     * so subscriptions and lifetime passes follow the user's account across logins and devices.
     */
    fun loginRevenueCatUser(
        context: Context,
        firebaseUid: String,
        onComplete: (CustomerInfo?) -> Unit = {}
    ) {
        val cleanUid = firebaseUid.trim()
        if (cleanUid.isEmpty() || !ensureRevenueCatConfigured(context)) {
            onComplete(null)
            return
        }
        try {
            Purchases.sharedInstance.logIn(
                cleanUid,
                object : LogInCallback {
                    override fun onReceived(customerInfo: CustomerInfo, created: Boolean) {
                        Log.d(TAG, "RevenueCat logIn succeeded for uid (created=$created)")
                        onComplete(customerInfo)
                    }

                    override fun onError(error: PurchasesError) {
                        Log.w(TAG, "RevenueCat logIn notice (${error.code}): ${error.message}")
                        onComplete(null)
                    }
                }
            )
        } catch (t: Throwable) {
            Log.w(TAG, "RevenueCat logIn exception: ${t.message}")
            onComplete(null)
        }
    }

    /**
     * Detaches the current RevenueCat user when signing out so the next user on this device
     * starts cleanly without inheriting the previous user's identity.
     */
    fun logoutRevenueCatUser(
        context: Context,
        onComplete: () -> Unit = {}
    ) {
        if (!isRevenueCatConfigured()) {
            onComplete()
            return
        }
        try {
            if (Purchases.sharedInstance.isAnonymous) {
                onComplete()
                return
            }
            Purchases.sharedInstance.logOut(object : ReceiveCustomerInfoCallback {
                override fun onReceived(customerInfo: CustomerInfo) {
                    Log.d(TAG, "RevenueCat logOut succeeded")
                    onComplete()
                }

                override fun onError(error: PurchasesError) {
                    Log.w(TAG, "RevenueCat logOut notice (${error.code}): ${error.message}")
                    onComplete()
                }
            })
        } catch (t: Throwable) {
            Log.w(TAG, "RevenueCat logOut exception: ${t.message}")
            onComplete()
        }
    }

    /**
     * Applies a CONFIRMED purchase to the persisted wallet (SharedPreferences) with HMAC-SHA256
     * integrity sealing. Rejects unknown SKUs.
     */
    fun persistPurchaseLocally(context: Context, skuId: String): UserWalletState {
        return try {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val currentState = MonetizationStore.loadVerifiedWalletState(context, prefs)
            if (!PlayStoreSkus.isKnownSku(skuId)) {
                Log.w(TAG, "Rejected unknown SKU in persistPurchaseLocally: $skuId")
                return currentState
            }
            val nextState = applySkuPurchase(currentState, skuId)
            MonetizationStore.saveVerifiedWalletState(context, prefs, nextState)

            Log.d(
                TAG,
                "Wallet updated for $skuId -> Tier: ${nextState.tier}, Credits: ${nextState.aiCredits}, PaidTopUp: ${nextState.paidTopUpCredits}, PaidAccess: ${nextState.hasActivePaidAccess}"
            )
            nextState
        } catch (e: Exception) {
            Log.w(TAG, "Failed local purchase persistence: ${e.message}")
            UserWalletState()
        }
    }

    /**
     * Persists a restored subscription, lifetime tier, or credit-pack entitlement ONLY without
     * re-granting initial SKU credits so repeated Restore taps never duplicate AI paint cans.
     */
    fun persistRestoredTierLocally(
        context: Context,
        tier: SubscriptionTier,
        hasPaidCreditPack: Boolean? = null
    ): UserWalletState {
        return try {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val currentState = MonetizationStore.loadVerifiedWalletState(context, prefs)
            val resolvedHasPaidCreditPack = hasPaidCreditPack ?: currentState.hasPaidCreditPack
            val nextState = currentState.copy(
                tier = tier,
                hasPaidCreditPack = resolvedHasPaidCreditPack
            )
            MonetizationStore.saveVerifiedWalletState(context, prefs, nextState)
            nextState
        } catch (e: Exception) {
            Log.w(TAG, "Failed local restored tier persistence: ${e.message}")
            UserWalletState(tier = tier, hasPaidCreditPack = hasPaidCreditPack ?: false)
        }
    }

    /**
     * Tracks annual subscription expiration dates so recurring yearly renewals automatically
     * deposit the new year's AI Paint Credit allotment (+45 or +110) exactly once per billing cycle.
     */
    fun syncAnnualRenewalCreditsIfDue(context: Context, customerInfo: CustomerInfo): Boolean {
        var creditsAdded = false
        try {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            for (rawSub in customerInfo.activeSubscriptions) {
                val baseSku = rawSub.substringBefore(':')
                val skuConfig = PlayStoreSkus.ALL_SKUS[baseSku] ?: continue
                if (!skuConfig.isSubscription) continue

                val expMillis = customerInfo.getExpirationDateForProductId(rawSub)?.time
                    ?: customerInfo.getExpirationDateForProductId(baseSku)?.time
                    ?: continue

                val prefKey = "sub_exp_credited_$baseSku"
                val lastCreditedExp = prefs.getLong(prefKey, 0L)

                if (lastCreditedExp == 0L) {
                    prefs.edit().putLong(prefKey, expMillis).apply()
                } else if (expMillis > lastCreditedExp + MIN_ANNUAL_RENEWAL_INTERVAL_MS) {
                    Log.d(TAG, "Verified annual renewal for $baseSku -> granting +${skuConfig.creditsGranted} AI credits")
                    persistPurchaseLocally(context, baseSku)
                    recordPurchaseTokenMonitoringEvent(context, baseSku, "renewal_${baseSku}_$expMillis")
                    prefs.edit().putLong(prefKey, expMillis).apply()
                    creditsAdded = true
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Annual renewal credit check notice: ${e.message}")
        }
        return creditsAdded
    }

    /**
     * Launches the Google Play purchase sheet for [skuId].
     * Tries RevenueCat Offerings -> getProducts -> direct Google Play BillingClient v9.2.1 fallback
     * (with legacy SKU alias fallback ONLY if the primary SKU ID is absent in Play Console).
     */
    fun purchaseSku(
        activity: Activity,
        skuId: String,
        onSuccess: (String) -> Unit,
        onError: (String) -> Unit = {},
        onCustomerInfo: (CustomerInfo) -> Unit = {}
    ) {
        val appContext = activity.applicationContext
        val cleanSkuId = skuId.substringBefore(':').trim()

        if (!PlayStoreSkus.isKnownSku(cleanSkuId)) {
            onError("Unknown product '$cleanSkuId'.")
            return
        }

        if (!isPlayStoreAvailable(activity)) {
            if (allowLocalTestUnlock) {
                Log.d(TAG, "[DEBUG] No Google Play Store; simulating purchase of $cleanSkuId")
                persistPurchaseLocally(appContext, cleanSkuId)
                recordPurchaseTokenMonitoringEvent(appContext, cleanSkuId, null)
                onSuccess(cleanSkuId)
            } else {
                onError("Google Play Billing isn't available on this device. Install the app from Google Play to purchase.")
            }
            return
        }

        val skuConfig = PlayStoreSkus.ALL_SKUS[cleanSkuId]
        val isSubscription = skuConfig?.isSubscription == true
        val isConsumable = isConsumableSku(cleanSkuId)

        // Try RevenueCat first for ALL SKUs (subs, lifetime, and consumables) so a single BillingClient
        // manages purchase + consumption when RC is active; fall back to direct Play BillingClient only if
        // RevenueCat is unconfigured or fails.
        if (!ensureRevenueCatConfigured(activity)) {
            launchDirectPlayBillingPurchaseWithAliases(
                activity = activity,
                requestedSkuId = cleanSkuId,
                isSubscription = isSubscription,
                isConsumable = isConsumable,
                onSuccess = onSuccess,
                onError = onError
            )
            return
        }

        // Strict primary-first resolution: match ONLY the primary SKU across RC Offerings -> RC getProducts ->
        // Direct Play Billing first; legacy SKU aliases are tried ONLY if the primary SKU is absent on Play.
        val primaryOnly = listOf(cleanSkuId)
        try {
            Purchases.sharedInstance.getOfferingsWith(
                onError = { error ->
                    Log.w(TAG, "RevenueCat getOfferings notice (${error.code}); trying primary getProducts")
                    queryRcPrimaryProductThenFallback(
                        activity = activity,
                        requestedSkuId = cleanSkuId,
                        isSubscription = isSubscription,
                        isConsumable = isConsumable,
                        onSuccess = onSuccess,
                        onError = onError,
                        onCustomerInfo = onCustomerInfo
                    )
                },
                onSuccess = { offerings ->
                    val matchedPackage = findMatchingPackageInOfferings(offerings, primaryOnly)
                    if (matchedPackage != null) {
                        val matchedSku = matchedPackage.product.id.substringBefore(':')
                            .ifBlank { matchedPackage.product.purchasingData.productId.substringBefore(':') }
                        val pkgIsSub = matchedPackage.product.type == ProductType.SUBS
                        if (pkgIsSub) {
                            val subOption = selectPreferredRcSubscriptionOption(matchedPackage.product)
                            if (subOption != null) {
                                findActiveOtherSubscriptionProductId(matchedSku) { oldSubProductId ->
                                    val paramsBuilder = PurchaseParams.Builder(activity, subOption)
                                        .presentedOfferingContext(matchedPackage.presentedOfferingContext)
                                    if (!oldSubProductId.isNullOrBlank()) {
                                        val (rcMode, _) = selectSubscriptionReplacementMode(oldSubProductId, matchedSku)
                                        Log.d(TAG, "Upgrading/replacing active sub $oldSubProductId -> $matchedSku (mode=$rcMode)")
                                        paramsBuilder
                                            .oldProductId(oldSubProductId)
                                            .replacementMode(rcMode)
                                    }
                                    launchRevenueCatPurchaseWithParams(
                                        activity = activity,
                                        params = paramsBuilder.build(),
                                        skuId = matchedSku,
                                        requestedSkuId = cleanSkuId,
                                        isSubscription = true,
                                        isConsumable = false,
                                        onSuccess = onSuccess,
                                        onError = onError,
                                        onCustomerInfo = onCustomerInfo
                                    )
                                }
                                return@getOfferingsWith
                            }
                        } else {
                            val params = PurchaseParams.Builder(activity, matchedPackage).build()
                            launchRevenueCatPurchaseWithParams(
                                activity = activity,
                                params = params,
                                skuId = matchedSku,
                                requestedSkuId = cleanSkuId,
                                isSubscription = false,
                                isConsumable = isConsumable,
                                onSuccess = onSuccess,
                                onError = onError,
                                onCustomerInfo = onCustomerInfo
                            )
                            return@getOfferingsWith
                        }
                    }
                    queryRcPrimaryProductThenFallback(
                        activity = activity,
                        requestedSkuId = cleanSkuId,
                        isSubscription = isSubscription,
                        isConsumable = isConsumable,
                        onSuccess = onSuccess,
                        onError = onError,
                        onCustomerInfo = onCustomerInfo
                    )
                }
            )
        } catch (e: Exception) {
            Log.w(TAG, "RevenueCat offerings exception (${e.message}); trying primary getProducts")
            queryRcPrimaryProductThenFallback(
                activity = activity,
                requestedSkuId = cleanSkuId,
                isSubscription = isSubscription,
                isConsumable = isConsumable,
                onSuccess = onSuccess,
                onError = onError,
                onCustomerInfo = onCustomerInfo
            )
        }
    }

    internal fun findMatchingPackageInOfferings(offerings: Offerings, candidates: List<String>): Package? {
        val allPackages = buildList {
            offerings.current?.availablePackages?.let { addAll(it) }
            offerings.all.values.forEach { addAll(it.availablePackages) }
        }
        for (candidate in candidates) {
            val match = allPackages.firstOrNull { pkg ->
                pkg.product.id.substringBefore(':') == candidate ||
                    pkg.product.purchasingData.productId.substringBefore(':') == candidate
            }
            if (match != null) return match
        }
        return null
    }

    private fun queryRcPrimaryProductThenFallback(
        activity: Activity,
        requestedSkuId: String,
        isSubscription: Boolean,
        isConsumable: Boolean,
        onSuccess: (String) -> Unit,
        onError: (String) -> Unit,
        onCustomerInfo: (CustomerInfo) -> Unit
    ) {
        val primaryType = if (isSubscription) ProductType.SUBS else ProductType.INAPP
        try {
            Purchases.sharedInstance.getProducts(
                listOf(requestedSkuId),
                primaryType,
                object : GetStoreProductsCallback {
                    override fun onReceived(storeProducts: List<StoreProduct>) {
                        val product = storeProducts.firstOrNull {
                            it.id == requestedSkuId || it.id.substringBefore(':') == requestedSkuId
                        }
                        if (product != null) {
                            val resolvedSku = product.id.substringBefore(':')
                            launchRevenueCatPurchase(
                                activity = activity,
                                product = product,
                                skuId = resolvedSku,
                                requestedSkuId = requestedSkuId,
                                isSubscription = product.type == ProductType.SUBS,
                                isConsumable = isConsumable,
                                onSuccess = onSuccess,
                                onError = onError,
                                onCustomerInfo = onCustomerInfo
                            )
                            return
                        }
                        Log.w(TAG, "Primary product $requestedSkuId ($primaryType) not returned via RevenueCat; trying direct Google Play BillingClient")
                        launchDirectPlayBillingPurchaseWithAliases(
                            activity = activity,
                            requestedSkuId = requestedSkuId,
                            isSubscription = isSubscription,
                            isConsumable = isConsumable,
                            onSuccess = onSuccess,
                            onError = onError
                        )
                    }

                    override fun onError(error: PurchasesError) {
                        Log.w(TAG, "RevenueCat getProducts error (${error.code}); falling back to direct Google Play BillingClient")
                        launchDirectPlayBillingPurchaseWithAliases(
                            activity = activity,
                            requestedSkuId = requestedSkuId,
                            isSubscription = isSubscription,
                            isConsumable = isConsumable,
                            onSuccess = onSuccess,
                            onError = onError
                        )
                    }
                }
            )
        } catch (e: Exception) {
            Log.w(TAG, "RevenueCat exception (${e.message}); falling back to direct Google Play BillingClient")
            launchDirectPlayBillingPurchaseWithAliases(
                activity = activity,
                requestedSkuId = requestedSkuId,
                isSubscription = isSubscription,
                isConsumable = isConsumable,
                onSuccess = onSuccess,
                onError = onError
            )
        }
    }

    private fun launchRevenueCatPurchase(
        activity: Activity,
        product: StoreProduct,
        skuId: String,
        requestedSkuId: String = skuId,
        isSubscription: Boolean,
        isConsumable: Boolean,
        onSuccess: (String) -> Unit,
        onError: (String) -> Unit,
        onCustomerInfo: (CustomerInfo) -> Unit
    ) {
        val subOption = if (isSubscription) {
            selectPreferredRcSubscriptionOption(product)
        } else {
            null
        }

        if (isSubscription && subOption == null) {
            Log.w(TAG, "No RevenueCat SubscriptionOption found for $skuId; trying direct Google Play BillingClient")
            launchDirectPlayBillingPurchaseWithAliases(
                activity = activity,
                requestedSkuId = requestedSkuId,
                isSubscription = true,
                isConsumable = false,
                onSuccess = onSuccess,
                onError = onError
            )
            return
        }

        if (subOption != null) {
            findActiveOtherSubscriptionProductId(skuId) { oldSubProductId ->
                val paramsBuilder = PurchaseParams.Builder(activity, subOption)
                if (!oldSubProductId.isNullOrBlank()) {
                    val (rcMode, _) = selectSubscriptionReplacementMode(oldSubProductId, skuId)
                    Log.d(TAG, "Upgrading/replacing active sub $oldSubProductId -> $skuId (mode=$rcMode)")
                    paramsBuilder
                        .oldProductId(oldSubProductId)
                        .replacementMode(rcMode)
                }
                launchRevenueCatPurchaseWithParams(
                    activity = activity,
                    params = paramsBuilder.build(),
                    skuId = skuId,
                    requestedSkuId = requestedSkuId,
                    isSubscription = true,
                    isConsumable = false,
                    onSuccess = onSuccess,
                    onError = onError,
                    onCustomerInfo = onCustomerInfo
                )
            }
            return
        }

        val params = PurchaseParams.Builder(activity, product).build()
        launchRevenueCatPurchaseWithParams(
            activity = activity,
            params = params,
            skuId = skuId,
            requestedSkuId = requestedSkuId,
            isSubscription = false,
            isConsumable = isConsumable,
            onSuccess = onSuccess,
            onError = onError,
            onCustomerInfo = onCustomerInfo
        )
    }

    private fun launchRevenueCatPurchaseWithParams(
        activity: Activity,
        params: PurchaseParams,
        skuId: String,
        requestedSkuId: String,
        isSubscription: Boolean,
        isConsumable: Boolean,
        onSuccess: (String) -> Unit,
        onError: (String) -> Unit,
        onCustomerInfo: (CustomerInfo) -> Unit
    ) {
        Purchases.sharedInstance.purchase(
            params,
            object : PurchaseCallback {
                override fun onCompleted(storeTransaction: StoreTransaction, customerInfo: CustomerInfo) {
                    Log.d(TAG, "Google Play confirmed purchase of $skuId (order ${storeTransaction.orderId})")
                    val appContext = activity.applicationContext
                    recordAndPersistPurchaseOnce(appContext, skuId, storeTransaction.purchaseToken)

                    if (isSubscription) {
                        val expMillis = customerInfo.getExpirationDateForProductId(skuId)?.time
                            ?: customerInfo.getExpirationDateForProductId(requestedSkuId)?.time
                            ?: (System.currentTimeMillis() + 365L * 24L * 60L * 60L * 1000L)
                        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                            .edit()
                            .putLong("sub_exp_credited_$skuId", expMillis)
                            .apply()
                    }

                    onCustomerInfo(customerInfo)
                    onSuccess(skuId)
                }

                override fun onError(error: PurchasesError, userCancelled: Boolean) {
                    Log.w(
                        TAG,
                        "RevenueCat purchase notice for $skuId: ${error.code} ${error.message} (underlying=${error.underlyingErrorMessage}), cancelled=$userCancelled"
                    )
                    if (userCancelled || error.code == PurchasesErrorCode.PurchaseCancelledError) {
                        onError("Purchase cancelled.")
                        return
                    }
                    // If RevenueCat backend/credentials/configuration rejected the receipt or call,
                    // first check whether Google Play already completed the purchase before re-launching checkout.
                    val isRcBackendOrConfigIssue = error.code == PurchasesErrorCode.ConfigurationError ||
                        error.code == PurchasesErrorCode.InvalidCredentialsError ||
                        error.code == PurchasesErrorCode.UnexpectedBackendResponseError ||
                        error.code == PurchasesErrorCode.InvalidAppUserIdError ||
                        error.code == PurchasesErrorCode.UnknownBackendError ||
                        error.code == PurchasesErrorCode.ProductNotAvailableForPurchaseError ||
                        error.code == PurchasesErrorCode.InvalidReceiptError ||
                        error.code == PurchasesErrorCode.ReceiptAlreadyInUseError ||
                        error.code == PurchasesErrorCode.SignatureVerificationError
                    val isPostPaymentUncertainError = error.code == PurchasesErrorCode.NetworkError ||
                        error.code == PurchasesErrorCode.StoreProblemError ||
                        error.code == PurchasesErrorCode.UnknownError

                    if (isRcBackendOrConfigIssue) {
                        Log.w(TAG, "RevenueCat backend/config issue (${error.code}); verifying Google Play ownership before fallback")
                        verifyAndGrantAlreadyOwnedIfValid(
                            appContext = activity.applicationContext,
                            skuId = requestedSkuId,
                            onSuccess = onSuccess,
                            onError = onError,
                            onNotOwned = {
                                launchDirectPlayBillingPurchaseWithAliases(
                                    activity = activity,
                                    requestedSkuId = requestedSkuId,
                                    isSubscription = isSubscription,
                                    isConsumable = isConsumable,
                                    onSuccess = onSuccess,
                                    onError = onError
                                )
                            }
                        )
                    } else if (isPostPaymentUncertainError) {
                        Log.w(TAG, "RevenueCat post-payment uncertain error (${error.code}); checking Google Play for completed purchase")
                        verifyAndGrantAlreadyOwnedIfValid(
                            appContext = activity.applicationContext,
                            skuId = requestedSkuId,
                            onSuccess = onSuccess,
                            onError = onError,
                            onNotOwned = {
                                onError(friendlyMessage(error))
                            }
                        )
                    } else if (error.code == PurchasesErrorCode.ProductAlreadyPurchasedError) {
                        // Already owned in Google Play! Verify directly with Google Play BillingClient and unlock if PURCHASED.
                        verifyAndGrantAlreadyOwnedIfValid(activity.applicationContext, requestedSkuId, onSuccess, onError)
                    } else {
                        onError(friendlyMessage(error))
                    }
                }
            }
        )
    }

    // =========================================================================
    // Direct Official Google Play BillingClient (PBL v9) Engine
    // =========================================================================

    private val purchasesUpdatedListener = PurchasesUpdatedListener { billingResult, purchases ->
        val session = activeSession ?: return@PurchasesUpdatedListener
        when (billingResult.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                val matchingPurchase = resolveMatchingPurchase(purchases, session.acceptedSkuIds)

                if (matchingPurchase == null) {
                    activeSession = null
                    mainHandler.post { session.onError("Purchase was not returned by Google Play.") }
                    return@PurchasesUpdatedListener
                }

                val purchasedSku = matchingPurchase.products
                    .firstOrNull { it.substringBefore(':') in session.acceptedSkuIds }
                    ?.substringBefore(':')
                    ?: session.resolvedSkuId

                if (matchingPurchase.isSuspended) {
                    activeSession = null
                    Log.w(TAG, "Rejected suspended subscription purchase for $purchasedSku")
                    mainHandler.post {
                        session.onError(
                            "Your Google Play subscription is paused or suspended. Update your payment method in Google Play Subscriptions to restore access."
                        )
                    }
                    return@PurchasesUpdatedListener
                }

                if (matchingPurchase.purchaseState == Purchase.PurchaseState.PURCHASED) {
                    if (!verifyPlayPurchaseEnvelope(
                            purchase = matchingPurchase,
                            expectedPackageName = session.appContext.packageName,
                            requireSignature = !allowLocalTestUnlock
                        )
                    ) {
                        activeSession = null
                        Log.w(TAG, "Rejected unverified purchase envelope for $purchasedSku")
                        mainHandler.post {
                            session.onError("Google Play couldn't verify this purchase signature.")
                        }
                        return@PurchasesUpdatedListener
                    }
                    activeSession = null
                    finalizeVerifiedPlayPurchase(
                        client = directBillingClient,
                        appContext = session.appContext,
                        purchase = matchingPurchase,
                        skuId = purchasedSku,
                        isSubscription = session.isSubscription,
                        isConsumable = session.isConsumable,
                        isFreshActiveSessionPurchase = true,
                        onDone = {
                            mainHandler.post { session.onSuccess(purchasedSku) }
                        },
                        onError = { msg ->
                            mainHandler.post { session.onError(msg) }
                        }
                    )
                } else if (matchingPurchase.purchaseState == Purchase.PurchaseState.PENDING) {
                    activeSession = null
                    mainHandler.post {
                        session.onError("Payment is pending. Your items will unlock once Google Play confirms payment.")
                    }
                } else {
                    activeSession = null
                    mainHandler.post {
                        session.onError("Purchase was not completed.")
                    }
                }
            }

            BillingClient.BillingResponseCode.USER_CANCELED -> {
                activeSession = null
                mainHandler.post { session.onError("Purchase cancelled.") }
            }

            BillingClient.BillingResponseCode.BILLING_UNAVAILABLE -> {
                activeSession = null
                Log.w(TAG, "Play Billing unavailable/blocked (code=BILLING_UNAVAILABLE): ${billingResult.debugMessage}")
                mainHandler.post {
                    session.onError(
                        "Google Play Billing is unavailable or restricted on this device (${billingResult.debugMessage.ifBlank { "check Play Store access" }})."
                    )
                }
            }

            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> {
                activeSession = null
                verifyAndGrantAlreadyOwnedIfValid(
                    appContext = session.appContext,
                    skuId = session.requestedSkuId,
                    onSuccess = { granted -> mainHandler.post { session.onSuccess(granted) } },
                    onError = { msg -> mainHandler.post { session.onError(msg) } }
                )
            }

            else -> {
                activeSession = null
                val debugMsg = billingResult.debugMessage.takeIf { it.isNotBlank() } ?: "Code ${billingResult.responseCode}"
                Log.w(
                    TAG,
                    "Direct Play Billing failed for ${session.resolvedSkuId}: code=${billingResult.responseCode} msg=${billingResult.debugMessage}"
                )
                val userMsg = if (billingResult.responseCode == BillingClient.BillingResponseCode.DEVELOPER_ERROR &&
                    debugMsg.contains("signed", ignoreCase = true)
                ) {
                    "This build isn't configured for Google Play billing (install the signed build from Google Play / Internal Testing). You have not been charged."
                } else {
                    "Google Play couldn't complete the purchase ($debugMsg)."
                }
                mainHandler.post {
                    session.onError(userMsg)
                }
            }
        }
    }

    private fun getOrCreateBillingClient(context: Context): BillingClient {
        val existing = directBillingClient
        if (existing != null) return existing
        val created = BillingClient.newBuilder(context.applicationContext)
            .setListener(purchasesUpdatedListener)
            .enableAutoServiceReconnection()
            .enablePendingPurchases(
                PendingPurchasesParams.newBuilder()
                    .enableOneTimeProducts()
                    .enablePrepaidPlans()
                    .build()
            )
            .build()
        directBillingClient = created
        return created
    }

    private fun withConnectedBillingClient(
        context: Context,
        onReady: (BillingClient) -> Unit,
        onError: (String) -> Unit
    ) {
        try {
            val client = getOrCreateBillingClient(context)
            if (client.isReady) {
                onReady(client)
                return
            }
            client.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(billingResult: BillingResult) {
                    if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                        onReady(client)
                    } else if (billingResult.responseCode == BillingClient.BillingResponseCode.BILLING_UNAVAILABLE) {
                        Log.w(TAG, "Play Billing setup unavailable/blocked: ${billingResult.debugMessage}")
                        mainHandler.post {
                            onError(
                                "Google Play Billing is unavailable or blocked on this device (${billingResult.debugMessage.ifBlank { "check Play Store sign-in" }})."
                            )
                        }
                    } else {
                        Log.w(TAG, "Play Billing setup failed: ${billingResult.responseCode} ${billingResult.debugMessage}")
                        if (allowLocalTestUnlock) {
                            onError("__DEBUG_UNLOCK__")
                        } else {
                            mainHandler.post {
                                onError("Google Play Billing is unavailable (${billingResult.debugMessage.ifBlank { "check Play Store sign-in" }}).")
                            }
                        }
                    }
                }

                override fun onBillingServiceDisconnected() {
                    Log.d(TAG, "Play Billing service disconnected (auto-reconnect enabled)")
                }
            })
        } catch (e: Exception) {
            Log.w(TAG, "BillingClient connection exception: ${e.message}")
            if (allowLocalTestUnlock) {
                onError("__DEBUG_UNLOCK__")
            } else {
                mainHandler.post {
                    onError("Couldn't connect to Google Play Billing.")
                }
            }
        }
    }

    private fun launchDirectPlayBillingPurchaseWithAliases(
        activity: Activity,
        requestedSkuId: String,
        isSubscription: Boolean,
        isConsumable: Boolean,
        onSuccess: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        val appContext = activity.applicationContext
        val candidates = resolveSkuCandidates(requestedSkuId)
        val aliasCandidates = candidates.drop(1)
        val primaryType = if (isSubscription) BillingClient.ProductType.SUBS else BillingClient.ProductType.INAPP
        val fallbackType = if (isSubscription) BillingClient.ProductType.INAPP else BillingClient.ProductType.SUBS

        withConnectedBillingClient(
            context = appContext,
            onReady = { client ->
                // Step 1: Always check the primary requested SKU first (primaryType, then alternateType)
                queryProductDetailsBatch(client, listOf(requestedSkuId), primaryType) { primaryList, _ ->
                    val primaryDetails = primaryList.firstOrNull { it.productId == requestedSkuId }
                    if (primaryDetails != null) {
                        startBillingFlowOnUiThread(
                            client = client,
                            activity = activity,
                            details = primaryDetails,
                            requestedSkuId = requestedSkuId,
                            resolvedSkuId = requestedSkuId,
                            acceptedSkuIds = candidates.toSet(),
                            isSubscription = primaryType == BillingClient.ProductType.SUBS,
                            isConsumable = isConsumable,
                            onSuccess = onSuccess,
                            onError = onError
                        )
                        return@queryProductDetailsBatch
                    }

                    queryProductDetailsBatch(client, listOf(requestedSkuId), fallbackType) { altList, _ ->
                        val altDetails = altList.firstOrNull { it.productId == requestedSkuId }
                        if (altDetails != null) {
                            startBillingFlowOnUiThread(
                                client = client,
                                activity = activity,
                                details = altDetails,
                                requestedSkuId = requestedSkuId,
                                resolvedSkuId = requestedSkuId,
                                acceptedSkuIds = candidates.toSet(),
                                isSubscription = fallbackType == BillingClient.ProductType.SUBS,
                                isConsumable = isConsumable,
                                onSuccess = onSuccess,
                                onError = onError
                            )
                            return@queryProductDetailsBatch
                        }

                        // Step 2: ONLY if primary SKU is absent in Play Console, try legacy alias SKUs
                        if (aliasCandidates.isEmpty()) {
                            handleMissingDirectProduct(appContext, requestedSkuId, onSuccess, onError)
                            return@queryProductDetailsBatch
                        }

                        queryProductDetailsBatch(client, aliasCandidates, BillingClient.ProductType.INAPP) { aliasInapp, _ ->
                            val matchedInapp = aliasCandidates.firstNotNullOfOrNull { alias ->
                                aliasInapp.firstOrNull { it.productId == alias }
                            }
                            if (matchedInapp != null) {
                                startBillingFlowOnUiThread(
                                    client = client,
                                    activity = activity,
                                    details = matchedInapp,
                                    requestedSkuId = requestedSkuId,
                                    resolvedSkuId = matchedInapp.productId,
                                    acceptedSkuIds = candidates.toSet(),
                                    isSubscription = false,
                                    isConsumable = false,
                                    onSuccess = onSuccess,
                                    onError = onError
                                )
                                return@queryProductDetailsBatch
                            }

                            queryProductDetailsBatch(client, aliasCandidates, BillingClient.ProductType.SUBS) { aliasSubs, _ ->
                                val matchedSub = aliasCandidates.firstNotNullOfOrNull { alias ->
                                    aliasSubs.firstOrNull { it.productId == alias }
                                }
                                if (matchedSub != null) {
                                    startBillingFlowOnUiThread(
                                        client = client,
                                        activity = activity,
                                        details = matchedSub,
                                        requestedSkuId = requestedSkuId,
                                        resolvedSkuId = matchedSub.productId,
                                        acceptedSkuIds = candidates.toSet(),
                                        isSubscription = true,
                                        isConsumable = false,
                                        onSuccess = onSuccess,
                                        onError = onError
                                    )
                                } else {
                                    handleMissingDirectProduct(appContext, requestedSkuId, onSuccess, onError)
                                }
                            }
                        }
                    }
                }
            },
            onError = { errMsg ->
                if (errMsg == "__DEBUG_UNLOCK__" && allowLocalTestUnlock) {
                    persistPurchaseLocally(appContext, requestedSkuId)
                    mainHandler.post { onSuccess(requestedSkuId) }
                } else {
                    onError(errMsg)
                }
            }
        )
    }

    private fun handleMissingDirectProduct(
        appContext: Context,
        requestedSkuId: String,
        onSuccess: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        if (allowLocalTestUnlock) {
            persistPurchaseLocally(appContext, requestedSkuId)
            recordPurchaseTokenMonitoringEvent(appContext, requestedSkuId, null)
            mainHandler.post { onSuccess(requestedSkuId) }
        } else {
            mainHandler.post {
                onError("Product '$requestedSkuId' isn't active in Google Play Console yet. Activate the product/base plan in Play Console and install via your testing track.")
            }
        }
    }

    private fun queryProductDetailsBatch(
        client: BillingClient,
        skuIds: List<String>,
        productType: String,
        onResult: (List<ProductDetails>, Map<String, Int>) -> Unit
    ) {
        val cleanIds = skuIds.map { it.substringBefore(':').trim() }.filter { it.isNotEmpty() }.distinct()
        if (cleanIds.isEmpty()) {
            onResult(emptyList(), emptyMap())
            return
        }
        try {
            val productList = cleanIds.map { id ->
                QueryProductDetailsParams.Product.newBuilder()
                    .setProductId(id)
                    .setProductType(productType)
                    .build()
            }
            val params = QueryProductDetailsParams.newBuilder()
                .setProductList(productList)
                .build()

            client.queryProductDetailsAsync(params) { billingResult: BillingResult, result: QueryProductDetailsResult ->
                if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                    val unfetchedMap = result.unfetchedProductList.associate {
                        it.productId to it.statusCode
                    }
                    onResult(result.productDetailsList, unfetchedMap)
                } else {
                    Log.w(TAG, "queryProductDetailsBatch ($productType) returned ${billingResult.responseCode}: ${billingResult.debugMessage}")
                    onResult(emptyList(), emptyMap())
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "queryProductDetailsBatch exception: ${e.message}")
            onResult(emptyList(), emptyMap())
        }
    }

    private fun startBillingFlowOnUiThread(
        client: BillingClient,
        activity: Activity,
        details: ProductDetails,
        requestedSkuId: String,
        resolvedSkuId: String,
        acceptedSkuIds: Set<String>,
        isSubscription: Boolean,
        isConsumable: Boolean,
        onSuccess: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        fun launchWithOptionalReplacement(oldSubPurchase: Purchase?, oldSubSkuId: String?) {
            mainHandler.post {
                try {
                    if (activity.isFinishing || activity.isDestroyed) {
                        onError("Screen closed before Google Play could open. Please try again.")
                        return@post
                    }

                    val productParamsBuilder = BillingFlowParams.ProductDetailsParams.newBuilder()
                        .setProductDetails(details)

                    if (isSubscription) {
                        val offerToken = selectPreferredSubscriptionOffer(details.subscriptionOfferDetails)?.offerToken
                        if (offerToken.isNullOrBlank()) {
                            onError("No active base plan offer found for '$resolvedSkuId' in Google Play Console.")
                            return@post
                        }
                        productParamsBuilder.setOfferToken(offerToken)
                    } else {
                        val inappOfferToken = (details.oneTimePurchaseOfferDetails
                            ?: details.oneTimePurchaseOfferDetailsList?.firstOrNull())?.offerToken
                        if (!inappOfferToken.isNullOrBlank()) {
                            productParamsBuilder.setOfferToken(inappOfferToken)
                        }
                    }

                    val hasReplacementSub = isSubscription &&
                        oldSubPurchase != null &&
                        !oldSubSkuId.isNullOrBlank() &&
                        oldSubPurchase.purchaseToken.isNotBlank()
                    if (hasReplacementSub) {
                        val (_, directMode) = selectSubscriptionReplacementMode(oldSubSkuId!!, resolvedSkuId)
                        Log.d(TAG, "Direct Play Billing replacing sub $oldSubSkuId -> $resolvedSkuId (mode=$directMode)")
                        productParamsBuilder.setSubscriptionProductReplacementParams(
                            BillingFlowParams.ProductDetailsParams.SubscriptionProductReplacementParams.newBuilder()
                                .setOldProductId(oldSubSkuId)
                                .setReplacementMode(directMode)
                                .build()
                        )
                    }

                    val flowParamsBuilder = BillingFlowParams.newBuilder()
                        .setProductDetailsParamsList(listOf(productParamsBuilder.build()))

                    runCatching { AuthManager.currentUser?.uid }
                        .getOrNull()
                        ?.takeIf { it.isNotBlank() }
                        ?.let { uid ->
                            flowParamsBuilder.setObfuscatedAccountId(
                                UserAccountRepository.computeObfuscatedAccountId(uid)
                            )
                        }

                    if (hasReplacementSub) {
                        flowParamsBuilder.setSubscriptionUpdateParams(
                            BillingFlowParams.SubscriptionUpdateParams.newBuilder()
                                .setOldPurchaseToken(oldSubPurchase!!.purchaseToken)
                                .build()
                        )
                    }

                    val flowParams = flowParamsBuilder.build()

                    activeSession = ActivePlayBillingSession(
                        appContext = activity.applicationContext,
                        requestedSkuId = requestedSkuId,
                        resolvedSkuId = resolvedSkuId,
                        acceptedSkuIds = acceptedSkuIds,
                        isSubscription = isSubscription,
                        isConsumable = isConsumable,
                        onSuccess = onSuccess,
                        onError = onError
                    )

                    val launchResult = client.launchBillingFlow(activity, flowParams)
                    if (launchResult.responseCode != BillingClient.BillingResponseCode.OK) {
                        activeSession = null
                        onError("Google Play couldn't launch checkout (${launchResult.debugMessage.ifBlank { "Code ${launchResult.responseCode}" }}).")
                    }
                } catch (e: Exception) {
                    activeSession = null
                    onError("Couldn't open Google Play checkout: ${e.localizedMessage ?: "Unknown error"}")
                }
            }
        }

        if (isSubscription) {
            try {
                client.queryPurchasesAsync(
                    QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.SUBS).build()
                ) { subsResult, subsPurchases ->
                    val otherActiveSub = if (subsResult.responseCode == BillingClient.BillingResponseCode.OK) {
                        subsPurchases.firstOrNull { p ->
                            p.purchaseState == Purchase.PurchaseState.PURCHASED &&
                                !p.isSuspended &&
                                p.products.any { prod ->
                                    val clean = prod.substringBefore(':').trim()
                                    clean.isNotEmpty() &&
                                        clean != resolvedSkuId &&
                                        PlayStoreSkus.ALL_SKUS[clean]?.isSubscription == true
                                }
                        }
                    } else null
                    val otherSku = otherActiveSub?.products
                        ?.map { it.substringBefore(':').trim() }
                        ?.firstOrNull { it != resolvedSkuId && PlayStoreSkus.ALL_SKUS[it]?.isSubscription == true }
                    launchWithOptionalReplacement(otherActiveSub, otherSku)
                }
            } catch (_: Exception) {
                launchWithOptionalReplacement(null, null)
            }
        } else {
            launchWithOptionalReplacement(null, null)
        }
    }

    private fun finalizeVerifiedPlayPurchase(
        client: BillingClient?,
        appContext: Context,
        purchase: Purchase,
        skuId: String,
        isSubscription: Boolean,
        isConsumable: Boolean,
        isFreshActiveSessionPurchase: Boolean = false,
        onDone: () -> Unit,
        onError: (String) -> Unit = {}
    ) {
        if (isConsumable) {
            if (client == null) {
                mainHandler.post {
                    onError("Google Play Billing client disconnected before finishing your refill.")
                }
                return
            }
            val consumeParams = ConsumeParams.newBuilder()
                .setPurchaseToken(purchase.purchaseToken)
                .build()
            client.consumeAsync(consumeParams) { result, _ ->
                Log.d(TAG, "Consumable $skuId consume response: ${result.responseCode} (fresh=$isFreshActiveSessionPurchase)")
                if (shouldPersistConsumablePurchase(result.responseCode, isFreshActiveSessionPurchase)) {
                    recordAndPersistPurchaseOnce(appContext, skuId, purchase.purchaseToken)
                    syncWithRevenueCatAsync(appContext)
                    onDone()
                } else {
                    Log.w(TAG, "Consumable $skuId consume failed (${result.responseCode}: ${result.debugMessage}); NOT granting credits")
                    mainHandler.post {
                        onError("Google Play couldn't consume your refill yet (${result.debugMessage.ifBlank { "Code ${result.responseCode}" }}). Please retry.")
                    }
                }
            }
            return
        }

        val newlyCredited = recordAndPersistPurchaseOnce(appContext, skuId, purchase.purchaseToken)
        if (!newlyCredited) {
            val tier = resolveTierFromIds(
                activeSubscriptions = if (isSubscription) setOf(skuId) else emptySet(),
                allPurchasedProductIds = if (!isSubscription) setOf(skuId) else emptySet()
            )
            if (tier.isProUnlocked) {
                persistRestoredTierLocally(appContext, tier)
            }
        }
        if (isSubscription) {
            val expApprox = System.currentTimeMillis() + 365L * 24L * 60L * 60L * 1000L
            appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putLong("sub_exp_credited_$skuId", expApprox)
                .apply()
        }

        if (!purchase.isAcknowledged && client != null) {
            acknowledgePurchaseWithRetry(client, purchase.purchaseToken, skuId, retriesRemaining = 1) { ackOk ->
                if (ackOk) {
                    syncWithRevenueCatAsync(appContext)
                } else {
                    Log.w(TAG, "Purchase $skuId remains unacknowledged after retry; will re-attempt on next launch")
                }
                onDone()
            }
        } else {
            syncWithRevenueCatAsync(appContext)
            onDone()
        }
    }

    private fun verifyAndGrantAlreadyOwnedIfValid(
        appContext: Context,
        skuId: String,
        onSuccess: (String) -> Unit,
        onError: (String) -> Unit,
        onNotOwned: (() -> Unit)? = null
    ) {
        val accepted = resolveSkuCandidates(skuId).toSet()
        withConnectedBillingClient(
            context = appContext,
            onReady = { client ->
                client.queryPurchasesAsync(
                    QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.SUBS).build()
                ) { subsResult, subsPurchases ->
                    val ownedSub = if (subsResult.responseCode == BillingClient.BillingResponseCode.OK) {
                        subsPurchases.firstOrNull { p ->
                            p.purchaseState == Purchase.PurchaseState.PURCHASED &&
                                !p.isSuspended &&
                                p.products.any { it.substringBefore(':') in accepted }
                        }
                    } else null

                    if (ownedSub != null) {
                        val matchedSku = ownedSub.products
                            .firstOrNull { it.substringBefore(':') in accepted }
                            ?.substringBefore(':') ?: skuId
                        finalizeVerifiedPlayPurchase(
                            client = client,
                            appContext = appContext,
                            purchase = ownedSub,
                            skuId = matchedSku,
                            isSubscription = true,
                            isConsumable = false,
                            isFreshActiveSessionPurchase = false,
                            onDone = { mainHandler.post { onSuccess(matchedSku) } },
                            onError = { msg -> mainHandler.post { onError(msg) } }
                        )
                        return@queryPurchasesAsync
                    }

                    client.queryPurchasesAsync(
                        QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build()
                    ) { inappResult, inappPurchases ->
                        val ownedInapp = if (inappResult.responseCode == BillingClient.BillingResponseCode.OK) {
                            inappPurchases.firstOrNull { p ->
                                p.purchaseState == Purchase.PurchaseState.PURCHASED &&
                                    p.products.any { it.substringBefore(':') in accepted }
                            }
                        } else null

                        if (ownedInapp != null) {
                            val matchedSku = ownedInapp.products
                                .firstOrNull { it.substringBefore(':') in accepted }
                                ?.substringBefore(':') ?: skuId
                            finalizeVerifiedPlayPurchase(
                                client = client,
                                appContext = appContext,
                                purchase = ownedInapp,
                                skuId = matchedSku,
                                isSubscription = false,
                                isConsumable = isConsumableSku(matchedSku),
                                isFreshActiveSessionPurchase = false,
                                onDone = { mainHandler.post { onSuccess(matchedSku) } },
                                onError = { msg -> mainHandler.post { onError(msg) } }
                            )
                        } else if (onNotOwned != null) {
                            mainHandler.post { onNotOwned() }
                        } else {
                            mainHandler.post {
                                onError("You already own this item. Tap \"Restore Purchases\" below to sync your account.")
                            }
                        }
                    }
                }
            },
            onError = {
                if (onNotOwned != null) {
                    mainHandler.post { onNotOwned() }
                } else {
                    mainHandler.post {
                        onError("Tap \"Restore Purchases\" below to sync your existing purchase.")
                    }
                }
            }
        )
    }

    internal fun applyOfferingsToCatalog(
        baseMap: Map<String, StoreSkuInfo>,
        offerings: Offerings
    ): Map<String, StoreSkuInfo> {
        val enriched = baseMap.toMutableMap()
        for (skuId in SUPPORTED_TEST_SKUS) {
            val pkg = findMatchingPackageInOfferings(offerings, resolveSkuCandidates(skuId)) ?: continue
            val rcPrice = pkg.product.price.formatted
            if (rcPrice.isBlank()) continue
            val primaryId = pkg.product.id.substringBefore(':')
            val purchasingId = pkg.product.purchasingData.productId.substringBefore(':')
            val rcMatchesPrimary = primaryId == skuId || purchasingId == skuId
            val resolvedRcSkuId = if (rcMatchesPrimary) {
                skuId
            } else {
                primaryId.ifBlank { purchasingId }
            }
            val existing = enriched[skuId]
            val shouldOverwrite = existing == null ||
                !existing.isAvailableOnStore ||
                existing.source != StoreCatalogSource.GOOGLE_PLAY_BILLING ||
                rcMatchesPrimary
            if (shouldOverwrite) {
                enriched[skuId] = (existing ?: StoreSkuInfo(
                    skuId = skuId,
                    formattedPrice = rcPrice,
                    isAvailableOnStore = true
                )).copy(
                    resolvedStoreSkuId = resolvedRcSkuId,
                    formattedPrice = rcPrice,
                    isAvailableOnStore = true,
                    source = StoreCatalogSource.REVENUECAT_OFFERING
                )
            }
        }
        return enriched
    }

    /**
     * Queries live localized pricing and SKU availability across Google Play BillingClient (and RevenueCat Offerings)
     * for all 5 active Play Store SKUs so the paywall surfaces real store pricing and Play Console diagnostics.
     */
    fun queryStoreCatalog(
        context: Context,
        onResult: (StoreCatalogState) -> Unit
    ) {
        val appContext = context.applicationContext
        val fallbackSkus = SUPPORTED_TEST_SKUS.associateWith { skuId ->
            val fallbackPrice = PlayStoreSkus.ALL_SKUS[skuId]?.priceDisplay ?: ""
            StoreSkuInfo(
                skuId = skuId,
                resolvedStoreSkuId = skuId,
                formattedPrice = fallbackPrice,
                isAvailableOnStore = false,
                source = StoreCatalogSource.UNAVAILABLE
            )
        }

        fun deliver(state: StoreCatalogState) {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                onResult(state)
            } else {
                mainHandler.post { onResult(state) }
            }
        }

        if (!isPlayStoreAvailable(appContext)) {
            deliver(
                StoreCatalogState(
                    isLoading = false,
                    isPlayStoreInstalled = false,
                    skus = fallbackSkus,
                    missingSkuIds = if (allowLocalTestUnlock) emptyList() else SUPPORTED_TEST_SKUS,
                    diagnosticMessage = if (allowLocalTestUnlock) null else "Google Play Store is not available on this device.",
                    lastUpdatedAtMs = System.currentTimeMillis()
                )
            )
            return
        }

        withConnectedBillingClient(
            context = appContext,
            onReady = { client ->
                val subsQueryIds = listOf(
                    PlayStoreSkus.ANNUAL_STREET_KING.skuId,
                    PlayStoreSkus.ANNUAL_ALL_CITY_LEGEND.skuId
                )
                val legacyAliasIds = LEGACY_SKU_ALIASES.values.flatten().distinct()
                val inappQueryIds = (listOf(
                    PlayStoreSkus.LIFETIME_ALL_CITY_LEGEND.skuId,
                    PlayStoreSkus.REFILL_15.skuId,
                    PlayStoreSkus.REFILL_45.skuId
                ) + legacyAliasIds).distinct()

                fun continueWithSubs(
                    subsList: List<ProductDetails>,
                    subsUnfetched: Map<String, Int>
                ) {
                    queryProductDetailsBatch(client, inappQueryIds, BillingClient.ProductType.INAPP) { inappList, inappUnfetched ->
                        val subsById = subsList.associateBy { it.productId }
                        val inappById = inappList.associateBy { it.productId }
                        val unfetchedAll = subsUnfetched + inappUnfetched

                        val resolvedMap = mutableMapOf<String, StoreSkuInfo>()
                        val missing = mutableListOf<String>()

                        for (skuId in SUPPORTED_TEST_SKUS) {
                            val fallbackPrice = PlayStoreSkus.ALL_SKUS[skuId]?.priceDisplay ?: ""
                            val candidates = resolveSkuCandidates(skuId)
                            var foundInfo: StoreSkuInfo? = null

                            for ((idx, candidate) in candidates.withIndex()) {
                                val subDetails = subsById[candidate]
                                val inappDetails = inappById[candidate]
                                val isAlias = idx > 0
                                if (subDetails != null) {
                                    val price = selectPreferredSubscriptionOffer(subDetails.subscriptionOfferDetails)
                                        ?.pricingPhases
                                        ?.pricingPhaseList
                                        ?.let { phases ->
                                            phases.lastOrNull { it.priceAmountMicros > 0L }?.formattedPrice
                                                ?: phases.firstOrNull()?.formattedPrice
                                        }
                                        ?: fallbackPrice
                                    foundInfo = StoreSkuInfo(
                                        skuId = skuId,
                                        resolvedStoreSkuId = candidate,
                                        formattedPrice = price,
                                        isAvailableOnStore = true,
                                        source = if (isAlias) StoreCatalogSource.LEGACY_ALIAS_FALLBACK else StoreCatalogSource.GOOGLE_PLAY_BILLING
                                    )
                                    break
                                } else if (inappDetails != null) {
                                    val price = (inappDetails.oneTimePurchaseOfferDetails
                                        ?: inappDetails.oneTimePurchaseOfferDetailsList?.firstOrNull())
                                        ?.formattedPrice
                                        ?: fallbackPrice
                                    foundInfo = StoreSkuInfo(
                                        skuId = skuId,
                                        resolvedStoreSkuId = candidate,
                                        formattedPrice = price,
                                        isAvailableOnStore = true,
                                        source = if (isAlias) StoreCatalogSource.LEGACY_ALIAS_FALLBACK else StoreCatalogSource.GOOGLE_PLAY_BILLING
                                    )
                                    break
                                }
                            }

                            if (foundInfo != null) {
                                resolvedMap[skuId] = foundInfo
                            } else {
                                missing.add(skuId)
                                val unfetchedCode = unfetchedAll[skuId]
                                resolvedMap[skuId] = StoreSkuInfo(
                                    skuId = skuId,
                                    resolvedStoreSkuId = skuId,
                                    formattedPrice = fallbackPrice,
                                    isAvailableOnStore = false,
                                    source = StoreCatalogSource.UNAVAILABLE,
                                    diagnosticDetail = unfetchedCode?.let { "Unfetched code $it" }
                                )
                            }
                        }

                        val diagnosticMsg = if (missing.isNotEmpty() && !allowLocalTestUnlock) {
                            "Play Console SKUs pending activation: ${missing.joinToString(", ")}"
                        } else null

                        val baseState = StoreCatalogState(
                            isLoading = false,
                            isPlayStoreInstalled = true,
                            skus = resolvedMap,
                            missingSkuIds = missing,
                            diagnosticMessage = diagnosticMsg,
                            lastUpdatedAtMs = System.currentTimeMillis()
                        )

                        if (ensureRevenueCatConfigured(appContext)) {
                            try {
                                Purchases.sharedInstance.getOfferingsWith(
                                    onError = { deliver(baseState) },
                                    onSuccess = { offerings ->
                                        val enriched = applyOfferingsToCatalog(resolvedMap, offerings)
                                        val finalMissing = SUPPORTED_TEST_SKUS.filter { enriched[it]?.isAvailableOnStore != true }
                                        deliver(
                                            baseState.copy(
                                                skus = enriched,
                                                missingSkuIds = finalMissing,
                                                diagnosticMessage = if (finalMissing.isNotEmpty() && !allowLocalTestUnlock) {
                                                    "Play Console SKUs pending activation: ${finalMissing.joinToString(", ")}"
                                                } else null
                                            )
                                        )
                                    }
                                )
                            } catch (_: Exception) {
                                deliver(baseState)
                            }
                        } else {
                            deliver(baseState)
                        }
                    }
                }

                queryProductDetailsBatch(client, subsQueryIds, BillingClient.ProductType.SUBS) { primarySubsList, primarySubsUnfetched ->
                    val primarySubsById = primarySubsList.associateBy { it.productId }
                    val anyPrimarySubUnfetched = subsQueryIds.any { it !in primarySubsById }
                    if (anyPrimarySubUnfetched && legacyAliasIds.isNotEmpty()) {
                        queryProductDetailsBatch(client, legacyAliasIds, BillingClient.ProductType.SUBS) { aliasSubsList, aliasSubsUnfetched ->
                            continueWithSubs(
                                subsList = (primarySubsList + aliasSubsList).distinctBy { it.productId },
                                subsUnfetched = aliasSubsUnfetched + primarySubsUnfetched
                            )
                        }
                    } else {
                        continueWithSubs(primarySubsList, primarySubsUnfetched)
                    }
                }
            },
            onError = { errMsg ->
                deliver(
                    StoreCatalogState(
                        isLoading = false,
                        isPlayStoreInstalled = true,
                        skus = fallbackSkus,
                        missingSkuIds = if (allowLocalTestUnlock) emptyList() else SUPPORTED_TEST_SKUS,
                        diagnosticMessage = if (errMsg == "__DEBUG_UNLOCK__") null else errMsg,
                        lastUpdatedAtMs = System.currentTimeMillis()
                    )
                )
            }
        )
    }

    /**
     * Queries Google Play BillingClient directly for active `SUBS` and non-consumable `INAPP` purchases,
     * returning [PlayPurchaseVerificationResult.Verified] ONLY when BOTH `SUBS` and `INAPP` queries
     * succeed (`BillingResponseCode.OK`), or [PlayPurchaseVerificationResult.Unavailable] on any
     * connection/query failure so callers never revoke paid tiers while offline or disconnected.
     */
    fun verifyActivePlayPurchasesResult(
        context: Context,
        onResult: (PlayPurchaseVerificationResult) -> Unit
    ) {
        if (!isPlayStoreAvailable(context)) {
            mainHandler.post {
                onResult(PlayPurchaseVerificationResult.Unavailable("Google Play Store is not available."))
            }
            return
        }
        withConnectedBillingClient(
            context = context.applicationContext,
            onReady = { client ->
                client.queryPurchasesAsync(
                    QueryPurchasesParams.newBuilder()
                        .setProductType(BillingClient.ProductType.SUBS)
                        .includeSuspendedSubscriptions(true)
                        .build()
                ) { subsResult, subsPurchases ->
                    if (subsResult.responseCode != BillingClient.BillingResponseCode.OK) {
                        val reason = "SUBS query failed (code=${subsResult.responseCode}: ${subsResult.debugMessage})"
                        Log.w(TAG, "verifyActivePlayPurchasesResult: $reason")
                        mainHandler.post { onResult(PlayPurchaseVerificationResult.Unavailable(reason)) }
                        return@queryPurchasesAsync
                    }

                    val suspendedSubs = subsPurchases.filter { it.isSuspended }
                    if (suspendedSubs.isNotEmpty()) {
                        Log.w(
                            TAG,
                            "Suspended subscriptions excluded from active entitlements: ${suspendedSubs.flatMap { it.products }}"
                        )
                    }

                    val activeSubPurchases = subsPurchases
                        .filter { it.purchaseState == Purchase.PurchaseState.PURCHASED && !it.isSuspended }
                    activeSubPurchases.forEach { activeSub ->
                        val subSku = activeSub.products.firstOrNull()?.substringBefore(':') ?: "sub"
                        if (activeSub.purchaseToken.isNotBlank() && PlayStoreSkus.isKnownSku(subSku)) {
                            UserAccountRepository.queuePendingPlayPurchase(
                                context.applicationContext,
                                subSku,
                                activeSub.purchaseToken
                            )
                        }
                        if (!activeSub.isAcknowledged) {
                            acknowledgePurchaseWithRetry(client, activeSub.purchaseToken, subSku, retriesRemaining = 1) { ackOk ->
                                if (ackOk) syncWithRevenueCatAsync(context.applicationContext)
                            }
                        }
                    }
                    val activeSubIds = activeSubPurchases
                        .flatMap { it.products }
                        .map { it.substringBefore(':') }
                        .toSet()

                    client.queryPurchasesAsync(
                        QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build()
                    ) { inappResult, inappPurchases ->
                        if (inappResult.responseCode != BillingClient.BillingResponseCode.OK) {
                            val reason = "INAPP query failed (code=${inappResult.responseCode}: ${inappResult.debugMessage})"
                            Log.w(TAG, "verifyActivePlayPurchasesResult: $reason")
                            mainHandler.post { onResult(PlayPurchaseVerificationResult.Unavailable(reason)) }
                            return@queryPurchasesAsync
                        }

                        val appContext = context.applicationContext
                        val purchasedInapp = inappPurchases.filter { it.purchaseState == Purchase.PurchaseState.PURCHASED }

                        val unconsumedConsumables = purchasedInapp.mapNotNull { p ->
                            val prodId = p.products.firstOrNull()?.substringBefore(':') ?: ""
                            if (isConsumableSku(prodId)) p to prodId else null
                        }

                        // Acknowledge unacknowledged non-consumable lifetime passes and queue verified lifetime tokens for cloud wallet sync
                        purchasedInapp.forEach { p ->
                            val prodId = p.products.firstOrNull()?.substringBefore(':') ?: ""
                            if (!isConsumableSku(prodId)) {
                                if (isLifetimeSku(prodId) && p.purchaseToken.isNotBlank()) {
                                    UserAccountRepository.queuePendingPlayPurchase(appContext, prodId, p.purchaseToken)
                                }
                                if (!p.isAcknowledged) {
                                    acknowledgePurchaseWithRetry(client, p.purchaseToken, prodId, retriesRemaining = 1) { ackOk ->
                                        if (ackOk) syncWithRevenueCatAsync(appContext)
                                    }
                                }
                            }
                        }

                        val lifetimeIds = purchasedInapp
                            .flatMap { it.products }
                            .map { it.substringBefore(':') }
                            .filter { isLifetimeSku(it) }
                            .toSet()

                        val resolvedTier = resolveTierFromIds(
                            activeEntitlements = emptySet(),
                            activeSubscriptions = activeSubIds,
                            allPurchasedProductIds = lifetimeIds
                        ).takeIf { it.isProUnlocked }

                        if (unconsumedConsumables.isEmpty()) {
                            mainHandler.post { onResult(PlayPurchaseVerificationResult.Verified(resolvedTier)) }
                        } else {
                            val remaining = AtomicInteger(unconsumedConsumables.size)
                            unconsumedConsumables.forEach { (purchase, prodId) ->
                                client.consumeAsync(
                                    ConsumeParams.newBuilder().setPurchaseToken(purchase.purchaseToken).build()
                                ) { res, _ ->
                                    if (shouldPersistConsumablePurchase(res.responseCode)) {
                                        recordAndPersistPurchaseOnce(appContext, prodId, purchase.purchaseToken)
                                        syncWithRevenueCatAsync(appContext)
                                    }
                                    if (remaining.decrementAndGet() == 0) {
                                        mainHandler.post { onResult(PlayPurchaseVerificationResult.Verified(resolvedTier)) }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            onError = { err ->
                mainHandler.post {
                    onResult(PlayPurchaseVerificationResult.Unavailable(err))
                }
            }
        )
    }

    /**
     * Backward-compatible wrapper around [verifyActivePlayPurchasesResult].
     * Prefer [verifyActivePlayPurchasesResult] anywhere `null` would trigger `revokePro()`.
     */
    fun verifyActivePlayPurchases(
        context: Context,
        onVerifiedTier: (SubscriptionTier?) -> Unit
    ) {
        verifyActivePlayPurchasesResult(context) { result ->
            onVerifiedTier((result as? PlayPurchaseVerificationResult.Verified)?.tier)
        }
    }

    internal fun friendlyMessage(error: PurchasesError): String = when (error.code) {
        PurchasesErrorCode.PurchaseCancelledError -> "Purchase cancelled."
        PurchasesErrorCode.ProductAlreadyPurchasedError ->
            "You already own this plan or pass. Tap \"Restore Purchases\" to re-activate it."
        PurchasesErrorCode.PaymentPendingError ->
            "Payment is pending. Your items will unlock once Google Play confirms the payment."
        PurchasesErrorCode.NetworkError ->
            "Network error. Please check your connection and try again."
        PurchasesErrorCode.PurchaseNotAllowedError ->
            "Purchases aren't allowed on this device or account."
        PurchasesErrorCode.StoreProblemError ->
            "Google Play had a problem processing the purchase. Please try again."
        PurchasesErrorCode.PurchaseInvalidError -> {
            val underlying = error.underlyingErrorMessage.orEmpty()
            if (underlying.contains("signed", ignoreCase = true) ||
                underlying.contains("DEVELOPER_ERROR", ignoreCase = true)
            ) {
                "This build isn't configured for Google Play billing (install the signed build from Google Play / Internal Testing). You have not been charged."
            } else {
                "Google Play couldn't validate this purchase (${error.message}). You have not been charged."
            }
        }
        else -> "Purchase couldn't be completed (${error.message}). You have not been charged."
    }

    /**
     * Restores active annual subscriptions and lifetime passes via RevenueCat and Google Play BillingClient,
     * returning the verified [SubscriptionTier] and optional [CustomerInfo].
     */
    fun restorePurchasesWithResult(
        context: Context,
        onRestored: (SubscriptionTier, CustomerInfo?) -> Unit,
        onNoPurchaseFound: () -> Unit,
        onError: (String) -> Unit
    ) {
        val appContext = context.applicationContext

        fun handleDirectPlayRestoreResult(
            result: PlayPurchaseVerificationResult,
            fallbackErrorMessage: String? = null
        ) {
            when (result) {
                is PlayPurchaseVerificationResult.Verified -> {
                    val playTier = result.tier
                    when {
                        playTier != null && playTier.isProUnlocked -> {
                            persistRestoredTierLocally(appContext, playTier)
                            onRestored(playTier, null)
                        }
                        hasLocalPaidCreditPack(appContext) -> {
                            persistRestoredTierLocally(appContext, SubscriptionTier.FREE, hasPaidCreditPack = true)
                            onRestored(SubscriptionTier.FREE, null)
                        }
                        fallbackErrorMessage != null -> onError(fallbackErrorMessage)
                        else -> onNoPurchaseFound()
                    }
                }
                is PlayPurchaseVerificationResult.Unavailable -> {
                    onError(
                        fallbackErrorMessage
                            ?: "Couldn't verify purchases with Google Play right now. Please check your connection and try again."
                    )
                }
            }
        }

        if (ensureRevenueCatConfigured(appContext)) {
            try {
                Purchases.sharedInstance.restorePurchases(object : ReceiveCustomerInfoCallback {
                    override fun onReceived(customerInfo: CustomerInfo) {
                        val hasRcActive = customerInfo.entitlements.all.values.any { it.isActive } ||
                            customerInfo.activeSubscriptions.isNotEmpty() ||
                            customerInfo.allPurchasedProductIds.any { isLifetimeSku(it) }
                        val hasPaidNonSub = hasPaidConsumableTransaction(customerInfo)
                        val resolvedTier = resolveTierFromCustomerInfo(customerInfo)
                        if ((hasRcActive && resolvedTier.isProUnlocked) || hasPaidNonSub) {
                            persistRestoredTierLocally(
                                context = appContext,
                                tier = resolvedTier,
                                hasPaidCreditPack = if (hasPaidNonSub) true else null
                            )
                            onRestored(resolvedTier, customerInfo)
                        } else {
                            verifyActivePlayPurchasesResult(appContext) { result ->
                                handleDirectPlayRestoreResult(result)
                            }
                        }
                    }

                    override fun onError(error: PurchasesError) {
                        Log.w(TAG, "RevenueCat restore notice (${error.message}); checking Google Play directly")
                        verifyActivePlayPurchasesResult(appContext) { result ->
                            handleDirectPlayRestoreResult(result, fallbackErrorMessage = friendlyMessage(error))
                        }
                    }
                })
            } catch (e: Exception) {
                Log.w(TAG, "Restore exception: ${e.message}")
                verifyActivePlayPurchasesResult(appContext) { result ->
                    handleDirectPlayRestoreResult(
                        result,
                        fallbackErrorMessage = "Couldn't reach Google Play to restore purchases."
                    )
                }
            }
        } else if (isPlayStoreAvailable(appContext)) {
            verifyActivePlayPurchasesResult(appContext) { result ->
                handleDirectPlayRestoreResult(result)
            }
        } else {
            if (allowLocalTestUnlock) {
                val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val verified = MonetizationStore.loadVerifiedWalletState(appContext, prefs)
                val hasPaidPack = verified.hasPaidCreditPack ||
                    verified.purchasedHistory.any { isConsumableSku(it.substringBefore(':')) }
                when {
                    verified.tier.isProUnlocked -> onRestored(verified.tier, null)
                    verified.isProUnlocked -> onRestored(SubscriptionTier.ALL_CITY_LEGEND_1999, null)
                    hasPaidPack -> onRestored(SubscriptionTier.FREE, null)
                    else -> onNoPurchaseFound()
                }
            } else {
                onError("Google Play Billing isn't available on this device.")
            }
        }
    }

    /**
     * Restores active annual subscriptions and lifetime passes via RevenueCat and Google Play BillingClient.
     */
    fun restorePurchases(
        context: Context,
        onSuccess: (Boolean) -> Unit,
        onError: (String) -> Unit = {}
    ) {
        restorePurchasesWithResult(
            context = context,
            onRestored = { _, _ -> onSuccess(true) },
            onNoPurchaseFound = { onSuccess(false) },
            onError = onError
        )
    }
}
