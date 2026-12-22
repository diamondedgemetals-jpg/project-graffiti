package com.example.ai

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import com.example.model.GraffitiConfig
import com.example.model.GraffitiFontStyle
import com.example.model.MascotCharacter
import com.example.model.MascotPosition
import com.example.model.NanoBananaPresets
import com.example.model.WallType
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Milestone1StressVerificationTest {

    // =========================================================================
    // 1. AppCheckHelper Stress Tests
    // =========================================================================

    @Test
    fun testAppCheckConcurrentMultiThreadedStress() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val threadCount = 30
        val executor = Executors.newFixedThreadPool(threadCount)
        val latch = CountDownLatch(threadCount)
        val successCount = AtomicInteger(0)
        val failureCount = AtomicInteger(0)

        for (i in 0 until threadCount) {
            executor.execute {
                try {
                    val intent = if (i % 2 == 0) {
                        Intent().apply { putExtra("FIREBASE_APPCHECK_DEBUG_TOKEN", "stress-token-$i") }
                    } else null
                    configureAppCheck(context, intent)
                    if (isAppCheckConfigured()) {
                        successCount.incrementAndGet()
                    }
                } catch (t: Throwable) {
                    failureCount.incrementAndGet()
                } finally {
                    latch.countDown()
                }
            }
        }

        val completed = latch.await(10, TimeUnit.SECONDS)
        executor.shutdown()

        assertTrue("All concurrent configuration calls should complete within timeout", completed)
        assertEquals("Zero threads should experience unhandled exceptions", 0, failureCount.get())
        assertEquals("All threads should observe configured state", threadCount, successCount.get())
        assertTrue("AppCheck should be permanently marked configured", isAppCheckConfigured())
    }

    @Test
    fun testAppCheckAdversarialIntents() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        // Null intent
        configureAppCheck(context, null)
        assertTrue(isAppCheckConfigured())

        // Empty debug token
        val emptyIntent = Intent().apply { putExtra("FIREBASE_APPCHECK_DEBUG_TOKEN", "") }
        configureAppCheck(context, emptyIntent)

        // Enormous debug token (10,000 chars)
        val largeIntent = Intent().apply {
            putExtra("FIREBASE_APPCHECK_DEBUG_TOKEN", "X".repeat(10000))
        }
        configureAppCheck(context, largeIntent)

        // Intent with special symbols
        val specialIntent = Intent().apply {
            putExtra("FIREBASE_APPCHECK_DEBUG_TOKEN", "<script>alert(1)</script> !@#$%^&*()_+{}[]|\":;'<>?,./~`")
        }
        configureAppCheck(context, specialIntent)

        assertTrue(isAppCheckConfigured())
    }

    // =========================================================================
    // 2. GeminiGraffitiService Stress Tests
    // =========================================================================

    private fun ensureTestFirebaseApp() {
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
    fun testGeminiGraffitiServiceAdversarialPromptsStress() {
        runBlocking {
            val adversarialPrompts = listOf(
                "",
                "   ",
                "!@#$%^&*()_+~`|}{[]:;?><,./",
                "<svg onload=alert(1)>",
                "NYC Subway Wholecar 1982 Burner"
            )

            val config = GraffitiConfig()
            FirebaseApp.clearInstancesForTest()
            try {
                for (prompt in adversarialPrompts) {
                    GeminiGraffitiService.lastCallWasRealAi = true
                    val result = GeminiGraffitiService.generateCustomGraffiti(prompt, config)
                    assertTrue("generateCustomGraffiti must return Result.failure offline for prompt: '$prompt'", result.isFailure)
                    assertEquals(AI_UNAVAILABLE_MESSAGE, result.exceptionOrNull()?.message)
                    assertFalse("lastCallWasRealAi must be false on failure", GeminiGraffitiService.lastCallWasRealAi)

                    // Direct heuristic helper still handles adversarial prompts safely
                    val heuristic = GeminiGraffitiService.generateHeuristicDesign(prompt, config)
                    assertNotNull("Heuristic design must not be null for prompt: '$prompt'", heuristic)
                    assertTrue("Tag text must not be empty", heuristic.tagText.isNotBlank())
                    assertTrue("Style title must not be empty", heuristic.styleTitle.isNotBlank())

                    val mappedConfig = heuristic.toGraffitiConfig(config)
                    assertNotNull("toGraffitiConfig must produce non-null GraffitiConfig", mappedConfig)
                    assertTrue("Mapped config text must match uppercase tag", mappedConfig.text.isNotBlank())
                }
            } finally {
                ensureTestFirebaseApp()
            }
        }
    }

    @Test
    fun testGeminiGraffitiDesignExtremeBoundaryValues() {
        val extremeDesign = GeminiGraffitiDesign(
            tagText = "EXTREME",
            styleTitle = "Boundary Test",
            description = "Desc",
            artistAdvice = "Advice",
            fontStyle = GraffitiFontStyle.DON_GRAFFITI,
            fillColorIndex = -999, // Extreme negative
            isGradient = true,
            gradientColorIndex = 99999, // Extreme positive out of bounds
            outlineColorIndex = -1,
            wallType = WallType.SUBWAY_CAR,
            mascot = MascotCharacter.SPRAY_CAN,
            mascotPosition = MascotPosition.RIGHT,
            outlineThickness = 100f,
            shadowDepth = -50f,
            highlights = false,
            drips = true,
            splats = true
        )

        val config = extremeDesign.toGraffitiConfig()
        assertNotNull(config)
        // Indices should be safely clamped
        assertTrue("fillColorIndex must be >= 0", config.fillColorIndex >= 0)
        assertTrue("gradientColorIndex must be >= 0", config.gradientColorIndex >= 0)
        assertTrue("outlineColorIndex must be >= 0", config.outlineColorIndex >= 0)
    }

    @Test
    fun testGeminiGraffitiServiceConcurrentStress() {
        runBlocking {
            val themes = listOf("Subway", "Cyber", "Toxic", "Cosmic", "Street", "Chicano")
            FirebaseApp.clearInstancesForTest()
            try {
                coroutineScope {
                    val deferreds = (0 until 6).map { i ->
                        async {
                            val theme = themes[i % themes.size]
                            val designResult = GeminiGraffitiService.generateCustomGraffiti(theme, GraffitiConfig())
                            val tagsResult = GeminiGraffitiService.suggestGraffitiTags(theme)
                            assertTrue("Offline design must fail cleanly for $theme", designResult.isFailure)
                            assertEquals(AI_UNAVAILABLE_MESSAGE, designResult.exceptionOrNull()?.message)
                            assertTrue("Offline tags must fail cleanly for $theme", tagsResult.isFailure)
                            assertEquals(AI_UNAVAILABLE_MESSAGE, tagsResult.exceptionOrNull()?.message)

                            // Direct fallback helpers work safely under concurrency
                            val heuristic = GeminiGraffitiService.generateHeuristicDesign(theme, GraffitiConfig())
                            val fallbackTags = GeminiGraffitiService.generateFallbackTags(theme)
                            assertTrue(heuristic.tagText.isNotBlank())
                            assertTrue(fallbackTags.isNotEmpty())
                        }
                    }
                    deferreds.awaitAll()
                }
                assertFalse(GeminiGraffitiService.lastCallWasRealAi)
            } finally {
                ensureTestFirebaseApp()
            }
        }
    }

    // =========================================================================
    // 3. NanoBananaService Stress Tests
    // =========================================================================

    @Test
    fun testNanoBananaServiceAllPresetsGenerateValidArt() {
        for (preset in NanoBananaPresets.STYLES) {
            val bitmap = NanoBananaService.generateProceduralStreetArt(preset.prompt)
            assertNotNull("Bitmap for preset ${preset.id} must not be null", bitmap)
            assertEquals(1440, bitmap.width)
            assertEquals(1080, bitmap.height)
            assertEquals(Bitmap.Config.ARGB_8888, bitmap.config)
        }
    }

    @Test
    fun testNanoBananaServiceProceduralEditAllEffects() {
        val baseBitmap = Bitmap.createBitmap(800, 600, Bitmap.Config.ARGB_8888)

        val editInstructions = listOf(
            "Add cyan drips dripping down",
            "Add neon pink glow halo around letters",
            "Add street king gold crown on top",
            "Add graffiti handstyle tag signature \"KING ONE\"",
            "Add star glints and highlights",
            "Spray mist splatter cloud with aerosol droplets",
            "Add all effects: crown, drips, glow, splatters, stars and tag",
            "Empty instructions or unknown keywords xyz123"
        )

        var currentBitmap = baseBitmap
        for (instruction in editInstructions) {
            val edited = NanoBananaService.editProceduralStreetArt(currentBitmap, instruction)
            assertNotNull("Edited bitmap must not be null for: $instruction", edited)
            assertEquals(800, edited.width)
            assertEquals(600, edited.height)
            currentBitmap = edited
        }
    }

    @Test
    fun testNanoBananaServiceGenerateImageFailsGracefullyUnderOfflineStress() {
        runBlocking {
            val prompts = listOf(
                "",
                "Special characters: !@#$$%^&*()",
                "Subway car burner"
            )

            FirebaseApp.clearInstancesForTest()
            try {
                for (prompt in prompts) {
                    NanoBananaService.lastGenerationWasRealAi = true
                    val result = NanoBananaService.generateImage(prompt)
                    assertTrue("generateImage must return Result.failure offline for prompt: '$prompt'", result.isFailure)
                    assertEquals(AI_UNAVAILABLE_MESSAGE, result.exceptionOrNull()?.message)
                    assertFalse(NanoBananaService.lastGenerationWasRealAi)
                }
            } finally {
                ensureTestFirebaseApp()
            }
        }
    }

    @Test
    fun testNanoBananaServiceEditImageFailsGracefullyUnderStress() {
        runBlocking {
            val base = Bitmap.createBitmap(600, 400, Bitmap.Config.ARGB_8888)
            val instructions = listOf(
                "",
                "Add drips",
                "Random gibberish instruction with no recognized keywords"
            )

            FirebaseApp.clearInstancesForTest()
            try {
                for (instruction in instructions) {
                    NanoBananaService.lastGenerationWasRealAi = true
                    val result = NanoBananaService.editImage(base, instruction)
                    assertTrue("editImage must return Result.failure offline for: '$instruction'", result.isFailure)
                    assertEquals(AI_UNAVAILABLE_MESSAGE, result.exceptionOrNull()?.message)
                    assertFalse(NanoBananaService.lastGenerationWasRealAi)
                }
            } finally {
                ensureTestFirebaseApp()
            }
        }
    }

    @Test
    fun testNanoBananaServiceConcurrentStress() {
        runBlocking {
            val base = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888)
            FirebaseApp.clearInstancesForTest()
            try {
                coroutineScope {
                    val deferreds = (0 until 2).map { i ->
                        async {
                            val prompt = "Street art burner iteration $i"
                            val result = NanoBananaService.generateImage(prompt)
                            assertTrue("Concurrent offline generateImage must fail cleanly ($i)", result.isFailure)
                            assertEquals(AI_UNAVAILABLE_MESSAGE, result.exceptionOrNull()?.message)

                            val editResult = NanoBananaService.editImage(base, "Add golden crown and drips")
                            assertTrue("Concurrent offline editImage must fail cleanly ($i)", editResult.isFailure)
                            assertEquals(AI_UNAVAILABLE_MESSAGE, editResult.exceptionOrNull()?.message)
                        }
                    }
                    deferreds.awaitAll()
                }
                assertFalse(NanoBananaService.lastGenerationWasRealAi)
            } finally {
                ensureTestFirebaseApp()
            }
        }
    }
}
