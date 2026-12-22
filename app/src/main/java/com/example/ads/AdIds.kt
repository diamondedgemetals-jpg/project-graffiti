package com.example.ads

import com.example.BuildConfig

/**
 * AdMob IDs for Project Graffiti.
 *
 * Debug builds always use Google's official test units, so you never load or
 * click your own live ads while testing (AdMob can suspend accounts for that).
 * Release builds use the live units matched to the active AdMob App ID.
 */
object AdIds {
    const val PUBLISHER_ID = "pub-4285355284769713"
    const val PUBLISHER_ACCOUNT_ID = "ca-app-pub-4285355284769713"
    const val APP_ID = "ca-app-pub-4285355284769713~5204371892"
    const val APP_ADS_TXT_RECORD = "google.com, pub-4285355284769713, DIRECT, f08c47fec0942fa0"

    /** Google's official test app open unit. Safe to tap. */
    internal const val TEST_APP_OPEN = "ca-app-pub-3940256099942544/9257395921"

    /** Fallback live App Open unit. */
    private const val DEFAULT_LIVE_APP_OPEN = "ca-app-pub-4285355284769713/8796082210"

    /** Google's official test banner unit. Safe to tap. */
    internal const val TEST_BANNER = "ca-app-pub-3940256099942544/6300978111"

    /** Live production Banner unit for Project Graffiti (~5204371892). */
    internal const val DEFAULT_LIVE_BANNER = "ca-app-pub-4285355284769713/3572942014"

    /** Google's official test rewarded unit. Safe to tap. */
    internal const val TEST_REWARDED = "ca-app-pub-3940256099942544/5224354917"

    /** Live App Open unit from BuildConfig (keystore.properties / env), falling back to the live default. */
    private val LIVE_APP_OPEN: String = resolveLiveAppOpenId(
        try { BuildConfig.ADMOB_APP_OPEN_ID } catch (_: Throwable) { "" }
    )

    /** Live Banner unit from BuildConfig (keystore.properties / env), falling back to the live default. */
    private val LIVE_BANNER: String = resolveLiveBannerId(
        try { BuildConfig.ADMOB_BANNER_ID } catch (_: Throwable) { "" }
    )

    internal fun resolveLiveAppOpenId(configuredId: String): String =
        configuredId.trim().takeIf {
            it.startsWith("ca-app-pub-") && it.contains('/') && it != TEST_APP_OPEN
        } ?: DEFAULT_LIVE_APP_OPEN

    internal fun resolveAppOpenId(isDebug: Boolean, configuredId: String): String =
        if (isDebug) TEST_APP_OPEN else resolveLiveAppOpenId(configuredId)

    internal fun resolveLiveBannerId(configuredId: String): String =
        configuredId.trim().takeIf {
            it.startsWith("ca-app-pub-") && it.contains('/') && it != TEST_BANNER
        } ?: DEFAULT_LIVE_BANNER

    internal fun resolveBannerId(isDebug: Boolean, configuredId: String): String =
        if (isDebug) TEST_BANNER else resolveLiveBannerId(configuredId)

    /**
     * Resolves the Rewarded Ad Unit ID for the current build type.
     * Supports either a full `ca-app-pub-.../...` ID or a configurable numeric ad-unit suffix
     * appended to [PUBLISHER_ACCOUNT_ID]. Debug builds always use [TEST_REWARDED].
     */
    fun resolveRewardedAdUnitId(
        isDebug: Boolean,
        configuredId: String,
        configuredSuffix: String = ""
    ): String? {
        if (isDebug) return TEST_REWARDED
        val trimmedId = configuredId.trim()
        if (trimmedId.startsWith("ca-app-pub-") && trimmedId.contains('/') && trimmedId != TEST_REWARDED) {
            return trimmedId
        }
        val cleanSuffix = configuredSuffix.trim().removePrefix("/")
        if (cleanSuffix.isNotEmpty() && cleanSuffix.all { it.isDigit() }) {
            return "$PUBLISHER_ACCOUNT_ID/$cleanSuffix"
        }
        return null
    }

    val APP_OPEN: String = if (BuildConfig.DEBUG) TEST_APP_OPEN else LIVE_APP_OPEN
    val BANNER: String = if (BuildConfig.DEBUG) TEST_BANNER else LIVE_BANNER
}
