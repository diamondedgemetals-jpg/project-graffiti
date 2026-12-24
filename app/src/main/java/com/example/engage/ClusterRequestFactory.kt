package com.example.engage

import android.content.Context
import android.net.Uri
import com.example.data.GraffitiDatabase
import com.example.data.SavedGraffiti
import com.example.model.AppNavigationPage
import com.example.model.WildstylePresets
import com.example.model.WildstyleTemplate
import com.google.android.engage.common.datamodel.AccountProfile
import com.google.android.engage.common.datamodel.ContinuationCluster
import com.google.android.engage.common.datamodel.FeaturedCluster
import com.google.android.engage.common.datamodel.Image
import com.google.android.engage.common.datamodel.RecommendationCluster
import com.google.android.engage.common.datamodel.RecommendationClusterType
import com.google.android.engage.common.datamodel.SignInCardEntity
import com.google.android.engage.service.PublishContinuationClusterRequest
import com.google.android.engage.service.PublishFeaturedClusterRequest
import com.google.android.engage.service.PublishRecommendationClustersRequest
import com.google.android.engage.service.PublishUserAccountManagementRequest
import com.google.firebase.auth.FirebaseAuth
import java.util.Locale

class ClusterRequestFactory(private val context: Context) {

    private val signInCard = SignInCardEntity.Builder()
        .addPosterImage(
            Image.Builder()
                .setImageUri(Uri.parse("android.resource://${context.packageName}/drawable/project_graffiti_icon_1791226501150"))
                .setImageWidthInPixel(ItemToEntityConverter.ICON_SIZE_1X1_PX)
                .setImageHeightInPixel(ItemToEntityConverter.ICON_SIZE_1X1_PX)
                .setAccessibilityText("Project Graffiti app icon")
                .build()
        )
        .setActionText("Sign in to sync your graffiti murals")
        .setActionUri(Uri.parse("graffiti://signin"))
        .build()

    fun getAccountProfileOrNull(): AccountProfile? {
        val uid = runCatching { FirebaseAuth.getInstance().currentUser?.uid }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: return null
        return AccountProfile.Builder()
            .setAccountId(uid)
            .setProfileId(uid)
            .setLocale(Locale.getDefault().toLanguageTag())
            .build()
    }

    fun getRecommendationsData(): List<WildstyleTemplate> = WildstylePresets.TEMPLATES.take(6)

    fun getFeaturedWorkspaces(): List<AppNavigationPage> = AppNavigationPage.entries

    fun getFeaturedData(): List<WildstyleTemplate> = WildstylePresets.TEMPLATES.take(3)

    fun constructRecommendationClustersRequest(
        items: List<WildstyleTemplate> = getRecommendationsData()
    ): PublishRecommendationClustersRequest {
        val cluster = RecommendationCluster.Builder()
            .setTitle("Recommended Graffiti Styles")
            .setRecommendationClusterType(RecommendationClusterType.TYPE_TOP_PICKS_FOR_YOU)

        for (preset in items) {
            cluster.addEntity(ItemToEntityConverter.convertPresetToRecommendation(preset, context))
        }

        val builder = PublishRecommendationClustersRequest.Builder()
            .addRecommendationCluster(cluster.build())
        getAccountProfileOrNull()?.let { builder.setAccountProfile(it) }
        return builder.build()
    }

    fun constructFeaturedClusterRequest(
        workspaces: List<AppNavigationPage> = getFeaturedWorkspaces(),
        presets: List<WildstyleTemplate> = getFeaturedData()
    ): PublishFeaturedClusterRequest {
        val featuredCluster = FeaturedCluster.Builder()
        for (page in workspaces) {
            featuredCluster.addEntity(ItemToEntityConverter.convertWorkspaceToFeatured(page, context))
        }
        for (preset in presets) {
            featuredCluster.addEntity(ItemToEntityConverter.convertPresetToFeatured(preset, context))
        }
        return PublishFeaturedClusterRequest.Builder()
            .setFeaturedCluster(featuredCluster.build())
            .build()
    }

    suspend fun getContinuationData(): List<SavedGraffiti> {
        return try {
            GraffitiDatabase.getDatabase(context).graffitiDao().getRecentSaved(5)
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun constructContinuationClusterRequest(
        savedItems: List<SavedGraffiti>? = null
    ): PublishContinuationClusterRequest {
        val resolvedItems = savedItems ?: getContinuationData()
        val continuationCluster = ContinuationCluster.Builder()
        getAccountProfileOrNull()?.let { continuationCluster.setAccountProfile(it) }

        for (item in resolvedItems) {
            continuationCluster.addEntity(
                ItemToEntityConverter.convertSavedGraffitiToContinuation(item, context)
            )
        }

        return PublishContinuationClusterRequest.Builder()
            .setContinuationCluster(continuationCluster.build())
            .build()
    }

    fun constructUserAccountManagementClusterRequest(): PublishUserAccountManagementRequest {
        return PublishUserAccountManagementRequest.Builder()
            .setSignInCardEntity(signInCard)
            .build()
    }
}
