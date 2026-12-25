package com.lumencamera.app.ui.screens.gallery

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.lumencamera.app.core.model.MediaItem
import com.lumencamera.app.core.model.MediaType
import com.lumencamera.app.core.util.Formatters
import com.lumencamera.app.ui.theme.LumenColors
import com.lumencamera.app.ui.theme.TabularReadoutStyle

@Composable
fun GalleryScreen(
    viewModel: GalleryViewModel,
    onBack: () -> Unit,
    onOpenItem: (MediaItem) -> Unit
) {
    val ui by viewModel.uiState.collectAsState()
    val context = LocalContext.current

    LaunchedEffect(Unit) { viewModel.refresh() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(LumenColors.Black)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Minimal header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "Back",
                    tint = LumenColors.White,
                    modifier = Modifier.size(22.dp).clickable(onClick = onBack)
                )
                Text(
                    text = "GALLERY",
                    style = TabularReadoutStyle.copy(fontSize = 14.sp, letterSpacing = 1.4.sp),
                    color = LumenColors.White
                )
            }
            Text(
                text = if (ui.onlyLumenFolder) "LUMEN ONLY" else "ALL MEDIA",
                style = TabularReadoutStyle.copy(fontSize = 10.sp),
                color = if (ui.onlyLumenFolder) LumenColors.Accent else LumenColors.TextSecondary,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .border(0.5.dp, LumenColors.Hairline, RoundedCornerShape(4.dp))
                    .clickable { viewModel.toggleFolderScope() }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }

        // Filter tabs
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GalleryFilter.entries.forEach { f ->
                val active = ui.filter == f
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (active) LumenColors.Accent else LumenColors.Charcoal)
                        .clickable { viewModel.setFilter(f) }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = f.label.uppercase(),
                        style = TabularReadoutStyle.copy(fontSize = 10.sp),
                        color = if (active) LumenColors.Black else LumenColors.TextSecondary
                    )
                }
            }
        }

        val items = ui.filteredItems
        when {
            ui.loading && items.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = LumenColors.Accent, strokeWidth = 2.dp)
                }
            }
            items.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "No media found",
                        style = TabularReadoutStyle.copy(fontSize = 12.sp),
                        color = LumenColors.TextMuted
                    )
                }
            }
            else -> {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(2.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(items, key = { it.uriString }) { item ->
                        Box(
                            modifier = Modifier
                                .aspectRatio(1f)
                                .background(LumenColors.Charcoal)
                                .clickable {
                                    viewModel.selectItem(item)
                                    onOpenItem(item)
                                }
                        ) {
                            AsyncImage(
                                model = ImageRequest.Builder(context)
                                    .data(Uri.parse(item.uriString))
                                    .crossfade(true)
                                    .build(),
                                contentDescription = item.displayName,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            if (item.type == MediaType.VIDEO) {
                                Icon(
                                    imageVector = Icons.Outlined.PlayCircleOutline,
                                    contentDescription = "Video",
                                    tint = Color.White.copy(alpha = 0.9f),
                                    modifier = Modifier
                                        .align(Alignment.Center)
                                        .size(28.dp)
                                )
                                Text(
                                    text = Formatters.formatDuration(item.durationMs),
                                    style = TabularReadoutStyle.copy(fontSize = 9.sp),
                                    color = Color.White,
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(4.dp)
                                        .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(2.dp))
                                        .padding(horizontal = 4.dp, vertical = 1.dp)
                                )
                            } else if (item.isRaw) {
                                Text(
                                    text = "RAW",
                                    style = TabularReadoutStyle.copy(fontSize = 8.sp),
                                    color = LumenColors.Black,
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(4.dp)
                                        .background(LumenColors.Accent, RoundedCornerShape(2.dp))
                                        .padding(horizontal = 4.dp, vertical = 1.dp)
                                )
                            }
                            if (item.isFavorite) {
                                Icon(
                                    imageVector = Icons.Outlined.Favorite,
                                    contentDescription = "Favorite",
                                    tint = LumenColors.Accent,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(4.dp)
                                        .size(14.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
