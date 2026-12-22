package com.example.ads

import android.app.Activity
import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.appopen.AppOpenAd

/**
 * Loads and shows the AdMob app open ad, following Google's App Open guide plus
 * the rules that keep it policy-safe for Project Graffiti:
 *
 *  - Never on a cold start / first launch: only when the user comes BACK to the app.
 *  - Not until the user has opened the app [MIN_SESSIONS_BEFORE_FIRST_AD] times.
 *  - Never for paying users (Lifetime Pass / annual plans) via [isAdFree].
 *  - Never right after the user left through our own share sheet, sign-in,
 *    purchase or link: call [skipNextResume] before those.
 *  - At most one ad every [MIN_GAP_MS], and a cached ad expires after 4 hours.
 */
class AppOpenAdManager(context: Context) {

    companion object {
        private const val TAG = "AppOpenAdManager"
        private const val PREFS = "graffiti_app_open_ads"
        private const val KEY_SESSIONS = "sessions"
        private const val MIN_SESSIONS_BEFORE_FIRST_AD = 3
        private const val AD_EXPIRY_MS = 4L * 60 * 60 * 1000   // Google: 4 hours
        private const val MIN_GAP_MS = 60L * 60 * 1000         // 1 hour between shows
        private const val SKIP_WINDOW_MS = 10L * 60 * 1000     // skip lasts 10 minutes
    }

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private var appOpenAd: AppOpenAd? = null
    private var isLoading = false
    private var loadTimeMs = 0L
    private var lastShownMs = 0L
    private var skipUntilMs = 0L

    var isShowingAd = false
        private set

    /** Set from MainActivity: returns true when the user has paid (no ads). */
    var isAdFree: () -> Boolean = { false }

    /** Count a launch. Call once per cold start (Application.onCreate). */
    fun recordSession() {
        prefs.edit().putInt(KEY_SESSIONS, prefs.getInt(KEY_SESSIONS, 0) + 1).apply()
    }

    /** Call right before launching share, sign-in, purchase or an external link. */
    fun skipNextResume() {
        skipUntilMs = SystemClock.elapsedRealtime() + SKIP_WINDOW_MS
    }

    fun loadAd() {
        if (isAdFree()) {
            appOpenAd = null
            isLoading = false
            return
        }
        if (!AdsConsent.isMobileAdsReady) return
        if (isLoading || isAdAvailable()) return

        isLoading = true
        AppOpenAd.load(
            appContext,
            AdIds.APP_OPEN,
            AdRequest.Builder().build(),
            object : AppOpenAd.AppOpenAdLoadCallback() {
                override fun onAdLoaded(ad: AppOpenAd) {
                    appOpenAd = ad
                    isLoading = false
                    loadTimeMs = SystemClock.elapsedRealtime()
                }

                override fun onAdFailedToLoad(error: LoadAdError) {
                    isLoading = false
                    Log.d(TAG, "App open ad failed to load: ${error.code} ${error.message}")
                }
            }
        )
    }

    private fun isAdAvailable(): Boolean =
        appOpenAd != null && SystemClock.elapsedRealtime() - loadTimeMs < AD_EXPIRY_MS

    /** Called when the app returns to the foreground. */
    fun showAdIfAvailable(activity: Activity) {
        if (skipUntilMs != 0L) {
            val skip = SystemClock.elapsedRealtime() < skipUntilMs
            skipUntilMs = 0L
            if (skip) return
        }
        if (isShowingAd || isAdFree()) {
            if (isAdFree()) appOpenAd = null
            return
        }
        if (prefs.getInt(KEY_SESSIONS, 0) < MIN_SESSIONS_BEFORE_FIRST_AD) return
        if (lastShownMs != 0L && SystemClock.elapsedRealtime() - lastShownMs < MIN_GAP_MS) return

        val ad = appOpenAd
        if (ad == null || !isAdAvailable()) {
            appOpenAd = null
            loadAd()
            return
        }

        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                appOpenAd = null
                isShowingAd = false
                loadAd()
            }

            override fun onAdFailedToShowFullScreenContent(error: AdError) {
                appOpenAd = null
                isShowingAd = false
                Log.d(TAG, "App open ad failed to show: ${error.message}")
                loadAd()
            }

            override fun onAdShowedFullScreenContent() {
                lastShownMs = SystemClock.elapsedRealtime()
            }
        }
        isShowingAd = true
        ad.show(activity)
    }
}
