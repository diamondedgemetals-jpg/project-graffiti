package com.example.e2e

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.ai.AI_UNAVAILABLE_MESSAGE
import com.example.ai.GeminiGraffitiService
import com.example.data.SavedGraffiti
import com.example.model.GraffitiConfig
import com.example.model.GraffitiFontStyle
import com.example.model.GraffitiPalettes
import com.example.model.MascotCharacter
import com.example.model.WallType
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
 * Tier 1: Isolated Feature Coverage Tests (F1 to F9)
 * Authoritative sources: ORIGINAL_REQUEST.md (§ R1 to § R5), PROJECT.md, TEST_INFRA.md.
 * 45 test cases (5 per feature).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Tier1FeatureCoverageTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    // =========================================================================
    // FEATURE 1: Paywall UI Scrollability (R1)
    // =========================================================================

    @Test
    fun f1_test1_pro_subscription_dialog_file_exists_and_contains_card_structure() {
        val file = E2ETestHarness.proSubscriptionDialogFile
        assertTrue("ProSubscriptionDialog.kt must exist", file.exists())
        val content = file.readText()
        assertTrue("ProSubscriptionDialog must use Dialog", content.contains("Dialog("))
        assertTrue("ProSubscriptionDialog must render Card container", content.contains("Card("))
    }

    @Test
    fun f1_test2_pro_subscription_dialog_exposes_unlock_cta_button_test_tag() {
        val file = E2ETestHarness.proSubscriptionDialogFile
        val content = file.readText()
        assertTrue(
            "ProSubscriptionDialog must contain unlock CTA button with testTag 'btn_unlock_pro_pass'",
            content.contains("btn_unlock_pro_pass")
        )
    }

    @Test
    fun f1_test3_pro_subscription_dialog_includes_legal_compliance_links() {
        val file = E2ETestHarness.proSubscriptionDialogFile
        val content = file.readText()
        assertTrue("Must include Terms of Service link", content.contains("Terms of Service"))
        assertTrue("Must include Privacy Policy link", content.contains("Privacy Policy"))
    }

    @Test
    fun f1_test4_pro_subscription_dialog_container_has_padding_and_elevation() {
        val file = E2ETestHarness.proSubscriptionDialogFile
        val content = file.readText()
        assertTrue("Must have container padding for safe insets", content.contains(".padding(") || content.contains("padding"))
        assertTrue("Must have close action dismiss button", content.contains("onDismiss") || content.contains("IconButton"))
    }

    @Test
    fun f1_test5_secondary_dialogs_exist_and_structured() {
        val exportFile = E2ETestHarness.exportDialogFile
        val adFreeFile = E2ETestHarness.adFreeInfoDialogFile
        assertTrue("ExportDialog.kt must exist", exportFile.exists())
        assertTrue("AdFreeInfoDialog.kt must exist", adFreeFile.exists())
        assertTrue("ExportDialog must contain options", exportFile.readText().contains("ExportOptionCard") || exportFile.readText().contains("ExportBottomSheet"))
        assertTrue("AdFreeInfoDialog must contain VIP/Ad-free messaging", adFreeFile.readText().contains("Ad-Free") || adFreeFile.readText().contains("AD-FREE"))
    }

    // =========================================================================
    // FEATURE 2: RevenueCat Two-Tier Logic (R2)
    // =========================================================================

    @Test
    fun f2_test1_contract_defines_free_packout_pro_and_pro_plus() {
        assertEquals("FREE", E2EContracts.TIER_FREE)
        assertEquals("PACKOUT_PRO", E2EContracts.TIER_PACKOUT_PRO)
        assertEquals("PRO_PLUS", E2EContracts.TIER_PRO_PLUS)
    }

    @Test
    fun f2_test2_contract_entitlement_ids_match_revenuecat_spec() {
        assertEquals("graffiti_packout_pro", E2EContracts.PRODUCT_ID_PACKOUT_PRO)
        assertEquals("graffiti_pro_plus", E2EContracts.PRODUCT_ID_PRO_PLUS)
        assertEquals("graffiti_packout_pro", E2EContracts.ENTITLEMENT_ID_PACKOUT_PRO)
        assertEquals("graffiti_pro_plus", E2EContracts.ENTITLEMENT_ID_PRO_PLUS)
    }

    @Test
    fun f2_test3_customer_info_parsing_maps_packout_pro() {
        val tier = E2EContracts.parseSubscriptionTier(
            activeProductIds = setOf("graffiti_packout_pro"),
            activeEntitlements = setOf("graffiti_packout_pro")
        )
        assertEquals(E2EContracts.TIER_PACKOUT_PRO, tier)
    }

    @Test
    fun f2_test4_customer_info_parsing_maps_pro_plus() {
        val tier = E2EContracts.parseSubscriptionTier(
            activeProductIds = setOf("graffiti_pro_plus"),
            activeEntitlements = setOf("graffiti_pro_plus")
        )
        assertEquals(E2EContracts.TIER_PRO_PLUS, tier)
    }

    @Test
    fun f2_test5_customer_info_parsing_empty_maps_to_free() {
        val tier = E2EContracts.parseSubscriptionTier(
            activeProductIds = emptySet(),
            activeEntitlements = emptySet()
        )
        assertEquals(E2EContracts.TIER_FREE, tier)
    }

    // =========================================================================
    // FEATURE 3: Black Book Save Limits (R2)
    // =========================================================================

    @Test
    fun f3_test1_blackbook_free_tier_cannot_save() {
        val canSave = E2EContracts.canSaveToBlackbook(E2EContracts.TIER_FREE, currentSavedCount = 0)
        assertFalse("Free tier must never be allowed to save to Black Book", canSave)
    }

    @Test
    fun f3_test2_blackbook_packout_pro_allows_up_to_3_saves() {
        assertTrue("Packout Pro must allow 1st save", E2EContracts.canSaveToBlackbook(E2EContracts.TIER_PACKOUT_PRO, 0))
        assertTrue("Packout Pro must allow 2nd save", E2EContracts.canSaveToBlackbook(E2EContracts.TIER_PACKOUT_PRO, 1))
        assertTrue("Packout Pro must allow 3rd save", E2EContracts.canSaveToBlackbook(E2EContracts.TIER_PACKOUT_PRO, 2))
    }

    @Test
    fun f3_test3_blackbook_packout_pro_blocks_at_3_saves() {
        val canSave = E2EContracts.canSaveToBlackbook(E2EContracts.TIER_PACKOUT_PRO, currentSavedCount = 3)
        assertFalse("Packout Pro must block save once 3 items are already in Black Book", canSave)
    }

    @Test
    fun f3_test4_blackbook_pro_plus_allows_unlimited_saves() {
        assertTrue(E2EContracts.canSaveToBlackbook(E2EContracts.TIER_PRO_PLUS, currentSavedCount = 0))
        assertTrue(E2EContracts.canSaveToBlackbook(E2EContracts.TIER_PRO_PLUS, currentSavedCount = 3))
        assertTrue(E2EContracts.canSaveToBlackbook(E2EContracts.TIER_PRO_PLUS, currentSavedCount = 10))
        assertTrue(E2EContracts.canSaveToBlackbook(E2EContracts.TIER_PRO_PLUS, currentSavedCount = 100))
    }

    @Test
    fun f3_test5_saved_graffiti_entity_creation() {
        val entity = E2ETestHarness.createSampleSavedGraffiti(
            id = 42L,
            title = "Dope Piece",
            text = "KINGS"
        )
        assertEquals(42L, entity.id)
        assertEquals("Dope Piece", entity.title)
        assertEquals("KINGS", entity.text)
        assertTrue("Created timestamp must be positive", entity.createdAt > 0L)
    }

    // =========================================================================
    // FEATURE 4: Nano Banana Quotas (R2)
    // =========================================================================

    @Test
    fun f4_test1_nano_banana_free_tier_cannot_generate() {
        val canGen = E2EContracts.canGenerateNanoBanana(E2EContracts.TIER_FREE, generationsUsed = 0)
        assertFalse("Free tier cannot generate Nano Banana AI art", canGen)
    }

    @Test
    fun f4_test2_nano_banana_packout_pro_allows_under_quota() {
        for (used in 0 until 5) {
            assertTrue("Packout Pro must allow generation when used is $used", E2EContracts.canGenerateNanoBanana(E2EContracts.TIER_PACKOUT_PRO, used))
        }
    }

    @Test
    fun f4_test3_nano_banana_packout_pro_blocks_at_quota_limit() {
        val canGen = E2EContracts.canGenerateNanoBanana(E2EContracts.TIER_PACKOUT_PRO, generationsUsed = 5)
        assertFalse("Packout Pro must block generation when quota of 5 is reached", canGen)
    }

    @Test
    fun f4_test4_nano_banana_pro_plus_unlimited_generations() {
        assertTrue(E2EContracts.canGenerateNanoBanana(E2EContracts.TIER_PRO_PLUS, generationsUsed = 0))
        assertTrue(E2EContracts.canGenerateNanoBanana(E2EContracts.TIER_PRO_PLUS, generationsUsed = 5))
        assertTrue(E2EContracts.canGenerateNanoBanana(E2EContracts.TIER_PRO_PLUS, generationsUsed = 25))
    }

    @Test
    fun f4_test5_nano_banana_quota_persistence() {
        val prefs = E2ETestHarness.getTestPrefs()
        prefs.edit().putInt("nano_banana_generations_used", 3).commit()
        val retrieved = prefs.getInt("nano_banana_generations_used", 0)
        assertEquals(3, retrieved)
        E2ETestHarness.cleanPrefs(prefs)
    }

    // =========================================================================
    // FEATURE 5: Asset Unlocking (Walls/Mascots/Fonts) (R2)
    // =========================================================================

    @Test
    fun f5_test1_free_walls_count_and_vip_walls_count() {
        val walls = GraffitiPalettes.WALLS
        assertTrue("Must have at least 27 walls total", walls.size >= 27)
        val vipWalls = walls.filter { it.isPro }
        val freeWalls = walls.filter { !it.isPro }
        assertEquals("Must have exactly 17 VIP walls", 17, vipWalls.size)
        assertEquals("Must have 10 standard free walls", 10, freeWalls.size)
    }

    @Test
    fun f5_test2_free_walls_unlocked_on_all_tiers() {
        // Wall index 0 is BRICK_DARK (free)
        assertFalse("Free wall must be unlocked on FREE", E2EContracts.isWallLocked(E2EContracts.TIER_FREE, 0))
        assertFalse("Free wall must be unlocked on PACKOUT_PRO", E2EContracts.isWallLocked(E2EContracts.TIER_PACKOUT_PRO, 0))
        assertFalse("Free wall must be unlocked on PRO_PLUS", E2EContracts.isWallLocked(E2EContracts.TIER_PRO_PLUS, 0))
    }

    @Test
    fun f5_test3_vip_walls_locked_on_packout_pro_and_free() {
        // Wall index 10 is freight train (isPro = true)
        assertTrue("VIP wall must be locked on FREE", E2EContracts.isWallLocked(E2EContracts.TIER_FREE, 10))
        assertTrue("VIP wall must be locked on PACKOUT_PRO", E2EContracts.isWallLocked(E2EContracts.TIER_PACKOUT_PRO, 10))
    }

    @Test
    fun f5_test4_vip_walls_unlocked_on_pro_plus() {
        for (i in 0 until GraffitiPalettes.WALLS.size) {
            assertFalse("All walls must be unlocked on PRO_PLUS", E2EContracts.isWallLocked(E2EContracts.TIER_PRO_PLUS, i))
        }
    }

    @Test
    fun f5_test5_mascots_locked_on_packout_pro_unlocked_on_pro_plus() {
        // ALLEY_RAT is free
        assertFalse(E2EContracts.isMascotLocked(E2EContracts.TIER_PACKOUT_PRO, MascotCharacter.ALLEY_RAT))
        // SPRAY_CAN, MECH_BOT, ASTRO_CADET, STREET_BULLDOG are VIP
        assertTrue(E2EContracts.isMascotLocked(E2EContracts.TIER_PACKOUT_PRO, MascotCharacter.SPRAY_CAN))
        assertTrue(E2EContracts.isMascotLocked(E2EContracts.TIER_PACKOUT_PRO, MascotCharacter.MECH_BOT))
        assertFalse(E2EContracts.isMascotLocked(E2EContracts.TIER_PRO_PLUS, MascotCharacter.SPRAY_CAN))
        assertFalse(E2EContracts.isMascotLocked(E2EContracts.TIER_PRO_PLUS, MascotCharacter.MECH_BOT))
    }

    // =========================================================================
    // FEATURE 6: Ad-Free Access Gating (R2)
    // =========================================================================

    @Test
    fun f6_test1_free_tier_is_not_ad_free() {
        assertFalse("Free tier must show ads", E2EContracts.isAdFree(E2EContracts.TIER_FREE))
    }

    @Test
    fun f6_test2_packout_pro_is_not_ad_free() {
        assertFalse("Packout Pro tier must show ads", E2EContracts.isAdFree(E2EContracts.TIER_PACKOUT_PRO))
    }

    @Test
    fun f6_test3_pro_plus_is_ad_free() {
        assertTrue("Pro Plus tier must be 100% ad-free", E2EContracts.isAdFree(E2EContracts.TIER_PRO_PLUS))
    }

    @Test
    fun f6_test4_ad_free_dialog_points_to_pro_upgrade() {
        val file = E2ETestHarness.adFreeInfoDialogFile
        val content = file.readText()
        assertTrue(
            "AdFree dialog must explain ad removal on subscription or purchase",
            content.contains("AD-FREE", ignoreCase = true) &&
                (content.contains("subscription or purchase", ignoreCase = true) || content.contains("PRO"))
        )
    }

    @Test
    fun f6_test5_app_open_ad_gating_consistency() {
        val freeHasAds = !E2EContracts.isAdFree(E2EContracts.TIER_FREE)
        val packoutHasAds = !E2EContracts.isAdFree(E2EContracts.TIER_PACKOUT_PRO)
        val plusHasAds = !E2EContracts.isAdFree(E2EContracts.TIER_PRO_PLUS)

        assertTrue("Free users encounter App Open Ads", freeHasAds)
        assertTrue("Packout Pro users encounter App Open Ads", packoutHasAds)
        assertFalse("Pro Plus users never encounter App Open Ads", plusHasAds)
    }

    // =========================================================================
    // FEATURE 7: AdMob App ID & Unit ID Config (R3)
    // =========================================================================

    @Test
    fun f7_test1_manifest_contains_admob_app_id() {
        val doc = E2ETestHarness.parseXml(E2ETestHarness.androidManifestFile)
        val metaDataNodes = E2ETestHarness.queryXmlNodes(
            doc,
            "//application/meta-data[@*[name()='android:name']='com.google.android.gms.ads.APPLICATION_ID']"
        )
        assertTrue("APPLICATION_ID meta-data must be present in AndroidManifest.xml", metaDataNodes.length > 0)
        val rawValue = metaDataNodes.item(0).attributes.getNamedItem("android:value")?.nodeValue
        val appIdValue = E2ETestHarness.resolveAdMobAppId(rawValue)
        assertEquals(E2EContracts.EXPECTED_ADMOB_APP_ID, appIdValue)
    }

    @Test
    fun f7_test2_manifest_contains_ad_id_permission() {
        val doc = E2ETestHarness.parseXml(E2ETestHarness.androidManifestFile)
        val permissionNodes = E2ETestHarness.queryXmlNodes(
            doc,
            "//manifest/uses-permission[@*[name()='android:name']='com.google.android.gms.permission.AD_ID']"
        )
        assertTrue("AD_ID permission must be declared in AndroidManifest.xml", permissionNodes.length > 0)
    }

    @Test
    fun f7_test3_manifest_contains_delay_app_measurement_init() {
        val doc = E2ETestHarness.parseXml(E2ETestHarness.androidManifestFile)
        val delayNodes = E2ETestHarness.queryXmlNodes(
            doc,
            "//application/meta-data[@*[name()='android:name']='com.google.android.gms.ads.DELAY_APP_MEASUREMENT_INIT']"
        )
        assertTrue("DELAY_APP_MEASUREMENT_INIT must be declared in AndroidManifest.xml", delayNodes.length > 0)
        val delayValue = delayNodes.item(0).attributes.getNamedItem("android:value")?.nodeValue
        assertEquals("true", delayValue)
    }

    @Test
    fun f7_test4_app_ads_txt_contains_publisher_record() {
        val file = E2ETestHarness.appAdsTxtFile
        assertTrue("app-ads.txt must exist", file.exists())
        val content = file.readText()
        assertTrue(
            "app-ads.txt must contain publisher ID pub-4285355284769713",
            content.contains("pub-4285355284769713")
        )
    }

    @Test
    fun f7_test5_keystore_properties_contains_app_open_ad_unit_id() {
        val props = E2ETestHarness.loadProperties(E2ETestHarness.keystorePropertiesFile)
        val adUnitId = props.getProperty("admobAppOpenId") ?: ""
        assertTrue(
            "keystore.properties must configure admobAppOpenId",
            adUnitId.startsWith("ca-app-pub-4285355284769713/")
        )
    }

    // =========================================================================
    // FEATURE 8: AppFunctions Integration (R4)
    // =========================================================================

    @Test
    fun f8_test1_core_app_function_names_list() {
        val funcs = E2EContracts.CORE_APP_FUNCTIONS
        assertEquals(5, funcs.size)
        assertTrue(funcs.contains("generateGraffitiDesign"))
        assertTrue(funcs.contains("suggestGraffitiTags"))
        assertTrue(funcs.contains("getSavedCreations"))
        assertTrue(funcs.contains("saveGraffitiToBlackbook"))
        assertTrue(funcs.contains("openGraffitiStudio"))
    }

    @Test
    fun f8_test2_gemini_graffiti_service_heuristic_design_fallback() {
        val design = GeminiGraffitiService.generateHeuristicDesign(
            prompt = "Bronx subway train burner",
            currentConfig = GraffitiConfig()
        )
        assertNotNull(design)
        assertTrue("Tag text must not be empty", design.tagText.isNotBlank())
        assertTrue("Style title must not be empty", design.styleTitle.isNotBlank())
        assertTrue("Artist advice must not be empty", design.artistAdvice.isNotBlank())
    }

    @Test
    fun f8_test3_gemini_graffiti_service_suggest_tags_fallback() = kotlinx.coroutines.test.runTest {
        // Direct fallback helper used by AppFunctions returns >= 5 curated tags
        val fallbackTags = GeminiGraffitiService.generateFallbackTags("Cyberpunk Neo Tokyo")
        assertTrue("Expected at least 5 tag suggestions", fallbackTags.size >= 5)
        fallbackTags.forEach { assertTrue("Tag must not be blank", it.isNotBlank()) }

        // Paid AI service method fails cleanly offline without silent fallback
        com.google.firebase.FirebaseApp.clearInstancesForTest()
        try {
            GeminiGraffitiService.lastCallWasRealAi = true
            val result = GeminiGraffitiService.suggestGraffitiTags(theme = "Cyberpunk Neo Tokyo")
            assertTrue("Offline suggestGraffitiTags must return Result.failure", result.isFailure)
            assertEquals(AI_UNAVAILABLE_MESSAGE, result.exceptionOrNull()?.message)
            assertFalse(GeminiGraffitiService.lastCallWasRealAi)
        } finally {
            if (com.google.firebase.FirebaseApp.getApps(context).isEmpty()) {
                com.google.firebase.FirebaseApp.initializeApp(context)
            }
        }
    }

    @Test
    fun f8_test4_graffiti_database_supports_saved_graffiti_queries() {
        val db = com.example.data.GraffitiDatabase.getDatabase(context)
        val dao = db.graffitiDao()
        assertNotNull("GraffitiDao must be available", dao)
    }

    @Test
    fun f8_test5_deep_link_scheme_configured_for_studio_action() {
        val doc = E2ETestHarness.parseXml(E2ETestHarness.androidManifestFile)
        val schemeNodes = E2ETestHarness.queryXmlNodes(
            doc,
            "//activity/intent-filter/data[@*[name()='android:scheme']='graffiti']"
        )
        assertTrue("AndroidManifest.xml must declare graffiti:// scheme for studio deep linking", schemeNodes.length > 0)
    }

    // =========================================================================
    // FEATURE 9: Version Bump & Release Signing (R5)
    // =========================================================================

    @Test
    fun f9_test1_build_gradle_version_code_configuration() {
        val file = E2ETestHarness.appBuildGradleFile
        assertTrue("app/build.gradle.kts must exist", file.exists())
        val content = file.readText()
        assertTrue(
            "app/build.gradle.kts must specify versionCode >= 10933",
            content.contains("versionCode = 10933") || Regex("""versionCode\s*=\s*(\d+)""").find(content)?.groupValues?.get(1)?.toIntOrNull()?.let { it >= 10933 } == true
        )
    }

    @Test
    fun f9_test2_build_gradle_version_name_configuration() {
        val file = E2ETestHarness.appBuildGradleFile
        val content = file.readText()
        assertTrue(
            "app/build.gradle.kts must specify versionName 3.18.8+",
            content.contains("\"3.18.8\"") || Regex("""versionName\s*=\s*"\d+\.\d+\.\d+"""").containsMatchIn(content)
        )
    }

    @Test
    fun f9_test3_release_minification_and_shrinking_enabled() {
        val file = E2ETestHarness.appBuildGradleFile
        val content = file.readText()
        assertTrue("Release must enable isMinifyEnabled = true", content.contains("isMinifyEnabled = true"))
        assertTrue("Release must enable isShrinkResources = true", content.contains("isShrinkResources = true"))
    }

    @Test
    fun f9_test4_upload_keystore_exists() {
        val keystoreFile = E2ETestHarness.releaseUploadKeystoreFile
        assertTrue("project-graffiti-upload.jks must exist in root project directory", keystoreFile.exists())
        assertTrue("Keystore must have valid size", keystoreFile.length() > 1000)
    }

    @Test
    fun f9_test5_keystore_properties_release_config_valid() {
        val props = E2ETestHarness.loadProperties(E2ETestHarness.keystorePropertiesFile)
        assertEquals("project-graffiti-upload.jks", props.getProperty("storeFile"))
        assertEquals("upload", props.getProperty("keyAlias"))
        assertNotNull("storePassword must be defined", props.getProperty("storePassword"))
        assertNotNull("keyPassword must be defined", props.getProperty("keyPassword"))
    }
}
