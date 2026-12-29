package com.example.engage

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import com.example.data.SavedGraffiti
import com.example.model.AppNavigationPage
import com.example.model.GraffitiConfig
import com.example.model.WildstylePresets
import com.google.android.engage.common.datamodel.GenericFeaturedEntity
import com.google.android.engage.common.datamodel.Image
import com.google.android.engage.common.datamodel.SignInCardEntity
import com.google.android.engage.service.AppEngagePublishClient
import com.google.android.engage.service.Intents
import com.google.android.engage.service.PublishContinuationClusterRequest
import com.google.android.engage.service.PublishFeaturedClusterRequest
import com.google.android.engage.service.PublishRecommendationClustersRequest
import com.google.android.engage.service.PublishStatusRequest
import com.google.android.engage.service.ServiceAvailabilityRequest
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EngageIntegrationTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @After
    fun tearDown() {
        EngageWorker.resetForTest()
        EngageDeepLinkRouter.clear()
    }

    @Test
    fun testConstantsValues() {
        assertEquals(6L, Constants.REPEAT_INTERVAL_HOURS)
        assertEquals(3, Constants.MAX_PUBLISHING_ATTEMPTS)
        assertEquals("PUBLISH_TYPE", Constants.PUBLISH_TYPE_KEY)
        assertEquals("RECOMMENDATIONS", Constants.PUBLISH_TYPE_RECOMMENDATIONS)
        assertEquals("FEATURED", Constants.PUBLISH_TYPE_FEATURED)
        assertEquals("CONTINUATION", Constants.PUBLISH_TYPE_CONTINUATION)
        assertEquals("USER_ACCOUNT_MANAGEMENT", Constants.PUBLISH_TYPE_USER_ACCOUNT_MANAGEMENT)
    }

    private fun assertValidEngageImage(image: Image) {
        assertTrue(
            "Accessibility text must be populated",
            image.accessibilityText.isPresent && image.accessibilityText.get().isNotBlank()
        )
        val drawableName = image.imageUri.lastPathSegment.orEmpty()
        assertTrue("Image URI must reference a drawable name", drawableName.isNotBlank())
        val resId = context.resources.getIdentifier(drawableName, "drawable", context.packageName)
        assertTrue("Bundled drawable $drawableName must exist (resId != 0)", resId != 0)

        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeResource(context.resources, resId, opts)
        assertTrue("Decoded bitmap width must be > 0", opts.outWidth > 0)
        assertTrue("Decoded bitmap height must be > 0", opts.outHeight > 0)
        assertEquals(
            "Declared imageWidthInPixel must match decoded drawable $drawableName",
            opts.outWidth,
            image.imageWidthInPixel
        )
        assertEquals(
            "Declared imageHeightInPixel must match decoded drawable $drawableName",
            opts.outHeight,
            image.imageHeightInPixel
        )

        val is1x1 = opts.outWidth == opts.outHeight && opts.outWidth >= 300
        val is16x9 = opts.outWidth * 9 == opts.outHeight * 16
        assertTrue(
            "Drawable $drawableName (${opts.outWidth}x${opts.outHeight}) must use valid Engage 1:1 (>=300px) or 16:9 ratio",
            is1x1 || is16x9
        )
    }

    @Test
    fun testItemToEntityConverterPresetToRecommendation() {
        val preset = WildstylePresets.TEMPLATES.first()
        val article = ItemToEntityConverter.convertPresetToRecommendation(preset, context)

        assertNotNull("ArticleEntity must not be null", article)
        assertTrue("Entity ID must contain preset ID", article.entityId.toString().contains("preset_${preset.id}"))
        assertTrue("Title must contain preset name", article.title.toString().contains(preset.name))
        assertTrue("Description must contain description", article.description.toString().contains(preset.description))
        assertNotNull("Action URI must not be null", article.actionUri)
        assertTrue("Action URI must have graffiti scheme", article.actionUri.toString().startsWith("graffiti://studio"))
        assertTrue("Poster images must not be empty", article.posterImages.isNotEmpty())

        assertValidEngageImage(article.posterImages.first())
    }

    @Test
    fun testItemToEntityConverterPresetAndWorkspaceToFeatured() {
        val preset = WildstylePresets.TEMPLATES.first()
        val featured = ItemToEntityConverter.convertPresetToFeatured(preset, context)

        assertNotNull("GenericFeaturedEntity must not be null", featured)
        assertTrue("Entity ID must contain featured preset ID", featured.entityId.toString().contains("featured_${preset.id}"))
        assertTrue("Title must contain preset name", featured.title.toString().contains(preset.name))
        assertTrue("Description must contain description", featured.description.toString().contains(preset.description))
        assertNotNull(featured.actionUri)
        assertTrue(featured.posterImages.isNotEmpty())
        assertValidEngageImage(featured.posterImages.first())

        assertEquals(
            listOf(AppNavigationPage.FREEHAND_CANVAS, AppNavigationPage.WILDSTYLE_STUDIO),
            AppNavigationPage.entries
        )
        for (page in AppNavigationPage.entries) {
            val workspaceEntity = ItemToEntityConverter.convertWorkspaceToFeatured(page, context)
            assertEquals("workspace_${page.name.lowercase()}", workspaceEntity.entityId.orNull())
            assertEquals("graffiti://studio?page=${page.name}", workspaceEntity.actionUri.toString())
            assertTrue(workspaceEntity.posterImages.isNotEmpty())
            assertValidEngageImage(workspaceEntity.posterImages.first())
        }
    }

    @Test
    fun testItemToEntityConverterSavedGraffitiToContinuation() {
        val saved = SavedGraffiti.fromConfig(
            title = "Subway Burner Piece",
            config = GraffitiConfig(text = "NEWYORK", wallIndex = 0)
        ).copy(id = 42L, createdAt = 1700000000000L)

        val article = ItemToEntityConverter.convertSavedGraffitiToContinuation(saved, context)

        assertNotNull(article)
        assertTrue("Entity ID must contain saved ID", article.entityId.toString().contains("saved_42"))
        assertTrue("Title must contain saved title", article.title.toString().contains("Subway Burner Piece"))
        assertNotNull("Description should not be null", article.description)
        assertTrue(article.description.toString().contains("street art"))
        assertEquals("graffiti://view?id=42", article.actionUri.toString())
        assertEquals(100, article.progressPercentage)
        assertEquals(1700000000000L, article.lastEngagementTimestampMillis)
        assertTrue(article.posterImages.isNotEmpty())
        assertValidEngageImage(article.posterImages.first())
    }

    @Test
    fun testClusterRequestFactoryRecommendationRequest() {
        val factory = ClusterRequestFactory(context)
        val request = factory.constructRecommendationClustersRequest()

        assertNotNull("PublishRecommendationClustersRequest must not be null", request)
        assertNotNull("Recommendation clusters must not be null", request.recommendationClusters)
        assertTrue("Must contain at least 1 cluster", request.recommendationClusters.isNotEmpty())

        val cluster = request.recommendationClusters.first()
        assertEquals("Recommended Graffiti Styles", cluster.title)
        assertTrue("Cluster must contain entities", cluster.entities.isNotEmpty())
    }

    @Test
    fun testClusterRequestFactoryFeaturedRequestIncludesAllWorkspaces() {
        val factory = ClusterRequestFactory(context)
        val request = factory.constructFeaturedClusterRequest()

        assertNotNull("PublishFeaturedClusterRequest must not be null", request)
        assertNotNull("Featured cluster must not be null", request.featuredCluster)
        val entities = request.featuredCluster.entities
        assertTrue("Featured cluster must contain both creative workspaces + featured presets", entities.size >= 5)
        val entityIds = entities.mapNotNull { (it as? GenericFeaturedEntity)?.entityId?.orNull() }.toSet()
        assertTrue(entityIds.contains("workspace_freehand_canvas"))
        assertTrue(entityIds.contains("workspace_wildstyle_studio"))
        assertFalse(entityIds.any { it.contains("legacy_unknown") })
    }

    @Test
    fun testClusterRequestFactoryUserAccountManagementRequest() {
        val factory = ClusterRequestFactory(context)
        val request = factory.constructUserAccountManagementClusterRequest()

        assertNotNull("PublishUserAccountManagementRequest must not be null", request)
        val signInCard = request.engagementCluster.entities.first() as SignInCardEntity
        val signInImage = signInCard.posterImages.first()
        assertEquals("Sign-in icon must match 1024x1024 asset", 1024, signInImage.imageWidthInPixel)
        assertEquals("Sign-in icon must match 1024x1024 asset", 1024, signInImage.imageHeightInPixel)
        assertValidEngageImage(signInImage)
    }

    @Test
    fun testClusterRequestFactoryContinuationRequest() = runBlocking {
        val factory = ClusterRequestFactory(context)
        val request = factory.constructContinuationClusterRequest()

        assertNotNull("PublishContinuationClusterRequest must not be null", request)
        assertNotNull("ContinuationCluster must not be null", request.continuationCluster)
    }

    @Test
    fun testEngageBroadcastReceiverActions() {
        val receiver = EngageBroadcastReceiver()

        val actions = listOf(
            Intents.ACTION_PUBLISH_RECOMMENDATION,
            Intents.ACTION_PUBLISH_FEATURED,
            Intents.ACTION_PUBLISH_CONTINUATION,
            "com.unknown.action",
            null
        )

        for (action in actions) {
            val intent = if (action != null) Intent(action) else null
            receiver.onReceive(context, intent)
        }
    }

    @Test
    fun testEngageBroadcastReceiverDynamicRegistrationIsIdempotent() {
        // GraffitiApp.onCreate() registers dynamically on process startup
        assertTrue("GraffitiApp must register EngageBroadcastReceiver during onCreate", EngageBroadcastReceiver.isRegistered())
        EngageBroadcastReceiver.resetRegistrationForTest()
        assertFalse(EngageBroadcastReceiver.isRegistered())
        EngageBroadcastReceiver.register(context)
        assertTrue(EngageBroadcastReceiver.isRegistered())
        // Second call must safely no-op without throwing or double-registering
        EngageBroadcastReceiver.register(context)
        assertTrue(EngageBroadcastReceiver.isRegistered())
    }

    @Test
    fun testEngagePosterImagesMatchBundledDrawablesAndEngageAspectRatios() {
        for (preset in WildstylePresets.TEMPLATES.take(5)) {
            val recImage = ItemToEntityConverter.convertPresetToRecommendation(preset, context).posterImages.first()
            assertValidEngageImage(recImage)
            val featImage = ItemToEntityConverter.convertPresetToFeatured(preset, context).posterImages.first()
            assertValidEngageImage(featImage)
        }
        for (page in AppNavigationPage.entries) {
            val wsImage = ItemToEntityConverter.convertWorkspaceToFeatured(page, context).posterImages.first()
            assertValidEngageImage(wsImage)
        }
        for (wallIdx in 0..5) {
            val saved = SavedGraffiti.fromConfig(
                title = "Wall $wallIdx Piece",
                config = GraffitiConfig(text = "TAG", wallIndex = wallIdx)
            ).copy(id = wallIdx + 1L, createdAt = 1700000000000L)
            val contImage = ItemToEntityConverter.convertSavedGraffitiToContinuation(saved, context).posterImages.first()
            assertValidEngageImage(contImage)
        }
        val signInCard = ClusterRequestFactory(context)
            .constructUserAccountManagementClusterRequest()
            .engagementCluster.entities.first() as SignInCardEntity
        assertValidEngageImage(signInCard.posterImages.first())
    }

    @Test
    fun testEngageWorkerEmptyDataGuardsDeleteClusters() = runBlocking {
        val recordingClient = RecordingEngageClient(context)
        EngageWorker.recommendationsOverrideForTest = { emptyList() }
        EngageWorker.featuredWorkspacesOverrideForTest = { emptyList() }
        EngageWorker.featuredPresetsOverrideForTest = { emptyList() }
        EngageWorker.continuationOverrideForTest = { emptyList() }

        val executor = EngagePublishingExecutor(context, recordingClient)

        assertEquals(
            ListenableWorker.Result.success(),
            executor.execute(Constants.PUBLISH_TYPE_RECOMMENDATIONS)
        )
        assertTrue("Empty recommendations must call deleteRecommendationsClusters()", recordingClient.deletedRecommendations)

        assertEquals(
            ListenableWorker.Result.success(),
            executor.execute(Constants.PUBLISH_TYPE_FEATURED)
        )
        assertTrue("Empty featured must call deleteFeaturedCluster()", recordingClient.deletedFeatured)

        assertEquals(
            ListenableWorker.Result.success(),
            executor.execute(Constants.PUBLISH_TYPE_CONTINUATION)
        )
        assertTrue("Empty continuation must call deleteContinuationCluster()", recordingClient.deletedContinuation)
    }

    @Test
    fun testEngageDeepLinkRouterParsesAndDispatchesAllRoutes() {
        val styleRoute = EngageDeepLinkRouter.parse(
            Intent(Intent.ACTION_VIEW, Uri.parse("graffiti://studio?style=nyc_bboy_burner"))
        )
        assertEquals(EngageDeepLinkRoute.StudioStyle("nyc_bboy_burner"), styleRoute)

        val pageRoute = EngageDeepLinkRouter.parse(
            Intent(Intent.ACTION_VIEW, Uri.parse("graffiti://studio?page=wildstyle&tag=BROOKLYN"))
        )
        assertEquals(
            EngageDeepLinkRoute.StudioPage(AppNavigationPage.WILDSTYLE_STUDIO, "BROOKLYN"),
            pageRoute
        )

        val appFunctionsStudioRoute = EngageDeepLinkRouter.parse(
            Intent(Intent.ACTION_VIEW, Uri.parse("graffiti://studio"))
        )
        assertEquals(
            EngageDeepLinkRoute.StudioPage(AppNavigationPage.WILDSTYLE_STUDIO, null),
            appFunctionsStudioRoute
        )

        assertNull(
            EngageDeepLinkRouter.parse(
                Intent(Intent.ACTION_VIEW, Uri.parse("graffiti://studio?page=legacy_unknown"))
            )
        )
        assertNull(
            EngageDeepLinkRouter.parse(
                Intent(Intent.ACTION_VIEW, Uri.parse("graffiti://studio?page=legacy_unknown_page"))
            )
        )

        val viewRoute = EngageDeepLinkRouter.dispatch(
            Intent(Intent.ACTION_VIEW, Uri.parse("graffiti://view?id=42"))
        )
        assertEquals(EngageDeepLinkRoute.ViewSaved(42L), viewRoute)
        assertEquals(EngageDeepLinkRoute.ViewSaved(42L), EngageDeepLinkRouter.consume())
        assertNull("consume() must clear pendingRoute", EngageDeepLinkRouter.consume())

        val signInRoute = EngageDeepLinkRouter.parse(
            Intent(Intent.ACTION_VIEW, Uri.parse("graffiti://signin"))
        )
        assertEquals(EngageDeepLinkRoute.SignIn, signInRoute)
    }

    private class RecordingEngageClient(context: Context) : AppEngagePublishClient(context) {
        var deletedRecommendations = false
        var deletedFeatured = false
        var deletedContinuation = false

        override fun isServiceAvailable(request: ServiceAvailabilityRequest): Task<Map<Int, Boolean>> {
            val map = request.intendedClusterTypes.associateWith { true }
            return Tasks.forResult(map)
        }

        override fun publishRecommendationClusters(request: PublishRecommendationClustersRequest): Task<Void> {
            return Tasks.forResult(null)
        }

        override fun publishFeaturedCluster(request: PublishFeaturedClusterRequest): Task<Void> {
            return Tasks.forResult(null)
        }

        override fun publishContinuationCluster(request: PublishContinuationClusterRequest): Task<Void> {
            return Tasks.forResult(null)
        }

        override fun deleteRecommendationsClusters(): Task<Void> {
            deletedRecommendations = true
            return Tasks.forResult(null)
        }

        override fun deleteFeaturedCluster(): Task<Void> {
            deletedFeatured = true
            return Tasks.forResult(null)
        }

        override fun deleteContinuationCluster(): Task<Void> {
            deletedContinuation = true
            return Tasks.forResult(null)
        }

        override fun updatePublishStatus(request: PublishStatusRequest): Task<Void> {
            return Tasks.forResult(null)
        }
    }
}
