package com.example.engage

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.util.Log
import androidx.core.content.ContextCompat
import com.google.android.engage.service.BroadcastReceiverPermissions
import com.google.android.engage.service.Intents
import java.util.concurrent.atomic.AtomicBoolean

class EngageBroadcastReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        if (intent == null || context == null) return
        Log.d(TAG, "Received broadcast action: ${intent.action}")
        when (intent.action) {
            Intents.ACTION_PUBLISH_RECOMMENDATION ->
                EngagePublisher.publishOneTime(context, Constants.PUBLISH_TYPE_RECOMMENDATIONS)

            Intents.ACTION_PUBLISH_FEATURED ->
                EngagePublisher.publishOneTime(context, Constants.PUBLISH_TYPE_FEATURED)

            Intents.ACTION_PUBLISH_CONTINUATION ->
                EngagePublisher.publishOneTime(context, Constants.PUBLISH_TYPE_CONTINUATION)
        }
    }

    companion object {
        private const val TAG = "EngageBroadcastReceiver"
        private val registered = AtomicBoolean(false)

        fun isRegistered(): Boolean = registered.get()

        /**
         * Dynamically registers the receiver once per process using [AtomicBoolean].
         * Required in addition to static registration in AndroidManifest.xml.
         */
        fun register(context: Context) {
            if (!registered.compareAndSet(false, true)) return
            val appContext = context.applicationContext
            val receiver = EngageBroadcastReceiver()

            val filter = IntentFilter().apply {
                addAction(Intents.ACTION_PUBLISH_RECOMMENDATION)
                addAction(Intents.ACTION_PUBLISH_FEATURED)
                addAction(Intents.ACTION_PUBLISH_CONTINUATION)
            }
            try {
                ContextCompat.registerReceiver(
                    appContext,
                    receiver,
                    filter,
                    BroadcastReceiverPermissions.BROADCAST_REQUEST_DATA_PUBLISH_PERMISSION,
                    null,
                    ContextCompat.RECEIVER_EXPORTED
                )
                Log.i(TAG, "Successfully registered EngageBroadcastReceiver dynamically")
            } catch (e: Throwable) {
                registered.set(false)
                Log.w(TAG, "Dynamic receiver registration skipped/failed: ${e.message}")
            }
        }

        internal fun resetRegistrationForTest() {
            registered.set(false)
        }
    }
}
