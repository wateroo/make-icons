package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import com.example.data.model.CraftRecipe
import com.example.data.model.IconShapeType
import com.example.engine.CraftRenderEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun CraftRenderedIcon(
    originalFilePath: String?,
    recipe: CraftRecipe,
    sizePx: Int = 192,
    dynamicCalendarDay: Int? = null,
    showSafeGuides: Boolean = false,
    contentDescription: String?,
    modifier: Modifier = Modifier
) {
    var renderedBitmap by remember { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(originalFilePath, recipe, sizePx, dynamicCalendarDay) {
        val result = withContext(Dispatchers.Default) {
            val fg = if (!originalFilePath.isNullOrBlank() && File(originalFilePath).exists()) {
                BitmapFactory.decodeFile(originalFilePath)
            } else null
            val out = CraftRenderEngine.renderIcon(fg, recipe, sizePx, dynamicCalendarDay)
            fg?.recycle()
            out
        }
        renderedBitmap = result
    }

    Box(modifier = modifier) {
        val bmp = renderedBitmap
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = contentDescription,
                modifier = Modifier.fillMaxSize()
            )
        }
        if (showSafeGuides) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val pad = w * 0.06f
                // Center crosshair
                drawLine(
                    color = Color(0x9938BDF8),
                    start = Offset(w / 2f, pad),
                    end = Offset(w / 2f, h - pad),
                    strokeWidth = 1.5f
                )
                drawLine(
                    color = Color(0x9938BDF8),
                    start = Offset(pad, h / 2f),
                    end = Offset(w - pad, h / 2f),
                    strokeWidth = 1.5f
                )
                // Safe zone inner circle (66% standard Android adaptive safe zone)
                drawCircle(
                    color = Color(0x88F59E0B),
                    radius = w * 0.33f,
                    center = Offset(w / 2f, h / 2f),
                    style = Stroke(width = 1.5f)
                )
                // Flyme G2 Squircle reference contour
                drawIntoCanvas { canvas ->
                    val rect = android.graphics.RectF(pad, pad, w - pad, h - pad)
                    val path = CraftRenderEngine.buildShapePath(rect, IconShapeType.SQUIRCLE_G2, recipe.cornerRadiusRatio)
                    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                        style = android.graphics.Paint.Style.STROKE
                        strokeWidth = 2f
                        color = android.graphics.Color.argb(140, 37, 99, 235)
                    }
                    canvas.nativeCanvas.drawPath(path, paint)
                }
            }
        }
    }
}
