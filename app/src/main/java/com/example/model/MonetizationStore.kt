package com.example.model

import android.content.Context
import android.content.SharedPreferences
import com.example.billing.EntitlementIntegrityVerifier
import java.security.MessageDigest
import java.util.Locale

/**
 * Annual Recurring Subscriptions and One-Time Lifetime Passes for Project Graffiti.
 */
enum class SubscriptionTier(
    val skuId: String,
    val entitlementId: String,
    val displayName: String,
    val isLifetime: Boolean,
    val isAnnual: Boolean = false
) {
    FREE("none", "none", "Sketchbook (Free)", isLifetime = false, isAnnual = false),
    STREET_KING_ANNUAL("annual_street_king_499", "annual_street_king_499", "Street King Annual", isLifetime = false, isAnnual = true),
    ALL_CITY_LEGEND_ANNUAL("annual_all_city_legend_999", "annual_all_city_legend_999", "All-City Legend Annual", isLifetime = false, isAnnual = true),
    ALL_CITY_LEGEND_1999("lifetime_all_city_legend_2199", "lifetime_all_city_legend_2199", "All-City Legend Pass", isLifetime = true, isAnnual = false),

    // Backward compatibility aliases for previous builds
    STREET_KING_999("lifetime_street_king_999", "lifetime_street_king_999", "Street King Pass", isLifetime = true, isAnnual = false),
    PACKOUT_PRO("graffiti_packout_pro", "graffiti_packout_pro", "Packout Pro", isLifetime = true, isAnnual = false),
    PRO_PLUS("graffiti_pro_plus", "graffiti_pro_plus", "Pro Plus", isLifetime = true, isAnnual = false);

    val productId: String get() = skuId

    val isProUnlocked: Boolean
        get() = this != FREE

    val isLegend: Boolean
        get() = this == ALL_CITY_LEGEND_1999 || this == ALL_CITY_LEGEND_ANNUAL || this == PRO_PLUS

    companion object {
        const val PACKOUT_PRO_MAX_BLACKBOOK_ITEMS = 3
        const val PACKOUT_PRO_MAX_NANO_BANANA_GENERATIONS = 5

        fun fromString(value: String?): SubscriptionTier {
            if (value == null) return FREE
            val clean = value.substringBefore(':')
            if (clean.equals("lifetime_all_city_legend_1999", ignoreCase = true) ||
                clean.equals("all_city_legend_2199", ignoreCase = true)
            ) {
                return ALL_CITY_LEGEND_1999
            }
            return entries.firstOrNull {
                it.name.equals(clean, ignoreCase = true) ||
                it.skuId.equals(clean, ignoreCase = true) ||
                it.entitlementId.equals(clean, ignoreCase = true)
            } ?: FREE
        }
    }
}

/**
 * SKU Configuration matching Google Play Store Subscriptions & In-App Products.
 */
data class SKUConfig(
    val skuId: String,
    val title: String,
    val subtitle: String,
    val priceDisplay: String,
    val priceCents: Int,
    val creditsGranted: Int,
    val isLifetimeUnlock: Boolean,
    val badge: String? = null,
    val features: List<String>,
    val isSubscription: Boolean = false,
    val billingPeriodLabel: String = if (isSubscription) "per year • Cancel anytime" else "One-time • No monthly fee"
)

object PlayStoreSkus {
    // ---- Annual Recurring Subscriptions (Low-Friction Acquisition + Protected Recurring Margin) ----
    val ANNUAL_STREET_KING = SKUConfig(
        skuId = "annual_street_king_499",
        title = "Street King Annual",
        subtitle = "Full Studio Access + 25 AI Syntheses / Year",
        priceDisplay = "$4.99",
        priceCents = 499,
        creditsGranted = 25,
        isLifetimeUnlock = false,
        isSubscription = true,
        badge = "LOWEST ENTRY • $0.42/MO",
        features = listOf(
            "100% of Freehand & Wildstyle Studio unlocked all year + Ad-Free",
            "All Pro Caps (Fat Cap, Flare Cap, Drip Mop, Chisel)",
            "All Stencils & Mascots (Cyber Mech, Bulldog, Alley Rat)",
            "25 Nano Banana 2.1 AI Credits granted every year",
            "HD Image & Printable Poster PDF (No Watermark)",
            "Unlock Bring-Your-Own-Key (BYOK) Unlimited AI mode"
        )
    )

    val ANNUAL_ALL_CITY_LEGEND = SKUConfig(
        skuId = "annual_all_city_legend_999",
        title = "All-City Legend Annual",
        subtitle = "Ultimate Ad-Free Studio + 55 AI Syntheses / Year",
        priceDisplay = "$9.99",
        priceCents = 999,
        creditsGranted = 55,
        isLifetimeUnlock = false,
        isSubscription = true,
        badge = "MOST POPULAR • $0.83/MO (SAVE 55%)",
        features = listOf(
            "Everything in Street King + 100% Ad-Free Experience",
            "55 Nano Banana 2.1 AI Credits granted every renewal year",
            "All Concept Walls & Blueprint Mixer (NYC, L.A., Biomech)",
            "8K Wildstyle Prompt Synthesizer & Priority Rendering",
            "Commercial Merchandise & Print-Ready Poster Rights",
            "Unlock Bring-Your-Own-Key (BYOK) Unlimited AI mode"
        )
    )

    // ---- Legacy Street King Lifetime (Kept strictly for backward-compatible restores & wallet tests) ----
    val LIFETIME_STREET_KING = SKUConfig(
        skuId = "lifetime_street_king_999",
        title = "Street King Pass",
        subtitle = "Lifetime Studio Unlock + 75 AI Syntheses",
        priceDisplay = "$9.99",
        priceCents = 999,
        creditsGranted = 75,
        isLifetimeUnlock = true,
        isSubscription = false,
        features = listOf(
            "Unlimited Freehand & Wildstyle Studio forever",
            "All Pro Caps (Fat Cap, Flare Cap, Drip Mop, Chisel)",
            "All Stencils & Mascots (Cyber Mech, Bulldog, Alley Rat)",
            "75 Nano Banana 2.1 AI Street Art Credits included",
            "HD Image & Printable Poster PDF (No Watermark)",
            "Unlock Bring-Your-Own-Key (BYOK) Unlimited AI mode"
        )
    )

    // ---- Single Active One-Time Lifetime Pass ($21.99 Ultimate Tier) ----
    val LIFETIME_ALL_CITY_LEGEND = SKUConfig(
        skuId = "lifetime_all_city_legend_2199",
        title = "All-City Legend Pass",
        subtitle = "Ultimate Lifetime Studio + 100 AI Syntheses",
        priceDisplay = "$21.99",
        priceCents = 2199,
        creditsGranted = 100,
        isLifetimeUnlock = true,
        isSubscription = false,
        badge = "ULTIMATE LIFETIME • PAY ONCE",
        features = listOf(
            "100% of Freehand & Wildstyle Studio unlocked forever + Ad-Free",
            "All Pro Caps, Stencils & Mascots (Cyber Mech, Bulldog, Alley Rat)",
            "100 Nano Banana 2.1 AI Street Art Credits included",
            "All Concept Walls & Blueprint Mixer (NYC, L.A., Biomech)",
            "Commercial Merchandise & Print-Ready Poster PDF Rights",
            "Unlock Bring-Your-Own-Key (BYOK) Unlimited AI mode"
        )
    )

    // ---- Consumable AI Spray Can Refills (Profitable Margin Repeat Top-Ups) ----
    val REFILL_15 = SKUConfig(
        skuId = "credits_refill_15_299",
        title = "Starter AI Spray Pack",
        subtitle = "+15 Nano Banana 2.1 Generations",
        priceDisplay = "$2.99",
        priceCents = 299,
        creditsGranted = 15,
        isLifetimeUnlock = false,
        isSubscription = false,
        billingPeriodLabel = "Instant top-up",
        features = listOf(
            "+15 Instant Nano Banana 2.1 Credits",
            "Credits never expire"
        )
    )

    val REFILL_45 = SKUConfig(
        skuId = "credits_refill_45_699",
        title = "Pro Crate AI Spray Cans",
        subtitle = "+45 Nano Banana 2.1 Generations",
        priceDisplay = "$6.99",
        priceCents = 699,
        creditsGranted = 45,
        isLifetimeUnlock = false,
        isSubscription = false,
        billingPeriodLabel = "Instant top-up",
        badge = "BEST REFILL VALUE",
        features = listOf(
            "+45 Instant Nano Banana 2.1 Credits",
            "Best value per AI synthesis"
        )
    )

    // ---- Legacy Consumable Refills (Retired from active paywall; honored for historical verification) ----
    val REFILL_50 = SKUConfig(
        skuId = "credits_refill_50_299",
        title = "6-Pack AI Spray Cans (Legacy)",
        subtitle = "+50 Nano Banana 2.1 Generations",
        priceDisplay = "$2.99",
        priceCents = 299,
        creditsGranted = 50,
        isLifetimeUnlock = false,
        isSubscription = false,
        billingPeriodLabel = "Instant top-up",
        features = listOf(
            "+50 Instant Nano Banana 2.1 Credits",
            "Credits never expire"
        )
    )

    val REFILL_180 = SKUConfig(
        skuId = "credits_refill_180_699",
        title = "Pro Crate AI Spray Cans (Legacy)",
        subtitle = "+180 Nano Banana 2.1 Generations",
        priceDisplay = "$6.99",
        priceCents = 699,
        creditsGranted = 180,
        isLifetimeUnlock = false,
        isSubscription = false,
        billingPeriodLabel = "Instant top-up",
        features = listOf(
            "+180 Instant Nano Banana 2.1 Credits",
            "Credits never expire"
        )
    )

    val ACTIVE_CATALOG_SKUS: Map<String, SKUConfig> = mapOf(
        ANNUAL_STREET_KING.skuId to ANNUAL_STREET_KING,
        ANNUAL_ALL_CITY_LEGEND.skuId to ANNUAL_ALL_CITY_LEGEND,
        LIFETIME_ALL_CITY_LEGEND.skuId to LIFETIME_ALL_CITY_LEGEND,
        REFILL_15.skuId to REFILL_15,
        REFILL_45.skuId to REFILL_45
    )

    val ALL_SKUS: Map<String, SKUConfig> = ACTIVE_CATALOG_SKUS + mapOf(
        // Legacy backward-compatibility identifiers
        "lifetime_all_city_legend_1999" to LIFETIME_ALL_CITY_LEGEND.copy(skuId = "lifetime_all_city_legend_1999"),
        LIFETIME_STREET_KING.skuId to LIFETIME_STREET_KING,
        "graffiti_packout_pro" to LIFETIME_STREET_KING.copy(skuId = "graffiti_packout_pro"),
        "graffiti_pro_plus" to LIFETIME_ALL_CITY_LEGEND.copy(skuId = "graffiti_pro_plus"),
        REFILL_50.skuId to REFILL_50,
        REFILL_180.skuId to REFILL_180
    )

    fun isKnownSku(skuId: String): Boolean {
        val clean = skuId.substringBefore(':').trim()
        return clean in ALL_SKUS
    }
}

typealias HardcodedBillingCatalog = PlayStoreSkus

val PLAY_STORE_SKUS: Map<String, SKUConfig> get() = PlayStoreSkus.ALL_SKUS

/**
 * Result of checking whether Nano Banana generation is permitted.
 */
data class CanSynthesizeResult(
    val allowed: Boolean,
    val usingCustomKey: Boolean,
    val reason: String? = null
)

/**
 * In-memory and persisted wallet state tracking user balance, tier, and personal API key.
 */
data class UserWalletState(
    val tier: SubscriptionTier = SubscriptionTier.FREE,
    val aiCredits: Int = DEFAULT_STARTER_CREDITS,
    val totalGenerationsUsed: Int = 0,
    val customGeminiApiKey: String = "",
    val purchasedHistory: List<String> = emptyList(),
    val hasPaidCreditPack: Boolean = false,
    val isPlayReviewerAccess: Boolean = false,
    val freeTokens: Int = 0,
    val paidTopUpCredits: Int = 0
) {
    val isProUnlocked: Boolean
        get() = tier.isProUnlocked || isPlayReviewerAccess

    val isLegendTier: Boolean
        get() = tier.isLegend || isPlayReviewerAccess

    /**
     * Active paid access required for lifting `FLAG_SECURE`, saving/exporting/sharing,
     * and unlocking Pro studio tools. Immediately flips to `false` once consumable
     * [paidTopUpCredits] reach `0` (when no active subscription/lifetime pass is held).
     */
    val hasActivePaidAccess: Boolean
        get() = isProUnlocked || paidTopUpCredits > 0

    val hasPaidAccess: Boolean
        get() = hasActivePaidAccess

    /**
     * Any active subscription or any past/present purchase permanently removes all ads per R5,
     * even after consumable top-up credits are spent down to `0`.
     */
    val isAdFree: Boolean
        get() = isProUnlocked || paidTopUpCredits > 0 || hasPaidCreditPack || purchasedHistory.isNotEmpty()

    val canUseByok: Boolean
        get() = isProUnlocked && customGeminiApiKey.trim().length >= 20

    companion object {
        const val DEFAULT_STARTER_CREDITS = 0
    }
}

object MonetizationStore {
    fun loadVerifiedWalletState(context: Context, prefs: SharedPreferences): UserWalletState {
        return EntitlementIntegrityVerifier.loadVerifiedWalletState(context, prefs)
    }

    fun saveVerifiedWalletState(context: Context, prefs: SharedPreferences, state: UserWalletState) {
        EntitlementIntegrityVerifier.saveVerifiedWalletState(context, prefs, state)
    }
}

/**
 * Evaluates whether a user can synthesize images with Nano Banana 2.1.
 * Allows synthesis when [UserWalletState.freeTokens] > 0 OR when the user holds active paid access
 * with BYOK or positive [UserWalletState.aiCredits].
 */
fun canSynthesizeNanoBanana(state: UserWalletState): CanSynthesizeResult {
    if (state.canUseByok) {
        return CanSynthesizeResult(allowed = true, usingCustomKey = true)
    }
    if (state.freeTokens > 0) {
        return CanSynthesizeResult(allowed = true, usingCustomKey = false)
    }
    if (state.hasActivePaidAccess) {
        if (state.aiCredits > 0) {
            return CanSynthesizeResult(allowed = true, usingCustomKey = false)
        }
        return CanSynthesizeResult(allowed = false, usingCustomKey = false, reason = "OUT_OF_CREDITS")
    }
    if (state.hasPaidCreditPack || state.purchasedHistory.isNotEmpty()) {
        return CanSynthesizeResult(allowed = false, usingCustomKey = false, reason = "OUT_OF_CREDITS")
    }
    return CanSynthesizeResult(allowed = false, usingCustomKey = false, reason = "PAYMENT_REQUIRED")
}

/**
 * Atomically deducts [cost] AI Paint Credits AFTER a successful image generation.
 * Never deducts if generation failed or if BYOK mode is active.
 * Consumes rewarded [UserWalletState.freeTokens] before [UserWalletState.paidTopUpCredits].
 */
fun deductAiCredits(state: UserWalletState, cost: Int = 1): UserWalletState {
    val safeCost = cost.coerceAtLeast(1)
    val check = canSynthesizeNanoBanana(state)
    if (check.usingCustomKey) {
        return state.copy(totalGenerationsUsed = state.totalGenerationsUsed + 1)
    }
    var remaining = safeCost
    val freeUsed = minOf(state.freeTokens, remaining)
    remaining -= freeUsed
    val topUpUsed = minOf(state.paidTopUpCredits, remaining)
    return state.copy(
        freeTokens = (state.freeTokens - freeUsed).coerceAtLeast(0),
        paidTopUpCredits = (state.paidTopUpCredits - topUpUsed).coerceAtLeast(0),
        aiCredits = (state.aiCredits - safeCost).coerceAtLeast(0),
        totalGenerationsUsed = state.totalGenerationsUsed + 1
    )
}

/**
 * Atomically deducts 1 AI Paint Credit AFTER a successful image generation.
 */
fun deductOneAiCredit(state: UserWalletState): UserWalletState = deductAiCredits(state, 1)

/**
 * Applies a verified purchase of a Play Store SKU (Annual, Lifetime, or Refill) to the wallet.
 * Rejects unknown SKUs and enforces strict tier-rank protection so higher or lifetime tiers are never downgraded.
 */
fun applySkuPurchase(state: UserWalletState, skuId: String): UserWalletState {
    val cleanSkuId = skuId.substringBefore(':').trim()
    val sku = PlayStoreSkus.ALL_SKUS[cleanSkuId] ?: return state

    val nextTier = when (cleanSkuId) {
        PlayStoreSkus.LIFETIME_ALL_CITY_LEGEND.skuId, "lifetime_all_city_legend_1999" -> SubscriptionTier.ALL_CITY_LEGEND_1999
        "graffiti_pro_plus" -> SubscriptionTier.PRO_PLUS
        PlayStoreSkus.ANNUAL_ALL_CITY_LEGEND.skuId -> {
            if (state.tier == SubscriptionTier.ALL_CITY_LEGEND_1999 || state.tier == SubscriptionTier.PRO_PLUS) {
                state.tier
            } else {
                SubscriptionTier.ALL_CITY_LEGEND_ANNUAL
            }
        }
        PlayStoreSkus.LIFETIME_STREET_KING.skuId, "graffiti_packout_pro" -> {
            if (state.tier.isLegend) {
                state.tier
            } else {
                SubscriptionTier.STREET_KING_999
            }
        }
        PlayStoreSkus.ANNUAL_STREET_KING.skuId -> {
            if (!state.isProUnlocked || state.tier == SubscriptionTier.FREE) {
                SubscriptionTier.STREET_KING_ANNUAL
            } else {
                state.tier
            }
        }
        else -> state.tier
    }

    val isRefill = cleanSkuId == PlayStoreSkus.REFILL_15.skuId ||
        cleanSkuId == PlayStoreSkus.REFILL_45.skuId ||
        cleanSkuId == PlayStoreSkus.REFILL_50.skuId ||
        cleanSkuId == PlayStoreSkus.REFILL_180.skuId

    return state.copy(
        tier = nextTier,
        aiCredits = state.aiCredits + sku.creditsGranted,
        paidTopUpCredits = if (isRefill) state.paidTopUpCredits + sku.creditsGranted else state.paidTopUpCredits,
        purchasedHistory = state.purchasedHistory + "$cleanSkuId:${System.currentTimeMillis()}",
        hasPaidCreditPack = state.hasPaidCreditPack || isRefill
    )
}

/**
 * Grants free tokens earned through AdMob Rewarded video ads.
 * Free tokens NEVER increment [UserWalletState.paidTopUpCredits] or unlock [UserWalletState.hasActivePaidAccess].
 */
fun grantRewardedCredit(state: UserWalletState, amount: Int = 1): UserWalletState {
    val safeAmount = amount.coerceAtLeast(0)
    return state.copy(
        freeTokens = state.freeTokens + safeAmount,
        aiCredits = state.aiCredits + safeAmount
    )
}

/**
 * Google Play Console reviewer access unlock verified via SHA-256 digest.
 * Unlocks full All-City Legend access and grants review AI credits without billing info.
 */
object PlayReviewerAccess {
    const val REVIEWER_CREDITS_GRANT = 50
    // SHA-256 of normalized uppercase review access code (GRAFFITI-REVIEW-2026)
    private const val REVIEWER_CODE_SHA256 =
        "b2bea496dfd9b433ae5820f221a4b788966d3c66a15ca4bcbb393370de0b5cf4"

    fun isValidCode(input: String): Boolean {
        val normalized = input.trim().uppercase(Locale.US)
        if (normalized.isEmpty()) return false
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(normalized.toByteArray(Charsets.UTF_8))
        val hex = digest.joinToString("") { "%02x".format(it) }
        return MessageDigest.isEqual(
            hex.toByteArray(Charsets.UTF_8),
            REVIEWER_CODE_SHA256.toByteArray(Charsets.UTF_8)
        )
    }

    fun applyReviewerUnlock(state: UserWalletState): UserWalletState {
        return state.copy(
            tier = SubscriptionTier.ALL_CITY_LEGEND_1999,
            aiCredits = maxOf(state.aiCredits, REVIEWER_CREDITS_GRANT),
            isPlayReviewerAccess = true
        )
    }
}
