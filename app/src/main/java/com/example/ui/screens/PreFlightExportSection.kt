package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.ProjectEntity
import com.example.data.model.ExportFormat
import com.example.data.model.ExportResult
import com.example.data.model.PreFlightReport
import com.example.ui.WorkerProgressState
import com.example.ui.theme.TabularMetricLargeStyle
import com.example.ui.theme.TabularNumberStyle
import java.io.File

@Composable
fun PreFlightExportSection(
    project: ProjectEntity?,
    report: PreFlightReport,
    exportState: WorkerProgressState,
    onSaveMetadata: (name: String, pkg: String, versionCode: Int, versionName: String, author: String, resPx: Int) -> Unit,
    onStartExport: (ExportFormat) -> Unit,
    onSaveExportedToDevice: (ExportResult) -> Unit,
    onShareExportedFile: (File, String) -> Unit
) {
    if (project == null) return

    var name by remember(project.projectId) { mutableStateOf(project.name) }
    var pkg by remember(project.projectId) { mutableStateOf(project.packageName) }
    var vCode by remember(project.projectId) { mutableStateOf(project.versionCode.toString()) }
    var vName by remember(project.projectId) { mutableStateOf(project.versionName) }
    var author by remember(project.projectId) { mutableStateOf(project.author) }
    var resolutionPx by remember(project.projectId) { mutableIntStateOf(project.exportResolutionPx) }
    var pendingLowCountFormat by remember { mutableStateOf<ExportFormat?>(null) }

    LaunchedEffect(project.versionCode) {
        vCode = project.versionCode.toString()
    }

    fun triggerExportWithValidation(format: ExportFormat) {
        onSaveMetadata(
            name,
            pkg,
            vCode.toIntOrNull() ?: project.versionCode,
            vName,
            author,
            resolutionPx
        )
        if (!report.meetsRecommendedCount) {
            pendingLowCountFormat = format
        } else {
            onStartExport(format)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Icon Count & Readiness Validation Summary Card
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(
                    width = 1.dp,
                    color = when {
                        report.totalIconsToPack == 0 -> MaterialTheme.colorScheme.error
                        report.meetsRecommendedCount -> MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                        else -> MaterialTheme.colorScheme.tertiary
                    },
                    shape = RoundedCornerShape(16.dp)
                )
                .testTag("export_icon_count_validation_card")
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("导出前图标数量校验", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    val badgeText = when {
                        report.totalIconsToPack == 0 -> "未达标（缺图标）"
                        report.meetsRecommendedCount -> "已满足推荐数量"
                        else -> "基础可用（建议补充）"
                    }
                    val badgeBg = when {
                        report.totalIconsToPack == 0 -> MaterialTheme.colorScheme.errorContainer
                        report.meetsRecommendedCount -> MaterialTheme.colorScheme.primaryContainer
                        else -> MaterialTheme.colorScheme.secondaryContainer
                    }
                    val badgeFg = when {
                        report.totalIconsToPack == 0 -> MaterialTheme.colorScheme.onErrorContainer
                        report.meetsRecommendedCount -> MaterialTheme.colorScheme.onPrimaryContainer
                        else -> MaterialTheme.colorScheme.onSecondaryContainer
                    }
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        color = badgeFg,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(badgeBg)
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CountMetricPill("总图标数", "${report.totalIconsToPack} 枚", Modifier.weight(1f))
                    CountMetricPill("已绑定应用", "${report.totalBindings} 条", Modifier.weight(1f))
                    CountMetricPill("单独精调", "${report.customOverrideCount} 枚", Modifier.weight(1f))
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            text = "基础打包门槛（建议至少 ${report.recommendedMinIcons} 枚 · 核心系统覆盖 ${report.coreMatchedCount}/7）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "${report.totalIconsToPack}/${report.recommendedMinIcons}",
                            style = TabularNumberStyle,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    LinearProgressIndicator(
                        progress = {
                            (report.totalIconsToPack.toFloat() / report.recommendedMinIcons.coerceAtLeast(1)).coerceIn(0f, 1f)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )
                }
            }
        }

        // 3 Export Format Cards (APK, Standard ZIP, Flyme Pack)
        Text("选择导出格式", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)

        ExportFormat.entries.forEach { format ->
            val blockReason = report.blockReasonFor(format)
            val isReady = blockReason == null
            val formatIcon = when (format) {
                ExportFormat.SIGNED_APK -> Icons.Default.Android
                ExportFormat.STANDARD_ZIP -> Icons.Default.FolderZip
                ExportFormat.FLYME_MTZ -> Icons.Default.Palette
            }

            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        width = 1.dp,
                        color = if (isReady) MaterialTheme.colorScheme.outlineVariant else MaterialTheme.colorScheme.error.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(16.dp)
                    )
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = formatIcon,
                                contentDescription = null,
                                tint = if (isReady) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(24.dp)
                            )
                            Column {
                                Text(format.title, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    format.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        Button(
                            onClick = { triggerExportWithValidation(format) },
                            enabled = !exportState.isRunning && isReady,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("export_btn_${format.name.lowercase()}")
                        ) {
                            Icon(Icons.Default.Build, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("导出")
                        }
                    }

                    if (blockReason != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f))
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                Icons.Default.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = blockReason,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
            }
        }

        // WorkManager Live Build Progress
        if (exportState.isRunning) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(exportState.message, style = MaterialTheme.typography.labelLarge)
                        Text("${exportState.progress}%", style = TabularNumberStyle)
                    }
                    LinearProgressIndicator(
                        progress = { exportState.progress / 100f },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // Export Result Ready Card
        val res = exportState.lastExportResult
        if (res != null && File(res.filePath).exists()) {
            Surface(
                color = MaterialTheme.colorScheme.tertiaryContainer,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.tertiary, RoundedCornerShape(16.dp))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                        Text("导出文件已就绪：${res.fileName}", style = MaterialTheme.typography.titleSmall)
                    }
                    Text(
                        text = "体积 ${formatBytes(res.sizeBytes)} · 包含 ${res.iconCount} 枚图标 · 第 ${res.versionCodeUsed} 版 · 校验码 ${res.sha256Short}",
                        style = TabularNumberStyle
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = { onSaveExportedToDevice(res) },
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("save_exported_saf_button")
                        ) {
                            Icon(Icons.Default.SaveAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("保存到设备")
                        }
                        OutlinedButton(
                            onClick = {
                                val mime = if (res.format == ExportFormat.SIGNED_APK) {
                                    "application/vnd.android.package-archive"
                                } else "application/zip"
                                onShareExportedFile(File(res.filePath), mime)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("share_exported_button")
                        ) {
                            Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("分享导出")
                        }
                    }
                }
            }
        }

        // Package Metadata Form
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("图标包导出参数", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("图标包显示名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = pkg,
                    onValueChange = { pkg = it },
                    label = { Text("应用包名（覆盖升级唯一标识）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = vCode,
                        onValueChange = { vCode = it.filter { c -> c.isDigit() } },
                        label = { Text("内部版本号") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = vName,
                        onValueChange = { vName = it },
                        label = { Text("版本名称") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = author,
                    onValueChange = { author = it },
                    label = { Text("作者署名") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("导出分辨率（无损平铺密度）", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(192, 288, 432).forEach { px ->
                        FilterChip(
                            selected = resolutionPx == px,
                            onClick = { resolutionPx = px },
                            label = { Text("${px} 像素", style = TabularNumberStyle) }
                        )
                    }
                }

                OutlinedButton(
                    onClick = {
                        onSaveMetadata(
                            name,
                            pkg,
                            vCode.toIntOrNull() ?: project.versionCode,
                            vName,
                            author,
                            resolutionPx
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                ) {
                    Text("保存导出参数")
                }
            }
        }

        // Pre-Flight Audit Checklist
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(
                        Icons.Default.VerifiedUser,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text("打包合规与完整性预检", style = MaterialTheme.typography.titleSmall)
                }
                PreFlightLine("待打包图标与规则", "${report.totalIconsToPack} 枚图标 · ${report.totalBindings} 条规则", report.totalIconsToPack > 0)
                PreFlightLine("桌面入口导出合规声明", "已自动注入桌面选图与主题声明清单", report.exportedActivityReady)
                PreFlightLine("桌面双索引清单输出", "支持自动适配匹配与桌面长按手动挑图", report.dualXmlIndexed)
                PreFlightLine(
                    "预估安装包体积（${resolutionPx} 像素）",
                    formatBytes(report.estimatedApkBytes),
                    report.packageNameValid && report.totalIconsToPack > 0
                )
                report.warnings.forEach { warn ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(
                            Icons.Default.WarningAmber,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(warn, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }

    val pendingFmt = pendingLowCountFormat
    if (pendingFmt != null) {
        AlertDialog(
            onDismissRequest = { pendingLowCountFormat = null },
            title = { Text("图标数量偏少提示") },
            text = {
                Text(
                    "当前工程仅包含 ${report.totalIconsToPack} 枚图标（建议至少准备 ${report.recommendedMinIcons} 枚常用图标以保证完整桌面体验）。是否仍要继续导出「${pendingFmt.title}」？"
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onStartExport(pendingFmt)
                        pendingLowCountFormat = null
                    }
                ) { Text("仍然导出") }
            },
            dismissButton = {
                TextButton(onClick = { pendingLowCountFormat = null }) { Text("先去补充图标") }
            }
        )
    }
}

@Composable
private fun CountMetricPill(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(value, style = TabularMetricLargeStyle, color = MaterialTheme.colorScheme.primary)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PreFlightLine(title: String, detail: String, ok: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(
            imageVector = if (ok) Icons.Default.CheckCircle else Icons.Default.WarningAmber,
            contentDescription = null,
            tint = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            modifier = Modifier.size(18.dp)
        )
    }
}

private fun formatBytes(bytes: Long): String {
    return when {
        bytes < 1024 -> "$bytes 字节"
        bytes < 1024 * 1024 -> "${bytes / 1024} KB"
        else -> String.format("%.1f MB", bytes / (1024f * 1024f))
    }
}
