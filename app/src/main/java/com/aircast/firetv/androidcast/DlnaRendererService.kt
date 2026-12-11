package com.aircast.firetv.androidcast

import android.content.Context
import android.util.Log
import com.aircast.firetv.discovery.NetworkUtils
import org.jupnp.DefaultUpnpServiceConfiguration
import org.jupnp.UpnpService
import org.jupnp.UpnpServiceImpl
import org.jupnp.binding.annotations.AnnotationLocalServiceBinder
import org.jupnp.binding.xml.DeviceDescriptorBinder
import org.jupnp.binding.xml.RecoveringUDA10DeviceDescriptorBinderImpl
import org.jupnp.binding.xml.ServiceDescriptorBinder
import org.jupnp.binding.xml.UDA10ServiceDescriptorBinderSAXImpl
import org.jupnp.model.DefaultServiceManager
import org.jupnp.model.Namespace
import org.jupnp.model.meta.DeviceDetails
import org.jupnp.model.meta.DeviceIdentity
import org.jupnp.model.meta.LocalDevice
import org.jupnp.model.meta.LocalService
import org.jupnp.model.meta.ManufacturerDetails
import org.jupnp.model.meta.ModelDetails
import org.jupnp.model.types.UDADeviceType
import org.jupnp.model.types.UDN
import org.jupnp.support.avtransport.lastchange.AVTransportLastChangeParser
import org.jupnp.support.connectionmanager.ConnectionManagerService
import org.jupnp.support.lastchange.LastChangeAwareServiceManager
import org.jupnp.support.model.ProtocolInfo
import org.jupnp.support.model.ProtocolInfos
import org.jupnp.support.renderingcontrol.lastchange.RenderingControlLastChangeParser
import org.jupnp.transport.impl.GENAEventProcessorImpl
import org.jupnp.transport.impl.SOAPActionProcessorImpl
import org.jupnp.transport.spi.GENAEventProcessor
import org.jupnp.transport.spi.NetworkAddressFactory
import org.jupnp.transport.spi.SOAPActionProcessor
import org.jupnp.transport.spi.StreamClient
import org.jupnp.transport.spi.StreamServer
import org.w3c.dom.Document
import org.xml.sax.ErrorHandler
import org.xml.sax.InputSource
import java.io.IOException
import java.util.UUID
import javax.xml.parsers.DocumentBuilder
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.parsers.ParserConfigurationException
import javax.xml.transform.Source
import org.xml.sax.SAXException

class DlnaRendererService(
    private val context: Context,
    private val listener: DlnaPlaybackListener
) {
    private var upnpService: UpnpService? = null

    fun start(deviceName: String) {
        stop()
        UpnpTraceLog.init(context)
        runCatching {
            System.setProperty("org.xml.sax.driver", "org.xmlpull.v1.sax2.Driver")
            val config = object : DefaultUpnpServiceConfiguration(FIXED_UPNP_PORT, 0, false) {
                override fun createNamespace(): Namespace = Namespace("/upnp")

                override fun createSOAPActionProcessor(): SOAPActionProcessor =
                    AndroidSoapActionProcessor()

                override fun createGENAEventProcessor(): GENAEventProcessor =
                    AndroidGenaEventProcessor()

                override fun createDeviceDescriptorBinderUDA10(): DeviceDescriptorBinder =
                    RecoveringUDA10DeviceDescriptorBinderImpl()

                override fun createServiceDescriptorBinderUDA10(): ServiceDescriptorBinder =
                    UDA10ServiceDescriptorBinderSAXImpl()

                override fun createStreamClient(): StreamClient<*> =
                    SocketStreamClient(SocketStreamClientConfig(syncProtocolExecutorService))

                override fun createStreamServer(networkAddressFactory: NetworkAddressFactory): StreamServer<*> =
                    SocketStreamServer(SocketStreamServerConfig(networkAddressFactory.streamListenPort))
            }
            val service = UpnpServiceImpl(config)
            service.startup()
            val device = buildMediaRendererDevice(deviceName)
            service.registry.addDevice(device)
            service.controlPoint.search()
            upnpService = service
            Log.i(TAG, "DLNA MediaRenderer started as $deviceName")
        }.onFailure {
            Log.e(TAG, "Failed to start DLNA MediaRenderer", it)
        }
    }

    fun stop() {
        runCatching { upnpService?.shutdown() }
        upnpService = null
    }

    private fun buildMediaRendererDevice(deviceName: String): LocalDevice {
        val udn = UDN(UUID.nameUUIDFromBytes("AirCast-DLNA-${NetworkUtils.getStableMacIdentifier()}".toByteArray()))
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

        @Suppress("UNCHECKED_CAST")
        val connectionManager = binder.read(ConnectionManagerService::class.java) as LocalService<ConnectionManagerService>
        val sinkProtocols = ProtocolInfos(
            ProtocolInfo("http-get:*:video/mp4:*"),
            ProtocolInfo("http-get:*:video/x-matroska:*"),
            ProtocolInfo("http-get:*:video/webm:*"),
            ProtocolInfo("http-get:*:application/x-mpegURL:*"),
            ProtocolInfo("http-get:*:audio/mpeg:*"),
            ProtocolInfo("http-get:*:audio/mp4:*"),
            ProtocolInfo("http-get:*:image/jpeg:*"),
            ProtocolInfo("http-get:*:image/png:*")
        )
        connectionManager.manager = object : DefaultServiceManager<ConnectionManagerService>(
            connectionManager, ConnectionManagerService::class.java
        ) {
            override fun createServiceInstance() = ConnectionManagerService(ProtocolInfos(), sinkProtocols)
        }

        return LocalDevice(
            DeviceIdentity(udn),
            UDADeviceType("MediaRenderer", 1),
            DeviceDetails(
                deviceName,
                ManufacturerDetails("AirCast"),
                ModelDetails("AirCast Fire TV", "Fire TV DLNA Receiver", "1.0")
            ),
            arrayOf(avTransport, renderingControl, connectionManager)
        )
    }

    companion object {
        private const val TAG = "DlnaRendererService"
        private const val FIXED_UPNP_PORT = 49152
    }
}

/**
 * Shared XML DOM helper that creates a fresh namespace-aware DocumentBuilder per operation.
 * jUPnP's PooledXmlProcessor calls DocumentBuilder.reset(), which on Android's Harmony DOM parser
 * resets namespaceAware back to false and causes SOAP/GENA envelope parsing to fail with UPnP 501.
 */
internal object AndroidXmlDomHelper {
    private val factory: DocumentBuilderFactory = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
    }

    private fun newBuilder(errorHandler: ErrorHandler? = null): DocumentBuilder {
        val builder = synchronized(factory) {
            factory.newDocumentBuilder()
        }
        errorHandler?.let(builder::setErrorHandler)
        return builder
    }

    @Throws(ParserConfigurationException::class)
    fun newDocument(): Document = newBuilder().newDocument()

    @Throws(ParserConfigurationException::class, SAXException::class, IOException::class)
    fun readDocument(source: InputSource, errorHandler: ErrorHandler? = null): Document =
        newBuilder(errorHandler).parse(source)
}

internal class AndroidSoapActionProcessor : SOAPActionProcessorImpl() {
    override fun newDocument(): Document = AndroidXmlDomHelper.newDocument()

    override fun readDocument(source: InputSource, errorHandler: ErrorHandler): Document =
        AndroidXmlDomHelper.readDocument(source, errorHandler)

    override fun readDocument(source: InputSource): Document =
        AndroidXmlDomHelper.readDocument(source)
}

internal class AndroidGenaEventProcessor : GENAEventProcessorImpl() {
    override fun newDocument(): Document = AndroidXmlDomHelper.newDocument()

    override fun readDocument(source: InputSource, errorHandler: ErrorHandler): Document =
        AndroidXmlDomHelper.readDocument(source, errorHandler)

    override fun readDocument(source: InputSource): Document =
        AndroidXmlDomHelper.readDocument(source)
}
