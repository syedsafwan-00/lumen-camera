package com.lumencamera.app.ui.navigation

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.lumencamera.app.ui.screens.camera.CameraScreen
import com.lumencamera.app.ui.screens.camera.CameraViewModel
import com.lumencamera.app.ui.screens.editor.EditorScreen
import com.lumencamera.app.ui.screens.editor.EditorViewModel
import com.lumencamera.app.ui.screens.gallery.GalleryScreen
import com.lumencamera.app.ui.screens.gallery.GalleryViewModel
import com.lumencamera.app.ui.screens.gallery.MediaViewerScreen
import com.lumencamera.app.ui.screens.settings.SettingsScreen
import com.lumencamera.app.ui.screens.settings.SettingsViewModel

object Routes {
    const val CAMERA = "camera"
    const val GALLERY = "gallery"
    const val VIEWER = "viewer"
    const val EDITOR = "editor/{uri}"
    const val SETTINGS = "settings"

    fun editor(uriString: String): String = "editor/${Uri.encode(uriString)}"
}

@Composable
fun LumenNavHost(
    cameraViewModel: CameraViewModel,
    onRequestMicPermission: () -> Unit,
    onRequestLocationPermission: () -> Unit,
    onRequestMediaPermission: () -> Unit
) {
    val navController = rememberNavController()
    val galleryViewModel: GalleryViewModel = viewModel()
    val settingsViewModel: SettingsViewModel = viewModel()
    val editorViewModel: EditorViewModel = viewModel()

    NavHost(
        navController = navController,
        startDestination = Routes.CAMERA
    ) {
        composable(Routes.CAMERA) {
            CameraScreen(
                viewModel = cameraViewModel,
                onOpenGallery = {
                    onRequestMediaPermission()
                    galleryViewModel.refresh()
                    navController.navigate(Routes.GALLERY)
                },
                onOpenSettings = {
                    navController.navigate(Routes.SETTINGS)
                },
                onRequestMicPermission = onRequestMicPermission
            )
        }

        composable(Routes.GALLERY) {
            GalleryScreen(
                viewModel = galleryViewModel,
                onBack = { navController.popBackStack() },
                onOpenItem = { navController.navigate(Routes.VIEWER) }
            )
        }

        composable(Routes.VIEWER) {
            MediaViewerScreen(
                viewModel = galleryViewModel,
                onBack = { navController.popBackStack() },
                onEditPhoto = { item ->
                    navController.navigate(Routes.editor(item.uriString))
                }
            )
        }

        composable(
            route = Routes.EDITOR,
            arguments = listOf(navArgument("uri") { type = NavType.StringType })
        ) { backStackEntry ->
            val rawUri = backStackEntry.arguments?.getString("uri") ?: ""
            val decoded = Uri.decode(rawUri)
            EditorScreen(
                uriString = decoded,
                viewModel = editorViewModel,
                onBack = {
                    galleryViewModel.refresh()
                    navController.popBackStack()
                }
            )
        }

        composable(Routes.SETTINGS) {
            SettingsScreen(
                viewModel = settingsViewModel,
                onBack = { navController.popBackStack() },
                onApplyPreset = { preset -> cameraViewModel.applyCameraPreset(preset) },
                onSaveCurrentPreset = { name -> cameraViewModel.saveCurrentAsCameraPreset(name) },
                onRequestLocationPermission = onRequestLocationPermission
            )
        }
    }
}
