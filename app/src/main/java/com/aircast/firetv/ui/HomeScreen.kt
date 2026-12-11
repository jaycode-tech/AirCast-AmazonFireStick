package com.aircast.firetv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import com.aircast.firetv.service.ReceiverRuntimeStatus
import com.aircast.firetv.settings.ReceiverConfig

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun HomeScreen(
    config: ReceiverConfig,
    status: ReceiverRuntimeStatus,
    onOpenSettings: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.linearGradient(
                    colors = listOf(Color(0xFF0B1120), Color(0xFF172554), Color(0xFF0F172A))
                )
            )
            .padding(horizontal = 56.dp, vertical = 40.dp)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "AirCast for Fire TV",
                        color = Color(0xFF38BDF8),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = config.deviceName,
                        color = Color.White,
                        fontSize = 38.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "IP Address: ${status.localIpAddress ?: "Connecting to Wi-Fi..."}",
                        color = Color(0xFF94A3B8),
                        fontSize = 16.sp
                    )
                }

                Button(
                    onClick = onOpenSettings,
                    colors = ButtonDefaults.colors(
                        containerColor = Color(0xFF1E293B),
                        contentColor = Color.White,
                        focusedContainerColor = Color(0xFF38BDF8),
                        focusedContentColor = Color(0xFF0F172A)
                    )
                ) {
                    Text(
                        text = "Settings",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(44.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                ProtocolStatusCard(
                    modifier = Modifier.weight(1f),
                    title = "Apple AirPlay",
                    isActive = status.airPlayRunning && config.airPlayEnabled,
                    subtitle = if (config.airPlayEnabled) {
                        "Open Control Center or any media app on iPhone, iPad, or Mac, tap AirPlay, and select \"${config.deviceName}\"."
                    } else {
                        "Disabled in Settings"
                    }
                )

                ProtocolStatusCard(
                    modifier = Modifier.weight(1f),
                    title = "Android Cast (DLNA / DIAL)",
                    isActive = status.androidCastRunning && config.androidCastEnabled,
                    subtitle = if (config.androidCastEnabled) {
                        "Open VLC, BubbleUPnP, Web Video Caster, or a DLNA-compatible Android app and cast to \"${config.deviceName}\"."
                    } else {
                        "Disabled in Settings"
                    }
                )
            }

            Spacer(modifier = Modifier.weight(1f))

            Text(
                text = "Ensure your phone or computer is on the same Wi-Fi network as this Fire TV Stick.",
                color = Color(0xFF94A3B8),
                fontSize = 15.sp
            )
        }
    }
}

@Composable
private fun ProtocolStatusCard(
    modifier: Modifier = Modifier,
    title: String,
    isActive: Boolean,
    subtitle: String
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF1E293B).copy(alpha = 0.78f))
            .border(1.dp, Color(0xFF334155), RoundedCornerShape(16.dp))
            .padding(24.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(if (isActive) Color(0xFF22C55E) else Color(0xFF64748B))
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = title,
                color = Color.White,
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = if (isActive) "Ready to receive" else "Inactive",
            color = if (isActive) Color(0xFF4ADE80) else Color(0xFF94A3B8),
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = subtitle,
            color = Color(0xFFCBD5E1),
            fontSize = 15.sp,
            lineHeight = 22.sp
        )
    }
}
