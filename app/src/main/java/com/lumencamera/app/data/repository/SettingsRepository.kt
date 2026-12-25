package com.lumencamera.app.data.repository

import com.lumencamera.app.core.model.AppSettings
import com.lumencamera.app.core.model.CameraPresetConfig
import com.lumencamera.app.core.model.ColorGradingParams
import com.lumencamera.app.core.model.FilterPreset
import com.lumencamera.app.data.db.AppSettingsEntity
import com.lumencamera.app.data.db.CameraPresetEntity
import com.lumencamera.app.data.db.FilterPresetEntity
import com.lumencamera.app.data.db.LumenDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

class SettingsRepository(private val db: LumenDatabase) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    val settingsFlow: Flow<AppSettings> = db.settingsDao().observeSettings().map { entity ->
        if (entity == null) {
            AppSettings()
        } else {
            runCatching { json.decodeFromString<AppSettings>(entity.settingsJson) }
                .getOrElse { AppSettings() }
        }
    }

    val customFilterPresetsFlow: Flow<List<FilterPreset>> = db.filterPresetDao().observeAll().map { rows ->
        rows.mapNotNull { row ->
            runCatching {
                val params = json.decodeFromString<ColorGradingParams>(row.paramsJson)
                FilterPreset(
                    id = row.id,
                    name = row.name,
                    params = params,
                    isBuiltIn = false
                )
            }.getOrNull()
        }
    }

    val cameraPresetsFlow: Flow<List<CameraPresetConfig>> = db.cameraPresetDao().observeAll().map { rows ->
        rows.mapNotNull { row ->
            runCatching {
                json.decodeFromString<CameraPresetConfig>(row.configJson).copy(
                    id = row.id,
                    name = row.name
                )
            }.getOrNull()
        }
    }

    suspend fun getSettings(): AppSettings {
        val entity = db.settingsDao().getSettings() ?: return AppSettings()
        return runCatching { json.decodeFromString<AppSettings>(entity.settingsJson) }
            .getOrElse { AppSettings() }
    }

    suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val updated = transform(getSettings())
        saveSettings(updated)
    }

    suspend fun saveSettings(settings: AppSettings) {
        db.settingsDao().upsert(
            AppSettingsEntity(
                id = 1,
                settingsJson = json.encodeToString(settings),
                updatedAtMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun restoreDefaults() {
        db.settingsDao().clear()
        saveSettings(AppSettings())
    }

    suspend fun saveCustomFilterPreset(name: String, params: ColorGradingParams): FilterPreset {
        val id = "custom_${UUID.randomUUID().toString().take(8)}"
        val preset = FilterPreset(id = id, name = name.trim().ifEmpty { "Custom Look" }, params = params, isBuiltIn = false)
        db.filterPresetDao().upsert(
            FilterPresetEntity(
                id = preset.id,
                name = preset.name,
                paramsJson = json.encodeToString(params)
            )
        )
        return preset
    }

    suspend fun renameCustomFilterPreset(id: String, newName: String) {
        db.filterPresetDao().rename(id, newName.trim().ifEmpty { "Custom Look" })
    }

    suspend fun deleteCustomFilterPreset(id: String) {
        db.filterPresetDao().deleteById(id)
    }

    suspend fun saveCameraPreset(config: CameraPresetConfig): CameraPresetConfig {
        val id = config.id.ifBlank { "preset_${UUID.randomUUID().toString().take(8)}" }
        val saved = config.copy(id = id, createdAtMs = System.currentTimeMillis())
        db.cameraPresetDao().upsert(
            CameraPresetEntity(
                id = saved.id,
                name = saved.name.trim().ifEmpty { "Preset" },
                configJson = json.encodeToString(saved),
                createdAtMs = saved.createdAtMs
            )
        )
        return saved
    }

    suspend fun renameCameraPreset(id: String, newName: String) {
        db.cameraPresetDao().rename(id, newName.trim().ifEmpty { "Preset" })
    }

    suspend fun deleteCameraPreset(id: String) {
        db.cameraPresetDao().deleteById(id)
    }
}
