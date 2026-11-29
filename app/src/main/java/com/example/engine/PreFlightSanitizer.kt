package com.example.engine

import com.example.data.local.BindingRuleEntity
import com.example.data.local.IconAssetEntity
import com.example.data.local.ProjectEntity
import com.example.data.model.PreFlightReport

data class SanitizedPackPlan(
    val icons: List<SanitizedIconEntry>,
    val bindings: List<BindingRuleEntity>,
    val report: PreFlightReport
)

data class SanitizedIconEntry(
    val icon: IconAssetEntity,
    val safeResName: String
)

object PreFlightSanitizer {

    private val coreTokens = listOf("phone", "message", "sms", "camera", "gallery", "browser", "setting")
    private val nonAlnumRegex = Regex("[^a-z0-9_]")
    private val multiUnderscoreRegex = Regex("_+")
    private val packageFormatRegex = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z0-9_]+)+$")

    fun sanitizeName(raw: String): String {
        val cleaned = raw.lowercase()
            .replace(nonAlnumRegex, "_")
            .replace(multiUnderscoreRegex, "_")
            .trim('_')
        val prefixed = when {
            cleaned.isEmpty() -> "ic_custom"
            cleaned[0].isDigit() -> "ic_$cleaned"
            else -> cleaned
        }
        return prefixed.take(48)
    }

    fun buildPlan(
        project: ProjectEntity,
        icons: List<IconAssetEntity>,
        bindings: List<BindingRuleEntity>
    ): SanitizedPackPlan {
        val capacity = (icons.size * 2).coerceAtLeast(16)
        val usedNames = HashSet<String>(capacity)
        var renamedCount = 0
        val iconSafeMap = HashMap<String, String>(capacity)

        val sanitizedIcons = icons.map { icon ->
            val current = icon.sanitizedResName
            val base = if (current.isNotBlank() && current.length <= 48 && current.all { it in 'a'..'z' || it in '0'..'9' || it == '_' } && !current[0].isDigit()) {
                current
            } else {
                sanitizeName(current.ifBlank { icon.displayName })
            }
            var candidate = base
            var suffix = 2
            while (usedNames.contains(candidate)) {
                candidate = "${base}_$suffix"
                suffix++
            }
            usedNames.add(candidate)
            if (candidate != icon.sanitizedResName) renamedCount++
            iconSafeMap[icon.iconId] = candidate
            SanitizedIconEntry(icon, candidate)
        }

        val seenComponents = HashSet<String>(bindings.size.coerceAtLeast(16))
        var duplicateRulesRemoved = 0
        val cleanBindings = mutableListOf<BindingRuleEntity>()
        for (rule in bindings.filter { it.isActive }) {
            if (!iconSafeMap.containsKey(rule.iconId)) continue
            if (seenComponents.add(rule.componentInfo)) {
                cleanBindings.add(rule)
            } else {
                duplicateRulesRemoved++
            }
        }

        val recommendedMin = 8
        val customOverrideCount = sanitizedIcons.count { it.icon.hasCustomOverride }
        val coreMatchedCount = coreTokens.count { token ->
            sanitizedIcons.any { it.safeResName.contains(token) }
        }

        val warnings = mutableListOf<String>()
        val pkgValid = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z0-9_]+)+$").matches(project.packageName)
        if (!pkgValid) {
            warnings.add("导出包名格式不规范（示例：com.iconcraft.pack.mytheme）")
        }
        if (sanitizedIcons.isEmpty()) {
            warnings.add("当前图标库为空，至少需要 1 枚图标才可打包导出")
        } else if (sanitizedIcons.size < recommendedMin) {
            warnings.add("当前仅包含 ${sanitizedIcons.size} 枚图标，建议至少准备 $recommendedMin 枚常用图标以保证基础桌面观感")
        }
        if (cleanBindings.isEmpty()) {
            warnings.add("暂无应用绑定规则：可导出 APK 或标准 ZIP 供手动挑图，Flyme 主题包需先绑定至少 1 个应用")
        }
        if (renamedCount > 0) {
            warnings.add("已自动清洗 $renamedCount 个非法或重名资源文件名至规范小写格式")
        }
        if (duplicateRulesRemoved > 0) {
            warnings.add("已自动去重 $duplicateRulesRemoved 条重复组件匹配规则")
        }

        val avgBytesPerIcon = when (project.exportResolutionPx) {
            192 -> 14_000L
            432 -> 42_000L
            else -> 25_000L
        }
        val estimatedApkBytes = 120_000L + sanitizedIcons.size * avgBytesPerIcon

        return SanitizedPackPlan(
            icons = sanitizedIcons,
            bindings = cleanBindings,
            report = PreFlightReport(
                totalIconsToPack = sanitizedIcons.size,
                totalBindings = cleanBindings.size,
                customOverrideCount = customOverrideCount,
                recommendedMinIcons = recommendedMin,
                coreMatchedCount = coreMatchedCount,
                sanitizedNameCount = renamedCount,
                duplicateRulesRemoved = duplicateRulesRemoved,
                exportedActivityReady = true,
                dualXmlIndexed = true,
                estimatedApkBytes = estimatedApkBytes,
                warnings = warnings,
                packageNameValid = pkgValid
            )
        )
    }
}
