package com.aircast.firetv.settings

import android.content.Context
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ReceiverConfig(
    val deviceName: String,
    val airPlayEnabled: Boolean,
    val androidCastEnabled: Boolean
)

class ReceiverSettings(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _config = MutableStateFlow(loadConfig())
    val config: StateFlow<ReceiverConfig> = _config.asStateFlow()

    private fun loadConfig(): ReceiverConfig {
        val defaultName = "AirCast-${Build.MODEL.take(12).ifBlank { "FireTV" }}"
        return ReceiverConfig(
            deviceName = prefs.getString(KEY_DEVICE_NAME, defaultName) ?: defaultName,
            airPlayEnabled = prefs.getBoolean(KEY_AIRPLAY_ENABLED, true),
            androidCastEnabled = prefs.getBoolean(KEY_ANDROID_CAST_ENABLED, true)
        )
    }

    fun updateDeviceName(name: String) {
        val sanitized = name.trim().ifBlank { "AirCast-FireTV" }
        prefs.edit().putString(KEY_DEVICE_NAME, sanitized).apply()
        _config.value = _config.value.copy(deviceName = sanitized)
    }

    fun setAirPlayEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AIRPLAY_ENABLED, enabled).apply()
        _config.value = _config.value.copy(airPlayEnabled = enabled)
    }

    fun setAndroidCastEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ANDROID_CAST_ENABLED, enabled).apply()
        _config.value = _config.value.copy(androidCastEnabled = enabled)
    }

    companion object {
        private const val PREFS_NAME = "aircast_prefs"
        private const val KEY_DEVICE_NAME = "device_name"
        private const val KEY_AIRPLAY_ENABLED = "airplay_enabled"
        private const val KEY_ANDROID_CAST_ENABLED = "android_cast_enabled"
    }
}
