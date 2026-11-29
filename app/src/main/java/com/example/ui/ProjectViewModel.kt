package com.example.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.example.data.local.AppEntryEntity
import com.example.data.local.BindingRuleEntity
import com.example.data.local.IconAssetEntity
import com.example.data.local.IconPackEntity
import com.example.data.local.ProjectEntity
import com.example.data.local.SettingsDataStore
import com.example.data.local.StudioPreferences
import com.example.data.local.WallpaperMode
import com.example.data.model.CraftPresets
import com.example.data.model.CraftRecipe
import com.example.data.model.ExportFormat
import com.example.data.model.ExportResult
import com.example.data.model.PreFlightReport
import com.example.data.model.UndoRedoManager
import com.example.data.repository.IconCraftRepository
import com.example.engine.AppScannerEngine
import com.example.engine.ConsolidatedPackSummary
import com.example.engine.ConsolidationEngine
import com.example.engine.IconProcessor
import com.example.engine.PackExportGenerators
import com.example.engine.PreFlightSanitizer
import com.example.engine.ProjectArchiveEngine
import com.example.engine.SmartMatcherEngine
import com.example.worker.BuildExportWorker
import com.example.worker.ImportPackWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

data class ResolvedAppMapping(
    val activeRule: BindingRuleEntity?,
    val candidateRules: List<BindingRuleEntity>
)

data class DuplicateCluster(
    val primaryIcon: IconAssetEntity,
    val duplicates: List<IconAssetEntity>,
    val matchType: String
)

data class WorkerProgressState(
    val isRunning: Boolean = false,
    val progress: Int = 0,
    val message: String = "",
    val lastExportResult: ExportResult? = null
)

data class ResourceScreenIndex(
    val rulesByIcon: Map<String, List<BindingRuleEntity>> = emptyMap(),
    val iconsByPack: Map<String?, List<IconAssetEntity>> = emptyMap(),
    val bindingsByPack: Map<String?, List<BindingRuleEntity>> = emptyMap(),
    val appsByPackage: Map<String, AppEntryEntity> = emptyMap(),
    val mappedIconCount: Int = 0,
    val activeRuleCount: Int = 0,
    val candidateRuleCount: Int = 0,
    val ungroupedIcons: List<IconAssetEntity> = emptyList()
)

@OptIn(ExperimentalCoroutinesApi::class)
class ProjectViewModel(application: Application) : AndroidViewModel(application) {

    val repository = IconCraftRepository(application)
    private val settingsStore = SettingsDataStore(application)
    private val workManager = WorkManager.getInstance(application)
    private val undoRedo = UndoRedoManager(25)

    private val _activeProjectId = MutableStateFlow<String?>(null)
    val activeProjectId: StateFlow<String?> = _activeProjectId.asStateFlow()

    val preferences: StateFlow<StudioPreferences> = settingsStore.preferences
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), StudioPreferences())

    val projects: StateFlow<List<ProjectEntity>> = repository.observeProjects()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeProject: StateFlow<ProjectEntity?> = _activeProjectId
        .filterNotNull()
        .flatMapLatest { repository.observeProject(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val apps: StateFlow<List<AppEntryEntity>> = _activeProjectId
        .filterNotNull()
        .flatMapLatest { repository.observeApps(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val packs: StateFlow<List<IconPackEntity>> = _activeProjectId
        .filterNotNull()
        .flatMapLatest { repository.observePacks(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val icons: StateFlow<List<IconAssetEntity>> = combine(
        _activeProjectId.filterNotNull().flatMapLatest { repository.observeIcons(it) },
        packs
    ) { iconList, packList ->
        val disabledPackIds = packList.filter { !it.isEnabled }.mapTo(HashSet()) { it.packId }
        if (disabledPackIds.isEmpty()) iconList
        else iconList.filter { it.packId.isNullOrBlank() || !disabledPackIds.contains(it.packId) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val bindings: StateFlow<List<BindingRuleEntity>> = combine(
        _activeProjectId.filterNotNull().flatMapLatest { repository.observeBindings(it) },
        packs
    ) { bindingList, packList ->
        val disabledPackIds = packList.filter { !it.isEnabled }.mapTo(HashSet()) { it.packId }
        if (disabledPackIds.isEmpty()) bindingList
        else bindingList.filter { it.packId.isNullOrBlank() || !disabledPackIds.contains(it.packId) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _undoRedoUi = MutableStateFlow(false to false)
    val undoRedoUi: StateFlow<Pair<Boolean, Boolean>> = _undoRedoUi.asStateFlow()

    private val _editingIconId = MutableStateFlow<String?>(null)
    val editingIconId: StateFlow<String?> = _editingIconId.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _isScanningDuplicates = MutableStateFlow(false)
    val isScanningDuplicates: StateFlow<Boolean> = _isScanningDuplicates.asStateFlow()

    private val _duplicateClusters = MutableStateFlow<List<DuplicateCluster>?>(null)
    val duplicateClusters: StateFlow<List<DuplicateCluster>?> = _duplicateClusters.asStateFlow()

    private val _consolidatedSummary = MutableStateFlow<ConsolidatedPackSummary?>(null)
    val consolidatedSummary: StateFlow<ConsolidatedPackSummary?> = _consolidatedSummary.asStateFlow()

    private val _consolidationState = MutableStateFlow(WorkerProgressState())
    val consolidationState: StateFlow<WorkerProgressState> = _consolidationState.asStateFlow()

    private val _importState = MutableStateFlow(WorkerProgressState())
    val importState: StateFlow<WorkerProgressState> = _importState.asStateFlow()

    private val _exportState = MutableStateFlow(WorkerProgressState())
    val exportState: StateFlow<WorkerProgressState> = _exportState.asStateFlow()

    private val _snackbarMessages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val snackbarMessages = _snackbarMessages.asSharedFlow()

    private val _readyShareFile = MutableSharedFlow<Pair<File, String>>(extraBufferCapacity = 2)
    val readyShareFile = _readyShareFile.asSharedFlow()

    private val _readyExportedPackFile = MutableSharedFlow<File>(extraBufferCapacity = 2)
    val readyExportedPackFile = _readyExportedPackFile.asSharedFlow()

    val resolvedAppMappings: StateFlow<Map<String, ResolvedAppMapping>> =
        combine(apps, icons, bindings) { appList, iconList, bindingList ->
            val iconIds = HashSet<String>(iconList.size * 2)
            for (ic in iconList) iconIds.add(ic.iconId)
            val validBindings = bindingList.filter { iconIds.contains(it.iconId) }
            val rulesByComp = validBindings.groupBy { it.componentInfo }
            val rulesByPkg = validBindings.groupBy {
                it.packageName.ifBlank { BindingRuleEntity.extractPackageName(it.componentInfo) }.lowercase()
            }
            appList.associate { app ->
                val exact = rulesByComp[app.componentInfo].orEmpty()
                val byPkg = rulesByPkg[app.packageName.lowercase()].orEmpty()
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
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val preFlightReport: StateFlow<PreFlightReport> = combine(activeProject, icons, bindings) { proj, iconList, bindList ->
        if (proj == null) PreFlightReport()
        else PreFlightSanitizer.buildPlan(proj, iconList, bindList).report
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), PreFlightReport())

    val resourceIndex: StateFlow<ResourceScreenIndex> = combine(apps, icons, bindings) { appList, iconList, bindList ->
        val rulesByIcon = bindList.groupBy { it.iconId }
        val iconsByPack = iconList.groupBy { it.packId }
        val bindingsByPack = bindList.groupBy { it.packId }
        val appsByPackage = appList.associateBy { it.packageName.lowercase() }
        var mappedIcons = 0
        for (ic in iconList) {
            if (!rulesByIcon[ic.iconId].isNullOrEmpty()) mappedIcons++
        }
        var activeRules = 0
        var candidateRules = 0
        for (rule in bindList) {
            if (rule.isActive) activeRules++ else candidateRules++
        }
        val ungrouped = iconList.filter { it.packId.isNullOrBlank() }
        ResourceScreenIndex(
            rulesByIcon = rulesByIcon,
            iconsByPack = iconsByPack,
            bindingsByPack = bindingsByPack,
            appsByPackage = appsByPackage,
            mappedIconCount = mappedIcons,
            activeRuleCount = activeRules,
            candidateRuleCount = candidateRules,
            ungroupedIcons = ungrouped
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ResourceScreenIndex())

    val packDiskBytes: StateFlow<Map<String, Long>> = combine(packs, icons) { packList, iconList ->
        packList to iconList.size
    }
        .flatMapLatest { (packList, _) ->
            kotlinx.coroutines.flow.flow {
                val map = HashMap<String, Long>(packList.size * 2)
                for (p in packList) {
                    map[p.packId] = repository.fileVault.computeDirSizeBytes(p.localDirPath)
                }
                emit(map)
            }
        }
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    init {
        viewModelScope.launch {
            val initial = repository.ensureInitialProject()
            val savedId = preferences.value.activeProjectId
            val targetId = if (!savedId.isNullOrBlank() && repository.getProject(savedId) != null) {
                savedId
            } else {
                initial.projectId
            }
            _activeProjectId.value = targetId
            settingsStore.setActiveProjectId(targetId)
            refreshConsolidatedSummary(targetId)
            if (repository.getApps(targetId).isEmpty()) {
                scanAppsInternal(targetId, silent = true)
            }
        }
    }

    fun selectProject(projectId: String) {
        viewModelScope.launch {
            undoRedo.clear()
            syncUndoFlags()
            _editingIconId.value = null
            _activeProjectId.value = projectId
            settingsStore.setActiveProjectId(projectId)
            refreshConsolidatedSummary(projectId)
        }
    }

    private suspend fun refreshConsolidatedSummary(projectId: String) {
        _consolidatedSummary.value = withContext(Dispatchers.IO) {
            ConsolidationEngine.loadSavedSummary(projectId, repository.fileVault)
        }
    }

    fun createNewProject(name: String, packageName: String, author: String) {
        viewModelScope.launch {
            val created = repository.createProject(name, packageName, author)
            selectProject(created.projectId)
            scanAppsInternal(created.projectId, silent = true)
            _snackbarMessages.tryEmit("已新建工程：${created.name}")
        }
    }

    fun cloneActiveProject(newName: String) {
        val currentId = _activeProjectId.value ?: return
        viewModelScope.launch {
            val cloned = repository.cloneProject(currentId, newName.ifBlank { "工程副本" })
            if (cloned != null) {
                selectProject(cloned.projectId)
                _snackbarMessages.tryEmit("已克隆工程：${cloned.name}")
            }
        }
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch {
            val all = projects.value
            if (all.size <= 1) {
                _snackbarMessages.tryEmit("至少保留一个工程")
                return@launch
            }
            repository.deleteProject(projectId)
            val next = all.firstOrNull { it.projectId != projectId }
            if (next != null) {
                selectProject(next.projectId)
            }
            _snackbarMessages.tryEmit("已删除工程")
        }
    }

    fun exportProjectBackup() {
        val proj = activeProject.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val file = ProjectArchiveEngine.exportProjectArchive(
                project = proj,
                apps = apps.value,
                icons = icons.value,
                bindings = bindings.value,
                fileVault = repository.fileVault,
                packs = packs.value
            )
            _readyShareFile.tryEmit(file to "application/zip")
            _snackbarMessages.tryEmit("已打包工程备份：${file.name}")
        }
    }

    fun importProjectBackup(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val bundle = ProjectArchiveEngine.importProjectArchive(getApplication(), uri, repository.fileVault)
            if (bundle == null) {
                _snackbarMessages.tryEmit("无法识别 .iconcraft.zip 工程文件")
                return@launch
            }
            repository.updateProject(bundle.project)
            repository.upsertApps(bundle.apps)
            repository.upsertPacks(bundle.packs)
            repository.upsertIcons(bundle.icons)
            repository.upsertBindings(bundle.bindings)
            withContext(Dispatchers.Main) {
                selectProject(bundle.project.projectId)
            }
            _snackbarMessages.tryEmit("已恢复工程：${bundle.project.name}（${bundle.icons.size} 个图标）")
        }
    }

    fun setDarkThemeOverride(dark: Boolean?) {
        viewModelScope.launch { settingsStore.setDarkThemeOverride(dark) }
    }

    fun setWallpaperMode(mode: WallpaperMode) {
        viewModelScope.launch { settingsStore.setWallpaperMode(mode) }
    }

    fun saveCustomWallpaper(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val out = File(repository.fileVault.wallpapersDir(), "custom_wallpaper_${System.currentTimeMillis()}.jpg")
            getApplication<Application>().contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(out).use { output -> input.copyTo(output) }
            }
            if (out.exists() && out.length() > 0) {
                settingsStore.setWallpaperMode(WallpaperMode.CUSTOM, out.absolutePath)
                _snackbarMessages.tryEmit("已应用自定义桌面壁纸")
            }
        }
    }

    fun setPreviewIconScale(scale: Float) {
        viewModelScope.launch { settingsStore.setPreviewIconScale(scale) }
    }

    fun setShowDesktopLabels(show: Boolean) {
        viewModelScope.launch { settingsStore.setShowDesktopLabels(show) }
    }

    fun setPreviewCalendarDay(day: Int) {
        viewModelScope.launch { settingsStore.setPreviewCalendarDay(day) }
    }

    fun setShowSafeGuides(show: Boolean) {
        viewModelScope.launch { settingsStore.setShowSafeGuides(show) }
    }

    fun setEditingIconId(iconId: String?) {
        _editingIconId.value = iconId
    }

    fun undo() {
        val pid = _activeProjectId.value ?: return
        if (!undoRedo.canUndo) return
        viewModelScope.launch(Dispatchers.IO) {
            val current = repository.captureSnapshot(pid, "current")
            val prev = undoRedo.undo(current)
            if (prev != null) {
                repository.restoreSnapshot(pid, prev)
                syncUndoFlags()
                _snackbarMessages.tryEmit("已撤销：${prev.description}")
            }
        }
    }

    fun redo() {
        val pid = _activeProjectId.value ?: return
        if (!undoRedo.canRedo) return
        viewModelScope.launch(Dispatchers.IO) {
            val current = repository.captureSnapshot(pid, "current")
            val next = undoRedo.redo(current)
            if (next != null) {
                repository.restoreSnapshot(pid, next)
                syncUndoFlags()
                _snackbarMessages.tryEmit("已重做：${next.description}")
            }
        }
    }

    private suspend fun recordUndo(label: String) {
        val pid = _activeProjectId.value ?: return
        val snap = repository.captureSnapshot(pid, label)
        undoRedo.recordBeforeMutation(snap)
        syncUndoFlags()
    }

    private fun syncUndoFlags() {
        _undoRedoUi.value = undoRedo.canUndo to undoRedo.canRedo
    }

    // --- Tab 1: Apps & Quick-Bind ---

    fun scanApps() {
        val pid = _activeProjectId.value ?: return
        viewModelScope.launch {
            scanAppsInternal(pid, silent = false)
        }
    }

    private suspend fun scanAppsInternal(projectId: String, silent: Boolean) {
        _isScanning.value = true
        val summary = withContext(Dispatchers.IO) {
            val res = AppScannerEngine.scanInstalledAndClonedApps(getApplication(), projectId)
            val existingByKey = repository.getApps(projectId).associateBy {
                "${it.packageName}|${it.activityName}|${it.userSerialNumber}"
            }
            val merged = res.apps.map { scanned ->
                val prev = existingByKey["${scanned.packageName}|${scanned.activityName}|${scanned.userSerialNumber}"]
                if (prev != null) scanned.copy(appId = prev.appId) else scanned
            }
            repository.upsertApps(merged)
            res
        }
        _isScanning.value = false
        if (!silent) {
            _snackbarMessages.tryEmit("扫描完成：主空间 ${summary.primaryCount} 个，应用分身 ${summary.cloneCount} 个")
        }
    }

    fun smartMatchAll() {
        val pid = _activeProjectId.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val currentApps = apps.value
            val currentIcons = icons.value
            val activeRules = bindings.value.filter { it.isActive }
            val boundComps = activeRules.map { it.componentInfo }.toSet()
            val boundPkgs = activeRules.mapNotNull {
                it.packageName.ifBlank { BindingRuleEntity.extractPackageName(it.componentInfo) }
                    .takeIf(String::isNotBlank)?.lowercase()
            }.toSet()
            val unadapted = currentApps.filter {
                !boundComps.contains(it.componentInfo) && !boundPkgs.contains(it.packageName.lowercase())
            }

            val newRules = mutableListOf<BindingRuleEntity>()
            for (app in unadapted) {
                val match = SmartMatcherEngine.bestMatch(app, currentIcons)
                if (match != null) {
                    newRules.add(
                        BindingRuleEntity(
                            ruleId = UUID.randomUUID().toString(),
                            projectId = pid,
                            iconId = match.icon.iconId,
                            componentInfo = app.componentInfo,
                            isDynamicCalendar = app.label.contains("日历") || app.packageName.contains("calendar"),
                            matchConfidence = match.score,
                            packageName = app.packageName,
                            packId = match.icon.packId,
                            sourcePackName = match.icon.sourcePackName,
                            isActive = true
                        )
                    )
                }
            }
            if (newRules.isNotEmpty()) {
                recordUndo("一键智能配对 (${newRules.size}项)")
                repository.upsertBindings(newRules)
                _snackbarMessages.tryEmit("智能配对成功：新增 ${newRules.size} 条匹配")
            } else {
                _snackbarMessages.tryEmit("未发现新的高置信度匹配，可使用原图重绘兜底")
            }
        }
    }

    fun batchRedrawUnadapted() {
        val pid = _activeProjectId.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val activeRules = bindings.value.filter { it.isActive }
            val boundComps = activeRules.map { it.componentInfo }.toSet()
            val boundPkgs = activeRules.mapNotNull {
                it.packageName.ifBlank { BindingRuleEntity.extractPackageName(it.componentInfo) }
                    .takeIf(String::isNotBlank)?.lowercase()
            }.toSet()
            val targets = apps.value.filter {
                it.isInstalled &&
                    !boundComps.contains(it.componentInfo) &&
                    !boundPkgs.contains(it.packageName.lowercase())
            }
            if (targets.isEmpty()) {
                _snackbarMessages.tryEmit("所有已安装应用均已适配")
                return@launch
            }
            recordUndo("批量原生图标重绘")
            val newIcons = mutableListOf<IconAssetEntity>()
            val newBindings = mutableListOf<BindingRuleEntity>()
            val ctx = getApplication<Application>()

            for (app in targets) {
                val bmp = AppScannerEngine.extractNativeAppIcon(ctx, app, preferForegroundLayer = true) ?: continue
                val iconId = UUID.randomUUID().toString()
                val (iconFile, thumbFile) = repository.fileVault.saveNormalizedIconAndThumb(pid, iconId, bmp)
                val sha = IconProcessor.computeSha256Png(bmp)
                val dHash = IconProcessor.computeDHash(bmp)
                bmp.recycle()

                val safeRes = PreFlightSanitizer.sanitizeName("ic_${app.packageName.substringAfterLast('.')}_${app.userSerialNumber}")
                newIcons.add(
                    IconAssetEntity(
                        iconId = iconId,
                        projectId = pid,
                        sanitizedResName = safeRes,
                        displayName = app.label,
                        originalFilePath = iconFile.absolutePath,
                        thumbCacheKey = thumbFile.absolutePath,
                        sha256 = sha,
                        dHash = dHash,
                        width = 512,
                        height = 512,
                        origin = "NATIVE_REDRAW"
                    )
                )
                newBindings.add(
                    BindingRuleEntity(
                        ruleId = UUID.randomUUID().toString(),
                        projectId = pid,
                        iconId = iconId,
                        componentInfo = app.componentInfo,
                        isDynamicCalendar = app.label.contains("日历") || app.packageName.contains("calendar"),
                        matchConfidence = 1.0f,
                        packageName = app.packageName,
                        isActive = true
                    )
                )
            }
            if (newIcons.isNotEmpty()) {
                repository.upsertIcons(newIcons)
                repository.upsertBindings(newBindings)
                _snackbarMessages.tryEmit("已提取并重绘 ${newIcons.size} 个原生图标")
            }
        }
    }

    fun redrawSingleAppAndBind(app: AppEntryEntity) {
        val pid = _activeProjectId.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val bmp = AppScannerEngine.extractNativeAppIcon(getApplication(), app, preferForegroundLayer = true)
            if (bmp == null) {
                _snackbarMessages.tryEmit("未能提取 ${app.label} 的原生图标")
                return@launch
            }
            recordUndo("提取并重绘 ${app.label}")
            val iconId = UUID.randomUUID().toString()
            val (iconFile, thumbFile) = repository.fileVault.saveNormalizedIconAndThumb(pid, iconId, bmp)
            val sha = IconProcessor.computeSha256Png(bmp)
            val dHash = IconProcessor.computeDHash(bmp)
            bmp.recycle()

            val icon = IconAssetEntity(
                iconId = iconId,
                projectId = pid,
                sanitizedResName = PreFlightSanitizer.sanitizeName("ic_${app.packageName.substringAfterLast('.')}"),
                displayName = app.label,
                originalFilePath = iconFile.absolutePath,
                thumbCacheKey = thumbFile.absolutePath,
                sha256 = sha,
                dHash = dHash,
                width = 512,
                height = 512,
                origin = "NATIVE_REDRAW"
            )
            repository.upsertIcons(listOf(icon))
            repository.bindComponentToIcon(
                projectId = pid,
                iconId = iconId,
                componentInfo = app.componentInfo,
                isDynamicCalendar = app.label.contains("日历") || app.packageName.contains("calendar"),
                confidence = 1.0f
            )
            _snackbarMessages.tryEmit("已提取原生图标并绑定 ${app.label}")
        }
    }

    fun bindAppToIcon(app: AppEntryEntity, icon: IconAssetEntity, isDynamicCalendar: Boolean = false) {
        val pid = _activeProjectId.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            recordUndo("绑定 ${app.label}")
            repository.bindComponentToIcon(pid, icon.iconId, app.componentInfo, isDynamicCalendar, 1.0f)
            _snackbarMessages.tryEmit("已将 ${app.label} 绑定至 ${icon.sanitizedResName}")
        }
    }

    fun activateCandidateForApp(
        app: AppEntryEntity,
        icon: IconAssetEntity,
        candidateRule: BindingRuleEntity?,
        isDynamicCalendar: Boolean = false
    ) {
        val pid = _activeProjectId.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            recordUndo("切换 ${app.label} 候选图标")
            repository.activateCandidateForApp(pid, app, icon, candidateRule, isDynamicCalendar)
            val packHint = candidateRule?.sourcePackName?.ifBlank { icon.sourcePackName }.orEmpty()
            val suffix = if (packHint.isNotBlank()) "（来自 $packHint）" else ""
            _snackbarMessages.tryEmit("已切换 ${app.label} 为 ${icon.displayName}$suffix")
        }
    }

    fun togglePackEnabled(packId: String, isEnabled: Boolean) {
        val pid = _activeProjectId.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            repository.togglePackEnabled(packId, isEnabled)
            val pack = repository.getPackById(packId)
            val name = pack?.displayName ?: "该资源组"
            _snackbarMessages.tryEmit(if (isEnabled) "已启用「$name」，其图标与规则将出现在候选列表中" else "已禁用「$name」，将隐藏其图标与映射候选")
        }
    }

    fun clearConsolidatedPack() {
        val pid = _activeProjectId.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            repository.clearProjectConsolidatedPack(pid)
            _consolidatedSummary.value = null
            _snackbarMessages.tryEmit("已清空当前工程的汇总完整包缓存")
        }
    }

    fun deletePackGroup(packId: String) {
        val pid = _activeProjectId.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val pack = repository.getPackById(packId)
            recordUndo("删除图标包分组 ${pack?.displayName.orEmpty()}")
            val editingId = _editingIconId.value
            if (editingId != null && icons.value.any { it.iconId == editingId && it.packId == packId }) {
                _editingIconId.value = null
            }
            repository.deletePackGroup(pid, packId)
            _snackbarMessages.tryEmit("已删除图标包分组「${pack?.displayName ?: packId}」及本地资源")
        }
    }

    fun exportPackGroupArchive(packId: String) {
        val pid = _activeProjectId.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val pack = repository.getPackById(packId) ?: return@launch
            val packIcons = repository.getIconsByPack(pid, packId)
            if (packIcons.isEmpty()) {
                _snackbarMessages.tryEmit("该图标包分组内暂无可导出的图标")
                return@launch
            }
            val packBindings = repository.getBindingsByPack(pid, packId)
            val zipFile = ProjectArchiveEngine.exportPackGroupArchive(
                pack = pack,
                icons = packIcons,
                bindings = packBindings,
                fileVault = repository.fileVault
            )
            _readyExportedPackFile.tryEmit(zipFile)
            _snackbarMessages.tryEmit("已生成分组资源包：${zipFile.name}（${packIcons.size} 图 / ${packBindings.size} 条映射）")
        }
    }

    fun addCustomComponentRule(iconId: String, componentInfo: String, isDynamicCalendar: Boolean) {
        val pid = _activeProjectId.value ?: return
        val trimmed = componentInfo.trim()
        if (trimmed.isBlank()) return
        val normalized = when {
            trimmed.startsWith("ComponentInfo{") -> trimmed
            trimmed.contains('/') -> "ComponentInfo{$trimmed}"
            else -> {
                val matched = apps.value.firstOrNull { it.packageName.equals(trimmed, ignoreCase = true) }
                matched?.componentInfo ?: "ComponentInfo{$trimmed/$trimmed.MainActivity}"
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            recordUndo("添加包名映射")
            repository.bindComponentToIcon(pid, iconId, normalized, isDynamicCalendar, 1.0f)
            _snackbarMessages.tryEmit("已添加映射：$normalized")
        }
    }

    fun renameIconAsset(iconId: String, displayName: String, resName: String) {
        val icon = icons.value.firstOrNull { it.iconId == iconId } ?: return
        val cleanDisplay = displayName.trim().ifBlank { icon.displayName }
        val cleanRes = PreFlightSanitizer.sanitizeName(resName.ifBlank { cleanDisplay })
        viewModelScope.launch(Dispatchers.IO) {
            repository.upsertIcons(listOf(icon.copy(displayName = cleanDisplay, sanitizedResName = cleanRes)))
            _snackbarMessages.tryEmit("已更新资源名称：$cleanRes")
        }
    }

    fun removeBindingRule(ruleId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            recordUndo("删除匹配规则")
            repository.deleteBinding(ruleId)
        }
    }

    fun addFutureApp(label: String, packageName: String, activityName: String) {
        val pid = _activeProjectId.value ?: return
        if (packageName.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            repository.addFutureApp(pid, label, packageName, activityName)
            _snackbarMessages.tryEmit("已添加未来应用：$label")
        }
    }

    fun importExternalAppsManifest(uri: Uri) {
        val pid = _activeProjectId.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val text = getApplication<Application>().contentResolver.openInputStream(uri)?.bufferedReader()?.readText()
                ?: return@launch
            val parsed = AppScannerEngine.parseExternalAppFilterOrJson(text, pid)
            if (parsed.isNotEmpty()) {
                repository.upsertApps(parsed)
                _snackbarMessages.tryEmit("已导入 ${parsed.size} 个目标应用条目")
            } else {
                _snackbarMessages.tryEmit("未解析到有效的 ComponentInfo 条目")
            }
        }
    }

    fun exportUnadaptedManifest() {
        val proj = activeProject.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val bound = bindings.value.filter { it.isActive }.map { it.componentInfo }.toSet()
            val file = PackExportGenerators.exportUnadaptedManifest(proj, apps.value, bound, repository.fileVault)
            _readyShareFile.tryEmit(file to "text/xml")
            _snackbarMessages.tryEmit("已生成未适配清单：${file.name}")
        }
    }

    // --- Tab 2: Icons & Deduplication ---

    fun enqueueImportUri(uri: Uri) {
        enqueueImportUris(listOf(uri))
    }

    fun enqueueImportUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val pid = _activeProjectId.value ?: return
        val appCtx = getApplication<Application>()
        val uriStrings = uris.map { it.toString() }.toTypedArray()
        val fileNames = uris.mapIndexed { idx, uri ->
            resolveDisplayName(appCtx, uri) ?: "import_pack_${idx + 1}.zip"
        }.toTypedArray()

        val req = OneTimeWorkRequestBuilder<ImportPackWorker>()
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setInputData(
                workDataOf(
                    ImportPackWorker.KEY_PROJECT_ID to pid,
                    ImportPackWorker.KEY_URIS to uriStrings,
                    ImportPackWorker.KEY_FILE_NAMES to fileNames,
                    ImportPackWorker.KEY_AUTO_CONSOLIDATE to true
                )
            )
            .build()

        val label = if (fileNames.size == 1) fileNames.first() else "${fileNames.size} 个图标资源文件"
        workManager.enqueueUniqueWork("iconcraft_import", ExistingWorkPolicy.REPLACE, req)
        viewModelScope.launch {
            workManager.getWorkInfoByIdFlow(req.id).collect { info ->
                if (info == null) return@collect
                when (info.state) {
                    WorkInfo.State.ENQUEUED, WorkInfo.State.RUNNING -> {
                        _importState.value = WorkerProgressState(
                            isRunning = true,
                            progress = info.progress.getInt(ImportPackWorker.KEY_PROGRESS, 5),
                            message = info.progress.getString(ImportPackWorker.KEY_MESSAGE) ?: "正在 8 线程导入 $label…"
                        )
                    }
                    WorkInfo.State.SUCCEEDED -> {
                        _importState.value = WorkerProgressState(isRunning = false, progress = 100)
                        refreshConsolidatedSummary(pid)
                        _snackbarMessages.tryEmit(info.outputData.getString(ImportPackWorker.KEY_MESSAGE) ?: "导入与汇总整理完成")
                    }
                    WorkInfo.State.FAILED, WorkInfo.State.CANCELLED -> {
                        _importState.value = WorkerProgressState(isRunning = false)
                        _snackbarMessages.tryEmit(info.outputData.getString(ImportPackWorker.KEY_MESSAGE) ?: "导入失败")
                    }
                    else -> Unit
                }
            }
        }
    }

    fun consolidateAndBuildMasterPack() {
        val pid = _activeProjectId.value ?: return
        val proj = activeProject.value ?: return
        if (_consolidationState.value.isRunning || _importState.value.isRunning) return
        viewModelScope.launch {
            _consolidationState.value = WorkerProgressState(isRunning = true, progress = 5, message = "正在启动 8 线程整理与去重…")
            runCatching {
                ConsolidationEngine.consolidateAndBuildMasterPackSuspend(
                    project = proj,
                    repository = repository,
                    onProgress = { pct, msg ->
                        _consolidationState.value = WorkerProgressState(
                            isRunning = true,
                            progress = pct,
                            message = msg
                        )
                    }
                )
            }.onSuccess { summary ->
                _consolidatedSummary.value = summary
                _consolidationState.value = WorkerProgressState(isRunning = false, progress = 100)
                _snackbarMessages.tryEmit(
                    "汇总包整理完成：${summary.finalIconCount} 枚图标（清理 ${summary.duplicateIconsRemoved} 个重复），${summary.finalActiveRuleCount} 条生效规则"
                )
            }.onFailure { err ->
                _consolidationState.value = WorkerProgressState(isRunning = false)
                _snackbarMessages.tryEmit("汇总整理失败：${err.message ?: "未知错误"}")
            }
        }
    }

    fun findDuplicateClusters(): List<DuplicateCluster> = computeDuplicateClusters(icons.value)

    fun scanDuplicatesAsync() {
        if (_isScanningDuplicates.value) return
        val snapshot = icons.value
        viewModelScope.launch {
            _isScanningDuplicates.value = true
            val clusters = withContext(Dispatchers.Default) {
                computeDuplicateClusters(snapshot)
            }
            _duplicateClusters.value = clusters
            _isScanningDuplicates.value = false
        }
    }

    fun dismissDuplicateClusters() {
        _duplicateClusters.value = null
    }

    fun mergeDuplicateCluster(cluster: DuplicateCluster) {
        val pid = _activeProjectId.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            recordUndo("合并重复图标")
            val dupIds = cluster.duplicates.map { it.iconId }.toSet()
            val reassigned = bindings.value.filter { dupIds.contains(it.iconId) }
                .map { it.copy(iconId = cluster.primaryIcon.iconId) }
            if (reassigned.isNotEmpty()) {
                repository.upsertBindings(reassigned)
            }
            repository.deleteIcons(pid, dupIds.toList())
            if (_duplicateClusters.value != null) {
                val refreshedIcons = repository.getIcons(pid)
                _duplicateClusters.value = withContext(Dispatchers.Default) {
                    computeDuplicateClusters(refreshedIcons)
                }
            }
            _snackbarMessages.tryEmit("已保留 ${cluster.primaryIcon.sanitizedResName} 并清理 ${dupIds.size} 个重复图标")
        }
    }

    fun mergeAllDuplicates() {
        val pid = _activeProjectId.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val clusters = _duplicateClusters.value ?: withContext(Dispatchers.Default) {
                computeDuplicateClusters(icons.value)
            }
            if (clusters.isEmpty()) {
                _duplicateClusters.value = null
                _snackbarMessages.tryEmit("未检测到重复或高度相似图标")
                return@launch
            }
            recordUndo("一键全部去重")
            val toDelete = mutableListOf<String>()
            val reassigned = mutableListOf<BindingRuleEntity>()
            val currentBindings = bindings.value

            for (c in clusters) {
                val dupIds = c.duplicates.map { it.iconId }.toSet()
                toDelete.addAll(dupIds)
                currentBindings.filter { dupIds.contains(it.iconId) }.forEach { b ->
                    reassigned.add(b.copy(iconId = c.primaryIcon.iconId))
                }
            }
            if (reassigned.isNotEmpty()) repository.upsertBindings(reassigned)
            repository.deleteIcons(pid, toDelete)
            _duplicateClusters.value = null
            _snackbarMessages.tryEmit("去重完成：清理 ${toDelete.size} 个重复图标并无缝迁移规则")
        }
    }

    fun batchApplyRecipeOverride(iconIds: List<String>, recipe: CraftRecipe) {
        viewModelScope.launch(Dispatchers.IO) {
            recordUndo("批量应用自定义配方")
            repository.updateIconOverrides(iconIds, hasOverride = true, recipeJson = recipe.toJson())
            _snackbarMessages.tryEmit("已为 ${iconIds.size} 个图标写入独立配方")
        }
    }

    fun batchResetToGlobalRecipe(iconIds: List<String>) {
        viewModelScope.launch(Dispatchers.IO) {
            recordUndo("批量重置为全局配方")
            repository.updateIconOverrides(iconIds, hasOverride = false, recipeJson = null)
            _snackbarMessages.tryEmit("已将 ${iconIds.size} 个图标重置为全局配方")
        }
    }

    fun batchUnbindIcons(iconIds: List<String>) {
        val pid = _activeProjectId.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            recordUndo("批量解绑图标")
            repository.deleteBindingsByIconIds(pid, iconIds)
            _snackbarMessages.tryEmit("已解除 ${iconIds.size} 个图标的绑定规则")
        }
    }

    fun batchDeleteIcons(iconIds: List<String>) {
        val pid = _activeProjectId.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            recordUndo("批量删除图标")
            if (_editingIconId.value in iconIds) _editingIconId.value = null
            repository.deleteIcons(pid, iconIds)
            _snackbarMessages.tryEmit("已删除 ${iconIds.size} 个图标")
        }
    }

    // --- Tab 3: Craft Recipe & Export ---

    fun updateActiveRecipe(recipe: CraftRecipe, recordHistory: Boolean = true) {
        val pid = _activeProjectId.value ?: return
        val targetIconId = _editingIconId.value
        viewModelScope.launch(Dispatchers.IO) {
            if (recordHistory) {
                recordUndo(if (targetIconId == null) "调整全局配方" else "调整单图覆盖")
            }
            if (targetIconId == null) {
                val proj = repository.getProject(pid) ?: return@launch
                repository.updateProject(proj.copy(globalCraftRecipeJson = recipe.toJson()))
            } else {
                repository.updateIconOverrides(listOf(targetIconId), hasOverride = true, recipeJson = recipe.toJson())
            }
        }
    }

    fun resetEditingIconToGlobal() {
        val iconId = _editingIconId.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            recordUndo("重置单图为全局配方")
            repository.updateIconOverrides(listOf(iconId), hasOverride = false, recipeJson = null)
            _snackbarMessages.tryEmit("已重置为全局配方")
        }
    }

    fun autoTrimSingleIcon(iconId: String) {
        val pid = _activeProjectId.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val icon = icons.value.firstOrNull { it.iconId == iconId } ?: return@launch
            val bmp = repository.fileVault.loadBitmap(icon.originalFilePath) ?: return@launch
            val trimmed = IconProcessor.autoTrimAndNormalize(bmp, 512, safePaddingRatio = 0.06f)
            bmp.recycle()
            val (iconFile, thumbFile) = repository.fileVault.saveNormalizedIconAndThumb(pid, iconId, trimmed)
            val sha = IconProcessor.computeSha256Png(trimmed)
            val dHash = IconProcessor.computeDHash(trimmed)
            trimmed.recycle()
            repository.upsertIcons(
                listOf(
                    icon.copy(
                        originalFilePath = iconFile.absolutePath,
                        thumbCacheKey = thumbFile.absolutePath,
                        sha256 = sha,
                        dHash = dHash
                    )
                )
            )
            _snackbarMessages.tryEmit("已自动裁除 ${icon.displayName} 边缘透明留白")
        }
    }

    fun bakeCropToIcon(iconId: String, recipe: CraftRecipe) {
        val pid = _activeProjectId.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val icon = icons.value.firstOrNull { it.iconId == iconId } ?: return@launch
            val src = repository.fileVault.loadBitmap(icon.originalFilePath) ?: return@launch
            val zoom = recipe.cropZoom.coerceIn(1.0f, 2.2f)
            val cropW = (src.width / zoom).toInt().coerceAtLeast(1)
            val cropH = (src.height / zoom).toInt().coerceAtLeast(1)
            val left = ((src.width - cropW) / 2).coerceIn(0, src.width - 1)
            val top = ((src.height - cropH) / 2).coerceIn(0, src.height - 1)

            val cropped = android.graphics.Bitmap.createBitmap(512, 512, android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(cropped)
            val dstSize = 512f * recipe.foregroundScale.coerceIn(0.45f, 1.25f)
            val cx = 256f + 512f * recipe.offsetX
            val cy = 256f + 512f * recipe.offsetY
            val dstRect = android.graphics.RectF(cx - dstSize / 2f, cy - dstSize / 2f, cx + dstSize / 2f, cy + dstSize / 2f)
            val srcRect = android.graphics.Rect(left, top, (left + cropW).coerceAtMost(src.width), (top + cropH).coerceAtMost(src.height))
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(src, srcRect, dstRect, paint)
            src.recycle()

            val (iconFile, thumbFile) = repository.fileVault.saveNormalizedIconAndThumb(pid, iconId, cropped)
            val sha = IconProcessor.computeSha256Png(cropped)
            val dHash = IconProcessor.computeDHash(cropped)
            cropped.recycle()

            recordUndo("固化裁剪与缩放")
            val resetRecipe = recipe.copy(cropZoom = 1.0f, foregroundScale = 0.80f, offsetX = 0f, offsetY = 0f)
            repository.upsertIcons(
                listOf(
                    icon.copy(
                        originalFilePath = iconFile.absolutePath,
                        thumbCacheKey = thumbFile.absolutePath,
                        sha256 = sha,
                        dHash = dHash,
                        hasCustomOverride = true,
                        overrideRecipeJson = resetRecipe.toJson()
                    )
                )
            )
            _snackbarMessages.tryEmit("已将裁剪与缩放结果固化到原图，随时适配各种自适应形状")
        }
    }

    fun updateProjectMetadata(
        name: String,
        packageName: String,
        versionCode: Int,
        versionName: String,
        author: String,
        exportResolutionPx: Int
    ) {
        val proj = activeProject.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            repository.updateProject(
                proj.copy(
                    name = name.trim().ifBlank { proj.name },
                    packageName = packageName.trim().ifBlank { proj.packageName },
                    versionCode = versionCode.coerceAtLeast(1),
                    versionName = versionName.trim().ifBlank { "1.0.0" },
                    author = author.trim().ifBlank { "IconCraft" },
                    exportResolutionPx = exportResolutionPx
                )
            )
            _snackbarMessages.tryEmit("已保存导出配置")
        }
    }

    fun enqueueBuildExport(format: ExportFormat) {
        val pid = _activeProjectId.value ?: return
        val req = OneTimeWorkRequestBuilder<BuildExportWorker>()
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setInputData(
                workDataOf(
                    BuildExportWorker.KEY_PROJECT_ID to pid,
                    BuildExportWorker.KEY_FORMAT to format.name
                )
            )
            .build()

        workManager.enqueueUniqueWork("iconcraft_export", ExistingWorkPolicy.REPLACE, req)
        viewModelScope.launch {
            workManager.getWorkInfoByIdFlow(req.id).collect { info ->
                if (info == null) return@collect
                when (info.state) {
                    WorkInfo.State.ENQUEUED, WorkInfo.State.RUNNING -> {
                        _exportState.value = _exportState.value.copy(
                            isRunning = true,
                            progress = info.progress.getInt(BuildExportWorker.KEY_PROGRESS, 5),
                            message = info.progress.getString(BuildExportWorker.KEY_MESSAGE) ?: "正在构建 ${format.title}…"
                        )
                    }
                    WorkInfo.State.SUCCEEDED -> {
                        val outPath = info.outputData.getString(BuildExportWorker.KEY_OUT_PATH).orEmpty()
                        val outName = info.outputData.getString(BuildExportWorker.KEY_OUT_NAME).orEmpty()
                        val outSize = info.outputData.getLong(BuildExportWorker.KEY_OUT_SIZE, 0L)
                        val sha = info.outputData.getString(BuildExportWorker.KEY_SHA_SHORT).orEmpty()
                        val iconCount = info.outputData.getInt(BuildExportWorker.KEY_ICON_COUNT, 0)
                        val bindCount = info.outputData.getInt(BuildExportWorker.KEY_BINDING_COUNT, 0)
                        val vCode = info.outputData.getInt(BuildExportWorker.KEY_VERSION_CODE, 1)

                        val result = ExportResult(
                            format = format,
                            filePath = outPath,
                            fileName = outName,
                            sizeBytes = outSize,
                            sha256Short = sha,
                            iconCount = iconCount,
                            bindingCount = bindCount,
                            versionCodeUsed = vCode
                        )
                        _exportState.value = WorkerProgressState(
                            isRunning = false,
                            progress = 100,
                            message = "${format.title} 构建完成",
                            lastExportResult = result
                        )
                        _snackbarMessages.tryEmit("${format.title} 生成成功（$outName）")
                    }
                    WorkInfo.State.FAILED, WorkInfo.State.CANCELLED -> {
                        _exportState.value = _exportState.value.copy(
                            isRunning = false,
                            message = info.outputData.getString(BuildExportWorker.KEY_MESSAGE) ?: "构建失败"
                        )
                        _snackbarMessages.tryEmit(_exportState.value.message)
                    }
                    else -> Unit
                }
            }
        }
    }

    fun getCurrentEffectiveRecipe(): CraftRecipe {
        val proj = activeProject.value ?: return CraftPresets.FLYME_ALIVE
        val global = CraftRecipe.fromJson(proj.globalCraftRecipeJson)
        val iconId = _editingIconId.value ?: return global
        val icon = icons.value.firstOrNull { it.iconId == iconId } ?: return global
        return if (icon.hasCustomOverride && !icon.overrideRecipeJson.isNullOrBlank()) {
            CraftRecipe.fromJson(icon.overrideRecipeJson)
        } else global
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')
    }

    companion object {
        fun computeDuplicateClusters(allIcons: List<IconAssetEntity>): List<DuplicateCluster> {
            if (allIcons.size < 2) return emptyList()
            val visited = HashSet<String>(allIcons.size)
            val clusters = mutableListOf<DuplicateCluster>()

            // 1. O(N) exact SHA-256 hash grouping
            val bySha = allIcons.filter { it.sha256.isNotBlank() }.groupBy { it.sha256 }
            for ((_, group) in bySha) {
                if (group.size > 1) {
                    val sorted = group.sortedByDescending { it.width * it.height }
                    sorted.forEach { visited.add(it.iconId) }
                    clusters.add(DuplicateCluster(sorted.first(), sorted.drop(1), "文件完全一致"))
                }
            }

            // 2. Pigeonhole 6-band 10-bit LSH over 64-bit dHash (guarantees finding every pair with Hamming distance <= 5)
            // Skip zero / ultra-low-entropy dHash (e.g. solid flat-color images) since lacking luminance gradients makes Hamming-5 meaningless across different colors.
            val remaining = allIcons.filter {
                !visited.contains(it.iconId) &&
                    it.dHash != 0L &&
                    java.lang.Long.bitCount(it.dHash) >= 4
            }
            if (remaining.size < 2) return clusters

            val bandTables = Array(6) { HashMap<Int, MutableList<IconAssetEntity>>() }
            for (icon in remaining) {
                for (band in 0 until 6) {
                    val key = ((icon.dHash ushr (band * 10)) and 0x3FFL).toInt()
                    bandTables[band].getOrPut(key) { mutableListOf() }.add(icon)
                }
            }

            for (a in remaining) {
                if (visited.contains(a.iconId)) continue
                val candidates = LinkedHashMap<String, IconAssetEntity>()
                for (band in 0 until 6) {
                    val key = ((a.dHash ushr (band * 10)) and 0x3FFL).toInt()
                    val bucket = bandTables[band][key] ?: continue
                    for (b in bucket) {
                        if (b.iconId != a.iconId && !visited.contains(b.iconId)) {
                            candidates[b.iconId] = b
                        }
                    }
                }
                val group = mutableListOf(a)
                for (b in candidates.values) {
                    if (IconProcessor.hammingDistance(a.dHash, b.dHash) <= 5) {
                        group.add(b)
                    }
                }
                if (group.size > 1) {
                    val sorted = group.sortedByDescending { it.width * it.height }
                    sorted.forEach { visited.add(it.iconId) }
                    clusters.add(DuplicateCluster(sorted.first(), sorted.drop(1), "视觉内容相似"))
                }
            }
            return clusters
        }
    }
}
