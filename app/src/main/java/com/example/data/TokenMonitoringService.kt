package com.example.data

import android.content.Context
import android.util.Log
import com.example.BuildConfig
import com.example.auth.AuthManager
import com.example.billing.EntitlementIntegrityVerifier
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class TokenEventType(val wireName: String) {
    REWARDED_AD_GRANT("REWARDED_AD_GRANT"),
    PURCHASE_SPRAY_CANS("PURCHASE_SPRAY_CANS"),
    SUBSCRIPTION_GRANT("SUBSCRIPTION_GRANT"),
    TOKEN_CONSUME("TOKEN_CONSUME")
}

enum class TokenKind(val wireName: String) {
    FREE_TOKEN("FREE_TOKEN"),
    SPRAY_CAN("SPRAY_CAN")
}

data class TokenEvent(
    val eventId: String,
    val uid: String,
    val eventType: TokenEventType,
    val tokenKind: TokenKind,
    val delta: Int,
    val source: String,
    val skuId: String = "",
    val adUnitId: String = "",
    val publisherId: String = "",
    val purchaseTokenHash: String = "",
    val appVersionCode: Int = BuildConfig.VERSION_CODE,
    val platform: String = "android",
    val createdAt: Long = System.currentTimeMillis(),
    val syncedToCloud: Boolean = false
) {
    fun canonicalPayload(): String {
        return listOf(
            eventId,
            uid,
            eventType.wireName,
            tokenKind.wireName,
            delta.toString(),
            source,
            skuId,
            adUnitId,
            publisherId,
            purchaseTokenHash,
            appVersionCode.toString(),
            platform,
            createdAt.toString()
        ).joinToString("|")
    }

    fun toFirestoreMap(resolvedUid: String = uid): Map<String, Any> {
        return linkedMapOf(
            "eventId" to eventId,
            "uid" to resolvedUid,
            "eventType" to eventType.wireName,
            "tokenKind" to tokenKind.wireName,
            "delta" to delta,
            "source" to source,
            "adUnitId" to adUnitId,
            "publisherId" to publisherId,
            "appVersionCode" to appVersionCode,
            "platform" to platform,
            "createdAt" to createdAt
        )
    }

    fun toJson(hmac: String): JSONObject = JSONObject().apply {
        put("eventId", eventId)
        put("uid", uid)
        put("eventType", eventType.wireName)
        put("tokenKind", tokenKind.wireName)
        put("delta", delta)
        put("source", source)
        put("skuId", skuId)
        put("adUnitId", adUnitId)
        put("publisherId", publisherId)
        put("purchaseTokenHash", purchaseTokenHash)
        put("appVersionCode", appVersionCode)
        put("platform", platform)
        put("createdAt", createdAt)
        put("syncedToCloud", syncedToCloud)
        put("hmac", hmac)
    }

    companion object {
        fun fromJsonOrNull(obj: JSONObject, context: Context): TokenEvent? {
            return try {
                val event = TokenEvent(
                    eventId = obj.getString("eventId"),
                    uid = obj.getString("uid"),
                    eventType = TokenEventType.valueOf(obj.getString("eventType")),
                    tokenKind = TokenKind.valueOf(obj.getString("tokenKind")),
                    delta = obj.getInt("delta"),
                    source = obj.getString("source"),
                    skuId = obj.optString("skuId", ""),
                    adUnitId = obj.optString("adUnitId", ""),
                    publisherId = obj.optString("publisherId", ""),
                    purchaseTokenHash = obj.optString("purchaseTokenHash", ""),
                    appVersionCode = obj.optInt("appVersionCode", 1),
                    platform = obj.optString("platform", "android"),
                    createdAt = obj.getLong("createdAt"),
                    syncedToCloud = obj.optBoolean("syncedToCloud", false)
                )
                val storedHmac = obj.optString("hmac", "")
                if (!EntitlementIntegrityVerifier.verifyPayloadHmac(context, event.canonicalPayload(), storedHmac)) {
                    null
                } else {
                    event
                }
            } catch (_: Exception) {
                null
            }
        }
    }
}

fun interface TokenMonitoringSink {
    suspend fun emit(uid: String, event: TokenEvent): Result<Unit>
}

/**
 * Monitors and persists every token grant (`REWARDED_AD_GRANT`), purchased spray can refill
 * (`PURCHASE_SPRAY_CANS`), subscription credit grant (`SUBSCRIPTION_GRANT`), and token consumption
 * (`TOKEN_CONSUME`) in an HMAC-SHA256 integrity-sealed local audit store, queuing signed-out
 * events and flushing them idempotently to Firebase/Cloud on sign-in.
 */
object TokenMonitoringService {
    private const val TAG = "TokenMonitoring"
    const val PREFS_NAME = "graffiti_token_monitoring_prefs"
    private const val PREF_KEY_EVENTS_JSON = "token_monitoring_events_json"
    private const val PREF_KEY_EVENTS_LIST_HMAC = "token_monitoring_events_list_hmac"
    private const val MAX_LOCAL_AUDIT_EVENTS = 250
    const val DEFAULT_PUBLISHER_ID = "pub-4285355284769713"

    private val lock = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    var sinkOverrideForTest: TokenMonitoringSink? = null

    private val _recordedEvents = MutableStateFlow<List<TokenEvent>>(emptyList())
    val recordedEvents: StateFlow<List<TokenEvent>> = _recordedEvents.asStateFlow()

    private val _pendingEventsQueue = MutableStateFlow<List<TokenEvent>>(emptyList())
    val pendingEventsQueue: StateFlow<List<TokenEvent>> = _pendingEventsQueue.asStateFlow()

    private fun hashToken(token: String?): String {
        val clean = token?.trim().orEmpty()
        if (clean.isEmpty()) return ""
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(clean.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }

    private fun currentSignedInUidOrNull(): String? {
        return runCatching { AuthManager.currentUser?.uid }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
    }

    private fun loadSealedEventsLocked(context: Context): List<TokenEvent> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(PREF_KEY_EVENTS_JSON, null) ?: return emptyList()
        val listHmac = prefs.getString(PREF_KEY_EVENTS_LIST_HMAC, null)
        if (!EntitlementIntegrityVerifier.verifyPayloadHmac(context, raw, listHmac)) {
            Log.w(TAG, "Tampered token monitoring store detected; clearing untrusted local audit log.")
            prefs.edit().remove(PREF_KEY_EVENTS_JSON).remove(PREF_KEY_EVENTS_LIST_HMAC).apply()
            return emptyList()
        }
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    TokenEvent.fromJsonOrNull(item, context)?.let { add(it) }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveSealedEventsLocked(context: Context, events: List<TokenEvent>) {
        val trimmed = events.takeLast(MAX_LOCAL_AUDIT_EVENTS)
        val arr = JSONArray()
        for (ev in trimmed) {
            val hmac = EntitlementIntegrityVerifier.computePayloadHmac(context, ev.canonicalPayload())
            arr.put(ev.toJson(hmac))
        }
        val raw = arr.toString()
        val listHmac = EntitlementIntegrityVerifier.computePayloadHmac(context, raw)
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(PREF_KEY_EVENTS_JSON, raw)
            .putString(PREF_KEY_EVENTS_LIST_HMAC, listHmac)
            .apply()
        _recordedEvents.value = trimmed
        _pendingEventsQueue.value = trimmed.filter { !it.syncedToCloud }
    }

    fun initialize(context: Context) {
        synchronized(lock) {
            val loaded = loadSealedEventsLocked(context.applicationContext)
            _recordedEvents.value = loaded
            _pendingEventsQueue.value = loaded.filter { !it.syncedToCloud }
        }
    }

    fun recordRewardedAdToken(
        context: Context,
        adUnitId: String,
        publisherId: String = DEFAULT_PUBLISHER_ID,
        uid: String? = currentSignedInUidOrNull(),
        amount: Int = 1,
        eventId: String = UUID.randomUUID().toString()
    ): TokenEvent {
        val event = TokenEvent(
            eventId = eventId,
            uid = uid?.takeIf { it.isNotBlank() } ?: "anonymous",
            eventType = TokenEventType.REWARDED_AD_GRANT,
            tokenKind = TokenKind.FREE_TOKEN,
            delta = amount.coerceAtLeast(1),
            source = "admob_rewarded",
            adUnitId = adUnitId.trim(),
            publisherId = publisherId.trim().ifBlank { DEFAULT_PUBLISHER_ID }
        )
        recordAndDispatch(context, event, uid)
        return event
    }

    fun recordPurchasedSprayCans(
        context: Context,
        skuId: String,
        creditsGranted: Int,
        purchaseToken: String? = null,
        uid: String? = currentSignedInUidOrNull(),
        eventId: String = UUID.randomUUID().toString()
    ): TokenEvent {
        val event = TokenEvent(
            eventId = eventId,
            uid = uid?.takeIf { it.isNotBlank() } ?: "anonymous",
            eventType = TokenEventType.PURCHASE_SPRAY_CANS,
            tokenKind = TokenKind.SPRAY_CAN,
            delta = creditsGranted.coerceAtLeast(1),
            source = "google_play",
            skuId = skuId.substringBefore(':').trim(),
            purchaseTokenHash = hashToken(purchaseToken)
        )
        recordAndDispatch(context, event, uid)
        return event
    }

    fun recordSubscriptionGrant(
        context: Context,
        skuId: String,
        creditsGranted: Int,
        purchaseToken: String? = null,
        uid: String? = currentSignedInUidOrNull(),
        eventId: String = UUID.randomUUID().toString()
    ): TokenEvent {
        val event = TokenEvent(
            eventId = eventId,
            uid = uid?.takeIf { it.isNotBlank() } ?: "anonymous",
            eventType = TokenEventType.SUBSCRIPTION_GRANT,
            tokenKind = TokenKind.SPRAY_CAN,
            delta = creditsGranted.coerceAtLeast(0),
            source = "google_play",
            skuId = skuId.substringBefore(':').trim(),
            purchaseTokenHash = hashToken(purchaseToken)
        )
        recordAndDispatch(context, event, uid)
        return event
    }

    fun recordTokenConsumption(
        context: Context,
        tokenKind: TokenKind,
        source: String = "nano_banana_ai",
        uid: String? = currentSignedInUidOrNull(),
        eventId: String = UUID.randomUUID().toString()
    ): TokenEvent {
        val event = TokenEvent(
            eventId = eventId,
            uid = uid?.takeIf { it.isNotBlank() } ?: "anonymous",
            eventType = TokenEventType.TOKEN_CONSUME,
            tokenKind = tokenKind,
            delta = -1,
            source = source.trim().ifBlank { "nano_banana_ai" }
        )
        recordAndDispatch(context, event, uid)
        return event
    }

    private fun recordAndDispatch(context: Context, event: TokenEvent, uid: String?) {
        val appContext = context.applicationContext
        synchronized(lock) {
            val current = loadSealedEventsLocked(appContext).ifEmpty { _recordedEvents.value }
            val updated = current.filterNot { it.eventId == event.eventId } + event
            saveSealedEventsLocked(appContext, updated)
        }
        val cleanUid = uid?.takeIf { it.isNotBlank() && it != "anonymous" }
        if (cleanUid != null) {
            scope.launch {
                flushPendingEventsForUser(appContext, cleanUid)
            }
        }
    }

    suspend fun flushPendingEventsForUser(
        context: Context,
        uid: String,
        firestore: FirebaseFirestore? = GraffitiRepository.getFirestore(context)
    ): Int {
        val cleanUid = uid.trim()
        if (cleanUid.isEmpty() || cleanUid == "anonymous") return 0
        val appContext = context.applicationContext

        val pending: List<TokenEvent> = synchronized(lock) {
            val loaded = loadSealedEventsLocked(appContext).ifEmpty { _recordedEvents.value }
            loaded.filter { !it.syncedToCloud }
        }
        if (pending.isEmpty()) return 0

        val testSink = sinkOverrideForTest
        val syncedIds = mutableSetOf<String>()

        for (event in pending) {
            val result = if (testSink != null) {
                runCatching { testSink.emit(cleanUid, event.copy(uid = cleanUid)) }
                    .getOrElse { Result.failure(it) }
            } else {
                deliverEventToFirestore(cleanUid, event, firestore)
            }
            if (result.isSuccess) {
                syncedIds += event.eventId
            }
        }

        if (syncedIds.isNotEmpty()) {
            synchronized(lock) {
                val current = loadSealedEventsLocked(appContext).ifEmpty { _recordedEvents.value }
                val updated = current.map { ev ->
                    if (ev.eventId in syncedIds) {
                        ev.copy(uid = cleanUid, syncedToCloud = true)
                    } else {
                        ev
                    }
                }
                saveSealedEventsLocked(appContext, updated)
            }
        }
        return syncedIds.size
    }

    private suspend fun deliverEventToFirestore(
        uid: String,
        event: TokenEvent,
        firestore: FirebaseFirestore?
    ): Result<Unit> {
        // Server-authoritative purchase/subscription grants are written by Cloud Functions (`verifyPlayPurchase`).
        // Client Firestore writes are restricted by `firestore.rules` to REWARDED_AD_GRANT and TOKEN_CONSUME.
        if (event.eventType != TokenEventType.REWARDED_AD_GRANT &&
            event.eventType != TokenEventType.TOKEN_CONSUME
        ) {
            return Result.success(Unit)
        }
        val db = firestore ?: return Result.failure(IllegalStateException("Firestore unavailable"))
        return try {
            db.collection("users")
                .document(uid)
                .collection("token_events")
                .document(event.eventId)
                .set(event.toFirestoreMap(resolvedUid = uid))
                .await()
            Result.success(Unit)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to flush token event ${event.eventId}: ${e.message}")
            Result.failure(e)
        }
    }

    fun resetForTest(context: Context) {
        synchronized(lock) {
            sinkOverrideForTest = null
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .clear()
                .commit()
            _recordedEvents.value = emptyList()
            _pendingEventsQueue.value = emptyList()
        }
    }
}
