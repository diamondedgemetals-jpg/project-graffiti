package com.example.data

import android.util.Log
import com.example.BuildConfig
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.remoteconfig.ConfigUpdate
import com.google.firebase.remoteconfig.ConfigUpdateListener
import com.google.firebase.remoteconfig.FirebaseRemoteConfigException
import com.google.firebase.remoteconfig.remoteConfig
import com.google.firebase.remoteconfig.remoteConfigSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Remote-controllable policy for Android `WindowManager.LayoutParams.FLAG_SECURE`.
 *
 * Managed via Firebase Remote Config key `flag_secure_mode`:
 * - `free_only` (default): FLAG_SECURE ON for free users, OFF once paid access is active.
 * - `always_on`: FLAG_SECURE forced ON for all users (including paid).
 * - `always_off`: FLAG_SECURE turned OFF for all users.
 */
enum class FlagSecureMode(val wireValue: String) {
    FREE_ONLY("free_only"),
    ALWAYS_ON("always_on"),
    ALWAYS_OFF("always_off");

    companion object {
        fun fromWireValue(raw: String?): FlagSecureMode {
            val normalized = raw?.trim()?.lowercase().orEmpty()
            return when (normalized) {
                ALWAYS_ON.wireValue, "on", "true" -> ALWAYS_ON
                ALWAYS_OFF.wireValue, "off", "false" -> ALWAYS_OFF
                FREE_ONLY.wireValue, "" -> FREE_ONLY
                else -> FREE_ONLY
            }
        }
    }
}

object FlagSecureRemoteConfig {
    private const val TAG = "FlagSecureRC"
    const val KEY_FLAG_SECURE_MODE = "flag_secure_mode"

    private val _modeFlow = MutableStateFlow(FlagSecureMode.FREE_ONLY)
    val modeFlow: StateFlow<FlagSecureMode> = _modeFlow.asStateFlow()

    @Volatile
    private var initialized = false

    fun resolveWindowSecure(mode: FlagSecureMode, hasPaidAccess: Boolean): Boolean {
        return when (mode) {
            FlagSecureMode.ALWAYS_ON -> true
            FlagSecureMode.ALWAYS_OFF -> false
            FlagSecureMode.FREE_ONLY -> !hasPaidAccess
        }
    }

    /**
     * Configures defaults, activates any previously fetched values, fetches fresh values in the
     * background, and registers a real-time Remote Config update listener so changes apply without
     * requiring an app rebuild.
     */
    fun initializeAndFetch() {
        if (initialized) return
        initialized = true
        try {
            val rc = Firebase.remoteConfig
            val minFetchIntervalSec = if (BuildConfig.DEBUG) 60L else 3600L
            rc.setConfigSettingsAsync(
                remoteConfigSettings {
                    minimumFetchIntervalInSeconds = minFetchIntervalSec
                }
            )
            rc.setDefaultsAsync(R.xml.remote_config_defaults)

            // Apply cached/default value immediately, then fetch latest asynchronously
            refreshFromRemoteConfig(rc)
            rc.fetchAndActivate().addOnCompleteListener {
                refreshFromRemoteConfig(rc)
            }

            // Real-time listener applies server-side toggles immediately while app is running
            rc.addOnConfigUpdateListener(object : ConfigUpdateListener {
                override fun onUpdate(configUpdate: ConfigUpdate) {
                    if (configUpdate.updatedKeys.contains(KEY_FLAG_SECURE_MODE)) {
                        rc.activate().addOnCompleteListener {
                            refreshFromRemoteConfig(rc)
                        }
                    }
                }

                override fun onError(error: FirebaseRemoteConfigException) {
                    Log.w(TAG, "Remote Config realtime listener error: ${error.message}")
                }
            })
        } catch (t: Throwable) {
            Log.w(TAG, "Remote Config unavailable; using default FREE_ONLY mode: ${t.message}")
            _modeFlow.value = FlagSecureMode.FREE_ONLY
        }
    }

    private fun refreshFromRemoteConfig(rc: com.google.firebase.remoteconfig.FirebaseRemoteConfig) {
        val raw = runCatching { rc.getString(KEY_FLAG_SECURE_MODE) }.getOrNull()
        _modeFlow.value = FlagSecureMode.fromWireValue(raw)
    }

    internal fun setModeForTest(mode: FlagSecureMode) {
        _modeFlow.value = mode
    }

    internal fun resetForTest() {
        initialized = false
        _modeFlow.value = FlagSecureMode.FREE_ONLY
    }
}
