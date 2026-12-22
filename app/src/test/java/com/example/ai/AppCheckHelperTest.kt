package com.example.ai

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.example.BuildConfig
import com.example.GraffitiApp
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppCheckHelperTest {

    @Test
    fun testConfigureAppCheckIdempotence() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        // First call
        configureAppCheck(context, null)
        assertTrue(isAppCheckConfigured())

        // Second call with intent should execute without error
        val intent = Intent().apply {
            putExtra("FIREBASE_APPCHECK_DEBUG_TOKEN", "mock-debug-token-12345")
        }
        configureAppCheck(context, intent)
        assertTrue(isAppCheckConfigured())
    }

    @Test
    fun testGraffitiAppOnCreateConfiguresAppCheckBeforeAnyAiCall() {
        val app = ApplicationProvider.getApplicationContext<GraffitiApp>()
        // Reset isConfigured flag via reflection to verify GraffitiApp.onCreate() actively configures it
        val helperClass = Class.forName("com.example.ai.AppCheckHelperKt")
        val isConfiguredField = helperClass.getDeclaredField("isConfigured").apply { isAccessible = true }
        val flag = isConfiguredField.get(null) as AtomicBoolean
        flag.set(false)
        assertFalse("Precondition: AppCheck flag reset", isAppCheckConfigured())

        app.onCreate()
        assertTrue("GraffitiApp.onCreate() must configure App Check immediately", isAppCheckConfigured())
    }

    @Test
    fun testDebugVsReleaseProviderGatingContract() {
        assertTrue("Unit tests execute against debug BuildConfig", BuildConfig.DEBUG)
        val debugFactory = getDebugAppCheckProviderFactory()
        assertNotNull("Debug variant bridge must supply DebugAppCheckProviderFactory", debugFactory)
        assertTrue(debugFactory is DebugAppCheckProviderFactory)

        // Verify release AppCheckProviderBridge returns null and build.gradle.kts scopes debug artifact to debugImplementation
        val projectRoot = generateSequence(File(System.getProperty("user.dir") ?: ".")) { it.parentFile }
            .firstOrNull { File(it, "app/build.gradle.kts").exists() }
        assertNotNull("Project root with app/build.gradle.kts must be discoverable", projectRoot)

        val releaseBridge = File(projectRoot!!, "app/src/release/java/com/example/ai/AppCheckProviderBridge.kt").readText()
        assertFalse("Release bridge must NOT import DebugAppCheckProviderFactory", releaseBridge.contains("import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory"))
        assertFalse("Release bridge must NOT reference DebugAppCheckProviderFactory.getInstance", releaseBridge.contains("DebugAppCheckProviderFactory.getInstance"))
        assertTrue("Release bridge must return null", releaseBridge.contains("= null"))

        val gradleText = File(projectRoot, "app/build.gradle.kts").readText()
        assertTrue("firebase-appcheck-debug must be debugImplementation only", gradleText.contains("debugImplementation(libs.firebase.appcheck.debug)"))
        assertFalse("firebase-appcheck-debug must NOT use implementation(...)", gradleText.contains("implementation(libs.firebase.appcheck.debug)"))
        assertTrue("firebase-appcheck-playintegrity must remain configured", gradleText.contains("implementation(libs.firebase.appcheck.playintegrity)"))
    }
}
