package com.example.data.model

data class PreFlightReport(
    val totalIconsToPack: Int = 0,
    val totalBindings: Int = 0,
    val customOverrideCount: Int = 0,
    val recommendedMinIcons: Int = 8,
    val coreMatchedCount: Int = 0,
    val sanitizedNameCount: Int = 0,
    val duplicateRulesRemoved: Int = 0,
    val exportedActivityReady: Boolean = true,
    val dualXmlIndexed: Boolean = true,
    val estimatedApkBytes: Long = 0L,
    val warnings: List<String> = emptyList(),
    val packageNameValid: Boolean = true
) {
    val canExportApk: Boolean get() = totalIconsToPack >= 1 && packageNameValid
    val canExportZip: Boolean get() = totalIconsToPack >= 1
    val canExportFlyme: Boolean get() = totalIconsToPack >= 1 && totalBindings >= 1
    val meetsRecommendedCount: Boolean get() = totalIconsToPack >= recommendedMinIcons

    fun blockReasonFor(format: ExportFormat): String? = when (format) {
        ExportFormat.SIGNED_APK -> when {
            totalIconsToPack < 1 -> "至少需要 1 枚图标才可打包 APK"
            !packageNameValid -> "请先填写合法的应用包名（如 com.iconcraft.pack.mytheme）"
            else -> null
        }
        ExportFormat.STANDARD_ZIP -> if (totalIconsToPack < 1) "至少需要 1 枚图标才可导出标准 ZIP" else null
        ExportFormat.FLYME_MTZ -> when {
            totalIconsToPack < 1 -> "至少需要 1 枚图标才可生成 Flyme 主题包"
            totalBindings < 1 -> "Flyme 主题包需至少 1 条已绑定应用的规则（请先在「扫描应用」中绑定）"
            else -> null
        }
    }
}

enum class ExportFormat(val title: String, val subtitle: String, val extension: String) {
    SIGNED_APK(
        title = "签名图标包 APK",
        subtitle = "无损平铺资源 + 自动适配与桌面挑图双清单 + 持久化密钥 v1/v2/v3 签名",
        extension = "apk"
    ),
    STANDARD_ZIP(
        title = "《做你的图标包》标准 ZIP",
        subtitle = "包含适配规则清单、图标目录、工程配置与映射 JSON，便于二次编辑",
        extension = "zip"
    ),
    FLYME_MTZ(
        title = "Flyme 主题适配包 (.mtz)",
        subtitle = "按应用包名平铺输出图标文件，直接兼容 Flyme 桌面图标主题规范",
        extension = "mtz"
    )
}

data class ExportResult(
    val format: ExportFormat,
    val filePath: String,
    val fileName: String,
    val sizeBytes: Long,
    val sha256Short: String,
    val iconCount: Int,
    val bindingCount: Int,
    val versionCodeUsed: Int
)
