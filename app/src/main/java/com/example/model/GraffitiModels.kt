package com.example.model

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.example.R

enum class GraffitiFontStyle(
    val displayName: String,
    val fontResId: Int,
    val styleCategory: String,
    val description: String,
    val defaultFillIndex: Int,
    val defaultGradientIndex: Int,
    val defaultOutlineIndex: Int,
    val defaultLean: Boolean,
    val defaultDrips: Boolean,
    val fontSkew: Float = -0.22f
) {
    SISTER_SPRAY(
        displayName = "Sister Spray",
        fontResId = R.font.sister_spray,
        styleCategory = "Bubble Throwie",
        description = "Puffy, rounded throwie alphabet",
        defaultFillIndex = 1,       // Electric Cyan
        defaultGradientIndex = 0,   // Neon Pink
        defaultOutlineIndex = 0,    // White
        defaultLean = true,
        defaultDrips = false,
        fontSkew = -0.18f
    ),
    MOST_WASTED(
        displayName = "Most Wasted",
        fontResId = R.font.most_wasted,
        styleCategory = "Throw-up",
        description = "Classic thick bubble throwie with drips",
        defaultFillIndex = 5,       // Grape Violet
        defaultGradientIndex = 2,   // Acid Yellow
        defaultOutlineIndex = 1,    // Black
        defaultLean = true,
        defaultDrips = true,
        fontSkew = -0.22f
    ),
    DON_GRAFFITI(
        displayName = "Don Graffiti",
        fontResId = R.font.don_graffiti,
        styleCategory = "Wildstyle",
        description = "Sharp, aggressive, complex letterforms",
        defaultFillIndex = 4,       // Flame Orange
        defaultGradientIndex = 10,  // Chrome Silver
        defaultOutlineIndex = 0,    // White
        defaultLean = false,
        defaultDrips = true,
        fontSkew = 0f
    ),
    URBAN_JUNGLE(
        displayName = "Urban Jungle",
        fontResId = R.font.urban_jungle,
        styleCategory = "Tag Script",
        description = "Marker/handstyle script lean",
        defaultFillIndex = 7,       // Ice Blue
        defaultGradientIndex = 9,   // Pure White
        defaultOutlineIndex = 1,    // Black
        defaultLean = true,
        defaultDrips = false,
        fontSkew = -0.25f
    );

    companion object {
        val WILDSTYLE: GraffitiFontStyle get() = DON_GRAFFITI

        fun fromNameOrDefault(name: String): GraffitiFontStyle {
            return when (name.uppercase()) {
                "SISTER_SPRAY", "BUBBLE" -> SISTER_SPRAY
                "MOST_WASTED", "BLOCKY" -> MOST_WASTED
                "DON_GRAFFITI", "WILDSTYLE" -> DON_GRAFFITI
                "URBAN_JUNGLE", "TAG", "CHUNKY" -> URBAN_JUNGLE
                else -> SISTER_SPRAY
            }
        }
    }
}

enum class WallType(val displayName: String) {
    DARK_SLATE("Night Slate"),
    SUBWAY_PURPLE("Subway Purple"),
    RED_BRICK("Red Brick"),
    CLEAN_WHITE("White Subway"),
    DARK_ALLEY("Dark Concrete"),
    CYBER_NIGHT("Cyberpunk"),
    PHOTOREAL_ALLEY("Street Wall Photo"),
    SUBWAY_CAR("NYC Subway Train"),
    ROLLUP_SHUTTER("Storefront Shutter"),
    FREIGHT_TUNNEL("Underground Tunnel"),
    AGED_BRICK("Aged Warehouse Brick"),
    TRANSPARENT("Transparent Sticker"),
    ROOFTOP_SKYLINE("NYC Rooftop Skyline"),
    HIGHWAY_OVERPASS("Highway Overpass Concrete"),
    FREIGHT_YARD("Train Yard Tracks"),
    BBOY_NYC_STREET("NYC B-Boy Street Corner"),
    LA_ALLEY_PALMS("L.A. Downtown Alley"),
    BROOKLYN_ROOFTOP("Brooklyn Rooftop Skyline"),
    SUBWAY_STATION_MTA("NYC Subway Platform"),
    VENICE_BEACH_WALL("Venice Beach L.A. Boardwalk"),
    COMPTON_STREET("South Central L.A. Corner"),
    CYBERPUNK_WAREHOUSE("Cyberpunk 3D Warehouse"),
    BIOMECH_FLORA("Bioluminescent Biomech Flora"),
    ANAMORPHIC_PORTAL("Anamorphic 3D Cosmic Portal"),
    LIQUID_CHROME_LAVA("Liquid Chrome & Lava Wall"),
    GLITCH_VHS_WALL("Glitch-Art VHS Distortion"),
    STAINED_GLASS_WALL("Stained-Glass Street Cathedral"),
    HELLO_SLAP_STICKER("Hello My Name Is Slap");

    companion object {
        val BRICK_DARK: WallType get() = DARK_SLATE
    }
}

enum class MascotCharacter(
    val id: String,
    val displayName: String,
    val tagTitle: String,
    val description: String,
    val isPro: Boolean,
    val badge: String
) {
    NONE(
        id = "none",
        displayName = "No Mascot",
        tagTitle = "RAW LETTERS",
        description = "Clean graffiti lettering with no character",
        isPro = false,
        badge = "OFF"
    ),
    ALLEY_RAT(
        id = "alley_rat",
        displayName = "Alley Rat",
        tagTitle = "SEWER CREW",
        description = "Street-smart rat with red cap & aerosol can",
        isPro = false, // 🔓 FREE FOR ALL USERS (as requested: "except 1")
        badge = "FREE"
    ),
    SPRAY_CAN(
        id = "spray_can",
        displayName = "Spray Can Boy",
        tagTitle = "AEROSOL HOMIE",
        description = "Cheeky spray can bursting neon cyan aerosol mist",
        isPro = true, // 👑 LOCKED TO VIP SUBSCRIPTION
        badge = "VIP"
    ),
    MECH_BOT(
        id = "mech_bot",
        displayName = "Cyber Mech Bot",
        tagTitle = "STEAMPUNK CREW",
        description = "Industrial cyborg bot with spray goggles & tank",
        isPro = true, // 👑 LOCKED TO VIP SUBSCRIPTION
        badge = "VIP"
    ),
    ASTRO_CADET(
        id = "astro_cadet",
        displayName = "Cosmic Astronaut",
        tagTitle = "ZERO-G TAGGER",
        description = "Deep space cadet floating with spray canister",
        isPro = true, // 👑 LOCKED TO VIP SUBSCRIPTION
        badge = "VIP"
    ),
    STREET_BULLDOG(
        id = "street_bulldog",
        displayName = "Street Bulldog",
        tagTitle = "OVERPASS GUARD",
        description = "Tough bulldog with spiked collar guarding letters",
        isPro = true, // 👑 LOCKED TO VIP SUBSCRIPTION
        badge = "VIP"
    );

    companion object {
        fun fromIdOrDefault(id: String): MascotCharacter {
            return values().firstOrNull { it.id.equals(id, ignoreCase = true) } ?: ALLEY_RAT
        }
    }
}

enum class MascotPosition(val displayName: String) {
    RIGHT("Right Side"),
    LEFT("Left Side"),
    TOP("Peeking Top")
}

data class SignatureMasterStyle(
    val id: String,
    val name: String,
    val subtitle: String,
    val description: String,
    val fontStyle: GraffitiFontStyle,
    val fillColorIndex: Int,
    val isGradient: Boolean,
    val gradientColorIndex: Int,
    val outlineColorIndex: Int,
    val wallType: WallType,
    val mascot: MascotCharacter,
    val isPro: Boolean,
    val accentColor: Color,
    val specialEffect: String
)

data class ColorOption(
    val name: String,
    val color: Color
) {
    val argb: Int get() = color.toArgb()
}

data class GraffitiConfig(
    val text: String = "GRAFFITI",
    val fillColorIndex: Int = 1,          // Electric Cyan default
    val isGradient: Boolean = true,
    val gradientColorIndex: Int = 0,      // Hot Pink default
    val outlineColorIndex: Int = 0,       // White default
    val wallIndex: Int = 0,               // Dark Slate default
    val lean: Boolean = true,
    val splats: Boolean = true,
    val drips: Boolean = true,
    val highlights: Boolean = true,
    val fontStyle: GraffitiFontStyle = GraffitiFontStyle.SISTER_SPRAY,
    val outlineThickness: Float = 14f,
    val shadowDepth: Float = 16f,
    val splatSeed: Int = 42,
    val splatDensity: Int = 18,
    val mascot: MascotCharacter = MascotCharacter.ALLEY_RAT,
    val mascotPosition: MascotPosition = MascotPosition.RIGHT,
    val masterStyleId: String = "purple_chrome",
    val isVerticalLayout: Boolean = false,
    // Interactive canvas customization: draggable positions & touch-drawn strokes
    val letterNormX: Float = 0.5f,
    val letterNormY: Float = 0.5f,
    val mascotNormX: Float? = null,
    val mascotNormY: Float? = null,
    val customItems: List<DraggableCanvasItem> = emptyList(),
    val freehandStrokes: List<FreehandStroke> = emptyList(),
    val redoFreehandStrokes: List<FreehandStroke> = emptyList(),
    val letterScale: Float = 1f,
    val mascotScale: Float = 1f
)

object GraffitiPalettes {
    // Vibrant street-art fills (including the original 6 from user prompt + extra neons)
    val FILLS = listOf(
        ColorOption("Neon Pink", Color(0xFFFF50B4)),      // User's RGB(255, 80, 180)
        ColorOption("Electric Cyan", Color(0xFF00DCFF)),  // User's RGB(0, 220, 255)
        ColorOption("Acid Yellow", Color(0xFFFFDC00)),   // User's RGB(255, 220, 0)
        ColorOption("Toxic Lime", Color(0xFF8CFF50)),     // User's RGB(140, 255, 80)
        ColorOption("Flame Orange", Color(0xFFFF8C28)),   // User's RGB(255, 140, 40)
        ColorOption("Grape Violet", Color(0xFFB464FF)),   // User's RGB(180, 100, 255)
        ColorOption("Fire Red", Color(0xFFFF2D55)),
        ColorOption("Emerald Green", Color(0xFF0E7A3D)),
        ColorOption("Pure Gold", Color(0xFFFFD166)),
        ColorOption("Pure White", Color(0xFFFFFFFF)),
        ColorOption("Chrome Silver", Color(0xFFCFD8DC)),
        ColorOption("Hot Magenta", Color(0xFFFF007F)),
        ColorOption("Burnt Rust", Color(0xFFC85A17)),
        ColorOption("Cosmic Void", Color(0xFF4A148C))
    )

    // Outline colors
    val OUTLINES = listOf(
        ColorOption("White", Color.White),
        ColorOption("Black", Color.Black),
        ColorOption("Deep Purple", Color(0xFF3C1E5A)),     // User's RGB(60, 30, 90)
        ColorOption("Neon Yellow", Color(0xFFFFDC00)),    // User's RGB(255, 220, 0)
        ColorOption("Electric Cyan", Color(0xFF00DCFF)),
        ColorOption("Hot Pink", Color(0xFFFF50B4)),
        ColorOption("Toxic Lime", Color(0xFF8CFF50)),
        ColorOption("Steel Slate", Color(0xFF455A64)),
        ColorOption("Pure Gold", Color(0xFFFFD166))
    )

    // Wall / Background options (Pro VIP walls are marked isPro = true)
    val WALLS = listOf(
        WallOption("Night Slate", Color(0xFF1E2030), WallType.DARK_SLATE, isPro = false),       // User's RGB(30, 32, 48)
        WallOption("Subway Purple", Color(0xFF5A3778), WallType.SUBWAY_PURPLE, isPro = false),  // User's RGB(90, 55, 120)
        WallOption("Red Brick Wall", Color(0xFFA0553C), WallType.RED_BRICK, isPro = false),     // User's RGB(160, 85, 60)
        WallOption("White Subway Wall", Color(0xFFF0F0F0), WallType.CLEAN_WHITE, isPro = false),// User's RGB(240, 240, 240)
        WallOption("Dark Alley Concrete", Color(0xFF141418), WallType.DARK_ALLEY, isPro = false),
        WallOption("Transparent Sticker", Color.Transparent, WallType.TRANSPARENT, isPro = false),
        // B-Boy & Street New York / L.A. Photoreal Choices (Free & VIP)
        WallOption("NYC B-Boy Street Corner", Color(0xFF28231E), WallType.BBOY_NYC_STREET, isPro = false),
        WallOption("L.A. Downtown Alley", Color(0xFF2E2628), WallType.LA_ALLEY_PALMS, isPro = false),
        // High-Impact Production Concept Walls
        WallOption("Cyberpunk 3D Warehouse", Color(0xFF121024), WallType.CYBERPUNK_WAREHOUSE, isPro = false),
        WallOption("Bioluminescent Biomech", Color(0xFF0E241C), WallType.BIOMECH_FLORA, isPro = false),
        WallOption("Anamorphic 3D Portal", Color(0xFF16132E), WallType.ANAMORPHIC_PORTAL, isPro = true),
        WallOption("Liquid Chrome & Lava", Color(0xFF261210), WallType.LIQUID_CHROME_LAVA, isPro = true),
        WallOption("Glitch-Art VHS Wall", Color(0xFF141828), WallType.GLITCH_VHS_WALL, isPro = true),
        WallOption("Stained-Glass Cathedral", Color(0xFF1E1630), WallType.STAINED_GLASS_WALL, isPro = true),
        WallOption("Brooklyn Rooftop Skyline", Color(0xFF2B2034), WallType.BROOKLYN_ROOFTOP, isPro = true),
        WallOption("NYC Subway Platform", Color(0xFF2A2D35), WallType.SUBWAY_STATION_MTA, isPro = true),
        WallOption("Venice Beach L.A. Boardwalk", Color(0xFF1E2838), WallType.VENICE_BEACH_WALL, isPro = true),
        WallOption("South Central L.A. Corner", Color(0xFF2A2420), WallType.COMPTON_STREET, isPro = true),
        // VIP Street Backdrops
        WallOption("NYC Subway Train", Color(0xFF8E9BAE), WallType.SUBWAY_CAR, isPro = true),
        WallOption("Storefront Shutter", Color(0xFF2E3547), WallType.ROLLUP_SHUTTER, isPro = true),
        WallOption("Underground Tunnel", Color(0xFF1E212A), WallType.FREIGHT_TUNNEL, isPro = true),
        WallOption("Aged Warehouse Brick", Color(0xFF824734), WallType.AGED_BRICK, isPro = true),
        WallOption("Street Wall Photo", Color(0xFF1B192A), WallType.PHOTOREAL_ALLEY, isPro = true),
        WallOption("Cyberpunk Indigo", Color(0xFF100C2A), WallType.CYBER_NIGHT, isPro = true),
        WallOption("NYC Rooftop Skyline", Color(0xFF281E3C), WallType.ROOFTOP_SKYLINE, isPro = true),
        WallOption("Highway Overpass Concrete", Color(0xFF2C322E), WallType.HIGHWAY_OVERPASS, isPro = true),
        WallOption("Train Yard Tracks", Color(0xFF2E2620), WallType.FREIGHT_YARD, isPro = true)
    )

    val HELLO_SLAP_WALL = WallOption("Hello My Name Is Slap", Color(0xFFF7F7F7), WallType.HELLO_SLAP_STICKER, isPro = false)

    val FREEHAND_WALLS: List<WallOption> = listOf(
        WALLS[0], WALLS[1], WALLS[2], WALLS[3], WALLS[4], WALLS[5], HELLO_SLAP_WALL
    ) + WALLS.drop(6)

    // 10 Insane Wildstyle Gangster Street Art Styles (5 Free, 5 Locked)
    val SIGNATURE_MASTER_STYLES = listOf(
        // 1. FREE (Unlocked)
        SignatureMasterStyle(
            id = "nyc_bboy_burner",
            name = "NYC B-Boy Subway Burner",
            subtitle = "MTA Subway Wholecar Breakdance",
            description = "1980s NYC subway car wholecar with breaker in Kangol hat & Puma kicks, boombox on linoleum, razor interlocking arrows, chrome and hot pink aerosol spray fades",
            fontStyle = GraffitiFontStyle.DON_GRAFFITI,
            fillColorIndex = 1, // Electric Cyan
            isGradient = true,
            gradientColorIndex = 0, // Neon Pink
            outlineColorIndex = 0, // White
            wallType = WallType.BBOY_NYC_STREET,
            mascot = MascotCharacter.ALLEY_RAT,
            isPro = false,
            accentColor = Color(0xFF00DCFF),
            specialEffect = "NYC_BBOY_BURNER"
        ),
        // 2. FREE (Unlocked)
        SignatureMasterStyle(
            id = "la_lowrider_chicano",
            name = "L.A. West Coast Lowrider",
            subtitle = "Chicano Gangster Handstyle & Hydraulics",
            description = "East Los Angeles concrete alley, customized lowrider impala with wire wheels, California palm trees sunset silhouette, sharp chicano calligraphy lettering & pure gold bevels",
            fontStyle = GraffitiFontStyle.URBAN_JUNGLE,
            fillColorIndex = 4, // Flame Orange
            isGradient = true,
            gradientColorIndex = 8, // Pure Gold
            outlineColorIndex = 1, // Black
            wallType = WallType.LA_ALLEY_PALMS,
            mascot = MascotCharacter.STREET_BULLDOG,
            isPro = false,
            accentColor = Color(0xFFFFDC00),
            specialEffect = "LA_LOWRIDER_CHICANO"
        ),
        // 3. FREE (Unlocked)
        SignatureMasterStyle(
            id = "brooklyn_bubble",
            name = "Brooklyn King Throwie",
            subtitle = "Subway Crown Bubble",
            description = "Thick toxic lime & acid yellow bubble throw-up with dripping paint runs, heavy tar outlines, and gold crown",
            fontStyle = GraffitiFontStyle.SISTER_SPRAY,
            fillColorIndex = 3, // Toxic Lime
            isGradient = true,
            gradientColorIndex = 2, // Acid Yellow
            outlineColorIndex = 1, // Black
            wallType = WallType.RED_BRICK,
            mascot = MascotCharacter.ALLEY_RAT,
            isPro = false,
            accentColor = Color(0xFF8CFF50),
            specialEffect = "BROOKLYN_BUBBLE"
        ),
        // 4. FREE (Unlocked)
        SignatureMasterStyle(
            id = "times_square_neon",
            name = "Times Square Neon Blast",
            subtitle = "Midnight Broadway Burner",
            description = "Electric cyan & hot magenta neon letters, cyberpunk downtown night backdrop, vivid aerosol glow halo",
            fontStyle = GraffitiFontStyle.DON_GRAFFITI,
            fillColorIndex = 1, // Electric Cyan
            isGradient = true,
            gradientColorIndex = 0, // Neon Pink
            outlineColorIndex = 3, // Neon Yellow
            wallType = WallType.CYBER_NIGHT,
            mascot = MascotCharacter.SPRAY_CAN,
            isPro = false,
            accentColor = Color(0xFFFF50B4),
            specialEffect = "TIMES_SQUARE_NEON"
        ),
        // 5. FREE (Unlocked)
        SignatureMasterStyle(
            id = "queensbridge_asphalt",
            name = "Queensbridge Asphalt Gangster",
            subtitle = "Raw Urban Asphalt & Barbed Wire",
            description = "Hardcore gritty gangster wildstyle on cracked housing project concrete wall, razor barbed wire accents, oxidized rust orange and metallic gunmetal bevels",
            fontStyle = GraffitiFontStyle.MOST_WASTED,
            fillColorIndex = 12, // Burnt Rust
            isGradient = true,
            gradientColorIndex = 8, // Pure Gold
            outlineColorIndex = 1, // Black
            wallType = WallType.DARK_ALLEY,
            mascot = MascotCharacter.MECH_BOT,
            isPro = false,
            accentColor = Color(0xFFFF8C28),
            specialEffect = "QUEENSBRIDGE_ASPHALT"
        ),
        // 6. LOCKED (VIP) 🔒
        SignatureMasterStyle(
            id = "bronx_sedgwick_jam",
            name = "Bronx 1520 B-Boy Park Jam",
            subtitle = "Birth of Hip-Hop Park Jam",
            description = "Old school Bronx block party park jam, b-boys popping & locking, giant ghetto blaster boombox, golden wildstyle interlocking letters",
            fontStyle = GraffitiFontStyle.DON_GRAFFITI,
            fillColorIndex = 8, // Pure Gold
            isGradient = true,
            gradientColorIndex = 4, // Flame Orange
            outlineColorIndex = 0, // White
            wallType = WallType.BBOY_NYC_STREET,
            mascot = MascotCharacter.SPRAY_CAN,
            isPro = true, // 👑 VIP LOCKED
            accentColor = Color(0xFFFFD166),
            specialEffect = "BRONX_SEDGWICK_JAM"
        ),
        // 7. LOCKED (VIP) 🔒
        SignatureMasterStyle(
            id = "venice_boardwalk_vibe",
            name = "Venice Beach L.A. Boardwalk",
            subtitle = "Sunset Ocean Aerosol Pit",
            description = "Insane colorful wildstyle on Venice Beach graffiti pavilion walls, California ocean sunset, palm tree silhouettes, turquoise & orange fades",
            fontStyle = GraffitiFontStyle.DON_GRAFFITI,
            fillColorIndex = 1, // Electric Cyan
            isGradient = true,
            gradientColorIndex = 4, // Flame Orange
            outlineColorIndex = 0, // White
            wallType = WallType.VENICE_BEACH_WALL,
            mascot = MascotCharacter.SPRAY_CAN,
            isPro = true, // 👑 VIP LOCKED
            accentColor = Color(0xFF00DCFF),
            specialEffect = "VENICE_BOARDWALK_VIBE"
        ),
        // 8. LOCKED (VIP) 🔒
        SignatureMasterStyle(
            id = "subway_mta_steel",
            name = "Subway Station Chrome Beast",
            subtitle = "Mirrored Steel Wholecar",
            description = "Reflective chrome silver with electric violet 3D bevels, gleaming star glints and authentic NYC subway train car",
            fontStyle = GraffitiFontStyle.DON_GRAFFITI,
            fillColorIndex = 10, // Chrome Silver
            isGradient = true,
            gradientColorIndex = 5, // Grape Violet
            outlineColorIndex = 0, // White
            wallType = WallType.SUBWAY_STATION_MTA,
            mascot = MascotCharacter.STREET_BULLDOG,
            isPro = true, // 👑 VIP LOCKED
            accentColor = Color(0xFFCFD8DC),
            specialEffect = "SUBWAY_CHROME"
        ),
        // 9. LOCKED (VIP) 🔒
        SignatureMasterStyle(
            id = "harlem_rooftop_sunset",
            name = "Harlem Rooftop Golden Sunset",
            subtitle = "Skyline Water Tower 3D Wildstyle",
            description = "Blazing flame orange fading into royal grape violet, gleaming pure gold 3D extrusions with NYC rooftop skyline",
            fontStyle = GraffitiFontStyle.URBAN_JUNGLE,
            fillColorIndex = 4, // Flame Orange
            isGradient = true,
            gradientColorIndex = 5, // Grape Violet
            outlineColorIndex = 8, // Pure Gold
            wallType = WallType.BROOKLYN_ROOFTOP,
            mascot = MascotCharacter.ASTRO_CADET,
            isPro = true, // 👑 VIP LOCKED
            accentColor = Color(0xFFFF8C28),
            specialEffect = "HARLEM_SUNSET"
        ),
        // 10. LOCKED (VIP) 🔒
        SignatureMasterStyle(
            id = "compton_south_central",
            name = "Compton South Central King",
            subtitle = "Candy Apple Red Lowrider Gangster",
            description = "South Central Compton street corner wildstyle burner, candy apple red metallic fill, lowrider cruising past, sun-baked cracked concrete wall",
            fontStyle = GraffitiFontStyle.DON_GRAFFITI,
            fillColorIndex = 6, // Fire Red
            isGradient = true,
            gradientColorIndex = 8, // Pure Gold
            outlineColorIndex = 1, // Black
            wallType = WallType.COMPTON_STREET,
            mascot = MascotCharacter.STREET_BULLDOG,
            isPro = true, // 👑 VIP LOCKED
            accentColor = Color(0xFFFF2D55),
            specialEffect = "COMPTON_SOUTH_CENTRAL"
        )
    )

    val PRESET_TAGS = listOf(
        "TESTER", "GRAFFITI", "FRESH", "WILD", "KING", "BOOM", "STREET", "PROSPER",
        "VIBE", "LEGEND", "DOPE", "NEW YORK", "URBAN", "CREW", "EDGE"
    )
}

data class WallOption(
    val name: String,
    val color: Color,
    val type: WallType,
    val isPro: Boolean = false
) {
    val argb: Int get() = color.toArgb()
}


