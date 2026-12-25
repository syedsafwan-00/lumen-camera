package com.lumencamera.app.ui.screens.editor

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lumencamera.app.LumenCameraApp
import com.lumencamera.app.core.model.BuiltInFilters
import com.lumencamera.app.core.model.ColorGradingParams
import com.lumencamera.app.core.model.FilterPreset
import com.lumencamera.app.editor.CropAspect
import com.lumencamera.app.editor.PhotoEditorProcessor
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class EditorUiState(
    val sourceUri: Uri? = null,
    val originalBitmap: Bitmap? = null,
    val previewBitmap: Bitmap? = null,
    val selectedFilterId: String = BuiltInFilters.NATURAL.id,
    val grading: ColorGradingParams = ColorGradingParams(),
    val rotationDegrees: Int = 0,
    val flipHorizontal: Boolean = false,
    val cropAspect: CropAspect = CropAspect.FREE,
    val comparingOriginal: Boolean = false,
    val saving: Boolean = false,
    val message: String? = null
)

class EditorViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as LumenCameraApp
    private val mediaStore = app.mediaStoreRepository
    private val settingsRepo = app.settingsRepository

    private val _uiState = MutableStateFlow(EditorUiState())
    val uiState: StateFlow<EditorUiState> = _uiState.asStateFlow()

    val customFilters = settingsRepo.customFilterPresetsFlow
    private var previewJob: Job? = null

    fun loadImage(uriString: String) {
        val uri = Uri.parse(uriString)
        if (_uiState.value.sourceUri == uri && _uiState.value.originalBitmap != null) return
        viewModelScope.launch {
            val bmp = PhotoEditorProcessor.decodeBitmap(getApplication(), uri, maxDimension = 1600)
            if (bmp == null) {
                _uiState.update { it.copy(message = "Could not decode image") }
                return@launch
            }
            _uiState.update {
                EditorUiState(
                    sourceUri = uri,
                    originalBitmap = bmp,
                    previewBitmap = bmp
                )
            }
        }
    }

    fun selectFilter(preset: FilterPreset) {
        _uiState.update {
            it.copy(
                selectedFilterId = preset.id,
                grading = preset.params.copy(intensity = it.grading.intensity.coerceAtLeast(0.1f))
            )
        }
        scheduleRender()
    }

    fun updateGrading(params: ColorGradingParams) {
        _uiState.update { it.copy(grading = params) }
        scheduleRender()
    }

    fun rotate90() {
        _uiState.update { it.copy(rotationDegrees = (it.rotationDegrees + 90) % 360) }
        scheduleRender()
    }

    fun flipHorizontal() {
        _uiState.update { it.copy(flipHorizontal = !it.flipHorizontal) }
        scheduleRender()
    }

    fun setCropAspect(aspect: CropAspect) {
        _uiState.update { it.copy(cropAspect = aspect) }
        scheduleRender()
    }

    fun setComparingOriginal(comparing: Boolean) {
        _uiState.update { it.copy(comparingOriginal = comparing) }
    }

    fun resetAll() {
        _uiState.update {
            it.copy(
                selectedFilterId = BuiltInFilters.NATURAL.id,
                grading = ColorGradingParams(),
                rotationDegrees = 0,
                flipHorizontal = false,
                cropAspect = CropAspect.FREE,
                previewBitmap = it.originalBitmap
            )
        }
    }

    private fun scheduleRender() {
        previewJob?.cancel()
        previewJob = viewModelScope.launch {
            delay(45)
            val s = _uiState.value
            val src = s.originalBitmap ?: return@launch
            val rendered = PhotoEditorProcessor.applyEdits(
                source = src,
                grading = s.grading,
                rotationDegrees = s.rotationDegrees,
                flipHorizontal = s.flipHorizontal,
                cropAspect = s.cropAspect
            )
            _uiState.update { it.copy(previewBitmap = rendered) }
        }
    }

    fun saveCopy(onSaved: () -> Unit) {
        val s = _uiState.value
        val uri = s.sourceUri ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(saving = true) }
            val fullRes = PhotoEditorProcessor.decodeBitmap(getApplication(), uri, maxDimension = 4096)
                ?: s.originalBitmap
            if (fullRes == null) {
                _uiState.update { it.copy(saving = false, message = "Failed to load original") }
                return@launch
            }
            val finalBmp = PhotoEditorProcessor.applyEdits(
                source = fullRes,
                grading = s.grading,
                rotationDegrees = s.rotationDegrees,
                flipHorizontal = s.flipHorizontal,
                cropAspect = s.cropAspect
            )
            val settings = settingsRepo.getSettings()
            val res = mediaStore.saveBitmap(
                bitmap = finalBmp,
                subfolder = mediaStore.getRelativePathForSubfolder(settings.saveSubfolder),
                quality = settings.photoQuality.jpegQuality,
                prefix = "LUMEN_EDIT"
            )
            _uiState.update {
                it.copy(
                    saving = false,
                    message = if (res.isSuccess) "Saved edited copy" else "Save failed: ${res.exceptionOrNull()?.message}"
                )
            }
            if (res.isSuccess) onSaved()
        }
    }

    fun replaceOriginal(onSaved: () -> Unit) {
        val s = _uiState.value
        val uri = s.sourceUri ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(saving = true) }
            val fullRes = PhotoEditorProcessor.decodeBitmap(getApplication(), uri, maxDimension = 4096)
                ?: s.originalBitmap
            if (fullRes == null) {
                _uiState.update { it.copy(saving = false, message = "Failed to load original") }
                return@launch
            }
            val finalBmp = PhotoEditorProcessor.applyEdits(
                source = fullRes,
                grading = s.grading,
                rotationDegrees = s.rotationDegrees,
                flipHorizontal = s.flipHorizontal,
                cropAspect = s.cropAspect
            )
            val res = mediaStore.overwriteExistingImage(uri, finalBmp, quality = 95)
            _uiState.update {
                it.copy(
                    saving = false,
                    message = if (res.isSuccess) "Replaced original" else "Cannot overwrite (use Save Copy): ${res.exceptionOrNull()?.message}"
                )
            }
            if (res.isSuccess) onSaved()
        }
    }

    fun clearMessage() {
        _uiState.update { it.copy(message = null) }
    }
}
