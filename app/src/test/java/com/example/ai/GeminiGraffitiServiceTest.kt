package com.example.ai

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.RenderBackendClient
import com.example.model.GraffitiConfig
import com.example.model.MascotPosition
import com.example.model.WallType
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetSocketAddress

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GeminiGraffitiServiceTest {

    @After
    fun restoreFirebase() {
        RenderBackendClient.resetForTest()
        GeminiGraffitiService.lastCallWasRealAi = false
        val context = ApplicationProvider.getApplicationContext<Context>()
        if (FirebaseApp.getApps(context).isEmpty()) {
            val options = FirebaseOptions.Builder()
                .setApplicationId("1:612681731576:android:9895e0a7901a6daa675a0d")
                .setProjectId("project-graffiti-c3b6d")
                .setApiKey("AIzaSyDbD3mpUBE9GsAMgY6bjW9qIJfIixiiunY")
                .build()
            FirebaseApp.initializeApp(context, options)
        }
    }

    @Test
    fun testModelConstants() {
        assertEquals("gemini-3.5-flash-lite", GeminiGraffitiService.MODEL)
        assertEquals("gemini-3.5-flash", GeminiGraffitiService.MODEL_FALLBACK)
    }

    @Test
    fun testGenerateHeuristicDesignCoversKeywords() {
        val initialConfig = GraffitiConfig()

        val toxicDesign = GeminiGraffitiService.generateHeuristicDesign("Toxic biohazard green slime piece", initialConfig)
        assertNotNull(toxicDesign)
        assertTrue(toxicDesign.tagText.isNotBlank())
        assertNotNull(toxicDesign.styleTitle)
        val toxicConfig = toxicDesign.toGraffitiConfig()
        assertNotNull(toxicConfig)

        val cyberDesign = GeminiGraffitiService.generateHeuristicDesign("Cyberpunk mech bot tokyo", initialConfig)
        assertNotNull(cyberDesign)
        assertTrue(cyberDesign.tagText.isNotBlank())

        val subwayDesign = GeminiGraffitiService.generateHeuristicDesign("NYC subway burner train", initialConfig)
        assertNotNull(subwayDesign)
        assertTrue(subwayDesign.tagText.isNotBlank())

        val cosmicDesign = GeminiGraffitiService.generateHeuristicDesign("Cosmic space star nebula", initialConfig)
        assertNotNull(cosmicDesign)
        assertTrue(cosmicDesign.tagText.isNotBlank())
    }

    @Test
    fun testGenerateFallbackTagsDirectHelper() {
        val cyberTags = GeminiGraffitiService.generateFallbackTags("Cyberpunk Neo Tokyo")
        assertTrue(cyberTags.size >= 5)
        cyberTags.forEach { assertTrue(it.isNotBlank()) }

        val defaultTags = GeminiGraffitiService.generateFallbackTags("Street")
        assertTrue(defaultTags.size >= 5)
        defaultTags.forEach { assertTrue(it.isNotBlank()) }
    }

    @Test
    fun testGenerateCustomGraffitiFailsWithoutSilentFallbackWhenUnavailable() = runBlocking {
        FirebaseApp.clearInstancesForTest()
        GeminiGraffitiService.lastCallWasRealAi = true
        val result = GeminiGraffitiService.generateCustomGraffiti("Wildstyle street art", GraffitiConfig())
        assertTrue("generateCustomGraffiti must fail rather than silently falling back", result.isFailure)
        assertEquals(AI_UNAVAILABLE_MESSAGE, result.exceptionOrNull()?.message)
        assertFalse(GeminiGraffitiService.lastCallWasRealAi)
    }

    @Test
    fun testSuggestGraffitiTagsFailsWithoutSilentFallbackWhenUnavailable() = runBlocking {
        FirebaseApp.clearInstancesForTest()
        GeminiGraffitiService.lastCallWasRealAi = true
        val result = GeminiGraffitiService.suggestGraffitiTags("Subway")
        assertTrue("suggestGraffitiTags must fail rather than silently falling back", result.isFailure)
        assertEquals(AI_UNAVAILABLE_MESSAGE, result.exceptionOrNull()?.message)
        assertFalse(GeminiGraffitiService.lastCallWasRealAi)
    }

    @Test
    fun testParseDesignObjectJsonMapsValidAndLegacyEnumsAndSplats() {
        val validJson = """
            {
              "tagText": "BURNER",
              "styleTitle": "Brick Alley Piece",
              "description": "Sharp chrome burner",
              "artistAdvice": "Use skinny cap",
              "fontStyle": "DON_GRAFFITI",
              "fillColorIndex": 3,
              "isGradient": true,
              "gradientColorIndex": 1,
              "outlineColorIndex": 0,
              "wallType": "RED_BRICK",
              "mascot": "SPRAY_CAN",
              "mascotPosition": "LEFT",
              "outlineThickness": 18,
              "shadowDepth": 20,
              "highlights": true,
              "drips": false,
              "splats": false
            }
        """.trimIndent()
        val parsed = GeminiGraffitiService.parseDesignObjectJson(validJson)
        assertNotNull(parsed)
        assertEquals(WallType.RED_BRICK, parsed!!.wallType)
        assertEquals(MascotPosition.LEFT, parsed.mascotPosition)
        assertFalse(parsed.splats)

        val legacyJson = """
            {
              "tagText": "LEGACY",
              "wallType": "BRICK_WAREHOUSE",
              "mascotPosition": "TOP_LEFT"
            }
        """.trimIndent()
        val legacyParsed = GeminiGraffitiService.parseDesignObjectJson(legacyJson)
        assertNotNull(legacyParsed)
        assertEquals(WallType.AGED_BRICK, legacyParsed!!.wallType)
        assertEquals(MascotPosition.LEFT, legacyParsed.mascotPosition)
    }

    @Test
    fun testParseDesignObjectJsonClampsPaletteAndAppliesLeanAndSplatDensity() {
        val json = """
            {
              "tagText": "HYPER",
              "fillColorIndex": 99,
              "gradientColorIndex": -5,
              "outlineColorIndex": 42,
              "wallType": "CYBERPUNK_WAREHOUSE",
              "outlineThickness": 120,
              "shadowDepth": 1,
              "lean": false,
              "splatDensity": 150
            }
        """.trimIndent()
        val parsed = GeminiGraffitiService.parseDesignObjectJson(json)
        assertNotNull(parsed)
        assertEquals(WallType.CYBERPUNK_WAREHOUSE, parsed!!.wallType)
        assertFalse(parsed.lean)
        assertEquals(60, parsed.splatDensity)
        assertEquals(30f, parsed.outlineThickness, 0.01f)
        assertEquals(6f, parsed.shadowDepth, 0.01f)
        val cfg = parsed.toGraffitiConfig()
        assertFalse(cfg.lean)
        assertEquals(60, cfg.splatDensity)
        assertTrue(cfg.fillColorIndex in com.example.model.GraffitiPalettes.FILLS.indices)
        assertTrue(cfg.gradientColorIndex in com.example.model.GraffitiPalettes.FILLS.indices)
        assertTrue(cfg.outlineColorIndex in com.example.model.GraffitiPalettes.OUTLINES.indices)
    }

    @Test
    fun generateCustomGraffiti_andSuggestTags_fallBackToRenderBackendAndPreserveSafetyErrors() = runBlocking {
        FirebaseApp.clearInstancesForTest()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            var designCallCount = 0
            server.createContext("/api/ai/design") { exchange ->
                designCallCount++
                if (designCallCount == 1) {
                    val designText = JSONObject().apply {
                        put("tagText", "RENDER")
                        put("styleTitle", "Render Subway Burner")
                        put("description", "Chrome burner")
                        put("artistAdvice", "Use fat cap")
                        put("fontStyle", "DON_GRAFFITI")
                        put("fillColorIndex", 1)
                        put("isGradient", true)
                        put("gradientColorIndex", 2)
                        put("outlineColorIndex", 0)
                        put("wallType", "SUBWAY_CAR")
                        put("mascot", "SPRAY_CAN")
                        put("mascotPosition", "RIGHT")
                    }.toString()
                    val body = JSONObject().apply {
                        put("ok", true)
                        put("model", "gemini-3.5-flash-lite")
                        put("text", designText)
                    }.toString().toByteArray(Charsets.UTF_8)
                    exchange.responseHeaders.add("Content-Type", "application/json")
                    exchange.sendResponseHeaders(200, body.size.toLong())
                    exchange.responseBody.use { it.write(body) }
                } else {
                    val body = """{"ok":false,"code":"SAFETY","error":"Prompt blocked by AI safety filter (SAFETY)."}"""
                        .toByteArray(Charsets.UTF_8)
                    exchange.responseHeaders.add("Content-Type", "application/json")
                    exchange.sendResponseHeaders(422, body.size.toLong())
                    exchange.responseBody.use { it.write(body) }
                }
            }
            server.createContext("/api/ai/tags") { exchange ->
                val body = JSONObject().apply {
                    put("ok", true)
                    put("model", "gemini-3.5-flash-lite")
                    put("text", """["CYBER","METRO","FLUX"]""")
                }.toString().toByteArray(Charsets.UTF_8)
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
            server.start()
            RenderBackendClient.baseUrlOverrideForTest = "http://127.0.0.1:${server.address.port}"
            RenderBackendClient.idTokenProviderOverrideForTest = { "ephemeral-jwt" }

            val designRes = GeminiGraffitiService.generateCustomGraffiti("Subway chrome burner", GraffitiConfig())
            assertTrue("Expected Render design fallback success, got: ${designRes.exceptionOrNull()}", designRes.isSuccess)
            assertEquals("RENDER", designRes.getOrThrow().tagText)
            assertEquals(WallType.SUBWAY_CAR, designRes.getOrThrow().wallType)
            assertTrue(GeminiGraffitiService.lastCallWasRealAi)

            GeminiGraffitiService.lastCallWasRealAi = false
            val tagsRes = GeminiGraffitiService.suggestGraffitiTags("Cyberpunk")
            assertTrue("Expected Render tags fallback success, got: ${tagsRes.exceptionOrNull()}", tagsRes.isSuccess)
            assertEquals(listOf("CYBER", "METRO", "FLUX"), tagsRes.getOrThrow())
            assertTrue(GeminiGraffitiService.lastCallWasRealAi)

            val blockedRes = GeminiGraffitiService.generateCustomGraffiti("blocked prompt", GraffitiConfig())
            assertTrue(blockedRes.isFailure)
            val blockedEx = blockedRes.exceptionOrNull() as? AiServiceException
            assertEquals("SAFETY", blockedEx?.errorCode)
            assertEquals(AI_SAFETY_BLOCKED_MESSAGE, blockedEx?.message)
            assertFalse(GeminiGraffitiService.lastCallWasRealAi)
        } finally {
            server.stop(0)
        }
    }
}
