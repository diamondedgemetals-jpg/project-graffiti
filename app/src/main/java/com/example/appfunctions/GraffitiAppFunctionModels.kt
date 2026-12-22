package com.example.appfunctions

import android.app.PendingIntent
import androidx.appfunctions.AppFunctionSerializable

/**
 * Parameters for generating a graffiti design.
 */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class GenerateGraffitiDesignParams(
    /** The theme, aesthetic description, or visual concept for the graffiti artwork. */
    val prompt: String,
    /** Optional specific tag name or lettering to use in the design. If omitted, the AI selects one. */
    val tagText: String? = null,
    /** Optional preferred typography style name, such as WILDSTYLE, DON_GRAFFITI, or SISTER_SPRAY. */
    val preferredStyle: String? = null,
)

/**
 * The resulting graffiti design configuration and artistic styling advice.
 */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class GraffitiDesignResult(
    /** The tag lettering text for the piece. */
    val tagText: String,
    /** A creative name for the graffiti style. */
    val styleTitle: String,
    /** A concise description of the aesthetic vibe and visual composition. */
    val description: String,
    /** Aerosol spray technique tip from professional street artists. */
    val artistAdvice: String,
    /** The typography font style name. */
    val fontStyle: String,
    /** The urban backdrop surface type. */
    val wallType: String,
    /** Primary fill color name or hex description. */
    val fillColorName: String,
    /** Outline border color description. */
    val outlineColorName: String,
    /** Whether aerosol spray splatters are enabled. */
    val hasSplats: Boolean,
    /** Whether paint drips are enabled. */
    val hasDrips: Boolean,
    /** Whether gloss specular highlights are enabled. */
    val hasHighlights: Boolean,
    /** Pending intent to open the graffiti studio with this design preloaded. */
    val openStudioIntent: PendingIntent?,
)

/**
 * Parameters for generating graffiti tags and crew handles.
 */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class SuggestTagsParams(
    /** The theme, vibe, or subculture keyword for tag suggestions (e.g. subway, cyberpunk, old school). */
    val theme: String,
    /** The desired number of tag suggestions (between 1 and 10; default is 5). */
    val count: Int? = null,
)

/**
 * Curated list of suggested street graffiti artist tags.
 */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class GraffitiTagSuggestions(
    /** The theme requested by the caller. */
    val theme: String,
    /** List of uppercase graffiti artist tag aliases. */
    val tags: List<String>,
)

/**
 * Parameters for querying the user's saved Black Book graffiti collection.
 */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class GetSavedCreationsParams(
    /** Maximum number of creations to return (defaults to 10, max 50). */
    val limit: Int? = null,
    /** Optional search keyword to filter by title or tag text. */
    val searchQuery: String? = null,
)

/**
 * Individual saved graffiti artwork item metadata.
 */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class SavedGraffitiItem(
    /** Unique database identifier of the creation. */
    val id: Long,
    /** User-assigned title of the artwork. */
    val title: String,
    /** The tag lettering text painted in the piece. */
    val text: String,
    /** Typography font style used in the artwork. */
    val fontStyleName: String,
    /** Timestamp in epoch milliseconds when the creation was saved. */
    val createdAtEpochMillis: Long,
    /** Urban wall surface backdrop name. */
    val wallName: String,
    /** Whether the artwork features paint drips. */
    val hasDrips: Boolean,
    /** Whether the artwork features aerosol splats. */
    val hasSplats: Boolean,
    /** Pending intent to view or edit this creation in Project Graffiti. */
    val viewIntent: PendingIntent?,
)

/**
 * Result of querying the user's Black Book creations.
 */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class SavedCreationsResult(
    /** Total number of items matching the query. */
    val totalCount: Int,
    /** List of retrieved graffiti creation items. */
    val creations: List<SavedGraffitiItem>,
)

/**
 * Parameters for saving a graffiti artwork to the Black Book.
 */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class SaveGraffitiParams(
    /** Title of the artwork in the Black Book. */
    val title: String,
    /** The tag lettering text to save. */
    val tagText: String,
    /** Typography font style name (e.g. WILDSTYLE, SISTER_SPRAY, DON_GRAFFITI). Defaults to WILDSTYLE. */
    val fontStyleName: String? = null,
    /** Urban backdrop type (e.g. SUBWAY_CAR, BRICK_WAREHOUSE, CONCRETE_SLAB). Defaults to BRICK_WAREHOUSE. */
    val wallTypeName: String? = null,
    /** Whether paint drips are active. */
    val hasDrips: Boolean? = null,
    /** Whether aerosol splatters are active. */
    val hasSplats: Boolean? = null,
    /** Whether gloss highlights are active. */
    val hasHighlights: Boolean? = null,
)

/**
 * Result of saving a creation to the Black Book.
 */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class SaveGraffitiResult(
    /** Database ID of the saved piece. */
    val savedId: Long,
    /** Title of the saved creation. */
    val title: String,
    /** Whether the save operation succeeded. */
    val success: Boolean,
    /** User-friendly confirmation message. */
    val message: String,
    /** Pending intent to open the creation. */
    val openIntent: PendingIntent?,
)

/**
 * Parameters for opening the graffiti studio canvas.
 */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class OpenStudioParams(
    /** Optional initial tag text to preload in the canvas. */
    val tagText: String? = null,
)

/**
 * Result containing the pending intent to launch the studio.
 */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class OpenStudioResult(
    /** Pending intent that launches Project Graffiti's canvas studio. */
    val studioIntent: PendingIntent,
    /** Informational status message. */
    val launchMessage: String,
)
