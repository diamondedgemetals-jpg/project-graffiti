package com.example.ads

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.example.BuildConfig
import com.example.GraffitiApp
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback

/**
 * AdMob Rewarded video manager ("watch an ad for +1 spray can token").
 *
 * Rewards are granted ONLY from AdMob's onUserEarnedReward callback. If no ad is loaded or an ad
 * fails to show, the user is told to try again later and no token is granted.
 *
 * Release builds use the production rewarded unit from BuildConfig.ADMOB_REWARDED_ID or
 * BuildConfig.ADMOB_REWARDED_SUFFIX (keystore.properties `admobRewardedId` / `admobRewardedSuffix`
 * or env ADMOB_REWARDED_ID / ADMOB_REWARDED_SUFFIX). If neither is configured, rewarded ads are
 * disabled in release (Google test ads would earn $0 while costing real AI tokens).
 * Debug builds always use Google's official test rewarded unit.
 */
object RewardedAdManager {
    private const val TAG = "RewardedAdManager"

    // Google's official test Rewarded Ad Unit ID, used for debug builds only.
    const val TEST_REWARDED_AD_UNIT = AdIds.TEST_REWARDED

    // Bounded exponential backoff delays for transient load failures (max 3 retries).
    private val RETRY_DELAYS_MS = longArrayOf(10_000L, 30_000L, 60_000L)

    private val mainHandler: Handler by lazy { Handler(Looper.getMainLooper()) }
    private var rewardedAd: RewardedAd? = null
    private var isLoading = false
    private var loadRetryAttempt = 0
    private var pendingRetryRunnable: Runnable? = null

    internal var isDebugOverrideForTest: Boolean? = null
    internal var configuredReleaseIdOverrideForTest: String? = null
    internal var configuredReleaseSuffixOverrideForTest: String? = null

    /**
     * Offline test seam allowing deterministic rewarded ad completion or failure verification
     * without requiring a live AdMob network session.
     */
    var testShowOverride: (
        (
            activity: Activity,
            onRewardEarned: () -> Unit,
            onUnavailable: (String) -> Unit,
            onAdClosed: (() -> Unit)?
        ) -> Unit
    )? = null

    internal fun resolveAdUnitId(
        isDebug: Boolean,
        configuredReleaseId: String,
        configuredReleaseSuffix: String = ""
    ): String? = AdIds.resolveRewardedAdUnitId(
        isDebug = isDebug,
        configuredId = configuredReleaseId,
        configuredSuffix = configuredReleaseSuffix
    )

    /** Returns the ad unit to request, or null when rewarded ads are disabled for this build. */
    fun getAdUnitId(): String? {
        val isDebug = isDebugOverrideForTest ?: BuildConfig.DEBUG
        val configuredId = configuredReleaseIdOverrideForTest
            ?: try { BuildConfig.ADMOB_REWARDED_ID } catch (_: Throwable) { "" }
        val configuredSuffix = configuredReleaseSuffixOverrideForTest
            ?: try { BuildConfig.ADMOB_REWARDED_SUFFIX } catch (_: Throwable) { "" }
        return resolveAdUnitId(
            isDebug = isDebug,
            configuredReleaseId = configuredId,
            configuredReleaseSuffix = configuredSuffix
        )
    }

    fun isEnabled(): Boolean = getAdUnitId() != null

    fun isAdLoaded(): Boolean = rewardedAd != null

    private fun cancelPendingRetry() {
        pendingRetryRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingRetryRunnable = null
    }

    private fun scheduleRetry(appContext: Context) {
        if (loadRetryAttempt >= RETRY_DELAYS_MS.size) return
        val delayMs = RETRY_DELAYS_MS[loadRetryAttempt]
        loadRetryAttempt += 1
        cancelPendingRetry()
        val retryRunnable = Runnable {
            pendingRetryRunnable = null
            loadAd(appContext)
        }
        pendingRetryRunnable = retryRunnable
        Log.d(TAG, "Scheduling rewarded ad retry #$loadRetryAttempt in ${delayMs}ms")
        mainHandler.postDelayed(retryRunnable, delayMs)
    }

    fun loadAd(context: Context, onLoaded: (() -> Unit)? = null) {
        val adUnitId = getAdUnitId() ?: return
        if (rewardedAd != null || isLoading) return
        val appContext = context.applicationContext
        AdsConsent.whenReady {
            if (rewardedAd != null || isLoading) return@whenReady
            cancelPendingRetry()
            isLoading = true

            RewardedAd.load(
                appContext,
                adUnitId,
                AdRequest.Builder().build(),
                object : RewardedAdLoadCallback() {
                    override fun onAdFailedToLoad(loadAdError: LoadAdError) {
                        Log.w(
                            TAG,
                            "Rewarded ad failed to load (code=${loadAdError.code}): ${loadAdError.message}"
                        )
                        rewardedAd = null
                        isLoading = false
                        scheduleRetry(appContext)
                    }

                    override fun onAdLoaded(ad: RewardedAd) {
                        Log.d(TAG, "Rewarded ad loaded successfully.")
                        rewardedAd = ad
                        isLoading = false
                        loadRetryAttempt = 0
                        cancelPendingRetry()
                        onLoaded?.invoke()
                    }
                }
            )
        }
    }

    /**
     * Shows a rewarded ad. [onRewardEarned] fires only when AdMob confirms the reward.
     * [onUnavailable] fires (with a user-facing message) when no ad can be shown.
     */
    fun showAd(
        activity: Activity,
        onRewardEarned: () -> Unit,
        onUnavailable: (String) -> Unit = {},
        onAdClosed: (() -> Unit)? = null
    ) {
        if (!isEnabled()) {
            onUnavailable("Rewarded videos aren't available right now.")
            return
        }
        val override = testShowOverride
        if (override != null) {
            override.invoke(activity, onRewardEarned, onUnavailable, onAdClosed)
            return
        }
        val currentAd = rewardedAd
        if (currentAd == null) {
            Log.d(TAG, "Rewarded ad not ready yet; loading for next time.")
            loadRetryAttempt = 0
            if (!AdsConsent.isMobileAdsReady) {
                try {
                    AdsConsent.gather(activity)
                } catch (t: Throwable) {
                    Log.w(TAG, "AdsConsent re-gather notice: ${t.message}")
                }
            }
            loadAd(activity)
            onUnavailable("No video is ready yet. Please try again in a moment.")
            return
        }

        currentAd.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                rewardedAd = null
                loadRetryAttempt = 0
                loadAd(activity)
                onAdClosed?.invoke()
            }

            override fun onAdFailedToShowFullScreenContent(adError: AdError) {
                Log.w(TAG, "Rewarded ad failed to show: ${adError.message}")
                rewardedAd = null
                loadRetryAttempt = 0
                loadAd(activity)
                onUnavailable("The video couldn't be played. Please try again later.")
            }
        }

        (activity.applicationContext as? GraffitiApp)?.appOpenAdManager?.skipNextResume()
        currentAd.show(activity) { rewardItem ->
            Log.d(TAG, "User earned reward: ${rewardItem.amount} ${rewardItem.type}")
            onRewardEarned()
        }
    }

    internal fun resetForTest() {
        cancelPendingRetry()
        rewardedAd = null
        isLoading = false
        loadRetryAttempt = 0
        isDebugOverrideForTest = null
        configuredReleaseIdOverrideForTest = null
        configuredReleaseSuffixOverrideForTest = null
        testShowOverride = null
    }
}
