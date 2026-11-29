package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface IconCraftDao {
    @Query("SELECT * FROM projects ORDER BY updatedAt DESC")
    fun observeProjects(): Flow<List<ProjectEntity>>

    @Query("SELECT * FROM projects WHERE projectId = :projectId LIMIT 1")
    fun observeProject(projectId: String): Flow<ProjectEntity?>

    @Query("SELECT * FROM projects WHERE projectId = :projectId LIMIT 1")
    suspend fun getProject(projectId: String): ProjectEntity?

    @Query("SELECT * FROM projects ORDER BY updatedAt DESC LIMIT 1")
    suspend fun getLatestProject(): ProjectEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProject(project: ProjectEntity)

    @Update
    suspend fun updateProject(project: ProjectEntity)

    @Query("DELETE FROM projects WHERE projectId = :projectId")
    suspend fun deleteProject(projectId: String)

    // Apps
    @Query("SELECT * FROM app_entries WHERE projectId = :projectId ORDER BY label COLLATE NOCASE ASC")
    fun observeApps(projectId: String): Flow<List<AppEntryEntity>>

    @Query("SELECT * FROM app_entries WHERE projectId = :projectId ORDER BY label COLLATE NOCASE ASC")
    suspend fun getApps(projectId: String): List<AppEntryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertApps(apps: List<AppEntryEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertApp(app: AppEntryEntity)

    @Query("DELETE FROM app_entries WHERE appId = :appId")
    suspend fun deleteApp(appId: String)

    // Icons
    @Query("SELECT * FROM icon_assets WHERE projectId = :projectId ORDER BY createdAt DESC")
    fun observeIcons(projectId: String): Flow<List<IconAssetEntity>>

    @Query("SELECT * FROM icon_assets WHERE projectId = :projectId ORDER BY createdAt DESC")
    suspend fun getIcons(projectId: String): List<IconAssetEntity>

    @Query("SELECT * FROM icon_assets WHERE iconId = :iconId LIMIT 1")
    suspend fun getIconById(iconId: String): IconAssetEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertIcons(icons: List<IconAssetEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertIcon(icon: IconAssetEntity)

    @Query("DELETE FROM icon_assets WHERE iconId IN (:iconIds)")
    suspend fun deleteIconsByIds(iconIds: List<String>)

    @Query("UPDATE icon_assets SET hasCustomOverride = :hasOverride, overrideRecipeJson = :recipeJson WHERE iconId IN (:iconIds)")
    suspend fun updateIconOverrides(iconIds: List<String>, hasOverride: Boolean, recipeJson: String?)

    // Bindings
    @Query("SELECT * FROM binding_rules WHERE projectId = :projectId ORDER BY createdAt DESC")
    fun observeBindings(projectId: String): Flow<List<BindingRuleEntity>>

    @Query("SELECT * FROM binding_rules WHERE projectId = :projectId ORDER BY createdAt DESC")
    suspend fun getBindings(projectId: String): List<BindingRuleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBinding(binding: BindingRuleEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBindings(bindings: List<BindingRuleEntity>)

    @Query("DELETE FROM binding_rules WHERE ruleId = :ruleId")
    suspend fun deleteBindingById(ruleId: String)

    @Query("DELETE FROM binding_rules WHERE projectId = :projectId AND iconId IN (:iconIds)")
    suspend fun deleteBindingsByIconIds(projectId: String, iconIds: List<String>)

    @Query("DELETE FROM binding_rules WHERE projectId = :projectId")
    suspend fun clearBindingsForProject(projectId: String)

    @Transaction
    suspend fun replaceBindingsForProject(projectId: String, newBindings: List<BindingRuleEntity>) {
        clearBindingsForProject(projectId)
        if (newBindings.isNotEmpty()) {
            upsertBindings(newBindings)
        }
    }
}
