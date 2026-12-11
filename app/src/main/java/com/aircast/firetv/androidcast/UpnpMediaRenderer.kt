package com.aircast.firetv.androidcast

import org.jupnp.model.types.UnsignedIntegerFourBytes
import org.jupnp.model.types.UnsignedIntegerTwoBytes
import org.jupnp.support.avtransport.AbstractAVTransportService
import org.jupnp.support.avtransport.lastchange.AVTransportLastChangeParser
import org.jupnp.support.lastchange.LastChange
import org.jupnp.support.model.Channel
import org.jupnp.support.model.DeviceCapabilities
import org.jupnp.support.model.MediaInfo
import org.jupnp.support.model.PlayMode
import org.jupnp.support.model.PositionInfo
import org.jupnp.support.model.RecordQualityMode
import org.jupnp.support.model.StorageMedium
import org.jupnp.support.model.TransportAction
import org.jupnp.support.model.TransportInfo
import org.jupnp.support.model.TransportSettings
import org.jupnp.support.model.TransportState
import org.jupnp.support.model.TransportStatus
import org.jupnp.support.renderingcontrol.AbstractAudioRenderingControl
import org.jupnp.support.renderingcontrol.lastchange.RenderingControlLastChangeParser
import java.util.Locale
import javax.xml.transform.Source

interface DlnaPlaybackListener {
    fun onDlnaPlayUri(uri: String, metadata: String?)
    fun onDlnaPlay()
    fun onDlnaPause()
    fun onDlnaStop()
    fun onDlnaSeekSeconds(seconds: Double)
    fun onDlnaSetVolume(volumePercent: Int)
    fun getDlnaPositionSeconds(): Long
    fun getDlnaDurationSeconds(): Long
    fun isDlnaPlaying(): Boolean
}

class AvTransportService(
    private val listener: DlnaPlaybackListener
) : AbstractAVTransportService(
    LastChange(object : AVTransportLastChangeParser() {
        override fun getSchemaSources(): Array<Source>? = null
    })
) {

    private var currentTrackUri: String = ""
    private var currentMetadata: String = ""
    private var transportState: TransportState = TransportState.NO_MEDIA_PRESENT

    override fun setAVTransportURI(
        instanceId: UnsignedIntegerFourBytes,
        currentURI: String,
        currentURIMetaData: String?
    ) {
        currentTrackUri = currentURI
        currentMetadata = currentURIMetaData.orEmpty()
        transportState = TransportState.PLAYING
        listener.onDlnaPlayUri(currentURI, currentURIMetaData)
    }

    override fun setNextAVTransportURI(
        instanceId: UnsignedIntegerFourBytes,
        nextURI: String?,
        nextURIMetaData: String?
    ) {
        // Not used
    }

    override fun getMediaInfo(instanceId: UnsignedIntegerFourBytes): MediaInfo {
        val dur = formatHms(listener.getDlnaDurationSeconds())
        return MediaInfo(currentTrackUri, currentMetadata, UnsignedIntegerFourBytes(1), dur, StorageMedium.NETWORK)
    }

    override fun getTransportInfo(instanceId: UnsignedIntegerFourBytes): TransportInfo {
        val state = if (listener.isDlnaPlaying()) TransportState.PLAYING else transportState
        return TransportInfo(state, TransportStatus.OK, "1")
    }

    override fun getPositionInfo(instanceId: UnsignedIntegerFourBytes): PositionInfo {
        val pos = formatHms(listener.getDlnaPositionSeconds())
        val dur = formatHms(listener.getDlnaDurationSeconds())
        return PositionInfo(1L, dur, currentMetadata, currentTrackUri, pos, pos, Int.MAX_VALUE, Int.MAX_VALUE)
    }

    override fun getDeviceCapabilities(instanceId: UnsignedIntegerFourBytes): DeviceCapabilities {
        return DeviceCapabilities(
            arrayOf(StorageMedium.NETWORK),
            arrayOf(StorageMedium.NOT_IMPLEMENTED),
            arrayOf(RecordQualityMode.NOT_IMPLEMENTED)
        )
    }

    override fun getTransportSettings(instanceId: UnsignedIntegerFourBytes): TransportSettings {
        return TransportSettings(PlayMode.NORMAL)
    }

    override fun stop(instanceId: UnsignedIntegerFourBytes) {
        transportState = TransportState.STOPPED
        listener.onDlnaStop()
    }

    override fun play(instanceId: UnsignedIntegerFourBytes, speed: String?) {
        transportState = TransportState.PLAYING
        listener.onDlnaPlay()
    }

    override fun pause(instanceId: UnsignedIntegerFourBytes) {
        transportState = TransportState.PAUSED_PLAYBACK
        listener.onDlnaPause()
    }

    override fun record(instanceId: UnsignedIntegerFourBytes) {
        // Not supported
    }

    override fun seek(instanceId: UnsignedIntegerFourBytes, unit: String?, target: String?) {
        if (unit.equals("REL_TIME", ignoreCase = true) || unit.equals("ABS_TIME", ignoreCase = true)) {
            target?.let(::parseHmsToSeconds)?.let { listener.onDlnaSeekSeconds(it) }
        }
    }

    override fun next(instanceId: UnsignedIntegerFourBytes) {
        // Single-item renderer
    }

    override fun previous(instanceId: UnsignedIntegerFourBytes) {
        // Single-item renderer
    }

    override fun setPlayMode(instanceId: UnsignedIntegerFourBytes, newPlayMode: String?) {
        // Default NORMAL
    }

    override fun setRecordQualityMode(instanceId: UnsignedIntegerFourBytes, newRecordQualityMode: String?) {
        // Not supported
    }

    override fun getCurrentTransportActions(instanceId: UnsignedIntegerFourBytes): Array<TransportAction> {
        return arrayOf(
            TransportAction.Play,
            TransportAction.Pause,
            TransportAction.Stop,
            TransportAction.Seek
        )
    }

    override fun getCurrentInstanceIds(): Array<UnsignedIntegerFourBytes> =
        arrayOf(getDefaultInstanceID())

    companion object {
        fun parseHmsToSeconds(hms: String): Double? {
            val parts = hms.trim().split(":")
            if (parts.size != 3) return null
            val h = parts[0].toLongOrNull() ?: return null
            val m = parts[1].toLongOrNull() ?: return null
            val s = parts[2].toDoubleOrNull() ?: return null
            return (h * 3600 + m * 60) + s
        }

        fun formatHms(totalSeconds: Long): String {
            val clamped = totalSeconds.coerceAtLeast(0L)
            val h = clamped / 3600
            val m = (clamped % 3600) / 60
            val s = clamped % 60
            return String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
        }
    }
}

class RenderingControlService(
    private val listener: DlnaPlaybackListener
) : AbstractAudioRenderingControl(
    LastChange(object : RenderingControlLastChangeParser() {
        override fun getSchemaSources(): Array<Source>? = null
    })
) {

    private var volume: UnsignedIntegerTwoBytes = UnsignedIntegerTwoBytes(100)
    private var mute: Boolean = false

    override fun getMute(instanceId: UnsignedIntegerFourBytes, channelName: String?): Boolean = mute

    override fun setMute(
        instanceId: UnsignedIntegerFourBytes,
        channelName: String?,
        desiredMute: Boolean
    ) {
        mute = desiredMute
        listener.onDlnaSetVolume(if (desiredMute) 0 else volume.value.toInt())
    }

    override fun getVolume(
        instanceId: UnsignedIntegerFourBytes,
        channelName: String?
    ): UnsignedIntegerTwoBytes = volume

    override fun setVolume(
        instanceId: UnsignedIntegerFourBytes,
        channelName: String?,
        desiredVolume: UnsignedIntegerTwoBytes
    ) {
        volume = desiredVolume
        listener.onDlnaSetVolume(desiredVolume.value.toInt().coerceIn(0, 100))
    }

    override fun getCurrentChannels(): Array<Channel> = arrayOf(Channel.Master)

    override fun getCurrentInstanceIds(): Array<UnsignedIntegerFourBytes> =
        arrayOf(getDefaultInstanceID())
}
