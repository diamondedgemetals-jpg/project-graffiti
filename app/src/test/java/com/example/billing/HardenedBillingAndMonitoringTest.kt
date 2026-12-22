package com.example.billing

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.android.billingclient.api.Purchase
import com.example.data.TokenEvent
import com.example.data.TokenEventType
import com.example.data.TokenKind
import com.example.data.TokenMonitoringService
import com.example.data.TokenMonitoringSink
import com.example.model.MonetizationStore
import com.example.model.PlayStoreSkus
import com.example.model.SubscriptionTier
import com.example.model.UserWalletState
import com.example.model.applySkuPurchase
import com.example.model.canSynthesizeNanoBanana
import com.example.model.deductOneAiCredit
import com.example.model.grantRewardedCredit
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
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HardenedBillingAndMonitoringTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(GraffitiBillingManager.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        TokenMonitoringService.resetForTest(context)
    }

    @After
    fun tearDown() {
        TokenMonitoringService.resetForTest(context)
    }

    private fun resolveProjectRoot(): File {
        var dir = File(System.getProperty("user.dir") ?: ".")
        repeat(4) {
            if (File(dir, "settings.gradle.kts").exists()) return dir
            dir = dir.parentFile ?: return@repeat
        }
        return File(".")
    }

    @Test
    fun versionCatalogAndPbl921ZeroLegacyApiAudit() {
        val root = resolveProjectRoot()
        val versionsToml = File(root, "gradle/libs.versions.toml").readText()
        assertTrue(versionsToml.contains("""kotlin = "2.3.0""""))
        assertTrue(versionsToml.contains("""playBilling = "9.2.1""""))
        assertTrue(versionsToml.contains("""playServicesAds = "25.6.0""""))

        val billingSrc = File(root, "app/src/main/java/com/example/billing/GraffitiBillingManager.kt").readText()
        val forbiddenLegacySymbols = listOf(
            "SkuDetails",
            "SkuDetailsParams",
            "SkuDetailsResponseListener",
            "queryPurchases(",
            "queryPurchaseHistory(",
            "ProrationMode",
            "setOldSkuPurchaseToken",
            "GoogleReplacementMode",
            "setSubscriptionReplacementMode"
        )
        for (symbol in forbiddenLegacySymbols) {
            assertFalse("Legacy PBL API '$symbol' must not exist in GraffitiBillingManager", billingSrc.contains(symbol))
        }
        assertTrue(billingSrc.contains("isSuspended"))
        assertTrue(billingSrc.contains("BILLING_UNAVAILABLE"))
        assertTrue(billingSrc.contains("SubscriptionProductReplacementParams"))
    }

    @Test
    fun freeTokensPaidTopUpCreditsAndAdFreeSeparation() {
        var wallet = UserWalletState()
        assertFalse(wallet.hasActivePaidAccess)
        assertFalse(wallet.isAdFree)
        assertFalse(canSynthesizeNanoBanana(wallet).allowed)

        // Granting 1 rewarded-ad free token allows AI synthesis, NEVER unlocks paid access or removes ads
        wallet = grantRewardedCredit(wallet, 1)
        assertEquals(1, wallet.freeTokens)
        assertEquals(0, wallet.paidTopUpCredits)
        assertEquals(1, wallet.aiCredits)
        assertFalse(wallet.hasActivePaidAccess)
        assertFalse(wallet.isAdFree)
        assertTrue(canSynthesizeNanoBanana(wallet).allowed)

        // Buying a 50-pack sets paidTopUpCredits = 50, hasActivePaidAccess = true, isAdFree = true
        wallet = applySkuPurchase(wallet, PlayStoreSkus.REFILL_50.skuId)
        assertEquals(1, wallet.freeTokens)
        assertEquals(50, wallet.paidTopUpCredits)
        assertEquals(51, wallet.aiCredits)
        assertTrue(wallet.hasActivePaidAccess)
        assertTrue(wallet.isAdFree)

        // First deduction consumes freeTokens before paidTopUpCredits
        wallet = deductOneAiCredit(wallet)
        assertEquals(0, wallet.freeTokens)
        assertEquals(50, wallet.paidTopUpCredits)
        assertEquals(50, wallet.aiCredits)
        assertTrue(wallet.hasActivePaidAccess)

        // Spend 49 paid top-up credits -> still active
        repeat(49) {
            wallet = deductOneAiCredit(wallet)
        }
        assertEquals(1, wallet.paidTopUpCredits)
        assertTrue(wallet.hasActivePaidAccess)

        // Spend final top-up credit -> paidTopUpCredits == 0 immediately revokes hasActivePaidAccess while isAdFree stays true
        wallet = deductOneAiCredit(wallet)
        assertEquals(0, wallet.paidTopUpCredits)
        assertEquals(0, wallet.aiCredits)
        assertFalse(wallet.hasActivePaidAccess)
        assertFalse(wallet.hasPaidAccess)
        assertTrue(wallet.isAdFree)

        // Unknown SKU rejected
        assertEquals(wallet, applySkuPurchase(wallet, "fake_sku_9999"))
    }

    @Test
    fun entitlementIntegrityVerifierMigratesNonPrivilegedLegacyAndRejectsTampering() {
        val prefs = context.getSharedPreferences(GraffitiBillingManager.PREFS_NAME, Context.MODE_PRIVATE)

        // 1. Legitimate v3.18.x non-privileged state (FREE, 2 credits, not migrated, no HMAC)
        prefs.edit()
            .putString("subscription_tier", SubscriptionTier.FREE.name)
            .putInt("wallet_ai_credits", 2)
            .commit()

        val migrated = MonetizationStore.loadVerifiedWalletState(context, prefs)
        assertEquals(SubscriptionTier.FREE, migrated.tier)
        assertEquals(2, migrated.freeTokens)
        assertEquals(2, migrated.aiCredits)
        assertEquals(0, migrated.paidTopUpCredits)
        assertTrue(prefs.getBoolean(EntitlementIntegrityVerifier.PREF_KEY_WALLET_MIGRATED, false))
        assertFalse(prefs.getString(EntitlementIntegrityVerifier.PREF_KEY_WALLET_HMAC, "").isNullOrBlank())

        // 2. Post-migration tamper (editing credits directly without HMAC) must be rejected & reset to 0
        prefs.edit().putInt("wallet_ai_credits", 999).commit()
        val afterPostMigrationTamper = MonetizationStore.loadVerifiedWalletState(context, prefs)
        assertEquals(SubscriptionTier.FREE, afterPostMigrationTamper.tier)
        assertEquals(0, afterPostMigrationTamper.aiCredits)
        assertEquals(0, afterPostMigrationTamper.freeTokens)
        assertFalse(afterPostMigrationTamper.hasActivePaidAccess)

        // 3. Un-HMAC'd privileged state (even before migration) must be rejected & reset
        prefs.edit().clear()
            .putString("subscription_tier", SubscriptionTier.ALL_CITY_LEGEND_1999.name)
            .putBoolean("is_pro_subscribed", true)
            .putInt("wallet_ai_credits", 110)
            .commit()
        val afterPrivilegedTamper = MonetizationStore.loadVerifiedWalletState(context, prefs)
        assertEquals(SubscriptionTier.FREE, afterPrivilegedTamper.tier)
        assertEquals(0, afterPrivilegedTamper.aiCredits)
        assertFalse(afterPrivilegedTamper.isProUnlocked)

        // 4. Legitimate sealed wallet via sealWalletStateForTest loads intact
        val sealedWallet = applySkuPurchase(UserWalletState(), PlayStoreSkus.REFILL_50.skuId)
        EntitlementIntegrityVerifier.sealWalletStateForTest(context, sealedWallet)
        val reloaded = MonetizationStore.loadVerifiedWalletState(context, prefs)
        assertEquals(50, reloaded.paidTopUpCredits)
        assertTrue(reloaded.hasActivePaidAccess)
        assertTrue(reloaded.isAdFree)
    }

    @Test
    fun verifyPlayPurchaseEnvelopeRejectsSuspendedUnsignedAndMismatchedPurchases() {
        val pkg = context.packageName
        val validPurchase = Purchase(
            """{"orderId":"GPA.1","packageName":"$pkg","productId":"annual_street_king_499","purchaseTime":1700000000000,"purchaseState":0,"purchaseToken":"tok_valid_1"}""",
            "valid_sig"
        )
        assertTrue(GraffitiBillingManager.verifyPlayPurchaseEnvelope(validPurchase, pkg, requireSignature = true))

        val suspendedPurchase = Purchase(
            """{"orderId":"GPA.2","packageName":"$pkg","productId":"annual_street_king_499","purchaseTime":1700000000000,"purchaseState":0,"purchaseToken":"tok_susp_1","suspended":true}""",
            "valid_sig"
        )
        assertFalse(
            "Suspended subscription must be rejected",
            GraffitiBillingManager.verifyPlayPurchaseEnvelope(suspendedPurchase, pkg, requireSignature = true)
        )

        val pendingPurchase = Purchase(
            """{"orderId":"GPA.3","packageName":"$pkg","productId":"annual_street_king_499","purchaseTime":1700000000000,"purchaseState":4,"purchaseToken":"tok_pend_1"}""",
            "valid_sig"
        )
        assertFalse(GraffitiBillingManager.verifyPlayPurchaseEnvelope(pendingPurchase, pkg, requireSignature = true))

        val unsignedPurchase = Purchase(
            """{"orderId":"GPA.4","packageName":"$pkg","productId":"annual_street_king_499","purchaseTime":1700000000000,"purchaseState":0,"purchaseToken":"tok_unsig_1"}""",
            ""
        )
        assertFalse(GraffitiBillingManager.verifyPlayPurchaseEnvelope(unsignedPurchase, pkg, requireSignature = true))

        val unknownSkuPurchase = Purchase(
            """{"orderId":"GPA.5","packageName":"$pkg","productId":"hacked_sku","purchaseTime":1700000000000,"purchaseState":0,"purchaseToken":"tok_unk_1"}""",
            "valid_sig"
        )
        assertFalse(GraffitiBillingManager.verifyPlayPurchaseEnvelope(unknownSkuPurchase, pkg, requireSignature = true))
    }

    @Test
    fun tokenMonitoringRecordsEventsQueuesSignedOutAndFlushesIdempotently() = runBlocking {
        // Signed-out events queue locally in HMAC-sealed audit store
        val e1 = TokenMonitoringService.recordRewardedAdToken(
            context = context,
            adUnitId = "ca-app-pub-4285355284769713/reward_test",
            uid = null
        )
        val e2 = TokenMonitoringService.recordPurchasedSprayCans(
            context = context,
            skuId = PlayStoreSkus.REFILL_50.skuId,
            creditsGranted = 50,
            purchaseToken = "tok-refill-1",
            uid = null
        )
        val e3 = TokenMonitoringService.recordSubscriptionGrant(
            context = context,
            skuId = PlayStoreSkus.ANNUAL_STREET_KING.skuId,
            creditsGranted = 45,
            purchaseToken = "tok-sub-1",
            uid = null
        )
        val e4 = TokenMonitoringService.recordTokenConsumption(
            context = context,
            tokenKind = TokenKind.FREE_TOKEN,
            uid = null
        )

        assertEquals(4, TokenMonitoringService.recordedEvents.value.size)
        assertEquals(4, TokenMonitoringService.pendingEventsQueue.value.size)
        assertEquals(TokenEventType.REWARDED_AD_GRANT, e1.eventType)
        assertEquals(TokenEventType.PURCHASE_SPRAY_CANS, e2.eventType)
        assertEquals(TokenEventType.SUBSCRIPTION_GRANT, e3.eventType)
        assertEquals(TokenEventType.TOKEN_CONSUME, e4.eventType)

        // Re-initializing reloads HMAC-sealed queue
        TokenMonitoringService.initialize(context)
        assertEquals(4, TokenMonitoringService.pendingEventsQueue.value.size)

        val delivered = mutableListOf<Pair<String, TokenEvent>>()
        TokenMonitoringService.sinkOverrideForTest = TokenMonitoringSink { uid, event ->
            delivered += uid to event
            Result.success(Unit)
        }

        val flushedCount = TokenMonitoringService.flushPendingEventsForUser(context, "uid-artist-1")
        assertEquals(4, flushedCount)
        assertEquals(4, delivered.size)
        assertEquals(0, TokenMonitoringService.pendingEventsQueue.value.size)

        // Idempotent second flush sends 0
        assertEquals(0, TokenMonitoringService.flushPendingEventsForUser(context, "uid-artist-1"))

        // Tampering with token monitoring prefs clears untrusted records
        context.getSharedPreferences(TokenMonitoringService.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString("token_monitoring_events_json", "[{\"eventId\":\"forged\"}]")
            .commit()
        TokenMonitoringService.initialize(context)
        assertEquals(0, TokenMonitoringService.recordedEvents.value.size)
    }

    @Test
    fun firebaseBlueprintRulesAndFunctionsConfigVerification() {
        val root = resolveProjectRoot()
        val blueprint = File(root, "firebase-blueprint.json").readText()
        val rules = File(root, "firestore.rules").readText()
        val firebaseJson = File(root, "firebase.json").readText()
        val catalogTs = File(root, "functions/src/catalog.ts").readText()

        // Creation blueprint reconciled with GraffitiRepository.syncSingleToCloud()
        for (field in listOf(
            "outlineThickness", "shadowDepth", "splatSeed", "splatDensity",
            "fillColorIndex", "gradientColorIndex", "outlineColorIndex", "wallIndex"
        )) {
            assertTrue("Blueprint Creation must contain '$field'", blueprint.contains("\"$field\""))
            assertTrue("Rules Creation validator must check '$field'", rules.contains("'$field'"))
        }

        // Wallet & Purchases locked against client writes
        assertTrue(rules.contains("match /users/{userId}/wallet/{docId}"))
        assertTrue(rules.contains("match /users/{userId}/purchases/{purchaseId}"))
        assertTrue(rules.contains("allow write: if false;"))
        assertTrue(rules.contains("match /users/{userId}/token_events/{eventId}"))
        assertTrue(rules.contains("d.eventType in ['REWARDED_AD_GRANT', 'TOKEN_CONSUME']"))
        assertTrue(rules.contains("d.eventId == eventId"))

        // firebase.json & functions target named DB
        assertTrue(firebaseJson.contains("\"functions\""))
        assertTrue(catalogTs.contains("ai-studio-android-projectg-4694c7ae-ae6b-4558-ad44-d8565b269ea9"))
    }
}
