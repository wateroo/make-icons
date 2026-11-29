package com.example.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.example.data.local.AppEntryEntity
import com.example.data.local.BindingRuleEntity
import com.example.data.local.FileVault
import com.example.data.local.IconAssetEntity
import com.example.data.local.ProjectEntity
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Handles exporting and importing full .iconcraft.zip project archives, as well as
 * importing icons from external .apk, .zip (图标包maker), .png, and .svg files.
 */
object ProjectArchiveEngine {

    fun exportProjectArchive(
        project: ProjectEntity,
        apps: List<AppEntryEntity>,
        icons: List<IconAssetEntity>,
        bindings: List<BindingRuleEntity>,
        fileVault: FileVault
    ): File {
        val outFile = File(fileVault.exportsDir(), "${PreFlightSanitizer.sanitizeName(project.name)}.iconcraft.zip")
        if (outFile.exists()) outFile.delete()

        val manifest = JSONObject().apply {
            put("format", "iconcraft_project_v1")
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
            put("icons", JSONArray().apply {
                icons.forEach { i ->
                    put(JSONObject().apply {
                        put("iconId", i.iconId)
                        put("sanitizedResName", i.sanitizedResName)
                        put("displayName", i.displayName)
                        put("origin", i.origin)
                        put("hasCustomOverride", i.hasCustomOverride)
                        put("overrideRecipeJson", i.overrideRecipeJson ?: JSONObject.NULL)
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

    data class ImportedProjectBundle(
        val project: ProjectEntity,
        val apps: List<AppEntryEntity>,
        val icons: List<IconAssetEntity>,
        val bindings: List<BindingRuleEntity>
    )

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

                val iconIdMap = HashMap<String, String>()
                val icons = mutableListOf<IconAssetEntity>()
                val iconsArr = root.optJSONArray("icons") ?: JSONArray()
                for (i in 0 until iconsArr.length()) {
                    val obj = iconsArr.getJSONObject(i)
                    val oldId = obj.getString("iconId")
                    val newId = UUID.randomUUID().toString()
                    iconIdMap[oldId] = newId

                    val entry = zip.getEntry("icons/$oldId.png") ?: continue
                    val bmp = zip.getInputStream(entry).use { BitmapFactory.decodeStream(it) } ?: continue
                    val (iconFile, thumbFile) = fileVault.saveNormalizedIconAndThumb(newProjectId, newId, bmp)
                    val sha = IconProcessor.computeSha256Png(bmp)
                    val dHash = IconProcessor.computeDHash(bmp)
                    bmp.recycle()

                    val overrideRaw = if (obj.isNull("overrideRecipeJson")) null else obj.optString("overrideRecipeJson")
                    icons.add(
                        IconAssetEntity(
                            iconId = newId,
                            projectId = newProjectId,
                            sanitizedResName = obj.optString("sanitizedResName", "ic_imported"),
                            displayName = obj.optString("displayName", "Imported"),
                            originalFilePath = iconFile.absolutePath,
                            thumbCacheKey = thumbFile.absolutePath,
                            sha256 = sha,
                            dHash = dHash,
                            width = 512,
                            height = 512,
                            origin = obj.optString("origin", "IMPORTED"),
                            hasCustomOverride = obj.optBoolean("hasCustomOverride", false),
                            overrideRecipeJson = overrideRaw
                        )
                    )
                }

                val bindings = mutableListOf<BindingRuleEntity>()
                val bArr = root.optJSONArray("bindings") ?: JSONArray()
                for (i in 0 until bArr.length()) {
                    val b = bArr.getJSONObject(i)
                    val mappedId = iconIdMap[b.optString("iconId")] ?: continue
                    bindings.add(
                        BindingRuleEntity(
                            ruleId = UUID.randomUUID().toString(),
                            projectId = newProjectId,
                            iconId = mappedId,
                            componentInfo = b.optString("componentInfo"),
                            isDynamicCalendar = b.optBoolean("isDynamicCalendar", false),
                            matchConfidence = b.optDouble("matchConfidence", 1.0).toFloat()
                        )
                    )
                }

                ImportedProjectBundle(project, apps, icons, bindings)
            }
        } catch (_: Exception) {
            null
        } finally {
            tempZip.delete()
        }
    }

    /**
     * Imports external .apk / .zip / .png / .svg icon assets cleanly into normalized 512px PNGs.
     */
    fun importExternalResourceFile(
        context: Context,
        projectId: String,
        uri: Uri,
        displayFileName: String,
        fileVault: FileVault,
        onProgress: (Int, String) -> Unit
    ): Pair<List<IconAssetEntity>, List<BindingRuleEntity>> {
        val lower = displayFileName.lowercase()
        val icons = mutableListOf<IconAssetEntity>()
        val bindings = mutableListOf<BindingRuleEntity>()

        when {
            lower.endsWith(".svg") -> {
                onProgress(25, "正在栅格化 SVG 矢量图标…")
                val svgText = context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText()
                    ?: return emptyList<IconAssetEntity>() to emptyList()
                val bmp = SvgPathParser.rasterizeSvgXml(svgText, 512)
                if (bmp != null) {
                    val icon = persistImportedBitmap(projectId, displayFileName.substringBeforeLast('.'), bmp, fileVault)
                    bmp.recycle()
                    icons.add(icon)
                }
            }
            lower.endsWith(".png") || lower.endsWith(".webp") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") -> {
                onProgress(25, "正在裁边归一化位图…")
                val raw = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                if (raw != null) {
                    val norm = IconProcessor.autoTrimAndNormalize(raw, 512)
                    raw.recycle()
                    val icon = persistImportedBitmap(projectId, displayFileName.substringBeforeLast('.'), norm, fileVault)
                    norm.recycle()
                    icons.add(icon)
                }
            }
            lower.endsWith(".apk") || lower.endsWith(".zip") -> {
                val tempFile = File(fileVault.tempBuildDir(), "ext_import_${System.currentTimeMillis()}.zip")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(tempFile).use { output -> input.copyTo(output) }
                }
                try {
                    ZipFile(tempFile).use { zip ->
                        val isApk = lower.endsWith(".apk")
                        val resolver = if (isApk) ExternalApkResourceResolver(zip) else null
                        val entries = zip.entries().toList()

                        // Collect appfilter.xml if present (plain or binary)
                        val appfilterMap = HashMap<String, MutableList<String>>() // drawableName -> list of ComponentInfo
                        entries.firstOrNull { it.name.endsWith("appfilter.xml") }?.let { afEntry ->
                            val afBytes = zip.getInputStream(afEntry).use { it.readBytes() }
                            val text = afBytes.toString(Charsets.UTF_8)
                            if (text.contains("<resources") || text.contains("<item")) {
                                parsePlainAppFilterToMap(text, appfilterMap)
                            }
                        }

                        // Rank icon candidate entries (prefer drawable-xxxhdpi/xxhdpi/nodpi/icons/)
                        val candidates = entries.filter { e ->
                            !e.isDirectory &&
                                (e.name.endsWith(".png", true) ||
                                    e.name.endsWith(".svg", true) ||
                                    (isApk && e.name.startsWith("res/drawable") && e.name.endsWith(".xml", true))) &&
                                !e.name.contains("abc_") &&
                                !e.name.contains("ic_launcher_background")
                        }.take(600)

                        val seenResNames = HashSet<String>()
                        val total = candidates.size.coerceAtLeast(1)
                        candidates.forEachIndexed { idx, entry ->
                            val baseName = entry.name.substringAfterLast('/').substringBeforeLast('.')
                            if (baseName.isBlank() || baseName in setOf("iconback", "iconmask", "iconupon")) return@forEachIndexed
                            if (!seenResNames.add(baseName.lowercase())) return@forEachIndexed

                            val bmp: Bitmap? = when {
                                entry.name.endsWith(".svg", true) -> {
                                    val svg = zip.getInputStream(entry).bufferedReader().readText()
                                    SvgPathParser.rasterizeSvgXml(svg, 512)
                                }
                                entry.name.endsWith(".xml", true) && isApk -> {
                                    resolver?.decodeDrawableToBitmap(entry.name, 512)
                                }
                                else -> {
                                    zip.getInputStream(entry).use { BitmapFactory.decodeStream(it) }
                                }
                            }

                            if (bmp != null) {
                                val norm = IconProcessor.autoTrimAndNormalize(bmp, 512)
                                bmp.recycle()
                                val entity = persistImportedBitmap(projectId, baseName, norm, fileVault)
                                norm.recycle()
                                icons.add(entity)

                                appfilterMap[baseName]?.forEach { comp ->
                                    bindings.add(
                                        BindingRuleEntity(
                                            ruleId = UUID.randomUUID().toString(),
                                            projectId = projectId,
                                            iconId = entity.iconId,
                                            componentInfo = comp,
                                            matchConfidence = 1.0f
                                        )
                                    )
                                }
                            }
                            if (idx % 10 == 0 || idx == total - 1) {
                                onProgress(10 + ((idx + 1) * 85 / total), "已解析 ${idx + 1}/$total 个图标资源…")
                            }
                        }
                    }
                } finally {
                    tempFile.delete()
                }
            }
        }
        onProgress(100, "导入完成（${icons.size} 个图标）")
        return icons to bindings
    }

    private fun parsePlainAppFilterToMap(xml: String, out: MutableMap<String, MutableList<String>>) {
        val regex = Regex("""component="([^"]+)"\s+drawable="([^"]+)"""")
        regex.findAll(xml).forEach { m ->
            val comp = m.groupValues[1]
            val drawable = m.groupValues[2]
            out.getOrPut(drawable) { mutableListOf() }.add(comp)
        }
    }

    private fun persistImportedBitmap(
        projectId: String,
        rawName: String,
        bitmap512: Bitmap,
        fileVault: FileVault
    ): IconAssetEntity {
        val iconId = UUID.randomUUID().toString()
        val (iconFile, thumbFile) = fileVault.saveNormalizedIconAndThumb(projectId, iconId, bitmap512)
        val sha = IconProcessor.computeSha256Png(bitmap512)
        val dHash = IconProcessor.computeDHash(bitmap512)
        val safeName = PreFlightSanitizer.sanitizeName(rawName)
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
            origin = "IMPORTED"
        )
    }
}
