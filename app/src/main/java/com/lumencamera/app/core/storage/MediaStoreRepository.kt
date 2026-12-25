package com.lumencamera.app.core.storage

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import com.lumencamera.app.core.model.MediaItem
import com.lumencamera.app.core.model.MediaType
import com.lumencamera.app.core.util.Formatters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.OutputStream

class MediaStoreRepository(private val context: Context) {

    private val resolver: ContentResolver get() = context.contentResolver

    fun getAvailableStorageBytes(): Long {
        return runCatching {
            val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM)
            val target = if (dir.exists()) dir else context.filesDir
            val stat = StatFs(target.absolutePath)
            stat.availableBlocksLong * stat.blockSizeLong
        }.getOrDefault(-1L)
    }

    fun hasSufficientStorage(minBytes: Long = 100L * 1024L * 1024L): Boolean {
        val avail = getAvailableStorageBytes()
        return avail < 0L || avail >= minBytes
    }

    suspend fun saveBitmap(
        bitmap: Bitmap,
        subfolder: String = "DCIM/LumenCamera",
        format: Bitmap.CompressFormat = Bitmap.CompressFormat.JPEG,
        quality: Int = 95,
        extension: String = "jpg",
        mimeType: String = "image/jpeg",
        prefix: String = "LUMEN",
        exifSourceFile: File? = null
    ): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val fileName = "${prefix}_${Formatters.fileTimestampSuffix()}.$extension"
            val tmpFile = File(context.cacheDir, "tmp_$fileName")
            tmpFile.outputStream().use { out ->
                if (!bitmap.compress(format, quality.coerceIn(1, 100), out)) {
                    error("Failed to compress bitmap")
                }
            }
            if (exifSourceFile != null && exifSourceFile.exists() && extension.equals("jpg", true)) {
                ExifHelper.copyExif(exifSourceFile.absolutePath, tmpFile.absolutePath)
            }
            val uri = insertMediaFile(
                sourceFile = tmpFile,
                displayName = fileName,
                mimeType = mimeType,
                isVideo = false,
                relativePath = subfolder
            ).getOrThrow()
            tmpFile.delete()
            uri
        }
    }

    suspend fun insertMediaFile(
        sourceFile: File,
        displayName: String,
        mimeType: String,
        isVideo: Boolean,
        relativePath: String = "DCIM/LumenCamera"
    ): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanPath = relativePath.trim('/').ifEmpty { "DCIM/LumenCamera" }
            val collection = if (isVideo) {
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            }

            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, cleanPath)
                put(MediaStore.MediaColumns.DATE_ADDED, System.currentTimeMillis() / 1000L)
                put(MediaStore.MediaColumns.DATE_TAKEN, System.currentTimeMillis())
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }

            val uri = resolver.insert(collection, values)
                ?: error("MediaStore failed to allocate URI for $displayName")

            try {
                resolver.openOutputStream(uri)?.use { out: OutputStream ->
                    FileInputStream(sourceFile).use { input ->
                        input.copyTo(out, bufferSize = 64 * 1024)
                    }
                } ?: error("Unable to open output stream for $uri")

                val done = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                resolver.update(uri, done, null, null)
                uri
            } catch (t: Throwable) {
                runCatching { resolver.delete(uri, null, null) }
                throw t
            }
        }
    }

    suspend fun saveRawDngBytes(
        writer: (OutputStream) -> Unit,
        subfolder: String = "DCIM/LumenCamera",
        prefix: String = "LUMEN_RAW"
    ): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val displayName = "${prefix}_${Formatters.fileTimestampSuffix()}.dng"
            val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, "image/x-adobe-dng")
                put(MediaStore.MediaColumns.RELATIVE_PATH, subfolder.trim('/'))
                put(MediaStore.MediaColumns.DATE_TAKEN, System.currentTimeMillis())
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(collection, values)
                ?: error("Unable to allocate MediaStore URI for DNG")
            try {
                resolver.openOutputStream(uri)?.use(writer)
                    ?: error("Unable to open output stream for DNG")
                resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
                uri
            } catch (t: Throwable) {
                runCatching { resolver.delete(uri, null, null) }
                throw t
            }
        }
    }

    suspend fun overwriteExistingImage(uri: Uri, bitmap: Bitmap, quality: Int = 95): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                resolver.openOutputStream(uri, "wt")?.use { out ->
                    if (!bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)) {
                        error("Failed to overwrite image")
                    }
                } ?: error("Cannot open output stream for overwrite (requires ownership or user consent)")
            }
        }

    suspend fun deleteMedia(uri: Uri): Result<Boolean> = withContext(Dispatchers.IO) {
        runCatching {
            val rows = resolver.delete(uri, null, null)
            rows > 0
        }
    }

    suspend fun queryLumenMedia(favoriteUris: Set<String>, includeAllDeviceMedia: Boolean = true): List<MediaItem> =
        withContext(Dispatchers.IO) {
            val result = mutableListOf<MediaItem>()

            // Images
            val imageCols = arrayOf(
                MediaStore.Images.Media._ID,
                MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.MIME_TYPE,
                MediaStore.Images.Media.DATE_TAKEN,
                MediaStore.Images.Media.DATE_ADDED,
                MediaStore.Images.Media.SIZE,
                MediaStore.Images.Media.WIDTH,
                MediaStore.Images.Media.HEIGHT,
                MediaStore.Images.Media.RELATIVE_PATH
            )
            val imageSelection = if (includeAllDeviceMedia) null else "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?"
            val imageArgs = if (includeAllDeviceMedia) null else arrayOf("%LumenCamera%")

            runCatching {
                resolver.query(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    imageCols,
                    imageSelection,
                    imageArgs,
                    "${MediaStore.Images.Media.DATE_ADDED} DESC"
                )?.use { c ->
                    val idIdx = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                    val nameIdx = c.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                    val mimeIdx = c.getColumnIndexOrThrow(MediaStore.Images.Media.MIME_TYPE)
                    val takenIdx = c.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_TAKEN)
                    val addedIdx = c.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
                    val sizeIdx = c.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
                    val wIdx = c.getColumnIndexOrThrow(MediaStore.Images.Media.WIDTH)
                    val hIdx = c.getColumnIndexOrThrow(MediaStore.Images.Media.HEIGHT)
                    val pathIdx = c.getColumnIndexOrThrow(MediaStore.Images.Media.RELATIVE_PATH)
                    var count = 0
                    while (c.moveToNext() && count < 300) {
                        val id = c.getLong(idIdx)
                        val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                        val uriStr = uri.toString()
                        val taken = c.getLong(takenIdx).takeIf { it > 0 } ?: (c.getLong(addedIdx) * 1000L)
                        result.add(
                            MediaItem(
                                id = id,
                                uriString = uriStr,
                                displayName = c.getString(nameIdx) ?: "IMG_$id.jpg",
                                mimeType = c.getString(mimeIdx) ?: "image/jpeg",
                                type = MediaType.PHOTO,
                                dateTakenMs = taken,
                                sizeBytes = c.getLong(sizeIdx),
                                width = c.getInt(wIdx),
                                height = c.getInt(hIdx),
                                relativePath = c.getString(pathIdx) ?: "",
                                isFavorite = uriStr in favoriteUris
                            )
                        )
                        count++
                    }
                }
            }

            // Videos
            val videoCols = arrayOf(
                MediaStore.Video.Media._ID,
                MediaStore.Video.Media.DISPLAY_NAME,
                MediaStore.Video.Media.MIME_TYPE,
                MediaStore.Video.Media.DATE_TAKEN,
                MediaStore.Video.Media.DATE_ADDED,
                MediaStore.Video.Media.SIZE,
                MediaStore.Video.Media.WIDTH,
                MediaStore.Video.Media.HEIGHT,
                MediaStore.Video.Media.DURATION,
                MediaStore.Video.Media.RELATIVE_PATH
            )
            val videoSelection = if (includeAllDeviceMedia) null else "${MediaStore.Video.Media.RELATIVE_PATH} LIKE ?"
            val videoArgs = if (includeAllDeviceMedia) null else arrayOf("%LumenCamera%")

            runCatching {
                resolver.query(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    videoCols,
                    videoSelection,
                    videoArgs,
                    "${MediaStore.Video.Media.DATE_ADDED} DESC"
                )?.use { c ->
                    val idIdx = c.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                    val nameIdx = c.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                    val mimeIdx = c.getColumnIndexOrThrow(MediaStore.Video.Media.MIME_TYPE)
                    val takenIdx = c.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_TAKEN)
                    val addedIdx = c.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
                    val sizeIdx = c.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                    val wIdx = c.getColumnIndexOrThrow(MediaStore.Video.Media.WIDTH)
                    val hIdx = c.getColumnIndexOrThrow(MediaStore.Video.Media.HEIGHT)
                    val durIdx = c.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                    val pathIdx = c.getColumnIndexOrThrow(MediaStore.Video.Media.RELATIVE_PATH)
                    var count = 0
                    while (c.moveToNext() && count < 150) {
                        val id = c.getLong(idIdx)
                        val uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
                        val uriStr = uri.toString()
                        val taken = c.getLong(takenIdx).takeIf { it > 0 } ?: (c.getLong(addedIdx) * 1000L)
                        result.add(
                            MediaItem(
                                id = id,
                                uriString = uriStr,
                                displayName = c.getString(nameIdx) ?: "VID_$id.mp4",
                                mimeType = c.getString(mimeIdx) ?: "video/mp4",
                                type = MediaType.VIDEO,
                                dateTakenMs = taken,
                                sizeBytes = c.getLong(sizeIdx),
                                width = c.getInt(wIdx),
                                height = c.getInt(hIdx),
                                durationMs = c.getLong(durIdx),
                                relativePath = c.getString(pathIdx) ?: "",
                                isFavorite = uriStr in favoriteUris
                            )
                        )
                        count++
                    }
                }
            }

            result.sortedByDescending { it.dateTakenMs }
        }

    fun getRelativePathForSubfolder(subfolder: String): String {
        val cleaned = subfolder.trim('/')
        return if (cleaned.startsWith("DCIM") || cleaned.startsWith("Pictures") || cleaned.startsWith("Movies")) {
            cleaned
        } else {
            "DCIM/$cleaned"
        }
    }

    fun isApi34OrHigher(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
}
