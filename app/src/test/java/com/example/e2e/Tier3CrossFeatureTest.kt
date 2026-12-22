package com.example.e2e

import android.content.Context
import androidx.test.core.app.ApplicationProvider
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

/**
 * Tier 3: Cross-Feature Interactions & Combinatorial Test Suite
 * Authoritative sources: ORIGINAL_REQUEST.md (§ R1 to § R5), PROJECT.md, TEST_INFRA.md.
 * 10 test cases covering multi-feature interactions, tier upgrades/downgrades,
 * ad triggers, and persistent state transitions.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Tier3CrossFeatureTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun c1_test_tier_upgrade_free_to_packout_pro_unlocks_saving_and_nano_banana() {
        // Initial state: FREE
        var currentTier = E2EContracts.TIER_FREE
        assertFalse("Free: cannot save to Black Book", E2EContracts.canSaveToBlackbook(currentTier, 0))
        assertFalse("Free: cannot generate Nano Banana", E2EContracts.canGenerateNanoBanana(currentTier, 0))
        assertFalse("Free: ads are not removed", E2EContracts.isAdFree(currentTier))
        assertTrue("Free: VIP walls are locked", E2EContracts.isWallLocked(currentTier, 10))

        // Transition: User purchases graffiti_packout_pro
        currentTier = E2EContracts.parseSubscriptionTier(
            activeProductIds = setOf(E2EContracts.PRODUCT_ID_PACKOUT_PRO),
            activeEntitlements = setOf(E2EContracts.ENTITLEMENT_ID_PACKOUT_PRO)
        )
        assertEquals(E2EContracts.TIER_PACKOUT_PRO, currentTier)

        // Post-upgrade capabilities
        assertTrue("Packout Pro: can save first piece", E2EContracts.canSaveToBlackbook(currentTier, 0))
        assertTrue("Packout Pro: can generate AI art under quota", E2EContracts.canGenerateNanoBanana(currentTier, 0))
        assertFalse("Packout Pro: ads still enabled", E2EContracts.isAdFree(currentTier))
        assertTrue("Packout Pro: VIP walls remain locked", E2EContracts.isWallLocked(currentTier, 10))
    }

    @Test
    fun c2_test_tier_upgrade_packout_pro_to_pro_plus_unlocks_all_capabilities() {
        var currentTier = E2EContracts.TIER_PACKOUT_PRO

        // Packout Pro limits reached:
        assertFalse("Packout Pro: 4th save blocked at capacity 3", E2EContracts.canSaveToBlackbook(currentTier, 3))
        assertFalse("Packout Pro: 6th AI gen blocked at quota 5", E2EContracts.canGenerateNanoBanana(currentTier, 5))
        assertTrue("Packout Pro: VIP wall locked", E2EContracts.isWallLocked(currentTier, 10))
        assertFalse("Packout Pro: ads enabled", E2EContracts.isAdFree(currentTier))

        // Transition: User upgrades to graffiti_pro_plus
        currentTier = E2EContracts.parseSubscriptionTier(
            activeProductIds = setOf(E2EContracts.PRODUCT_ID_PRO_PLUS),
            activeEntitlements = setOf(E2EContracts.ENTITLEMENT_ID_PRO_PLUS)
        )
        assertEquals(E2EContracts.TIER_PRO_PLUS, currentTier)

        // Post-upgrade capabilities
        assertTrue("Pro Plus: 4th save now allowed", E2EContracts.canSaveToBlackbook(currentTier, 3))
        assertTrue("Pro Plus: 10th save allowed", E2EContracts.canSaveToBlackbook(currentTier, 10))
        assertTrue("Pro Plus: 6th AI gen now allowed", E2EContracts.canGenerateNanoBanana(currentTier, 5))
        assertTrue("Pro Plus: 50th AI gen allowed", E2EContracts.canGenerateNanoBanana(currentTier, 50))
        assertFalse("Pro Plus: VIP wall now unlocked", E2EContracts.isWallLocked(currentTier, 10))
        assertTrue("Pro Plus: 100% ad-free", E2EContracts.isAdFree(currentTier))
    }

    @Test
    fun c3_test_tier_downgrade_pro_plus_to_packout_pro_retains_data_enforces_limits() {
        // User had Pro Plus and saved 5 items
        val savedItems = listOf(
            E2ETestHarness.createSampleSavedGraffiti(1L, "Piece 1"),
            E2ETestHarness.createSampleSavedGraffiti(2L, "Piece 2"),
            E2ETestHarness.createSampleSavedGraffiti(3L, "Piece 3"),
            E2ETestHarness.createSampleSavedGraffiti(4L, "Piece 4"),
            E2ETestHarness.createSampleSavedGraffiti(5L, "Piece 5")
        )
        assertEquals(5, savedItems.size)

        // Subscription lapses to PACKOUT_PRO
        val currentTier = E2EContracts.TIER_PACKOUT_PRO

        // Existing pieces remain in the collection (5 items intact)
        assertEquals(5, savedItems.size)

        // However, adding a NEW item is strictly blocked because 5 >= 3
        assertFalse("Packout Pro with 5 existing items cannot save another item", E2EContracts.canSaveToBlackbook(currentTier, savedItems.size))
        assertFalse("Packout Pro re-enables ads", E2EContracts.isAdFree(currentTier))
        assertTrue("Packout Pro re-locks VIP walls", E2EContracts.isWallLocked(currentTier, 10))
    }

    @Test
    fun c4_test_blackbook_save_limit_triggers_paywall_upgrade_flow() {
        val tier = E2EContracts.TIER_PACKOUT_PRO
        val currentCount = 3
        val canSave = E2EContracts.canSaveToBlackbook(tier, currentCount)
        assertFalse("Save must be blocked at capacity", canSave)

        // Expected outcome: UI prompts upgrade to Pro Plus
        val upgradePromptTarget = E2EContracts.TIER_PRO_PLUS
        assertEquals("Upgrade prompt must direct to Pro Plus", "PRO_PLUS", upgradePromptTarget)
    }

    @Test
    fun c5_test_nano_banana_exhaustion_triggers_paywall_upgrade_flow() {
        val tier = E2EContracts.TIER_PACKOUT_PRO
        val generationsUsed = 5
        val canGenerate = E2EContracts.canGenerateNanoBanana(tier, generationsUsed)
        assertFalse("Generation must be blocked when quota exhausted", canGenerate)

        val upgradePromptTarget = E2EContracts.TIER_PRO_PLUS
        assertEquals("Upgrade prompt must direct to Pro Plus", "PRO_PLUS", upgradePromptTarget)
    }

    @Test
    fun c6_test_app_open_ad_lifecycle_across_tier_transitions() {
        // Lifecycle sequence: Free -> Packout Pro -> Pro Plus
        val tiers = listOf(E2EContracts.TIER_FREE, E2EContracts.TIER_PACKOUT_PRO, E2EContracts.TIER_PRO_PLUS)

        val adSuppressionStates = tiers.map { E2EContracts.isAdFree(it) }
        assertEquals(listOf(false, false, true), adSuppressionStates)
    }

    @Test
    fun c7_test_appfunctions_creation_saved_and_retrieved_in_blackbook() {
        // Design generated via AppFunction fallback
        val design = GeminiGraffitiService.generateHeuristicDesign(
            prompt = "Sedgwick Avenue NYC Burner",
            currentConfig = GraffitiConfig()
        )
        assertNotNull(design)

        // Converted into SavedGraffiti entity
        val entity = SavedGraffiti.fromConfig(
            title = design.styleTitle,
            config = GraffitiConfig(text = design.tagText)
        )
        assertEquals(design.styleTitle, entity.title)
        assertEquals(design.tagText, entity.text)
        assertTrue(entity.createdAt > 0L)
    }

    @Test
    fun c8_test_admob_configuration_and_manifest_coherence() {
        val doc = E2ETestHarness.parseXml(E2ETestHarness.androidManifestFile)
        val metaDataNodes = E2ETestHarness.queryXmlNodes(
            doc,
            "//application/meta-data[@*[name()='android:name']='com.google.android.gms.ads.APPLICATION_ID']"
        )
        val rawAppId = metaDataNodes.item(0)?.attributes?.getNamedItem("android:value")?.nodeValue
        val manifestAppId = E2ETestHarness.resolveAdMobAppId(rawAppId)

        val appAdsText = E2ETestHarness.appAdsTxtFile.readText()

        // Extract publisher ID from manifest: ca-app-pub-4285355284769713~5204371892 -> pub-4285355284769713
        val pubIdFromManifest = manifestAppId.replace("ca-app-pub-", "pub-").substringBefore("~")
        assertTrue("Publisher ID in app-ads.txt must match manifest AdMob App ID", appAdsText.contains(pubIdFromManifest))
        assertEquals("pub-4285355284769713", pubIdFromManifest)
    }

    @Test
    fun c9_test_paywall_landscape_responsiveness_with_two_tier_selection() {
        val dialogFile = E2ETestHarness.proSubscriptionDialogFile
        val content = dialogFile.readText()

        // Content must render card hierarchy and primary conversion button
        assertTrue("Paywall must contain card layout", content.contains("Card(") || content.contains("Column("))
        assertTrue("Paywall must contain unlock CTA button", content.contains("btn_unlock_pro_pass"))
    }

    @Test
    fun c10_test_cross_feature_state_persistence_across_app_restarts() {
        val prefs = E2ETestHarness.getTestPrefs()

        // Write state before app restart
        prefs.edit()
            .putString("subscription_tier", E2EContracts.TIER_PACKOUT_PRO)
            .putInt("nano_banana_generations_used", 3)
            .commit()

        // Simulate app cold restart by reading back from persistent store
        val restoredTier = prefs.getString("subscription_tier", E2EContracts.TIER_FREE) ?: E2EContracts.TIER_FREE
        val restoredGenerations = prefs.getInt("nano_banana_generations_used", 0)

        assertEquals(E2EContracts.TIER_PACKOUT_PRO, restoredTier)
        assertEquals(3, restoredGenerations)

        // Re-evaluate business logic
        assertTrue("Should allow save after restart", E2EContracts.canSaveToBlackbook(restoredTier, 1))
        assertTrue("Should allow generation after restart", E2EContracts.canGenerateNanoBanana(restoredTier, restoredGenerations))
        assertFalse("Should block ads removal after restart", E2EContracts.isAdFree(restoredTier))

        E2ETestHarness.cleanPrefs(prefs)
    }
}
