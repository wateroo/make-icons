package com.example.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import kotlin.math.max
import kotlin.math.min

object IconProcessor {

    fun autoTrimAndNormalize(source: Bitmap, targetSize: Int = 512, safePaddingRatio: Float = 0.08f): Bitmap {
        val w = source.width
        val h = source.height
        if (w <= 0 || h <= 0) return Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)

        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)

        var minX = w
        var minY = h
        var maxX = -1
        var maxY = -1

        for (y in 0 until h) {
            val rowOffset = y * w
            for (x in 0 until w) {
                val alpha = (pixels[rowOffset + x] ushr 24) and 0xFF
                if (alpha > 8) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }

        val out = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        if (maxX < minX || maxY < minY) {
            return out
        }

        val contentW = (maxX - minX + 1).toFloat()
        val contentH = (maxY - minY + 1).toFloat()
        val usableSize = targetSize * (1f - safePaddingRatio * 2f)
        val scale = min(usableSize / contentW, usableSize / contentH)
        val destW = contentW * scale
        val destH = contentH * scale
        val left = (targetSize - destW) / 2f
        val top = (targetSize - destH) / 2f

        val srcRect = Rect(minX, minY, maxX + 1, maxY + 1)
        val dstRect = android.graphics.RectF(left, top, left + destW, top + destH)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(source, srcRect, dstRect, paint)
        return out
    }

    fun drawableToNormalizedBitmap(drawable: Drawable, preferForegroundLayer: Boolean = true): Bitmap {
        val rawSize = 512
        val raw = Bitmap.createBitmap(rawSize, rawSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(raw)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && drawable is AdaptiveIconDrawable) {
            if (preferForegroundLayer) {
                val fg = drawable.foreground
                if (fg != null) {
                    val inset = -(rawSize * 0.16f).toInt()
                    fg.setBounds(inset, inset, rawSize - inset, rawSize - inset)
                    fg.draw(canvas)
                } else {
                    drawable.setBounds(0, 0, rawSize, rawSize)
                    drawable.draw(canvas)
                }
            } else {
                drawable.setBounds(0, 0, rawSize, rawSize)
                drawable.draw(canvas)
            }
        } else if (drawable is BitmapDrawable && drawable.bitmap != null) {
            val bmp = drawable.bitmap
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(bmp, null, Rect(0, 0, rawSize, rawSize), paint)
        } else {
            val iw = max(drawable.intrinsicWidth, rawSize)
            val ih = max(drawable.intrinsicHeight, rawSize)
            val scale = min(rawSize.toFloat() / iw, rawSize.toFloat() / ih)
            val dw = (iw * scale).toInt()
            val dh = (ih * scale).toInt()
            val l = (rawSize - dw) / 2
            val t = (rawSize - dh) / 2
            drawable.setBounds(l, t, l + dw, t + dh)
            drawable.draw(canvas)
        }

        val normalized = autoTrimAndNormalize(raw, 512, 0.08f)
        raw.recycle()
        return normalized
    }

    fun computeSha256Png(bitmap: Bitmap): String {
        val w = bitmap.width
        val h = bitmap.height
        val md = MessageDigest.getInstance("SHA-256")
        val header = java.nio.ByteBuffer.allocate(8).putInt(w).putInt(h).array()
        md.update(header)
        if (w > 0 && h > 0) {
            val row = IntArray(w)
            val byteBuf = java.nio.ByteBuffer.allocate(w * 4)
            for (y in 0 until h) {
                bitmap.getPixels(row, 0, w, 0, y, w, 1)
                byteBuf.clear()
                for (px in row) {
                    byteBuf.putInt(px)
                }
                md.update(byteBuf.array(), 0, w * 4)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    fun computeSha256Bytes(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun computeDHash(bitmap: Bitmap): Long {
        val scaled = Bitmap.createScaledBitmap(bitmap, 9, 8, true)
        var hash = 0L
        var bit = 0
        for (y in 0 until 8) {
            for (x in 0 until 8) {
                val p1 = scaled.getPixel(x, y)
                val p2 = scaled.getPixel(x + 1, y)
                val lum1 = luma(p1)
                val lum2 = luma(p2)
                if (lum1 > lum2) {
                    hash = hash or (1L shl bit)
                }
                bit++
            }
        }
        scaled.recycle()
        return hash
    }

    fun hammingDistance(a: Long, b: Long): Int = java.lang.Long.bitCount(a xor b)

    private fun luma(pixel: Int): Int {
        val alpha = Color.alpha(pixel)
        if (alpha < 16) return 0
        return (Color.red(pixel) * 299 + Color.green(pixel) * 587 + Color.blue(pixel) * 114) / 1000
    }

    fun extractDominantAccent(bitmap: Bitmap): Int {
        val scaled = Bitmap.createScaledBitmap(bitmap, 32, 32, true)
        var rSum = 0L
        var gSum = 0L
        var bSum = 0L
        var count = 0L
        for (y in 0 until 32) {
            for (x in 0 until 32) {
                val px = scaled.getPixel(x, y)
                val a = Color.alpha(px)
                if (a > 96) {
                    val r = Color.red(px)
                    val g = Color.green(px)
                    val b = Color.blue(px)
                    val maxC = max(r, max(g, b))
                    val minC = min(r, min(g, b))
                    val weight = if (maxC - minC > 24) 3L else 1L
                    rSum += r * weight
                    gSum += g * weight
                    bSum += b * weight
                    count += weight
                }
            }
        }
        scaled.recycle()
        if (count == 0L) return Color.rgb(37, 99, 235)
        return Color.rgb((rSum / count).toInt(), (gSum / count).toInt(), (bSum / count).toInt())
    }
}
