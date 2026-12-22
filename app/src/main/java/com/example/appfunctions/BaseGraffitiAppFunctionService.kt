package com.example.appfunctions

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import androidx.annotation.RequiresApi
import androidx.appfunctions.AppFunctionDeclaration
import androidx.appfunctions.AppFunctionInvalidArgumentException
import androidx.appfunctions.AppFunctionService
import androidx.appfunctions.AppFunctionServiceEntryPoint
import com.example.MainActivity
import com.example.R
import com.example.ai.GeminiGraffitiService
import com.example.data.GraffitiDatabase
import com.example.data.GraffitiRepository
import com.example.data.SavedGraffiti
import com.example.model.GraffitiConfig
import com.example.model.GraffitiFontStyle
import com.example.model.GraffitiPalettes
import com.example.model.WallType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Service entry point providing AppFunctions for Project Graffiti.
 * Exposes AI graffiti design generation, street tag ideation, and Black Book sketchbook access.
 */
@RequiresApi(36)
@AppFunctionServiceEntryPoint(
    serviceName = "GraffitiAppFunctionService",
    appFunctionXmlFileName = "graffiti_app_function_service"
)
abstract class BaseGraffitiAppFunctionService : AppFunctionService() {

    private val repository: GraffitiRepository by lazy {
        val database = GraffitiDatabase.getDatabase(applicationContext)
        val firestoreDbId = try {
            applicationContext.getString(R.string.firestore_database_id)
        } catch (_: Exception) {
            null
        }
        val firestore = if (!firestoreDbId.isNullOrBlank()) {
            try {
                com.google.firebase.firestore.FirebaseFirestore.getInstance(firestoreDbId)
            } catch (_: Exception) {
                null
            }
        } else null
        GraffitiRepository(database.graffitiDao(), firestore)
    }

    private val graffitiDao by lazy {
        GraffitiDatabase.getDatabase(applicationContext).graffitiDao()
    }

    /**
     * Generates a custom wildstyle street graffiti design from an artistic concept or theme.
     *
     * @param params Generation parameters including aesthetic prompt, optional tag text, and style preference.
     * @return Complete graffiti design including colors, wall surface, artistic advice, and studio launch intent.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun generateGraffitiDesign(
        params: GenerateGraffitiDesignParams
    ): GraffitiDesignResult = withContext(Dispatchers.IO) {
        val cleanPrompt = params.prompt.trim()
        if (cleanPrompt.isBlank()) {
            throw AppFunctionInvalidArgumentException("Prompt must not be blank")
        }

        var baseConfig = GraffitiConfig()
        if (!params.tagText.isNullOrBlank()) {
            baseConfig = baseConfig.copy(text = params.tagText.trim().uppercase())
        }
        if (!params.preferredStyle.isNullOrBlank()) {
            val style = GraffitiFontStyle.fromNameOrDefault(params.preferredStyle.trim())
            baseConfig = baseConfig.copy(fontStyle = style)
        }

        val designResult = GeminiGraffitiService.generateCustomGraffiti(cleanPrompt, baseConfig)
        val design = designResult.getOrElse {
            GeminiGraffitiService.generateHeuristicDesign(cleanPrompt, baseConfig)
        }

        val effectiveTag = if (!params.tagText.isNullOrBlank()) params.tagText.trim().uppercase() else design.tagText
        val fillPalette = GraffitiPalettes.FILLS.getOrNull(design.fillColorIndex)
        val outlinePalette = GraffitiPalettes.OUTLINES.getOrNull(design.outlineColorIndex)

        val openIntent = createStudioPendingIntent(effectiveTag)

        GraffitiDesignResult(
            tagText = effectiveTag,
            styleTitle = design.styleTitle,
            description = design.description,
            artistAdvice = design.artistAdvice,
            fontStyle = design.fontStyle.name,
            wallType = design.wallType.name,
            fillColorName = fillPalette?.name ?: "Neon Wild",
            outlineColorName = outlinePalette?.name ?: "Pitch Black",
            hasSplats = design.splats,
            hasDrips = design.drips,
            hasHighlights = design.highlights,
            openStudioIntent = openIntent
        )
    }

    /**
     * Suggests authentic street graffiti artist tags and crew handles matching a theme or vibe.
     *
     * @param params Parameters containing the theme keyword and desired count.
     * @return List of uppercase street artist tag suggestions.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun suggestGraffitiTags(
        params: SuggestTagsParams
    ): GraffitiTagSuggestions = withContext(Dispatchers.IO) {
        val cleanTheme = params.theme.trim()
        if (cleanTheme.isBlank()) {
            throw AppFunctionInvalidArgumentException("Theme must not be blank")
        }

        val requestedCount = (params.count ?: 5).coerceIn(1, 10)
        val result = GeminiGraffitiService.suggestGraffitiTags(cleanTheme)
        val rawTags = result.getOrElse {
            GeminiGraffitiService.generateFallbackTags(cleanTheme)
        }

        val filteredTags = rawTags.take(requestedCount)
        GraffitiTagSuggestions(
            theme = cleanTheme,
            tags = filteredTags
        )
    }

    /**
     * Retrieves saved graffiti artworks from the user's Black Book sketchbook.
     *
     * @param params Query parameters including maximum count limit and optional search keyword.
     * @return List of saved creations with styling attributes, dates, and view intents.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun getSavedCreations(
        params: GetSavedCreationsParams
    ): SavedCreationsResult = withContext(Dispatchers.IO) {
        val limit = (params.limit ?: 10).coerceIn(1, 50)
        val query = params.searchQuery?.trim()?.lowercase()

        val allItems = graffitiDao.getRecentSaved(50)
        val filtered = if (!query.isNullOrBlank()) {
            allItems.filter { it.title.lowercase().contains(query) || it.text.lowercase().contains(query) }
        } else {
            allItems
        }.take(limit)

        val totalCount = graffitiDao.getCount()
        val mappedCreations = filtered.map { item ->
            val wallName = GraffitiPalettes.WALLS.getOrNull(item.wallIndex)?.name ?: "Street Wall"
            SavedGraffitiItem(
                id = item.id,
                title = item.title,
                text = item.text,
                fontStyleName = item.fontStyleName,
                createdAtEpochMillis = item.createdAt,
                wallName = wallName,
                hasDrips = item.drips,
                hasSplats = item.splats,
                viewIntent = createViewCreationPendingIntent(item.id)
            )
        }

        SavedCreationsResult(
            totalCount = totalCount,
            creations = mappedCreations
        )
    }

    /**
     * Saves a new graffiti piece into the user's Black Book collection.
     *
     * @param params Artwork parameters including title, tag text, font style, and wall backdrop.
     * @return Confirmation of the saved creation including database ID and open intent.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun saveGraffitiToBlackbook(
        params: SaveGraffitiParams
    ): SaveGraffitiResult = withContext(Dispatchers.IO) {
        val cleanTitle = params.title.trim()
        val cleanTag = params.tagText.trim().uppercase()
        if (cleanTitle.isBlank() || cleanTag.isBlank()) {
            throw AppFunctionInvalidArgumentException("Title and tagText must not be blank")
        }

        val fontStyle = params.fontStyleName?.let {
            GraffitiFontStyle.fromNameOrDefault(it)
        } ?: GraffitiFontStyle.WILDSTYLE

        val wallType = params.wallTypeName?.let {
            try { WallType.valueOf(it) } catch (_: Exception) { WallType.DARK_SLATE }
        } ?: WallType.DARK_SLATE

        val wallIdx = GraffitiPalettes.WALLS.indexOfFirst { it.type == wallType }.coerceAtLeast(0)

        val entity = SavedGraffiti(
            title = cleanTitle,
            text = cleanTag,
            fillColorIndex = fontStyle.defaultFillIndex,
            isGradient = true,
            gradientColorIndex = fontStyle.defaultGradientIndex,
            outlineColorIndex = fontStyle.defaultOutlineIndex,
            wallIndex = wallIdx,
            lean = fontStyle.defaultLean,
            splats = params.hasSplats ?: true,
            drips = params.hasDrips ?: true,
            highlights = params.hasHighlights ?: true,
            fontStyleName = fontStyle.name,
            outlineThickness = 14f,
            shadowDepth = 16f,
            splatSeed = 42,
            splatDensity = 18,
            createdAt = System.currentTimeMillis()
        )

        val insertedId = repository.save(entity)
        val openIntent = createViewCreationPendingIntent(insertedId)

        SaveGraffitiResult(
            savedId = insertedId,
            title = cleanTitle,
            success = true,
            message = "Saved '$cleanTitle' to your Black Book sketchbook.",
            openIntent = openIntent
        )
    }

    /**
     * Generates a pending intent to open Project Graffiti's studio canvas.
     *
     * @param params Optional preloaded tag text to paint on the canvas.
     * @return The launch PendingIntent and descriptive message.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun openGraffitiStudio(
        params: OpenStudioParams
    ): OpenStudioResult = withContext(Dispatchers.IO) {
        val tag = params.tagText?.trim()?.uppercase()
        val intent = createStudioPendingIntent(tag)
        OpenStudioResult(
            studioIntent = intent,
            launchMessage = if (tag.isNullOrBlank()) "Opening Graffiti Studio canvas." else "Opening Graffiti Studio canvas with tag '$tag'."
        )
    }

    private fun createStudioPendingIntent(tagText: String?): PendingIntent {
        val targetUri = if (!tagText.isNullOrBlank()) {
            Uri.parse("graffiti://studio?tag=${Uri.encode(tagText)}")
        } else {
            Uri.parse("graffiti://studio")
        }
        val intent = Intent(this, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = targetUri
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            this,
            (System.currentTimeMillis() % 10000).toInt(),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun createViewCreationPendingIntent(creationId: Long): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = Uri.parse("graffiti://view?id=$creationId")
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            this,
            creationId.toInt(),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }
}
