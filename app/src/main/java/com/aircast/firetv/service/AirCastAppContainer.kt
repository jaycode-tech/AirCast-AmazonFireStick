package com.aircast.firetv.service

import android.content.Context
import com.aircast.firetv.airplay.AirPlayManager
import com.aircast.firetv.playback.AirPlayAudioPlayer
import com.aircast.firetv.playback.PlaybackCoordinator
import com.aircast.firetv.settings.ReceiverSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ReceiverRuntimeStatus(
    val airPlayRunning: Boolean = false,
    val androidCastRunning: Boolean = false,
    val localIpAddress: String? = null
)

object AirCastAppContainer {
    @Volatile
    private var initialized = false

    lateinit var settings: ReceiverSettings
        private set

    lateinit var audioPlayer: AirPlayAudioPlayer
        private set

    lateinit var coordinator: PlaybackCoordinator
        private set

    var airPlayManager: AirPlayManager? = null
        internal set

    private val _runtimeStatus = MutableStateFlow(ReceiverRuntimeStatus())
    val runtimeStatus: StateFlow<ReceiverRuntimeStatus> = _runtimeStatus.asStateFlow()

    fun ensureInitialized(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val appCtx = context.applicationContext
            settings = ReceiverSettings(appCtx)
            audioPlayer = AirPlayAudioPlayer()
            coordinator = PlaybackCoordinator(
                audioPlayer = audioPlayer
            ) { pos, dur, isPlaying ->
                airPlayManager?.updatePlaybackState(pos, dur, isPlaying)
            }
            initialized = true
        }
    }

    fun updateStatus(status: ReceiverRuntimeStatus) {
        _runtimeStatus.value = status
    }
}
