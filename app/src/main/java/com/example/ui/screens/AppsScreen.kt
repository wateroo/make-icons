package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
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
import com.example.data.local.AppEntryEntity
import com.example.data.local.BindingRuleEntity
import com.example.data.local.IconAssetEntity
import com.example.data.model.CraftRecipe
import com.example.ui.components.CraftRenderedIcon
import com.example.ui.theme.TabularNumberStyle

enum class AppFilterTab(val label: String) {
    ALL("全部"),
    UNADAPTED("未适配"),
    ADAPTED("已适配"),
    CLONES("分身"),
    FUTURE("未来应用")
}

private data class ResolvedAppMapping(
    val activeRule: BindingRuleEntity?,
    val candidateRules: List<BindingRuleEntity>
)

@Composable
fun AppsScreen(
    apps: List<AppEntryEntity>,
    icons: List<IconAssetEntity>,
    bindings: List<BindingRuleEntity>,
    globalRecipe: CraftRecipe,
    isScanning: Boolean,
    onScanApps: () -> Unit,
    onSmartMatchAll: () -> Unit,
    onBatchRedrawUnadapted: () -> Unit,
    onAddFutureApp: (label: String, packageName: String, activityName: String) -> Unit,
    onImportExternalManifest: () -> Unit,
    onExportUnadaptedManifest: () -> Unit,
    onBindAppToIcon: (AppEntryEntity, IconAssetEntity, Boolean) -> Unit,
    onActivateCandidate: (AppEntryEntity, IconAssetEntity, BindingRuleEntity?, Boolean) -> Unit,
    onRedrawSingleApp: (AppEntryEntity) -> Unit,
    onAddCustomRule: (iconId: String, componentInfo: String, isCalendar: Boolean) -> Unit,
    onRemoveRule: (ruleId: String) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf(AppFilterTab.ALL) }
    var quickBindApp by remember { mutableStateOf<AppEntryEntity?>(null) }
    var showFutureAppDialog by remember { mutableStateOf(false) }

    val iconMap = remember(icons) { icons.associateBy { it.iconId } }
    val rulesByComponent = remember(bindings) { bindings.groupBy { it.componentInfo } }
    val rulesByPackage = remember(bindings) {
        bindings.groupBy {
            it.packageName.ifBlank { BindingRuleEntity.extractPackageName(it.componentInfo) }.lowercase()
        }
    }

    val resolvedMappings = remember(apps, rulesByComponent, rulesByPackage, iconMap) {
        apps.associate { app ->
            val exact = rulesByComponent[app.componentInfo].orEmpty().filter { iconMap.containsKey(it.iconId) }
            val byPkg = rulesByPackage[app.packageName.lowercase()].orEmpty().filter { iconMap.containsKey(it.iconId) }
            val active = exact.firstOrNull { it.isActive } ?: byPkg.firstOrNull { it.isActive }
            val candidates = (exact + byPkg)
                .distinctBy { it.iconId }
                .sortedWith(
                    compareByDescending<BindingRuleEntity> { it.isActive }
                        .thenByDescending { it.componentInfo == app.componentInfo }
                        .thenByDescending { it.matchConfidence }
                )
            app.appId to ResolvedAppMapping(active, candidates)
        }
    }

    val adaptedCount = remember(apps, resolvedMappings) {
        apps.count { resolvedMappings[it.appId]?.activeRule != null }
    }
    val cloneCount = remember(apps) { apps.count { it.sourceType == "CLONE" } }

    val filteredApps = remember(apps, searchQuery, selectedFilter, resolvedMappings) {
        apps.filter { app ->
            val isAdapted = resolvedMappings[app.appId]?.activeRule != null
            val matchesTab = when (selectedFilter) {
                AppFilterTab.ALL -> true
                AppFilterTab.UNADAPTED -> !isAdapted
                AppFilterTab.ADAPTED -> isAdapted
                AppFilterTab.CLONES -> app.sourceType == "CLONE"
                AppFilterTab.FUTURE -> app.sourceType == "FUTURE"
            }
            val q = searchQuery.trim().lowercase()
            val matchesQuery = q.isEmpty() ||
                app.label.lowercase().contains(q) ||
                app.packageName.lowercase().contains(q)
            matchesTab && matchesQuery
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Coverage telemetry card
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("设备应用覆盖率", style = MaterialTheme.typography.titleSmall)
                    val ratio = if (apps.isEmpty()) 0f else adaptedCount.toFloat() / apps.size
                    Text(
                        text = "$adaptedCount / ${apps.size} (${(ratio * 100).toInt()}%) · 分身 $cloneCount",
                        style = TabularNumberStyle,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                LinearProgressIndicator(
                    progress = { if (apps.isEmpty()) 0f else adaptedCount.toFloat() / apps.size },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(4.dp))
                )
            }
        }

        // Quick action row
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                AssistChip(
                    onClick = onScanApps,
                    enabled = !isScanning,
                    leadingIcon = {
                        if (isScanning) CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        else Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    },
                    label = { Text("扫描应用+分身") },
                    modifier = Modifier.testTag("scan_apps_chip")
                )
            }
            item {
                AssistChip(
                    onClick = onSmartMatchAll,
                    leadingIcon = { Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    label = { Text("一键智能配对") },
                    modifier = Modifier.testTag("smart_match_chip")
                )
            }
            item {
                AssistChip(
                    onClick = onBatchRedrawUnadapted,
                    leadingIcon = { Icon(Icons.Default.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    label = { Text("批量原图重绘") },
                    modifier = Modifier.testTag("batch_redraw_chip")
                )
            }
            item {
                AssistChip(
                    onClick = { showFutureAppDialog = true },
                    leadingIcon = { Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    label = { Text("未来应用") },
                    modifier = Modifier.testTag("add_future_app_chip")
                )
            }
            item {
                AssistChip(
                    onClick = onImportExternalManifest,
                    leadingIcon = { Icon(Icons.Default.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    label = { Text("导清单入库") }
                )
            }
            item {
                AssistChip(
                    onClick = onExportUnadaptedManifest,
                    leadingIcon = { Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    label = { Text("导未适配清单") }
                )
            }
        }

        // Search & filters
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            placeholder = { Text("搜索应用名、包名或分身…") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .testTag("apps_search_input")
        )

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(AppFilterTab.entries) { tab ->
                FilterChip(
                    selected = selectedFilter == tab,
                    onClick = { selectedFilter = tab },
                    label = { Text(tab.label) },
                    modifier = Modifier.testTag("app_filter_${tab.name.lowercase()}")
                )
            }
        }

        Spacer(Modifier.height(6.dp))

        if (filteredApps.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("暂无符合条件的应用", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "点击上方「扫描应用+分身」获取主空间与 Flyme 双开应用，或点击「未来应用」手动录入。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(filteredApps, key = { it.appId }) { app ->
                    val resolved = resolvedMappings[app.appId]
                    val activeRule = resolved?.activeRule
                    val boundIcon = activeRule?.let { iconMap[it.iconId] }
                    val candidateCount = resolved?.candidateRules?.size ?: 0
                    AppRowCard(
                        app = app,
                        boundIcon = boundIcon,
                        activeRule = activeRule,
                        candidateCount = candidateCount,
                        globalRecipe = globalRecipe,
                        onClick = { quickBindApp = app }
                    )
                }
            }
        }
    }

    val targetApp = quickBindApp
    if (targetApp != null) {
        val candidateRules = resolvedMappings[targetApp.appId]?.candidateRules.orEmpty()
        QuickBindBottomSheet(
            app = targetApp,
            icons = icons,
            bindings = bindings,
            candidateRules = candidateRules,
            activeRule = resolvedMappings[targetApp.appId]?.activeRule,
            globalRecipe = globalRecipe,
            onBindIcon = { icon, isCal -> onBindAppToIcon(targetApp, icon, isCal) },
            onActivateCandidate = { icon, rule, isCal -> onActivateCandidate(targetApp, icon, rule, isCal) },
            onRedrawNative = { onRedrawSingleApp(targetApp) },
            onAddCustomRule = onAddCustomRule,
            onRemoveRule = onRemoveRule,
            onDismiss = { quickBindApp = null }
        )
    }

    if (showFutureAppDialog) {
        var label by remember { mutableStateOf("") }
        var pkg by remember { mutableStateOf("") }
        var act by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showFutureAppDialog = false },
            title = { Text("添加未来/未安装应用") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = label,
                        onValueChange = { label = it },
                        label = { Text("应用显示名称") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = pkg,
                        onValueChange = { pkg = it },
                        label = { Text("应用包名") },
                        placeholder = { Text("com.example.futureapp") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = act,
                        onValueChange = { act = it },
                        label = { Text("启动类名称（可选）") },
                        placeholder = { Text("留空默认补全 .MainActivity") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (pkg.isNotBlank()) {
                            onAddFutureApp(label.ifBlank { pkg.substringAfterLast('.') }, pkg, act)
                            showFutureAppDialog = false
                        }
                    }
                ) { Text("添加") }
            },
            dismissButton = {
                TextButton(onClick = { showFutureAppDialog = false }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun AppRowCard(
    app: AppEntryEntity,
    boundIcon: IconAssetEntity?,
    activeRule: BindingRuleEntity?,
    candidateCount: Int,
    globalRecipe: CraftRecipe,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = if (boundIcon != null) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                else MaterialTheme.colorScheme.outlineVariant,
                shape = RoundedCornerShape(14.dp)
            )
            .clickable(onClick = onClick)
            .minimumInteractiveComponentSize()
            .testTag("app_card_${app.packageName}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (boundIcon != null) {
                CraftRenderedIcon(
                    originalFilePath = boundIcon.originalFilePath,
                    recipe = if (boundIcon.hasCustomOverride && !boundIcon.overrideRecipeJson.isNullOrBlank()) {
                        CraftRecipe.fromJson(boundIcon.overrideRecipeJson)
                    } else globalRecipe,
                    sizePx = 128,
                    contentDescription = app.label,
                    modifier = Modifier.size(46.dp)
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = app.label.take(1),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = app.label,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (app.sourceType == "CLONE") {
                        TagPill("分身", MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
                    } else if (app.sourceType == "FUTURE") {
                        TagPill("未来", MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
                    }
                    if (candidateCount > 0) {
                        TagPill(
                            text = "含 $candidateCount 个候选",
                            bg = MaterialTheme.colorScheme.tertiaryContainer,
                            fg = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    }
                }
                Text(
                    text = app.packageName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (boundIcon != null) {
                    val sourceName = activeRule?.sourcePackName?.ifBlank { boundIcon.sourcePackName }.orEmpty()
                    val boundText = if (sourceName.isNotBlank()) {
                        "已绑定 → ${boundIcon.sanitizedResName} · 来自 $sourceName"
                    } else {
                        "已绑定 → ${boundIcon.sanitizedResName}"
                    }
                    Text(
                        text = boundText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                } else if (candidateCount > 0) {
                    Text(
                        text = "已有 $candidateCount 个映射候选，点击挑选启用",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(Modifier.width(8.dp))

            if (boundIcon != null) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = "已适配",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            } else {
                Text(
                    text = if (candidateCount > 0) "选图" else "快绑",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }
    }
}

@Composable
private fun TagPill(
    text: String,
    bg: androidx.compose.ui.graphics.Color,
    fg: androidx.compose.ui.graphics.Color
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = fg,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .padding(horizontal = 6.dp, vertical = 2.dp)
    )
}
