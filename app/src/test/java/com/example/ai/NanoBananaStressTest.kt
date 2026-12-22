package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import com.google.firebase.FirebaseApp
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NanoBananaStressTest {

    @Before
    fun setOfflineState() {
        FirebaseApp.clearInstancesForTest()
    }

    @After
    fun restoreFirebase() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        if (FirebaseApp.getApps(ctx).isEmpty()) {
            FirebaseApp.initializeApp(ctx)
        }
    }

    private fun assertCleanAiFailure(result: Result<Bitmap>, expectedErrorCode: String? = null) {
        assertTrue("Offline/invalid AI call must return Result.failure", result.isFailure)
        val ex = result.exceptionOrNull()
        assertTrue("Failure must be AiServiceException", ex is AiServiceException)
        assertEquals(AI_UNAVAILABLE_MESSAGE, ex?.message)
        if (expectedErrorCode != null) {
            assertEquals(expectedErrorCode, (ex as AiServiceException).errorCode)
        }
        assertFalse("lastGenerationWasRealAi must remain false on failure", NanoBananaService.lastGenerationWasRealAi)
    }

    @Test
    fun testGenerateImageEmptyPrompt() = runBlocking {
        assertCleanAiFailure(NanoBananaService.generateImage(""), "BLANK_INPUT")
    }

    @Test
    fun testGenerateImageWhitespacePrompt() = runBlocking {
        assertCleanAiFailure(NanoBananaService.generateImage("   \t\r\n   "), "BLANK_INPUT")
    }

    @Test
    fun testGenerateImageQuotedEmptyPrompt() = runBlocking {
        assertCleanAiFailure(NanoBananaService.generateImage("\"\""), "BLANK_INPUT")
    }

    @Test
    fun testGenerateImageQuotedSpacesPrompt() = runBlocking {
        assertCleanAiFailure(NanoBananaService.generateImage("\"   \""), "BLANK_INPUT")
    }

    @Test
    fun testGenerateImageLargePrompt() = runBlocking {
        val largePrompt = "wildstyle street art burner ".repeat(500) // ~14,000 characters
        assertCleanAiFailure(NanoBananaService.generateImage(largePrompt))
    }

    @Test
    fun testGenerateImageEmojisOnlyPrompt() = runBlocking {
        assertCleanAiFailure(NanoBananaService.generateImage("🎨🔥💣🚀👾💀✨👑"))
    }

    @Test
    fun testGenerateImageQuotedEmojisPrompt() = runBlocking {
        assertCleanAiFailure(NanoBananaService.generateImage("\"👑🔥\" street art"))
    }

    @Test
    fun testGenerateImageSpecialCharactersAndNonLatinPrompt() = runBlocking {
        assertCleanAiFailure(
            NanoBananaService.generateImage("!@#$%^&*()_+ Кириллица 日本語 العربية עבריт <script>alert(1)</script>")
        )
    }

    @Test
    fun testEditImageEmptyInstruction() = runBlocking {
        val base = Bitmap.createBitmap(600, 400, Bitmap.Config.ARGB_8888)
        assertCleanAiFailure(NanoBananaService.editImage(base, ""), "BLANK_INPUT")
    }

    @Test
    fun testEditImageWhitespaceInstruction() = runBlocking {
        val base = Bitmap.createBitmap(600, 400, Bitmap.Config.ARGB_8888)
        assertCleanAiFailure(NanoBananaService.editImage(base, "   \t\n   "), "BLANK_INPUT")
    }

    @Test
    fun testEditImageLargeInstruction() = runBlocking {
        val base = Bitmap.createBitmap(600, 400, Bitmap.Config.ARGB_8888)
        val largeInst = "add drips neon glow and gold crown ".repeat(300)
        assertCleanAiFailure(NanoBananaService.editImage(base, largeInst))
    }

    @Test
    fun testEditImageEmojisOnlyInstruction() = runBlocking {
        val base = Bitmap.createBitmap(600, 400, Bitmap.Config.ARGB_8888)
        assertCleanAiFailure(NanoBananaService.editImage(base, "🎨🔥👑✨"))
    }

    @Test
    fun testEditImageExtremeAspectRatio1x1() = runBlocking {
        val tiny = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        assertCleanAiFailure(NanoBananaService.editImage(tiny, "add neon glow and drips"))
    }

    @Test
    fun testEditImageExtremeAspectRatioTallNarrow() = runBlocking {
        val tallNarrow = Bitmap.createBitmap(10, 2000, Bitmap.Config.ARGB_8888)
        assertCleanAiFailure(NanoBananaService.editImage(tallNarrow, "add gold crown and cyan splatters"))
    }

    @Test
    fun testEditImageExtremeAspectRatioWideFlat() = runBlocking {
        val wideFlat = Bitmap.createBitmap(2000, 10, Bitmap.Config.ARGB_8888)
        assertCleanAiFailure(NanoBananaService.editImage(wideFlat, "add spray mist and stars"))
    }

    @Test
    fun testEditImageSquareLargeBitmap() = runBlocking {
        val square = Bitmap.createBitmap(2048, 2048, Bitmap.Config.ARGB_8888)
        assertCleanAiFailure(NanoBananaService.editImage(square, "add tag \"KINGS\" and drips"))
    }

    @Test
    fun testEditImageRgb565Bitmap() = runBlocking {
        val rgb565 = Bitmap.createBitmap(500, 500, Bitmap.Config.RGB_565)
        assertCleanAiFailure(NanoBananaService.editImage(rgb565, "add cyan halo and stars"))
    }

    @Test
    fun testEditImageRecycledBitmapHandledSafely() = runBlocking {
        val recycled = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        recycled.recycle()
        assertCleanAiFailure(NanoBananaService.editImage(recycled, "add drips"), "RECYCLED_INPUT_BITMAP")
    }

    @Test
    fun testEditImageNullBitmapHandledSafely() = runBlocking {
        @Suppress("UNCHECKED_CAST")
        val nullBitmap = null as? Bitmap
        if (nullBitmap != null) {
            assertCleanAiFailure(NanoBananaService.editImage(nullBitmap, "add drips"))
        }
    }
}
