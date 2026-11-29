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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import coil.compose.AsyncImage
import com.example.data.local.BindingRuleEntity
import com.example.data.local.IconAssetEntity
import com.example.data.model.CraftRecipe
import com.example.ui.DuplicateCluster
import com.example.ui.WorkerProgressState
import com.example.ui.theme.TabularNumberStyle
import java.io.File

enum class IconFilterTab(val label: String) {
    ALL("全部"),
    BOUND("已绑定"),
    UNBOUND("未绑定"),
    OVERRIDDEN("已微调"),
    NATIVE_REDRAW("原生重绘")
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun IconsScreen(
    icons: List<IconAssetEntity>,
    bindings: List<BindingRuleEntity>,
    globalRecipe: CraftRecipe,
    importState: WorkerProgressState,
    onPickImportFile: () -> Unit,
    onFindDuplicates: () -> List<DuplicateCluster>,
    duplicateClusters: List<DuplicateCluster>? = null,
    isScanningDuplicates: Boolean = false,
    onScanDuplicatesAsync: (() -> Unit)? = null,
    onDismissDuplicates: (() -> Unit)? = null,
    onMergeDuplicateCluster: (DuplicateCluster) -> Unit,
    onMergeAllDuplicates: () -> Unit,
    onEditSingleIcon: (String) -> Unit,
    onBatchApplyOverride: (List<String>, CraftRecipe) -> Unit,
    onBatchResetGlobal: (List<String>) -> Unit,
    onBatchUnbind: (List<String>) -> Unit,
    onBatchDelete: (List<String>) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var filterTab by remember { mutableStateOf(IconFilterTab.ALL) }
    var selectedIds by remember { mutableStateOf(setOf<String>()) }
    var localDuplicateClusters by remember { mutableStateOf<List<DuplicateCluster>?>(null) }
    val activeDuplicateClusters = if (onScanDuplicatesAsync != null) duplicateClusters else localDuplicateClusters

    val bindCountByIcon = remember(bindings) {
        bindings.groupingBy { it.iconId }.eachCount()
    }

    val filteredIcons = remember(icons, searchQuery, filterTab, bindCountByIcon) {
        icons.filter { icon ->
            val count = bindCountByIcon[icon.iconId] ?: 0
            val matchesTab = when (filterTab) {
                IconFilterTab.ALL -> true
                IconFilterTab.BOUND -> count > 0
                IconFilterTab.UNBOUND -> count == 0
                IconFilterTab.OVERRIDDEN -> icon.hasCustomOverride
                IconFilterTab.NATIVE_REDRAW -> icon.origin == "NATIVE_REDRAW"
            }
            val q = searchQuery.trim().lowercase()
            val matchesQuery = q.isEmpty() ||
                icon.displayName.lowercase().contains(q) ||
                icon.sanitizedResName.lowercase().contains(q)
            matchesTab && matchesQuery
        }
    }

    val isMultiSelect = selectedIds.isNotEmpty()

    Column(modifier = Modifier.fillMaxSize()) {
        // Import progress banner if active
        if (importState.isRunning) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(importState.message, style = MaterialTheme.typography.labelLarge)
                    LinearProgressIndicator(
                        progress = { importState.progress / 100f },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // Batch Multi-select Toolbar or Standard Import Toolbar
        if (isMultiSelect) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "已选 ${selectedIds.size} 个图标",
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
                                label = { Text("解绑") }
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
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onPickImportFile,
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("import_icons_button")
                ) {
                    Icon(Icons.Default.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("导入 APK/ZIP/PNG/SVG")
                }
                AssistChip(
                    onClick = {
                        if (onScanDuplicatesAsync != null) onScanDuplicatesAsync()
                        else localDuplicateClusters = onFindDuplicates()
                    },
                    enabled = !isScanningDuplicates,
                    leadingIcon = {
                        if (isScanningDuplicates) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.CleaningServices, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                    },
                    label = { Text(if (isScanningDuplicates) "扫描中…" else "智能去重") },
                    modifier = Modifier.testTag("deduplicate_button")
                )
            }
        }

        // Search & filters
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            placeholder = { Text("搜索图标库（长按图标可多选批处理）…") },
            trailingIcon = {
                Text(
                    text = "${filteredIcons.size}/${icons.size}",
                    style = TabularNumberStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(end = 10.dp)
                )
            },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .testTag("icons_search_input")
        )

        Spacer(Modifier.height(8.dp))

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(IconFilterTab.entries) { tab ->
                FilterChip(
                    selected = filterTab == tab,
                    onClick = { filterTab = tab },
                    label = { Text(tab.label) }
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 86.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(filteredIcons, key = { it.iconId }) { icon ->
                val bindCount = bindCountByIcon[icon.iconId] ?: 0
                val isSelected = selectedIds.contains(icon.iconId)
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .aspectRatio(0.86f)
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
                                    onEditSingleIcon(icon.iconId)
                                }
                            },
                            onLongClick = {
                                selectedIds = if (isSelected) selectedIds - icon.iconId else selectedIds + icon.iconId
                            }
                        )
                        .testTag("icon_tile_${icon.sanitizedResName}")
                ) {
                    Box(modifier = Modifier.fillMaxSize().padding(8.dp)) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            AsyncImage(
                                model = File(icon.thumbCacheKey),
                                contentDescription = icon.displayName,
                                modifier = Modifier.size(48.dp)
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = icon.sanitizedResName.removePrefix("ic_"),
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        // Custom override indicator dot (top-left)
                        if (icon.hasCustomOverride) {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.tertiary)
                                    .align(Alignment.TopStart)
                            )
                        }

                        // Binding count badge or selection checkmark (top-right)
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = "已选中",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .size(18.dp)
                                    .align(Alignment.TopEnd)
                            )
                        } else if (bindCount > 0) {
                            Text(
                                text = bindCount.toString(),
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
                            "检测到 ${clusters.size} 组重复/相似图标（共 ${clusters.sumOf { it.duplicates.size }} 个冗余副本），保留最高分辨率副本并自动迁移所有绑定规则：",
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
