package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.data.model.CraftPresets
import com.example.data.model.CraftRecipe
import com.example.data.model.ExportResult
import com.example.ui.ProjectViewModel
import com.example.ui.components.TopWorkspaceBar
import com.example.ui.screens.AppsScreen
import com.example.ui.screens.ExportCenterScreen
import com.example.ui.screens.IconEditorScreen
import com.example.ui.screens.ResourceManagerScreen
import com.example.ui.theme.IconCraftTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileInputStream

enum class StudioTab(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    SCAN_APPS("scan_apps", "扫描应用", Icons.Filled.Apps, Icons.Outlined.Apps),
    RESOURCE_MANAGER("resource_manager", "资源管理", Icons.Filled.Collections, Icons.Outlined.Collections),
    ICON_EDITOR("icon_editor", "图标编辑", Icons.Filled.Tune, Icons.Outlined.Tune),
    EXPORT_CENTER("export_center", "导出中心", Icons.Filled.FileDownload, Icons.Outlined.FileDownload)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            IconCraftApp()
        }
    }
}

@Composable
fun IconCraftApp(viewModel: ProjectViewModel = viewModel()) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination

    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val projects by viewModel.projects.collectAsStateWithLifecycle()
    val activeProject by viewModel.activeProject.collectAsStateWithLifecycle()
    val apps by viewModel.apps.collectAsStateWithLifecycle()
    val packs by viewModel.packs.collectAsStateWithLifecycle()
    val icons by viewModel.icons.collectAsStateWithLifecycle()
    val bindings by viewModel.bindings.collectAsStateWithLifecycle()
    val undoRedoFlags by viewModel.undoRedoUi.collectAsStateWithLifecycle()
    val editingIconId by viewModel.editingIconId.collectAsStateWithLifecycle()
    val isScanning by viewModel.isScanning.collectAsStateWithLifecycle()
    val isScanningDuplicates by viewModel.isScanningDuplicates.collectAsStateWithLifecycle()
    val duplicateClusters by viewModel.duplicateClusters.collectAsStateWithLifecycle()
    val resolvedAppMappings by viewModel.resolvedAppMappings.collectAsStateWithLifecycle()
    val consolidatedSummary by viewModel.consolidatedSummary.collectAsStateWithLifecycle()
    val consolidationState by viewModel.consolidationState.collectAsStateWithLifecycle()
    val resourceIndex by viewModel.resourceIndex.collectAsStateWithLifecycle()
    val packDiskBytes by viewModel.packDiskBytes.collectAsStateWithLifecycle()
    val importState by viewModel.importState.collectAsStateWithLifecycle()
    val exportState by viewModel.exportState.collectAsStateWithLifecycle()
    val preFlightReport by viewModel.preFlightReport.collectAsStateWithLifecycle()

    val isDark = preferences.darkThemeOverride ?: isSystemInDarkTheme()
    var pendingSaveFile by remember { mutableStateOf<File?>(null) }
    var exportedPackDialogFile by remember { mutableStateOf<File?>(null) }

    fun navigateToTab(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }

    fun ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    fun shareFile(file: File, mimeType: String) {
        if (!file.exists()) return
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "分享 ${file.name}"))
    }

    val importIconsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            ensureNotificationPermission()
            viewModel.enqueueImportUris(uris)
        }
    }

    val importManifestLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.importExternalAppsManifest(uri)
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.importProjectBackup(uri)
    }

    val wallpaperPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) viewModel.saveCustomWallpaper(uri)
    }

    val saveExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("*/*")
    ) { destUri ->
        val src = pendingSaveFile
        if (destUri != null && src != null && src.exists()) {
            scope.launch(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(destUri)?.use { out ->
                        FileInputStream(src).use { input -> input.copyTo(out) }
                    }
                }.onSuccess {
                    snackbarHostState.showSnackbar("已保存至设备：${src.name}")
                }.onFailure {
                    snackbarHostState.showSnackbar("保存失败：${it.message}")
                }
            }
        }
        pendingSaveFile = null
    }

    LaunchedEffect(Unit) {
        viewModel.snackbarMessages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.readyShareFile.collect { (file, mime) ->
            shareFile(file, mime)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.readyExportedPackFile.collect { file ->
            exportedPackDialogFile = file
        }
    }

    val globalRecipe = remember(activeProject) {
        activeProject?.let { CraftRecipe.fromJson(it.globalCraftRecipeJson) } ?: CraftPresets.FLYME_ALIVE
    }
    val effectiveRecipe = remember(globalRecipe, editingIconId, icons) {
        if (editingIconId == null) globalRecipe
        else {
            val ic = icons.firstOrNull { it.iconId == editingIconId }
            if (ic != null && ic.hasCustomOverride && !ic.overrideRecipeJson.isNullOrBlank()) {
                CraftRecipe.fromJson(ic.overrideRecipeJson)
            } else globalRecipe
        }
    }

    IconCraftTheme(darkTheme = isDark) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavRail = maxWidth >= 600.dp

            Scaffold(
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                snackbarHost = {
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier.navigationBarsPadding()
                    )
                },
                topBar = {
                    TopWorkspaceBar(
                        activeProject = activeProject,
                        projects = projects,
                        canUndo = undoRedoFlags.first,
                        canRedo = undoRedoFlags.second,
                        isDarkTheme = isDark,
                        onSelectProject = viewModel::selectProject,
                        onCreateProject = viewModel::createNewProject,
                        onCloneProject = viewModel::cloneActiveProject,
                        onDeleteProject = viewModel::deleteProject,
                        onExportBackup = viewModel::exportProjectBackup,
                        onImportBackup = { importBackupLauncher.launch(arrayOf("application/zip", "*/*")) },
                        onUndo = viewModel::undo,
                        onRedo = viewModel::redo,
                        onToggleTheme = { viewModel.setDarkThemeOverride(!isDark) }
                    )
                },
                bottomBar = {
                    if (!useNavRail) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .navigationBarsPadding()
                                .testTag("main_bottom_navigation")
                        ) {
                            StudioTab.entries.forEach { tab ->
                                val selected = currentDestination?.hierarchy?.any { it.route == tab.route } == true
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateToTab(tab.route) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = tab.label
                                        )
                                    },
                                    label = { Text(tab.label) },
                                    modifier = Modifier.testTag("nav_tab_${tab.route}")
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .imePadding()
                ) {
                    if (useNavRail) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .fillMaxHeight()
                                .navigationBarsPadding()
                                .testTag("main_navigation_rail")
                        ) {
                            StudioTab.entries.forEach { tab ->
                                val selected = currentDestination?.hierarchy?.any { it.route == tab.route } == true
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { navigateToTab(tab.route) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = tab.label
                                        )
                                    },
                                    label = { Text(tab.label) },
                                    modifier = Modifier.testTag("rail_tab_${tab.route}")
                                )
                            }
                        }
                    }

                    NavHost(
                        navController = navController,
                        startDestination = StudioTab.SCAN_APPS.route,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        composable(StudioTab.SCAN_APPS.route) {
                            AppsScreen(
                                apps = apps,
                                icons = icons,
                                bindings = bindings,
                                precomputedMappings = resolvedAppMappings,
                                globalRecipe = globalRecipe,
                                isScanning = isScanning,
                                onScanApps = viewModel::scanApps,
                                onSmartMatchAll = viewModel::smartMatchAll,
                                onBatchRedrawUnadapted = viewModel::batchRedrawUnadapted,
                                onAddFutureApp = viewModel::addFutureApp,
                                onImportExternalManifest = {
                                    importManifestLauncher.launch(arrayOf("text/xml", "application/xml", "application/json", "*/*"))
                                },
                                onExportUnadaptedManifest = viewModel::exportUnadaptedManifest,
                                onBindAppToIcon = viewModel::bindAppToIcon,
                                onActivateCandidate = viewModel::activateCandidateForApp,
                                onRedrawSingleApp = viewModel::redrawSingleAppAndBind,
                                onAddCustomRule = viewModel::addCustomComponentRule,
                                onRemoveRule = viewModel::removeBindingRule
                            )
                        }

                        composable(StudioTab.RESOURCE_MANAGER.route) {
                            ResourceManagerScreen(
                                apps = apps,
                                packs = packs,
                                icons = icons,
                                bindings = bindings,
                                globalRecipe = globalRecipe,
                                importState = importState,
                                consolidatedSummary = consolidatedSummary,
                                consolidationState = consolidationState,
                                resourceIndex = resourceIndex,
                                packDiskBytes = packDiskBytes,
                                onPickPackArchive = {
                                    importIconsLauncher.launch(
                                        arrayOf(
                                            "application/vnd.android.package-archive",
                                            "application/zip",
                                            "*/*"
                                        )
                                    )
                                },
                                onPickSingleImage = {
                                    importIconsLauncher.launch(
                                        arrayOf(
                                            "image/png",
                                            "image/webp",
                                            "image/svg+xml",
                                            "image/*",
                                            "*/*"
                                        )
                                    )
                                },
                                onConsolidateNow = viewModel::consolidateAndBuildMasterPack,
                                onSaveConsolidatedZip = { file ->
                                    pendingSaveFile = file
                                    saveExportLauncher.launch(file.name)
                                },
                                onShareConsolidatedZip = { file ->
                                    shareFile(file, "application/zip")
                                },
                                onClearConsolidated = viewModel::clearConsolidatedPack,
                                onTogglePackEnabled = viewModel::togglePackEnabled,
                                onNavigateToExportCenter = {
                                    navigateToTab(StudioTab.EXPORT_CENTER.route)
                                },
                                onExportPackGroup = viewModel::exportPackGroupArchive,
                                onDeletePackGroup = viewModel::deletePackGroup,
                                onFindDuplicates = viewModel::findDuplicateClusters,
                                duplicateClusters = duplicateClusters,
                                isScanningDuplicates = isScanningDuplicates,
                                onScanDuplicatesAsync = viewModel::scanDuplicatesAsync,
                                onDismissDuplicates = viewModel::dismissDuplicateClusters,
                                onMergeDuplicateCluster = viewModel::mergeDuplicateCluster,
                                onMergeAllDuplicates = viewModel::mergeAllDuplicates,
                                onRenameAsset = viewModel::renameIconAsset,
                                onAddPackageMapping = viewModel::addCustomComponentRule,
                                onBindApp = viewModel::bindAppToIcon,
                                onRemoveRule = viewModel::removeBindingRule,
                                onGoToCropEditor = { iconId ->
                                    viewModel.setEditingIconId(iconId)
                                    navigateToTab(StudioTab.ICON_EDITOR.route)
                                },
                                onBatchApplyOverride = viewModel::batchApplyRecipeOverride,
                                onBatchResetGlobal = viewModel::batchResetToGlobalRecipe,
                                onBatchUnbind = viewModel::batchUnbindIcons,
                                onBatchDelete = viewModel::batchDeleteIcons
                            )
                        }

                        composable(StudioTab.ICON_EDITOR.route) {
                            IconEditorScreen(
                                icons = icons,
                                bindings = bindings,
                                editingIconId = editingIconId,
                                globalRecipe = globalRecipe,
                                effectiveRecipe = effectiveRecipe,
                                showSafeGuides = preferences.showSafeGuides,
                                importState = importState,
                                onPickImportFile = {
                                    importIconsLauncher.launch(
                                        arrayOf(
                                            "application/vnd.android.package-archive",
                                            "application/zip",
                                            "image/png",
                                            "image/svg+xml",
                                            "*/*"
                                        )
                                    )
                                },
                                onFindDuplicates = viewModel::findDuplicateClusters,
                                duplicateClusters = duplicateClusters,
                                isScanningDuplicates = isScanningDuplicates,
                                onScanDuplicatesAsync = viewModel::scanDuplicatesAsync,
                                onDismissDuplicates = viewModel::dismissDuplicateClusters,
                                onMergeDuplicateCluster = viewModel::mergeDuplicateCluster,
                                onMergeAllDuplicates = viewModel::mergeAllDuplicates,
                                onSelectEditingIcon = viewModel::setEditingIconId,
                                onResetEditingIcon = viewModel::resetEditingIconToGlobal,
                                onAutoTrimIcon = viewModel::autoTrimSingleIcon,
                                onBakeCropToIcon = viewModel::bakeCropToIcon,
                                onToggleSafeGuides = viewModel::setShowSafeGuides,
                                onUpdateRecipe = viewModel::updateActiveRecipe,
                                onBatchApplyOverride = viewModel::batchApplyRecipeOverride,
                                onBatchResetGlobal = viewModel::batchResetToGlobalRecipe,
                                onBatchUnbind = viewModel::batchUnbindIcons,
                                onBatchDelete = viewModel::batchDeleteIcons
                            )
                        }

                        composable(StudioTab.EXPORT_CENTER.route) {
                            ExportCenterScreen(
                                project = activeProject,
                                icons = icons,
                                globalRecipe = globalRecipe,
                                preferences = preferences,
                                preFlightReport = preFlightReport,
                                exportState = exportState,
                                onSelectWallpaperMode = viewModel::setWallpaperMode,
                                onPickCustomWallpaper = {
                                    wallpaperPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                onChangeIconScale = viewModel::setPreviewIconScale,
                                onChangeShowLabels = viewModel::setShowDesktopLabels,
                                onChangeCalendarDay = viewModel::setPreviewCalendarDay,
                                onSaveMetadata = viewModel::updateProjectMetadata,
                                onStartExport = { format ->
                                    ensureNotificationPermission()
                                    viewModel.enqueueBuildExport(format)
                                },
                                onSaveExportedToDevice = { res: ExportResult ->
                                    val file = File(res.filePath)
                                    if (file.exists()) {
                                        pendingSaveFile = file
                                        saveExportLauncher.launch(res.fileName)
                                    }
                                },
                                onShareExportedFile = { file, mime ->
                                    shareFile(file, mime)
                                }
                            )
                        }
                    }
                }
            }

            val exportedFile = exportedPackDialogFile
            if (exportedFile != null) {
                AlertDialog(
                    onDismissRequest = { exportedPackDialogFile = null },
                    title = { Text("图标包分组导出成功") },
                    text = {
                        Text("已生成独立资源包：${exportedFile.name}\n压缩包内包含所有归一化图标与 appfilter.xml、mapping.json 映射文件。")
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                pendingSaveFile = exportedFile
                                saveExportLauncher.launch(exportedFile.name)
                                exportedPackDialogFile = null
                            }
                        ) {
                            Text("保存至设备")
                        }
                    },
                    dismissButton = {
                        TextButton(
                            onClick = {
                                shareFile(exportedFile, "application/zip")
                                exportedPackDialogFile = null
                            }
                        ) {
                            Text("立即分享")
                        }
                    }
                )
            }
        }
    }
}
