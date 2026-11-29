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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import com.example.data.model.CraftRecipe
import com.example.engine.SmartMatcherEngine
import com.example.ui.components.CraftRenderedIcon
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickBindBottomSheet(
    app: AppEntryEntity,
    icons: List<IconAssetEntity>,
    bindings: List<BindingRuleEntity>,
    candidateRules: List<BindingRuleEntity> = emptyList(),
    activeRule: BindingRuleEntity? = null,
    globalRecipe: CraftRecipe,
    onBindIcon: (IconAssetEntity, Boolean) -> Unit,
    onActivateCandidate: (IconAssetEntity, BindingRuleEntity?, Boolean) -> Unit,
    onRedrawNative: () -> Unit,
    onAddCustomRule: (iconId: String, componentInfo: String, isCalendar: Boolean) -> Unit,
    onRemoveRule: (ruleId: String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var searchQuery by remember { mutableStateOf("") }
    var extraComponent by remember { mutableStateOf("") }
    var isCalendarRule by remember {
        mutableStateOf(app.label.contains("日历") || app.packageName.contains("calendar", true))
    }

    val iconMap = remember(icons) { icons.associateBy { it.iconId } }
    val currentRule = activeRule ?: remember(bindings, app) {
        bindings.firstOrNull { it.componentInfo == app.componentInfo && it.isActive }
            ?: bindings.firstOrNull {
                it.packageName.equals(app.packageName, ignoreCase = true) && it.isActive
            }
    }
    val currentIcon = remember(currentRule, iconMap) {
        currentRule?.let { iconMap[it.iconId] }
    }

    val candidateItems = remember(candidateRules, iconMap) {
        candidateRules.mapNotNull { rule ->
            val icon = iconMap[rule.iconId] ?: return@mapNotNull null
            rule to icon
        }.sortedWith(
            compareByDescending<Pair<BindingRuleEntity, IconAssetEntity>> { it.first.isActive }
                .thenByDescending { resolveSourcePackLabel(it.first.sourcePackName, it.second) == "汇总完整包" }
                .thenByDescending { it.first.matchConfidence }
        )
    }

    val distinctCandidateSources = remember(candidateItems) {
        candidateItems.map { (rule, icon) ->
            resolveSourcePackLabel(rule.sourcePackName, icon)
        }.distinct()
    }
    var selectedSourceFilter by remember(app.appId) { mutableStateOf<String?>(null) }
    val visibleCandidateItems = remember(candidateItems, selectedSourceFilter) {
        if (selectedSourceFilter == null) candidateItems
        else candidateItems.filter { (rule, icon) ->
            resolveSourcePackLabel(rule.sourcePackName, icon) == selectedSourceFilter
        }
    }

    val relatedRules = remember(bindings, currentIcon, app) {
        val iconId = currentIcon?.iconId
        if (iconId != null) bindings.filter { it.iconId == iconId }
        else bindings.filter {
            it.componentInfo == app.componentInfo ||
                it.packageName.equals(app.packageName, ignoreCase = true)
        }
    }

    val recommendations = remember(app, icons) {
        SmartMatcherEngine.recommendTopIcons(app, icons, limit = 6)
    }

    val filteredIcons = remember(icons, searchQuery) {
        if (searchQuery.isBlank()) icons
        else {
            val q = searchQuery.trim().lowercase()
            icons.filter {
                it.displayName.lowercase().contains(q) ||
                    it.sanitizedResName.lowercase().contains(q) ||
                    it.sourcePackName.lowercase().contains(q)
            }
        }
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
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // App header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    if (currentIcon != null) {
                        CraftRenderedIcon(
                            originalFilePath = currentIcon.originalFilePath,
                            recipe = globalRecipe,
                            sizePx = 128,
                            contentDescription = app.label,
                            modifier = Modifier.size(48.dp)
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = app.label.take(1),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            text = app.label,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = app.componentInfo,
                            style = MaterialTheme.typography.bodySmall,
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

            // Native redraw primary CTA
            Button(
                onClick = {
                    onRedrawNative()
                    onDismiss()
                },
                enabled = app.isInstalled,
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .testTag("quick_bind_redraw_button")
            ) {
                Icon(Icons.Default.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    if (app.isInstalled) "提取原生图标并套用全局风格重绘"
                    else "未安装应用（未来清单）无法提取原生图标"
                )
            }

            // Package-mapped candidates from imported icon packs
            if (candidateItems.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "包名映射候选列表 (${candidateItems.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.testTag("quick_bind_candidates_header")
                    )
                    if (distinctCandidateSources.size >= 2 || candidateItems.size > 3) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(vertical = 2.dp)
                        ) {
                            item(key = "all_sources") {
                                FilterChip(
                                    selected = selectedSourceFilter == null,
                                    onClick = { selectedSourceFilter = null },
                                    label = { Text("全部来源 (${candidateItems.size})") },
                                    modifier = Modifier.testTag("candidate_filter_all")
                                )
                            }
                            items(distinctCandidateSources, key = { it }) { srcName ->
                                val count = candidateItems.count { (r, ic) ->
                                    resolveSourcePackLabel(r.sourcePackName, ic) == srcName
                                }
                                FilterChip(
                                    selected = selectedSourceFilter == srcName,
                                    onClick = {
                                        selectedSourceFilter = if (selectedSourceFilter == srcName) null else srcName
                                    },
                                    label = { Text("$srcName ($count)") },
                                    modifier = Modifier.testTag("candidate_filter_$srcName")
                                )
                            }
                        }
                    }
                    visibleCandidateItems.forEach { (rule, icon) ->
                        val isActiveCandidate = rule.ruleId == currentRule?.ruleId ||
                            (rule.isActive && currentIcon?.iconId == icon.iconId)
                        val sourceLabel = resolveSourcePackLabel(rule.sourcePackName, icon)
                        val matchMode = if (rule.componentInfo == app.componentInfo) "组件精确匹配" else "同包名候选"
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isActiveCandidate) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    width = if (isActiveCandidate) 1.5.dp else 1.dp,
                                    color = if (isActiveCandidate) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                    shape = RoundedCornerShape(14.dp)
                                )
                                .clickable {
                                    onActivateCandidate(icon, rule, isCalendarRule)
                                    onDismiss()
                                }
                                .minimumInteractiveComponentSize()
                                .testTag("quick_bind_candidate_${icon.iconId}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                AsyncImage(
                                    model = File(icon.thumbCacheKey),
                                    contentDescription = icon.displayName,
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(MaterialTheme.colorScheme.surface)
                                        .padding(4.dp)
                                )
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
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
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        SourcePackTagBadge(
                                            text = "来源：$sourceLabel",
                                            highlighted = isActiveCandidate,
                                            modifier = Modifier
                                                .weight(1f, fill = false)
                                                .testTag("candidate_source_tag_${icon.iconId}")
                                        )
                                        Text(
                                            text = matchMode,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (isActiveCandidate) {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.72f))
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                if (isActiveCandidate) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(MaterialTheme.colorScheme.primary)
                                            .padding(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.CheckCircle,
                                            contentDescription = "当前生效",
                                            tint = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = "当前生效",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onPrimary
                                        )
                                    }
                                } else {
                                    Text(
                                        text = "启用",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(MaterialTheme.colorScheme.surface)
                                            .padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Smart recommendations
            if (recommendations.isNotEmpty()) {
                Text(
                    text = "智能推荐前 ${recommendations.size} 项",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(vertical = 2.dp)
                ) {
                    items(recommendations, key = { it.icon.iconId }) { rec ->
                        val isCurrent = currentIcon?.iconId == rec.icon.iconId
                        val recSource = resolveSourcePackLabel("", rec.icon)
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isCurrent) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .width(106.dp)
                                .border(
                                    width = if (isCurrent) 1.5.dp else 1.dp,
                                    color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                    shape = RoundedCornerShape(14.dp)
                                )
                                .clickable {
                                    onBindIcon(rec.icon, isCalendarRule)
                                    onDismiss()
                                }
                                .testTag("quick_bind_rec_${rec.icon.sanitizedResName}")
                        ) {
                            Column(
                                modifier = Modifier.padding(8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                AsyncImage(
                                    model = File(rec.icon.thumbCacheKey),
                                    contentDescription = rec.icon.displayName,
                                    modifier = Modifier.size(44.dp)
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = rec.icon.displayName,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = recSource,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.75f))
                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                                Text(
                                    text = "${(rec.score * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }

            // Search all icons
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                placeholder = { Text("搜索图标名或来源图标包…") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("quick_bind_search_input")
            )

            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 84.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 120.dp, max = 230.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(filteredIcons.take(48), key = { it.iconId }) { icon ->
                    val bound = currentIcon?.iconId == icon.iconId
                    val iconSource = resolveSourcePackLabel("", icon)
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (bound) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant)
                            .border(
                                1.dp,
                                if (bound) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                RoundedCornerShape(12.dp)
                            )
                            .clickable {
                                onBindIcon(icon, isCalendarRule)
                                onDismiss()
                            }
                            .minimumInteractiveComponentSize()
                            .padding(6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            AsyncImage(
                                model = File(icon.thumbCacheKey),
                                contentDescription = icon.displayName,
                                modifier = Modifier.size(38.dp)
                            )
                            Text(
                                text = icon.sanitizedResName.removePrefix("ic_"),
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = iconSource,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.72f))
                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                        if (bound) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = "当前已绑定",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .size(16.dp)
                                    .align(Alignment.TopEnd)
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Multi-rule management
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = isCalendarRule,
                    onCheckedChange = { isCalendarRule = it }
                )
                Text("标记为 31 天动态日历规则", style = MaterialTheme.typography.bodyMedium)
            }

            if (relatedRules.isNotEmpty()) {
                Text("当前关联规则 (${relatedRules.size})", style = MaterialTheme.typography.labelLarge)
                relatedRules.forEach { rule ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = rule.componentInfo,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (rule.sourcePackName.isNotBlank()) {
                                Text(
                                    text = "来源: ${rule.sourcePackName}" + if (rule.isActive) " · 当前生效" else " · 候选未激活",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        IconButton(onClick = { onRemoveRule(rule.ruleId) }) {
                            Icon(
                                Icons.Default.DeleteOutline,
                                contentDescription = "移除规则",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }

            if (currentIcon != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = extraComponent,
                        onValueChange = { extraComponent = it },
                        placeholder = { Text("追加组件规则（包名/启动类）") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = {
                            if (extraComponent.isNotBlank()) {
                                onAddCustomRule(currentIcon.iconId, extraComponent, isCalendarRule)
                                extraComponent = ""
                            }
                        },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Text("追加")
                    }
                }
            }
        }
    }
}

private fun resolveSourcePackLabel(ruleSourceName: String, icon: IconAssetEntity): String {
    if (icon.packId?.startsWith("consolidated_master") == true || icon.origin == "CONSOLIDATED" || ruleSourceName.contains("汇总") || icon.sourcePackName.contains("汇总")) {
        return "汇总完整包"
    }
    val explicit = ruleSourceName.ifBlank { icon.sourcePackName }.trim()
    if (explicit.isNotBlank()) return explicit
    return when (icon.origin) {
        "NATIVE_REDRAW" -> "原生图标重绘"
        "PRESET" -> "内置默认库"
        else -> "手动绑定/本地库"
    }
}

@Composable
private fun SourcePackTagBadge(
    text: String,
    highlighted: Boolean,
    modifier: Modifier = Modifier
) {
    val isMasterPack = text.contains("汇总完整包")
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(
                when {
                    isMasterPack -> MaterialTheme.colorScheme.primaryContainer
                    highlighted -> MaterialTheme.colorScheme.secondaryContainer
                    else -> MaterialTheme.colorScheme.surfaceVariant
                }
            )
            .padding(horizontal = 7.dp, vertical = 3.dp)
    ) {
        Icon(
            imageVector = if (isMasterPack) Icons.Default.AutoAwesome else Icons.Default.FolderZip,
            contentDescription = null,
            tint = if (isMasterPack) MaterialTheme.colorScheme.primary else if (highlighted) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(12.dp)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (isMasterPack) androidx.compose.ui.text.font.FontWeight.SemiBold else androidx.compose.ui.text.font.FontWeight.Normal,
            color = if (isMasterPack) MaterialTheme.colorScheme.primary else if (highlighted) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
