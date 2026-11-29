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
import com.example.engine.CraftRenderEngine
import com.example.engine.ExternalApkResourceResolver
import com.example.engine.PreFlightSanitizer
import com.example.engine.SmartMatcherEngine
import com.example.engine.StreamingApkPackager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.zip.ZipFile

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
}
