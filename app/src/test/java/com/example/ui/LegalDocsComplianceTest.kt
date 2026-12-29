package com.example.ui

import android.app.Application
import android.content.Intent
import android.view.WindowManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.data.GraffitiDao
import com.example.data.GraffitiRepository
import com.example.data.SavedGraffiti
import com.example.ui.components.CloudSyncDialog
import com.example.ui.components.DELETION_URL
import com.example.ui.components.LegalDocsDialog
import com.example.ui.components.LegalTab
import com.example.ui.components.PRIVACY_URL
import com.example.ui.components.TERMS_URL
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LegalDocsComplianceTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun findProjectRoot(): File {
        var current: File? = File(".").canonicalFile
        while (current != null) {
            if (File(current, "settings.gradle.kts").exists() && File(current, "app").exists()) {
                return current
            }
            current = current.parentFile
        }
        return File(".").canonicalFile
    }

    private fun fakeDao(): GraffitiDao = object : GraffitiDao {
        override fun getAllSaved(): Flow<List<SavedGraffiti>> = flowOf(emptyList())
        override suspend fun getRecentSaved(limit: Int): List<SavedGraffiti> = emptyList()
        override suspend fun insertGraffiti(item: SavedGraffiti): Long = 1L
        override suspend fun deleteById(id: Long) {}
        override suspend fun getCount(): Int = 0
    }

    @Test
    fun legalUrls_pointToFirebaseHosting_andNoClaudeAiRemains() {
        assertEquals("https://project-graffiti-c3b6d.web.app/terms.html", TERMS_URL)
        assertEquals("https://project-graffiti-c3b6d.web.app/privacy.html", PRIVACY_URL)
        assertEquals("https://project-graffiti-c3b6d.web.app/privacy.html#deletion", DELETION_URL)

        val root = findProjectRoot()
        val checkedFiles = listOf(
            File(root, "app/src/main/java/com/example/ui/components/LegalDocsDialog.kt"),
            File(root, "README.md"),
            File(root, "public/index.html"),
            File(root, "public/terms.html"),
            File(root, "public/privacy.html")
        )
        for (file in checkedFiles) {
            assertTrue("Expected file to exist: ${file.path}", file.exists())
            val content = file.readText()
            assertFalse(
                "${file.name} must not contain stale claude.ai URL",
                content.contains("claude.ai", ignoreCase = true)
            )
        }
        val readmeText = File(root, "README.md").readText()
        assertTrue("README.md must reference TERMS_URL", readmeText.contains(TERMS_URL))
        assertTrue("README.md must reference PRIVACY_URL", readmeText.contains(PRIVACY_URL))
        assertTrue("README.md must reference DELETION_URL", readmeText.contains(DELETION_URL))
    }

    @Test
    fun legalDocsDialog_openInBrowserButton_worksOnBothTermsAndPrivacyTabs() {
        val shadowApp = Shadows.shadowOf(ApplicationProvider.getApplicationContext<Application>())
        shadowApp.clearNextStartedActivities()

        composeTestRule.setContent {
            LegalDocsDialog(
                initialTab = LegalTab.TERMS,
                onDismiss = {}
            )
        }
        composeTestRule.waitForIdle()

        // Tab 0: Terms of Service
        composeTestRule.onNodeWithTag("tab_terms").assertIsDisplayed()
        composeTestRule.onNodeWithTag("btn_open_legal_browser")
            .assertIsDisplayed()
            .assertIsEnabled()
            .performClick()

        val termsIntent = shadowApp.nextStartedActivity
        assertNotNull("Clicking Open in Browser on Terms tab must launch an Intent", termsIntent)
        assertEquals(Intent.ACTION_VIEW, termsIntent.action)
        assertEquals(TERMS_URL, termsIntent.dataString)

        // Switch to Tab 1: Privacy Policy
        shadowApp.clearNextStartedActivities()
        composeTestRule.onNodeWithTag("tab_privacy")
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("btn_open_legal_browser")
            .assertIsDisplayed()
            .assertIsEnabled()
            .performClick()

        val privacyIntent = shadowApp.nextStartedActivity
        assertNotNull("Clicking Open in Browser on Privacy tab must launch an Intent", privacyIntent)
        assertEquals(Intent.ACTION_VIEW, privacyIntent.action)
        assertEquals(PRIVACY_URL, privacyIntent.dataString)
    }

    @Test
    fun legalDocsDialog_enforcesFlagSecureAndEdgeToEdge() {
        composeTestRule.setContent {
            LegalDocsDialog(
                initialTab = LegalTab.PRIVACY,
                onDismiss = {}
            )
        }
        composeTestRule.waitForIdle()

        val dialog = ShadowDialog.getLatestDialog()
        assertNotNull("LegalDocsDialog must create a platform Dialog", dialog)
        val flags = dialog.window?.attributes?.flags ?: 0
        assertTrue(
            "LegalDocsDialog window must enforce FLAG_SECURE via SecureFlagPolicy.SecureOn",
            (flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
        )

        val root = findProjectRoot()
        val legalSource = File(root, "app/src/main/java/com/example/ui/components/LegalDocsDialog.kt").readText()
        assertTrue(
            "LegalDocsDialog must set decorFitsSystemWindows = false for edge-to-edge",
            legalSource.contains("decorFitsSystemWindows = false")
        )
        assertTrue(
            "LegalDocsDialog must apply safeDrawingPadding()",
            legalSource.contains("safeDrawingPadding()")
        )
    }

    @Test
    fun cloudSyncDialog_enforcesFlagSecure_legalLinks_andExposesAccountDeletionFlow() {
        var termsClicked = false
        var privacyClicked = false

        composeTestRule.setContent {
            CloudSyncDialog(
                currentUser = null,
                isSyncing = false,
                lastSyncTime = 0L,
                onSignIn = {},
                onSignOut = {},
                onSyncNow = {},
                onOpenTerms = { termsClicked = true },
                onOpenPrivacy = { privacyClicked = true },
                onDismiss = {}
            )
        }
        composeTestRule.waitForIdle()

        val dialog = ShadowDialog.getLatestDialog()
        assertNotNull("CloudSyncDialog must create a platform Dialog", dialog)
        val flags = dialog.window?.attributes?.flags ?: 0
        assertTrue(
            "CloudSyncDialog window must enforce FLAG_SECURE via SecureFlagPolicy.SecureOn",
            (flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
        )

        // Signed-out state should hide Delete Cloud Data & Account button
        assertEquals(0, composeTestRule.onAllNodesWithTag("btn_delete_cloud_account").fetchSemanticsNodes().size)

        // Legal links inside CloudSyncDialog must trigger callbacks
        composeTestRule.onNodeWithTag("link_terms_from_cloud").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("link_privacy_from_cloud").performScrollTo().performClick()
        assertTrue("link_terms_from_cloud must invoke onOpenTerms", termsClicked)
        assertTrue("link_privacy_from_cloud must invoke onOpenPrivacy", privacyClicked)

        val root = findProjectRoot()
        val cloudSyncSource = File(root, "app/src/main/java/com/example/ui/components/CloudSyncDialog.kt").readText()
        assertTrue(
            "CloudSyncDialog must enforce SecureFlagPolicy.SecureOn",
            cloudSyncSource.contains("SecureFlagPolicy.SecureOn")
        )
        assertTrue(
            "CloudSyncDialog must provide Delete Cloud Data & Account action",
            cloudSyncSource.contains("btn_delete_cloud_account") &&
                cloudSyncSource.contains("Delete Cloud Data & Account")
        )
        assertTrue(
            "CloudSyncDialog must require two-step confirmation before deleting cloud data & account",
            cloudSyncSource.contains("dialog_confirm_delete_account") &&
                cloudSyncSource.contains("btn_confirm_delete_account") &&
                cloudSyncSource.contains("btn_cancel_delete_account")
        )
    }

    @Test
    fun policyDisclosures_haveFullVersionAndComplianceParityAcrossInAppAndHostedHtml() {
        val root = findProjectRoot()
        val legalKt = File(root, "app/src/main/java/com/example/ui/components/LegalDocsDialog.kt").readText()
        val termsHtml = File(root, "public/terms.html").readText()
        val privacyHtml = File(root, "public/privacy.html").readText()
        val termsHtmlText = termsHtml.replace("&amp;", "&")
        val privacyHtmlText = privacyHtml.replace("&amp;", "&")
        val appAdsRoot = File(root, "app-ads.txt").readText().trim()
        val appAdsPublic = File(root, "public/app-ads.txt").readText().trim()

        assertEquals("public/app-ads.txt must match root app-ads.txt", appAdsRoot, appAdsPublic)
        assertTrue("public/privacy.html must define #deletion anchor", privacyHtml.contains("id=\"deletion\""))

        // Remove stale offline-first / no personal contact info contradiction
        assertFalse(
            "LegalDocsDialog.kt must not contain stale offline-first contradiction",
            legalKt.contains("offline-first application", ignoreCase = true)
        )
        assertFalse(
            "public/privacy.html must not contain stale offline-first contradiction",
            privacyHtml.contains("offline-first application", ignoreCase = true)
        )

        // Parity across ALL THREE (LegalDocsDialog.kt, public/terms.html, public/privacy.html)
        val sharedMarkers = listOf(
            "3.18.23",
            "December 2026",
            "FLAG_SECURE",
            "diamondedgemetals@gmail.com",
            "Report AI",
            "ai_misconduct_reports"
        )
        for (marker in sharedMarkers) {
            assertTrue("LegalDocsDialog.kt missing '$marker'", legalKt.contains(marker))
            assertTrue("public/terms.html missing '$marker'", termsHtml.contains(marker))
            assertTrue("public/privacy.html missing '$marker'", privacyHtml.contains(marker))
        }

        // Ensure stale v3.18.8 / 3-free / 220-credit / permanent-FLAG_SECURE contradictions are absent
        val forbiddenMarkers = listOf(
            "3 free",
            "220",
            "permanently enforces FLAG_SECURE"
        )
        for (forbidden in forbiddenMarkers) {
            assertFalse("LegalDocsDialog.kt must NOT contain stale '$forbidden'", legalKt.contains(forbidden, ignoreCase = true))
            assertFalse("public/terms.html must NOT contain stale '$forbidden'", termsHtmlText.contains(forbidden, ignoreCase = true))
            assertFalse("public/privacy.html must NOT contain stale '$forbidden'", privacyHtmlText.contains(forbidden, ignoreCase = true))
        }

        // Terms parity (5 SKUs + 100 AI + non-paying lock / paid unlock + Clear Sticker + BYOK + Report AI + dynamic FLAG_SECURE)
        val termsMarkers = listOf(
            "annual_street_king_499",
            "annual_all_city_legend_999",
            "lifetime_all_city_legend_2199",
            "credits_refill_15_299",
            "credits_refill_45_699",
            "credits_refill_50_299",
            "credits_refill_180_699",
            "\$4.99",
            "\$9.99",
            "\$21.99",
            "\$2.99",
            "\$6.99",
            "100 AI",
            "Freehand",
            "Clear Sticker",
            "CLEAR_VINYL",
            "BYOK"
        )
        for (marker in termsMarkers) {
            assertTrue("LegalDocsDialog.kt Terms missing '$marker'", legalKt.contains(marker, ignoreCase = true))
            assertTrue("public/terms.html missing '$marker'", termsHtmlText.contains(marker, ignoreCase = true))
        }

        // Privacy parity (AdMob App Open + Rewarded + AD_ID + Firebase Auth/Firestore + App Check + In-App Review + Engage + AppFunctions + Gemini + Report AI + COPPA + Deletion)
        val privacyMarkers = listOf(
            "App Open",
            "Rewarded",
            "AD_ID",
            "Firebase Auth",
            "Firestore",
            "App Check",
            "In-App Review",
            "Engage",
            "AppFunctions",
            "Gemini",
            "BYOK",
            "COPPA",
            "under 13",
            "#deletion",
            "Delete Cloud Data & Account",
            "ai_misconduct_reports"
        )
        for (marker in privacyMarkers) {
            assertTrue("LegalDocsDialog.kt Privacy missing '$marker'", legalKt.contains(marker, ignoreCase = true))
            assertTrue("public/privacy.html missing '$marker'", privacyHtmlText.contains(marker, ignoreCase = true))
        }
    }

    @Test
    fun graffitiRepository_deleteAllCloudCreations_returnsFailureGracefullyWhenUnauthenticatedOrUninitialized() = runTest {
        val repo = GraffitiRepository(fakeDao(), null)
        val result = repo.deleteAllCloudCreations()
        assertTrue("Expected Result.failure when unauthenticated/uninitialized", result.isFailure)
        assertNotNull(result.exceptionOrNull()?.message)
    }
}
