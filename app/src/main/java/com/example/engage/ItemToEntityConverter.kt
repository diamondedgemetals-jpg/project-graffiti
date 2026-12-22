package com.example.engage

import android.content.Context
import android.net.Uri
import com.example.data.SavedGraffiti
import com.example.model.AppNavigationPage
import com.example.model.NanoBananaStyle
import com.google.android.engage.common.datamodel.ArticleEntity
import com.google.android.engage.common.datamodel.GenericFeaturedEntity
import com.google.android.engage.common.datamodel.Image

object ItemToEntityConverter {
    const val POSTER_WIDTH_16X9_PX = 1280
    const val POSTER_HEIGHT_16X9_PX = 720
    const val ICON_SIZE_1X1_PX = 1024
    const val FALLBACK_1X1_ICON_DRAWABLE = "project_graffiti_icon_1791226501150"

    private fun posterDrawableForKey(key: String): String = when {
        key.contains("subway") || key.contains("freehand") -> "engage_poster_subway_16x9"
        key.contains("shutter") -> "engage_poster_shutter_16x9"
        key.contains("tunnel") || key.contains("freight") -> "engage_poster_tunnel_16x9"
        key.contains("brick") || key.contains("warehouse") || key.contains("wildstyle") -> "engage_poster_brick_16x9"
        else -> "engage_poster_wall_16x9"
    }

    /**
     * Resolves a poster [Image] using [preferred16x9Name] at `1280x720` (16:9) when that drawable
     * resource is bundled, falling back cleanly to the bundled `1024x1024` (1:1 Square Preferred)
     * icon drawable so declared dimensions always match the decoded asset.
     */
    fun resolvePosterImage(
        context: Context,
        preferred16x9Name: String,
        accessibilityText: String
    ): Image {
        val cleanA11y = accessibilityText.ifBlank { "Project Graffiti street art poster" }
        val hasPreferred16x9 = context.resources.getIdentifier(
            preferred16x9Name,
            "drawable",
            context.packageName
        ) != 0

        return if (hasPreferred16x9) {
            Image.Builder()
                .setImageUri(Uri.parse("android.resource://${context.packageName}/drawable/$preferred16x9Name"))
                .setImageWidthInPixel(POSTER_WIDTH_16X9_PX)
                .setImageHeightInPixel(POSTER_HEIGHT_16X9_PX)
                .setAccessibilityText(cleanA11y)
                .build()
        } else {
            Image.Builder()
                .setImageUri(Uri.parse("android.resource://${context.packageName}/drawable/$FALLBACK_1X1_ICON_DRAWABLE"))
                .setImageWidthInPixel(ICON_SIZE_1X1_PX)
                .setImageHeightInPixel(ICON_SIZE_1X1_PX)
                .setAccessibilityText(cleanA11y)
                .build()
        }
    }

    /**
     * Converts a NanoBananaStyle preset to an ArticleEntity for Recommendation clusters.
     */
    fun convertPresetToRecommendation(preset: NanoBananaStyle, context: Context): ArticleEntity {
        val drawable = posterDrawableForKey(preset.id)
        return ArticleEntity.Builder()
            .setEntityId("preset_${preset.id}")
            .setTitle(preset.name)
            .setDescription(preset.prompt)
            .setActionUri(Uri.parse("graffiti://studio?style=${preset.id}"))
            .addPosterImage(
                resolvePosterImage(
                    context = context,
                    preferred16x9Name = drawable,
                    accessibilityText = "${preset.name}: ${preset.subtitle}"
                )
            )
            .build()
    }

    /**
     * Converts a NanoBananaStyle preset to a GenericFeaturedEntity for Featured clusters.
     */
    fun convertPresetToFeatured(preset: NanoBananaStyle, context: Context): GenericFeaturedEntity {
        val drawable = posterDrawableForKey(preset.id)
        return GenericFeaturedEntity.Builder()
            .setEntityId("featured_${preset.id}")
            .setTitle(preset.name)
            .setDescription(preset.prompt)
            .setActionUri(Uri.parse("graffiti://studio?style=${preset.id}"))
            .addPosterImage(
                resolvePosterImage(
                    context = context,
                    preferred16x9Name = drawable,
                    accessibilityText = "Featured style ${preset.name}"
                )
            )
            .build()
    }

    /**
     * Converts one of the 3 creative workspaces ([AppNavigationPage]) into a [GenericFeaturedEntity]
     * so users can launch directly into Freehand Canvas, Wildstyle Studio, or Nano Banana AI.
     */
    fun convertWorkspaceToFeatured(page: AppNavigationPage, context: Context): GenericFeaturedEntity {
        val drawable = when (page) {
            AppNavigationPage.FREEHAND_CANVAS -> "engage_poster_subway_16x9"
            AppNavigationPage.WILDSTYLE_STUDIO -> "engage_poster_brick_16x9"
            AppNavigationPage.NANO_BANANA_AI -> "engage_poster_wall_16x9"
        }
        return GenericFeaturedEntity.Builder()
            .setEntityId("workspace_${page.name.lowercase()}")
            .setTitle(page.title)
            .setDescription(page.subtitle)
            .setActionUri(Uri.parse("graffiti://studio?page=${page.name}"))
            .addPosterImage(
                resolvePosterImage(
                    context = context,
                    preferred16x9Name = drawable,
                    accessibilityText = "${page.title}: ${page.subtitle}"
                )
            )
            .build()
    }

    /**
     * Converts a user-saved SavedGraffiti piece into an ArticleEntity for Continuation clusters.
     * Note: Continuation clusters require progressPercentage and lastEngagementTimestampMillis.
     */
    fun convertSavedGraffitiToContinuation(graffiti: SavedGraffiti, context: Context): ArticleEntity {
        val wallDrawable = when (graffiti.wallIndex) {
            0 -> "engage_poster_subway_16x9"
            1 -> "engage_poster_wall_16x9"
            2 -> "engage_poster_shutter_16x9"
            3 -> "engage_poster_tunnel_16x9"
            4 -> "engage_poster_brick_16x9"
            else -> "engage_poster_wall_16x9"
        }
        val title = graffiti.title.ifBlank { "Wildstyle Tag: ${graffiti.text}" }
        return ArticleEntity.Builder()
            .setEntityId("saved_${graffiti.id}")
            .setTitle(title)
            .setDescription("Continue editing your ${graffiti.fontStyleName} street art piece")
            .setActionUri(Uri.parse("graffiti://view?id=${graffiti.id}"))
            .addPosterImage(
                resolvePosterImage(
                    context = context,
                    preferred16x9Name = wallDrawable,
                    accessibilityText = "Saved graffiti piece $title"
                )
            )
            .setProgressPercentage(100)
            .setLastEngagementTimestampMillis(graffiti.createdAt)
            .build()
    }
}
