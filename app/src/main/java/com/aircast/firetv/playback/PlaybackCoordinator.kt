package com.aircast.firetv.playback

import com.aircast.firetv.airplay.AirPlayCallback
import com.aircast.firetv.androidcast.DlnaPlaybackListener
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow

enum class CastSource {
    AIRPLAY,
    ANDROID_DLNA
}

enum class MediaKind {
    VIDEO,
    AUDIO
}

sealed interface CastSessionState {
    data object Idle : CastSessionState

    data class PlayingMedia(
        val source: CastSource,
        val url: String,
        val mediaKind: MediaKind,
        val isPlaying: Boolean,
        val positionSeconds: Double = 0.0,
        val durationSeconds: Double = 0.0
    ) : CastSessionState

    data class ShowingPhoto(
        val source: CastSource,
        val imageBytes: ByteArray? = null,
        val imageUrl: String? = null
    ) : CastSessionState {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is ShowingPhoto) return false
            return source == other.source &&
                imageUrl == other.imageUrl &&
                ((imageBytes == null && other.imageBytes == null) ||
                    (imageBytes != null && other.imageBytes != null && imageBytes.contentEquals(other.imageBytes)))
        }

        override fun hashCode(): Int {
            var result = source.hashCode()
            result = 31 * result + (imageBytes?.contentHashCode() ?: 0)
            result = 31 * result + (imageUrl?.hashCode() ?: 0)
            return result
        }
    }

    data class Mirroring(
        val width: Int,
        val height: Int
    ) : CastSessionState
}

data class MirrorVideoPacket(
    val annexBData: ByteArray,
    val isConfig: Boolean
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MirrorVideoPacket) return false
        return isConfig == other.isConfig && annexBData.contentEquals(other.annexBData)
    }

    override fun hashCode(): Int = 31 * annexBData.contentHashCode() + isConfig.hashCode()
}

sealed interface PlayerCommand {
    data class LoadAndPlay(val url: String, val startPositionSeconds: Double) : PlayerCommand
    data object Play : PlayerCommand
    data object Pause : PlayerCommand
    data class SeekSeconds(val seconds: Double) : PlayerCommand
    data class SetVolume(val volumePercent: Int) : PlayerCommand
    data object Stop : PlayerCommand
}

class PlaybackCoordinator(
    private val audioPlayer: AirPlayAudioPlayer? = null,
    private val onStateSynced: (positionSec: Double, durationSec: Double, isPlaying: Boolean) -> Unit = { _, _, _ -> }
) : AirPlayCallback, DlnaPlaybackListener {

    private val _sessionState = MutableStateFlow<CastSessionState>(CastSessionState.Idle)
    val sessionState: StateFlow<CastSessionState> = _sessionState.asStateFlow()

    private val _commands = MutableSharedFlow<PlayerCommand>(extraBufferCapacity = 32)
    val commands: SharedFlow<PlayerCommand> = _commands.asSharedFlow()

    private val mirrorChannel = Channel<MirrorVideoPacket>(
        capacity = 120,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val mirrorPackets: Flow<MirrorVideoPacket> = mirrorChannel.receiveAsFlow()

    @Volatile
    var latestMirrorConfig: ByteArray? = null
        private set

    // --- AirPlayCallback ---
    override fun onPlayMedia(url: String, startPositionSeconds: Double) {
        startMediaSession(CastSource.AIRPLAY, url, startPositionSeconds)
    }

    override fun onShowPhoto(imageBytes: ByteArray) {
        _commands.tryEmit(PlayerCommand.Stop)
        _sessionState.value = CastSessionState.ShowingPhoto(CastSource.AIRPLAY, imageBytes = imageBytes)
    }

    override fun onSetRate(rate: Double) {
        val current = _sessionState.value as? CastSessionState.PlayingMedia ?: return
        val playing = rate > 0.0
        _sessionState.value = current.copy(isPlaying = playing)
        _commands.tryEmit(if (playing) PlayerCommand.Play else PlayerCommand.Pause)
    }

    override fun onSeek(positionSeconds: Double) {
        _commands.tryEmit(PlayerCommand.SeekSeconds(positionSeconds))
    }

    override fun onStop() {
        stopSession()
    }

    override fun onMirrorStart(width: Int, height: Int) {
        if (_sessionState.value !is CastSessionState.Mirroring) {
            _commands.tryEmit(PlayerCommand.Stop)
        }
        _sessionState.value = CastSessionState.Mirroring(
            width = width.coerceAtLeast(16),
            height = height.coerceAtLeast(16)
        )
    }

    override fun onMirrorVideoFrame(annexBData: ByteArray, isConfig: Boolean) {
        if (isConfig) {
            latestMirrorConfig = annexBData
        }
        mirrorChannel.trySend(MirrorVideoPacket(annexBData, isConfig))
    }

    override fun onMirrorStop() {
        latestMirrorConfig = null
        while (mirrorChannel.tryReceive().isSuccess) {
            // drain stale mirror packets
        }
        if (_sessionState.value is CastSessionState.Mirroring) {
            _sessionState.value = CastSessionState.Idle
        }
    }

    override fun onAudioStart(compressionType: Int) {
        audioPlayer?.start(compressionType)
    }

    override fun onAudioFrame(frameBytes: ByteArray) {
        audioPlayer?.submitFrame(frameBytes)
    }

    override fun onAudioVolume(linearGain: Double) {
        audioPlayer?.setVolume(linearGain.toFloat())
    }

    override fun onAudioStop() {
        audioPlayer?.stop()
    }

    // --- DlnaPlaybackListener ---
    override fun onDlnaPlayUri(uri: String, metadata: String?) {
        if (isImageMedia(uri, metadata)) {
            _commands.tryEmit(PlayerCommand.Stop)
            _sessionState.value = CastSessionState.ShowingPhoto(CastSource.ANDROID_DLNA, imageUrl = uri)
        } else {
            startMediaSession(CastSource.ANDROID_DLNA, uri, 0.0)
        }
    }

    override fun onDlnaPlay() {
        val current = _sessionState.value as? CastSessionState.PlayingMedia ?: return
        _sessionState.value = current.copy(isPlaying = true)
        _commands.tryEmit(PlayerCommand.Play)
    }

    override fun onDlnaPause() {
        val current = _sessionState.value as? CastSessionState.PlayingMedia ?: return
        _sessionState.value = current.copy(isPlaying = false)
        _commands.tryEmit(PlayerCommand.Pause)
    }

    override fun onDlnaStop() {
        stopSession()
    }

    override fun onDlnaSeekSeconds(seconds: Double) {
        _commands.tryEmit(PlayerCommand.SeekSeconds(seconds))
    }

    override fun onDlnaSetVolume(volumePercent: Int) {
        _commands.tryEmit(PlayerCommand.SetVolume(volumePercent))
    }

    override fun getDlnaPositionSeconds(): Long {
        val current = _sessionState.value as? CastSessionState.PlayingMedia
        return current?.positionSeconds?.toLong() ?: 0L
    }

    override fun getDlnaDurationSeconds(): Long {
        val current = _sessionState.value as? CastSessionState.PlayingMedia
        return current?.durationSeconds?.toLong() ?: 0L
    }

    override fun isDlnaPlaying(): Boolean {
        val current = _sessionState.value as? CastSessionState.PlayingMedia
        return current?.isPlaying ?: false
    }

    // --- Local UI / ExoPlayer Updates ---
    fun togglePlayPause() {
        val current = _sessionState.value as? CastSessionState.PlayingMedia ?: return
        val nextPlaying = !current.isPlaying
        _sessionState.value = current.copy(isPlaying = nextPlaying)
        _commands.tryEmit(if (nextPlaying) PlayerCommand.Play else PlayerCommand.Pause)
    }

    fun seekRelative(deltaSeconds: Double) {
        val current = _sessionState.value as? CastSessionState.PlayingMedia ?: return
        val target = (current.positionSeconds + deltaSeconds).coerceAtLeast(0.0)
        _commands.tryEmit(PlayerCommand.SeekSeconds(target))
    }

    fun stopSession() {
        _commands.tryEmit(PlayerCommand.Stop)
        audioPlayer?.stop()
        latestMirrorConfig = null
        while (mirrorChannel.tryReceive().isSuccess) {
            // drain stale mirror packets
        }
        _sessionState.value = CastSessionState.Idle
        onStateSynced(0.0, 0.0, false)
    }

    fun reportProgress(positionSeconds: Double, durationSeconds: Double, isPlaying: Boolean) {
        val current = _sessionState.value as? CastSessionState.PlayingMedia
        if (current != null) {
            _sessionState.value = current.copy(
                positionSeconds = positionSeconds,
                durationSeconds = durationSeconds,
                isPlaying = isPlaying
            )
        }
        onStateSynced(positionSeconds, durationSeconds, isPlaying)
    }

    private fun startMediaSession(source: CastSource, url: String, startPositionSeconds: Double) {
        val kind = inferMediaKind(url)
        _sessionState.value = CastSessionState.PlayingMedia(
            source = source,
            url = url,
            mediaKind = kind,
            isPlaying = true,
            positionSeconds = startPositionSeconds
        )
        _commands.tryEmit(PlayerCommand.LoadAndPlay(url, startPositionSeconds))
    }

    companion object {
        fun inferMediaKind(url: String): MediaKind {
            val lower = url.lowercase().substringBefore('?')
            return if (lower.endsWith(".mp3") || lower.endsWith(".aac") ||
                lower.endsWith(".m4a") || lower.endsWith(".flac") || lower.endsWith(".wav")
            ) {
                MediaKind.AUDIO
            } else {
                MediaKind.VIDEO
            }
        }

        fun isImageMedia(url: String, metadata: String?): Boolean {
            if (metadata?.contains("imageItem", ignoreCase = true) == true) return true
            val lower = url.lowercase().substringBefore('?')
            return lower.endsWith(".jpg") || lower.endsWith(".jpeg") ||
                lower.endsWith(".png") || lower.endsWith(".webp") || lower.endsWith(".gif")
        }
    }
}
