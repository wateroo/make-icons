package com.example.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import coil.compose.AsyncImage
import com.example.data.local.AppEntryEntity
import com.example.data.local.BindingRuleEntity
import com.example.data.local.IconAssetEntity
import com.example.data.local.IconPackEntity
import com.example.data.model.CraftRecipe
import com.example.engine.ConsolidatedPackSummary
import com.example.ui.DuplicateCluster
import com.example.ui.ResourceScreenIndex
import com.example.ui.WorkerProgressState
import com.example.ui.theme.TabularMetricLargeStyle
import com.example.ui.theme.TabularNumberStyle
import java.io.File

enum class ResourceFilterTab(val label: String) {
    ALL("全部资源"),
    MAPPED("已映射包名"),
    UNMAPPED("未映射"),
    IMPORTED("图标包导入"),
    NATIVE_REDRAW("原生重绘")
}

enum class ResourceViewMode(val label: String) {
    PACKS("按图标包分组"),
    LIST("映射列表"),
    GRID("图标网格")
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ResourceManagerScreen(
    apps: List<AppEntryEntity>,
    packs: List<IconPackEntity>,
    icons: List<IconAssetEntity>,
    bindings: List<BindingRuleEntity>,
    globalRecipe: CraftRecipe,
    importState: WorkerProgressState,
    consolidatedSummary: ConsolidatedPackSummary? = null,
    consolidationState: WorkerProgressState = WorkerProgressState(),
    resourceIndex: ResourceScreenIndex? = null,
    packDiskBytes: Map<String, Long> = emptyMap(),
    onPickPackArchive: () -> Unit,
    onPickSingleImage: () -> Unit,
    onConsolidateNow: () -> Unit = {},
    onSaveConsolidatedZip: (File) -> Unit = {},
    onShareConsolidatedZip: (File) -> Unit = {},
    onClearConsolidated: () -> Unit = {},
    onTogglePackEnabled: (String, Boolean) -> Unit = { _, _ -> },
    onNavigateToExportCenter: () -> Unit = {},
    onExportPackGroup: (String) -> Unit,
    onDeletePackGroup: (String) -> Unit,
    onFindDuplicates: () -> List<DuplicateCluster>,
    duplicateClusters: List<DuplicateCluster>? = null,
    isScanningDuplicates: Boolean = false,
    onScanDuplicatesAsync: (() -> Unit)? = null,
    onDismissDuplicates: (() -> Unit)? = null,
    onMergeDuplicateCluster: (DuplicateCluster) -> Unit,
    onMergeAllDuplicates: () -> Unit,
    onRenameAsset: (iconId: String, displayName: String, resName: String) -> Unit,
    onAddPackageMapping: (iconId: String, packageOrComponent: String, isCalendar: Boolean) -> Unit,
    onBindApp: (AppEntryEntity, IconAssetEntity, Boolean) -> Unit,
    onRemoveRule: (ruleId: String) -> Unit,
    onGoToCropEditor: (String) -> Unit,
    onBatchApplyOverride: (List<String>, CraftRecipe) -> Unit,
    onBatchResetGlobal: (List<String>) -> Unit,
    onBatchUnbind: (List<String>) -> Unit,
    onBatchDelete: (List<String>) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var filterTab by remember { mutableStateOf(ResourceFilterTab.ALL) }
    var viewMode by remember { mutableStateOf(ResourceViewMode.PACKS) }
    var activePackFilterId by remember { mutableStateOf<String?>(null) }
    var pendingDeletePack by remember { mutableStateOf<IconPackEntity?>(null) }
    var selectedIds by remember { mutableStateOf(setOf<String>()) }
    var inspectingIconId by remember { mutableStateOf<String?>(null) }
    var localDuplicateClusters by remember { mutableStateOf<List<DuplicateCluster>?>(null) }
    val activeDuplicateClusters = if (onScanDuplicatesAsync != null) duplicateClusters else localDuplicateClusters

    val rulesByIcon = resourceIndex?.rulesByIcon ?: remember(bindings) { bindings.groupBy { it.iconId } }
    val appsByPackage = resourceIndex?.appsByPackage ?: remember(apps) { apps.associateBy { it.packageName.lowercase() } }
    val iconsByPack = resourceIndex?.iconsByPack ?: remember(icons) { icons.groupBy { it.packId } }
    val bindingsByPack = resourceIndex?.bindingsByPack ?: remember(bindings) { bindings.groupBy { it.packId } }
    val activeFilterPack = remember(packs, activePackFilterId) {
        activePackFilterId?.let { id -> packs.firstOrNull { it.packId == id } }
    }

    val mappedIconCount = resourceIndex?.mappedIconCount ?: remember(icons, rulesByIcon) {
        icons.count { (rulesByIcon[it.iconId]?.size ?: 0) > 0 }
    }
    val activeRuleCount = resourceIndex?.activeRuleCount ?: remember(bindings) { bindings.count { it.isActive } }
    val candidateRuleCount = resourceIndex?.candidateRuleCount ?: remember(bindings) { bindings.count { !it.isActive } }

    val masterPack = remember(packs) {
        packs.firstOrNull { it.packId.startsWith("consolidated_master") || it.sourceType == "CONSOLIDATED" }
    }

    val filteredPacks = remember(packs, searchQuery) {
        val subPacks = packs.filter { !it.packId.startsWith("consolidated_master") && it.sourceType != "CONSOLIDATED" }
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) subPacks
        else subPacks.filter {
            it.displayName.lowercase().contains(q) || it.sourceType.lowercase().contains(q)
        }
    }

    val filteredIcons = remember(viewMode, icons, searchQuery, filterTab, rulesByIcon, activePackFilterId) {
        if (viewMode == ResourceViewMode.PACKS) {
            emptyList()
        } else {
            val q = searchQuery.trim().lowercase()
            icons.filter { icon ->
                val matchesPack = activePackFilterId == null || icon.packId == activePackFilterId
                val iconRules = rulesByIcon[icon.iconId].orEmpty()
                val matchesTab = when (filterTab) {
                    ResourceFilterTab.ALL -> true
                    ResourceFilterTab.MAPPED -> iconRules.isNotEmpty()
                    ResourceFilterTab.UNMAPPED -> iconRules.isEmpty()
                    ResourceFilterTab.IMPORTED -> icon.origin == "IMPORTED"
                    ResourceFilterTab.NATIVE_REDRAW -> icon.origin == "NATIVE_REDRAW"
                }
                val matchesQuery = q.isEmpty() ||
                    icon.displayName.lowercase().contains(q) ||
                    icon.sanitizedResName.lowercase().contains(q) ||
                    icon.sourcePackName.lowercase().contains(q) ||
                    iconRules.any { it.componentInfo.lowercase().contains(q) }
                matchesPack && matchesTab && matchesQuery
            }
        }
    }

    val ungroupedIcons = resourceIndex?.ungroupedIcons ?: remember(icons) { icons.filter { it.packId.isNullOrBlank() } }
    val isMultiSelect = selectedIds.isNotEmpty()

    Column(modifier = Modifier.fillMaxSize()) {
        // Import Hub & Mapping Summary Card
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ResourceStatPill("图标包分组", "${packs.size} 组", Modifier.weight(1f))
                    ResourceStatPill("总图标资源", "${icons.size} 枚", Modifier.weight(1f))
                    ResourceStatPill("包名映射数", "${bindings.size} 条", Modifier.weight(1f))
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onPickPackArchive,
                        modifier = Modifier
                            .weight(1.35f)
                            .minimumInteractiveComponentSize()
                            .testTag("import_pack_archive_button")
                    ) {
                        Icon(Icons.Default.FolderZip, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("多选导入图标包 (APK/ZIP)", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = onPickSingleImage,
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("import_single_asset_button")
                    ) {
                        Icon(Icons.Default.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("单图/SVG", maxLines = 1)
                    }
                }

                Text(
                    text = "支持多选多个 APK/ZIP 图标包，8 线程并发解析并在导入后自动去重、整理全部映射规则（已映射 $mappedIconCount 枚），直接生成完整汇总包。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        val activeBannerState = when {
            importState.isRunning -> importState
            consolidationState.isRunning -> consolidationState
            else -> null
        }
        if (activeBannerState != null) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(activeBannerState.message, style = MaterialTheme.typography.labelLarge)
                    LinearProgressIndicator(
                        progress = { activeBannerState.progress / 100f },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // Batch Multi-Select Toolbar OR Search + Utility Row
        if (isMultiSelect) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "已选 ${selectedIds.size} 个资源",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Row {
                            TextButton(onClick = { selectedIds = filteredIcons.map { it.iconId }.toSet() }) {
                                Text("全选")
                            }
                            IconButton(onClick = { selectedIds = emptySet() }) {
                                Icon(Icons.Default.Close, contentDescription = "退出多选")
                            }
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            AssistChip(
                                onClick = {
                                    onBatchApplyOverride(selectedIds.toList(), globalRecipe)
                                    selectedIds = emptySet()
                                },
                                leadingIcon = { Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                label = { Text("固化当前配方") }
                            )
                        }
                        item {
                            AssistChip(
                                onClick = {
                                    onBatchResetGlobal(selectedIds.toList())
                                    selectedIds = emptySet()
                                },
                                leadingIcon = { Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                label = { Text("重置全局") }
                            )
                        }
                        item {
                            AssistChip(
                                onClick = {
                                    onBatchUnbind(selectedIds.toList())
                                    selectedIds = emptySet()
                                },
                                leadingIcon = { Icon(Icons.Default.LinkOff, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                label = { Text("解除包名映射") }
                            )
                        }
                        item {
                            AssistChip(
                                onClick = {
                                    onBatchDelete(selectedIds.toList())
                                    selectedIds = emptySet()
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.Default.DeleteOutline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                label = { Text("删除") }
                            )
                        }
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    placeholder = {
                        Text(
                            if (viewMode == ResourceViewMode.PACKS) "搜索已导入的图标包文件名…"
                            else "搜索图标、来源包或包名 (如 com.tencent.mm)…"
                        )
                    },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("resource_search_input")
                )
                IconButton(
                    onClick = {
                        if (onScanDuplicatesAsync != null) onScanDuplicatesAsync()
                        else localDuplicateClusters = onFindDuplicates()
                    },
                    enabled = !isScanningDuplicates,
                    modifier = Modifier.testTag("resource_deduplicate_button")
                ) {
                    if (isScanningDuplicates) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.CleaningServices, contentDescription = "智能去重")
                    }
                }
            }
        }

        // View Mode Switcher Row
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(ResourceViewMode.entries) { mode ->
                FilterChip(
                    selected = viewMode == mode,
                    onClick = {
                        viewMode = mode
                        if (mode == ResourceViewMode.PACKS) {
                            selectedIds = emptySet()
                        }
                    },
                    leadingIcon = {
                        val icon = when (mode) {
                            ResourceViewMode.PACKS -> Icons.Default.FolderOpen
                            ResourceViewMode.LIST -> Icons.Default.ViewList
                            ResourceViewMode.GRID -> Icons.Default.GridView
                        }
                        Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    label = { Text(mode.label) },
                    modifier = Modifier.testTag("resource_mode_${mode.name.lowercase()}")
                )
            }
            if (activeFilterPack != null && viewMode != ResourceViewMode.PACKS) {
                item {
                    AssistChip(
                        onClick = { activePackFilterId = null },
                        label = { Text("仅看：${activeFilterPack.displayName} ✕") },
                        modifier = Modifier.testTag("clear_pack_filter_chip")
                    )
                }
            }
        }

        if (viewMode != ResourceViewMode.PACKS) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(ResourceFilterTab.entries) { tab ->
                    FilterChip(
                        selected = filterTab == tab,
                        onClick = { filterTab = tab },
                        label = { Text(tab.label) }
                    )
                }
            }
        }

        when (viewMode) {
            ResourceViewMode.PACKS -> {
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    if (icons.isNotEmpty() || consolidatedSummary != null || masterPack != null) {
                        item(key = "consolidated_master_pack_card") {
                            ConsolidatedMasterPackCard(
                                summary = consolidatedSummary,
                                masterPack = masterPack,
                                currentIconCount = icons.size,
                                currentActiveRuleCount = activeRuleCount,
                                currentCandidateRuleCount = candidateRuleCount,
                                packCount = filteredPacks.size,
                                isBusy = importState.isRunning || consolidationState.isRunning,
                                onConsolidateNow = onConsolidateNow,
                                onSaveZip = { file -> onSaveConsolidatedZip(file) },
                                onShareZip = { file -> onShareConsolidatedZip(file) },
                                onClear = onClearConsolidated,
                                onToggleEnabled = { enabled ->
                                    masterPack?.let { onTogglePackEnabled(it.packId, enabled) }
                                },
                                onNavigateToExportCenter = onNavigateToExportCenter
                            )
                        }
                    }
                    items(filteredPacks, key = { it.packId }) { pack ->
                        val packIcons = iconsByPack[pack.packId].orEmpty()
                        val packBindings = bindingsByPack[pack.packId].orEmpty()
                        val actualIconCount = if (packIcons.isNotEmpty()) packIcons.size else pack.iconCount
                        val actualMappingCount = if (packBindings.isNotEmpty()) packBindings.size else pack.mappingCount
                        val activeMappingCount = remember(packBindings) { packBindings.count { it.isActive } }
                        val diskBytes = packDiskBytes[pack.packId]
                        val sizeText = if (diskBytes != null) formatByteSize(diskBytes) else "计算中…"
                        PackGroupCard(
                            pack = pack,
                            iconCount = actualIconCount,
                            mappingCount = actualMappingCount,
                            activeMappingCount = activeMappingCount,
                            diskSizeText = sizeText,
                            previewIcons = packIcons.take(4),
                            onToggleEnabled = { enabled -> onTogglePackEnabled(pack.packId, enabled) },
                            onBrowseIcons = {
                                activePackFilterId = pack.packId
                                viewMode = ResourceViewMode.LIST
                            },
                            onExportZip = { onExportPackGroup(pack.packId) },
                            onDelete = { pendingDeletePack = pack }
                        )
                    }

                    if (ungroupedIcons.isNotEmpty() && searchQuery.isBlank()) {
                        item(key = "ungrouped_builtin_summary") {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "内置基础与原生重绘资源",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "共 ${ungroupedIcons.size} 枚本地基础/重绘图标",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    TextButton(
                                        onClick = {
                                            activePackFilterId = null
                                            viewMode = ResourceViewMode.LIST
                                        }
                                    ) {
                                        Text("查看全部资源")
                                    }
                                }
                            }
                        }
                    }

                    if (filteredPacks.isEmpty()) {
                        item(key = "empty_packs_hint") {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(20.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = if (packs.isEmpty()) "尚未导入外部图标包" else "未找到匹配的图标包",
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Text(
                                        text = "点击上方「导入图标包 (APK/ZIP)」后，系统会按导入文件名建立独立分组并完整保存图标与 appfilter/mapping 映射至本地。",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            ResourceViewMode.GRID -> {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 90.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(filteredIcons, key = { it.iconId }) { icon ->
                        val rules = rulesByIcon[icon.iconId].orEmpty()
                        val isSelected = selectedIds.contains(icon.iconId)
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .border(
                                    width = if (isSelected) 2.dp else 1.dp,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                    shape = RoundedCornerShape(14.dp)
                                )
                                .combinedClickable(
                                    onClick = {
                                        if (isMultiSelect) {
                                            selectedIds = if (isSelected) selectedIds - icon.iconId else selectedIds + icon.iconId
                                        } else {
                                            inspectingIconId = icon.iconId
                                        }
                                    },
                                    onLongClick = {
                                        selectedIds = if (isSelected) selectedIds - icon.iconId else selectedIds + icon.iconId
                                    }
                                )
                                .padding(8.dp)
                                .testTag("resource_grid_item_${icon.sanitizedResName}")
                        ) {
                            Box(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    AsyncImage(
                                        model = File(icon.thumbCacheKey),
                                        contentDescription = icon.displayName,
                                        modifier = Modifier.size(48.dp)
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = icon.sanitizedResName.removePrefix("ic_"),
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (isSelected) {
                                    Icon(
                                        Icons.Default.CheckCircle,
                                        contentDescription = "已选中",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp).align(Alignment.TopEnd)
                                    )
                                } else if (rules.isNotEmpty()) {
                                    Text(
                                        text = rules.size.toString(),
                                        style = TabularNumberStyle,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primary)
                                            .padding(horizontal = 5.dp, vertical = 1.dp)
                                            .align(Alignment.TopEnd)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            ResourceViewMode.LIST -> {
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(filteredIcons, key = { it.iconId }) { icon ->
                        val rules = rulesByIcon[icon.iconId].orEmpty()
                        val isSelected = selectedIds.contains(icon.iconId)
                        val firstPkg = rules.firstOrNull()?.componentInfo
                            ?.removePrefix("ComponentInfo{")?.substringBefore('/')
                        val matchedApp = firstPkg?.let { appsByPackage[it.lowercase()] }

                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    width = if (isSelected) 2.dp else 1.dp,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                    shape = RoundedCornerShape(14.dp)
                                )
                                .combinedClickable(
                                    onClick = {
                                        if (isMultiSelect) {
                                            selectedIds = if (isSelected) selectedIds - icon.iconId else selectedIds + icon.iconId
                                        } else {
                                            inspectingIconId = icon.iconId
                                        }
                                    },
                                    onLongClick = {
                                        selectedIds = if (isSelected) selectedIds - icon.iconId else selectedIds + icon.iconId
                                    }
                                )
                                .testTag("resource_list_item_${icon.sanitizedResName}")
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                AsyncImage(
                                    model = File(icon.thumbCacheKey),
                                    contentDescription = icon.displayName,
                                    modifier = Modifier
                                        .size(46.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                        .padding(4.dp)
                                )

                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(
                                            text = icon.displayName,
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        Text(
                                            text = icon.sanitizedResName,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    if (rules.isNotEmpty() && firstPkg != null) {
                                        val mappingSummary = buildString {
                                            if (matchedApp != null) append("${matchedApp.label} · ")
                                            append(firstPkg)
                                            if (rules.size > 1) append(" 等 ${rules.size} 条映射")
                                        }
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Icon(
                                                Icons.Default.Link,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Text(
                                                text = mappingSummary,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    } else {
                                        Text(
                                            text = "未映射包名（点击管理包名绑定）",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }

                                    if (icon.sourcePackName.isNotBlank()) {
                                        Text(
                                            text = "分组来源：${icon.sourcePackName}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                IconButton(
                                    onClick = { onGoToCropEditor(icon.iconId) },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(Icons.Default.Crop, contentDescription = "去裁剪与适配")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val targetIcon = inspectingIconId?.let { id -> icons.firstOrNull { it.iconId == id } }
    if (targetIcon != null) {
        ResourceMappingSheet(
            icon = targetIcon,
            boundRules = rulesByIcon[targetIcon.iconId].orEmpty(),
            apps = apps,
            onRenameAsset = onRenameAsset,
            onAddPackageMapping = onAddPackageMapping,
            onBindApp = onBindApp,
            onRemoveRule = onRemoveRule,
            onGoToCropEditor = onGoToCropEditor,
            onDismiss = { inspectingIconId = null }
        )
    }

    val deletePack = pendingDeletePack
    if (deletePack != null) {
        AlertDialog(
            onDismissRequest = { pendingDeletePack = null },
            title = { Text("确认删除图标包分组？") },
            text = {
                Text("将删除「${deletePack.displayName}」及其本地提取的图标文件和映射规则（共 ${deletePack.iconCount} 个图标），此操作可通过顶部撤销恢复规则但本地文件将移除。")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (activePackFilterId == deletePack.packId) {
                            activePackFilterId = null
                        }
                        onDeletePackGroup(deletePack.packId)
                        pendingDeletePack = null
                    }
                ) {
                    Text("确认删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeletePack = null }) { Text("取消") }
            }
        )
    }

    val clusters = activeDuplicateClusters
    if (clusters != null) {
        val closeDuplicatesDialog: () -> Unit = {
            if (onScanDuplicatesAsync != null) onDismissDuplicates?.invoke()
            else localDuplicateClusters = null
        }
        AlertDialog(
            onDismissRequest = closeDuplicatesDialog,
            title = { Text("智能去重扫描结果（精确与视觉相似）") },
            text = {
                if (clusters.isEmpty()) {
                    Text("太棒了！当前图标库中未检测到重复或高相似度图标。")
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "检测到 ${clusters.size} 组重复/相似图标（共 ${clusters.sumOf { it.duplicates.size }} 个冗余副本），保留最高分辨率副本并自动迁移所有包名映射：",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        clusters.take(5).forEach { cluster ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                    AsyncImage(
                                        model = File(cluster.primaryIcon.thumbCacheKey),
                                        contentDescription = null,
                                        modifier = Modifier.size(34.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Column {
                                        Text(cluster.primaryIcon.sanitizedResName, style = MaterialTheme.typography.labelLarge)
                                        Text(
                                            "${cluster.matchType} · +${cluster.duplicates.size} 冗余",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                TextButton(onClick = {
                                    onMergeDuplicateCluster(cluster)
                                    if (onScanDuplicatesAsync == null) {
                                        localDuplicateClusters = onFindDuplicates()
                                    }
                                }) {
                                    Text("合并")
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                if (clusters.isNotEmpty()) {
                    TextButton(onClick = {
                        onMergeAllDuplicates()
                        closeDuplicatesDialog()
                    }) {
                        Text("一键全部合并", fontWeight = FontWeight.Bold)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = closeDuplicatesDialog) { Text("关闭") }
            }
        )
    }
}

@Composable
private fun PackGroupCard(
    pack: IconPackEntity,
    iconCount: Int,
    mappingCount: Int,
    activeMappingCount: Int,
    diskSizeText: String,
    previewIcons: List<IconAssetEntity>,
    onToggleEnabled: (Boolean) -> Unit,
    onBrowseIcons: () -> Unit,
    onExportZip: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
            .testTag("pack_group_card_${pack.packId}")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = pack.displayName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Text(
                            text = pack.sourceType,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.secondaryContainer)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Text(
                        text = "$iconCount 枚图标 · $mappingCount 条包名映射（$activeMappingCount 条当前生效）· 本地占用 $diskSizeText",
                        style = TabularNumberStyle,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = if (pack.isEnabled) "状态：已启用 · 其图标与规则出现在勾选列表" else "状态：已停用 · 暂不出现在候选列表",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (pack.isEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                    )
                }
                Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(start = 8.dp)) {
                    Switch(
                        checked = pack.isEnabled,
                        onCheckedChange = onToggleEnabled,
                        modifier = Modifier.testTag("pack_switch_${pack.packId}")
                    )
                }
            }

            if (previewIcons.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    previewIcons.forEach { icon ->
                        AsyncImage(
                            model = File(icon.thumbCacheKey),
                            contentDescription = icon.displayName,
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .padding(4.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onBrowseIcons,
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("pack_browse_btn_${pack.packId}")
                ) {
                    Text("查看资源", maxLines = 1)
                }
                Button(
                    onClick = onExportZip,
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("pack_export_btn_${pack.packId}")
                ) {
                    Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("导出 ZIP", maxLines = 1)
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("pack_delete_btn_${pack.packId}")
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = "删除图标包分组",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}


private fun formatByteSize(bytes: Long): String {
    return when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "${bytes / 1024L} KB"
        else -> "%.1f MB".format(bytes / (1024f * 1024f))
    }
}

@Composable
private fun ConsolidatedMasterPackCard(
    summary: ConsolidatedPackSummary?,
    masterPack: IconPackEntity?,
    currentIconCount: Int,
    currentActiveRuleCount: Int,
    currentCandidateRuleCount: Int,
    packCount: Int,
    isBusy: Boolean,
    onConsolidateNow: () -> Unit,
    onSaveZip: (File) -> Unit,
    onShareZip: (File) -> Unit,
    onClear: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onNavigateToExportCenter: () -> Unit
) {
    val zipFile = summary?.zipFilePath?.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.exists() }
    var showClearDialog by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f), RoundedCornerShape(18.dp))
            .testTag("consolidated_master_pack_card")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "汇总完整包（去重整理）",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (masterPack != null) {
                            Text(
                                text = if (masterPack.isEnabled) "已启用 · 汇总规则与图标出现在勾选列表" else "已停用 · 暂不出现在候选列表",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (masterPack.isEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (summary != null || masterPack != null) {
                        IconButton(
                            onClick = { showClearDialog = true },
                            modifier = Modifier
                                .size(36.dp)
                                .testTag("clear_consolidated_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = "清空汇总完整包",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    if (masterPack != null) {
                        Switch(
                            checked = masterPack.isEnabled,
                            onCheckedChange = onToggleEnabled,
                            modifier = Modifier.testTag("consolidated_master_switch")
                        )
                    }
                    Text(
                        text = if (zipFile != null || masterPack != null) "已自动生成" else "待整理",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (zipFile != null || masterPack != null) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (zipFile != null || masterPack != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer)
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            if (summary != null) {
                Text(
                    text = "已合并 ${summary.sourcePackCount} 套来源包：保留 ${summary.finalIconCount} 枚唯一图标（清理 ${summary.duplicateIconsRemoved} 个重复），整理 ${summary.finalActiveRuleCount} 条生效规则与 ${summary.finalCandidateRuleCount} 条候选（去除 ${summary.duplicateRulesRemoved} 条冗余规则）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (zipFile != null) {
                    Text(
                        text = "汇总包文件：${summary.zipFileName} · ${formatByteSize(summary.zipSizeBytes)}（含 appfilter.xml / mapping.json / icons/）",
                        style = TabularNumberStyle,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            } else {
                Text(
                    text = "当前工程共有 $packCount 组来源包、$currentIconCount 枚图标、$currentActiveRuleCount 条生效规则（$currentCandidateRuleCount 条候选）。点击下方按钮用 8 线程自动去重整理并生成完整汇总包。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onConsolidateNow,
                    enabled = !isBusy,
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("consolidate_now_button")
                ) {
                    if (isBusy) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                        Spacer(Modifier.width(6.dp))
                        Text("整理中…", maxLines = 1)
                    } else {
                        Icon(Icons.Default.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (zipFile != null) "8线程重新整理" else "整理并生成汇总包", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                OutlinedButton(
                    onClick = onNavigateToExportCenter,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("consolidated_to_export_center_button")
                ) {
                    Text("打包 APK", maxLines = 1)
                }
            }

            if (zipFile != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { onSaveZip(zipFile) },
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("save_consolidated_zip_button")
                    ) {
                        Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("保存汇总 ZIP", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { onShareZip(zipFile) },
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("share_consolidated_zip_button")
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("分享汇总 ZIP", maxLines = 1)
                    }
                }
            }
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("清空汇总完整包") },
            text = { Text("确定要清空当前的汇总完整包吗？将清除已整理的汇总包缓存与实体数据，已导入的各个图标分组资源包不受任何影响。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onClear()
                        showClearDialog = false
                    }
                ) {
                    Text("确定清空", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text("取消")
                }
            }
        )
    }
}

@Composable
private fun ResourceStatPill(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(value, style = TabularMetricLargeStyle, color = MaterialTheme.colorScheme.primary)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
