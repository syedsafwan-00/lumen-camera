package com.lumencamera.app

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.VideoFrameDecoder
import com.lumencamera.app.camera.capability.CameraCapabilityEngine
import com.lumencamera.app.camera.engine.LumenCameraEngine
import com.lumencamera.app.core.storage.MediaStoreRepository
import com.lumencamera.app.data.db.LumenDatabase
import com.lumencamera.app.data.repository.MediaRepository
import com.lumencamera.app.data.repository.SettingsRepository

class LumenCameraApp : Application(), ImageLoaderFactory {

    lateinit var database: LumenDatabase
        private set
    lateinit var mediaStoreRepository: MediaStoreRepository
        private set
    lateinit var settingsRepository: SettingsRepository
        private set
    lateinit var mediaRepository: MediaRepository
        private set
    lateinit var cameraEngine: LumenCameraEngine
        private set

    override fun onCreate() {
        super.onCreate()
        database = LumenDatabase.getInstance(this)
        mediaStoreRepository = MediaStoreRepository(this)
        settingsRepository = SettingsRepository(database)
        mediaRepository = MediaRepository(this, mediaStoreRepository, database)
        val capabilityEngine = CameraCapabilityEngine(this)
        cameraEngine = LumenCameraEngine(this, capabilityEngine)
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .components {
                add(VideoFrameDecoder.Factory())
            }
            .crossfade(true)
            .build()
    }

    override fun onTerminate() {
        cameraEngine.release()
        super.onTerminate()
    }
}
