package com.example.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.example.data.local.AppEntryEntity
import com.example.data.local.BindingRuleEntity
import com.example.data.local.FileVault
import com.example.data.local.IconAssetEntity
import com.example.data.local.IconPackEntity
import com.example.data.local.ProjectEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Handles exporting and importing full .iconcraft.zip project archives, per-pack grouped exports,
 * as well as full-scale multi-threaded streaming imports from external .apk, .zip, .mtz, .png, and .svg files.
 */
@OptIn(ExperimentalCoroutinesApi::class)
object ProjectArchiveEngine {

    private val workerConcurrency: Int
        get() = Runtime.getRuntime().availableProcessors().coerceIn(2, 6)

    private fun parallelWorkerDispatcher() =
        Dispatchers.Default.limitedParallelism(workerConcurrency)

    data class ImportedPackResult(
        val pack: IconPackEntity,
        val icons: List<IconAssetEntity>,
        val bindings: List<BindingRuleEntity>
    )

    data class ImportedProjectBundle(
        val project: ProjectEntity,
        val apps: List<AppEntryEntity>,
        val packs: List<IconPackEntity>,
        val icons: List<IconAssetEntity>,
        val bindings: List<BindingRuleEntity>
    )

    fun exportProjectArchive(
        project: ProjectEntity,
        apps: List<AppEntryEntity>,
        icons: List<IconAssetEntity>,
        bindings: List<BindingRuleEntity>,
        fileVault: FileVault,
        packs: List<IconPackEntity> = emptyList()
    ): File {
        val outFile = File(fileVault.exportsDir(), "${PreFlightSanitizer.sanitizeName(project.name)}.iconcraft.zip")
        if (outFile.exists()) outFile.delete()

        val manifest = JSONObject().apply {
            put("format", "iconcraft_project_v2")
            put("project", JSONObject().apply {
                put("name", project.name)
                put("packageName", project.packageName)
                put("versionCode", project.versionCode)
                put("versionName", project.versionName)
                put("author", project.author)
                put("exportResolutionPx", project.exportResolutionPx)
                put("globalCraftRecipeJson", project.globalCraftRecipeJson)
            })
            put("apps", JSONArray().apply {
                apps.forEach { a ->
                    put(JSONObject().apply {
                        put("label", a.label)
                        put("packageName", a.packageName)
                        put("activityName", a.activityName)
                        put("userSerialNumber", a.userSerialNumber)
                        put("category", a.category)
                        put("isInstalled", a.isInstalled)
                        put("sourceType", a.sourceType)
                    })
                }
            })
            put("packs", JSONArray().apply {
                packs.forEach { p ->
                    put(JSONObject().apply {
                        put("packId", p.packId)
                        put("displayName", p.displayName)
                        put("sanitizedFolderName", p.sanitizedFolderName)
                        put("sourceType", p.sourceType)
                        put("iconCount", p.iconCount)
                        put("mappingCount", p.mappingCount)
                        put("createdAt", p.createdAt)
                    })
                }
            })
            put("icons", JSONArray().apply {
                icons.forEach { i ->
                    put(JSONObject().apply {
                        put("iconId", i.iconId)
                        put("sanitizedResName", i.sanitizedResName)
                        put("displayName", i.displayName)
                        put("origin", i.origin)
                        put("hasCustomOverride", i.hasCustomOverride)
                        put("overrideRecipeJson", i.overrideRecipeJson ?: JSONObject.NULL)
                        put("packId", i.packId ?: JSONObject.NULL)
                        put("sourcePackName", i.sourcePackName)
                    })
                }
            })
            put("bindings", JSONArray().apply {
                bindings.forEach { b ->
                    put(JSONObject().apply {
                        put("iconId", b.iconId)
                        put("componentInfo", b.componentInfo)
                        put("isDynamicCalendar", b.isDynamicCalendar)
                        put("matchConfidence", b.matchConfidence.toDouble())
                        put("packageName", b.packageName)
                        put("packId", b.packId ?: JSONObject.NULL)
                        put("sourcePackName", b.sourcePackName)
                        put("isActive", b.isActive)
                    })
                }
            })
        }.toString(2)

        ZipOutputStream(BufferedOutputStream(FileOutputStream(outFile), 65536)).use { zos ->
            zos.putNextEntry(ZipEntry("iconcraft_manifest.json"))
            zos.write(manifest.toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            icons.forEach { icon ->
                val f = File(icon.originalFilePath)
                if (f.exists()) {
                    zos.putNextEntry(ZipEntry("icons/${icon.iconId}.png"))
                    f.inputStream().use { it.copyTo(zos) }
                    zos.closeEntry()
                }
            }
        }
        return outFile
    }

    fun importProjectArchive(context: Context, uri: Uri, fileVault: FileVault): ImportedProjectBundle? {
        val tempZip = File(fileVault.tempBuildDir(), "import_proj_${System.currentTimeMillis()}.zip")
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(tempZip).use { output -> input.copyTo(output) }
        } ?: return null

        return try {
            ZipFile(tempZip).use { zip ->
                val manifestEntry = zip.getEntry("iconcraft_manifest.json") ?: return null
                val root = JSONObject(zip.getInputStream(manifestEntry).bufferedReader().readText())
                val pObj = root.getJSONObject("project")
                val newProjectId = UUID.randomUUID().toString()
                val project = ProjectEntity(
                    projectId = newProjectId,
                    name = pObj.optString("name", "导入工程") + " (导入)",
                    packageName = pObj.optString("packageName", "com.iconcraft.pack.imported"),
                    versionCode = pObj.optInt("versionCode", 1),
                    versionName = pObj.optString("versionName", "1.0.0"),
                    author = pObj.optString("author", "IconCraft"),
                    exportResolutionPx = pObj.optInt("exportResolutionPx", 288),
                    globalCraftRecipeJson = pObj.optString("globalCraftRecipeJson")
                )

                val apps = mutableListOf<AppEntryEntity>()
                val appsArr = root.optJSONArray("apps") ?: JSONArray()
                for (i in 0 until appsArr.length()) {
                    val a = appsArr.getJSONObject(i)
                    apps.add(
                        AppEntryEntity(
                            appId = UUID.randomUUID().toString(),
                            projectId = newProjectId,
                            label = a.optString("label"),
                            packageName = a.optString("packageName"),
                            activityName = a.optString("activityName"),
                            userSerialNumber = a.optLong("userSerialNumber", 0L),
                            category = a.optString("category", "应用"),
                            isInstalled = a.optBoolean("isInstalled", false),
                            sourceType = a.optString("sourceType", "FUTURE")
                        )
                    )
                }

                val packIdMap = HashMap<String, String>()
                val packSlugMap = HashMap<String, String>()
                val packs = mutableListOf<IconPackEntity>()
                val packsArr = root.optJSONArray("packs") ?: JSONArray()
                for (i in 0 until packsArr.length()) {
                    val p = packsArr.getJSONObject(i)
                    val oldPid = p.getString("packId")
                    val newPid = UUID.randomUUID().toString()
                    val slug = p.optString("sanitizedFolderName").ifBlank { "pack_${newPid.take(6)}" }
                    val localDir = fileVault.packDir(newProjectId, slug)
                    packIdMap[oldPid] = newPid
                    packSlugMap[oldPid] = slug
                    packs.add(
                        IconPackEntity(
                            packId = newPid,
                            projectId = newProjectId,
                            displayName = p.optString("displayName", "导入图标包"),
                            sanitizedFolderName = slug,
                            sourceType = p.optString("sourceType", "ZIP"),
                            localDirPath = localDir.absolutePath,
                            iconCount = p.optInt("iconCount", 0),
                            mappingCount = p.optInt("mappingCount", 0),
                            createdAt = p.optLong("createdAt", System.currentTimeMillis())
                        )
                    )
                }

                val iconIdMap = HashMap<String, String>()
                val icons = mutableListOf<IconAssetEntity>()
                val iconsArr = root.optJSONArray("icons") ?: JSONArray()
                for (i in 0 until iconsArr.length()) {
                    val obj = iconsArr.getJSONObject(i)
                    val oldId = obj.getString("iconId")
                    val newId = UUID.randomUUID().toString()
                    iconIdMap[oldId] = newId

                    val oldPackId = if (obj.isNull("packId")) null else obj.optString("packId").takeIf { it.isNotBlank() }
                    val mappedPackId = oldPackId?.let { packIdMap[it] }
                    val packSlug = oldPackId?.let { packSlugMap[it] }
                    val resName = obj.optString("sanitizedResName", "ic_imported")

                    val entry = zip.getEntry("icons/$oldId.png") ?: continue
                    val bmp = zip.getInputStream(entry).use { BitmapFactory.decodeStream(it) } ?: continue
                    val (iconFile, thumbFile) = fileVault.saveNormalizedIconAndThumb(
                        projectId = newProjectId,
                        iconId = newId,
                        bitmap512 = bmp,
                        packFolderSlug = packSlug,
                        preferredFileName = if (packSlug != null) resName else null
                    )
                    val sha = IconProcessor.computeSha256Png(bmp)
                    val dHash = IconProcessor.computeDHash(bmp)
                    bmp.recycle()

                    val overrideRaw = if (obj.isNull("overrideRecipeJson")) null else obj.optString("overrideRecipeJson")
                    icons.add(
                        IconAssetEntity(
                            iconId = newId,
                            projectId = newProjectId,
                            sanitizedResName = resName,
                            displayName = obj.optString("displayName", "Imported"),
                            originalFilePath = iconFile.absolutePath,
                            thumbCacheKey = thumbFile.absolutePath,
                            sha256 = sha,
                            dHash = dHash,
                            width = 512,
                            height = 512,
                            origin = obj.optString("origin", "IMPORTED"),
                            hasCustomOverride = obj.optBoolean("hasCustomOverride", false),
                            overrideRecipeJson = overrideRaw,
                            packId = mappedPackId,
                            sourcePackName = obj.optString("sourcePackName", "")
                        )
                    )
                }

                val bindings = mutableListOf<BindingRuleEntity>()
                val bArr = root.optJSONArray("bindings") ?: JSONArray()
                for (i in 0 until bArr.length()) {
                    val b = bArr.getJSONObject(i)
                    val mappedId = iconIdMap[b.optString("iconId")] ?: continue
                    val comp = b.optString("componentInfo")
                    val oldPackId = if (b.isNull("packId")) null else b.optString("packId").takeIf { it.isNotBlank() }
                    bindings.add(
                        BindingRuleEntity(
                            ruleId = UUID.randomUUID().toString(),
                            projectId = newProjectId,
                            iconId = mappedId,
                            componentInfo = comp,
                            isDynamicCalendar = b.optBoolean("isDynamicCalendar", false),
                            matchConfidence = b.optDouble("matchConfidence", 1.0).toFloat(),
                            packageName = b.optString("packageName").ifBlank { BindingRuleEntity.extractPackageName(comp) },
                            packId = oldPackId?.let { packIdMap[it] },
                            sourcePackName = b.optString("sourcePackName", ""),
                            isActive = b.optBoolean("isActive", true)
                        )
                    )
                }

                // Regenerate local manifests for restored pack directories
                packs.forEach { pack ->
                    val pIcons = icons.filter { it.packId == pack.packId }
                    val pBindings = bindings.filter { it.packId == pack.packId }
                    writePackManifestFiles(pack, pIcons, pBindings, fileVault)
                }

                ImportedProjectBundle(project, apps, packs, icons, bindings)
            }
        } catch (_: Exception) {
            null
        } finally {
            tempZip.delete()
        }
    }

    /**
     * Exports a single imported icon pack group as a standalone .zip containing
     * normalized PNG icons, appfilter.xml, mapping.json, and pack_meta.json.
     */
    fun exportPackGroupArchive(
        pack: IconPackEntity,
        icons: List<IconAssetEntity>,
        bindings: List<BindingRuleEntity>,
        fileVault: FileVault
    ): File {
        val baseTitle = PreFlightSanitizer.sanitizeName(pack.displayName.substringBeforeLast('.').ifBlank { pack.sanitizedFolderName })
        val outFile = File(fileVault.exportsDir(), "${baseTitle}_pack.zip")
        if (outFile.exists()) outFile.delete()

        val iconResById = icons.associate { it.iconId to it.sanitizedResName }
        val appfilterXml = buildAppFilterXml(bindings, iconResById)
        val mappingJson = buildMappingJson(bindings, iconResById)
        val metaJson = JSONObject().apply {
            put("packId", pack.packId)
            put("displayName", pack.displayName)
            put("sourceType", pack.sourceType)
            put("iconCount", icons.size)
            put("mappingCount", bindings.size)
            put("exportedAt", System.currentTimeMillis())
        }.toString(2)

        val usedZipNames = HashSet<String>()
        ZipOutputStream(BufferedOutputStream(FileOutputStream(outFile), 65536)).use { zos ->
            zos.putNextEntry(ZipEntry("pack_meta.json"))
            zos.write(metaJson.toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("appfilter.xml"))
            zos.write(appfilterXml.toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("mapping.json"))
            zos.write(mappingJson.toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            icons.forEach { icon ->
                val f = File(icon.originalFilePath)
                if (f.exists()) {
                    var entryBase = PreFlightSanitizer.sanitizeName(icon.sanitizedResName.ifBlank { icon.displayName })
                    var candidate = entryBase
                    var idx = 2
                    while (!usedZipNames.add(candidate)) {
                        candidate = "${entryBase}_$idx"
                        idx++
                    }
                    zos.putNextEntry(ZipEntry("icons/$candidate.png"))
                    f.inputStream().use { it.copyTo(zos) }
                    zos.closeEntry()
                }
            }
        }
        return outFile
    }

    /**
     * Imports external .apk / .zip / .mtz / .png / .svg icon assets into per-pack local folders
     * using bounded multi-threaded batching, keeping all package-to-icon mappings with auto-first activation.
     */
    fun importExternalResourceFile(
        context: Context,
        projectId: String,
        uri: Uri,
        displayFileName: String,
        fileVault: FileVault,
        existingApps: List<AppEntryEntity> = emptyList(),
        activeComponents: MutableSet<String> = mutableSetOf(),
        activePackages: MutableSet<String> = mutableSetOf(),
        onChunkReady: ((List<IconAssetEntity>, List<BindingRuleEntity>) -> Unit)? = null,
        onProgress: (Int, String) -> Unit
    ): ImportedPackResult = runBlocking(Dispatchers.IO) {
        importExternalResourceFileSuspend(
            context = context,
            projectId = projectId,
            uri = uri,
            displayFileName = displayFileName,
            fileVault = fileVault,
            existingApps = existingApps,
            activeComponents = activeComponents,
            activePackages = activePackages,
            onChunkReady = onChunkReady,
            onProgress = onProgress
        )
    }

    suspend fun importExternalResourceFileSuspend(
        context: Context,
        projectId: String,
        uri: Uri,
        displayFileName: String,
        fileVault: FileVault,
        existingApps: List<AppEntryEntity> = emptyList(),
        activeComponents: MutableSet<String> = mutableSetOf(),
        activePackages: MutableSet<String> = mutableSetOf(),
        onChunkReady: ((List<IconAssetEntity>, List<BindingRuleEntity>) -> Unit)? = null,
        onProgress: (Int, String) -> Unit
    ): ImportedPackResult {
        val lower = displayFileName.lowercase()
        val packId = UUID.randomUUID().toString()
        val baseTitle = displayFileName.substringBeforeLast('.').ifBlank { "imported_pack" }
        val folderSlug = "${PreFlightSanitizer.sanitizeName(baseTitle)}_${packId.take(6)}"
        val packDir = fileVault.packDir(projectId, folderSlug)

        when {
            lower.endsWith(".svg") -> {
                onProgress(25, "正在栅格化 SVG 矢量图标…")
                val svgText = context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText()
                val icons = mutableListOf<IconAssetEntity>()
                val bindings = mutableListOf<BindingRuleEntity>()
                if (svgText != null) {
                    val bmp = SvgPathParser.rasterizeSvgXml(svgText, 512)
                    if (bmp != null) {
                        val icon = persistImportedBitmap(
                            projectId = projectId,
                            rawName = baseTitle,
                            bitmap512 = bmp,
                            fileVault = fileVault,
                            packId = packId,
                            sourcePackName = displayFileName,
                            packFolderSlug = folderSlug
                        )
                        bmp.recycle()
                        icons.add(icon)
                        inferPackageBindingFromName(
                            projectId = projectId,
                            iconId = icon.iconId,
                            rawName = baseTitle,
                            existingApps = existingApps,
                            packId = packId,
                            sourcePackName = displayFileName,
                            activeComponents = activeComponents,
                            activePackages = activePackages
                        )?.let { bindings.add(it) }
                    }
                }
                val pack = IconPackEntity(
                    packId = packId,
                    projectId = projectId,
                    displayName = displayFileName,
                    sanitizedFolderName = folderSlug,
                    sourceType = "SINGLE",
                    localDirPath = packDir.absolutePath,
                    iconCount = icons.size,
                    mappingCount = bindings.size
                )
                writePackManifestFiles(pack, icons, bindings, fileVault)
                onChunkReady?.invoke(icons, bindings)
                onProgress(100, "导入完成（${icons.size} 个图标，${bindings.size} 条映射）")
                return ImportedPackResult(pack, icons, bindings)
            }
            lower.endsWith(".png") || lower.endsWith(".webp") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") -> {
                onProgress(25, "正在裁边归一化位图…")
                val icons = mutableListOf<IconAssetEntity>()
                val bindings = mutableListOf<BindingRuleEntity>()
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                val raw = bytes?.let { decodeSampledBitmap(it, 512) }
                if (raw != null) {
                    val norm = IconProcessor.autoTrimAndNormalize(raw, 512)
                    raw.recycle()
                    val icon = persistImportedBitmap(
                        projectId = projectId,
                        rawName = baseTitle,
                        bitmap512 = norm,
                        fileVault = fileVault,
                        packId = packId,
                        sourcePackName = displayFileName,
                        packFolderSlug = folderSlug
                    )
                    norm.recycle()
                    icons.add(icon)
                    inferPackageBindingFromName(
                        projectId = projectId,
                        iconId = icon.iconId,
                        rawName = baseTitle,
                        existingApps = existingApps,
                        packId = packId,
                        sourcePackName = displayFileName,
                        activeComponents = activeComponents,
                        activePackages = activePackages
                    )?.let { bindings.add(it) }
                }
                val pack = IconPackEntity(
                    packId = packId,
                    projectId = projectId,
                    displayName = displayFileName,
                    sanitizedFolderName = folderSlug,
                    sourceType = "SINGLE",
                    localDirPath = packDir.absolutePath,
                    iconCount = icons.size,
                    mappingCount = bindings.size
                )
                writePackManifestFiles(pack, icons, bindings, fileVault)
                onChunkReady?.invoke(icons, bindings)
                onProgress(100, "导入完成（${icons.size} 个图标，${bindings.size} 条映射）")
                return ImportedPackResult(pack, icons, bindings)
            }
            else -> {
                val tempFile = File(fileVault.tempBuildDir(), "ext_import_${System.currentTimeMillis()}.zip")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(tempFile).use { output -> input.copyTo(output) }
                }
                try {
                    if (tempFile.exists() && isZipSignature(tempFile)) {
                        val isApk = lower.endsWith(".apk")
                        val result = importExternalArchiveFileSuspend(
                            archiveFile = tempFile,
                            projectId = projectId,
                            isApkHint = isApk,
                            fileVault = fileVault,
                            existingApps = existingApps,
                            packId = packId,
                            packDisplayName = displayFileName,
                            packFolderSlug = folderSlug,
                            activeComponents = activeComponents,
                            activePackages = activePackages,
                            onChunkReady = onChunkReady,
                            onProgress = onProgress
                        )
                        onProgress(
                            100,
                            "导入完成（${result.icons.size} 个图标，${result.bindings.size} 条映射）"
                        )
                        return result
                    } else if (tempFile.exists()) {
                        val icons = mutableListOf<IconAssetEntity>()
                        val bindings = mutableListOf<BindingRuleEntity>()
                        val raw = decodeSampledBitmapFile(tempFile, 512)
                        if (raw != null) {
                            val norm = IconProcessor.autoTrimAndNormalize(raw, 512)
                            raw.recycle()
                            val icon = persistImportedBitmap(
                                projectId = projectId,
                                rawName = baseTitle,
                                bitmap512 = norm,
                                fileVault = fileVault,
                                packId = packId,
                                sourcePackName = displayFileName,
                                packFolderSlug = folderSlug
                            )
                            norm.recycle()
                            icons.add(icon)
                            inferPackageBindingFromName(
                                projectId = projectId,
                                iconId = icon.iconId,
                                rawName = baseTitle,
                                existingApps = existingApps,
                                packId = packId,
                                sourcePackName = displayFileName,
                                activeComponents = activeComponents,
                                activePackages = activePackages
                            )?.let { bindings.add(it) }
                        }
                        val pack = IconPackEntity(
                            packId = packId,
                            projectId = projectId,
                            displayName = displayFileName,
                            sanitizedFolderName = folderSlug,
                            sourceType = "SINGLE",
                            localDirPath = packDir.absolutePath,
                            iconCount = icons.size,
                            mappingCount = bindings.size
                        )
                        writePackManifestFiles(pack, icons, bindings, fileVault)
                        onChunkReady?.invoke(icons, bindings)
                        onProgress(100, "导入完成（${icons.size} 个图标，${bindings.size} 条映射）")
                        return ImportedPackResult(pack, icons, bindings)
                    } else {
                        val emptyPack = IconPackEntity(
                            packId = packId,
                            projectId = projectId,
                            displayName = displayFileName,
                            sanitizedFolderName = folderSlug,
                            sourceType = "ZIP",
                            localDirPath = packDir.absolutePath,
                            iconCount = 0,
                            mappingCount = 0
                        )
                        return ImportedPackResult(emptyPack, emptyList(), emptyList())
                    }
                } finally {
                    tempFile.delete()
                }
            }
        }
    }

    private data class ParsedMappingTarget(
        val componentInfo: String,
        val isDynamicCalendar: Boolean
    )

    private data class PreparedArchiveEntry(
        val lookupBase: String,
        val safeFileName: String,
        val entryPath: String,
        val isSvg: Boolean,
        val isApkXml: Boolean,
        val rawBytes: ByteArray?,
        val svgText: String?
    )

    fun importExternalArchiveFile(
        archiveFile: File,
        projectId: String,
        isApkHint: Boolean,
        fileVault: FileVault,
        existingApps: List<AppEntryEntity> = emptyList(),
        packId: String = UUID.randomUUID().toString(),
        packDisplayName: String = archiveFile.name,
        packFolderSlug: String = "${PreFlightSanitizer.sanitizeName(packDisplayName.substringBeforeLast('.'))}_${packId.take(6)}",
        activeComponents: MutableSet<String> = mutableSetOf(),
        activePackages: MutableSet<String> = mutableSetOf(),
        onChunkReady: ((List<IconAssetEntity>, List<BindingRuleEntity>) -> Unit)? = null,
        onProgress: (Int, String) -> Unit
    ): ImportedPackResult = runBlocking(Dispatchers.Default) {
        importExternalArchiveFileSuspend(
            archiveFile = archiveFile,
            projectId = projectId,
            isApkHint = isApkHint,
            fileVault = fileVault,
            existingApps = existingApps,
            packId = packId,
            packDisplayName = packDisplayName,
            packFolderSlug = packFolderSlug,
            activeComponents = activeComponents,
            activePackages = activePackages,
            onChunkReady = onChunkReady,
            onProgress = onProgress
        )
    }

    suspend fun importExternalArchiveFileSuspend(
        archiveFile: File,
        projectId: String,
        isApkHint: Boolean,
        fileVault: FileVault,
        existingApps: List<AppEntryEntity> = emptyList(),
        packId: String = UUID.randomUUID().toString(),
        packDisplayName: String = archiveFile.name,
        packFolderSlug: String = "${PreFlightSanitizer.sanitizeName(packDisplayName.substringBeforeLast('.'))}_${packId.take(6)}",
        activeComponents: MutableSet<String> = mutableSetOf(),
        activePackages: MutableSet<String> = mutableSetOf(),
        onChunkReady: ((List<IconAssetEntity>, List<BindingRuleEntity>) -> Unit)? = null,
        onProgress: (Int, String) -> Unit
    ): ImportedPackResult {
        val allIcons = mutableListOf<IconAssetEntity>()
        val allBindings = mutableListOf<BindingRuleEntity>()
        val chunkIcons = mutableListOf<IconAssetEntity>()
        val chunkBindings = mutableListOf<BindingRuleEntity>()

        val packDir = fileVault.packDir(projectId, packFolderSlug)
        fileVault.packIconsDir(projectId, packFolderSlug)
        fileVault.projectThumbsDir(projectId)

        var detectedSourceType = when {
            isApkHint || packDisplayName.lowercase().endsWith(".apk") -> "APK"
            packDisplayName.lowercase().endsWith(".mtz") -> "MTZ"
            else -> "ZIP"
        }

        ZipFile(archiveFile).use { zip ->
            val entries = zip.entries().toList()
            val isApk = isApkHint || entries.any { it.name == "AndroidManifest.xml" || it.name == "resources.arsc" }
            if (isApk) detectedSourceType = "APK"
            val resolver = if (isApk) ExternalApkResourceResolver(zip) else null

            // 1. Collect package <-> drawable mappings from appfilter.xml (plain + binary AXML) and mapping.json
            val appfilterMap = HashMap<String, MutableList<ParsedMappingTarget>>()
            val calendarPrefixes = mutableListOf<Pair<String, String>>()

            val afRawEntries = entries
                .filter { !it.isDirectory && it.name.substringAfterLast('/').contains("appfilter", true) && it.name.endsWith(".xml", true) }
                .map { afEntry -> zip.getInputStream(afEntry).use { it.readBytes() } }

            if (afRawEntries.isNotEmpty()) {
                val worker = parallelWorkerDispatcher()
                val parsedLists = coroutineScope {
                    afRawEntries.map { afBytes ->
                        async(worker) {
                            val localTargets = mutableListOf<Pair<String, ParsedMappingTarget>>()
                            val localCal = mutableListOf<Pair<String, String>>()
                            if (afBytes.size >= 4 && afBytes[0] == 0x03.toByte() && afBytes[1] == 0x00.toByte()) {
                                BinaryXmlDecoder.decodeAppFilterItems(afBytes).forEach { item ->
                                    val key = item.drawableName.lowercase()
                                    localTargets.add(key to ParsedMappingTarget(item.componentInfo, item.isDynamicCalendar))
                                    if (item.isDynamicCalendar) localCal.add(key to item.componentInfo)
                                }
                            } else {
                                val text = afBytes.toString(Charsets.UTF_8)
                                if (text.contains("<item", true) || text.contains("<calendar", true)) {
                                    val tempMap = HashMap<String, MutableList<ParsedMappingTarget>>()
                                    parsePlainAppFilterToMap(text, tempMap, localCal)
                                    tempMap.forEach { (k, list) ->
                                        list.forEach { localTargets.add(k to it) }
                                    }
                                }
                            }
                            localTargets to localCal
                        }
                    }.awaitAll()
                }
                parsedLists.forEach { (targets, cals) ->
                    targets.forEach { (k, t) -> appfilterMap.getOrPut(k) { mutableListOf() }.add(t) }
                    calendarPrefixes.addAll(cals)
                }
            }

            entries.firstOrNull { !it.isDirectory && it.name.equals("mapping.json", ignoreCase = true) }?.let { mapEntry ->
                runCatching {
                    val arr = JSONArray(zip.getInputStream(mapEntry).bufferedReader().readText())
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        val comp = obj.optString("componentInfo").trim()
                        val drawable = obj.optString("drawable").trim().lowercase()
                        val isCal = obj.optBoolean("isDynamicCalendar", false)
                        if (comp.isNotBlank() && drawable.isNotBlank()) {
                            appfilterMap.getOrPut(drawable) { mutableListOf() }
                                .add(ParsedMappingTarget(comp, isCal))
                        }
                    }
                }
            }

            // 2. Rank icon candidates (prefer mapped icons & high density directories before deduplicating)
            val rawCandidates = entries.filter { e ->
                !e.isDirectory &&
                    (e.name.endsWith(".png", true) ||
                        e.name.endsWith(".webp", true) ||
                        e.name.endsWith(".svg", true) ||
                        (isApk && (e.name.startsWith("res/drawable") || e.name.startsWith("res/mipmap")) && e.name.endsWith(".xml", true))) &&
                    !e.name.contains("abc_") &&
                    !e.name.contains("ic_launcher_background") &&
                    !e.name.contains("notification_icon")
            }.sortedByDescending { e ->
                val base = e.name.substringAfterLast('/').substringBeforeLast('.').lowercase()
                val mappedBoost = if (appfilterMap.containsKey(base)) 1000 else 0
                val densityScore = when {
                    e.name.contains("nodpi", true) -> 90
                    e.name.contains("xxxhdpi", true) -> 85
                    e.name.contains("xxhdpi", true) -> 80
                    e.name.contains("xhdpi", true) -> 70
                    e.name.startsWith("icons/", true) -> 68
                    e.name.contains("hdpi", true) && !e.name.contains("mdpi", true) -> 60
                    e.name.endsWith(".svg", true) -> 55
                    e.name.startsWith("res/drawable/", true) -> 50
                    e.name.endsWith(".xml", true) -> 40
                    e.name.contains("mdpi", true) -> 20
                    else -> 30
                }
                mappedBoost + densityScore
            }

            val seenResNames = HashSet<String>()
            val candidates = mutableListOf<ZipEntry>()
            for (entry in rawCandidates) {
                val baseName = entry.name.substringAfterLast('/').substringBeforeLast('.')
                if (baseName.isBlank() || baseName.lowercase() in setOf("iconback", "iconmask", "iconupon", "ic_launcher")) continue
                val dedupKey = if (baseName.lowercase() in setOf("icon", "ic_icon") && entry.name.contains('/')) {
                    entry.name.lowercase()
                } else {
                    baseName.lowercase()
                }
                if (seenResNames.add(dedupKey)) {
                    candidates.add(entry)
                }
            }

            // 3. Multi-threaded bounded pipeline: sequential ZIP byte pre-read (48/batch) -> parallel CPU decode/trim/hash/save
            val seenCompIconPairs = HashSet<String>()
            val usedFileNames = HashSet<String>()
            val total = candidates.size.coerceAtLeast(1)
            val completedCounter = AtomicInteger(0)
            val workerDispatcher = parallelWorkerDispatcher()

            for (batch in candidates.chunked(48)) {
                val preparedBatch = batch.map { entry ->
                    val rawFileBase = entry.name.substringAfterLast('/').substringBeforeLast('.')
                    val folderName = entry.name.substringBeforeLast('/', "").substringAfterLast('/', "")
                    val lookupBase = if (rawFileBase.lowercase() in setOf("icon", "ic_icon") && isPackageName(folderName)) {
                        folderName
                    } else {
                        rawFileBase
                    }

                    val baseSafe = PreFlightSanitizer.sanitizeName(lookupBase)
                    var uniqueFileName = baseSafe
                    var suffix = 2
                    while (!usedFileNames.add(uniqueFileName)) {
                        uniqueFileName = "${baseSafe}_$suffix"
                        suffix++
                    }

                    val isSvg = entry.name.endsWith(".svg", true)
                    val isApkXml = entry.name.endsWith(".xml", true) && isApk
                    val svgText = if (isSvg) runCatching { zip.getInputStream(entry).bufferedReader().readText() }.getOrNull() else null
                    val rawBytes = if (!isSvg && !isApkXml) runCatching { zip.getInputStream(entry).use { it.readBytes() } }.getOrNull() else null

                    PreparedArchiveEntry(
                        lookupBase = lookupBase,
                        safeFileName = uniqueFileName,
                        entryPath = entry.name,
                        isSvg = isSvg,
                        isApkXml = isApkXml,
                        rawBytes = rawBytes,
                        svgText = svgText
                    )
                }

                val decodedBatch: List<Pair<String, IconAssetEntity?>> = coroutineScope {
                    preparedBatch.map { item ->
                        async(workerDispatcher) {
                            val bmp: Bitmap? = runCatching {
                                when {
                                    item.isSvg && item.svgText != null -> {
                                        SvgPathParser.rasterizeSvgXml(item.svgText, 512)
                                    }
                                    item.isApkXml -> {
                                        resolver?.decodeDrawableToBitmap(item.entryPath, 512)
                                    }
                                    item.rawBytes != null -> {
                                        decodeSampledBitmap(item.rawBytes, 512)
                                    }
                                    else -> null
                                }
                            }.getOrNull()

                            val entity = if (bmp != null) {
                                val norm = IconProcessor.autoTrimAndNormalize(bmp, 512)
                                bmp.recycle()
                                val saved = persistImportedBitmap(
                                    projectId = projectId,
                                    rawName = item.lookupBase,
                                    bitmap512 = norm,
                                    fileVault = fileVault,
                                    packId = packId,
                                    sourcePackName = packDisplayName,
                                    packFolderSlug = packFolderSlug,
                                    preAssignedFileName = item.safeFileName
                                )
                                norm.recycle()
                                saved
                            } else {
                                null
                            }

                            val done = completedCounter.incrementAndGet()
                            if (done % 24 == 0 || done == total) {
                                onProgress(
                                    10 + (done * 85 / total),
                                    "多线程并发解析 $done/$total 个图标（${workerConcurrency} 线程）…"
                                )
                            }
                            item.lookupBase to entity
                        }
                    }.awaitAll()
                }

                // Coordinator thread: apply mappings and flush chunks cleanly without lock contention
                for ((lookupBase, entity) in decodedBatch) {
                    if (entity == null) continue
                    allIcons.add(entity)
                    chunkIcons.add(entity)

                    val keyLower = lookupBase.lowercase()
                    val matchedTargets = mutableListOf<ParsedMappingTarget>()
                    appfilterMap[keyLower]?.let { matchedTargets.addAll(it) }
                    appfilterMap[entity.sanitizedResName.lowercase()]?.let { list ->
                        list.forEach { if (it !in matchedTargets) matchedTargets.add(it) }
                    }
                    calendarPrefixes.forEach { (prefix, comp) ->
                        if (keyLower.startsWith(prefix)) {
                            val t = ParsedMappingTarget(comp, isDynamicCalendar = true)
                            if (t !in matchedTargets) matchedTargets.add(t)
                        }
                    }

                    if (matchedTargets.isNotEmpty()) {
                        matchedTargets.forEach { target ->
                            val pairKey = "${target.componentInfo}|${entity.iconId}"
                            if (seenCompIconPairs.add(pairKey)) {
                                val pkg = BindingRuleEntity.extractPackageName(target.componentInfo)
                                val pkgLower = pkg.lowercase()
                                val shouldActivate = !activeComponents.contains(target.componentInfo) &&
                                    (pkgLower.isEmpty() || !activePackages.contains(pkgLower))
                                if (shouldActivate) {
                                    activeComponents.add(target.componentInfo)
                                    if (pkgLower.isNotEmpty()) activePackages.add(pkgLower)
                                }
                                val rule = BindingRuleEntity(
                                    ruleId = UUID.randomUUID().toString(),
                                    projectId = projectId,
                                    iconId = entity.iconId,
                                    componentInfo = target.componentInfo,
                                    isDynamicCalendar = target.isDynamicCalendar,
                                    matchConfidence = 1.0f,
                                    packageName = pkg,
                                    packId = packId,
                                    sourcePackName = packDisplayName,
                                    isActive = shouldActivate
                                )
                                allBindings.add(rule)
                                chunkBindings.add(rule)
                            }
                        }
                    } else {
                        inferPackageBindingFromName(
                            projectId = projectId,
                            iconId = entity.iconId,
                            rawName = lookupBase,
                            existingApps = existingApps,
                            packId = packId,
                            sourcePackName = packDisplayName,
                            activeComponents = activeComponents,
                            activePackages = activePackages
                        )?.let { rule ->
                            val pairKey = "${rule.componentInfo}|${entity.iconId}"
                            if (seenCompIconPairs.add(pairKey)) {
                                allBindings.add(rule)
                                chunkBindings.add(rule)
                            }
                        }
                    }
                }

                if (chunkIcons.size >= 200) {
                    onChunkReady?.invoke(chunkIcons.toList(), chunkBindings.toList())
                    chunkIcons.clear()
                    chunkBindings.clear()
                }
            }
        }

        if (chunkIcons.isNotEmpty() || chunkBindings.isNotEmpty()) {
            onChunkReady?.invoke(chunkIcons.toList(), chunkBindings.toList())
            chunkIcons.clear()
            chunkBindings.clear()
        }

        val packEntity = IconPackEntity(
            packId = packId,
            projectId = projectId,
            displayName = packDisplayName,
            sanitizedFolderName = packFolderSlug,
            sourceType = detectedSourceType,
            localDirPath = packDir.absolutePath,
            iconCount = allIcons.size,
            mappingCount = allBindings.size
        )
        writePackManifestFiles(packEntity, allIcons, allBindings, fileVault)
        return ImportedPackResult(packEntity, allIcons, allBindings)
    }

    private fun writePackManifestFiles(
        pack: IconPackEntity,
        icons: List<IconAssetEntity>,
        bindings: List<BindingRuleEntity>,
        fileVault: FileVault
    ) {
        runCatching {
            val dir = fileVault.packDir(pack.projectId, pack.sanitizedFolderName)
            val iconResById = icons.associate { it.iconId to it.sanitizedResName }
            File(dir, "appfilter.xml").writeText(buildAppFilterXml(bindings, iconResById), Charsets.UTF_8)
            File(dir, "mapping.json").writeText(buildMappingJson(bindings, iconResById), Charsets.UTF_8)
            val meta = JSONObject().apply {
                put("packId", pack.packId)
                put("displayName", pack.displayName)
                put("sourceType", pack.sourceType)
                put("iconCount", icons.size)
                put("mappingCount", bindings.size)
                put("createdAt", pack.createdAt)
            }.toString(2)
            File(dir, "pack_meta.json").writeText(meta, Charsets.UTF_8)
        }
    }

    private fun buildAppFilterXml(
        bindings: List<BindingRuleEntity>,
        iconResById: Map<String, String>
    ): String = buildString {
        appendLine("""<?xml version="1.0" encoding="utf-8"?>""")
        appendLine("<resources>")
        bindings.forEach { rule ->
            val drawable = iconResById[rule.iconId] ?: return@forEach
            val escapedComp = escapeXmlAttr(rule.componentInfo)
            val escapedDraw = escapeXmlAttr(drawable)
            if (rule.isDynamicCalendar) {
                appendLine("""    <calendar component="$escapedComp" prefix="${escapedDraw}_" />""")
            } else {
                appendLine("""    <item component="$escapedComp" drawable="$escapedDraw" />""")
            }
        }
        appendLine("</resources>")
    }

    private fun buildMappingJson(
        bindings: List<BindingRuleEntity>,
        iconResById: Map<String, String>
    ): String {
        val arr = JSONArray()
        bindings.forEach { rule ->
            arr.put(
                JSONObject().apply {
                    put("iconId", rule.iconId)
                    put("drawable", iconResById[rule.iconId].orEmpty())
                    put("componentInfo", rule.componentInfo)
                    put("packageName", rule.packageName.ifBlank { BindingRuleEntity.extractPackageName(rule.componentInfo) })
                    put("isDynamicCalendar", rule.isDynamicCalendar)
                    put("isActive", rule.isActive)
                    put("sourcePackName", rule.sourcePackName)
                }
            )
        }
        return arr.toString(2)
    }

    private fun escapeXmlAttr(value: String): String = value
        .replace("&", "&amp;")
        .replace("\"", "&quot;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")

    private fun decodeSampledBitmap(bytes: ByteArray, targetSize: Int): Bitmap? {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOpts)
        if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(boundsOpts.outWidth, boundsOpts.outHeight, targetSize, targetSize)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    private fun decodeSampledBitmapFile(file: File, targetSize: Int): Bitmap? {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, boundsOpts)
        if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(boundsOpts.outWidth, boundsOpts.outHeight, targetSize, targetSize)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeFile(file.absolutePath, opts)
    }

    private fun calculateInSampleSize(width: Int, height: Int, reqWidth: Int, reqHeight: Int): Int {
        var inSampleSize = 1
        if (height > reqHeight || width > reqWidth) {
            val halfHeight = height / 2
            val halfWidth = width / 2
            while ((halfHeight / inSampleSize) >= reqHeight && (halfWidth / inSampleSize) >= reqWidth) {
                inSampleSize *= 2
            }
        }
        return inSampleSize.coerceAtLeast(1)
    }

    private fun isZipSignature(file: File): Boolean {
        if (file.length() < 4) return false
        return runCatching {
            file.inputStream().use { ins ->
                val header = ByteArray(4)
                ins.read(header) == 4 &&
                    header[0] == 0x50.toByte() &&
                    header[1] == 0x4B.toByte()
            }
        }.getOrDefault(false)
    }

    private fun isPackageName(candidate: String): Boolean {
        return Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z0-9_]+){2,}$").matches(candidate.trim())
    }

    private fun inferPackageBindingFromName(
        projectId: String,
        iconId: String,
        rawName: String,
        existingApps: List<AppEntryEntity>,
        packId: String? = null,
        sourcePackName: String = "",
        activeComponents: MutableSet<String> = mutableSetOf(),
        activePackages: MutableSet<String> = mutableSetOf()
    ): BindingRuleEntity? {
        val pkg = rawName.trim()
        if (!isPackageName(pkg)) return null
        val matchedApp = existingApps.firstOrNull { it.packageName.equals(pkg, ignoreCase = true) }
        val componentInfo = matchedApp?.componentInfo ?: "ComponentInfo{$pkg/$pkg.MainActivity}"
        val pkgLower = pkg.lowercase()
        val shouldActivate = !activeComponents.contains(componentInfo) && !activePackages.contains(pkgLower)
        if (shouldActivate) {
            activeComponents.add(componentInfo)
            activePackages.add(pkgLower)
        }
        return BindingRuleEntity(
            ruleId = UUID.randomUUID().toString(),
            projectId = projectId,
            iconId = iconId,
            componentInfo = componentInfo,
            isDynamicCalendar = pkg.contains("calendar", ignoreCase = true),
            matchConfidence = if (matchedApp != null) 1.0f else 0.95f,
            packageName = pkg,
            packId = packId,
            sourcePackName = sourcePackName,
            isActive = shouldActivate
        )
    }

    private fun parsePlainAppFilterToMap(
        xml: String,
        out: MutableMap<String, MutableList<ParsedMappingTarget>>,
        calendarPrefixes: MutableList<Pair<String, String>>
    ) {
        val tagRegex = Regex("""<(item|calendar)\b([^>]+?)/?>""", RegexOption.IGNORE_CASE)
        val compRegex = Regex("""\bcomponent\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        val drawRegex = Regex("""\bdrawable\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        val prefixRegex = Regex("""\bprefix\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)

        tagRegex.findAll(xml).forEach { match ->
            val tag = match.groupValues[1].lowercase()
            val attrsText = match.groupValues[2]
            val comp = compRegex.find(attrsText)?.groupValues?.get(1)?.trim().orEmpty()
            val rawDrawable = if (tag == "calendar") {
                prefixRegex.find(attrsText)?.groupValues?.get(1)?.trim()
                    ?: drawRegex.find(attrsText)?.groupValues?.get(1)?.trim().orEmpty()
            } else {
                drawRegex.find(attrsText)?.groupValues?.get(1)?.trim().orEmpty()
            }
            val drawable = rawDrawable
                .removePrefix("@drawable/")
                .substringAfterLast('/')
                .substringBeforeLast('.')
                .trim()
                .lowercase()
            if (comp.isNotBlank() && drawable.isNotBlank()) {
                val isCal = tag == "calendar"
                out.getOrPut(drawable) { mutableListOf() }.add(ParsedMappingTarget(comp, isCal))
                if (isCal) {
                    calendarPrefixes.add(drawable to comp)
                }
            }
        }
    }

    private fun persistImportedBitmap(
        projectId: String,
        rawName: String,
        bitmap512: Bitmap,
        fileVault: FileVault,
        packId: String? = null,
        sourcePackName: String = "",
        packFolderSlug: String? = null,
        preAssignedFileName: String? = null
    ): IconAssetEntity {
        val iconId = UUID.randomUUID().toString()
        val safeName = PreFlightSanitizer.sanitizeName(rawName)
        val (iconFile, thumbFile) = fileVault.saveNormalizedIconAndThumb(
            projectId = projectId,
            iconId = iconId,
            bitmap512 = bitmap512,
            packFolderSlug = packFolderSlug,
            preferredFileName = preAssignedFileName ?: if (!packFolderSlug.isNullOrBlank()) safeName else null
        )
        val sha = IconProcessor.computeSha256Png(bitmap512)
        val dHash = IconProcessor.computeDHash(bitmap512)
        return IconAssetEntity(
            iconId = iconId,
            projectId = projectId,
            sanitizedResName = safeName,
            displayName = rawName,
            originalFilePath = iconFile.absolutePath,
            thumbCacheKey = thumbFile.absolutePath,
            sha256 = sha,
            dHash = dHash,
            width = 512,
            height = 512,
            origin = "IMPORTED",
            packId = packId,
            sourcePackName = sourcePackName
        )
    }
}
