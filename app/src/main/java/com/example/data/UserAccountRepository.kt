package com.example.data

import android.content.Context
import android.util.Log
import com.example.BuildConfig
import com.example.auth.AuthManager
import com.example.billing.EntitlementIntegrityVerifier
import com.example.billing.GraffitiBillingManager
import com.example.model.MonetizationStore
import com.example.model.SubscriptionTier
import com.example.model.UserWalletState
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import com.google.firebase.functions.FirebaseFunctions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

data class UserProfile(
    val uid: String,
    val displayName: String,
    val email: String = "",
    val authProvider: String = "unknown",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    fun toFirestoreMap(): Map<String, Any> = linkedMapOf(
        "uid" to uid,
        "displayName" to displayName,
        "email" to email,
        "authProvider" to authProvider,
        "createdAt" to createdAt,
        "updatedAt" to updatedAt
    )

    companion object {
        fun fromMap(uid: String, data: Map<String, Any?>?): UserProfile? {
            if (data == null) return null
            val name = (data["displayName"] as? String)?.trim().orEmpty()
            if (name.isEmpty()) return null
            val created = (data["createdAt"] as? Number)?.toLong()?.takeIf { it > 0L }
                ?: System.currentTimeMillis()
            val updated = (data["updatedAt"] as? Number)?.toLong()?.coerceAtLeast(created)
                ?: created
            val provider = (data["authProvider"] as? String)
                ?.takeIf { it in setOf("google", "password", "unknown") }
                ?: "unknown"
            return UserProfile(
                uid = (data["uid"] as? String)?.takeIf { it.isNotBlank() } ?: uid,
                displayName = name.take(AuthManager.MAX_DISPLAY_NAME_LENGTH),
                email = (data["email"] as? String)?.take(160).orEmpty(),
                authProvider = provider,
                createdAt = created,
                updatedAt = updated
            )
        }
    }
}

data class CloudWalletSnapshot(
    val uid: String,
    val tier: SubscriptionTier,
    val freeTokens: Int,
    val paidTopUpCredits: Int,
    val aiCredits: Int,
    val isAdFree: Boolean,
    val hasActivePaidAccess: Boolean,
    val rewardedDay: String = "",
    val rewardedCountToday: Int = 0,
    val updatedAt: Long = System.currentTimeMillis()
) {
    fun toWalletState(preservingFrom: UserWalletState = UserWalletState()): UserWalletState {
        return preservingFrom.copy(
            tier = tier,
            freeTokens = freeTokens.coerceAtLeast(0),
            paidTopUpCredits = paidTopUpCredits.coerceAtLeast(0),
            aiCredits = aiCredits.coerceAtLeast(0),
            hasPaidCreditPack = isAdFree && !tier.isProUnlocked || paidTopUpCredits > 0 || preservingFrom.hasPaidCreditPack
        )
    }

    companion object {
        fun fromMap(uid: String, data: Map<String, Any?>?): CloudWalletSnapshot? {
            if (data == null) return null
            val tier = SubscriptionTier.fromString(data["tier"] as? String)
            val freeTokens = (data["freeTokens"] as? Number)?.toInt()?.coerceAtLeast(0) ?: 0
            val paidTopUpCredits = (data["paidTopUpCredits"] as? Number)?.toInt()?.coerceAtLeast(0) ?: 0
            val aiCredits = (data["aiCredits"] as? Number)?.toInt()?.coerceAtLeast(0) ?: 0
            val isAdFree = (data["isAdFree"] as? Boolean) ?: (tier.isProUnlocked || paidTopUpCredits > 0)
            val hasActivePaid = (data["hasActivePaidAccess"] as? Boolean) ?: (tier.isProUnlocked || paidTopUpCredits > 0)
            val rewardedDay = (data["rewardedDay"] as? String).orEmpty()
            val rewardedCountToday = (data["rewardedCountToday"] as? Number)?.toInt()?.coerceAtLeast(0) ?: 0
            val updatedAt = (data["updatedAt"] as? Number)?.toLong() ?: System.currentTimeMillis()
            return CloudWalletSnapshot(
                uid = (data["uid"] as? String)?.takeIf { it.isNotBlank() } ?: uid,
                tier = tier,
                freeTokens = freeTokens,
                paidTopUpCredits = paidTopUpCredits,
                aiCredits = aiCredits,
                isAdFree = isAdFree,
                hasActivePaidAccess = hasActivePaid,
                rewardedDay = rewardedDay,
                rewardedCountToday = rewardedCountToday,
                updatedAt = updatedAt
            )
        }
    }
}

data class PendingPlayPurchase(
    val skuId: String,
    val purchaseToken: String,
    val recordedAt: Long = System.currentTimeMillis()
)

fun interface CloudFunctionsTransport {
    suspend fun call(functionName: String, payload: Map<String, Any>): Result<Map<String, Any?>?>
}

interface CloudProfileStore {
    suspend fun fetchProfile(uid: String): Result<UserProfile?>
    suspend fun saveProfile(profile: UserProfile): Result<UserProfile>
    suspend fun deleteProfile(uid: String): Result<Unit>
}

fun interface CloudWalletFetcher {
    suspend fun fetchWallet(uid: String): Result<CloudWalletSnapshot?>
}

/**
 * Coordinates Firebase Artist Profiles (`users/{uid}/profile/info`), server-authoritative
 * Firestore Wallets (`users/{uid}/wallet/state`), Cloud Functions (`verifyPlayPurchase`,
 * `recordRewardedAdToken`, `consumeSprayCanToken`), and per-account HMAC-sealed local wallet caching
 * so a user's display name, subscription tier, and spray-can token balance survive sign-out,
 * sign-in, reinstalls, and device switches.
 */
object UserAccountRepository {
    private const val TAG = "UserAccountRepo"
    private const val PREFS_ACCOUNT = "graffiti_account_sync_prefs"
    private const val PREF_KEY_ACTIVE_UID = "active_wallet_uid"
    private const val PREF_KEY_PENDING_PURCHASES = "pending_play_purchases_json"
    private const val PREF_KEY_PENDING_PURCHASES_HMAC = "pending_play_purchases_hmac"
    private const val PREF_KEY_CACHED_PROFILE_PREFIX = "cached_profile_"
    private const val PREF_KEY_USER_WALLET_PREFIX = "user_wallet_prefs_"
    private const val MAX_PENDING_PURCHASES = 30

    private val queueLock = Any()

    @Volatile
    var functionsTransportOverrideForTest: CloudFunctionsTransport? = null

    @Volatile
    var walletFetcherOverrideForTest: CloudWalletFetcher? = null

    @Volatile
    var profileStoreOverrideForTest: CloudProfileStore? = null

    fun computeObfuscatedAccountId(uid: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("graffiti_uid_v1:$uid".toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(48)
    }

    private fun tierRank(tier: SubscriptionTier): Int = when (tier) {
        SubscriptionTier.FREE -> 0
        SubscriptionTier.STREET_KING_ANNUAL -> 1
        SubscriptionTier.PACKOUT_PRO -> 2
        SubscriptionTier.STREET_KING_999 -> 3
        SubscriptionTier.ALL_CITY_LEGEND_ANNUAL -> 4
        SubscriptionTier.ALL_CITY_LEGEND_1999 -> 5
        SubscriptionTier.PRO_PLUS -> 6
    }

    fun selectHigherTier(a: SubscriptionTier, b: SubscriptionTier): SubscriptionTier {
        return if (tierRank(a) >= tierRank(b)) a else b
    }

    /**
     * Reconciles a cloud wallet snapshot from Firestore (`users/{uid}/wallet/state`) with an optional
     * local wallet for the SAME user (preserving API key and Play Reviewer flag, while preferring
     * authoritative server balances once the cloud wallet has been populated).
     */
    fun mergeCloudWalletWithLocal(
        cloud: CloudWalletSnapshot?,
        localForSameUser: UserWalletState,
        verifiedPlayTier: SubscriptionTier? = null
    ): UserWalletState {
        val base = if (cloud != null) {
            val cloudHasState = cloud.tier.isProUnlocked ||
                cloud.aiCredits > 0 ||
                cloud.freeTokens > 0 ||
                cloud.paidTopUpCredits > 0 ||
                cloud.isAdFree
            if (cloudHasState) {
                UserWalletState(
                    tier = selectHigherTier(cloud.tier, verifiedPlayTier ?: SubscriptionTier.FREE),
                    aiCredits = cloud.aiCredits,
                    totalGenerationsUsed = localForSameUser.totalGenerationsUsed,
                    customGeminiApiKey = localForSameUser.customGeminiApiKey,
                    purchasedHistory = localForSameUser.purchasedHistory,
                    hasPaidCreditPack = cloud.isAdFree && !cloud.tier.isProUnlocked ||
                        cloud.paidTopUpCredits > 0 ||
                        localForSameUser.hasPaidCreditPack,
                    isPlayReviewerAccess = localForSameUser.isPlayReviewerAccess,
                    freeTokens = cloud.freeTokens,
                    paidTopUpCredits = cloud.paidTopUpCredits
                )
            } else {
                // Cloud wallet exists with 0/FREE (e.g., all credits consumed on another device)
                // Respect server zero balance unless Play confirms an active subscription/lifetime tier
                localForSameUser.copy(
                    tier = selectHigherTier(cloud.tier, verifiedPlayTier ?: SubscriptionTier.FREE),
                    freeTokens = cloud.freeTokens,
                    paidTopUpCredits = cloud.paidTopUpCredits,
                    aiCredits = cloud.aiCredits,
                    hasPaidCreditPack = cloud.isAdFree && !cloud.tier.isProUnlocked || localForSameUser.hasPaidCreditPack
                )
            }
        } else {
            val resolvedTier = if (verifiedPlayTier != null && verifiedPlayTier.isProUnlocked) {
                selectHigherTier(localForSameUser.tier, verifiedPlayTier)
            } else {
                localForSameUser.tier
            }
            localForSameUser.copy(tier = resolvedTier)
        }
        return base
    }

    // =========================================================================
    // Per-Account Local Wallet & Profile Cache
    // =========================================================================

    fun getLastActiveWalletUid(context: Context): String? {
        return context.applicationContext
            .getSharedPreferences(PREFS_ACCOUNT, Context.MODE_PRIVATE)
            .getString(PREF_KEY_ACTIVE_UID, null)
            ?.takeIf { it.isNotBlank() }
    }

    fun setLastActiveWalletUid(context: Context, uid: String?) {
        val editor = context.applicationContext
            .getSharedPreferences(PREFS_ACCOUNT, Context.MODE_PRIVATE)
            .edit()
        if (uid.isNullOrBlank()) {
            editor.remove(PREF_KEY_ACTIVE_UID)
        } else {
            editor.putString(PREF_KEY_ACTIVE_UID, uid)
        }
        editor.apply()
    }

    private fun userWalletPrefsName(uid: String): String {
        val hash = computeObfuscatedAccountId(uid).take(16)
        return "$PREF_KEY_USER_WALLET_PREFIX$hash"
    }

    fun saveUserScopedWalletCache(context: Context, uid: String, wallet: UserWalletState) {
        if (uid.isBlank()) return
        val prefs = context.applicationContext.getSharedPreferences(userWalletPrefsName(uid), Context.MODE_PRIVATE)
        MonetizationStore.saveVerifiedWalletState(context.applicationContext, prefs, wallet)
    }

    fun loadUserScopedWalletCache(context: Context, uid: String): UserWalletState {
        if (uid.isBlank()) return UserWalletState()
        val prefs = context.applicationContext.getSharedPreferences(userWalletPrefsName(uid), Context.MODE_PRIVATE)
        return MonetizationStore.loadVerifiedWalletState(context.applicationContext, prefs)
    }

    fun cacheProfileLocally(context: Context, profile: UserProfile) {
        val obj = JSONObject().apply {
            put("uid", profile.uid)
            put("displayName", profile.displayName)
            put("email", profile.email)
            put("authProvider", profile.authProvider)
            put("createdAt", profile.createdAt)
            put("updatedAt", profile.updatedAt)
        }
        context.applicationContext
            .getSharedPreferences(PREFS_ACCOUNT, Context.MODE_PRIVATE)
            .edit()
            .putString("$PREF_KEY_CACHED_PROFILE_PREFIX${profile.uid}", obj.toString())
            .apply()
    }

    fun loadCachedProfileLocally(context: Context, uid: String): UserProfile? {
        if (uid.isBlank()) return null
        val raw = context.applicationContext
            .getSharedPreferences(PREFS_ACCOUNT, Context.MODE_PRIVATE)
            .getString("$PREF_KEY_CACHED_PROFILE_PREFIX$uid", null)
            ?: return null
        return runCatching {
            val obj = JSONObject(raw)
            UserProfile(
                uid = obj.getString("uid"),
                displayName = obj.getString("displayName"),
                email = obj.optString("email", ""),
                authProvider = obj.optString("authProvider", "unknown"),
                createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
                updatedAt = obj.optLong("updatedAt", System.currentTimeMillis())
            )
        }.getOrNull()
    }

    // =========================================================================
    // Pending Purchase Verification Queue (HMAC-sealed)
    // =========================================================================

    fun queuePendingPlayPurchase(context: Context, skuId: String, purchaseToken: String) {
        val cleanSku = skuId.substringBefore(':').trim()
        val cleanToken = purchaseToken.trim()
        if (cleanSku.isEmpty() || cleanToken.isEmpty()) return
        val appContext = context.applicationContext
        synchronized(queueLock) {
            val existing = loadPendingPlayPurchasesLocked(appContext)
                .filterNot { it.purchaseToken == cleanToken }
            val updated = (existing + PendingPlayPurchase(cleanSku, cleanToken)).takeLast(MAX_PENDING_PURCHASES)
            savePendingPlayPurchasesLocked(appContext, updated)
        }
    }

    fun getPendingPlayPurchases(context: Context): List<PendingPlayPurchase> {
        synchronized(queueLock) {
            return loadPendingPlayPurchasesLocked(context.applicationContext)
        }
    }

    private fun removePendingPlayPurchase(context: Context, purchaseToken: String) {
        val appContext = context.applicationContext
        synchronized(queueLock) {
            val existing = loadPendingPlayPurchasesLocked(appContext)
            val updated = existing.filterNot { it.purchaseToken == purchaseToken }
            savePendingPlayPurchasesLocked(appContext, updated)
        }
    }

    private fun loadPendingPlayPurchasesLocked(context: Context): List<PendingPlayPurchase> {
        val prefs = context.getSharedPreferences(PREFS_ACCOUNT, Context.MODE_PRIVATE)
        val raw = prefs.getString(PREF_KEY_PENDING_PURCHASES, null) ?: return emptyList()
        val hmac = prefs.getString(PREF_KEY_PENDING_PURCHASES_HMAC, null)
        if (!EntitlementIntegrityVerifier.verifyPayloadHmac(context, raw, hmac)) {
            prefs.edit()
                .remove(PREF_KEY_PENDING_PURCHASES)
                .remove(PREF_KEY_PENDING_PURCHASES_HMAC)
                .apply()
            return emptyList()
        }
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val sku = item.optString("skuId", "").trim()
                    val token = item.optString("purchaseToken", "").trim()
                    if (sku.isNotEmpty() && token.isNotEmpty()) {
                        add(PendingPlayPurchase(sku, token, item.optLong("recordedAt", System.currentTimeMillis())))
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun savePendingPlayPurchasesLocked(context: Context, list: List<PendingPlayPurchase>) {
        val arr = JSONArray()
        for (item in list) {
            arr.put(
                JSONObject().apply {
                    put("skuId", item.skuId)
                    put("purchaseToken", item.purchaseToken)
                    put("recordedAt", item.recordedAt)
                }
            )
        }
        val raw = arr.toString()
        val hmac = EntitlementIntegrityVerifier.computePayloadHmac(context, raw)
        context.getSharedPreferences(PREFS_ACCOUNT, Context.MODE_PRIVATE)
            .edit()
            .putString(PREF_KEY_PENDING_PURCHASES, raw)
            .putString(PREF_KEY_PENDING_PURCHASES_HMAC, hmac)
            .apply()
    }

    // =========================================================================
    // Firestore Profile Operations (`users/{uid}/profile/info`)
    // =========================================================================

    suspend fun loadOrCreateProfile(
        context: Context,
        user: FirebaseUser,
        preferredDisplayName: String? = null,
        firestore: FirebaseFirestore? = GraffitiRepository.getFirestore(context)
    ): Result<UserProfile> = withContext(Dispatchers.IO) {
        val uid = user.uid
        val now = System.currentTimeMillis()
        val authProvider = AuthManager.resolveAuthProvider(user)
        val existingResult = fetchProfile(context, uid, firestore)
        val existing = existingResult.getOrNull()

        val resolvedName = preferredDisplayName?.trim()?.takeIf { it.isNotEmpty() }
            ?: existing?.displayName?.takeIf { it.isNotBlank() }
            ?: AuthManager.normalizeDisplayName(user.displayName.orEmpty(), user.email)

        val profileToSave = if (existing != null) {
            existing.copy(
                displayName = resolvedName.take(AuthManager.MAX_DISPLAY_NAME_LENGTH),
                email = (user.email ?: existing.email).take(160),
                authProvider = if (authProvider != "unknown") authProvider else existing.authProvider,
                updatedAt = maxOf(now, existing.createdAt)
            )
        } else {
            UserProfile(
                uid = uid,
                displayName = resolvedName.take(AuthManager.MAX_DISPLAY_NAME_LENGTH),
                email = user.email.orEmpty().take(160),
                authProvider = authProvider,
                createdAt = now,
                updatedAt = now
            )
        }

        val saveRes = saveProfile(context, profileToSave, firestore)
        if (saveRes.isSuccess) {
            saveRes
        } else {
            cacheProfileLocally(context, profileToSave)
            Result.success(profileToSave)
        }
    }

    suspend fun fetchProfile(
        context: Context,
        uid: String,
        firestore: FirebaseFirestore? = GraffitiRepository.getFirestore(context)
    ): Result<UserProfile?> = withContext(Dispatchers.IO) {
        profileStoreOverrideForTest?.let { return@withContext it.fetchProfile(uid) }
        val db = firestore ?: return@withContext Result.success(loadCachedProfileLocally(context, uid))
        try {
            val snap = db.collection("users")
                .document(uid)
                .collection("profile")
                .document("info")
                .get()
                .await()
            val profile = if (snap.exists()) UserProfile.fromMap(uid, snap.data) else null
            if (profile != null) {
                cacheProfileLocally(context, profile)
            }
            Result.success(profile)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed to fetch profile for $uid: ${e.message}")
            Result.success(loadCachedProfileLocally(context, uid))
        }
    }

    suspend fun saveProfile(
        context: Context,
        profile: UserProfile,
        firestore: FirebaseFirestore? = GraffitiRepository.getFirestore(context)
    ): Result<UserProfile> = withContext(Dispatchers.IO) {
        val sanitized = profile.copy(
            displayName = AuthManager.normalizeDisplayName(profile.displayName, profile.email),
            email = profile.email.trim().take(160),
            updatedAt = maxOf(profile.updatedAt, profile.createdAt)
        )
        cacheProfileLocally(context, sanitized)
        profileStoreOverrideForTest?.let { return@withContext it.saveProfile(sanitized) }
        val db = firestore ?: return@withContext Result.failure(IllegalStateException("Firestore unavailable"))
        try {
            db.collection("users")
                .document(sanitized.uid)
                .collection("profile")
                .document("info")
                .set(sanitized.toFirestoreMap())
                .await()
            Result.success(sanitized)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed to save profile for ${sanitized.uid}: ${e.message}")
            Result.failure(e)
        }
    }

    suspend fun deleteProfile(
        context: Context,
        uid: String,
        firestore: FirebaseFirestore? = GraffitiRepository.getFirestore(context)
    ): Result<Unit> = withContext(Dispatchers.IO) {
        context.applicationContext
            .getSharedPreferences(PREFS_ACCOUNT, Context.MODE_PRIVATE)
            .edit()
            .remove("$PREF_KEY_CACHED_PROFILE_PREFIX$uid")
            .apply()
        profileStoreOverrideForTest?.let { return@withContext it.deleteProfile(uid) }
        val db = firestore ?: return@withContext Result.success(Unit)
        try {
            db.collection("users")
                .document(uid)
                .collection("profile")
                .document("info")
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Profile delete notice for $uid: ${e.message}")
            Result.success(Unit)
        }
    }

    // =========================================================================
    // Firestore Wallet Read (`users/{uid}/wallet/state`)
    // =========================================================================

    suspend fun fetchCloudWallet(
        context: Context,
        uid: String,
        firestore: FirebaseFirestore? = GraffitiRepository.getFirestore(context)
    ): Result<CloudWalletSnapshot?> = withContext(Dispatchers.IO) {
        walletFetcherOverrideForTest?.let { return@withContext it.fetchWallet(uid) }
        val db = firestore ?: return@withContext Result.failure(IllegalStateException("Firestore unavailable"))
        try {
            val docRef = db.collection("users")
                .document(uid)
                .collection("wallet")
                .document("state")
            val snap = try {
                docRef.get(Source.SERVER).await()
            } catch (_: Exception) {
                docRef.get().await()
            }
            if (!snap.exists()) {
                Result.success(null)
            } else {
                Result.success(CloudWalletSnapshot.fromMap(uid, snap.data))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed to fetch cloud wallet for $uid: ${e.message}")
            Result.failure(e)
        }
    }

    // =========================================================================
    // Backend API Calls (Render primary -> Firebase Cloud Functions fallback)
    // =========================================================================

    private suspend fun callCallableFunction(
        functionName: String,
        payload: Map<String, Any>
    ): Result<Map<String, Any?>?> = withContext(Dispatchers.IO) {
        functionsTransportOverrideForTest?.let {
            return@withContext it.call(functionName, payload)
        }
        if (RenderBackendClient.isConfigured() && RenderBackendClient.resolveEndpointPath(functionName) != null) {
            val renderResult = RenderBackendClient.call(functionName, payload)
            if (renderResult.isSuccess) {
                return@withContext renderResult
            }
            Log.w(
                TAG,
                "Render API '$functionName' failed: ${renderResult.exceptionOrNull()?.message}"
            )
            return@withContext renderResult
        }
        try {
            val callable = FirebaseFunctions.getInstance().getHttpsCallable(functionName)
            val result = callable.call(payload).await()
            @Suppress("UNCHECKED_CAST")
            val dataMap = result.getData() as? Map<String, Any?>
            Result.success(dataMap)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Cloud Function '$functionName' call failed: ${e.message}")
            Result.failure(e)
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun extractWalletFromFunctionResponse(
        uid: String,
        data: Map<String, Any?>?
    ): CloudWalletSnapshot? {
        val walletMap = data?.get("wallet") as? Map<String, Any?> ?: return null
        return CloudWalletSnapshot.fromMap(uid, walletMap)
    }

    /**
     * Submits a verified Google Play purchase token to the `verifyPlayPurchase` Cloud Function
     * so `users/{uid}/wallet/state` and `users/{uid}/purchases/{tokenHash}` are persisted in Firebase.
     * If signed out or offline, queues the purchase token locally so it syncs on next sign-in.
     */
    suspend fun syncVerifiedPlayPurchaseToCloud(
        context: Context,
        skuId: String,
        purchaseToken: String,
        uid: String? = AuthManager.currentUser?.uid
    ): Result<CloudWalletSnapshot?> = withContext(Dispatchers.IO) {
        val cleanSku = skuId.substringBefore(':').trim()
        val cleanToken = purchaseToken.trim()
        if (cleanSku.isEmpty() || cleanToken.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Missing skuId or purchaseToken"))
        }
        val cleanUid = uid?.trim().orEmpty()
        if (cleanUid.isEmpty()) {
            queuePendingPlayPurchase(context, cleanSku, cleanToken)
            return@withContext Result.success(null)
        }

        val payload = linkedMapOf<String, Any>(
            "skuId" to cleanSku,
            "purchaseToken" to cleanToken,
            "packageName" to context.applicationContext.packageName,
            "appVersionCode" to BuildConfig.VERSION_CODE
        )
        val res = callCallableFunction("verifyPlayPurchase", payload)
        res.fold(
            onSuccess = { data ->
                removePendingPlayPurchase(context, cleanToken)
                Result.success(extractWalletFromFunctionResponse(cleanUid, data))
            },
            onFailure = { err ->
                queuePendingPlayPurchase(context, cleanSku, cleanToken)
                Result.failure(err)
            }
        )
    }

    suspend fun flushPendingPlayPurchases(
        context: Context,
        uid: String
    ): CloudWalletSnapshot? = withContext(Dispatchers.IO) {
        if (uid.isBlank()) return@withContext null
        val pending = getPendingPlayPurchases(context)
        var latestWallet: CloudWalletSnapshot? = null
        for (item in pending) {
            val res = syncVerifiedPlayPurchaseToCloud(
                context = context,
                skuId = item.skuId,
                purchaseToken = item.purchaseToken,
                uid = uid
            )
            res.getOrNull()?.let { latestWallet = it }
        }
        latestWallet
    }

    suspend fun syncRewardedAdTokenToCloud(
        uid: String?,
        eventId: String,
        adUnitId: String,
        publisherId: String = TokenMonitoringService.DEFAULT_PUBLISHER_ID
    ): Result<CloudWalletSnapshot?> = withContext(Dispatchers.IO) {
        val cleanUid = uid?.trim().orEmpty()
        if (cleanUid.isEmpty()) return@withContext Result.success(null)
        val payload = linkedMapOf<String, Any>(
            "eventId" to eventId,
            "adUnitId" to adUnitId,
            "publisherId" to publisherId,
            "appVersionCode" to BuildConfig.VERSION_CODE
        )
        callCallableFunction("recordRewardedAdToken", payload).map { data ->
            extractWalletFromFunctionResponse(cleanUid, data)
        }
    }

    suspend fun syncTokenConsumptionToCloud(
        uid: String?,
        eventId: String,
        source: String = "nano_banana_ai"
    ): Result<CloudWalletSnapshot?> = withContext(Dispatchers.IO) {
        val cleanUid = uid?.trim().orEmpty()
        if (cleanUid.isEmpty()) return@withContext Result.success(null)
        val payload = linkedMapOf<String, Any>(
            "eventId" to eventId,
            "source" to source,
            "appVersionCode" to BuildConfig.VERSION_CODE
        )
        callCallableFunction("consumeSprayCanToken", payload).map { data ->
            extractWalletFromFunctionResponse(cleanUid, data)
        }
    }

    fun resetForTest(context: Context) {
        synchronized(queueLock) {
            functionsTransportOverrideForTest = null
            walletFetcherOverrideForTest = null
            profileStoreOverrideForTest = null
            RenderBackendClient.resetForTest()
            context.applicationContext
                .getSharedPreferences(PREFS_ACCOUNT, Context.MODE_PRIVATE)
                .edit()
                .clear()
                .commit()
        }
    }
}
