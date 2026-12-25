package com.lumencamera.app.core.model

enum class MediaType {
    PHOTO, VIDEO
}

data class MediaItem(
    val id: Long,
    val uriString: String,
    val displayName: String,
    val mimeType: String,
    val type: MediaType,
    val dateTakenMs: Long,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val durationMs: Long = 0L,
    val relativePath: String = "",
    val isFavorite: Boolean = false
) {
    val isRaw: Boolean
        get() = mimeType.contains("dng", ignoreCase = true) ||
            displayName.endsWith(".dng", ignoreCase = true)
}

data class MediaMetadata(
    val fileName: String,
    val mimeType: String,
    val dimensions: String,
    val megapixels: String?,
    val fileSize: String,
    val dateTaken: String,
    val cameraMakeModel: String?,
    val aperture: String?,
    val shutterSpeed: String?,
    val iso: String?,
    val focalLength: String?,
    val exposureBias: String?,
    val whiteBalance: String?,
    val flash: String?,
    val location: String?,
    val duration: String? = null,
    val colorSpace: String? = null,
    val storagePath: String? = null
)
