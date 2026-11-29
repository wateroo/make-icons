package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ProjectEntity::class,
        AppEntryEntity::class,
        IconPackEntity::class,
        IconAssetEntity::class,
        BindingRuleEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class IconCraftDatabase : RoomDatabase() {
    abstract fun iconCraftDao(): IconCraftDao

    companion object {
        @Volatile
        private var INSTANCE: IconCraftDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `icon_packs` (
                        `packId` TEXT NOT NULL,
                        `projectId` TEXT NOT NULL,
                        `displayName` TEXT NOT NULL,
                        `sanitizedFolderName` TEXT NOT NULL,
                        `sourceType` TEXT NOT NULL,
                        `localDirPath` TEXT NOT NULL,
                        `iconCount` INTEGER NOT NULL DEFAULT 0,
                        `mappingCount` INTEGER NOT NULL DEFAULT 0,
                        `createdAt` INTEGER NOT NULL DEFAULT 0,
                        PRIMARY KEY(`packId`),
                        FOREIGN KEY(`projectId`) REFERENCES `projects`(`projectId`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_icon_packs_projectId` ON `icon_packs` (`projectId`)")

                db.execSQL("ALTER TABLE `icon_assets` ADD COLUMN `packId` TEXT")
                db.execSQL("ALTER TABLE `icon_assets` ADD COLUMN `sourcePackName` TEXT NOT NULL DEFAULT ''")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_icon_assets_packId` ON `icon_assets` (`packId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `binding_rules_new` (
                        `ruleId` TEXT NOT NULL,
                        `projectId` TEXT NOT NULL,
                        `iconId` TEXT NOT NULL,
                        `componentInfo` TEXT NOT NULL,
                        `isDynamicCalendar` INTEGER NOT NULL,
                        `matchConfidence` REAL NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `packageName` TEXT NOT NULL DEFAULT '',
                        `packId` TEXT,
                        `sourcePackName` TEXT NOT NULL DEFAULT '',
                        `isActive` INTEGER NOT NULL DEFAULT 1,
                        PRIMARY KEY(`ruleId`),
                        FOREIGN KEY(`projectId`) REFERENCES `projects`(`projectId`) ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(`iconId`) REFERENCES `icon_assets`(`iconId`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO `binding_rules_new` (
                        `ruleId`, `projectId`, `iconId`, `componentInfo`, `isDynamicCalendar`, `matchConfidence`, `createdAt`, `packageName`, `packId`, `sourcePackName`, `isActive`
                    )
                    SELECT `ruleId`, `projectId`, `iconId`, `componentInfo`, `isDynamicCalendar`, `matchConfidence`, `createdAt`,
                        CASE
                            WHEN `componentInfo` LIKE 'ComponentInfo{%/%}' AND instr(substr(`componentInfo`, 15), '/') > 1
                            THEN substr(`componentInfo`, 15, instr(substr(`componentInfo`, 15), '/') - 1)
                            ELSE ''
                        END,
                        NULL, '', 1
                    FROM `binding_rules`
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE `binding_rules`")
                db.execSQL("ALTER TABLE `binding_rules_new` RENAME TO `binding_rules`")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_binding_rules_projectId` ON `binding_rules` (`projectId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_binding_rules_iconId` ON `binding_rules` (`iconId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_binding_rules_packageName` ON `binding_rules` (`packageName`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_binding_rules_projectId_componentInfo_iconId` ON `binding_rules` (`projectId`, `componentInfo`, `iconId`)")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `icon_packs` ADD COLUMN `isEnabled` INTEGER NOT NULL DEFAULT 1")
            }
        }

        fun getInstance(context: Context): IconCraftDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    IconCraftDatabase::class.java,
                    "iconcraft_studio.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
