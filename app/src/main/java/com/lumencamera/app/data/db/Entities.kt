package com.lumencamera.app.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "app_settings")
data class AppSettingsEntity(
    @PrimaryKey val id: Int = 1,
    val settingsJson: String,
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "custom_filter_presets")
data class FilterPresetEntity(
    @PrimaryKey val id: String,
    val name: String,
    val paramsJson: String,
    val createdAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "camera_presets")
data class CameraPresetEntity(
    @PrimaryKey val id: String,
    val name: String,
    val configJson: String,
    val createdAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "favorite_media")
data class FavoriteMediaEntity(
    @PrimaryKey val uriString: String,
    val addedAtMs: Long = System.currentTimeMillis()
)
