package com.example.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

object SvgPathParser {

    fun parsePathData(pathData: String): Path {
        val path = Path()
        if (pathData.isBlank()) return path

        val tokens = tokenizePath(pathData)
        var idx = 0
        var cmd = ' '
        var curX = 0f
        var curY = 0f
        var startX = 0f
        var startY = 0f
        var lastCtrlX = 0f
        var lastCtrlY = 0f
        var lastCmd = ' '

        fun hasNum(): Boolean {
            if (idx >= tokens.size) return false
            val t = tokens[idx]
            return t.isNotEmpty() && (t[0].isDigit() || t[0] == '-' || t[0] == '+' || t[0] == '.')
        }

        fun nextFloat(): Float {
            if (idx >= tokens.size) return 0f
            return tokens[idx++].toFloatOrNull() ?: 0f
        }

        fun nextFlag(): Boolean {
            if (idx >= tokens.size) return false
            val v = tokens[idx++]
            return v != "0" && v != "0.0"
        }

        while (idx < tokens.size) {
            val token = tokens[idx]
            if (token.length == 1 && token[0].isLetter()) {
                cmd = token[0]
                idx++
            } else if (cmd == ' ') {
                idx++
                continue
            }

            when (cmd) {
                'M', 'm' -> {
                    val rel = cmd == 'm'
                    var first = true
                    while (hasNum()) {
                        val nx = nextFloat() + if (rel) curX else 0f
                        val ny = nextFloat() + if (rel) curY else 0f
                        if (first) {
                            path.moveTo(nx, ny)
                            startX = nx
                            startY = ny
                            first = false
                            cmd = if (rel) 'l' else 'L'
                        } else {
                            path.lineTo(nx, ny)
                        }
                        curX = nx
                        curY = ny
                    }
                }
                'L', 'l' -> {
                    val rel = cmd == 'l'
                    while (hasNum()) {
                        val nx = nextFloat() + if (rel) curX else 0f
                        val ny = nextFloat() + if (rel) curY else 0f
                        path.lineTo(nx, ny)
                        curX = nx
                        curY = ny
                    }
                }
                'H', 'h' -> {
                    val rel = cmd == 'h'
                    while (hasNum()) {
                        val nx = nextFloat() + if (rel) curX else 0f
                        path.lineTo(nx, curY)
                        curX = nx
                    }
                }
                'V', 'v' -> {
                    val rel = cmd == 'v'
                    while (hasNum()) {
                        val ny = nextFloat() + if (rel) curY else 0f
                        path.lineTo(curX, ny)
                        curY = ny
                    }
                }
                'C', 'c' -> {
                    val rel = cmd == 'c'
                    while (hasNum()) {
                        val x1 = nextFloat() + if (rel) curX else 0f
                        val y1 = nextFloat() + if (rel) curY else 0f
                        val x2 = nextFloat() + if (rel) curX else 0f
                        val y2 = nextFloat() + if (rel) curY else 0f
                        val x = nextFloat() + if (rel) curX else 0f
                        val y = nextFloat() + if (rel) curY else 0f
                        path.cubicTo(x1, y1, x2, y2, x, y)
                        lastCtrlX = x2
                        lastCtrlY = y2
                        curX = x
                        curY = y
                        lastCmd = cmd
                    }
                }
                'S', 's' -> {
                    val rel = cmd == 's'
                    while (hasNum()) {
                        val x1 = if (lastCmd in listOf('C', 'c', 'S', 's')) 2 * curX - lastCtrlX else curX
                        val y1 = if (lastCmd in listOf('C', 'c', 'S', 's')) 2 * curY - lastCtrlY else curY
                        val x2 = nextFloat() + if (rel) curX else 0f
                        val y2 = nextFloat() + if (rel) curY else 0f
                        val x = nextFloat() + if (rel) curX else 0f
                        val y = nextFloat() + if (rel) curY else 0f
                        path.cubicTo(x1, y1, x2, y2, x, y)
                        lastCtrlX = x2
                        lastCtrlY = y2
                        curX = x
                        curY = y
                        lastCmd = cmd
                    }
                }
                'Q', 'q' -> {
                    val rel = cmd == 'q'
                    while (hasNum()) {
                        val x1 = nextFloat() + if (rel) curX else 0f
                        val y1 = nextFloat() + if (rel) curY else 0f
                        val x = nextFloat() + if (rel) curX else 0f
                        val y = nextFloat() + if (rel) curY else 0f
                        path.quadTo(x1, y1, x, y)
                        lastCtrlX = x1
                        lastCtrlY = y1
                        curX = x
                        curY = y
                        lastCmd = cmd
                    }
                }
                'T', 't' -> {
                    val rel = cmd == 't'
                    while (hasNum()) {
                        val x1 = if (lastCmd in listOf('Q', 'q', 'T', 't')) 2 * curX - lastCtrlX else curX
                        val y1 = if (lastCmd in listOf('Q', 'q', 'T', 't')) 2 * curY - lastCtrlY else curY
                        val x = nextFloat() + if (rel) curX else 0f
                        val y = nextFloat() + if (rel) curY else 0f
                        path.quadTo(x1, y1, x, y)
                        lastCtrlX = x1
                        lastCtrlY = y1
                        curX = x
                        curY = y
                        lastCmd = cmd
                    }
                }
                'A', 'a' -> {
                    val rel = cmd == 'a'
                    while (hasNum()) {
                        val rx = nextFloat()
                        val ry = nextFloat()
                        val xAxisRotation = nextFloat()
                        val largeArc = nextFlag()
                        val sweep = nextFlag()
                        val x = nextFloat() + if (rel) curX else 0f
                        val y = nextFloat() + if (rel) curY else 0f
                        drawArcTo(path, curX, curY, x, y, rx, ry, xAxisRotation, largeArc, sweep)
                        curX = x
                        curY = y
                    }
                }
                'Z', 'z' -> {
                    path.close()
                    curX = startX
                    curY = startY
                    lastCmd = cmd
                    continue
                }
            }
            lastCmd = cmd
        }
        return path
    }

    private fun tokenizePath(d: String): List<String> {
        val result = ArrayList<String>()
        var i = 0
        val n = d.length
        while (i < n) {
            val ch = d[i]
            when {
                ch.isWhitespace() || ch == ',' -> i++
                ch.isLetter() -> {
                    result.add(ch.toString())
                    i++
                }
                ch == '-' || ch == '+' || ch == '.' || ch.isDigit() -> {
                    val start = i
                    var hasDot = ch == '.'
                    var hasExp = false
                    i++
                    while (i < n) {
                        val c = d[i]
                        if (c.isDigit()) {
                            i++
                        } else if (c == '.' && !hasDot && !hasExp) {
                            hasDot = true
                            i++
                        } else if ((c == 'e' || c == 'E') && !hasExp) {
                            hasExp = true
                            i++
                            if (i < n && (d[i] == '+' || d[i] == '-')) i++
                        } else {
                            break
                        }
                    }
                    result.add(d.substring(start, i))
                }
                else -> i++
            }
        }
        return result
    }

    private fun drawArcTo(
        p: Path,
        x0: Float,
        y0: Float,
        x: Float,
        y: Float,
        aIn: Float,
        bIn: Float,
        thetaDeg: Float,
        isMoreThanHalf: Boolean,
        isPositiveArc: Boolean
    ) {
        if (x0 == x && y0 == y) return
        if (aIn == 0f || bIn == 0f) {
            p.lineTo(x, y)
            return
        }
        val a = abs(aIn).toDouble()
        val b = abs(bIn).toDouble()
        val theta = Math.toRadians(thetaDeg.toDouble())
        val cosTheta = cos(theta)
        val sinTheta = sin(theta)

        val xp = (x0 * cosTheta + y0 * sinTheta) / a
        val yp = (-x0 * sinTheta + y0 * cosTheta) / b
        val x1p = (x * cosTheta + y * sinTheta) / a
        val y1p = (-x * sinTheta + y * cosTheta) / b

        val dx = xp - x1p
        val dy = yp - y1p
        val xm = (xp + x1p) / 2.0
        val ym = (yp + y1p) / 2.0
        val dsq = dx * dx + dy * dy
        if (dsq == 0.0) return

        val disc = 1.0 / dsq - 0.25
        if (disc < 0.0) {
            val adjust = sqrt(dsq).toFloat()
            drawArcTo(p, x0, y0, x, y, (a * adjust).toFloat(), (b * adjust).toFloat(), thetaDeg, isMoreThanHalf, isPositiveArc)
            return
        }
        val s = sqrt(disc)
        val sdx = s * dx
        val sdy = s * dy
        var cx: Double
        var cy: Double
        if (isMoreThanHalf == isPositiveArc) {
            cx = xm - sdy
            cy = ym + sdx
        } else {
            cx = xm + sdy
            cy = ym - sdx
        }

        val eta0 = atan2(yp - cy, xp - cx)
        val eta1 = atan2(y1p - cy, x1p - cx)
        var sweep = eta1 - eta0
        if (isPositiveArc != (sweep >= 0)) {
            sweep += if (sweep > 0) -2 * PI else 2 * PI
        }

        cx *= a
        cy *= b
        val tcx = cx
        cx = cx * cosTheta - cy * sinTheta
        cy = tcx * sinTheta + cy * cosTheta

        arcToBezier(p, cx, cy, a, b, x0.toDouble(), y0.toDouble(), theta, eta0, sweep)
    }

    private fun arcToBezier(
        p: Path,
        cx: Double,
        cy: Double,
        a: Double,
        b: Double,
        e1xIn: Double,
        e1yIn: Double,
        theta: Double,
        start: Double,
        sweep: Double
    ) {
        val numSegments = ceil(abs(sweep * 4 / PI)).toInt().coerceAtLeast(1)
        var eta1 = start
        val cosTheta = cos(theta)
        val sinTheta = sin(theta)
        val cosEta1 = cos(eta1)
        val sinEta1 = sin(eta1)
        var ep1x = (-a * cosTheta * sinEta1) - (b * sinTheta * cosEta1)
        var ep1y = (-a * sinTheta * sinEta1) + (b * cosTheta * cosEta1)
        var e1x = e1xIn
        var e1y = e1yIn
        val anglePerSegment = sweep / numSegments

        for (i in 0 until numSegments) {
            val eta2 = eta1 + anglePerSegment
            val sinEta2 = sin(eta2)
            val cosEta2 = cos(eta2)
            val e2x = cx + (a * cosTheta * cosEta2) - (b * sinTheta * sinEta2)
            val e2y = cy + (a * sinTheta * cosEta2) + (b * cosTheta * sinEta2)
            val ep2x = -a * cosTheta * sinEta2 - b * sinTheta * cosEta2
            val ep2y = -a * sinTheta * sinEta2 + b * cosTheta * cosEta2
            val tanDiff2 = kotlin.math.tan((eta2 - eta1) / 2.0)
            val alpha = sin(eta2 - eta1) * (sqrt(4 + 3 * tanDiff2 * tanDiff2) - 1) / 3.0
            val q1x = e1x + alpha * ep1x
            val q1y = e1y + alpha * ep1y
            val q2x = e2x - alpha * ep2x
            val q2y = e2y - alpha * ep2y

            p.cubicTo(
                q1x.toFloat(), q1y.toFloat(),
                q2x.toFloat(), q2y.toFloat(),
                e2x.toFloat(), e2y.toFloat()
            )
            eta1 = eta2
            e1x = e2x
            e1y = e2y
            ep1x = ep2x
            ep1y = ep2y
        }
    }

    fun rasterizeSvgXml(svgXml: String, targetSize: Int = 512): Bitmap? {
        return try {
            val factory = XmlPullParserFactory.newInstance()
            val parser = factory.newPullParser()
            parser.setInput(StringReader(svgXml))

            var viewMinX = 0f
            var viewMinY = 0f
            var viewW = 24f
            var viewH = 24f
            var parsedHeader = false

            data class SvgCommand(
                val path: Path,
                val fillColor: Int?,
                val strokeColor: Int?,
                val strokeWidth: Float
            )

            val commands = mutableListOf<SvgCommand>()
            var eventType = parser.eventType
            while (eventType != XmlPullParser.END_DOCUMENT) {
                if (eventType == XmlPullParser.START_TAG) {
                    val name = parser.name.lowercase()
                    if (name == "svg" && !parsedHeader) {
                        parsedHeader = true
                        val vb = parser.getAttributeValue(null, "viewBox")
                        if (!vb.isNullOrBlank()) {
                            val parts = vb.trim().split(Regex("[\\s,]+")).mapNotNull { it.toFloatOrNull() }
                            if (parts.size == 4) {
                                viewMinX = parts[0]
                                viewMinY = parts[1]
                                viewW = max(1f, parts[2])
                                viewH = max(1f, parts[3])
                            }
                        } else {
                            viewW = parser.getAttributeValue(null, "width")?.replace("px", "")?.toFloatOrNull() ?: 24f
                            viewH = parser.getAttributeValue(null, "height")?.replace("px", "")?.toFloatOrNull() ?: 24f
                        }
                    } else if (name == "path") {
                        val d = parser.getAttributeValue(null, "d").orEmpty()
                        val fillAttr = parser.getAttributeValue(null, "fill")
                        val strokeAttr = parser.getAttributeValue(null, "stroke")
                        val swAttr = parser.getAttributeValue(null, "stroke-width")?.toFloatOrNull() ?: 0f
                        val fill = parseSvgColor(fillAttr, defaultColor = Color.BLACK)
                        val stroke = parseSvgColor(strokeAttr, defaultColor = null)
                        if (d.isNotBlank()) {
                            commands.add(SvgCommand(parsePathData(d), fill, stroke, swAttr))
                        }
                    } else if (name == "circle") {
                        val cx = parser.getAttributeValue(null, "cx")?.toFloatOrNull() ?: 0f
                        val cy = parser.getAttributeValue(null, "cy")?.toFloatOrNull() ?: 0f
                        val r = parser.getAttributeValue(null, "r")?.toFloatOrNull() ?: 0f
                        val p = Path().apply { addCircle(cx, cy, r, Path.Direction.CW) }
                        commands.add(
                            SvgCommand(
                                p,
                                parseSvgColor(parser.getAttributeValue(null, "fill"), Color.BLACK),
                                parseSvgColor(parser.getAttributeValue(null, "stroke"), null),
                                parser.getAttributeValue(null, "stroke-width")?.toFloatOrNull() ?: 0f
                            )
                        )
                    } else if (name == "rect") {
                        val x = parser.getAttributeValue(null, "x")?.toFloatOrNull() ?: 0f
                        val y = parser.getAttributeValue(null, "y")?.toFloatOrNull() ?: 0f
                        val w = parser.getAttributeValue(null, "width")?.toFloatOrNull() ?: 0f
                        val h = parser.getAttributeValue(null, "height")?.toFloatOrNull() ?: 0f
                        val rx = parser.getAttributeValue(null, "rx")?.toFloatOrNull() ?: 0f
                        val p = Path().apply { addRoundRect(RectF(x, y, x + w, y + h), rx, rx, Path.Direction.CW) }
                        commands.add(
                            SvgCommand(
                                p,
                                parseSvgColor(parser.getAttributeValue(null, "fill"), Color.BLACK),
                                parseSvgColor(parser.getAttributeValue(null, "stroke"), null),
                                parser.getAttributeValue(null, "stroke-width")?.toFloatOrNull() ?: 0f
                            )
                        )
                    }
                }
                eventType = parser.next()
            }

            if (commands.isEmpty()) return null
            val bmp = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val scale = min(targetSize / viewW, targetSize / viewH)
            val matrix = Matrix().apply {
                postTranslate(-viewMinX, -viewMinY)
                postScale(scale, scale)
            }
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            for (cmd in commands) {
                val transformed = Path(cmd.path).apply { transform(matrix) }
                if (cmd.fillColor != null) {
                    paint.style = Paint.Style.FILL
                    paint.color = cmd.fillColor
                    canvas.drawPath(transformed, paint)
                }
                if (cmd.strokeColor != null && cmd.strokeWidth > 0f) {
                    paint.style = Paint.Style.STROKE
                    paint.color = cmd.strokeColor
                    paint.strokeWidth = cmd.strokeWidth * scale
                    paint.strokeCap = Paint.Cap.ROUND
                    paint.strokeJoin = Paint.Join.ROUND
                    canvas.drawPath(transformed, paint)
                }
            }
            val normalized = IconProcessor.autoTrimAndNormalize(bmp, targetSize)
            bmp.recycle()
            normalized
        } catch (_: Exception) {
            null
        }
    }

    private fun parseSvgColor(raw: String?, defaultColor: Int?): Int? {
        if (raw == null) return defaultColor
        val trimmed = raw.trim().lowercase()
        if (trimmed == "none" || trimmed == "transparent") return null
        return try {
            if (trimmed.startsWith("#")) {
                if (trimmed.length == 4) {
                    val r = trimmed[1].toString().repeat(2)
                    val g = trimmed[2].toString().repeat(2)
                    val b = trimmed[3].toString().repeat(2)
                    Color.parseColor("#$r$g$b")
                } else {
                    Color.parseColor(trimmed)
                }
            } else {
                Color.parseColor(trimmed)
            }
        } catch (_: Exception) {
            defaultColor
        }
    }
}
