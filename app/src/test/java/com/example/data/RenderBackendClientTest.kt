package com.example.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.BuildConfig
import com.example.model.PlayStoreSkus
import com.example.model.SubscriptionTier
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RenderBackendClientTest {

    private lateinit var context: Context
    private lateinit var server: HttpServer
    private lateinit var baseUrl: String

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        UserAccountRepository.resetForTest(context)
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.start()
        baseUrl = "http://127.0.0.1:${server.address.port}"
        RenderBackendClient.baseUrlOverrideForTest = baseUrl
    }

    @After
    fun tearDown() {
        UserAccountRepository.resetForTest(context)
        RenderBackendClient.resetForTest()
        server.stop(0)
    }

    @Test
    fun defaultBuildConfigTargetsLiveRenderServerAndBumpedVersion() {
        RenderBackendClient.resetForTest()
        assertEquals("https://project-graffiti-api-qolg.onrender.com", BuildConfig.RENDER_API_BASE_URL)
        assertEquals("https://project-graffiti-api-qolg.onrender.com", RenderBackendClient.resolveBaseUrl())
        assertTrue(RenderBackendClient.isConfigured())
        assertEquals(10946, BuildConfig.VERSION_CODE)
        assertEquals("3.18.21", BuildConfig.VERSION_NAME)
        assertEquals("/api/verify-play-purchase", RenderBackendClient.resolveEndpointPath("verifyPlayPurchase"))
        assertEquals("/api/record-rewarded-ad-token", RenderBackendClient.resolveEndpointPath("recordRewardedAdToken"))
        assertEquals("/api/consume-spray-can-token", RenderBackendClient.resolveEndpointPath("consumeSprayCanToken"))
    }

    @Test
    fun checkHealthParsesRenderHealthzPayload() = runBlocking {
        server.createContext("/healthz") { exchange ->
            val body = """{"ok":true,"service":"project-graffiti-api","firestoreConfigured":true}"""
                .toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }

        val health = RenderBackendClient.checkHealth().getOrThrow()
        assertTrue(health.ok)
        assertEquals("project-graffiti-api", health.service)
        assertTrue(health.firestoreConfigured)
    }

    @Test
    fun verifyPlayPurchaseRoutesThroughRenderApiWithBearerTokenAndParsesWallet() = runBlocking {
        var capturedAuth: String? = null
        var capturedBody: JSONObject? = null

        server.createContext("/api/verify-play-purchase") { exchange ->
            capturedAuth = exchange.requestHeaders.getFirst("Authorization")
            val reqText = exchange.requestBody.bufferedReader(Charsets.UTF_8).readText()
            capturedBody = JSONObject(reqText)
            val responseJson = """
                {
                  "alreadyProcessed": false,
                  "eventId": "play_evt_1",
                  "wallet": {
                    "uid": "uid-render-1",
                    "tier": "ALL_CITY_LEGEND_ANNUAL",
                    "freeTokens": 2,
                    "paidTopUpCredits": 10,
                    "aiCredits": 65,
                    "isAdFree": true,
                    "hasActivePaidAccess": true,
                    "updatedAt": 1700000000000
                  }
                }
            """.trimIndent().toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, responseJson.size.toLong())
            exchange.responseBody.use { it.write(responseJson) }
        }

        RenderBackendClient.idTokenProviderOverrideForTest = { _ -> "firebase-jwt-token-abc" }

        val result = UserAccountRepository.syncVerifiedPlayPurchaseToCloud(
            context = context,
            skuId = PlayStoreSkus.ANNUAL_ALL_CITY_LEGEND.skuId,
            purchaseToken = "play-token-xyz-999",
            uid = "uid-render-1"
        )

        assertTrue("Expected success, got: ${result.exceptionOrNull()}", result.isSuccess)
        val wallet = result.getOrNull()
        assertNotNull(wallet)
        assertEquals("Bearer firebase-jwt-token-abc", capturedAuth)
        assertEquals(PlayStoreSkus.ANNUAL_ALL_CITY_LEGEND.skuId, capturedBody?.getString("skuId"))
        assertEquals("play-token-xyz-999", capturedBody?.getString("purchaseToken"))
        assertEquals(BuildConfig.VERSION_CODE, capturedBody?.getInt("appVersionCode"))
        assertEquals(SubscriptionTier.ALL_CITY_LEGEND_ANNUAL, wallet!!.tier)
        assertEquals(65, wallet.aiCredits)
        assertEquals(2, wallet.freeTokens)
        assertEquals(10, wallet.paidTopUpCredits)
        assertTrue(wallet.isAdFree)
        assertEquals(0, UserAccountRepository.getPendingPlayPurchases(context).size)
    }

    @Test
    fun rewardedAdAndConsumeEndpointsRouteToRenderAndRetryOnceOnExpiredToken401() = runBlocking {
        val seenAuthHeaders = CopyOnWriteArrayList<String>()
        val rewardedAttempts = AtomicInteger(0)

        server.createContext("/api/record-rewarded-ad-token") { exchange ->
            val auth = exchange.requestHeaders.getFirst("Authorization").orEmpty()
            seenAuthHeaders += auth
            val attempt = rewardedAttempts.incrementAndGet()
            if (attempt == 1) {
                val errBody = """{"ok":false,"code":"http-401","error":"Expired token"}"""
                    .toByteArray(Charsets.UTF_8)
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(401, errBody.size.toLong())
                exchange.responseBody.use { it.write(errBody) }
            } else {
                val okBody = """
                    {
                      "alreadyProcessed": false,
                      "eventId": "evt-reward-1",
                      "wallet": {
                        "uid": "uid-render-2",
                        "tier": "FREE",
                        "freeTokens": 1,
                        "paidTopUpCredits": 0,
                        "aiCredits": 1,
                        "isAdFree": false,
                        "hasActivePaidAccess": false,
                        "updatedAt": 1700000001000
                      }
                    }
                """.trimIndent().toByteArray(Charsets.UTF_8)
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(200, okBody.size.toLong())
                exchange.responseBody.use { it.write(okBody) }
            }
        }

        server.createContext("/api/consume-spray-can-token") { exchange ->
            val okBody = """
                {
                  "alreadyProcessed": false,
                  "eventId": "evt-consume-1",
                  "tokenKind": "FREE_TOKEN",
                  "wallet": {
                    "uid": "uid-render-2",
                    "tier": "FREE",
                    "freeTokens": 0,
                    "paidTopUpCredits": 0,
                    "aiCredits": 0,
                    "isAdFree": false,
                    "hasActivePaidAccess": false,
                    "updatedAt": 1700000002000
                  }
                }
            """.trimIndent().toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, okBody.size.toLong())
            exchange.responseBody.use { it.write(okBody) }
        }

        RenderBackendClient.idTokenProviderOverrideForTest = { forceRefresh ->
            if (forceRefresh) "fresh-jwt-token" else "stale-jwt-token"
        }

        val rewardWallet = UserAccountRepository.syncRewardedAdTokenToCloud(
            uid = "uid-render-2",
            eventId = "evt-reward-1",
            adUnitId = "ca-app-pub-test/123"
        ).getOrThrow()

        assertEquals(listOf("Bearer stale-jwt-token", "Bearer fresh-jwt-token"), seenAuthHeaders)
        assertEquals(1, rewardWallet?.freeTokens)
        assertEquals(1, rewardWallet?.aiCredits)

        val afterConsume = UserAccountRepository.syncTokenConsumptionToCloud(
            uid = "uid-render-2",
            eventId = "evt-consume-1",
            source = "nano_banana_ai"
        ).getOrThrow()

        assertEquals(0, afterConsume?.freeTokens)
        assertEquals(0, afterConsume?.aiCredits)
        assertFalse(afterConsume?.isAdFree ?: true)
    }

    @Test
    fun renderApiErrorsPropagateStatusAndCode() = runBlocking {
        server.createContext("/api/consume-spray-can-token") { exchange ->
            val errBody = """{"ok":false,"code":"failed-precondition","error":"INSUFFICIENT_CREDITS"}"""
                .toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(409, errBody.size.toLong())
            exchange.responseBody.use { it.write(errBody) }
        }
        RenderBackendClient.idTokenProviderOverrideForTest = { "valid-jwt" }

        val res = UserAccountRepository.syncTokenConsumptionToCloud(
            uid = "uid-render-3",
            eventId = "evt-empty"
        )
        assertTrue(res.isFailure)
        val err = res.exceptionOrNull() as? RenderApiException
        assertNotNull(err)
        assertEquals(409, err!!.statusCode)
        assertEquals("failed-precondition", err.errorCode)
        assertTrue(err.message!!.contains("INSUFFICIENT_CREDITS"))
    }
}
