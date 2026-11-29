package com.example.engine

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.os.Process
import android.os.UserManager
import com.example.data.local.AppEntryEntity
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader
import java.util.UUID

object AppScannerEngine {

    data class ScanSummary(
        val apps: List<AppEntryEntity>,
        val primaryCount: Int,
        val cloneCount: Int
    )

    fun scanInstalledAndClonedApps(context: Context, projectId: String): ScanSummary {
        val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps
        val userManager = context.getSystemService(Context.USER_SERVICE) as? UserManager
        val mySerial = userManager?.getSerialNumberForUser(Process.myUserHandle()) ?: 0L

        val results = LinkedHashMap<String, AppEntryEntity>()
        var primaryCount = 0
        var cloneCount = 0

        if (launcherApps != null && userManager != null) {
            val profiles = runCatching { userManager.userProfiles }.getOrDefault(listOf(Process.myUserHandle()))
            for (profile in profiles) {
                val serial = userManager.getSerialNumberForUser(profile)
                val isCloneProfile = serial != mySerial
                val activities = runCatching { launcherApps.getActivityList(null, profile) }.getOrDefault(emptyList())
                for (info in activities) {
                    val pkg = info.componentName.packageName
                    val cls = info.componentName.className
                    if (pkg == context.packageName) continue
                    val dedupeKey = "$pkg|$cls|$serial"
                    if (results.containsKey(dedupeKey)) continue

                    val rawLabel = info.label?.toString()?.trim().orEmpty().ifBlank { pkg.substringAfterLast('.') }
                    val label = if (isCloneProfile && !rawLabel.contains("分身")) "$rawLabel (分身)" else rawLabel
                    val sourceType = if (isCloneProfile) "CLONE" else "INSTALLED"
                    if (isCloneProfile) cloneCount++ else primaryCount++

                    results[dedupeKey] = AppEntryEntity(
                        appId = UUID.randomUUID().toString(),
                        projectId = projectId,
                        label = label,
                        packageName = pkg,
                        activityName = cls,
                        userSerialNumber = serial,
                        category = guessCategory(pkg, rawLabel),
                        isInstalled = true,
                        sourceType = sourceType
                    )
                }
            }
        }

        // Fallback via PackageManager if LauncherApps yielded nothing
        if (results.isEmpty()) {
            val pm = context.packageManager
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolved = pm.queryIntentActivities(intent, 0)
            for (ri in resolved) {
                val pkg = ri.activityInfo.packageName
                val cls = ri.activityInfo.name
                if (pkg == context.packageName) continue
                val key = "$pkg|$cls|0"
                if (results.containsKey(key)) continue
                val label = ri.loadLabel(pm).toString().trim().ifBlank { pkg.substringAfterLast('.') }
                primaryCount++
                results[key] = AppEntryEntity(
                    appId = UUID.randomUUID().toString(),
                    projectId = projectId,
                    label = label,
                    packageName = pkg,
                    activityName = cls,
                    userSerialNumber = 0L,
                    category = guessCategory(pkg, label),
                    isInstalled = true,
                    sourceType = "INSTALLED"
                )
            }
        }

        return ScanSummary(
            apps = results.values.sortedBy { it.label.lowercase() },
            primaryCount = primaryCount,
            cloneCount = cloneCount
        )
    }

    fun extractNativeAppIcon(
        context: Context,
        app: AppEntryEntity,
        preferForegroundLayer: Boolean = true
    ): Bitmap? {
        val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps
        val userManager = context.getSystemService(Context.USER_SERVICE) as? UserManager
        val targetHandle = userManager?.getUserForSerialNumber(app.userSerialNumber) ?: Process.myUserHandle()

        if (launcherApps != null) {
            val activities = runCatching { launcherApps.getActivityList(app.packageName, targetHandle) }
                .getOrDefault(emptyList())
            val match = activities.firstOrNull { it.componentName.className == app.activityName }
                ?: activities.firstOrNull()
            if (match != null) {
                val drawable = runCatching { match.getIcon(0) }.getOrNull()
                    ?: runCatching { match.getBadgedIcon(0) }.getOrNull()
                if (drawable != null) {
                    return IconProcessor.drawableToNormalizedBitmap(drawable, preferForegroundLayer)
                }
            }
        }

        return runCatching {
            val pm = context.packageManager
            val component = ComponentName(app.packageName, app.activityName)
            val drawable = runCatching { pm.getActivityIcon(component) }
                .getOrElse { pm.getApplicationIcon(app.packageName) }
            IconProcessor.drawableToNormalizedBitmap(drawable, preferForegroundLayer)
        }.getOrNull()
    }

    fun parseExternalAppFilterOrJson(rawText: String, projectId: String): List<AppEntryEntity> {
        val trimmed = rawText.trim()
        if (trimmed.startsWith("[") || trimmed.startsWith("{")) {
            return parseExternalJsonApps(trimmed, projectId)
        }
        val list = mutableListOf<AppEntryEntity>()
        runCatching {
            val factory = XmlPullParserFactory.newInstance()
            val parser = factory.newPullParser()
            parser.setInput(StringReader(trimmed))
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG && parser.name == "item") {
                    val comp = parser.getAttributeValue(null, "component") ?: ""
                    val drawable = parser.getAttributeValue(null, "drawable") ?: ""
                    val inner = comp.removePrefix("ComponentInfo{").removeSuffix("}")
                    val parts = inner.split("/")
                    if (parts.size == 2 && parts[0].isNotBlank()) {
                        val pkg = parts[0]
                        val act = if (parts[1].startsWith(".")) pkg + parts[1] else parts[1]
                        val label = drawable.removePrefix("ic_").replace('_', ' ')
                            .ifBlank { pkg.substringAfterLast('.') }
                        list.add(
                            AppEntryEntity(
                                appId = UUID.randomUUID().toString(),
                                projectId = projectId,
                                label = label,
                                packageName = pkg,
                                activityName = act,
                                userSerialNumber = 0L,
                                category = "导入清单",
                                isInstalled = false,
                                sourceType = "FUTURE"
                            )
                        )
                    }
                }
                event = parser.next()
            }
        }
        return list
    }

    private fun parseExternalJsonApps(rawJson: String, projectId: String): List<AppEntryEntity> {
        val list = mutableListOf<AppEntryEntity>()
        runCatching {
            val arr = if (rawJson.startsWith("[")) JSONArray(rawJson)
            else JSONObject(rawJson).optJSONArray("apps") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val pkg = obj.optString("packageName").trim()
                if (pkg.isBlank()) continue
                val act = obj.optString("activityName", "$pkg.MainActivity").trim()
                val label = obj.optString("label", pkg.substringAfterLast('.')).trim()
                list.add(
                    AppEntryEntity(
                        appId = UUID.randomUUID().toString(),
                        projectId = projectId,
                        label = label,
                        packageName = pkg,
                        activityName = act,
                        userSerialNumber = 0L,
                        category = obj.optString("category", "导入清单"),
                        isInstalled = false,
                        sourceType = "FUTURE"
                    )
                )
            }
        }
        return list
    }

    private fun guessCategory(pkg: String, label: String): String {
        val text = "$pkg $label".lowercase()
        return when {
            text.containsAny("tencent.mm", "qq", "weibo", "xiaohongshu", "discord", "telegram", "微信", "社交") -> "社交"
            text.containsAny("alipay", "bank", "wallet", "pay", "支付宝", "银行", "钱包") -> "金融"
            text.containsAny("camera", "gallery", "photo", "music", "video", "bilibili", "douyin", "相机", "相册", "音乐", "视频") -> "影音"
            text.containsAny("taobao", "jd", "meituan", "pinduoduo", "淘宝", "京东", "美团") -> "生活"
            text.containsAny("settings", "dialer", "contacts", "calendar", "clock", "files", "设置", "电话", "日历", "时钟", "文件") -> "系统"
            else -> "应用"
        }
    }

    private fun String.containsAny(vararg keys: String): Boolean = keys.any { this.contains(it) }
}
