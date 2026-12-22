package com.example.engage

import android.content.Context
import android.util.Log
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit

/**
 * Google Play Engage SDK publisher for Project Graffiti.
 * Coordinates periodic and on-demand publishing of recommendation clusters,
 * featured clusters, continuation clusters, and user account management cards.
 */
object EngagePublisher {
    private const val TAG = "EngagePublisher"

    /**
     * Publishes featured graffiti clusters safely via WorkManager.
     */
    fun publishFeatured(context: Context) {
        publishOneTime(context, Constants.PUBLISH_TYPE_FEATURED)
    }

    /**
     * Publishes recommended graffiti styles safely via WorkManager.
     */
    fun publishRecommendations(context: Context) {
        publishOneTime(context, Constants.PUBLISH_TYPE_RECOMMENDATIONS)
    }

    /**
     * Publishes recent continuation graffiti pieces safely via WorkManager.
     */
    fun publishContinuation(context: Context) {
        publishOneTime(context, Constants.PUBLISH_TYPE_CONTINUATION)
    }

    /**
     * Publishes or clears the user account management sign-in card safely via WorkManager.
     */
    fun publishUserAccountManagement(context: Context) {
        publishOneTime(context, Constants.PUBLISH_TYPE_USER_ACCOUNT_MANAGEMENT)
    }

    /**
     * Schedules periodic publishing across Recommendations, Featured, Continuation,
     * and User Account Management clusters.
     */
    fun scheduleAllPeriodic(context: Context) {
        publishPeriodically(context, Constants.PUBLISH_TYPE_RECOMMENDATIONS)
        publishPeriodically(context, Constants.PUBLISH_TYPE_FEATURED)
        publishPeriodically(context, Constants.PUBLISH_TYPE_CONTINUATION)
        publishPeriodically(context, Constants.PUBLISH_TYPE_USER_ACCOUNT_MANAGEMENT)
    }

    /**
     * Enqueues periodic publishing task for a specified cluster type.
     */
    fun publishPeriodically(context: Context, publishType: String) {
        try {
            val workRequest = PeriodicWorkRequestBuilder<EngageWorker>(
                Constants.REPEAT_INTERVAL_HOURS,
                TimeUnit.HOURS
            )
                .setInputData(workDataOf(Constants.PUBLISH_TYPE_KEY to publishType))
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "EngagePeriodic_$publishType",
                ExistingPeriodicWorkPolicy.KEEP,
                workRequest
            )
            Log.d(TAG, "Periodic publishing enqueued for: $publishType")
        } catch (e: Throwable) {
            Log.w(TAG, "WorkManager enqueue periodic failed: ${e.message}")
        }
    }

    /**
     * Enqueues one-time publishing task for a specified cluster type.
     */
    fun publishOneTime(context: Context, publishType: String) {
        try {
            val workRequest = OneTimeWorkRequestBuilder<EngageWorker>()
                .setInputData(workDataOf(Constants.PUBLISH_TYPE_KEY to publishType))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "EngageOneTime_$publishType",
                ExistingWorkPolicy.REPLACE,
                workRequest
            )
            Log.d(TAG, "One-time publishing enqueued for: $publishType")
        } catch (e: Throwable) {
            Log.w(TAG, "WorkManager enqueue one-time failed: ${e.message}")
        }
    }
}
