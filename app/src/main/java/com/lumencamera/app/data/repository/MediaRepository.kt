package com.lumencamera.app.data.repository

import android.content.Context
import android.net.Uri
import com.lumencamera.app.core.model.MediaItem
import com.lumencamera.app.core.model.MediaMetadata
import com.lumencamera.app.core.storage.ExifHelper
import com.lumencamera.app.core.storage.MediaStoreRepository
import com.lumencamera.app.data.db.FavoriteMediaEntity
import com.lumencamera.app.data.db.LumenDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

class MediaRepository(
    private val context: Context,
    private val mediaStore: MediaStoreRepository,
    private val db: LumenDatabase
) {
    val favoriteUrisFlow: Flow<Set<String>> = db.favoriteMediaDao().observeFavoriteUris().map { it.toSet() }

    suspend fun loadGalleryMedia(onlyLumenFolder: Boolean = false): List<MediaItem> {
        val favs = favoriteUrisFlow.first()
        val items = mediaStore.queryLumenMedia(favs, includeAllDeviceMedia = !onlyLumenFolder)
        return items
    }

    suspend fun getLatestMediaItem(): MediaItem? {
        val favs = favoriteUrisFlow.first()
        return mediaStore.queryLumenMedia(favs, includeAllDeviceMedia = true).firstOrNull()
    }

    suspend fun toggleFavorite(uriString: String): Boolean {
        val currentlyFav = db.favoriteMediaDao().isFavorite(uriString)
        return if (currentlyFav) {
            db.favoriteMediaDao().removeFavorite(uriString)
            false
        } else {
            db.favoriteMediaDao().addFavorite(FavoriteMediaEntity(uriString))
            true
        }
    }

    suspend fun deleteMedia(item: MediaItem): Result<Boolean> {
        val uri = Uri.parse(item.uriString)
        val res = mediaStore.deleteMedia(uri)
        if (res.getOrDefault(false)) {
            db.favoriteMediaDao().removeFavorite(item.uriString)
        }
        return res
    }

    fun readMetadata(item: MediaItem): MediaMetadata = ExifHelper.readMetadata(context, item)

    fun availableStorageBytes(): Long = mediaStore.getAvailableStorageBytes()
}
