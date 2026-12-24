package com.example.model

import androidx.compose.ui.graphics.Color
import com.example.model.GraffitiFontStyle
import com.example.model.MascotCharacter
import com.example.model.WallType

enum class AppNavigationPage(val title: String, val subtitle: String) {
    FREEHAND_CANVAS("Freehand Canvas", "Draw with Spray, Chisel & Drip brushes"),
    WILDSTYLE_STUDIO("Wildstyle & Crew", "Crazy wildstyle templates & characters"),
    NANO_BANANA_AI("Nano Banana AI", "Insane wildstyle gangster street art generator")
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

data class NanoBananaStyle(
    val id: String,
    val name: String,
    val subtitle: String,
    val description: String,
    val prompt: String,
    val category: String,
    val isPro: Boolean,
    val accentColor: Color,
    val badge: String,
    val defaultText: String
)

object NanoBananaPresets {
    // Exactly 10 Insane Wildstyle Gangster Street Art Styles for Nano Banana 2.1 (5 Free, 5 Locked)
    val STYLES = listOf(
        // 1. FREE (Unlocked)
        NanoBananaStyle(
            id = "nyc_bboy_burner",
            name = "NYC B-Boy Subway Burner",
            subtitle = "MTA Subway Wholecar Breakdance",
            description = "1980s NYC subway car wholecar with breaker in Kangol hat & Puma kicks, vintage ghetto blaster boombox on linoleum, sharp interlocking arrows, chrome and hot pink aerosol fades.",
            prompt = "Masterpiece insane 3D wildstyle graffiti burner on an authentic 1980s NYC subway car, featuring classic hip-hop b-boy breakdancer in a Kangol hat and vintage Puma sneakers, huge boombox on a linoleum dance mat, razor interlocking arrows, chrome and hot pink aerosol spray paint fades, dripping black tar outlines, cinematic street photography, ultra-detailed 8k resolution, authentic New York City subway graffiti culture",
            category = "NYC Street",
            isPro = false,
            accentColor = Color(0xFF00DCFF),
            badge = "FREE",
            defaultText = "BURNER"
        ),
        // 2. FREE (Unlocked)
        NanoBananaStyle(
            id = "la_lowrider_chicano",
            name = "L.A. West Coast Lowrider",
            subtitle = "Chicano Gangster Handstyle & Hydraulics",
            description = "East Los Angeles concrete alley, customized hydraulic lowrider impala with wire wheels, California palm trees sunset silhouette, sharp chicano gangster calligraphy & pure gold bevels.",
            prompt = "Insane West Coast Los Angeles old-school Chicano wildstyle graffiti piece painted across an urban concrete wall, lowrider hydraulic impala parked in front with chrome wire wheels, tall California palm tree silhouettes against twilight purple sunset, sharp Chicano calligraphy handstyle lettering, pure gold chain bevels, dripping black tar outline, authentic East LA street art vibe, high contrast cinematic photo",
            category = "L.A. Vibe",
            isPro = false,
            accentColor = Color(0xFFFFDC00),
            badge = "FREE",
            defaultText = "EASTSIDE"
        ),
        // 3. FREE (Unlocked)
        NanoBananaStyle(
            id = "brooklyn_king_crown",
            name = "Brooklyn King Crown Throwie",
            subtitle = "Subway 3-Point Gold Crown Bubble",
            description = "Massive Brooklyn subway bubble throw-up on aged warehouse brick, toxic lime & acid yellow gradient fill, dripping black tar outlines, gleaming 3-point street king gold crown.",
            prompt = "Massive classic Brooklyn subway bubble throw-up graffiti on aged red warehouse brick wall, toxic lime green to acid yellow gradient spray paint fill, heavy dripping black tar outlines, gleaming 3-point street king gold crown sitting on top of the letters, aerosol splatter mist halo, raw 90s NYC street aesthetic, photorealistic urban photography",
            category = "NYC Street",
            isPro = false,
            accentColor = Color(0xFF8CFF50),
            badge = "FREE",
            defaultText = "KINGZ"
        ),
        // 4. FREE (Unlocked)
        NanoBananaStyle(
            id = "times_square_neon",
            name = "Times Square Broadway Neon",
            subtitle = "Midnight Manhattan Cyber Aerosol",
            description = "Futuristic wildstyle on wet asphalt Manhattan alley, reflections of Times Square neon billboards in rain puddles, electric cyan and vivid magenta aerosol glow halo, razor-cut letters.",
            prompt = "Insane futuristic neon wildstyle graffiti on a wet asphalt Manhattan alley wall, reflection of Times Square neon billboards in puddles, electric cyan and vivid magenta aerosol glow halo, sharp razor-cut letters with arrow flourishes and dynamic drip lines, cinematic rainy New York night, photorealistic 8k",
            category = "NYC Street",
            isPro = false,
            accentColor = Color(0xFFFF50B4),
            badge = "FREE",
            defaultText = "BROADWAY"
        ),
        // 5. FREE (Unlocked)
        NanoBananaStyle(
            id = "queensbridge_asphalt",
            name = "Queensbridge Asphalt Gangster",
            subtitle = "Raw Urban Concrete & Barbed Wire",
            description = "Hardcore gritty gangster wildstyle on cracked housing project concrete wall, razor barbed wire accents, oxidized rust orange and metallic gunmetal bevels, aggressive interlocking letters.",
            prompt = "Hardcore gritty old-school Queensbridge street wildstyle graffiti piece on cracked urban concrete wall, metallic chain-link and razor arrow flourishes, oxidized rust orange and metallic gunmetal 3D bevels, aggressive interlocking letterforms, street tag signatures, atmospheric dusk lighting, gritty documentary street art style",
            category = "Gangster Wildstyle",
            isPro = false,
            accentColor = Color(0xFFFF8C28),
            badge = "FREE",
            defaultText = "QUEENS"
        ),
        // 6. LOCKED (VIP) 🔒
        NanoBananaStyle(
            id = "bronx_sedgwick_jam",
            name = "Bronx 1520 B-Boy Park Jam",
            subtitle = "Birth of Hip-Hop Block Party",
            description = "Old school Bronx 1970s block party park jam mural, b-boys popping & locking on cardboard, twin turntables and giant boombox, golden wildstyle interlocking letters, warm street lamp glow.",
            prompt = "Old school Bronx 1970s block party park jam graffiti mural, classic b-boys popping and locking on cardboard boxes, twin turntables and giant ghetto blaster boombox, golden wildstyle interlocking letters, warm street lamp glow, authentic subway era hip hop culture, photorealistic cinematic lighting",
            category = "B-Boy Hip Hop",
            isPro = true,
            accentColor = Color(0xFFFFD166),
            badge = "VIP 🔒",
            defaultText = "SEDGWICK"
        ),
        // 7. LOCKED (VIP) 🔒
        NanoBananaStyle(
            id = "venice_boardwalk_vibe",
            name = "Venice Beach L.A. Boardwalk",
            subtitle = "Sunset Ocean Aerosol Pit",
            description = "Insane colorful wildstyle graffiti on the Venice Beach graffiti pavilion walls, California Pacific ocean sunset, silhouette of palm trees and skateboarders, vibrant turquoise and sunset orange.",
            prompt = "Insane colorful wildstyle graffiti on the famous Venice Beach graffiti pavilion walls, California Pacific ocean sunset, silhouette of palm trees and skateboarders, vibrant turquoise, hot coral, and radiant sunshine yellow aerosol fades, salty sea mist aura, high definition cinematic photography",
            category = "L.A. Vibe",
            isPro = true,
            accentColor = Color(0xFF00DCFF),
            badge = "VIP 🔒",
            defaultText = "VENICE"
        ),
        // 8. LOCKED (VIP) 🔒
        NanoBananaStyle(
            id = "subway_mta_steel",
            name = "MTA Mirrored Steel Wholecar",
            subtitle = "Reflective Chrome Train Yard",
            description = "Legendary end-to-end NYC subway train wholecar burner in the train yard at dusk, liquid mirrored chrome silver letters with royal purple 3D block extrusions, star glints, gritty steel panels.",
            prompt = "Legendary end-to-end NYC subway train wholecar burner in the train yard at dusk, liquid mirrored chrome silver letters with royal purple 3D block extrusions, bright four-point star glints, aerosol overspray cloud, authentic gritty steel subway panels, authentic 80s aerosol king piece",
            category = "NYC Street",
            isPro = true,
            accentColor = Color(0xFFCFD8DC),
            badge = "VIP 🔒",
            defaultText = "MTA84"
        ),
        // 9. LOCKED (VIP) 🔒
        NanoBananaStyle(
            id = "harlem_rooftop_sunset",
            name = "Harlem Rooftop Golden Sunset",
            subtitle = "Skyline Water Tower 3D Wildstyle",
            description = "Wide-angle view of a Harlem NYC rooftop with iconic wooden water tower at golden hour, massive wildstyle 3D graffiti piece across the brick parapet, gleaming gold leaf bevels, distant skyline.",
            prompt = "Dramatic wide-angle view of a Harlem NYC rooftop with iconic wooden water tower at golden hour sunset, massive wildstyle 3D graffiti piece painted across the brick parapet, gleaming gold leaf bevels, Manhattan skyline in the distance, flock of pigeons flying, photorealistic street photography",
            category = "NYC Street",
            isPro = true,
            accentColor = Color(0xFFFF8C28),
            badge = "VIP 🔒",
            defaultText = "HARLEM"
        ),
        // 10. LOCKED (VIP) 🔒
        NanoBananaStyle(
            id = "compton_south_central",
            name = "Compton South Central King",
            subtitle = "Candy Apple Red Lowrider Gangster",
            description = "South Central Compton street corner wildstyle burner, candy apple red metallic letter fill with gold flake trim, lowrider cruising past, sun-baked concrete wall, intense West Coast gangster typography.",
            prompt = "Insane South Central Compton street corner wildstyle graffiti burner, candy apple red metallic letter fill with gold flake trim, lowrider cruising past, sun-baked cracked concrete wall, street graffiti tags, bold West Coast old-school typography, golden California afternoon light, photorealistic",
            category = "L.A. Vibe",
            isPro = true,
            accentColor = Color(0xFFFF2D55),
            badge = "VIP 🔒",
            defaultText = "COMPTON"
        ),
        NanoBananaStyle(
            id = "cyberpunk_wildstyle_warehouse",
            name = "Cyberpunk 3D Wildstyle Warehouse",
            subtitle = "Mechanical Arrows & Chrome Bevels",
            description = "Augmented B-boy in a glowing LED respirator and paint-tank backpack amid razor wildstyle on a midnight brick warehouse.",
            prompt = "Cyberpunk 3D wildstyle graffiti production in a dark midnight brick warehouse, interlocking razor-sharp mechanical arrows, floating chrome 3D extrusions and beveled extensions, augmented B-boy centerpiece wearing a glowing LED respirator and pressurized paint-tank backpack, electric cyan hot magenta acid yellow and liquid silver highlights, cinematic neon atmosphere, ultra-detailed photorealistic aerosol art",
            category = "Cyberpunk",
            isPro = false,
            accentColor = Color(0xFF00DCFF),
            badge = "NEW",
            defaultText = "CYBER"
        ),
        NanoBananaStyle(
            id = "bioluminescent_biomech",
            name = "Bioluminescent Biomech Flora",
            subtitle = "Vines, Cables & Aerosol Phoenix",
            description = "Metallic biomechanical slab letters wrapped in glowing vines beneath an aerosol phoenix exploding from spray cans.",
            prompt = "Bioluminescent biomech and nature-fusion graffiti production, organic vines and Giger-inspired cables wrapping metallic 3D slab letters carved into architecture, giant aerosol phoenix rising from exploding spray cans with glowing spores and mist, emerald green ultraviolet purple molten gold and mossy charcoal palette, high-detail cinematic street art",
            category = "Biomech",
            isPro = false,
            accentColor = Color(0xFF69F0AE),
            badge = "NEW",
            defaultText = "PHOENIX"
        ),
        NanoBananaStyle(
            id = "golden_subway_wholecar",
            name = "Golden-Era Subway Whole-Car",
            subtitle = "1980s NYC Comic Burner",
            description = "Classic top-to-bottom bubble burners with forcefields, stars, comic heroes, halftone dots and speech bubbles.",
            prompt = "Authentic 1980s NYC subway whole-car graffiti production, classic top-to-bottom bubble and semi-wildstyle burners with thick black forcefields, stars and crown shines, vintage comic-book heroes and B-boy characters with Ben-Day halftone dots and speech bubbles, fire-engine red taxi yellow royal blue and crisp white shines, cinematic urban photography",
            category = "NYC Street",
            isPro = false,
            accentColor = Color(0xFFFFD166),
            badge = "NEW",
            defaultText = "WHOLECAR"
        ),
        NanoBananaStyle(
            id = "cosmic_portal_trompe_loeil",
            name = "Cosmic Portal Trompe-l'œil",
            subtitle = "Anamorphic Calligraffiti Vortex",
            description = "Ribbon letters and 3D shards suspended in a shattered concrete corner with spray-can planets and light trails.",
            prompt = "Anamorphic 3D cosmic portal graffiti trompe-l'oeil, ribbon-like calligraffiti and floating shards suspended inside a faux-shattered concrete corner wall, cosmic vortex of ringed spray-can planets, concrete rubble and light trails spilling onto pavement, deep nebula indigo solar orange teal and architectural concrete shadows, realistic photorealistic mural",
            category = "3D Portal",
            isPro = false,
            accentColor = Color(0xFFB388FF),
            badge = "NEW",
            defaultText = "PORTAL"
        ),
        NanoBananaStyle(
            id = "alchemist_lab_burner",
            name = "The Alchemist's Lab",
            subtitle = "Glass Beakers & Copper Pipes",
            description = "Bubbling potion letters connected by copper tubes to a mad scientist mixing explosive paint colors.",
            prompt = "Wildstyle graffiti letters formed from bubbling glass laboratory beakers, brass and copper pipes and glowing alchemist potions, connected tubes lead to a mad scientist character mixing paint colors, neon laboratory highlights and dark industrial background, detailed aerosol mural",
            category = "Production",
            isPro = true,
            accentColor = Color(0xFF6FFFD2),
            badge = "VIP 🔒",
            defaultText = "ELIXIR"
        ),
        NanoBananaStyle(
            id = "mech_hangar_burner",
            name = "Subterranean Mech-Hangar",
            subtitle = "Blast Doors & Rusted Mecha",
            description = "Trompe-l'œil steel blast doors reveal a giant rusted mecha tagging its own armor.",
            prompt = "Subterranean mech-hangar mural trompe-l'oeil, steel blast doors sliding open into a dark hangar revealing a giant rusted mecha robot tagging its own armor, interlocking industrial 3D letters with rivets and hazard lights, cinematic volumetric smoke and orange welding sparks",
            category = "Production",
            isPro = true,
            accentColor = Color(0xFFFF7043),
            badge = "VIP 🔒",
            defaultText = "MECH"
        ),
        NanoBananaStyle(
            id = "chrome_lava_burner",
            name = "Liquid Chrome & Lava",
            subtitle = "Silver Letters, Magma Melt",
            description = "Hyper-reflective chrome letters melt into a glowing river of lava with high-contrast skinny-cap flares.",
            prompt = "Liquid chrome and lava graffiti mural, hyper-reflective liquid silver 3D letters melting into a river of glowing magma across cracked obsidian at the wall base, high-contrast skinny-cap flares, ember sparks and deep black reflections, photorealistic aerosol production",
            category = "Production",
            isPro = true,
            accentColor = Color(0xFFFFB300),
            badge = "VIP 🔒",
            defaultText = "MOLTEN"
        ),
        NanoBananaStyle(
            id = "origami_ukiyo_wave",
            name = "Origami Ukiyo-e Wave",
            subtitle = "Folded Letters Meet Great Wave",
            description = "Folded paper-craft letters crash through a Hokusai-style tidal wave made of aerosol splatters.",
            prompt = "Origami and Ukiyo-e graffiti production, folded paper-craft 3D block letters crashing through a Hokusai-inspired great wave made from aerosol splatters, Japanese woodblock motifs and indigo foam, composition like a traditional print with modern spray-paint texture",
            category = "Production",
            isPro = true,
            accentColor = Color(0xFF29B6F6),
            badge = "VIP 🔒",
            defaultText = "WAVE"
        ),
        NanoBananaStyle(
            id = "boombox_anatomy_burner",
            name = "Cassette Tape Boombox Anatomy",
            subtitle = "Exploded Diagram to Wildstyle",
            description = "Vintage boombox components and unspooling magnetic tape form continuous cursive lettering.",
            prompt = "1980s boombox exploded-view graffiti diagram, speakers switches cassette deck and wiring separated on an architectural wall, magnetic tape unspools across the surface to form continuous cursive wildstyle lettering, faded sticker labels and blue-cyan hot-magenta palette, retro technical poster aesthetic",
            category = "Retro",
            isPro = true,
            accentColor = Color(0xFFFF4081),
            badge = "VIP 🔒",
            defaultText = "CASSETTE"
        ),
        NanoBananaStyle(
            id = "stained_glass_cathedral",
            name = "Stained-Glass Street Cathedral",
            subtitle = "Blackletter Calligraffiti Windows",
            description = "Gothic lettering framed like illuminated stained glass beneath dramatic painted sunbeams.",
            prompt = "Stained-glass cathedral of the streets graffiti mural, Gothic blackletter calligraffiti framed as illuminated stained-glass windows, jeweled reds blues emerald gold and violet, dramatic painted sunbeams diagonally across the wall, ornate stone tracery and aerosol glow",
            category = "Production",
            isPro = true,
            accentColor = Color(0xFFD4AF37),
            badge = "VIP 🔒",
            defaultText = "SANCTUM"
        ),
        NanoBananaStyle(
            id = "abyssal_bioluminescence",
            name = "Deep-Sea Abyssal Burner",
            subtitle = "Jellyfish, Anglerfish & Tentacles",
            description = "Translucent deep-sea creatures weave through glowing neon-outlined letters in a navy abyss.",
            prompt = "Deep-sea abyssal bioluminescent graffiti production, dark navy underwater wall background, translucent jellyfish anglerfish and long tentacles weaving through glowing neon-outlined letters, cyan ultraviolet lime photophores, water caustics and suspended particulate, highly detailed mural",
            category = "Biomech",
            isPro = true,
            accentColor = Color(0xFF40C4FF),
            badge = "VIP 🔒",
            defaultText = "ABYSS"
        ),
        NanoBananaStyle(
            id = "xray_anatomy_burner",
            name = "X-Ray Anatomy Burner",
            subtitle = "Sweeping Searchlight Skeletons",
            description = "A searchlight beam reveals glowing skeletal anatomy wherever it sweeps across letters and characters.",
            prompt = "X-ray anatomy graffiti production, letters and characters painted normally but a moving searchlight beam reveals glowing skeletal bones underneath wherever it passes, cyan X-ray bloom, black negative space and metallic scan lines, dramatic high-detail street mural",
            category = "Production",
            isPro = true,
            accentColor = Color(0xFF80FFFF),
            badge = "VIP 🔒",
            defaultText = "XRAY"
        ),
        NanoBananaStyle(
            id = "steampunk_clockwork_foundry",
            name = "Steampunk Clockwork Foundry",
            subtitle = "Brass Gears & Pressure Gauges",
            description = "Interlocking gears, gauges and rivets lock the letters together beneath thick aerosol smoke.",
            prompt = "Steampunk clockwork foundry graffiti burner, brass gears pressure gauges steam vents and rivets mechanically locking the letters together, thick white aerosol smoke rising to the roofline, copper oxidization and warm workshop lantern light, industrial 3D lettering",
            category = "Production",
            isPro = true,
            accentColor = Color(0xFFD7A84B),
            badge = "VIP 🔒",
            defaultText = "CLOCKWORK"
        ),
        NanoBananaStyle(
            id = "cosmic_calligraffiti_mandala",
            name = "Cosmic Calligraffiti Mandala",
            subtitle = "Sacred Sunburst Letter Layers",
            description = "Concentric calligraphic circles radiate from the wall center around photorealistic hands holding fat-caps.",
            prompt = "Cosmic calligraffiti mandala graffiti production, concentric circular calligraphy and sacred geometry sun layers radiating from the wall center, photorealistic hands holding aerosol fat-cap cans, nebula gradients gold cyan ultraviolet and cosmic star haze, symmetrical 8K mural",
            category = "3D Portal",
            isPro = true,
            accentColor = Color(0xFFFFD740),
            badge = "VIP 🔒",
            defaultText = "MANDALA"
        )
    )
}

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
