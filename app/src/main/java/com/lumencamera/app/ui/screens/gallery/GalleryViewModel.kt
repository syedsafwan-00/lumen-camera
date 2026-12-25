package com.lumencamera.app.ui.screens.gallery

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lumencamera.app.LumenCameraApp
import com.lumencamera.app.core.model.MediaItem
import com.lumencamera.app.core.model.MediaMetadata
import com.lumencamera.app.core.model.MediaType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class GalleryFilter(val label: String) {
    ALL("All"),
    PHOTOS("Photos"),
    VIDEOS("Videos"),
    FAVORITES("Favorites")
}

data class GalleryUiState(
    val items: List<MediaItem> = emptyList(),
    val filter: GalleryFilter = GalleryFilter.ALL,
    val loading: Boolean = false,
    val onlyLumenFolder: Boolean = false,
    val selectedItem: MediaItem? = null,
    val selectedMetadata: MediaMetadata? = null,
    val message: String? = null
) {
    val filteredItems: List<MediaItem>
        get() = when (filter) {
            GalleryFilter.ALL -> items
            GalleryFilter.PHOTOS -> items.filter { it.type == MediaType.PHOTO }
            GalleryFilter.VIDEOS -> items.filter { it.type == MediaType.VIDEO }
            GalleryFilter.FAVORITES -> items.filter { it.isFavorite }
        }
}

class GalleryViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as LumenCameraApp
    private val mediaRepo = app.mediaRepository

    private val _uiState = MutableStateFlow(GalleryUiState())
    val uiState: StateFlow<GalleryUiState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(loading = true) }
            val list = mediaRepo.loadGalleryMedia(onlyLumenFolder = _uiState.value.onlyLumenFolder)
            _uiState.update { st ->
                val updatedSelected = st.selectedItem?.let { sel ->
                    list.firstOrNull { it.uriString == sel.uriString }
                }
                st.copy(items = list, loading = false, selectedItem = updatedSelected)
            }
        }
    }

    fun setFilter(filter: GalleryFilter) {
        _uiState.update { it.copy(filter = filter) }
    }

    fun toggleFolderScope() {
        _uiState.update { it.copy(onlyLumenFolder = !it.onlyLumenFolder) }
        refresh()
    }

    fun selectItem(item: MediaItem) {
        val meta = mediaRepo.readMetadata(item)
        _uiState.update { it.copy(selectedItem = item, selectedMetadata = meta) }
    }

    fun toggleFavorite(item: MediaItem) {
        viewModelScope.launch {
            val isFav = mediaRepo.toggleFavorite(item.uriString)
            _uiState.update { st ->
                val updated = st.items.map {
                    if (it.uriString == item.uriString) it.copy(isFavorite = isFav) else it
                }
                val sel = if (st.selectedItem?.uriString == item.uriString) {
                    st.selectedItem.copy(isFavorite = isFav)
                } else st.selectedItem
                st.copy(items = updated, selectedItem = sel)
            }
        }
    }

    fun deleteItem(item: MediaItem, onDeleted: () -> Unit = {}) {
        viewModelScope.launch {
            mediaRepo.deleteMedia(item)
                .onSuccess {
                    _uiState.update { it.copy(selectedItem = null, message = "Deleted") }
                    refresh()
                    onDeleted()
                }
                .onFailure { err ->
                    _uiState.update { it.copy(message = "Delete failed: ${err.message}") }
                }
        }
    }

    fun shareItem(item: MediaItem) {
        runCatching {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = item.mimeType
                putExtra(Intent.EXTRA_STREAM, Uri.parse(item.uriString))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(intent, "Share ${item.displayName}").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            getApplication<Application>().startActivity(chooser)
        }.onFailure { err ->
            _uiState.update { it.copy(message = "Share failed: ${err.message}") }
        }
    }

    fun clearMessage() {
        _uiState.update { it.copy(message = null) }
    }
}
