package com.example.engine

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.example.data.model.BackgroundStyleMode
import com.example.data.model.CraftRecipe
import com.example.data.model.IconShapeType
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

object CraftRenderEngine {

    fun renderIcon(
        foreground: Bitmap?,
        recipe: CraftRecipe,
        sizePx: Int,
        dynamicCalendarDay: Int? = null
    ): Bitmap {
        val out = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val pad = sizePx * 0.06f
        val iconRect = RectF(pad, pad, sizePx - pad, sizePx - pad)

        val clipPath = buildShapePath(iconRect, recipe.shapeType, recipe.cornerRadiusRatio)

        // 1. Soft elevation shadow
        if (recipe.shapeType != IconShapeType.NONE && recipe.elevationShadow > 0.02f) {
            val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb((recipe.elevationShadow * 75).toInt().coerceIn(0, 120), 10, 18, 36)
                maskFilter = BlurMaskFilter((sizePx * 0.045f * recipe.elevationShadow).coerceAtLeast(1f), BlurMaskFilter.Blur.NORMAL)
            }
            canvas.save()
            canvas.translate(0f, sizePx * 0.024f * recipe.elevationShadow)
            canvas.drawPath(clipPath, shadowPaint)
            canvas.restore()
        }

        // 2. Background layer (iconback)
        if (recipe.shapeType != IconShapeType.NONE && recipe.iconbackEnabled) {
            canvas.save()
            canvas.clipPath(clipPath)
            drawBackgroundLayer(canvas, iconRect, foreground, recipe)

            // 3. Foreground layer inside mask
            if (foreground != null) {
                drawForegroundLayer(canvas, iconRect, foreground, recipe)
            }

            // 4. Inner glass/ceramic specular rim (iconupon)
            if (recipe.iconuponEnabled && recipe.innerGlow > 0.01f) {
                drawSpecularOverlay(canvas, iconRect, clipPath, recipe)
            }
            canvas.restore()
        } else {
            if (foreground != null) {
                drawForegroundLayer(canvas, iconRect, foreground, recipe)
            }
        }

        // 5. Dynamic calendar day badge if enabled
        if (dynamicCalendarDay != null) {
            drawDynamicCalendarOverlay(canvas, iconRect, dynamicCalendarDay)
        }

        return out
    }

    private fun drawBackgroundLayer(
        canvas: Canvas,
        bounds: RectF,
        foreground: Bitmap?,
        recipe: CraftRecipe
    ) {
        val primaryColor = if (recipe.backgroundMode == BackgroundStyleMode.ADAPTIVE_AUTO && foreground != null) {
            blendWithWhite(IconProcessor.extractDominantAccent(foreground), 0.72f)
        } else {
            recipe.backgroundTintHex.toInt()
        }
        val secondaryColor = if (recipe.backgroundMode == BackgroundStyleMode.ADAPTIVE_AUTO && foreground != null) {
            blendWithBlack(IconProcessor.extractDominantAccent(foreground), 0.12f)
        } else {
            recipe.backgroundSecondaryHex.toInt()
        }

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        when (recipe.backgroundMode) {
            BackgroundStyleMode.SOLID -> {
                bgPaint.color = primaryColor
                canvas.drawRect(bounds, bgPaint)
            }
            BackgroundStyleMode.GRADIENT, BackgroundStyleMode.ADAPTIVE_AUTO -> {
                bgPaint.shader = LinearGradient(
                    bounds.left, bounds.top,
                    bounds.right, bounds.bottom,
                    primaryColor, secondaryColor,
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(bounds, bgPaint)
            }
            BackgroundStyleMode.FROSTED -> {
                bgPaint.shader = LinearGradient(
                    bounds.left, bounds.top,
                    bounds.right, bounds.bottom,
                    primaryColor, secondaryColor,
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(bounds, bgPaint)
                val radial = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = RadialGradient(
                        bounds.centerX(), bounds.top + bounds.height() * 0.25f,
                        bounds.width() * 0.75f,
                        Color.argb(90, 255, 255, 255),
                        Color.argb(0, 255, 255, 255),
                        Shader.TileMode.CLAMP
                    )
                }
                canvas.drawRect(bounds, radial)
            }
            BackgroundStyleMode.METALLIC -> {
                bgPaint.shader = LinearGradient(
                    bounds.left, bounds.top,
                    bounds.right, bounds.bottom,
                    intArrayOf(primaryColor, Color.WHITE, secondaryColor, primaryColor),
                    floatArrayOf(0f, 0.35f, 0.7f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(bounds, bgPaint)
                val brushPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(22, 255, 255, 255)
                    strokeWidth = 1.5f
                }
                var y = bounds.top
                while (y < bounds.bottom) {
                    canvas.drawLine(bounds.left, y, bounds.right, y, brushPaint)
                    y += 4f
                }
            }
        }
    }

    private fun drawForegroundLayer(
        canvas: Canvas,
        bounds: RectF,
        foreground: Bitmap,
        recipe: CraftRecipe
    ) {
        val targetW = bounds.width() * recipe.foregroundScale
        val targetH = bounds.height() * recipe.foregroundScale
        val cx = bounds.centerX() + bounds.width() * recipe.offsetX
        val cy = bounds.centerY() + bounds.height() * recipe.offsetY
        val dst = RectF(cx - targetW / 2f, cy - targetH / 2f, cx + targetW / 2f, cy + targetH / 2f)

        val zoom = recipe.cropZoom.coerceIn(1.0f, 2.2f)
        val srcRect = if (zoom > 1.01f) {
            val cropW = (foreground.width / zoom).toInt().coerceAtLeast(1)
            val cropH = (foreground.height / zoom).toInt().coerceAtLeast(1)
            val left = ((foreground.width - cropW) / 2).coerceIn(0, foreground.width - 1)
            val top = ((foreground.height - cropH) / 2).coerceIn(0, foreground.height - 1)
            android.graphics.Rect(left, top, (left + cropW).coerceAtMost(foreground.width), (top + cropH).coerceAtMost(foreground.height))
        } else {
            null
        }

        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        if (recipe.monochromeTint) {
            paint.colorFilter = PorterDuffColorFilter(recipe.monochromeColorHex.toInt(), PorterDuff.Mode.SRC_IN)
        } else if (abs(recipe.saturation - 1.0f) > 0.02f) {
            val cm = ColorMatrix().apply { setSaturation(recipe.saturation) }
            paint.colorFilter = ColorMatrixColorFilter(cm)
        }
        canvas.drawBitmap(foreground, srcRect, dst, paint)
    }

    private fun drawSpecularOverlay(
        canvas: Canvas,
        bounds: RectF,
        clipPath: Path,
        recipe: CraftRecipe
    ) {
        val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = (bounds.width() * 0.022f).coerceAtLeast(1.5f)
            shader = LinearGradient(
                bounds.left, bounds.top,
                bounds.left, bounds.bottom,
                Color.argb((recipe.innerGlow * 170).toInt().coerceIn(0, 220), 255, 255, 255),
                Color.argb((recipe.innerGlow * 25).toInt().coerceIn(0, 80), 0, 0, 0),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawPath(clipPath, rimPaint)
    }

    private fun drawDynamicCalendarOverlay(canvas: Canvas, bounds: RectF, day: Int) {
        val badgeW = bounds.width() * 0.44f
        val badgeH = bounds.height() * 0.44f
        val badgeRect = RectF(
            bounds.right - badgeW - bounds.width() * 0.08f,
            bounds.bottom - badgeH - bounds.height() * 0.08f,
            bounds.right - bounds.width() * 0.08f,
            bounds.bottom - bounds.height() * 0.08f
        )
        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1")
            style = Paint.Style.STROKE
            strokeWidth = max(1.5f, bounds.width() * 0.012f)
        }
        canvas.drawRoundRect(badgeRect, badgeW * 0.28f, badgeW * 0.28f, badgePaint)
        canvas.drawRoundRect(badgeRect, badgeW * 0.28f, badgeW * 0.28f, borderPaint)

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = badgeH * 0.56f
        }
        val textY = badgeRect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(day.toString(), badgeRect.centerX(), textY, textPaint)
    }

    fun buildShapePath(bounds: RectF, shapeType: IconShapeType, cornerRatio: Float): Path {
        val path = Path()
        when (shapeType) {
            IconShapeType.SQUIRCLE_G2 -> {
                // Continuous curvature Flyme G2 superellipse (n = 2.8 .. 4.2 mapped from cornerRatio)
                val n = (4.6 - cornerRatio * 4.5).coerceIn(2.4, 4.6)
                val cx = bounds.centerX()
                val cy = bounds.centerY()
                val rx = bounds.width() / 2.0
                val ry = bounds.height() / 2.0
                val steps = 96
                for (i in 0 until steps) {
                    val t = (2.0 * Math.PI * i) / steps
                    val cosT = cos(t)
                    val sinT = sin(t)
                    val x = cx + rx * kotlin.math.sign(cosT) * abs(cosT).pow(2.0 / n)
                    val y = cy + ry * kotlin.math.sign(sinT) * abs(sinT).pow(2.0 / n)
                    if (i == 0) path.moveTo(x.toFloat(), y.toFloat())
                    else path.lineTo(x.toFloat(), y.toFloat())
                }
                path.close()
            }
            IconShapeType.CIRCLE -> {
                path.addOval(bounds, Path.Direction.CW)
            }
            IconShapeType.ROUNDED_SQUARE -> {
                val r = min(bounds.width(), bounds.height()) * cornerRatio
                path.addRoundRect(bounds, r, r, Path.Direction.CW)
            }
            IconShapeType.TEARDROP -> {
                val r = min(bounds.width(), bounds.height()) * 0.48f
                val corner = r * 0.18f
                val radii = floatArrayOf(r, r, r, r, corner, corner, r, r)
                path.addRoundRect(bounds, radii, Path.Direction.CW)
            }
            IconShapeType.NONE -> {
                path.addRect(bounds, Path.Direction.CW)
            }
        }
        return path
    }

    fun renderMaskSet(recipe: CraftRecipe, sizePx: Int): Triple<Bitmap, Bitmap, Bitmap> {
        val pad = sizePx * 0.06f
        val rect = RectF(pad, pad, sizePx - pad, sizePx - pad)
        val path = buildShapePath(rect, recipe.shapeType, recipe.cornerRadiusRatio)

        // iconback
        val back = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        Canvas(back).apply {
            save()
            clipPath(path)
            drawBackgroundLayer(this, rect, null, recipe)
            restore()
        }

        // iconmask (alpha cutout for legacy icon packs)
        val mask = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        Canvas(mask).apply {
            drawColor(Color.BLACK)
            val clearPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
            }
            drawPath(path, clearPaint)
        }

        // iconupon
        val upon = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        Canvas(upon).apply {
            drawSpecularOverlay(this, rect, path, recipe)
        }
        return Triple(back, mask, upon)
    }

    private fun blendWithWhite(color: Int, factor: Float): Int {
        val r = (Color.red(color) * (1 - factor) + 255 * factor).toInt().coerceIn(0, 255)
        val g = (Color.green(color) * (1 - factor) + 255 * factor).toInt().coerceIn(0, 255)
        val b = (Color.blue(color) * (1 - factor) + 255 * factor).toInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }

    private fun blendWithBlack(color: Int, factor: Float): Int {
        val r = (Color.red(color) * (1 - factor)).toInt().coerceIn(0, 255)
        val g = (Color.green(color) * (1 - factor)).toInt().coerceIn(0, 255)
        val b = (Color.blue(color) * (1 - factor)).toInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }
}
