package com.aircast.firetv.discovery

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log

class MdnsAdvertiser(context: Context) {

    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    private var airPlayListener: NsdManager.RegistrationListener? = null
    private var raopListener: NsdManager.RegistrationListener? = null

    fun start(deviceName: String, airPlayPort: Int = 7000, publicKeyHex: String = "") {
        stop()
        val mac = NetworkUtils.getStableMacIdentifier()
        registerAirPlay(deviceName, airPlayPort, mac, publicKeyHex)
        registerRaop(deviceName, airPlayPort, mac, publicKeyHex)
    }

    private fun registerAirPlay(deviceName: String, port: Int, mac: String, publicKeyHex: String) {
        val info = NsdServiceInfo().apply {
            serviceName = deviceName
            serviceType = "_airplay._tcp."
            setPort(port)
            setAttribute("deviceid", mac)
            setAttribute("features", "0x5A7FFFF7,0x1E")
            setAttribute("flags", "0x4")
            setAttribute("model", "AppleTV3,2")
            setAttribute("srcvers", "220.68")
            setAttribute("vv", "2")
            setAttribute("pi", NetworkUtils.deterministicUuid(mac))
            if (publicKeyHex.isNotEmpty()) {
                setAttribute("pk", publicKeyHex)
            }
        }

        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {
                Log.i(TAG, "AirPlay mDNS registered: ${serviceInfo.serviceName}")
            }

            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                Log.e(TAG, "AirPlay mDNS registration failed: $errorCode")
            }

            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {
                Log.i(TAG, "AirPlay mDNS unregistered")
            }

            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                Log.e(TAG, "AirPlay mDNS unregistration failed: $errorCode")
            }
        }
        airPlayListener = listener
        runCatching {
            nsdManager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure { Log.e(TAG, "registerAirPlay error", it) }
    }

    private fun registerRaop(deviceName: String, port: Int, mac: String, publicKeyHex: String) {
        val compactMac = mac.replace(":", "")
        val info = NsdServiceInfo().apply {
            serviceName = "$compactMac@$deviceName"
            serviceType = "_raop._tcp."
            setPort(port)
            setAttribute("txtvers", "1")
            setAttribute("ch", "2")
            setAttribute("cn", "0,1,2,3")
            setAttribute("et", "0,3,5")
            setAttribute("md", "0,1,2")
            setAttribute("sr", "44100")
            setAttribute("ss", "16")
            setAttribute("tp", "UDP")
            setAttribute("vs", "220.68")
            setAttribute("am", "AppleTV3,2")
            setAttribute("vn", "65537")
            setAttribute("ft", "0x5A7FFFF7,0x1E")
            setAttribute("sf", "0x4")
            setAttribute("vv", "2")
            if (publicKeyHex.isNotEmpty()) {
                setAttribute("pk", publicKeyHex)
            }
        }

        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {
                Log.i(TAG, "RAOP mDNS registered: ${serviceInfo.serviceName}")
            }

            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                Log.e(TAG, "RAOP mDNS registration failed: $errorCode")
            }

            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {
                Log.i(TAG, "RAOP mDNS unregistered")
            }

            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                Log.e(TAG, "RAOP mDNS unregistration failed: $errorCode")
            }
        }
        raopListener = listener
        runCatching {
            nsdManager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure { Log.e(TAG, "registerRaop error", it) }
    }

    fun stop() {
        airPlayListener?.let { listener ->
            runCatching { nsdManager.unregisterService(listener) }
        }
        raopListener?.let { listener ->
            runCatching { nsdManager.unregisterService(listener) }
        }
        airPlayListener = null
        raopListener = null
    }

    companion object {
        private const val TAG = "MdnsAdvertiser"
    }
}
