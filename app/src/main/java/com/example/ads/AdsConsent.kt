package com.example.ads

import android.app.Activity
import android.content.Context
import android.util.Log
import com.google.android.gms.ads.MobileAds
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import java.util.concurrent.atomic.AtomicBoolean

/**
 * One place that (1) asks EEA/UK/Swiss users for ad consent with Google's UMP form,
 * and (2) starts the Mobile Ads SDK exactly once, only when ads may be requested.
 *
 * Call [gather] from MainActivity.onCreate on every launch.
 * If the app already calls MobileAds.initialize somewhere else (e.g. for rewarded ads),
 * remove that call and use this one, so the SDK starts once and only after consent.
 */
object AdsConsent {
    private const val TAG = "AdsConsent"
    private val mobileAdsStarted = AtomicBoolean(false)

    @Volatile
    var isMobileAdsReady: Boolean = false
        private set

    /** Callbacks waiting for the SDK to be ready (e.g. the app open ad manager). */
    private val readyListeners = mutableListOf<() -> Unit>()

    fun gather(activity: Activity, onReady: () -> Unit = {}) {
        val consentInfo = UserMessagingPlatform.getConsentInformation(activity)
        val params = ConsentRequestParameters.Builder().build()

        consentInfo.requestConsentInfoUpdate(
            activity,
            params,
            {
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { formError ->
                    if (formError != null) Log.w(TAG, "Consent form: ${formError.message}")
                    startAdsIfAllowed(activity, consentInfo, onReady)
                }
            },
            { requestError ->
                Log.w(TAG, "Consent info update: ${requestError.message}")
                // The SDK falls back to last session's consent status.
                startAdsIfAllowed(activity, consentInfo, onReady)
            }
        )

        // Returning users who already consented can start ads right away.
        startAdsIfAllowed(activity, consentInfo, onReady)
    }

    /** Show the "Privacy options" entry in Settings only when this returns true. */
    fun isPrivacyOptionsRequired(context: Context): Boolean =
        UserMessagingPlatform.getConsentInformation(context).privacyOptionsRequirementStatus ==
            ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED

    fun showPrivacyOptions(activity: Activity) {
        UserMessagingPlatform.showPrivacyOptionsForm(activity) { error ->
            if (error != null) Log.w(TAG, "Privacy options: ${error.message}")
        }
    }

    fun whenReady(listener: () -> Unit) {
        synchronized(readyListeners) {
            if (isMobileAdsReady) listener() else readyListeners += listener
        }
    }

    private fun startAdsIfAllowed(
        activity: Activity,
        consentInfo: ConsentInformation,
        onReady: () -> Unit
    ) {
        if (!consentInfo.canRequestAds()) return
        if (!mobileAdsStarted.compareAndSet(false, true)) return

        MobileAds.initialize(activity.applicationContext) {
            Log.d(TAG, "Mobile Ads SDK ready")
            val pending = synchronized(readyListeners) {
                isMobileAdsReady = true
                readyListeners.toList().also { readyListeners.clear() }
            }
            activity.runOnUiThread {
                pending.forEach { it() }
                onReady()
            }
        }
    }
}
