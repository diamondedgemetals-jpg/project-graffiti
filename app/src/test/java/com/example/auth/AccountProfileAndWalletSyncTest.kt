package com.example.auth

import android.content.Context
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.example.ai.GeminiCharacterStickerService
import com.example.billing.GraffitiBillingManager
import com.example.data.CloudFunctionsTransport
import com.example.data.CloudProfileStore
import com.example.data.CloudWalletFetcher
import com.example.data.CloudWalletSnapshot
import com.example.data.GraffitiRepository
import com.example.data.UserAccountRepository
import com.example.data.UserProfile
import com.example.model.PlayStoreSkus
import com.example.model.SubscriptionTier
import com.example.model.UserWalletState
import com.example.ui.GraffitiViewModel
import com.example.ui.TestGraffitiDao
import com.example.ui.components.CloudSyncDialog
import com.example.ui.components.ProSubscriptionDialog
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AccountProfileAndWalletSyncTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var repository: GraffitiRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(GraffitiBillingManager.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        UserAccountRepository.resetForTest(context)
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(
                context,
                FirebaseOptions.Builder()
                    .setApplicationId("1:612681731576:android:9895e0a7901a6daa675a0d")
                    .setProjectId("project-graffiti-c3b6d")
                    .setApiKey("AIzaSyDbD3mpUBE9GsAMgY6bjW9qIJfIixiiunY")
                    .build()
            )
        }
        repository = GraffitiRepository(TestGraffitiDao(), null)
    }

    @After
    fun tearDown() {
        UserAccountRepository.resetForTest(context)
        GraffitiBillingManager.onVerifiedPurchaseTokenRecorded = null
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun authValidationAndDisplayNameNormalization() {
        assertNotNull(AuthManager.validateEmail(""))
        assertNotNull(AuthManager.validateEmail("not-an-email"))
        assertNull(AuthManager.validateEmail("artist@graffiti.app"))

        assertNotNull(AuthManager.validatePassword("12345"))
        assertNull(AuthManager.validatePassword("123456"))

        assertEquals("KINGZ ONE", AuthManager.normalizeDisplayName("  KINGZ   ONE  "))
        assertEquals("spraymaster", AuthManager.normalizeDisplayName("   ", "spraymaster@example.com"))
        assertEquals("Street Artist", AuthManager.normalizeDisplayName("", null))
    }

    @Test
    fun pendingPlayPurchaseQueueSyncsToVerifyPlayPurchaseAndRestoresAcrossSignOutAndSignIn() = runBlocking {
        // Fake Firebase Cloud Functions + Firestore backend storing per-UID wallets
        val cloudWallets = mutableMapOf<String, CloudWalletSnapshot>()
        val verifiedCalls = mutableListOf<Pair<String, Map<String, Any>>>()

        UserAccountRepository.functionsTransportOverrideForTest = CloudFunctionsTransport { fn, payload ->
            verifiedCalls += fn to payload
            if (fn == "verifyPlayPurchase") {
                val sku = payload["skuId"] as String
                val walletMap = linkedMapOf<String, Any>(
                    "uid" to "uid-user-A",
                    "tier" to if (sku == PlayStoreSkus.ANNUAL_ALL_CITY_LEGEND.skuId) {
                        SubscriptionTier.ALL_CITY_LEGEND_ANNUAL.name
                    } else {
                        SubscriptionTier.FREE.name
                    },
                    "freeTokens" to 0,
                    "paidTopUpCredits" to 0,
                    "aiCredits" to 55,
                    "isAdFree" to true,
                    "hasActivePaidAccess" to true,
                    "updatedAt" to 123456789L
                )
                cloudWallets["uid-user-A"] = CloudWalletSnapshot.fromMap("uid-user-A", walletMap)!!
                Result.success(mapOf("alreadyProcessed" to false, "wallet" to walletMap))
            } else {
                Result.success(emptyMap())
            }
        }
        UserAccountRepository.walletFetcherOverrideForTest = CloudWalletFetcher { uid ->
            Result.success(cloudWallets[uid])
        }

        // 1. User buys subscription while signed out (or offline) -> queued in HMAC-sealed pending queue
        UserAccountRepository.queuePendingPlayPurchase(
            context,
            PlayStoreSkus.ANNUAL_ALL_CITY_LEGEND.skuId,
            "play-token-annual-001"
        )
        assertEquals(1, UserAccountRepository.getPendingPlayPurchases(context).size)

        // 2. User A signs in -> pending purchase flushes to verifyPlayPurchase & loads into ViewModel wallet
        val vm = GraffitiViewModel(repository, context)
        vm.syncAccountWalletForUid("uid-user-A")
        assertEquals(SubscriptionTier.ALL_CITY_LEGEND_ANNUAL, vm.wallet.value.tier)
        assertEquals(55, vm.wallet.value.aiCredits)
        assertTrue(vm.isProSubscribed.value)
        assertTrue(vm.isAdFree.value)
        assertEquals(0, UserAccountRepository.getPendingPlayPurchases(context).size)
        assertTrue(verifiedCalls.any { it.first == "verifyPlayPurchase" })

        // 3. User A signs out -> active device wallet resets cleanly to FREE (0 credits)
        var signedOut = false
        vm.signOut(context) { signedOut = true }
        val deadline = System.currentTimeMillis() + 5_000L
        while (!signedOut && System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertTrue(signedOut)
        assertEquals(SubscriptionTier.FREE, vm.wallet.value.tier)
        assertEquals(0, vm.wallet.value.aiCredits)
        assertFalse(vm.isProSubscribed.value)

        // 4. Different user (User B) signs in -> gets FREE (0 credits), NEVER leaks User A's subscription
        vm.syncAccountWalletForUid("uid-user-B")
        assertEquals(SubscriptionTier.FREE, vm.wallet.value.tier)
        assertEquals(0, vm.wallet.value.aiCredits)
        assertFalse(vm.isProSubscribed.value)

        // 5. User A signs back in -> immediately restores All-City Legend Annual + 55 AI credits from Firebase!
        vm.syncAccountWalletForUid("uid-user-A")
        assertEquals(SubscriptionTier.ALL_CITY_LEGEND_ANNUAL, vm.wallet.value.tier)
        assertEquals(55, vm.wallet.value.aiCredits)
        assertTrue(vm.isProSubscribed.value)
        assertTrue(vm.isAdFree.value)
    }

    @Test
    fun profilePersistenceSavesAndLoadsArtistName() = runBlocking {
        val stored = mutableMapOf<String, UserProfile>()
        UserAccountRepository.profileStoreOverrideForTest = object : CloudProfileStore {
            override suspend fun fetchProfile(uid: String) = Result.success(stored[uid])
            override suspend fun saveProfile(profile: UserProfile): Result<UserProfile> {
                stored[profile.uid] = profile
                return Result.success(profile)
            }
            override suspend fun deleteProfile(uid: String): Result<Unit> {
                stored.remove(uid)
                return Result.success(Unit)
            }
        }

        val profile = UserProfile(
            uid = "uid-profile-1",
            displayName = "WILDSTYLE KING",
            email = "king@graffiti.app",
            authProvider = "password"
        )
        val saved = UserAccountRepository.saveProfile(context, profile).getOrThrow()
        assertEquals("WILDSTYLE KING", saved.displayName)
        assertEquals("WILDSTYLE KING", UserAccountRepository.fetchProfile(context, "uid-profile-1").getOrNull()?.displayName)
        assertEquals("WILDSTYLE KING", UserAccountRepository.loadCachedProfileLocally(context, "uid-profile-1")?.displayName)
    }

    @Test
    fun cloudSyncDialogShowsGoogleAndEmailProfileSignUpWithInlineErrors() {
        var capturedSignUp: Triple<String, String, String>? = null
        var googleSignInTapped = false

        composeTestRule.setContent {
            CloudSyncDialog(
                currentUser = null,
                isSyncing = false,
                lastSyncTime = 0L,
                onSignIn = { googleSignInTapped = true },
                onSignOut = {},
                onSyncNow = {},
                onOpenTerms = {},
                onOpenPrivacy = {},
                onDismiss = {},
                authErrorMessage = "Google Sign-In sample error",
                onSignUpWithEmail = { name, email, pass ->
                    capturedSignUp = Triple(name, email, pass)
                }
            )
        }
        composeTestRule.waitForIdle()

        // Inline error banner is visible inside the Dialog window
        composeTestRule.onNodeWithTag("cloud_sync_error_banner").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Google Sign-In sample error").assertIsDisplayed()

        // Google Sign-In button works
        composeTestRule.onNodeWithTag("btn_google_sign_in").performScrollTo().performClick()
        assertTrue(googleSignInTapped)

        // Switch to Create Account, enter Artist Name + Email + Password, submit
        composeTestRule.onNodeWithTag("tab_auth_create_account").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("input_artist_name").performScrollTo().performTextInput("NEON TAGGER")
        composeTestRule.onNodeWithTag("input_auth_email").performScrollTo().performTextInput("neon@graffiti.app")
        composeTestRule.onNodeWithTag("input_auth_password").performScrollTo().performTextInput("secret123")
        composeTestRule.onNodeWithTag("btn_email_auth_submit").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertEquals(Triple("NEON TAGGER", "neon@graffiti.app", "secret123"), capturedSignUp)
    }

    @Test
    fun paywallDisplaysAccountSignInBannerWhenProvided() {
        var openLoginTapped = false
        composeTestRule.setContent {
            ProSubscriptionDialog(
                onDismiss = {},
                wallet = UserWalletState(),
                accountDisplayName = null,
                accountEmail = null,
                onOpenAccountLogin = { openLoginTapped = true }
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("banner_paywall_account").assertIsDisplayed()
        composeTestRule.onNodeWithTag("btn_paywall_sign_in").performClick()
        assertTrue(openLoginTapped)
    }

    @Test
    fun characterStickerIncludesLiteFallbackModelInValidModels() {
        assertEquals("gemini-3.1-flash-lite-image", GeminiCharacterStickerService.MODEL_LITE)
        assertTrue(GeminiCharacterStickerService.VALID_MODELS.contains(GeminiCharacterStickerService.MODEL_LITE))
    }

    @Test
    fun authManagerGetWebClientIdResolvesDefaultWebClientIdFromResources() {
        val expectedWebClientId =
            "612681731576-b6kqh52l32tn3tmkq3lohrjel3tp3d3d.apps.googleusercontent.com"
        val resId = com.example.R.string.default_web_client_id
        assertTrue("default_web_client_id resource ID must be non-zero", resId != 0)
        val resourceValue = context.getString(resId)
        assertTrue("default_web_client_id string resource must be non-blank", resourceValue.isNotBlank())
        assertEquals(expectedWebClientId, resourceValue)
        assertEquals(expectedWebClientId, AuthManager.getWebClientId(context))
    }
}
