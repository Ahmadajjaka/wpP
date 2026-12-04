package com.example.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        FavoriteEntity::class,
        HistoryEntity::class,
        TrashEntity::class,
        AppSettingsEntity::class,
        SafRootEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class MamoDatabase : RoomDatabase() {
    abstract fun favoriteDao(): FavoriteDao
    abstract fun historyDao(): HistoryDao
    abstract fun trashDao(): TrashDao
    abstract fun settingsDao(): SettingsDao
    abstract fun safRootDao(): SafRootDao

    companion object {
        @Volatile
        private var INSTANCE: MamoDatabase? = null

        fun getInstance(context: Context): MamoDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    MamoDatabase::class.java,
                    "mamo_files_db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
