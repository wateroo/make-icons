package com.example.data.repository

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import com.example.data.local.AppEntryEntity
import com.example.data.local.BindingRuleEntity
import com.example.data.local.FileVault
import com.example.data.local.IconAssetEntity
import com.example.data.local.IconCraftDao
import com.example.data.local.IconCraftDatabase
import com.example.data.local.IconPackEntity
import com.example.data.local.ProjectEntity
import com.example.data.model.BindingSnapshot
import com.example.data.model.CraftPresets
import com.example.data.model.WorkspaceSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.util.UUID

class IconCraftRepository(
    context: Context,
    private val dao: IconCraftDao = IconCraftDatabase.getInstance(context).iconCraftDao(),
    val fileVault: FileVault = FileVault(context)
) {

    fun observeProjects(): Flow<List<ProjectEntity>> = dao.observeProjects()

    fun observeProject(projectId: String): Flow<ProjectEntity?> = dao.observeProject(projectId)

    fun observeApps(projectId: String): Flow<List<AppEntryEntity>> = dao.observeApps(projectId)

    fun observePacks(projectId: String): Flow<List<IconPackEntity>> = dao.observePacks(projectId)

    fun observeIcons(projectId: String): Flow<List<IconAssetEntity>> = dao.observeIcons(projectId)

    fun observeBindings(projectId: String): Flow<List<BindingRuleEntity>> = dao.observeBindings(projectId)

    suspend fun getProject(projectId: String): ProjectEntity? = dao.getProject(projectId)

    suspend fun getApps(projectId: String): List<AppEntryEntity> = dao.getApps(projectId)

    suspend fun getPacks(projectId: String): List<IconPackEntity> = dao.getPacks(projectId)

    suspend fun getPackById(packId: String): IconPackEntity? = dao.getPackById(packId)

    suspend fun getIcons(projectId: String): List<IconAssetEntity> = dao.getIcons(projectId)

    suspend fun getIconsByPack(projectId: String, packId: String): List<IconAssetEntity> =
        dao.getIconsByPack(projectId, packId)

    suspend fun getBindings(projectId: String): List<BindingRuleEntity> = dao.getBindings(projectId)

    suspend fun getBindingsByPack(projectId: String, packId: String): List<BindingRuleEntity> =
        dao.getBindingsByPack(projectId, packId)

    suspend fun ensureInitialProject(): ProjectEntity = withContext(Dispatchers.IO) {
        val existing = dao.getLatestProject()
        if (existing != null) return@withContext existing

        val projectId = UUID.randomUUID().toString()
        val project = ProjectEntity(
            projectId = projectId,
            name = "灵动超椭圆首发包",
            packageName = "com.iconcraft.pack.flymealive",
            versionCode = 1,
            versionName = "1.0.0",
            author = "图标工坊",
            exportResolutionPx = 288,
            globalCraftRecipeJson = CraftPresets.FLYME_ALIVE.toJson()
        )
        dao.upsertProject(project)
        seedStarterIcons(projectId)
        project
    }

    private suspend fun seedStarterIcons(projectId: String) {
        val starters = listOf(
            StarterSeed("ic_phone", "电话", 0xFF10B981.toInt(), "PHONE"),
            StarterSeed("ic_messages", "信息", 0xFF2563EB.toInt(), "CHAT"),
            StarterSeed("ic_camera", "相机", 0xFF334155.toInt(), "CAMERA"),
            StarterSeed("ic_gallery", "相册", 0xFFF59E0B.toInt(), "GALLERY"),
            StarterSeed("ic_browser", "浏览器", 0xFF0EA5E9.toInt(), "GLOBE"),
            StarterSeed("ic_settings", "设置", 0xFF64748B.toInt(), "GEAR"),
            StarterSeed("ic_calendar", "日历", 0xFFEF4444.toInt(), "CALENDAR"),
            StarterSeed("ic_music", "音乐", 0xFFEC4899.toInt(), "MUSIC"),
            StarterSeed("ic_notes", "便签", 0xFFEAB308.toInt(), "NOTE"),
            StarterSeed("ic_clock", "时钟", 0xFF4F46E5.toInt(), "CLOCK"),
            StarterSeed("ic_wallet", "钱包", 0xFF0284C7.toInt(), "WALLET"),
            StarterSeed("ic_files", "文件", 0xFFF97316.toInt(), "FOLDER")
        )
        val entities = starters.map { seed ->
            val iconId = UUID.randomUUID().toString()
            val bitmap = renderStarterGlyph(seed.color, seed.glyphType)
            val (iconFile, thumbFile) = fileVault.saveNormalizedIconAndThumb(projectId, iconId, bitmap)
            val bytes = iconFile.readBytes()
            val sha = MessageDigest.getInstance("SHA-256").digest(bytes)
                .joinToString("") { "%02x".format(it) }
            val dHash = computeSimpleDHash(bitmap)
            bitmap.recycle()
            IconAssetEntity(
                iconId = iconId,
                projectId = projectId,
                sanitizedResName = seed.resName,
                displayName = seed.label,
                originalFilePath = iconFile.absolutePath,
                thumbCacheKey = thumbFile.absolutePath,
                sha256 = sha,
                dHash = dHash,
                width = 512,
                height = 512,
                origin = "BUILT_IN"
            )
        }
        dao.upsertIcons(entities)
    }

    private data class StarterSeed(val resName: String, val label: String, val color: Int, val glyphType: String)

    private fun renderStarterGlyph(accent: Int, glyphType: String): Bitmap {
        val size = 512
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent
            style = Paint.Style.FILL
        }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 28f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val fillWhite = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        when (glyphType) {
            "CAMERA" -> {
                canvas.drawRoundRect(RectF(88f, 144f, 424f, 384f), 44f, 44f, p)
                canvas.drawRoundRect(RectF(186f, 104f, 326f, 152f), 20f, 20f, p)
                canvas.drawCircle(256f, 264f, 68f, stroke)
                canvas.drawCircle(362f, 196f, 14f, fillWhite)
            }
            "CHAT" -> {
                canvas.drawRoundRect(RectF(84f, 108f, 428f, 360f), 68f, 68f, p)
                canvas.drawCircle(186f, 234f, 20f, fillWhite)
                canvas.drawCircle(256f, 234f, 20f, fillWhite)
                canvas.drawCircle(326f, 234f, 20f, fillWhite)
            }
            "CLOCK" -> {
                canvas.drawCircle(256f, 256f, 168f, p)
                canvas.drawLine(256f, 256f, 256f, 154f, stroke)
                canvas.drawLine(256f, 256f, 336f, 296f, stroke)
            }
            "GLOBE" -> {
                canvas.drawCircle(256f, 256f, 166f, p)
                canvas.drawOval(RectF(168f, 96f, 344f, 416f), stroke)
                canvas.drawLine(96f, 256f, 416f, 256f, stroke)
            }
            "CALENDAR" -> {
                canvas.drawRoundRect(RectF(96f, 112f, 416f, 412f), 42f, 42f, p)
                canvas.drawLine(176f, 84f, 176f, 142f, stroke)
                canvas.drawLine(336f, 84f, 336f, 142f, stroke)
                canvas.drawLine(128f, 204f, 384f, 204f, stroke)
            }
            "MUSIC" -> {
                canvas.drawCircle(256f, 256f, 168f, p)
                canvas.drawCircle(206f, 314f, 34f, fillWhite)
                canvas.drawCircle(312f, 290f, 34f, fillWhite)
                canvas.drawLine(238f, 314f, 238f, 168f, stroke)
                canvas.drawLine(344f, 290f, 344f, 150f, stroke)
                canvas.drawLine(238f, 168f, 344f, 150f, stroke)
            }
            "FOLDER" -> {
                canvas.drawRoundRect(RectF(88f, 118f, 232f, 196f), 24f, 24f, p)
                canvas.drawRoundRect(RectF(88f, 154f, 424f, 392f), 38f, 38f, p)
                canvas.drawLine(148f, 260f, 364f, 260f, stroke)
            }
            else -> {
                canvas.drawRoundRect(RectF(104f, 104f, 408f, 408f), 86f, 86f, p)
                canvas.drawCircle(256f, 256f, 76f, stroke)
            }
        }
        return bmp
    }

    private fun computeSimpleDHash(bitmap: Bitmap): Long {
        val scaled = Bitmap.createScaledBitmap(bitmap, 9, 8, true)
        var hash = 0L
        var bit = 0
        for (y in 0 until 8) {
            for (x in 0 until 8) {
                val p1 = scaled.getPixel(x, y)
                val p2 = scaled.getPixel(x + 1, y)
                val g1 = (Color.red(p1) * 30 + Color.green(p1) * 59 + Color.blue(p1) * 11)
                val g2 = (Color.red(p2) * 30 + Color.green(p2) * 59 + Color.blue(p2) * 11)
                if (g1 > g2) hash = hash or (1L shl bit)
                bit++
            }
        }
        scaled.recycle()
        return hash
    }

    suspend fun createProject(name: String, packageName: String, author: String): ProjectEntity {
        val project = ProjectEntity(
            projectId = UUID.randomUUID().toString(),
            name = name.ifBlank { "未命名图标包" },
            packageName = packageName.ifBlank { "com.iconcraft.pack.custom" },
            versionCode = 1,
            versionName = "1.0.0",
            author = author.ifBlank { "IconCraft" },
            exportResolutionPx = 288,
            globalCraftRecipeJson = CraftPresets.FLYME_ALIVE.toJson()
        )
        dao.upsertProject(project)
        seedStarterIcons(project.projectId)
        return project
    }

    suspend fun cloneProject(sourceProjectId: String, newName: String): ProjectEntity? =
        withContext(Dispatchers.IO) {
            val source = dao.getProject(sourceProjectId) ?: return@withContext null
            val newId = UUID.randomUUID().toString()
            val cloned = source.copy(
                projectId = newId,
                name = newName,
                packageName = "${source.packageName}.copy",
                versionCode = 1,
                updatedAt = System.currentTimeMillis()
            )
            dao.upsertProject(cloned)

            val srcApps = dao.getApps(sourceProjectId)
            if (srcApps.isNotEmpty()) {
                dao.upsertApps(srcApps.map { it.copy(appId = UUID.randomUUID().toString(), projectId = newId) })
            }

            val srcPacks = dao.getPacks(sourceProjectId)
            val packIdMap = mutableMapOf<String, String>()
            val packSlugMap = mutableMapOf<String, String>()
            val clonedPacks = srcPacks.map { pack ->
                val newPackId = UUID.randomUUID().toString()
                packIdMap[pack.packId] = newPackId
                packSlugMap[pack.packId] = pack.sanitizedFolderName
                val newDir = fileVault.packDir(newId, pack.sanitizedFolderName)
                pack.copy(
                    packId = newPackId,
                    projectId = newId,
                    localDirPath = newDir.absolutePath
                )
            }
            if (clonedPacks.isNotEmpty()) dao.upsertPacks(clonedPacks)

            val iconIdMap = mutableMapOf<String, String>()
            val srcIcons = dao.getIcons(sourceProjectId)
            val clonedIcons = srcIcons.map { icon ->
                val newIconId = UUID.randomUUID().toString()
                iconIdMap[icon.iconId] = newIconId
                val newPackId = icon.packId?.let { packIdMap[it] }
                val packSlug = icon.packId?.let { packSlugMap[it] }
                val bmp = fileVault.loadBitmap(icon.originalFilePath)
                if (bmp != null) {
                    val (newIconFile, newThumbFile) = fileVault.saveNormalizedIconAndThumb(
                        projectId = newId,
                        iconId = newIconId,
                        bitmap512 = bmp,
                        packFolderSlug = packSlug,
                        preferredFileName = if (packSlug != null) icon.sanitizedResName else null
                    )
                    bmp.recycle()
                    icon.copy(
                        iconId = newIconId,
                        projectId = newId,
                        packId = newPackId,
                        originalFilePath = newIconFile.absolutePath,
                        thumbCacheKey = newThumbFile.absolutePath
                    )
                } else {
                    icon.copy(iconId = newIconId, projectId = newId, packId = newPackId)
                }
            }
            if (clonedIcons.isNotEmpty()) dao.upsertIcons(clonedIcons)

            val srcBindings = dao.getBindings(sourceProjectId)
            val clonedBindings = srcBindings.mapNotNull { rule ->
                val mappedIcon = iconIdMap[rule.iconId] ?: return@mapNotNull null
                rule.copy(
                    ruleId = UUID.randomUUID().toString(),
                    projectId = newId,
                    iconId = mappedIcon,
                    packId = rule.packId?.let { packIdMap[it] }
                )
            }
            if (clonedBindings.isNotEmpty()) dao.upsertBindings(clonedBindings)

            cloned
        }

    suspend fun updateProject(project: ProjectEntity) {
        dao.upsertProject(project.copy(updatedAt = System.currentTimeMillis()))
    }

    suspend fun deleteProject(projectId: String) {
        dao.deleteProject(projectId)
        fileVault.deleteProjectFiles(projectId)
    }

    suspend fun upsertApps(apps: List<AppEntryEntity>) {
        if (apps.isNotEmpty()) dao.upsertApps(apps)
    }

    suspend fun addFutureApp(projectId: String, label: String, packageName: String, activityName: String) {
        val cleanPkg = packageName.trim()
        val cleanAct = activityName.trim().ifBlank { "$cleanPkg.MainActivity" }
        dao.upsertApp(
            AppEntryEntity(
                appId = UUID.randomUUID().toString(),
                projectId = projectId,
                label = label.trim().ifBlank { cleanPkg.substringAfterLast('.') },
                packageName = cleanPkg,
                activityName = cleanAct,
                userSerialNumber = 0L,
                category = "未来应用",
                isInstalled = false,
                sourceType = "FUTURE"
            )
        )
    }

    suspend fun upsertPack(pack: IconPackEntity) {
        dao.upsertPack(pack)
    }

    suspend fun upsertPacks(packs: List<IconPackEntity>) {
        if (packs.isNotEmpty()) dao.upsertPacks(packs)
    }

    suspend fun togglePackEnabled(packId: String, isEnabled: Boolean) = withContext(Dispatchers.IO) {
        dao.togglePackEnabled(packId, isEnabled)
    }

    suspend fun clearProjectConsolidatedPack(projectId: String) = withContext(Dispatchers.IO) {
        val masterPackId = "consolidated_master_$projectId"
        dao.deleteBindingsByPackId(projectId, masterPackId)
        val masterIcons = dao.getIconsByPack(projectId, masterPackId)
        if (masterIcons.isNotEmpty()) {
            for (chunk in masterIcons.map { it.iconId }.chunked(500)) {
                dao.deleteIconsByIds(chunk)
            }
        }
        dao.deletePackById(masterPackId)
        fileVault.consolidatedDir(projectId).deleteRecursively()
    }

    suspend fun getActiveTargetKeys(projectId: String): Pair<MutableSet<String>, MutableSet<String>> {
        val activeComponents = dao.getActiveComponents(projectId).toMutableSet()
        val activePackages = dao.getActivePackages(projectId).map { it.lowercase() }.toMutableSet()
        return activeComponents to activePackages
    }

    suspend fun insertImportChunk(icons: List<IconAssetEntity>, bindings: List<BindingRuleEntity>) {
        dao.insertImportChunk(icons, bindings)
    }

    suspend fun upsertIcons(icons: List<IconAssetEntity>) {
        if (icons.isNotEmpty()) dao.upsertIcons(icons)
    }

    suspend fun updateIconOverrides(iconIds: List<String>, hasOverride: Boolean, recipeJson: String?) {
        if (iconIds.isEmpty()) return
        for (chunk in iconIds.chunked(500)) {
            dao.updateIconOverrides(chunk, hasOverride, recipeJson)
        }
    }

    suspend fun deleteIcons(projectId: String, iconIds: List<String>) {
        if (iconIds.isEmpty()) return
        val existing = mutableListOf<IconAssetEntity>()
        for (chunk in iconIds.chunked(500)) {
            existing.addAll(dao.getIconsByIds(chunk))
            dao.deleteBindingsByIconIds(projectId, chunk)
            dao.deleteIconsByIds(chunk)
        }
        existing.forEach { fileVault.deleteIconFiles(projectId, it.iconId, it.originalFilePath) }
    }

    suspend fun bindComponentToIcon(
        projectId: String,
        iconId: String,
        componentInfo: String,
        isDynamicCalendar: Boolean = false,
        confidence: Float = 1.0f,
        packId: String? = null,
        sourcePackName: String = ""
    ) {
        val pkg = BindingRuleEntity.extractPackageName(componentInfo)
        val icon = dao.getIconById(iconId)
        val rule = BindingRuleEntity(
            ruleId = UUID.randomUUID().toString(),
            projectId = projectId,
            iconId = iconId,
            componentInfo = componentInfo,
            isDynamicCalendar = isDynamicCalendar,
            matchConfidence = confidence,
            packageName = pkg,
            packId = packId ?: icon?.packId,
            sourcePackName = sourcePackName.ifBlank { icon?.sourcePackName.orEmpty() },
            isActive = true
        )
        dao.activateBindingExclusive(
            projectId = projectId,
            targetComponentInfo = componentInfo,
            targetPackageName = pkg,
            bindingToUpsert = rule,
            existingRuleIdToActivate = null
        )
    }

    suspend fun activateCandidateForApp(
        projectId: String,
        app: AppEntryEntity,
        icon: IconAssetEntity,
        candidateRule: BindingRuleEntity?,
        isDynamicCalendar: Boolean = false
    ) {
        if (candidateRule != null && candidateRule.componentInfo == app.componentInfo) {
            dao.activateBindingExclusive(
                projectId = projectId,
                targetComponentInfo = app.componentInfo,
                targetPackageName = app.packageName,
                bindingToUpsert = null,
                existingRuleIdToActivate = candidateRule.ruleId
            )
        } else {
            val newRule = BindingRuleEntity(
                ruleId = UUID.randomUUID().toString(),
                projectId = projectId,
                iconId = icon.iconId,
                componentInfo = app.componentInfo,
                isDynamicCalendar = isDynamicCalendar || (candidateRule?.isDynamicCalendar == true),
                matchConfidence = candidateRule?.matchConfidence ?: 1.0f,
                packageName = app.packageName,
                packId = icon.packId ?: candidateRule?.packId,
                sourcePackName = icon.sourcePackName.ifBlank { candidateRule?.sourcePackName.orEmpty() },
                isActive = true
            )
            dao.activateBindingExclusive(
                projectId = projectId,
                targetComponentInfo = app.componentInfo,
                targetPackageName = app.packageName,
                bindingToUpsert = newRule,
                existingRuleIdToActivate = null
            )
        }
    }

    suspend fun upsertBindings(bindings: List<BindingRuleEntity>) {
        if (bindings.isNotEmpty()) dao.upsertBindings(bindings)
    }

    suspend fun deleteBinding(ruleId: String) {
        dao.deleteBindingById(ruleId)
    }

    suspend fun deleteBindingsByIconIds(projectId: String, iconIds: List<String>) {
        if (iconIds.isEmpty()) return
        for (chunk in iconIds.chunked(500)) {
            dao.deleteBindingsByIconIds(projectId, chunk)
        }
    }

    suspend fun replaceBindingsForProject(projectId: String, newBindings: List<BindingRuleEntity>) {
        dao.replaceBindingsForProject(projectId, newBindings)
    }

    suspend fun deletePackGroup(projectId: String, packId: String) = withContext(Dispatchers.IO) {
        val icons = dao.getIconsByPack(projectId, packId)
        for (icon in icons) {
            fileVault.deleteIconFiles(projectId, icon.iconId, icon.originalFilePath)
        }
        val iconIds = icons.map { it.iconId }
        dao.deletePackGroupTransaction(projectId, packId, iconIds)
    }

    suspend fun saveMasterPackConsolidation(
        projectId: String,
        masterPack: IconPackEntity,
        masterIcons: List<IconAssetEntity>,
        masterRules: List<BindingRuleEntity>
    ) = withContext(Dispatchers.IO) {
        dao.saveMasterPackTransaction(projectId, masterPack, masterIcons, masterRules)
    }

    suspend fun consolidateDatabaseAtomic(
        projectId: String,
        removedIcons: List<IconAssetEntity>,
        survivingPaths: Set<String>,
        changedIcons: List<IconAssetEntity>,
        organizedBindings: List<BindingRuleEntity>,
        updatedPacks: List<IconPackEntity>
    ) {
        dao.applyConsolidationTransaction(
            projectId = projectId,
            removedIconIds = removedIcons.map { it.iconId },
            changedIcons = changedIcons,
            organizedBindings = organizedBindings,
            updatedPacks = updatedPacks
        )
        for (removed in removedIcons) {
            val pathToDelete = removed.originalFilePath.takeIf { it.isNotBlank() && !survivingPaths.contains(it) }
            fileVault.deleteIconFiles(projectId, removed.iconId, pathToDelete)
        }
    }

    suspend fun captureSnapshot(projectId: String, description: String): WorkspaceSnapshot {
        val project = dao.getProject(projectId)
        val icons = dao.getIcons(projectId)
        val bindings = dao.getBindings(projectId)
        return WorkspaceSnapshot(
            description = description,
            globalRecipeJson = project?.globalCraftRecipeJson ?: CraftPresets.FLYME_ALIVE.toJson(),
            iconOverrides = icons.associate { it.iconId to (if (it.hasCustomOverride) it.overrideRecipeJson else null) },
            bindings = bindings.map {
                BindingSnapshot(
                    iconId = it.iconId,
                    componentInfo = it.componentInfo,
                    isDynamicCalendar = it.isDynamicCalendar,
                    matchConfidence = it.matchConfidence,
                    packageName = it.packageName,
                    packId = it.packId,
                    sourcePackName = it.sourcePackName,
                    isActive = it.isActive
                )
            }
        )
    }

    suspend fun restoreSnapshot(projectId: String, snapshot: WorkspaceSnapshot) {
        val project = dao.getProject(projectId) ?: return
        dao.upsertProject(
            project.copy(
                globalCraftRecipeJson = snapshot.globalRecipeJson,
                updatedAt = System.currentTimeMillis()
            )
        )
        val currentIcons = dao.getIcons(projectId)
        val updatedIcons = currentIcons.map { icon ->
            val overrideJson = snapshot.iconOverrides[icon.iconId]
            icon.copy(
                hasCustomOverride = overrideJson != null,
                overrideRecipeJson = overrideJson
            )
        }
        if (updatedIcons.isNotEmpty()) dao.upsertIcons(updatedIcons)

        val restoredBindings = snapshot.bindings.map { b ->
            BindingRuleEntity(
                ruleId = UUID.randomUUID().toString(),
                projectId = projectId,
                iconId = b.iconId,
                componentInfo = b.componentInfo,
                isDynamicCalendar = b.isDynamicCalendar,
                matchConfidence = b.matchConfidence,
                packageName = b.packageName.ifBlank { BindingRuleEntity.extractPackageName(b.componentInfo) },
                packId = b.packId,
                sourcePackName = b.sourcePackName,
                isActive = b.isActive
            )
        }
        dao.replaceBindingsForProject(projectId, restoredBindings)
    }
}
