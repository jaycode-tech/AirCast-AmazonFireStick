package com.aircast.firetv.androidcast

import org.junit.Assert.assertTrue
import org.junit.Test

class DialServerTest {

    @Test
    fun `buildSsdpResponse contains location and dial target`() {
        val resp = DialServer.buildSsdpResponse("192.168.1.42", 8008, "LivingRoom-FireTV")
        assertTrue(resp.contains("LOCATION: http://192.168.1.42:8008/ssdp/device-desc.xml"))
        assertTrue(resp.contains("ST: ${DialServer.DIAL_SEARCH_TARGET}"))
    }

    @Test
    fun `buildDeviceDescriptionXml includes friendlyName and UDN`() {
        val xml = DialServer.buildDeviceDescriptionXml("LivingRoom-FireTV", "abc-123")
        assertTrue(xml.contains("<friendlyName>LivingRoom-FireTV</friendlyName>"))
        assertTrue(xml.contains("<UDN>uuid:abc-123</UDN>"))
    }
}
