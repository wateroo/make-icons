package com.example.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.R
import com.example.data.repository.IconCraftRepository
import com.example.engine.ConsolidationEngine
import com.example.engine.ProjectArchiveEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

class ImportPackWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val projectId = inputData.getString(KEY_PROJECT_ID) ?: return Result.failure()
        val uriStrings = inputData.getStringArray(KEY_URIS)?.toList()
            ?: inputData.getString(KEY_URI)?.let { listOf(it) }
            ?: return Result.failure()
        val fileNames = inputData.getStringArray(KEY_FILE_NAMES)?.toList()
            ?: inputData.getString(KEY_FILE_NAME)?.let { listOf(it) }
            ?: emptyList()
        if (uriStrings.isEmpty()) return Result.failure()

        val autoConsolidate = inputData.getBoolean(KEY_AUTO_CONSOLIDATE, true)
        val totalFiles = uriStrings.size

        runCatching {
            setForeground(
                createForegroundInfo(
                    0,
                    if (totalFiles > 1) "准备 8 线程批量导入 $totalFiles 个资源包…"
                    else "准备 8 线程导入 ${fileNames.firstOrNull() ?: "资源包"}…"
                )
            )
        }

        val repo = IconCraftRepository(applicationContext)
        return try {
            val existingApps = repo.getApps(projectId)
            val (activeComponents, activePackages) = repo.getActiveTargetKeys(projectId)

            var totalImportedIcons = 0
            var totalImportedBindings = 0
            var lastPackId = ""
            var lastPackName = ""

            val importWeight = if (autoConsolidate) 75 else 100

            for (index in uriStrings.indices) {
                val uri = Uri.parse(uriStrings[index])
                val fileName = fileNames.getOrNull(index) ?: "import_${index + 1}.zip"
                val fileRangeStart = (index * importWeight) / totalFiles
                val fileRangeSpan = (importWeight / totalFiles).coerceAtLeast(1)

                val result = ProjectArchiveEngine.importExternalResourceFileSuspend(
                    context = applicationContext,
                    projectId = projectId,
                    uri = uri,
                    displayFileName = fileName,
                    fileVault = repo.fileVault,
                    existingApps = existingApps,
                    activeComponents = activeComponents,
                    activePackages = activePackages,
                    onChunkReady = { chunkIcons, chunkBindings ->
                        runBlocking(Dispatchers.IO) {
                            repo.insertImportChunk(chunkIcons, chunkBindings)
                        }
                    },
                    onProgress = { pct, msg ->
                        val mappedPct = (fileRangeStart + (pct * fileRangeSpan / 100)).coerceIn(0, 99)
                        val prefix = if (totalFiles > 1) "[${index + 1}/$totalFiles $fileName] " else ""
                        setProgressAsync(workDataOf(KEY_PROGRESS to mappedPct, KEY_MESSAGE to "$prefix$msg"))
                    }
                )
                repo.upsertPack(result.pack)
                totalImportedIcons += result.icons.size
                totalImportedBindings += result.bindings.size
                lastPackId = result.pack.packId
                lastPackName = result.pack.displayName
            }

            if (autoConsolidate) {
                val proj = repo.getProject(projectId)
                if (proj != null) {
                    val summary = ConsolidationEngine.consolidateAndBuildMasterPackSuspend(
                        project = proj,
                        repository = repo,
                        onProgress = { pct, msg ->
                            val mappedPct = (75 + (pct * 25 / 100)).coerceIn(75, 100)
                            setProgressAsync(workDataOf(KEY_PROGRESS to mappedPct, KEY_MESSAGE to msg))
                        }
                    )
                    val msg = buildString {
                        if (totalFiles > 1) append("已导入 $totalFiles 个图标包并自动整理去重：")
                        else append("已导入「$lastPackName」并自动整理去重：")
                        append("汇总包保留 ${summary.finalIconCount} 枚图标")
                        if (summary.duplicateIconsRemoved > 0) {
                            append("（清理 ${summary.duplicateIconsRemoved} 个重复）")
                        }
                        append("，生效规则 ${summary.finalActiveRuleCount} 条")
                        if (summary.duplicateRulesRemoved > 0) {
                            append("（去重 ${summary.duplicateRulesRemoved} 条冗余规则）")
                        }
                    }
                    return Result.success(
                        workDataOf(
                            KEY_IMPORTED_ICONS to totalImportedIcons,
                            KEY_IMPORTED_BINDINGS to totalImportedBindings,
                            KEY_PACK_ID to lastPackId,
                            KEY_CONSOLIDATED_ZIP_PATH to summary.zipFilePath,
                            KEY_MESSAGE to msg
                        )
                    )
                }
            }

            Result.success(
                workDataOf(
                    KEY_IMPORTED_ICONS to totalImportedIcons,
                    KEY_IMPORTED_BINDINGS to totalImportedBindings,
                    KEY_PACK_ID to lastPackId,
                    KEY_MESSAGE to "已分组保存「$lastPackName」：$totalImportedIcons 个图标，$totalImportedBindings 条包名映射"
                )
            )
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(workDataOf(KEY_MESSAGE to "导入失败: ${t.message ?: t.javaClass.simpleName}"))
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = createForegroundInfo(0, "正在后台 8 线程导入与整理图标资源…")

    private fun createForegroundInfo(progress: Int, text: String): ForegroundInfo {
        val channelId = ensureChannel(applicationContext)
        val notification = NotificationCompat.Builder(applicationContext, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("图标工坊 8 线程导入与整理")
            .setContentText(text)
            .setOngoing(true)
            .setProgress(100, progress, progress == 0)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIF_ID, notification)
        }
    }

    companion object {
        const val KEY_PROJECT_ID = "project_id"
        const val KEY_URI = "uri"
        const val KEY_FILE_NAME = "file_name"
        const val KEY_URIS = "uris"
        const val KEY_FILE_NAMES = "file_names"
        const val KEY_AUTO_CONSOLIDATE = "auto_consolidate"
        const val KEY_PROGRESS = "progress"
        const val KEY_MESSAGE = "message"
        const val KEY_IMPORTED_ICONS = "imported_icons"
        const val KEY_IMPORTED_BINDINGS = "imported_bindings"
        const val KEY_PACK_ID = "pack_id"
        const val KEY_CONSOLIDATED_ZIP_PATH = "consolidated_zip_path"
        private const val NOTIF_ID = 4001
        private const val CHANNEL_ID = "iconcraft_worker_channel"

        fun ensureChannel(context: Context): String {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                    nm.createNotificationChannel(
                        NotificationChannel(
                            CHANNEL_ID,
                            "图标工坊 后台构建与导入",
                            NotificationManager.IMPORTANCE_LOW
                        )
                    )
                }
            }
            return CHANNEL_ID
        }
    }
}
