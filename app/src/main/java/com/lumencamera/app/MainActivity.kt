package com.lumencamera.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.lumencamera.app.core.model.CameraMode
import com.lumencamera.app.ui.components.PermissionScreen
import com.lumencamera.app.ui.navigation.LumenNavHost
import com.lumencamera.app.ui.screens.camera.CameraViewModel
import com.lumencamera.app.ui.theme.LumenCameraTheme

class MainActivity : ComponentActivity() {

    private val cameraViewModel: CameraViewModel by viewModels()

    private var hasCameraPermission by mutableStateOf(false)
    private var permanentlyDenied by mutableStateOf(false)

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        permanentlyDenied = !granted && !shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)
        if (granted) {
            cameraViewModel.rebindIfReady()
        }
    }

    private val optionalPermissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        cameraViewModel.refreshLatestMedia()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        // Immersive clean dark chrome
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.statusBars())
        }

        // Launch straight into video if invoked via VIDEO_CAMERA intent
        if (intent?.action == MediaStore.INTENT_ACTION_VIDEO_CAMERA) {
            cameraViewModel.selectMode(CameraMode.VIDEO)
        }

        hasCameraPermission = isGranted(Manifest.permission.CAMERA)
        if (!hasCameraPermission) {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }

        setContent {
            LumenCameraTheme {
                if (hasCameraPermission) {
                    LumenNavHost(
                        cameraViewModel = cameraViewModel,
                        onRequestMicPermission = {
                            if (!isGranted(Manifest.permission.RECORD_AUDIO)) {
                                optionalPermissionsLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                            }
                        },
                        onRequestLocationPermission = {
                            if (!isGranted(Manifest.permission.ACCESS_FINE_LOCATION)) {
                                optionalPermissionsLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION
                                    )
                                )
                            }
                        },
                        onRequestMediaPermission = {
                            val perms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                arrayOf(
                                    Manifest.permission.READ_MEDIA_IMAGES,
                                    Manifest.permission.READ_MEDIA_VIDEO
                                )
                            } else {
                                arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
                            }
                            val missing = perms.filterNot { isGranted(it) }
                            if (missing.isNotEmpty()) {
                                optionalPermissionsLauncher.launch(missing.toTypedArray())
                            }
                        }
                    )
                } else {
                    PermissionScreen(
                        permanentlyDenied = permanentlyDenied,
                        onRequestPermission = {
                            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        },
                        onOpenSettings = {
                            val i = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                data = Uri.fromParts("package", packageName, null)
                            }
                            startActivity(i)
                        }
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        hasCameraPermission = isGranted(Manifest.permission.CAMERA)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val useVolShutter = cameraViewModel.settings.value.volumeButtonShutter
        if (hasCameraPermission && useVolShutter &&
            (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)
        ) {
            if (event?.repeatCount == 0) {
                cameraViewModel.onShutterPressed()
            }
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun isGranted(perm: String): Boolean =
        ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED
}
