package com.example.data.model

import org.json.JSONObject

enum class IconShapeType(val displayName: String) {
    SQUIRCLE_G2("超椭圆"),
    CIRCLE("正圆"),
    ROUNDED_SQUARE("圆角矩形"),
    TEARDROP("水滴形"),
    NONE("无底框")
}

enum class BackgroundStyleMode(val displayName: String) {
    SOLID("纯色底板"),
    GRADIENT("线性渐变"),
    FROSTED("磨砂玻璃"),
    METALLIC("拉丝金属"),
    ADAPTIVE_AUTO("自动提取主色")
}

data class CraftRecipe(
    val presetName: String = "灵动超椭圆",
    val shapeType: IconShapeType = IconShapeType.SQUIRCLE_G2,
    val cornerRadiusRatio: Float = 0.36f,
    val cropZoom: Float = 1.0f,
    val foregroundScale: Float = 0.78f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val backgroundTintHex: Long = 0xFFFFFFFFL,
    val backgroundSecondaryHex: Long = 0xFFE2E8F0L,
    val backgroundMode: BackgroundStyleMode = BackgroundStyleMode.GRADIENT,
    val elevationShadow: Float = 0.35f,
    val innerGlow: Float = 0.45f,
    val monochromeTint: Boolean = false,
    val monochromeColorHex: Long = 0xFF1E293BL,
    val saturation: Float = 1.0f,
    val iconbackEnabled: Boolean = true,
    val iconmaskEnabled: Boolean = true,
    val iconuponEnabled: Boolean = true
) {
    fun toJson(): String = JSONObject().apply {
        put("presetName", presetName)
        put("shapeType", shapeType.name)
        put("cornerRadiusRatio", cornerRadiusRatio.toDouble())
        put("cropZoom", cropZoom.toDouble())
        put("foregroundScale", foregroundScale.toDouble())
        put("offsetX", offsetX.toDouble())
        put("offsetY", offsetY.toDouble())
        put("backgroundTintHex", backgroundTintHex)
        put("backgroundSecondaryHex", backgroundSecondaryHex)
        put("backgroundMode", backgroundMode.name)
        put("elevationShadow", elevationShadow.toDouble())
        put("innerGlow", innerGlow.toDouble())
        put("monochromeTint", monochromeTint)
        put("monochromeColorHex", monochromeColorHex)
        put("saturation", saturation.toDouble())
        put("iconbackEnabled", iconbackEnabled)
        put("iconmaskEnabled", iconmaskEnabled)
        put("iconuponEnabled", iconuponEnabled)
    }.toString()

    companion object {
        fun fromJson(raw: String?): CraftRecipe {
            if (raw.isNullOrBlank()) return CraftPresets.FLYME_ALIVE
            return try {
                val obj = JSONObject(raw)
                CraftRecipe(
                    presetName = obj.optString("presetName", "灵动超椭圆"),
                    shapeType = runCatching {
                        IconShapeType.valueOf(obj.optString("shapeType", IconShapeType.SQUIRCLE_G2.name))
                    }.getOrDefault(IconShapeType.SQUIRCLE_G2),
                    cornerRadiusRatio = obj.optDouble("cornerRadiusRatio", 0.36).toFloat().coerceIn(0f, 0.5f),
                    cropZoom = obj.optDouble("cropZoom", 1.0).toFloat().coerceIn(1.0f, 2.2f),
                    foregroundScale = obj.optDouble("foregroundScale", 0.78).toFloat().coerceIn(0.4f, 1.4f),
                    offsetX = obj.optDouble("offsetX", 0.0).toFloat().coerceIn(-0.3f, 0.3f),
                    offsetY = obj.optDouble("offsetY", 0.0).toFloat().coerceIn(-0.3f, 0.3f),
                    backgroundTintHex = obj.optLong("backgroundTintHex", 0xFFFFFFFFL),
                    backgroundSecondaryHex = obj.optLong("backgroundSecondaryHex", 0xFFE2E8F0L),
                    backgroundMode = runCatching {
                        BackgroundStyleMode.valueOf(obj.optString("backgroundMode", BackgroundStyleMode.GRADIENT.name))
                    }.getOrDefault(BackgroundStyleMode.GRADIENT),
                    elevationShadow = obj.optDouble("elevationShadow", 0.35).toFloat().coerceIn(0f, 1f),
                    innerGlow = obj.optDouble("innerGlow", 0.45).toFloat().coerceIn(0f, 1f),
                    monochromeTint = obj.optBoolean("monochromeTint", false),
                    monochromeColorHex = obj.optLong("monochromeColorHex", 0xFF1E293BL),
                    saturation = obj.optDouble("saturation", 1.0).toFloat().coerceIn(0f, 1.5f),
                    iconbackEnabled = obj.optBoolean("iconbackEnabled", true),
                    iconmaskEnabled = obj.optBoolean("iconmaskEnabled", true),
                    iconuponEnabled = obj.optBoolean("iconuponEnabled", true)
                )
            } catch (_: Exception) {
                CraftPresets.FLYME_ALIVE
            }
        }
    }
}

object CraftPresets {
    val FLYME_ALIVE = CraftRecipe(
        presetName = "灵动超椭圆",
        shapeType = IconShapeType.SQUIRCLE_G2,
        cornerRadiusRatio = 0.36f,
        foregroundScale = 0.80f,
        backgroundTintHex = 0xFFFFFFFFL,
        backgroundSecondaryHex = 0xFFEEF2FFL,
        backgroundMode = BackgroundStyleMode.GRADIENT,
        elevationShadow = 0.40f,
        innerGlow = 0.55f,
        saturation = 1.08f
    )

    val WARM_CERAMIC = CraftRecipe(
        presetName = "温润陶瓷",
        shapeType = IconShapeType.SQUIRCLE_G2,
        cornerRadiusRatio = 0.38f,
        foregroundScale = 0.74f,
        backgroundTintHex = 0xFFFAF7F2L,
        backgroundSecondaryHex = 0xFFEDE6DBL,
        backgroundMode = BackgroundStyleMode.GRADIENT,
        elevationShadow = 0.50f,
        innerGlow = 0.70f,
        saturation = 0.92f
    )

    val BRUSHED_TITANIUM = CraftRecipe(
        presetName = "拉丝钛金",
        shapeType = IconShapeType.ROUNDED_SQUARE,
        cornerRadiusRatio = 0.28f,
        foregroundScale = 0.76f,
        backgroundTintHex = 0xFFCBD5E1L,
        backgroundSecondaryHex = 0xFF64748BL,
        backgroundMode = BackgroundStyleMode.METALLIC,
        elevationShadow = 0.55f,
        innerGlow = 0.65f,
        saturation = 0.85f
    )

    val MATTE_OBSIDIAN = CraftRecipe(
        presetName = "哑光曜黑",
        shapeType = IconShapeType.SQUIRCLE_G2,
        cornerRadiusRatio = 0.34f,
        foregroundScale = 0.78f,
        backgroundTintHex = 0xFF181C24L,
        backgroundSecondaryHex = 0xFF0F1218L,
        backgroundMode = BackgroundStyleMode.SOLID,
        elevationShadow = 0.65f,
        innerGlow = 0.25f,
        saturation = 1.12f
    )

    val FROSTED_GLASS = CraftRecipe(
        presetName = "磨砂玻璃",
        shapeType = IconShapeType.SQUIRCLE_G2,
        cornerRadiusRatio = 0.36f,
        foregroundScale = 0.82f,
        backgroundTintHex = 0xD9F8FAFFL,
        backgroundSecondaryHex = 0xB8DBEAFEL,
        backgroundMode = BackgroundStyleMode.FROSTED,
        elevationShadow = 0.28f,
        innerGlow = 0.85f,
        saturation = 1.0f
    )

    val UNFRAMED_MINIMAL = CraftRecipe(
        presetName = "无框极简",
        shapeType = IconShapeType.NONE,
        cornerRadiusRatio = 0.0f,
        foregroundScale = 0.92f,
        backgroundTintHex = 0x00000000L,
        backgroundSecondaryHex = 0x00000000L,
        backgroundMode = BackgroundStyleMode.SOLID,
        elevationShadow = 0.20f,
        innerGlow = 0.0f,
        saturation = 1.05f,
        iconbackEnabled = false,
        iconmaskEnabled = false,
        iconuponEnabled = false
    )

    val ALL = listOf(
        FLYME_ALIVE,
        WARM_CERAMIC,
        BRUSHED_TITANIUM,
        MATTE_OBSIDIAN,
        FROSTED_GLASS,
        UNFRAMED_MINIMAL
    )
}
