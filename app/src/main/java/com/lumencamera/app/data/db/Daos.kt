package com.lumencamera.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SettingsDao {
    @Query("SELECT * FROM app_settings WHERE id = 1 LIMIT 1")
    fun observeSettings(): Flow<AppSettingsEntity?>

    @Query("SELECT * FROM app_settings WHERE id = 1 LIMIT 1")
    suspend fun getSettings(): AppSettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: AppSettingsEntity)

    @Query("DELETE FROM app_settings")
    suspend fun clear()
}

@Dao
interface FilterPresetDao {
    @Query("SELECT * FROM custom_filter_presets ORDER BY createdAtMs DESC")
    fun observeAll(): Flow<List<FilterPresetEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: FilterPresetEntity)

    @Query("UPDATE custom_filter_presets SET name = :name WHERE id = :id")
    suspend fun rename(id: String, name: String)

    @Query("DELETE FROM custom_filter_presets WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM custom_filter_presets")
    suspend fun clearAll()
}

@Dao
interface CameraPresetDao {
    @Query("SELECT * FROM camera_presets ORDER BY createdAtMs DESC")
    fun observeAll(): Flow<List<CameraPresetEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: CameraPresetEntity)

    @Query("UPDATE camera_presets SET name = :name WHERE id = :id")
    suspend fun rename(id: String, name: String)

    @Query("DELETE FROM camera_presets WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM camera_presets")
    suspend fun clearAll()
}

@Dao
interface FavoriteMediaDao {
    @Query("SELECT uriString FROM favorite_media")
    fun observeFavoriteUris(): Flow<List<String>>

    @Query("SELECT EXISTS(SELECT 1 FROM favorite_media WHERE uriString = :uri)")
    suspend fun isFavorite(uri: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addFavorite(entity: FavoriteMediaEntity)

    @Query("DELETE FROM favorite_media WHERE uriString = :uri")
    suspend fun removeFavorite(uri: String)
}
