package com.aircast.firetv.androidcast

import android.util.Log
import com.aircast.firetv.discovery.NetworkUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.ServerSocket
import java.net.Socket

class DialServer(
    private val httpPort: Int = 8008
) {
    private var scope: CoroutineScope? = null
    private var ssdpSocket: MulticastSocket? = null
    private var httpServerSocket: ServerSocket? = null
    private var ssdpJob: Job? = null
    private var httpJob: Job? = null
    private var currentDeviceName: String = "AirCast-FireTV"

    fun start(deviceName: String) {
        stop()
        currentDeviceName = deviceName
        val newScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = newScope

        httpJob = newScope.launch { runHttpServer() }
        ssdpJob = newScope.launch { runSsdpResponder() }
        Log.i(TAG, "DIAL server started on port $httpPort")
    }

    fun stop() {
        runCatching { ssdpSocket?.close() }
        runCatching { httpServerSocket?.close() }
        ssdpSocket = null
        httpServerSocket = null
        ssdpJob?.cancel()
        httpJob?.cancel()
        scope?.cancel()
        scope = null
    }

    private fun runSsdpResponder() {
        runCatching {
            val multicastAddress = InetAddress.getByName(SSDP_ADDR)
            val socket = MulticastSocket(SSDP_PORT).apply {
                reuseAddress = true
                joinGroup(multicastAddress)
            }
            ssdpSocket = socket
            val buf = ByteArray(2048)

            while (scope?.isActive == true) {
                val packet = DatagramPacket(buf, buf.size)
                socket.receive(packet)
                val msg = String(packet.data, 0, packet.length, Charsets.UTF_8)
                if (msg.contains("M-SEARCH") && msg.contains(DIAL_SEARCH_TARGET)) {
                    val ip = NetworkUtils.getLocalIpv4Address() ?: continue
                    UpnpTraceLog.i(TAG, "SSDP DIAL match from ${packet.address.hostAddress}:${packet.port}")
                    val response = buildSsdpResponse(ip, httpPort, currentDeviceName)
                    val respBytes = response.toByteArray(Charsets.UTF_8)
                    val reply = DatagramPacket(respBytes, respBytes.size, packet.address, packet.port)
                    socket.send(reply)
                }
            }
        }.onFailure {
            if (scope?.isActive == true) {
                Log.e(TAG, "SSDP responder error", it)
            }
        }
    }

    private fun runHttpServer() {
        runCatching {
            val server = ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(httpPort))
            }
            httpServerSocket = server
            while (scope?.isActive == true) {
                val client = server.accept()
                scope?.launch { handleHttpClient(client) }
            }
        }.onFailure {
            if (scope?.isActive == true) {
                Log.e(TAG, "DIAL HTTP server error", it)
            }
        }
    }

    private fun handleHttpClient(socket: Socket) {
        socket.use { client ->
            val reader = BufferedReader(InputStreamReader(client.getInputStream()))
            val requestLine = reader.readLine() ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val path = parts[1]
            val remoteIp = client.inetAddress?.hostAddress ?: "unknown"
            UpnpTraceLog.i(TAG, "DIAL $remoteIp $requestLine")

            val ip = NetworkUtils.getLocalIpv4Address() ?: "127.0.0.1"
            val out = client.getOutputStream()

            if (path == "/ssdp/device-desc.xml") {
                val xml = buildDeviceDescriptionXml(currentDeviceName, NetworkUtils.deterministicUuid(currentDeviceName))
                val resp = "HTTP/1.1 200 OK\r\n" +
                    "Content-Type: application/xml\r\n" +
                    "Application-URL: http://$ip:$httpPort/apps/\r\n" +
                    "Content-Length: ${xml.toByteArray().size}\r\n\r\n$xml"
                out.write(resp.toByteArray(Charsets.UTF_8))
            } else {
                val resp = "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n"
                out.write(resp.toByteArray(Charsets.UTF_8))
            }
            out.flush()
        }
    }

    companion object {
        private const val TAG = "DialServer"
        private const val SSDP_ADDR = "239.255.255.250"
        private const val SSDP_PORT = 1900
        const val DIAL_SEARCH_TARGET = "urn:dial-multiscreen-org:service:dial:1"

        fun buildSsdpResponse(ip: String, port: Int, deviceName: String): String {
            val usn = NetworkUtils.deterministicUuid(deviceName)
            return "HTTP/1.1 200 OK\r\n" +
                "CACHE-CONTROL: max-age=1800\r\n" +
                "EXT:\r\n" +
                "LOCATION: http://$ip:$port/ssdp/device-desc.xml\r\n" +
                "SERVER: FireOS/1.0 UPnP/1.1 AirCast/1.0\r\n" +
                "ST: $DIAL_SEARCH_TARGET\r\n" +
                "USN: uuid:$usn::$DIAL_SEARCH_TARGET\r\n\r\n"
        }

        fun buildDeviceDescriptionXml(friendlyName: String, uuid: String): String {
            return """
                <?xml version="1.0" encoding="UTF-8"?>
                <root xmlns="urn:schemas-upnp-org:device-1-0">
                  <specVersion><major>1</major><minor>0</minor></specVersion>
                  <device>
                    <deviceType>urn:dial-multiscreen-org:device:dial:1</deviceType>
                    <friendlyName>$friendlyName</friendlyName>
                    <manufacturer>AirCast</manufacturer>
                    <modelName>AirCast Fire TV</modelName>
                    <UDN>uuid:$uuid</UDN>
                  </device>
                </root>
            """.trimIndent()
        }
    }
}
