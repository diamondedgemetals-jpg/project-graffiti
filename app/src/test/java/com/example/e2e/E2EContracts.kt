package com.example.e2e

import com.example.model.GraffitiPalettes
import com.example.model.MascotCharacter
import java.io.File
import java.util.regex.Pattern

/**
 * Authoritative Requirement Contracts for Project Graffiti (Release 10940 / 3.18.15).
 * Derived directly from ORIGINAL_REQUEST.md, PROJECT.md, and TEST_INFRA.md.
 */
object E2EContracts {

    // --- Subscription Tier Product & Entitlement Constants (ORIGINAL_REQUEST § R2, PROJECT.md) ---
    const val PRODUCT_ID_PACKOUT_PRO = "graffiti_packout_pro"
    const val PRODUCT_ID_PRO_PLUS = "graffiti_pro_plus"
    const val ENTITLEMENT_ID_PACKOUT_PRO = "graffiti_packout_pro"
    const val ENTITLEMENT_ID_PRO_PLUS = "graffiti_pro_plus"

    const val TIER_FREE = "FREE"
    const val TIER_PACKOUT_PRO = "PACKOUT_PRO"
    const val TIER_PRO_PLUS = "PRO_PLUS"

    // --- Quota & Limit Constants (ORIGINAL_REQUEST § R2) ---
    const val PACKOUT_PRO_MAX_BLACKBOOK_ITEMS = 3
    const val PACKOUT_PRO_MAX_NANO_BANANA_GENERATIONS = 5

    // --- AdMob Configuration Constants (ORIGINAL_REQUEST § R5) ---
    const val EXPECTED_ADMOB_APP_ID = "ca-app-pub-4285355284769713~5204371892"
    const val EXPECTED_ADMOB_APP_OPEN_AD_UNIT_ID = "ca-app-pub-4285355284769713/8796082210"
    const val EXPECTED_ADMOB_BANNER_AD_UNIT_ID = "ca-app-pub-4285355284769713/3572942014"
    const val EXPECTED_ADMOB_PUBLISHER_ID = "pub-4285355284769713"
    const val EXPECTED_APP_ADS_TXT_RECORD = "google.com, pub-4285355284769713, DIRECT, f08c47fec0942fa0"

    // --- Release & Packaging Constants (ORIGINAL_REQUEST § R5) ---
    const val EXPECTED_VERSION_CODE = 10940
    const val EXPECTED_VERSION_NAME = "3.18.15"

    // --- AppFunctions Core Workflows (ORIGINAL_REQUEST § R4) ---
    val CORE_APP_FUNCTIONS = listOf(
        "generateGraffitiDesign",
        "suggestGraffitiTags",
        "getSavedCreations",
        "saveGraffitiToBlackbook",
        "openGraffitiStudio"
    )

    // --- Reflection Accessors to Live Implementation (if available) ---
    val liveSubscriptionTierClass: Class<*>? by lazy {
        try {
            Class.forName("com.example.model.SubscriptionTier")
        } catch (e: Throwable) {
            null
        }
    }

    val liveAppFunctionServiceClass: Class<*>? by lazy {
        try {
            Class.forName("com.example.appfunctions.GraffitiAppFunctionService")
        } catch (e: Throwable) {
            null
        }
    }

    // --- Specification Decision Oracles (authoritative requirement logic) ---
    fun parseSubscriptionTier(
        activeProductIds: Set<String>,
        activeEntitlements: Set<String>
    ): String {
        val cleanProductIds = activeProductIds.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val cleanEntitlements = activeEntitlements.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        return when {
            cleanEntitlements.contains(ENTITLEMENT_ID_PRO_PLUS) ||
                cleanEntitlements.contains("pro_plus") ||
                cleanProductIds.contains(PRODUCT_ID_PRO_PLUS) -> TIER_PRO_PLUS

            cleanEntitlements.contains(ENTITLEMENT_ID_PACKOUT_PRO) ||
                cleanEntitlements.contains("packout_pro") ||
                cleanProductIds.contains(PRODUCT_ID_PACKOUT_PRO) -> TIER_PACKOUT_PRO

            cleanEntitlements.isNotEmpty() -> TIER_PRO_PLUS // Generic paid fallback per architecture

            else -> TIER_FREE
        }
    }

    fun canSaveToBlackbook(tier: String, currentSavedCount: Int): Boolean {
        return when (tier) {
            TIER_PRO_PLUS -> true
            TIER_PACKOUT_PRO -> currentSavedCount < PACKOUT_PRO_MAX_BLACKBOOK_ITEMS
            else -> false
        }
    }

    fun canGenerateNanoBanana(tier: String, generationsUsed: Int): Boolean {
        return when (tier) {
            TIER_PRO_PLUS -> true
            TIER_PACKOUT_PRO -> generationsUsed < PACKOUT_PRO_MAX_NANO_BANANA_GENERATIONS
            else -> false
        }
    }

    fun isWallLocked(tier: String, wallIndex: Int): Boolean {
        if (tier == TIER_PRO_PLUS) return false
        val wall = GraffitiPalettes.WALLS.getOrNull(wallIndex) ?: return false
        return wall.isPro
    }

    fun isMascotLocked(tier: String, mascot: MascotCharacter): Boolean {
        if (tier == TIER_PRO_PLUS) return false
        return mascot.isPro
    }

    fun isFontLocked(tier: String, isProFont: Boolean): Boolean {
        if (tier == TIER_PRO_PLUS) return false
        return isProFont
    }

    fun isAdFree(tier: String): Boolean {
        return tier == TIER_PRO_PLUS
    }

    // --- Regex Inspection Helpers for Source Files ---
    fun fileContainsRegex(file: File, pattern: String): Boolean {
        if (!file.exists()) return false
        val content = file.readText()
        return Pattern.compile(pattern, Pattern.MULTILINE or Pattern.DOTALL).matcher(content).find()
    }
}
