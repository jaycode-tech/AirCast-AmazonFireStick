package com.aircast.firetv.airplay

import android.util.Log

class AirPlayManager(
    private val callback: AirPlayCallback
) {
    private var nativeHandle: Long = 0L

    fun start(
        deviceName: String,
        deviceId: String,
        piUuid: String,
        port: Int = 7000
    ): Boolean {
        if (nativeHandle != 0L) return true
        nativeHandle = nativeStartServer(deviceName, deviceId, piUuid, port, callback)
        val started = nativeHandle != 0L
        if (!started) {
            Log.e(TAG, "Failed to start native AirPlay server on port $port")
        }
        return started
    }

    fun getPublicKeyHex(): String {
        return if (nativeHandle != 0L) nativeGetPublicKeyHex(nativeHandle) else ""
    }

    fun stop() {
        if (nativeHandle != 0L) {
            nativeStopServer(nativeHandle)
            nativeHandle = 0L
        }
    }

    fun updatePlaybackState(positionSeconds: Double, durationSeconds: Double, isPlaying: Boolean) {
        if (nativeHandle != 0L) {
            nativeUpdatePlaybackState(nativeHandle, positionSeconds, durationSeconds, isPlaying)
        }
    }

    private external fun nativeStartServer(
        deviceName: String,
        deviceId: String,
        piUuid: String,
        port: Int,
        callback: AirPlayCallback
    ): Long

    private external fun nativeGetPublicKeyHex(handlePtr: Long): String

    private external fun nativeStopServer(handlePtr: Long)

    private external fun nativeUpdatePlaybackState(
        handlePtr: Long,
        positionSeconds: Double,
        durationSeconds: Double,
        isPlaying: Boolean
    )

    companion object {
        private const val TAG = "AirPlayManager"

        init {
            System.loadLibrary("airplay_jni")
        }
    }
}
