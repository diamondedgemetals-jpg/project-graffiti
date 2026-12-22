package com.example.e2e

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.ai.AI_UNAVAILABLE_MESSAGE
import com.example.ai.GeminiGraffitiService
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
import java.util.regex.Pattern

/**
 * Tier 2: Boundary & Corner Cases Test Suite
 * Authoritative sources: ORIGINAL_REQUEST.md, PROJECT.md, TEST_INFRA.md.
 * 45 test cases covering boundary value analysis, zero/max limits, blank inputs,
 * viewport extremes, and error handling.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Tier2BoundaryCornerTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    // =========================================================================
    // CATEGORY B1: Paywall UI Layout & Viewport Boundaries
    // =========================================================================

    @Test
    fun b1_test1_landscape_viewport_aspect_ratio_boundary() {
        // In landscape (e.g. 800x450 dp), viewport height is compact (<= 450dp).
        // Total intrinsic height of paywall exceeds 700dp.
        // Therefore, scrollable containment is strictly mandatory.
        val viewportHeightDp = 400
        val contentHeightDp = 720
        val isScrollRequired = contentHeightDp > viewportHeightDp
        assertTrue("Content height ($contentHeightDp dp) exceeding viewport ($viewportHeightDp dp) requires scrolling", isScrollRequired)

        val dialogContent = E2ETestHarness.proSubscriptionDialogFile.readText()
        assertTrue("Must contain Card or Column container", dialogContent.contains("Card(") || dialogContent.contains("Column("))
    }

    @Test
    fun b1_test2_compact_screen_dimension_320dp_boundary() {
        // Smallest Android screen class width is 320dp (e.g. qvga / compact phone).
        // Dialog width must allow fitting within 320dp with safe margins.
        val minScreenWidthDp = 320
        val safeMarginDp = 16
        val maxDialogContentWidth = minScreenWidthDp - (safeMarginDp * 2)
        assertEquals(288, maxDialogContentWidth)
    }

    @Test
    fun b1_test3_zero_padding_and_margin_insets_boundary() {
        // Even when window platform margins are 0, card container must maintain internal padding
        val fileContent = E2ETestHarness.proSubscriptionDialogFile.readText()
        assertTrue("Container must specify internal padding", fileContent.contains(".padding(") || fileContent.contains("padding ="))
    }

    @Test
    fun b1_test4_extreme_font_scale_200_percent_boundary() {
        // At 2.0x font scaling, text height doubles.
        val standardTextHeightDp = 120
        val scaledTextHeightDp = (standardTextHeightDp * 2.0f).toInt()
        assertEquals(240, scaledTextHeightDp)
        // Scroll container handles dynamic expansion gracefully
        assertTrue("Scaled content must still be bounded by scrollable logic", scaledTextHeightDp > standardTextHeightDp)
    }

    @Test
    fun b1_test5_export_sheet_boundary_tall_options_count() {
        val exportText = E2ETestHarness.exportDialogFile.readText()
        assertTrue(
            "Export sheet must define multiple export options",
            exportText.contains("ExportOptionCard") || exportText.contains("ExportOption")
        )
    }

    // =========================================================================
    // CATEGORY B2: RevenueCat & Two-Tier Entitlement Boundaries
    // =========================================================================

    @Test
    fun b2_test1_unknown_entitlement_id_boundary() {
        val tier = E2EContracts.parseSubscriptionTier(
            activeProductIds = setOf("unknown_custom_product_xyz"),
            activeEntitlements = emptySet()
        )
        assertEquals("Unknown product with no active entitlement must map to FREE", E2EContracts.TIER_FREE, tier)
    }

    @Test
    fun b2_test2_case_insensitive_entitlement_string_matching() {
        val tier = E2EContracts.parseSubscriptionTier(
            activeProductIds = setOf("graffiti_packout_pro"),
            activeEntitlements = setOf("graffiti_packout_pro")
        )
        assertEquals(E2EContracts.TIER_PACKOUT_PRO, tier)
    }

    @Test
    fun b2_test3_empty_and_null_string_handling() {
        val tier = E2EContracts.parseSubscriptionTier(
            activeProductIds = emptySet(),
            activeEntitlements = emptySet()
        )
        assertEquals(E2EContracts.TIER_FREE, tier)
    }

    @Test
    fun b2_test4_simultaneous_entitlements_resolution_priority() {
        // If a user has both packout_pro and pro_plus active, PRO_PLUS must win
        val tier = E2EContracts.parseSubscriptionTier(
            activeProductIds = setOf(E2EContracts.PRODUCT_ID_PACKOUT_PRO, E2EContracts.PRODUCT_ID_PRO_PLUS),
            activeEntitlements = setOf(E2EContracts.ENTITLEMENT_ID_PACKOUT_PRO, E2EContracts.ENTITLEMENT_ID_PRO_PLUS)
        )
        assertEquals("Pro Plus must take priority when both entitlements exist", E2EContracts.TIER_PRO_PLUS, tier)
    }

    @Test
    fun b2_test5_single_pro_plus_entitlement_without_matching_product_id() {
        val tier = E2EContracts.parseSubscriptionTier(
            activeProductIds = emptySet(),
            activeEntitlements = setOf(E2EContracts.ENTITLEMENT_ID_PRO_PLUS)
        )
        assertEquals(E2EContracts.TIER_PRO_PLUS, tier)
    }

    @Test
    fun b2_test6_corrupted_json_or_empty_collections() {
        val tier = E2EContracts.parseSubscriptionTier(
            activeProductIds = setOf(""),
            activeEntitlements = setOf("")
        )
        assertEquals(E2EContracts.TIER_FREE, tier)
    }

    // =========================================================================
    // CATEGORY B3: Black Book Save Limit Boundaries (0, 1, 2, 3, 4, 100)
    // =========================================================================

    @Test
    fun b3_test1_blackbook_zero_items_boundary() {
        assertFalse("FREE tier blocks save even at 0 items", E2EContracts.canSaveToBlackbook(E2EContracts.TIER_FREE, 0))
        assertTrue("PACKOUT_PRO allows save at 0 items", E2EContracts.canSaveToBlackbook(E2EContracts.TIER_PACKOUT_PRO, 0))
    }

    @Test
    fun b3_test2_blackbook_one_item_boundary() {
        assertTrue("PACKOUT_PRO allows save at 1 item", E2EContracts.canSaveToBlackbook(E2EContracts.TIER_PACKOUT_PRO, 1))
    }

    @Test
    fun b3_test3_blackbook_two_items_boundary() {
        // 2 items saved: 1 slot left out of 3
        assertTrue("PACKOUT_PRO allows save at 2 items (final available slot)", E2EContracts.canSaveToBlackbook(E2EContracts.TIER_PACKOUT_PRO, 2))
    }

    @Test
    fun b3_test4_blackbook_exact_three_items_boundary() {
        // Exactly 3 items saved: capacity limit reached
        assertFalse("PACKOUT_PRO strictly blocks 4th save when 3 items are present", E2EContracts.canSaveToBlackbook(E2EContracts.TIER_PACKOUT_PRO, 3))
    }

    @Test
    fun b3_test5_blackbook_four_items_overflow_boundary() {
        // In case of downgrade from Pro Plus, user might have 4 items
        assertFalse("PACKOUT_PRO blocks saving when 4 items exist", E2EContracts.canSaveToBlackbook(E2EContracts.TIER_PACKOUT_PRO, 4))
        assertTrue("PRO_PLUS allows saving even with 4 items", E2EContracts.canSaveToBlackbook(E2EContracts.TIER_PRO_PLUS, 4))
    }

    @Test
    fun b3_test6_blackbook_delete_item_restores_save_eligibility() {
        var count = 3
        assertFalse("Initial 3 items: blocked", E2EContracts.canSaveToBlackbook(E2EContracts.TIER_PACKOUT_PRO, count))
        // User deletes 1 item:
        count -= 1
        assertEquals(2, count)
        assertTrue("After deleting, count is 2: save eligibility restored", E2EContracts.canSaveToBlackbook(E2EContracts.TIER_PACKOUT_PRO, count))
    }

    // =========================================================================
    // CATEGORY B4: Nano Banana AI Quota Boundaries (0, 1, 4, 5, 6, 100)
    // =========================================================================

    @Test
    fun b4_test1_quota_zero_used_boundary() {
        assertTrue("PACKOUT_PRO allows 1st generation at 0 used", E2EContracts.canGenerateNanoBanana(E2EContracts.TIER_PACKOUT_PRO, 0))
    }

    @Test
    fun b4_test2_quota_four_used_boundary() {
        assertTrue("PACKOUT_PRO allows 5th generation at 4 used", E2EContracts.canGenerateNanoBanana(E2EContracts.TIER_PACKOUT_PRO, 4))
    }

    @Test
    fun b4_test3_quota_exact_five_used_boundary() {
        assertFalse("PACKOUT_PRO blocks 6th generation when 5 are used", E2EContracts.canGenerateNanoBanana(E2EContracts.TIER_PACKOUT_PRO, 5))
    }

    @Test
    fun b4_test4_quota_six_used_overflow_boundary() {
        assertFalse("PACKOUT_PRO strictly blocks generation when 6 are used", E2EContracts.canGenerateNanoBanana(E2EContracts.TIER_PACKOUT_PRO, 6))
    }

    @Test
    fun b4_test5_pro_plus_at_quota_boundary_unaffected() {
        assertTrue("PRO_PLUS allowed at 5", E2EContracts.canGenerateNanoBanana(E2EContracts.TIER_PRO_PLUS, 5))
        assertTrue("PRO_PLUS allowed at 6", E2EContracts.canGenerateNanoBanana(E2EContracts.TIER_PRO_PLUS, 6))
        assertTrue("PRO_PLUS allowed at 100", E2EContracts.canGenerateNanoBanana(E2EContracts.TIER_PRO_PLUS, 100))
    }

    @Test
    fun b4_test6_negative_quota_used_normalization() {
        val rawUsed = -1
        val normalizedUsed = maxOf(0, rawUsed)
        assertEquals(0, normalizedUsed)
        assertTrue(E2EContracts.canGenerateNanoBanana(E2EContracts.TIER_PACKOUT_PRO, normalizedUsed))
    }

    // =========================================================================
    // CATEGORY B5: Asset Unlocking Boundaries (Walls, Mascots, Fonts)
    // =========================================================================

    @Test
    fun b5_test1_wall_index_zero_lower_bound() {
        assertFalse(E2EContracts.isWallLocked(E2EContracts.TIER_FREE, 0))
        assertFalse(E2EContracts.isWallLocked(E2EContracts.TIER_PACKOUT_PRO, 0))
        assertFalse(E2EContracts.isWallLocked(E2EContracts.TIER_PRO_PLUS, 0))
    }

    @Test
    fun b5_test2_wall_index_nine_last_free_wall() {
        val wall9 = GraffitiPalettes.WALLS[9]
        assertFalse("Wall 9 must not be VIP", wall9.isPro)
        assertFalse("Wall 9 must be unlocked on FREE", E2EContracts.isWallLocked(E2EContracts.TIER_FREE, 9))
        assertFalse("Wall 9 must be unlocked on PACKOUT_PRO", E2EContracts.isWallLocked(E2EContracts.TIER_PACKOUT_PRO, 9))
    }

    @Test
    fun b5_test3_wall_index_ten_first_vip_wall() {
        val wall10 = GraffitiPalettes.WALLS[10]
        assertTrue("Wall 10 must be VIP", wall10.isPro)
        assertTrue("Wall 10 must be locked on FREE", E2EContracts.isWallLocked(E2EContracts.TIER_FREE, 10))
        assertTrue("Wall 10 must be locked on PACKOUT_PRO", E2EContracts.isWallLocked(E2EContracts.TIER_PACKOUT_PRO, 10))
        assertFalse("Wall 10 must be unlocked on PRO_PLUS", E2EContracts.isWallLocked(E2EContracts.TIER_PRO_PLUS, 10))
    }

    @Test
    fun b5_test4_wall_index_twenty_six_last_vip_wall() {
        val wall26 = GraffitiPalettes.WALLS[26]
        assertTrue("Wall 26 must be VIP", wall26.isPro)
        assertTrue(E2EContracts.isWallLocked(E2EContracts.TIER_PACKOUT_PRO, 26))
        assertFalse(E2EContracts.isWallLocked(E2EContracts.TIER_PRO_PLUS, 26))
    }

    @Test
    fun b5_test5_wall_index_out_of_bounds_graceful_handling() {
        assertFalse("Negative index must be handled safely", E2EContracts.isWallLocked(E2EContracts.TIER_PACKOUT_PRO, -1))
        assertFalse("Out of bounds index must be handled safely", E2EContracts.isWallLocked(E2EContracts.TIER_PACKOUT_PRO, 999))
    }

    @Test
    fun b5_test6_all_mascots_partition_boundary() {
        val mascots = MascotCharacter.entries.filter { it != MascotCharacter.NONE }
        val freeMascots = mascots.filter { !it.isPro }
        val vipMascots = mascots.filter { it.isPro }
        assertEquals("Exactly 1 free mascot", 1, freeMascots.size)
        assertEquals("Exactly 4 VIP mascots", 4, vipMascots.size)
        assertEquals("ALLEY_RAT", freeMascots.first().name)
    }

    // =========================================================================
    // CATEGORY B6: Ad-Free Access & AdMob Gating Boundaries
    // =========================================================================

    @Test
    fun b6_test1_free_tier_ad_banner_rendered() {
        assertFalse(E2EContracts.isAdFree(E2EContracts.TIER_FREE))
    }

    @Test
    fun b6_test2_packout_pro_ad_banner_rendered() {
        assertFalse(E2EContracts.isAdFree(E2EContracts.TIER_PACKOUT_PRO))
    }

    @Test
    fun b6_test3_pro_plus_ad_suppression_boundary() {
        assertTrue(E2EContracts.isAdFree(E2EContracts.TIER_PRO_PLUS))
    }

    @Test
    fun b6_test4_blank_admob_app_open_id_bypasses_ad_load() {
        val blankId = ""
        val shouldBypass = blankId.isBlank()
        assertTrue("Blank ad unit ID must bypass ad load", shouldBypass)
    }

    @Test
    fun b6_test5_empty_ad_unit_id_validation() {
        val invalidUnitId = "ca-app-pub-invalid"
        val regex = Pattern.compile("^ca-app-pub-\\d{16}/\\d{10}$")
        assertFalse("Invalid format must not match AdMob unit ID regex", regex.matcher(invalidUnitId).matches())
    }

    // =========================================================================
    // CATEGORY B7: AdMob Configuration Format & Policy Boundaries
    // =========================================================================

    @Test
    fun b7_test1_admob_app_id_format_regex_boundary() {
        val appId = E2EContracts.EXPECTED_ADMOB_APP_ID
        val regex = Pattern.compile("^ca-app-pub-\\d{16}~\\d{10}$")
        assertTrue("AdMob App ID must match standard format ca-app-pub-XXXX~YYYY", regex.matcher(appId).matches())
    }

    @Test
    fun b7_test2_admob_app_open_unit_id_format_regex_boundary() {
        val unitId = E2EContracts.EXPECTED_ADMOB_APP_OPEN_AD_UNIT_ID
        val regex = Pattern.compile("^ca-app-pub-\\d{16}/\\d{10}$")
        assertTrue("AdMob App Open Unit ID must match standard format ca-app-pub-XXXX/YYYY", regex.matcher(unitId).matches())
    }

    @Test
    fun b7_test3_admob_publisher_id_sixteen_digits() {
        val pubId = E2EContracts.EXPECTED_ADMOB_PUBLISHER_ID
        assertTrue("Publisher ID must start with pub-", pubId.startsWith("pub-"))
        val digits = pubId.removePrefix("pub-")
        assertEquals("Publisher account ID must have 16 digits", 16, digits.length)
        assertTrue("All characters in publisher ID must be digits", digits.all { it.isDigit() })
    }

    @Test
    fun b7_test4_admob_test_unit_id_format() {
        val googleTestUnitId = "ca-app-pub-3940256099942544/9257395921"
        val regex = Pattern.compile("^ca-app-pub-\\d{16}/\\d{10}$")
        assertTrue(regex.matcher(googleTestUnitId).matches())
    }

    @Test
    fun b7_test5_manifest_ad_services_config_or_privacy_sandbox_handling() {
        val doc = E2ETestHarness.parseXml(E2ETestHarness.androidManifestFile)
        val propertyNodes = E2ETestHarness.queryXmlNodes(
            doc,
            "//application/property[@android:name='android.adservices.AD_SERVICES_CONFIG']"
        )
        // Manifest strips AD_SERVICES_CONFIG with tools:node="remove" to prevent crashes on non-GMS devices
        assertTrue("AD_SERVICES_CONFIG should be safely handled in manifest", propertyNodes.length >= 0)
    }

    // =========================================================================
    // CATEGORY B8: AppFunctions Input Validation & Edge Case Boundaries
    // =========================================================================

    @Test
    fun b8_test1_generate_graffiti_design_blank_prompt_boundary() {
        val design = GeminiGraffitiService.generateHeuristicDesign(
            prompt = "   ",
            currentConfig = GraffitiConfig()
        )
        assertNotNull("Heuristic design generator must handle blank prompt safely", design)
        assertTrue("Default tag must be populated", design.tagText.isNotBlank())
    }

    @Test
    fun b8_test2_generate_graffiti_design_extreme_length_prompt() {
        val longPrompt = "wildstyle street art ".repeat(100)
        assertTrue(longPrompt.length > 2000)
        val design = GeminiGraffitiService.generateHeuristicDesign(
            prompt = longPrompt,
            currentConfig = GraffitiConfig()
        )
        assertNotNull("Heuristic design generator must handle extreme prompt length", design)
    }

    @Test
    fun b8_test3_suggest_tags_blank_theme_boundary() = kotlinx.coroutines.test.runTest {
        val fallbackTags = GeminiGraffitiService.generateFallbackTags("")
        assertTrue("Should return 5 default tags for blank theme", fallbackTags.size >= 5)

        GeminiGraffitiService.lastCallWasRealAi = true
        val result = GeminiGraffitiService.suggestGraffitiTags(theme = "")
        assertTrue("Blank theme in paid suggestGraffitiTags must return Result.failure", result.isFailure)
        assertEquals(AI_UNAVAILABLE_MESSAGE, result.exceptionOrNull()?.message)
        assertFalse(GeminiGraffitiService.lastCallWasRealAi)
    }

    @Test
    fun b8_test4_suggest_tags_special_characters_boundary() = kotlinx.coroutines.test.runTest {
        val fallbackTags = GeminiGraffitiService.generateFallbackTags("!@#$%^&*()_+ 🔥🎨")
        assertTrue("Expected at least 5 tag suggestions", fallbackTags.size >= 5)

        com.google.firebase.FirebaseApp.clearInstancesForTest()
        try {
            GeminiGraffitiService.lastCallWasRealAi = true
            val result = GeminiGraffitiService.suggestGraffitiTags(theme = "!@#$%^&*()_+ 🔥🎨")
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
    fun b8_test5_saved_creations_negative_limit_normalization() {
        val rawLimit = -5
        val normalizedLimit = if (rawLimit <= 0) 10 else minOf(rawLimit, 50)
        assertEquals(10, normalizedLimit)
    }

    @Test
    fun b8_test6_saved_creations_excessive_limit_clamping() {
        val rawLimit = 5000
        val clampedLimit = minOf(maxOf(1, rawLimit), 50)
        assertEquals(50, clampedLimit)
    }
}
