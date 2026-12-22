package com.example.ai

import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory
import java.util.concurrent.atomic.AtomicBoolean

private const val TAG = "AppCheckInit"

// App Check contract keys
private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"

private val isConfigured = AtomicBoolean(false)

/**
 * Checks whether Firebase App Check has already been configured.
 */
fun isAppCheckConfigured(): Boolean = isConfigured.get()

/**
 * Configures Firebase App Check for debug and release environments safely and idempotently.
 * In release builds, guards PlayIntegrity against crashes on emulators/sideloads.
 */
fun configureAppCheck(context: Context, intent: Intent?) {
    try {
        val appContext = context.applicationContext ?: context
        if (FirebaseApp.getApps(appContext).isEmpty()) {
            FirebaseApp.initializeApp(appContext)
        }

        // Process any incoming debug token from Intent extra only in debug builds
        if (BuildConfig.DEBUG) {
            val debugTokenExtra = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)
            if (!debugTokenExtra.isNullOrEmpty()) {
                try {
                    val persistenceKey = FirebaseApp.getInstance().persistenceKey
                    val prefs = appContext.getSharedPreferences(
                        "$DEBUG_STORE_PREFIX$persistenceKey",
                        Context.MODE_PRIVATE
                    )
                    prefs.edit().putString(DEBUG_SECRET_KEY, debugTokenExtra).commit()
                    Log.d(TAG, "App Check debug secret configured from Intent extra successfully.")
                } catch (e: Exception) {
                    Log.w(TAG, "Could not persist debug token from intent: ${e.message}")
                }
            }
        }

        // Ensure provider factory is installed idempotently only once
        if (isConfigured.compareAndSet(false, true)) {
            try {
                val appCheck = FirebaseAppCheck.getInstance()

                if (BuildConfig.DEBUG) {
                    appCheck.installAppCheckProviderFactory(
                        getDebugAppCheckProviderFactory()!!
                    )
                    appCheck.setTokenAutoRefreshEnabled(true)
                    Log.d(TAG, "DebugAppCheckProviderFactory installed with token auto-refresh.")
                } else {
                    // Release builds: Guard Play Integrity provider installation; never fall back to Debug provider.
                    appCheck.installAppCheckProviderFactory(
                        PlayIntegrityAppCheckProviderFactory.getInstance()
                    )
                    appCheck.setTokenAutoRefreshEnabled(true)
                    Log.d(TAG, "PlayIntegrityAppCheckProviderFactory installed with token auto-refresh.")
                }

                // Asynchronously log App Check token attestation status without blocking app startup
                try {
                    appCheck.getAppCheckToken(false)
                        .addOnSuccessListener { token ->
                            Log.d(TAG, "Firebase App Check token active (expires in ${token.expireTimeMillis - System.currentTimeMillis()} ms).")
                        }
                        .addOnFailureListener { error ->
                            Log.w(
                                TAG,
                                "App Check token verification pending or unverified (${error.message})."
                            )
                        }
                } catch (e: Exception) {
                    Log.w(TAG, "App Check token status check non-fatal exception: ${e.message}")
                }
            } catch (t: Throwable) {
                isConfigured.set(false)
                Log.e(
                    TAG,
                    "Failed to install Firebase App Check provider factory: ${t.message}",
                    t
                )
            }
        }
    } catch (e: Exception) {
        Log.e(TAG, "Failed to initialize Firebase App Check", e)
    }
}
