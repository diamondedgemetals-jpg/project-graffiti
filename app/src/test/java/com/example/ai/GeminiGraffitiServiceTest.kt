package com.example.ai

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.model.GraffitiConfig
import com.example.model.MascotPosition
import com.example.model.WallType
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GeminiGraffitiServiceTest {

    @After
    fun restoreFirebase() {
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
        assertEquals("gemini-2.5-flash", GeminiGraffitiService.MODEL_FALLBACK)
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
}
