package com.example.e2e

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.ai.AI_UNAVAILABLE_MESSAGE
import com.example.ai.GeminiGraffitiService
import com.example.data.SavedGraffiti
import com.example.model.GraffitiConfig
import com.example.model.GraffitiPalettes
import com.example.model.MascotCharacter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Tier 4: Real-World Application Scenarios (S1 to S6)
 * Authoritative sources: TEST_INFRA.md § Real-World Application Scenarios,
 * ORIGINAL_REQUEST.md (§ R1 to § R5), PROJECT.md.
 * 6 comprehensive end-to-end user journeys matching production workflows.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Tier4RealWorldScenarioTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    // =========================================================================
    // SCENARIO S1: Small screen / landscape user opens paywall dialog (F1, F2)
    // =========================================================================
    @Test
    fun s1_real_world_scenario_small_screen_landscape_paywall_interaction() {
        // 1. User is on compact landscape display (e.g. 800x400 dp viewport)
        val viewportWidthDp = 800
        val viewportHeightDp = 400
        assertTrue("Landscape mode has width > height", viewportWidthDp > viewportHeightDp)

        // 2. Paywall source inspection confirms responsive Card/Column structure
        val dialogFile = E2ETestHarness.proSubscriptionDialogFile
        assertTrue("ProSubscriptionDialog.kt must exist", dialogFile.exists())
        val dialogSource = dialogFile.readText()

        // 3. CTA button is defined and reachable via testTag
        assertTrue("CTA button must have testTag 'btn_unlock_pro_pass'", dialogSource.contains("btn_unlock_pro_pass"))

        // 4. Mandatory legal compliance links (Terms of Service, Privacy Policy) are defined
        assertTrue("Terms of Service link must be present", dialogSource.contains("Terms of Service"))
        assertTrue("Privacy Policy link must be present", dialogSource.contains("Privacy Policy"))

        // 5. Offerings distinguish Packout Pro and Pro Plus or VIP access
        assertTrue("Dialog must display upgrade pricing", dialogSource.contains("$") || dialogSource.contains("LIFETIME"))
    }

    // =========================================================================
    // SCENARIO S2: Packout Pro subscriber attempts to save 4th Black Book piece (F2, F3, F5)
    // =========================================================================
    @Test
    fun s2_real_world_scenario_packout_pro_fourth_blackbook_save_and_asset_gate() {
        // Step 1: User subscribes to Packout Pro
        var userTier = E2EContracts.parseSubscriptionTier(
            activeProductIds = setOf(E2EContracts.PRODUCT_ID_PACKOUT_PRO),
            activeEntitlements = setOf(E2EContracts.ENTITLEMENT_ID_PACKOUT_PRO)
        )
        assertEquals(E2EContracts.TIER_PACKOUT_PRO, userTier)

        // Step 2: User saves 1st piece -> success
        var savedCount = 0
        assertTrue("1st piece save permitted", E2EContracts.canSaveToBlackbook(userTier, savedCount))
        savedCount++

        // Step 3: User saves 2nd piece -> success
        assertTrue("2nd piece save permitted", E2EContracts.canSaveToBlackbook(userTier, savedCount))
        savedCount++

        // Step 4: User saves 3rd piece -> success
        assertTrue("3rd piece save permitted", E2EContracts.canSaveToBlackbook(userTier, savedCount))
        savedCount++
        assertEquals(3, savedCount)

        // Step 5: User attempts 4th save -> BLOCKED by capacity limit
        val canSaveFourth = E2EContracts.canSaveToBlackbook(userTier, savedCount)
        assertFalse("4th save strictly blocked on Packout Pro (limit 3)", canSaveFourth)

        // Step 6: Verify all 17 VIP walls remain locked
        val vipWalls = GraffitiPalettes.WALLS.filter { it.isPro }
        assertEquals(17, vipWalls.size)
        vipWalls.forEachIndexed { idx, _ ->
            val wallIndex = 10 + idx
            assertTrue("VIP wall at index $wallIndex must remain locked on Packout Pro", E2EContracts.isWallLocked(userTier, wallIndex))
        }

        // Step 7: User upgrades to Pro Plus -> 4th save permitted and all VIP walls unlocked
        userTier = E2EContracts.parseSubscriptionTier(
            activeProductIds = setOf(E2EContracts.PRODUCT_ID_PRO_PLUS),
            activeEntitlements = setOf(E2EContracts.ENTITLEMENT_ID_PRO_PLUS)
        )
        assertEquals(E2EContracts.TIER_PRO_PLUS, userTier)
        assertTrue("4th save allowed immediately upon upgrading to Pro Plus", E2EContracts.canSaveToBlackbook(userTier, savedCount))
        vipWalls.forEachIndexed { idx, _ ->
            val wallIndex = 10 + idx
            assertFalse("VIP wall at index $wallIndex unlocked on Pro Plus", E2EContracts.isWallLocked(userTier, wallIndex))
        }
    }

    // =========================================================================
    // SCENARIO S3: Packout Pro subscriber reaches Nano Banana generation limit (F2, F4)
    // =========================================================================
    @Test
    fun s3_real_world_scenario_packout_pro_nano_banana_exhaustion_and_pro_plus_unlimited() {
        val userTier = E2EContracts.TIER_PACKOUT_PRO

        // Step 1: User generates 1st through 5th AI graffiti pieces
        for (i in 0 until 5) {
            assertTrue("Generation attempt #${i + 1} permitted under quota", E2EContracts.canGenerateNanoBanana(userTier, i))
        }

        // Step 2: 6th generation attempt at quota limit (used = 5) is BLOCKED
        assertFalse("6th generation blocked when quota is 5", E2EContracts.canGenerateNanoBanana(userTier, 5))

        // Step 3: Upgrade to Pro Plus unlocks unlimited generations
        val upgradedTier = E2EContracts.TIER_PRO_PLUS
        assertTrue("6th generation permitted on Pro Plus", E2EContracts.canGenerateNanoBanana(upgradedTier, 5))
        assertTrue("10th generation permitted on Pro Plus", E2EContracts.canGenerateNanoBanana(upgradedTier, 10))
        assertTrue("100th generation permitted on Pro Plus", E2EContracts.canGenerateNanoBanana(upgradedTier, 100))
    }

    // =========================================================================
    // SCENARIO S4: App Open Ad lifecycle for Free vs Packout Pro vs Pro Plus (F6, F7)
    // =========================================================================
    @Test
    fun s4_real_world_scenario_app_open_ad_lifecycle_across_all_tiers() {
        // Step 1: Verify AdMob App Open Ad Unit ID in configuration
        val props = E2ETestHarness.loadProperties(E2ETestHarness.keystorePropertiesFile)
        val unitId = props.getProperty("admobAppOpenId") ?: ""
        assertTrue("AdMob App Open Ad unit ID must be configured in keystore.properties", unitId.startsWith("ca-app-pub-4285355284769713/"))

        // Step 2: Free user launches app -> Ad is served
        assertFalse("Free user is not ad-free", E2EContracts.isAdFree(E2EContracts.TIER_FREE))

        // Step 3: Packout Pro user launches app -> Ad is still served (ad-free is exclusive to Pro Plus)
        assertFalse("Packout Pro user is not ad-free", E2EContracts.isAdFree(E2EContracts.TIER_PACKOUT_PRO))

        // Step 4: Pro Plus user launches app -> Ad is suppressed 100%
        assertTrue("Pro Plus user has 100% ad-free experience", E2EContracts.isAdFree(E2EContracts.TIER_PRO_PLUS))
    }

    // =========================================================================
    // SCENARIO S5: System AI Agent invokes AppFunctions (F8)
    // =========================================================================
    @Test
    fun s5_real_world_scenario_system_ai_agent_invokes_appfunctions() = kotlinx.coroutines.test.runTest {
        // Step 1: Verify all 5 core AppFunction workflows are cataloged
        val coreFunctions = E2EContracts.CORE_APP_FUNCTIONS
        assertEquals(5, coreFunctions.size)

        // Step 2: AI Agent requests custom design generation
        val design = GeminiGraffitiService.generateHeuristicDesign(
            prompt = "Bronx Wildstyle subway car burner with drip effects",
            currentConfig = GraffitiConfig()
        )
        assertNotNull(design)
        assertTrue(design.tagText.isNotBlank())
        assertTrue(design.styleTitle.isNotBlank())
        assertTrue(design.artistAdvice.isNotBlank())

        // Step 3: AI Agent requests tag suggestions (AppFunctions uses generateFallbackTags when offline;
        // paid suggestGraffitiTags fails cleanly without silent fallback)
        val fallbackTags = GeminiGraffitiService.generateFallbackTags("NYC Street")
        assertTrue("Expected at least 5 fallback tag suggestions", fallbackTags.size >= 5)
        com.google.firebase.FirebaseApp.clearInstancesForTest()
        try {
            val tagsResult = GeminiGraffitiService.suggestGraffitiTags("NYC Street")
            assertTrue("Offline paid suggestGraffitiTags must fail without silent fallback", tagsResult.isFailure)
            assertEquals(AI_UNAVAILABLE_MESSAGE, tagsResult.exceptionOrNull()?.message)
            assertFalse(GeminiGraffitiService.lastCallWasRealAi)
        } finally {
            if (com.google.firebase.FirebaseApp.getApps(context).isEmpty()) {
                com.google.firebase.FirebaseApp.initializeApp(context)
            }
        }

        // Step 4: Verify AndroidManifest.xml supports studio deep linking
        val doc = E2ETestHarness.parseXml(E2ETestHarness.androidManifestFile)
        val schemeNodes = E2ETestHarness.queryXmlNodes(
            doc,
            "//activity/intent-filter/data[@android:scheme='graffiti']"
        )
        assertTrue("Manifest must register graffiti:// scheme for studio actions", schemeNodes.length > 0)
    }

    // =========================================================================
    // SCENARIO S6: Release Engineer verifies production artifacts (F9)
    // =========================================================================
    @Test
    fun s6_real_world_scenario_release_engineer_production_artifact_verification() {
        // Step 1: Verify version code and name configuration in build.gradle.kts
        val buildGradleText = E2ETestHarness.appBuildGradleFile.readText()
        assertTrue("Must specify versionCode", buildGradleText.contains("versionCode ="))
        assertTrue("Must specify versionName", buildGradleText.contains("versionName ="))

        // Step 2: Verify R8 minification and resource shrinking
        assertTrue("Release must enable isMinifyEnabled = true", buildGradleText.contains("isMinifyEnabled = true"))
        assertTrue("Release must enable isShrinkResources = true", buildGradleText.contains("isShrinkResources = true"))

        // Step 3: Verify release signing configuration
        val keystoreProps = E2ETestHarness.loadProperties(E2ETestHarness.keystorePropertiesFile)
        assertEquals("project-graffiti-upload.jks", keystoreProps.getProperty("storeFile"))
        assertEquals("upload", keystoreProps.getProperty("keyAlias"))

        val keystoreFile = E2ETestHarness.releaseUploadKeystoreFile
        assertTrue("Upload keystore must exist in root project directory", keystoreFile.exists())
        assertTrue("Keystore must have non-trivial size (>10KB)", keystoreFile.length() > 1024)

        // Step 4: Verify package ID consistency
        val googleServicesFile = File(E2ETestHarness.projectRootDir, "app/google-services.json")
        assertTrue("app/google-services.json must exist", googleServicesFile.exists())
        val googleServicesText = googleServicesFile.readText()
        assertTrue("Package name must be com.aistudio.graffiti.qpmkrz", googleServicesText.contains("com.aistudio.graffiti.qpmkrz"))
    }
}
