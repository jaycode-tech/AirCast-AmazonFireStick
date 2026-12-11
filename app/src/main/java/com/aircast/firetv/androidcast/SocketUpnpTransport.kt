package com.aircast.firetv.androidcast

import org.jupnp.model.message.Connection
import org.jupnp.model.message.StreamRequestMessage
import org.jupnp.model.message.StreamResponseMessage
import org.jupnp.model.message.UpnpHeaders
import org.jupnp.model.message.UpnpMessage
import org.jupnp.model.message.UpnpRequest
import org.jupnp.model.message.UpnpResponse
import org.jupnp.transport.Router
import org.jupnp.transport.spi.InitializationException
import org.jupnp.transport.spi.StreamClient
import org.jupnp.transport.spi.StreamClientConfiguration
import org.jupnp.transport.spi.StreamServer
import org.jupnp.transport.spi.StreamServerConfiguration
import org.jupnp.transport.spi.UpnpStream
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class SocketStreamServerConfig(
    private val port: Int = 0
) : StreamServerConfiguration {
    override fun getListenPort(): Int = port
}

class SocketStreamClientConfig(
    private val executor: ExecutorService
) : StreamClientConfiguration {
    override fun getRequestExecutorService(): ExecutorService = executor
    override fun getTimeoutSeconds(): Int = 10
    override fun getRetryIterations(): Int = 2
    override fun getLogWarningSeconds(): Int = 5
    override fun getRetryAfterSeconds(): Int = 1
    override fun getUserAgentValue(majorVersion: Int, minorVersion: Int): String =
        "FireOS/1.0 UPnP/$majorVersion.$minorVersion AirCast/1.0"
}

private data class ParsedHttpHeaders(
    val headers: UpnpHeaders,
    val contentLength: Int,
    val isChunked: Boolean,
    val expectContinue: Boolean,
    val connectionHeader: String
)

private object HttpWireCodec {
    private const val MAX_BODY_BYTES = 4 * 1024 * 1024

    fun readHeaders(input: InputStream): ParsedHttpHeaders {
        val headers = UpnpHeaders()
        var contentLength = 0
        var isChunked = false
        var expectContinue = false
        var connectionHeader = ""

        while (true) {
            val line = readLineCrlf(input) ?: break
            if (line.isEmpty()) break
            val colon = line.indexOf(':')
            if (colon > 0) {
                val key = line.substring(0, colon).trim()
                val value = line.substring(colon + 1).trim()
                headers.add(key, value)
                when {
                    key.equals("Content-Length", ignoreCase = true) -> {
                        contentLength = value.toIntOrNull() ?: 0
                    }
                    key.equals("Transfer-Encoding", ignoreCase = true) &&
                        value.contains("chunked", ignoreCase = true) -> {
                        isChunked = true
                    }
                    key.equals("Expect", ignoreCase = true) &&
                        value.contains("100-continue", ignoreCase = true) -> {
                        expectContinue = true
                    }
                    key.equals("Connection", ignoreCase = true) -> {
                        connectionHeader = value
                    }
                }
            }
        }
        return ParsedHttpHeaders(headers, contentLength, isChunked, expectContinue, connectionHeader)
    }

    fun readBody(input: InputStream, parsed: ParsedHttpHeaders, readUntilEofIfNoLength: Boolean): ByteArray {
        return when {
            parsed.isChunked -> readChunkedBytes(input)
            parsed.contentLength > 0 -> readExactBytes(input, parsed.contentLength.coerceAtMost(MAX_BODY_BYTES))
            readUntilEofIfNoLength -> readRemainingBytes(input, MAX_BODY_BYTES)
            else -> ByteArray(0)
        }
    }

    fun readLineCrlf(input: InputStream): String? {
        val baos = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b == -1) return if (baos.size() == 0) null else baos.toString("UTF-8")
            if (b == '\n'.code) break
            if (b != '\r'.code) baos.write(b)
        }
        return baos.toString("UTF-8")
    }

    private fun readExactBytes(input: InputStream, count: Int): ByteArray {
        val out = ByteArray(count)
        var readTotal = 0
        while (readTotal < count) {
            val n = input.read(out, readTotal, count - readTotal)
            if (n <= 0) break
            readTotal += n
        }
        return if (readTotal == count) out else out.copyOf(readTotal)
    }

    private fun readRemainingBytes(input: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        while (out.size() < maxBytes) {
            val n = input.read(buf, 0, minOf(buf.size, maxBytes - out.size()))
            if (n <= 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun readChunkedBytes(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        while (true) {
            val sizeLine = readLineCrlf(input)?.trim() ?: break
            val chunkSize = sizeLine.substringBefore(';').trim().toIntOrNull(16) ?: break
            if (chunkSize <= 0) {
                while (true) {
                    val trailer = readLineCrlf(input) ?: break
                    if (trailer.isEmpty()) break
                }
                break
            }
            val chunk = readExactBytes(input, chunkSize.coerceAtMost(MAX_BODY_BYTES))
            out.write(chunk)
            readLineCrlf(input)
        }
        return out.toByteArray()
    }
}

class SocketStreamServer(
    private val config: SocketStreamServerConfig = SocketStreamServerConfig(0)
) : StreamServer<SocketStreamServerConfig> {

    private var serverSocket: ServerSocket? = null
    private var router: Router? = null
    private var listenPort: Int = config.listenPort
    @Volatile
    private var running = false
    private val workerPool = Executors.newCachedThreadPool()

    override fun init(bindAddress: InetAddress, router: Router) {
        this.router = router
        try {
            val ss = try {
                ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(bindAddress, config.listenPort))
                }
            } catch (ex: Exception) {
                if (config.listenPort == 0) throw ex
                UpnpTraceLog.w(TAG, "Port ${config.listenPort} unavailable, falling back to ephemeral port", ex)
                ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(bindAddress, 0))
                }
            }
            serverSocket = ss
            listenPort = ss.localPort
            running = true
            UpnpTraceLog.i(TAG, "UPnP HTTP server bound to ${bindAddress.hostAddress}:$listenPort")
        } catch (ex: Exception) {
            throw InitializationException("Failed to bind UPnP HTTP server", ex)
        }
    }

    override fun getPort(): Int = listenPort

    override fun getConfiguration(): SocketStreamServerConfig = config

    override fun run() {
        val ss = serverSocket ?: return
        while (running && !ss.isClosed) {
            try {
                val client = ss.accept()
                workerPool.execute { handleClient(client) }
            } catch (_: Exception) {
                if (running) {
                    UpnpTraceLog.w(TAG, "Accept error on UPnP HTTP server")
                }
            }
        }
    }

    private fun handleClient(socket: Socket) {
        val activeRouter = router ?: run {
            runCatching { socket.close() }
            return
        }
        socket.use { sock ->
            sock.soTimeout = 30_000
            val input = BufferedInputStream(sock.getInputStream())
            val remoteIp = sock.inetAddress?.hostAddress ?: "unknown"

            while (running && !sock.isClosed) {
                val requestLine = try {
                    var line = HttpWireCodec.readLineCrlf(input)
                    while (line != null && line.isEmpty()) {
                        line = HttpWireCodec.readLineCrlf(input)
                    }
                    line
                } catch (_: SocketTimeoutException) {
                    null
                } catch (_: Exception) {
                    null
                } ?: break

                val parts = requestLine.trim().split(Regex("\\s+"))
                if (parts.size < 2) break

                val method = UpnpRequest.Method.getByHttpName(parts[0].uppercase())
                val rawUri = runCatching { URI(parts[1]) }.getOrNull() ?: break
                val targetUri = if (rawUri.scheme != null || rawUri.rawAuthority != null) {
                    URI(null, null, rawUri.rawPath.ifEmpty { "/" }, rawUri.rawQuery, null)
                } else {
                    rawUri
                }
                val httpVersion = parts.getOrNull(2)?.uppercase() ?: "HTTP/1.1"

                val parsedHeaders = HttpWireCodec.readHeaders(input)
                if (parsedHeaders.expectContinue) {
                    sock.getOutputStream().apply {
                        write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray(Charsets.US_ASCII))
                        flush()
                    }
                }

                val bodyBytes = HttpWireCodec.readBody(input, parsedHeaders, readUntilEofIfNoLength = false)
                val keepAlive = if (httpVersion == "HTTP/1.0") {
                    parsedHeaders.connectionHeader.contains("keep-alive", ignoreCase = true)
                } else {
                    !parsedHeaders.connectionHeader.contains("close", ignoreCase = true)
                }

                val reqMsg = StreamRequestMessage(method, targetUri).apply {
                    this.headers = parsedHeaders.headers
                    this.connection = object : Connection {
                        override fun isOpen(): Boolean = !sock.isClosed && sock.isConnected
                        override fun getRemoteAddress(): InetAddress = sock.inetAddress
                        override fun getLocalAddress(): InetAddress = sock.localAddress
                    }
                    if (bodyBytes.isNotEmpty()) {
                        if (isContentTypeMissingOrText) {
                            try {
                                setBodyCharacters(bodyBytes)
                            } catch (_: Exception) {
                                setBody(String(bodyBytes, Charsets.UTF_8))
                            }
                        } else {
                            setBody(UpnpMessage.BodyType.BYTES, bodyBytes)
                        }
                    }
                }

                var shouldContinueLoop = keepAlive
                val latch = CountDownLatch(1)
                val stream = object : UpnpStream(activeRouter.protocolFactory) {
                    override fun run() {
                        try {
                            val response = process(reqMsg)
                                ?: StreamResponseMessage(UpnpResponse(UpnpResponse.Status.NOT_FOUND))
                            val status = response.operation.statusCode
                            logRequestAndResponse(remoteIp, method.httpName, targetUri, parsedHeaders, bodyBytes, response)
                            writeHttpResponse(sock, response, keepAlive)
                            responseSent(response)
                        } catch (ex: Throwable) {
                            shouldContinueLoop = false
                            UpnpTraceLog.w(TAG, "$remoteIp ${method.httpName} $targetUri -> 500 exception", ex)
                            runCatching {
                                writeHttpResponse(
                                    sock,
                                    StreamResponseMessage(UpnpResponse(UpnpResponse.Status.INTERNAL_SERVER_ERROR)),
                                    keepAlive = false
                                )
                            }
                            responseException(ex)
                        } finally {
                            latch.countDown()
                        }
                    }
                }
                activeRouter.received(stream)
                if (!latch.await(15, TimeUnit.SECONDS)) {
                    shouldContinueLoop = false
                }
                if (!shouldContinueLoop) break
            }
        }
    }

    private fun logRequestAndResponse(
        remoteIp: String,
        methodName: String,
        targetUri: URI,
        parsedHeaders: ParsedHttpHeaders,
        reqBodyBytes: ByteArray,
        response: StreamResponseMessage
    ) {
        val status = response.operation.statusCode
        val soapAction = parsedHeaders.headers.entries
            .firstOrNull { it.key.equals("SOAPAction", ignoreCase = true) }
            ?.value?.firstOrNull()
        val summary = buildString {
            append("$remoteIp $methodName $targetUri -> $status")
            if (!soapAction.isNullOrBlank()) append(" SOAPAction=$soapAction")
        }
        if (status >= 400) {
            val hdrStr = parsedHeaders.headers.entries.joinToString("; ") { "${it.key}=${it.value}" }
            val reqPreview = reqBodyBytes.toString(Charsets.UTF_8).take(1000)
            val respPreview = when {
                !response.hasBody() -> ""
                response.bodyType == UpnpMessage.BodyType.BYTES -> "<bytes:${response.bodyBytes?.size ?: 0}>"
                else -> (response.bodyString ?: "").take(1000)
            }
            UpnpTraceLog.w(TAG, "$summary | reqHdrs=[$hdrStr] | reqBody=$reqPreview | respBody=$respPreview")
        } else {
            UpnpTraceLog.i(TAG, summary)
        }
    }

    private fun writeHttpResponse(socket: Socket, response: StreamResponseMessage, keepAlive: Boolean) {
        val op = response.operation
        val bodyBytes = when {
            !response.hasBody() -> ByteArray(0)
            response.bodyType == UpnpMessage.BodyType.BYTES -> response.bodyBytes ?: ByteArray(0)
            else -> (response.bodyString ?: "").toByteArray(Charsets.UTF_8)
        }

        val sb = StringBuilder()
        sb.append("HTTP/1.1 ").append(op.statusCode).append(' ').append(op.statusMessage).append("\r\n")
        for ((k, vals) in response.headers.entries) {
            if (k.equals("Content-Length", ignoreCase = true) ||
                k.equals("Transfer-Encoding", ignoreCase = true) ||
                k.equals("Connection", ignoreCase = true)
            ) {
                continue
            }
            for (v in vals) {
                sb.append(k).append(": ").append(v).append("\r\n")
            }
        }
        sb.append("Content-Length: ").append(bodyBytes.size).append("\r\n")
        sb.append("Connection: ").append(if (keepAlive) "keep-alive" else "close").append("\r\n\r\n")

        val out = socket.getOutputStream()
        out.write(sb.toString().toByteArray(Charsets.UTF_8))
        if (bodyBytes.isNotEmpty()) {
            out.write(bodyBytes)
        }
        out.flush()
    }

    override fun stop() {
        running = false
        runCatching { serverSocket?.close() }
        serverSocket = null
        workerPool.shutdownNow()
    }

    companion object {
        private const val TAG = "SocketStreamServer"
    }
}

/**
 * Raw socket HTTP/1.1 client supporting custom UPnP methods such as GENA NOTIFY/SUBSCRIBE/UNSUBSCRIBE,
 * which Android's HttpURLConnection rejects with ProtocolException.
 */
class SocketStreamClient(
    private val config: SocketStreamClientConfig
) : StreamClient<SocketStreamClientConfig> {

    override fun sendRequest(requestMessage: StreamRequestMessage): StreamResponseMessage? {
        val uri = requestMessage.operation.uri ?: return null
        val host = uri.host ?: return null
        val port = if (uri.port > 0) uri.port else 80
        val method = requestMessage.operation.httpMethodName
        val pathAndQuery = buildString {
            append(uri.rawPath.orEmpty().ifEmpty { "/" })
            if (!uri.rawQuery.isNullOrEmpty()) append('?').append(uri.rawQuery)
        }
        val bodyBytes = when {
            !requestMessage.hasBody() -> ByteArray(0)
            requestMessage.bodyType == UpnpMessage.BodyType.BYTES -> requestMessage.bodyBytes ?: ByteArray(0)
            else -> (requestMessage.bodyString ?: "").toByteArray(Charsets.UTF_8)
        }

        return try {
            Socket().use { sock ->
                val timeoutMs = config.timeoutSeconds * 1000
                sock.connect(InetSocketAddress(host, port), timeoutMs)
                sock.soTimeout = timeoutMs

                val reqSb = StringBuilder()
                reqSb.append(method).append(' ').append(pathAndQuery).append(" HTTP/1.1\r\n")
                var hasHost = false
                var hasUserAgent = false
                for ((k, vals) in requestMessage.headers.entries) {
                    if (k.equals("Content-Length", ignoreCase = true) ||
                        k.equals("Transfer-Encoding", ignoreCase = true) ||
                        k.equals("Connection", ignoreCase = true)
                    ) {
                        continue
                    }
                    if (k.equals("Host", ignoreCase = true)) hasHost = true
                    if (k.equals("User-Agent", ignoreCase = true)) hasUserAgent = true
                    for (v in vals) {
                        reqSb.append(k).append(": ").append(v).append("\r\n")
                    }
                }
                if (!hasHost) {
                    val hostVal = if (uri.port > 0) "$host:$port" else host
                    reqSb.append("Host: ").append(hostVal).append("\r\n")
                }
                if (!hasUserAgent) {
                    reqSb.append("User-Agent: ").append(config.getUserAgentValue(1, 0)).append("\r\n")
                }
                if (bodyBytes.isNotEmpty()) {
                    reqSb.append("Content-Length: ").append(bodyBytes.size).append("\r\n")
                }
                reqSb.append("Connection: close\r\n\r\n")

                val out = sock.getOutputStream()
                out.write(reqSb.toString().toByteArray(Charsets.UTF_8))
                if (bodyBytes.isNotEmpty()) {
                    out.write(bodyBytes)
                }
                out.flush()

                val input = BufferedInputStream(sock.getInputStream())
                var statusLine = HttpWireCodec.readLineCrlf(input) ?: return null
                var statusParts = statusLine.trim().split(Regex("\\s+"), limit = 3)
                var code = statusParts.getOrNull(1)?.toIntOrNull() ?: return null
                while (code == 100) {
                    // Consume interim 100-Continue headers and read real status line
                    HttpWireCodec.readHeaders(input)
                    statusLine = HttpWireCodec.readLineCrlf(input) ?: return null
                    statusParts = statusLine.trim().split(Regex("\\s+"), limit = 3)
                    code = statusParts.getOrNull(1)?.toIntOrNull() ?: return null
                }
                val msg = statusParts.getOrNull(2).orEmpty()
                val parsedRespHeaders = HttpWireCodec.readHeaders(input)
                val readUntilEof = !parsedRespHeaders.isChunked &&
                    parsedRespHeaders.contentLength == 0 &&
                    code != 204 && code != 304 &&
                    parsedRespHeaders.connectionHeader.contains("close", ignoreCase = true)
                val respBytes = HttpWireCodec.readBody(input, parsedRespHeaders, readUntilEofIfNoLength = readUntilEof)

                if (code >= 400) {
                    UpnpTraceLog.w(TAG, "$method $uri -> $code $msg")
                } else {
                    UpnpTraceLog.i(TAG, "$method $uri -> $code")
                }

                StreamResponseMessage(UpnpResponse(code, msg)).apply {
                    this.headers = parsedRespHeaders.headers
                    if (respBytes.isNotEmpty()) {
                        if (isContentTypeMissingOrText) {
                            try {
                                setBodyCharacters(respBytes)
                            } catch (_: Exception) {
                                setBody(String(respBytes, Charsets.UTF_8))
                            }
                        } else {
                            setBody(UpnpMessage.BodyType.BYTES, respBytes)
                        }
                    }
                }
            }
        } catch (ex: Exception) {
            UpnpTraceLog.w(TAG, "$method $uri failed", ex)
            null
        }
    }

    override fun stop() {
        // Sockets are closed per request
    }

    override fun getConfiguration(): SocketStreamClientConfig = config

    companion object {
        private const val TAG = "SocketStreamClient"
    }
}
