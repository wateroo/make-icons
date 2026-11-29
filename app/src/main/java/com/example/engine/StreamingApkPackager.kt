package com.example.engine

import android.graphics.Bitmap
import com.android.apksig.ApkSigner
import com.android.apksig.util.DataSources
import com.example.data.local.AppEntryEntity
import com.example.data.local.FileVault
import com.example.data.local.ProjectEntity
import com.example.data.model.CraftRecipe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@OptIn(ExperimentalCoroutinesApi::class)
object StreamingApkPackager {

    private val workerConcurrency: Int
        get() = Runtime.getRuntime().availableProcessors().coerceIn(2, 6)

    private fun parallelWorkerDispatcher() =
        Dispatchers.Default.limitedParallelism(workerConcurrency)

    fun buildSignedApk(
        project: ProjectEntity,
        plan: SanitizedPackPlan,
        fileVault: FileVault,
        onProgress: (Int, String) -> Unit
    ): Pair<File, String> = runBlocking(Dispatchers.Default) {
        buildSignedApkSuspend(project, plan, fileVault, onProgress)
    }

    suspend fun buildSignedApkSuspend(
        project: ProjectEntity,
        plan: SanitizedPackPlan,
        fileVault: FileVault,
        onProgress: (Int, String) -> Unit
    ): Pair<File, String> {
        fileVault.clearTempBuild()
        val tempDir = fileVault.tempBuildDir()
        val renderedDir = File(tempDir, "rendered").apply { mkdirs() }

        val globalRecipe = CraftRecipe.fromJson(project.globalCraftRecipeJson)
        val resPx = project.exportResolutionPx.coerceIn(192, 432)

        onProgress(5, "正在生成全局遮罩 (iconback / iconmask / iconupon)…")
        val (backBmp, maskBmp, uponBmp) = CraftRenderEngine.renderMaskSet(globalRecipe, resPx)
        savePng(File(renderedDir, "iconback.png"), backBmp)
        savePng(File(renderedDir, "iconmask.png"), maskBmp)
        savePng(File(renderedDir, "iconupon.png"), uponBmp)
        backBmp.recycle()
        maskBmp.recycle()
        uponBmp.recycle()

        val total = plan.icons.size.coerceAtLeast(1)
        val completed = AtomicInteger(0)
        val worker = parallelWorkerDispatcher()

        for (batch in plan.icons.chunked(24)) {
            coroutineScope {
                batch.map { entry ->
                    async(worker) {
                        val icon = entry.icon
                        val recipe = if (icon.hasCustomOverride && !icon.overrideRecipeJson.isNullOrBlank()) {
                            CraftRecipe.fromJson(icon.overrideRecipeJson)
                        } else {
                            globalRecipe
                        }
                        val fg = fileVault.loadBitmap(icon.originalFilePath)
                        val rendered = CraftRenderEngine.renderIcon(fg, recipe, resPx, dynamicCalendarDay = null)
                        savePng(File(renderedDir, "${entry.safeResName}.png"), rendered)
                        fg?.recycle()
                        rendered.recycle()

                        val done = completed.incrementAndGet()
                        if (done % 12 == 0 || done == total) {
                            val pct = 10 + (done * 55 / total)
                            onProgress(pct, "多线程并发渲染 $done/$total (${resPx}px nodpi)…")
                        }
                    }
                }.awaitAll()
            }
        }

        onProgress(68, "正在编码 AndroidManifest.xml 与 resources.arsc…")
        val builtRes = ArscAndAxmlWriter.buildAll(project, plan.icons, plan.bindings)

        onProgress(76, "正在流式写入 4 字节对齐 APK 容器…")
        val unsignedApk = File(tempDir, "unsigned.apk")
        writeAlignedUnsignedApk(
            unsignedApk = unsignedApk,
            builtRes = builtRes,
            renderedDir = renderedDir,
            iconNames = listOf("iconback", "iconmask", "iconupon") + plan.icons.map { it.safeResName }
        )

        onProgress(88, "正在使用持久化密钥执行 APK v1+v2+v3 流式签名…")
        val creds = KeystoreManager.getOrCreateSigningCredentials(fileVault.keystoreDir(), project.keystoreAlias)
        val safeFileName = "${PreFlightSanitizer.sanitizeName(project.name)}_v${project.versionCode}.apk"
        val signedApk = File(fileVault.exportsDir(), safeFileName)
        if (signedApk.exists()) signedApk.delete()

        val signerConfig = ApkSigner.SignerConfig.Builder(
            project.keystoreAlias,
            creds.privateKey,
            listOf(creds.certificate)
        ).build()

        RandomAccessFile(unsignedApk, "r").use { raf ->
            val inputDs = DataSources.asDataSource(raf)
            ApkSigner.Builder(listOf(signerConfig))
                .setInputApk(inputDs)
                .setOutputApk(signedApk)
                .setMinSdkVersion(24)
                .setV1SigningEnabled(true)
                .setV2SigningEnabled(true)
                .setV3SigningEnabled(true)
                .build()
                .sign()
        }

        val shaShort = computeFileSha256Short(signedApk)
        fileVault.clearTempBuild()
        onProgress(100, "签名 APK 构建完成")
        return signedApk to shaShort
    }

    private fun writeAlignedUnsignedApk(
        unsignedApk: File,
        builtRes: ArscAndAxmlWriter.BuiltPackResources,
        renderedDir: File,
        iconNames: List<String>
    ) {
        val countingOut = CountingOutputStream(BufferedOutputStream(FileOutputStream(unsignedApk), 65536))
        ZipOutputStream(countingOut).use { zos ->
            // 1. resources.arsc MUST be STORED (uncompressed) and 4-byte aligned for Android 11+
            writeAlignedStoredEntry(zos, countingOut, "resources.arsc", builtRes.resourcesArsc)

            // 2. Binary AndroidManifest.xml
            writeDeflatedEntry(zos, "AndroidManifest.xml", builtRes.manifestAxml)

            // 3. res/xml/ binary XMLs + assets/ plain XMLs for universal launcher compatibility
            writeDeflatedEntry(zos, "res/xml/appfilter.xml", builtRes.appfilterAxml)
            writeDeflatedEntry(zos, "res/xml/drawable.xml", builtRes.drawableAxml)
            writeDeflatedEntry(zos, "res/xml/icon_pack.xml", builtRes.iconPackAxml)

            writeDeflatedEntry(zos, "assets/appfilter.xml", builtRes.appfilterTextXml.toByteArray(Charsets.UTF_8))
            writeDeflatedEntry(zos, "assets/drawable.xml", builtRes.drawableTextXml.toByteArray(Charsets.UTF_8))
            writeDeflatedEntry(zos, "assets/icon_pack.xml", builtRes.iconPackTextXml.toByteArray(Charsets.UTF_8))

            // 4. Stream PNGs directly into res/drawable-nodpi/ without keeping them all in memory
            val buffer = ByteArray(16384)
            for (name in iconNames) {
                val file = File(renderedDir, "$name.png")
                if (!file.exists()) continue
                val entry = ZipEntry("res/drawable-nodpi/$name.png")
                zos.putNextEntry(entry)
                BufferedInputStream(FileInputStream(file), 16384).use { input ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        zos.write(buffer, 0, read)
                    }
                }
                zos.closeEntry()
            }
        }
    }

    private fun writeAlignedStoredEntry(
        zos: ZipOutputStream,
        countingOut: CountingOutputStream,
        name: String,
        data: ByteArray
    ) {
        zos.flush()
        val currentPos = countingOut.bytesWritten
        val localHeaderLen = 30 + name.toByteArray(Charsets.UTF_8).size
        val dataStart = currentPos + localHeaderLen
        val mod = (dataStart % 4L).toInt()
        val pad = if (mod == 0) 0 else (4 - mod)

        val crc = CRC32().apply { update(data) }.value
        val entry = ZipEntry(name).apply {
            method = ZipEntry.STORED
            size = data.size.toLong()
            compressedSize = data.size.toLong()
            this.crc = crc
            if (pad > 0) {
                extra = ByteArray(pad)
            }
        }
        zos.putNextEntry(entry)
        zos.write(data)
        zos.closeEntry()
    }

    private fun writeDeflatedEntry(zos: ZipOutputStream, name: String, data: ByteArray) {
        zos.putNextEntry(ZipEntry(name))
        zos.write(data)
        zos.closeEntry()
    }

    private fun savePng(target: File, bitmap: Bitmap) {
        FileOutputStream(target).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
    }

    fun computeFileSha256Short(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(16384)
        FileInputStream(file).use { input ->
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().take(6).joinToString("") { "%02X".format(it) }
    }

    private class CountingOutputStream(private val delegate: BufferedOutputStream) : java.io.OutputStream() {
        var bytesWritten: Long = 0L
            private set

        override fun write(b: Int) {
            delegate.write(b)
            bytesWritten++
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            delegate.write(b, off, len)
            bytesWritten += len
        }

        override fun flush() = delegate.flush()
        override fun close() = delegate.close()
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
object PackExportGenerators {

    private val workerConcurrency: Int
        get() = Runtime.getRuntime().availableProcessors().coerceIn(2, 6)

    private fun parallelWorkerDispatcher() =
        Dispatchers.Default.limitedParallelism(workerConcurrency)

    fun buildStandardZip(
        project: ProjectEntity,
        plan: SanitizedPackPlan,
        fileVault: FileVault,
        onProgress: (Int, String) -> Unit
    ): Pair<File, String> = runBlocking(Dispatchers.Default) {
        buildStandardZipSuspend(project, plan, fileVault, onProgress)
    }

    suspend fun buildStandardZipSuspend(
        project: ProjectEntity,
        plan: SanitizedPackPlan,
        fileVault: FileVault,
        onProgress: (Int, String) -> Unit
    ): Pair<File, String> {
        val globalRecipe = CraftRecipe.fromJson(project.globalCraftRecipeJson)
        val resPx = project.exportResolutionPx.coerceIn(192, 432)
        val outFile = File(fileVault.exportsDir(), "${PreFlightSanitizer.sanitizeName(project.name)}_maker_v${project.versionCode}.zip")
        if (outFile.exists()) outFile.delete()

        val iconIdToName = plan.icons.associate { it.icon.iconId to it.safeResName }
        val appfilter = ArscAndAxmlWriter.buildAppFilterXml(plan.bindings, iconIdToName)
        val drawableXml = ArscAndAxmlWriter.buildDrawableXml(plan.icons.map { it.safeResName })
        val iconPackXml = ArscAndAxmlWriter.buildIconPackXml(plan.icons.map { it.safeResName })

        val projectJson = JSONObject().apply {
            put("name", project.name)
            put("packageName", project.packageName)
            put("versionCode", project.versionCode)
            put("versionName", project.versionName)
            put("author", project.author)
            put("exportResolutionPx", resPx)
            put("globalCraftRecipe", JSONObject(project.globalCraftRecipeJson))
        }.toString(2)

        val mappingJson = JSONArray().apply {
            plan.bindings.forEach { b ->
                put(JSONObject().apply {
                    put("componentInfo", b.componentInfo)
                    put("drawable", iconIdToName[b.iconId] ?: "")
                    put("isDynamicCalendar", b.isDynamicCalendar)
                })
            }
        }.toString(2)

        val worker = parallelWorkerDispatcher()
        val completed = AtomicInteger(0)
        val total = plan.icons.size.coerceAtLeast(1)

        ZipOutputStream(BufferedOutputStream(FileOutputStream(outFile), 65536)).use { zos ->
            writeStringEntry(zos, "appfilter.xml", appfilter)
            writeStringEntry(zos, "drawable.xml", drawableXml)
            writeStringEntry(zos, "icon_pack.xml", iconPackXml)
            writeStringEntry(zos, "project.json", projectJson)
            writeStringEntry(zos, "mapping.json", mappingJson)

            val (backBmp, maskBmp, uponBmp) = CraftRenderEngine.renderMaskSet(globalRecipe, resPx)
            writeBitmapEntry(zos, "icons/iconback.png", backBmp)
            writeBitmapEntry(zos, "icons/iconmask.png", maskBmp)
            writeBitmapEntry(zos, "icons/iconupon.png", uponBmp)
            backBmp.recycle(); maskBmp.recycle(); uponBmp.recycle()

            for (batch in plan.icons.chunked(24)) {
                val encodedBatch = coroutineScope {
                    batch.map { entry ->
                        async(worker) {
                            val recipe = if (entry.icon.hasCustomOverride && !entry.icon.overrideRecipeJson.isNullOrBlank()) {
                                CraftRecipe.fromJson(entry.icon.overrideRecipeJson)
                            } else globalRecipe
                            val fg = fileVault.loadBitmap(entry.icon.originalFilePath)
                            val rendered = CraftRenderEngine.renderIcon(fg, recipe, resPx)
                            val pngBytes = ByteArrayOutputStream(24 * 1024).use { bos ->
                                rendered.compress(Bitmap.CompressFormat.PNG, 100, bos)
                                bos.toByteArray()
                            }
                            fg?.recycle()
                            rendered.recycle()

                            val done = completed.incrementAndGet()
                            if (done % 12 == 0 || done == total) {
                                onProgress(15 + (done * 80 / total), "多线程打包标准 ZIP $done/$total…")
                            }
                            entry.safeResName to pngBytes
                        }
                    }.awaitAll()
                }
                for ((name, bytes) in encodedBatch) {
                    zos.putNextEntry(ZipEntry("icons/$name.png"))
                    zos.write(bytes)
                    zos.closeEntry()
                }
            }
        }
        onProgress(100, "标准资源 ZIP 导出完成")
        return outFile to StreamingApkPackager.computeFileSha256Short(outFile)
    }

    fun buildFlymeMtz(
        project: ProjectEntity,
        plan: SanitizedPackPlan,
        fileVault: FileVault,
        onProgress: (Int, String) -> Unit
    ): Pair<File, String> = runBlocking(Dispatchers.Default) {
        buildFlymeMtzSuspend(project, plan, fileVault, onProgress)
    }

    suspend fun buildFlymeMtzSuspend(
        project: ProjectEntity,
        plan: SanitizedPackPlan,
        fileVault: FileVault,
        onProgress: (Int, String) -> Unit
    ): Pair<File, String> {
        val globalRecipe = CraftRecipe.fromJson(project.globalCraftRecipeJson)
        val resPx = project.exportResolutionPx.coerceIn(192, 432)
        val outFile = File(fileVault.exportsDir(), "${PreFlightSanitizer.sanitizeName(project.name)}_flyme_v${project.versionCode}.mtz")
        if (outFile.exists()) outFile.delete()

        val iconMap = plan.icons.associateBy { it.icon.iconId }
        val descXml = """
            <?xml version="1.0" encoding="utf-8"?>
            <FlymeTheme>
                <title>${project.name}</title>
                <author>${project.author}</author>
                <version>${project.versionName}</version>
                <versionCode>${project.versionCode}</versionCode>
                <designer>IconCraft Studio</designer>
            </FlymeTheme>
        """.trimIndent()

        val writtenPackages = HashSet<String>()
        val targets = plan.bindings.mapNotNull { binding ->
            val pkg = binding.componentInfo.removePrefix("ComponentInfo{").substringBefore('/').trim()
            if (pkg.isBlank() || !writtenPackages.add(pkg)) null
            else iconMap[binding.iconId]?.let { pkg to it }
        }

        val worker = parallelWorkerDispatcher()
        val completed = AtomicInteger(0)
        val total = targets.size.coerceAtLeast(1)

        ZipOutputStream(BufferedOutputStream(FileOutputStream(outFile), 65536)).use { zos ->
            writeStringEntry(zos, "description.xml", descXml)

            for (batch in targets.chunked(24)) {
                val encodedBatch = coroutineScope {
                    batch.map { (pkg, iconEntry) ->
                        async(worker) {
                            val recipe = if (iconEntry.icon.hasCustomOverride && !iconEntry.icon.overrideRecipeJson.isNullOrBlank()) {
                                CraftRecipe.fromJson(iconEntry.icon.overrideRecipeJson)
                            } else globalRecipe
                            val fg = fileVault.loadBitmap(iconEntry.icon.originalFilePath)
                            val rendered = CraftRenderEngine.renderIcon(fg, recipe, resPx)
                            val pngBytes = ByteArrayOutputStream(24 * 1024).use { bos ->
                                rendered.compress(Bitmap.CompressFormat.PNG, 100, bos)
                                bos.toByteArray()
                            }
                            fg?.recycle()
                            rendered.recycle()

                            val done = completed.incrementAndGet()
                            if (done % 10 == 0 || done == total) {
                                onProgress(15 + (done * 80 / total), "多线程生成 Flyme 包 $done/$total…")
                            }
                            pkg to pngBytes
                        }
                    }.awaitAll()
                }
                for ((pkg, bytes) in encodedBatch) {
                    zos.putNextEntry(ZipEntry("icons/$pkg.png"))
                    zos.write(bytes)
                    zos.closeEntry()
                    zos.putNextEntry(ZipEntry("com.meizu.flyme.launcher/res/drawable-xxhdpi/$pkg.png"))
                    zos.write(bytes)
                    zos.closeEntry()
                }
            }
        }
        onProgress(100, "Flyme 主题包导出完成")
        return outFile to StreamingApkPackager.computeFileSha256Short(outFile)
    }

    fun exportUnadaptedManifest(
        project: ProjectEntity,
        apps: List<AppEntryEntity>,
        boundComponents: Set<String>,
        fileVault: FileVault
    ): File {
        val unadapted = apps.filter { !boundComponents.contains(it.componentInfo) }
        val xml = buildString {
            appendLine("""<?xml version="1.0" encoding="utf-8"?>""")
            appendLine("<!-- Unadapted apps for ${project.name} (${unadapted.size} items) -->")
            appendLine("<resources>")
            for (app in unadapted) {
                val suggestedRes = PreFlightSanitizer.sanitizeName("ic_${app.packageName.substringAfterLast('.')}")
                appendLine("""    <!-- ${app.label} -->""")
                appendLine("""    <item component="${app.componentInfo}" drawable="$suggestedRes" />""")
            }
            appendLine("</resources>")
        }
        val file = File(fileVault.exportsDir(), "${PreFlightSanitizer.sanitizeName(project.name)}_unadapted_appfilter.xml")
        file.writeText(xml, Charsets.UTF_8)
        return file
    }

    private fun writeStringEntry(zos: ZipOutputStream, name: String, text: String) {
        zos.putNextEntry(ZipEntry(name))
        zos.write(text.toByteArray(Charsets.UTF_8))
        zos.closeEntry()
    }

    private fun writeBitmapEntry(zos: ZipOutputStream, name: String, bmp: Bitmap) {
        zos.putNextEntry(ZipEntry(name))
        bmp.compress(Bitmap.CompressFormat.PNG, 100, zos)
        zos.closeEntry()
    }
}
