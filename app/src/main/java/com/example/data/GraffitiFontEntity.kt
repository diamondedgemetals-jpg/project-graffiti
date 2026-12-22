package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.model.GraffitiConfig
import com.example.model.GraffitiFontStyle

@Entity(tableName = "graffiti_fonts")
data class GraffitiFontEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val fontKey: String,
    val displayName: String,
    val styleCategory: String,
    val description: String,
    val baseFontStyleName: String,
    val defaultFillIndex: Int,
    val defaultGradientIndex: Int,
    val defaultOutlineIndex: Int,
    val defaultLean: Boolean,
    val defaultDrips: Boolean,
    val fontSkew: Float = -0.22f,
    val outlineThickness: Float = 14f,
    val shadowDepth: Float = 16f,
    val isPro: Boolean = false,
    val isFavorite: Boolean = false,
    val isSelected: Boolean = false,
    val isCustomUserFont: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
) {
    val resolvedFontStyle: GraffitiFontStyle
        get() = GraffitiFontStyle.fromNameOrDefault(baseFontStyleName)

    fun applyToConfig(currentConfig: GraffitiConfig): GraffitiConfig {
        return currentConfig.copy(
            fontStyle = resolvedFontStyle,
            fillColorIndex = defaultFillIndex,
            isGradient = true,
            gradientColorIndex = defaultGradientIndex,
            outlineColorIndex = defaultOutlineIndex,
            lean = defaultLean,
            drips = defaultDrips,
            outlineThickness = outlineThickness,
            shadowDepth = shadowDepth
        )
    }
}
