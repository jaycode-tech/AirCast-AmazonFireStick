package com.aircast.firetv.airplay

interface AirPlayCallback {
    fun onPlayMedia(url: String, startPositionSeconds: Double)
    fun onShowPhoto(imageBytes: ByteArray)
    fun onSetRate(rate: Double)
    fun onSeek(positionSeconds: Double)
    fun onStop()
    fun onMirrorStart(width: Int, height: Int)
    fun onMirrorVideoFrame(annexBData: ByteArray, isConfig: Boolean)
    fun onMirrorStop()
    fun onAudioStart(compressionType: Int)
    fun onAudioFrame(frameBytes: ByteArray)
    fun onAudioVolume(linearGain: Double)
    fun onAudioStop()
}
