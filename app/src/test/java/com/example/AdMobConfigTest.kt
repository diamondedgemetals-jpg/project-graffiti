package com.example

import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import com.example.ads.AdIds
import com.example.ads.RewardedAdManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.Properties

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AdMobConfigTest {

    companion object {
        const val EXPECTED_ADMOB_APP_ID = "ca-app-pub-4285355284769713~5204371892"
        const val EXPECTED_ADMOB_APP_OPEN_AD_UNIT_ID = "ca-app-pub-4285355284769713/8796082210"
        const val EXPECTED_ADMOB_BANNER_AD_UNIT_ID = "ca-app-pub-4285355284769713/3572942014"
        const val EXPECTED_PUBLISHER_ID = "pub-4285355284769713"
        const val EXPECTED_APP_ADS_TXT_RECORD = "google.com, pub-4285355284769713, DIRECT, f08c47fec0942fa0"
    }

    private fun findProjectRoot(): File {
        var current: File? = File(".").canonicalFile
        while (current != null) {
            if (File(current, "keystore.properties").exists() && File(current, "settings.gradle.kts").exists()) {
                return current
            }
            current = current.parentFile
        }
        return File(".").canonicalFile
    }

    @Test
    fun keystoreProperties_containsExpectedAdMobIds() {
        val root = findProjectRoot()
        val keystorePropsFile = File(root, "keystore.properties")
        assertTrue("keystore.properties must exist at ${keystorePropsFile.absolutePath}", keystorePropsFile.exists())

        val props = Properties().apply {
            keystorePropsFile.inputStream().use { load(it) }
        }

        val appId = props.getProperty("admobAppId")
        val appOpenId = props.getProperty("admobAppOpenId")
        val bannerId = props.getProperty("admobBannerId")

        assertEquals("admobAppId in keystore.properties must match", EXPECTED_ADMOB_APP_ID, appId)
        assertEquals("admobAppOpenId in keystore.properties must match", EXPECTED_ADMOB_APP_OPEN_AD_UNIT_ID, appOpenId)
        assertEquals("admobBannerId in keystore.properties must match", EXPECTED_ADMOB_BANNER_AD_UNIT_ID, bannerId)
    }

    @Test
    fun buildConfig_containsExpectedAdMobAppId() {
        assertEquals(
            "BuildConfig.ADMOB_APP_ID must match expected AdMob App ID",
            EXPECTED_ADMOB_APP_ID,
            BuildConfig.ADMOB_APP_ID
        )
    }

    @Test
    fun buildConfig_containsValidAdMobUnitIds() {
        assertTrue(
            "BuildConfig.ADMOB_APP_OPEN_ID must not be blank",
            BuildConfig.ADMOB_APP_OPEN_ID.isNotBlank()
        )
        assertTrue(
            "BuildConfig.ADMOB_APP_OPEN_ID must start with ca-app-pub-",
            BuildConfig.ADMOB_APP_OPEN_ID.startsWith("ca-app-pub-")
        )
        assertTrue(
            "BuildConfig.ADMOB_BANNER_ID must start with ca-app-pub-",
            BuildConfig.ADMOB_BANNER_ID.startsWith("ca-app-pub-")
        )
        assertEquals(
            "Debug build must use Google test banner unit",
            AdIds.TEST_BANNER,
            BuildConfig.ADMOB_BANNER_ID
        )
    }

    @Test
    fun manifest_metadataContainsExpectedAdMobAppId() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appInfo = context.packageManager.getApplicationInfo(
            context.packageName,
            PackageManager.GET_META_DATA
        )
        assertNotNull("ApplicationInfo metaData must not be null", appInfo.metaData)

        val appIdFromManifest = appInfo.metaData.getString("com.google.android.gms.ads.APPLICATION_ID")
        assertEquals(
            "com.google.android.gms.ads.APPLICATION_ID in merged manifest must match expected AdMob App ID",
            EXPECTED_ADMOB_APP_ID,
            appIdFromManifest
        )
    }

    @Test
    fun manifestSource_usesAdMobAppIdPlaceholder() {
        val root = findProjectRoot()
        val manifestFile = File(root, "app/src/main/AndroidManifest.xml")
        assertTrue("AndroidManifest.xml must exist", manifestFile.exists())
        val content = manifestFile.readText()

        assertTrue(
            "AndroidManifest.xml must reference \${admobAppId} placeholder",
            content.contains("""android:value="${'$'}{admobAppId}"""")
        )
    }

    @Test
    fun buildGradleKts_configuresAdMobPlaceholdersAndFallbacks() {
        val root = findProjectRoot()
        val buildGradle = File(root, "app/build.gradle.kts")
        assertTrue("app/build.gradle.kts must exist", buildGradle.exists())
        val content = buildGradle.readText()

        assertTrue(
            "build.gradle.kts must configure manifestPlaceholders[\"admobAppId\"]",
            content.contains("""manifestPlaceholders["admobAppId"] = admobAppId""")
        )
        assertTrue(
            "build.gradle.kts must configure buildConfigField ADMOB_APP_ID",
            content.contains("""buildConfigField("String", "ADMOB_APP_ID", "\"${'$'}admobAppId\"")""")
        )
        assertTrue(
            "build.gradle.kts must include release fallback for admobAppOpenId",
            content.contains(EXPECTED_ADMOB_APP_OPEN_AD_UNIT_ID)
        )
        assertTrue(
            "build.gradle.kts must include release fallback for admobBannerId",
            content.contains(EXPECTED_ADMOB_BANNER_AD_UNIT_ID)
        )
        assertTrue(
            "build.gradle.kts must configure ADMOB_REWARDED_SUFFIX",
            content.contains("ADMOB_REWARDED_SUFFIX")
        )
    }

    @Test
    fun mainActivitySource_hasLiveAdMobFallbackAndChecksIsAdFree() {
        val root = findProjectRoot()
        val adIdsFile = File(root, "app/src/main/java/com/example/ads/AdIds.kt")
        assertTrue("AdIds.kt must exist", adIdsFile.exists())
        val adIdsContent = adIdsFile.readText()

        assertTrue(
            "AdIds.kt must have fallback to EXPECTED_ADMOB_APP_OPEN_AD_UNIT_ID",
            adIdsContent.contains(EXPECTED_ADMOB_APP_OPEN_AD_UNIT_ID)
        )
        assertTrue(
            "AdIds.kt must have fallback to EXPECTED_ADMOB_BANNER_AD_UNIT_ID",
            adIdsContent.contains(EXPECTED_ADMOB_BANNER_AD_UNIT_ID)
        )

        val mainActivityFile = File(root, "app/src/main/java/com/example/MainActivity.kt")
        assertTrue("MainActivity.kt must exist", mainActivityFile.exists())
        val mainActivityContent = mainActivityFile.readText()

        assertTrue(
            "MainActivity must check viewModel.isAdFree.value",
            mainActivityContent.contains("viewModel.isAdFree.value")
        )
    }

    @Test
    fun adIds_debugBuildAlwaysUsesOfficialTestUnits_andReleaseResolvesLiveUnits() {
        assertTrue("Unit test build is expected to be debug", BuildConfig.DEBUG)
        assertEquals(AdIds.TEST_APP_OPEN, AdIds.APP_OPEN)
        assertEquals(AdIds.TEST_BANNER, AdIds.BANNER)
        assertEquals(EXPECTED_PUBLISHER_ID, AdIds.PUBLISHER_ID)
        assertEquals(EXPECTED_APP_ADS_TXT_RECORD, AdIds.APP_ADS_TXT_RECORD)

        assertEquals(
            AdIds.TEST_APP_OPEN,
            AdIds.resolveAppOpenId(isDebug = true, configuredId = EXPECTED_ADMOB_APP_OPEN_AD_UNIT_ID)
        )
        assertEquals(
            EXPECTED_ADMOB_APP_OPEN_AD_UNIT_ID,
            AdIds.resolveAppOpenId(isDebug = false, configuredId = "")
        )
        assertEquals(
            EXPECTED_ADMOB_APP_OPEN_AD_UNIT_ID,
            AdIds.resolveAppOpenId(isDebug = false, configuredId = AdIds.TEST_APP_OPEN)
        )
        val customLiveId = "ca-app-pub-4285355284769713/1111222233"
        assertEquals(
            customLiveId,
            AdIds.resolveAppOpenId(isDebug = false, configuredId = customLiveId)
        )

        assertEquals(
            AdIds.TEST_BANNER,
            AdIds.resolveBannerId(isDebug = true, configuredId = EXPECTED_ADMOB_BANNER_AD_UNIT_ID)
        )
        assertEquals(
            EXPECTED_ADMOB_BANNER_AD_UNIT_ID,
            AdIds.resolveBannerId(isDebug = false, configuredId = "")
        )
        assertEquals(
            EXPECTED_ADMOB_BANNER_AD_UNIT_ID,
            AdIds.resolveBannerId(isDebug = false, configuredId = AdIds.TEST_BANNER)
        )
        assertEquals(
            "ca-app-pub-4285355284769713/4444555566",
            AdIds.resolveBannerId(isDebug = false, configuredId = "ca-app-pub-4285355284769713/4444555566")
        )
    }

    @Test
    fun rewardedAdManager_isEnabledMatchesBuildTypeAndReleaseConfigIncludingSuffix() {
        try {
            assertTrue("Debug build should enable RewardedAdManager with test unit", RewardedAdManager.isEnabled())
            assertEquals(RewardedAdManager.TEST_REWARDED_AD_UNIT, RewardedAdManager.getAdUnitId())

            RewardedAdManager.isDebugOverrideForTest = false
            RewardedAdManager.configuredReleaseIdOverrideForTest = ""
            RewardedAdManager.configuredReleaseSuffixOverrideForTest = ""
            assertFalse("Release build with blank rewarded config must disable rewarded ads", RewardedAdManager.isEnabled())
            assertNull(RewardedAdManager.getAdUnitId())

            RewardedAdManager.configuredReleaseIdOverrideForTest = RewardedAdManager.TEST_REWARDED_AD_UNIT
            assertFalse("Release build must reject Google test rewarded unit", RewardedAdManager.isEnabled())
            assertNull(RewardedAdManager.getAdUnitId())

            val liveRewardedId = "ca-app-pub-4285355284769713/9999888877"
            RewardedAdManager.configuredReleaseIdOverrideForTest = liveRewardedId
            assertTrue("Release build with valid live admobRewardedId must enable rewarded ads", RewardedAdManager.isEnabled())
            assertEquals(liveRewardedId, RewardedAdManager.getAdUnitId())

            // Configurable suffix fallback using user publisher account ID
            RewardedAdManager.configuredReleaseIdOverrideForTest = ""
            RewardedAdManager.configuredReleaseSuffixOverrideForTest = "1234567890"
            assertTrue("Release build with numeric rewarded suffix must enable rewarded ads", RewardedAdManager.isEnabled())
            assertEquals("ca-app-pub-4285355284769713/1234567890", RewardedAdManager.getAdUnitId())
        } finally {
            RewardedAdManager.resetForTest()
        }
    }

    @Test
    fun rewardedAdManager_showAdInvokesUnavailableWhenDisabled() {
        val controller = Robolectric.buildActivity(Activity::class.java).create()
        val activity = controller.get()
        try {
            RewardedAdManager.isDebugOverrideForTest = false
            RewardedAdManager.configuredReleaseIdOverrideForTest = ""
            RewardedAdManager.configuredReleaseSuffixOverrideForTest = ""

            var rewardEarned = false
            var unavailableMessage: String? = null
            RewardedAdManager.showAd(
                activity = activity,
                onRewardEarned = { rewardEarned = true },
                onUnavailable = { unavailableMessage = it }
            )

            assertFalse("Disabled RewardedAdManager must never grant a reward", rewardEarned)
            assertNotNull("Disabled RewardedAdManager must invoke onUnavailable", unavailableMessage)
            assertTrue("Unavailable message must not be blank", unavailableMessage!!.isNotBlank())
        } finally {
            RewardedAdManager.resetForTest()
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun appAdsTxt_containsAuthorizedPublisherRecord() {
        val root = findProjectRoot()
        val appAdsFiles = listOf(
            File(root, "app-ads.txt"),
            File(root, "public/app-ads.txt"),
            File(root, "app/src/main/assets/app-ads.txt")
        )
        for (f in appAdsFiles) {
            if (f.exists()) {
                val content = f.readText()
                assertTrue(
                    "${f.name} must declare authorized record $EXPECTED_APP_ADS_TXT_RECORD",
                    content.contains(EXPECTED_APP_ADS_TXT_RECORD)
                )
            }
        }
    }
}
