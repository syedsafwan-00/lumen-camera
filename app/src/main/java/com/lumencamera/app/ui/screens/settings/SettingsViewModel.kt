package com.lumencamera.app.ui.screens.settings

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lumencamera.app.LumenCameraApp
import com.lumencamera.app.core.model.AppSettings
import com.lumencamera.app.core.model.AudioInputInfo
import com.lumencamera.app.core.model.CameraCapabilities
import com.lumencamera.app.core.model.CameraPresetConfig
import com.lumencamera.app.core.model.FilterPreset
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as LumenCameraApp
    private val settingsRepo = app.settingsRepository
    private val engine = app.cameraEngine

    val settings: StateFlow<AppSettings> = settingsRepo.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    val cameraPresets: StateFlow<List<CameraPresetConfig>> = settingsRepo.cameraPresetsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val customFilters: StateFlow<List<FilterPreset>> = settingsRepo.customFilterPresetsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val allCapabilities: StateFlow<List<CameraCapabilities>> = engine.allCapabilities
    val audioInputs: List<AudioInputInfo> = engine.capabilityEngine.detectAudioInputs()

    fun update(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch { settingsRepo.updateSettings(transform) }
    }

    fun restoreDefaults() {
        viewModelScope.launch { settingsRepo.restoreDefaults() }
    }

    fun renameCameraPreset(id: String, name: String) {
        viewModelScope.launch { settingsRepo.renameCameraPreset(id, name) }
    }

    fun deleteCameraPreset(id: String) {
        viewModelScope.launch { settingsRepo.deleteCameraPreset(id) }
    }

    fun renameCustomFilter(id: String, name: String) {
        viewModelScope.launch { settingsRepo.renameCustomFilterPreset(id, name) }
    }

    fun deleteCustomFilter(id: String) {
        viewModelScope.launch { settingsRepo.deleteCustomFilterPreset(id) }
    }
}
