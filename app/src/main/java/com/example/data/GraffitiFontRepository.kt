package com.example.data

import com.example.model.GraffitiFontStyle
import kotlinx.coroutines.flow.Flow

class GraffitiFontRepository(
    private val fontDao: GraffitiFontDao
) {
    val allFonts: Flow<List<GraffitiFontEntity>> = fontDao.getAllFonts()
    val favoriteFonts: Flow<List<GraffitiFontEntity>> = fontDao.getFavoriteFonts()
    val selectedFont: Flow<GraffitiFontEntity?> = fontDao.getSelectedFont()

    fun getFontsByCategory(category: String): Flow<List<GraffitiFontEntity>> {
        return fontDao.getFontsByCategory(category)
    }

    suspend fun selectFont(fontId: Long) {
        fontDao.selectFontTransaction(fontId)
    }

    suspend fun toggleFavorite(fontId: Long, isFavorite: Boolean) {
        fontDao.setFavorite(fontId, isFavorite)
    }

    suspend fun insertCustomFont(font: GraffitiFontEntity): Long {
        return fontDao.insertFont(font)
    }

    suspend fun updateFont(font: GraffitiFontEntity) {
        fontDao.updateFont(font)
    }

    suspend fun deleteFontById(fontId: Long) {
        fontDao.deleteFontById(fontId)
    }

    suspend fun ensureDefaultFontsSeeded() {
        if (fontDao.getFontCount() == 0) {
            fontDao.insertAllFonts(defaultGraffitiFonts())
        }
    }

    companion object {
        fun defaultGraffitiFonts(): List<GraffitiFontEntity> = listOf(
            // 5 Unlocked (Free) Custom Graffiti Fonts
            GraffitiFontEntity(
                fontKey = "SISTER_SPRAY",
                displayName = "Sister Spray Bubble",
                styleCategory = "Bubble Throwie",
                description = "Puffy, rounded NYC subway throwie alphabet with neon bounce",
                baseFontStyleName = GraffitiFontStyle.SISTER_SPRAY.name,
                defaultFillIndex = 1,       // Electric Cyan
                defaultGradientIndex = 0,   // Neon Pink
                defaultOutlineIndex = 0,    // White
                defaultLean = true,
                defaultDrips = false,
                fontSkew = -0.18f,
                outlineThickness = 15f,
                shadowDepth = 16f,
                isPro = false,
                isSelected = true
            ),
            GraffitiFontEntity(
                fontKey = "MOST_WASTED",
                displayName = "Most Wasted Drip",
                styleCategory = "Throw-up",
                description = "Classic thick bubble throw-up with heavy wet aerosol drips",
                baseFontStyleName = GraffitiFontStyle.MOST_WASTED.name,
                defaultFillIndex = 5,       // Grape Violet
                defaultGradientIndex = 2,   // Acid Yellow
                defaultOutlineIndex = 1,    // Pitch Black
                defaultLean = true,
                defaultDrips = true,
                fontSkew = -0.22f,
                outlineThickness = 16f,
                shadowDepth = 18f,
                isPro = false
            ),
            GraffitiFontEntity(
                fontKey = "DON_GRAFFITI",
                displayName = "Don Wildstyle Burner",
                styleCategory = "Wildstyle",
                description = "Sharp, aggressive, interlocking wildstyle street king letterforms",
                baseFontStyleName = GraffitiFontStyle.DON_GRAFFITI.name,
                defaultFillIndex = 4,       // Flame Orange
                defaultGradientIndex = 10,  // Chrome Silver
                defaultOutlineIndex = 0,    // White
                defaultLean = false,
                defaultDrips = true,
                fontSkew = 0f,
                outlineThickness = 16f,
                shadowDepth = 20f,
                isPro = false
            ),
            GraffitiFontEntity(
                fontKey = "URBAN_JUNGLE",
                displayName = "Urban Jungle Handstyle",
                styleCategory = "Tag Script",
                description = "Fast marker and fat-cap street handstyle script lean",
                baseFontStyleName = GraffitiFontStyle.URBAN_JUNGLE.name,
                defaultFillIndex = 7,       // Ice Blue
                defaultGradientIndex = 9,   // Pure White
                defaultOutlineIndex = 1,    // Pitch Black
                defaultLean = true,
                defaultDrips = false,
                fontSkew = -0.25f,
                outlineThickness = 12f,
                shadowDepth = 14f,
                isPro = false
            ),
            GraffitiFontEntity(
                fontKey = "LA_CHICANO_GOLD",
                displayName = "L.A. Lowrider Olde Script",
                styleCategory = "West Coast Gangster",
                description = "East L.A. lowrider calligraphy with gold chain bevels & tar outline",
                baseFontStyleName = GraffitiFontStyle.URBAN_JUNGLE.name,
                defaultFillIndex = 2,       // Acid Gold
                defaultGradientIndex = 4,   // Sunset Orange
                defaultOutlineIndex = 1,    // Pitch Black
                defaultLean = true,
                defaultDrips = true,
                fontSkew = -0.28f,
                outlineThickness = 18f,
                shadowDepth = 22f,
                isPro = false
            ),
            // 5 Locked (VIP) Insane Custom Graffiti Fonts
            GraffitiFontEntity(
                fontKey = "NYC_BBOY_WHOLECAR",
                displayName = "Bronx 1984 Wholecar 3D",
                styleCategory = "Wildstyle",
                description = "MTA subway wholecar breakdance wildstyle with razor arrows",
                baseFontStyleName = GraffitiFontStyle.DON_GRAFFITI.name,
                defaultFillIndex = 0,       // Hot Pink
                defaultGradientIndex = 1,   // Electric Cyan
                defaultOutlineIndex = 1,    // Pitch Black
                defaultLean = true,
                defaultDrips = true,
                fontSkew = -0.20f,
                outlineThickness = 18f,
                shadowDepth = 24f,
                isPro = true
            ),
            GraffitiFontEntity(
                fontKey = "BROOKLYN_KING_CROWN",
                displayName = "Brooklyn Crown Throwie",
                styleCategory = "Bubble Throwie",
                description = "Toxic lime to acid yellow subway bubble letters with deep tar shadow",
                baseFontStyleName = GraffitiFontStyle.SISTER_SPRAY.name,
                defaultFillIndex = 3,       // Toxic Lime
                defaultGradientIndex = 2,   // Acid Yellow
                defaultOutlineIndex = 1,    // Pitch Black
                defaultLean = true,
                defaultDrips = true,
                fontSkew = -0.16f,
                outlineThickness = 20f,
                shadowDepth = 22f,
                isPro = true
            ),
            GraffitiFontEntity(
                fontKey = "QUEENSBRIDGE_RAZOR",
                displayName = "Queensbridge Razor Wire",
                styleCategory = "Wildstyle",
                description = "Hardcore asphalt gangster wildstyle with gunmetal chrome bevels",
                baseFontStyleName = GraffitiFontStyle.DON_GRAFFITI.name,
                defaultFillIndex = 10,      // Chrome Silver
                defaultGradientIndex = 4,   // Rust Orange
                defaultOutlineIndex = 1,    // Pitch Black
                defaultLean = false,
                defaultDrips = true,
                fontSkew = -0.10f,
                outlineThickness = 19f,
                shadowDepth = 25f,
                isPro = true
            ),
            GraffitiFontEntity(
                fontKey = "VENICE_BOARDWALK_WAVE",
                displayName = "Venice Beach Aerosol Pit",
                styleCategory = "Throw-up",
                description = "West Coast boardwalk sunset throw-up with turquoise and coral fade",
                baseFontStyleName = GraffitiFontStyle.MOST_WASTED.name,
                defaultFillIndex = 1,       // Turquoise Cyan
                defaultGradientIndex = 4,   // Coral Orange
                defaultOutlineIndex = 0,    // White
                defaultLean = true,
                defaultDrips = true,
                fontSkew = -0.24f,
                outlineThickness = 17f,
                shadowDepth = 20f,
                isPro = true
            ),
            GraffitiFontEntity(
                fontKey = "COMPTON_CANDY_CHROME",
                displayName = "Compton Candy Apple King",
                styleCategory = "West Coast Gangster",
                description = "South Central candy apple red metallic letters with gold flake outline",
                baseFontStyleName = GraffitiFontStyle.DON_GRAFFITI.name,
                defaultFillIndex = 6,       // Crimson Red
                defaultGradientIndex = 2,   // Gold Flake
                defaultOutlineIndex = 1,    // Pitch Black
                defaultLean = true,
                defaultDrips = true,
                fontSkew = -0.15f,
                outlineThickness = 20f,
                shadowDepth = 24f,
                isPro = true
            )
        )
    }
}
