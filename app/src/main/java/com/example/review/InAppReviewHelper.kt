package com.example.review

import android.app.Activity
import android.util.Log
import com.google.android.play.core.review.ReviewManagerFactory

/**
 * Google Play In-App Review SDK helper for Project Graffiti.
 * Calls requestReviewFlow and launchReviewFlow safely with error resilience
 * and graceful fallback on emulators, non-Play Store devices, or rate limits.
 */
object InAppReviewHelper {
    private const val TAG = "InAppReviewHelper"

    /**
     * Checks if Google Play Store is installed and active on the device.
     */
    fun isPlayStoreInstalled(activity: Activity): Boolean {
        return try {
            activity.packageManager.getPackageInfo("com.android.vending", 0) != null
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Safely initiates and launches the Google Play In-App Review flow.
     */
    fun requestReview(activity: Activity, onComplete: (() -> Unit)? = null) {
        if (activity.isFinishing || activity.isDestroyed) {
            Log.d(TAG, "Activity is finishing/destroyed; skipping in-app review.")
            onComplete?.invoke()
            return
        }

        if (!isPlayStoreInstalled(activity)) {
            Log.d(TAG, "Google Play Store is not installed; invoking safe fallback.")
            onComplete?.invoke()
            return
        }

        try {
            val manager = ReviewManagerFactory.create(activity)
            val request = manager.requestReviewFlow()
            request.addOnCompleteListener { task ->
                if (task.isSuccessful && !activity.isFinishing && !activity.isDestroyed) {
                    val reviewInfo = task.result
                    val flow = manager.launchReviewFlow(activity, reviewInfo)
                    flow.addOnCompleteListener { flowTask ->
                        Log.d(TAG, "In-app review flow completed successfully (success=${flowTask.isSuccessful}).")
                        onComplete?.invoke()
                    }
                } else {
                    Log.d(TAG, "In-app review requestFlow skipped or not available: ${task.exception?.message}")
                    onComplete?.invoke()
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "InAppReview fallback notice: ${e.message}")
            onComplete?.invoke()
        }
    }

    /**
     * Alias for requestReview ensuring compatibility with both naming conventions.
     */
    fun launchReviewFlow(activity: Activity, onComplete: (() -> Unit)? = null) {
        requestReview(activity, onComplete)
    }
}
