package com.example.engine

import com.example.data.local.AppEntryEntity
import com.example.data.local.IconAssetEntity
import kotlin.math.max
import kotlin.math.min

data class IconRecommendation(
    val icon: IconAssetEntity,
    val score: Float,
    val reason: String
)

object SmartMatcherEngine {

    private val aliasDictionary: Map<String, List<String>> = mapOf(
        "微信" to listOf("wechat", "weixin", "mm", "ic_wechat", "chat"),
        "tencent.mm" to listOf("wechat", "weixin", "mm"),
        "qq" to listOf("qq", "mobileqq", "tencent_qq"),
        "支付宝" to listOf("alipay", "alipaygphone", "zhifubao", "wallet", "pay"),
        "taobao" to listOf("taobao", "tb"),
        "淘宝" to listOf("taobao", "tb"),
        "抖音" to listOf("douyin", "aweme", "tiktok"),
        "哔哩哔哩" to listOf("bilibili", "bili", "tv_danmaku"),
        "网易云" to listOf("netease", "cloudmusic", "music"),
        "高德" to listOf("amap", "autonavi", "minimap", "map"),
        "百度地图" to listOf("baidumap", "map"),
        "美团" to listOf("meituan", "sankuai"),
        "京东" to listOf("jingdong", "jd"),
        "微博" to listOf("weibo", "sina"),
        "小红书" to listOf("xiaohongshu", "xhs", "xingin"),
        "电话" to listOf("phone", "dialer", "telecom", "call"),
        "拨号" to listOf("phone", "dialer", "call"),
        "短信" to listOf("messages", "mms", "sms", "messaging"),
        "信息" to listOf("messages", "mms", "sms", "chat"),
        "相机" to listOf("camera", "cam"),
        "相册" to listOf("gallery", "photos", "album"),
        "图库" to listOf("gallery", "photos", "album"),
        "浏览器" to listOf("browser", "chrome", "edge", "firefox", "via", "globe"),
        "设置" to listOf("settings", "preferences", "gear"),
        "日历" to listOf("calendar", "cal"),
        "音乐" to listOf("music", "player", "audio"),
        "便签" to listOf("notes", "note", "memo", "keep"),
        "笔记" to listOf("notes", "note", "memo"),
        "时钟" to listOf("clock", "alarm", "deskclock"),
        "闹钟" to listOf("clock", "alarm"),
        "钱包" to listOf("wallet", "pay", "nfc"),
        "文件" to listOf("files", "filemanager", "documentsui", "folder"),
        "计算器" to listOf("calculator", "calc"),
        "天气" to listOf("weather", "forecast"),
        "邮件" to listOf("mail", "email", "gmail", "outlook"),
        "应用商店" to listOf("store", "market", "play", "appstore"),
        "地图" to listOf("map", "maps", "navigation"),
        "视频" to listOf("video", "player", "youtube", "youku", "iqiyi")
    )

    fun recommendTopIcons(
        app: AppEntryEntity,
        icons: List<IconAssetEntity>,
        limit: Int = 6
    ): List<IconRecommendation> {
        if (icons.isEmpty()) return emptyList()
        val appTokens = buildAppSearchTokens(app)
        return icons.map { icon ->
            val (score, reason) = scorePair(app, appTokens, icon)
            IconRecommendation(icon, score, reason)
        }
            .sortedByDescending { it.score }
            .take(limit)
    }

    fun bestMatch(app: AppEntryEntity, icons: List<IconAssetEntity>, minConfidence: Float = 0.58f): IconRecommendation? {
        val top = recommendTopIcons(app, icons, 1).firstOrNull() ?: return null
        return if (top.score >= minConfidence) top else null
    }

    private fun buildAppSearchTokens(app: AppEntryEntity): Set<String> {
        val tokens = LinkedHashSet<String>()
        val cleanLabel = app.label.replace("(分身)", "").trim().lowercase()
        tokens.add(cleanLabel)
        cleanLabel.split(Regex("[\\s._\\-/]+")).filter { it.length >= 2 }.forEach { tokens.add(it) }

        val pkgParts = app.packageName.lowercase().split('.').filter {
            it !in setOf("com", "org", "net", "cn", "android", "app", "mobile", "client", "meizu", "flyme", "google")
        }
        tokens.addAll(pkgParts)
        tokens.add(app.packageName.lowercase())

        // Expand via Chinese/Brand alias dictionary
        for ((key, aliases) in aliasDictionary) {
            if (cleanLabel.contains(key) || app.packageName.lowercase().contains(key)) {
                tokens.addAll(aliases)
            }
        }
        return tokens
    }

    private fun scorePair(app: AppEntryEntity, appTokens: Set<String>, icon: IconAssetEntity): Pair<Float, String> {
        val iconName = icon.sanitizedResName.removePrefix("ic_").lowercase()
        val display = icon.displayName.lowercase()
        val iconTokens = (iconName.split('_') + display.split(Regex("[\\s._\\-/]+"))).filter { it.isNotBlank() }.toSet()

        // 1. Direct package / resName match
        val cleanPkg = app.packageName.lowercase().replace('.', '_')
        if (iconName == cleanPkg || icon.sanitizedResName == cleanPkg) {
            return 0.99f to "包名精确匹配"
        }

        // 2. Alias / exact token hit
        var best = 0f
        var reason = "名称相似"
        for (aTok in appTokens) {
            if (aTok == iconName || iconTokens.contains(aTok)) {
                val bonus = if (aTok.length >= 4) 0.92f else 0.82f
                if (bonus > best) {
                    best = bonus
                    reason = "关键词/别名命中 ($aTok)"
                }
            } else {
                for (iTok in iconTokens) {
                    if (iTok.length >= 3 && (aTok.contains(iTok) || iTok.contains(aTok))) {
                        val s = 0.72f
                        if (s > best) {
                            best = s
                            reason = "词根匹配 ($iTok)"
                        }
                    } else if (aTok.length >= 3 && iTok.length >= 3) {
                        val sim = similarity(aTok, iTok)
                        if (sim > 0.65f && sim * 0.85f > best) {
                            best = sim * 0.85f
                            reason = "模糊拼写 (${(sim * 100).toInt()}%)"
                        }
                    }
                }
            }
        }

        // Boost if icon was specifically redrawn from this app's native icon
        if (icon.origin == "NATIVE_REDRAW" && icon.displayName.contains(app.label.replace("(分身)", "").trim(), ignoreCase = true)) {
            best = max(best, 0.95f)
            reason = "原生图标重绘"
        }

        return best.coerceIn(0f, 1f) to reason
    }

    private fun similarity(a: String, b: String): Float {
        val maxLen = max(a.length, b.length)
        if (maxLen == 0) return 1f
        val dist = levenshtein(a, b)
        return 1f - dist.toFloat() / maxLen
    }

    private fun levenshtein(a: String, b: String): Int {
        val m = a.length
        val n = b.length
        var prev = IntArray(n + 1) { it }
        var curr = IntArray(n + 1)
        for (i in 1..m) {
            curr[0] = i
            for (j in 1..n) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = min(min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[n]
    }
}
