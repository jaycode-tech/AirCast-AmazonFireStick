package com.aircast.firetv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import com.aircast.firetv.settings.ReceiverConfig

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun SettingsScreen(
    config: ReceiverConfig,
    onSaveDeviceName: (String) -> Unit,
    onToggleAirPlay: (Boolean) -> Unit,
    onToggleAndroidCast: (Boolean) -> Unit,
    onBack: () -> Unit
) {
    var nameInput by remember(config.deviceName) { mutableStateOf(config.deviceName) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0F172A))
            .padding(horizontal = 56.dp, vertical = 40.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Receiver Settings",
                color = Color.White,
                fontSize = 32.sp,
                fontWeight = FontWeight.Bold
            )

            Button(
                onClick = onBack,
                colors = ButtonDefaults.colors(
                    containerColor = Color(0xFF1E293B),
                    contentColor = Color.White,
                    focusedContainerColor = Color(0xFF38BDF8),
                    focusedContentColor = Color(0xFF0F172A)
                )
            ) {
                Text("Back")
            }
        }

        Spacer(modifier = Modifier.height(32.dp))

        Text(
            text = "Device Name (shown on iPhone & Android)",
            color = Color(0xFFCBD5E1),
            fontSize = 16.sp
        )
        Spacer(modifier = Modifier.height(8.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = nameInput,
                onValueChange = { nameInput = it },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = Color(0xFF38BDF8),
                    unfocusedBorderColor = Color(0xFF475569)
                ),
                modifier = Modifier.width(360.dp)
            )
            Spacer(modifier = Modifier.width(16.dp))
            Button(
                onClick = { onSaveDeviceName(nameInput) },
                colors = ButtonDefaults.colors(
                    containerColor = Color(0xFF0284C7),
                    contentColor = Color.White,
                    focusedContainerColor = Color(0xFF38BDF8),
                    focusedContentColor = Color(0xFF0F172A)
                )
            ) {
                Text("Save Name")
            }
        }

        Spacer(modifier = Modifier.height(32.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            Button(
                onClick = { onToggleAirPlay(!config.airPlayEnabled) },
                colors = ButtonDefaults.colors(
                    containerColor = Color(0xFF1E293B),
                    contentColor = Color.White,
                    focusedContainerColor = Color(0xFF38BDF8),
                    focusedContentColor = Color(0xFF0F172A)
                )
            ) {
                Text(
                    text = "Apple AirPlay: ${if (config.airPlayEnabled) "Enabled" else "Disabled"}",
                    modifier = Modifier.padding(8.dp)
                )
            }

            Button(
                onClick = { onToggleAndroidCast(!config.androidCastEnabled) },
                colors = ButtonDefaults.colors(
                    containerColor = Color(0xFF1E293B),
                    contentColor = Color.White,
                    focusedContainerColor = Color(0xFF38BDF8),
                    focusedContentColor = Color(0xFF0F172A)
                )
            ) {
                Text(
                    text = "Android Cast (DLNA/DIAL): ${if (config.androidCastEnabled) "Enabled" else "Disabled"}",
                    modifier = Modifier.padding(8.dp)
                )
            }
        }
    }
}
