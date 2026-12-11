package com.aircast.firetv.androidcast

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.jupnp.binding.annotations.AnnotationLocalServiceBinder
import org.jupnp.model.action.ActionInvocation
import org.jupnp.model.message.StreamRequestMessage
import org.jupnp.model.message.UpnpHeaders
import org.jupnp.model.message.UpnpRequest
import org.jupnp.model.message.control.IncomingActionRequestMessage
import org.jupnp.model.message.control.OutgoingActionResponseMessage
import org.jupnp.model.meta.LocalService
import org.jupnp.model.types.UnsignedIntegerFourBytes
import org.jupnp.model.types.UnsignedIntegerTwoBytes
import org.jupnp.support.avtransport.lastchange.AVTransportLastChangeParser
import org.jupnp.support.connectionmanager.ConnectionManagerService
import org.jupnp.support.lastchange.LastChangeAwareServiceManager
import org.jupnp.support.model.TransportState
import org.jupnp.support.renderingcontrol.lastchange.RenderingControlLastChangeParser
import org.xml.sax.InputSource
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.StringReader
import java.net.ServerSocket
import java.net.URI
import java.util.concurrent.Executors
import javax.xml.transform.Source

class UpnpMediaRendererTest {

    @Test
    fun `jupnp binder binds AVTransport, RenderingControl, and ConnectionManager without errors`() {
        val binder = AnnotationLocalServiceBinder()
        assertNotNull(binder.read(AvTransportService::class.java))
        assertNotNull(binder.read(RenderingControlService::class.java))
        assertNotNull(binder.read(ConnectionManagerService::class.java))
    }

    @Test
    fun `parseHmsToSeconds and formatHms round trip`() {
        assertEquals(3665.0, AvTransportService.parseHmsToSeconds("01:01:05")!!, 0.001)
        assertEquals("01:01:05", AvTransportService.formatHms(3665L))
        assertNull(AvTransportService.parseHmsToSeconds("invalid"))
    }

    @Test
    fun `avTransport dispatches uri, play, pause, seek and position`() {
        val listener = mockk<DlnaPlaybackListener>(relaxed = true)
        every { listener.getDlnaPositionSeconds() } returns 95L
        every { listener.getDlnaDurationSeconds() } returns 240L
        every { listener.isDlnaPlaying() } returns true

        val service = AvTransportService(listener)
        val id = UnsignedIntegerFourBytes(0)

        service.setAVTransportURI(id, "http://192.168.1.5/video.mp4", "<meta/>")
        verify { listener.onDlnaPlayUri("http://192.168.1.5/video.mp4", "<meta/>") }

        service.play(id, "1")
        verify { listener.onDlnaPlay() }

        service.seek(id, "REL_TIME", "00:01:35")
        verify { listener.onDlnaSeekSeconds(95.0) }

        val posInfo = service.getPositionInfo(id)
        assertEquals("00:01:35", posInfo.relTime)
        assertEquals("00:04:00", posInfo.trackDuration)

        val transportInfo = service.getTransportInfo(id)
        assertEquals(TransportState.PLAYING, transportInfo.currentTransportState)

        service.pause(id)
        verify { listener.onDlnaPause() }
    }

    @Test
    fun `renderingControl updates volume and mute`() {
        val listener = mockk<DlnaPlaybackListener>(relaxed = true)
        val rc = RenderingControlService(listener)
        val id = UnsignedIntegerFourBytes(0)

        rc.setVolume(id, "Master", UnsignedIntegerTwoBytes(65))
        verify { listener.onDlnaSetVolume(65) }
        assertEquals(65L, rc.getVolume(id, "Master").value)

        rc.setMute(id, "Master", true)
        verify { listener.onDlnaSetVolume(0) }

        rc.setMute(id, "Master", false)
        verify { listener.onDlnaSetVolume(65) }
    }

    @Test
    fun `soap and gena processors stay namespace-aware beyond 20-cycle pool limit`() {
        val binder = AnnotationLocalServiceBinder()
        @Suppress("UNCHECKED_CAST")
        val avTransport = binder.read(AvTransportService::class.java) as LocalService<AvTransportService>
        val setUriAction = avTransport.getAction("SetAVTransportURI")
        val serviceType = avTransport.serviceType.toString()

        val processor = AndroidSoapActionProcessor()
        val didlMeta = "&lt;DIDL-Lite xmlns=&quot;urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/&quot;&gt;&lt;/DIDL-Lite&gt;"
        val soapBody =
            """
            <?xml version="1.0" encoding="utf-8"?>
            <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
              <s:Body>
                <u:SetAVTransportURI xmlns:u="$serviceType">
                  <InstanceID>0</InstanceID>
                  <CurrentURI>http://192.168.1.5:57645/video.mp4</CurrentURI>
                  <CurrentURIMetaData>$didlMeta</CurrentURIMetaData>
                </u:SetAVTransportURI>
              </s:Body>
            </s:Envelope>
            """.trimIndent()

        // Exercise >30 iterations (exceeding jUPnP PooledXmlProcessor's default pool of 20)
        repeat(35) {
            val streamReq = StreamRequestMessage(UpnpRequest.Method.POST, URI("/upnp/action")).apply {
                headers = UpnpHeaders().apply {
                    add("Content-Type", "text/xml; charset=\"utf-8\"")
                    add("SOAPAction", "\"$serviceType#SetAVTransportURI\"")
                }
                setBody(soapBody)
            }
            val incoming = IncomingActionRequestMessage(streamReq, avTransport)
            val invocation = ActionInvocation(setUriAction)
            processor.readBody(incoming, invocation)

            assertEquals("0", invocation.getInput("InstanceID").value.toString())
            assertEquals("http://192.168.1.5:57645/video.mp4", invocation.getInput("CurrentURI").value.toString())

            val response = OutgoingActionResponseMessage(setUriAction)
            processor.writeBody(response, invocation)
            assertTrue(response.bodyString.contains("Envelope"))
        }

        val genaProcessor = AndroidGenaEventProcessor()
        val genaDoc =
            """
            <e:propertyset xmlns:e="urn:schemas-upnp-org:event-1-0">
              <e:property><LastChange>&lt;Event/&gt;</LastChange></e:property>
            </e:propertyset>
            """.trimIndent()
        repeat(35) {
            val parsed = AndroidXmlDomHelper.readDocument(InputSource(StringReader(genaDoc)))
            assertEquals("e", parsed.documentElement.prefix)
            assertNotNull(AndroidXmlDomHelper.newDocument().implementation)
        }
    }

    @Test
    fun `lastChange managers build initial GENA event state without schema XSD`() {
        val listener = mockk<DlnaPlaybackListener>(relaxed = true)
        val binder = AnnotationLocalServiceBinder()

        @Suppress("UNCHECKED_CAST")
        val avTransport = binder.read(AvTransportService::class.java) as LocalService<AvTransportService>
        avTransport.manager = object : LastChangeAwareServiceManager<AvTransportService>(
            avTransport,
            AvTransportService::class.java,
            object : AVTransportLastChangeParser() {
                override fun getSchemaSources(): Array<Source>? = null
            }
        ) {
            override fun createServiceInstance() = AvTransportService(listener)
        }

        @Suppress("UNCHECKED_CAST")
        val renderingControl = binder.read(RenderingControlService::class.java) as LocalService<RenderingControlService>
        renderingControl.manager = object : LastChangeAwareServiceManager<RenderingControlService>(
            renderingControl,
            RenderingControlService::class.java,
            object : RenderingControlLastChangeParser() {
                override fun getSchemaSources(): Array<Source>? = null
            }
        ) {
            override fun createServiceInstance() = RenderingControlService(listener)
        }

        val avInitial = avTransport.manager.currentState
        assertTrue(avInitial.any { it.stateVariable.name == "LastChange" && it.toString().contains("Event") })

        val rcInitial = renderingControl.manager.currentState
        assertTrue(rcInitial.any { it.stateVariable.name == "LastChange" && it.toString().contains("Event") })
    }

    @Test
    fun `socketStreamClient sends GENA NOTIFY method without HttpURLConnection error`() {
        val server = ServerSocket(0)
        val port = server.localPort
        val exec = Executors.newSingleThreadExecutor()
        val client = SocketStreamClient(SocketStreamClientConfig(exec))
        var receivedMethodLine: String? = null
        var receivedBody: String? = null

        val serverThread = Thread {
            server.use { ss ->
                ss.accept().use { sock ->
                    val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
                    receivedMethodLine = reader.readLine()
                    var contentLength = 0
                    while (true) {
                        val h = reader.readLine() ?: break
                        if (h.isEmpty()) break
                        if (h.startsWith("Content-Length:", ignoreCase = true)) {
                            contentLength = h.substringAfter(':').trim().toInt()
                        }
                    }
                    val buf = CharArray(contentLength)
                    reader.read(buf, 0, contentLength)
                    receivedBody = String(buf)
                    sock.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 0\r\n\r\n".toByteArray())
                    sock.getOutputStream().flush()
                }
            }
        }
        serverThread.start()

        val req = StreamRequestMessage(UpnpRequest.Method.NOTIFY, URI("http://127.0.0.1:$port/cb")).apply {
            headers.add("NT", "upnp:event")
            headers.add("NTS", "upnp:propchange")
            headers.add("SID", "uuid:test-123")
            headers.add("SEQ", "0")
            setBody("<e:propertyset xmlns:e=\"urn:schemas-upnp-org:event-1-0\"/>")
        }
        val resp = client.sendRequest(req)
        serverThread.join(3000)
        exec.shutdownNow()

        assertNotNull(resp)
        assertEquals(200, resp!!.operation.statusCode)
        assertEquals("NOTIFY /cb HTTP/1.1", receivedMethodLine)
        assertTrue(receivedBody!!.contains("propertyset"))
    }
}
