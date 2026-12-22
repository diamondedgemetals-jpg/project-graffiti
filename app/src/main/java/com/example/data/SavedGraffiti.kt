package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.model.BrushType
import com.example.model.CanvasItemType
import com.example.model.DrawPoint
import com.example.model.DraggableCanvasItem
import com.example.model.DripDrop
import com.example.model.EffectStamp
import com.example.model.ExtrusionDirection
import com.example.model.FreehandStroke
import com.example.model.Tag3dFillMode
import com.example.model.GraffitiConfig
import com.example.model.GraffitiFontStyle
import com.example.model.MascotCharacter
import com.example.model.MascotPosition
import com.example.model.StreetStencil
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

@Entity(tableName = "saved_graffiti")
data class SavedGraffiti(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val title: String,
    val text: String,
    val fillColorIndex: Int,
    val isGradient: Boolean,
    val gradientColorIndex: Int,
    val outlineColorIndex: Int,
    val wallIndex: Int,
    val lean: Boolean,
    val splats: Boolean,
    val drips: Boolean,
    val highlights: Boolean,
    val fontStyleName: String,
    val outlineThickness: Float,
    val shadowDepth: Float,
    val splatSeed: Int,
    val splatDensity: Int,
    val createdAt: Long = System.currentTimeMillis(),
    val extraConfigJson: String = ""
) {
    fun extractAiImageFileName(): String? {
        if (extraConfigJson.isBlank()) return null
        return try {
            val raw = JSONObject(extraConfigJson).optString(EXTRA_KEY_AI_IMAGE_FILE_NAME).trim()
            if (raw.isBlank()) return null
            val safe = File(raw).name
            if (safe.isBlank() || safe == "." || safe == "..") null else safe
        } catch (_: Exception) {
            null
        }
    }

    fun toConfig(): GraffitiConfig {
        val style = GraffitiFontStyle.fromNameOrDefault(fontStyleName)
        val base = GraffitiConfig(
            text = text,
            fillColorIndex = fillColorIndex,
            isGradient = isGradient,
            gradientColorIndex = gradientColorIndex,
            outlineColorIndex = outlineColorIndex,
            wallIndex = wallIndex,
            lean = lean,
            splats = splats,
            drips = drips,
            highlights = highlights,
            fontStyle = style,
            outlineThickness = outlineThickness,
            shadowDepth = shadowDepth,
            splatSeed = splatSeed,
            splatDensity = splatDensity
        )
        if (extraConfigJson.isBlank()) return base

        return try {
            val json = JSONObject(extraConfigJson)
            val mascot = json.optString("mascot").takeIf { it.isNotBlank() }?.let { name ->
                MascotCharacter.values().firstOrNull { it.name == name }
            } ?: base.mascot
            val mascotPosition = json.optString("mascotPosition").takeIf { it.isNotBlank() }?.let { name ->
                MascotPosition.values().firstOrNull { it.name == name }
            } ?: base.mascotPosition
            val masterStyleId = json.optString("masterStyleId").takeIf { it.isNotBlank() } ?: base.masterStyleId
            val isVerticalLayout = if (json.has("isVerticalLayout")) json.optBoolean("isVerticalLayout", base.isVerticalLayout) else base.isVerticalLayout

            val letterNormX = json.optFiniteFloat("letterNormX", base.letterNormX).coerceIn(0.05f, 0.95f)
            val letterNormY = json.optFiniteFloat("letterNormY", base.letterNormY).coerceIn(0.10f, 0.90f)
            val mascotNormX = if (json.has("mascotNormX") && !json.isNull("mascotNormX")) {
                json.optDouble("mascotNormX").toFloat().takeIf { it.isFinite() }?.coerceIn(0.05f, 0.95f)
            } else null
            val mascotNormY = if (json.has("mascotNormY") && !json.isNull("mascotNormY")) {
                json.optDouble("mascotNormY").toFloat().takeIf { it.isFinite() }?.coerceIn(0.08f, 0.92f)
            } else null

            val letterScale = json.optFiniteFloat("letterScale", base.letterScale).coerceIn(0.4f, 2.5f)
            val mascotScale = json.optFiniteFloat("mascotScale", base.mascotScale).coerceIn(0.4f, 2.5f)

            val customItems = mutableListOf<DraggableCanvasItem>()
            val itemsArr = json.optJSONArray("customItems")
            if (itemsArr != null) {
                for (i in 0 until itemsArr.length()) {
                    runCatching {
                        val obj = itemsArr.getJSONObject(i)
                        val type = CanvasItemType.values().firstOrNull { it.name == obj.optString("type") }
                            ?: return@runCatching
                        val idVal = obj.optString("id").ifBlank { "item_$i" }
                        val normX = obj.optFiniteFloat("normX", 0.5f).coerceIn(0.05f, 0.95f)
                        val normY = obj.optFiniteFloat("normY", 0.5f).coerceIn(0.05f, 0.95f)
                        val scale = obj.optFiniteFloat("scale", 1f).coerceIn(0.4f, 3.0f)
                        val colorArgb = obj.optInt("colorArgb", 0xFFFFDC00.toInt())
                        val stencil = obj.optString("stencil").takeIf { it.isNotBlank() }?.let { sName ->
                            StreetStencil.values().firstOrNull { it.name == sName }
                        }
                        val itemMascot = obj.optString("mascot").takeIf { it.isNotBlank() }?.let { mName ->
                            MascotCharacter.values().firstOrNull { it.name == mName }
                        }
                        val tagText = obj.optString("tagText", "")
                        val fontStyle = obj.optString("fontStyle").takeIf { it.isNotBlank() }?.let { fName ->
                            GraffitiFontStyle.values().firstOrNull { it.name == fName }
                        } ?: GraffitiFontStyle.URBAN_JUNGLE
                        val customCharId = obj.optString("customCharacterId").takeIf { it.isNotBlank() }
                        customItems.add(
                            DraggableCanvasItem(
                                id = idVal,
                                type = type,
                                normX = normX,
                                normY = normY,
                                scale = scale,
                                colorArgb = colorArgb,
                                stencil = stencil,
                                mascot = itemMascot,
                                tagText = tagText,
                                fontStyle = fontStyle,
                                customCharacterId = customCharId
                            )
                        )
                    }
                }
            }

            val freehandStrokes = mutableListOf<FreehandStroke>()
            val strokesArr = json.optJSONArray("freehandStrokes")
            if (strokesArr != null) {
                for (i in 0 until strokesArr.length()) {
                    runCatching {
                        val obj = strokesArr.getJSONObject(i)
                        val brushType = BrushType.values().firstOrNull { it.name == obj.optString("brushType") }
                            ?: BrushType.SPRAY
                        val color = obj.optInt("color", 0xFFFFFFFF.toInt())
                        val strokeWidth = obj.optFiniteFloat("strokeWidth", 24f).coerceIn(2f, 120f)

                        val pts = mutableListOf<DrawPoint>()
                        val ptsArr = obj.optJSONArray("points")
                        if (ptsArr != null) {
                            for (pIdx in 0 until ptsArr.length()) {
                                val pObj = ptsArr.optJSONObject(pIdx) ?: continue
                                val px = pObj.optFiniteFloat("x", Float.NaN)
                                val py = pObj.optFiniteFloat("y", Float.NaN)
                                if (px.isFinite() && py.isFinite()) {
                                    pts.add(DrawPoint(px, py))
                                }
                            }
                        }

                        val dripsList = mutableListOf<DripDrop>()
                        val dripsArr = obj.optJSONArray("drips")
                        if (dripsArr != null) {
                            for (dIdx in 0 until dripsArr.length()) {
                                val dObj = dripsArr.optJSONObject(dIdx) ?: continue
                                val sx = dObj.optFiniteFloat("startX", Float.NaN)
                                val sy = dObj.optFiniteFloat("startY", Float.NaN)
                                val len = dObj.optFiniteFloat("length", 20f)
                                val tip = dObj.optFiniteFloat("tipRadius", 4f)
                                val dColor = dObj.optInt("color", color)
                                val topHalf = dObj.optFiniteFloat("topHalfWidth", tip * 1.1f)
                                if (sx.isFinite() && sy.isFinite()) {
                                    dripsList.add(DripDrop(sx, sy, len, tip, dColor, topHalf))
                                }
                            }
                        }

                        val sStencil = obj.optString("stencil").takeIf { it.isNotBlank() }?.let { sName ->
                            StreetStencil.values().firstOrNull { it.name == sName }
                        }
                        val sMascot = obj.optString("mascot").takeIf { it.isNotBlank() }?.let { mName ->
                            MascotCharacter.values().firstOrNull { it.name == mName }
                        }
                        val sTagText = obj.optString("tagText").takeIf { it.isNotBlank() }
                        val sEffectStamp = obj.optString("effectStamp").takeIf { it.isNotBlank() }?.let { eName ->
                            EffectStamp.values().firstOrNull { it.name == eName }
                        }
                        val sStampSize = if (obj.has("stampSize") && !obj.isNull("stampSize")) {
                            obj.optFiniteFloat("stampSize", Float.NaN).takeIf { it.isFinite() && it > 0f }
                        } else null
                        val sEffectSeed = obj.optLong("effectSeed", 0L)
                        val sDepth3d = obj.optInt("depth3d", 18).coerceIn(0, 40)
                        val sDirection3d = obj.optString("direction3d").takeIf { it.isNotBlank() }?.let { dirName ->
                            ExtrusionDirection.values().firstOrNull { it.name == dirName }
                        } ?: ExtrusionDirection.DOWN_RIGHT
                        val sOutlineColor3d = obj.optInt("outlineColor3d", 0xFF000000.toInt())
                        val sShadowColor3d = obj.optInt("shadowColor3d", 0xFF000000.toInt())
                        val sFillMode3d = obj.optString("fillMode3d").takeIf { it.isNotBlank() }?.let { fmName ->
                            Tag3dFillMode.values().firstOrNull { it.name == fmName }
                        } ?: Tag3dFillMode.SOLID
                        val sGradientColor3d = obj.optInt("gradientColor3d", 0xFF00DCFF.toInt())

                        if (pts.isNotEmpty() || dripsList.isNotEmpty() || sStencil != null || sMascot != null || sTagText != null || sEffectStamp != null) {
                            freehandStrokes.add(
                                FreehandStroke(
                                    brushType = brushType,
                                    color = color,
                                    strokeWidth = strokeWidth,
                                    points = pts,
                                    drips = dripsList,
                                    stencil = sStencil,
                                    mascot = sMascot,
                                    tagText = sTagText,
                                    effectStamp = sEffectStamp,
                                    stampSize = sStampSize,
                                    effectSeed = sEffectSeed,
                                    depth3d = sDepth3d,
                                    direction3d = sDirection3d,
                                    outlineColor3d = sOutlineColor3d,
                                    shadowColor3d = sShadowColor3d,
                                    fillMode3d = sFillMode3d,
                                    gradientColor3d = sGradientColor3d
                                )
                            )
                        }
                    }
                }
            }

            base.copy(
                mascot = mascot,
                mascotPosition = mascotPosition,
                masterStyleId = masterStyleId,
                isVerticalLayout = isVerticalLayout,
                letterNormX = letterNormX,
                letterNormY = letterNormY,
                mascotNormX = mascotNormX,
                mascotNormY = mascotNormY,
                letterScale = letterScale,
                mascotScale = mascotScale,
                customItems = customItems,
                freehandStrokes = freehandStrokes
            )
        } catch (_: Exception) {
            base
        }
    }

    companion object {
        const val FONT_STYLE_NANO_BANANA_AI = "NANO_BANANA_AI"
        const val EXTRA_KEY_AI_IMAGE_FILE_NAME = "aiImageFileName"

        private fun JSONObject.optFiniteFloat(key: String, fallback: Float): Float {
            if (!has(key) || isNull(key)) return fallback
            val value = optDouble(key, fallback.toDouble()).toFloat()
            return if (value.isFinite()) value else fallback
        }

        private fun serializeExtraConfig(config: GraffitiConfig): String {
            return try {
                JSONObject().apply {
                    put("mascot", config.mascot.name)
                    put("mascotPosition", config.mascotPosition.name)
                    put("masterStyleId", config.masterStyleId)
                    put("isVerticalLayout", config.isVerticalLayout)
                    config.letterNormX.takeIf { it.isFinite() }?.let { put("letterNormX", it.toDouble()) }
                    config.letterNormY.takeIf { it.isFinite() }?.let { put("letterNormY", it.toDouble()) }
                    config.mascotNormX?.takeIf { it.isFinite() }?.let { put("mascotNormX", it.toDouble()) }
                    config.mascotNormY?.takeIf { it.isFinite() }?.let { put("mascotNormY", it.toDouble()) }
                    config.letterScale.takeIf { it.isFinite() }?.let { put("letterScale", it.toDouble()) }
                    config.mascotScale.takeIf { it.isFinite() }?.let { put("mascotScale", it.toDouble()) }

                    if (config.customItems.isNotEmpty()) {
                        put("customItems", JSONArray().apply {
                            for (item in config.customItems) {
                                put(JSONObject().apply {
                                    put("id", item.id)
                                    put("type", item.type.name)
                                    item.normX.takeIf { it.isFinite() }?.let { put("normX", it.toDouble()) }
                                    item.normY.takeIf { it.isFinite() }?.let { put("normY", it.toDouble()) }
                                    item.scale.takeIf { it.isFinite() }?.let { put("scale", it.toDouble()) }
                                    put("colorArgb", item.colorArgb)
                                    item.stencil?.let { put("stencil", it.name) }
                                    item.mascot?.let { put("mascot", it.name) }
                                    if (item.tagText.isNotEmpty()) put("tagText", item.tagText)
                                    put("fontStyle", item.fontStyle.name)
                                    item.customCharacterId?.takeIf { it.isNotBlank() }?.let { put("customCharacterId", it) }
                                })
                            }
                        })
                    }

                    if (config.freehandStrokes.isNotEmpty()) {
                        put("freehandStrokes", JSONArray().apply {
                            for (stroke in config.freehandStrokes) {
                                put(JSONObject().apply {
                                    put("brushType", stroke.brushType.name)
                                    put("color", stroke.color)
                                    stroke.strokeWidth.takeIf { it.isFinite() }?.let { put("strokeWidth", it.toDouble()) }
                                    put("points", JSONArray().apply {
                                        for (pt in stroke.points) {
                                            if (pt.x.isFinite() && pt.y.isFinite()) {
                                                put(JSONObject().apply {
                                                    put("x", pt.x.toDouble())
                                                    put("y", pt.y.toDouble())
                                                })
                                            }
                                        }
                                    })
                                    if (stroke.drips.isNotEmpty()) {
                                        put("drips", JSONArray().apply {
                                            for (d in stroke.drips) {
                                                if (d.startX.isFinite() && d.startY.isFinite() && d.length.isFinite() && d.tipRadius.isFinite()) {
                                                    put(JSONObject().apply {
                                                        put("startX", d.startX.toDouble())
                                                        put("startY", d.startY.toDouble())
                                                        put("length", d.length.toDouble())
                                                        put("tipRadius", d.tipRadius.toDouble())
                                                        put("color", d.color)
                                                        if (d.topHalfWidth.isFinite()) put("topHalfWidth", d.topHalfWidth.toDouble())
                                                    })
                                                }
                                            }
                                        })
                                    }
                                    stroke.stencil?.let { put("stencil", it.name) }
                                    stroke.mascot?.let { put("mascot", it.name) }
                                    stroke.tagText?.takeIf { it.isNotBlank() }?.let { put("tagText", it) }
                                    stroke.effectStamp?.let { put("effectStamp", it.name) }
                                    stroke.stampSize?.takeIf { it.isFinite() }?.let { put("stampSize", it.toDouble()) }
                                    if (stroke.effectSeed != 0L) put("effectSeed", stroke.effectSeed)
                                    if (stroke.brushType == BrushType.TAG_3D) {
                                        put("depth3d", stroke.depth3d)
                                        put("direction3d", stroke.direction3d.name)
                                        put("outlineColor3d", stroke.outlineColor3d)
                                        put("shadowColor3d", stroke.shadowColor3d)
                                        put("fillMode3d", stroke.fillMode3d.name)
                                        put("gradientColor3d", stroke.gradientColor3d)
                                    }
                                })
                            }
                        })
                    }
                }.toString()
            } catch (_: Exception) {
                ""
            }
        }

        fun fromConfig(title: String, config: GraffitiConfig): SavedGraffiti {
            return SavedGraffiti(
                title = title,
                text = config.text,
                fillColorIndex = config.fillColorIndex,
                isGradient = config.isGradient,
                gradientColorIndex = config.gradientColorIndex,
                outlineColorIndex = config.outlineColorIndex,
                wallIndex = config.wallIndex,
                lean = config.lean,
                splats = config.splats,
                drips = config.drips,
                highlights = config.highlights,
                fontStyleName = config.fontStyle.name,
                outlineThickness = config.outlineThickness,
                shadowDepth = config.shadowDepth,
                splatSeed = config.splatSeed,
                splatDensity = config.splatDensity,
                extraConfigJson = serializeExtraConfig(config)
            )
        }

        fun forNanoBananaAi(
            title: String,
            prompt: String,
            imageFileName: String,
            wallIndex: Int = 0
        ): SavedGraffiti {
            val safeFileName = File(imageFileName).name
            val cleanTitle = title.trim().ifBlank { "Nano Banana AI Art" }.take(60)
            val cleanText = prompt.trim().ifBlank { cleanTitle }.take(60)
            val extraJson = JSONObject().apply {
                put(EXTRA_KEY_AI_IMAGE_FILE_NAME, safeFileName)
            }.toString()
            return SavedGraffiti(
                title = cleanTitle,
                text = cleanText,
                fillColorIndex = 2,
                isGradient = true,
                gradientColorIndex = 0,
                outlineColorIndex = 1,
                wallIndex = wallIndex,
                lean = false,
                splats = false,
                drips = false,
                highlights = false,
                fontStyleName = FONT_STYLE_NANO_BANANA_AI,
                outlineThickness = 14f,
                shadowDepth = 16f,
                splatSeed = 42,
                splatDensity = 12,
                extraConfigJson = extraJson
            )
        }
    }
}
