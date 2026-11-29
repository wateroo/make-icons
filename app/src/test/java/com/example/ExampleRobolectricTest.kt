package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.android.apksig.ApkVerifier
import com.example.data.local.AppEntryEntity
import com.example.data.local.BindingRuleEntity
import com.example.data.local.FileVault
import com.example.data.local.IconAssetEntity
import com.example.data.local.ProjectEntity
import com.example.data.model.CraftPresets
import com.example.data.model.ExportFormat
import com.example.engine.ConsolidationEngine
import com.example.engine.CraftRenderEngine
import com.example.engine.ExternalApkResourceResolver
import com.example.engine.PackExportGenerators
import com.example.engine.PreFlightSanitizer
import com.example.engine.ProjectArchiveEngine
import com.example.engine.SmartMatcherEngine
import com.example.engine.StreamingApkPackager
import com.example.ui.ProjectViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ExampleRobolectricTest {

    @Test
    fun `read app name from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("图标工坊", appName)
    }

    @Test
    fun `preflight sanitizer cleans names and deduplicates rules`() {
        val project = ProjectEntity(
            projectId = "p1",
            name = "Test Pack",
            packageName = "com.iconcraft.pack.test",
            versionCode = 1,
            versionName = "1.0",
            author = "Tester",
            exportResolutionPx = 192,
            globalCraftRecipeJson = CraftPresets.FLYME_ALIVE.toJson()
        )
        val icons = listOf(
            IconAssetEntity("i1", "p1", "123-WeChat!", "微信", "/tmp/a.png", "/tmp/a.png", "sha1", 1L, 512, 512),
            IconAssetEntity("i2", "p1", "123-WeChat!", "微信2", "/tmp/b.png", "/tmp/b.png", "sha2", 2L, 512, 512)
        )
        val bindings = listOf(
            BindingRuleEntity("r1", "p1", "i1", "ComponentInfo{com.tencent.mm/.ui.LauncherUI}"),
            BindingRuleEntity("r2", "p1", "i2", "ComponentInfo{com.tencent.mm/.ui.LauncherUI}")
        )
        val plan = PreFlightSanitizer.buildPlan(project, icons, bindings)
        assertEquals("ic_123_wechat", plan.icons[0].safeResName)
        assertEquals("ic_123_wechat_2", plan.icons[1].safeResName)
        assertEquals(1, plan.bindings.size)
        assertEquals(1, plan.report.duplicateRulesRemoved)
    }

    @Test
    fun `smart matcher resolves chinese app aliases`() {
        val wechatApp = AppEntryEntity("a1", "p1", "微信", "com.tencent.mm", ".ui.LauncherUI")
        val icons = listOf(
            IconAssetEntity("i1", "p1", "ic_camera", "相机 Camera", "", "", "s1", 1L, 512, 512),
            IconAssetEntity("i2", "p1", "ic_wechat", "WeChat", "", "", "s2", 2L, 512, 512)
        )
        val match = SmartMatcherEngine.bestMatch(wechatApp, icons)
        assertNotNull(match)
        assertEquals("i2", match?.icon?.iconId)
    }

    @Test
    fun `streaming apk packager produces verifiable v1 v2 v3 signed apk with valid arsc`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val fileVault = FileVault(context)
        val project = ProjectEntity(
            projectId = "p_apk",
            name = "Flyme Test",
            packageName = "com.iconcraft.pack.testapk",
            versionCode = 3,
            versionName = "1.0.3",
            author = "Tester",
            exportResolutionPx = 192,
            globalCraftRecipeJson = CraftPresets.FLYME_ALIVE.toJson()
        )
        val fg = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.CYAN)
        }
        val (iconFile, thumbFile) = fileVault.saveNormalizedIconAndThumb("p_apk", "icon_1", fg)
        val rendered = CraftRenderEngine.renderIcon(fg, CraftPresets.FLYME_ALIVE, 192, dynamicCalendarDay = 15)
        assertEquals(192, rendered.width)
        fg.recycle()
        rendered.recycle()

        val iconEntity = IconAssetEntity(
            iconId = "icon_1",
            projectId = "p_apk",
            sanitizedResName = "ic_wechat",
            displayName = "WeChat",
            originalFilePath = iconFile.absolutePath,
            thumbCacheKey = thumbFile.absolutePath,
            sha256 = "abc",
            dHash = 0L,
            width = 256,
            height = 256
        )
        val bindings = listOf(
            BindingRuleEntity("r1", "p_apk", "icon_1", "ComponentInfo{com.tencent.mm/.ui.LauncherUI}")
        )
        val plan = PreFlightSanitizer.buildPlan(project, listOf(iconEntity), bindings)
        val (apkFile, shaShort) = StreamingApkPackager.buildSignedApk(project, plan, fileVault) { _, _ -> }

        assertTrue(apkFile.exists())
        assertTrue(apkFile.length() > 1000)
        assertTrue(shaShort.isNotBlank())

        // Verify APK signature via official Google ApkVerifier
        val verifierResult24 = ApkVerifier.Builder(apkFile).setMinCheckedPlatformVersion(24).build().verify()
        assertTrue("APK v2/v3 verification failed: ${verifierResult24.allErrors}", verifierResult24.isVerified)
        assertTrue(verifierResult24.isVerifiedUsingV2Scheme)
        assertTrue(verifierResult24.isVerifiedUsingV3Scheme)

        val verifierResult21 = ApkVerifier.Builder(apkFile).setMinCheckedPlatformVersion(21).build().verify()
        assertTrue("APK v1 verification failed: ${verifierResult21.allErrors}", verifierResult21.isVerified)
        assertTrue(verifierResult21.isVerifiedUsingV1Scheme)

        // Verify resources.arsc & nodpi entry exist and are parseable
        ZipFile(apkFile).use { zf ->
            assertNotNull(zf.getEntry("AndroidManifest.xml"))
            assertNotNull(zf.getEntry("resources.arsc"))
            assertNotNull(zf.getEntry("res/drawable-nodpi/ic_wechat.png"))
            assertNotNull(zf.getEntry("assets/appfilter.xml"))
            assertNotNull(zf.getEntry("assets/drawable.xml"))
            assertNotNull(zf.getEntry("assets/icon_pack.xml"))
            val resolver = ExternalApkResourceResolver(zf)
            assertEquals("res/drawable-nodpi/ic_wechat.png", resolver.resolveFilePath(0x7F010003))
        }
    }

    @Test
    fun `export validation enforces icon count and binding prerequisites`() {
        val validProject = ProjectEntity(
            projectId = "p_val",
            name = "主题测试",
            packageName = "com.iconcraft.pack.val",
            versionCode = 1,
            versionName = "1.0",
            author = "Tester",
            exportResolutionPx = 192,
            globalCraftRecipeJson = CraftPresets.FLYME_ALIVE.toJson()
        )

        // Case 1: 0 icons blocks all formats
        val emptyReport = PreFlightSanitizer.buildPlan(validProject, emptyList(), emptyList()).report
        assertEquals(0, emptyReport.totalIconsToPack)
        assertFalse(emptyReport.canExportApk)
        assertFalse(emptyReport.canExportZip)
        assertFalse(emptyReport.canExportFlyme)
        assertFalse(emptyReport.meetsRecommendedCount)
        assertNotNull(emptyReport.blockReasonFor(ExportFormat.SIGNED_APK))
        assertNotNull(emptyReport.blockReasonFor(ExportFormat.STANDARD_ZIP))
        assertNotNull(emptyReport.blockReasonFor(ExportFormat.FLYME_MTZ))

        // Case 2: 2 icons with 0 bindings allows APK & ZIP, blocks Flyme MTZ, below recommended count
        val twoIcons = listOf(
            IconAssetEntity("i1", "p_val", "ic_phone", "电话", "", "", "s1", 1L, 512, 512, hasCustomOverride = true),
            IconAssetEntity("i2", "p_val", "ic_camera", "相机", "", "", "s2", 2L, 512, 512)
        )
        val twoIconsReport = PreFlightSanitizer.buildPlan(validProject, twoIcons, emptyList()).report
        assertEquals(2, twoIconsReport.totalIconsToPack)
        assertEquals(1, twoIconsReport.customOverrideCount)
        assertEquals(2, twoIconsReport.coreMatchedCount)
        assertTrue(twoIconsReport.canExportApk)
        assertTrue(twoIconsReport.canExportZip)
        assertFalse(twoIconsReport.canExportFlyme)
        assertFalse(twoIconsReport.meetsRecommendedCount)
        assertNull(twoIconsReport.blockReasonFor(ExportFormat.SIGNED_APK))
        assertNull(twoIconsReport.blockReasonFor(ExportFormat.STANDARD_ZIP))
        assertNotNull(twoIconsReport.blockReasonFor(ExportFormat.FLYME_MTZ))

        // Case 3: 8 icons with 1 binding satisfies recommended count & all formats
        val eightIcons = (1..8).map { idx ->
            IconAssetEntity("i$idx", "p_val", "ic_app_$idx", "应用$idx", "", "", "s$idx", idx.toLong(), 512, 512)
        }
        val oneBinding = listOf(BindingRuleEntity("r1", "p_val", "i1", "ComponentInfo{com.demo/.Main}"))
        val fullReport = PreFlightSanitizer.buildPlan(validProject, eightIcons, oneBinding).report
        assertTrue(fullReport.meetsRecommendedCount)
        assertTrue(fullReport.canExportApk)
        assertTrue(fullReport.canExportZip)
        assertTrue(fullReport.canExportFlyme)
        assertNull(fullReport.blockReasonFor(ExportFormat.FLYME_MTZ))
    }

    @Test
    fun `importing external zip and apk preserves appfilter and package-named mappings`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val fileVault = FileVault(context)

        val pngBytes = ByteArrayOutputStream().use { out ->
            val b = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.MAGENTA) }
            b.compress(Bitmap.CompressFormat.PNG, 100, out)
            b.recycle()
            out.toByteArray()
        }

        // 1. External ZIP with reversed attribute order appfilter.xml + Flyme package-named icon
        val extZip = File(fileVault.tempBuildDir(), "external_pack_test.zip")
        ZipOutputStream(FileOutputStream(extZip)).use { zos ->
            val appfilter = """
                <?xml version="1.0" encoding="utf-8"?>
                <resources>
                    <item drawable="@drawable/ic_qq" component="ComponentInfo{com.tencent.mobileqq/.activity.SplashActivity}" />
                </resources>
            """.trimIndent()
            zos.putNextEntry(ZipEntry("assets/appfilter.xml"))
            zos.write(appfilter.toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("res/drawable-xxhdpi/ic_qq.png"))
            zos.write(pngBytes)
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("icons/com.eg.android.AlipayGphone.png"))
            zos.write(pngBytes)
            zos.closeEntry()
        }

        val alipayInstalled = AppEntryEntity(
            appId = "a_alipay",
            projectId = "p_imp",
            label = "支付宝",
            packageName = "com.eg.android.AlipayGphone",
            activityName = ".AlipayLogin"
        )
        val zipResult = ProjectArchiveEngine.importExternalArchiveFile(
            archiveFile = extZip,
            projectId = "p_imp",
            isApkHint = false,
            fileVault = fileVault,
            existingApps = listOf(alipayInstalled),
            packDisplayName = "MyCoolPack_v1.zip"
        ) { _, _ -> }
        extZip.delete()

        assertEquals("MyCoolPack_v1.zip", zipResult.pack.displayName)
        assertEquals(2, zipResult.icons.size)
        assertEquals(2, zipResult.bindings.size)
        assertTrue(zipResult.bindings.any { it.componentInfo == "ComponentInfo{com.tencent.mobileqq/.activity.SplashActivity}" && it.isActive })
        assertTrue(zipResult.bindings.any { it.componentInfo == "ComponentInfo{com.eg.android.AlipayGphone/.AlipayLogin}" && it.isActive })

        val localPackDir = File(zipResult.pack.localDirPath)
        assertTrue(File(localPackDir, "appfilter.xml").exists())
        assertTrue(File(localPackDir, "mapping.json").exists())
        assertTrue(File(localPackDir, "pack_meta.json").exists())

        // Verify per-pack standalone ZIP export
        val exportedPackZip = ProjectArchiveEngine.exportPackGroupArchive(
            pack = zipResult.pack,
            icons = zipResult.icons,
            bindings = zipResult.bindings,
            fileVault = fileVault
        )
        assertTrue(exportedPackZip.exists())
        ZipFile(exportedPackZip).use { zf ->
            assertNotNull(zf.getEntry("appfilter.xml"))
            assertNotNull(zf.getEntry("mapping.json"))
            assertNotNull(zf.getEntry("pack_meta.json"))
        }

        // 2. Round-trip an APK built by StreamingApkPackager containing binary res/xml/appfilter.xml
        val project = ProjectEntity(
            projectId = "p_apk2",
            name = "RoundTrip",
            packageName = "com.iconcraft.pack.rt",
            versionCode = 1,
            versionName = "1.0",
            author = "Tester",
            exportResolutionPx = 192,
            globalCraftRecipeJson = CraftPresets.FLYME_ALIVE.toJson()
        )
        val fg = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GREEN) }
        val (iconFile, thumbFile) = fileVault.saveNormalizedIconAndThumb("p_apk2", "ic_1", fg)
        fg.recycle()
        val ic = IconAssetEntity("ic_1", "p_apk2", "ic_bilibili", "B站", iconFile.absolutePath, thumbFile.absolutePath, "s1", 0L, 128, 128)
        val rule = BindingRuleEntity("r1", "p_apk2", "ic_1", "ComponentInfo{tv.danmaku.bili/.MainActivityV2}")
        val plan = PreFlightSanitizer.buildPlan(project, listOf(ic), listOf(rule))
        val (apkFile, _) = StreamingApkPackager.buildSignedApk(project, plan, fileVault) { _, _ -> }

        val apkResult = ProjectArchiveEngine.importExternalArchiveFile(
            archiveFile = apkFile,
            projectId = "p_imp2",
            isApkHint = true,
            fileVault = fileVault,
            existingApps = emptyList(),
            packDisplayName = "BiliTheme.apk"
        ) { _, _ -> }

        assertEquals("APK", apkResult.pack.sourceType)
        assertEquals(1, apkResult.icons.size)
        assertEquals(1, apkResult.bindings.size)
        assertEquals("ComponentInfo{tv.danmaku.bili/.MainActivityV2}", apkResult.bindings.first().componentInfo)
    }

    @Test
    fun `multi-pack import keeps candidate pool with auto-first activation and exclusive switching`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val fileVault = FileVault(context)
        val db = androidx.room.Room.inMemoryDatabaseBuilder(
            context,
            com.example.data.local.IconCraftDatabase::class.java
        ).allowMainThreadQueries().build()

        try {
            val repo = com.example.data.repository.IconCraftRepository(context, db.iconCraftDao(), fileVault)
            kotlinx.coroutines.runBlocking {
                val proj = ProjectEntity(
                    projectId = "p_multi",
                    name = "MultiPack",
                    packageName = "com.iconcraft.pack.multi",
                    versionCode = 1,
                    versionName = "1.0",
                    author = "Tester",
                    exportResolutionPx = 192,
                    globalCraftRecipeJson = CraftPresets.FLYME_ALIVE.toJson()
                )
                repo.updateProject(proj)

                val wechatApp = AppEntryEntity("app_wx", "p_multi", "微信", "com.tencent.mm", ".ui.LauncherUI")
                repo.upsertApps(listOf(wechatApp))

                val pngBytes = ByteArrayOutputStream().use { out ->
                    val b = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
                    b.compress(Bitmap.CompressFormat.PNG, 100, out)
                    b.recycle()
                    out.toByteArray()
                }

                fun createTestZip(fileName: String, comp: String): File {
                    val f = File(fileVault.tempBuildDir(), fileName)
                    ZipOutputStream(FileOutputStream(f)).use { zos ->
                        zos.putNextEntry(ZipEntry("assets/appfilter.xml"))
                        zos.write("""<resources><item component="$comp" drawable="ic_wechat" /></resources>""".toByteArray())
                        zos.closeEntry()
                        zos.putNextEntry(ZipEntry("res/drawable-nodpi/ic_wechat.png"))
                        zos.write(pngBytes)
                        zos.closeEntry()
                    }
                    return f
                }

                val pack1Zip = createTestZip("pack_alpha.zip", "ComponentInfo{com.tencent.mm/.ui.LauncherUI}")
                val pack2Zip = createTestZip("pack_beta.zip", "ComponentInfo{com.tencent.mm/.alias.Main}")

                val activeSets = repo.getActiveTargetKeys("p_multi")
                val res1 = ProjectArchiveEngine.importExternalArchiveFile(
                    archiveFile = pack1Zip,
                    projectId = "p_multi",
                    isApkHint = false,
                    fileVault = fileVault,
                    existingApps = listOf(wechatApp),
                    packDisplayName = "PackAlpha.zip",
                    activeComponents = activeSets.first,
                    activePackages = activeSets.second
                ) { _, _ -> }
                repo.upsertPack(res1.pack)
                repo.insertImportChunk(res1.icons, res1.bindings)

                val res2 = ProjectArchiveEngine.importExternalArchiveFile(
                    archiveFile = pack2Zip,
                    projectId = "p_multi",
                    isApkHint = false,
                    fileVault = fileVault,
                    existingApps = listOf(wechatApp),
                    packDisplayName = "PackBeta.zip",
                    activeComponents = activeSets.first,
                    activePackages = activeSets.second
                ) { _, _ -> }
                repo.upsertPack(res2.pack)
                repo.insertImportChunk(res2.icons, res2.bindings)

                pack1Zip.delete()
                pack2Zip.delete()

                val allBindings = repo.getBindings("p_multi")
                assertEquals(2, allBindings.size)
                assertTrue(allBindings.first { it.sourcePackName == "PackAlpha.zip" }.isActive)
                assertFalse(allBindings.first { it.sourcePackName == "PackBeta.zip" }.isActive)

                // PreFlightSanitizer must only export active binding
                val planBefore = PreFlightSanitizer.buildPlan(proj, repo.getIcons("p_multi"), allBindings)
                assertEquals(1, planBefore.bindings.size)
                assertEquals(res1.icons.first().iconId, planBefore.bindings.first().iconId)

                // Switch active candidate to PackBeta's icon
                val betaRule = allBindings.first { it.sourcePackName == "PackBeta.zip" }
                val betaIcon = res2.icons.first()
                repo.activateCandidateForApp("p_multi", wechatApp, betaIcon, betaRule)

                val afterBindings = repo.getBindings("p_multi")
                assertFalse(afterBindings.first { it.sourcePackName == "PackAlpha.zip" }.isActive)
                assertTrue(afterBindings.first { it.sourcePackName == "PackBeta.zip" }.isActive)

                val planAfter = PreFlightSanitizer.buildPlan(proj, repo.getIcons("p_multi"), afterBindings)
                assertEquals(1, planAfter.bindings.size)
                assertEquals(betaIcon.iconId, planAfter.bindings.first().iconId)
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun `parallel chunked import and multi-format export handle multi-batch workloads without collisions`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val fileVault = FileVault(context)

        val pngBytes = ByteArrayOutputStream().use { out ->
            val b = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
            b.compress(Bitmap.CompressFormat.PNG, 100, out)
            b.recycle()
            out.toByteArray()
        }

        // Build a ZIP with 65 icons (> 48 batch size) to exercise multi-threaded batching & unique filename pre-allocation
        val count = 65
        val bigZip = File(fileVault.tempBuildDir(), "parallel_batch_pack.zip")
        ZipOutputStream(FileOutputStream(bigZip)).use { zos ->
            val xmlBuilder = StringBuilder("<resources>\n")
            for (i in 1..count) {
                val resName = "ic_app_$i"
                xmlBuilder.append("""<item component="ComponentInfo{com.demo.app$i/.Main}" drawable="$resName" />""").append('\n')
                zos.putNextEntry(ZipEntry("res/drawable-nodpi/$resName.png"))
                zos.write(pngBytes)
                zos.closeEntry()
            }
            xmlBuilder.append("</resources>")
            zos.putNextEntry(ZipEntry("assets/appfilter.xml"))
            zos.write(xmlBuilder.toString().toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }

        val imported = ProjectArchiveEngine.importExternalArchiveFile(
            archiveFile = bigZip,
            projectId = "p_parallel",
            isApkHint = false,
            fileVault = fileVault,
            existingApps = emptyList(),
            packDisplayName = "ParallelPack65.zip"
        ) { _, _ -> }
        bigZip.delete()

        assertEquals(count, imported.icons.size)
        assertEquals(count, imported.bindings.size)
        assertEquals(count, imported.icons.map { it.originalFilePath }.toSet().size)
        assertTrue(imported.icons.all { it.sourcePackName == "ParallelPack65.zip" && File(it.originalFilePath).exists() })
        assertTrue(imported.bindings.all { it.sourcePackName == "ParallelPack65.zip" && it.isActive })

        // Parallel export across 30 icons (> 24 export batch size) for APK, Standard ZIP, and Flyme MTZ
        val project = ProjectEntity(
            projectId = "p_parallel",
            name = "Parallel Export",
            packageName = "com.iconcraft.pack.parallel",
            versionCode = 2,
            versionName = "1.0.2",
            author = "Tester",
            exportResolutionPx = 128,
            globalCraftRecipeJson = CraftPresets.FLYME_ALIVE.toJson()
        )
        val subsetIcons = imported.icons.take(30)
        val subsetIds = subsetIcons.map { it.iconId }.toSet()
        val subsetBindings = imported.bindings.filter { subsetIds.contains(it.iconId) }
        val plan = PreFlightSanitizer.buildPlan(project, subsetIcons, subsetBindings)

        val (apkFile, _) = StreamingApkPackager.buildSignedApk(project, plan, fileVault) { _, _ -> }
        assertTrue(apkFile.exists())
        ZipFile(apkFile).use { zf ->
            for (item in plan.icons) {
                assertNotNull(zf.getEntry("res/drawable-nodpi/${item.safeResName}.png"))
            }
        }

        val (stdZip, _) = PackExportGenerators.buildStandardZip(project, plan, fileVault) { _, _ -> }
        assertTrue(stdZip.exists())
        ZipFile(stdZip).use { zf ->
            assertNotNull(zf.getEntry("appfilter.xml"))
            assertEquals(30, zf.entries().asSequence().count { it.name.startsWith("icons/ic_app_") && it.name.endsWith(".png") })
        }

        val (mtzFile, _) = PackExportGenerators.buildFlymeMtz(project, plan, fileVault) { _, _ -> }
        assertTrue(mtzFile.exists())
        ZipFile(mtzFile).use { zf ->
            assertNotNull(zf.getEntry("description.xml"))
            assertEquals(30, zf.entries().asSequence().count { it.name.startsWith("icons/") && it.name.endsWith(".png") })
            assertEquals(30, zf.entries().asSequence().count { it.name.startsWith("com.meizu.flyme.launcher/res/drawable-xxhdpi/") && it.name.endsWith(".png") })
        }
    }

    @Test
    fun `fast duplicate cluster detection groups exact sha256 and near dHash within hamming 5`() {
        val icons = listOf(
            // Exact SHA-256 pair (different sizes so primary is 512x512)
            IconAssetEntity("a1", "p", "ic_a1", "A1", "", "", "same_sha", 0x0000_0000_0000_0000L, 256, 256),
            IconAssetEntity("a2", "p", "ic_a2", "A2", "", "", "same_sha", 0x0000_0000_0000_0000L, 512, 512),
            // Visual near-duplicate pair (Hamming distance = 3 <= 5, distinct SHA-256)
            IconAssetEntity("b1", "p", "ic_b1", "B1", "", "", "sha_b1", 0x1234_5678_9ABC_DEF0L, 512, 512),
            IconAssetEntity("b2", "p", "ic_b2", "B2", "", "", "sha_b2", 0x1234_5678_9ABC_DEF0L xor 0x0007L, 256, 256),
            // Distinct icon (Hamming distance > 5 across all bands)
            IconAssetEntity("c1", "p", "ic_c1", "C1", "", "", "sha_c1", -1L, 512, 512),
            // Two flat-color icons (dHash = 0L) with different SHA-256 must NOT merge
            IconAssetEntity("d1", "p", "ic_d1", "D1", "", "", "sha_flat_red", 0L, 512, 512),
            IconAssetEntity("d2", "p", "ic_d2", "D2", "", "", "sha_flat_blue", 0L, 512, 512)
        )

        val clusters = ProjectViewModel.computeDuplicateClusters(icons)
        assertEquals(2, clusters.size)
        val exactCluster = clusters.first { it.matchType == "文件完全一致" }
        assertEquals("a2", exactCluster.primaryIcon.iconId)
        assertEquals(listOf("a1"), exactCluster.duplicates.map { it.iconId })

        val visualCluster = clusters.first { it.matchType == "视觉内容相似" }
        assertEquals("b1", visualCluster.primaryIcon.iconId)
        assertEquals(listOf("b2"), visualCluster.duplicates.map { it.iconId })
    }

    @Test
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    fun `8-thread consolidation deduplicates multiple imported packs into one complete master pack`() {
        assertEquals(8, ProjectArchiveEngine.WORKER_CONCURRENCY)
        assertEquals(8, StreamingApkPackager.WORKER_CONCURRENCY)
        assertEquals(8, PackExportGenerators.WORKER_CONCURRENCY)
        assertEquals(8, ConsolidationEngine.WORKER_CONCURRENCY)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val fileVault = FileVault(context)
        val db = androidx.room.Room.inMemoryDatabaseBuilder(
            context,
            com.example.data.local.IconCraftDatabase::class.java
        ).allowMainThreadQueries().build()

        try {
            val repo = com.example.data.repository.IconCraftRepository(context, db.iconCraftDao(), fileVault)
            kotlinx.coroutines.runBlocking {
                val proj = ProjectEntity(
                    projectId = "p_consolidate",
                    name = "ConsolidatedMaster",
                    packageName = "com.iconcraft.pack.master",
                    versionCode = 1,
                    versionName = "1.0.0",
                    author = "Tester",
                    exportResolutionPx = 192,
                    globalCraftRecipeJson = CraftPresets.FLYME_ALIVE.toJson()
                )
                repo.updateProject(proj)

                fun makePatternPng(bgColor: Int, fgColor: Int, pattern: Int): ByteArray = ByteArrayOutputStream().use { out ->
                    val b = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(bgColor) }
                    val c = android.graphics.Canvas(b)
                    val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = fgColor }
                    when (pattern) {
                        0 -> {
                            // Centered circle + upper notch
                            c.drawCircle(32f, 32f, 20f, p)
                            c.drawRect(8f, 8f, 56f, 16f, p)
                        }
                        1 -> {
                            // Asymmetric vertical stripes on left side
                            c.drawRect(6f, 6f, 22f, 58f, p)
                            c.drawRect(28f, 18f, 36f, 58f, p)
                        }
                        else -> {
                            // Diagonal blocks bottom-right to top-left
                            c.drawRect(36f, 8f, 58f, 30f, p)
                            c.drawRect(8f, 38f, 44f, 58f, p)
                        }
                    }
                    b.compress(Bitmap.CompressFormat.PNG, 100, out)
                    b.recycle()
                    out.toByteArray()
                }
                val wechatPng = makePatternPng(Color.rgb(20, 170, 80), Color.WHITE, 0)
                val qqPng = makePatternPng(Color.rgb(20, 110, 230), Color.YELLOW, 1)
                val alipayPng = makePatternPng(Color.rgb(10, 140, 255), Color.rgb(255, 190, 40), 2)

                // Pack 1: has wechatPng (wechat) and qqPng (qq)
                val zip1 = File(fileVault.tempBuildDir(), "pack1.zip")
                ZipOutputStream(FileOutputStream(zip1)).use { zos ->
                    zos.putNextEntry(ZipEntry("assets/appfilter.xml"))
                    zos.write(
                        """
                        <resources>
                            <item component="ComponentInfo{com.tencent.mm/.ui.LauncherUI}" drawable="ic_wechat" />
                            <item component="ComponentInfo{com.tencent.mobileqq/.activity.SplashActivity}" drawable="ic_qq" />
                        </resources>
                        """.trimIndent().toByteArray()
                    )
                    zos.closeEntry()
                    zos.putNextEntry(ZipEntry("res/drawable-nodpi/ic_wechat.png"))
                    zos.write(wechatPng)
                    zos.closeEntry()
                    zos.putNextEntry(ZipEntry("res/drawable-nodpi/ic_qq.png"))
                    zos.write(qqPng)
                    zos.closeEntry()
                }

                // Pack 2: has duplicate wechatPng (wechat -> exact duplicate!), plus alipayPng (alipay)
                val zip2 = File(fileVault.tempBuildDir(), "pack2.zip")
                ZipOutputStream(FileOutputStream(zip2)).use { zos ->
                    zos.putNextEntry(ZipEntry("assets/appfilter.xml"))
                    zos.write(
                        """
                        <resources>
                            <item component="ComponentInfo{com.tencent.mm/.ui.LauncherUI}" drawable="ic_wx_dup" />
                            <item component="ComponentInfo{com.eg.android.AlipayGphone/.AlipayLogin}" drawable="ic_alipay" />
                        </resources>
                        """.trimIndent().toByteArray()
                    )
                    zos.closeEntry()
                    zos.putNextEntry(ZipEntry("res/drawable-nodpi/ic_wx_dup.png"))
                    zos.write(wechatPng)
                    zos.closeEntry()
                    zos.putNextEntry(ZipEntry("res/drawable-nodpi/ic_alipay.png"))
                    zos.write(alipayPng)
                    zos.closeEntry()
                }

                val (activeComps, activePkgs) = repo.getActiveTargetKeys("p_consolidate")
                val res1 = ProjectArchiveEngine.importExternalArchiveFileSuspend(
                    archiveFile = zip1,
                    projectId = "p_consolidate",
                    isApkHint = false,
                    fileVault = fileVault,
                    packDisplayName = "AlphaPack.zip",
                    activeComponents = activeComps,
                    activePackages = activePkgs
                ) { _, _ -> }
                repo.upsertPack(res1.pack)
                repo.insertImportChunk(res1.icons, res1.bindings)

                val res2 = ProjectArchiveEngine.importExternalArchiveFileSuspend(
                    archiveFile = zip2,
                    projectId = "p_consolidate",
                    isApkHint = false,
                    fileVault = fileVault,
                    packDisplayName = "BetaPack.zip",
                    activeComponents = activeComps,
                    activePackages = activePkgs
                ) { _, _ -> }
                repo.upsertPack(res2.pack)
                repo.insertImportChunk(res2.icons, res2.bindings)

                zip1.delete()
                zip2.delete()

                // Before consolidation: 4 icons (including duplicate red), 4 rules (including duplicate wechat->red pair)
                assertEquals(4, repo.getIcons("p_consolidate").size)
                assertEquals(4, repo.getBindings("p_consolidate").size)

                val summary = ConsolidationEngine.consolidateAndBuildMasterPackSuspend(proj, repo)

                // After consolidation: 3 unique icons (1 duplicate removed), 3 deduplicated active rules (1 duplicate rule removed)
                assertEquals(4, summary.originalIconCount)
                assertEquals(3, summary.finalIconCount)
                assertEquals(1, summary.duplicateIconsRemoved)
                assertEquals(4, summary.originalRuleCount)
                assertEquals(3, summary.finalActiveRuleCount)
                assertEquals(1, summary.duplicateRulesRemoved)

                assertEquals(3, repo.getIcons("p_consolidate").size)
                assertEquals(3, repo.getBindings("p_consolidate").size)

                val consolidatedZip = File(summary.zipFilePath)
                assertTrue(consolidatedZip.exists())
                ZipFile(consolidatedZip).use { zf ->
                    assertNotNull(zf.getEntry("appfilter.xml"))
                    assertNotNull(zf.getEntry("drawable.xml"))
                    assertNotNull(zf.getEntry("icon_pack.xml"))
                    assertNotNull(zf.getEntry("mapping.json"))
                    assertNotNull(zf.getEntry("consolidation_report.json"))
                    assertEquals(3, zf.entries().asSequence().count { it.name.startsWith("icons/") && it.name.endsWith(".png") })
                }
                assertNotNull(ConsolidationEngine.loadSavedSummary("p_consolidate", fileVault))
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun `large scale atomic consolidation handles over 3000 icons and 2500 rules without SQLite overflow`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val fileVault = FileVault(context)
        val db = androidx.room.Room.inMemoryDatabaseBuilder(
            context,
            com.example.data.local.IconCraftDatabase::class.java
        ).allowMainThreadQueries().build()

        try {
            val repo = com.example.data.repository.IconCraftRepository(context, db.iconCraftDao(), fileVault)
            kotlinx.coroutines.runBlocking {
                val proj = ProjectEntity(
                    projectId = "p_large_scale",
                    name = "LargeScalePack",
                    packageName = "com.iconcraft.pack.largescale",
                    versionCode = 1,
                    versionName = "1.0.0",
                    author = "Tester",
                    exportResolutionPx = 192,
                    globalCraftRecipeJson = CraftPresets.FLYME_ALIVE.toJson()
                )
                repo.updateProject(proj)

                val dummyPngFile = File(fileVault.projectIconsDir("p_large_scale"), "shared_dummy.png").apply {
                    writeBytes(byteArrayOf(1, 2, 3, 4))
                }
                val thumbFile = File(fileVault.projectThumbsDir("p_large_scale"), "shared_thumb.png").apply {
                    writeBytes(byteArrayOf(1, 2, 3, 4))
                }

                // 3,200 icons: 1,600 unique sha256 + 1,600 exact duplicates (> 999 SQLite parameter limit)
                val icons = ArrayList<IconAssetEntity>(3200)
                val bindings = ArrayList<BindingRuleEntity>(3200)
                for (i in 0 until 1600) {
                    val uniqueId = "u_$i"
                    val dupId = "d_$i"
                    val sha = "sha_unique_$i"
                    val dHash = (0x1111_2222_3333_4444L + i * 0x101_0101L)
                    icons.add(
                        IconAssetEntity(
                            iconId = uniqueId,
                            projectId = "p_large_scale",
                            sanitizedResName = "ic_app_$i",
                            displayName = "App $i",
                            originalFilePath = dummyPngFile.absolutePath,
                            thumbCacheKey = thumbFile.absolutePath,
                            sha256 = sha,
                            dHash = dHash,
                            width = 512,
                            height = 512
                        )
                    )
                    icons.add(
                        IconAssetEntity(
                            iconId = dupId,
                            projectId = "p_large_scale",
                            sanitizedResName = "ic_app_dup_$i",
                            displayName = "App Dup $i",
                            originalFilePath = dummyPngFile.absolutePath,
                            thumbCacheKey = thumbFile.absolutePath,
                            sha256 = sha,
                            dHash = dHash,
                            width = 256,
                            height = 256
                        )
                    )
                    val comp = "ComponentInfo{com.demo.app$i/.Main}"
                    bindings.add(
                        BindingRuleEntity(
                            ruleId = "ru_$i",
                            projectId = "p_large_scale",
                            iconId = uniqueId,
                            componentInfo = comp,
                            packageName = "com.demo.app$i",
                            isActive = true
                        )
                    )
                    bindings.add(
                        BindingRuleEntity(
                            ruleId = "rd_$i",
                            projectId = "p_large_scale",
                            iconId = dupId,
                            componentInfo = comp,
                            packageName = "com.demo.app$i",
                            isActive = false
                        )
                    )
                }

                for (chunk in icons.chunked(500)) {
                    repo.upsertIcons(chunk)
                }
                for (chunk in bindings.chunked(500)) {
                    repo.upsertBindings(chunk)
                }

                val summary = ConsolidationEngine.consolidateAndBuildMasterPackSuspend(proj, repo)
                assertEquals(3200, summary.originalIconCount)
                assertEquals(1600, summary.finalIconCount)
                assertEquals(1600, summary.duplicateIconsRemoved)
                assertEquals(3200, summary.originalRuleCount)
                assertEquals(1600, summary.finalActiveRuleCount)
                assertEquals(1600, summary.duplicateRulesRemoved)
                assertEquals(1600, repo.getIcons("p_large_scale").size)
                assertEquals(1600, repo.getBindings("p_large_scale").size)
                assertTrue(File(summary.zipFilePath).exists())
            }
        } finally {
            db.close()
        }
    }
}
