package com.example.engine

import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.provider.MediaStore
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.model.CanvasItemType
import com.example.model.GraffitiConfig
import com.example.model.GraffitiFontStyle
import com.example.model.GraffitiPalettes
import com.example.model.MascotCharacter
import com.example.model.MascotPosition
import com.example.model.WallType
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.Random
import java.util.UUID
import kotlin.math.cos
import kotlin.math.sin

enum class StickerFormat(
    val id: String,
    val displayName: String,
    val specLabel: String,
    val width: Int,
    val height: Int
) {
    CLEAR_VINYL(
        id = "clear_vinyl",
        displayName = "Clear Sticker",
        specLabel = "100% transparent clear-vinyl print film • 1440×1080 PNG",
        width = 1440,
        height = 1080
    ),
    DIE_CUT_VINYL(
        id = "die_cut",
        displayName = "Die-Cut Vinyl",
        specLabel = "White die-cut contour border • 1440×1080 PNG",
        width = 1440,
        height = 1080
    ),
    HOLOGRAPHIC_FOIL(
        id = "holo_foil",
        displayName = "Holo Foil",
        specLabel = "Iridescent rainbow foil edge • 1440×1080 PNG",
        width = 1440,
        height = 1080
    ),
    HELLO_MY_NAME_IS(
        id = "hello_badge",
        displayName = "Hello My Name Is",
        specLabel = "Classic red & white slap badge • 1440×1080 PNG",
        width = 1440,
        height = 1080
    ),
    CIRCLE_BADGE(
        id = "circle_badge",
        displayName = "Round Medallion",
        specLabel = "Circular street badge cut • 1200×1200 PNG",
        width = 1200,
        height = 1200
    ),
    BUMPER_SLAP(
        id = "bumper_slap",
        displayName = "Bumper Slap",
        specLabel = "Wide 3:1 skate & bumper slap • 1800×600 PNG",
        width = 1800,
        height = 600
    ),
    THERMAL_LABEL(
        id = "thermal_label",
        displayName = "Thermal Label",
        specLabel = "Postal 228 street thermal roll • 1200×900 PNG",
        width = 1200,
        height = 900
    )
}

enum class StickerSheetLayout(
    val count: Int,
    val cols: Int,
    val rows: Int,
    val label: String
) {
    UP_1(1, 1, 1, "1-Up"),
    UP_2(2, 1, 2, "2-Up"),
    UP_3(3, 1, 3, "3-Up"),
    UP_4(4, 2, 2, "4-Up"),
    UP_5(5, 3, 2, "5-Up"),
    UP_6(6, 2, 3, "6-Up"),
    UP_8(8, 2, 4, "8-Up"),
    UP_12(12, 3, 4, "12-Up")
}

object GraffitiRenderer {

    internal fun computeCenterCropSrcRect(srcW: Int, srcH: Int, dstW: Float, dstH: Float): Rect {
        if (srcW <= 0 || srcH <= 0 || dstW <= 0f || dstH <= 0f) {
            return Rect(0, 0, srcW.coerceAtLeast(0), srcH.coerceAtLeast(0))
        }
        val srcAspect = srcW.toFloat() / srcH.toFloat()
        val dstAspect = dstW / dstH
        return if (srcAspect > dstAspect) {
            val cropW = (srcH * dstAspect).toInt().coerceIn(1, srcW)
            val left = (srcW - cropW) / 2
            Rect(left, 0, left + cropW, srcH)
        } else {
            val cropH = (srcW / dstAspect).toInt().coerceIn(1, srcH)
            val top = (srcH - cropH) / 2
            Rect(0, top, srcW, top + cropH)
        }
    }

    var customBackgroundBitmap: Bitmap? = null
    private val typefaceCache = mutableMapOf<Int, Typeface>()

    fun getTypeface(context: Context?, fontResId: Int): Typeface {
        if (context == null) return Typeface.DEFAULT_BOLD
        return typefaceCache.getOrPut(fontResId) {
            try {
                ResourcesCompat.getFont(context, fontResId) ?: Typeface.DEFAULT_BOLD
            } catch (_: Exception) {
                Typeface.DEFAULT_BOLD
            }
        }
    }

    /**
     * Draws the complete graffiti artwork onto the provided Canvas.
     */
    fun drawGraffiti(
        canvas: Canvas,
        width: Int,
        height: Int,
        config: GraffitiConfig,
        isPreview: Boolean = false,
        context: Context? = null
    ) {
        if (width <= 0 || height <= 0) return

        val vw = width.toFloat()
        val vh = height.toFloat()

        // 1. Draw Wall / Background
        drawWall(canvas, vw, vh, config, isPreview, context)

        val cleanText = if (config.text.trim().isEmpty()) "GRAFFITI" else config.text.trim().uppercase()

        // 2. Splatters (spray paint droplets & satellites)
        if (config.splats) {
            drawSplatters(canvas, vw, vh, cleanText, config)
        }

        val loadedTypeface = getTypeface(context, config.fontStyle.fontResId)

        // Setup text paint for measurement with loaded graffiti typeface
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = loadedTypeface
            isFakeBoldText = true
            textSkewX = if (config.lean) config.fontStyle.fontSkew else 0f
        }

        // Calculate text size to fit viewport nicely (preserving letterScale)
        val safeLetterScale = config.letterScale.coerceIn(0.4f, 2.5f)
        var textSize = minOf(vw, vh) * 0.32f * safeLetterScale
        textPaint.textSize = textSize

        // Adjust text size to fit within 88% width (scaled so letterScale > 1f is not shrunk back down)
        val maxWidth = vw * 0.88f * safeLetterScale.coerceAtLeast(1f)
        while (textPaint.measureText(cleanText) > maxWidth && textSize > 18f) {
            textSize *= 0.93f
            textPaint.textSize = textSize
        }

        // Vertical and horizontal positioning (supports user drag customization via letterNormX / letterNormY)
        val textWidth = textPaint.measureText(cleanText)
        val textBounds = Rect()
        textPaint.getTextBounds(cleanText, 0, cleanText.length, textBounds)
        val textHeight = textBounds.height().toFloat()

        val letterCenterX = vw * config.letterNormX.coerceIn(0.05f, 0.95f)
        val letterCenterY = vh * config.letterNormY.coerceIn(0.10f, 0.90f)
        val textX = letterCenterX - textWidth / 2f
        val textY = letterCenterY + textHeight / 2.2f

        val fillColor = GraffitiPalettes.FILLS.getOrElse(config.fillColorIndex) { GraffitiPalettes.FILLS[0] }.argb
        val gradientEndColor = GraffitiPalettes.FILLS.getOrElse(config.gradientColorIndex) { GraffitiPalettes.FILLS[0] }.argb
        val outlineColor = GraffitiPalettes.OUTLINES.getOrElse(config.outlineColorIndex) { GraffitiPalettes.OUTLINES[0] }.argb

        // 3. 3D Block Extrusion / Deep Shadow
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = textPaint.typeface
            isFakeBoldText = textPaint.isFakeBoldText
            textSkewX = textPaint.textSkewX
            this.textSize = textPaint.textSize
            style = Paint.Style.FILL_AND_STROKE
            strokeWidth = config.outlineThickness * 0.4f
            color = AndroidColor.BLACK
            alpha = 180
        }

        // Draw isometric 3D block extrusion
        val steps = (config.shadowDepth).toInt().coerceIn(2, 28)
        val stepX = (config.shadowDepth / steps) * 0.85f
        val stepY = (config.shadowDepth / steps) * 1.1f

        for (i in steps downTo 1) {
            val offsetX = textX + i * stepX
            val offsetY = textY + i * stepY
            // Darker at back, slightly colored block near front
            shadowPaint.color = if (i > steps / 2) AndroidColor.BLACK else AndroidColor.rgb(20, 20, 30)
            shadowPaint.alpha = (140 + (steps - i) * 3).coerceIn(120, 255)
            canvas.drawText(cleanText, offsetX, offsetY, shadowPaint)
        }

        // 4. Paint Drips (authentic spray paint drips running down from letters)
        if (config.drips) {
            drawDrips(canvas, textX, textY, textWidth, textHeight, textSize, cleanText, config, gradientEndColor)
        }

        // 5. Thick Bubble Outline
        val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = textPaint.typeface
            isFakeBoldText = textPaint.isFakeBoldText
            textSkewX = textPaint.textSkewX
            this.textSize = textPaint.textSize
            style = Paint.Style.STROKE
            strokeWidth = config.outlineThickness.coerceAtLeast(4f)
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
            color = outlineColor
        }
        canvas.drawText(cleanText, textX, textY, outlinePaint)

        // 6. Letter Fill (Solid or Vibrant Vertical Gradient Fade)
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = textPaint.typeface
            isFakeBoldText = textPaint.isFakeBoldText
            textSkewX = textPaint.textSkewX
            this.textSize = textPaint.textSize
            style = Paint.Style.FILL
            if (config.isGradient) {
                shader = LinearGradient(
                    textX, textY - textHeight,
                    textX, textY,
                    fillColor, gradientEndColor,
                    Shader.TileMode.CLAMP
                )
            } else {
                color = fillColor
            }
        }
        canvas.drawText(cleanText, textX, textY, fillPaint)

        // 7. Highlights & Sparkles (Glossy 3D shine and star sparkles)
        if (config.highlights) {
            drawHighlights(canvas, textX, textY, textWidth, textHeight, textSize, cleanText, textPaint)
        }

        // 8. Style-Specific Special Effects from Reference Image
        drawSpecialStyleEffects(canvas, textX, textY, textWidth, textHeight, textSize, cleanText, config, textPaint)

        // 9. Companion Mascot Character Sticker (supports custom drag position via mascotNormX / mascotNormY and mascotScale)
        if (config.mascot != MascotCharacter.NONE) {
            val safeMascotScale = config.mascotScale.coerceIn(0.4f, 2.5f)
            val mx = config.mascotNormX
            val my = config.mascotNormY
            if (mx != null && my != null) {
                val mascotSize = minOf(vw, vh) * 0.38f * safeMascotScale
                MascotRenderer.drawMascotAt(
                    canvas = canvas,
                    mascot = config.mascot,
                    centerX = (vw * mx).coerceIn(20f, vw - 20f),
                    centerY = (vh * my).coerceIn(20f, vh - 20f),
                    size = mascotSize
                )
            } else {
                val baseMascotSize = minOf(vw, vh) * 0.38f
                val half = baseMascotSize / 2f
                val cx: Float
                val cy: Float
                if (config.isVerticalLayout) {
                    cx = (textX + textWidth + half * 0.7f).coerceAtMost(vw - half * 0.9f)
                    cy = vh * 0.52f
                } else {
                    when (config.mascotPosition) {
                        MascotPosition.RIGHT -> {
                            cx = (textX + textWidth - half * 0.2f).coerceIn(half * 1.1f, vw - half * 0.85f)
                            cy = (textY - textHeight * 0.35f).coerceIn(half * 0.9f, vh - half * 0.9f)
                        }
                        MascotPosition.LEFT -> {
                            cx = (textX - half * 0.6f).coerceIn(half * 0.85f, vw - half * 1.1f)
                            cy = (textY - textHeight * 0.35f).coerceIn(half * 0.9f, vh - half * 0.9f)
                        }
                        MascotPosition.TOP -> {
                            cx = vw * 0.5f
                            cy = (textY - textHeight - half * 0.4f).coerceIn(half * 0.8f, vh - half)
                        }
                    }
                }
                if (kotlin.math.abs(safeMascotScale - 1f) > 0.001f) {
                    canvas.save()
                    canvas.scale(safeMascotScale, safeMascotScale, cx, cy)
                    MascotRenderer.drawMascot(
                        canvas = canvas,
                        mascot = config.mascot,
                        textBounds = textBounds,
                        textX = textX,
                        textY = textY,
                        textWidth = textWidth,
                        textHeight = textHeight,
                        vw = vw,
                        vh = vh,
                        position = config.mascotPosition,
                        isVerticalLayout = config.isVerticalLayout
                    )
                    canvas.restore()
                } else {
                    MascotRenderer.drawMascot(
                        canvas = canvas,
                        mascot = config.mascot,
                        textBounds = textBounds,
                        textX = textX,
                        textY = textY,
                        textWidth = textWidth,
                        textHeight = textHeight,
                        vw = vw,
                        vh = vh,
                        position = config.mascotPosition,
                        isVerticalLayout = config.isVerticalLayout
                    )
                }
            }
        }

        // 10. Draggable Custom Canvas Items (Stencils, Extra Tags, Mascots, AI Characters)
        for (item in config.customItems) {
            val ix = vw * item.normX
            val iy = vh * item.normY
            val baseSize = minOf(vw, vh) * 0.14f * item.scale
            when (item.type) {
                CanvasItemType.STENCIL -> {
                    item.stencil?.let { st ->
                        GraffitiBrushEngine.drawStencil(canvas, st, ix, iy, baseSize * 0.65f, item.colorArgb)
                    }
                }
                CanvasItemType.MASCOT -> {
                    item.mascot?.let { mc ->
                        MascotRenderer.drawMascotAt(canvas, mc, ix, iy, baseSize * 1.9f)
                    }
                }
                CanvasItemType.CUSTOM_TAG, CanvasItemType.LETTERING -> {
                    val tagStr = item.tagText.ifBlank { "TAG" }.uppercase()
                    val itemTf = getTypeface(context, item.fontStyle.fontSkew.let { item.fontStyle.fontResId })
                    val tagOutPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        typeface = itemTf
                        isFakeBoldText = true
                        textSkewX = -0.20f
                        this.textSize = baseSize * 0.85f
                        style = Paint.Style.STROKE
                        strokeWidth = 8f
                        strokeJoin = Paint.Join.ROUND
                        color = AndroidColor.BLACK
                        textAlign = Paint.Align.CENTER
                    }
                    val tagFillPaint = Paint(tagOutPaint).apply {
                        style = Paint.Style.FILL
                        color = item.colorArgb
                    }
                    canvas.drawText(tagStr, ix + 4f, iy + 4f, tagOutPaint)
                    canvas.drawText(tagStr, ix, iy, tagOutPaint)
                    canvas.drawText(tagStr, ix, iy, tagFillPaint)
                }
                CanvasItemType.CUSTOM_CHARACTER -> {
                    val charBmp = item.customCharacterId?.let { CharacterBitmapStore.get(context, it) }
                    if (charBmp != null && !charBmp.isRecycled) {
                        val maxDim = (baseSize * 2.5f).coerceAtLeast(24f)
                        val aspect = charBmp.width.toFloat() / charBmp.height.coerceAtLeast(1).toFloat()
                        val drawW = if (aspect >= 1f) maxDim else maxDim * aspect
                        val drawH = if (aspect >= 1f) maxDim / aspect else maxDim
                        val dstRect = android.graphics.RectF(
                            ix - drawW / 2f,
                            iy - drawH / 2f,
                            ix + drawW / 2f,
                            iy + drawH / 2f
                        )
                        val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                        canvas.drawBitmap(charBmp, null, dstRect, bmpPaint)
                    }
                }
            }
        }

        // 11. Touch-drawn Freehand Graffiti Tags
        for (stroke in config.freehandStrokes) {
            GraffitiBrushEngine.drawStroke(canvas, stroke)
        }
    }

    private val wallBitmapCache = mutableMapOf<Int, Bitmap>()

    fun drawWall(canvas: Canvas, vw: Float, vh: Float, config: GraffitiConfig, context: Context?) {
        drawWall(canvas, vw, vh, config, false, context)
    }

    fun drawWall(canvas: Canvas, vw: Float, vh: Float, config: GraffitiConfig, isPreview: Boolean, context: Context?) {
        val wall = GraffitiPalettes.WALLS.getOrElse(config.wallIndex) { GraffitiPalettes.WALLS[0] }
        drawWall(canvas, vw, vh, wall.type, isPreview, context)
    }

    fun drawWall(
        canvas: Canvas,
        vw: Float,
        vh: Float,
        wallType: WallType,
        isPreview: Boolean = false,
        context: Context? = null
    ) {
        val wall = GraffitiPalettes.WALLS.firstOrNull { it.type == wallType }
            ?: if (wallType == WallType.HELLO_SLAP_STICKER) GraffitiPalettes.HELLO_SLAP_WALL else GraffitiPalettes.WALLS[0]

        // Transparent wall MUST be checked before customBackgroundBitmap so CLEAR_VINYL / transparent exports stay 100% transparent
        if (wallType == WallType.TRANSPARENT) {
            if (isPreview) {
                // Draw checkerboard pattern for transparent background preview
                val checkPaint1 = Paint().apply { color = AndroidColor.rgb(38, 40, 52) }
                val checkPaint2 = Paint().apply { color = AndroidColor.rgb(26, 28, 38) }
                val checkSize = 36f
                var y = 0f
                var row = 0
                while (y < vh) {
                    var x = 0f
                    var col = 0
                    while (x < vw) {
                        val p = if ((row + col) % 2 == 0) checkPaint1 else checkPaint2
                        canvas.drawRect(x, y, (x + checkSize).coerceAtMost(vw), (y + checkSize).coerceAtMost(vh), p)
                        x += checkSize
                        col++
                    }
                    y += checkSize
                    row++
                }
            } else {
                // For actual export, clear to pure transparent ARGB_8888
                canvas.drawColor(AndroidColor.TRANSPARENT, PorterDuff.Mode.CLEAR)
            }
            return
        }

        // Drawable "Hello My Name Is" slap sticker MUST also bypass customBackgroundBitmap
        if (wallType == WallType.HELLO_SLAP_STICKER) {
            drawHelloSlapStickerWall(canvas, vw, vh)
            return
        }

        val customBg = customBackgroundBitmap
        if (customBg != null && !customBg.isRecycled && customBg.width > 0 && customBg.height > 0 && vw > 0f && vh > 0f) {
            val src = computeCenterCropSrcRect(customBg.width, customBg.height, vw, vh)
            val dst = Rect(0, 0, vw.toInt(), vh.toInt())
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(customBg, src, dst, bgPaint)
            return
        }

        // Base wall color
        canvas.drawColor(wall.argb)

        // Wall Texture details
        when (wallType) {
            WallType.BBOY_NYC_STREET -> {
                drawBboyNycStreet(canvas, vw, vh, context)
            }
            WallType.LA_ALLEY_PALMS -> {
                drawLaAlleyPalms(canvas, vw, vh)
            }
            WallType.BROOKLYN_ROOFTOP -> {
                drawBrooklynRooftop(canvas, vw, vh)
            }
            WallType.SUBWAY_STATION_MTA -> {
                drawSubwayStationMta(canvas, vw, vh, context)
            }
            WallType.VENICE_BEACH_WALL -> {
                drawVeniceBeachWall(canvas, vw, vh)
            }
            WallType.COMPTON_STREET -> {
                drawComptonStreet(canvas, vw, vh)
            }
            WallType.CYBERPUNK_WAREHOUSE -> {
                drawCyberpunkWarehouse(canvas, vw, vh)
            }
            WallType.BIOMECH_FLORA -> {
                drawBiomechFlora(canvas, vw, vh)
            }
            WallType.ANAMORPHIC_PORTAL -> {
                drawAnamorphicPortal(canvas, vw, vh)
            }
            WallType.LIQUID_CHROME_LAVA -> {
                drawLiquidChromeLava(canvas, vw, vh)
            }
            WallType.GLITCH_VHS_WALL -> {
                drawGlitchVhsWall(canvas, vw, vh)
            }
            WallType.STAINED_GLASS_WALL -> {
                drawStainedGlassWall(canvas, vw, vh)
            }
            WallType.PHOTOREAL_ALLEY -> {
                drawPhotorealAsset(canvas, vw, vh, R.drawable.urban_graffiti_wall_1790841814827, context)
            }
            WallType.SUBWAY_CAR -> {
                drawPhotorealAsset(canvas, vw, vh, R.drawable.img_subway_train_car_1791170022260, context)
            }
            WallType.ROLLUP_SHUTTER -> {
                drawPhotorealAsset(canvas, vw, vh, R.drawable.img_corrugated_shutter_1791170031789, context)
            }
            WallType.FREIGHT_TUNNEL -> {
                drawPhotorealAsset(canvas, vw, vh, R.drawable.img_freight_tunnel_1791170041622, context)
            }
            WallType.AGED_BRICK -> {
                drawPhotorealAsset(canvas, vw, vh, R.drawable.img_warehouse_brick_1791170051490, context)
            }
            WallType.RED_BRICK -> {
                drawBrickPattern(canvas, vw, vh)
            }
            WallType.CLEAN_WHITE -> {
                drawSubwayTilePattern(canvas, vw, vh)
            }
            WallType.DARK_ALLEY -> {
                drawConcreteTexture(canvas, vw, vh)
            }
            WallType.CYBER_NIGHT -> {
                drawCyberGrid(canvas, vw, vh)
            }
            WallType.ROOFTOP_SKYLINE -> {
                drawRooftopSkyline(canvas, vw, vh)
            }
            WallType.HIGHWAY_OVERPASS -> {
                drawHighwayOverpass(canvas, vw, vh)
            }
            WallType.FREIGHT_YARD -> {
                drawFreightYard(canvas, vw, vh)
            }
            else -> {
                // Subtle urban vignette
                drawVignette(canvas, vw, vh)
            }
        }
    }

    private fun drawHelloSlapStickerWall(canvas: Canvas, vw: Float, vh: Float) {
        if (vw <= 0f || vh <= 0f) return
        // Off-white backing surface
        canvas.drawColor(AndroidColor.rgb(230, 232, 238))

        val padX = (vw * 0.055f).coerceAtLeast(14f)
        val padY = (vh * 0.075f).coerceAtLeast(18f)
        val cardRect = RectF(padX, padY, (vw - padX).coerceAtLeast(padX + 40f), (vh - padY).coerceAtLeast(padY + 40f))
        val cardW = cardRect.width()
        val cardH = cardRect.height()
        val cornerR = (minOf(cardW, cardH) * 0.045f).coerceIn(12f, 44f)

        // Subtle drop shadow behind sticker
        val shadowRect = RectF(cardRect.left + 4f, cardRect.top + 6f, cardRect.right + 4f, cardRect.bottom + 6f)
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.argb(42, 18, 20, 28)
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(shadowRect, cornerR, cornerR, shadowPaint)

        // Crisp white vinyl card body
        val cardBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.WHITE
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(cardRect, cornerR, cornerR, cardBgPaint)

        val slapRed = AndroidColor.rgb(225, 32, 42)
        val headerBottom = cardRect.top + cardH * 0.25f
        val footerTop = cardRect.bottom - cardH * 0.055f

        canvas.save()
        val clipPath = Path().apply {
            addRoundRect(cardRect, cornerR, cornerR, Path.Direction.CW)
        }
        canvas.clipPath(clipPath)

        val bannerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = slapRed
            style = Paint.Style.FILL
        }
        canvas.drawRect(cardRect.left, cardRect.top, cardRect.right, headerBottom, bannerPaint)
        canvas.drawRect(cardRect.left, footerTop, cardRect.right, cardRect.bottom, bannerPaint)

        // Subtle ruled writing lines inside the lower writable zone
        val rulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.rgb(226, 230, 238)
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        val bodyTop = headerBottom + cardH * 0.14f
        val bodySpan = (footerTop - bodyTop).coerceAtLeast(10f)
        for (lineIdx in 1..2) {
            val ly = bodyTop + bodySpan * (lineIdx / 3f)
            canvas.drawLine(cardRect.left + cardW * 0.07f, ly, cardRect.right - cardW * 0.07f, ly, rulePaint)
        }
        canvas.restore()

        val helloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.WHITE
            textSize = (cardH * 0.105f).coerceIn(18f, 110f)
            isFakeBoldText = true
            letterSpacing = 0.08f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("HELLO", cardRect.centerX(), cardRect.top + cardH * 0.135f, helloPaint)

        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.WHITE
            textSize = (cardH * 0.048f).coerceIn(10f, 48f)
            isFakeBoldText = true
            letterSpacing = 0.18f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("MY NAME IS", cardRect.centerX(), cardRect.top + cardH * 0.212f, subPaint)

        // Crisp red border outline
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = slapRed
            style = Paint.Style.STROKE
            strokeWidth = (minOf(vw, vh) * 0.009f).coerceIn(4f, 12f)
        }
        canvas.drawRoundRect(cardRect, cornerR, cornerR, borderPaint)
    }

    private fun drawPhotorealAsset(canvas: Canvas, vw: Float, vh: Float, resId: Int, context: Context?) {
        if (context != null) {
            try {
                var cached = wallBitmapCache[resId]
                if (cached == null || cached.isRecycled) {
                    cached = BitmapFactory.decodeResource(context.resources, resId)
                    if (cached != null) {
                        wallBitmapCache[resId] = cached
                    }
                }
                cached?.let { bmp ->
                    val src = Rect(0, 0, bmp.width, bmp.height)
                    val dst = Rect(0, 0, vw.toInt(), vh.toInt())
                    canvas.drawBitmap(bmp, src, dst, null)
                    return
                }
            } catch (_: Exception) {}
        }
        drawConcreteTexture(canvas, vw, vh)
    }

    private fun drawBrickPattern(canvas: Canvas, vw: Float, vh: Float) {
        val mortarPaint = Paint().apply {
            color = AndroidColor.rgb(75, 40, 30)
            strokeWidth = 3f
            style = Paint.Style.STROKE
        }
        val brickH = 34f
        val brickW = 78f
        var y = 0f
        var row = 0
        val brickRng = Random(1234)

        while (y < vh) {
            canvas.drawLine(0f, y, vw, y, mortarPaint)
            val offset = if (row % 2 == 0) 0f else brickW / 2f
            var x = -offset
            while (x < vw + brickW) {
                canvas.drawLine(x, y, x, y + brickH, mortarPaint)
                // Subtle brick speckle
                if (brickRng.nextFloat() > 0.6f) {
                    val speckPaint = Paint().apply {
                        color = AndroidColor.rgb(130, 65, 45)
                        alpha = 80
                    }
                    canvas.drawRect(x + 4, y + 4, x + brickW - 4, y + brickH - 4, speckPaint)
                }
                x += brickW
            }
            y += brickH
            row++
        }
    }

    private fun drawSubwayTilePattern(canvas: Canvas, vw: Float, vh: Float) {
        val groutPaint = Paint().apply {
            color = AndroidColor.rgb(205, 205, 215)
            strokeWidth = 2.5f
            style = Paint.Style.STROKE
        }
        val tileH = 40f
        val tileW = 90f
        var y = 0f
        var row = 0
        while (y < vh) {
            canvas.drawLine(0f, y, vw, y, groutPaint)
            val offset = if (row % 2 == 0) 0f else tileW / 2f
            var x = -offset
            while (x < vw + tileW) {
                canvas.drawLine(x, y, x, y + tileH, groutPaint)
                x += tileW
            }
            y += tileH
            row++
        }
    }

    private fun drawConcreteTexture(canvas: Canvas, vw: Float, vh: Float) {
        val grainPaint = Paint().apply {
            style = Paint.Style.FILL
            color = AndroidColor.WHITE
            alpha = 18
        }
        val rng = Random(999)
        for (i in 0 until 120) {
            val cx = rng.nextFloat() * vw
            val cy = rng.nextFloat() * vh
            val r = 1f + rng.nextFloat() * 4f
            canvas.drawCircle(cx, cy, r, grainPaint)
        }
        drawVignette(canvas, vw, vh)
    }

    private fun drawCyberGrid(canvas: Canvas, vw: Float, vh: Float) {
        val linePaint = Paint().apply {
            color = AndroidColor.rgb(90, 40, 160)
            strokeWidth = 1.5f
            alpha = 70
        }
        val step = 50f
        var x = 0f
        while (x < vw) {
            canvas.drawLine(x, 0f, x, vh, linePaint)
            x += step
        }
        var y = 0f
        while (y < vh) {
            canvas.drawLine(0f, y, vw, y, linePaint)
            y += step
        }
    }

    private fun drawVignette(canvas: Canvas, vw: Float, vh: Float) {
        val vigPaint = Paint().apply {
            style = Paint.Style.FILL
            color = AndroidColor.BLACK
            alpha = 45
        }
        canvas.drawRect(0f, 0f, vw, 16f, vigPaint)
        canvas.drawRect(0f, vh - 16f, vw, vh, vigPaint)
        canvas.drawRect(0f, 0f, 16f, vh, vigPaint)
        canvas.drawRect(vw - 16f, 0f, vw, vh, vigPaint)
    }

    private fun drawSplatters(
        canvas: Canvas,
        vw: Float,
        vh: Float,
        text: String,
        config: GraffitiConfig
    ) {
        val rng = Random((text.hashCode() + config.splatSeed).toLong())
        val splatPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }

        val count = config.splatDensity.coerceIn(8, 36)
        for (i in 0 until count) {
            val cx = vw * 0.08f + rng.nextFloat() * vw * 0.84f
            val cy = vh * 0.16f + rng.nextFloat() * vh * 0.68f
            val radius = 8f + rng.nextFloat() * 32f

            // Pick vibrant colors from Fills palette
            val colorObj = GraffitiPalettes.FILLS[rng.nextInt(GraffitiPalettes.FILLS.size)]
            splatPaint.color = colorObj.argb
            splatPaint.alpha = 130 + rng.nextInt(90) // 130 - 220

            // Main splat blob
            canvas.drawCircle(cx, cy, radius, splatPaint)

            // Spray satellites (micro splatter spray droplets radiating outward)
            val satellites = 3 + rng.nextInt(5)
            for (s in 0 until satellites) {
                val angle = rng.nextFloat() * Math.PI.toFloat() * 2f
                val dist = radius * (1.2f + rng.nextFloat() * 1.6f)
                val sx = cx + cos(angle) * dist
                val sy = cy + sin(angle) * dist
                val sr = (radius * 0.15f * rng.nextFloat() + 2f).coerceAtLeast(1.5f)
                canvas.drawCircle(sx, sy, sr, splatPaint)
            }
        }
    }

    private fun drawDrips(
        canvas: Canvas,
        textX: Float,
        textY: Float,
        textWidth: Float,
        textHeight: Float,
        textSize: Float,
        text: String,
        config: GraffitiConfig,
        dripColor: Int
    ) {
        val dripPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = dripColor
            style = Paint.Style.FILL_AND_STROKE
            strokeWidth = 3f
        }

        val rng = Random((text.hashCode() * 31 + config.splatSeed).toLong())
        val numDrips = (text.length.coerceAtLeast(3) * 0.9f).toInt().coerceIn(3, 10)
        val dripSpacing = textWidth / (numDrips + 1)

        for (i in 1..numDrips) {
            val dx = textX + i * dripSpacing + (rng.nextFloat() - 0.5f) * dripSpacing * 0.4f
            val startY = textY + 2f
            val dripLength = textSize * (0.25f + rng.nextFloat() * 0.45f)
            val endY = startY + dripLength
            val dripWidth = (4f + rng.nextFloat() * 5f).coerceAtLeast(3f)

            // Draw dripping column
            val path = Path().apply {
                moveTo(dx - dripWidth / 2f, startY)
                quadTo(dx - dripWidth * 0.3f, startY + dripLength * 0.6f, dx - dripWidth * 0.4f, endY - dripWidth)
                quadTo(dx, endY + dripWidth, dx + dripWidth * 0.4f, endY - dripWidth)
                quadTo(dx + dripWidth * 0.3f, startY + dripLength * 0.6f, dx + dripWidth / 2f, startY)
                close()
            }
            canvas.drawPath(path, dripPaint)

            // Tear-drop tip bead
            val beadRadius = dripWidth * 1.1f
            canvas.drawCircle(dx, endY, beadRadius, dripPaint)

            // Optional fallen droplet underneath
            if (rng.nextFloat() > 0.45f) {
                val dropY = endY + beadRadius * 3f + rng.nextFloat() * 12f
                val smallR = beadRadius * (0.4f + rng.nextFloat() * 0.4f)
                canvas.drawCircle(dx + (rng.nextFloat() - 0.5f) * 4f, dropY, smallR, dripPaint)
            }
        }
    }

    private fun drawHighlights(
        canvas: Canvas,
        textX: Float,
        textY: Float,
        textWidth: Float,
        textHeight: Float,
        textSize: Float,
        text: String,
        baseTextPaint: Paint
    ) {
        // Subtle white inner shine shifted up-left
        val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = baseTextPaint.typeface
            isFakeBoldText = baseTextPaint.isFakeBoldText
            textSkewX = baseTextPaint.textSkewX
            this.textSize = baseTextPaint.textSize
            style = Paint.Style.STROKE
            strokeWidth = (textSize * 0.045f).coerceIn(2.5f, 6.5f)
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
            color = AndroidColor.WHITE
            alpha = 110
        }

        // Draw inner shine stroke shifted slightly inwards
        canvas.drawText(text, textX - textSize * 0.015f, textY - textSize * 0.025f, highlightPaint)

        // Four-point star sparkles (graffiti shine glints)
        val starPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.WHITE
            style = Paint.Style.FILL
            alpha = 230
        }

        val sparklePoints = listOf(
            Pair(textX + textWidth * 0.18f, textY - textHeight * 0.95f),
            Pair(textX + textWidth * 0.76f, textY - textHeight * 0.85f),
            Pair(textX + textWidth * 0.48f, textY - textHeight * 1.05f)
        )

        for ((sx, sy) in sparklePoints) {
            val starSize = textSize * 0.12f
            drawSparkleStar(canvas, sx, sy, starSize, starPaint)
        }
    }

    private fun drawSparkleStar(canvas: Canvas, cx: Float, cy: Float, size: Float, paint: Paint) {
        val path = Path().apply {
            moveTo(cx, cy - size)
            quadTo(cx, cy, cx + size, cy)
            quadTo(cx, cy, cx, cy + size)
            quadTo(cx, cy, cx - size, cy)
            quadTo(cx, cy, cx, cy - size)
            close()
        }
        canvas.drawPath(path, paint)
        // Center glow dot
        canvas.drawCircle(cx, cy, size * 0.25f, paint)
    }

    /**
     * Renders a high-resolution Bitmap of the graffiti design.
     */
    fun createBitmap(
        config: GraffitiConfig,
        width: Int = 1200,
        height: Int = 900,
        isTransparent: Boolean = false,
        context: Context? = null
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val renderConfig = if (isTransparent) {
            config.copy(wallIndex = GraffitiPalettes.WALLS.indexOfFirst { it.type == WallType.TRANSPARENT }.coerceAtLeast(0))
        } else {
            config
        }
        drawGraffiti(canvas, width, height, renderConfig, isPreview = false, context = context)
        return bitmap
    }

    /**
     * Draws the clean Google Play watermark strip on free exports.
     */
    fun drawWatermarkStrip(canvas: Canvas, width: Int, height: Int) {
        val stripHeight = 38f
        val bgPaint = Paint().apply {
            color = AndroidColor.argb(220, 14, 16, 24)
            style = Paint.Style.FILL
        }
        canvas.drawRect(0f, height - stripHeight, width.toFloat(), height.toFloat(), bgPaint)

        val accentPaint = Paint().apply {
            color = AndroidColor.rgb(0, 229, 255)
            style = Paint.Style.FILL
        }
        canvas.drawRect(0f, height - stripHeight, width.toFloat(), height - stripHeight + 2f, accentPaint)

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.WHITE
            textSize = 14f
            isFakeBoldText = true
            letterSpacing = 0.08f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("CREATED WITH PROJECT GRAFFITI • GOOGLE PLAY", width / 2f, height - 14f, textPaint)
    }

    /**
     * Creates an authentic die-cut vinyl sticker with a clean white contour outline.
     */
    fun createDieCutStickerBitmap(
        config: GraffitiConfig,
        context: Context,
        width: Int = 1440,
        height: Int = 1080
    ): Bitmap {
        val baseBitmap = createBitmap(config, width = width, height = height, isTransparent = true, context = context)
        val resultBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(resultBitmap)

        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 24f
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.WHITE
            style = Paint.Style.FILL
        }

        val alphaMask = baseBitmap.extractAlpha()
        canvas.drawBitmap(alphaMask, 0f, 0f, strokePaint)
        canvas.drawBitmap(alphaMask, 0f, 0f, fillPaint)
        canvas.drawBitmap(baseBitmap, 0f, 0f, null)
        return resultBitmap
    }

    private fun drawFittedBitmap(canvas: Canvas, source: Bitmap, dst: RectF, paint: Paint? = null) {
        if (source.isRecycled || source.width <= 0 || source.height <= 0 || dst.width() <= 0f || dst.height() <= 0f) return
        val srcAspect = source.width.toFloat() / source.height.toFloat()
        var drawW = dst.width()
        var drawH = drawW / srcAspect
        if (drawH > dst.height()) {
            drawH = dst.height()
            drawW = drawH * srcAspect
        }
        val left = dst.left + (dst.width() - drawW) / 2f
        val top = dst.top + (dst.height() - drawH) / 2f
        val targetRect = RectF(left, top, left + drawW, top + drawH)
        val bmpPaint = paint ?: Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(source, Rect(0, 0, source.width, source.height), targetRect, bmpPaint)
    }

    private fun drawShrinkToFitLabel(
        canvas: Canvas,
        label: String,
        cx: Float,
        baselineY: Float,
        maxWidth: Float,
        startSize: Float,
        color: Int,
        minSize: Float = 14f
    ) {
        val clean = label.trim().uppercase()
        if (clean.isEmpty() || maxWidth <= 0f) return
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            isFakeBoldText = true
            letterSpacing = 0.06f
            textAlign = Paint.Align.CENTER
        }
        var ts = startSize.coerceAtLeast(minSize)
        labelPaint.textSize = ts
        while (labelPaint.measureText(clean) > maxWidth && ts > minSize) {
            ts = (ts * 0.92f).coerceAtLeast(minSize)
            labelPaint.textSize = ts
        }
        canvas.drawText(clean, cx, baselineY, labelPaint)
    }

    fun computeStickerSheetCells(
        layout: StickerSheetLayout,
        pageWidth: Float = 595f,
        pageHeight: Float = 842f,
        marginX: Float = 36f,
        startY: Float = 82f,
        bottomMargin: Float = 46f,
        gapX: Float = 20f,
        gapY: Float = 18f
    ): List<RectF> {
        val usableW = (pageWidth - marginX * 2f).coerceAtLeast(1f)
        val usableH = (pageHeight - startY - bottomMargin).coerceAtLeast(1f)
        val cols = layout.cols.coerceAtLeast(1)
        val rows = layout.rows.coerceAtLeast(1)
        val cellW = (usableW - gapX * (cols - 1)) / cols
        val cellH = (usableH - gapY * (rows - 1)) / rows
        val cells = ArrayList<RectF>(layout.count)

        if (layout == StickerSheetLayout.UP_5) {
            val topRowTotalW = 2f * cellW + gapX
            val topStartX = marginX + (usableW - topRowTotalW) / 2f
            val top0 = startY
            val bottom0 = top0 + cellH
            for (c in 0 until 2) {
                val left = topStartX + c * (cellW + gapX)
                cells.add(RectF(left, top0, left + cellW, bottom0))
            }
            val top1 = startY + cellH + gapY
            val bottom1 = top1 + cellH
            for (c in 0 until 3) {
                val left = marginX + c * (cellW + gapX)
                cells.add(RectF(left, top1, left + cellW, bottom1))
            }
            return cells
        }

        for (r in 0 until rows) {
            val top = startY + r * (cellH + gapY)
            val bottom = top + cellH
            for (c in 0 until cols) {
                val left = marginX + c * (cellW + gapX)
                cells.add(RectF(left, top, left + cellW, bottom))
            }
        }
        return cells
    }

    /**
     * Wraps any existing [sourceBitmap] (e.g. Freehand artwork) cleanly into any of the 7 [StickerFormat]s.
     */
    fun createFormattedStickerFromBitmap(
        sourceBitmap: Bitmap,
        format: StickerFormat,
        customLabel: String = "",
        badgeColor: Int = AndroidColor.rgb(225, 32, 42)
    ): Bitmap {
        val w = format.width
        val h = format.height
        val cleanLabel = customLabel.trim().uppercase()
        val hasLabel = cleanLabel.isNotEmpty()

        return when (format) {
            StickerFormat.CLEAR_VINYL -> {
                val resultBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(resultBitmap)
                drawFittedBitmap(canvas, sourceBitmap, RectF(20f, 20f, w - 20f, h - 20f))
                resultBitmap
            }

            StickerFormat.DIE_CUT_VINYL -> {
                val fittedBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                drawFittedBitmap(Canvas(fittedBitmap), sourceBitmap, RectF(36f, 36f, w - 36f, h - 36f))

                val resultBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(resultBitmap)
                val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AndroidColor.WHITE
                    style = Paint.Style.STROKE
                    strokeWidth = 24f
                    strokeJoin = Paint.Join.ROUND
                    strokeCap = Paint.Cap.ROUND
                }
                val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AndroidColor.WHITE
                    style = Paint.Style.FILL
                }
                val alphaMask = fittedBitmap.extractAlpha()
                canvas.drawBitmap(alphaMask, 0f, 0f, strokePaint)
                canvas.drawBitmap(alphaMask, 0f, 0f, fillPaint)
                canvas.drawBitmap(fittedBitmap, 0f, 0f, null)
                resultBitmap
            }

            StickerFormat.HOLOGRAPHIC_FOIL -> {
                val fittedBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                drawFittedBitmap(Canvas(fittedBitmap), sourceBitmap, RectF(36f, 36f, w - 36f, h - 36f))

                val resultBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(resultBitmap)
                val holoShader = LinearGradient(
                    0f, 0f, w.toFloat(), h.toFloat(),
                    intArrayOf(
                        AndroidColor.rgb(0, 229, 255),
                        AndroidColor.rgb(255, 80, 180),
                        AndroidColor.rgb(255, 220, 0),
                        AndroidColor.rgb(0, 255, 180),
                        AndroidColor.rgb(168, 85, 247)
                    ),
                    null,
                    Shader.TileMode.CLAMP
                )
                val outerHolo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = holoShader
                    style = Paint.Style.STROKE
                    strokeWidth = 30f
                    strokeJoin = Paint.Join.ROUND
                    strokeCap = Paint.Cap.ROUND
                }
                val innerWhite = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AndroidColor.WHITE
                    style = Paint.Style.STROKE
                    strokeWidth = 10f
                    strokeJoin = Paint.Join.ROUND
                    strokeCap = Paint.Cap.ROUND
                }
                val fillHolo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = holoShader
                    style = Paint.Style.FILL
                }
                val alphaMask = fittedBitmap.extractAlpha()
                canvas.drawBitmap(alphaMask, 0f, 0f, outerHolo)
                canvas.drawBitmap(alphaMask, 0f, 0f, fillHolo)
                canvas.drawBitmap(alphaMask, 0f, 0f, innerWhite)
                canvas.drawBitmap(fittedBitmap, 0f, 0f, null)
                resultBitmap
            }

            StickerFormat.HELLO_MY_NAME_IS -> {
                val resultBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(resultBitmap)
                val margin = 28f
                val cardRect = RectF(margin, margin, w - margin, h - margin)

                val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AndroidColor.WHITE
                    style = Paint.Style.FILL
                }
                canvas.drawRoundRect(cardRect, 48f, 48f, cardPaint)

                val headerBottom = margin + h * 0.27f
                canvas.save()
                val clipPath = Path().apply {
                    addRoundRect(cardRect, 48f, 48f, Path.Direction.CW)
                }
                canvas.clipPath(clipPath)
                val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = badgeColor
                    style = Paint.Style.FILL
                }
                canvas.drawRect(margin, margin, w - margin, headerBottom, headerPaint)
                canvas.restore()

                val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AndroidColor.WHITE
                    textSize = h * 0.115f
                    isFakeBoldText = true
                    letterSpacing = 0.08f
                    textAlign = Paint.Align.CENTER
                }
                canvas.drawText("HELLO", w / 2f, margin + h * 0.145f, titlePaint)

                val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AndroidColor.WHITE
                    textSize = h * 0.055f
                    isFakeBoldText = true
                    letterSpacing = 0.18f
                    textAlign = Paint.Align.CENTER
                }
                canvas.drawText("MY NAME IS", w / 2f, margin + h * 0.225f, subPaint)

                val artBottom = if (hasLabel) h - margin - 130f else h - margin - 40f
                drawFittedBitmap(
                    canvas,
                    sourceBitmap,
                    RectF(70f, headerBottom + 20f, w - 70f, artBottom)
                )

                if (hasLabel) {
                    val rulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = AndroidColor.rgb(215, 220, 230)
                        strokeWidth = 3f
                    }
                    canvas.drawLine(80f, h - margin - 114f, w - 80f, h - margin - 114f, rulePaint)
                    drawShrinkToFitLabel(
                        canvas = canvas,
                        label = cleanLabel,
                        cx = w / 2f,
                        baselineY = h - margin - 44f,
                        maxWidth = w - 160f,
                        startSize = 70f,
                        color = AndroidColor.rgb(20, 22, 32),
                        minSize = 14f
                    )
                }

                val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = badgeColor
                    style = Paint.Style.STROKE
                    strokeWidth = 10f
                }
                canvas.drawRoundRect(cardRect, 48f, 48f, borderPaint)
                resultBitmap
            }

            StickerFormat.CIRCLE_BADGE -> {
                val resultBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(resultBitmap)
                val cx = w / 2f
                val cy = h / 2f
                val outerRadius = minOf(w, h) * 0.46f

                val whiteRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AndroidColor.WHITE
                    style = Paint.Style.FILL
                }
                canvas.drawCircle(cx, cy, outerRadius, whiteRingPaint)

                canvas.save()
                val innerR = outerRadius - 26f
                val circleClip = Path().apply { addCircle(cx, cy, innerR, Path.Direction.CW) }
                canvas.clipPath(circleClip)

                val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AndroidColor.rgb(24, 26, 36)
                    style = Paint.Style.FILL
                }
                canvas.drawCircle(cx, cy, innerR, bgPaint)

                val artInset = innerR * 0.78f
                val artBottom = if (hasLabel) cy + artInset * 0.68f else cy + artInset
                drawFittedBitmap(
                    canvas,
                    sourceBitmap,
                    RectF(cx - artInset, cy - artInset, cx + artInset, artBottom)
                )

                if (hasLabel) {
                    val pillTop = cy + innerR * 0.44f
                    val pillBottom = cy + innerR * 0.72f
                    val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = AndroidColor.argb(210, 12, 14, 20)
                        style = Paint.Style.FILL
                    }
                    canvas.drawRect(0f, pillTop, w.toFloat(), pillBottom, pillPaint)
                    drawShrinkToFitLabel(
                        canvas = canvas,
                        label = cleanLabel,
                        cx = cx,
                        baselineY = (pillTop + pillBottom) * 0.5f + 16f,
                        maxWidth = innerR * 1.45f,
                        startSize = 46f,
                        color = AndroidColor.WHITE,
                        minSize = 14f
                    )
                }
                canvas.restore()

                val accentRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AndroidColor.rgb(0, 229, 255)
                    style = Paint.Style.STROKE
                    strokeWidth = 10f
                }
                canvas.drawCircle(cx, cy, innerR, accentRing)
                resultBitmap
            }

            StickerFormat.BUMPER_SLAP -> {
                val resultBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(resultBitmap)
                val pad = 20f
                val outerRect = RectF(pad, pad, w - pad, h - pad)

                val whitePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AndroidColor.WHITE
                    style = Paint.Style.FILL
                }
                canvas.drawRoundRect(outerRect, 36f, 36f, whitePaint)

                val innerRect = RectF(pad + 18f, pad + 18f, w - pad - 18f, h - pad - 18f)
                canvas.save()
                val clipPath = Path().apply { addRoundRect(innerRect, 24f, 24f, Path.Direction.CW) }
                canvas.clipPath(clipPath)

                val darkBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AndroidColor.rgb(24, 26, 36)
                    style = Paint.Style.FILL
                }
                canvas.drawRect(innerRect, darkBg)

                val artBottom = if (hasLabel) innerRect.bottom - 86f else innerRect.bottom - 12f
                drawFittedBitmap(
                    canvas,
                    sourceBitmap,
                    RectF(innerRect.left + 18f, innerRect.top + 12f, innerRect.right - 18f, artBottom)
                )

                if (hasLabel) {
                    val stripPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = AndroidColor.argb(220, 12, 14, 22)
                        style = Paint.Style.FILL
                    }
                    canvas.drawRect(innerRect.left, innerRect.bottom - 76f, innerRect.right, innerRect.bottom, stripPaint)
                    drawShrinkToFitLabel(
                        canvas = canvas,
                        label = cleanLabel,
                        cx = w / 2f,
                        baselineY = innerRect.bottom - 22f,
                        maxWidth = innerRect.width() - 80f,
                        startSize = 42f,
                        color = AndroidColor.WHITE,
                        minSize = 14f
                    )
                }
                canvas.restore()

                val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AndroidColor.rgb(24, 26, 36)
                    style = Paint.Style.STROKE
                    strokeWidth = 6f
                }
                canvas.drawRoundRect(innerRect, 24f, 24f, rimPaint)
                resultBitmap
            }

            StickerFormat.THERMAL_LABEL -> {
                val resultBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(resultBitmap)
                val margin = 24f
                val cardRect = RectF(margin, margin, w - margin, h - margin)

                val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AndroidColor.rgb(248, 248, 244)
                    style = Paint.Style.FILL
                }
                canvas.drawRoundRect(cardRect, 22f, 22f, bgPaint)

                val blackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AndroidColor.rgb(18, 18, 22)
                    style = Paint.Style.FILL
                }
                canvas.drawRect(margin + 20f, margin + 20f, w - margin - 20f, margin + 120f, blackPaint)

                val headerText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AndroidColor.WHITE
                    textSize = 46f
                    isFakeBoldText = true
                    letterSpacing = 0.1f
                }
                canvas.drawText("PRIORITY SLAP // 228 EXPRESS", margin + 46f, margin + 86f, headerText)

                val artBottom = if (hasLabel) h - margin - 165f else h - margin - 115f
                drawFittedBitmap(
                    canvas,
                    sourceBitmap,
                    RectF(margin + 36f, margin + 140f, w - margin - 36f, artBottom)
                )

                if (hasLabel) {
                    drawShrinkToFitLabel(
                        canvas = canvas,
                        label = cleanLabel,
                        cx = w / 2f,
                        baselineY = h - margin - 108f,
                        maxWidth = w - margin * 2f - 80f,
                        startSize = 46f,
                        color = AndroidColor.rgb(18, 18, 22),
                        minSize = 14f
                    )
                }

                val barTop = h - margin - 92f
                val barBottom = h - margin - 26f
                var bx = margin + 42f
                val rng = Random(228L)
                while (bx < w - margin - 52f) {
                    val bw = 4f + rng.nextInt(14)
                    canvas.drawRect(bx, barTop, bx + bw, barBottom, blackPaint)
                    bx += bw + 6f + rng.nextInt(10)
                }

                val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AndroidColor.rgb(18, 18, 22)
                    style = Paint.Style.STROKE
                    strokeWidth = 6f
                }
                canvas.drawRoundRect(cardRect, 22f, 22f, outline)
                resultBitmap
            }
        }
    }

    /**
     * Renders any of the printable/saveable street sticker formats ([StickerFormat]).
     */
    fun createFormattedStickerBitmap(
        config: GraffitiConfig,
        context: Context,
        format: StickerFormat
    ): Bitmap = createFormattedStickerBitmap(config, context, format, "")

    fun createFormattedStickerBitmap(
        config: GraffitiConfig,
        context: Context,
        format: StickerFormat,
        customLabel: String = ""
    ): Bitmap {
        val w = format.width
        val h = format.height
        val cleanLabel = customLabel.trim().uppercase()
        val hasLabel = cleanLabel.isNotEmpty()
        return when (format) {
            StickerFormat.CLEAR_VINYL -> {
                // Crystal-clear transparent vinyl film sticker (no white backing, pure alpha ink + drop shadow)
                createBitmap(config, width = w, height = h, isTransparent = true, context = context)
            }

            StickerFormat.DIE_CUT_VINYL -> createDieCutStickerBitmap(config, context, width = w, height = h)

            StickerFormat.HOLOGRAPHIC_FOIL -> {
                val baseBitmap = createBitmap(config, width = w, height = h, isTransparent = true, context = context)
                val resultBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(resultBitmap)
                val holoShader = LinearGradient(
                    0f, 0f, w.toFloat(), h.toFloat(),
                    intArrayOf(
                        AndroidColor.rgb(0, 229, 255),
                        AndroidColor.rgb(255, 80, 180),
                        AndroidColor.rgb(255, 220, 0),
                        AndroidColor.rgb(0, 255, 180),
                        AndroidColor.rgb(168, 85, 247)
                    ),
                    null,
                    Shader.TileMode.CLAMP
                )
                val outerHolo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = holoShader
                    style = Paint.Style.STROKE
                    strokeWidth = 30f
                    strokeJoin = Paint.Join.ROUND
                    strokeCap = Paint.Cap.ROUND
                }
                val innerWhite = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AndroidColor.WHITE
                    style = Paint.Style.STROKE
                    strokeWidth = 10f
                    strokeJoin = Paint.Join.ROUND
                    strokeCap = Paint.Cap.ROUND
                }
                val fillHolo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = holoShader
                    style = Paint.Style.FILL
                }
                val alphaMask = baseBitmap.extractAlpha()
                canvas.drawBitmap(alphaMask, 0f, 0f, outerHolo)
                canvas.drawBitmap(alphaMask, 0f, 0f, fillHolo)
                canvas.drawBitmap(alphaMask, 0f, 0f, innerWhite)
                canvas.drawBitmap(baseBitmap, 0f, 0f, null)
                resultBitmap
            }

            StickerFormat.HELLO_MY_NAME_IS -> {
                val resultBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(resultBitmap)
                val margin = 28f
                val cardRect = android.graphics.RectF(margin, margin, w - margin, h - margin)

                // Outer white die-cut rounded card
                val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AndroidColor.WHITE
                    style = Paint.Style.FILL
                }
                canvas.drawRoundRect(cardRect, 48f, 48f, cardPaint)

                // Classic street red top header
                val headerBottom = margin + h * 0.27f
                canvas.save()
                val clipPath = Path().apply {
                    addRoundRect(cardRect, 48f, 48f, Path.Direction.CW)
                }
                canvas.clipPath(clipPath)
                val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AndroidColor.rgb(225, 32, 42)
                    style = Paint.Style.FILL
                }
                canvas.drawRect(margin, margin, w - margin, headerBottom, headerPaint)
                canvas.restore()

                val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AndroidColor.WHITE
                    textSize = h * 0.115f
                    isFakeBoldText = true
                    letterSpacing = 0.08f
                    textAlign = Paint.Align.CENTER
                }
                canvas.drawText("HELLO", w / 2f, margin + h * 0.145f, titlePaint)

                val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AndroidColor.WHITE
                    textSize = h * 0.055f
                    isFakeBoldText = true
                    letterSpacing = 0.18f
                    textAlign = Paint.Align.CENTER
                }
                canvas.drawText("MY NAME IS", w / 2f, margin + h * 0.225f, subPaint)

                // Tag artwork inside the lower white slap zone
                val artHeight = if (hasLabel) (h * 0.48f).toInt() else (h * 0.56f).toInt()
                val artBottom = if (hasLabel) (h - margin - 126f).toInt() else (h - margin - 40f).toInt()
                val artBitmap = createBitmap(config, width = w - 140, height = artHeight, isTransparent = true, context = context)
                val dstRect = Rect(70, (headerBottom + 24f).toInt(), w - 70, artBottom)
                canvas.drawBitmap(artBitmap, Rect(0, 0, artBitmap.width, artBitmap.height), dstRect, null)

                if (hasLabel) {
                    val rulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = AndroidColor.rgb(215, 220, 230)
                        strokeWidth = 3f
                    }
                    canvas.drawLine(80f, h - margin - 114f, w - 80f, h - margin - 114f, rulePaint)
                    drawShrinkToFitLabel(
                        canvas = canvas,
                        label = cleanLabel,
                        cx = w / 2f,
                        baselineY = h - margin - 44f,
                        maxWidth = w - 160f,
                        startSize = 70f,
                        color = AndroidColor.rgb(20, 22, 32),
                        minSize = 14f
                    )
                }

                // Crisp border outline
                val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AndroidColor.rgb(225, 32, 42)
                    style = Paint.Style.STROKE
                    strokeWidth = 10f
                }
                canvas.drawRoundRect(cardRect, 48f, 48f, borderPaint)
                resultBitmap
            }

            StickerFormat.CIRCLE_BADGE -> {
                val resultBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(resultBitmap)
                val cx = w / 2f
                val cy = h / 2f
                val outerRadius = minOf(w, h) * 0.46f

                val whiteRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AndroidColor.WHITE
                    style = Paint.Style.FILL
                }
                canvas.drawCircle(cx, cy, outerRadius, whiteRingPaint)

                val artBitmap = createBitmap(config, width = w, height = h, isTransparent = false, context = context)
                canvas.save()
                val innerR = outerRadius - 26f
                val circleClip = Path().apply { addCircle(cx, cy, innerR, Path.Direction.CW) }
                canvas.clipPath(circleClip)
                canvas.drawBitmap(artBitmap, 0f, 0f, null)
                if (hasLabel) {
                    val pillTop = cy + innerR * 0.44f
                    val pillBottom = cy + innerR * 0.72f
                    val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = AndroidColor.argb(210, 12, 14, 20)
                        style = Paint.Style.FILL
                    }
                    canvas.drawRect(0f, pillTop, w.toFloat(), pillBottom, pillPaint)
                    drawShrinkToFitLabel(
                        canvas = canvas,
                        label = cleanLabel,
                        cx = cx,
                        baselineY = (pillTop + pillBottom) * 0.5f + 16f,
                        maxWidth = innerR * 1.45f,
                        startSize = 46f,
                        color = AndroidColor.WHITE,
                        minSize = 14f
                    )
                }
                canvas.restore()

                val accentRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AndroidColor.rgb(0, 229, 255)
                    style = Paint.Style.STROKE
                    strokeWidth = 10f
                }
                canvas.drawCircle(cx, cy, innerR, accentRing)
                resultBitmap
            }

            StickerFormat.BUMPER_SLAP -> {
                val resultBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(resultBitmap)
                val pad = 20f
                val outerRect = android.graphics.RectF(pad, pad, w - pad, h - pad)

                val whitePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AndroidColor.WHITE
                    style = Paint.Style.FILL
                }
                canvas.drawRoundRect(outerRect, 36f, 36f, whitePaint)

                val innerRect = android.graphics.RectF(pad + 18f, pad + 18f, w - pad - 18f, h - pad - 18f)
                val artBitmap = createBitmap(config, width = w - 76, height = h - 76, isTransparent = false, context = context)
                canvas.save()
                val clipPath = Path().apply { addRoundRect(innerRect, 24f, 24f, Path.Direction.CW) }
                canvas.clipPath(clipPath)
                canvas.drawBitmap(artBitmap, Rect(0, 0, artBitmap.width, artBitmap.height), innerRect, null)
                if (hasLabel) {
                    val stripPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = AndroidColor.argb(220, 12, 14, 22)
                        style = Paint.Style.FILL
                    }
                    canvas.drawRect(innerRect.left, innerRect.bottom - 76f, innerRect.right, innerRect.bottom, stripPaint)
                    drawShrinkToFitLabel(
                        canvas = canvas,
                        label = cleanLabel,
                        cx = w / 2f,
                        baselineY = innerRect.bottom - 22f,
                        maxWidth = innerRect.width() - 80f,
                        startSize = 42f,
                        color = AndroidColor.WHITE,
                        minSize = 14f
                    )
                }
                canvas.restore()

                val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AndroidColor.rgb(24, 26, 36)
                    style = Paint.Style.STROKE
                    strokeWidth = 6f
                }
                canvas.drawRoundRect(innerRect, 24f, 24f, rimPaint)
                resultBitmap
            }

            StickerFormat.THERMAL_LABEL -> {
                val resultBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(resultBitmap)
                val margin = 24f
                val cardRect = android.graphics.RectF(margin, margin, w - margin, h - margin)

                val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AndroidColor.rgb(248, 248, 244)
                    style = Paint.Style.FILL
                }
                canvas.drawRoundRect(cardRect, 22f, 22f, bgPaint)

                val blackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AndroidColor.rgb(18, 18, 22)
                    style = Paint.Style.FILL
                }
                canvas.drawRect(margin + 20f, margin + 20f, w - margin - 20f, margin + 120f, blackPaint)

                val headerText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AndroidColor.WHITE
                    textSize = 46f
                    isFakeBoldText = true
                    letterSpacing = 0.1f
                }
                canvas.drawText("PRIORITY SLAP // 228 EXPRESS", margin + 46f, margin + 86f, headerText)

                // Graffiti artwork on white thermal center
                val artH = if (hasLabel) h - 350 else h - 300
                val artBottom = if (hasLabel) (h - margin - 165f).toInt() else (h - margin - 115f).toInt()
                val artBitmap = createBitmap(config, width = w - 120, height = artH, isTransparent = true, context = context)
                val dstRect = Rect((margin + 36f).toInt(), (margin + 140f).toInt(), (w - margin - 36f).toInt(), artBottom)
                canvas.drawBitmap(artBitmap, Rect(0, 0, artBitmap.width, artBitmap.height), dstRect, null)

                if (hasLabel) {
                    drawShrinkToFitLabel(
                        canvas = canvas,
                        label = cleanLabel,
                        cx = w / 2f,
                        baselineY = h - margin - 108f,
                        maxWidth = w - margin * 2f - 80f,
                        startSize = 46f,
                        color = AndroidColor.rgb(18, 18, 22),
                        minSize = 14f
                    )
                }

                // Barcode stripes along the bottom
                val barTop = h - margin - 92f
                val barBottom = h - margin - 26f
                var bx = margin + 42f
                val rng = Random(228L)
                while (bx < w - margin - 52f) {
                    val bw = 4f + rng.nextInt(14)
                    canvas.drawRect(bx, barTop, bx + bw, barBottom, blackPaint)
                    bx += bw + 6f + rng.nextInt(10)
                }

                val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AndroidColor.rgb(18, 18, 22)
                    style = Paint.Style.STROKE
                    strokeWidth = 6f
                }
                canvas.drawRoundRect(cardRect, 22f, 22f, outline)
                resultBitmap
            }
        }
    }

    private fun saveBitmapToGallery(
        context: Context,
        bitmap: Bitmap,
        fileName: String
    ): Result<Uri> {
        return try {
            val contentValues = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/GraffitiCreator")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues)
                ?: return Result.failure(Exception("Unable to create media store record"))
            resolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                contentValues.clear()
                contentValues.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, contentValues, null, null)
            }
            Result.success(uri)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Saves any chosen [StickerFormat] PNG to `Pictures/GraffitiCreator`.
     */
    fun saveStickerToGallery(
        context: Context,
        config: GraffitiConfig,
        format: StickerFormat
    ): Result<Uri> = saveStickerToGallery(context, config, format, "")

    fun saveStickerToGallery(
        context: Context,
        config: GraffitiConfig,
        format: StickerFormat,
        customLabel: String = ""
    ): Result<Uri> {
        return try {
            val bitmap = createFormattedStickerBitmap(config, context, format, customLabel)
            val fileName = "sticker_${format.id}_${System.currentTimeMillis()}.png"
            saveBitmapToGallery(context, bitmap, fileName)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun saveFreehandStickerToGallery(
        context: Context,
        sourceBitmap: Bitmap,
        format: StickerFormat,
        customLabel: String = ""
    ): Result<Uri> {
        return try {
            if (sourceBitmap.isRecycled) {
                return Result.failure(IllegalStateException("Source artwork bitmap is recycled"))
            }
            val bitmap = createFormattedStickerFromBitmap(sourceBitmap, format, customLabel)
            val fileName = "sticker_freehand_${format.id}_${System.currentTimeMillis()}.png"
            saveBitmapToGallery(context, bitmap, fileName)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Generates a printable A4 kiss-cut Sticker Sheet PDF (default 6-up) in the selected [StickerFormat]
     * with optional dashed cut lines and saves it to `Downloads/GraffitiCreator`.
     */
    fun saveStickerSheetPdf(
        context: Context,
        config: GraffitiConfig,
        format: StickerFormat
    ): Result<Uri> = saveStickerSheetPdf(
        context = context,
        config = config,
        format = format,
        layout = StickerSheetLayout.UP_6,
        customLabel = "",
        sourceBitmap = null,
        showCutGuides = true,
        saveToCacheOnly = false
    )

    fun saveStickerSheetPdf(
        context: Context,
        config: GraffitiConfig,
        format: StickerFormat,
        layout: StickerSheetLayout = StickerSheetLayout.UP_6,
        customLabel: String = "",
        sourceBitmap: Bitmap? = null,
        showCutGuides: Boolean = true,
        saveToCacheOnly: Boolean = false
    ): Result<Uri> {
        val pdfDoc = PdfDocument()
        return try {
            if (sourceBitmap != null && sourceBitmap.isRecycled) {
                return Result.failure(IllegalStateException("Source artwork bitmap is recycled"))
            }

            val pageWidth = 595
            val pageHeight = 842
            val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, 1).create()
            val page = pdfDoc.startPage(pageInfo)
            val canvas = page.canvas

            // Clear vinyl uses zero opaque fill so clear sticker film printers lay ink only on artwork + cut guides
            if (format != StickerFormat.CLEAR_VINYL) {
                canvas.drawColor(AndroidColor.WHITE)
            }

            val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = AndroidColor.rgb(20, 22, 32)
                textSize = 13f
                isFakeBoldText = true
                letterSpacing = 0.06f
            }
            val sheetKind = if (format == StickerFormat.CLEAR_VINYL) {
                "CLEAR TRANSPARENT VINYL SHEET"
            } else {
                "PRINTABLE STICKER SHEET (${format.displayName.uppercase()})"
            }
            canvas.drawText("PROJECT GRAFFITI PRO • $sheetKind", 36f, 42f, headerPaint)

            val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = AndroidColor.rgb(100, 108, 128)
                textSize = 9f
            }
            val tagName = when {
                customLabel.isNotBlank() -> customLabel.trim().uppercase()
                sourceBitmap != null -> "FREEHAND PIECE"
                config.text.trim().isNotEmpty() -> config.text.trim().uppercase()
                else -> "GRAFFITI"
            }
            canvas.drawText(
                "TAG: $tagName • ${layout.label.uppercase()} KISS-CUT VINYL LAYOUT (A4 300 DPI READY)",
                36f,
                58f,
                subPaint
            )

            val stickerBitmap = if (sourceBitmap != null) {
                createFormattedStickerFromBitmap(sourceBitmap, format, customLabel)
            } else {
                createFormattedStickerBitmap(config, context, format, customLabel)
            }
            val cutPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = AndroidColor.rgb(160, 168, 185)
                style = Paint.Style.STROKE
                strokeWidth = 1f
                pathEffect = android.graphics.DashPathEffect(floatArrayOf(6f, 4f), 0f)
            }

            val cells = computeStickerSheetCells(layout)
            val innerPad = if (layout == StickerSheetLayout.UP_1) 16f else 10f
            for (cell in cells) {
                val aspect = stickerBitmap.width.toFloat() / stickerBitmap.height.toFloat()
                var drawW = (cell.width() - innerPad * 2f).coerceAtLeast(1f)
                var drawH = drawW / aspect
                val maxH = (cell.height() - innerPad * 2f).coerceAtLeast(1f)
                if (drawH > maxH) {
                    drawH = maxH
                    drawW = drawH * aspect
                }
                val dx = cell.left + (cell.width() - drawW) / 2f
                val dy = cell.top + (cell.height() - drawH) / 2f
                val dstRect = Rect(dx.toInt(), dy.toInt(), (dx + drawW).toInt(), (dy + drawH).toInt())
                canvas.drawBitmap(stickerBitmap, Rect(0, 0, stickerBitmap.width, stickerBitmap.height), dstRect, null)
                if (showCutGuides) {
                    canvas.drawRoundRect(cell, 10f, 10f, cutPaint)
                }
            }

            canvas.drawText("Cut along dashed guides • Project Graffiti Pro Studio", 36f, pageHeight - 20f, subPaint)
            pdfDoc.finishPage(page)

            if (saveToCacheOnly) {
                val docsDir = File(context.cacheDir, "documents").apply { mkdirs() }
                val staleCutoffMs = System.currentTimeMillis() - 600_000L
                docsDir.listFiles()?.forEach { file ->
                    if (file.name.startsWith("sticker_sheet_") && file.name.endsWith(".pdf") && file.lastModified() < staleCutoffMs) {
                        file.delete()
                    }
                }
                val fileName = "sticker_sheet_${format.id}_${layout.name}_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}.pdf"
                val outFile = File(docsDir, fileName)
                FileOutputStream(outFile).use { out ->
                    pdfDoc.writeTo(out)
                }
                val uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    outFile
                )
                return Result.success(uri)
            }

            val cleanWord = tagName.replace(Regex("[^a-zA-Z0-9]"), "_").take(20)
            val fileName = "sticker_sheet_${format.id}_${layout.name}_${cleanWord}_${System.currentTimeMillis()}.pdf"
            val contentValues = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/GraffitiCreator")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                } else {
                    MediaStore.Files.getContentUri("external")
                },
                contentValues
            ) ?: return Result.failure(Exception("Unable to create sticker sheet PDF"))

            resolver.openOutputStream(uri)?.use { out ->
                pdfDoc.writeTo(out)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                contentValues.clear()
                contentValues.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, contentValues, null, null)
            }
            Result.success(uri)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            try {
                pdfDoc.close()
            } catch (_: Throwable) {
            }
        }
    }

    /**
     * Prints a sticker sheet PDF directly using Android's [PrintManager].
     */
    fun printStickerSheet(
        context: Context,
        pdfUri: Uri,
        jobName: String = "Project Graffiti Sticker Sheet"
    ): Result<Unit> {
        return try {
            var curContext: Context? = context
            var activity: Activity? = null
            while (curContext is ContextWrapper) {
                if (curContext is Activity) {
                    activity = curContext
                    break
                }
                curContext = curContext.baseContext
            }
            val hostContext = activity ?: context
            val printManager = hostContext.getSystemService(Context.PRINT_SERVICE) as? PrintManager
                ?: return Result.failure(IllegalStateException("Print service unavailable on this device"))

            val adapter = object : PrintDocumentAdapter() {
                override fun onLayout(
                    oldAttributes: PrintAttributes?,
                    newAttributes: PrintAttributes?,
                    cancellationSignal: CancellationSignal?,
                    callback: LayoutResultCallback?,
                    extras: Bundle?
                ) {
                    if (cancellationSignal?.isCanceled == true) {
                        callback?.onLayoutCancelled()
                        return
                    }
                    val info = PrintDocumentInfo.Builder(jobName)
                        .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                        .setPageCount(1)
                        .build()
                    callback?.onLayoutFinished(info, true)
                }

                override fun onWrite(
                    pages: Array<out PageRange>?,
                    destination: ParcelFileDescriptor?,
                    cancellationSignal: CancellationSignal?,
                    callback: WriteResultCallback?
                ) {
                    if (cancellationSignal?.isCanceled == true) {
                        callback?.onWriteCancelled()
                        return
                    }
                    if (destination == null) {
                        callback?.onWriteFailed("Missing print output destination")
                        return
                    }
                    try {
                        hostContext.contentResolver.openInputStream(pdfUri)?.use { input ->
                            FileOutputStream(destination.fileDescriptor).use { output ->
                                input.copyTo(output)
                            }
                        } ?: run {
                            callback?.onWriteFailed("Unable to open sticker sheet PDF")
                            return
                        }
                        callback?.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                    } catch (t: Throwable) {
                        callback?.onWriteFailed(t.message ?: "Print write failed")
                    }
                }
            }

            printManager.print(jobName, adapter, PrintAttributes.Builder().build())
            Result.success(Unit)
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    /**
     * Saves the graffiti design to the public Pictures gallery (MediaStore).
     */
    fun saveToGallery(
        context: Context,
        config: GraffitiConfig,
        isTransparent: Boolean = false,
        addWatermark: Boolean = false,
        isSticker: Boolean = false
    ): Result<Uri> {
        return try {
            val bitmap = if (isSticker) {
                createDieCutStickerBitmap(config, context, width = 1440, height = 1080)
            } else {
                createBitmap(config, width = 1440, height = 1080, isTransparent = isTransparent, context = context)
            }

            if (addWatermark && !isTransparent && !isSticker) {
                val canvas = Canvas(bitmap)
                drawWatermarkStrip(canvas, bitmap.width, bitmap.height)
            }

            val prefix = if (isSticker) "sticker_" else "graffiti_"
            val fileName = "${prefix}${System.currentTimeMillis()}.png"

            val contentValues = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/GraffitiCreator")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }

            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues)
                ?: return Result.failure(Exception("Unable to create media store record"))

            resolver.openOutputStream(uri)?.use { outStream: OutputStream ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, outStream)
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                contentValues.clear()
                contentValues.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, contentValues, null, null)
            }

            Result.success(uri)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Generates a temporary image file and returns its content Uri via FileProvider for sharing.
     */
    fun createShareUri(
        context: Context,
        config: GraffitiConfig,
        isTransparent: Boolean = false,
        addWatermark: Boolean = false,
        isSticker: Boolean = false
    ): Uri? {
        return try {
            val bitmap = if (isSticker) {
                createDieCutStickerBitmap(config, context, width = 1200, height = 900)
            } else {
                createBitmap(config, width = 1200, height = 900, isTransparent = isTransparent, context = context)
            }

            if (addWatermark && !isTransparent && !isSticker) {
                val canvas = Canvas(bitmap)
                drawWatermarkStrip(canvas, bitmap.width, bitmap.height)
            }

            val cacheDir = File(context.cacheDir, "images").apply { mkdirs() }
            val shareFile = File(cacheDir, if (isSticker) "share_sticker.png" else "share_graffiti.png")
            FileOutputStream(shareFile).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                shareFile
            )
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    private fun createBitmapShareUri(
        context: Context,
        bitmap: Bitmap,
        fileName: String
    ): Uri? {
        return try {
            val cacheDir = File(context.cacheDir, "images").apply { mkdirs() }
            val shareFile = File(cacheDir, fileName)
            FileOutputStream(shareFile).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                shareFile
            )
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    /**
     * Generates a temporary PNG for the chosen [StickerFormat] (e.g. Clear Sticker)
     * and returns its content Uri via FileProvider for native Share Sheet sharing.
     */
    fun createStickerShareUri(
        context: Context,
        config: GraffitiConfig,
        format: StickerFormat
    ): Uri? = createStickerShareUri(context, config, format, "")

    fun createStickerShareUri(
        context: Context,
        config: GraffitiConfig,
        format: StickerFormat,
        customLabel: String = ""
    ): Uri? {
        return try {
            val bitmap = createFormattedStickerBitmap(config, context, format, customLabel)
            createBitmapShareUri(context, bitmap, "share_sticker_${format.id}.png")
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    fun createFreehandStickerShareUri(
        context: Context,
        sourceBitmap: Bitmap,
        format: StickerFormat,
        customLabel: String = ""
    ): Uri? {
        return try {
            if (sourceBitmap.isRecycled) return null
            val bitmap = createFormattedStickerFromBitmap(sourceBitmap, format, customLabel)
            createBitmapShareUri(context, bitmap, "share_freehand_sticker_${format.id}.png")
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    /**
     * Generates a printable PDF poster with high-res graffiti artwork and saves to Downloads.
     */
    fun saveToPdf(
        context: Context,
        config: GraffitiConfig,
        addWatermark: Boolean = false
    ): Result<Uri> {
        return try {
            val pdfDoc = PdfDocument()
            val pageWidth = 595
            val pageHeight = 842
            val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, 1).create()
            val page = pdfDoc.startPage(pageInfo)
            val canvas = page.canvas

            // Page Background: Dark Studio Theme
            canvas.drawColor(AndroidColor.rgb(18, 20, 28))

            val paint = Paint(Paint.ANTI_ALIAS_FLAG)

            // Header Banner Bars (Neon accents)
            paint.color = AndroidColor.rgb(255, 80, 180)
            canvas.drawRect(0f, 0f, pageWidth.toFloat(), 12f, paint)

            paint.color = AndroidColor.rgb(0, 220, 255)
            canvas.drawRect(0f, 12f, pageWidth.toFloat(), 16f, paint)

            // Header Text
            paint.color = AndroidColor.WHITE
            paint.textSize = 22f
            paint.isFakeBoldText = true
            paint.letterSpacing = 0.08f
            canvas.drawText("PROJECT GRAFFITI", 40f, 58f, paint)

            paint.color = AndroidColor.rgb(150, 155, 175)
            paint.textSize = 10f
            paint.isFakeBoldText = false
            paint.letterSpacing = 0.05f
            val dateStr = SimpleDateFormat("MMMM d, yyyy • h:mm a", Locale.getDefault()).format(Date())
            canvas.drawText("PRINTABLE STREET ART POSTER • $dateStr", 40f, 78f, paint)

            // Tag Name Highlight
            val tagText = "TAG: " + if (config.text.trim().isEmpty()) "GRAFFITI" else config.text.trim().uppercase()
            paint.color = AndroidColor.rgb(255, 220, 0)
            paint.textSize = 14f
            paint.isFakeBoldText = true
            canvas.drawText(tagText, 40f, 108f, paint)

            // Artwork Frame Area
            val frameLeft = 40f
            val frameTop = 125f
            val frameWidth = pageWidth - 80f // 515f
            val frameHeight = 386f
            val frameRight = frameLeft + frameWidth
            val frameBottom = frameTop + frameHeight

            // Outer border for artwork
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3f
            paint.color = AndroidColor.rgb(42, 45, 62)
            canvas.drawRect(frameLeft - 2f, frameTop - 2f, frameRight + 2f, frameBottom + 2f, paint)

            // Render high-res graffiti bitmap and draw inside frame
            val artBitmap = createBitmap(config, width = 1200, height = 900, isTransparent = false, context = context)
            val srcRect = Rect(0, 0, artBitmap.width, artBitmap.height)
            val dstRect = Rect(frameLeft.toInt(), frameTop.toInt(), frameRight.toInt(), frameBottom.toInt())
            paint.style = Paint.Style.FILL
            canvas.drawBitmap(artBitmap, srcRect, dstRect, paint)

            // Specs Card underneath
            val cardTop = frameBottom + 25f
            paint.color = AndroidColor.rgb(27, 29, 40)
            canvas.drawRoundRect(frameLeft, cardTop, frameRight, cardTop + 135f, 12f, 12f, paint)

            paint.color = AndroidColor.rgb(0, 220, 255)
            paint.textSize = 13f
            paint.isFakeBoldText = true
            canvas.drawText("PIECE SPECIFICATIONS", frameLeft + 20f, cardTop + 30f, paint)

            paint.color = AndroidColor.rgb(215, 220, 235)
            paint.textSize = 10.5f
            paint.isFakeBoldText = false
            val fontStyleStr = "Letter Style: ${config.fontStyle.displayName} (Slant: ${if (config.lean) "ON" else "OFF"})"
            canvas.drawText(fontStyleStr, frameLeft + 20f, cardTop + 55f, paint)

            val fillObj = GraffitiPalettes.FILLS.getOrElse(config.fillColorIndex) { GraffitiPalettes.FILLS[0] }
            val gradObj = GraffitiPalettes.FILLS.getOrElse(config.gradientColorIndex) { GraffitiPalettes.FILLS[0] }
            val colorStr = if (config.isGradient) {
                "Colors: ${fillObj.name} to ${gradObj.name} Gradient"
            } else {
                "Colors: ${fillObj.name} Solid"
            }
            canvas.drawText(colorStr, frameLeft + 20f, cardTop + 75f, paint)

            val outlineObj = GraffitiPalettes.OUTLINES.getOrElse(config.outlineColorIndex) { GraffitiPalettes.OUTLINES[0] }
            val outlineStr = "Outline: ${outlineObj.name} (${config.outlineThickness.toInt()}px) • 3D Block: ${config.shadowDepth.toInt()}px"
            canvas.drawText(outlineStr, frameLeft + 20f, cardTop + 95f, paint)

            val wallObj = GraffitiPalettes.WALLS.getOrElse(config.wallIndex) { GraffitiPalettes.WALLS[0] }
            val effectsStr = "Wall: ${wallObj.name} • Splatters: ${if (config.splats) "ON" else "OFF"} • Drips: ${if (config.drips) "ON" else "OFF"} • 3D Shine: ${if (config.highlights) "ON" else "OFF"}"
            canvas.drawText(effectsStr, frameLeft + 20f, cardTop + 115f, paint)

            // Footer notes
            if (addWatermark) {
                paint.color = AndroidColor.rgb(255, 220, 0)
                paint.textSize = 10.5f
                paint.isFakeBoldText = true
                paint.letterSpacing = 0.08f
                canvas.drawText("CREATED WITH PROJECT GRAFFITI • GOOGLE PLAY", 40f, pageHeight - 35f, paint)
            } else {
                paint.color = AndroidColor.rgb(100, 105, 125)
                paint.textSize = 9f
                paint.isFakeBoldText = false
                canvas.drawText("PROJECT GRAFFITI PRO STUDIO • FULL PRINT & COMMERCIAL RIGHTS", 40f, pageHeight - 35f, paint)
            }

            paint.color = AndroidColor.rgb(255, 80, 180)
            canvas.drawRect(0f, pageHeight - 6f, pageWidth.toFloat(), pageHeight.toFloat(), paint)

            pdfDoc.finishPage(page)

            // Save to Downloads
            val cleanWord = (if (config.text.trim().isEmpty()) "GRAFFITI" else config.text.trim())
                .replace(Regex("[^a-zA-Z0-9]"), "_")
                .take(20)
            val fileName = "graffiti_${cleanWord}_${System.currentTimeMillis()}.pdf"

            val contentValues = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/GraffitiCreator")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
            }

            val resolver = context.contentResolver
            val uri = resolver.insert(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                } else {
                    MediaStore.Files.getContentUri("external")
                },
                contentValues
            ) ?: return Result.failure(Exception("Unable to create PDF in Downloads folder"))

            resolver.openOutputStream(uri)?.use { out ->
                pdfDoc.writeTo(out)
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                contentValues.clear()
                contentValues.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, contentValues, null, null)
            }

            pdfDoc.close()
            Result.success(uri)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Generates a temporary PDF file and returns its content Uri via FileProvider for sharing.
     */
    fun createPdfShareUri(
        context: Context,
        config: GraffitiConfig,
        addWatermark: Boolean = false
    ): Uri? {
        return try {
            val pdfDoc = PdfDocument()
            val pageWidth = 595
            val pageHeight = 842
            val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, 1).create()
            val page = pdfDoc.startPage(pageInfo)
            val canvas = page.canvas

            canvas.drawColor(AndroidColor.rgb(18, 20, 28))
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)

            paint.color = AndroidColor.rgb(255, 80, 180)
            canvas.drawRect(0f, 0f, pageWidth.toFloat(), 12f, paint)
            paint.color = AndroidColor.rgb(0, 220, 255)
            canvas.drawRect(0f, 12f, pageWidth.toFloat(), 16f, paint)

            paint.color = AndroidColor.WHITE
            paint.textSize = 22f
            paint.isFakeBoldText = true
            canvas.drawText("PROJECT GRAFFITI", 40f, 58f, paint)

            val tagText = "TAG: " + if (config.text.trim().isEmpty()) "GRAFFITI" else config.text.trim().uppercase()
            paint.color = AndroidColor.rgb(255, 220, 0)
            paint.textSize = 14f
            canvas.drawText(tagText, 40f, 95f, paint)

            val frameLeft = 40f
            val frameTop = 115f
            val frameWidth = pageWidth - 80f
            val frameHeight = 386f
            val artBitmap = createBitmap(config, width = 1200, height = 900, isTransparent = false, context = context)
            canvas.drawBitmap(artBitmap, Rect(0, 0, artBitmap.width, artBitmap.height), Rect(frameLeft.toInt(), frameTop.toInt(), (frameLeft + frameWidth).toInt(), (frameTop + frameHeight).toInt()), paint)

            val cardTop = frameTop + frameHeight + 25f
            paint.color = AndroidColor.rgb(27, 29, 40)
            canvas.drawRoundRect(frameLeft, cardTop, frameLeft + frameWidth, cardTop + 120f, 12f, 12f, paint)

            paint.color = AndroidColor.rgb(0, 220, 255)
            paint.textSize = 13f
            paint.isFakeBoldText = true
            canvas.drawText("STREET ART SPECS", frameLeft + 20f, cardTop + 30f, paint)

            paint.color = AndroidColor.rgb(215, 220, 235)
            paint.textSize = 10f
            paint.isFakeBoldText = false
            canvas.drawText("Letter Style: ${config.fontStyle.displayName}", frameLeft + 20f, cardTop + 55f, paint)
            canvas.drawText("Outline: ${config.outlineThickness.toInt()}px • 3D Block: ${config.shadowDepth.toInt()}px", frameLeft + 20f, cardTop + 75f, paint)
            canvas.drawText("Wall: ${GraffitiPalettes.WALLS.getOrElse(config.wallIndex) { GraffitiPalettes.WALLS[0] }.name}", frameLeft + 20f, cardTop + 95f, paint)

            if (addWatermark) {
                paint.color = AndroidColor.rgb(255, 220, 0)
                paint.textSize = 10f
                paint.isFakeBoldText = true
                paint.letterSpacing = 0.08f
                canvas.drawText("CREATED WITH PROJECT GRAFFITI • GOOGLE PLAY", 40f, pageHeight - 35f, paint)
            } else {
                paint.color = AndroidColor.rgb(100, 105, 125)
                paint.textSize = 9f
                paint.isFakeBoldText = false
                canvas.drawText("PROJECT GRAFFITI PRO STUDIO • FULL PRINT RIGHTS", 40f, pageHeight - 35f, paint)
            }

            pdfDoc.finishPage(page)

            val cacheDir = File(context.cacheDir, "documents").apply { mkdirs() }
            val cleanWord = (if (config.text.trim().isEmpty()) "graffiti" else config.text.trim())
                .replace(Regex("[^a-zA-Z0-9]"), "_")
            val pdfFile = File(cacheDir, "graffiti_${cleanWord}.pdf")
            FileOutputStream(pdfFile).use { out ->
                pdfDoc.writeTo(out)
            }
            pdfDoc.close()

            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                pdfFile
            )
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    // =========================================================================
    // STYLE-SPECIFIC SPECIAL EFFECTS (Matching reference image)
    // =========================================================================
    private fun drawSpecialStyleEffects(
        canvas: Canvas,
        textX: Float,
        textY: Float,
        textWidth: Float,
        textHeight: Float,
        textSize: Float,
        cleanText: String,
        config: GraffitiConfig,
        textPaint: Paint
    ) {
        when (config.masterStyleId) {
            "purple_chrome" -> {
                // Metallic Specular Chrome Band across letters
                val chromePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = textPaint.typeface
                    isFakeBoldText = textPaint.isFakeBoldText
                    textSkewX = textPaint.textSkewX
                    this.textSize = textPaint.textSize
                    style = Paint.Style.STROKE
                    strokeWidth = 5f
                    color = AndroidColor.argb(190, 255, 255, 255)
                }
                // Draw specular chrome line across the upper 3rd
                canvas.drawText(cleanText, textX, textY - textHeight * 0.28f, chromePaint)

                // Toxic lime droplet accents
                val limePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AndroidColor.rgb(140, 255, 80)
                    style = Paint.Style.FILL
                }
                canvas.drawCircle(textX + textWidth * 0.15f, textY + 12f, 4f, limePaint)
                canvas.drawCircle(textX + textWidth * 0.45f, textY + 16f, 3f, limePaint)
                canvas.drawCircle(textX + textWidth * 0.78f, textY + 14f, 4.5f, limePaint)
            }
            "bubble_pop" -> {
                // Playful bubble dots inside letters
                val bubblePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.FILL
                    color = AndroidColor.argb(160, 255, 240, 100) // Sunny bubble dots
                }
                val rng = Random(config.splatSeed.toLong())
                val dotCount = (cleanText.length * 4).coerceIn(8, 30)
                for (i in 0 until dotCount) {
                    val bx = textX + rng.nextFloat() * textWidth * 0.9f
                    val by = textY - rng.nextFloat() * textHeight * 0.75f
                    val br = rng.nextFloat() * 6f + 3f
                    canvas.drawCircle(bx, by, br, bubblePaint)
                }

                // Electric Cyan Aerosol Overspray Halo
                val auraPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = textPaint.typeface
                    isFakeBoldText = textPaint.isFakeBoldText
                    textSkewX = textPaint.textSkewX
                    this.textSize = textPaint.textSize
                    style = Paint.Style.STROKE
                    strokeWidth = config.outlineThickness * 1.6f
                    color = AndroidColor.argb(70, 0, 220, 255)
                }
                canvas.drawText(cleanText, textX, textY, auraPaint)
            }
            "rust_freight" -> {
                // Distressed Weathered Scratches
                val scratchPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    color = AndroidColor.argb(140, 40, 50, 60)
                    strokeWidth = 2.5f
                }
                val rng = Random((config.splatSeed + 12).toLong())
                for (i in 0 until 12) {
                    val sx = textX + rng.nextFloat() * textWidth
                    val sy = textY - rng.nextFloat() * textHeight
                    canvas.drawLine(sx, sy, sx + 18f, sy - 8f, scratchPaint)
                }
                // Industrial Bolts
                val boltPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.FILL
                    color = AndroidColor.rgb(180, 190, 205)
                }
                canvas.drawCircle(textX + 10f, textY - textHeight * 0.8f, 3.5f, boltPaint)
                canvas.drawCircle(textX + textWidth - 10f, textY - textHeight * 0.8f, 3.5f, boltPaint)
            }
            "cosmic_galaxy" -> {
                // Twinkling Star Clusters & Cosmic Nebulae
                val starPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.FILL
                    color = AndroidColor.WHITE
                }
                val rng = Random((config.splatSeed + 99).toLong())
                for (i in 0 until 24) {
                    val sx = textX + rng.nextFloat() * textWidth
                    val sy = textY - rng.nextFloat() * textHeight * 0.9f
                    val size = rng.nextFloat() * 3.5f + 1.5f
                    canvas.drawCircle(sx, sy, size, starPaint)
                    if (i % 4 == 0) {
                        // 4-point star glint
                        canvas.drawLine(sx - 8f, sy, sx + 8f, sy, starPaint)
                        canvas.drawLine(sx, sy - 8f, sx, sy + 8f, starPaint)
                    }
                }
            }
            "emerald_gold" -> {
                // Polished 3D Gold Corner Flares
                val flarePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.FILL
                    color = AndroidColor.rgb(255, 235, 140)
                }
                val corners = listOf(
                    Pair(textX + 15f, textY - textHeight * 0.85f),
                    Pair(textX + textWidth * 0.48f, textY - textHeight * 0.9f),
                    Pair(textX + textWidth - 12f, textY - textHeight * 0.85f),
                    Pair(textX + textWidth * 0.82f, textY + 6f)
                )
                for ((fx, fy) in corners) {
                    canvas.drawCircle(fx, fy, 4f, flarePaint)
                    val glintStroke = Paint(flarePaint).apply { strokeWidth = 2.5f }
                    canvas.drawLine(fx - 14f, fy, fx + 14f, fy, glintStroke)
                    canvas.drawLine(fx, fy - 14f, fx, fy + 14f, glintStroke)
                }
            }
            "times_square_neon", "TIMES_SQUARE_NEON" -> {
                // Multi-layered Electric Neon Glow Halo
                val neonCyanPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = textPaint.typeface
                    isFakeBoldText = textPaint.isFakeBoldText
                    textSkewX = textPaint.textSkewX
                    this.textSize = textPaint.textSize
                    style = Paint.Style.STROKE
                    strokeWidth = config.outlineThickness * 2.2f
                    color = AndroidColor.argb(55, 0, 220, 255)
                }
                canvas.drawText(cleanText, textX, textY, neonCyanPaint)

                val neonPinkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = textPaint.typeface
                    isFakeBoldText = textPaint.isFakeBoldText
                    textSkewX = textPaint.textSkewX
                    this.textSize = textPaint.textSize
                    style = Paint.Style.STROKE
                    strokeWidth = config.outlineThickness * 1.5f
                    color = AndroidColor.argb(80, 255, 80, 180)
                }
                canvas.drawText(cleanText, textX, textY, neonPinkPaint)

                // Downtown neon starbursts
                val starPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AndroidColor.WHITE
                    style = Paint.Style.FILL
                }
                drawSparkleStar(canvas, textX + textWidth * 0.2f, textY - textHeight * 0.95f, textSize * 0.14f, starPaint)
                drawSparkleStar(canvas, textX + textWidth * 0.82f, textY - textHeight * 0.9f, textSize * 0.14f, starPaint)
            }
            "brooklyn_bubble", "BROOKLYN_BUBBLE" -> {
                // Street King Gold Crown sitting atop the first letter
                val crownPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AndroidColor.rgb(255, 220, 0)
                    style = Paint.Style.FILL
                }
                val crownStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AndroidColor.BLACK
                    style = Paint.Style.STROKE
                    strokeWidth = 3.5f
                }
                val cx = textX + textSize * 0.45f
                val cy = textY - textHeight * 0.98f
                val cw = textSize * 0.35f
                val ch = textSize * 0.25f

                val crownPath = Path().apply {
                    moveTo(cx - cw, cy + ch * 0.4f)
                    lineTo(cx + cw, cy + ch * 0.4f)
                    lineTo(cx + cw * 0.8f, cy - ch * 0.4f)
                    lineTo(cx + cw * 0.3f, cy)
                    lineTo(cx, cy - ch * 0.8f)
                    lineTo(cx - cw * 0.3f, cy)
                    lineTo(cx - cw * 0.8f, cy - ch * 0.4f)
                    close()
                }
                canvas.drawPath(crownPath, crownPaint)
                canvas.drawPath(crownPath, crownStroke)
                canvas.drawCircle(cx, cy - ch * 0.8f, 4f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.WHITE })
            }
            "soho_stencil", "SOHO_STENCIL" -> {
                // Aerosol Stencil cuts & High-velocity paint splatter
                val cutPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    color = AndroidColor.argb(180, 20, 20, 28)
                    strokeWidth = 4f
                }
                // Horizontal stencil bridge cuts through text
                canvas.drawLine(textX, textY - textHeight * 0.5f, textX + textWidth, textY - textHeight * 0.5f, cutPaint)

                // High-velocity splatter flecks
                val splatPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AndroidColor.rgb(255, 45, 85)
                    style = Paint.Style.FILL
                }
                val rng = Random((config.splatSeed + 77).toLong())
                for (i in 0 until 18) {
                    val sx = textX + rng.nextFloat() * textWidth
                    val sy = textY - rng.nextFloat() * textHeight
                    canvas.drawCircle(sx, sy, rng.nextFloat() * 4f + 1.5f, splatPaint)
                }
            }
            "harlem_sunset", "HARLEM_SUNSET" -> {
                // Golden Hour Sunset Rim Highlight & Amber Flare
                val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = textPaint.typeface
                    isFakeBoldText = textPaint.isFakeBoldText
                    textSkewX = textPaint.textSkewX
                    this.textSize = textPaint.textSize
                    style = Paint.Style.STROKE
                    strokeWidth = 3f
                    color = AndroidColor.argb(200, 255, 210, 100)
                }
                canvas.drawText(cleanText, textX - 2f, textY - 4f, rimPaint)

                val amberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AndroidColor.rgb(255, 160, 40)
                    style = Paint.Style.FILL
                }
                canvas.drawCircle(textX + textWidth * 0.5f, textY - textHeight * 1.05f, 6f, amberPaint)
                canvas.drawCircle(textX + textWidth * 0.5f, textY - textHeight * 1.05f, 2.5f, Paint().apply { color = AndroidColor.WHITE })
            }
            "subway_chrome", "SUBWAY_CHROME" -> {
                // 3D Specular Chrome Horizon Band & Cross Sparkles
                val chromePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = textPaint.typeface
                    isFakeBoldText = textPaint.isFakeBoldText
                    textSkewX = textPaint.textSkewX
                    this.textSize = textPaint.textSize
                    style = Paint.Style.STROKE
                    strokeWidth = 5.5f
                    color = AndroidColor.argb(210, 255, 255, 255)
                }
                canvas.drawText(cleanText, textX, textY - textHeight * 0.35f, chromePaint)

                // Brilliant 4-point chrome star flares
                val glintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AndroidColor.WHITE
                    style = Paint.Style.FILL
                }
                drawSparkleStar(canvas, textX + textWidth * 0.12f, textY - textHeight * 0.88f, textSize * 0.16f, glintPaint)
                drawSparkleStar(canvas, textX + textWidth * 0.52f, textY - textHeight * 0.95f, textSize * 0.18f, glintPaint)
                drawSparkleStar(canvas, textX + textWidth * 0.88f, textY - textHeight * 0.82f, textSize * 0.15f, glintPaint)
            }
            "nyc_bboy_burner", "NYC_BBOY_BURNER" -> {
                // Subway wholecar chrome specular shine & B-Boy boombox sparks
                val shinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = textPaint.typeface
                    isFakeBoldText = textPaint.isFakeBoldText
                    textSkewX = textPaint.textSkewX
                    this.textSize = textPaint.textSize
                    style = Paint.Style.STROKE
                    strokeWidth = 4.5f
                    color = AndroidColor.argb(220, 255, 255, 255)
                }
                canvas.drawText(cleanText, textX, textY - textHeight * 0.32f, shinePaint)

                val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AndroidColor.rgb(255, 80, 180)
                    style = Paint.Style.FILL
                }
                // B-boy dynamic hip-hop star glints
                drawSparkleStar(canvas, textX + textWidth * 0.15f, textY - textHeight * 0.92f, textSize * 0.16f, Paint().apply { color = AndroidColor.WHITE })
                drawSparkleStar(canvas, textX + textWidth * 0.82f, textY - textHeight * 0.9f, textSize * 0.18f, Paint().apply { color = AndroidColor.rgb(0, 220, 255) })
            }
            "la_lowrider_chicano", "LA_LOWRIDER_CHICANO" -> {
                // West Coast Chicano underline flourish & gold chain bevel gleam
                val scriptFlourish = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AndroidColor.rgb(255, 220, 0)
                    style = Paint.Style.STROKE
                    strokeWidth = 4.5f
                    strokeCap = Paint.Cap.ROUND
                }
                val path = Path().apply {
                    moveTo(textX + 10f, textY + 16f)
                    quadTo(textX + textWidth * 0.5f, textY + 34f, textX + textWidth - 8f, textY + 14f)
                }
                canvas.drawPath(path, scriptFlourish)
                // Gold gleam sparkle
                drawSparkleStar(canvas, textX + textWidth * 0.9f, textY - textHeight * 0.85f, textSize * 0.16f, Paint().apply { color = AndroidColor.rgb(255, 220, 0) })
            }
            "queensbridge_asphalt", "QUEENSBRIDGE_ASPHALT" -> {
                // Barbed wire scratches & gritty gunmetal bevels
                val barbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AndroidColor.argb(180, 200, 90, 40)
                    style = Paint.Style.STROKE
                    strokeWidth = 3f
                }
                canvas.drawLine(textX, textY - textHeight * 0.45f, textX + textWidth, textY - textHeight * 0.45f, barbPaint)
            }
            "bronx_sedgwick_jam", "BRONX_SEDGWICK_JAM" -> {
                // Golden 1970s block party starbursts & vinyl needle glints
                val goldGlint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AndroidColor.rgb(255, 215, 0)
                    style = Paint.Style.FILL
                }
                drawSparkleStar(canvas, textX + textWidth * 0.22f, textY - textHeight * 0.95f, textSize * 0.18f, goldGlint)
                drawSparkleStar(canvas, textX + textWidth * 0.74f, textY - textHeight * 0.92f, textSize * 0.18f, goldGlint)
            }
            "venice_boardwalk_vibe", "VENICE_BOARDWALK_VIBE" -> {
                // Sunset turquoise & orange aerosol mist halo
                val auraPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = textPaint.typeface
                    isFakeBoldText = textPaint.isFakeBoldText
                    textSkewX = textPaint.textSkewX
                    this.textSize = textPaint.textSize
                    style = Paint.Style.STROKE
                    strokeWidth = config.outlineThickness * 1.8f
                    color = AndroidColor.argb(60, 0, 220, 255)
                }
                canvas.drawText(cleanText, textX, textY, auraPaint)
            }
            "compton_south_central", "COMPTON_SOUTH_CENTRAL" -> {
                // Candy apple red specular highlight & gold pinstripe
                val candyShine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = textPaint.typeface
                    isFakeBoldText = textPaint.isFakeBoldText
                    textSkewX = textPaint.textSkewX
                    this.textSize = textPaint.textSize
                    style = Paint.Style.STROKE
                    strokeWidth = 4f
                    color = AndroidColor.argb(200, 255, 230, 230)
                }
                canvas.drawText(cleanText, textX, textY - textHeight * 0.3f, candyShine)
            }
        }
    }

    // =========================================================================
    // URBAN WALL BACKDROPS (Rooftop, Overpass, Train Yard)
    // =========================================================================
    private fun drawRooftopSkyline(canvas: Canvas, vw: Float, vh: Float) {
        // Sunset twilight gradient
        val skyPaint = Paint().apply {
            shader = LinearGradient(
                0f, 0f, 0f, vh,
                intArrayOf(
                    AndroidColor.rgb(24, 16, 42),   // Deep indigo
                    AndroidColor.rgb(78, 28, 64),   // Twilight magenta
                    AndroidColor.rgb(150, 60, 48),  // Amber horizon
                    AndroidColor.rgb(40, 30, 40)    // Rooftop deck
                ),
                floatArrayOf(0f, 0.45f, 0.75f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, vw, vh, skyPaint)

        // Skyscraper silhouettes in background
        val bldgPaint = Paint().apply {
            color = AndroidColor.argb(160, 15, 12, 28)
            style = Paint.Style.FILL
        }
        val windowPaint = Paint().apply {
            color = AndroidColor.argb(120, 255, 220, 140)
            style = Paint.Style.FILL
        }
        val bldgWidths = listOf(50f, 75f, 60f, 90f, 55f, 80f, 65f, 70f, 85f)
        var bx = 0f
        var bi = 0
        while (bx < vw) {
            val bw = bldgWidths[bi % bldgWidths.size]
            val bh = 80f + (bi * 27 % 140)
            val by = vh * 0.72f - bh
            canvas.drawRect(bx, by, bx + bw, vh * 0.72f, bldgPaint)
            // Yellow window dots
            for (wy in by.toInt() + 10 until (vh * 0.72f).toInt() - 10 step 18) {
                for (wx in bx.toInt() + 8 until (bx + bw).toInt() - 8 step 14) {
                    if ((wx + wy) % 3 == 0) {
                        canvas.drawRect(wx.toFloat(), wy.toFloat(), wx + 4f, wy + 6f, windowPaint)
                    }
                }
            }
            bx += bw + 8f
            bi++
        }

        // Rooftop brick parapet ledge
        val ledgePaint = Paint().apply {
            color = AndroidColor.rgb(45, 32, 38)
            style = Paint.Style.FILL
        }
        canvas.drawRect(0f, vh * 0.72f, vw, vh, ledgePaint)
    }

    private fun drawHighwayOverpass(canvas: Canvas, vw: Float, vh: Float) {
        // Concrete pillar background
        val concPaint = Paint().apply {
            shader = LinearGradient(
                0f, 0f, vw, vh,
                intArrayOf(AndroidColor.rgb(48, 52, 58), AndroidColor.rgb(36, 40, 44), AndroidColor.rgb(24, 26, 30)),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, vw, vh, concPaint)

        // Concrete texture speckling & formwork lines
        val seamPaint = Paint().apply {
            color = AndroidColor.rgb(20, 22, 26)
            strokeWidth = 3f
            style = Paint.Style.STROKE
        }
        canvas.drawLine(0f, vh * 0.33f, vw, vh * 0.33f, seamPaint)
        canvas.drawLine(0f, vh * 0.66f, vw, vh * 0.66f, seamPaint)
        canvas.drawLine(vw * 0.5f, 0f, vw * 0.5f, vh, seamPaint)

        // Overpass concrete header shadow at the top
        val shadowPaint = Paint().apply {
            shader = LinearGradient(
                0f, 0f, 0f, vh * 0.25f,
                intArrayOf(AndroidColor.argb(220, 10, 10, 15), AndroidColor.TRANSPARENT),
                null,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, vw, vh * 0.25f, shadowPaint)
    }

    private fun drawFreightYard(canvas: Canvas, vw: Float, vh: Float) {
        // Dusk rail yard sky
        val yardSky = Paint().apply {
            shader = LinearGradient(
                0f, 0f, 0f, vh,
                intArrayOf(
                    AndroidColor.rgb(42, 36, 48),
                    AndroidColor.rgb(65, 48, 42),
                    AndroidColor.rgb(32, 28, 26)
                ),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, vw, vh, yardSky)

        // Steel rail lines running across perspective
        val railPaint = Paint().apply {
            color = AndroidColor.rgb(180, 170, 160)
            strokeWidth = 5f
            style = Paint.Style.STROKE
        }
        val tiePaint = Paint().apply {
            color = AndroidColor.rgb(40, 32, 28)
            strokeWidth = 8f
            style = Paint.Style.STROKE
        }
        // Ballast gravel ground at bottom
        val groundY = vh * 0.78f
        val ballastPaint = Paint().apply { color = AndroidColor.rgb(38, 34, 30) }
        canvas.drawRect(0f, groundY, vw, vh, ballastPaint)

        // Wooden ties
        for (tx in 0 until vw.toInt() step 30) {
            canvas.drawLine(tx.toFloat(), groundY + 10f, tx.toFloat() + 15f, vh, tiePaint)
        }
        // Twin steel rails
        canvas.drawLine(0f, groundY + 25f, vw, groundY + 25f, railPaint)
        canvas.drawLine(0f, groundY + 55f, vw, groundY + 55f, railPaint)
    }

    private fun drawBboyNycStreet(canvas: Canvas, vw: Float, vh: Float, context: Context?) {
        // Try drawing photoreal street asset if available
        drawPhotorealAsset(canvas, vw, vh, R.drawable.urban_graffiti_wall_1790841814827, context)

        // Linoleum breakdance mat on sidewalk (bottom area)
        val matPaint = Paint().apply {
            shader = LinearGradient(
                0f, vh * 0.74f, 0f, vh,
                intArrayOf(AndroidColor.rgb(180, 160, 120), AndroidColor.rgb(140, 120, 85)),
                null,
                Shader.TileMode.CLAMP
            )
        }
        val matLeft = vw * 0.12f
        val matRight = vw * 0.88f
        canvas.drawRoundRect(matLeft, vh * 0.74f, matRight, vh * 0.98f, 8f, 8f, matPaint)

        // Checkerboard linoleum tiles on mat
        val tileLine = Paint().apply {
            color = AndroidColor.argb(80, 80, 60, 40)
            strokeWidth = 2f
        }
        for (x in (matLeft.toInt() until matRight.toInt() step 36)) {
            canvas.drawLine(x.toFloat(), vh * 0.74f, x.toFloat(), vh * 0.98f, tileLine)
        }

        // Vintage Boombox silhouette on the corner
        val radioPaint = Paint().apply {
            color = AndroidColor.argb(220, 25, 25, 32)
            style = Paint.Style.FILL
        }
        val rx = vw * 0.14f
        val ry = vh * 0.76f
        canvas.drawRoundRect(rx, ry, rx + 68f, ry + 38f, 6f, 6f, radioPaint)
        // Speakers
        val speakerPaint = Paint().apply {
            color = AndroidColor.argb(200, 50, 55, 70)
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        canvas.drawCircle(rx + 16f, ry + 22f, 11f, speakerPaint)
        canvas.drawCircle(rx + 52f, ry + 22f, 11f, speakerPaint)
        // Handle
        canvas.drawLine(rx + 14f, ry - 6f, rx + 54f, ry - 6f, speakerPaint)
    }

    private fun drawLaAlleyPalms(canvas: Canvas, vw: Float, vh: Float) {
        // California sunset gradient (twilight purple into warm orange horizon)
        val sunsetSky = Paint().apply {
            shader = LinearGradient(
                0f, 0f, 0f, vh * 0.7f,
                intArrayOf(
                    AndroidColor.rgb(55, 22, 68),   // Deep twilight purple
                    AndroidColor.rgb(160, 48, 72),  // Magenta
                    AndroidColor.rgb(235, 120, 50), // Golden California orange
                    AndroidColor.rgb(245, 180, 80)  // Golden hour haze
                ),
                floatArrayOf(0f, 0.4f, 0.75f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, vw, vh * 0.7f, sunsetSky)

        // Tall Palm Tree silhouettes on left and right
        val palmPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.argb(220, 18, 12, 24)
            style = Paint.Style.FILL
        }
        drawPalmTree(canvas, vw * 0.08f, vh * 0.68f, vh * 0.55f, palmPaint)
        drawPalmTree(canvas, vw * 0.92f, vh * 0.68f, vh * 0.5f, palmPaint)

        // Concrete alley wall & asphalt ground
        val wallPaint = Paint().apply {
            color = AndroidColor.rgb(42, 38, 44)
        }
        canvas.drawRect(0f, vh * 0.45f, vw, vh * 0.82f, wallPaint)
        drawConcreteTexture(canvas, vw, vh)

        val asphaltPaint = Paint().apply {
            color = AndroidColor.rgb(24, 22, 26)
        }
        canvas.drawRect(0f, vh * 0.82f, vw, vh, asphaltPaint)
    }

    private fun drawPalmTree(canvas: Canvas, x: Float, baseY: Float, height: Float, paint: Paint) {
        val trunkPaint = Paint(paint).apply {
            style = Paint.Style.STROKE
            strokeWidth = 7f
        }
        val topY = baseY - height
        canvas.drawLine(x, baseY, x + 6f, topY, trunkPaint)

        // Palm fronds radiating from top
        val frondPaint = Paint(paint).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        val angles = listOf(-1.1f, -0.7f, -0.3f, 0.3f, 0.7f, 1.1f)
        for (a in angles) {
            val fx = x + 6f + cos(a) * 45f
            val fy = topY + sin(a) * 28f + 14f
            val path = Path().apply {
                moveTo(x + 6f, topY)
                quadTo(x + 6f + cos(a) * 25f, topY - 12f, fx, fy)
            }
            canvas.drawPath(path, frondPaint)
        }
    }

    private fun drawBrooklynRooftop(canvas: Canvas, vw: Float, vh: Float) {
        drawRooftopSkyline(canvas, vw, vh)
        // Iconic NYC rooftop wooden water tower silhouette
        val towerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.argb(230, 20, 16, 26)
            style = Paint.Style.FILL
        }
        val tx = vw * 0.82f
        val ty = vh * 0.42f
        // Tank
        canvas.drawRoundRect(tx, ty, tx + 48f, ty + 56f, 4f, 4f, towerPaint)
        // Conical roof
        val roof = Path().apply {
            moveTo(tx - 4f, ty)
            lineTo(tx + 24f, ty - 22f)
            lineTo(tx + 52f, ty)
            close()
        }
        canvas.drawPath(roof, towerPaint)
        // Stilt legs
        val stilt = Paint(towerPaint).apply { strokeWidth = 3f; style = Paint.Style.STROKE }
        canvas.drawLine(tx + 6f, ty + 56f, tx + 2f, ty + 95f, stilt)
        canvas.drawLine(tx + 42f, ty + 56f, tx + 46f, ty + 95f, stilt)
        canvas.drawLine(tx + 24f, ty + 56f, tx + 24f, ty + 95f, stilt)
    }

    private fun drawSubwayStationMta(canvas: Canvas, vw: Float, vh: Float, context: Context?) {
        // Tiled MTA Subway wall with platform edge
        drawSubwayTilePattern(canvas, vw, vh)

        // Yellow safety warning strip at platform edge (bottom)
        val yellowStrip = Paint().apply {
            color = AndroidColor.rgb(255, 210, 0)
        }
        canvas.drawRect(0f, vh * 0.88f, vw, vh * 0.93f, yellowStrip)

        // Track pit at bottom
        val pitPaint = Paint().apply {
            color = AndroidColor.rgb(18, 18, 22)
        }
        canvas.drawRect(0f, vh * 0.93f, vw, vh, pitPaint)

        // Steel beam I-column on left
        val beamPaint = Paint().apply {
            color = AndroidColor.rgb(35, 75, 110)
        }
        canvas.drawRect(vw * 0.05f, 0f, vw * 0.12f, vh * 0.88f, beamPaint)
    }

    private fun drawVeniceBeachWall(canvas: Canvas, vw: Float, vh: Float) {
        // Pacific Ocean coastal sunset
        val seaSunset = Paint().apply {
            shader = LinearGradient(
                0f, 0f, 0f, vh,
                intArrayOf(
                    AndroidColor.rgb(30, 45, 75),   // Deep twilight marine
                    AndroidColor.rgb(180, 65, 80),  // Sunset coral
                    AndroidColor.rgb(240, 160, 50), // Golden sun
                    AndroidColor.rgb(40, 40, 48)    // Pavilion concrete
                ),
                floatArrayOf(0f, 0.35f, 0.65f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, vw, vh, seaSunset)
        drawConcreteTexture(canvas, vw, vh)
        drawPalmTree(canvas, vw * 0.9f, vh * 0.6f, vh * 0.45f, Paint().apply { color = AndroidColor.argb(180, 20, 20, 28) })
    }

    private fun drawComptonStreet(canvas: Canvas, vw: Float, vh: Float) {
        // Sun-baked cracked South Central concrete wall
        val sunWall = Paint().apply {
            shader = LinearGradient(
                0f, 0f, 0f, vh,
                intArrayOf(
                    AndroidColor.rgb(48, 42, 38),
                    AndroidColor.rgb(36, 30, 28),
                    AndroidColor.rgb(22, 18, 18)
                ),
                null,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, vw, vh, sunWall)
        drawConcreteTexture(canvas, vw, vh)

        // Wall cracks
        val crackPaint = Paint().apply {
            color = AndroidColor.argb(140, 15, 12, 12)
            strokeWidth = 2.5f
            style = Paint.Style.STROKE
        }
        canvas.drawLine(vw * 0.2f, vh * 0.2f, vw * 0.26f, vh * 0.38f, crackPaint)
        canvas.drawLine(vw * 0.26f, vh * 0.38f, vw * 0.24f, vh * 0.52f, crackPaint)
        canvas.drawLine(vw * 0.72f, vh * 0.15f, vw * 0.68f, vh * 0.32f, crackPaint)
    }

    private fun drawCyberpunkWarehouse(canvas: Canvas, vw: Float, vh: Float) {
        drawBrickPattern(canvas, vw, vh)
        // Neon cyan & magenta warehouse lighting wash
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, vw, vh,
                intArrayOf(
                    AndroidColor.argb(95, 0, 220, 255),
                    AndroidColor.argb(30, 18, 16, 36),
                    AndroidColor.argb(95, 255, 0, 128)
                ),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, vw, vh, glowPaint)
    }

    private fun drawBiomechFlora(canvas: Canvas, vw: Float, vh: Float) {
        drawConcreteTexture(canvas, vw, vh)
        val vinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.argb(140, 20, 220, 130)
            strokeWidth = 5f
            style = Paint.Style.STROKE
        }
        val sporePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.argb(190, 140, 255, 80)
            style = Paint.Style.FILL
        }
        val rng = Random(77L)
        for (i in 0 until 6) {
            val sx = vw * (i / 5f)
            val path = Path().apply {
                moveTo(sx, 0f)
                quadTo(sx + 40f, vh * 0.35f, sx - 25f, vh * 0.7f)
                quadTo(sx + 20f, vh * 0.85f, sx, vh)
            }
            canvas.drawPath(path, vinePaint)
        }
        for (i in 0 until 24) {
            canvas.drawCircle(rng.nextFloat() * vw, rng.nextFloat() * vh, 3f + rng.nextFloat() * 5f, sporePaint)
        }
    }

    private fun drawAnamorphicPortal(canvas: Canvas, vw: Float, vh: Float) {
        drawConcreteTexture(canvas, vw, vh)
        val cx = vw * 0.5f
        val cy = vh * 0.5f
        val maxR = minOf(vw, vh) * 0.44f
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 4f
        }
        for (rStep in 5 downTo 1) {
            val radius = maxR * (rStep / 5f)
            ringPaint.color = if (rStep % 2 == 0) AndroidColor.argb(130, 0, 220, 255) else AndroidColor.argb(130, 255, 140, 40)
            canvas.drawCircle(cx, cy, radius, ringPaint)
        }
    }

    private fun drawLiquidChromeLava(canvas: Canvas, vw: Float, vh: Float) {
        drawConcreteTexture(canvas, vw, vh)
        // Glowing magma river at the base of the wall
        val lavaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, vh * 0.72f, 0f, vh,
                intArrayOf(
                    AndroidColor.TRANSPARENT,
                    AndroidColor.argb(180, 255, 70, 0),
                    AndroidColor.argb(235, 255, 210, 0)
                ),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, vh * 0.72f, vw, vh, lavaPaint)
    }

    private fun drawGlitchVhsWall(canvas: Canvas, vw: Float, vh: Float) {
        drawConcreteTexture(canvas, vw, vh)
        val scanPaint = Paint().apply {
            color = AndroidColor.argb(45, 0, 220, 255)
            strokeWidth = 2f
        }
        var y = 0f
        while (y < vh) {
            canvas.drawLine(0f, y, vw, y, scanPaint)
            y += 10f
        }
        val glitchBar = Paint().apply { color = AndroidColor.argb(70, 255, 0, 128) }
        canvas.drawRect(0f, vh * 0.24f, vw, vh * 0.27f, glitchBar)
        glitchBar.color = AndroidColor.argb(70, 0, 220, 255)
        canvas.drawRect(0f, vh * 0.71f, vw, vh * 0.73f, glitchBar)
    }

    private fun drawStainedGlassWall(canvas: Canvas, vw: Float, vh: Float) {
        val beamPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, vw, vh,
                intArrayOf(
                    AndroidColor.argb(90, 255, 210, 80),
                    AndroidColor.argb(70, 180, 100, 255),
                    AndroidColor.argb(90, 0, 220, 255)
                ),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, vw, vh, beamPaint)
        val leadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.argb(120, 10, 10, 16)
            strokeWidth = 3f
            style = Paint.Style.STROKE
        }
        for (i in 1..4) {
            canvas.drawLine(vw * (i / 5f), 0f, vw * ((i - 0.5f) / 5f), vh, leadPaint)
        }
    }
}

