package com.example.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.GraffitiDao
import com.example.data.GraffitiRepository
import com.example.data.SavedGraffiti
import com.example.model.GraffitiFontStyle
import com.example.model.GraffitiPalettes
import com.example.model.MascotCharacter
import com.example.model.SubscriptionTier
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Fake in-memory implementation of GraffitiDao for testing without SQLite dependencies.
 */
class TestGraffitiDao : GraffitiDao {
    private val _items = MutableStateFlow<List<SavedGraffiti>>(emptyList())

    override fun getAllSaved(): Flow<List<SavedGraffiti>> = _items

    override suspend fun getRecentSaved(limit: Int): List<SavedGraffiti> = _items.value.take(limit)

    override suspend fun insertGraffiti(item: SavedGraffiti): Long {
        val nextId = (_items.value.maxOfOrNull { it.id } ?: 0L) + 1L
        val saved = item.copy(id = nextId)
        _items.value = listOf(saved) + _items.value
        return nextId
    }

    override suspend fun deleteById(id: Long) {
        _items.value = _items.value.filter { it.id != id }
    }

    override suspend fun getCount(): Int = _items.value.size

    fun seedCreations(count: Int) {
        val list = mutableListOf<SavedGraffiti>()
        for (i in 1..count) {
            list.add(
                SavedGraffiti(
                    id = i.toLong(),
                    title = "Piece #$i",
                    text = "PIECE$i",
                    fillColorIndex = 0,
                    isGradient = false,
                    gradientColorIndex = 0,
                    outlineColorIndex = 0,
                    wallIndex = 0,
                    lean = false,
                    splats = false,
                    drips = false,
                    highlights = false,
                    fontStyleName = "DON_GRAFFITI",
                    outlineThickness = 14f,
                    shadowDepth = 14f,
                    splatSeed = 42,
                    splatDensity = 12
                )
            )
        }
        _items.value = list
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SubscriptionAndLimitsTest {

    private lateinit var context: Context
    private lateinit var dao: TestGraffitiDao
    private lateinit var repository: GraffitiRepository
    private lateinit var viewModel: GraffitiViewModel

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        // Clear shared preferences
        context.getSharedPreferences("graffiti_creator_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()

        if (com.google.firebase.FirebaseApp.getApps(context).isEmpty()) {
            val options = com.google.firebase.FirebaseOptions.Builder()
                .setApplicationId("1:612681731576:android:9895e0a7901a6daa675a0d")
                .setProjectId("project-graffiti-c3b6d")
                .setApiKey("AIzaSyDbD3mpUBE9GsAMgY6bjW9qIJfIixiiunY")
                .build()
            com.google.firebase.FirebaseApp.initializeApp(context, options)
        }

        dao = TestGraffitiDao()
        repository = GraffitiRepository(dao, null)
        viewModel = GraffitiViewModel(repository, context, null)
    }

    // =========================================================================
    // 1. SubscriptionTier Enum & Constants Tests
    // =========================================================================

    @Test
    fun testSubscriptionTierConstants() {
        assertEquals(3, SubscriptionTier.PACKOUT_PRO_MAX_BLACKBOOK_ITEMS)
        assertEquals(5, SubscriptionTier.PACKOUT_PRO_MAX_NANO_BANANA_GENERATIONS)
    }

    @Test
    fun testSubscriptionTierFromString() {
        // Exact names
        assertEquals(SubscriptionTier.FREE, SubscriptionTier.fromString("FREE"))
        assertEquals(SubscriptionTier.PACKOUT_PRO, SubscriptionTier.fromString("PACKOUT_PRO"))
        assertEquals(SubscriptionTier.PRO_PLUS, SubscriptionTier.fromString("PRO_PLUS"))

        // Product IDs
        assertEquals(SubscriptionTier.PACKOUT_PRO, SubscriptionTier.fromString("graffiti_packout_pro"))
        assertEquals(SubscriptionTier.PRO_PLUS, SubscriptionTier.fromString("graffiti_pro_plus"))

        // Case insensitivity
        assertEquals(SubscriptionTier.PACKOUT_PRO, SubscriptionTier.fromString("Graffiti_Packout_Pro"))
        assertEquals(SubscriptionTier.PRO_PLUS, SubscriptionTier.fromString("GRAFFITI_PRO_PLUS"))

        // Fallbacks
        assertEquals(SubscriptionTier.FREE, SubscriptionTier.fromString(null))
        assertEquals(SubscriptionTier.FREE, SubscriptionTier.fromString(""))
        assertEquals(SubscriptionTier.FREE, SubscriptionTier.fromString("unknown_product"))
    }

    // =========================================================================
    // 2. Entitlement Parsing Tests
    // =========================================================================

    @Test
    fun testParseSubscriptionTierFromEntitlements() {
        // Packout Pro
        val packoutTier = viewModel.parseSubscriptionTier(
            activeEntitlements = setOf("graffiti_packout_pro")
        )
        assertEquals(SubscriptionTier.PACKOUT_PRO, packoutTier)

        // Pro Plus
        val proPlusTier = viewModel.parseSubscriptionTier(
            activeEntitlements = setOf("graffiti_pro_plus")
        )
        assertEquals(SubscriptionTier.PRO_PLUS, proPlusTier)

        // Both entitlements present -> Pro Plus wins
        val bothTier = viewModel.parseSubscriptionTier(
            activeEntitlements = setOf("graffiti_packout_pro", "graffiti_pro_plus")
        )
        assertEquals(SubscriptionTier.PRO_PLUS, bothTier)

        // Generic active entitlement fallback
        val genericTier = viewModel.parseSubscriptionTier(
            activeEntitlements = setOf("vip_lifetime_pass")
        )
        assertEquals(SubscriptionTier.PRO_PLUS, genericTier)

        // Empty -> Free
        val freeTier = viewModel.parseSubscriptionTier(
            activeEntitlements = emptySet()
        )
        assertEquals(SubscriptionTier.FREE, freeTier)
    }

    @Test
    fun testParseSubscriptionTierFromSubscriptionsAndProducts() {
        // From activeSubscriptions
        assertEquals(
            SubscriptionTier.PACKOUT_PRO,
            viewModel.parseSubscriptionTier(activeSubscriptions = setOf("graffiti_packout_pro"))
        )
        assertEquals(
            SubscriptionTier.PRO_PLUS,
            viewModel.parseSubscriptionTier(activeSubscriptions = setOf("graffiti_pro_plus"))
        )

        // From allPurchasedProductIds
        assertEquals(
            SubscriptionTier.PACKOUT_PRO,
            viewModel.parseSubscriptionTier(allPurchasedProductIds = setOf("graffiti_packout_pro"))
        )
        assertEquals(
            SubscriptionTier.PRO_PLUS,
            viewModel.parseSubscriptionTier(allPurchasedProductIds = setOf("graffiti_pro_plus"))
        )
    }

    // =========================================================================
    // 3. StateFlows & Ad-Free Gating Tests
    // =========================================================================

    @Test
    fun testFreeTierStateFlows() {
        viewModel.setSubscriptionTier(SubscriptionTier.FREE)

        assertEquals(SubscriptionTier.FREE, viewModel.subscriptionTier.value)
        assertFalse(viewModel.isProSubscribed.value)
        assertFalse(viewModel.isProPlus.value)
        assertFalse(viewModel.isPackoutPro.value)
        assertFalse(viewModel.isAdFree.value)
    }

    @Test
    fun testPackoutProStateFlows() {
        viewModel.setSubscriptionTier(SubscriptionTier.PACKOUT_PRO)

        assertEquals(SubscriptionTier.PACKOUT_PRO, viewModel.subscriptionTier.value)
        assertTrue(viewModel.isProSubscribed.value)
        assertFalse(viewModel.isProPlus.value)
        assertTrue(viewModel.isPackoutPro.value)
        // Per R5: any active subscription or purchase removes all ads
        assertTrue(viewModel.isAdFree.value)
    }

    @Test
    fun testProPlusStateFlows() {
        viewModel.setSubscriptionTier(SubscriptionTier.PRO_PLUS)

        assertEquals(SubscriptionTier.PRO_PLUS, viewModel.subscriptionTier.value)
        assertTrue(viewModel.isProSubscribed.value)
        assertTrue(viewModel.isProPlus.value)
        assertFalse(viewModel.isPackoutPro.value)
        // 100% Ad-Free on Pro Plus
        assertTrue(viewModel.isAdFree.value)
    }

    // =========================================================================
    // 4. Black Book 3-Item Limit Tests
    // =========================================================================

    @Test
    fun testBlackbookSaveLimitOnFreeTier() {
        viewModel.setSubscriptionTier(SubscriptionTier.FREE)
        dao.seedCreations(0)

        assertFalse("Free users cannot save to Black Book", viewModel.canSaveToBlackbook())

        var callbackSuccess: Boolean? = null
        var callbackMessage: String? = null
        viewModel.saveToBlackbook("My Free Tag") { success, msg ->
            callbackSuccess = success
            callbackMessage = msg
        }

        assertEquals(false, callbackSuccess)
        assertTrue(callbackMessage?.contains("requires a Pro subscription") == true)
    }

    @Test
    fun testBlackbookSaveLimitOnPackoutPro() {
        viewModel.setSubscriptionTier(SubscriptionTier.PACKOUT_PRO)

        // 0 items: Allowed
        dao.seedCreations(0)
        assertTrue(viewModel.canSaveToBlackbook())

        // 1 item: Allowed
        dao.seedCreations(1)
        assertTrue(viewModel.canSaveToBlackbook())

        // 2 items: Allowed
        dao.seedCreations(2)
        assertTrue(viewModel.canSaveToBlackbook())

        // 3 items: BLOCKED (Max 3 reached)
        dao.seedCreations(3)
        assertFalse("3 items must reach Packout Pro limit", viewModel.canSaveToBlackbook())

        // 4 items: BLOCKED
        dao.seedCreations(4)
        assertFalse(viewModel.canSaveToBlackbook())

        // Verify save attempt is rejected with informative message
        var callbackSuccess: Boolean? = null
        var callbackMessage: String? = null
        viewModel.saveToBlackbook("Over Limit Piece") { success, msg ->
            callbackSuccess = success
            callbackMessage = msg
        }

        assertEquals(false, callbackSuccess)
        assertTrue(callbackMessage?.contains("limit reached (3/3 items)") == true)
    }

    @Test
    fun testBlackbookSaveLimitOnProPlus() {
        viewModel.setSubscriptionTier(SubscriptionTier.PRO_PLUS)

        // 0 items: Allowed
        dao.seedCreations(0)
        assertTrue(viewModel.canSaveToBlackbook())

        // 3 items: Allowed
        dao.seedCreations(3)
        assertTrue(viewModel.canSaveToBlackbook())

        // 10 items: Allowed (Unlimited)
        dao.seedCreations(10)
        assertTrue("Pro Plus must have unlimited Black Book saves", viewModel.canSaveToBlackbook())
    }

    // =========================================================================
    // 5. Nano Banana AI Quota Tests
    // =========================================================================

    @Test
    fun testNanoBananaQuotaOnFreeTier() {
        viewModel.setSubscriptionTier(SubscriptionTier.FREE)
        viewModel.resetNanoBananaGenerationsUsed()

        assertFalse("Free tier cannot generate Nano Banana AI art", viewModel.canGenerateNanoBanana())
    }

    @Test
    fun testNanoBananaQuotaOnPackoutPro() {
        viewModel.setSubscriptionTier(SubscriptionTier.PACKOUT_PRO)

        // 0..4 used: Allowed
        viewModel.setNanoBananaGenerationsUsed(0)
        assertTrue(viewModel.canGenerateNanoBanana())

        viewModel.setNanoBananaGenerationsUsed(2)
        assertTrue(viewModel.canGenerateNanoBanana())

        viewModel.setNanoBananaGenerationsUsed(4)
        assertTrue(viewModel.canGenerateNanoBanana())

        // 5 used: BLOCKED
        viewModel.setNanoBananaGenerationsUsed(5)
        assertFalse("5 generations must block Packout Pro", viewModel.canGenerateNanoBanana())

        // 6 used: BLOCKED
        viewModel.setNanoBananaGenerationsUsed(6)
        assertFalse(viewModel.canGenerateNanoBanana())
    }

    @Test
    fun testNanoBananaQuotaOnProPlus() {
        viewModel.setSubscriptionTier(SubscriptionTier.PRO_PLUS)

        // Unlimited regardless of count
        viewModel.setNanoBananaGenerationsUsed(0)
        assertTrue(viewModel.canGenerateNanoBanana())

        viewModel.setNanoBananaGenerationsUsed(5)
        assertTrue(viewModel.canGenerateNanoBanana())

        viewModel.setNanoBananaGenerationsUsed(100)
        assertTrue("Pro Plus must have unlimited Nano Banana generations", viewModel.canGenerateNanoBanana())
    }

    @Test
    fun testNanoBananaGenerationsCounterPersistence() {
        viewModel.resetNanoBananaGenerationsUsed()
        assertEquals(0, viewModel.nanoBananaGenerationsUsed.value)

        viewModel.recordNanoBananaGenerationUsed()
        assertEquals(1, viewModel.nanoBananaGenerationsUsed.value)

        viewModel.recordNanoBananaGenerationUsed()
        assertEquals(2, viewModel.nanoBananaGenerationsUsed.value)

        // Recreate ViewModel and verify loaded from SharedPreferences
        val newVm = GraffitiViewModel(repository, context, null)
        assertEquals(2, newVm.nanoBananaGenerationsUsed.value)
    }

    // =========================================================================
    // 6. Aesthetic Asset Locks Tests
    // =========================================================================

    @Test
    fun testWallLockingRules() {
        val vipWallIdx = GraffitiPalettes.WALLS.indexOfFirst { it.isPro }
        assertTrue("At least one VIP wall exists", vipWallIdx >= 0)

        val freeWallIdx = GraffitiPalettes.WALLS.indexOfFirst { !it.isPro }
        assertTrue("At least one free wall exists", freeWallIdx >= 0)

        // Free tier
        viewModel.setSubscriptionTier(SubscriptionTier.FREE)
        assertTrue(viewModel.isWallLocked(vipWallIdx))
        assertFalse(viewModel.isWallLocked(freeWallIdx))

        // Packout Pro: VIP walls remain locked (Pro Plus only)
        viewModel.setSubscriptionTier(SubscriptionTier.PACKOUT_PRO)
        assertTrue("VIP walls locked on Packout Pro", viewModel.isWallLocked(vipWallIdx))
        assertFalse(viewModel.isWallLocked(freeWallIdx))

        // Pro Plus: All VIP walls unlocked
        viewModel.setSubscriptionTier(SubscriptionTier.PRO_PLUS)
        assertFalse("All VIP walls unlocked on Pro Plus", viewModel.isWallLocked(vipWallIdx))
        assertFalse(viewModel.isWallLocked(freeWallIdx))
    }

    @Test
    fun testMascotLockingRules() {
        val vipMascot = MascotCharacter.SPRAY_CAN // isPro == true
        val freeMascot = MascotCharacter.ALLEY_RAT // isPro == false

        // Free tier
        viewModel.setSubscriptionTier(SubscriptionTier.FREE)
        assertTrue(viewModel.isMascotLocked(vipMascot))
        assertFalse(viewModel.isMascotLocked(freeMascot))

        // Packout Pro: VIP mascots locked
        viewModel.setSubscriptionTier(SubscriptionTier.PACKOUT_PRO)
        assertTrue("VIP mascots locked on Packout Pro", viewModel.isMascotLocked(vipMascot))
        assertFalse(viewModel.isMascotLocked(freeMascot))

        // Pro Plus: All VIP mascots unlocked
        viewModel.setSubscriptionTier(SubscriptionTier.PRO_PLUS)
        assertFalse("All VIP mascots unlocked on Pro Plus", viewModel.isMascotLocked(vipMascot))
        assertFalse(viewModel.isMascotLocked(freeMascot))
    }

    @Test
    fun testFontLockingRules() {
        val vipFont = GraffitiFontStyle.DON_GRAFFITI
        val freeFont = GraffitiFontStyle.SISTER_SPRAY

        // Free tier
        viewModel.setSubscriptionTier(SubscriptionTier.FREE)
        assertTrue(viewModel.isFontLocked(vipFont))
        assertFalse(viewModel.isFontLocked(freeFont))

        // Packout Pro: VIP font locked
        viewModel.setSubscriptionTier(SubscriptionTier.PACKOUT_PRO)
        assertTrue("VIP font locked on Packout Pro", viewModel.isFontLocked(vipFont))
        assertFalse(viewModel.isFontLocked(freeFont))

        // Pro Plus: All VIP fonts unlocked
        viewModel.setSubscriptionTier(SubscriptionTier.PRO_PLUS)
        assertFalse("All VIP fonts unlocked on Pro Plus", viewModel.isFontLocked(vipFont))
        assertFalse(viewModel.isFontLocked(freeFont))
    }
}
