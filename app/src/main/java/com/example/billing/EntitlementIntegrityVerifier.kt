package com.example.billing

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import com.example.model.SubscriptionTier
import com.example.model.UserWalletState
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

/**
 * Cryptographic integrity verifier for persisted wallet entitlements and token audit records.
 *
 * Uses Android Keystore (`HmacSHA256`) on real devices and falls back deterministically to a
 * package-scoped HMAC key when `AndroidKeyStore` is unavailable (e.g., Robolectric JVM unit tests).
 */
object EntitlementIntegrityVerifier {
    private const val TAG = "EntitlementIntegrity"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "graffiti_wallet_integrity_hmac_v1"
    private const val HMAC_ALGORITHM = "HmacSHA256"

    const val PREF_KEY_WALLET_HMAC = "wallet_integrity_hmac"
    const val PREF_KEY_WALLET_MIGRATED = "wallet_integrity_migrated"

    private const val MAX_LEGACY_FREE_MIGRATION_CREDITS = 3

    data class WalletIntegritySnapshot(
        val tierName: String,
        val isProSubscribedFlag: Boolean,
        val freeTokens: Int,
        val paidTopUpCredits: Int,
        val aiCredits: Int,
        val totalGenerationsUsed: Int,
        val purchasedHistoryCsv: String,
        val hasPaidCreditPack: Boolean,
        val isPlayReviewerAccess: Boolean
    ) {
        fun canonicalPayload(): String {
            return listOf(
                "v1",
                tierName,
                isProSubscribedFlag.toString(),
                freeTokens.toString(),
                paidTopUpCredits.toString(),
                aiCredits.toString(),
                totalGenerationsUsed.toString(),
                purchasedHistoryCsv,
                hasPaidCreditPack.toString(),
                isPlayReviewerAccess.toString()
            ).joinToString("|")
        }

        companion object {
            fun fromWalletState(state: UserWalletState): WalletIntegritySnapshot {
                return WalletIntegritySnapshot(
                    tierName = state.tier.name,
                    isProSubscribedFlag = state.isProUnlocked,
                    freeTokens = state.freeTokens,
                    paidTopUpCredits = state.paidTopUpCredits,
                    aiCredits = state.aiCredits,
                    totalGenerationsUsed = state.totalGenerationsUsed,
                    purchasedHistoryCsv = state.purchasedHistory.joinToString(","),
                    hasPaidCreditPack = state.hasPaidCreditPack,
                    isPlayReviewerAccess = state.isPlayReviewerAccess
                )
            }
        }
    }

    private fun getOrCreateHmacKey(context: Context): SecretKey {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
                val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
                if (existing != null) {
                    return existing
                }
                val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, ANDROID_KEYSTORE)
                keyGenerator.init(
                    KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
                        .build()
                )
                return keyGenerator.generateKey()
            } catch (_: Throwable) {
                // Fallback for JVM / Robolectric environments without AndroidKeyStore provider.
            }
        }
        val pkg = runCatching { context.applicationContext.packageName }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: "com.aistudio.graffiti.qpmkrz"
        val material = "$pkg::$KEY_ALIAS::project-graffiti-integrity-2026".toByteArray(Charsets.UTF_8)
        val keyBytes = MessageDigest.getInstance("SHA-256").digest(material)
        return SecretKeySpec(keyBytes, HMAC_ALGORITHM)
    }

    fun computePayloadHmac(context: Context, payload: String): String {
        val mac = Mac.getInstance(HMAC_ALGORITHM)
        mac.init(getOrCreateHmacKey(context))
        val bytes = mac.doFinal(payload.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun verifyPayloadHmac(context: Context, payload: String, storedHmac: String?): Boolean {
        val cleanStored = storedHmac?.trim()?.lowercase().orEmpty()
        if (cleanStored.isEmpty()) return false
        val expected = computePayloadHmac(context, payload).lowercase()
        return MessageDigest.isEqual(
            expected.toByteArray(Charsets.UTF_8),
            cleanStored.toByteArray(Charsets.UTF_8)
        )
    }

    fun computeWalletHmac(context: Context, snapshot: WalletIntegritySnapshot): String {
        return computePayloadHmac(context, snapshot.canonicalPayload())
    }

    fun verifyWalletSnapshot(
        context: Context,
        snapshot: WalletIntegritySnapshot,
        storedHmac: String?
    ): Boolean {
        return verifyPayloadHmac(context, snapshot.canonicalPayload(), storedHmac)
    }

    /**
     * Loads [UserWalletState] from [prefs] with strict HMAC-SHA256 tamper protection:
     * - If a valid HMAC matches, returns the verified wallet state.
     * - If HMAC is absent AND `!wallet_integrity_migrated` AND the stored state is strictly
     *   non-privileged (`tier == FREE`, `!isProSubscribed`, `!hasPaidCreditPack`, `!isPlayReviewerAccess`,
     *   `freeTokens == 0`, `paidTopUpCredits == 0`, `aiCredits in 0..3`, `purchasedHistory.isEmpty()`),
     *   performs a one-time v3.18.x migration (`freeTokens = aiCredits`, `wallet_integrity_migrated = true`)
     *   and seals it with HMAC.
     * - Any privileged or post-migration state without a valid HMAC is rejected as tampering and
     *   reset to `FREE` with `0` credits.
     */
    fun loadVerifiedWalletState(
        context: Context,
        prefs: SharedPreferences
    ): UserWalletState {
        val rawTierStr = prefs.getString("subscription_tier", null)
        val parsedTier = if (rawTierStr != null) {
            SubscriptionTier.fromString(rawTierStr)
        } else if (prefs.getBoolean("is_pro_subscribed", false)) {
            SubscriptionTier.ALL_CITY_LEGEND_1999
        } else {
            SubscriptionTier.FREE
        }
        val isProFlag = prefs.getBoolean("is_pro_subscribed", false)
        val freeTokens = prefs.getInt("wallet_free_tokens", 0)
        val paidTopUpCredits = prefs.getInt("wallet_paid_topup_credits", 0)
        val aiCredits = prefs.getInt("wallet_ai_credits", UserWalletState.DEFAULT_STARTER_CREDITS)
        val totalGen = prefs.getInt("wallet_total_generations_used", prefs.getInt("nano_banana_generations_used", 0))
        val customKey = prefs.getString("wallet_custom_gemini_key", "") ?: ""
        val historyStr = prefs.getString("wallet_purchased_history", "") ?: ""
        val historyList = if (historyStr.isNotEmpty()) historyStr.split(",").filter { it.isNotEmpty() } else emptyList()
        val hasPaidCreditPack = prefs.getBoolean(GraffitiBillingManager.PREF_KEY_HAS_PAID_CREDIT_PACK, false)
        val isPlayReviewerAccess = prefs.getBoolean("play_reviewer_access", false)

        val storedHmac = prefs.getString(PREF_KEY_WALLET_HMAC, null)
        val isMigrated = prefs.getBoolean(PREF_KEY_WALLET_MIGRATED, false)

        val snapshot = WalletIntegritySnapshot(
            tierName = parsedTier.name,
            isProSubscribedFlag = isProFlag,
            freeTokens = freeTokens,
            paidTopUpCredits = paidTopUpCredits,
            aiCredits = aiCredits,
            totalGenerationsUsed = totalGen,
            purchasedHistoryCsv = historyStr,
            hasPaidCreditPack = hasPaidCreditPack,
            isPlayReviewerAccess = isPlayReviewerAccess
        )

        if (verifyWalletSnapshot(context, snapshot, storedHmac)) {
            return UserWalletState(
                tier = parsedTier,
                aiCredits = aiCredits.coerceAtLeast(0),
                totalGenerationsUsed = totalGen.coerceAtLeast(0),
                customGeminiApiKey = customKey,
                purchasedHistory = historyList,
                hasPaidCreditPack = hasPaidCreditPack,
                isPlayReviewerAccess = isPlayReviewerAccess,
                freeTokens = freeTokens.coerceAtLeast(0),
                paidTopUpCredits = paidTopUpCredits.coerceAtLeast(0)
            )
        }

        val isStrictlyNonPrivilegedLegacy =
            !isMigrated &&
                storedHmac.isNullOrBlank() &&
                (rawTierStr == null || parsedTier == SubscriptionTier.FREE) &&
                !isProFlag &&
                !hasPaidCreditPack &&
                !isPlayReviewerAccess &&
                freeTokens == 0 &&
                paidTopUpCredits == 0 &&
                historyList.isEmpty() &&
                aiCredits in 0..MAX_LEGACY_FREE_MIGRATION_CREDITS

        if (isStrictlyNonPrivilegedLegacy) {
            val migratedState = UserWalletState(
                tier = SubscriptionTier.FREE,
                aiCredits = aiCredits,
                totalGenerationsUsed = totalGen.coerceAtLeast(0),
                customGeminiApiKey = customKey,
                purchasedHistory = emptyList(),
                hasPaidCreditPack = false,
                isPlayReviewerAccess = false,
                freeTokens = aiCredits,
                paidTopUpCredits = 0
            )
            saveVerifiedWalletState(context, prefs, migratedState)
            return migratedState
        }

        // Reject un-HMAC'd privileged or tampered post-migration state
        val hasAnyStoredWalletData = !storedHmac.isNullOrBlank() ||
            isMigrated ||
            rawTierStr != null ||
            isProFlag ||
            hasPaidCreditPack ||
            isPlayReviewerAccess ||
            freeTokens != 0 ||
            paidTopUpCredits != 0 ||
            aiCredits != 0 ||
            historyList.isNotEmpty()
        if (hasAnyStoredWalletData) {
            Log.w(
                TAG,
                "Tampered or unverified wallet state detected (migrated=$isMigrated, tier=$parsedTier, credits=$aiCredits); resetting to FREE."
            )
        }
        val resetState = UserWalletState(customGeminiApiKey = customKey)
        saveVerifiedWalletState(context, prefs, resetState)
        return resetState
    }

    fun saveVerifiedWalletState(
        context: Context,
        prefs: SharedPreferences,
        state: UserWalletState
    ) {
        val sanitized = state.copy(
            aiCredits = state.aiCredits.coerceAtLeast(0),
            totalGenerationsUsed = state.totalGenerationsUsed.coerceAtLeast(0),
            freeTokens = state.freeTokens.coerceAtLeast(0),
            paidTopUpCredits = state.paidTopUpCredits.coerceAtLeast(0)
        )
        val snapshot = WalletIntegritySnapshot.fromWalletState(sanitized)
        val hmac = computeWalletHmac(context, snapshot)
        prefs.edit()
            .putString("subscription_tier", sanitized.tier.name)
            .putBoolean("is_pro_subscribed", sanitized.isProUnlocked)
            .putInt("wallet_free_tokens", sanitized.freeTokens)
            .putInt("wallet_paid_topup_credits", sanitized.paidTopUpCredits)
            .putInt("wallet_ai_credits", sanitized.aiCredits)
            .putInt("wallet_total_generations_used", sanitized.totalGenerationsUsed)
            .putString("wallet_custom_gemini_key", sanitized.customGeminiApiKey)
            .putString("wallet_purchased_history", snapshot.purchasedHistoryCsv)
            .putBoolean(GraffitiBillingManager.PREF_KEY_HAS_PAID_CREDIT_PACK, sanitized.hasPaidCreditPack)
            .putBoolean("play_reviewer_access", sanitized.isPlayReviewerAccess)
            .putBoolean(PREF_KEY_WALLET_MIGRATED, true)
            .putString(PREF_KEY_WALLET_HMAC, hmac)
            .apply()
    }

    /**
     * Test helper for sealing a legitimate [UserWalletState] into `graffiti_creator_prefs` with
     * a valid HMAC-SHA256 signature.
     */
    fun sealWalletStateForTest(
        context: Context,
        wallet: UserWalletState,
        prefsName: String = GraffitiBillingManager.PREFS_NAME
    ) {
        val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        saveVerifiedWalletState(context, prefs, wallet)
    }
}
