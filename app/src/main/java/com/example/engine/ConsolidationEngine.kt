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
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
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
 * Automatically consolidates multiple imported icon packs / icon ZIPs using 12 worker threads:
 * 1) Verifies icon hashes in parallel;
 * 2) Deduplicates exact & visually similar icons while preserving rule provenance;
 * 3) Organizes & deduplicates all component/package mapping rules with single-active invariant;
 * 4) Exports a complete, conflict-free consolidated pack ZIP + local manifest directory.
 */
@OptIn(ExperimentalCoroutinesApi::class)
object ConsolidationEngine {

    const val WORKER_CONCURRENCY = 12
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

        // 1. 12-thread hash verification / repair & missing-file filtering
        onProgress(15, "$WORKER_CONCURRENCY 线程校验图标指纹与文件完整性…")
        val verifiedIcons = mutableListOf<IconAssetEntity>()
        val totalRaw = rawIcons.size.coerceAtLeast(1)
        val checkedCounter = AtomicInteger(0)

        for (batch in rawIcons.chunked(60)) {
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

        // 4. Persist consolidated icons & rules to Room + remove duplicate files
        onProgress(64, "正在同步去重后的数据到本地数据库…")
        if (removedIds.isNotEmpty()) {
            repository.deleteIcons(projectId, removedIds.toList())
        }
        for (chunk in normalizedSurvivingIcons.chunked(250)) {
            repository.upsertIcons(chunk)
        }
        repository.replaceBindingsForProject(projectId, organizedRules)

        // Refresh pack group statistics post-deduplication
        if (packs.isNotEmpty()) {
            val iconCountsByPack = normalizedSurvivingIcons.groupingBy { it.packId }.eachCount()
            val ruleCountsByPack = organizedRules.groupingBy { it.packId }.eachCount()
            val updatedPacks = packs.map { pack ->
                pack.copy(
                    iconCount = iconCountsByPack[pack.packId] ?: 0,
                    mappingCount = ruleCountsByPack[pack.packId] ?: 0
                )
            }
            repository.upsertPacks(updatedPacks)
        }

        // 5. Build complete consolidated master pack (appfilter.xml + drawable.xml + icon_pack.xml + mapping.json + icons/*.png)
        val activeRules = organizedRules.filter { it.isActive }
        val candidateRulesCount = organizedRules.count { !it.isActive }
        val iconResById = normalizedSurvivingIcons.associate { it.iconId to it.sanitizedResName }

        val appfilterXml = buildConsolidatedAppFilterXml(activeRules, iconResById)
        val drawableXml = ArscAndAxmlWriter.buildDrawableXml(normalizedSurvivingIcons.map { it.sanitizedResName })
        val iconPackXml = ArscAndAxmlWriter.buildIconPackXml(normalizedSurvivingIcons.map { it.sanitizedResName })
        val mappingJson = buildConsolidatedMappingJson(organizedRules, iconResById)

        val consolidatedDir = fileVault.consolidatedDir(projectId)
        File(consolidatedDir, "appfilter.xml").writeText(appfilterXml, Charsets.UTF_8)
        File(consolidatedDir, "drawable.xml").writeText(drawableXml, Charsets.UTF_8)
        File(consolidatedDir, "icon_pack.xml").writeText(iconPackXml, Charsets.UTF_8)
        File(consolidatedDir, "mapping.json").writeText(mappingJson, Charsets.UTF_8)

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
        File(consolidatedDir, REPORT_FILE_NAME).writeText(reportJson, Charsets.UTF_8)

        val totalExport = normalizedSurvivingIcons.size.coerceAtLeast(1)
        val exportCounter = AtomicInteger(0)

        ZipOutputStream(BufferedOutputStream(FileOutputStream(outZipFile), 65536)).use { zos ->
            writeTextEntry(zos, "appfilter.xml", appfilterXml)
            writeTextEntry(zos, "drawable.xml", drawableXml)
            writeTextEntry(zos, "icon_pack.xml", iconPackXml)
            writeTextEntry(zos, "mapping.json", mappingJson)
            writeTextEntry(zos, REPORT_FILE_NAME, reportJson)

            for (batch in normalizedSurvivingIcons.chunked(60)) {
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

    private fun buildConsolidatedAppFilterXml(
        activeRules: List<BindingRuleEntity>,
        iconResById: Map<String, String>
    ): String = buildString {
        appendLine("""<?xml version="1.0" encoding="utf-8"?>""")
        appendLine("<resources>")
        val seenComponents = HashSet<String>()
        for (rule in activeRules) {
            val drawable = iconResById[rule.iconId] ?: continue
            if (!seenComponents.add(rule.componentInfo)) continue
            val comp = escapeXml(rule.componentInfo)
            val draw = escapeXml(drawable)
            if (rule.isDynamicCalendar) {
                appendLine("""    <calendar component="$comp" prefix="${draw}_" />""")
            } else {
                appendLine("""    <item component="$comp" drawable="$draw" />""")
            }
        }
        appendLine("</resources>")
    }

    private fun buildConsolidatedMappingJson(
        organizedRules: List<BindingRuleEntity>,
        iconResById: Map<String, String>
    ): String {
        val arr = JSONArray()
        for (rule in organizedRules) {
            val drawable = iconResById[rule.iconId] ?: continue
            arr.put(
                JSONObject().apply {
                    put("componentInfo", rule.componentInfo)
                    put("packageName", rule.packageName)
                    put("drawable", drawable)
                    put("iconId", rule.iconId)
                    put("isDynamicCalendar", rule.isDynamicCalendar)
                    put("isActive", rule.isActive)
                    put("sourcePackName", rule.sourcePackName)
                }
            )
        }
        return arr.toString(2)
    }

    private fun writeTextEntry(zos: ZipOutputStream, name: String, content: String) {
        zos.putNextEntry(ZipEntry(name))
        zos.write(content.toByteArray(Charsets.UTF_8))
        zos.closeEntry()
    }

    private fun escapeXml(value: String): String = value
        .replace("&", "&amp;")
        .replace("\"", "&quot;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
}
