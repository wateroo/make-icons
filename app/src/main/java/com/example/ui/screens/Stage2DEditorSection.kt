package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.local.IconAssetEntity
import com.example.data.model.BackgroundStyleMode
import com.example.data.model.CraftPresets
import com.example.data.model.CraftRecipe
import com.example.data.model.IconShapeType
import com.example.ui.components.CraftRenderedIcon
import com.example.ui.theme.TabularNumberStyle
import java.io.File
import kotlin.math.abs

private enum class CompareMode { NONE, SPLIT_WIPE, SIDE_BY_SIDE }

@Composable
fun Stage2DEditorSection(
    icons: List<IconAssetEntity>,
    editingIconId: String?,
    effectiveRecipe: CraftRecipe,
    showSafeGuides: Boolean,
    onPickImportFile: () -> Unit,
    onSelectEditingIcon: (String?) -> Unit,
    onResetEditingIcon: () -> Unit,
    onAutoTrimIcon: (String) -> Unit,
    onBakeCropToIcon: (String, CraftRecipe) -> Unit,
    onToggleSafeGuides: (Boolean) -> Unit,
    onUpdateRecipe: (CraftRecipe, Boolean) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    // Prioritize imported icons in selector strip for quick cropping/scaling
    val sortedIcons = remember(icons) {
        icons.sortedBy {
            when (it.origin) {
                "IMPORTED" -> 0
                "NATIVE_REDRAW" -> 1
                else -> 2
            }
        }
    }
    val previewIcon = remember(sortedIcons, editingIconId) {
        sortedIcons.firstOrNull { it.iconId == editingIconId } ?: sortedIcons.firstOrNull()
    }
    var isDraggingTouchpad by remember { mutableStateOf(false) }
    var compareMode by remember { mutableStateOf(CompareMode.NONE) }
    var splitFraction by remember { mutableStateOf(0.5f) }
    var snappedCenterFlag by remember { mutableStateOf(true) }

    val colorSwatches = remember {
        listOf(
            0xFFFFFFFFL, 0xFFFAF7F2L, 0xFF181C24L, 0xFF2563EBL,
            0xFF0EA5E9L, 0xFF10B981L, 0xFFF59E0BL, 0xFFEC4899L
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Scope badge: Global vs Single-Icon Override
        Surface(
            color = if (editingIconId == null) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.tertiaryContainer,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (editingIconId == null) "当前编辑：全局适配配方"
                        else "当前编辑：单图裁剪与适配（${previewIcon?.displayName ?: ""}）",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (editingIconId == null) "调整将同步至所有未单独覆盖的图标；点选下方图标可单独裁剪"
                        else "可对该导入图标单独裁剪边缘、缩放比例并适配任意外框形状",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (editingIconId != null) {
                    Row {
                        TextButton(onClick = onResetEditingIcon) {
                            Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("重置")
                        }
                        TextButton(onClick = { onSelectEditingIcon(null) }) {
                            Text("全局")
                        }
                    }
                }
            }
        }

        // Imported Icon Selector Strip
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("选择要裁剪/适配的图标", style = MaterialTheme.typography.labelLarge)
            AssistChip(
                onClick = onPickImportFile,
                leadingIcon = { Icon(Icons.Default.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("导入图标") },
                modifier = Modifier.testTag("editor_import_icon_chip")
            )
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                FilterChip(
                    selected = editingIconId == null,
                    onClick = { onSelectEditingIcon(null) },
                    label = { Text("全局配方") }
                )
            }
            items(sortedIcons.take(24), key = { it.iconId }) { ic ->
                val tagText = when (ic.origin) {
                    "IMPORTED" -> "已导入·"
                    "NATIVE_REDRAW" -> "重绘·"
                    else -> ""
                }
                FilterChip(
                    selected = editingIconId == ic.iconId,
                    onClick = { onSelectEditingIcon(ic.iconId) },
                    leadingIcon = {
                        AsyncImage(
                            model = File(ic.thumbCacheKey),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    label = { Text("$tagText${ic.displayName}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.testTag("editor_select_icon_${ic.sanitizedResName}")
                )
            }
        }

        // Anti-Occlusion 2D Stage + Corner 2x Loupe Magnifier
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(20.dp))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp)
                    .padding(12.dp)
            ) {
                Row(
                    modifier = Modifier.align(Alignment.TopEnd),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IconButton(onClick = { onToggleSafeGuides(!showSafeGuides) }) {
                        Icon(
                            Icons.Default.GridOn,
                            contentDescription = "自适应安全圈参考线",
                            tint = if (showSafeGuides) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = {
                            compareMode = when (compareMode) {
                                CompareMode.NONE -> CompareMode.SIDE_BY_SIDE
                                CompareMode.SIDE_BY_SIDE -> CompareMode.SPLIT_WIPE
                                CompareMode.SPLIT_WIPE -> CompareMode.NONE
                            }
                        }
                    ) {
                        Icon(
                            Icons.Default.Compare,
                            contentDescription = "对比模式",
                            tint = if (compareMode != CompareMode.NONE) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Box(modifier = Modifier.align(Alignment.Center)) {
                    when (compareMode) {
                        CompareMode.NONE -> {
                            CraftRenderedIcon(
                                originalFilePath = previewIcon?.originalFilePath,
                                recipe = effectiveRecipe,
                                sizePx = 288,
                                showSafeGuides = showSafeGuides,
                                contentDescription = "自适应裁剪精调画布",
                                modifier = Modifier.size(164.dp)
                            )
                        }
                        CompareMode.SIDE_BY_SIDE -> {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(18.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    if (previewIcon != null) {
                                        AsyncImage(
                                            model = File(previewIcon.originalFilePath),
                                            contentDescription = "原图",
                                            modifier = Modifier.size(116.dp)
                                        )
                                    }
                                    Text("原始导入图", style = MaterialTheme.typography.labelSmall)
                                }
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    CraftRenderedIcon(
                                        originalFilePath = previewIcon?.originalFilePath,
                                        recipe = effectiveRecipe,
                                        sizePx = 240,
                                        showSafeGuides = showSafeGuides,
                                        contentDescription = "适配后",
                                        modifier = Modifier.size(116.dp)
                                    )
                                    Text("自适应适配后", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                        CompareMode.SPLIT_WIPE -> {
                            Box(modifier = Modifier.size(164.dp)) {
                                if (previewIcon != null) {
                                    AsyncImage(
                                        model = File(previewIcon.originalFilePath),
                                        contentDescription = "原图底",
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(splitFraction)
                                        .height(164.dp)
                                        .clipToBounds()
                                ) {
                                    CraftRenderedIcon(
                                        originalFilePath = previewIcon?.originalFilePath,
                                        recipe = effectiveRecipe,
                                        sizePx = 288,
                                        showSafeGuides = showSafeGuides,
                                        contentDescription = "分屏对比",
                                        modifier = Modifier.size(164.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                if (isDraggingTouchpad) {
                    Surface(
                        shape = CircleShape,
                        shadowElevation = 6.dp,
                        modifier = Modifier
                            .size(86.dp)
                            .align(Alignment.TopStart)
                            .border(2.dp, MaterialTheme.colorScheme.primary, CircleShape)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surface)
                                .graphicsLayer(scaleX = 1.9f, scaleY = 1.9f),
                            contentAlignment = Alignment.Center
                        ) {
                            CraftRenderedIcon(
                                originalFilePath = previewIcon?.originalFilePath,
                                recipe = effectiveRecipe,
                                sizePx = 192,
                                showSafeGuides = true,
                                contentDescription = "二倍放大镜",
                                modifier = Modifier.size(80.dp)
                            )
                        }
                    }
                }

                Text(
                    text = "裁剪:${(effectiveRecipe.cropZoom * 100).toInt()}%  缩放:${(effectiveRecipe.foregroundScale * 100).toInt()}%  偏移:(${(effectiveRecipe.offsetX * 100).toInt()}%,${(effectiveRecipe.offsetY * 100).toInt()}%)",
                    style = TabularNumberStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.BottomStart)
                )
            }
        }

        if (compareMode == CompareMode.SPLIT_WIPE) {
            Slider(
                value = splitFraction,
                onValueChange = { splitFraction = it },
                valueRange = 0.05f..0.95f
            )
        }

        // Crop & Scale Quick Actions for Adaptive Shapes
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("自适应裁剪与缩放", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)

                RecipeSlider(
                    label = "裁剪放大（裁除多余外框/边距）",
                    value = effectiveRecipe.cropZoom,
                    range = 1.0f..2.2f,
                    readout = "${(effectiveRecipe.cropZoom * 100).toInt()}%"
                ) {
                    onUpdateRecipe(effectiveRecipe.copy(cropZoom = it, presetName = "自定义"), false)
                }

                RecipeSlider(
                    label = "前景缩放（自适应安全区占比）",
                    value = effectiveRecipe.foregroundScale,
                    range = 0.45f..1.25f,
                    readout = "${(effectiveRecipe.foregroundScale * 100).toInt()}%"
                ) {
                    onUpdateRecipe(effectiveRecipe.copy(foregroundScale = it, presetName = "自定义"), false)
                }

                if (previewIcon != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onAutoTrimIcon(previewIcon.iconId) },
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("auto_trim_icon_button")
                        ) {
                            Icon(Icons.Default.ContentCut, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("自动裁留白")
                        }
                        Button(
                            onClick = { onBakeCropToIcon(previewIcon.iconId, effectiveRecipe) },
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("bake_crop_button")
                        ) {
                            Icon(Icons.Default.Crop, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("固化裁剪")
                        }
                    }
                }
            }
        }

        // Anti-occlusion Relative Touchpad + 1px Nudge D-Pad
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(92.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
                        .pointerInput(effectiveRecipe) {
                            detectDragGestures(
                                onDragStart = { isDraggingTouchpad = true },
                                onDragEnd = { isDraggingTouchpad = false },
                                onDragCancel = { isDraggingTouchpad = false },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    var nx = (effectiveRecipe.offsetX + dragAmount.x / 500f).coerceIn(-0.3f, 0.3f)
                                    var ny = (effectiveRecipe.offsetY + dragAmount.y / 500f).coerceIn(-0.3f, 0.3f)
                                    val nearCenter = abs(nx) < 0.015f && abs(ny) < 0.015f
                                    if (nearCenter) {
                                        nx = 0f
                                        ny = 0f
                                        if (!snappedCenterFlag) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            snappedCenterFlag = true
                                        }
                                    } else {
                                        snappedCenterFlag = false
                                    }
                                    onUpdateRecipe(effectiveRecipe.copy(offsetX = nx, offsetY = ny), false)
                                }
                            )
                        }
                        .testTag("anti_occlusion_touchpad"),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.Default.TouchApp,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            "防遮挡相对触控区（拖动对齐）",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    IconButton(
                        onClick = {
                            onUpdateRecipe(
                                effectiveRecipe.copy(offsetY = (effectiveRecipe.offsetY - 0.01f).coerceIn(-0.3f, 0.3f)),
                                true
                            )
                        },
                        modifier = Modifier.size(36.dp)
                    ) { Icon(Icons.Default.KeyboardArrowUp, contentDescription = "上移") }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = {
                                onUpdateRecipe(
                                    effectiveRecipe.copy(offsetX = (effectiveRecipe.offsetX - 0.01f).coerceIn(-0.3f, 0.3f)),
                                    true
                                )
                            },
                            modifier = Modifier.size(36.dp)
                        ) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "左移") }
                        IconButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onUpdateRecipe(effectiveRecipe.copy(offsetX = 0f, offsetY = 0f), true)
                            },
                            modifier = Modifier.size(36.dp)
                        ) { Icon(Icons.Default.CenterFocusStrong, contentDescription = "归中", tint = MaterialTheme.colorScheme.primary) }
                        IconButton(
                            onClick = {
                                onUpdateRecipe(
                                    effectiveRecipe.copy(offsetX = (effectiveRecipe.offsetX + 0.01f).coerceIn(-0.3f, 0.3f)),
                                    true
                                )
                            },
                            modifier = Modifier.size(36.dp)
                        ) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "右移") }
                    }
                    IconButton(
                        onClick = {
                            onUpdateRecipe(
                                effectiveRecipe.copy(offsetY = (effectiveRecipe.offsetY + 0.01f).coerceIn(-0.3f, 0.3f)),
                                true
                            )
                        },
                        modifier = Modifier.size(36.dp)
                    ) { Icon(Icons.Default.KeyboardArrowDown, contentDescription = "下移") }
                }
            }
        }

        // Adaptive Shapes & Material Presets
        Text("自适应外框形状", style = MaterialTheme.typography.labelLarge)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(IconShapeType.entries) { shape ->
                FilterChip(
                    selected = effectiveRecipe.shapeType == shape,
                    onClick = { onUpdateRecipe(effectiveRecipe.copy(shapeType = shape, presetName = "自定义"), true) },
                    label = { Text(shape.displayName) },
                    modifier = Modifier.testTag("shape_chip_${shape.name.lowercase()}")
                )
            }
        }

        Text("材质与质感预设", style = MaterialTheme.typography.labelLarge)
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(vertical = 2.dp)
        ) {
            items(CraftPresets.ALL) { preset ->
                FilterChip(
                    selected = effectiveRecipe.presetName == preset.presetName,
                    onClick = { onUpdateRecipe(preset.copy(cropZoom = effectiveRecipe.cropZoom), true) },
                    label = { Text(preset.presetName) },
                    modifier = Modifier.testTag("preset_${preset.presetName}")
                )
            }
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(BackgroundStyleMode.entries) { bgMode ->
                FilterChip(
                    selected = effectiveRecipe.backgroundMode == bgMode,
                    onClick = { onUpdateRecipe(effectiveRecipe.copy(backgroundMode = bgMode, presetName = "自定义"), true) },
                    label = { Text(bgMode.displayName) }
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("底板主色", style = MaterialTheme.typography.labelMedium)
            colorSwatches.forEach { hex ->
                val selected = effectiveRecipe.backgroundTintHex == hex
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Color(hex.toInt()))
                        .border(
                            width = if (selected) 2.5.dp else 1.dp,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                            shape = CircleShape
                        )
                        .clickable {
                            onUpdateRecipe(effectiveRecipe.copy(backgroundTintHex = hex, presetName = "自定义"), true)
                        }
                )
            }
        }

        RecipeSlider("超椭圆/圆角曲率", effectiveRecipe.cornerRadiusRatio, 0.12f..0.48f, "${(effectiveRecipe.cornerRadiusRatio * 100).toInt()}%") {
            onUpdateRecipe(effectiveRecipe.copy(cornerRadiusRatio = it, presetName = "自定义"), false)
        }
        RecipeSlider("投影深度", effectiveRecipe.elevationShadow, 0f..1f, "${(effectiveRecipe.elevationShadow * 100).toInt()}%") {
            onUpdateRecipe(effectiveRecipe.copy(elevationShadow = it, presetName = "自定义"), false)
        }
        RecipeSlider("高光内描边", effectiveRecipe.innerGlow, 0f..1f, "${(effectiveRecipe.innerGlow * 100).toInt()}%") {
            onUpdateRecipe(effectiveRecipe.copy(innerGlow = it, presetName = "自定义"), false)
        }
        RecipeSlider("色彩饱和度", effectiveRecipe.saturation, 0f..1.5f, "${(effectiveRecipe.saturation * 100).toInt()}%") {
            onUpdateRecipe(effectiveRecipe.copy(saturation = it, presetName = "自定义"), false)
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("单色轮廓着色", style = MaterialTheme.typography.bodyMedium)
            Switch(
                checked = effectiveRecipe.monochromeTint,
                onCheckedChange = {
                    onUpdateRecipe(effectiveRecipe.copy(monochromeTint = it, presetName = "自定义"), true)
                },
                modifier = Modifier.minimumInteractiveComponentSize()
            )
        }
    }
}

@Composable
private fun RecipeSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    readout: String,
    onValueChange: (Float) -> Unit
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(readout, style = TabularNumberStyle, color = MaterialTheme.colorScheme.primary)
        }
        Slider(value = value, onValueChange = onValueChange, valueRange = range)
    }
}
