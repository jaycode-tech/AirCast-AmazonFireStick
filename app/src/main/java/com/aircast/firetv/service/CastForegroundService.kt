package com.aircast.firetv.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.aircast.firetv.R
import com.aircast.firetv.airplay.AirPlayManager
import com.aircast.firetv.androidcast.DialServer
import com.aircast.firetv.androidcast.DlnaRendererService
import com.aircast.firetv.discovery.MdnsAdvertiser
import com.aircast.firetv.discovery.NetworkUtils
import com.aircast.firetv.settings.ReceiverConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class CastForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var multicastLock: WifiManager.MulticastLock? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private var mdnsAdvertiser: MdnsAdvertiser? = null
    private var airPlayManager: AirPlayManager? = null
    private var dlnaRenderer: DlnaRendererService? = null
    private var dialServer: DialServer? = null

    override fun onCreate() {
        super.onCreate()
        AirCastAppContainer.ensureInitialized(this)
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification())
        acquireLocks()

        mdnsAdvertiser = MdnsAdvertiser(this)
        airPlayManager = AirPlayManager(AirCastAppContainer.coordinator).also {
            AirCastAppContainer.airPlayManager = it
        }
        dlnaRenderer = DlnaRendererService(this, AirCastAppContainer.coordinator)
        dialServer = DialServer()

        serviceScope.launch {
            AirCastAppContainer.settings.config.collect { config ->
                applyConfig(config)
            }
        }
    }

    private fun applyConfig(config: ReceiverConfig) {
        var airPlayActive = false
        var androidCastActive = false

        if (config.airPlayEnabled) {
            val mac = NetworkUtils.getStableMacIdentifier()
            val piUuid = NetworkUtils.deterministicUuid(mac)
            airPlayActive = airPlayManager?.start(config.deviceName, mac, piUuid, AIRPLAY_PORT) == true
            val pkHex = airPlayManager?.getPublicKeyHex().orEmpty()
            mdnsAdvertiser?.start(config.deviceName, AIRPLAY_PORT, pkHex)
        } else {
            mdnsAdvertiser?.stop()
            airPlayManager?.stop()
        }

        if (config.androidCastEnabled) {
            dlnaRenderer?.start(config.deviceName)
            dialServer?.start(config.deviceName)
            androidCastActive = true
        } else {
            dlnaRenderer?.stop()
            dialServer?.stop()
        }

        AirCastAppContainer.updateStatus(
            ReceiverRuntimeStatus(
                airPlayRunning = airPlayActive,
                androidCastRunning = androidCastActive,
                localIpAddress = NetworkUtils.getLocalIpv4Address()
            )
        )
    }

    private fun acquireLocks() {
        val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        multicastLock = wifi.createMulticastLock("AirCastMulticastLock").apply {
            setReferenceCounted(false)
            acquire()
        }

        val pm = applicationContext.getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AirCast::ReceiverWakeLock").apply {
            acquire(10 * 60 * 60 * 1000L)
        }
    }

    private fun releaseLocks() {
        runCatching {
            if (multicastLock?.isHeld == true) multicastLock?.release()
        }
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.service_notification_channel),
                NotificationManager.IMPORTANCE_LOW
            )
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.service_notification_title))
            .setContentText(getString(R.string.service_notification_text))
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        serviceScope.cancel()
        mdnsAdvertiser?.stop()
        airPlayManager?.stop()
        AirCastAppContainer.airPlayManager = null
        dlnaRenderer?.stop()
        dialServer?.stop()
        releaseLocks()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL_ID = "aircast_receiver_channel"
        private const val NOTIFICATION_ID = 1001
        private const val AIRPLAY_PORT = 7000
        private const val RAOP_PORT = 5000

        fun start(context: Context) {
            val intent = Intent(context, CastForegroundService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
