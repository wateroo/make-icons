package com.example.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey val projectId: String,
    val name: String,
    val packageName: String,
    val versionCode: Int,
    val versionName: String,
    val author: String,
    val exportResolutionPx: Int = 288,
    val globalCraftRecipeJson: String,
    val keystoreAlias: String = "iconcraft_release",
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "app_entries",
    foreignKeys = [
        ForeignKey(
            entity = ProjectEntity::class,
            parentColumns = ["projectId"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index("projectId"),
        Index(value = ["projectId", "packageName", "activityName", "userSerialNumber"], unique = true)
    ]
)
data class AppEntryEntity(
    @PrimaryKey val appId: String,
    val projectId: String,
    val label: String,
    val packageName: String,
    val activityName: String,
    val userSerialNumber: Long = 0L,
    val category: String = "应用",
    val isInstalled: Boolean = true,
    val sourceType: String = "INSTALLED", // INSTALLED, CLONE, FUTURE
    val updatedAt: Long = System.currentTimeMillis()
) {
    val componentInfo: String
        get() = "ComponentInfo{$packageName/$activityName}"
}

@Entity(
    tableName = "icon_packs",
    foreignKeys = [
        ForeignKey(
            entity = ProjectEntity::class,
            parentColumns = ["projectId"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("projectId")]
)
data class IconPackEntity(
    @PrimaryKey val packId: String,
    val projectId: String,
    val displayName: String,
    val sanitizedFolderName: String,
    val sourceType: String, // APK, ZIP, MTZ, SINGLE, BUILT_IN, NATIVE_REDRAW
    val localDirPath: String,
    val iconCount: Int = 0,
    val mappingCount: Int = 0,
    val isEnabled: Boolean = true,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "icon_assets",
    foreignKeys = [
        ForeignKey(
            entity = ProjectEntity::class,
            parentColumns = ["projectId"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("projectId"), Index("sha256"), Index("packId")]
)
data class IconAssetEntity(
    @PrimaryKey val iconId: String,
    val projectId: String,
    val sanitizedResName: String,
    val displayName: String,
    val originalFilePath: String,
    val thumbCacheKey: String,
    val sha256: String,
    val dHash: Long,
    val width: Int,
    val height: Int,
    val origin: String = "IMPORTED", // IMPORTED, NATIVE_REDRAW, BUILT_IN
    val hasCustomOverride: Boolean = false,
    val overrideRecipeJson: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val packId: String? = null,
    val sourcePackName: String = ""
)

@Entity(
    tableName = "binding_rules",
    foreignKeys = [
        ForeignKey(
            entity = ProjectEntity::class,
            parentColumns = ["projectId"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = IconAssetEntity::class,
            parentColumns = ["iconId"],
            childColumns = ["iconId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index("projectId"),
        Index("iconId"),
        Index("packageName"),
        Index(value = ["projectId", "componentInfo", "iconId"], unique = true)
    ]
)
data class BindingRuleEntity(
    @PrimaryKey val ruleId: String,
    val projectId: String,
    val iconId: String,
    val componentInfo: String,
    val isDynamicCalendar: Boolean = false,
    val matchConfidence: Float = 1.0f,
    val createdAt: Long = System.currentTimeMillis(),
    val packageName: String = extractPackageName(componentInfo),
    val packId: String? = null,
    val sourcePackName: String = "",
    val isActive: Boolean = true
) {
    companion object {
        fun extractPackageName(componentInfo: String): String {
            return componentInfo
                .removePrefix("ComponentInfo{")
                .removeSuffix("}")
                .substringBefore('/')
                .trim()
        }
    }
}
