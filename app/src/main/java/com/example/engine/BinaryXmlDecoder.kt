package com.example.engine

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipFile
import kotlin.math.max
import kotlin.math.min

/**
 * Decodes Android Binary XML (AXML) and resolves @color / @drawable / @dimen / <aapt:attr>
 * references against an external APK's resources.arsc table.
 */
class ExternalApkResourceResolver(private val zipFile: ZipFile) {

    private val zipLock = Any()
    private val resourceEntries = HashMap<Int, ResolvedResEntry>()
    private val entryPathToName = HashMap<String, String>()

    sealed class ResolvedResEntry {
        data class ColorVal(val argb: Int) : ResolvedResEntry()
        data class FileRef(val zipPath: String) : ResolvedResEntry()
        data class DimenFloat(val value: Float) : ResolvedResEntry()
        data class RefId(val targetResId: Int) : ResolvedResEntry()
    }

    init {
        zipFile.getEntry("resources.arsc")?.let { entry ->
            runCatching {
                zipFile.getInputStream(entry).use { parseArsc(it.readBytes()) }
            }
        }
    }

    private fun parseArsc(bytes: ByteArray) {
        if (bytes.size < 12) return
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val tableType = buf.short.toInt() and 0xFFFF
        val headerSize = buf.short.toInt() and 0xFFFF
        val totalSize = buf.int
        if (tableType != 0x0002 || headerSize < 12) return
        val packageCount = buf.int

        var offset = headerSize
        var globalStrings: List<String> = emptyList()

        while (offset + 8 <= min(bytes.size, totalSize)) {
            buf.position(offset)
            val chunkType = buf.short.toInt() and 0xFFFF
            val chunkHeaderSize = buf.short.toInt() and 0xFFFF
            val chunkSize = buf.int
            if (chunkSize <= 0 || offset + chunkSize > bytes.size) break

            when (chunkType) {
                0x0001 -> {
                    globalStrings = readStringPool(bytes, offset)
                }
                0x0200 -> {
                    parsePackageChunk(bytes, offset, chunkHeaderSize, chunkSize, globalStrings)
                }
            }
            offset += chunkSize
        }
        @Suppress("UNUSED_VARIABLE")
        val unused = packageCount
    }

    private fun parsePackageChunk(
        bytes: ByteArray,
        pkgOffset: Int,
        pkgHeaderSize: Int,
        pkgSize: Int,
        globalStrings: List<String>
    ) {
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        buf.position(pkgOffset + 8)
        val packageId = buf.int
        var pos = pkgOffset + pkgHeaderSize
        val pkgEnd = min(bytes.size, pkgOffset + pkgSize)

        while (pos + 8 <= pkgEnd) {
            buf.position(pos)
            val chunkType = buf.short.toInt() and 0xFFFF
            val chunkHeaderSize = buf.short.toInt() and 0xFFFF
            val chunkSize = buf.int
            if (chunkSize <= 0 || pos + chunkSize > pkgEnd) break

            if (chunkType == 0x0201 && chunkHeaderSize >= 20) {
                // RES_TABLE_TYPE_TYPE
                buf.position(pos + 8)
                val typeId = buf.get().toInt() and 0xFF
                buf.get() // res0
                buf.short // res1
                val entryCount = buf.int
                val entriesStart = buf.int
                val offsetsBase = pos + chunkHeaderSize
                val dataBase = pos + entriesStart

                for (i in 0 until entryCount) {
                    if (offsetsBase + i * 4 + 4 > pos + chunkSize) break
                    val entryRelOffset = buf.getInt(offsetsBase + i * 4)
                    if (entryRelOffset == -1) continue
                    val entryAbs = dataBase + entryRelOffset
                    if (entryAbs + 8 > pos + chunkSize) continue

                    val entrySize = buf.getShort(entryAbs).toInt() and 0xFFFF
                    val flags = buf.getShort(entryAbs + 2).toInt() and 0xFFFF
                    if ((flags and 0x0001) != 0) continue // skip complex bag entries for simple values

                    val valOffset = entryAbs + 8
                    if (valOffset + 8 > pos + chunkSize) continue
                    val valType = buf.get(valOffset + 3).toInt() and 0xFF
                    val valData = buf.getInt(valOffset + 4)
                    val resId = (packageId shl 24) or (typeId shl 16) or i

                    when (valType) {
                        0x01 -> resourceEntries[resId] = ResolvedResEntry.RefId(valData)
                        0x03 -> {
                            val str = globalStrings.getOrNull(valData)
                            if (str != null && str.startsWith("res/")) {
                                resourceEntries[resId] = ResolvedResEntry.FileRef(str)
                                entryPathToName[str] = str.substringAfterLast('/').substringBeforeLast('.')
                            }
                        }
                        0x1C, 0x1D, 0x1E, 0x1F -> {
                            resourceEntries[resId] = ResolvedResEntry.ColorVal(valData)
                        }
                        0x04 -> {
                            resourceEntries[resId] = ResolvedResEntry.DimenFloat(java.lang.Float.intBitsToFloat(valData))
                        }
                        0x05 -> {
                            resourceEntries[resId] = ResolvedResEntry.DimenFloat(decodeComplexDimen(valData))
                        }
                    }
                    @Suppress("UNUSED_VARIABLE")
                    val unusedSize = entrySize
                }
            }
            pos += chunkSize
        }
    }

    fun resolveColor(resId: Int, depth: Int = 0): Int? {
        if (depth > 6) return null
        return when (val e = resourceEntries[resId]) {
            is ResolvedResEntry.ColorVal -> e.argb
            is ResolvedResEntry.RefId -> resolveColor(e.targetResId, depth + 1)
            else -> null
        }
    }

    fun resolveFilePath(resId: Int, depth: Int = 0): String? {
        if (depth > 6) return null
        return when (val e = resourceEntries[resId]) {
            is ResolvedResEntry.FileRef -> e.zipPath
            is ResolvedResEntry.RefId -> resolveFilePath(e.targetResId, depth + 1)
            else -> null
        }
    }

    fun decodeDrawableToBitmap(zipPath: String, targetSize: Int = 512, depth: Int = 0): Bitmap? {
        if (depth > 5) return null
        val bytes = synchronized(zipLock) {
            val entry = zipFile.getEntry(zipPath) ?: return null
            zipFile.getInputStream(entry).use { it.readBytes() }
        }
        val lower = zipPath.lowercase()
        if (lower.endsWith(".png") || lower.endsWith(".webp") || lower.endsWith(".jpg")) {
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }
        if (lower.endsWith(".xml")) {
            return BinaryXmlDecoder.decodeDrawable(bytes, this, targetSize, depth + 1)
        }
        return null
    }

    companion object {
        fun readStringPool(bytes: ByteArray, poolOffset: Int): List<String> {
            if (poolOffset + 28 > bytes.size) return emptyList()
            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            buf.position(poolOffset + 8)
            val stringCount = buf.int
            val styleCount = buf.int
            val flags = buf.int
            val stringsStart = buf.int
            buf.int // stylesStart
            val isUtf8 = (flags and 0x100) != 0

            val offsetsStart = poolOffset + 28
            val dataStart = poolOffset + stringsStart
            val list = ArrayList<String>(stringCount.coerceIn(0, 50000))
            @Suppress("UNUSED_VARIABLE")
            val unusedStyleCount = styleCount

            for (i in 0 until stringCount) {
                if (offsetsStart + i * 4 + 4 > bytes.size) break
                val strRel = buf.getInt(offsetsStart + i * 4)
                val abs = dataStart + strRel
                if (abs < 0 || abs >= bytes.size) {
                    list.add("")
                    continue
                }
                val decoded = if (isUtf8) readUtf8String(bytes, abs) else readUtf16String(bytes, abs)
                list.add(decoded)
            }
            return list
        }

        private fun readUtf8String(bytes: ByteArray, offset: Int): String {
            var pos = offset
            if (pos >= bytes.size) return ""
            var len1 = bytes[pos++].toInt() and 0xFF
            if ((len1 and 0x80) != 0 && pos < bytes.size) {
                len1 = ((len1 and 0x7F) shl 8) or (bytes[pos++].toInt() and 0xFF)
            }
            if (pos >= bytes.size) return ""
            var byteLen = bytes[pos++].toInt() and 0xFF
            if ((byteLen and 0x80) != 0 && pos < bytes.size) {
                byteLen = ((byteLen and 0x7F) shl 8) or (bytes[pos++].toInt() and 0xFF)
            }
            val safeLen = byteLen.coerceIn(0, (bytes.size - pos).coerceAtLeast(0))
            return String(bytes, pos, safeLen, Charsets.UTF_8)
        }

        private fun readUtf16String(bytes: ByteArray, offset: Int): String {
            if (offset + 2 > bytes.size) return ""
            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            var pos = offset
            var charLen = buf.getShort(pos).toInt() and 0xFFFF
            pos += 2
            if ((charLen and 0x8000) != 0 && pos + 2 <= bytes.size) {
                charLen = ((charLen and 0x7FFF) shl 16) or (buf.getShort(pos).toInt() and 0xFFFF)
                pos += 2
            }
            val byteLen = (charLen * 2).coerceIn(0, (bytes.size - pos).coerceAtLeast(0))
            return String(bytes, pos, byteLen, Charsets.UTF_16LE)
        }

        private fun decodeComplexDimen(raw: Int): Float {
            val mantissa = raw shr 8
            val radix = (raw shr 4) and 0x3
            val mult = when (radix) {
                0 -> 1f
                1 -> 1f / 128f
                2 -> 1f / 32768f
                3 -> 1f / 8388608f
                else -> 1f
            }
            return mantissa * mult
        }
    }
}

object BinaryXmlDecoder {

    private data class XmlNode(
        val tag: String,
        val attrs: Map<String, AttrValue>,
        val children: MutableList<XmlNode> = mutableListOf()
    )

    private sealed class AttrValue {
        data class Str(val value: String) : AttrValue()
        data class ColorInt(val argb: Int) : AttrValue()
        data class FloatVal(val value: Float) : AttrValue()
        data class IntVal(val value: Int) : AttrValue()
        data class Ref(val resId: Int) : AttrValue()
    }

    fun decodeDrawable(
        axmlBytes: ByteArray,
        resolver: ExternalApkResourceResolver?,
        targetSize: Int = 512,
        depth: Int = 0
    ): Bitmap? {
        if (depth > 6 || axmlBytes.size < 16) return null
        val root = parseBinaryXmlTree(axmlBytes) ?: return null
        return when (root.tag) {
            "vector" -> renderVectorNode(root, resolver, targetSize)
            "adaptive-icon" -> renderAdaptiveIconNode(root, resolver, targetSize, depth)
            "inset" -> renderInsetNode(root, resolver, targetSize, depth)
            "layer-list" -> renderLayerListNode(root, resolver, targetSize, depth)
            "shape" -> renderShapeNode(root, resolver, targetSize)
            else -> null
        }
    }

    data class AppFilterMappingItem(
        val componentInfo: String,
        val drawableName: String,
        val isDynamicCalendar: Boolean
    )

    fun decodeAppFilterItems(axmlBytes: ByteArray): List<AppFilterMappingItem> {
        if (axmlBytes.size < 16) return emptyList()
        val root = parseBinaryXmlTree(axmlBytes) ?: return emptyList()
        val result = mutableListOf<AppFilterMappingItem>()

        fun walk(node: XmlNode) {
            if (node.tag == "item" || node.tag == "calendar") {
                val comp = (node.attrs["component"] as? AttrValue.Str)?.value?.trim()
                val rawDrawable = (node.attrs["drawable"] as? AttrValue.Str)?.value?.trim()
                    ?: (node.attrs["prefix"] as? AttrValue.Str)?.value?.trim()
                val cleanDrawable = rawDrawable
                    ?.removePrefix("@drawable/")
                    ?.substringAfterLast('/')
                    ?.substringBeforeLast('.')
                    ?.trim()
                if (!comp.isNullOrBlank() && !cleanDrawable.isNullOrBlank()) {
                    result.add(
                        AppFilterMappingItem(
                            componentInfo = comp,
                            drawableName = cleanDrawable,
                            isDynamicCalendar = node.tag == "calendar"
                        )
                    )
                }
            }
            node.children.forEach { walk(it) }
        }

        walk(root)
        return result
    }

    private fun renderAdaptiveIconNode(
        node: XmlNode,
        resolver: ExternalApkResourceResolver?,
        targetSize: Int,
        depth: Int
    ): Bitmap? {
        val fgNode = node.children.firstOrNull { it.tag == "foreground" }
        val bgNode = node.children.firstOrNull { it.tag == "background" }

        val bmp = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        var drewAny = false

        bgNode?.let { bg ->
            drawLayerChild(canvas, bg, resolver, targetSize, depth, isAdaptiveBg = true)?.let {
                drewAny = drewAny || it
            }
        }
        fgNode?.let { fg ->
            drawLayerChild(canvas, fg, resolver, targetSize, depth, isAdaptiveBg = false)?.let {
                drewAny = drewAny || it
            }
        }
        if (!drewAny) {
            bmp.recycle()
            return null
        }
        return bmp
    }

    private fun renderInsetNode(
        node: XmlNode,
        resolver: ExternalApkResourceResolver?,
        targetSize: Int,
        depth: Int
    ): Bitmap? {
        val drawableAttr = node.attrs["drawable"]
        val childBmp = resolveDrawableAttr(drawableAttr, resolver, targetSize, depth)
            ?: node.children.firstOrNull()?.let { child ->
                when (child.tag) {
                    "vector" -> renderVectorNode(child, resolver, targetSize)
                    "shape" -> renderShapeNode(child, resolver, targetSize)
                    else -> null
                }
            } ?: return null

        val insetRatio = (resolveFloat(node.attrs["inset"], resolver) ?: 0f).coerceIn(0f, 0.4f)
        val out = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val pad = targetSize * insetRatio
        val dst = RectF(pad, pad, targetSize - pad, targetSize - pad)
        canvas.drawBitmap(childBmp, null, dst, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        childBmp.recycle()
        return out
    }

    private fun renderLayerListNode(
        node: XmlNode,
        resolver: ExternalApkResourceResolver?,
        targetSize: Int,
        depth: Int
    ): Bitmap? {
        val out = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        var drew = false
        for (item in node.children.filter { it.tag == "item" }) {
            if (drawLayerChild(canvas, item, resolver, targetSize, depth, isAdaptiveBg = false) == true) {
                drew = true
            }
        }
        if (!drew) {
            out.recycle()
            return null
        }
        return out
    }

    private fun drawLayerChild(
        canvas: Canvas,
        node: XmlNode,
        resolver: ExternalApkResourceResolver?,
        targetSize: Int,
        depth: Int,
        isAdaptiveBg: Boolean
    ): Boolean? {
        val attr = node.attrs["drawable"]
        val color = resolveColor(attr, resolver)
        if (color != null) {
            canvas.drawColor(color)
            return true
        }
        val childBmp = resolveDrawableAttr(attr, resolver, targetSize, depth)
            ?: node.children.firstOrNull()?.let { child ->
                when (child.tag) {
                    "vector" -> renderVectorNode(child, resolver, targetSize)
                    "inset" -> renderInsetNode(child, resolver, targetSize, depth + 1)
                    "shape" -> renderShapeNode(child, resolver, targetSize)
                    else -> null
                }
            }
        if (childBmp != null) {
            val rect = if (isAdaptiveBg) {
                RectF(0f, 0f, targetSize.toFloat(), targetSize.toFloat())
            } else {
                RectF(0f, 0f, targetSize.toFloat(), targetSize.toFloat())
            }
            canvas.drawBitmap(childBmp, null, rect, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            childBmp.recycle()
            return true
        }
        return false
    }

    private fun renderShapeNode(
        node: XmlNode,
        resolver: ExternalApkResourceResolver?,
        targetSize: Int
    ): Bitmap {
        val bmp = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val solidColor = node.children.firstOrNull { it.tag == "solid" }
            ?.let { resolveColor(it.attrs["color"], resolver) }
        val gradNode = node.children.firstOrNull { it.tag == "gradient" }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        if (gradNode != null) {
            val start = resolveColor(gradNode.attrs["startColor"], resolver) ?: Color.BLUE
            val end = resolveColor(gradNode.attrs["endColor"], resolver) ?: Color.CYAN
            paint.shader = LinearGradient(0f, 0f, targetSize.toFloat(), targetSize.toFloat(), start, end, Shader.TileMode.CLAMP)
        } else {
            paint.color = solidColor ?: Color.parseColor("#2563EB")
        }
        canvas.drawRect(0f, 0f, targetSize.toFloat(), targetSize.toFloat(), paint)
        return bmp
    }

    private fun renderVectorNode(
        root: XmlNode,
        resolver: ExternalApkResourceResolver?,
        targetSize: Int
    ): Bitmap? {
        val vpW = (resolveFloat(root.attrs["viewportWidth"], resolver) ?: 24f).coerceAtLeast(1f)
        val vpH = (resolveFloat(root.attrs["viewportHeight"], resolver) ?: 24f).coerceAtLeast(1f)
        val bmp = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val scale = min(targetSize / vpW, targetSize / vpH)
        val baseMatrix = Matrix().apply {
            val dx = (targetSize - vpW * scale) / 2f
            val dy = (targetSize - vpH * scale) / 2f
            postScale(scale, scale)
            postTranslate(dx, dy)
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        fun drawGroup(node: XmlNode, parentMatrix: Matrix) {
            for (child in node.children) {
                when (child.tag) {
                    "group" -> {
                        val m = Matrix(parentMatrix)
                        val px = resolveFloat(child.attrs["pivotX"], resolver) ?: 0f
                        val py = resolveFloat(child.attrs["pivotY"], resolver) ?: 0f
                        val sx = resolveFloat(child.attrs["scaleX"], resolver) ?: 1f
                        val sy = resolveFloat(child.attrs["scaleY"], resolver) ?: 1f
                        val rot = resolveFloat(child.attrs["rotation"], resolver) ?: 0f
                        val tx = resolveFloat(child.attrs["translateX"], resolver) ?: 0f
                        val ty = resolveFloat(child.attrs["translateY"], resolver) ?: 0f

                        val local = Matrix()
                        local.postTranslate(-px, -py)
                        local.postScale(sx, sy)
                        local.postRotate(rot)
                        local.postTranslate(px + tx, py + ty)
                        m.preConcat(local)
                        drawGroup(child, m)
                    }
                    "path" -> {
                        val pathData = (child.attrs["pathData"] as? AttrValue.Str)?.value ?: continue
                        val path = SvgPathParser.parsePathData(pathData)
                        if ((child.attrs["fillType"] as? AttrValue.IntVal)?.value == 1) {
                            path.fillType = Path.FillType.EVEN_ODD
                        }
                        path.transform(parentMatrix)

                        val fillAlpha = (resolveFloat(child.attrs["fillAlpha"], resolver) ?: 1f).coerceIn(0f, 1f)
                        val fillColor = resolveColor(child.attrs["fillColor"], resolver)
                        val aaptGradient = child.children.firstOrNull { it.tag == "attr" }
                            ?.children?.firstOrNull { it.tag == "gradient" }

                        if (aaptGradient != null) {
                            val startX = (resolveFloat(aaptGradient.attrs["startX"], resolver) ?: 0f) * scale
                            val startY = (resolveFloat(aaptGradient.attrs["startY"], resolver) ?: 0f) * scale
                            val endX = (resolveFloat(aaptGradient.attrs["endX"], resolver) ?: vpW) * scale
                            val endY = (resolveFloat(aaptGradient.attrs["endY"], resolver) ?: vpH) * scale
                            val sc = resolveColor(aaptGradient.attrs["startColor"], resolver) ?: Color.WHITE
                            val ec = resolveColor(aaptGradient.attrs["endColor"], resolver) ?: sc
                            paint.reset()
                            paint.isAntiAlias = true
                            paint.style = Paint.Style.FILL
                            paint.shader = LinearGradient(startX, startY, endX, endY, sc, ec, Shader.TileMode.CLAMP)
                            paint.alpha = (fillAlpha * 255).toInt()
                            canvas.drawPath(path, paint)
                        } else if (fillColor != null) {
                            paint.reset()
                            paint.isAntiAlias = true
                            paint.style = Paint.Style.FILL
                            paint.color = fillColor
                            paint.alpha = ((Color.alpha(fillColor) / 255f) * fillAlpha * 255).toInt().coerceIn(0, 255)
                            canvas.drawPath(path, paint)
                        }

                        val strokeColor = resolveColor(child.attrs["strokeColor"], resolver)
                        val strokeWidth = resolveFloat(child.attrs["strokeWidth"], resolver) ?: 0f
                        if (strokeColor != null && strokeWidth > 0f) {
                            paint.reset()
                            paint.isAntiAlias = true
                            paint.style = Paint.Style.STROKE
                            paint.color = strokeColor
                            paint.strokeWidth = strokeWidth * scale
                            paint.strokeCap = Paint.Cap.ROUND
                            paint.strokeJoin = Paint.Join.ROUND
                            canvas.drawPath(path, paint)
                        }
                    }
                }
            }
        }

        drawGroup(root, baseMatrix)
        return bmp
    }

    private fun resolveDrawableAttr(
        attr: AttrValue?,
        resolver: ExternalApkResourceResolver?,
        targetSize: Int,
        depth: Int
    ): Bitmap? {
        val refId = (attr as? AttrValue.Ref)?.resId ?: return null
        val path = resolver?.resolveFilePath(refId) ?: return null
        return resolver.decodeDrawableToBitmap(path, targetSize, depth + 1)
    }

    private fun resolveColor(attr: AttrValue?, resolver: ExternalApkResourceResolver?): Int? {
        return when (attr) {
            is AttrValue.ColorInt -> attr.argb
            is AttrValue.Ref -> resolver?.resolveColor(attr.resId)
            is AttrValue.Str -> runCatching { Color.parseColor(attr.value) }.getOrNull()
            else -> null
        }
    }

    private fun resolveFloat(attr: AttrValue?, resolver: ExternalApkResourceResolver?): Float? {
        return when (attr) {
            is AttrValue.FloatVal -> attr.value
            is AttrValue.IntVal -> attr.value.toFloat()
            is AttrValue.Str -> attr.value.replace("dp", "").replace("dip", "").toFloatOrNull()
            else -> {
                @Suppress("UNUSED_VARIABLE")
                val unused = resolver
                null
            }
        }
    }

    private fun parseBinaryXmlTree(bytes: ByteArray): XmlNode? {
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val fileType = buf.short.toInt() and 0xFFFF
        val fileHeaderSize = buf.short.toInt() and 0xFFFF
        if (fileType != 0x0003) return null

        var offset = fileHeaderSize
        var strings: List<String> = emptyList()
        val stack = ArrayDeque<XmlNode>()
        var root: XmlNode? = null

        while (offset + 8 <= bytes.size) {
            buf.position(offset)
            val chunkType = buf.short.toInt() and 0xFFFF
            val chunkHeaderSize = buf.short.toInt() and 0xFFFF
            val chunkSize = buf.int
            if (chunkSize <= 0 || offset + chunkSize > bytes.size) break

            when (chunkType) {
                0x0001 -> {
                    strings = ExternalApkResourceResolver.readStringPool(bytes, offset)
                }
                0x0102 -> {
                    // RES_XML_START_ELEMENT_TYPE
                    if (offset + 36 <= bytes.size) {
                        val nameIdx = buf.getInt(offset + 20)
                        val attrStart = buf.getShort(offset + 24).toInt() and 0xFFFF
                        val attrSize = buf.getShort(offset + 26).toInt() and 0xFFFF
                        val attrCount = buf.getShort(offset + 28).toInt() and 0xFFFF
                        val tagName = strings.getOrNull(nameIdx).orEmpty()
                        val attrs = LinkedHashMap<String, AttrValue>()

                        val attrsBase = offset + chunkHeaderSize + max(0, attrStart - 20)
                        val step = max(20, attrSize)
                        for (i in 0 until attrCount) {
                            val aOff = attrsBase + i * step
                            if (aOff + 20 > offset + chunkSize) break
                            val attrNameIdx = buf.getInt(aOff + 4)
                            val rawValueIdx = buf.getInt(aOff + 8)
                            val valueType = buf.get(aOff + 15).toInt() and 0xFF
                            val valueData = buf.getInt(aOff + 16)
                            val attrName = strings.getOrNull(attrNameIdx).orEmpty()

                            val parsedVal: AttrValue = when (valueType) {
                                0x01 -> AttrValue.Ref(valueData)
                                0x03 -> AttrValue.Str(strings.getOrNull(valueData) ?: strings.getOrNull(rawValueIdx).orEmpty())
                                0x04 -> AttrValue.FloatVal(java.lang.Float.intBitsToFloat(valueData))
                                0x10, 0x11 -> AttrValue.IntVal(valueData)
                                0x1C, 0x1D, 0x1E, 0x1F -> AttrValue.ColorInt(valueData)
                                else -> if (rawValueIdx >= 0) {
                                    AttrValue.Str(strings.getOrNull(rawValueIdx).orEmpty())
                                } else {
                                    AttrValue.IntVal(valueData)
                                }
                            }
                            if (attrName.isNotEmpty()) {
                                attrs[attrName] = parsedVal
                            }
                        }

                        val node = XmlNode(tagName, attrs)
                        if (root == null) root = node
                        stack.lastOrNull()?.children?.add(node)
                        stack.addLast(node)
                    }
                }
                0x0103 -> {
                    if (stack.isNotEmpty()) stack.removeLast()
                }
            }
            offset += chunkSize
        }
        return root
    }
}
