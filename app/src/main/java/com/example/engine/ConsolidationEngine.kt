package com.example.engine

import android.graphics.BitmapFactory
import com.example.data.local.BindingRuleEntity
import com.example.data.local.FileVault
import com.example.data.local.IconAssetEntity
import com.example.data.local.IconPackEntity
import com.example.data.local.ProjectEntity
import com.example.data.repository.IconCraftRepository
import com.example.ui.ProjectViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.BufferedWriter
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class ConsolidatedPackSummary(
    val projectId: String,
    val sourcePackCount: Int,
    val sourcePackNames: List<String>,
    val originalIconCount: Int,
    val finalIconCount: Int,
    val duplicateIconsRemoved: Int,
    val originalRuleCount: Int,
    val finalActiveRuleCount: Int,
    val finalCandidateRuleCount: Int,
    val duplicateRulesRemoved: Int,
    val orphanRulesRemoved: Int,
    val zipFilePath: String,
    val zipFileName: String,
    val zipSizeBytes: Long,
    val updatedAt: Long = System.currentTimeMillis()
) {
    fun toJson(): String = JSONObject().apply {
        put("projectId", projectId)
        put("sourcePackCount", sourcePackCount)
        put("sourcePackNames", JSONArray(sourcePackNames))
        put("originalIconCount", originalIconCount)
        put("finalIconCount", finalIconCount)
        put("duplicateIconsRemoved", duplicateIconsRemoved)
        put("originalRuleCount", originalRuleCount)
        put("finalActiveRuleCount", finalActiveRuleCount)
        put("finalCandidateRuleCount", finalCandidateRuleCount)
        put("duplicateRulesRemoved", duplicateRulesRemoved)
        put("orphanRulesRemoved", orphanRulesRemoved)
        put("zipFilePath", zipFilePath)
        put("zipFileName", zipFileName)
        put("zipSizeBytes", zipSizeBytes)
        put("updatedAt", updatedAt)
    }.toString(2)

    companion object {
        fun fromJson(json: String): ConsolidatedPackSummary? = runCatching {
            val obj = JSONObject(json)
            val namesArr = obj.optJSONArray("sourcePackNames") ?: JSONArray()
            val names = buildList {
                for (i in 0 until namesArr.length()) {
                    namesArr.optString(i).takeIf { it.isNotBlank() }?.let { add(it) }
                }
            }
            ConsolidatedPackSummary(
                projectId = obj.getString("projectId"),
                sourcePackCount = obj.optInt("sourcePackCount", names.size),
                sourcePackNames = names,
                originalIconCount = obj.optInt("originalIconCount", 0),
                finalIconCount = obj.optInt("finalIconCount", 0),
                duplicateIconsRemoved = obj.optInt("duplicateIconsRemoved", 0),
                originalRuleCount = obj.optInt("originalRuleCount", 0),
                finalActiveRuleCount = obj.optInt("finalActiveRuleCount", 0),
                finalCandidateRuleCount = obj.optInt("finalCandidateRuleCount", 0),
                duplicateRulesRemoved = obj.optInt("duplicateRulesRemoved", 0),
                orphanRulesRemoved = obj.optInt("orphanRulesRemoved", 0),
                zipFilePath = obj.optString("zipFilePath", ""),
                zipFileName = obj.optString("zipFileName", ""),
                zipSizeBytes = obj.optLong("zipSizeBytes", 0L),
                updatedAt = obj.optLong("updatedAt", System.currentTimeMillis())
            )
        }.getOrNull()
    }
}

/**
 * Automatically consolidates multiple imported icon packs / icon ZIPs using 8 worker threads:
 * 1) Verifies icon hashes in parallel;
 * 2) Deduplicates exact & visually similar icons while preserving rule provenance;
 * 3) Organizes & deduplicates all component/package mapping rules with single-active invariant;
 * 4) Exports a complete, conflict-free consolidated pack ZIP + local manifest directory.
 */
@OptIn(ExperimentalCoroutinesApi::class)
object ConsolidationEngine {

    const val WORKER_CONCURRENCY = 8
    private const val REPORT_FILE_NAME = "consolidation_report.json"

    private fun parallelWorkerDispatcher() =
        Dispatchers.IO.limitedParallelism(WORKER_CONCURRENCY)

    fun loadSavedSummary(projectId: String, fileVault: FileVault): ConsolidatedPackSummary? {
        val dir = fileVault.consolidatedDir(projectId)
        val reportFile = File(dir, REPORT_FILE_NAME)
        if (!reportFile.exists()) return null
        val parsed = ConsolidatedPackSummary.fromJson(runCatching { reportFile.readText(Charsets.UTF_8) }.getOrNull() ?: return null)
            ?: return null
        val zipFile = File(parsed.zipFilePath)
        return if (zipFile.exists()) parsed.copy(zipSizeBytes = zipFile.length()) else parsed
    }

    suspend fun consolidateAndBuildMasterPackSuspend(
        project: ProjectEntity,
        repository: IconCraftRepository,
        onProgress: (Int, String) -> Unit = { _, _ -> }
    ): ConsolidatedPackSummary = withContext(Dispatchers.IO) {
        val projectId = project.projectId
        val fileVault = repository.fileVault
        val worker = parallelWorkerDispatcher()

        onProgress(5, "正在加载全部图标包资源与规则…")
        val rawIcons = repository.getIcons(projectId)
        val rawBindings = repository.getBindings(projectId)
        val packs = repository.getPacks(projectId)

        val originalIconCount = rawIcons.size
        val originalRuleCount = rawBindings.size

        // 1. 8-thread hash verification / repair & missing-file filtering
        onProgress(15, "$WORKER_CONCURRENCY 线程校验图标指纹与文件完整性…")
        val verifiedIcons = mutableListOf<IconAssetEntity>()
        val totalRaw = rawIcons.size.coerceAtLeast(1)
        val checkedCounter = AtomicInteger(0)

        for (batch in rawIcons.chunked(32)) {
            val batchVerified = coroutineScope {
                batch.map { icon ->
                    async(worker) {
                        val file = File(icon.originalFilePath)
                        val result = if (!file.exists()) {
                            null
                        } else if (icon.sha256.isNotBlank() && icon.dHash != 0L) {
                            icon
                        } else {
                            val bmp = runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
                            if (bmp != null) {
                                val sha = if (icon.sha256.isBlank()) IconProcessor.computeSha256Png(bmp) else icon.sha256
                                val dHash = if (icon.dHash == 0L) IconProcessor.computeDHash(bmp) else icon.dHash
                                val w = if (icon.width <= 0) bmp.width else icon.width
                                val h = if (icon.height <= 0) bmp.height else icon.height
                                bmp.recycle()
                                icon.copy(sha256 = sha, dHash = dHash, width = w, height = h)
                            } else {
                                icon
                            }
                        }
                        val done = checkedCounter.incrementAndGet()
                        if (done % 60 == 0 || done == totalRaw) {
                            onProgress(15 + (done * 15 / totalRaw), "$WORKER_CONCURRENCY 线程校验指纹 $done/$totalRaw…")
                        }
                        result
                    }
                }.awaitAll()
            }
            batchVerified.filterNotNullTo(verifiedIcons)
        }

        // 2. Icon deduplication (exact SHA-256 + 6-band dHash LSH)
        onProgress(34, "正在识别并合并重复/高相似图标…")
        val activeBoundIconIds = rawBindings.filter { it.isActive }.map { it.iconId }.toHashSet()
        val anyBoundIconIds = rawBindings.map { it.iconId }.toHashSet()

        val clusters = ProjectViewModel.computeDuplicateClusters(verifiedIcons)
        val dupToPrimary = HashMap<String, String>()
        val removedIds = HashSet<String>()

        for (cluster in clusters) {
            val members = listOf(cluster.primaryIcon) + cluster.duplicates
            val chosenPrimary = members.sortedWith(
                compareByDescending<IconAssetEntity> { it.width * it.height }
                    .thenByDescending { activeBoundIconIds.contains(it.iconId) }
                    .thenByDescending { anyBoundIconIds.contains(it.iconId) }
                    .thenByDescending { it.sourcePackName.isNotBlank() }
                    .thenBy { it.createdAt }
            ).first()

            for (member in members) {
                if (member.iconId != chosenPrimary.iconId) {
                    dupToPrimary[member.iconId] = chosenPrimary.iconId
                    removedIds.add(member.iconId)
                }
            }
        }

        val survivingRaw = verifiedIcons.filter { !removedIds.contains(it.iconId) }

        // Global unique resource name normalization across the entire consolidated pack
        val usedResNames = HashSet<String>(survivingRaw.size * 2)
        val normalizedSurvivingIcons = survivingRaw.map { icon ->
            val base = PreFlightSanitizer.sanitizeName(icon.sanitizedResName.ifBlank { icon.displayName })
            var candidate = base
            var suffix = 2
            while (!usedResNames.add(candidate)) {
                candidate = "${base}_$suffix"
                suffix++
            }
            if (candidate != icon.sanitizedResName) {
                icon.copy(sanitizedResName = candidate)
            } else {
                icon
            }
        }
        val survivingIconMap = normalizedSurvivingIcons.associateBy { it.iconId }

        // 3. Organize & deduplicate all binding rules
        onProgress(50, "正在整理并去重全部包名与组件映射规则…")
        var orphanRulesRemoved = 0
        var duplicateRulesRemoved = 0

        val remappedRules = mutableListOf<BindingRuleEntity>()
        for (rule in rawBindings) {
            val targetIconId = dupToPrimary[rule.iconId] ?: rule.iconId
            if (!survivingIconMap.containsKey(targetIconId)) {
                orphanRulesRemoved++
                continue
            }
            val cleanComp = rule.componentInfo.trim()
            if (cleanComp.isBlank()) {
                orphanRulesRemoved++
                continue
            }
            val cleanPkg = rule.packageName.ifBlank { BindingRuleEntity.extractPackageName(cleanComp) }.trim()
            remappedRules.add(
                rule.copy(
                    iconId = targetIconId,
                    componentInfo = cleanComp,
                    packageName = cleanPkg
                )
            )
        }

        // Deduplicate identical (componentInfo, iconId) pairs
        val bestByCompAndIcon = LinkedHashMap<String, BindingRuleEntity>()
        val sortedForDedup = remappedRules.sortedWith(
            compareByDescending<BindingRuleEntity> { it.isActive }
                .thenByDescending { it.matchConfidence }
                .thenByDescending { it.sourcePackName.isNotBlank() }
                .thenBy { it.createdAt }
        )
        for (rule in sortedForDedup) {
            val pairKey = "${rule.componentInfo.lowercase()}|${rule.iconId}"
            if (!bestByCompAndIcon.containsKey(pairKey)) {
                bestByCompAndIcon[pairKey] = rule
            } else {
                duplicateRulesRemoved++
            }
        }

        // Enforce single active rule per componentInfo and packageName, preserving distinct icons as candidates
        val activeComponents = HashSet<String>()
        val activePackages = HashSet<String>()
        val organizedRules = bestByCompAndIcon.values
            .sortedWith(
                compareByDescending<BindingRuleEntity> { it.isActive }
                    .thenByDescending { it.matchConfidence }
                    .thenBy { it.createdAt }
            )
            .map { rule ->
                val compKey = rule.componentInfo.lowercase()
                val pkgKey = rule.packageName.lowercase()
                val shouldBeActive = !activeComponents.contains(compKey) &&
                    (pkgKey.isEmpty() || !activePackages.contains(pkgKey))
                if (shouldBeActive) {
                    activeComponents.add(compKey)
                    if (pkgKey.isNotEmpty()) activePackages.add(pkgKey)
                }
                if (rule.isActive == shouldBeActive) rule else rule.copy(isActive = shouldBeActive)
            }

        // 4. Persist consolidated icons & rules atomically in ONE Room transaction + clean duplicate files
        // 4. Persist consolidated icons & rules atomically in ONE Room transaction + clean duplicate files
        onProgress(64, "正在同步去重后的数据到本地数据库…")
        val masterPackId = "consolidated_master_$projectId"
        val consolidatedDir = fileVault.consolidatedDir(projectId)
        val consolidatedIconsDir = File(consolidatedDir, "icons").apply { mkdirs() }
        val consolidatedThumbsDir = File(consolidatedDir, "thumbs").apply { mkdirs() }

        // Parallel copy surviving icon files to consolidatedDir
        coroutineScope {
            normalizedSurvivingIcons.chunked(32).forEach { chunk ->
                chunk.map { icon ->
                    async(worker) {
                        val srcFile = File(icon.originalFilePath)
                        val destFile = File(consolidatedIconsDir, "${icon.sanitizedResName}.png")
                        if (srcFile.exists() && (!destFile.exists() || destFile.length() == 0L)) {
                            srcFile.copyTo(destFile, overwrite = true)
                        }
                        val srcThumb = File(icon.thumbCacheKey)
                        val destThumb = File(consolidatedThumbsDir, "${icon.sanitizedResName}.png")
                        if (srcThumb.exists() && (!destThumb.exists() || destThumb.length() == 0L)) {
                            srcThumb.copyTo(destThumb, overwrite = true)
                        } else if (destFile.exists() && (!destThumb.exists() || destThumb.length() == 0L)) {
                            destFile.copyTo(destThumb, overwrite = true)
                        }
                    }
                }.awaitAll()
            }
        }

        val finalSurvivingIcons = normalizedSurvivingIcons.map { icon ->
            val destFile = File(consolidatedIconsDir, "${icon.sanitizedResName}.png")
            val destThumb = File(consolidatedThumbsDir, "${icon.sanitizedResName}.png")
            icon.copy(
                originalFilePath = if (destFile.exists()) destFile.absolutePath else icon.originalFilePath,
                thumbCacheKey = if (destThumb.exists()) destThumb.absolutePath else icon.thumbCacheKey,
                packId = masterPackId,
                sourcePackName = "汇总完整包"
            )
        }
        val finalOrganizedRules = organizedRules.map { rule ->
            rule.copy(
                packId = masterPackId,
                sourcePackName = "汇总完整包"
            )
        }

        val masterPack = IconPackEntity(
            packId = masterPackId,
            projectId = projectId,
            displayName = "汇总完整包",
            sanitizedFolderName = "consolidated_master",
            sourceType = "CONSOLIDATED",
            localDirPath = consolidatedDir.absolutePath,
            iconCount = finalSurvivingIcons.size,
            mappingCount = finalOrganizedRules.size,
            isEnabled = true
        )

        val rawIconById = rawIcons.associateBy { it.iconId }
        val survivingIds = finalSurvivingIcons.mapTo(HashSet(finalSurvivingIcons.size * 2)) { it.iconId }
        val removedIcons = rawIcons.filter { !survivingIds.contains(it.iconId) }
        val survivingPaths = finalSurvivingIcons.mapTo(HashSet(finalSurvivingIcons.size * 2)) { it.originalFilePath }
        val changedIcons = finalSurvivingIcons.filter { icon ->
            val orig = rawIconById[icon.iconId]
            orig == null || orig != icon
        }

        repository.consolidateDatabaseAtomic(
            projectId = projectId,
            removedIcons = removedIcons,
            survivingPaths = survivingPaths,
            changedIcons = changedIcons,
            organizedBindings = finalOrganizedRules,
            updatedPacks = listOf(masterPack)
        )

        // 5. Stream complete consolidated master pack manifests & icons (zero huge DOM/String OOM spikes)
        onProgress(68, "正在生成汇总清单与配置文件…")
        val activeRules = organizedRules.filter { it.isActive }
        val candidateRulesCount = organizedRules.count { !it.isActive }
        val iconResById = HashMap<String, String>(normalizedSurvivingIcons.size * 2)
        for (icon in normalizedSurvivingIcons) {
            iconResById[icon.iconId] = icon.sanitizedResName
        }

        val appfilterFile = File(consolidatedDir, "appfilter.xml")
        val drawableFile = File(consolidatedDir, "drawable.xml")
        val iconPackFile = File(consolidatedDir, "icon_pack.xml")
        val mappingFile = File(consolidatedDir, "mapping.json")

        writeConsolidatedAppFilterFile(appfilterFile, activeRules, iconResById)
        writeDrawableXmlFile(drawableFile, normalizedSurvivingIcons)
        writeIconPackXmlFile(iconPackFile, normalizedSurvivingIcons)
        writeConsolidatedMappingJsonFile(mappingFile, organizedRules, iconResById)

        val outZipName = "${PreFlightSanitizer.sanitizeName(project.name)}_汇总完整包.zip"
        val outZipFile = File(fileVault.exportsDir(), outZipName)
        if (outZipFile.exists()) outZipFile.delete()

        val sourceNames = buildList {
            packs.mapTo(this) { it.displayName }
            normalizedSurvivingIcons.map { it.sourcePackName }
                .filter { it.isNotBlank() && !contains(it) }
                .forEach { add(it) }
        }

        val provisionalSummary = ConsolidatedPackSummary(
            projectId = projectId,
            sourcePackCount = packs.size.coerceAtLeast(sourceNames.size),
            sourcePackNames = sourceNames,
            originalIconCount = originalIconCount,
            finalIconCount = normalizedSurvivingIcons.size,
            duplicateIconsRemoved = removedIds.size,
            originalRuleCount = originalRuleCount,
            finalActiveRuleCount = activeRules.size,
            finalCandidateRuleCount = candidateRulesCount,
            duplicateRulesRemoved = duplicateRulesRemoved,
            orphanRulesRemoved = orphanRulesRemoved,
            zipFilePath = outZipFile.absolutePath,
            zipFileName = outZipName,
            zipSizeBytes = 0L
        )
        val reportJson = provisionalSummary.toJson()
        val reportFile = File(consolidatedDir, REPORT_FILE_NAME).apply { writeText(reportJson, Charsets.UTF_8) }

        val totalExport = normalizedSurvivingIcons.size.coerceAtLeast(1)
        val exportCounter = AtomicInteger(0)

        ZipOutputStream(BufferedOutputStream(FileOutputStream(outZipFile), 65536)).use { zos ->
            copyFileEntry(zos, "appfilter.xml", appfilterFile)
            copyFileEntry(zos, "drawable.xml", drawableFile)
            copyFileEntry(zos, "icon_pack.xml", iconPackFile)
            copyFileEntry(zos, "mapping.json", mappingFile)
            copyFileEntry(zos, REPORT_FILE_NAME, reportFile)

            for (batch in normalizedSurvivingIcons.chunked(16)) {
                val loadedBytes = coroutineScope {
                    batch.map { icon ->
                        async(worker) {
                            val srcFile = File(icon.originalFilePath)
                            val bytes = if (srcFile.exists()) {
                                BufferedInputStream(FileInputStream(srcFile), 16384).use { it.readBytes() }
                            } else {
                                null
                            }
                            val done = exportCounter.incrementAndGet()
                            if (done % 48 == 0 || done == totalExport) {
                                onProgress(
                                    70 + (done * 28 / totalExport),
                                    "$WORKER_CONCURRENCY 线程打包汇总包 $done/$totalExport…"
                                )
                            }
                            icon.sanitizedResName to bytes
                        }
                    }.awaitAll()
                }
                for ((resName, bytes) in loadedBytes) {
                    if (bytes == null) continue
                    zos.putNextEntry(ZipEntry("icons/$resName.png"))
                    zos.write(bytes)
                    zos.closeEntry()
                }
            }
        }

        val finalSummary = provisionalSummary.copy(
            zipSizeBytes = outZipFile.length(),
            updatedAt = System.currentTimeMillis()
        )
        File(consolidatedDir, REPORT_FILE_NAME).writeText(finalSummary.toJson(), Charsets.UTF_8)
        onProgress(100, "汇总包整理完成：${finalSummary.finalIconCount} 枚图标，${finalSummary.finalActiveRuleCount} 条生效规则")
        finalSummary
    }

    private fun writeConsolidatedAppFilterFile(
        outFile: File,
        activeRules: List<BindingRuleEntity>,
        iconResById: Map<String, String>
    ) {
        BufferedWriter(OutputStreamWriter(FileOutputStream(outFile), Charsets.UTF_8), 65536).use { w ->
            w.write("""<?xml version="1.0" encoding="utf-8"?>""")
            w.newLine()
            w.write("<resources>")
            w.newLine()
            val seenComponents = HashSet<String>(activeRules.size * 2)
            for (rule in activeRules) {
                val drawable = iconResById[rule.iconId] ?: continue
                if (!seenComponents.add(rule.componentInfo)) continue
                val comp = escapeXml(rule.componentInfo)
                val draw = escapeXml(drawable)
                if (rule.isDynamicCalendar) {
                    w.write("""    <calendar component="$comp" prefix="${draw}_" />""")
                } else {
                    w.write("""    <item component="$comp" drawable="$draw" />""")
                }
                w.newLine()
            }
            w.write("</resources>")
            w.newLine()
        }
    }

    private fun writeDrawableXmlFile(outFile: File, icons: List<IconAssetEntity>) {
        BufferedWriter(OutputStreamWriter(FileOutputStream(outFile), Charsets.UTF_8), 65536).use { w ->
            w.write("""<?xml version="1.0" encoding="utf-8"?>""")
            w.newLine()
            w.write("<resources>")
            w.newLine()
            w.write("""    <version>1</version>""")
            w.newLine()
            w.write("""    <category title="All Icons" />""")
            w.newLine()
            for (icon in icons) {
                w.write("""    <item drawable="${escapeXml(icon.sanitizedResName)}" />""")
                w.newLine()
            }
            w.write("</resources>")
            w.newLine()
        }
    }

    private fun writeIconPackXmlFile(outFile: File, icons: List<IconAssetEntity>) {
        BufferedWriter(OutputStreamWriter(FileOutputStream(outFile), Charsets.UTF_8), 65536).use { w ->
            w.write("""<?xml version="1.0" encoding="utf-8"?>""")
            w.newLine()
            w.write("<resources>")
            w.newLine()
            w.write("""    <string-array name="icon_pack">""")
            w.newLine()
            for (icon in icons) {
                w.write("""        <item>${escapeXml(icon.sanitizedResName)}</item>""")
                w.newLine()
            }
            w.write("""    </string-array>""")
            w.newLine()
            w.write("</resources>")
            w.newLine()
        }
    }

    private fun writeConsolidatedMappingJsonFile(
        outFile: File,
        organizedRules: List<BindingRuleEntity>,
        iconResById: Map<String, String>
    ) {
        BufferedWriter(OutputStreamWriter(FileOutputStream(outFile), Charsets.UTF_8), 65536).use { w ->
            w.write("[")
            w.newLine()
            var first = true
            for (rule in organizedRules) {
                val drawable = iconResById[rule.iconId] ?: continue
                if (!first) {
                    w.write(",")
                    w.newLine()
                }
                first = false
                w.write("  {")
                w.write("\"componentInfo\":${JSONObject.quote(rule.componentInfo)},")
                w.write("\"packageName\":${JSONObject.quote(rule.packageName)},")
                w.write("\"drawable\":${JSONObject.quote(drawable)},")
                w.write("\"iconId\":${JSONObject.quote(rule.iconId)},")
                w.write("\"isDynamicCalendar\":${rule.isDynamicCalendar},")
                w.write("\"isActive\":${rule.isActive},")
                w.write("\"sourcePackName\":${JSONObject.quote(rule.sourcePackName)}")
                w.write("}")
            }
            w.newLine()
            w.write("]")
            w.newLine()
        }
    }

    private fun copyFileEntry(zos: ZipOutputStream, entryName: String, file: File) {
        zos.putNextEntry(ZipEntry(entryName))
        BufferedInputStream(FileInputStream(file), 32768).use { ins ->
            ins.copyTo(zos, 32768)
        }
        zos.closeEntry()
    }

    private fun escapeXml(value: String): String = value
        .replace("&", "&amp;")
        .replace("\"", "&quot;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
}
