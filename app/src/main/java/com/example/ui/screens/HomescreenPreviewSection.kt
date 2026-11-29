package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.local.IconAssetEntity
import com.example.data.local.StudioPreferences
import com.example.data.local.WallpaperMode
import com.example.data.model.CraftRecipe
import com.example.ui.components.CraftRenderedIcon
import com.example.ui.theme.TabularNumberStyle
import java.io.File
import kotlin.math.roundToInt

@Composable
fun HomescreenPreviewSection(
    icons: List<IconAssetEntity>,
    globalRecipe: CraftRecipe,
    preferences: StudioPreferences,
    onSelectWallpaperMode: (WallpaperMode) -> Unit,
    onPickCustomWallpaper: () -> Unit,
    onChangeIconScale: (Float) -> Unit,
    onChangeShowLabels: (Boolean) -> Unit,
    onChangeCalendarDay: (Int) -> Unit
) {
    var folderExpanded by remember { mutableStateOf(false) }
    val displayIcons = remember(icons) { icons.take(11) }
    val folderIcons = remember(icons) { icons.take(6) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Wallpaper controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = preferences.wallpaperMode == WallpaperMode.DARK,
                onClick = { onSelectWallpaperMode(WallpaperMode.DARK) },
                label = { Text("深色丝绸") }
            )
            FilterChip(
                selected = preferences.wallpaperMode == WallpaperMode.LIGHT,
                onClick = { onSelectWallpaperMode(WallpaperMode.LIGHT) },
                label = { Text("浅瓷微光") }
            )
            AssistChip(
                onClick = onPickCustomWallpaper,
                leadingIcon = { Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("相册真实壁纸") },
                modifier = Modifier.testTag("pick_custom_wallpaper_button")
            )
        }

        // Realistic Phone Homescreen Canvas
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(430.dp)
                .clip(RoundedCornerShape(26.dp))
                .border(2.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(26.dp))
        ) {
            when {
                preferences.wallpaperMode == WallpaperMode.CUSTOM && !preferences.customWallpaperPath.isNullOrBlank() -> {
                    AsyncImage(
                        model = File(preferences.customWallpaperPath),
                        contentDescription = "自定义桌面壁纸",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                preferences.wallpaperMode == WallpaperMode.LIGHT -> {
                    Image(
                        painter = painterResource(id = R.drawable.img_wallpaper_light),
                        contentDescription = "浅瓷壁纸",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                else -> {
                    Image(
                        painter = painterResource(id = R.drawable.img_wallpaper_dark),
                        contentDescription = "深色丝绸壁纸",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            val labelColor = if (preferences.wallpaperMode == WallpaperMode.LIGHT) Color(0xFF0F172A) else Color.White

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 18.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // Status bar mock + Date widget
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("22:23", style = TabularNumberStyle, color = labelColor)
                    Text("Flyme 10.5 · 5G", style = TabularNumberStyle, color = labelColor.copy(alpha = 0.85f))
                }

                // 3x4 Grid with folder tile
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    val rows = (displayIcons.chunked(4))
                    rows.forEach { rowIcons ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            rowIcons.forEach { ic ->
                                val isCalendar = ic.sanitizedResName.contains("calendar") || ic.displayName.contains("日历")
                                val effRecipe = if (ic.hasCustomOverride && !ic.overrideRecipeJson.isNullOrBlank()) {
                                    CraftRecipe.fromJson(ic.overrideRecipeJson)
                                } else globalRecipe
                                DesktopIconItem(
                                    icon = ic,
                                    recipe = effRecipe,
                                    scale = preferences.previewIconScale,
                                    showLabel = preferences.showDesktopLabels,
                                    labelColor = labelColor,
                                    calendarDay = if (isCalendar) preferences.previewCalendarDay else null
                                )
                            }
                            if (rowIcons.size < 4) {
                                // Interactive Expandable Folder Tile
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier
                                        .width(64.dp)
                                        .clickable { folderExpanded = true }
                                        .testTag("desktop_folder_tile")
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size((54 * preferences.previewIconScale).dp)
                                            .clip(RoundedCornerShape(16.dp))
                                            .background(Color.White.copy(alpha = 0.24f))
                                            .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                                            .padding(6.dp)
                                    ) {
                                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            folderIcons.take(4).chunked(2).forEach { pair ->
                                                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                                    pair.forEach { fIcon ->
                                                        CraftRenderedIcon(
                                                            originalFilePath = fIcon.originalFilePath,
                                                            recipe = globalRecipe,
                                                            sizePx = 64,
                                                            contentDescription = null,
                                                            modifier = Modifier.size(18.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    if (preferences.showDesktopLabels) {
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            "常用工具",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = labelColor,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Dock bar
                Surface(
                    color = Color.White.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        displayIcons.take(4).forEach { ic ->
                            val effRecipe = if (ic.hasCustomOverride && !ic.overrideRecipeJson.isNullOrBlank()) {
                                CraftRecipe.fromJson(ic.overrideRecipeJson)
                            } else globalRecipe
                            CraftRenderedIcon(
                                originalFilePath = ic.originalFilePath,
                                recipe = effRecipe,
                                sizePx = 128,
                                contentDescription = ic.displayName,
                                modifier = Modifier.size((50 * preferences.previewIconScale).dp)
                            )
                        }
                    }
                }
            }
        }

        // Desktop sliders
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("桌面图标尺寸", style = MaterialTheme.typography.labelMedium)
                    Text("${(preferences.previewIconScale * 100).toInt()}%", style = TabularNumberStyle, color = MaterialTheme.colorScheme.primary)
                }
                Slider(
                    value = preferences.previewIconScale,
                    onValueChange = onChangeIconScale,
                    valueRange = 0.85f..1.15f
                )

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("动态日历日期测试", style = MaterialTheme.typography.labelMedium)
                    Text("${preferences.previewCalendarDay} 日", style = TabularNumberStyle, color = MaterialTheme.colorScheme.primary)
                }
                Slider(
                    value = preferences.previewCalendarDay.toFloat(),
                    onValueChange = { onChangeCalendarDay(it.roundToInt()) },
                    valueRange = 1f..31f
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("显示桌面应用名称标签", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = preferences.showDesktopLabels, onCheckedChange = onChangeShowLabels)
                }
            }
        }
    }

    if (folderExpanded) {
        AlertDialog(
            onDismissRequest = { folderExpanded = false },
            title = { Text("常用工具文件夹预览") },
            text = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    folderIcons.take(4).forEach { ic ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CraftRenderedIcon(
                                originalFilePath = ic.originalFilePath,
                                recipe = globalRecipe,
                                sizePx = 128,
                                contentDescription = ic.displayName,
                                modifier = Modifier.size(48.dp)
                            )
                            Text(
                                ic.sanitizedResName.removePrefix("ic_"),
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { folderExpanded = false }) { Text("收起") }
            }
        )
    }
}

@Composable
private fun DesktopIconItem(
    icon: IconAssetEntity,
    recipe: CraftRecipe,
    scale: Float,
    showLabel: Boolean,
    labelColor: Color,
    calendarDay: Int?
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.width(64.dp)
    ) {
        CraftRenderedIcon(
            originalFilePath = icon.originalFilePath,
            recipe = recipe,
            sizePx = 144,
            dynamicCalendarDay = calendarDay,
            contentDescription = icon.displayName,
            modifier = Modifier.size((54 * scale).dp)
        )
        if (showLabel) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = icon.displayName.substringBefore(' '),
                style = MaterialTheme.typography.labelSmall,
                color = labelColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
