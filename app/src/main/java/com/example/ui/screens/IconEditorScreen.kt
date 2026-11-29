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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.local.BindingRuleEntity
import com.example.data.local.IconAssetEntity
import com.example.data.model.CraftRecipe
import com.example.ui.DuplicateCluster
import com.example.ui.WorkerProgressState

enum class IconEditorMode(val label: String) {
    CROP_STAGE("裁剪与适配"),
    LIBRARY("图标素材库")
}

@Composable
fun IconEditorScreen(
    icons: List<IconAssetEntity>,
    bindings: List<BindingRuleEntity>,
    editingIconId: String?,
    globalRecipe: CraftRecipe,
    effectiveRecipe: CraftRecipe,
    showSafeGuides: Boolean,
    importState: WorkerProgressState,
    onPickImportFile: () -> Unit,
    onFindDuplicates: () -> List<DuplicateCluster>,
    duplicateClusters: List<DuplicateCluster>? = null,
    isScanningDuplicates: Boolean = false,
    onScanDuplicatesAsync: (() -> Unit)? = null,
    onDismissDuplicates: (() -> Unit)? = null,
    onMergeDuplicateCluster: (DuplicateCluster) -> Unit,
    onMergeAllDuplicates: () -> Unit,
    onSelectEditingIcon: (String?) -> Unit,
    onResetEditingIcon: () -> Unit,
    onAutoTrimIcon: (String) -> Unit,
    onBakeCropToIcon: (String, CraftRecipe) -> Unit,
    onToggleSafeGuides: (Boolean) -> Unit,
    onUpdateRecipe: (CraftRecipe, Boolean) -> Unit,
    onBatchApplyOverride: (List<String>, CraftRecipe) -> Unit,
    onBatchResetGlobal: (List<String>) -> Unit,
    onBatchUnbind: (List<String>) -> Unit,
    onBatchDelete: (List<String>) -> Unit
) {
    var editorMode by remember { mutableStateOf(IconEditorMode.CROP_STAGE) }

    LaunchedEffect(editingIconId) {
        if (editingIconId != null) {
            editorMode = IconEditorMode.CROP_STAGE
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.Center
        ) {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                IconEditorMode.entries.forEachIndexed { index, mode ->
                    SegmentedButton(
                        selected = editorMode == mode,
                        onClick = { editorMode = mode },
                        shape = SegmentedButtonDefaults.itemShape(index, IconEditorMode.entries.size),
                        modifier = Modifier.testTag("icon_editor_subtab_${mode.name.lowercase()}")
                    ) {
                        Text(mode.label)
                    }
                }
            }
        }

        when (editorMode) {
            IconEditorMode.CROP_STAGE -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 16.dp)
                ) {
                    Stage2DEditorSection(
                        icons = icons,
                        editingIconId = editingIconId,
                        effectiveRecipe = effectiveRecipe,
                        showSafeGuides = showSafeGuides,
                        onPickImportFile = onPickImportFile,
                        onSelectEditingIcon = onSelectEditingIcon,
                        onResetEditingIcon = onResetEditingIcon,
                        onAutoTrimIcon = onAutoTrimIcon,
                        onBakeCropToIcon = onBakeCropToIcon,
                        onToggleSafeGuides = onToggleSafeGuides,
                        onUpdateRecipe = onUpdateRecipe
                    )
                }
            }
            IconEditorMode.LIBRARY -> {
                IconsScreen(
                    icons = icons,
                    bindings = bindings,
                    globalRecipe = globalRecipe,
                    importState = importState,
                    onPickImportFile = onPickImportFile,
                    onFindDuplicates = onFindDuplicates,
                    duplicateClusters = duplicateClusters,
                    isScanningDuplicates = isScanningDuplicates,
                    onScanDuplicatesAsync = onScanDuplicatesAsync,
                    onDismissDuplicates = onDismissDuplicates,
                    onMergeDuplicateCluster = onMergeDuplicateCluster,
                    onMergeAllDuplicates = onMergeAllDuplicates,
                    onEditSingleIcon = { iconId ->
                        onSelectEditingIcon(iconId)
                        editorMode = IconEditorMode.CROP_STAGE
                    },
                    onBatchApplyOverride = onBatchApplyOverride,
                    onBatchResetGlobal = onBatchResetGlobal,
                    onBatchUnbind = onBatchUnbind,
                    onBatchDelete = onBatchDelete
                )
            }
        }
    }
}
