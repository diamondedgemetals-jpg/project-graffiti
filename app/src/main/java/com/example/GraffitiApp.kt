package com.example

import android.app.Activity
import android.app.Application
import android.os.Bundle
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.example.ads.AppOpenAdManager
import com.example.ai.configureAppCheck
import com.example.engage.EngageBroadcastReceiver

/**
 * Application class that shows the app open ad when the user comes back to
 * Project Graffiti from the background. Register it in AndroidManifest.xml with
 * android:name=".GraffitiApp" on the <application> element.
 */
class GraffitiApp : Application(), Application.ActivityLifecycleCallbacks, DefaultLifecycleObserver {

    lateinit var appOpenAdManager: AppOpenAdManager
        private set

    private var currentActivity: Activity? = null
    private var hasBeenBackgrounded = false

    override fun onCreate() {
        super<Application>.onCreate()
        configureAppCheck(this, null)
        EngageBroadcastReceiver.register(this)
        appOpenAdManager = AppOpenAdManager(this)
        appOpenAdManager.recordSession()
        registerActivityLifecycleCallbacks(this)
        ProcessLifecycleOwner.get().lifecycle.addObserver(this)
    }

    // Process-wide lifecycle
    override fun onStop(owner: LifecycleOwner) {
        hasBeenBackgrounded = true
    }

    override fun onStart(owner: LifecycleOwner) {
        // Skip the cold start: only show when returning from the background.
        if (!hasBeenBackgrounded) return
        val activity = currentActivity ?: return
        // Only over our own editor screen, never over an ad, billing or sign-in screen.
        if (activity !is MainActivity) return
        appOpenAdManager.showAdIfAvailable(activity)
    }

    // Activity tracking
    override fun onActivityStarted(activity: Activity) {
        if (!appOpenAdManager.isShowingAd) currentActivity = activity
    }

    override fun onActivityDestroyed(activity: Activity) {
        if (currentActivity === activity) currentActivity = null
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
    override fun onActivityResumed(activity: Activity) {}
    override fun onActivityPaused(activity: Activity) {}
    override fun onActivityStopped(activity: Activity) {}
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
}
