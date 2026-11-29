package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.local.IconAssetEntity
import com.example.data.local.ProjectEntity
import com.example.data.local.StudioPreferences
import com.example.data.local.WallpaperMode
import com.example.data.model.CraftRecipe
import com.example.data.model.ExportFormat
import com.example.data.model.ExportResult
import com.example.data.model.PreFlightReport
import com.example.ui.WorkerProgressState
import java.io.File

enum class ExportCenterMode(val label: String) {
    PREFLIGHT_EXPORT("预检与导出"),
    HOMESCREEN("桌面实景")
}

@Composable
fun ExportCenterScreen(
    project: ProjectEntity?,
    icons: List<IconAssetEntity>,
    globalRecipe: CraftRecipe,
    preferences: StudioPreferences,
    preFlightReport: PreFlightReport,
    exportState: WorkerProgressState,
    onSelectWallpaperMode: (WallpaperMode) -> Unit,
    onPickCustomWallpaper: () -> Unit,
    onChangeIconScale: (Float) -> Unit,
    onChangeShowLabels: (Boolean) -> Unit,
    onChangeCalendarDay: (Int) -> Unit,
    onSaveMetadata: (name: String, pkg: String, versionCode: Int, versionName: String, author: String, resPx: Int) -> Unit,
    onStartExport: (ExportFormat) -> Unit,
    onSaveExportedToDevice: (ExportResult) -> Unit,
    onShareExportedFile: (File, String) -> Unit
) {
    var mode by remember { mutableStateOf(ExportCenterMode.PREFLIGHT_EXPORT) }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.Center
        ) {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                ExportCenterMode.entries.forEachIndexed { index, tab ->
                    SegmentedButton(
                        selected = mode == tab,
                        onClick = { mode = tab },
                        shape = SegmentedButtonDefaults.itemShape(index, ExportCenterMode.entries.size),
                        modifier = Modifier.testTag("export_center_subtab_${tab.name.lowercase()}")
                    ) {
                        Text(tab.label)
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 16.dp)
        ) {
            when (mode) {
                ExportCenterMode.PREFLIGHT_EXPORT -> {
                    PreFlightExportSection(
                        project = project,
                        report = preFlightReport,
                        exportState = exportState,
                        onSaveMetadata = onSaveMetadata,
                        onStartExport = onStartExport,
                        onSaveExportedToDevice = onSaveExportedToDevice,
                        onShareExportedFile = onShareExportedFile
                    )
                }
                ExportCenterMode.HOMESCREEN -> {
                    HomescreenPreviewSection(
                        icons = icons,
                        globalRecipe = globalRecipe,
                        preferences = preferences,
                        onSelectWallpaperMode = onSelectWallpaperMode,
                        onPickCustomWallpaper = onPickCustomWallpaper,
                        onChangeIconScale = onChangeIconScale,
                        onChangeShowLabels = onChangeShowLabels,
                        onChangeCalendarDay = onChangeCalendarDay
                    )
                }
            }
        }
    }
}
