package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ProjectEntity::class,
        AppEntryEntity::class,
        IconAssetEntity::class,
        BindingRuleEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class IconCraftDatabase : RoomDatabase() {
    abstract fun iconCraftDao(): IconCraftDao

    companion object {
        @Volatile
        private var INSTANCE: IconCraftDatabase? = null

        fun getInstance(context: Context): IconCraftDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    IconCraftDatabase::class.java,
                    "iconcraft_studio.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
