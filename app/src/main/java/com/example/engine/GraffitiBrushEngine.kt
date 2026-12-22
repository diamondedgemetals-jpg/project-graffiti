package com.example.engine

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.LruCache
import com.example.model.BrushType
import com.example.model.DrawPoint
import com.example.model.DripDrop
import com.example.model.EffectStamp
import com.example.model.FreehandStroke
import com.example.model.MascotCharacter
import com.example.model.StreetStencil
import com.example.model.Tag3dFillMode
import com.example.model.WallType
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

object GraffitiBrushEngine {

    private val solidPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val sprayMistPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val eraserPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    /**
     * Renders a complete freehand stroke or stencil stamp onto an Android Canvas
     */
    fun drawStroke(canvas: Canvas, stroke: FreehandStroke) {
        // If stroke is a Draggable 3D Lettering Tag
        if (!stroke.tagText.isNullOrBlank() && stroke.points.isNotEmpty()) {
            val pt = stroke.points[0]
            val textSize = (stroke.strokeWidth * 2.8f).coerceIn(48f, 180f)
            val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                isFakeBoldText = true
                textSkewX = -0.22f
                this.textSize = textSize
                style = Paint.Style.FILL_AND_STROKE
                strokeWidth = textSize * 0.16f
                strokeJoin = Paint.Join.ROUND
                color = AndroidColor.BLACK
                textAlign = Paint.Align.CENTER
            }
            // 3D Extrusion shadow
            for (step in 8 downTo 1) {
                canvas.drawText(stroke.tagText, pt.x + step * 2.2f, pt.y + step * 2.5f, shadowPaint)
            }
            // Thick outline
            val outlinePaint = Paint(shadowPaint).apply {
                style = Paint.Style.STROKE
                strokeWidth = textSize * 0.18f
                color = AndroidColor.BLACK
            }
            canvas.drawText(stroke.tagText, pt.x, pt.y, outlinePaint)
            // Vibrant fill
            val textFillPaint = Paint(shadowPaint).apply {
                style = Paint.Style.FILL
                color = stroke.color
            }
            canvas.drawText(stroke.tagText, pt.x, pt.y, textFillPaint)
            return
        }

        // If stroke is a Mascot Character stamp
        if (stroke.mascot != null && stroke.mascot != MascotCharacter.NONE && stroke.points.isNotEmpty()) {
            val pt = stroke.points[0]
            val mascotSize = (stroke.strokeWidth * 3.5f).coerceIn(120f, 360f)
            MascotRenderer.drawMascotAt(canvas, stroke.mascot, pt.x, pt.y, mascotSize)
            return
        }

        // If stroke is an Effect Stamp (Shine / Splatter / Runs)
        if (stroke.effectStamp != null && stroke.points.isNotEmpty()) {
            val pt = stroke.points[0]
            val sizePx = (stroke.stampSize ?: (stroke.strokeWidth * 2.2f)).coerceAtLeast(16f)
            drawEffectStamp(
                canvas = canvas,
                stamp = stroke.effectStamp,
                cx = pt.x,
                cy = pt.y,
                sizePx = sizePx,
                color = stroke.color,
                seed = stroke.effectSeed,
                precomputedDrips = stroke.drips
            )
            return
        }

        // If stroke is a Stencil stamp
        if (stroke.stencil != null && stroke.points.isNotEmpty()) {
            val pt = stroke.points[0]
            drawStencil(canvas, stroke.stencil, pt.x, pt.y, stroke.strokeWidth, stroke.color)
            return
        }

        val points = stroke.points
        if (points.isEmpty()) return

        if (stroke.brushType == BrushType.TAG_3D) {
            drawTag3dStroke(canvas, stroke)
            return
        }

        when (stroke.brushType) {
            BrushType.BUBBLE_THROWUP -> {
                drawBubbleThrowUpStroke(canvas, stroke)
                for (drip in stroke.drips) drawDrip(canvas, drip)
                return
            }
            BrushType.CHROME_BURNER -> {
                drawChromeBurnerStroke(canvas, stroke)
                for (drip in stroke.drips) drawDrip(canvas, drip)
                return
            }
            BrushType.WILDSTYLE_AUTO_3D -> {
                drawWildstyleAuto3dStroke(canvas, stroke)
                for (drip in stroke.drips) drawDrip(canvas, drip)
                return
            }
            BrushType.NEON_LASER -> {
                drawNeonLaserStroke(canvas, stroke)
                for (drip in stroke.drips) drawDrip(canvas, drip)
                return
            }
            BrushType.TWO_TONE_FADE -> {
                drawTwoToneFadeStroke(canvas, stroke)
                for (drip in stroke.drips) drawDrip(canvas, drip)
                return
            }
            BrushType.SLAP_HANDSTYLE -> {
                drawSlapHandstyleStroke(canvas, stroke)
                return
            }
            BrushType.BUBBLE_TWIST_3D -> {
                drawBubbleTwist3dStroke(canvas, stroke)
                for (drip in stroke.drips) drawDrip(canvas, drip)
                return
            }
            else -> Unit
        }

        if (points.size == 1) {
            drawDot(canvas, points[0], stroke.brushType, stroke.color, stroke.strokeWidth)
            for (drip in stroke.drips) {
                drawDrip(canvas, drip)
            }
            return
        }

        when (stroke.brushType) {
            BrushType.CHISEL -> {
                val nibPath = buildTag3dNibPath(sampleSmoothedQuadPoints(points), stroke.strokeWidth)
                fillPaint.color = stroke.color
                fillPaint.alpha = 255
                canvas.drawPath(nibPath, fillPaint)
            }
            BrushType.DRIP -> {
                solidPaint.color = stroke.color
                solidPaint.alpha = 255
                solidPaint.strokeWidth = stroke.strokeWidth
                canvas.drawPath(buildSmoothedPath(points), solidPaint)
            }
            BrushType.MOP -> {
                solidPaint.color = stroke.color
                solidPaint.alpha = 255
                solidPaint.strokeWidth = stroke.strokeWidth * 1.15f
                canvas.drawPath(buildSmoothedPath(points), solidPaint)
            }
            BrushType.ERASER -> {
                eraserPaint.strokeWidth = stroke.strokeWidth
                canvas.drawPath(buildSmoothedPath(points), eraserPaint)
            }
            else -> {
                for (i in 0 until points.size - 1) {
                    drawSegment(canvas, points[i], points[i + 1], stroke.brushType, stroke.color, stroke.strokeWidth)
                }
            }
        }

        // Render drips associated with this stroke
        for (drip in stroke.drips) {
            drawDrip(canvas, drip)
        }
    }

    private data class Tag3dShadowKey(
        val pointsHash: Int,
        val pointCount: Int,
        val firstX: Float,
        val firstY: Float,
        val lastX: Float,
        val lastY: Float,
        val strokeWidth: Float,
        val shadowColor: Int
    )

    private data class CachedTag3dShadow(
        val bitmap: Bitmap,
        val left: Float,
        val top: Float
    )

    private val tag3dShadowCache = LruCache<Tag3dShadowKey, CachedTag3dShadow>(8)

    /**
     * Drops consecutive points closer than [minDistance] px.
     */
    fun filterClosePoints(points: List<DrawPoint>, minDistance: Float = 2f): List<DrawPoint> {
        if (points.size <= 1) return points
        val out = ArrayList<DrawPoint>(points.size)
        var last = points[0]
        out.add(last)
        for (i in 1 until points.size) {
            val pt = points[i]
            if (hypot(pt.x - last.x, pt.y - last.y) >= minDistance) {
                out.add(pt)
                last = pt
            }
        }
        return out
    }

    /**
     * Builds a smooth quadratic midpoint path for solid brushes (Drip, Mop, Eraser).
     */
    fun buildSmoothedPath(points: List<DrawPoint>): Path {
        val filtered = filterClosePoints(points, 2f)
        val path = Path()
        if (filtered.isEmpty()) return path
        path.moveTo(filtered[0].x, filtered[0].y)
        when (filtered.size) {
            1 -> path.lineTo(filtered[0].x + 0.01f, filtered[0].y)
            2 -> path.lineTo(filtered[1].x, filtered[1].y)
            else -> {
                for (i in 1 until filtered.size - 1) {
                    val ctrl = filtered[i]
                    val next = filtered[i + 1]
                    val midX = (ctrl.x + next.x) * 0.5f
                    val midY = (ctrl.y + next.y) * 0.5f
                    path.quadTo(ctrl.x, ctrl.y, midX, midY)
                }
                val last = filtered.last()
                path.lineTo(last.x, last.y)
            }
        }
        return path
    }

    /**
     * Samples the midpoint quadratic Bézier curve so Chisel and 3D Tag nib quads follow
     * the same smooth trajectory as [buildSmoothedPath].
     */
    fun sampleSmoothedQuadPoints(points: List<DrawPoint>): List<DrawPoint> {
        val filtered = filterClosePoints(points, 2f)
        if (filtered.size <= 2) return filtered
        val sampled = ArrayList<DrawPoint>(filtered.size * 3)
        var curX = filtered[0].x
        var curY = filtered[0].y
        sampled.add(filtered[0])
        for (i in 1 until filtered.size - 1) {
            val ctrlX = filtered[i].x
            val ctrlY = filtered[i].y
            val endX = (ctrlX + filtered[i + 1].x) * 0.5f
            val endY = (ctrlY + filtered[i + 1].y) * 0.5f
            val approxLen = hypot(ctrlX - curX, ctrlY - curY) + hypot(endX - ctrlX, endY - ctrlY)
            val steps = (approxLen / 4f).toInt().coerceIn(2, 16)
            for (s in 1..steps) {
                val t = s.toFloat() / steps
                val mt = 1f - t
                val x = mt * mt * curX + 2f * mt * t * ctrlX + t * t * endX
                val y = mt * mt * curY + 2f * mt * t * ctrlY + t * t * endY
                sampled.add(DrawPoint(x, y))
            }
            curX = endX
            curY = endY
        }
        val last = filtered.last()
        if (hypot(last.x - curX, last.y - curY) >= 0.5f) {
            sampled.add(last)
        }
        return sampled
    }

    fun drawEraserQuadSegment(canvas: Canvas, from: DrawPoint, control: DrawPoint, to: DrawPoint, strokeWidth: Float) {
        val path = Path().apply {
            moveTo(from.x, from.y)
            quadTo(control.x, control.y, to.x, to.y)
        }
        eraserPaint.strokeWidth = strokeWidth
        canvas.drawPath(path, eraserPaint)
    }

    private fun addChiselNibQuad(path: Path, from: DrawPoint, to: DrawPoint, strokeWidth: Float) {
        val nx = strokeWidth * 0.7071f
        val ny = -strokeWidth * 0.7071f
        path.moveTo(from.x - nx, from.y - ny)
        path.lineTo(from.x + nx, from.y + ny)
        path.lineTo(to.x + nx, to.y + ny)
        path.lineTo(to.x - nx, to.y - ny)
        path.close()
    }

    private fun buildTag3dNibPath(filteredPoints: List<DrawPoint>, strokeWidth: Float): Path {
        val path = Path()
        if (filteredPoints.isEmpty()) return path
        if (filteredPoints.size == 1) {
            val pt = filteredPoints[0]
            addChiselNibQuad(
                path,
                DrawPoint(pt.x - 0.5f, pt.y - 0.5f),
                DrawPoint(pt.x + 0.5f, pt.y + 0.5f),
                strokeWidth
            )
            return path
        }
        for (i in 0 until filteredPoints.size - 1) {
            addChiselNibQuad(path, filteredPoints[i], filteredPoints[i + 1], strokeWidth)
        }
        return path
    }

    /**
     * Renders a complete 3D Tag stroke in 3 passes:
     * a) 3D block shadow (single rasterized temp bitmap stamped `depth` times, cached per stroke)
     * b) Outline pass (FILL_AND_STROKE, 2*outline, Join.ROUND)
     * c) Fill pass (solid, VIP gradient, or VIP chrome)
     */
    fun drawTag3dStroke(canvas: Canvas, stroke: FreehandStroke) {
        val filtered = filterClosePoints(stroke.points, 2f)
        if (filtered.isEmpty()) return

        val size = stroke.strokeWidth
        val outline = max(4f, size * 0.35f)
        val depth = stroke.depth3d.coerceIn(0, 40)
        val step = 1.5f * (size / 18f)
        val dirX = stroke.direction3d.dx
        val dirY = stroke.direction3d.dy

        val nibPath = buildTag3dNibPath(sampleSmoothedQuadPoints(filtered), size)
        val bounds = RectF()
        nibPath.computeBounds(bounds, true)

        // a) Shadow pass: draw all nib quads once into a cached temp bitmap, then stamp `depth` times
        if (depth > 0) {
            val first = filtered.first()
            val last = filtered.last()
            val cacheKey = Tag3dShadowKey(
                pointsHash = filtered.hashCode(),
                pointCount = filtered.size,
                firstX = first.x,
                firstY = first.y,
                lastX = last.x,
                lastY = last.y,
                strokeWidth = size,
                shadowColor = stroke.shadowColor3d
            )
            val cached = tag3dShadowCache.get(cacheKey) ?: run {
                val pad = ceil(outline + 4f)
                val left = floor(bounds.left - pad)
                val top = floor(bounds.top - pad)
                val bmpW = ceil(bounds.width() + pad * 2f).toInt().coerceIn(1, 2400)
                val bmpH = ceil(bounds.height() + pad * 2f).toInt().coerceIn(1, 2400)

                val tempBitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                val tempCanvas = Canvas(tempBitmap)
                tempCanvas.translate(-left, -top)
                val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.FILL_AND_STROKE
                    strokeWidth = 2f * outline
                    strokeJoin = Paint.Join.ROUND
                    strokeCap = Paint.Cap.ROUND
                    color = stroke.shadowColor3d
                }
                tempCanvas.drawPath(nibPath, shadowPaint)
                val entry = CachedTag3dShadow(tempBitmap, left, top)
                tag3dShadowCache.put(cacheKey, entry)
                entry
            }

            if (!cached.bitmap.isRecycled) {
                for (k in depth downTo 1) {
                    canvas.drawBitmap(
                        cached.bitmap,
                        cached.left + k * step * dirX,
                        cached.top + k * step * dirY,
                        null
                    )
                }
            }
        }

        // b) Outline pass
        val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL_AND_STROKE
            strokeWidth = 2f * outline
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
            color = stroke.outlineColor3d
        }
        canvas.drawPath(nibPath, outlinePaint)

        // c) Fill pass (Solid / VIP Gradient / VIP Chrome)
        val tagFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = stroke.color
        }
        val topY = bounds.top
        val bottomY = max(bounds.bottom, bounds.top + 1f)
        when (stroke.fillMode3d) {
            Tag3dFillMode.SOLID -> Unit
            Tag3dFillMode.GRADIENT -> {
                tagFillPaint.shader = LinearGradient(
                    0f, topY, 0f, bottomY,
                    intArrayOf(stroke.color, stroke.gradientColor3d),
                    null,
                    Shader.TileMode.CLAMP
                )
            }
            Tag3dFillMode.CHROME -> {
                tagFillPaint.shader = LinearGradient(
                    0f, topY, 0f, bottomY,
                    intArrayOf(
                        0xFFFFFFFF.toInt(),
                        0xFFCFE8FF.toInt(),
                        0xFF263238.toInt(),
                        0xFFCFD8DC.toInt(),
                        0xFFFFFFFF.toInt(),
                        0xFF78909C.toInt(),
                        0xFFECEFF1.toInt()
                    ),
                    floatArrayOf(0f, 0.28f, 0.48f, 0.54f, 0.68f, 0.86f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
        }
        canvas.drawPath(nibPath, tagFillPaint)
    }

    /**
     * Draws an isolated point/tap
     */
    fun drawDot(canvas: Canvas, point: DrawPoint, brushType: BrushType, color: Int, strokeWidth: Float) {
        when (brushType) {
            BrushType.SPRAY -> {
                val baseAlpha = AndroidColor.alpha(color)
                sprayMistPaint.color = color
                sprayMistPaint.alpha = (baseAlpha * 0.22f).toInt().coerceIn(22, 60)
                canvas.drawCircle(point.x, point.y, strokeWidth * 0.32f, sprayMistPaint)
                drawSprayCone(canvas, point.x, point.y, strokeWidth, color, 36)
            }
            BrushType.FAT_CAP -> {
                drawSprayCone(canvas, point.x, point.y, strokeWidth, color, 40)
            }
            BrushType.NY_FAT -> {
                val baseAlpha = AndroidColor.alpha(color)
                sprayMistPaint.color = color
                sprayMistPaint.alpha = (baseAlpha * 0.22f).toInt().coerceIn(20, 55)
                canvas.drawCircle(point.x, point.y, strokeWidth * 0.65f, sprayMistPaint)
                fillPaint.color = color
                fillPaint.alpha = (baseAlpha * 0.86f).toInt().coerceIn(100, 220)
                canvas.drawCircle(point.x, point.y, strokeWidth * 0.39f, fillPaint)
                fillPaint.alpha = 255
                drawSprayCone(canvas, point.x, point.y, strokeWidth * 1.15f, color, 20)
            }
            BrushType.ASTRO_FAT -> {
                val baseAlpha = AndroidColor.alpha(color)
                sprayMistPaint.color = color
                sprayMistPaint.alpha = (baseAlpha * 0.25f).toInt().coerceIn(24, 65)
                canvas.drawCircle(point.x, point.y, strokeWidth * 0.775f, sprayMistPaint)
                fillPaint.color = color
                fillPaint.alpha = (baseAlpha * 0.94f).toInt().coerceIn(120, 240)
                canvas.drawCircle(point.x, point.y, strokeWidth * 0.475f, fillPaint)
                fillPaint.alpha = 255
                drawSprayCone(canvas, point.x, point.y, strokeWidth * 1.45f, color, 28)
            }
            BrushType.PINK_DOT -> {
                val baseAlpha = AndroidColor.alpha(color)
                sprayMistPaint.color = color
                sprayMistPaint.alpha = (baseAlpha * 0.32f).toInt().coerceIn(30, 85)
                canvas.drawCircle(point.x, point.y, strokeWidth * 0.64f, sprayMistPaint)
                fillPaint.color = color
                fillPaint.alpha = (baseAlpha * 0.96f).toInt().coerceIn(140, 245)
                canvas.drawCircle(point.x, point.y, strokeWidth * 0.575f, fillPaint)
                fillPaint.alpha = 255
                drawSprayCone(canvas, point.x, point.y, strokeWidth * 1.05f, color, 18)
            }
            BrushType.SKINNY_OUTLINE -> {
                fillPaint.color = color
                fillPaint.alpha = 255
                canvas.drawCircle(point.x, point.y, strokeWidth * 0.425f, fillPaint)
                drawSprayCone(canvas, point.x, point.y, strokeWidth * 0.6f, color, 6)
            }
            BrushType.FLARE_CAP -> {
                // Wide flared aerosol burst with high particle count and soft outer mist
                drawSprayCone(canvas, point.x, point.y, strokeWidth * 1.3f, color, 48)
            }
            BrushType.MOP -> {
                // Heavy juicy ink puddle with wet outline
                fillPaint.color = color
                fillPaint.alpha = 255
                canvas.drawCircle(point.x, point.y, strokeWidth * 0.55f, fillPaint)
                val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = color
                    alpha = 140
                    style = Paint.Style.STROKE
                    this.strokeWidth = 3f
                }
                canvas.drawCircle(point.x, point.y, strokeWidth * 0.58f, rimPaint)
            }
            BrushType.CHISEL -> {
                fillPaint.color = color
                fillPaint.alpha = 255
                canvas.drawCircle(point.x, point.y, strokeWidth * 0.5f, fillPaint)
            }
            BrushType.TAG_3D -> {
                drawTag3dStroke(
                    canvas,
                    FreehandStroke(
                        brushType = BrushType.TAG_3D,
                        color = color,
                        strokeWidth = strokeWidth,
                        points = listOf(point)
                    )
                )
            }
            BrushType.DRIP -> {
                fillPaint.color = color
                fillPaint.alpha = 255
                canvas.drawCircle(point.x, point.y, strokeWidth * 0.5f, fillPaint)
            }
            BrushType.ERASER -> {
                eraserPaint.strokeWidth = strokeWidth
                canvas.drawCircle(point.x, point.y, strokeWidth * 0.5f, eraserPaint)
            }
            BrushType.BUBBLE_THROWUP,
            BrushType.CHROME_BURNER,
            BrushType.WILDSTYLE_AUTO_3D,
            BrushType.NEON_LASER,
            BrushType.TWO_TONE_FADE,
            BrushType.SLAP_HANDSTYLE,
            BrushType.BUBBLE_TWIST_3D -> {
                drawStroke(
                    canvas,
                    FreehandStroke(
                        brushType = brushType,
                        color = color,
                        strokeWidth = strokeWidth,
                        points = listOf(point)
                    )
                )
            }
        }
    }

    /**
     * Draws a line segment between two consecutive points
     */
    fun drawSegment(
        canvas: Canvas,
        from: DrawPoint,
        to: DrawPoint,
        brushType: BrushType,
        color: Int,
        strokeWidth: Float
    ) {
        val dx = to.x - from.x
        val dy = to.y - from.y
        val dist = hypot(dx, dy)

        when (brushType) {
            BrushType.SPRAY -> {
                val baseAlpha = AndroidColor.alpha(color)
                val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = color
                    alpha = (baseAlpha * 0.22f).toInt().coerceIn(22, 60)
                    this.strokeWidth = strokeWidth * 0.55f
                    style = Paint.Style.STROKE
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                }
                canvas.drawLine(from.x, from.y, to.x, to.y, corePaint)

                val stepSize = 3.5f
                val steps = (dist / stepSize).toInt().coerceAtLeast(1)
                for (s in 0..steps) {
                    val t = s.toFloat() / steps
                    val cx = from.x + dx * t
                    val cy = from.y + dy * t
                    drawSprayCone(canvas, cx, cy, strokeWidth, color, 26)
                }
            }

            BrushType.FLARE_CAP -> {
                // Speed-sensitive downtown aerosol flare
                val stepSize = 3.8f
                val steps = (dist / stepSize).toInt().coerceAtLeast(1)
                val flareFactor = (dist * 0.18f).coerceIn(1.0f, 1.55f)
                for (s in 0..steps) {
                    val t = s.toFloat() / steps
                    val cx = from.x + dx * t
                    val cy = from.y + dy * t
                    drawSprayCone(canvas, cx, cy, strokeWidth * flareFactor, color, 12)
                }
            }

            BrushType.FAT_CAP -> {
                // Outer soft overspray halo
                val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = color
                    alpha = 60
                    this.strokeWidth = strokeWidth * 1.35f
                    style = Paint.Style.STROKE
                    strokeCap = Paint.Cap.ROUND
                }
                canvas.drawLine(from.x, from.y, to.x, to.y, haloPaint)

                // Dense center core
                solidPaint.color = color
                solidPaint.alpha = 255
                solidPaint.strokeWidth = strokeWidth
                canvas.drawLine(from.x, from.y, to.x, to.y, solidPaint)

                // Splatter particles along edge
                val stepSize = 8f
                val steps = (dist / stepSize).toInt().coerceAtLeast(1)
                for (s in 0..steps) {
                    val t = s.toFloat() / steps
                    val cx = from.x + dx * t
                    val cy = from.y + dy * t
                    drawSprayCone(canvas, cx, cy, strokeWidth * 0.8f, color, 6)
                }
            }

            BrushType.NY_FAT -> {
                // Wide soft mist halo + dense soft core + 20-particle wide spray cone
                val baseAlpha = AndroidColor.alpha(color)
                val mistPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = color
                    alpha = (baseAlpha * 0.22f).toInt().coerceIn(20, 55)
                    this.strokeWidth = strokeWidth * 1.3f
                    style = Paint.Style.STROKE
                    strokeCap = Paint.Cap.ROUND
                }
                canvas.drawLine(from.x, from.y, to.x, to.y, mistPaint)

                solidPaint.color = color
                solidPaint.alpha = (baseAlpha * 0.86f).toInt().coerceIn(100, 220)
                solidPaint.strokeWidth = strokeWidth * 0.78f
                canvas.drawLine(from.x, from.y, to.x, to.y, solidPaint)
                solidPaint.alpha = 255

                val stepSize = 5.5f
                val steps = (dist / stepSize).toInt().coerceAtLeast(1)
                for (s in 0..steps) {
                    val t = s.toFloat() / steps
                    val cx = from.x + dx * t
                    val cy = from.y + dy * t
                    drawSprayCone(canvas, cx, cy, strokeWidth * 1.15f, color, 20)
                }
            }

            BrushType.ASTRO_FAT -> {
                // Ultra-wide high-pressure mist + bold core + 28-particle wide flare cone
                val baseAlpha = AndroidColor.alpha(color)
                val mistPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = color
                    alpha = (baseAlpha * 0.25f).toInt().coerceIn(24, 65)
                    this.strokeWidth = strokeWidth * 1.55f
                    style = Paint.Style.STROKE
                    strokeCap = Paint.Cap.ROUND
                }
                canvas.drawLine(from.x, from.y, to.x, to.y, mistPaint)

                solidPaint.color = color
                solidPaint.alpha = (baseAlpha * 0.94f).toInt().coerceIn(120, 240)
                solidPaint.strokeWidth = strokeWidth * 0.95f
                canvas.drawLine(from.x, from.y, to.x, to.y, solidPaint)
                solidPaint.alpha = 255

                val stepSize = 5.5f
                val steps = (dist / stepSize).toInt().coerceAtLeast(1)
                for (s in 0..steps) {
                    val t = s.toFloat() / steps
                    val cx = from.x + dx * t
                    val cy = from.y + dy * t
                    drawSprayCone(canvas, cx, cy, strokeWidth * 1.45f, color, 28)
                }
            }

            BrushType.PINK_DOT -> {
                // Heavy dense aerosol blast + crisp dense mist rim + 18 tight particles
                val baseAlpha = AndroidColor.alpha(color)
                val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = color
                    alpha = (baseAlpha * 0.32f).toInt().coerceIn(30, 85)
                    this.strokeWidth = strokeWidth * 1.28f
                    style = Paint.Style.STROKE
                    strokeCap = Paint.Cap.ROUND
                }
                canvas.drawLine(from.x, from.y, to.x, to.y, rimPaint)

                solidPaint.color = color
                solidPaint.alpha = (baseAlpha * 0.96f).toInt().coerceIn(140, 245)
                solidPaint.strokeWidth = strokeWidth * 1.15f
                canvas.drawLine(from.x, from.y, to.x, to.y, solidPaint)
                solidPaint.alpha = 255

                val stepSize = 6f
                val steps = (dist / stepSize).toInt().coerceAtLeast(1)
                for (s in 0..steps) {
                    val t = s.toFloat() / steps
                    val cx = from.x + dx * t
                    val cy = from.y + dy * t
                    drawSprayCone(canvas, cx, cy, strokeWidth * 1.05f, color, 18)
                }
            }

            BrushType.SKINNY_OUTLINE -> {
                // Crisp solid core + tight micro-overspray
                solidPaint.color = color
                solidPaint.alpha = 255
                solidPaint.strokeWidth = strokeWidth * 0.85f
                canvas.drawLine(from.x, from.y, to.x, to.y, solidPaint)

                val stepSize = 8f
                val steps = (dist / stepSize).toInt().coerceAtLeast(1)
                for (s in 0..steps) {
                    val t = s.toFloat() / steps
                    val cx = from.x + dx * t
                    val cy = from.y + dy * t
                    drawSprayCone(canvas, cx, cy, strokeWidth * 0.6f, color, 6)
                }
            }

            BrushType.MOP -> {
                // Ultra-thick, juicy liquid paint stroke
                solidPaint.color = color
                solidPaint.alpha = 255
                solidPaint.strokeWidth = strokeWidth * 1.15f
                canvas.drawLine(from.x, from.y, to.x, to.y, solidPaint)
            }

            BrushType.CHISEL -> {
                // Authentic 45-degree flat chisel calligraphy marker polygon
                val nx = strokeWidth * 0.7071f
                val ny = -strokeWidth * 0.7071f

                val path = Path().apply {
                    moveTo(from.x - nx, from.y - ny)
                    lineTo(from.x + nx, from.y + ny)
                    lineTo(to.x + nx, to.y + ny)
                    lineTo(to.x - nx, to.y - ny)
                    close()
                }

                fillPaint.color = color
                fillPaint.alpha = 255
                canvas.drawPath(path, fillPaint)
            }

            BrushType.TAG_3D -> {
                drawTag3dStroke(
                    canvas,
                    FreehandStroke(
                        brushType = BrushType.TAG_3D,
                        color = color,
                        strokeWidth = strokeWidth,
                        points = listOf(from, to)
                    )
                )
            }

            BrushType.DRIP -> {
                // Thick liquid paint stroke
                solidPaint.color = color
                solidPaint.alpha = 255
                solidPaint.strokeWidth = strokeWidth
                canvas.drawLine(from.x, from.y, to.x, to.y, solidPaint)
            }

            BrushType.ERASER -> {
                eraserPaint.strokeWidth = strokeWidth
                canvas.drawLine(from.x, from.y, to.x, to.y, eraserPaint)
            }

            BrushType.BUBBLE_THROWUP,
            BrushType.CHROME_BURNER,
            BrushType.WILDSTYLE_AUTO_3D,
            BrushType.NEON_LASER,
            BrushType.TWO_TONE_FADE,
            BrushType.SLAP_HANDSTYLE,
            BrushType.BUBBLE_TWIST_3D -> {
                drawStroke(
                    canvas,
                    FreehandStroke(
                        brushType = brushType,
                        color = color,
                        strokeWidth = strokeWidth,
                        points = listOf(from, to)
                    )
                )
            }
        }
    }

    // =========================================================================
    // 6 SMART ONE-FINGER-DRAG AUTO-STYLE DIGITAL GRAFFITI BRUSHES
    // =========================================================================

    private fun drawBubbleThrowUpStroke(canvas: Canvas, stroke: FreehandStroke) {
        val filtered = filterClosePoints(stroke.points, 2f)
        if (filtered.isEmpty()) return
        val sw = stroke.strokeWidth.coerceAtLeast(4f)

        if (filtered.size == 1) {
            val pt = filtered[0]
            val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = 0xFF101218.toInt()
            }
            val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = stroke.color
            }
            val glossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = AndroidColor.WHITE
                alpha = 215
            }
            canvas.drawCircle(pt.x, pt.y, sw * 0.74f, outlinePaint)
            canvas.drawCircle(pt.x, pt.y, sw * 0.59f, bodyPaint)
            canvas.drawCircle(pt.x - sw * 0.22f, pt.y - sw * 0.22f, (sw * 0.14f).coerceAtLeast(2f), glossPaint)
            return
        }

        val path = buildSmoothedPath(filtered)
        val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = sw * 1.48f
            color = 0xFF101218.toInt()
        }
        canvas.drawPath(path, outlinePaint)

        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = sw * 1.18f
            color = stroke.color
        }
        canvas.drawPath(path, bodyPaint)

        val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = sw * 0.24f
            color = AndroidColor.WHITE
            alpha = 215
        }
        canvas.save()
        canvas.translate(-sw * 0.22f, -sw * 0.22f)
        canvas.drawPath(path, highlightPaint)
        canvas.restore()
    }

    private fun drawChromeBurnerStroke(canvas: Canvas, stroke: FreehandStroke) {
        val filtered = filterClosePoints(stroke.points, 2f)
        if (filtered.isEmpty()) return
        val sw = stroke.strokeWidth.coerceAtLeast(4f)
        val chromeColors = intArrayOf(
            0xFFFFFFFF.toInt(),
            0xFFCFE8FF.toInt(),
            0xFF263238.toInt(),
            0xFFCFD8DC.toInt(),
            0xFFFFFFFF.toInt(),
            0xFF78909C.toInt(),
            0xFFECEFF1.toInt()
        )
        val chromeStops = floatArrayOf(0f, 0.26f, 0.48f, 0.55f, 0.70f, 0.86f, 1f)

        if (filtered.size == 1) {
            val pt = filtered[0]
            val topY = pt.y - sw * 0.6f
            val bottomY = pt.y + sw * 0.6f
            val tarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = 0xFF12141C.toInt()
            }
            val chromePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                shader = LinearGradient(0f, topY, 0f, bottomY, chromeColors, chromeStops, Shader.TileMode.CLAMP)
            }
            val glintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = AndroidColor.WHITE
                alpha = 240
            }
            canvas.drawCircle(pt.x, pt.y, sw * 0.71f, tarPaint)
            canvas.drawCircle(pt.x, pt.y, sw * 0.56f, chromePaint)
            canvas.drawCircle(pt.x - sw * 0.2f, pt.y - sw * 0.22f, (sw * 0.14f).coerceAtLeast(2.2f), glintPaint)
            return
        }

        val path = buildSmoothedPath(filtered)
        val bounds = RectF()
        path.computeBounds(bounds, true)
        val topY = bounds.top - sw * 0.6f
        val bottomY = max(bounds.bottom + sw * 0.6f, topY + sw * 1.2f)

        val tarOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = sw * 1.42f
            color = 0xFF12141C.toInt()
        }
        canvas.drawPath(path, tarOutlinePaint)

        val chromeFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = sw * 1.12f
            shader = LinearGradient(0f, topY, 0f, bottomY, chromeColors, chromeStops, Shader.TileMode.CLAMP)
        }
        canvas.drawPath(path, chromeFillPaint)

        // Crisp white specular glints at endpoints and peaks
        val glintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = AndroidColor.WHITE
            alpha = 240
        }
        val glintRadius = (sw * 0.13f).coerceAtLeast(2.2f)
        val glintIndices = linkedSetOf(0, filtered.lastIndex)
        for (i in 1 until filtered.lastIndex) {
            val prevY = filtered[i - 1].y
            val curY = filtered[i].y
            val nextY = filtered[i + 1].y
            if ((curY <= prevY && curY < nextY) || i % 6 == 0) {
                glintIndices.add(i)
            }
        }
        for (idx in glintIndices) {
            val gp = filtered[idx]
            val gx = gp.x - sw * 0.12f
            val gy = gp.y - sw * 0.18f
            canvas.drawCircle(gx, gy, glintRadius, glintPaint)
        }
    }

    private fun drawWildstyleAuto3dStroke(canvas: Canvas, stroke: FreehandStroke) {
        val filtered = filterClosePoints(stroke.points, 2f)
        if (filtered.isEmpty()) return
        val sw = stroke.strokeWidth.coerceAtLeast(4f)
        val nibPath = buildTag3dNibPath(sampleSmoothedQuadPoints(filtered), sw)

        // (a) Outer neon forcefield halo
        val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = sw * 0.9f
            color = stroke.haloColor
            alpha = 110
        }
        canvas.drawPath(nibPath, haloPaint)

        // (b) Directional 3D extrusion shadow block (DOWN_RIGHT)
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL_AND_STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = max(4f, sw * 0.28f)
            color = 0xFF11131C.toInt()
        }
        val step = 1.6f * (sw / 24f).coerceAtLeast(0.75f)
        for (k in 10 downTo 1) {
            canvas.save()
            canvas.translate(k * step, k * step)
            canvas.drawPath(nibPath, shadowPaint)
            canvas.restore()
        }

        // (c) Crisp dark/outline stroke
        val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = max(5f, sw * 0.38f)
            color = stroke.outlineColor3d
        }
        canvas.drawPath(nibPath, outlinePaint)

        // (d) Angled 45° calligraphy chisel fill
        val chiselFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = stroke.color
        }
        canvas.drawPath(nibPath, chiselFillPaint)
    }

    private fun drawNeonLaserStroke(canvas: Canvas, stroke: FreehandStroke) {
        val filtered = filterClosePoints(stroke.points, 2f)
        if (filtered.isEmpty()) return
        val sw = stroke.strokeWidth.coerceAtLeast(4f)

        if (filtered.size == 1) {
            val pt = filtered[0]
            val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = stroke.color
            }
            glowPaint.alpha = 38
            canvas.drawCircle(pt.x, pt.y, sw * 1.2f, glowPaint)
            glowPaint.alpha = 75
            canvas.drawCircle(pt.x, pt.y, sw * 0.825f, glowPaint)
            glowPaint.alpha = 145
            canvas.drawCircle(pt.x, pt.y, sw * 0.55f, glowPaint)

            val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = AndroidColor.WHITE
                alpha = 255
            }
            canvas.drawCircle(pt.x, pt.y, (sw * 0.17f).coerceAtLeast(1.8f), corePaint)
            return
        }

        val path = buildSmoothedPath(filtered)
        val auraPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = stroke.color
        }
        auraPaint.strokeWidth = sw * 2.4f
        auraPaint.alpha = 38
        canvas.drawPath(path, auraPaint)

        auraPaint.strokeWidth = sw * 1.65f
        auraPaint.alpha = 75
        canvas.drawPath(path, auraPaint)

        auraPaint.strokeWidth = sw * 1.1f
        auraPaint.alpha = 145
        canvas.drawPath(path, auraPaint)

        val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = AndroidColor.WHITE
            alpha = 255
            strokeWidth = (sw * 0.34f).coerceAtLeast(2.5f)
        }
        canvas.drawPath(path, corePaint)
    }

    private fun lerpColor(c1: Int, c2: Int, t: Float): Int {
        val clamped = t.coerceIn(0f, 1f)
        val a = (AndroidColor.alpha(c1) + (AndroidColor.alpha(c2) - AndroidColor.alpha(c1)) * clamped).toInt().coerceIn(0, 255)
        val r = (AndroidColor.red(c1) + (AndroidColor.red(c2) - AndroidColor.red(c1)) * clamped).toInt().coerceIn(0, 255)
        val g = (AndroidColor.green(c1) + (AndroidColor.green(c2) - AndroidColor.green(c1)) * clamped).toInt().coerceIn(0, 255)
        val b = (AndroidColor.blue(c1) + (AndroidColor.blue(c2) - AndroidColor.blue(c1)) * clamped).toInt().coerceIn(0, 255)
        return AndroidColor.argb(a, r, g, b)
    }

    private fun drawTwoToneFadeStroke(canvas: Canvas, stroke: FreehandStroke) {
        val filtered = filterClosePoints(stroke.points, 2f)
        if (filtered.isEmpty()) return
        val sw = stroke.strokeWidth.coerceAtLeast(4f)
        val seedBase = if (stroke.effectSeed != 0L) stroke.effectSeed else 2026L

        if (filtered.size == 1) {
            val pt = filtered[0]
            sprayMistPaint.color = stroke.secondaryColor
            sprayMistPaint.alpha = 70
            canvas.drawCircle(pt.x, pt.y, sw * 0.65f, sprayMistPaint)
            sprayMistPaint.color = stroke.color
            sprayMistPaint.alpha = 140
            canvas.drawCircle(pt.x, pt.y, sw * 0.45f, sprayMistPaint)
            drawSprayCone(canvas, pt.x, pt.y, sw * 1.15f, stroke.color, 18)
            drawSprayCone(canvas, pt.x, pt.y, sw * 0.95f, stroke.secondaryColor, 14)
            return
        }

        val baseSampled = sampleSmoothedQuadPoints(filtered)
        val densePoints = ArrayList<DrawPoint>(baseSampled.size * 2)
        densePoints.add(baseSampled[0])
        for (i in 0 until baseSampled.size - 1) {
            val a = baseSampled[i]
            val b = baseSampled[i + 1]
            val segDist = hypot(b.x - a.x, b.y - a.y)
            val subSteps = (segDist / 6f).toInt().coerceIn(1, 16)
            for (s in 1..subSteps) {
                val frac = s.toFloat() / subSteps
                densePoints.add(DrawPoint(a.x + (b.x - a.x) * frac, a.y + (b.y - a.y) * frac))
            }
        }

        val segCount = (densePoints.size - 1).coerceAtLeast(1)
        val mistPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = sw * 1.25f
        }
        val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = sw * 0.72f
        }

        for (i in 0 until segCount) {
            val p0 = densePoints[i]
            val p1 = densePoints[i + 1]
            val t = i.toFloat() / segCount.toFloat()
            val segColor = lerpColor(stroke.color, stroke.secondaryColor, t)

            mistPaint.color = segColor
            mistPaint.alpha = 55
            canvas.drawLine(p0.x, p0.y, p1.x, p1.y, mistPaint)

            corePaint.color = segColor
            corePaint.alpha = 185
            canvas.drawLine(p0.x, p0.y, p1.x, p1.y, corePaint)

            val rng = Random(seedBase xor i.toLong())
            // Deterministic aerosol cone specks around segment midpoint
            val mx = (p0.x + p1.x) * 0.5f
            val my = (p0.y + p1.y) * 0.5f
            val r = sw * 0.55f
            for (sp in 0 until 8) {
                val theta = rng.nextFloat() * (2f * PI.toFloat())
                val d = r * sqrt(rng.nextFloat())
                fillPaint.color = segColor
                fillPaint.alpha = (95 + rng.nextInt(135)).coerceIn(40, 230)
                canvas.drawCircle(mx + cos(theta) * d, my + sin(theta) * d, 0.8f + rng.nextFloat() * 1.7f, fillPaint)
            }
            if (rng.nextFloat() < 0.22f) {
                val edgeTheta = rng.nextFloat() * (2f * PI.toFloat())
                val edgeDist = r * (0.95f + rng.nextFloat() * 0.55f)
                fillPaint.color = segColor
                fillPaint.alpha = 180
                canvas.drawCircle(
                    mx + cos(edgeTheta) * edgeDist,
                    my + sin(edgeTheta) * edgeDist,
                    1.2f + rng.nextFloat() * 2.4f,
                    fillPaint
                )
            }
        }
        fillPaint.alpha = 255
    }

    private fun drawSlapHandstyleStroke(canvas: Canvas, stroke: FreehandStroke) {
        val filtered = filterClosePoints(stroke.points, 2f)
        if (filtered.isEmpty()) return
        val sw = stroke.strokeWidth.coerceAtLeast(4f)

        fillPaint.color = stroke.color
        fillPaint.alpha = 255

        if (filtered.size == 1) {
            val pt = filtered[0]
            val dotPath = buildTag3dNibPath(listOf(pt), sw * 1.15f)
            canvas.drawPath(dotPath, fillPaint)
            canvas.drawCircle(pt.x, pt.y, sw * 0.48f, fillPaint)
            for (drip in stroke.drips) {
                drawDrip(canvas, drip)
            }
            return
        }

        for (i in 0 until filtered.size - 1) {
            val p0 = filtered[i]
            val p1 = filtered[i + 1]
            val dist = hypot(p1.x - p0.x, p1.y - p0.y)
            val speedT = ((dist - 6f) / 36f).coerceIn(0f, 1f)
            val segW = sw * (1.35f - speedT * 0.80f)
            val segPath = Path()
            addChiselNibQuad(segPath, p0, p1, segW)
            canvas.drawPath(segPath, fillPaint)
            canvas.drawCircle(p0.x, p0.y, segW * 0.40f, fillPaint)
            if (i == filtered.size - 2) {
                canvas.drawCircle(p1.x, p1.y, segW * 0.40f, fillPaint)
            }
        }

        if (stroke.drips.isNotEmpty()) {
            for (drip in stroke.drips) {
                drawDrip(canvas, drip)
            }
        } else {
            val seed = if (stroke.effectSeed != 0L) stroke.effectSeed else 7331L
            val rng = Random(seed)
            val dripCount = (filtered.size / 3).coerceIn(2, 4)
            for (d in 0 until dripCount) {
                val idx = (((d + 1).toFloat() / (dripCount + 1)) * (filtered.size - 1)).toInt()
                    .coerceIn(0, filtered.lastIndex)
                val anchor = filtered[idx]
                val length = sw * (1.5f + rng.nextFloat() * 3.5f)
                val topHalf = (sw * (0.20f + rng.nextFloat() * 0.14f)).coerceAtLeast(2.5f)
                val tipR = (topHalf * (0.58f + rng.nextFloat() * 0.22f)).coerceAtLeast(2.5f)
                drawDrip(
                    canvas,
                    DripDrop(
                        startX = anchor.x + (rng.nextFloat() - 0.5f) * sw * 0.25f,
                        startY = anchor.y,
                        length = length,
                        tipRadius = tipR,
                        color = stroke.color,
                        topHalfWidth = topHalf
                    )
                )
            }
        }
    }

    /**
     * Renders a realistic aerosol spray can dispersion cone
     */
    private fun drawSprayCone(canvas: Canvas, cx: Float, cy: Float, radius: Float, color: Int, particleCount: Int) {
        val r = radius * 0.5f

        // 1. Soft aerosol center mist
        val baseAlpha = AndroidColor.alpha(color)
        sprayMistPaint.color = color
        sprayMistPaint.alpha = (baseAlpha * 0.12f).toInt().coerceIn(10, 40)
        canvas.drawCircle(cx, cy, r * 0.6f, sprayMistPaint)

        // 2. High velocity aerosol specks
        for (i in 0 until particleCount) {
            val theta = Random.nextFloat() * (2 * PI.toFloat())
            // Non-linear falloff (denser in center, feathering out to rim)
            val distFactor = Random.nextFloat()
            val dist = r * sqrt(distFactor)
            val px = cx + cos(theta) * dist
            val py = cy + sin(theta) * dist

            val speckRadius = (Random.nextFloat() * 1.5f + 0.6f)
            val speckAlpha = (baseAlpha * (0.4f + 0.55f * (1f - dist / r))).toInt().coerceIn(40, 255)

            fillPaint.color = color
            fillPaint.alpha = speckAlpha
            canvas.drawCircle(px, py, speckRadius, fillPaint)
        }

        // 3. Occasional stray overspray splat outside main nozzle
        if (Random.nextFloat() < 0.08f) {
            val strayTheta = Random.nextFloat() * (2 * PI.toFloat())
            val strayDist = r * (1.15f + Random.nextFloat() * 0.45f)
            fillPaint.color = color
            fillPaint.alpha = (baseAlpha * 0.7f).toInt().coerceIn(30, 220)
            canvas.drawCircle(
                cx + cos(strayTheta) * strayDist,
                cy + sin(strayTheta) * strayDist,
                Random.nextFloat() * 1.8f + 0.8f,
                fillPaint
            )
        }
    }

    /**
     * Draws a single gravity paint drip with tapered trail and teardrop droplet
     */
    fun drawDrip(canvas: Canvas, drip: DripDrop) {
        val startX = drip.startX
        val startY = drip.startY
        val length = drip.length
        val endY = startY + length
        val tipR = drip.tipRadius

        val dripPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = drip.color
            style = Paint.Style.FILL
        }

        // Tapered drip path (top 0.6x-1.0x line width tapering to a round bead)
        val topWidth = drip.topHalfWidth
        val bottomWidth = tipR * 0.7f
        val path = Path().apply {
            moveTo(startX - topWidth, startY)
            lineTo(startX + topWidth, startY)
            lineTo(startX + bottomWidth, endY - tipR * 0.5f)
            lineTo(startX - bottomWidth, endY - tipR * 0.5f)
            close()
        }
        canvas.drawPath(path, dripPaint)

        // Rounded teardrop bead at bottom
        canvas.drawCircle(startX, endY, tipR, dripPaint)

        // Wet glossy highlight reflection on the droplet
        val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.WHITE
            alpha = 180
            style = Paint.Style.FILL
        }
        canvas.drawCircle(startX - tipR * 0.3f, endY - tipR * 0.3f, tipR * 0.35f, highlightPaint)
    }

    /**
     * Generates a drip drop based on a touch point and brush size:
     * length random 1.5x–6x strokeWidth (times dripMultiplier),
     * drip top 0.6x–1.0x line width, tapering to a round bead.
     */
    fun createDripFromPoint(
        x: Float,
        y: Float,
        strokeWidth: Float,
        color: Int,
        dripMultiplier: Float = 1f,
        lineWidth: Float = strokeWidth
    ): DripDrop {
        val length = strokeWidth * (1.5f + Random.nextFloat() * 4.5f) * dripMultiplier
        val topFullWidth = lineWidth * (0.6f + Random.nextFloat() * 0.4f)
        val topHalf = (topFullWidth * 0.5f).coerceAtLeast(2.5f)
        val tipR = (topHalf * (0.5f + Random.nextFloat() * 0.25f)).coerceAtLeast(2.5f)
        return DripDrop(
            startX = x,
            startY = y,
            length = length,
            tipRadius = tipR,
            color = color,
            topHalfWidth = topHalf
        )
    }

    fun createRunsStampDrips(cx: Float, cy: Float, sizePx: Float, color: Int, seed: Long): List<DripDrop> {
        val rng = Random(if (seed != 0L) seed else 1337L)
        val spread = sizePx * 0.35f
        return List(3) { idx ->
            val offsetFactor = when (idx) {
                0 -> 0f
                1 -> -0.55f
                else -> 0.55f
            }
            val jitterX = (rng.nextFloat() - 0.5f) * sizePx * 0.12f
            val lengthScale = if (idx == 0) 0.95f + rng.nextFloat() * 0.2f else 0.55f + rng.nextFloat() * 0.35f
            val topHalf = (sizePx * (if (idx == 0) 0.11f else 0.08f)).coerceAtLeast(3f)
            val tipR = (topHalf * (0.55f + rng.nextFloat() * 0.2f)).coerceAtLeast(2.5f)
            DripDrop(
                startX = cx + offsetFactor * spread + jitterX,
                startY = cy - sizePx * 0.25f,
                length = sizePx * lengthScale,
                tipRadius = tipR,
                color = color,
                topHalfWidth = topHalf
            )
        }
    }

    fun drawEffectStamp(
        canvas: Canvas,
        stamp: EffectStamp,
        cx: Float,
        cy: Float,
        sizePx: Float,
        color: Int,
        seed: Long = 0L,
        precomputedDrips: List<DripDrop> = emptyList()
    ) {
        when (stamp) {
            EffectStamp.SHINE -> {
                val r = sizePx * 0.5f
                val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = color
                    alpha = 45
                    style = Paint.Style.FILL
                }
                canvas.drawCircle(cx, cy, r * 0.7f, glowPaint)
                val starPath = Path().apply {
                    moveTo(cx, cy - r)
                    quadTo(cx, cy, cx + r, cy)
                    quadTo(cx, cy, cx, cy + r)
                    quadTo(cx, cy, cx - r, cy)
                    quadTo(cx, cy, cx, cy - r)
                    close()
                }
                val mainFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.FILL
                    this.color = color
                }
                val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = (sizePx * 0.035f).coerceIn(2.5f, 8f)
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                    this.color = AndroidColor.BLACK
                }
                val whiteCore = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.FILL
                    this.color = AndroidColor.WHITE
                }
                canvas.drawPath(starPath, mainFill)
                canvas.drawPath(starPath, outline)
                canvas.drawCircle(cx, cy, r * 0.22f, whiteCore)
            }
            EffectStamp.SPLATTER -> {
                drawSplatterBomb(canvas, cx, cy, sizePx * 0.5f, color, count = 42, seed = seed)
            }
            EffectStamp.RUNS -> {
                val drips = precomputedDrips.ifEmpty { createRunsStampDrips(cx, cy, sizePx, color, seed) }
                for (d in drips) {
                    drawDrip(canvas, d)
                }
            }
        }
    }

    /**
     * Composites a wall texture bitmap with the user's freehand drawing layer
     */
    fun compositeArtwork(
        width: Int,
        height: Int,
        wallType: WallType,
        drawingBitmap: Bitmap,
        context: Context
    ): Bitmap {
        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)

        // 1. Draw wall background directly by WallType (supports HELLO_SLAP_STICKER & all walls)
        GraffitiRenderer.drawWall(canvas, width.toFloat(), height.toFloat(), wallType, false, context)

        // 2. Composite drawing on top
        canvas.drawBitmap(drawingBitmap, 0f, 0f, null)

        return result
    }

    /**
     * Saves the drawn canvas artwork to device Pictures gallery
     */
    fun saveDrawnArtwork(
        context: Context,
        drawingBitmap: Bitmap,
        wallType: WallType,
        isTransparent: Boolean = false
    ): Result<Uri> {
        return try {
            val finalBitmap = if (isTransparent || wallType == WallType.TRANSPARENT) {
                drawingBitmap
            } else {
                compositeArtwork(drawingBitmap.width, drawingBitmap.height, wallType, drawingBitmap, context)
            }

            val filename = "Graffiti_Freehand_${System.currentTimeMillis()}.png"
            val uri: Uri?

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, filename)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/GraffitiCreator")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }

                val resolver = context.contentResolver
                val imageUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return Result.failure(Exception("Failed to create MediaStore entry"))

                resolver.openOutputStream(imageUri)?.use { out ->
                    finalBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }

                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(imageUri, values, null, null)
                uri = imageUri
            } else {
                val picturesDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
                val appDir = File(picturesDir, "GraffitiCreator").apply { mkdirs() }
                val file = File(appDir, filename)
                FileOutputStream(file).use { out ->
                    finalBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                uri = Uri.fromFile(file)
            }

            Result.success(uri)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Stencils & Slap Stickers Rack:
     * Renders authentic downtown street art stencils and slaps directly onto the canvas.
     */
    fun drawStencil(canvas: Canvas, stencil: StreetStencil, cx: Float, cy: Float, size: Float, color: Int) {
        val s = (size * 2.2f).coerceIn(40f, 160f)
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 4.5f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            this.color = AndroidColor.BLACK
        }
        val mainFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            this.color = color
        }
        val whitePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            this.color = AndroidColor.WHITE
        }

        // Soft aerosol spray halo behind stencil
        drawSprayCone(canvas, cx, cy, s * 0.9f, color, 28)

        when (stencil) {
            StreetStencil.CROWN -> {
                // Classic 3-point street king crown
                val w = s * 0.55f
                val h = s * 0.42f
                val path = Path().apply {
                    moveTo(cx - w, cy + h * 0.4f)
                    lineTo(cx + w, cy + h * 0.4f)
                    lineTo(cx + w * 0.85f, cy - h * 0.45f)
                    lineTo(cx + w * 0.35f, cy)
                    lineTo(cx, cy - h * 0.85f)
                    lineTo(cx - w * 0.35f, cy)
                    lineTo(cx - w * 0.85f, cy - h * 0.45f)
                    close()
                }
                canvas.drawPath(path, mainFillPaint)
                canvas.drawPath(path, strokePaint)

                // 3 Tip jewel circles
                canvas.drawCircle(cx - w * 0.85f, cy - h * 0.45f, 5f, whitePaint)
                canvas.drawCircle(cx, cy - h * 0.85f, 6.5f, whitePaint)
                canvas.drawCircle(cx + w * 0.85f, cy - h * 0.45f, 5f, whitePaint)

                canvas.drawCircle(cx - w * 0.85f, cy - h * 0.45f, 5f, strokePaint)
                canvas.drawCircle(cx, cy - h * 0.85f, 6.5f, strokePaint)
                canvas.drawCircle(cx + w * 0.85f, cy - h * 0.45f, 5f, strokePaint)
            }

            StreetStencil.LIGHTNING -> {
                // High-voltage street shocker bolt
                val w = s * 0.35f
                val h = s * 0.75f
                val path = Path().apply {
                    moveTo(cx - w * 0.2f, cy - h * 0.5f)
                    lineTo(cx + w * 0.9f, cy - h * 0.5f)
                    lineTo(cx + w * 0.1f, cy - h * 0.05f)
                    lineTo(cx + w * 0.7f, cy - h * 0.05f)
                    lineTo(cx - w * 0.8f, cy + h * 0.55f)
                    lineTo(cx - w * 0.15f, cy + h * 0.08f)
                    lineTo(cx - w * 0.7f, cy + h * 0.08f)
                    close()
                }
                canvas.drawPath(path, mainFillPaint)
                canvas.drawPath(path, strokePaint)
                // Center inner shine
                val innerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = AndroidColor.WHITE
                    style = Paint.Style.STROKE
                    strokeWidth = 2.5f
                }
                canvas.drawLine(cx, cy - h * 0.35f, cx + w * 0.2f, cy - h * 0.1f, innerPaint)
            }

            StreetStencil.BOOMBOX -> {
                // Retro 1980s street cassette blaster
                val bw = s * 0.65f
                val bh = s * 0.42f
                val bodyRect = android.graphics.RectF(cx - bw, cy - bh * 0.5f, cx + bw, cy + bh * 0.8f)
                canvas.drawRoundRect(bodyRect, 10f, 10f, mainFillPaint)
                canvas.drawRoundRect(bodyRect, 10f, 10f, strokePaint)

                // Handle arch on top
                val handleRect = android.graphics.RectF(cx - bw * 0.45f, cy - bh * 0.9f, cx + bw * 0.45f, cy - bh * 0.35f)
                val handlePaint = Paint(strokePaint).apply { strokeWidth = 5f }
                canvas.drawRoundRect(handleRect, 6f, 6f, handlePaint)

                // Twin speaker circles
                val spkRadius = bh * 0.38f
                val leftSpkX = cx - bw * 0.52f
                val rightSpkX = cx + bw * 0.52f
                val spkY = cy + bh * 0.15f

                val spkBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = AndroidColor.BLACK
                    style = Paint.Style.FILL
                }
                canvas.drawCircle(leftSpkX, spkY, spkRadius, spkBg)
                canvas.drawCircle(rightSpkX, spkY, spkRadius, spkBg)
                canvas.drawCircle(leftSpkX, spkY, spkRadius * 0.45f, whitePaint)
                canvas.drawCircle(rightSpkX, spkY, spkRadius * 0.45f, whitePaint)

                // Cassette door
                val deckRect = android.graphics.RectF(cx - bw * 0.2f, cy - bh * 0.15f, cx + bw * 0.2f, cy + bh * 0.45f)
                canvas.drawRoundRect(deckRect, 4f, 4f, strokePaint)
            }

            StreetStencil.STAR_FLARE -> {
                // 4-point aerosol glint star
                val r = s * 0.55f
                val path = Path().apply {
                    moveTo(cx, cy - r)
                    quadTo(cx, cy, cx + r, cy)
                    quadTo(cx, cy, cx, cy + r)
                    quadTo(cx, cy, cx - r, cy)
                    quadTo(cx, cy, cx, cy - r)
                    close()
                }
                canvas.drawPath(path, mainFillPaint)
                canvas.drawPath(path, strokePaint)
                canvas.drawCircle(cx, cy, r * 0.22f, whitePaint)
            }

            StreetStencil.SKULL -> {
                // Downtown street skater skull
                val r = s * 0.4f
                val skullPath = Path().apply {
                    addCircle(cx, cy - r * 0.25f, r * 0.75f, Path.Direction.CW)
                }
                canvas.drawPath(skullPath, mainFillPaint)

                // Jaw
                val jawRect = android.graphics.RectF(cx - r * 0.45f, cy + r * 0.2f, cx + r * 0.45f, cy + r * 0.85f)
                canvas.drawRoundRect(jawRect, 6f, 6f, mainFillPaint)
                canvas.drawRoundRect(jawRect, 6f, 6f, strokePaint)
                canvas.drawPath(skullPath, strokePaint)

                // Eye sockets
                val eyePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = AndroidColor.BLACK
                    style = Paint.Style.FILL
                }
                canvas.drawCircle(cx - r * 0.32f, cy - r * 0.2f, r * 0.22f, eyePaint)
                canvas.drawCircle(cx + r * 0.32f, cy - r * 0.2f, r * 0.22f, eyePaint)
                // Nose triangle
                val nosePath = Path().apply {
                    moveTo(cx, cy + r * 0.05f)
                    lineTo(cx - r * 0.12f, cy + r * 0.22f)
                    lineTo(cx + r * 0.12f, cy + r * 0.22f)
                    close()
                }
                canvas.drawPath(nosePath, eyePaint)
                // Teeth lines
                canvas.drawLine(cx - r * 0.25f, cy + r * 0.55f, cx + r * 0.25f, cy + r * 0.55f, strokePaint)
                canvas.drawLine(cx - r * 0.12f, cy + r * 0.4f, cx - r * 0.12f, cy + r * 0.7f, strokePaint)
                canvas.drawLine(cx + r * 0.12f, cy + r * 0.4f, cx + r * 0.12f, cy + r * 0.7f, strokePaint)
            }

            StreetStencil.SLAP_STICKER -> {
                // Classic "HELLO MY NAME IS" vinyl slap sticker
                val sw = s * 0.65f
                val sh = s * 0.42f
                val stickerRect = android.graphics.RectF(cx - sw, cy - sh, cx + sw, cy + sh)
                val slapBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = AndroidColor.WHITE
                    style = Paint.Style.FILL
                }
                canvas.drawRoundRect(stickerRect, 8f, 8f, slapBg)
                canvas.drawRoundRect(stickerRect, 8f, 8f, strokePaint)

                // Red top banner
                val bannerRect = android.graphics.RectF(cx - sw, cy - sh, cx + sw, cy - sh * 0.3f)
                val bannerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = AndroidColor.rgb(235, 45, 55)
                    style = Paint.Style.FILL
                }
                canvas.drawRoundRect(bannerRect, 8f, 8f, bannerPaint)

                val tagTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = AndroidColor.WHITE
                    textSize = sh * 0.4f
                    isFakeBoldText = true
                    textAlign = Paint.Align.CENTER
                }
                canvas.drawText("HELLO", cx, cy - sh * 0.45f, tagTextPaint)

                // Subtitle
                val subPaint = Paint(tagTextPaint).apply {
                    this.color = AndroidColor.BLACK
                    textSize = sh * 0.2f
                    isFakeBoldText = true
                }
                canvas.drawText("MY NAME IS", cx, cy - sh * 0.08f, subPaint)

                // Downtown signature graffiti scribble across sticker
                val inkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = color
                    strokeWidth = 3.5f
                    style = Paint.Style.STROKE
                    strokeCap = Paint.Cap.ROUND
                }
                val tagPath = Path().apply {
                    moveTo(cx - sw * 0.65f, cy + sh * 0.45f)
                    quadTo(cx - sw * 0.2f, cy + sh * 0.15f, cx, cy + sh * 0.45f)
                    quadTo(cx + sw * 0.3f, cy + sh * 0.65f, cx + sw * 0.65f, cy + sh * 0.35f)
                }
                canvas.drawPath(tagPath, inkPaint)
            }
        }
    }

    /**
     * Downtown Street FX: Detonates an aerosol splatter bomb of micro-droplets
     */
    fun drawSplatterBomb(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        color: Int,
        count: Int = 36,
        seed: Long = 0L
    ) {
        val splatterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.FILL
        }
        val rng = Random(if (seed != 0L) seed else System.currentTimeMillis())
        val sizeScale = (radius / 60f).coerceIn(0.6f, 2.8f)
        for (i in 0 until count) {
            val angle = rng.nextFloat() * 2f * PI.toFloat()
            val dist = rng.nextFloat() * radius * 1.15f
            val px = cx + cos(angle) * dist
            val py = cy + sin(angle) * dist
            val dotRadius = (rng.nextFloat() * 4.5f + 1.2f) * sizeScale * (1f - dist / (radius * 1.35f)).coerceAtLeast(0.3f)
            splatterPaint.alpha = (rng.nextFloat() * 150 + 105).toInt()
            canvas.drawCircle(px, py, dotRadius, splatterPaint)
        }
    }
    /**
     * 3D BUBBLE TWIST FLOW ENGINE:
     * Procedurally calculates running stroke curvature and arc-length to generate:
     * 1. 3D Extrusion Shadow Block (depth into the wall)
     * 2. Outer Comic Tar Outline
     * 3. Two-Tone Twisting Ribbon Body (vibrant top face vs. shaded underbelly)
     * 4. Glossy Bubble Specular Shine Pills along curve apexes
     */
    private fun drawBubbleTwist3dStroke(canvas: Canvas, stroke: FreehandStroke) {
        val filtered = filterClosePoints(stroke.points, 2f)
        if (filtered.isEmpty()) return
        val sw = stroke.strokeWidth.coerceAtLeast(6f)

        if (filtered.size == 1) {
            val pt = filtered[0]
            val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = 0xFF101218.toInt()
            }
            val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = stroke.color
            }
            val glossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = AndroidColor.WHITE
                alpha = 220
            }
            canvas.drawCircle(pt.x + sw * 0.25f, pt.y + sw * 0.25f, sw * 0.72f, shadowPaint)
            canvas.drawCircle(pt.x, pt.y, sw * 0.65f, shadowPaint)
            canvas.drawCircle(pt.x, pt.y, sw * 0.52f, bodyPaint)
            canvas.drawCircle(pt.x - sw * 0.18f, pt.y - sw * 0.18f, (sw * 0.14f).coerceAtLeast(2f), glossPaint)
            return
        }

        val smoothed = sampleSmoothedQuadPoints(filtered)
        if (smoothed.size < 2) return

        var totalDist = 0f
        val distances = FloatArray(smoothed.size)
        for (i in 1 until smoothed.size) {
            val dx = smoothed[i].x - smoothed[i - 1].x
            val dy = smoothed[i].y - smoothed[i - 1].y
            totalDist += kotlin.math.hypot(dx, dy)
            distances[i] = totalDist
        }

        val wavelength = (sw * 4.2f).coerceAtLeast(60f)

        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = 0xFF101218.toInt()
            alpha = 240
        }

        val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = 0xFF12141C.toInt()
        }

        val topFacePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = stroke.color
        }

        val hsv = FloatArray(3)
        AndroidColor.colorToHSV(stroke.color, hsv)
        hsv[1] = (hsv[1] * 1.15f).coerceAtMost(1f)
        hsv[2] = (hsv[2] * 0.62f).coerceAtLeast(0.15f)
        val underbellyColor = AndroidColor.HSVToColor(hsv)

        val underbellyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = underbellyColor
        }

        val glossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = AndroidColor.WHITE
            alpha = 210
        }

        val depthStep = (sw * 0.12f).coerceIn(2f, 6f)
        for (step in 6 downTo 1) {
            val ox = step * depthStep
            val oy = step * depthStep
            for (i in 0 until smoothed.size - 1) {
                val p1 = smoothed[i]
                val p2 = smoothed[i + 1]
                val phase = (distances[i] / wavelength) * (2f * Math.PI.toFloat())
                val twistScale = 0.45f + 0.55f * kotlin.math.abs(kotlin.math.cos(phase))
                shadowPaint.strokeWidth = sw * 1.35f * twistScale
                canvas.drawLine(p1.x + ox, p1.y + oy, p2.x + ox, p2.y + oy, shadowPaint)
            }
        }

        for (i in 0 until smoothed.size - 1) {
            val p1 = smoothed[i]
            val p2 = smoothed[i + 1]
            val phase = (distances[i] / wavelength) * (2f * Math.PI.toFloat())
            val twistScale = 0.45f + 0.55f * kotlin.math.abs(kotlin.math.cos(phase))
            outlinePaint.strokeWidth = sw * 1.25f * twistScale
            canvas.drawLine(p1.x, p1.y, p2.x, p2.y, outlinePaint)
        }

        for (i in 0 until smoothed.size - 1) {
            val p1 = smoothed[i]
            val p2 = smoothed[i + 1]
            val phase = (distances[i] / wavelength) * (2f * Math.PI.toFloat())
            val cosVal = kotlin.math.cos(phase)
            val twistScale = 0.35f + 0.65f * kotlin.math.abs(cosVal)
            val isTop = cosVal >= 0f

            val activePaint = if (isTop) topFacePaint else underbellyPaint
            activePaint.strokeWidth = sw * 0.92f * twistScale
            canvas.drawLine(p1.x, p1.y, p2.x, p2.y, activePaint)
        }

        val highlightOffset = -sw * 0.22f
        for (i in 0 until smoothed.size - 1) {
            val phase = (distances[i] / wavelength) * (2f * Math.PI.toFloat())
            if (kotlin.math.cos(phase) > 0.4f && (i % 3 == 0)) {
                val p1 = smoothed[i]
                val p2 = smoothed[kotlin.math.min(i + 1, smoothed.size - 1)]
                glossPaint.strokeWidth = (sw * 0.22f).coerceAtLeast(3f)
                canvas.drawLine(
                    p1.x + highlightOffset, p1.y + highlightOffset,
                    p2.x + highlightOffset, p2.y + highlightOffset,
                    glossPaint
                )
            }
        }
    }
}