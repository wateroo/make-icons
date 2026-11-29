# IconCraft Android — 3-Tab 原生图标包制作工坊（资深工程与设计精修版蓝图）

本蓝图在上一版基础上，进一步从 **资深 Android 系统工程** 与 **移动端 UI/UX 交互设计** 两个维度补齐了量产级细节：解决千级图标打包 OOM/后台被杀、二进制矢量嵌套引用、Flyme 分身读取、`android:exported` 安装合规、单手精调防拇指遮挡、以及跨 Tab 上下文直达绑定等关键工程与体验瓶颈。

---

## User Review & Critical Decisions

> [!IMPORTANT] **环境说明（Paused for Template Switch）**：当前所处工作区为 Web/Node.js 模板，原生 Kotlin / Jetpack Compose 与 Android SDK/Gradle 编译需在 **Android-native AI Studio 项目模板** 中执行。本阶段仅更新并交付最终规划蓝图，不改动当前工作区源码。

### 本轮资深工程与 UI/UX 精修补充清单

- **Android 14 打包合规与生命周期加固**：
  - 生成 APK 内注入符合 API 31–34 规范的 `android:exported="true"` 桌面入口/主题声明 Activity，并同时输出 `appfilter.xml`、`drawable.xml` 与 `icon_pack.xml`（确保第三方桌面“手动单独换图标”选图网格可用）。
  - 所有打包图标统一输出至 `res/drawable-nodpi/` 并支持导出分辨率档位（`192px` / `288px` / `432px`），避免不同 DPI 手机（如 400dpi 与 520dpi 屏幕）二次缩放模糊并大幅控制 APK 体积。
  - 改用 **`WorkManager`（加急前台通知任务）+ `FileChannel` 流式零拷贝签名**，彻底杜绝 1,000+ 图标打包时的堆内存 OOM 与切后台被 Flyme 杀进程问题。
- **二进制资源与分身扫描深度补齐**：
  - `BinaryXmlDecoder` 增加 **源 APK `resources.arsc` 资源引用解析器（Resource Value Resolver）**，支持 `<adaptive-icon>` 嵌套 `<inset>` / `<layer-list>` / `@color` 与 `<aapt:attr>` 渐变解析。
  - 应用扫描层由单一 `PackageManager` 升级为 **`LauncherApps` + `UserManager.userProfiles`**，真正扫出 Flyme **应用分身（如双开微信/QQ）** 与工作空间应用。
- **移动端单手精调与跨 Tab 零跳转 UX**：
  - 2D 精调画布引入 **防拇指遮挡相对触控区 + 角落 2× 放大镜（Loupe）+ 十字中心震动吸附（Haptic Snap）+ 1px 四向微调按钮**。
  - Tab 1 点击未适配应用直接呼出 **上下文直达绑定面板（Contextual Quick-Bind Sheet）**，内置智能推荐、搜索、一键原图重绘与多规则管理，无需频繁在 Tab 1 / Tab 2 间来回切换。
  - 明确区分「全局配方」与「单图覆盖（Custom Override）」状态徽标，支持单图或批量重置回全局配方，并支持从相册导入真实手机壁纸进行桌面预览。

---

## 1. Overview & Core Concept

- **核心定位**：将原本分散在 PC 切图、XML 编写、APK 反编译重打包、密钥签名与真机桌面测试的多段流程，收束进一个单手可流畅操控的 **3-Tab 原生 Android 工作台**。
- **目标用户**：Meizu 21 / Flyme 10.5 个性化玩家、《做你的图标包》创作者，以及需要将多包混搭、统一视觉曲率与色调、并持续覆盖升级自制图标包的高阶 Android 用户。
- **核心价值**：
  - **全量覆盖与视觉统一**：现有图标包映射 + 原生图标自动提取重绘兜底 + `iconback`/`iconmask`/`iconupon` 全局遮罩，消除未适配应用带来的割裂感。
  - **工业级端侧稳定性**：千级图标不卡顿、不 OOM、合规签名可原地覆盖升级、导入的杂乱资源包自动清洗合规。

---

## 2. User Experience & Visual Design

### 核心用户流程与交互升级

1. **顶部全局栏与 Edge-to-Edge 适配**：
   - 全界面启用 `enableEdgeToEdge()` 并精细处理 `statusBars`、`navigationBars` 与搜索键盘 `imePadding` 避让，底部导航栏紧凑贴合单手热区（所有触控目标 $\ge 48\text{dp}$）。
   - 顶部栏：**[项目切换与工程备份]**（新建、克隆、导入/导出 `.iconcraft.zip`）、**[撤销 Undo]**、**[重做 Redo]**、**[日/夜/自定义壁纸切换]**。

2. **Tab 1 — 应用与绑定（Apps）**：
   - **主空间 + 应用分身全量扫描**：结合 `LauncherApps` 遍历 `UserManager.userProfiles`，同时识别主应用与 Flyme 应用分身；支持 **+ 添加未来应用** 与外部 `appfilter.xml` / JSON 批量导入。
   - **零跳转上下文绑定（Contextual Quick-Bind Sheet）**：点击任意 App 不再强制跳走，直接在当前页滑出半屏底部面板：
     - 顶部展示“智能推荐 Top 6 图标”（按包名、中英拼音与品牌色自动排序）。
     - 中部提供一键 **「提取原生图标并套用全局风格重绘」**。
     - 底部可增删多条 `ComponentInfo{pkg/activity}` 规则，支持覆盖地区版/双开分身。
   - **一键智能配对 & 未适配清单导出**：支持一键批量匹配、批量原图重绘兜底，以及 1 键导出“未适配应用清单（`appfilter.xml` / JSON）”。

3. **Tab 2 — 图标库与导入（Icons）**：
   - **万能导入器（SAF）**：导入 `.apk`（含二进制 `<vector>`、`<adaptive-icon>`、`<inset>` 及多密度 PNG）、`.zip`（兼容《做你的图标包》备份格式：`appfilter.xml`、`drawable.xml`、`icon_pack.xml`、`project.json`、`mapping.json`）、`.png`、`.svg`。
   - **自动裁边与感知去重**：后台 `WorkManager` 任务自动裁除透明留白（Auto-Trim），基于 SHA-256 与 `dHash` 聚合重复图标，一键保留最高分辨率副本。
   - **状态标记与多选批处理**：
     - 图标右下角以极简角标区分「已绑定数」与「已单独微调（Custom）」。
     - 长按进入多选批处理模式：批量绑定/解绑、批量套用配方或**重置为全局配方**、批量清理未绑定冗余图标。

4. **Tab 3 — 预览与打包（Preview & Export）**：
   - **防遮挡 2D 精调舞台（Anti-Occlusion Stage）**：
     - **相对触控区 + 2× 放大镜**：手指在画布下方宽阔触控板滑动即可精准移动前景 `X/Y`，画布左上角联动出现 2× 局部放大镜，彻底解决“手指挡住图标看不清对齐”的移动端通病。
     - **参考线与触觉反馈**：支持切换显示安全区圆环、Flyme G2 超椭圆轮廓线与中心十字线，接近中心点自动触发轻微震动吸附（Haptic Snap）；同时配备 **`↑ ↓ ← →` 1px 步进微调钮**与“重置为全局配方”按钮。
     - **Craft 预设与对比**：内置 `Flyme Alive Squircle`、`温润陶瓷`、`拉丝钛金`、`哑光曜黑`、`磨砂玻璃`、`无框极简`，支持左右滑块分屏对比（Split Wipe）与并排对比（Side-by-Side）。
   - **拟真桌面与真实壁纸测试**：
     - 支持从系统相册选取**用户真实手机壁纸**，搭配桌面图标大小滑块（`85%–115%`）、应用标签显隐开关、**可点击展开的 App 文件夹**与 **31 天动态日历滑块测试**。
   - **预检面板与 Android 14 / Flyme 导出**：
     - **Pre-flight 预检清单**：自动将非法资源文件名清洗为 `[a-z0-9_]` 并同步更新 XML、检查重复 `ComponentInfo`、校验导出包名与桌面 Intent Filter。
     - **三种导出产物**：
       1. **可覆盖升级签名 APK**：可选导出分辨率（`192px` / `288px` / `432px`）、`versionCode` 自动递增、输出 `res/drawable-nodpi/` + `appfilter.xml` + `drawable.xml` + `icon_pack.xml` + `android:exported="true"` 主题声明 Activity、4 字节对齐未压缩 `resources.arsc`、持久化 Keystore 完成 v1+v2+v3 签名，并通过 `PackageInstaller` 安装（安装后自动清理临时 APK 缓存）。
       2. **《做你的图标包》标准资源 ZIP**。
       3. **Flyme 主题适配 ZIP / `.mtz` 兼容结构**（`<packageName>.png` 规范输出）。

### 视觉规范与性能保障

- **60-30-10 色彩系统**：浅色背景 `#F8FAFC` / 暗色背景 `#0B0F17`（60%），结构卡片 `#FFFFFF` / `#131A26` 配合 1px 发丝线框（30%），高对比钴蓝 `#2563EB` / `#60A5FA` 专用于主动作与激活状态（10%）。
- **字体与数字对齐**：中文遵循系统 `PingFang` / `Noto Sans CJK`，所有坐标、缩放比、分辨率、APK 预估体积与 `versionCode` 使用 `tabular-nums` 等宽数字。
- **零卡顿缩略图管线**：网格列表全部通过 Coil 读取 `DiskLruCache` 128px 磁盘缩略图，避免 1,000+ 图标滚动丢帧或 OOM。

---

## 3. Key Product Decisions & Trade-Offs

- **决策 1：`WorkManager` + `FileChannel` 流式打包与签名**
  - *选定方案*：将外部包导入、大批量矢量光栅化与 APK 打包/签名全部下沉至 `WorkManager` 加急任务（带实时进度通知），写入 ZIP 与计算 APK Signature v2/v3 摘要均基于临时文件 `FileChannel` 分块流式处理。
  - *原因*：1,500+ 图标的完整包体积可达 40–80MB，纯内存字节数组拼接在移动端极易触发 OOM，且用户切出应用检查权限或回消息时容易被系统后台查杀。
  - *备选放弃*：协程内存态直出（小包可行，千图大包必然崩溃）。

- **决策 2：`res/drawable-nodpi/` + 双 XML 索引（`appfilter` + `drawable`/`icon_pack`）**
  - *选定方案*：渲染后的图标统一放入 `res/drawable-nodpi/`，同时生成 `appfilter.xml`（自动匹配）与 `drawable.xml` / `icon_pack.xml`（桌面手动选图器索引），并保留全局 `ThemeInfo` 声明 Activity（`android:exported="true"`）。
  - *原因*：确保 Nova / Lawnchair / Niagara 等主流桌面不仅能一键全局应用，还能长按单个桌面图标在选图器中搜索挑图；同时避免系统按屏幕密度二次缩放造成锯齿或包体积膨胀。

- **决策 3：带源表解析器的二进制 AXML 光栅引擎**
  - *选定方案*：`BinaryXmlDecoder` 同步挂载源 APK 的 `resources.arsc` 解析池，正确还原 `<adaptive-icon>` 中的 `<inset>` 安全缩进、`<color>` 引用与 `<aapt:attr>` 渐变。
  - *原因*：真实 Android 14 APK 极少直接放置裸 `<vector>`，常见多层嵌套引用与安全区缩进；无解析器会导致前景溢出或纯黑占位。

- **决策 4：防遮挡触控板 + 上下文半屏绑定（Contextual Quick-Bind）**
  - *选定方案*：2D 精调采用下方触控板 + 角落 2× 放大镜 + 1px 微调键；App 与 Icon 的日常配对在半屏 BottomSheet 中就地完成。
  - *原因*：彻底消除移动端手指遮挡、减少跨 Tab 往返认知负担，让 3-Tab 真正做到“一屏一件事、绑定不中断”。

---

## 4. Technical Architecture & Data Strategy *(Technical Reference)*

### 系统架构与引擎流向图

```text
┌──────────────────────────────────────────────────────────────────────────────────┐
│              Single-Activity Edge-to-Edge Jetpack Compose Shell (M3)             │
│  Top Bar: [Project Switcher / .iconcraft.zip]  [Undo] [Redo] [Wallpaper Switch]  │
│  Bottom Nav:   [1. Apps (应用与绑定)]    [2. Icons (图标库)]    [3. Preview/Export] │
└──────────┬───────────────────────────────┬────────────────────────────┬──────────┘
           │                               │                            │
           ▼                               ▼                            ▼
┌─────────────────────┐        ┌──────────────────────┐     ┌──────────────────────┐
│ AppsScreen          │        │ IconsScreen          │     │ PreviewExportScreen  │
│ • LauncherApps+分身 │        │ • SAF APK/ZIP/SVG    │     │ • 触控板+2x放大镜    │
│ • 上下文半屏快绑    │        │ • 状态角标/多选批改  │     │ • 相册壁纸/动态日历  │
│ • +未来应用/导清单  │        │ • 自动裁边 & dHash   │     │ • 预检清洗+导出设置  │
└──────────┬──────────┘        └──────────┬───────────┘     └──────────┬───────────┘
           │                              │                            │
           └──────────────────────────────┼────────────────────────────┘
                                          ▼
┌──────────────────────────────────────────────────────────────────────────────────┐
│                     State, Cache & Persistence Layer                             │
│ • ProjectViewModel + UndoRedoManager (受限深度不可变操作快照栈)                  │
│ • Room DB (ProjectEntity, AppEntryEntity, IconAssetEntity, BindingRuleEntity)    │
│ • DataStore (Keystore 元信息, 导出分辨率/包名配置, 全局 CraftRecipe)            │
│ • FileVault + DiskLruCache (原图文件库, 128px 缩略图缓存, .iconcraft.zip 工程)  │
└─────────────────────────────────────────┬────────────────────────────────────────┘
                                          ▼
┌──────────────────────────────────────────────────────────────────────────────────┐
│                    WorkManager Background & Packaging Engines                    │
│ • ExternalPackImporter + BinaryXmlDecoder (AXML + ARSC引用解析 + Vector/Inset)   │
│ • OriginalIconExtractor + CraftRenderEngine (Flyme G2 Squircle, 调色, 日历31)    │
│ • SmartMatcher + IconDeduplicationEngine (SHA-256 / dHash / 中英拼音与分身匹配)  │
│ • PreFlightSanitizer + ArscEncoder + StreamingApkPackager (nodpi, 4B对齐, v2/v3) │
└──────────────────────────────────────────────────────────────────────────────────┘
```

### 核心数据模型与状态映射

- **ProjectEntity**：`projectId`、`name`、`packageName`、`versionCode`、`versionName`、`author`、`exportResolutionPx`（`192/288/432`）、`globalCraftRecipeJson`、`keystoreAlias`、`updatedAt`。
- **AppEntryEntity**：`appId`、`projectId`、`label`、`packageName`、`activityName`、`userSerialNumber`（区分主空间 `0` 与 Flyme 应用分身）、`category`、`isInstalled`、`sourceType`。
- **IconAssetEntity**：`iconId`、`projectId`、`sanitizedResName`（`[a-z0-9_]`）、`originalFilePath`、`thumbCacheKey`、`sha256`、`dHash`、`width`、`height`、`origin`（导入 / 原生重绘）、`hasCustomOverride`、`overrideRecipeJson`。
- **BindingRuleEntity**：`ruleId`、`projectId`、`iconId`、`componentInfo`、`isDynamicCalendar`、`matchConfidence`。

### 关键执行序列

1. **应用与分身扫描 + 上下文快绑**：
   - 调用 `UserManager.userProfiles` 遍历全部用户空间 → 通过 `LauncherApps.getActivityList` 收集主应用与双开分身图标 → 写入 `AppEntryEntity`。
   - 点击未适配 App → 呼出 `QuickBindBottomSheet` → 实时计算拼音/包名推荐 Top 6，或一键调用 `OriginalIconExtractor` 提取 `AdaptiveIconDrawable` 前景/单色层并套用 `CraftRecipe` 写入 `IconAssetEntity` + `BindingRuleEntity`。
2. **WorkManager 异步导入与光栅化**：
   - SAF 选取 `.apk`/`.zip` → 启动 `ImportPackWorker`（前台进度条）→ `BinaryXmlDecoder` 挂载源包 `resources.arsc` 解析 `<adaptive-icon>`、`<inset>` 与 `<vector>` → Skia Canvas 光栅化为 512px 透明底图并 Auto-Trim → 计算 SHA-256 与 `dHash` 入库并生成 128px `DiskLruCache` 缩略图。
3. **Android 14 流式预检打包与无感覆盖升级**：
   - 点击导出 → `PreFlightSanitizer` 清洗资源名、校验 `android:exported="true"` 清单与 `ComponentInfo` 去重 → 启动 `BuildApkWorker` → `CraftRenderEngine` 按选定分辨率批量渲染至临时目录 → `ArscEncoder` 生成 `res/drawable-nodpi/` 索引与 4 字节对齐未压缩 `resources.arsc` → `FileChannel` 流式组装 ZIP 并以持久化 Keystore 完成 v1+v2+v3 签名 → 校验 `canRequestPackageInstalls()` → 通过 `PackageInstaller.Session`（`FLAG_MUTABLE` 显式 `PendingIntent` 回调）拉起安装并在完成后清理临时 APK。
