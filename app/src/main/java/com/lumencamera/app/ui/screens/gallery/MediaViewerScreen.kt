package com.lumencamera.app.ui.screens.gallery

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem as Media3Item
import androidx.media3.common.PlaybackParameters
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.lumencamera.app.core.model.MediaItem
import com.lumencamera.app.core.model.MediaType
import com.lumencamera.app.ui.theme.LumenColors
import com.lumencamera.app.ui.theme.TabularReadoutStyle

@Composable
fun MediaViewerScreen(
    viewModel: GalleryViewModel,
    onBack: () -> Unit,
    onEditPhoto: (MediaItem) -> Unit
) {
    val ui by viewModel.uiState.collectAsState()
    val item = ui.selectedItem
    val meta = ui.selectedMetadata

    var showInfoSheet by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }
    var playbackSpeed by remember { mutableFloatStateOf(1f) }

    if (item == null) {
        Box(
            Modifier.fillMaxSize().background(LumenColors.Black),
            contentAlignment = Alignment.Center
        ) {
            Text("Item unavailable", color = LumenColors.TextSecondary)
        }
        return
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(LumenColors.Black)
    ) {
        if (item.type == MediaType.VIDEO) {
            VideoPlayerView(
                uri = Uri.parse(item.uriString),
                playbackSpeed = playbackSpeed,
                modifier = Modifier.fillMaxSize()
            )
            // Slow-motion / playback speed pill
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 78.dp)
                    .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(0.25f, 0.5f, 1.0f, 2.0f).forEach { spd ->
                    Text(
                        text = "${spd}×",
                        style = TabularReadoutStyle.copy(fontSize = 10.sp),
                        color = if (playbackSpeed == spd) LumenColors.Accent else LumenColors.TextSecondary,
                        modifier = Modifier
                            .clickable { playbackSpeed = spd }
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        } else {
            AsyncImage(
                model = Uri.parse(item.uriString),
                contentDescription = item.displayName,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, z, _ ->
                            val nextZ = (zoom * z).coerceIn(1f, 5f)
                            zoom = nextZ
                            if (nextZ > 1f) {
                                offsetX += pan.x
                                offsetY += pan.y
                            } else {
                                offsetX = 0f
                                offsetY = 0f
                            }
                        }
                    }
                    .graphicsLayer(
                        scaleX = zoom,
                        scaleY = zoom,
                        translationX = offsetX,
                        translationY = offsetY
                    )
            )
        }

        // Top Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .background(Color.Black.copy(alpha = 0.55f))
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = "Back",
                tint = LumenColors.White,
                modifier = Modifier.size(22.dp).clickable(onClick = onBack)
            )
            Text(
                text = item.displayName,
                style = TabularReadoutStyle.copy(fontSize = 11.sp),
                color = LumenColors.White,
                maxLines = 1
            )
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = "Metadata",
                tint = LumenColors.White,
                modifier = Modifier.size(22.dp).clickable { showInfoSheet = true }
            )
        }

        // Bottom Action Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .background(Color.Black.copy(alpha = 0.65f))
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.Share,
                contentDescription = "Share",
                tint = LumenColors.White,
                modifier = Modifier.size(22.dp).clickable { viewModel.shareItem(item) }
            )
            Icon(
                imageVector = if (item.isFavorite) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder,
                contentDescription = "Favorite",
                tint = if (item.isFavorite) LumenColors.Accent else LumenColors.White,
                modifier = Modifier.size(22.dp).clickable { viewModel.toggleFavorite(item) }
            )
            if (item.type == MediaType.PHOTO && !item.isRaw) {
                Icon(
                    imageVector = Icons.Outlined.Edit,
                    contentDescription = "Edit",
                    tint = LumenColors.White,
                    modifier = Modifier.size(22.dp).clickable { onEditPhoto(item) }
                )
            }
            Icon(
                imageVector = Icons.Outlined.Delete,
                contentDescription = "Delete",
                tint = LumenColors.RecordRed,
                modifier = Modifier.size(22.dp).clickable { showDeleteConfirm = true }
            )
        }
    }

    if (showInfoSheet && meta != null) {
        ModalBottomSheet(
            onDismissRequest = { showInfoSheet = false },
            containerColor = LumenColors.Charcoal
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("METADATA", style = TabularReadoutStyle.copy(fontSize = 13.sp), color = LumenColors.Accent)
                Spacer(Modifier.height(4.dp))
                MetaRow("File", meta.fileName)
                MetaRow("Type", meta.mimeType)
                MetaRow("Dimensions", listOfNotNull(meta.dimensions, meta.megapixels).joinToString(" · "))
                MetaRow("Size", meta.fileSize)
                MetaRow("Date", meta.dateTaken)
                meta.duration?.let { MetaRow("Duration", it) }
                meta.cameraMakeModel?.let { MetaRow("Camera", it) }
                meta.aperture?.let { MetaRow("Aperture", it) }
                meta.shutterSpeed?.let { MetaRow("Shutter", it) }
                meta.iso?.let { MetaRow("ISO", it) }
                meta.focalLength?.let { MetaRow("Focal Length", it) }
                meta.exposureBias?.let { MetaRow("Exposure Bias", it) }
                meta.whiteBalance?.let { MetaRow("White Balance", it) }
                meta.flash?.let { MetaRow("Flash", it) }
                meta.colorSpace?.let { MetaRow("Color Space", it) }
                meta.location?.let { MetaRow("Location", it) }
                meta.storagePath?.let { MetaRow("Folder", it) }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = LumenColors.Charcoal,
            title = { Text("Delete media?", color = LumenColors.White) },
            text = { Text("This will permanently remove ${item.displayName} from your device.", color = LumenColors.TextSecondary) },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    viewModel.deleteItem(item, onDeleted = onBack)
                }) { Text("DELETE", color = LumenColors.RecordRed) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("CANCEL", color = LumenColors.TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun MetaRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = TabularReadoutStyle.copy(fontSize = 11.sp), color = LumenColors.TextSecondary)
        Text(value, style = TabularReadoutStyle.copy(fontSize = 11.sp), color = LumenColors.White)
    }
}

@Composable
private fun VideoPlayerView(uri: Uri, playbackSpeed: Float, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val player = remember(uri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(Media3Item.fromUri(uri))
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(player, playbackSpeed) {
        player.playbackParameters = PlaybackParameters(playbackSpeed)
        onDispose { }
    }
    DisposableEffect(player) {
        onDispose { player.release() }
    }
    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                this.player = player
                useController = true
            }
        },
        modifier = modifier
    )
}
