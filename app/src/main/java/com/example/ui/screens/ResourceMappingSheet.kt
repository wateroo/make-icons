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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddLink
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.local.AppEntryEntity
import com.example.data.local.BindingRuleEntity
import com.example.data.local.IconAssetEntity
import com.example.ui.theme.TabularNumberStyle
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResourceMappingSheet(
    icon: IconAssetEntity,
    boundRules: List<BindingRuleEntity>,
    apps: List<AppEntryEntity>,
    onRenameAsset: (iconId: String, displayName: String, resName: String) -> Unit,
    onAddPackageMapping: (iconId: String, packageOrComponent: String, isCalendar: Boolean) -> Unit,
    onBindApp: (AppEntryEntity, IconAssetEntity, Boolean) -> Unit,
    onRemoveRule: (ruleId: String) -> Unit,
    onGoToCropEditor: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var displayName by remember(icon.iconId) { mutableStateOf(icon.displayName) }
    var resName by remember(icon.iconId) { mutableStateOf(icon.sanitizedResName) }
    var packageInput by remember { mutableStateOf("") }
    var isCalendar by remember { mutableStateOf(icon.sanitizedResName.contains("calendar")) }
    var appFilter by remember { mutableStateOf("") }

    val appsByComponent = remember(apps) { apps.associateBy { it.componentInfo } }
    val appsByPackage = remember(apps) { apps.associateBy { it.packageName.lowercase() } }

    val quickPickApps = remember(apps, boundRules, appFilter) {
        val boundComps = boundRules.map { it.componentInfo }.toSet()
        val q = appFilter.trim().lowercase()
        apps.filter { app ->
            !boundComps.contains(app.componentInfo) &&
                (q.isEmpty() || app.label.lowercase().contains(q) || app.packageName.lowercase().contains(q))
        }.take(16)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    AsyncImage(
                        model = File(icon.originalFilePath),
                        contentDescription = icon.displayName,
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(6.dp)
                    )
                    Column {
                        Text(icon.displayName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        val originLabel = when {
                            icon.sourcePackName.isNotBlank() -> "来自：${icon.sourcePackName}"
                            icon.origin == "IMPORTED" -> "外部图标包导入"
                            icon.origin == "NATIVE_REDRAW" -> "原生图标重绘"
                            else -> "内置基础素材"
                        }
                        Text(
                            text = "${icon.sanitizedResName} · ${icon.width}×${icon.height} · $originLabel",
                            style = TabularNumberStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "关闭")
                }
            }

            // Rename resource metadata
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("资源名称编辑", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = displayName,
                            onValueChange = { displayName = it },
                            label = { Text("显示名") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = resName,
                            onValueChange = { resName = it },
                            label = { Text("资源文件名") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedButton(
                        onClick = { onRenameAsset(icon.iconId, displayName, resName) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("保存资源名称")
                    }
                }
            }

            HorizontalDivider()

            // Existing package mappings
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("已关联的包名与组件映射（${boundRules.size} 条）", style = MaterialTheme.typography.titleSmall)
            }

            if (boundRules.isEmpty()) {
                Text(
                    text = "当前图标尚未绑定任何应用包名。可在下方输入包名或点选已安装应用建立映射，导出 APK/Flyme 时将自动生效。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    boundRules.forEach { rule ->
                        val inside = rule.componentInfo.removePrefix("ComponentInfo{").removeSuffix("}")
                        val pkg = inside.substringBefore('/')
                        val act = inside.substringAfter('/', "")
                        val matchedApp = appsByComponent[rule.componentInfo] ?: appsByPackage[pkg.lowercase()]

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = matchedApp?.label?.let { "$it ($pkg)" } ?: pkg,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val statusLabel = if (rule.isActive) "当前生效" else "候选池"
                                val packSuffix = if (rule.sourcePackName.isNotBlank()) " · 来自 ${rule.sourcePackName}" else ""
                                Text(
                                    text = (if (act.isNotBlank()) "组件: $act" else rule.componentInfo) + " · $statusLabel$packSuffix",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (rule.isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = { onRemoveRule(rule.ruleId) },
                                modifier = Modifier.testTag("remove_mapping_${rule.ruleId}")
                            ) {
                                Icon(
                                    Icons.Default.DeleteOutline,
                                    contentDescription = "移除包名映射",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider()

            // Add new package mapping
            Text("新增包名映射", style = MaterialTheme.typography.titleSmall)
            OutlinedTextField(
                value = packageInput,
                onValueChange = { packageInput = it },
                label = { Text("输入应用包名或 ComponentInfo") },
                placeholder = { Text("例如 com.tencent.mm 或 com.tencent.mm/.ui.LauncherUI") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("mapping_package_input")
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = isCalendar, onCheckedChange = { isCalendar = it })
                    Text("标记为动态日历规则", style = MaterialTheme.typography.bodySmall)
                }
                Button(
                    onClick = {
                        onAddPackageMapping(icon.iconId, packageInput, isCalendar)
                        packageInput = ""
                    },
                    enabled = packageInput.isNotBlank(),
                    modifier = Modifier.testTag("add_package_mapping_button")
                ) {
                    Icon(Icons.Default.AddLink, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("添加映射")
                }
            }

            // Quick bind from scanned apps
            if (apps.isNotEmpty()) {
                OutlinedTextField(
                    value = appFilter,
                    onValueChange = { appFilter = it },
                    placeholder = { Text("筛选已安装应用快速绑定…") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(quickPickApps, key = { it.appId }) { app ->
                        AssistChip(
                            onClick = { onBindApp(app, icon, isCalendar) },
                            label = { Text("${app.label} (${app.packageName.substringAfterLast('.')})") }
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f).minimumInteractiveComponentSize()
                ) {
                    Text("完成")
                }
                Button(
                    onClick = {
                        onDismiss()
                        onGoToCropEditor(icon.iconId)
                    },
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("mapping_sheet_go_crop_button")
                ) {
                    Icon(Icons.Default.Crop, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("前往裁剪与适配")
                }
            }
        }
    }
}
