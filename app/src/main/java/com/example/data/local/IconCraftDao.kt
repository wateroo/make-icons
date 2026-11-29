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

    // Packs
    @Query("SELECT * FROM icon_packs WHERE projectId = :projectId ORDER BY createdAt DESC")
    fun observePacks(projectId: String): Flow<List<IconPackEntity>>

    @Query("SELECT * FROM icon_packs WHERE projectId = :projectId ORDER BY createdAt DESC")
    suspend fun getPacks(projectId: String): List<IconPackEntity>

    @Query("SELECT * FROM icon_packs WHERE packId = :packId LIMIT 1")
    suspend fun getPackById(packId: String): IconPackEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPack(pack: IconPackEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPacks(packs: List<IconPackEntity>)

    @Query("UPDATE icon_packs SET isEnabled = :isEnabled WHERE packId = :packId")
    suspend fun togglePackEnabled(packId: String, isEnabled: Boolean)

    @Query("DELETE FROM icon_packs WHERE packId = :packId")
    suspend fun deletePackById(packId: String)

    @Query("DELETE FROM icon_packs WHERE projectId = :projectId")
    suspend fun deletePacksForProject(projectId: String)

    // Icons
    @Query("SELECT * FROM icon_assets WHERE projectId = :projectId ORDER BY createdAt DESC")
    fun observeIcons(projectId: String): Flow<List<IconAssetEntity>>

    @Query("SELECT * FROM icon_assets WHERE projectId = :projectId ORDER BY createdAt DESC")
    suspend fun getIcons(projectId: String): List<IconAssetEntity>

    @Query("SELECT * FROM icon_assets WHERE projectId = :projectId AND packId = :packId")
    suspend fun getIconsByPack(projectId: String, packId: String): List<IconAssetEntity>

    @Query("SELECT * FROM icon_assets WHERE iconId = :iconId LIMIT 1")
    suspend fun getIconById(iconId: String): IconAssetEntity?

    @Query("SELECT * FROM icon_assets WHERE iconId IN (:iconIds)")
    suspend fun getIconsByIds(iconIds: List<String>): List<IconAssetEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertIcons(icons: List<IconAssetEntity>)

    @Update
    suspend fun updateIcons(icons: List<IconAssetEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertIcon(icon: IconAssetEntity)

    @Query("DELETE FROM icon_assets WHERE iconId IN (:iconIds)")
    suspend fun deleteIconsByIds(iconIds: List<String>)

    @Query("DELETE FROM icon_assets WHERE projectId = :projectId AND packId = :packId")
    suspend fun deleteIconsByPackId(projectId: String, packId: String)

    @Query("UPDATE icon_assets SET hasCustomOverride = :hasOverride, overrideRecipeJson = :recipeJson WHERE iconId IN (:iconIds)")
    suspend fun updateIconOverrides(iconIds: List<String>, hasOverride: Boolean, recipeJson: String?)

    // Bindings
    @Query("SELECT * FROM binding_rules WHERE projectId = :projectId ORDER BY isActive DESC, createdAt DESC")
    fun observeBindings(projectId: String): Flow<List<BindingRuleEntity>>

    @Query("SELECT * FROM binding_rules WHERE projectId = :projectId ORDER BY isActive DESC, createdAt DESC")
    suspend fun getBindings(projectId: String): List<BindingRuleEntity>

    @Query("SELECT * FROM binding_rules WHERE projectId = :projectId AND packId = :packId")
    suspend fun getBindingsByPack(projectId: String, packId: String): List<BindingRuleEntity>

    @Query("SELECT componentInfo FROM binding_rules WHERE projectId = :projectId AND isActive = 1")
    suspend fun getActiveComponents(projectId: String): List<String>

    @Query("SELECT packageName FROM binding_rules WHERE projectId = :projectId AND isActive = 1 AND packageName != ''")
    suspend fun getActivePackages(projectId: String): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBinding(binding: BindingRuleEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBindings(bindings: List<BindingRuleEntity>)

    @Query("UPDATE binding_rules SET isActive = 0 WHERE projectId = :projectId AND (componentInfo = :componentInfo OR (:packageName != '' AND packageName = :packageName))")
    suspend fun deactivateRulesForTarget(projectId: String, componentInfo: String, packageName: String)

    @Query("UPDATE binding_rules SET isActive = 1 WHERE ruleId = :ruleId")
    suspend fun activateRuleById(ruleId: String)

    @Query("DELETE FROM binding_rules WHERE ruleId = :ruleId")
    suspend fun deleteBindingById(ruleId: String)

    @Query("DELETE FROM binding_rules WHERE projectId = :projectId AND iconId IN (:iconIds)")
    suspend fun deleteBindingsByIconIds(projectId: String, iconIds: List<String>)

    @Query("DELETE FROM binding_rules WHERE projectId = :projectId AND packId = :packId")
    suspend fun deleteBindingsByPackId(projectId: String, packId: String)

    @Query("DELETE FROM binding_rules WHERE projectId = :projectId")
    suspend fun clearBindingsForProject(projectId: String)

    @Transaction
    suspend fun insertImportChunk(
        icons: List<IconAssetEntity>,
        bindings: List<BindingRuleEntity>
    ) {
        if (icons.isNotEmpty()) upsertIcons(icons)
        if (bindings.isNotEmpty()) upsertBindings(bindings)
    }

    @Transaction
    suspend fun activateBindingExclusive(
        projectId: String,
        targetComponentInfo: String,
        targetPackageName: String,
        bindingToUpsert: BindingRuleEntity?,
        existingRuleIdToActivate: String?
    ) {
        deactivateRulesForTarget(projectId, targetComponentInfo, targetPackageName)
        if (existingRuleIdToActivate != null) {
            activateRuleById(existingRuleIdToActivate)
        }
        if (bindingToUpsert != null) {
            upsertBinding(bindingToUpsert.copy(isActive = true))
        }
    }

    @Transaction
    suspend fun replaceBindingsForProject(projectId: String, newBindings: List<BindingRuleEntity>) {
        clearBindingsForProject(projectId)
        for (chunk in newBindings.chunked(500)) {
            upsertBindings(chunk)
        }
    }

    @Transaction
    suspend fun applyConsolidationTransaction(
        projectId: String,
        removedIconIds: List<String>,
        changedIcons: List<IconAssetEntity>,
        organizedBindings: List<BindingRuleEntity>,
        updatedPacks: List<IconPackEntity>
    ) {
        if (removedIconIds.isNotEmpty()) {
            for (chunk in removedIconIds.chunked(500)) {
                deleteBindingsByIconIds(projectId, chunk)
                deleteIconsByIds(chunk)
            }
        }
        if (changedIcons.isNotEmpty()) {
            for (chunk in changedIcons.chunked(500)) {
                updateIcons(chunk)
            }
        }
        clearBindingsForProject(projectId)
        for (chunk in organizedBindings.chunked(500)) {
            upsertBindings(chunk)
        }
        if (updatedPacks.isNotEmpty()) {
            upsertPacks(updatedPacks)
        }
    }

    @Transaction
    suspend fun deletePackGroupTransaction(projectId: String, packId: String, iconIds: List<String>) {
        deleteBindingsByPackId(projectId, packId)
        if (iconIds.isNotEmpty()) {
            for (chunk in iconIds.chunked(500)) {
                deleteBindingsByIconIds(projectId, chunk)
                deleteIconsByIds(chunk)
            }
        }
        deleteIconsByPackId(projectId, packId)
        deletePackById(packId)
    }

    @Transaction
    suspend fun saveMasterPackTransaction(
        projectId: String,
        masterPack: IconPackEntity,
        masterIcons: List<IconAssetEntity>,
        masterRules: List<BindingRuleEntity>
    ) {
        val masterPackId = masterPack.packId
        deleteBindingsByPackId(projectId, masterPackId)
        val existingMasterIcons = getIconsByPack(projectId, masterPackId)
        if (existingMasterIcons.isNotEmpty()) {
            for (chunk in existingMasterIcons.map { it.iconId }.chunked(500)) {
                deleteIconsByIds(chunk)
            }
        }
        upsertPack(masterPack)
        for (chunk in masterIcons.chunked(500)) {
            upsertIcons(chunk)
        }
        for (chunk in masterRules.chunked(500)) {
            upsertBindings(chunk)
        }
    }
}
