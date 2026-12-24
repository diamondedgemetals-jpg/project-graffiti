package com.example.model

import androidx.compose.ui.graphics.Color
import com.example.model.GraffitiFontStyle
import com.example.model.MascotCharacter
import com.example.model.WallType

enum class AppNavigationPage(val title: String, val subtitle: String) {
    FREEHAND_CANVAS("Freehand Canvas", "Draw with Spray, Chisel & Drip brushes"),
    WILDSTYLE_STUDIO("Wildstyle & Crew", "Crazy wildstyle templates & characters")
}

enum class BrushType(
    val id: String,
    val displayName: String,
    val iconDesc: String,
    val defaultSize: Float,
    val isPro: Boolean = false
) {
    SPRAY("spray", "Spray Can", "Aerosol mist with particle dispersion", 32f),
    CHISEL("chisel", "Chisel Marker", "45° angled calligraphy flat marker", 24f),
    TAG_3D("tag_3d", "3D Tag", "Fill, outline & 3D shadow in one stroke", 18f),
    DRIP("drip", "Dripping Paint", "Wet paint with dynamic gravity drips", 22f),
    FAT_CAP("fat_cap", "Fat Cap", "High output wide circular spray", 44f),
    FLARE_CAP("flare_cap", "Flare Cap", "Speed-sensitive aerosol flare spray", 36f, isPro = true),
    MOP("mop", "Drip Mop", "Juicy downtown squeezer mop marker", 38f, isPro = true),
    ERASER("eraser", "Eraser", "Clean up and erase strokes", 30f),
    // Classic Fat Cap Nozzles
    NY_FAT("ny_fat", "NY Fat", "Classic New York Fat Cap wide soft mist", 48f),
    ASTRO_FAT("astro_fat", "Astro Fat", "Ultra-wide high-pressure fill & flare cap", 58f, isPro = true),
    PINK_DOT("pink_dot", "Pink Dot", "Heavy dense aerosol blast with crisp rim", 42f),
    SKINNY_OUTLINE("skinny_outline", "Skinny Outline", "Razor-sharp clean outline & detail cap", 14f),
    // 6 Smart One-Finger-Drag Auto-Style Digital Graffiti Brushes
    BUBBLE_THROWUP("bubble_throwup", "Bubble Throw-Up", "Auto-inflated fill + tar outline + glossy shine", 34f),
    CHROME_BURNER("chrome_burner", "Chrome Burner", "Metallic chrome horizon + dark outline + glints", 32f),
    WILDSTYLE_AUTO_3D("wildstyle_auto_3d", "Wildstyle Auto-3D", "Angled chisel + 3D extrusion + neon forcefield", 24f),
    NEON_LASER("neon_laser", "Neon Laser Tag", "Multi-pass neon aura + hot-white laser core", 22f),
    TWO_TONE_FADE("two_tone_fade", "Fat Cap 2-Tone Fade", "Wide aerosol mist auto-blending 2 colors", 46f, isPro = true),
    SLAP_HANDSTYLE("slap_handstyle", "Slap-Tag Handstyle", "Velocity chisel flare + automatic wet drips", 26f),
    BUBBLE_TWIST_3D("bubble_twist_3d", "3D Bubble Twist", "Auto-twisting 3D ribbon flow + bubble volume + gloss glints", 34f, isPro = true);

    val isAutoStyle: Boolean
        get() = this == BUBBLE_THROWUP ||
            this == CHROME_BURNER ||
            this == WILDSTYLE_AUTO_3D ||
            this == NEON_LASER ||
            this == TWO_TONE_FADE ||
            this == SLAP_HANDSTYLE ||
            this == BUBBLE_TWIST_3D

    val isCapNozzle: Boolean
        get() = !isAutoStyle && this != ERASER

    companion object {
        val CAP_BRUSHES: List<BrushType> = listOf(
            SPRAY, CHISEL, TAG_3D, NY_FAT, ASTRO_FAT, PINK_DOT, SKINNY_OUTLINE,
            DRIP, FAT_CAP, FLARE_CAP, MOP, ERASER
        )
        val AUTO_STYLE_BRUSHES: List<BrushType> = listOf(
            BUBBLE_THROWUP, CHROME_BURNER, WILDSTYLE_AUTO_3D, NEON_LASER, TWO_TONE_FADE, SLAP_HANDSTYLE, BUBBLE_TWIST_3D
        )
    }
}

enum class ExtrusionDirection(
    val label: String,
    val dx: Float,
    val dy: Float
) {
    DOWN_RIGHT("↘", 1f, 1f),
    DOWN_LEFT("↙", -1f, 1f),
    UP_RIGHT("↗", 1f, -1f),
    UP_LEFT("↖", -1f, -1f)
}

enum class Tag3dFillMode(val label: String, val isPro: Boolean) {
    SOLID("Solid", false),
    GRADIENT("Grad", true),
    CHROME("Chrome", true)
}

enum class EffectStamp(
    val id: String,
    val displayName: String,
    val iconEmoji: String
) {
    SHINE("shine", "Shine", "✨"),
    SPLATTER("splatter", "Splatter", "💥"),
    RUNS("runs", "Runs", "💧")
}

enum class StreetStencil(
    val id: String,
    val displayName: String,
    val iconEmoji: String,
    val description: String
) {
    CROWN("crown", "King Crown", "👑", "Classic 3-point downtown street crown"),
    LIGHTNING("lightning", "Electric Bolt", "⚡", "High-voltage street shocker"),
    BOOMBOX("boombox", "Boombox", "📻", "1980s street cassette blaster"),
    STAR_FLARE("star_flare", "Star Glint", "⭐", "4-point street star flare"),
    SKULL("skull", "Skater Skull", "💀", "Downtown street art skull"),
    SLAP_STICKER("slap_sticker", "Slap Tag", "🏷️", "Street graffiti slap sticker")
}

data class DripDrop(
    val startX: Float,
    val startY: Float,
    val length: Float,
    val tipRadius: Float,
    val color: Int,
    val topHalfWidth: Float = tipRadius * 1.1f
)

data class DrawPoint(
    val x: Float,
    val y: Float
)

data class FreehandStroke(
    val brushType: BrushType,
    val color: Int, // ARGB
    val strokeWidth: Float,
    val points: List<DrawPoint>,
    val drips: List<DripDrop> = emptyList(),
    val stencil: StreetStencil? = null,
    val mascot: MascotCharacter? = null,
    val tagText: String? = null,
    val effectStamp: EffectStamp? = null,
    val stampSize: Float? = null,
    val effectSeed: Long = 0L,
    val depth3d: Int = 18,
    val direction3d: ExtrusionDirection = ExtrusionDirection.DOWN_RIGHT,
    val outlineColor3d: Int = 0xFF000000.toInt(),
    val shadowColor3d: Int = 0xFF000000.toInt(),
    val fillMode3d: Tag3dFillMode = Tag3dFillMode.SOLID,
    val gradientColor3d: Int = 0xFF00DCFF.toInt(),
    val secondaryColor: Int = 0xFF00DCFF.toInt(),
    val haloColor: Int = 0xFFFF50B4.toInt()
)

enum class CanvasItemType(val label: String, val emoji: String) {
    LETTERING("3D Lettering", "🔤"),
    MASCOT("Street Mascot", "🐀"),
    STENCIL("Street Stencil", "👑"),
    CUSTOM_TAG("Tag Text", "🏷️"),
    CUSTOM_CHARACTER("AI Character", "🎭")
}

data class DraggableCanvasItem(
    val id: String,
    val type: CanvasItemType,
    val normX: Float, // 0f..1f normalized center X on canvas
    val normY: Float, // 0f..1f normalized center Y on canvas
    val scale: Float = 1f,
    val colorArgb: Int = 0xFFFFDC00.toInt(),
    val stencil: StreetStencil? = null,
    val mascot: MascotCharacter? = null,
    val tagText: String = "",
    val fontStyle: GraffitiFontStyle = GraffitiFontStyle.URBAN_JUNGLE,
    val customCharacterId: String? = null
)

data class WildstyleTemplate(
    val id: String,
    val name: String,
    val subtitle: String,
    val description: String,
    val defaultText: String,
    val fontStyle: GraffitiFontStyle,
    val fillColorIndex: Int,
    val isGradient: Boolean,
    val gradientColorIndex: Int,
    val outlineColorIndex: Int,
    val wallType: WallType,
    val defaultMascot: MascotCharacter,
    val outlineThickness: Float = 16f,
    val shadowDepth: Float = 18f,
    val accentColor: Color = Color(0xFFFF50B4),
    val isPro: Boolean = false
)

object WildstylePresets {
    // 10 Wildstyle Presets (5 Free, 5 Locked) matching the 10 insane styles
    val TEMPLATES = listOf(
        // 1. FREE (Unlocked)
        WildstyleTemplate(
            id = "nyc_bboy_burner",
            name = "NYC B-Boy Subway Burner",
            subtitle = "MTA Subway Wholecar Breakdance",
            description = "1980s NYC subway car wholecar with breaker in Kangol hat & Puma kicks, boombox, razor interlocking arrows, chrome and hot pink fades.",
            defaultText = "BURNER",
            fontStyle = GraffitiFontStyle.DON_GRAFFITI,
            fillColorIndex = 1, // Electric Cyan
            isGradient = true,
            gradientColorIndex = 0, // Neon Pink
            outlineColorIndex = 0, // White
            wallType = WallType.BBOY_NYC_STREET,
            defaultMascot = MascotCharacter.ALLEY_RAT,
            outlineThickness = 17f,
            shadowDepth = 22f,
            accentColor = Color(0xFF00DCFF),
            isPro = false
        ),
        // 2. FREE (Unlocked)
        WildstyleTemplate(
            id = "la_lowrider_chicano",
            name = "L.A. West Coast Lowrider",
            subtitle = "Chicano Gangster Handstyle & Hydraulics",
            description = "East Los Angeles concrete alley, lowrider impala with wire wheels, California palm trees sunset, chicano handstyle & gold bevels.",
            defaultText = "EASTSIDE",
            fontStyle = GraffitiFontStyle.URBAN_JUNGLE,
            fillColorIndex = 4, // Flame Orange
            isGradient = true,
            gradientColorIndex = 8, // Pure Gold
            outlineColorIndex = 1, // Black
            wallType = WallType.LA_ALLEY_PALMS,
            defaultMascot = MascotCharacter.STREET_BULLDOG,
            outlineThickness = 16f,
            shadowDepth = 20f,
            accentColor = Color(0xFFFFDC00),
            isPro = false
        ),
        // 3. FREE (Unlocked)
        WildstyleTemplate(
            id = "brooklyn_bubble",
            name = "Brooklyn King Throwie",
            subtitle = "Subway Crown Bubble",
            description = "Thick toxic lime & acid yellow bubble throw-up with dripping paint runs, heavy tar outlines, and gold crown.",
            defaultText = "KINGZ",
            fontStyle = GraffitiFontStyle.SISTER_SPRAY,
            fillColorIndex = 3, // Toxic Lime
            isGradient = true,
            gradientColorIndex = 2, // Acid Yellow
            outlineColorIndex = 1, // Black
            wallType = WallType.RED_BRICK,
            defaultMascot = MascotCharacter.ALLEY_RAT,
            outlineThickness = 18f,
            shadowDepth = 20f,
            accentColor = Color(0xFF8CFF50),
            isPro = false
        ),
        // 4. FREE (Unlocked)
        WildstyleTemplate(
            id = "times_square_neon",
            name = "Times Square Neon Blast",
            subtitle = "Midnight Broadway Burner",
            description = "Electric cyan & hot magenta neon letters, cyberpunk downtown night backdrop, vivid aerosol glow halo.",
            defaultText = "BROADWAY",
            fontStyle = GraffitiFontStyle.DON_GRAFFITI,
            fillColorIndex = 1, // Electric Cyan
            isGradient = true,
            gradientColorIndex = 0, // Neon Pink
            outlineColorIndex = 3, // Neon Yellow
            wallType = WallType.CYBER_NIGHT,
            defaultMascot = MascotCharacter.SPRAY_CAN,
            outlineThickness = 16f,
            shadowDepth = 22f,
            accentColor = Color(0xFFFF50B4),
            isPro = false
        ),
        // 5. FREE (Unlocked)
        WildstyleTemplate(
            id = "queensbridge_asphalt",
            name = "Queensbridge Asphalt Gangster",
            subtitle = "Raw Urban Asphalt & Barbed Wire",
            description = "Hardcore gritty gangster wildstyle on cracked housing project concrete wall, razor barbed wire accents, oxidized rust orange.",
            defaultText = "QUEENS",
            fontStyle = GraffitiFontStyle.MOST_WASTED,
            fillColorIndex = 12, // Burnt Rust
            isGradient = true,
            gradientColorIndex = 8, // Pure Gold
            outlineColorIndex = 1, // Black
            wallType = WallType.DARK_ALLEY,
            defaultMascot = MascotCharacter.MECH_BOT,
            outlineThickness = 16f,
            shadowDepth = 20f,
            accentColor = Color(0xFFFF8C28),
            isPro = false
        ),
        // 6. LOCKED (VIP) 🔒
        WildstyleTemplate(
            id = "bronx_sedgwick_jam",
            name = "Bronx 1520 B-Boy Park Jam",
            subtitle = "Birth of Hip-Hop Park Jam",
            description = "Old school Bronx block party park jam, b-boys popping & locking, giant ghetto blaster boombox, golden wildstyle interlocking letters.",
            defaultText = "SEDGWICK",
            fontStyle = GraffitiFontStyle.DON_GRAFFITI,
            fillColorIndex = 8, // Pure Gold
            isGradient = true,
            gradientColorIndex = 4, // Flame Orange
            outlineColorIndex = 0, // White
            wallType = WallType.BBOY_NYC_STREET,
            defaultMascot = MascotCharacter.SPRAY_CAN,
            outlineThickness = 18f,
            shadowDepth = 24f,
            accentColor = Color(0xFFFFD166),
            isPro = true
        ),
        // 7. LOCKED (VIP) 🔒
        WildstyleTemplate(
            id = "venice_boardwalk_vibe",
            name = "Venice Beach L.A. Boardwalk",
            subtitle = "Sunset Ocean Aerosol Pit",
            description = "Insane colorful wildstyle on Venice Beach graffiti pavilion walls, California ocean sunset, palm tree silhouettes, turquoise & orange fades.",
            defaultText = "VENICE",
            fontStyle = GraffitiFontStyle.DON_GRAFFITI,
            fillColorIndex = 1, // Electric Cyan
            isGradient = true,
            gradientColorIndex = 4, // Flame Orange
            outlineColorIndex = 0, // White
            wallType = WallType.VENICE_BEACH_WALL,
            defaultMascot = MascotCharacter.SPRAY_CAN,
            outlineThickness = 16f,
            shadowDepth = 20f,
            accentColor = Color(0xFF00DCFF),
            isPro = true
        ),
        // 8. LOCKED (VIP) 🔒
        WildstyleTemplate(
            id = "subway_mta_steel",
            name = "Subway Station Chrome Beast",
            subtitle = "Mirrored Steel Wholecar",
            description = "Reflective chrome silver with electric violet 3D bevels, gleaming star glints and authentic NYC subway train car.",
            defaultText = "MTA84",
            fontStyle = GraffitiFontStyle.DON_GRAFFITI,
            fillColorIndex = 10, // Chrome Silver
            isGradient = true,
            gradientColorIndex = 5, // Grape Violet
            outlineColorIndex = 0, // White
            wallType = WallType.SUBWAY_STATION_MTA,
            defaultMascot = MascotCharacter.STREET_BULLDOG,
            outlineThickness = 17f,
            shadowDepth = 24f,
            accentColor = Color(0xFFCFD8DC),
            isPro = true
        ),
        // 9. LOCKED (VIP) 🔒
        WildstyleTemplate(
            id = "harlem_rooftop_sunset",
            name = "Harlem Rooftop Golden Sunset",
            subtitle = "Skyline Water Tower 3D Wildstyle",
            description = "Blazing flame orange fading into royal grape violet, gleaming pure gold 3D extrusions with NYC rooftop skyline.",
            defaultText = "HARLEM",
            fontStyle = GraffitiFontStyle.URBAN_JUNGLE,
            fillColorIndex = 4, // Flame Orange
            isGradient = true,
            gradientColorIndex = 5, // Grape Violet
            outlineColorIndex = 8, // Pure Gold
            wallType = WallType.BROOKLYN_ROOFTOP,
            defaultMascot = MascotCharacter.ASTRO_CADET,
            outlineThickness = 17f,
            shadowDepth = 22f,
            accentColor = Color(0xFFFF8C28),
            isPro = true
        ),
        // 10. LOCKED (VIP) 🔒
        WildstyleTemplate(
            id = "compton_south_central",
            name = "Compton South Central King",
            subtitle = "Candy Apple Red Lowrider Gangster",
            description = "South Central Compton corner wildstyle burner, candy apple red metallic fill, lowrider cruising past, sun-baked cracked concrete.",
            defaultText = "COMPTON",
            fontStyle = GraffitiFontStyle.DON_GRAFFITI,
            fillColorIndex = 6, // Fire Red
            isGradient = true,
            gradientColorIndex = 8, // Pure Gold
            outlineColorIndex = 1, // Black
            wallType = WallType.COMPTON_STREET,
            defaultMascot = MascotCharacter.STREET_BULLDOG,
            outlineThickness = 18f,
            shadowDepth = 22f,
            accentColor = Color(0xFFFF2D55),
            isPro = true
        )
    )
}
