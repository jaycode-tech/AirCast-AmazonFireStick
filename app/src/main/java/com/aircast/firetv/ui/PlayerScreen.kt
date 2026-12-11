package com.aircast.firetv.ui

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.aircast.firetv.playback.CastSessionState
import com.aircast.firetv.playback.MediaKind
import com.aircast.firetv.playback.MirrorVideoPacket
import kotlinx.coroutines.flow.Flow
import java.util.Locale

@Composable
fun PlayerScreen(
    state: CastSessionState,
    player: ExoPlayer,
    mirrorPackets: Flow<MirrorVideoPacket>,
    initialMirrorConfigProvider: () -> ByteArray?,
    onTogglePlayPause: () -> Unit,
    onSeekRelative: (Double) -> Unit,
    onStop: () -> Unit
) {
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focusRequester)
            .focusable()
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (event.nativeKeyEvent.keyCode) {
                    KeyEvent.KEYCODE_DPAD_CENTER,
                    KeyEvent.KEYCODE_ENTER,
                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                        onTogglePlayPause()
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT,
                    KeyEvent.KEYCODE_MEDIA_REWIND -> {
                        onSeekRelative(-10.0)
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT,
                    KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                        onSeekRelative(10.0)
                        true
                    }
                    KeyEvent.KEYCODE_BACK,
                    KeyEvent.KEYCODE_MEDIA_STOP -> {
                        onStop()
                        true
                    }
                    else -> false
                }
            }
    ) {
        when (state) {
            is CastSessionState.PlayingMedia -> {
                if (state.mediaKind == MediaKind.VIDEO) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                this.player = player
                                useController = true
                            }
                        },
                        update = { view ->
                            if (view.player !== player) {
                                view.player = player
                            }
                        }
                    )
                } else {
                    AudioPlaybackOverlay(state)
                }
            }
            is CastSessionState.ShowingPhoto -> {
                AsyncImage(
                    model = state.imageBytes ?: state.imageUrl,
                    contentDescription = "Casted Photo",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit
                )
            }
            is CastSessionState.Mirroring -> {
                MirrorSurfacePlayer(
                    width = state.width,
                    height = state.height,
                    mirrorPackets = mirrorPackets,
                    initialConfigProvider = initialMirrorConfigProvider
                )
            }
            CastSessionState.Idle -> Unit
        }
    }
}

@Composable
private fun AudioPlaybackOverlay(state: CastSessionState.PlayingMedia) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0F172A))
            .padding(48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = "Playing Audio via ${state.source.name.replace('_', ' ')}",
            color = Color(0xFF38BDF8),
            fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = state.url.substringAfterLast('/').substringBefore('?').ifBlank { "Audio Stream" },
            color = Color.White,
            fontSize = 30.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "${formatTime(state.positionSeconds)} / ${formatTime(state.durationSeconds)}" +
                if (state.isPlaying) "  •  Playing" else "  •  Paused",
            color = Color(0xFF94A3B8),
            fontSize = 18.sp
        )
        Spacer(modifier = Modifier.height(24.dp))
        Text(
            text = "Press OK to Play/Pause • Left/Right to Seek • Back to Stop",
            color = Color(0xFF64748B),
            fontSize = 14.sp
        )
    }
}

private fun formatTime(seconds: Double): String {
    val total = seconds.toLong().coerceAtLeast(0L)
    val mins = total / 60
    val secs = total % 60
    return String.format(Locale.US, "%02d:%02d", mins, secs)
}
