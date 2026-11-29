package com.example.data.local

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import java.io.File
import java.io.FileOutputStream

class FileVault(private val context: Context) {

    private val rootDir: File get() = context.filesDir
    private val memoryThumbCache = object : LruCache<String, Bitmap>(24 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }

    fun projectIconsDir(projectId: String): File =
        File(rootDir, "projects/$projectId/icons").apply { mkdirs() }

    fun projectThumbsDir(projectId: String): File =
        File(rootDir, "projects/$projectId/thumbs").apply { mkdirs() }

    fun packDir(projectId: String, folderSlug: String): File =
        File(rootDir, "projects/$projectId/packs/$folderSlug").apply { mkdirs() }

    fun packIconsDir(projectId: String, folderSlug: String): File =
        File(packDir(projectId, folderSlug), "icons").apply { mkdirs() }

    fun consolidatedDir(projectId: String): File =
        File(rootDir, "projects/$projectId/consolidated_pack").apply { mkdirs() }

    fun keystoreDir(): File =
        File(rootDir, "keystore").apply { mkdirs() }

    fun exportsDir(): File =
        File(rootDir, "exports").apply { mkdirs() }

    fun wallpapersDir(): File =
        File(rootDir, "wallpapers").apply { mkdirs() }

    fun tempBuildDir(): File =
        File(context.cacheDir, "apk_build_tmp").apply { mkdirs() }

    fun saveNormalizedIconAndThumb(
        projectId: String,
        iconId: String,
        bitmap512: Bitmap,
        packFolderSlug: String? = null,
        preferredFileName: String? = null
    ): Pair<File, File> {
        val targetIconsDir = if (!packFolderSlug.isNullOrBlank()) {
            packIconsDir(projectId, packFolderSlug)
        } else {
            projectIconsDir(projectId)
        }
        val baseName = preferredFileName?.takeIf { it.isNotBlank() } ?: iconId
        var iconFile = File(targetIconsDir, "$baseName.png")
        if (iconFile.exists() && preferredFileName != null) {
            iconFile = File(targetIconsDir, "${baseName}_${iconId.take(6)}.png")
        }
        FileOutputStream(iconFile).use { out ->
            bitmap512.compress(Bitmap.CompressFormat.PNG, 100, out)
        }

        val thumbBitmap = if (bitmap512.width > 128 || bitmap512.height > 128) {
            Bitmap.createScaledBitmap(bitmap512, 128, 128, true)
        } else {
            bitmap512
        }
        val thumbFile = File(projectThumbsDir(projectId), "$iconId.png")
        FileOutputStream(thumbFile).use { out ->
            thumbBitmap.compress(Bitmap.CompressFormat.PNG, 92, out)
        }
        if (thumbBitmap !== bitmap512) {
            // Store a fresh copy in memory cache or cache before recycling?
            // Note: do NOT recycle thumbBitmap if it's placed into memoryThumbCache!
            memoryThumbCache.put(iconId, thumbBitmap)
        } else {
            val copy = thumbBitmap.config?.let { thumbBitmap.copy(it, false) }
            if (copy != null) memoryThumbCache.put(iconId, copy)
        }
        return iconFile to thumbFile
    }

    fun getThumbnailFile(projectId: String, iconId: String): File =
        File(projectThumbsDir(projectId), "$iconId.png")

    fun loadBitmap(path: String): Bitmap? {
        val file = File(path)
        if (!file.exists()) return null
        return BitmapFactory.decodeFile(file.absolutePath)
    }

    fun loadCachedThumb(projectId: String, iconId: String): Bitmap? {
        memoryThumbCache.get(iconId)?.let { if (!it.isRecycled) return it }
        val thumbFile = getThumbnailFile(projectId, iconId)
        if (!thumbFile.exists()) return null
        return BitmapFactory.decodeFile(thumbFile.absolutePath)?.also {
            memoryThumbCache.put(iconId, it)
        }
    }

    fun deleteProjectFiles(projectId: String) {
        File(rootDir, "projects/$projectId").deleteRecursively()
    }

    fun deletePackDir(dirPath: String) {
        if (dirPath.isNotBlank()) {
            File(dirPath).deleteRecursively()
        }
    }

    fun computeDirSizeBytes(dirPath: String): Long {
        if (dirPath.isBlank()) return 0L
        val root = File(dirPath)
        if (!root.exists()) return 0L
        return root.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    fun deleteIconFiles(projectId: String, iconId: String, originalFilePath: String? = null) {
        memoryThumbCache.remove(iconId)
        File(projectIconsDir(projectId), "$iconId.png").delete()
        if (!originalFilePath.isNullOrBlank()) {
            File(originalFilePath).delete()
        }
        File(projectThumbsDir(projectId), "$iconId.png").delete()
    }

    fun clearTempBuild() {
        tempBuildDir().deleteRecursively()
        tempBuildDir().mkdirs()
    }
}
