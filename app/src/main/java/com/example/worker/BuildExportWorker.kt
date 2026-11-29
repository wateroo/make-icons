package com.example.worker

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.R
import com.example.data.model.ExportFormat
import com.example.data.repository.IconCraftRepository
import com.example.engine.PackExportGenerators
import com.example.engine.PreFlightSanitizer
import com.example.engine.StreamingApkPackager

class BuildExportWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val projectId = inputData.getString(KEY_PROJECT_ID) ?: return Result.failure()
        val formatName = inputData.getString(KEY_FORMAT) ?: ExportFormat.SIGNED_APK.name
        val format = runCatching { ExportFormat.valueOf(formatName) }.getOrDefault(ExportFormat.SIGNED_APK)

        runCatching { setForeground(createForegroundInfo(0, "正在初始化 ${format.title}…")) }

        val repo = IconCraftRepository(applicationContext)
        val project = repo.getProject(projectId) ?: return Result.failure(
            workDataOf(KEY_MESSAGE to "工程不存在")
        )
        val icons = repo.getIcons(projectId)
        val bindings = repo.getBindings(projectId)
        val plan = PreFlightSanitizer.buildPlan(project, icons, bindings)

        if (plan.icons.isEmpty()) {
            return Result.failure(workDataOf(KEY_MESSAGE to "图标库为空，无法打包"))
        }

        return try {
            val (outFile, shaShort) = when (format) {
                ExportFormat.SIGNED_APK -> StreamingApkPackager.buildSignedApkSuspend(
                    project = project,
                    plan = plan,
                    fileVault = repo.fileVault,
                    onProgress = { pct, msg ->
                        setProgressAsync(workDataOf(KEY_PROGRESS to pct, KEY_MESSAGE to msg))
                    }
                )
                ExportFormat.STANDARD_ZIP -> PackExportGenerators.buildStandardZipSuspend(
                    project = project,
                    plan = plan,
                    fileVault = repo.fileVault,
                    onProgress = { pct, msg ->
                        setProgressAsync(workDataOf(KEY_PROGRESS to pct, KEY_MESSAGE to msg))
                    }
                )
                ExportFormat.FLYME_MTZ -> PackExportGenerators.buildFlymeMtzSuspend(
                    project = project,
                    plan = plan,
                    fileVault = repo.fileVault,
                    onProgress = { pct, msg ->
                        setProgressAsync(workDataOf(KEY_PROGRESS to pct, KEY_MESSAGE to msg))
                    }
                )
            }

            // Auto-increment versionCode after signed APK export for seamless overwrite upgrades
            val usedVersionCode = project.versionCode
            if (format == ExportFormat.SIGNED_APK) {
                repo.updateProject(project.copy(versionCode = project.versionCode + 1))
            }

            Result.success(
                workDataOf(
                    KEY_FORMAT to format.name,
                    KEY_OUT_PATH to outFile.absolutePath,
                    KEY_OUT_NAME to outFile.name,
                    KEY_OUT_SIZE to outFile.length(),
                    KEY_SHA_SHORT to shaShort,
                    KEY_ICON_COUNT to plan.icons.size,
                    KEY_BINDING_COUNT to plan.bindings.size,
                    KEY_VERSION_CODE to usedVersionCode,
                    KEY_MESSAGE to "${format.title} 生成成功"
                )
            )
        } catch (e: Exception) {
            Result.failure(workDataOf(KEY_MESSAGE to "构建失败: ${e.message ?: "未知错误"}"))
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = createForegroundInfo(0, "正在后台打包图标包…")

    private fun createForegroundInfo(progress: Int, text: String): ForegroundInfo {
        val channelId = ImportPackWorker.ensureChannel(applicationContext)
        val notification = NotificationCompat.Builder(applicationContext, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("IconCraft 图标包编译")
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
        const val KEY_FORMAT = "format"
        const val KEY_PROGRESS = "progress"
        const val KEY_MESSAGE = "message"
        const val KEY_OUT_PATH = "out_path"
        const val KEY_OUT_NAME = "out_name"
        const val KEY_OUT_SIZE = "out_size"
        const val KEY_SHA_SHORT = "sha_short"
        const val KEY_ICON_COUNT = "icon_count"
        const val KEY_BINDING_COUNT = "binding_count"
        const val KEY_VERSION_CODE = "version_code"
        private const val NOTIF_ID = 4002
    }
}
