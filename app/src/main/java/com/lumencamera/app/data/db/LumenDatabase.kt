package com.lumencamera.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        AppSettingsEntity::class,
        FilterPresetEntity::class,
        CameraPresetEntity::class,
        FavoriteMediaEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class LumenDatabase : RoomDatabase() {
    abstract fun settingsDao(): SettingsDao
    abstract fun filterPresetDao(): FilterPresetDao
    abstract fun cameraPresetDao(): CameraPresetDao
    abstract fun favoriteMediaDao(): FavoriteMediaDao

    companion object {
        @Volatile
        private var INSTANCE: LumenDatabase? = null

        fun getInstance(context: Context): LumenDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    LumenDatabase::class.java,
                    "lumen_camera.db"
                )
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
