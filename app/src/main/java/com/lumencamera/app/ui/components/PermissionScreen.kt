package com.lumencamera.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.lumencamera.app.ui.theme.LumenColors
import com.lumencamera.app.ui.theme.TabularReadoutStyle

@Composable
fun PermissionScreen(
    permanentlyDenied: Boolean,
    onRequestPermission: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(LumenColors.Black)
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.PhotoCamera,
                contentDescription = null,
                tint = LumenColors.Accent,
                modifier = Modifier.size(44.dp)
            )
            Text(
                text = "LUMEN CAMERA",
                style = MaterialTheme.typography.headlineSmall,
                color = LumenColors.White
            )
            Text(
                text = if (permanentlyDenied) {
                    "Camera access is disabled in system settings. Enable Camera permission to use the viewfinder. Photos stay 100% on-device with no internet permission."
                } else {
                    "Camera permission is required for live capture. Microphone and Location are optional and only requested when needed. Zero ads, zero uploads, zero internet access."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = LumenColors.TextSecondary,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(LumenColors.Accent)
                    .clickable {
                        if (permanentlyDenied) onOpenSettings() else onRequestPermission()
                    }
                    .padding(horizontal = 24.dp, vertical = 12.dp)
            ) {
                Text(
                    text = if (permanentlyDenied) "OPEN SETTINGS" else "GRANT CAMERA ACCESS",
                    style = TabularReadoutStyle,
                    color = LumenColors.Black
                )
            }
            Box(
                modifier = Modifier
                    .border(0.5.dp, LumenColors.Hairline, RoundedCornerShape(4.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(
                    text = "ON-DEVICE ONLY · NO NETWORK PERMISSION",
                    style = TabularReadoutStyle,
                    color = LumenColors.TextMuted
                )
            }
        }
    }
}
