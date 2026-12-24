package com.example.billing

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.test.core.app.ApplicationProvider
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.Purchase
import com.revenuecat.purchases.Offering
import com.revenuecat.purchases.Offerings
import com.revenuecat.purchases.Package
import com.revenuecat.purchases.PackageType
import com.revenuecat.purchases.PresentedOfferingContext
import com.revenuecat.purchases.ProductType
import com.revenuecat.purchases.PurchasesError
import com.revenuecat.purchases.PurchasesErrorCode
import com.revenuecat.purchases.models.InstallmentsInfo
import com.revenuecat.purchases.models.Period
import com.revenuecat.purchases.models.Price
import com.revenuecat.purchases.models.PricingPhase
import com.revenuecat.purchases.models.PurchasingData
import com.revenuecat.purchases.models.StoreProduct
import com.revenuecat.purchases.models.StoreReplacementMode
import com.revenuecat.purchases.models.SubscriptionOption
import com.revenuecat.purchases.models.SubscriptionOptions
import com.example.MainActivity
import com.example.model.PlayStoreSkus
import com.example.model.SubscriptionTier
import com.example.model.UserWalletState
import com.example.ui.GraffitiViewModel
import com.example.ui.TestGraffitiDao
import com.example.ui.findActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BillingActivationTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(GraffitiBillingManager.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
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
    fun testActiveSkusRevenueCatKeyAndPlayConsoleCsvParity() {
        assertEquals("goog_HxWDJmqOznArjjBodojfjrlwHVk", GraffitiBillingManager.REVENUECAT_PUBLIC_API_KEY)
        assertEquals(
            listOf(
                "annual_street_king_499",
                "annual_all_city_legend_999",
                "lifetime_all_city_legend_2199",
                "credits_refill_15_299",
                "credits_refill_45_699"
            ),
            GraffitiBillingManager.SUPPORTED_TEST_SKUS
        )

        val root = resolveProjectRoot()
        val csvFile = File(root, "google_play_products.csv")
        assertTrue("google_play_products.csv must exist at repo root", csvFile.exists())
        val lines = csvFile.readLines().filter { it.isNotBlank() }
        assertEquals("Header + 5 active SKU rows expected", 6, lines.size)
        val csvContent = lines.joinToString("\n")
        for (skuId in GraffitiBillingManager.SUPPORTED_TEST_SKUS) {
            assertTrue("CSV must declare $skuId", csvContent.contains(skuId))
        }

        val mainActivityContent = File(root, "app/src/main/java/com/example/MainActivity.kt").readText()
        assertTrue(
            "MainActivity must reference GraffitiBillingManager.REVENUECAT_PUBLIC_API_KEY",
            mainActivityContent.contains("GraffitiBillingManager.REVENUECAT_PUBLIC_API_KEY")
        )
    }

    @Test
    fun testLegacySkuAliasFallbackOrderAndZeroAliasesOnConsumables() {
        val streetKingCandidates = GraffitiBillingManager.resolveSkuCandidates(PlayStoreSkus.ANNUAL_STREET_KING.skuId)
        assertEquals("annual_street_king_499", streetKingCandidates.first())
        assertTrue(streetKingCandidates.contains("lifetime_street_king_999"))
        assertTrue(streetKingCandidates.contains("graffiti_packout_pro"))

        val annualLegendCandidates = GraffitiBillingManager.resolveSkuCandidates(PlayStoreSkus.ANNUAL_ALL_CITY_LEGEND.skuId)
        assertEquals("annual_all_city_legend_999", annualLegendCandidates.first())
        assertTrue(annualLegendCandidates.contains("graffiti_pro_plus"))

        val lifetimeLegendCandidates = GraffitiBillingManager.resolveSkuCandidates(PlayStoreSkus.LIFETIME_ALL_CITY_LEGEND.skuId)
        assertEquals("lifetime_all_city_legend_2199", lifetimeLegendCandidates.first())
        assertTrue(lifetimeLegendCandidates.contains("lifetime_all_city_legend_1999"))

        assertEquals(listOf("credits_refill_15_299"), GraffitiBillingManager.resolveSkuCandidates("credits_refill_15_299"))
        assertEquals(listOf("credits_refill_45_699"), GraffitiBillingManager.resolveSkuCandidates("credits_refill_45_699"))
        assertEquals(listOf("credits_refill_50_299"), GraffitiBillingManager.resolveSkuCandidates("credits_refill_50_299"))
        assertEquals(listOf("credits_refill_180_699"), GraffitiBillingManager.resolveSkuCandidates("credits_refill_180_699"))
    }

    @Test
    fun testReleaseModeZeroFreeUnlockOnPurchaseOrRestoreError() {
        val prevFlag = GraffitiBillingManager.allowLocalTestUnlock
        try {
            GraffitiBillingManager.allowLocalTestUnlock = false
            val activity = Robolectric.buildActivity(Activity::class.java).setup().get()

            var purchaseSucceeded = false
            var purchaseError: String? = null
            GraffitiBillingManager.purchaseSku(
                activity = activity,
                skuId = PlayStoreSkus.ANNUAL_ALL_CITY_LEGEND.skuId,
                onSuccess = { purchaseSucceeded = true },
                onError = { purchaseError = it }
            )
            assertFalse("Release mode must NEVER unlock on missing Play Store", purchaseSucceeded)
            assertFalse("Release mode must return explicit error", purchaseError.isNullOrBlank())

            var restoredTier: SubscriptionTier? = null
            var restoreError: String? = null
            GraffitiBillingManager.restorePurchasesWithResult(
                context = context,
                onRestored = { tier, _ -> restoredTier = tier },
                onNoPurchaseFound = {},
                onError = { restoreError = it }
            )
            assertNull("Release mode restore must NOT unlock without Play Store", restoredTier)
            assertFalse("Release mode restore must report unavailable", restoreError.isNullOrBlank())

            val prefs = context.getSharedPreferences(GraffitiBillingManager.PREFS_NAME, Context.MODE_PRIVATE)
            assertFalse(prefs.getBoolean("is_pro_subscribed", false))
        } finally {
            GraffitiBillingManager.allowLocalTestUnlock = prevFlag
        }
    }

    @Test
    fun testConsumableCreditsPersistedOnlyWhenConsumeReturnsOk() {
        assertTrue(GraffitiBillingManager.shouldPersistConsumablePurchase(BillingClient.BillingResponseCode.OK))
        assertFalse(GraffitiBillingManager.shouldPersistConsumablePurchase(BillingClient.BillingResponseCode.ERROR))
        assertFalse(GraffitiBillingManager.shouldPersistConsumablePurchase(BillingClient.BillingResponseCode.USER_CANCELED))
        assertFalse(GraffitiBillingManager.shouldPersistConsumablePurchase(BillingClient.BillingResponseCode.SERVICE_UNAVAILABLE))
        assertFalse(GraffitiBillingManager.shouldPersistConsumablePurchase(BillingClient.BillingResponseCode.ITEM_UNAVAILABLE))
    }

    @Test
    fun testPurchaseMatchingRejectsUnrelatedSkusAndDoesNotFallbackToFirstOrNull() {
        val unrelatedPurchase = Purchase(
            """{"orderId":"GPA.1","packageName":"com.aistudio.graffiti.qpmkrz","productId":"annual_street_king_499","purchaseTime":1700000000000,"purchaseState":0,"purchaseToken":"tok1"}""",
            "sig1"
        )
        val matchingAliasPurchase = Purchase(
            """{"orderId":"GPA.2","packageName":"com.aistudio.graffiti.qpmkrz","productId":"lifetime_all_city_legend_1999","purchaseTime":1700000000000,"purchaseState":0,"purchaseToken":"tok2"}""",
            "sig2"
        )
        val pendingPurchase = Purchase(
            """{"orderId":"GPA.3","packageName":"com.aistudio.graffiti.qpmkrz","productId":"lifetime_all_city_legend_2199","purchaseTime":1700000000000,"purchaseState":4,"purchaseToken":"tok3"}""",
            "sig3"
        )

        val acceptedForLegend = GraffitiBillingManager.resolveSkuCandidates(PlayStoreSkus.LIFETIME_ALL_CITY_LEGEND.skuId).toSet()
        assertNull(
            "Must NOT fall back to unrelated purchase when requested SKU is absent",
            GraffitiBillingManager.resolveMatchingPurchase(listOf(unrelatedPurchase), acceptedForLegend)
        )
        assertSame(
            matchingAliasPurchase,
            GraffitiBillingManager.resolveMatchingPurchase(listOf(unrelatedPurchase, matchingAliasPurchase), acceptedForLegend)
        )
        assertEquals(Purchase.PurchaseState.PENDING, pendingPurchase.purchaseState)
    }

    @Test
    fun testViewModelTierResolutionWithoutEntitlementsAndExpiredAnnualRevertsToFree() {
        if (com.google.firebase.FirebaseApp.getApps(context).isEmpty()) {
            val options = com.google.firebase.FirebaseOptions.Builder()
                .setApplicationId("1:612681731576:android:9895e0a7901a6daa675a0d")
                .setProjectId("project-graffiti-c3b6d")
                .setApiKey("AIzaSyDbD3mpUBE9GsAMgY6bjW9qIJfIixiiunY")
                .build()
            com.google.firebase.FirebaseApp.initializeApp(context, options)
        }
        val vm = GraffitiViewModel(com.example.data.GraffitiRepository(TestGraffitiDao(), null), context)

        // Active subscription without RC entitlements.all mapped
        assertEquals(
            SubscriptionTier.STREET_KING_ANNUAL,
            vm.parseSubscriptionTier(
                activeEntitlements = emptySet(),
                activeSubscriptions = setOf("annual_street_king_499:annual-base"),
                allPurchasedProductIds = setOf("annual_street_king_499")
            )
        )

        // Lifetime in allPurchasedProductIds without RC entitlements.all mapped
        assertEquals(
            SubscriptionTier.ALL_CITY_LEGEND_1999,
            vm.parseSubscriptionTier(
                activeEntitlements = emptySet(),
                activeSubscriptions = emptySet(),
                allPurchasedProductIds = setOf("lifetime_all_city_legend_2199")
            )
        )

        // Legacy PACKOUT_PRO / PRO_PLUS parsing preserved
        assertEquals(
            SubscriptionTier.PACKOUT_PRO,
            vm.parseSubscriptionTier(activeEntitlements = setOf("graffiti_packout_pro"))
        )
        assertEquals(
            SubscriptionTier.PRO_PLUS,
            vm.parseSubscriptionTier(activeEntitlements = setOf("graffiti_pro_plus"))
        )

        // Expired annual subscription present ONLY in allPurchasedProductIds -> FREE
        assertEquals(
            SubscriptionTier.FREE,
            vm.parseSubscriptionTier(
                activeEntitlements = emptySet(),
                activeSubscriptions = emptySet(),
                allPurchasedProductIds = setOf("annual_all_city_legend_999", "annual_street_king_499")
            )
        )
    }

    @Test
    fun testPersistRestoredTierLocallyDoesNotDuplicateCredits() {
        val afterPurchase = GraffitiBillingManager.persistPurchaseLocally(
            context,
            PlayStoreSkus.LIFETIME_ALL_CITY_LEGEND.skuId
        )
        assertEquals(UserWalletState.DEFAULT_STARTER_CREDITS + 100, afterPurchase.aiCredits)

        val restored1 = GraffitiBillingManager.persistRestoredTierLocally(
            context,
            SubscriptionTier.ALL_CITY_LEGEND_1999
        )
        val restored2 = GraffitiBillingManager.persistRestoredTierLocally(
            context,
            SubscriptionTier.ALL_CITY_LEGEND_1999
        )
        assertEquals(SubscriptionTier.ALL_CITY_LEGEND_1999, restored1.tier)
        assertEquals(100, restored1.aiCredits)
        assertEquals(100, restored2.aiCredits)
    }

    @Test
    fun testContextFindActivityUnwrapsNestedWrappersAndHandlesEdgeCases() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val wrapped1 = ContextWrapper(activity)
        val wrapped2 = ContextWrapper(wrapped1)
        assertSame(activity, activity.findActivity())
        assertSame(activity, wrapped1.findActivity())
        assertSame(activity, wrapped2.findActivity())

        val appWrapped = ContextWrapper(context.applicationContext)
        assertNull(context.applicationContext.findActivity())
        assertNull(appWrapped.findActivity())

        val selfLoopWrapper = object : ContextWrapper(null) {
            override fun getBaseContext(): Context = this
        }
        assertNull(selfLoopWrapper.findActivity())
    }

    @Test
    fun testGraffitiScreenSavePrintPaywallNoteAndProSubscriptionDialogCatalogBinding() {
        val root = resolveProjectRoot()
        val screenSource = File(root, "app/src/main/java/com/example/ui/GraffitiScreen.kt").readText()
        val dialogSource = File(root, "app/src/main/java/com/example/ui/components/ProSubscriptionDialog.kt").readText()

        assertTrue(
            "GraffitiScreen must pass Save/Print paid-access note on redirect",
            screenSource.contains("🔒 Make any purchase (VIP plan or AI Spray Can pack) to save, export, or print.")
        )
        assertTrue(
            "GraffitiScreen must gate Save/Print/Export via requirePaidAccess",
            screenSource.contains("requirePaidAccess")
        )
        assertTrue(
            "GraffitiScreen must refresh store catalog when paywall opens",
            screenSource.contains("viewModel.refreshStoreCatalog()")
        )
        assertTrue(
            "GraffitiScreen must resolve activity via findActivity() ?: MainActivity.getInstance()",
            screenSource.contains("context.findActivity() ?: MainActivity.getInstance()")
        )
        assertFalse(
            "GraffitiScreen must NOT contain menu_secure_flag toggle",
            screenSource.contains("menu_secure_flag")
        )

        assertTrue(
            "ProSubscriptionDialog must bind StoreCatalogState",
            dialogSource.contains("StoreCatalogState")
        )
        assertTrue(
            "ProSubscriptionDialog must expose banner_store_diagnostics",
            dialogSource.contains("banner_store_diagnostics")
        )

        val catalog = StoreCatalogState(
            isLoading = false,
            isPlayStoreInstalled = true,
            skus = mapOf(
                PlayStoreSkus.ANNUAL_STREET_KING.skuId to StoreSkuInfo(
                    skuId = PlayStoreSkus.ANNUAL_STREET_KING.skuId,
                    formattedPrice = "£3.99",
                    isAvailableOnStore = true,
                    source = StoreCatalogSource.GOOGLE_PLAY_BILLING
                )
            )
        )
        assertEquals("£3.99", catalog.priceOrFallback(PlayStoreSkus.ANNUAL_STREET_KING.skuId, "$4.99"))
        assertEquals("$9.99", catalog.priceOrFallback(PlayStoreSkus.ANNUAL_ALL_CITY_LEGEND.skuId, "$9.99"))
    }

    private fun fakeStoreProduct(
        id: String,
        formattedPrice: String,
        type: ProductType = ProductType.SUBS
    ): StoreProduct {
        val cleanId = id.substringBefore(':')
        return object : StoreProduct {
            override val id: String = id
            override val type: ProductType = type
            override val price: Price = Price(formattedPrice, 4990000L, "USD")
            override val name: String = cleanId
            override val title: String = cleanId
            override val description: String = cleanId
            override val period: Period? = null
            override val subscriptionOptions: SubscriptionOptions? = null
            override val defaultOption: SubscriptionOption? = null
            override val purchasingData: PurchasingData = object : PurchasingData {
                override val productId: String = cleanId
                override val productType: ProductType = type
            }
            @Deprecated("Deprecated in StoreProduct")
            override val presentedOfferingIdentifier: String? = "default"
            override val presentedOfferingContext: PresentedOfferingContext? = PresentedOfferingContext("default")
            @Deprecated("Deprecated in StoreProduct")
            override val sku: String = cleanId
            @Deprecated("Deprecated in StoreProduct")
            override fun copyWithOfferingId(offeringId: String): StoreProduct = this
            override fun copyWithPresentedOfferingContext(presentedOfferingContext: PresentedOfferingContext?): StoreProduct = this
        }
    }

    @Test
    fun testApplyOfferingsToCatalogDoesNotOverwritePrimaryPlaySkuWithLegacyAlias() {
        val baseCatalog = mapOf(
            PlayStoreSkus.ANNUAL_STREET_KING.skuId to StoreSkuInfo(
                skuId = PlayStoreSkus.ANNUAL_STREET_KING.skuId,
                resolvedStoreSkuId = PlayStoreSkus.ANNUAL_STREET_KING.skuId,
                formattedPrice = "$4.99",
                isAvailableOnStore = true,
                source = StoreCatalogSource.GOOGLE_PLAY_BILLING
            ),
            PlayStoreSkus.ANNUAL_ALL_CITY_LEGEND.skuId to StoreSkuInfo(
                skuId = PlayStoreSkus.ANNUAL_ALL_CITY_LEGEND.skuId,
                resolvedStoreSkuId = PlayStoreSkus.ANNUAL_ALL_CITY_LEGEND.skuId,
                formattedPrice = "$9.99",
                isAvailableOnStore = true,
                source = StoreCatalogSource.GOOGLE_PLAY_BILLING
            ),
            PlayStoreSkus.LIFETIME_ALL_CITY_LEGEND.skuId to StoreSkuInfo(
                skuId = PlayStoreSkus.LIFETIME_ALL_CITY_LEGEND.skuId,
                resolvedStoreSkuId = PlayStoreSkus.LIFETIME_ALL_CITY_LEGEND.skuId,
                formattedPrice = "$21.99",
                isAvailableOnStore = false,
                source = StoreCatalogSource.UNAVAILABLE
            )
        )

        val packages = listOf(
            // Un-updated RC Offering still points Street King at legacy alias
            Package(
                identifier = "\$rc_annual_legacy",
                packageType = PackageType.ANNUAL,
                product = fakeStoreProduct("graffiti_packout_pro", "$9.99", ProductType.INAPP),
                presentedOfferingContext = PresentedOfferingContext("default")
            ),
            // Updated RC Offering points Annual Legend at primary SKU with base plan suffix
            Package(
                identifier = "\$rc_annual_legend",
                packageType = PackageType.ANNUAL,
                product = fakeStoreProduct("annual_all_city_legend_999:annual-base", "£8.99", ProductType.SUBS),
                presentedOfferingContext = PresentedOfferingContext("default")
            ),
            // Unavailable Lifetime Pass falls back to RC Offering legacy alias
            Package(
                identifier = "\$rc_lifetime",
                packageType = PackageType.LIFETIME,
                product = fakeStoreProduct("lifetime_all_city_legend_1999", "$19.99", ProductType.INAPP),
                presentedOfferingContext = PresentedOfferingContext("default")
            )
        )
        val offering = Offering("default", "Default", emptyMap(), packages)
        val offerings = Offerings(offering, mapOf("default" to offering))

        val enriched = GraffitiBillingManager.applyOfferingsToCatalog(baseCatalog, offerings)

        // Primary GOOGLE_PLAY_BILLING SKU must NOT be overwritten by legacy RC alias
        val streetKing = enriched.getValue(PlayStoreSkus.ANNUAL_STREET_KING.skuId)
        assertEquals(StoreCatalogSource.GOOGLE_PLAY_BILLING, streetKing.source)
        assertEquals(PlayStoreSkus.ANNUAL_STREET_KING.skuId, streetKing.resolvedStoreSkuId)
        assertEquals("$4.99", streetKing.formattedPrice)

        // Primary RC Offering SKU (with :basePlanId suffix) enriches primary GOOGLE_PLAY_BILLING entry
        val annualLegend = enriched.getValue(PlayStoreSkus.ANNUAL_ALL_CITY_LEGEND.skuId)
        assertEquals(StoreCatalogSource.REVENUECAT_OFFERING, annualLegend.source)
        assertEquals(PlayStoreSkus.ANNUAL_ALL_CITY_LEGEND.skuId, annualLegend.resolvedStoreSkuId)
        assertEquals("£8.99", annualLegend.formattedPrice)

        // UNAVAILABLE SKU gets enriched by RC Offering even if alias
        val lifetime = enriched.getValue(PlayStoreSkus.LIFETIME_ALL_CITY_LEGEND.skuId)
        assertEquals(StoreCatalogSource.REVENUECAT_OFFERING, lifetime.source)
        assertEquals("lifetime_all_city_legend_1999", lifetime.resolvedStoreSkuId)
        assertEquals("$19.99", lifetime.formattedPrice)
        assertTrue(lifetime.isAvailableOnStore)
    }

    @Test
    fun testPurchaseTokenDeduplicationAndFreshConsumableItemNotOwnedRecovery() {
        // Fresh active-session purchase allows ITEM_NOT_OWNED recovery when RC already consumed via broadcast
        assertTrue(
            GraffitiBillingManager.shouldPersistConsumablePurchase(
                BillingClient.BillingResponseCode.OK,
                isFreshActiveSessionPurchase = true
            )
        )
        assertTrue(
            GraffitiBillingManager.shouldPersistConsumablePurchase(
                BillingClient.BillingResponseCode.ITEM_NOT_OWNED,
                isFreshActiveSessionPurchase = true
            )
        )
        assertFalse(
            GraffitiBillingManager.shouldPersistConsumablePurchase(
                BillingClient.BillingResponseCode.ITEM_NOT_OWNED,
                isFreshActiveSessionPurchase = false
            )
        )
        assertFalse(
            GraffitiBillingManager.shouldPersistConsumablePurchase(
                BillingClient.BillingResponseCode.ERROR,
                isFreshActiveSessionPurchase = true
            )
        )

        // Same purchaseToken must only credit AI paint cans ONCE
        val token = "tok_refill_unique_001"
        assertFalse(GraffitiBillingManager.isPurchaseTokenAlreadyCredited(context, token))
        assertTrue(GraffitiBillingManager.recordAndPersistPurchaseOnce(context, PlayStoreSkus.REFILL_50.skuId, token))
        assertTrue(GraffitiBillingManager.isPurchaseTokenAlreadyCredited(context, token))
        assertFalse(
            "Duplicate token must NOT grant credits a second time",
            GraffitiBillingManager.recordAndPersistPurchaseOnce(context, PlayStoreSkus.REFILL_50.skuId, token)
        )

        val prefs = context.getSharedPreferences(GraffitiBillingManager.PREFS_NAME, Context.MODE_PRIVATE)
        assertEquals(50, prefs.getInt("wallet_ai_credits", 0))

        // Distinct second token credits normally
        assertTrue(GraffitiBillingManager.recordAndPersistPurchaseOnce(context, PlayStoreSkus.REFILL_50.skuId, "tok_refill_unique_002"))
        assertEquals(100, prefs.getInt("wallet_ai_credits", 0))
    }

    @Test
    fun testPlayPurchaseVerificationResultUnavailableDoesNotRevokePro() {
        // On Robolectric without Google Play Store installed, verifyActivePlayPurchasesResult returns Unavailable (never Verified(null))
        var result: PlayPurchaseVerificationResult? = null
        GraffitiBillingManager.verifyActivePlayPurchasesResult(context) { result = it }
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

        assertTrue(
            "Missing/unavailable Play Store must return Unavailable so paid tiers are never falsely revoked",
            result is PlayPurchaseVerificationResult.Unavailable
        )

        // Verify MainActivity & GraffitiViewModel guard revokePro() behind PlayPurchaseVerificationResult.Verified
        val root = resolveProjectRoot()
        val mainActivitySource = File(root, "app/src/main/java/com/example/MainActivity.kt").readText()
        val viewModelSource = File(root, "app/src/main/java/com/example/ui/GraffitiViewModel.kt").readText()

        assertTrue(
            "MainActivity must call verifyActivePlayPurchasesResult",
            mainActivitySource.contains("verifyActivePlayPurchasesResult")
        )
        assertTrue(
            "MainActivity must handle PlayPurchaseVerificationResult.Unavailable without revoking",
            mainActivitySource.contains("PlayPurchaseVerificationResult.Unavailable")
        )
        assertTrue(
            "GraffitiViewModel must call verifyActivePlayPurchasesResult",
            viewModelSource.contains("verifyActivePlayPurchasesResult")
        )
        assertTrue(
            "GraffitiViewModel must handle PlayPurchaseVerificationResult.Unavailable without revoking",
            viewModelSource.contains("PlayPurchaseVerificationResult.Unavailable")
        )

        // Friendly error for DEVELOPER_ERROR signing mismatch surfaces actionable guidance
        val devErr = PurchasesError(
            PurchasesErrorCode.PurchaseInvalidError,
            "DebugMessage: Please ensure the app is signed correctly.. ErrorCode: DEVELOPER_ERROR."
        )
        val msg = GraffitiBillingManager.friendlyMessage(devErr)
        assertTrue(
            "DEVELOPER_ERROR signing message must mention Google Play / Internal Testing",
            msg.contains("Google Play", ignoreCase = true)
        )
    }

    @Test
    fun testPrimarySkuLookupIgnoresLegacyAliasInOfferings() {
        val legacyOnlyPackages = listOf(
            Package(
                identifier = "\$rc_legacy_king",
                packageType = PackageType.LIFETIME,
                product = fakeStoreProduct("graffiti_packout_pro", "$9.99", ProductType.INAPP),
                presentedOfferingContext = PresentedOfferingContext("default")
            ),
            Package(
                identifier = "\$rc_legacy_legend",
                packageType = PackageType.LIFETIME,
                product = fakeStoreProduct("graffiti_pro_plus", "$19.99", ProductType.INAPP),
                presentedOfferingContext = PresentedOfferingContext("default")
            )
        )
        val legacyOffering = Offering("default", "Default", emptyMap(), legacyOnlyPackages)
        val legacyOfferings = Offerings(legacyOffering, mapOf("default" to legacyOffering))

        // Primary-only search MUST return null so legacy RC Offerings never poison primary SKU resolution
        assertNull(
            GraffitiBillingManager.findMatchingPackageInOfferings(
                legacyOfferings,
                listOf(PlayStoreSkus.ANNUAL_STREET_KING.skuId)
            )
        )
        assertNull(
            GraffitiBillingManager.findMatchingPackageInOfferings(
                legacyOfferings,
                listOf(PlayStoreSkus.ANNUAL_ALL_CITY_LEGEND.skuId)
            )
        )

        // Primary SKU package with :annual-base suffix matches cleanly
        val primaryPackages = listOf(
            Package(
                identifier = "\$rc_annual",
                packageType = PackageType.ANNUAL,
                product = fakeStoreProduct("annual_street_king_499:annual-base", "$4.99", ProductType.SUBS),
                presentedOfferingContext = PresentedOfferingContext("default")
            )
        )
        val primaryOffering = Offering("default", "Default", emptyMap(), primaryPackages)
        val primaryOfferings = Offerings(primaryOffering, mapOf("default" to primaryOffering))

        val matched = GraffitiBillingManager.findMatchingPackageInOfferings(
            primaryOfferings,
            listOf(PlayStoreSkus.ANNUAL_STREET_KING.skuId)
        )
        assertEquals("annual_street_king_499:annual-base", matched?.product?.id)
    }

    private fun fakeSubscriptionOption(id: String): SubscriptionOption {
        return object : SubscriptionOption {
            override val id: String = id
            override val pricingPhases: List<PricingPhase> = emptyList()
            override val tags: List<String> = emptyList()
            override val presentedOfferingIdentifier: String? = "default"
            override val presentedOfferingContext: PresentedOfferingContext? = PresentedOfferingContext("default")
            override val purchasingData: PurchasingData = object : PurchasingData {
                override val productId: String = PlayStoreSkus.ANNUAL_STREET_KING.skuId
                override val productType: ProductType = ProductType.SUBS
            }
            override val installmentsInfo: InstallmentsInfo? = null
        }
    }

    @Test
    fun testAnnualBaseOfferSelectionAndSubscriptionReplacementMode() {
        // Generic base-plan offer selector prefers basePlanId == "annual-base" with offerId == null
        val offers = listOf(
            Triple("monthly-promo", "intro-offer", "tok_monthly"),
            Triple("annual-base", "promo-10pct", "tok_annual_promo"),
            Triple("annual-base", null as String?, "tok_annual_base"),
            Triple("prepaid-yearly", null as String?, "tok_prepaid")
        )
        val picked = GraffitiBillingManager.selectPreferredBasePlanOffer(
            offers = offers,
            basePlanIdOf = { it.first },
            offerIdOf = { it.second }
        )
        assertEquals("tok_annual_base", picked?.third)

        // RevenueCat SubscriptionOptions selector also prefers "annual-base" base plan
        val promoOpt = fakeSubscriptionOption("annual-base:promo")
        val monthlyOpt = fakeSubscriptionOption("monthly-base")
        val annualBaseOpt = fakeSubscriptionOption("annual-base")
        val rcProduct = object : StoreProduct by fakeStoreProduct(
            "annual_street_king_499:annual-base",
            "$4.99",
            ProductType.SUBS
        ) {
            override val subscriptionOptions: SubscriptionOptions =
                SubscriptionOptions(listOf(monthlyOpt, promoOpt, annualBaseOpt))
            override val defaultOption: SubscriptionOption = monthlyOpt
        }
        assertSame(annualBaseOpt, GraffitiBillingManager.selectPreferredRcSubscriptionOption(rcProduct))

        // Upgrade (Street King $4.99 -> All-City Legend $9.99) uses CHARGE_PRORATED_PRICE
        val (upgradeRcMode, upgradeDirectMode) = GraffitiBillingManager.selectSubscriptionReplacementMode(
            PlayStoreSkus.ANNUAL_STREET_KING.skuId,
            PlayStoreSkus.ANNUAL_ALL_CITY_LEGEND.skuId
        )
        assertEquals(StoreReplacementMode.CHARGE_PRORATED_PRICE, upgradeRcMode)
        assertEquals(
            BillingFlowParams.ProductDetailsParams.SubscriptionProductReplacementParams.ReplacementMode.CHARGE_PRORATED_PRICE,
            upgradeDirectMode
        )

        // Downgrade (All-City Legend $9.99 -> Street King $4.99) uses DEFERRED (avoids Play DEVELOPER_ERROR)
        val (downgradeRcMode, downgradeDirectMode) = GraffitiBillingManager.selectSubscriptionReplacementMode(
            PlayStoreSkus.ANNUAL_ALL_CITY_LEGEND.skuId,
            PlayStoreSkus.ANNUAL_STREET_KING.skuId
        )
        assertEquals(StoreReplacementMode.DEFERRED, downgradeRcMode)
        assertEquals(
            BillingFlowParams.ProductDetailsParams.SubscriptionProductReplacementParams.ReplacementMode.DEFERRED,
            downgradeDirectMode
        )
    }
}
