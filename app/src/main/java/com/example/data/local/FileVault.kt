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
        bitmap512: Bitmap
    ): Pair<File, File> {
        val iconFile = File(projectIconsDir(projectId), "$iconId.png")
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
        memoryThumbCache.put(iconId, thumbBitmap)
        if (thumbBitmap !== bitmap512) {
            thumbBitmap.recycle()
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

    fun deleteIconFiles(projectId: String, iconId: String) {
        memoryThumbCache.remove(iconId)
        File(projectIconsDir(projectId), "$iconId.png").delete()
        File(projectThumbsDir(projectId), "$iconId.png").delete()
    }

    fun clearTempBuild() {
        tempBuildDir().deleteRecursively()
        tempBuildDir().mkdirs()
    }
}
