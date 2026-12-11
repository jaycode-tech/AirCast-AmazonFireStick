package com.aircast.firetv.playback

import android.content.Context
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class ExoPlayerController(
    context: Context,
    private val coordinator: PlaybackCoordinator,
    private val scope: CoroutineScope
) {
    val player: ExoPlayer = ExoPlayer.Builder(context).build()
    private var commandJob: Job? = null
    private var progressJob: Job? = null

    init {
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    coordinator.stopSession()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                Log.e("ExoPlayerController", "Playback failed: ${error.errorCodeName}", error)
                coordinator.stopSession()
            }
        })
    }

    fun attach() {
        commandJob?.cancel()
        commandJob = scope.launch(Dispatchers.Main) {
            coordinator.commands.collect { cmd ->
                when (cmd) {
                    is PlayerCommand.LoadAndPlay -> {
                        val builder = MediaItem.Builder().setUri(cmd.url)
                        if (cmd.url.contains(".m3u8", ignoreCase = true)) {
                            builder.setMimeType(MimeTypes.APPLICATION_M3U8)
                        }
                        player.setMediaItem(builder.build())
                        player.prepare()
                        if (cmd.startPositionSeconds > 0) {
                            player.seekTo((cmd.startPositionSeconds * 1000).toLong())
                        }
                        player.playWhenReady = true
                    }
                    PlayerCommand.Play -> player.play()
                    PlayerCommand.Pause -> player.pause()
                    is PlayerCommand.SeekSeconds -> {
                        player.seekTo((cmd.seconds * 1000).toLong().coerceAtLeast(0L))
                    }
                    is PlayerCommand.SetVolume -> {
                        player.volume = (cmd.volumePercent / 100f).coerceIn(0f, 1f)
                    }
                    PlayerCommand.Stop -> {
                        player.stop()
                        player.clearMediaItems()
                    }
                }
            }
        }

        progressJob?.cancel()
        progressJob = scope.launch(Dispatchers.Main) {
            while (isActive) {
                if (player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING) {
                    val pos = player.currentPosition.coerceAtLeast(0L) / 1000.0
                    val dur = player.duration.takeIf { it > 0 }?.div(1000.0) ?: 0.0
                    coordinator.reportProgress(pos, dur, player.isPlaying)
                }
                delay(500)
            }
        }
    }

    fun release() {
        commandJob?.cancel()
        progressJob?.cancel()
        player.release()
    }
}
