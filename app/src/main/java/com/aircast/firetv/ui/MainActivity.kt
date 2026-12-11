package com.aircast.firetv.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.aircast.firetv.playback.CastSessionState
import com.aircast.firetv.playback.ExoPlayerController
import com.aircast.firetv.service.AirCastAppContainer
import com.aircast.firetv.service.CastForegroundService

class MainActivity : ComponentActivity() {

    private lateinit var exoPlayerController: ExoPlayerController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        AirCastAppContainer.ensureInitialized(this)
        CastForegroundService.start(this)

        exoPlayerController = ExoPlayerController(
            context = this,
            coordinator = AirCastAppContainer.coordinator,
            scope = lifecycleScope
        ).also { it.attach() }

        setContent {
            val sessionState by AirCastAppContainer.coordinator.sessionState.collectAsStateWithLifecycle()
            val config by AirCastAppContainer.settings.config.collectAsStateWithLifecycle()
            val runtimeStatus by AirCastAppContainer.runtimeStatus.collectAsStateWithLifecycle()
            var showSettings by remember { mutableStateOf(false) }

            when {
                sessionState !is CastSessionState.Idle -> {
                    PlayerScreen(
                        state = sessionState,
                        player = exoPlayerController.player,
                        mirrorPackets = AirCastAppContainer.coordinator.mirrorPackets,
                        initialMirrorConfigProvider = { AirCastAppContainer.coordinator.latestMirrorConfig },
                        onTogglePlayPause = { AirCastAppContainer.coordinator.togglePlayPause() },
                        onSeekRelative = { AirCastAppContainer.coordinator.seekRelative(it) },
                        onStop = { AirCastAppContainer.coordinator.stopSession() }
                    )
                }
                showSettings -> {
                    SettingsScreen(
                        config = config,
                        onSaveDeviceName = { AirCastAppContainer.settings.updateDeviceName(it) },
                        onToggleAirPlay = { AirCastAppContainer.settings.setAirPlayEnabled(it) },
                        onToggleAndroidCast = { AirCastAppContainer.settings.setAndroidCastEnabled(it) },
                        onBack = { showSettings = false }
                    )
                }
                else -> {
                    HomeScreen(
                        config = config,
                        status = runtimeStatus,
                        onOpenSettings = { showSettings = true }
                    )
                }
            }
        }
    }

    override fun onDestroy() {
        if (::exoPlayerController.isInitialized) {
            exoPlayerController.release()
        }
        super.onDestroy()
    }
}
