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
import com.example.engine.ProjectArchiveEngine

class ImportPackWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val projectId = inputData.getString(KEY_PROJECT_ID) ?: return Result.failure()
        val uriString = inputData.getString(KEY_URI) ?: return Result.failure()
        val fileName = inputData.getString(KEY_FILE_NAME) ?: "import.zip"
        val uri = Uri.parse(uriString)

        runCatching { setForeground(createForegroundInfo(0, "准备导入 $fileName…")) }

        val repo = IconCraftRepository(applicationContext)
        return try {
            val (icons, bindings) = ProjectArchiveEngine.importExternalResourceFile(
                context = applicationContext,
                projectId = projectId,
                uri = uri,
                displayFileName = fileName,
                fileVault = repo.fileVault,
                onProgress = { pct, msg ->
                    setProgressAsync(workDataOf(KEY_PROGRESS to pct, KEY_MESSAGE to msg))
                }
            )
            if (icons.isNotEmpty()) {
                repo.upsertIcons(icons)
            }
            if (bindings.isNotEmpty()) {
                repo.upsertBindings(bindings)
            }
            Result.success(
                workDataOf(
                    KEY_IMPORTED_ICONS to icons.size,
                    KEY_IMPORTED_BINDINGS to bindings.size,
                    KEY_MESSAGE to "成功导入 ${icons.size} 个图标，${bindings.size} 条匹配规则"
                )
            )
        } catch (e: Exception) {
            Result.failure(workDataOf(KEY_MESSAGE to "导入失败: ${e.message ?: "未知错误"}"))
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = createForegroundInfo(0, "正在后台导入图标资源…")

    private fun createForegroundInfo(progress: Int, text: String): ForegroundInfo {
        val channelId = ensureChannel(applicationContext)
        val notification = NotificationCompat.Builder(applicationContext, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("IconCraft 资源导入")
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
        const val KEY_PROGRESS = "progress"
        const val KEY_MESSAGE = "message"
        const val KEY_IMPORTED_ICONS = "imported_icons"
        const val KEY_IMPORTED_BINDINGS = "imported_bindings"
        private const val NOTIF_ID = 4001
        private const val CHANNEL_ID = "iconcraft_worker_channel"

        fun ensureChannel(context: Context): String {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                    nm.createNotificationChannel(
                        NotificationChannel(
                            CHANNEL_ID,
                            "IconCraft 后台构建与导入",
                            NotificationManager.IMPORTANCE_LOW
                        )
                    )
                }
            }
            return CHANNEL_ID
        }
    }
}
